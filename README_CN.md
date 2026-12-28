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

<h1 align="center">HUIJUI · 简体中文</h1>

<p align="center">[简体中文](README_CN.md) · [繁體中文](README_TW.md) · [English](README_EN.md) · [日本語](README_JA.md) · [한국어](README_KO.md) · [Русский](README_RU.md)</p>

---

## 这是什么

**HUIJUI**（包名 `com.sukisu.hui`）是一个基于 SukiSU 的 Android root 管理器前端。它自己不提供 root，
而是连接已经刷入设备的 **SukiSU 内核**（或加载 LKM 模块）来管理超级用户授权、模块安装与内核扩展。

从 2.5.0 起，它还把 **HCL Pro HUI 定制版**（Minecraft Java 版启动器）合进了同一个 APK：
两套框架跑在各自的进程里，点一下就能从管理器切到启动器，返回就回到管理器。

> 本项目是个人分支，不是 SukiSU 官方发行版。刷写内核与模块都有风险，动手前先备份。

## 两套框架，一个应用

| | 管理器（HUI） | 启动器（HCL Pro HUI 定制版） |
|---|---|---|
| 进程 | `com.sukisu.hui` | `com.sukisu.hui:hcl`（+ `:jvm` 游戏进程） |
| 职责 | root 授权、模块、内核扩展、主题、HUI Agent | Minecraft Java 版实例管理、JRE 与渲染后端 |
| 依赖 root | 超级用户、模块等管理功能需要；HUI Agent 无需 root | 否，未授权 root 也能启动游戏 |
| 技术栈 | Kotlin + Jetpack Compose（Miuix / Material 双壳） | Java + 自带的 JRE 17/21 与 LWJGL |

两个进程各自初始化：`:hcl` 进程里不跑管理器的 WebUI 预热、包变化广播与 root 探测，
管理器进程里也不加载启动器的任何界面代码。

## 核心功能

### 超级用户
- 按 UID 分组授权，同组应用共享一次授权
- 临时 root 租约：限时、限次数，到期自动回收
- 按应用的 umount 策略，避免检测类应用看到挂载痕迹

### 模块
- 从内置仓库或本地 zip 安装，带大小与 SHA-256 校验
- 内置 84 个常用模块的离线目录，断网也能浏览
- 热刷入：安装后按改动类型给出最小重启档位（应用 / SystemUI / Framework / 整机）

### 内核扩展
- **SuSFS**：隐藏路径、挂载、日志与版本伪装的配置页
- **KPM**：内核模块加载与 boot 镜像补丁
- 隐藏状态页：五项内核返回值的 0–5 进度，一眼看清哪一层真正生效

### 界面
- **Miuix** 与 **Material** 两套外壳，随时切换，记忆各自的状态
- 主题商店：浏览、下载、导入主题包，支持外观 / 自适应 / 首页状态多档格式
- 卡片 3D 倾斜、扫光、首页星尘粒子与连线，全部限制在卡片内绘制
- 全局三档动效门控，低端机可以关掉

### HUI Agent
- 从管理器导航栏打开，无需 root 或单独安装应用
- 在模型中心配置服务，支持 OpenAI 兼容端点
- 在项目工作区中对话、编辑文件、查看变更和审计记录

### 环境自检
33 项检测（root 来源、SELinux、Zygisk、LSPosed、挂载痕迹、模拟器特征等），
按结果给四档评级并给处置建议，不做「看起来很安全」的假绿灯。

## 截图

| 首页 | 首页下半 | 超级用户 | 模块 |
|---|---|---|---|
| ![home](docs/screenshots/home.png) | ![cards](docs/screenshots/home-cards.png) | ![superuser](docs/screenshots/superuser.png) | ![modules](docs/screenshots/modules.png) |

| 设置 | 启动器首页 | 启动器游戏设置 |
|---|---|---|
| ![settings](docs/screenshots/settings.png) | ![hcl](docs/screenshots/hcl.png) | ![hcl-game](docs/screenshots/hcl-game.png) |

## 关于架构

内置的 8 个内核模块（android12-5.10 ~ android17-6.18）**只提供 arm64-v8a**。

x86_64 的 `.ko` 目前编不出来：CI 用的 `ghcr.io/ylarod/ddk*` 镜像只带 arm64 的
内核头文件（`/opt/ddk/kdir-x64/<kmi>` 不存在），交叉编译无从下手。要补的话需要
自建带 x86_64 headers 的构建镜像。真机几乎都是 arm64，这个缺口暂时不影响使用。

## 安装

- **没有 Root**：在「安装」选择「修补镜像」。目标固件有 `init_boot.img` 时选原始 `init_boot.img`，否则选原始 `boot.img`，同时选择匹配目标内核的内置模块。应用只导出新的镜像，不写入分区。后续使用该镜像须走设备支持的解锁与安装流程。
- **已有 Root**：在「安装」选择「直接安装」。已有管理器明确授予 HUI Root、引导加载程序已解锁、且模块匹配当前内核时，才能确认写入当前槽位。操作成功后由用户决定是否重启。安装前请保留原始固件镜像和可用的恢复方案。
- **完整发行包**包含同一批构建的 HUI 安装组件与内核模块。APK 的包名和签名必须与模块的信任配置一致；早期未配对的 `3000006` 不可用于这两条安装流程。
- 要使用内置 Minecraft 启动器，可在首页下滑到 Minecraft 卡片；带启动器的构建自带 Java 17/21 运行时。

首次使用 Minecraft 需要联网下载游戏资源；Java 8 运行时（老版本 MC 用）要进启动器
「设置 → 运行环境」点一次安装。

### 构建签名正式包（不创建 GitHub Release）

在 GitHub Actions 的 `build-all` 选择 `main`，打开 `release_build` 和 `build_manager`，将 `kmi` 留空。构建使用与正式版内核模块匹配的长期签名，检查八个同轮 ARM64 模块及安装组件，并在 `hui-manager-release` 产物中提供 APK 和 `SHA256SUMS.txt`。手动构建不会创建 GitHub Release。

仓库所有者需先在 Actions Secrets 配置 `HUI_RELEASE_KEYSTORE_BASE64`、`HUI_RELEASE_KEYSTORE_PASSWORD`、`HUI_RELEASE_KEY_ALIAS` 和 `HUI_RELEASE_KEY_PASSWORD`。签名证书不匹配时会停止构建，不会退回调试签名。

不上传私钥时，打开 `release_build`、关闭 `build_manager` 并将 `kmi` 留空。GitHub 只生成采用正式公开证书身份的八个 `.ko` 和 `ksud`。将它们放入同提交的构建目录，在本机用对应长期密钥运行 `:app:assembleRelease -PHUI_VERSION_NAME=3.0.0rel`。签名校验仍然必需；组件压缩包不是正式 APK。

## 从源码构建

```bash
# 1) 拉取启动器的 native 与 JRE 资产（约 204 MB，不入库）
./scripts/fetch-hcl-assets.sh

# 2) 把 .so 统一到 16 KB 页对齐（Android 15+ 的要求）
./scripts/ci-align-native.sh

# 3) 构建：-Phcl 拉起支撑模块，-PhclApp 把启动器编进同一个 APK
cd manager
./gradlew :app:assembleDebug -Phcl=true -PhclApp=true -Phui.skipNative=true
```

只想要纯管理器（不带启动器）时去掉这两个 -P 参数即可。

## 社区

- 频道：https://t.me/HuiJuiSU
- 群组：https://t.me/Huijuiforge
- 作者：https://github.com/huijui123neo

## License

见 `LICENSE`。内核与上游组件遵循其各自许可。
