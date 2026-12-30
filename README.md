<p align="center">
  <b>English</b> | <a href="README.ru.md">Русский</a>
</p>

# FluxCharge
![FluxCharge](.github/assets/header.png)

Smart Android battery charge limiter, bypass charging controller, and health telemetry app built with Kotlin and Jetpack Compose Material 3.

[![Latest Release](https://img.shields.io/github/v/release/shelt33r/FluxCharge?label=release)](https://github.com/shelt33r/FluxCharge/releases/latest)
![Platform](https://img.shields.io/badge/platform-Android%209%2B-3DDC84)
![Stack](https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20M3-7F52FF)

---

## Features

- **Charge Limit & Hysteresis**: `ChargePolicyEngine` and `ChargeController` pause and resume charging at configured thresholds, with automatic drift re-apply if the kernel resets a node.
- **Current & Voltage Limiters**: `Current Limiter` writes to all writable `CURRENT_LIMIT` nodes (with per-node backup and restore); `Voltage Limiter` caps max charging voltage within `3900–4450 mV` (auto `mV`/`µV`). Both limiters are editable only while unplugged.
- **Multi-Vendor Node Detection & Verification**: `KernelNodeDetector` and `KernelNodeParser` cover Qualcomm, MediaTek, Samsung, Pixel, OnePlus/Oppo/Realme, Huawei/Honor, and Asus using symlink-safe shell globbing across `/sys/class/power_supply/*/*`, `/sys/devices/platform/charger/*`, `/sys/devices/platform/mt_charger/*`, and `/proc/mtk_battery_cmd/*`, with `chmod 644` unlocking for `0444` sysfs nodes. Settings support manual switch selection (restoring the previous node) and a **Verify ALL** test (3s per writable switch).
- **Bypass Charging**: Manual bypass, `Game Bypass` (disabled by default; foreground tracker auto-stops and hides when turned off), and `Thermal Bypass` (disabled by default, `45 °C` default threshold).
- **Telemetry & Analytics**: thread-safe `BatteryTelemetryReader` (with fallback to `BATTERY_PROPERTY_CURRENT_AVERAGE`) and `AnalyticsScreen` expose current, power, voltage, temperature, and charge level. Smart polling runs every `2s` while visible, `15s` in background when plugged in, and sleeps when unplugged.
- **Honest UI Status**: displays warnings when Root is missing or no writable control/current/voltage node is available.
- **Smart Alarm (`SmartAlarmEvaluator`)**: schedules top-up charging ahead of alarm time.
- **Reliable Autostart & Background Persistence**: dedicated `BootReceiver` (`BOOT_COMPLETED`, `QUICKBOOT_POWERON`, `MY_PACKAGE_REPLACED`) starts `ChargeMonitorService` (foreground `specialUse` service on Android 14+, with Android 12–15 in-process fallback) and enforces limits immediately after reboot or app update. Includes a one-tap **Unrestricted battery** (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) prompt and status row in Settings.
- **Safety Watchdog (`SafetyWatchdogReceiver` + `WatchdogHeartbeatManager`)**: resets kernel charging switches and saved current/voltage limits during Direct Boot (`LOCKED_BOOT_COMPLETED`) and shutdown, plus a root dead-man's-switch watchdog while charging is restricted so the device can never stay stuck paused.
- **Charging Sessions & Adaptive Controls**: `ChargingSessionTracker` records completed sessions on unplug; optional adaptive source profiles (AC/USB/Wireless), low-battery bypass safety floor, and silent policy status notification (`PolicyNotificationManager`).
- **First-Launch Setup & Privileges**: `SetupScreen` guides connecting **Root** (noting a full app restart is required after granting), **Shizuku**, or local **Wireless ADB** (`PrivilegeManager`, `RootTaskMonitorService`, `ShizukuShellService`, `AdbShellExecutor`).
- **Quick Controls & Backup**: `QuickSettingsTileService` and `SettingsBackupSerializer`.
- **Material 3 UI**: `Setup`, `Home`, `Analytics`, and `Settings` screens with floating pill navigation, draft-state sliders, and spring animations.

---

## Structure

```text
FluxCharge/
├── app/src/main/java/dev/shelt33r/fluxcharge/
│   ├── data/                 # Preferences, repository, backup serializer
│   ├── domain/               # Charge policy, node parser, SmartAlarm
│   ├── system/               # ChargeController, BootReceiver, ChargeMonitorService, Watchdog, Root/Shizuku/ADB
│   └── ui/                   # Jetpack Compose Material 3 (Setup, Home, Analytics, Settings)
├── app/src/test/             # JVM unit tests
├── .github/workflows/
│   └── build-android.yml
├── SPEC.md
├── README.md                 # Documentation (EN)
└── README.ru.md              # Documentation (RU)
```

---

## Build & Tests

Requires **JDK 17** and **Android SDK Platform 35**.

```sh
./gradlew testDebugUnitTest assembleRelease
```

CI (`.github/workflows/build-android.yml`) runs on `workflow_dispatch` or `v*` tags and produces `FluxCharge-<versionName>-<short_sha>.apk` (artifact: `FluxCharge-<versionName>-<short_sha>-apk`).
