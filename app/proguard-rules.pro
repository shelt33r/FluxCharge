# FluxCharge ProGuard Rules

# Keep AIDL interfaces & stubs
-keep class dev.shelt33r.fluxcharge.IShizukuShellService** { *; }
-keep class dev.shelt33r.fluxcharge.ITaskChangeCallback** { *; }
-keep class dev.shelt33r.fluxcharge.IRootTaskMonitor** { *; }

# Keep privileged services & receivers
-keep class dev.shelt33r.fluxcharge.system.ShizukuShellService { *; }
-keep class dev.shelt33r.fluxcharge.system.RootTaskMonitorService { *; }
-keep class dev.shelt33r.fluxcharge.system.SafetyWatchdogReceiver { *; }

# Keep TaskStackListener subclasses & hidden API stubs
-keep class * extends android.app.TaskStackListener { *; }
-keep class android.app.ITaskStackListener** { *; }
-keep class android.app.IActivityTaskManager** { *; }
-keep class android.os.ServiceManager { *; }
