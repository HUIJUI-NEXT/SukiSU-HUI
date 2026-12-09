<p align="center">
  <img src="docs/assets/branding/hui-mascot-256.png" width="170" alt="HUI">
</p>

<h1 align="center">HUIJUI · English</h1>

<p align="center">[简体中文](README_CN.md) · [繁體中文](README_TW.md) · [English](README_EN.md) · [日本語](README_JA.md) · [한국어](README_KO.md) · [Русский](README_RU.md)</p>

---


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


---

## 截图 / Screenshots

| 首页 Home | 导航 Navigation | 助手 Assistant |
|---|---|---|
| ![home](docs/screenshots/home.png) | ![nav](docs/screenshots/nav.png) | ![ai](docs/screenshots/ai.png) |

## License

见 `LICENSE` / See `LICENSE`. 内核与上游组件遵循其各自许可。
