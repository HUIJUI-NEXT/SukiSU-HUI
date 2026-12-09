<p align="center">
  <img src="docs/assets/branding/hui-mascot-256.png" width="220" alt="HUI 形象">
</p>

# HUIJUI

一个基于 SukiSU 的 Android root 管理器分支，面向内核层 root（KernelSU / SukiSU 内核或 LKM 模块）。
包名 `com.sukisu.hui`，界面提供 Miuix 与 Material 两套外壳。

> 本项目是个人分支，不是 SukiSU 官方发行版。刷写内核与模块均有风险，请先备份。

<p align="center">
  <a href="https://t.me/HuiJuiSU">频道 Channel</a> ·
  <a href="https://t.me/Huijuiforge">群组 Group</a> ·
  <a href="https://github.com/huijui123neo">作者 Author</a>
</p>

---

## 中文（简体）

### 这是什么

HUIJUI 是 root 管理器的前端应用：它不自己提供 root，而是连接已经刷入设备的 SukiSU 内核（或加载 LKM 模块）来管理系统权限、模块与内核扩展。

没有对应内核时，应用仍可打开并浏览界面，但涉及权限和内核的功能会明确显示不可用，不会假装成功。

### 主要功能

- **超级用户管理**：按 UID 分组授权、临时 root 租约、按应用的 umount 策略
- **模块管理**：从内置仓库或本地 zip 安装，带大小与 SHA-256 校验
- **热刷入**：安装后按变更类型给出最小重启档位（应用 / SystemUI / Framework / 整机）
- **SuSFS**：隐藏路径、挂载、日志与版本伪装等配置
- **KPM**：内核模块加载与 boot 镜像补丁
- **主题商店**：浏览、下载、应用主题包，支持外观 / 自适应 / 首页状态多档格式
- **隐藏状态页**：一页看清哪些隐藏层真正生效
- **H123 助手**：可选的对话式助手，能查设备状态、找模块、执行经确认的操作

### 安装

1. 确认设备内核支持 SukiSU（或准备加载 LKM 模块）
2. 安装 APK
3. 打开应用，按提示完成内核侧授权
4. 需要内核模块时，在内核模块页加载对应的 `kernelsu.ko`

### 构建

```bash
cd manager
./gradlew :app:assembleDebug        # 完整构建（含 native）
./gradlew :app:assembleRelease      # 需要签名配置
```

本机（arm64 Android）可只编 JVM 半边做快速验证：

```bash
./gradlew :app:assembleDebug -Phui.skipNative=true
```

跳过的只是 CMake 部分，Kotlin、资源与打包仍然真实执行；`Natives` 相关的 JNI 调用在跳过后不可用。

### 目录

```
manager/          管理器应用（Kotlin + Compose）
manager/core/     设计系统：令牌、主题、组件、动效
manager/ai/       可选的助手模块
docs/             设计、动效、结构与治理记录
scripts/          结构、符号与健康度校验脚本
bot/              社区机器人（Telegram）
```

### 隐私

应用不收集使用数据。助手模块在你自行配置接口地址与密钥之前不会发出任何网络请求；密钥只保存在本机。

---

## 繁體中文（台灣）

### 這是什麼

HUIJUI 是 root 管理器的前端應用程式。它本身不提供 root，而是連接已刷入手機的 SukiSU 核心（或載入 LKM 模組）來管理系統權限、模組與核心擴充功能。

若裝置沒有對應核心，應用程式仍可開啟並瀏覽介面，但涉及權限與核心的功能會明確顯示為不可用，不會假裝成功。

### 主要功能

- **超級使用者管理**：依 UID 分組授權、臨時 root 租約、單一應用程式的 umount 策略
- **模組管理**：從內建倉庫或本機 zip 安裝，附大小與 SHA-256 驗證
- **熱刷入**：安裝後依變更類型建議最小重啟層級（應用程式 / SystemUI / Framework / 整機）
- **SuSFS**：隱藏路徑、掛載、日誌與版本偽裝等設定
- **KPM**：核心模組載入與 boot 映像補丁
- **主題商店**：瀏覽、下載、套用主題包
- **H123 助理**：可選的對話式助理，需自行設定服務端點與金鑰

### 安裝

1. 確認裝置核心支援 SukiSU，或準備載入 LKM 模組
2. 安裝 APK
3. 開啟應用程式並完成核心端授權
4. 需要核心模組時，於核心模組頁載入對應的 `kernelsu.ko`

### 建置

```bash
cd manager
./gradlew :app:assembleDebug
```

### 隱私

不收集使用資料。助理模組在你設定端點與金鑰之前不會發出任何網路請求，金鑰僅儲存在本機。

---

## English

### What this is

HUIJUI is the front end of a root manager. It does not provide root itself: it talks to a
SukiSU kernel already flashed on the device (or to a loaded LKM module) to manage permissions,
modules and kernel extensions.

Without that kernel the app still opens and lets you browse, but anything that touches
privileges or the kernel reports itself as unavailable instead of pretending to succeed.

### Features

- **Superuser**: per-UID grouping, temporary root leases, per-app umount policy
- **Modules**: install from the built-in repository or a local zip, verified by size and SHA-256
- **Hot install**: after installing, the smallest restart tier the change needs is named
  (app / SystemUI / Framework / full reboot)
- **SuSFS**: hidden paths, mounts, log and version spoofing
- **KPM**: kernel module loading and boot image patching
- **Theme store**: browse, download and apply theme packages
- **H123 assistant**: optional chat assistant; you supply the endpoint and key

### Install

1. Make sure the kernel supports SukiSU, or prepare an LKM module
2. Install the APK
3. Open the app and complete the kernel-side grant
4. For kernel modules, load the matching `kernelsu.ko` from the kernel modules page

