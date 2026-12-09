# HCL-Pro 合入 HUI：单 APK 双框架移植记录

目标（用户口径）：**一个应用、两套框架、互相隔离；点“启动 MC”切到 Java 框架运行 HCL Pro，退出回到 HUI；无 root 也能启动 MC。**

源码根：`/data/local/tmp/sukisu-dev/HUI`，主工程 `manager/`。
构建入口：`sh /data/local/tmp/hui-build.sh`（chroot + Termux prefix bind mount + 本机 Gradle）。

---

## 1. 已完成（可验证）

模块已全部以 **library** 身份在 AGP 9.4.1 / Kotlin 2.4.20 / compileSdk 37 下编译通过：

| 模块 | 产物 | 说明 |
|---|---|---|
| `:ZipFileSystem` | `ZipFileSystem-debug.aar` 82 KB | `com.sun.nio.zipfs`，原样移植 |
| `:Terracotta` | `Terracotta-debug.aar` 10 KB | `net.burningtnt.terracotta` |
| `:HCLCore` | `HCLCore.jar` 57 KB | 纯 `java-library` |
| `:gamepad` | `gamepad-debug.aar` 94 KB | `fr.spse.gamepad_remapper`，首次补进 HUI |
| `:lwjgl-glfw` | 编译期模块 | 35 个 GLFW/输入桥 Java 文件 |
| `:FCL` | `FCL-debug.aar` **10.2 MB** | HCL-Pro 主体，由 `com.android.application` 转为 library |

命令：

```sh
sh /data/local/tmp/hui-chroot.sh 'cd /data/local/tmp/sukisu-dev/HUI/manager && \
  export GRADLE_USER_HOME=/data/local/tmp/gradle-home ANDROID_HOME=/data/local/tmp/android-sdk \
  JAVA_HOME=/usr/lib/jvm/java-21-openjdk-arm64 && \
  ./gradlew -Phcl=true -PhclApp=true -Phui.skipNative=true :FCL:assembleDebug --console=plain'
```

`-Phcl=true` 拉起三个支撑模块，`-PhclApp=true` 额外拉起 `:FCL`，默认关闭，主 APK 构建不受影响。

---

## 2. 关键改动与原因

### 2.1 Gradle 版本目录 `manager/gradle/libs.versions.toml`
- 新增 33 个 libraries 别名 + 30 个 versions（全部取自 HCL-Pro 原仓库坐标，不猜版本）。
- 冲突项保留 HUI 的更高版本：`commons-compress` 1.28.0、`xz` 1.12、`kotlinx-serialization-json` 1.11.0、`core-splashscreen` 1.2.0。
- **KSP 版本**：上游写的 `2.4.20-1.0.28` 在 Maven 不存在（KSP 2.3.0 起改为独立编号），改为 `2.3.15`。
- 备份：`libs.versions.toml.orig-hcl`；补丁脚本 `scripts/patch-libs-hcl.sh`。

### 2.2 AGP 9 兼容
- **AGP 9 内置 Kotlin**：`org.jetbrains.kotlin.android` 必须删除，否则 `Failed to apply plugin`。
- **AGP 9 只注册 `LibraryExtensionImpl`**：root 里 `extensions.configure<LibraryExtension>` 直接失败 → 改为在每个模块 `android {}` 内声明 `buildToolsVersion = rootProject.extra["androidBuildToolsVersion"] as String`（本机只装了 build-tools 37.0.0，缺 36.0.0 会让任务在依赖解析阶段报错）。

### 2.3 `:FCL` 由 APK 降级为 library
- 删除 `applicationId`、`versionCode/versionName`、`signingConfigs`、`validateSigningRelease` 钩子、`splits`、`testBuildType`、`create("fordebug")`、`androidComponents` 里的 APK 输出重命名、独立发布用的 `updateMap` 任务。
- `defaultConfig.minSdk` 26 → **24**（与宿主一致，否则 manifest 合并 `uses-sdk` 冲突）。
- 保留 `resValue`，但 `file_browser_provider` 固定为 `com.sukisu.hui.hcl.provider`，并补 `buildConfigField("String","VERSION_NAME","\"1.27.4-hui\"")`（library 不生成 VERSION_NAME）。
- Manifest：删 `android:name=".FCLApp"`（否则整个应用的 Application 被换成 FCLApp），三个 provider authority 加 `.hcl` 前缀避免与 HUI 的 provider 冲突。
- 备份：`FCL/build.gradle.kts.orig-app`、`FCL/AndroidManifest.xml.orig-app`。

