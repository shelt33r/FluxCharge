package dev.shelt33r.fluxcharge.system

import android.content.Context
import android.os.Build
import org.json.JSONObject

/**
 * Device-Protected storage for original kernel current/voltage limits and watchdog PID.
 * Survives process death and remains readable during Direct Boot (`LOCKED_BOOT_COMPLETED`)
 * and `ACTION_SHUTDOWN`.
 */
class KernelOriginalLimitsStore(context: Context) {

    private val storageContext: Context = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        context.applicationContext.createDeviceProtectedStorageContext()
    } else {
        context.applicationContext
    }

    private val prefs by lazy {
        storageContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun loadCurrentLimits(): Map<String, String> {
        val raw = prefs.getString(KEY_CURRENT_LIMITS_JSON, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k)
                    if (k.isNotBlank() && v.isNotBlank()) put(k, v)
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun saveCurrentLimits(limits: Map<String, String>) {
        if (limits.isEmpty()) return
        val obj = JSONObject()
        for ((k, v) in limits) {
            if (k.isNotBlank() && v.isNotBlank()) obj.put(k, v)
        }
        prefs.edit().putString(KEY_CURRENT_LIMITS_JSON, obj.toString()).apply()
    }

    fun loadVoltageLimit(): Pair<String, String>? {
        val path = prefs.getString(KEY_VOLTAGE_PATH, null)?.takeIf { it.isNotBlank() } ?: return null
        val value = prefs.getString(KEY_VOLTAGE_VALUE, null)?.takeIf { it.isNotBlank() } ?: return null
        return path to value
    }

    fun saveVoltageLimit(path: String, value: String) {
        if (path.isBlank() || value.isBlank()) return
        prefs.edit()
            .putString(KEY_VOLTAGE_PATH, path)
            .putString(KEY_VOLTAGE_VALUE, value)
            .apply()
    }

    fun setRestrictionActive(active: Boolean) {
        prefs.edit().putBoolean(KEY_RESTRICTION_ACTIVE, active).apply()
    }

    fun isRestrictionActive(): Boolean = prefs.getBoolean(KEY_RESTRICTION_ACTIVE, false)

    fun saveWatchdogPid(pid: Int) {
        prefs.edit().putInt(KEY_WATCHDOG_PID, pid).apply()
    }

    fun loadWatchdogPid(): Int = prefs.getInt(KEY_WATCHDOG_PID, -1)

    fun clearWatchdogPid() {
        prefs.edit().remove(KEY_WATCHDOG_PID).apply()
    }

    companion object {
        private const val PREFS_NAME = "fluxcharge_kernel_originals"
        private const val KEY_CURRENT_LIMITS_JSON = "current_limits_json"
        private const val KEY_VOLTAGE_PATH = "voltage_path"
        private const val KEY_VOLTAGE_VALUE = "voltage_value"
        private const val KEY_RESTRICTION_ACTIVE = "restriction_active"
        private const val KEY_WATCHDOG_PID = "watchdog_pid"
    }
}
