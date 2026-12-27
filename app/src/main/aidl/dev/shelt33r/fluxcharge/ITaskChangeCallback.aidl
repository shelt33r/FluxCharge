package dev.shelt33r.fluxcharge;

oneway interface ITaskChangeCallback {
    void onForegroundAppChanged(String packageName);
}
