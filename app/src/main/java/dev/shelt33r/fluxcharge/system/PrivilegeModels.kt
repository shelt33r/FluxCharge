package dev.shelt33r.fluxcharge.system

import androidx.annotation.StringRes
import dev.shelt33r.fluxcharge.R

enum class PrivilegeMode {
    ROOT,
    SHIZUKU,
    ADB_LOCAL,
    STANDARD
}

data class PrivilegeState(
    val mode: PrivilegeMode = PrivilegeMode.STANDARD,
    val shizukuAvailable: Boolean = false,
    val shizukuPermissionGranted: Boolean = false,
    val rootGranted: Boolean = false,
    val adbConnected: Boolean = false,
    val adbPort: Int = AdbShellExecutor.DEFAULT_PORT,
    val writeSecureGranted: Boolean = false,
    @StringRes val statusDetailRes: Int = R.string.privilege_checking
)

data class ShellResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String
) {
    val isSuccess: Boolean get() = exitCode == 0
}
