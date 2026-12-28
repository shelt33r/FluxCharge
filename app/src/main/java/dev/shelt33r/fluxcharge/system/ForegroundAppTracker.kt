package dev.shelt33r.fluxcharge.system

import android.app.IActivityTaskManager
import android.app.TaskStackListener
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.StringRes
import com.topjohnwu.superuser.ipc.RootService
import dev.shelt33r.fluxcharge.IRootTaskMonitor
import dev.shelt33r.fluxcharge.ITaskChangeCallback
import dev.shelt33r.fluxcharge.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

enum class TrackerBackend(
    @StringRes val labelRes: Int
) {
    IDLE(R.string.backend_idle),
    TASK_STACK_ROOT(R.string.backend_task_stack_root),
    TASK_STACK_SHIZUKU(R.string.backend_task_stack_shizuku),
    USAGE_STATS_FALLBACK(R.string.backend_usage_stats),
    SLEEPING(R.string.backend_sleeping)
}

/**
 * Tracks the foreground application without AccessibilityService:
 * - Primary: `TaskStackListener` via `IActivityTaskManager` (RootService or ShizukuBinderWrapper).
 * - Fallback: `UsageStatsManager` polling every 400 ms.
 * - Automatically pauses on `Intent.ACTION_SCREEN_OFF` and resumes on `Intent.ACTION_SCREEN_ON`.
 */