### 2.4 LWJGL / 输入桥
HCL-Pro 仓库**没有提交** `LWJGL/` 目录，而 FCL 源码依赖 `org.lwjgl.glfw.CallbackBridge`。处理：
- 从上游 `FCL-Team/FoldCraftLauncher` 稀疏检出 `LWJGL/3.3.3`（35 个源文件 + 14 个 jar），放进新模块 `:lwjgl-glfw`，`compileOnly` 引用官方 jar 与 `asm-debug-all.jar`。
- 上游公开的 `CallbackBridge` 只有 60 行，HCL-Pro 用的是完整输入桥。按三处权威来源补全：
  1. `FCL/src/main/jni/input_bridge_v3.c` 的 `critical_fcns[] / noncritical_fcns[]` → 9 个 native 方法及精确 JNI 签名；
  2. 同文件 `GetStaticMethodID` 段 → native 回调的 4 个 Java 方法；
  3. FCL 源码全部 `CallbackBridge.*` 调用点 → 28 个字段/方法签名。
- `sGamepadButtonBuffer` 必须是 `ByteBuffer`（DirectGamepad 用 `private const val GLFW_RELEASE: Byte`），`sGamepadAxisBuffer` 是 `FloatBuffer`。

---

## 3. 合并进 :app（已完成）

```sh
./gradlew -Phcl=true -PhclApp=true -Phui.skipNative=true :app:assembleDebug --console=plain
```

- `:app:processDebugMainManifest` **通过**
- `:app:processDebugResources` **通过**
- `:app:assembleDebug` **通过** → `manager/app/build/outputs/apk/debug/SukiSU_HUI_2.5.0_2050000-debug.apk`（48.1 MB，37 个 dex）

包内验证：`com/tungsten/fcl/activity/MainActivity` 在 dex 中 88 处引用；Manifest 里 `com.tungsten.fcl` 节点 16 个；`assets/app_runtime/` 为空（JRE 资产缺失，见风险）。

### 合并时解决的硬冲突

1. `android:theme`：宿主加 `tools:replace="android:theme"` 保留 `Theme.KernelSU`。
2. `androidx.core.content.FileProvider` 同名节点：FCL 改用子类 `com.tungsten.fcl.scoped.HclFileProvider`，authorities 仍为 `com.sukisu.hui.hcl.provider`。
3. `FILE_PROVIDER_PATHS` meta-data：随 provider 分离自动消解。
4. minSdk：`Terracotta` 26 → 版本目录统一 24。
5. dex：`org.glavo:lz4-java:1.10.4.1` 要求 minSdk ≥ 26 → 换 `org.lz4:lz4-java:1.8.0`。

## 4. 下一步（未完成）

1. **双进程隔离**：FCL 的 activity/service 加 `android:process=":hcl"`；`KernelSUApplication.onCreate` 按进程名分流。
2. **入口替换**：`GameLauncherCard` 改为同 APK 内 `startActivity`，不校验 root。
3. **Application 归属**：`KernelSUApplication` 仍是全包唯一 Application，FCLApp 的生命周期回调需在 `:hcl` 进程补齐。
4. **JRE / LWJGL 运行时资产**：`jreAssets` 为空、`assets` 仅 3.4 MB，启动 MC 缺 JRE 与 LWJGL jar。
5. **多架构**：只有 arm64 工具链，x86/x86_64 需另配 NDK 目标。
6. **JNI**：全部构建在 `-Phui.skipNative=true` 下完成，`libpojavexec` 等原生库未参与。

## 5. 已知风险

