[Русский](README.md) | **English**

<p align="center">
  <img src=".github/assets/icon.png" width="96" height="96" alt="FluxCharge" />
</p>

# FluxCharge

Smart Android battery charge limiter and health controller built with Kotlin and Jetpack Compose Material 3.

---

## Features

- **Charge Limit & Hysteresis**: `ChargePolicyEngine` and `ChargeController` pause and resume charging at configured thresholds.
- **Kernel Node Detection**: `KernelNodeDetector` and `KernelNodeParser` discover writable sysfs charging-control nodes.
- **Telemetry & Analytics**: `BatteryTelemetryReader` and `AnalyticsScreen` expose current, voltage, temperature, and charge level.
- **Smart Alarm (`SmartAlarmEvaluator`)**: schedules top-up charging ahead of alarm time.
- **Safety Watchdog (`SafetyWatchdogReceiver`)**: ensures charging can safely resume if anything goes wrong.
- **Multi-Backend Privileges**: supports **Root**, **Shizuku**, and local **Wireless ADB** (`PrivilegeManager`, `RootTaskMonitorService`, `ShizukuShellService`, `AdbShellExecutor`).
- **Quick Controls & Backup**: `QuickSettingsTileService` and `SettingsBackupSerializer`.
- **Material 3 UI**: `Home`, `Analytics`, and `Settings` screens with floating pill navigation and spring animations.

---

## Structure

```text
FluxCharge/
├── app/src/main/java/dev/shelt33r/fluxcharge/
│   ├── data/                 # Preferences, repository, backup serializer
│   ├── domain/               # Charge policy, node parser, SmartAlarm
│   ├── system/               # ChargeController, telemetry, Watchdog, Root/Shizuku/ADB
│   └── ui/                   # Jetpack Compose Material 3 (Home, Analytics, Settings)
├── app/src/test/             # JVM unit tests
├── .github/workflows/
│   └── build-android.yml
├── SPEC.md
├── README.md                 # Documentation (RU)
└── README.en.md              # Documentation (EN)
```

---

## Build & Tests

Requires **JDK 17** and **Android SDK Platform 35**.

```sh
./gradlew testDebugUnitTest assembleRelease
```

CI (`.github/workflows/build-android.yml`) runs on `workflow_dispatch` or `v*` tags and produces `FluxCharge-<versionName>-<short_sha>.apk` (artifact: `FluxCharge-<versionName>-<short_sha>-apk`).
