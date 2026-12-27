package dev.shelt33r.fluxcharge;

interface IShizukuShellService {
    String[] exec(String command);
    int startDetached(String command);
    void destroy();
}