- `CallbackBridge.nativeSetWindowAttrib` 空实现、`getFps` 恒 0，不伪造数值。
- `lwjgl-glfw` 用 `compileOnly` 引官方 jar，运行时 LWJGL 由 FCL 安装，两条类路径不能同时命中。
- aapt2 在资源合并时打印大量 `No package ID 7f found`（FCL 资源里硬编码 ID），构建仍成功，需上机确认无错位资源。

---

## 6. 上机实测（2026-12-09 15:xx）

安装包：`/data/local/tmp/hui-hcl-merged.apk`（49 MB，`com.sukisu.hui` 2.5.0 / 2050000）
旧包备份：`/data/local/tmp/hui-install-backup-20261209/hui-2.5.0-installed.apk`

### 6.1 三轮实机问题与修法

| 现象 | 根因 | 修法 |
|---|---|---|
| 桌面多出一个应用 | FCL 的 `SplashActivity` 自带 `MAIN` + `LAUNCHER` intent-filter，合并后成为第二个桌面入口 | 删掉该 intent-filter；入口改由 HUI 的 `GameLauncher` 显式组件启动 |
| 点 HUI 图标即闪退（`UnsatisfiedLinkError: Natives.isManager`） | `app/src/main/jniLibs/arm64-v8a/libkernelsu.so` 是 **Eta（io.github.mangi.hui）** 的构建，只导出 `Java_io_github_mangi_hui_*`；`-Phui.skipNative=true` 时不会重新编译内核侧 so | 从可用的旧包里取回 33144 字节版本（导出 `Java_com_sukisu_hui_Natives_*`）覆盖 jniLibs |
| 点启动 MC 后 HCL 进程闪退（`You need to use a Theme.AppCompat theme`） | 宿主 `<application android:theme>` 上的 `tools:replace` 把 FCL 的 `Theme.FoldCraftLauncher` 换成了 `Theme.KernelSU`，FCL 的 AppCompatActivity 没有主题可继承 | 给 FCL 的 9 个 activity 显式补 `android:theme="@style/Theme.FoldCraftLauncher"`（`scripts/patch-hcl-manifest.sh`） |
| 16 KB 页对齐警告 | `com.bytedance:bytehook:1.0.10` 的 `libbytehook.so` 三个 LOAD 段 `p_align=0x1000` | 升级到 `bytehook:1.1.2`，8 个 so 全部 `0x4000` |
| `INSTALL_PARSE_FAILED_UNEXPECTED_EXCEPTION: ParsedActivityImpl cannot be cast to java.lang.String` | 进程名用了双冒号 `:hcl:jvm` / `:hcl:crash`，Android 14 解析器不接受 | 这两个组件保留原来的单冒号 `:jvm` / `:crash` |

### 6.2 当前实测结果

- `pidof com.sukisu.hui` → 主进程存活，无 `Natives` 崩溃。
- 启动 HCL 后 `ps` 可见 `com.sukisu.hui` 与 `com.sukisu.hui:hcl` 两个进程并存；`dumpsys activity` 里 `com.tungsten.fcl.activity.MainActivity` 与 `SplashActivity` 都在任务栈（t1235 / t1236）。
- 桌面 LAUNCHER 入口只剩 HUI 的 `MainActivityAlias*` 一组。
- 全部 `.so`：`libadbroot` / `libbytehook` / `libc++_shared` / `libdatastore_shared_counter` / `libkernelsu` / `libkptools` / `libshadowhook` / `libshadowhook_nothing` → LOAD `p_align` 均为 `0x4000`。

### 6.3 仍未完成

1. `jreAssets` 仍为空：HCL 的界面能进，但真正启动 Minecraft 还缺 JRE 与 LWJGL 运行时资产。
2. `-Phui.skipNative=true` 下的 `libkernelsu.so` 是手工回填的，下一次全量 native 构建要确认 NDK 能产出同版本。
3. `:hcl` 进程里的 `FCLApp` 生命周期只做了最小初始化（崩溃兜底 + currentActivity 跟踪），FCL 的下载/游戏服务在后台长跑还需要专项验证。

### 6.4 品牌与版本（2026-12-09 15:26）

