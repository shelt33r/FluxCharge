package dev.shelt33r.fluxcharge

import android.app.Application
import android.content.Context
import android.os.Build
import com.topjohnwu.superuser.Shell
import dev.shelt33r.fluxcharge.data.FluxChargePreferencesRepository
import dev.shelt33r.fluxcharge.system.ChargeController
import dev.shelt33r.fluxcharge.system.ForegroundAppTracker
import dev.shelt33r.fluxcharge.system.PrivilegeManager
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

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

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
        container = AppContainer(applicationContext, appScope)
        appScope.launch(Dispatchers.IO) {
            container.privilegeManager.refreshPrivileges()
            container.chargeController.scanNodesAndHealth()
            container.chargeController.startMonitoring()
        }
    }
}
