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

<h1 align="center">HUIJUI · 繁體中文</h1>

<p align="center">[简体中文](README_CN.md) · [繁體中文](README_TW.md) · [English](README_EN.md) · [日本語](README_JA.md) · [한국어](README_KO.md) · [Русский](README_RU.md)</p>

---

## 這是什麼

**HUIJUI**（套件名 `com.sukisu.hui`）是一個基於 SukiSU 的 Android root 管理器前端。它本身不提供 root，
而是連線到已經刷入裝置的 **SukiSU 核心**（或載入 LKM 模組）來管理超級使用者授權、模組安裝與核心擴充。

從 2.5.0 起，它把 **HCL Pro HUI 定製版**（Minecraft Java 版啟動器）合併進同一個 APK：
兩套框架跑在各自的行程裡，點一下就能從管理器切到啟動器，返回就回到管理器。

> 本專案是個人分支，不是 SukiSU 官方發行版。刷寫核心與模組都有風險，動手前請先備份。

## 兩套框架，一個應用程式

| | 管理器（HUI） | 啟動器（HCL Pro HUI 定製版） |
|---|---|---|
| 行程 | `com.sukisu.hui` | `com.sukisu.hui:hcl`（另有 `:jvm` 遊戲行程） |
| 職責 | root 授權、模組、核心擴充、主題、助理 | Minecraft Java 版實例管理、JRE 與渲染後端 |
| 需要 root | 是（沒有核心時介面仍可瀏覽，功能會明確標示不可用） | 否，未授權 root 也能啟動遊戲 |
| 技術棧 | Kotlin + Jetpack Compose（Miuix / Material 雙外殼） | Java + 內建 JRE 17/21 與 LWJGL |

兩個行程各自初始化：`:hcl` 行程不執行管理器的 WebUI 預熱、套件變更廣播與 root 偵測；
管理器行程也不會載入啟動器的任何介面程式碼。

## 核心功能

### 超級使用者
- 依 UID 群組授權，同群組應用程式共用一次授權
- 臨時 root 租約：限時、限次，到期自動回收
- 依應用程式設定 umount 策略，避免偵測類應用看到掛載痕跡

### 模組
- 從內建倉庫或本機 zip 安裝，附大小與 SHA-256 驗證
- 內建 84 個常用模組的離線目錄，斷網也能瀏覽
- 熱刷入：安裝後依變更類型給出最小重新啟動等級（應用程式 / SystemUI / Framework / 整機）

### 核心擴充
- **SuSFS**：隱藏路徑、掛載、日誌與版本偽裝
- **KPM**：核心模組載入與 boot 映像修補
- 隱藏狀態頁：五項核心回傳值的 0–5 進度，一眼看出哪一層真正生效

### 介面
- **Miuix** 與 **Material** 兩套外殼，隨時切換，各自記住狀態
- 主題商店：瀏覽、下載、匯入主題包，支援外觀 / 自適應 / 首頁狀態等多種格式
- 卡片 3D 傾斜、掃光、首頁星塵粒子與連線，全部限制在卡片內繪製
- 全域三檔動效門檻，低階機可以關閉

### H123 助理
- 對話式助理，能查裝置狀態、找模組、執行經確認的操作
- 附件：圖片最大 100 MB、檔案最大 500 MB；自備端點與金鑰時不限
- 內建中轉站與模型，也可換成自己的 OpenAI 相容端點
- 能力依實際偵測分級：僅聊天 / Shizuku / Root

### 環境自我檢查
33 項偵測（root 來源、SELinux、Zygisk、LSPosed、掛載痕跡、模擬器特徵等），
依結果給四檔評級與處置建議，不做「看起來很安全」的假綠燈。

## 螢幕截圖

| 首頁 | 首頁下半 | 超級使用者 | 模組 |
|---|---|---|---|
| ![home](docs/screenshots/home.png) | ![cards](docs/screenshots/home-cards.png) | ![superuser](docs/screenshots/superuser.png) | ![modules](docs/screenshots/modules.png) |

| 設定 | H123 助理 | 啟動器首頁 | 啟動器遊戲設定 |
|---|---|---|---|
| ![settings](docs/screenshots/settings.png) | ![assistant](docs/screenshots/assistant.png) | ![hcl](docs/screenshots/hcl.png) | ![hcl-game](docs/screenshots/hcl-game.png) |

## 安裝

1. 確認裝置核心支援 SukiSU（或準備載入 LKM 模組）
2. 安裝 APK（約 200 MB，已內建啟動器的 JRE 與原生函式庫）
3. 開啟應用程式，依提示完成核心端授權
4. 需要核心模組時，在核心模組頁載入對應的 `kernelsu.ko`
5. 想玩 Minecraft：首頁下滑到 Minecraft 卡片點進去，Java 17/21 已內建

首次使用 Minecraft 需要連網下載遊戲資源；Java 8 執行環境（舊版 MC 用）要進啟動器
「設定 → 執行環境」點一次安裝。

## 從原始碼建置

```bash
# 1) 取得啟動器的原生與 JRE 資產（約 204 MB，不入庫）
./scripts/fetch-hcl-assets.sh

# 2) 把 .so 統一為 16 KB 頁對齊（Android 15+ 的要求）
./scripts/ci-align-native.sh

# 3) 建置：-Phcl 拉起支援模組，-PhclApp 把啟動器編進同一個 APK
cd manager
./gradlew :app:assembleDebug -Phcl=true -PhclApp=true -Phui.skipNative=true
```

只要純管理器（不含啟動器）時，去掉這兩個 `-P` 參數即可。

## 社群

- 頻道：https://t.me/HuiJuiSU
- 群組：https://t.me/Huijuiforge
- 作者：https://github.com/huijui123neo

## License

見 `LICENSE`。核心與上游元件遵循其各自授權。
