# FluxCharge — Product & Technical Specification

**Application ID:** `dev.shelt33r.fluxcharge`  
**Platform:** Android (`minSdk 28`, `targetSdk 35`, `compileSdk 35`, JDK 17)  
**UI Stack:** Kotlin + Jetpack Compose Material 3

---

## 1. Goals & Architecture

FluxCharge is a smart Android battery charge limiter and health controller. It detects writable kernel power-supply nodes, enforces configurable charge limits and smart-alarm schedules, monitors live battery telemetry, and runs a safety watchdog to guarantee charging can resume cleanly.

```mermaid
flowchart LR
    Telem["BatteryTelemetryReader"] --> Policy["ChargePolicyEngine /\nSmartAlarmEvaluator"]
    Node["KernelNodeDetector /\nKernelNodeParser"] --> Ctrl["ChargeController"]
    Policy --> Ctrl
    Ctrl --> Priv["PrivilegeManager\n(Root / Shizuku / Wireless ADB)"]
    Watch["SafetyWatchdogReceiver"] --> Ctrl
```

---

## 2. Core Modules

- **Domain (`domain/`):**
  - `ChargePolicyEngine`: Decides when to pause/resume charging based on thresholds, hysteresis, and schedules.
  - `KernelNodeModels` & `KernelNodeParser`: Models and parsers for sysfs charging-control nodes.
  - `SmartAlarmEvaluator`: Coordinates top-up timing with scheduled alarms.
- **System (`system/`):**
  - `ChargeController` & `KernelNodeDetector`: Probes and toggles charging control nodes.
  - `BatteryTelemetryReader`: Reads current, voltage, temperature, and charge level.
  - `SafetyWatchdogReceiver`: Safety fallback ensuring charging is never left stuck off.
  - `ForegroundAppTracker`: Tracks foreground state where needed.
  - `PrivilegeManager` (`PrivilegeModels`), `RootTaskMonitorService`, `ShizukuShellService`, `AdbShellExecutor`, `AdbCryptoHelper`: Unified execution backend for Root, Shizuku, and local Wireless ADB.
  - `QuickSettingsTileService`: Quick Settings toggle.
- **Data (`data/`):**
  - `FluxChargeSettings`, `FluxChargePreferencesRepository`, `SettingsBackupSerializer`.
- **UI (`ui/`):**
  - Jetpack Compose Material 3 screens (`HomeScreen`, `AnalyticsScreen`, `SettingsScreen`) with `FloatingPillNavBar`, `SpringMotion`, `TemplateCards`, `TemplateTopBar`, and `BackdropGenerator`.

---

## 3. Testing & CI/CD

- **Tests:** JVM unit tests only (`./gradlew testDebugUnitTest`). No `androidTest` or emulator required.
- **Workflow:** `.github/workflows/build-android.yml`
  - **Triggers:** `workflow_dispatch` (optional `version_name`, `version_code`) and `push: tags: ['v*']`.
  - **Output File:** `FluxCharge-<versionName>-<short_sha>.apk`
  - **Artifact Name:** `FluxCharge-<versionName>-<short_sha>-apk`
  - **Release:** Automatic GitHub Release upload on `v*` tags via `softprops/action-gh-release@v2`.
