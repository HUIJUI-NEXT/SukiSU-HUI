<p align="center">
  <img src="docs/assets/branding/hui-mascot-256.png" width="170" alt="HUI">
</p>

<h1 align="center">HUIJUI · 简体中文</h1>

<p align="center">[简体中文](README_CN.md) · [繁體中文](README_TW.md) · [English](README_EN.md) · [日本語](README_JA.md) · [한국어](README_KO.md) · [Русский](README_RU.md)</p>

---


### 这是什么

HUIJUI 是 root 管理器的前端应用：它不自己提供 root，而是连接已经刷入设备的 SukiSU 内核（或加载 LKM 模块）来管理系统权限、模块与内核扩展。

没有对应内核时，应用仍可打开并浏览界面，但涉及权限和内核的功能会明确显示不可用，不会假装成功。

### 主要功能

- **超级用户管理**：按 UID 分组授权、临时 root 租约、按应用的 umount 策略
- **模块管理**：从内置仓库或本地 zip 安装，带大小与 SHA-256 校验
- **热刷入**：安装后按变更类型给出最小重启档位（应用 / SystemUI / Framework / 整机）
- **SuSFS**：隐藏路径、挂载、日志与版本伪装等配置
- **KPM**：内核模块加载与 boot 镜像补丁
- **主题商店**：浏览、下载、应用主题包，支持外观 / 自适应 / 首页状态多档格式
- **隐藏状态页**：一页看清哪些隐藏层真正生效
- **H123 助手**：可选的对话式助手，能查设备状态、找模块、执行经确认的操作

### 安装

1. 确认设备内核支持 SukiSU（或准备加载 LKM 模块）
2. 安装 APK
3. 打开应用，按提示完成内核侧授权
4. 需要内核模块时，在内核模块页加载对应的 `kernelsu.ko`

### 构建

```bash
cd manager
./gradlew :app:assembleDebug        # 完整构建（含 native）
./gradlew :app:assembleRelease      # 需要签名配置
```

本机（arm64 Android）可只编 JVM 半边做快速验证：

```bash
./gradlew :app:assembleDebug -Phui.skipNative=true
```

跳过的只是 CMake 部分，Kotlin、资源与打包仍然真实执行；`Natives` 相关的 JNI 调用在跳过后不可用。

### 目录

```
manager/          管理器应用（Kotlin + Compose）
manager/core/     设计系统：令牌、主题、组件、动效
manager/ai/       可选的助手模块
docs/             设计、动效、结构与治理记录
scripts/          结构、符号与健康度校验脚本
bot/              社区机器人（Telegram）
```

### 隐私

应用不收集使用数据。助手模块在你自行配置接口地址与密钥之前不会发出任何网络请求；密钥只保存在本机。

---


---

## 截图 / Screenshots

| 首页 Home | 导航 Navigation | 助手 Assistant |
|---|---|---|
| ![home](docs/screenshots/home.png) | ![nav](docs/screenshots/nav.png) | ![ai](docs/screenshots/ai.png) |

## License

见 `LICENSE` / See `LICENSE`. 内核与上游组件遵循其各自许可。
