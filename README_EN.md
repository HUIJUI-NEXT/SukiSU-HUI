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
  <img src="https://img.shields.io/badge/ABI-arm64--v8a-555" alt="abi">
  <img src="https://img.shields.io/badge/KMI-5.10%20~%206.18-8b5cf6" alt="kmi">
  <img src="https://img.shields.io/badge/page%20size-16%20KB-6ee7ff" alt="16kb">
</p>

<h1 align="center">HUIJUI · English</h1>

<p align="center">[简体中文](README_CN.md) · [繁體中文](README_TW.md) · [English](README_EN.md) · [日本語](README_JA.md) · [한국어](README_KO.md) · [Русский](README_RU.md)</p>

---

## What is this

**HUIJUI** (`com.sukisu.hui`) is a front-end for kernel-level root on Android. It does not provide
root by itself: it talks to a SukiSU kernel that is already flashed on the device (or an LKM module
loaded at boot) to manage superuser grants, module installation and kernel extensions.

Since 2.5.0 it also ships **HCL Pro HUI edition**, a Minecraft Java launcher, inside the same APK.
The two frameworks live in separate processes — tap once to switch from the manager to the launcher,
press back and you are in the manager again.

> Personal fork, not an official SukiSU release. Flashing kernels and modules carries risk — back up first.

## Two frameworks, one app

| | Manager (HUI) | Launcher (HCL Pro HUI edition) |
|---|---|---|
| Process | `com.sukisu.hui` | `com.sukisu.hui:hcl` (plus `:jvm` for the game) |
| Scope | root grants, modules, kernel extensions, themes, assistant | Minecraft Java instances, JRE and render backends |
| Needs root | Yes (UI still browsable without a kernel, features are marked unavailable) | No — the game launches without root |
| Stack | Kotlin + Jetpack Compose (Miuix and Material shells) | Java + bundled JRE 17/21 and LWJGL |

Initialisation is per-process: the `:hcl` process skips the manager's WebUI warm-up, package
broadcasts and root probing; the manager process never loads the launcher's UI code.

## Features

### Superuser
- Grant by UID group — one approval covers the whole group
- Temporary root leases with an expiry and a use counter
- Per-app umount policy, so detection-aware apps do not see the mount traces

### Modules
- Install from the built-in repository or a local zip, with size and SHA-256 verification
- 84 popular modules catalogued offline — browse even without a network
- Hot flashing: after install it tells you the smallest reboot tier needed (app / SystemUI / framework / full)

### Kernel extensions
- **SuSFS**: hidden paths, mounts, logs and version spoofing
- **KPM**: kernel module loading and boot image patching
- Hidden-surface page: five real kernel return values on a 0–5 scale, so you can see which layer actually took effect

### Interface
- **Miuix** and **Material** shells, switchable at any time, each remembering its own state
- Theme store: browse, download and import theme packages (appearance / adaptive / home-state formats)
- 3D card tilt, sweep highlights, starfield particles on the home screen — all drawn inside the cards
- Three motion levels; turn it down on low-end devices

### H123 assistant
- Conversational assistant that can read device state, find modules and run confirmed actions
- Attachments: images up to 100 MB, files up to 500 MB (unlimited with your own endpoint)
- Works with the bundled relay and model, or point it at any OpenAI-compatible endpoint
- Capability is probed, not assumed: chat-only / Shizuku / root

### Environment audit
33 checks (root source, SELinux, Zygisk, LSPosed, mount traces, emulator fingerprints…) graded into
four levels with concrete advice — no fake green lights.

## Screenshots

| Home | Home (cards) | Superuser | Modules |
|---|---|---|---|
| ![home](docs/screenshots/home.png) | ![cards](docs/screenshots/home-cards.png) | ![superuser](docs/screenshots/superuser.png) | ![modules](docs/screenshots/modules.png) |

| Settings | H123 assistant | Launcher | Launcher game settings |
|---|---|---|---|
| ![settings](docs/screenshots/settings.png) | ![assistant](docs/screenshots/assistant.png) | ![hcl](docs/screenshots/hcl.png) | ![hcl-game](docs/screenshots/hcl-game.png) |

## Architectures

The eight bundled kernel modules (android12-5.10 … android17-6.18) are **arm64-v8a only**.

x86_64 `.ko` builds are not available: the `ghcr.io/ylarod/ddk*` images used by CI ship
arm64 kernel headers only (`/opt/ddk/kdir-x64/<kmi>` does not exist). Covering x86_64
would require a self-built image with x86_64 headers. Real devices are essentially all
arm64, so this gap does not affect normal use.

## Install

1. Make sure the kernel supports SukiSU (or load the LKM module)
2. Install the APK (~200 MB, the launcher's JRE and native libraries are bundled)
3. Open the app and complete the kernel-side grant
4. Load `kernelsu.ko` on the kernel-module page if you need kernel features
5. For Minecraft: scroll the home screen to the Minecraft card; Java 17/21 is already installed

Game assets are downloaded on first run. The Java 8 runtime (needed by older MC versions) has to be
installed once from the launcher's **Settings → Runtime**.

## Build from source

```bash
# 1) Fetch the launcher's native + JRE assets (~204 MB, not committed)
./scripts/fetch-hcl-assets.sh

# 2) Align every .so to 16 KB pages (required by Android 15+)
./scripts/ci-align-native.sh

# 3) Build: -Phcl pulls in the support modules, -PhclApp bundles the launcher
cd manager
./gradlew :app:assembleDebug -Phcl=true -PhclApp=true -Phui.skipNative=true
```

Drop both `-P` flags to build the plain manager without the launcher.

## Community

- Channel: https://t.me/HuiJuiSU
- Group: https://t.me/Huijuiforge
- Author: https://github.com/huijui123neo

## License

See `LICENSE`. The kernel and upstream components follow their own licenses.
