<p align="center">
  <a href="README.md">English</a> | <b>Русский</b>
</p>

# FluxCharge
![FluxCharge](.github/assets/header.png)

Умный ограничитель заряда, контроллер Bypass-зарядки и телеметрии здоровья аккумулятора для Android на Kotlin и Jetpack Compose Material 3.

[![Latest Release](https://img.shields.io/github/v/release/shelt33r/FluxCharge?label=release)](https://github.com/shelt33r/FluxCharge/releases/latest)
![Platform](https://img.shields.io/badge/platform-Android%209%2B-3DDC84)
![Stack](https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20M3-7F52FF)

---

## Возможности

- **Ограничение заряда и гистерезис**: `ChargePolicyEngine` и `ChargeController` приостанавливают и возобновляют зарядку по заданным порогам, с авто-переприменением при сбросе узлов ядром.
- **Лимиты тока и напряжения**: `Current Limiter` применяет лимит ко всем записываемым `CURRENT_LIMIT`-узлам (с сохранением и откатом исходных значений для каждого), `Voltage Limiter` ограничивает потолок в безопасном диапазоне `3900–4450 мВ` (авто `mV`/`µV`). Регулировка обоих лимитов доступна только при отключённой зарядке.
- **Автоопределение и проверка kernel-нод**: `KernelNodeDetector` и `KernelNodeParser` поддерживают узлы Qualcomm, MediaTek, Samsung, Pixel, OnePlus/Oppo/Realme, Huawei/Honor и Asus через shell-glob по `/sys/class/power_supply/*/*`, `/sys/devices/platform/charger/*`, `/sys/devices/platform/mt_charger/*` и `/proc/mtk_battery_cmd/*`, с `chmod 644` для `0444`-узлов. В настройках доступны ручной выбор переключателя (со сбросом предыдущего) и авто-тест всех переключателей (`Verify ALL`, по 3 сек на узел).
- **Bypass Charging**: ручной режим, `Game Bypass` (выключен по умолчанию; трекер автоматически останавливается и скрывается при отключении) и `Thermal Bypass` (выключен по умолчанию, порог `45 °C`).
- **Телеметрия и аналитика**: потокобезопасный `BatteryTelemetryReader` (с fallback на `BATTERY_PROPERTY_CURRENT_AVERAGE`) и экран `AnalyticsScreen` отображают ток, мощность, напряжение, температуру и уровень заряда. Умный опрос: `2 сек` при открытом экране, `15 сек` в фоне на зарядке, сон в фоне без кабеля.
- **Честные статусы в UI**: предупреждения, если не выдан `Root` или отсутствуют записываемые узлы управления зарядкой, током или напряжением.
- **Умный будильник (`SmartAlarmEvaluator`)**: дозаряжает устройство к запланированному времени.
- **Надёжный автозапуск и работа в фоне**: `BootReceiver` (`BOOT_COMPLETED`, `QUICKBOOT_POWERON`, `MY_PACKAGE_REPLACED`) запускает `ChargeMonitorService` (foreground-служба `specialUse` на Android 14+, с in-process fallback для Android 12–15) и сразу применяет лимиты после перезагрузки или обновления. Включён запрос режима **«Без ограничений»** (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) и его статус в настройках.
- **Защитный сторожевой механизм (`SafetyWatchdogReceiver` + `WatchdogHeartbeatManager`)**: сбрасывает переключатели зарядки и сохранённые лимиты тока/напряжения при Direct Boot (`LOCKED_BOOT_COMPLETED`) и выключении, а также следит через root dead-man's-switch во время активных ограничений.
- **Сессии зарядки и адаптивные политики**: `ChargingSessionTracker` сохраняет завершённые сессии при отключении кабеля; доступны адаптивные профили источников питания (AC/USB/Wireless), нижний порог безопасности в Bypass и тихое уведомление активной политики (`PolicyNotificationManager`).
- **Мастер первичной настройки и привилегии**: `SetupScreen` при первом запуске для подключения **Root** (с напоминанием о полном перезапуске приложения после выдачи прав), **Shizuku** или локального **Wireless ADB** (`PrivilegeManager`, `RootTaskMonitorService`, `ShizukuShellService`, `AdbShellExecutor`).
- **Быстрое управление и бэкап**: плитка `QuickSettingsTileService` и экспорт/импорт настроек (`SettingsBackupSerializer`).
- **Интерфейс Material 3**: экраны `Setup`, `Home`, `Analytics`, `Settings` с плавающей панелью навигации, ползунками с `draft`-стейтом и spring-анимациями.

---

## Структура

```text
FluxCharge/
├── app/src/main/java/dev/shelt33r/fluxcharge/
│   ├── data/                 # Настройки, репозиторий, резервные копии
│   ├── domain/               # Политики заряда, парсер нод, SmartAlarm
│   ├── system/               # ChargeController, BootReceiver, ChargeMonitorService, Watchdog, Root/Shizuku/ADB
│   └── ui/                   # Jetpack Compose Material 3 (Setup, Home, Analytics, Settings)
├── app/src/test/             # JVM unit-тесты
├── .github/workflows/
│   └── build-android.yml
├── SPEC.md
├── README.md                 # Документация (EN)
└── README.ru.md              # Документация (RU)
```

---

## Сборка и тесты

Требуются **JDK 17** и **Android SDK Platform 35**.

```sh
./gradlew testDebugUnitTest assembleRelease
```

В CI (`.github/workflows/build-android.yml`) сборка запускается вручную (`workflow_dispatch`) или по тегу `v*`. Имя артефакта: `FluxCharge-<versionName>-<short_sha>-apk`.
