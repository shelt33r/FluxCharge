**English** | [Русский](README.ru.md)

# FluxCharge
![FluxCharge](.github/assets/header.png)

Smart Android battery charge limiter and health controller built with Kotlin and Jetpack Compose Material 3.

---

## Features

- **Charge Limit & Hysteresis**: `ChargePolicyEngine` and `ChargeController` pause and resume charging at configured thresholds, with automatic drift re-apply if the kernel resets a node.
- **Current & Voltage Limiters**: `Current Limiter` writes to all writable `CURRENT_LIMIT` nodes (with per-node backup and restore); `Voltage Limiter` caps max charging voltage within `3900–4450 mV` (auto `mV`/`µV`). Both limiters are editable only while unplugged.
- **Multi-Vendor Node Detection & Verification**: `KernelNodeDetector` and `KernelNodeParser` cover Qualcomm, MediaTek, Samsung, Pixel, OnePlus/Oppo/Realme, Huawei/Honor, and Asus using symlink-safe shell globbing across `/sys/class/power_supply/*/*`, `/sys/devices/platform/charger/*`, `/sys/devices/platform/mt_charger/*`, and `/proc/mtk_battery_cmd/*`, with `chmod 644` unlocking for `0444` sysfs nodes. Settings support manual switch selection (restoring the previous node) and a **Verify ALL** test (3s per writable switch).
- **Bypass Charging**: Manual bypass, `Game Bypass` (disabled by default; foreground tracker auto-stops and hides when turned off), and `Thermal Bypass` (disabled by default, `45 °C` default threshold).
- **Telemetry & Analytics**: thread-safe `BatteryTelemetryReader` (with fallback to `BATTERY_PROPERTY_CURRENT_AVERAGE`) and `AnalyticsScreen` expose current, power, voltage, temperature, and charge level. Smart polling runs every `2s` while visible, `15s` in background when plugged in, and sleeps when unplugged.
- **Honest UI Status**: displays warnings when Root is missing or no writable control/current/voltage node is available.
- **Smart Alarm (`SmartAlarmEvaluator`)**: schedules top-up charging ahead of alarm time.
- **Safety Watchdog (`SafetyWatchdogReceiver`)**: restores charging switches as well as saved current/voltage limits on boot, shutdown, and package replacement.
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
│   ├── system/               # ChargeController, telemetry, Watchdog, Root/Shizuku/ADB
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
