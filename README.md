<p align="center">
  <img src="docs/assets/branding/hui-mascot-256.png" width="220" alt="HUI">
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

<h1 align="center">HUIJUI</h1>

<p align="center">
  基于 SukiSU 的 Android root 管理器 · 单 APK 双框架（HUI + HCL Pro HUI 定制版）
  <br>
  <sub>SukiSU-based Android root manager · two frameworks in one APK</sub>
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

**HUIJUI** 是 root 管理器的前端应用：不自己提供 root，而是连接已刷入设备的 SukiSU 内核（或 LKM 模块）
来管理超级用户、模块与内核扩展。2.5.0 起把 **HCL Pro HUI 定制版**（Minecraft Java 版启动器）
合进了同一个 APK——两套框架各跑各的进程，点了就切过去，返回就回到管理器。

**HUIJUI** is a front-end for kernel-level root: it does not provide root itself, it talks to an already
flashed SukiSU kernel (or LKM module) to manage superusers, modules and kernel extensions. Since 2.5.0
the **HCL Pro HUI edition** (a Minecraft Java launcher) ships in the same APK — each framework has its
own process, tap to switch, press back to return.

> 个人分支，非 SukiSU 官方发行版。刷写内核与模块均有风险，请先备份。
> Personal fork, not an official SukiSU release. Flashing kernels and modules carries risk — back up first.

## 预览 / Preview

| 管理器首页 | 超级用户 | H123 助手 | 启动器 |
|---|---|---|---|
| ![home](docs/screenshots/home.png) | ![superuser](docs/screenshots/superuser.png) | ![assistant](docs/screenshots/assistant.png) | ![hcl](docs/screenshots/hcl.png) |

完整截图、功能清单、安装与构建说明，请看各语言文档：

| 语言 | 文件 |
|---|---|
| 简体中文 | [README_CN.md](README_CN.md) |
| 繁體中文 | [README_TW.md](README_TW.md) |
| English | [README_EN.md](README_EN.md) |
| 日本語 | [README_JA.md](README_JA.md) |
| 한국어 | [README_KO.md](README_KO.md) |
| Русский | [README_RU.md](README_RU.md) |

## License

见 `LICENSE` / See `LICENSE`.