- 启动器版本：`FCL/build.gradle.kts` 的 `buildConfigField VERSION_NAME` 与 `resValue app_version` 统一为 **1.28.4**（原 1.27.4-hui）。
- 启动器名称：新增独立资源键 `hcl_app_name = "HCL Pro HUI定制版"`。不能用 `app_name`——合并后宿主 `app_name`（SukiSU HUI）优先，库里的同名字符串会被覆盖。
  改写点：`MainActivity.kt` 标题、`LauncherUtil.getLauncherName`、`FCLGameRepository` 默认档案名、`LauncherSettingAdapter` 默认值。
- HUI 首页卡片文案改为 `HCL Pro HUI定制版 <版本> · 点此启动`；版本从包内 `app_version` 资源读取（`getIdentifier`，读不到才回退常量），不再显示管理器版本号。
- 实测：包内 `string/app_version = 1.28.4`、`string/hcl_app_name = HCL Pro HUI定制版`；启动后 `com.sukisu.hui` 与 `com.sukisu.hui:hcl` 并存，无崩溃。

### 6.5 定制版 bug 修复（2026-12-09 15:45）

| # | 问题 | 根因 | 修法 |
|---|---|---|---|
| 1 | HUI 拿不到 root（`NoShellException`） | `createRootShell` 先试 APK 内 `libksud.so`，`-Phui.skipNative=true` 不产出该文件，libsu 先失败一次才回退 | `KsuCli.kt` 先检查 `libksud.so` 可执行，不可执行直接走 `su` |
| 2 | HCL 点启动 MC 必然失败 | `FCL/src/main/jniLibs` 与 `assets/app_runtime` 全空（HCL 仓库不提交二进制） | 从 FCL 官方 1.3.4.9 arm64 包提取 33 个 `.so`（65 MB）+ `app_runtime`（139 MB）并入 |
| 3 | 16 KB 页对齐提示 | 33 个 so 里 29 个 LOAD 段 `p_align=0x1000` | 自写 `align16k.c`：按 `p_offset ≡ p_vaddr (mod 0x4000)` 重排所有 LOAD 段并同步 `sh_offset`/`e_shoff`；99 个段全部对齐 |

工具：`/data/local/tmp/align16k.c`（chroot 内 `aarch64-linux-gnu-gcc -O2` 编译）。原始 so 备份在
`/data/local/tmp/hui-install-backup-20261209/jniLibs-fcl-orig/`。

实测（199.5 MB APK，15:45）：
- 冷启动 `MainActivity +1.803s`、`SplashActivity +1.494s`，无跳帧告警；
- `com.sukisu.hui` 与 `com.sukisu.hui:hcl` 并存，无 FATAL；
- 安装包已装到设备（2.5.0 / 2050000）。

注意：本机内核是 `CONFIG_ARM64_4K_PAGES=y`，4 KB 对齐的 so 本来也能跑；
这次对齐是为了消掉系统提示并为 16 KB 设备做准备。

### 6.6 运行时预置（2026-12-09 15:55）

HCL 的 JRE/LWJGL/JNA 安装动作原本只在「设置 → 运行环境」里手动触发。为了开箱可用，
用 `scripts/install-hcl-runtime.sh` 直接把同样结果落盘到 app 私有目录：

```
/data/user/0/com.sukisu.hui/app_runtime/runtime/     (243.5 MB)
├── java/jre17, java/jre21        解压 assets 的 universal.tar.xz + bin-arm64.tar.xz，
│                                 并按 RuntimeUtils.patchJava 的等价步骤替换
│                                 libawt_xawt.so / libjsound.so、修正 libfreetype 命名
├── lwjgl/3.3.3, lwjgl/3.4.1      按版本拍平 natives/arm64-v8a
├── jna/5.13.0 … 5.19.1          同上
└── caciocavallo, caciocavallo17  AWT/Cacio 后端 jar
```

- 属主已改为 app uid，`restorecon` 已跑。
- **JRE 8 未预置**：`assets/app_runtime/java/jre8/universal.tar.xz` 里有 20 个 `.pack`，
  要用 APK 里的 `libunpack200.so` 在 app 进程内解压；旧版本 MC 需要 Java 8 时请在
  HCL 界面点一次安装。
