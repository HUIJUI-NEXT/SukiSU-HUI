<p align="center">
  <img src="docs/assets/branding/hui-mascot-256.png" width="170" alt="HUI">
</p>

<h1 align="center">HUIJUI · 繁體中文</h1>

<p align="center">[简体中文](README_CN.md) · [繁體中文](README_TW.md) · [English](README_EN.md) · [日本語](README_JA.md) · [한국어](README_KO.md) · [Русский](README_RU.md)</p>

---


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


---

## 截图 / Screenshots

| 首页 Home | 导航 Navigation | 助手 Assistant |
|---|---|---|
| ![home](docs/screenshots/home.png) | ![nav](docs/screenshots/nav.png) | ![ai](docs/screenshots/ai.png) |

## License

见 `LICENSE` / See `LICENSE`. 内核与上游组件遵循其各自许可。
