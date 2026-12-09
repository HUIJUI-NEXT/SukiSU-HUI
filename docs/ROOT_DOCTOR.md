# 根环境体检（Root Doctor）

上游 Nova 的管理器只回答“现在有没有 root”。这个子系统回答更难的问题：**这台机器离“健康的 root 环境”还差哪几步，差的那几步具体是什么。**

## 入口

根权限页（`ui/screen/rootx/RootAcquisitionScreen.kt`）底部新增一节 `RootDoctorSection`：

- 一行总判定（`OK` / `INFO` / `WARN` / `FAIL`），按最坏项着色；
- 每项检查一行：标题、明细、严重度；
- 三个动作：`重新体检`、`复制报告`（剪贴板）、`分享报告`（`ACTION_SEND`，`text/plain`）。

状态由 `produceState<DoctorReport?>` 持有，只在进入页面和点“重新体检”时执行，不轮询、不唤醒传感器。

## 检查项

`rootx/RootDoctor.kt` 的 `RootDoctor.run(context)` 在 `Dispatchers.IO` 上串行执行，每项独立 `runCatching`，单项失败只降级为 `WARN`/`FAIL`，不中断整体：

| id | 判定依据 | 失败时的含义 |
|---|---|---|
| `root.channel` | `RootProbe.run().channel` | 没有 ksud 通道，管理器拿不到 su |
| `root.ksud` | `ksud -V` 的实际输出 | 有内核 root 但工具链缺失，模块/临时授权都不可用 |
| `root.uapi` | probe 的 UAPI 版本 vs `MIN_UAPI` | UAPI 过低，临时授权、模块接口会缺项 |
| `root.mode` | probe 的 `runtimeMode`（lkm / gki） | 内核模块没加载，root 只在 userspace 一层 |
| `root.binding` | probe 的 `manager` 字段 vs 当前包名 | 内核记的是别的管理器包名，授权弹窗不会回到本应用 |
| `kernel.selinux` | `getenforce` | permissive 意味着 SELinux 策略没在拦，风险面变大 |
| `kernel.release` | `/proc/version` + probe 的 KMI | 内核版本与 KMI 不一致，模块补丁可能刷错分区 |
| `root.lease` | probe 的 `TempRootTier` | 该镜像不支持到期自动回收的临时 root |
| `root.susfs` | `ksud susfs` 能力探测 | 缺少 SUSFS，隐藏类功能不可用 |
| `mount.adbroot` | `ksud adbroot` 能力探测 | 调试通道不可用 |
| `modules.dir` | `/data/adb/modules` 可读、每个目录有 `module.prop` | 模块目录损坏，模块列表会显示异常项 |
| `modules.magisk` | `/data/adb/magisk` 存在或 PATH 里有 magisk | 两套 root 同时存在，挂载顺序会互相踩 |
| `housekeeping` | `/data/adb/hui/snapshots` 体积 | 热刷入快照堆积，占空间 |

“能力探测”一列统一走 `ksud <subcommand> --help` 之类的只读调用，**不执行任何写操作**，不装载模块，不改属性。

## 报告

`DoctorReport.markdown()` 生成一份可直接贴进 issue 的文本：

```
# SukiSU HUI 根环境体检
包名 com.sukisu.hui · 版本 …
判定 WARN（2 项告警 / 0 项失败）

- [OK]   root.channel   通道 ksu
- [WARN] root.binding   内核记录的管理器包名与当前不一致
…
```

报告只包含探针读到的值与包名，不包含 IMEI、序列号、账号或文件内容。

## 边界

- 体检是**只读**的：不修 root、不装 LKM、不改 SELinux、不加载模块。
- `DoctorFix` 只表达“建议动作”（`GRANT_SU`、`INSTALL_LKM`、`REBIND_MANAGER`、`ENABLE_ZYGISK`、`CLEAN_HOUSEKEEPING`、`OPEN_MODULES`），由 UI 决定是否提供按钮；当前版本只展示建议，不自动执行。
- 每一项的文案都在 `res/values/strings_hui_rootx.xml` 与 `values-zh-rCN/strings_hui_rootx.xml` 双份维护，键集由 `hui-preflight.sh` 第 4 节强制对齐。

## 与 Nova 的差别

Nova 的首页只显示“已安装/未安装”。体检把“为什么没装上、装上了但为什么不可用、可用但为什么不生效”拆成互相独立的判定，并给出可复制的证据文本。
