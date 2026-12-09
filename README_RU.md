<p align="center">
  <img src="docs/assets/branding/hui-mascot-256.png" width="170" alt="HUI">
</p>


<p align="center">
  <a href="https://github.com/HUIJUI-NEXT/SukiSU-HUI/releases/latest"><img src="https://img.shields.io/github/v/release/HUIJUI-NEXT/SukiSU-HUI?label=release&color=6ee7ff" alt="release"></a>
  <a href="https://github.com/HUIJUI-NEXT/SukiSU-HUI/actions/workflows/build-manager.yml"><img src="https://img.shields.io/github/actions/workflow/status/HUIJUI-NEXT/SukiSU-HUI/build-manager.yml?label=build" alt="build"></a>
  <a href="https://github.com/HUIJUI-NEXT/SukiSU-HUI/releases"><img src="https://img.shields.io/github/downloads/HUIJUI-NEXT/SukiSU-HUI/total?label=downloads" alt="downloads"></a>
  <a href="https://github.com/HUIJUI-NEXT/SukiSU-HUI/stargazers"><img src="https://img.shields.io/github/stars/HUIJUI-NEXT/SukiSU-HUI?style=flat" alt="stars"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/HUIJUI-NEXT/SukiSU-HUI" alt="license"></a>
  <br>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?logo=android&logoColor=white" alt="android">
  <img src="https://img.shields.io/badge/ABI-arm64--v8a%20%7C%20x86__64-555" alt="abi">
  <img src="https://img.shields.io/badge/KMI-5.10%20~%206.18-8b5cf6" alt="kmi">
  <img src="https://img.shields.io/badge/page%20size-16%20KB-6ee7ff" alt="16kb">
</p>

<h1 align="center">HUIJUI · Русский</h1>

<p align="center">[简体中文](README_CN.md) · [繁體中文](README_TW.md) · [English](README_EN.md) · [日本語](README_JA.md) · [한국어](README_KO.md) · [Русский](README_RU.md)</p>

---

## Что это

**HUIJUI** (`com.sukisu.hui`) — интерфейс менеджера root для Android на базе SukiSU. Он сам не даёт root:
приложение подключается к уже прошитому ядру **SukiSU** (или к загруженному LKM-модулю) и управляет
правами суперпользователя, установкой модулей и расширениями ядра.

Начиная с 2.5.0 в тот же APK встроен **HCL Pro HUI edition** — лаунчер Minecraft Java Edition.
Два фреймворка работают в разных процессах: одно нажатие переключает менеджер на лаунчер,
кнопка «назад» возвращает в менеджер.

> Это личный форк, а не официальный релиз SukiSU. Прошивка ядер и модулей сопряжена с риском — сначала сделайте резервную копию.

## Два фреймворка, одно приложение

| | Менеджер (HUI) | Лаунчер (HCL Pro HUI edition) |
|---|---|---|
| Процесс | `com.sukisu.hui` | `com.sukisu.hui:hcl` (плюс `:jvm` для игры) |
| Задачи | выдача root, модули, расширения ядра, темы, ассистент | экземпляры Minecraft Java, JRE и графические бэкенды |
| Нужен root | Да (без ядра интерфейс доступен, функции помечены как недоступные) | Нет, игра запускается без root |
| Стек | Kotlin + Jetpack Compose (оболочки Miuix и Material) | Java + встроенные JRE 17/21 и LWJGL |

Инициализация разделена по процессам: в `:hcl` не выполняется прогрев WebUI менеджера, слежение за
пакетами и определение root; процесс менеджера не загружает код интерфейса лаунчера.

## Возможности

### Суперпользователь
- Выдача по группам UID — одно подтверждение на всю группу
- Временные аренды root с ограничением по времени и количеству запусков
- Политика umount для каждого приложения, чтобы приложения-детекторы не видели следов монтирования

### Модули
- Установка из встроенного репозитория или локального zip с проверкой размера и SHA-256
- Офлайн-каталог из 84 популярных модулей — работает без сети
- Горячая установка: после установки приложение сообщает минимальный уровень перезагрузки
  (приложение / SystemUI / Framework / полная)

### Расширения ядра
- **SuSFS**: скрытие путей, монтирований, логов и подмена версии
- **KPM**: загрузка модулей ядра и патчинг boot-образа
- Страница скрытности: пять реальных значений из ядра по шкале 0–5 — видно, какой слой действительно работает

### Интерфейс
- Оболочки **Miuix** и **Material**, переключение в любой момент, каждая помнит своё состояние
- Магазин тем: просмотр, загрузка, импорт пакетов (внешний вид / адаптивный / состояния главной)
- 3D-наклон карточек, блики, звёздная пыль на главной — всё рисуется внутри карточек
- Три уровня анимации, на слабых устройствах можно отключить

### Ассистент H123
- Диалоговый помощник: состояние устройства, поиск модулей, выполнение подтверждённых действий
- Вложения: изображения до 100 МБ, файлы до 500 МБ (без ограничений со своей точкой доступа)
- Встроенный релей и модель, либо любой OpenAI-совместимый эндпоинт
- Права определяются реальной проверкой: только чат / Shizuku / Root

### Проверка окружения
33 проверки (источник root, SELinux, Zygisk, LSPosed, следы монтирования, признаки эмулятора…)
с оценкой по четырём уровням и конкретными советами — без фальшивых «зелёных» статусов.

## Скриншоты

| Главная | Главная (карточки) | Суперпользователь | Модули |
|---|---|---|---|
| ![home](docs/screenshots/home.png) | ![cards](docs/screenshots/home-cards.png) | ![superuser](docs/screenshots/superuser.png) | ![modules](docs/screenshots/modules.png) |

| Настройки | Ассистент H123 | Лаунчер | Настройки игры |
|---|---|---|---|
| ![settings](docs/screenshots/settings.png) | ![assistant](docs/screenshots/assistant.png) | ![hcl](docs/screenshots/hcl.png) | ![hcl-game](docs/screenshots/hcl-game.png) |

## Установка

1. Убедитесь, что ядро поддерживает SukiSU (или подготовьте LKM-модуль)
2. Установите APK (~200 МБ, JRE и нативные библиотеки лаунчера уже внутри)
3. Откройте приложение и завершите выдачу прав на стороне ядра
4. Если нужны функции ядра, загрузите `kernelsu.ko` на странице модулей ядра
5. Для Minecraft: прокрутите главную до карточки Minecraft; Java 17/21 уже установлена

Ресурсы игры скачиваются при первом запуске. Java 8 (для старых версий MC) нужно один раз
установить в лаунчере: «Настройки → Среда выполнения».

## Сборка из исходников

```bash
# 1) Загрузить нативные библиотеки и JRE лаунчера (~204 МБ, в репозиторий не входят)
./scripts/fetch-hcl-assets.sh

# 2) Выровнять все .so по страницам 16 КБ (требование Android 15+)
./scripts/ci-align-native.sh

# 3) Сборка: -Phcl подключает вспомогательные модули, -PhclApp встраивает лаунчер
cd manager
./gradlew :app:assembleDebug -Phcl=true -PhclApp=true -Phui.skipNative=true
```

Чтобы собрать только менеджер без лаунчера, уберите оба флага `-P`.

## Сообщество

- Канал: https://t.me/HuiJuiSU
- Группа: https://t.me/Huijuiforge
- Автор: https://github.com/huijui123neo

## License

См. `LICENSE`. Ядро и upstream-компоненты распространяются по своим лицензиям.
