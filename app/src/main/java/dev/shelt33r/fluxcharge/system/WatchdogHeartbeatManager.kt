package dev.shelt33r.fluxcharge.system

import android.os.Process
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Lightweight Root Dead-Man's-Switch watchdog.
 * Spawned ONLY while charging is actively restricted or in Bypass mode.
 * If the FluxCharge process dies unexpectedly (LMKD / crash), the detached shell loop
 * restores all charging sysfs nodes to factory defaults automatically.
 */
class WatchdogHeartbeatManager(
    private val privilegeManager: PrivilegeManager,
    private val originalsStore: KernelOriginalLimitsStore
) {
    private val mutex = Mutex()

    @Volatile
    private var activePid: Int = originalsStore.loadWatchdogPid()

    suspend fun ensureActive(resetScript: String) = mutex.withLock {
        if (privilegeManager.privilegeState.value.mode != PrivilegeMode.ROOT) return@withLock
        if (activePid > 0) {
            val alive = privilegeManager.exec("kill -0 $activePid 2>/dev/null").isSuccess
            if (alive) return@withLock
            activePid = -1
            originalsStore.clearWatchdogPid()
        }
        val appPid = Process.myPid()
        val script = "while kill -0 $appPid 2>/dev/null; do sleep 30; done; $resetScript"
        val pid = privilegeManager.startDetachedAndGetPid(script)
        if (pid != null && pid > 0) {
            activePid = pid
            originalsStore.saveWatchdogPid(pid)
        }
    }

    suspend fun disarm() = mutex.withLock {
        val pid = activePid.takeIf { it > 0 } ?: originalsStore.loadWatchdogPid()
        if (pid > 0 && privilegeManager.privilegeState.value.mode == PrivilegeMode.ROOT) {
            privilegeManager.exec("kill $pid 2>/dev/null; true")
        }
        activePid = -1
        originalsStore.clearWatchdogPid()
    }
}
