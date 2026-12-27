**Русский** | [English](README.en.md)

<p align="center">
  <img src=".github/assets/icon.png" width="96" height="96" alt="FluxCharge" />
</p>

# FluxCharge

Умный ограничитель заряда и контроллер здоровья аккумулятора для Android на Kotlin и Jetpack Compose Material 3.

---

## Возможности

- **Ограничение заряда и гистерезис**: `ChargePolicyEngine` и `ChargeController` приостанавливают и возобновляют зарядку по заданным порогам.
- **Автоопределение kernel-нод**: `KernelNodeDetector` и `KernelNodeParser` находят доступные sysfs-ноды управления зарядкой.
- **Телеметрия и аналитика**: `BatteryTelemetryReader` и экран `AnalyticsScreen` отображают ток, напряжение, температуру и уровень заряда.
- **Умный будильник (`SmartAlarmEvaluator`)**: дозаряжает устройство к запланированному времени.
- **Защитный сторожевой механизм (`SafetyWatchdogReceiver`)**: гарантирует безопасное возвращение зарядки при сбоях.
- **Гибкие режимы привилегий**: работа через **Root**, **Shizuku** или локальный **Wireless ADB** (`PrivilegeManager`, `RootTaskMonitorService`, `ShizukuShellService`, `AdbShellExecutor`).
- **Быстрое управление и бэкап**: плитка `QuickSettingsTileService` и экспорт/импорт настроек (`SettingsBackupSerializer`).
- **Интерфейс Material 3**: экраны `Home`, `Analytics`, `Settings` с плавающей панелью навигации и spring-анимациями.

---

## Структура

```text
FluxCharge/
├── app/src/main/java/dev/shelt33r/fluxcharge/
│   ├── data/                 # Настройки, репозиторий, резервные копии
│   ├── domain/               # Политики заряда, парсер нод, SmartAlarm
│   ├── system/               # ChargeController, телеметрия, Watchdog, Root/Shizuku/ADB
│   └── ui/                   # Jetpack Compose Material 3 (Home, Analytics, Settings)
├── app/src/test/             # JVM unit-тесты
├── .github/workflows/
│   └── build-android.yml
├── SPEC.md
├── README.md                 # Документация (RU)
└── README.en.md              # Документация (EN)
```

---

## Сборка и тесты

Требуются **JDK 17** и **Android SDK Platform 35**.

```sh
./gradlew testDebugUnitTest assembleRelease
```

В CI (`.github/workflows/build-android.yml`) сборка запускается вручную (`workflow_dispatch`) или по тегу `v*`. Имя артефакта: `FluxCharge-<versionName>-<short_sha>-apk`.
