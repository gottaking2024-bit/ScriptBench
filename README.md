<div align="center">
  <img src="docs/media/scriptbench-icon.png" alt="Значок ScriptBench" width="104" height="104">
  <h1>ScriptBench</h1>
  <p>Редактор JavaScript и виджеты для Android 10 и новее.</p>
  <p>
    <a href="https://github.com/gottaking2024-bit/ScriptBench/releases/latest"><strong>Скачать APK</strong></a>
    · <a href="CHANGELOG.md">Что нового</a>
    · <a href="API_COMPATIBILITY.md">Совместимость со Scriptable</a>
  </p>
</div>

ScriptBench запускает JavaScript на QuickJS, хранит скрипты в локальной библиотеке и выводит их результат в виджеты на главном экране. Интерфейс доступен на русском и английском. Проект развивает совместимость с API Scriptable, включая `ListWidget`, `Request` и `FileManager`. [Таблица поддерживаемых API](API_COMPATIBILITY.md)

## Возможности

| Раздел | Что доступно |
| --- | --- |
| **Редактор** | Подсветка JavaScript, номера строк, автодополнение, поиск и замена, Prettier, консоль и переход к строке ошибки |
| **Библиотека** | Папки, избранное, поиск, импорт файлов `.js` и `.scriptable`, URL и меню «Поделиться», экспорт и резервные копии |
| **Виджеты** | Предпросмотр `ListWidget`, изменение размера на главном экране, отдельный скрипт и параметр для каждого экземпляра |
| **Автоматизация** | Расписание через WorkManager, ярлыки Android, ссылки `scriptbench://run` и запуск из Tasker |
| **Разрешения** | Проверка импортированного кода, отдельные разрешения скриптов, личные файлы и хранение секретов через Android Keystore |

## Интерфейс

<table>
  <thead>
    <tr>
      <th>Галерея скриптов</th>
      <th>Предпросмотр виджета в редакторе</th>
    </tr>
  </thead>
  <tbody>
    <tr>
      <td><img src="docs/media/gallery.png" alt="Галерея ScriptBench на Android" width="288"></td>
      <td><img src="docs/media/widget-preview.png" alt="Виджет Daily focus в предпросмотре ScriptBench" width="288"></td>
    </tr>
  </tbody>
</table>

## Быстрый старт

1. Скачайте и установите APK из [последнего релиза](https://github.com/gottaking2024-bit/ScriptBench/releases/latest).
2. Откройте галерею и добавьте готовый скрипт или нажмите **+**, чтобы создать свой.
3. Для вывода на главный экран добавьте виджет ScriptBench из меню лаунчера и выберите нужный скрипт.

В этом примере параметр экземпляра задаёт текст виджета.

```javascript
const widget = new ListWidget();
widget.backgroundColor = new Color("192c56");

const title = widget.addText(args.widgetParameter || "Привет, Android!");
title.font = Font.boldSystemFont(20);
title.textColor = Color.white();

Script.setWidget(widget);
if (config.runsInApp) await widget.presentSmall();
```

[Руководство по настройке виджетов и Tasker](docs/USAGE.md)

## Последний релиз

**0.1.3** исправляет автосохранение, обновление виджетов после правок, импорт при повороте экрана и чтение кодировок HTTPS-ответов. Проверки включают 29 автоматических тестов, из них 14 на эмуляторе Android 10. Через интерфейс также проверены импорт, поворот экрана, одобрение и запуск скрипта. [Релиз 0.1.3](https://github.com/gottaking2024-bit/ScriptBench/releases/tag/v0.1.3) · [Полный журнал изменений](CHANGELOG.md)

## Сборка из исходников

Откройте проект в Android Studio с JDK 17 или 21. Для сборки нужны Android SDK Platform 36, Build-Tools 36.0.0, NDK 27.2.12479018 и CMake 3.22.1. Android Studio настроит путь к SDK через `local.properties`. Для сборки из терминала его можно задать переменной `ANDROID_HOME`.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

APK поддерживает `arm64-v8a`, `armeabi-v7a` и `x86_64`. Для установки через ADB разрешите подключение на устройстве.

<details>
<summary>Модули проекта и команды тестирования</summary>

| Модуль | Назначение |
| --- | --- |
| `app` | Интерфейс Jetpack Compose, библиотека SQLite, разрешения, автоматизация и подключение виджетов к Android |
| `runtime` | QuickJS, JNI-мост, промисы, таймеры и слой совместимости Scriptable |
| `widget` | Измерение дерева ListWidget и рисование через Android Canvas |

```sh
node --test tests/*.test.cjs
# Linux, установлены C-компилятор и JDK 17+
./scripts/test-native.sh
./gradlew :app:testDebugUnitTest :app:lintDebug
./gradlew :app:connectedDebugAndroidTest :runtime:connectedDebugAndroidTest
```

Инструментальные тесты используют реальный QuickJS, SQLite, Android Keystore, Canvas и локальный HTTPS-сервер.

</details>

## Документация

- [Руководство пользователя](docs/USAGE.md) — скрипты, виджеты, автоматизация и резервные копии.
- [Совместимость со Scriptable](API_COMPATIBILITY.md) — API, альтернативы Android и ограничения.
- [План развития](ROADMAP.md) — дальнейшие этапы проекта.
- [Сообщить об ошибке](https://github.com/gottaking2024-bit/ScriptBench/issues/new) — укажите версию ScriptBench, модель устройства, версию Android и шаги для воспроизведения.

QuickJS и Prettier поставляются с лицензиями MIT. [QuickJS](runtime/src/main/cpp/quickjs/LICENSE) · [Prettier](app/src/main/assets/format/LICENSE) · [Справочник Scriptable](https://scriptable.app/docs/)
