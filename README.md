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
  <img src="https://img.shields.io/badge/ABI-arm64--v8a-555" alt="abi">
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

**SukiSU HUI** 是独立的 SukiSU 下游管理器。完整发行包包含配套 LKM 模块和安装组件：没有 Root 时可修补并导出镜像，
已有 Root 且引导加载程序已解锁时可确认安装到当前槽位。2.5.0 起把 **HCL Pro HUI 定制版**（Minecraft Java 版启动器）
合进了同一个 APK——两套框架各跑各的进程，点了就切过去，返回就回到管理器。

**SukiSU HUI** is an independent downstream SukiSU manager. The complete distribution includes matching LKM modules
and an installer. It can export a patched image without Root, or install to the current slot after confirmation on an already-rooted device with an unlocked bootloader. Since 2.5.0
the **HCL Pro HUI edition** (a Minecraft Java launcher) ships in the same APK — each framework has its
own process, tap to switch, press back to return.

管理器导航栏内置 **HUI Agent**，支持模型对话与项目工作区，无需 root，也无需安装独立应用。

**HUI Agent** is built into the manager's navigation bar. Model chat and project workspaces run without root or a separate app.

> 个人分支，非 SukiSU 官方发行版。刷写内核与模块均有风险，请先备份。
> Personal fork, not an official SukiSU release. Flashing kernels and modules carries risk — back up first.

## 预览 / Preview

| 管理器首页 | 超级用户 | 模块 | 启动器 |
|---|---|---|---|
| ![home](docs/screenshots/home.png) | ![superuser](docs/screenshots/superuser.png) | ![modules](docs/screenshots/modules.png) | ![hcl](docs/screenshots/hcl.png) |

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
