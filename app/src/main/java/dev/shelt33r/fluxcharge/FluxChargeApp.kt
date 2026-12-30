package dev.shelt33r.fluxcharge

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.UserManager
import android.util.Log
import com.topjohnwu.superuser.Shell
import dev.shelt33r.fluxcharge.data.FluxChargePreferencesRepository
import dev.shelt33r.fluxcharge.system.ChargeController
import dev.shelt33r.fluxcharge.system.ForegroundAppTracker
import dev.shelt33r.fluxcharge.system.KernelOriginalLimitsStore
import dev.shelt33r.fluxcharge.system.PrivilegeManager
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.lsposed.hiddenapibypass.HiddenApiBypass

class AppContainer(
    context: Context,
    appScope: CoroutineScope
) {
    val preferencesRepository = FluxChargePreferencesRepository(context)
    val privilegeManager = PrivilegeManager(context)
    val foregroundAppTracker = ForegroundAppTracker(
        context = context,
        privilegeManager = privilegeManager,
        scope = appScope
    )
    val chargeController = ChargeController(
        context = context,
        preferencesRepository = preferencesRepository,
        privilegeManager = privilegeManager,
        foregroundAppTracker = foregroundAppTracker,
        scope = appScope
    )
}

class FluxChargeApp : Application() {

    private val scopeErrorHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("FluxChargeApp", "Uncaught coroutine exception", throwable)
    }

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + scopeErrorHandler)

    lateinit var container: AppContainer
        private set

    fun isContainerInitialized(): Boolean = ::container.isInitialized

    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
        }
    }

    override fun onCreate() {
        super.onCreate()
        Shell.setDefaultBuilder(
            Shell.Builder.create()
                .setFlags(Shell.FLAG_MOUNT_MASTER)
                .setTimeout(3)
        )
        installCrashWatchdogHandler()
        val userUnlocked = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching { getSystemService(UserManager::class.java)?.isUserUnlocked != false }.getOrDefault(true)
        } else {
            true
        }
        if (!userUnlocked) {
            // Direct Boot (LOCKED_BOOT_COMPLETED): skip CE storage / AppContainer init.
            // SafetyWatchdogReceiver falls back to direct libsu execution.
            return
        }
        container = AppContainer(applicationContext, appScope)
        appScope.launch(Dispatchers.IO) {
            runCatching { container.privilegeManager.refreshPrivileges() }
            runCatching { container.chargeController.scanNodesAndHealth() }
            runCatching { container.chargeController.startMonitoring() }
        }
    }

    private fun installCrashWatchdogHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val store = KernelOriginalLimitsStore(applicationContext)
                if (store.isRestrictionActive()) {
                    val voltage = store.loadVoltageLimit()
                    val script = ChargeController.buildEmergencyResetScript(
                        originalCurrentLimits = store.loadCurrentLimits(),
                        originalVoltageLimitRaw = voltage?.second,
                        voltageLimitNodePath = voltage?.first
                    )
                    Shell.cmd(script).exec()
                    store.setRestrictionActive(false)
                }
            }
            previous?.uncaughtException(thread, throwable)
        }
    }
}
