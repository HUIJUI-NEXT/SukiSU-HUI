#!/usr/bin/env bash
# 把 README.md 里的多语言章节拆成独立文件，README.md 只留语言导航。
#
# 为什么要拆：GitHub 的 README 是一个页面，六种语言堆在一起时正文长达 300 行，
# 读者要滚很久才找到自己看得懂的部分；拆开后 README.md 只做入口，点语言即跳转。
set -euo pipefail

cd "$(dirname "$0")/.."

SRC=README.md
BACKUP=.README.multilang.bak
[ -f "$BACKUP" ] || cp -p "$SRC" "$BACKUP"

# 从备份里按行号取正文（行号基于拆分前的 297 行版本）
body() { sed -n "$1,$2p" "$BACKUP"; }

SWITCH='[简体中文](README_CN.md) · [繁體中文](README_TW.md) · [English](README_EN.md) · [日本語](README_JA.md) · [한국어](README_KO.md) · [Русский](README_RU.md)'

header() {
    cat <<EOF
<p align="center">
  <img src="docs/assets/branding/hui-mascot-256.png" width="170" alt="HUI">
</p>

<h1 align="center">HUIJUI · $1</h1>

<p align="center">$SWITCH</p>

---
EOF
}

footer() {
    cat <<'EOF'

---

## 截图 / Screenshots

| 首页 Home | 导航 Navigation | 助手 Assistant |
|---|---|---|
| ![home](docs/screenshots/home.png) | ![nav](docs/screenshots/nav.png) | ![ai](docs/screenshots/ai.png) |

## License

见 `LICENSE` / See `LICENSE`. 内核与上游组件遵循其各自许可。
EOF
}

emit() {
    local tag="$1" start="$2" end="$3" out="$4"
    { header "$tag"; echo; body "$start" "$end"; footer; } > "$out"
    echo "$out  $(wc -l < "$out") 行"
}

emit "简体中文"   21  78 README_CN.md
emit "繁體中文"   80 116 README_TW.md
emit "English"   118 160 README_EN.md
emit "日本語"    162 202 README_JA.md
emit "한국어"    204 243 README_KO.md
emit "Русский"   245 285 README_RU.md

# README.md 只保留导航
cat > "$SRC" <<EOF
<p align="center">
  <img src="docs/assets/branding/hui-mascot.png" width="220" alt="HUI">
</p>

<h1 align="center">HUIJUI</h1>

<p align="center">
  基于 SukiSU 的 Android root 管理器 · 单 APK 双框架（HUI + HCL Pro HUI 定制版）
</p>

<p align="center">
  <a href="README_CN.md"><b>简体中文</b></a> ·
  <a href="README_TW.md"><b>繁體中文</b></a> ·
  <a href="README_EN.md"><b>English</b></a> ·
  <a href="README_JA.md"><b>日本語</b></a> ·
  <a href="README_KO.md"><b>한국어</b></a> ·
  <a href="README_RU.md"><b>Русский</b></a>
</p>

<p align="center">
  <a href="https://t.me/HuiJuiSU">频道 Channel</a> ·
  <a href="https://t.me/Huijuiforge">群组 Group</a> ·
  <a href="https://github.com/huijui123neo">作者 Author</a>
</p>

---

## 这是什么 / What is this

**HUIJUI** 是 root 管理器的前端应用：不自己提供 root，而是连接已刷入设备的 SukiSU 内核（或 LKM 模块）来管理超级用户、模块与内核扩展。内置的 **HCL Pro HUI 定制版** 是合并进同一个 APK 的 Minecraft Java 版启动器，跑在独立的 `:hcl` 进程里，与管理器互不干扰。

**HUIJUI** is a front-end for kernel-level root: it does not provide root itself, it talks to an already flashed SukiSU kernel (or LKM module) to manage superusers, modules and kernel extensions. The bundled **HCL Pro HUI edition** is a Minecraft Java launcher merged into the same APK, running in its own \`:hcl\` process.

> 个人分支，非 SukiSU 官方发行版。刷写内核与模块均有风险，请先备份。
> Personal fork, not an official SukiSU release. Flashing kernels and modules carries risk — back up first.

---

## 语言 / Languages

| 语言 | 文件 |
|---|---|
| 简体中文 | [README_CN.md](README_CN.md) |
| 繁體中文 | [README_TW.md](README_TW.md) |
| English | [README_EN.md](README_EN.md) |
| 日本語 | [README_JA.md](README_JA.md) |
| 한국어 | [README_KO.md](README_KO.md) |
| Русский | [README_RU.md](README_RU.md) |
EOF

echo "README.md 已改为导航页"
