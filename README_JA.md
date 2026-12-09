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

<h1 align="center">HUIJUI · 日本語</h1>

<p align="center">[简体中文](README_CN.md) · [繁體中文](README_TW.md) · [English](README_EN.md) · [日本語](README_JA.md) · [한국어](README_KO.md) · [Русский](README_RU.md)</p>

---

## これは何か

**HUIJUI**（パッケージ名 `com.sukisu.hui`）は SukiSU ベースの Android 用 root マネージャー UI です。
自身が root を提供するのではなく、すでに書き込まれた **SukiSU カーネル**（または LKM モジュール）に
接続して、スーパーユーザー権限・モジュール・カーネル拡張を管理します。

2.5.0 からは **HCL Pro HUI カスタム版**（Minecraft Java 版ランチャー）を同じ APK に統合しました。
2 つのフレームワークは別プロセスで動作し、ワンタップでマネージャーからランチャーへ、
戻ればマネージャーへ戻ります。

> 個人フォークであり、SukiSU 公式配布ではありません。カーネルやモジュールの書き込みは自己責任で、事前にバックアップしてください。

## 2 つのフレームワーク、1 つのアプリ

| | マネージャー（HUI） | ランチャー（HCL Pro HUI カスタム版） |
|---|---|---|
| プロセス | `com.sukisu.hui` | `com.sukisu.hui:hcl`（ゲーム用に `:jvm` も） |
| 役割 | root 付与、モジュール、カーネル拡張、テーマ、アシスタント | Minecraft Java 版インスタンス、JRE と描画バックエンド |
| root 必須 | はい（カーネルが無くても UI は閲覧可、機能は使用不可と明示） | いいえ、root 無しでも起動可能 |
| 技術 | Kotlin + Jetpack Compose（Miuix / Material の 2 シェル） | Java + 同梱 JRE 17/21 と LWJGL |

プロセスごとに初期化を分けています。`:hcl` 側ではマネージャーの WebUI 予熱・パッケージ監視・root 検出を
行わず、マネージャー側はランチャーの UI コードを一切読み込みません。

## 主な機能

### スーパーユーザー
- UID グループ単位の付与（グループ内は 1 回の承認で共有）
- 期限付き・回数制限付きの一時 root リース
- アプリごとの umount ポリシーで、検出系アプリにマウント痕跡を見せない

### モジュール
- 内蔵リポジトリまたはローカル zip からインストール（サイズと SHA-256 を検証）
- 常用 84 モジュールのオフラインカタログを同梱、通信なしでも閲覧可能
- ホットフラッシュ：変更内容に応じて最小の再起動段階（アプリ / SystemUI / Framework / 全体）を提示

### カーネル拡張
- **SuSFS**：隠しパス、マウント、ログ、バージョン偽装
- **KPM**：カーネルモジュールのロードと boot イメージのパッチ
- 隠蔽状態ページ：カーネルの実戻り値 5 項目を 0–5 の進捗で表示

### インターフェース
- **Miuix** と **Material** の 2 シェルをいつでも切り替え、状態は個別に保持
- テーマストア：閲覧・ダウンロード・取り込み（外観 / アダプティブ / ホーム状態の各形式）
- カードの 3D 傾き、スイープ光、ホームの星屑パーティクル（すべてカード内に描画）
- モーションは 3 段階、低スペック端末ではオフにできます

### H123 アシスタント
- 会話形式でデバイス状態の確認、モジュール検索、確認済み操作の実行
- 添付：画像 100 MB、ファイル 500 MB まで（自前エンドポイントなら無制限）
- 同梱の中継サーバーとモデル、または任意の OpenAI 互換エンドポイントを利用可能
- 権限は実際の検出結果で段階分け（チャットのみ / Shizuku / Root）

### 環境セルフチェック
33 項目（root 取得元、SELinux、Zygisk、LSPosed、マウント痕跡、エミュレータ特徴など）を検査し、
4 段階で評価と対処案を提示します。「安全そうに見えるだけ」の緑表示はしません。

## スクリーンショット

| ホーム | ホーム（カード） | スーパーユーザー | モジュール |
|---|---|---|---|
| ![home](docs/screenshots/home.png) | ![cards](docs/screenshots/home-cards.png) | ![superuser](docs/screenshots/superuser.png) | ![modules](docs/screenshots/modules.png) |

| 設定 | H123 アシスタント | ランチャー | ランチャー設定 |
|---|---|---|---|
| ![settings](docs/screenshots/settings.png) | ![assistant](docs/screenshots/assistant.png) | ![hcl](docs/screenshots/hcl.png) | ![hcl-game](docs/screenshots/hcl-game.png) |

## インストール

1. カーネルが SukiSU に対応していることを確認（または LKM モジュールを用意）
2. APK をインストール（約 200 MB、ランチャーの JRE とネイティブライブラリを同梱）
3. アプリを開き、画面の指示に従ってカーネル側の付与を完了
4. カーネルモジュールが必要なら、カーネルモジュール画面で `kernelsu.ko` を読み込む
5. Minecraft を遊ぶには：ホームを下へスクロールし Minecraft カードから起動（Java 17/21 同梱）

初回はゲームアセットのダウンロードに通信が必要です。Java 8 ランタイム（旧バージョン MC 用）は
ランチャーの「設定 → 実行環境」で一度インストールしてください。

## ソースからビルド

```bash
# 1) ランチャーのネイティブ + JRE アセットを取得（約 204 MB、リポジトリには含めません）
./scripts/fetch-hcl-assets.sh

# 2) .so を 16 KB ページ境界に揃える（Android 15 以降の要件）
./scripts/ci-align-native.sh

# 3) ビルド：-Phcl でサポートモジュール、-PhclApp でランチャーを同梱
cd manager
./gradlew :app:assembleDebug -Phcl=true -PhclApp=true -Phui.skipNative=true
```

ランチャーを含めない素のマネージャーを作る場合は `-P` 引数を外してください。

## コミュニティ

- チャンネル：https://t.me/HuiJuiSU
- グループ：https://t.me/Huijuiforge
- 作者：https://github.com/huijui123neo

## License

`LICENSE` を参照。カーネルと上流コンポーネントはそれぞれのライセンスに従います。
