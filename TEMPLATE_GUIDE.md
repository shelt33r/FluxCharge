# shelt33rAndroidTemplate — Быстрый старт за 2 минуты

Универсальный шаблон Android-приложения (Kotlin 2.1.0, Jetpack Compose Material 3 BOM `2025.02.00`, DataStore `1.1.2`, AppCompat `1.7.0`, `minSdk = 28`, `targetSdk = 35`, `compileSdk = 35`), объединяющий лучшие модули из **PulseDSP** и **FluxDisplay**.

## Что внутри

- **Дизайн-система (`ui/theme/`, `ui/components/`)**:
  - Тёмная графитовая палитра + режим чистого **OLED `#000000`** с тонкими рамками (`oledCardBorder`).
  - Вариативные шрифты (Nunito + Quicksand, Google Sans Flex, Inter, Onest) и табличные моноширинные цифры (`TechMonoStyle` с `fontFeatureSettings = "tnum"`).
  - `BackdropGenerator`: генерация статичного размытого фона (`160×160` StackBlur в `Dispatchers.Default`) один раз при смене состояния.
  - `FloatingPillNavBar`: плавающий нижний капсульный таб-бар с 3 вкладками («Главная», «Обзор», «Настройки»).
  - `TemplateTopBar`: минималистичные капсульные бейджи в шапке экрана.
  - `SpringMotion`: 120 FPS пружинные анимации и `rememberScreenAwareTick` с автоматической паузой при уходе приложения в фон и `ACTION_SCREEN_OFF`.
  - Локализация RU/EN (`locales_config.xml`), автоопределение языка при первом запуске и экспорт/импорт настроек в JSON (`SettingsBackupSerializer`).
- **Системные модули (`dev.shelt33r.template.system`)**:
  - `PrivilegeManager`: автоматический выбор и выполнение команд через **Root (`libsu 6.0.0`)** → **Shizuku (`13.1.5` + `HiddenApiBypass 6.1`)** → **локальный ADB TCP/IP (`AdbShellExecutor`)** → **Standard**.
  - `ForegroundAppTracker`: отслеживание активного приложения без `AccessibilityService` через `TaskStackListener` (`IActivityTaskManager`) с фолбэком на `UsageStatsManager` (400 мс) и полной паузой при `ACTION_SCREEN_OFF`.
  - `DisplayMatrixDetector`: определение типа матрицы (`LTPO / VRR`, `Adaptive Sync`, `Fixed`) и поддерживаемых частот экрана.
  - `QuickSettingsTileService`: шаблон плитки для шторки уведомлений.
- **Опциональный C++17 модуль (`NativeCore/` + `app/src/main/cpp/`)**:
  - `CMake 3.22.1`, `NDK 27.1.12297006`, `-std=c++17 -Wall -Wextra -Werror`, ABI `arm64-v8a` и `armeabi-v7a`.
  - Standalone unit-тесты `NativeCore/tests/test_native_core.cpp`.
- **CI/CD (`.github/workflows/build-android.yml`)**:
  - Автоматический запуск C++17 тестов (если есть `NativeCore/`), `./gradlew testDebugUnitTest assembleRelease` и публикация версионированного APK.

---

## Как развернуть новый проект за 2 минуты

### 1. Скопируйте шаблон
Скопируйте папку `shelt33rAndroidTemplate` и задайте имя нового проекта в `settings.gradle.kts`:
```kotlin
rootProject.name = "MyNewApp"
```

### 2. Переименуйте пакет (`namespace` и `applicationId`)
Выполните поиск и замену по проекту:
- `dev.shelt33r.template` → `dev.shelt33r.mynewapp`
- `dev_shelt33r_template` → `dev_shelt33r_mynewapp` (в `app/src/main/cpp/TemplateJni.cpp`, если оставляете C++)
- Переименуйте папки пакетов:
  - `app/src/main/java/dev/shelt33r/template`
  - `app/src/main/aidl/dev/shelt33r/template`
  - `app/src/test/java/dev/shelt33r/template`
- Обновите `app_name` в `app/src/main/res/values/strings.xml` и `values-ru/strings.xml`.
- В `app/build.gradle.kts` обновите префикс APK (`archivesName.set(...)`) и при необходимости переменные окружения для подписи (`TEMPLATE_KEYSTORE_*`).

> `ShizukuProvider` в `AndroidManifest.xml` использует `${applicationId}.shizuku`, поэтому менять `authorities` вручную не нужно.

### 3. Включение или удаление C++17 модуля (`NativeCore`)
- **Чтобы полностью отключить C++17 / NDK** (чистый Kotlin-проект): просто удалите папку `NativeCore/` (или замените `val enableNativeCore = ...` на `val enableNativeCore = false` в `app/build.gradle.kts`). `NativeBridge` автоматически перейдёт в безопасный режим без `UnsatisfiedLinkError`, а GitHub Actions пропустит шаг C++ тестов.
- **Чтобы использовать C++17**: добавьте свою логику в `NativeCore/include` и `NativeCore/src`, пропишите новые `.cpp` файлы в `app/src/main/cpp/CMakeLists.txt` и добавьте методы в `TemplateJni.cpp` / `NativeBridge.kt`.

### 4. Локальная сборка и тесты
```powershell
# Проверка Kotlin unit-тестов и релизного APK
.\gradlew.bat testDebugUnitTest assembleRelease

# Если локально установлена другая версия NDK 27.x:
.\gradlew.bat testDebugUnitTest assembleRelease -PndkVersion=27.0.12077973
```
