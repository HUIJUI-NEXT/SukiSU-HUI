<p align="center">
  <img src="docs/assets/branding/hui-mascot-256.png" width="170" alt="HUI">
</p>

<h1 align="center">HUIJUI · 日本語</h1>

<p align="center">[简体中文](README_CN.md) · [繁體中文](README_TW.md) · [English](README_EN.md) · [日本語](README_JA.md) · [한국어](README_KO.md) · [Русский](README_RU.md)</p>

---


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


---

## 截图 / Screenshots

| 首页 Home | 导航 Navigation | 助手 Assistant |
|---|---|---|
| ![home](docs/screenshots/home.png) | ![nav](docs/screenshots/nav.png) | ![ai](docs/screenshots/ai.png) |

## License

见 `LICENSE` / See `LICENSE`. 内核与上游组件遵循其各自许可。