### Build

```bash
cd manager
./gradlew :app:assembleDebug        # full build including native code
./gradlew :app:assembleRelease      # requires signing configuration
```

### Privacy

No usage data is collected. The assistant sends nothing until you configure an endpoint and key,
and the key stays on the device.

---

## 日本語

### これは何か

HUIJUI は root マネージャーのフロントエンドです。root 自体は提供せず、端末に導入済みの
SukiSU カーネル（または読み込まれた LKM モジュール）と通信して、権限・モジュール・
カーネル拡張を管理します。

対応カーネルがない場合でもアプリは起動して画面を閲覧できますが、権限やカーネルに関わる
機能は「利用不可」と明示され、成功したように見せることはありません。

### 主な機能

- **スーパーユーザー管理**: UID ごとのグループ化、一時 root リース、アプリ単位の umount 設定
- **モジュール管理**: 内蔵リポジトリまたはローカルの zip からインストール（サイズと SHA-256 を検証）
- **ホットインストール**: 変更内容に応じて必要な最小の再起動段階を提示
- **SuSFS**: パス・マウント・ログ・バージョンの隠蔽設定
- **KPM**: カーネルモジュールの読み込みと boot イメージのパッチ
- **テーマストア**: テーマパッケージの閲覧・取得・適用
- **H123 アシスタント**: 任意の対話機能。エンドポイントとキーは自分で設定します

### インストール

1. カーネルが SukiSU に対応していることを確認（または LKM モジュールを用意）
2. APK をインストール
3. アプリを開き、カーネル側の許可を完了
4. カーネルモジュールが必要な場合は、カーネルモジュール画面で `kernelsu.ko` を読み込む

### ビルド

```bash
cd manager
./gradlew :app:assembleDebug
```

### プライバシー

利用データは収集しません。アシスタントはエンドポイントとキーを設定するまで通信せず、
キーは端末内にのみ保存されます。

---

## 한국어

### 무엇인가

HUIJUI는 root 관리자의 프런트엔드입니다. root 자체를 제공하지 않고, 기기에 이미 설치된
SukiSU 커널(또는 로드된 LKM 모듈)과 통신하여 권한·모듈·커널 확장을 관리합니다.

해당 커널이 없어도 앱은 실행되어 화면을 둘러볼 수 있지만, 권한이나 커널과 관련된 기능은
사용할 수 없음으로 표시되며 성공한 것처럼 보이지 않습니다.

### 주요 기능

- **슈퍼유저 관리**: UID별 그룹화, 임시 root 리스, 앱별 umount 정책
- **모듈 관리**: 내장 저장소 또는 로컬 zip에서 설치(크기와 SHA-256 검증)
- **핫 설치**: 변경 종류에 따라 필요한 최소 재시작 단계를 안내
- **SuSFS**: 경로·마운트·로그·버전 은폐 설정
- **KPM**: 커널 모듈 로드와 boot 이미지 패치
- **테마 스토어**: 테마 패키지 탐색·다운로드·적용
- **H123 어시스턴트**: 선택형 대화 기능. 엔드포인트와 키는 직접 설정합니다

### 설치

1. 커널이 SukiSU를 지원하는지 확인(또는 LKM 모듈 준비)
2. APK 설치
3. 앱을 열고 커널 측 승인 완료
4. 커널 모듈이 필요하면 커널 모듈 화면에서 `kernelsu.ko`를 로드

### 빌드

```bash
cd manager
./gradlew :app:assembleDebug
```

### 개인정보

사용 데이터를 수집하지 않습니다. 어시스턴트는 엔드포인트와 키를 설정하기 전까지 통신하지 않으며,
키는 기기에만 저장됩니다.

---

## Русский

### Что это

HUIJUI — это клиент менеджера root. Он не даёт root сам по себе, а работает с уже
установленным в устройство ядром SukiSU (или загруженным модулем LKM), управляя правами,
модулями и расширениями ядра.

Без такого ядра приложение всё равно открывается и позволяет просматривать интерфейс, но всё,
что касается прав и ядра, честно помечается как недоступное, а не имитирует успех.

### Возможности

- **Суперпользователь**: группировка по UID, временные лицензии root, правила umount для приложений
- **Модули**: установка из встроенного репозитория или локального zip с проверкой размера и SHA-256
- **Горячая установка**: после установки указывается минимальный уровень перезапуска
- **SuSFS**: скрытие путей, монтирований, журналов и подмена версии
- **KPM**: загрузка модулей ядра и патч boot-образа
- **Магазин тем**: просмотр, загрузка и применение пакетов тем
- **Ассистент H123**: необязательный диалог; адрес и ключ задаёте сами

### Установка

1. Убедитесь, что ядро поддерживает SukiSU, или подготовьте модуль LKM
2. Установите APK
3. Откройте приложение и завершите выдачу прав на стороне ядра
4. Для модулей ядра загрузите соответствующий `kernelsu.ko` на странице модулей

### Сборка

```bash
cd manager
./gradlew :app:assembleDebug
```

### Конфиденциальность

Данные об использовании не собираются. Ассистент ничего не отправляет, пока вы не зададите
адрес и ключ; ключ хранится только на устройстве.

---

## 截图 / Screenshots

| 首页 | 隐藏状态 | 主题商店 |
|---|---|---|
| ![home](docs/screenshots/home.png) | ![hiding](docs/screenshots/hiding.png) | ![store](docs/screenshots/store.png) |

截图目录默认为 `docs/screenshots/`，文件名分别是 `home.png`、`hiding.png`、`store.png`。
发布前用真机截图替换即可。

## License

见 `LICENSE`。内核与上游组件遵循其各自许可。