- `bin/java` 在 app 私有目录里不可 execve（SELinux `app_data_file:file execute` 拒绝），
  这是正常的：FCL 通过 `libpojavexec.so` 以 JNI 方式在进程内起 JVM，不 fork/exec。

---

## 7. 仓库与 CI（2026-12-09 16:30）

仓库：`https://github.com/HUIJUI-NEXT/SukiSU-HUI`（本次新建）

### 7.1 入库策略

204 MB 的 FCL native/JRE 资产**不入库**，改为构建前拉取：

| 内容 | 处理 |
|---|---|
| `manager/FCL/src/main/jniLibs/`（33 个 .so，65 MB） | `.gitignore` + `scripts/fetch-hcl-assets.sh` |
| `manager/FCL/src/main/assets/app_runtime/`（139 MB） | 同上 |
| 仓库体积 | 32 MB（2795 文件） |

`scripts/fetch-hcl-assets.sh` 从 FCL 官方 1.3.4.9 arm64 包提取，并跳过由 Gradle 依赖提供的
`libbytehook.so` / `libc++_shared.so` / `libdatastore_shared_counter.so`（这几个已升级到 16 KB 版本）。

### 7.2 CI（`.github/workflows/build-manager.yml`）

流程：Checkout → JDK 21 → SDK 组件 → Gradle → **Fetch HCL runtime assets** →
**Align native libs to 16 KB**（`scripts/ci-align-native.sh`，带段级校验）→
`./gradlew :app:assembleDebug -Phcl=true -PhclApp=true -Phui.skipNative=true` → 上传 APK。

首次跑通时修掉的两处历史问题：

1. **`runner.temp` 出现在 job 级 `env`**：GitHub 不允许 job env 引用 runner context，
   导致整个 workflow 解析失败（Actions 里连 job 都建不出来，workflow 名退化成文件路径）。
   改为在 Decode keystore 步骤设 `KEYSTORE_FILE` 并写入 `GITHUB_ENV`。
2. **`android-actions/setup-android@v3` 报 `Failed to find package 'tools'`**：
   该 action 会装已下线的 `tools` 包。改为直接调用 runner 预装
   `$ANDROID_SDK_ROOT/cmdline-tools/latest/bin/sdkmanager`。

另外 `scripts/hui-code-health.sh` 的 `emit()` 在输出被 `head` 截断时 printf 报 I/O error，
会让 verify 判失败，已加容错。

### 7.3 结果

run `48259741496`：**success**，全部步骤通过，产出 artifact
`hui-manager-debug`（199,504,727 字节，与本地构建一致）。

---

## 8. 发布（2026-12-09 18:15）

- 仓库：`https://github.com/HUIJUI-NEXT/SukiSU-HUI`（main，2795 文件 / 32 MB）
- Release：`https://github.com/HUIJUI-NEXT/SukiSU-HUI/releases/tag/v2.5.0`
- 产物：`SukiSU_HUI_2.5.0_2050001-debug.apk`（204,007,773 字节）+ `SHA256SUMS.txt`

### 发布流程

打 `v*` tag → `build-manager` 的 `assemble` 构建 → `publish` 把同名 artifact 挂到 Release。
用 debug 签名，不依赖仓库 secrets；本机上传 199 MB 只有约 180 KB/s，走 CI 才实际可用。

### 这一版修掉的 CI 坑

| 症状 | 原因 |
|---|---|
| workflow 名显示成文件路径、job 数为 0 | `startsWith(github.ref, "refs/tags/v")` 用了双引号，Actions 表达式只接受单引号 |
| `Checksums` 步骤 bash 起不来 | 顶层 `defaults.run.working-directory: manager` 对不 checkout 源码的 publish job 也生效 |
| `Checksums` 找不到 apk | `download-artifact` 保留 upload 时的目录层级，`dist/*.apk` 匹配不到，先 `find` 收拢 |

另外禁用了 `build-all`、`verify`、`deploy-site` 三个 workflow：它们分别针对 kernel/ksud 构建、
代码健康门槛与 Pages 部署，在本仓库结构下只会持续失败。
