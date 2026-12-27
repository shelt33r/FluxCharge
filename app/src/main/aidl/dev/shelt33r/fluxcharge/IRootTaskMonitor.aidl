package dev.shelt33r.fluxcharge;

import dev.shelt33r.fluxcharge.ITaskChangeCallback;

interface IRootTaskMonitor {
    boolean startMonitoring(ITaskChangeCallback callback);
    void stopMonitoring();
    String getTopPackageName();
}