class ForegroundAppTracker(
    private val context: Context,
    private val privilegeManager: PrivilegeManager,
    private val scope: CoroutineScope,
    private val onForegroundAppChanged: (String) -> Unit = {}
) {

    private val _backend = MutableStateFlow(TrackerBackend.IDLE)
    val backend: StateFlow<TrackerBackend> = _backend.asStateFlow()

    private val _foregroundPackage = MutableStateFlow<String?>(null)
    val foregroundPackage: StateFlow<String?> = _foregroundPackage.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private var rootMonitor: IRootTaskMonitor? = null
    private var rootBound = false
    private var pendingRootBind: CompletableDeferred<IRootTaskMonitor?>? = null

    private var shizukuAtm: IActivityTaskManager? = null
    private var shizukuTaskListener: TaskStackListener? = null
    @Volatile
    private var lastReportedPackage: String? = null
    @Volatile
    private var lastTaskStackCallbackMs: Long = 0L

    private var usageFallbackJob: Job? = null
    private var usageWatchdogJob: Job? = null
    private var monitorStartJob: Job? = null
    private val lifecycleMutex = Mutex()
    @Volatile
    private var screenReceiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    monitorStartJob?.cancel()
                    monitorStartJob = null
                    if (_isRunning.value) {
                        stopInternal(markSleeping = true)
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    if (_isRunning.value) {
                        monitorStartJob?.cancel()
                        monitorStartJob = scope.launch { startMonitoringInternal() }
                    }
                }
            }
        }
    }

    private val rootCallback = object : ITaskChangeCallback.Stub() {
        override fun onForegroundAppChanged(packageName: String?) {
            if (!packageName.isNullOrBlank()) {
                lastTaskStackCallbackMs = SystemClock.elapsedRealtime()
                reportPackage(packageName)
            }
        }
    }

    private val rootServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val iface = service?.let { IRootTaskMonitor.Stub.asInterface(it) }
            rootMonitor = iface
            rootBound = iface != null
            pendingRootBind?.complete(iface)
            pendingRootBind = null
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            rootMonitor = null
            rootBound = false
            pendingRootBind?.complete(null)
            pendingRootBind = null
        }
    }

    suspend fun start() {
        _isRunning.value = true
        registerScreenReceiver()
        startMonitoringInternal()
    }

    fun stop() {
        _isRunning.value = false
        monitorStartJob?.cancel()
        monitorStartJob = null
        unregisterScreenReceiver()
        stopInternal(markSleeping = false)
    }

    private suspend fun startMonitoringInternal() = lifecycleMutex.withLock {
        if (!_isRunning.value) return@withLock
        stopInternal(markSleeping = false)
        val privilege = privilegeManager.refreshPrivileges()
        if (!_isRunning.value) return@withLock

        if (privilege.mode != PrivilegeMode.STANDARD) {
            privilegeManager.exec(
                "pm grant ${context.packageName} android.permission.PACKAGE_USAGE_STATS"
            )
        }

        when (privilege.mode) {
            PrivilegeMode.ROOT -> {
                val ok = try {
                    startRootTaskStackListener()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    false
                }
                if (ok && lastReportedPackage != null) {
                    _backend.value = TrackerBackend.TASK_STACK_ROOT
                    startTaskStackWatchdog()
                    return@withLock
                }
                stopInternal(markSleeping = false)
                startUsageStatsFallback()
            }
            PrivilegeMode.SHIZUKU -> {
                val ok = runCatching { startShizukuTaskStackListener() }.getOrDefault(false)
                if (ok && lastReportedPackage != null) {
                    _backend.value = TrackerBackend.TASK_STACK_SHIZUKU
                    startTaskStackWatchdog()
                    return@withLock
                }
                stopInternal(markSleeping = false)
                startUsageStatsFallback()
            }
            PrivilegeMode.ADB_LOCAL,
            PrivilegeMode.STANDARD -> {
                if (!startUsageStatsFallback()) {
                    _backend.value = TrackerBackend.IDLE
                }
            }
        }
    }

    private fun stopInternal(markSleeping: Boolean) {
        usageFallbackJob?.cancel()
        usageFallbackJob = null
        usageWatchdogJob?.cancel()
        usageWatchdogJob = null

        runCatching {
            shizukuTaskListener?.let { listener ->
                shizukuAtm?.unregisterTaskStackListener(listener)
            }
        }
        shizukuTaskListener = null
        shizukuAtm = null

        runCatching { rootMonitor?.stopMonitoring() }
        if (rootBound) {
            Handler(Looper.getMainLooper()).post {
                runCatching { RootService.unbind(rootServiceConnection) }
            }
        }
        rootMonitor = null
        rootBound = false
        pendingRootBind = null

        _backend.value = if (markSleeping) TrackerBackend.SLEEPING else TrackerBackend.IDLE
    }

    private fun registerScreenReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            context.applicationContext.registerReceiver(screenReceiver, filter)
            screenReceiverRegistered = true
        }
    }

    private fun unregisterScreenReceiver() {
        if (!screenReceiverRegistered) return
        runCatching { context.applicationContext.unregisterReceiver(screenReceiver) }
        screenReceiverRegistered = false
    }

    private suspend fun startRootTaskStackListener(): Boolean {
        return try {
            val deferred = CompletableDeferred<IRootTaskMonitor?>()
            pendingRootBind = deferred
            withContext(Dispatchers.Main) {
                val intent = Intent(context, RootTaskMonitorService::class.java)
                RootService.bind(intent, rootServiceConnection)
            }
            val monitor = try {
                withTimeoutOrNull(4000L) { deferred.await() }
            } finally {
                if (pendingRootBind === deferred) pendingRootBind = null
            } ?: run {
                if (rootBound) {
                    Handler(Looper.getMainLooper()).post {
                        runCatching { RootService.unbind(rootServiceConnection) }
                    }
                    rootBound = false
                }
                return false
            }
            val started = monitor.startMonitoring(rootCallback)
            if (started) {
                val initial = runCatching { monitor.topPackageName }.getOrNull()
                if (!initial.isNullOrBlank()) {
                    lastTaskStackCallbackMs = SystemClock.elapsedRealtime()
                    reportPackage(initial)
                }
            } else {
                runCatching { monitor.stopMonitoring() }
                if (rootBound) {
                    Handler(Looper.getMainLooper()).post {
                        runCatching { RootService.unbind(rootServiceConnection) }
                    }
                    rootBound = false
                }
                rootMonitor = null
            }
            started
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }

    private fun startShizukuTaskStackListener(): Boolean {
        return try {
            val rawBinder = SystemServiceHelper.getSystemService("activity_task") ?: return false
            val wrapped = ShizukuBinderWrapper(rawBinder)
            val atm = IActivityTaskManager.Stub.asInterface(wrapped) ?: return false

            val listener = object : TaskStackListener() {
                override fun onTaskStackChanged() {
                    val pkg = TaskInfoCompat.extractTopPackage(atm) ?: return
                    lastTaskStackCallbackMs = SystemClock.elapsedRealtime()
                    reportPackage(pkg)
                }
            }

            atm.registerTaskStackListener(listener)
            shizukuAtm = atm
            shizukuTaskListener = listener

            TaskInfoCompat.extractTopPackage(atm)?.let { pkg ->
                lastTaskStackCallbackMs = SystemClock.elapsedRealtime()
                reportPackage(pkg)
            }
            true
        } catch (_: Throwable) {
            shizukuAtm = null
            shizukuTaskListener = null
            false
        }
    }

    private fun startTaskStackWatchdog() {
        val usageStatsManager =
            context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return
        usageWatchdogJob?.cancel()
        usageWatchdogJob = scope.launch(Dispatchers.IO) {
            var lastEventTs = 0L
            val event = UsageEvents.Event()
            while (isActive) {
                delay(WATCHDOG_INTERVAL_MS)
                val now = System.currentTimeMillis()
                val detected = queryNewestForegroundPackage(
                    usageStatsManager = usageStatsManager,
                    fromTimeMs = now - 10_000L,
                    toTimeMs = now,
                    lastEventTs = lastEventTs,
                    reusableEvent = event
                )
                if (detected != null) {
                    val (pkg, ts) = detected
                    lastEventTs = ts
                    if (pkg != lastReportedPackage &&
                        SystemClock.elapsedRealtime() - lastTaskStackCallbackMs > STALE_CALLBACK_MS
                    ) {
                        reportPackage(pkg)
                    }
                }
            }
        }
    }

    private fun startUsageStatsFallback(): Boolean {
        val usageStatsManager =
            context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                ?: run {
                    _backend.value = TrackerBackend.IDLE
                    return false
                }

        usageWatchdogJob?.cancel()
        usageWatchdogJob = null
        usageFallbackJob?.cancel()

        _backend.value = TrackerBackend.USAGE_STATS_FALLBACK
        usageFallbackJob = scope.launch(Dispatchers.IO) {
            var firstTick = true
            var lastEventTs = 0L
            val event = UsageEvents.Event()
            while (isActive) {
                val now = System.currentTimeMillis()
                val lookbackMs = if (firstTick) INITIAL_LOOKBACK_MS else QUERY_WINDOW_MS
                firstTick = false

                val detected = queryNewestForegroundPackage(
                    usageStatsManager = usageStatsManager,
                    fromTimeMs = now - lookbackMs,
                    toTimeMs = now,
                    lastEventTs = lastEventTs,
                    reusableEvent = event
                )
                if (detected != null) {
                    val (pkg, ts) = detected
                    lastEventTs = ts
                    reportPackage(pkg)
                }
                delay(USAGE_POLL_INTERVAL_MS)
            }
        }
        return true
    }

    private fun queryNewestForegroundPackage(
        usageStatsManager: UsageStatsManager,
        fromTimeMs: Long,
        toTimeMs: Long,
        lastEventTs: Long,
        reusableEvent: UsageEvents.Event
    ): Pair<String, Long>? {
        return runCatching {
            val events = usageStatsManager.queryEvents(fromTimeMs, toTimeMs)
            var newestPkg: String? = null
            var newestTs = lastEventTs
            while (events.hasNextEvent()) {
                events.getNextEvent(reusableEvent)
                val isForeground = reusableEvent.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                    @Suppress("DEPRECATION")
                    reusableEvent.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                if (isForeground && reusableEvent.timeStamp >= newestTs && !reusableEvent.packageName.isNullOrBlank()) {
                    newestTs = reusableEvent.timeStamp
                    newestPkg = reusableEvent.packageName
                }
            }
            if (newestPkg != null) newestPkg to newestTs else null
        }.getOrNull()
    }

    private fun reportPackage(packageName: String) {
        if (packageName == lastReportedPackage) return
        lastReportedPackage = packageName
        _foregroundPackage.value = packageName
        onForegroundAppChanged(packageName)
    }

    companion object {
        const val USAGE_POLL_INTERVAL_MS = 400L
        private const val INITIAL_LOOKBACK_MS = 60_000L
        private const val QUERY_WINDOW_MS = 2_000L
        private const val WATCHDOG_INTERVAL_MS = 1_000L
        private const val STALE_CALLBACK_MS = 1_500L
    }
}
