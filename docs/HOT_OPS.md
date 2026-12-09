# 热刷入与分级重启

两个功能放在同一页，因为它们回答同一个问题：**这次变更要变成生效状态，最少需要重启到哪里。**

## 1. 分级重启（L1–L4）

| 档位 | 实现命令 | 耗时 | 影响面 | 重跑 post-fs-data | 适用变更 |
|---|---|---|---|---|---|
| L1 App | `am force-stop PKG` | 1–3 s | 单个应用 | 否 | 替换该应用可见的文件、属性、KPM 加载 |
| L2 SystemUI | `pkill -f com.android.systemui` | 2–5 s | 状态栏/通知/桌面 chrome | 否 | 主题、图标、SystemUI 资源 |
| L3 Framework | `ksud soft-reboot`，回退 `setprop ctl.restart zygote` | 12–25 s | 全部应用进程 | 否 | Zygisk、framework 类替换、SELinux 策略 |
| L4 Full | `svc power reboot`，回退 `reboot` | 30–60 s | 整机 | **是** | init.rc、`.replace`、post-fs-data 钩子 |

代码位置：`app/src/main/java/com/sukisu/hui/hotops/HotReboot.kt`

### 生效矩阵（`RebootPolicy`）

| `ChangeKind` | 最低档位 |
|---|---|
| `UserspaceOnly` | L1 |
| `SystemFiles` | L1 |
| `Properties` | L1 |
| `Sepolicy` | L1 |
| `KernelModule` | L1 |
| `FrameworkClass` | L3 |
| `InitStage` | L4 |

`RebootPolicy.isBeyond(level, kind)` 用来把「超出所需」的档位置灰，理由是：用户仍然需要手动兜底入口，但不该被默认推荐。

### 看门狗

重启前写 `/data/adb/hui/reboot.pending`：

```
level=<rank>
reason=<一句话>
boot=</proc/sys/kernel/random/boot_id>
uptime=</proc/uptime 秒>
at=<毫秒时间戳>
```

重启后 `lastRestartSucceeded()` 比较新的 boot_id 或 uptime 是否重置，判定「上次重启是否真的发生了」，并清掉标记。标记存在且未完成 → 首屏可以据此提示上次重启失败的原因，而不是让用户面对一个黑屏后的茫然。

## 2. 热刷入

### 判定优先，执行其次

`ModuleLevelDetector` 只读压缩包，不解压、不执行：

| 归档内特征 | 结论 |
|---|---|
| `.replace` / `post-fs-data.sh` / `service.sh` / `boot-completed.sh` | `InitStage` → L4 |
| `zygisk/` / `system/framework/` | `FrameworkClass` → L3 |
| `*.ko` | `KernelModule` → L1（用 KPM/insmod 路径加载） |
| `system/` | `SystemFiles` → L1 |
| 只有 `webroot/`、`action.sh`、`bin/` 等 | `UserspaceOnly` → L1 |

`module.prop` 缺失直接拒绝，不给 `ksud` 去猜。

### 安装事务

`HotModuleInstaller.install()`：

1. 校验归档 → 读出 `id` / `name` / `version`
2. `df -k /data` 预检，要求 ≥ 解压体积 × 3
3. 快照旧模块目录到 `/data/adb/hui/snapshots/<id>-<ts>`
4. `ksud module install <zip>`
5. 失败 → 自动 `restore(snapshot)` 并返回失败步骤
6. 成功 → 只有 `UserspaceOnly` 才执行模块自己的 `service.sh` / `post-mount.sh`（在模块目录内 `sh`，输出截断 200 行）
7. 任何情况下都不对运行中的系统执行 `post-fs-data.sh`

### 诚实边界

热刷入不能做到「一切都立即生效」，原因在 mount namespace：

- 已运行进程的 namespace 无法被外部替换，所以「替换 /system 文件」对**已在跑的**进程无效，只对之后新起的进程有效；
- 内核侧挂载是 `post-fs-data` 阶段建立的，用户态无法重新触发；
- 因此「热」的真实含义是：**文件已就位 + 新进程立即看到新文件 + 旧进程需要 L1 重启**。

UI 只在这三个条件都成立时才写「已生效」，否则明确写出还需要哪一档。

### 卸载

`uninstall(id)` 走 `ksud module uninstall`，然后从快照恢复目录（如果有）。已建立的挂载仍然存在，需要 L3 清理，这一点在结果里单独列一条，不计入成功。

## 3. 与上游能力对齐

| 依赖的命令 | 版本要求 | 缺失时的行为 |
|---|---|---|
| `ksud module install/uninstall` | 任意带 `module` 子命令的 ksud | 步骤标 Failed，附原始 stderr |
| `ksud soft-reboot` | 4.x（本机 4.3.0-r2 有） | 回退 `setprop ctl.restart zygote` |
| `pkill` | toybox/busybox | 缺失时 L2 直接报 Failed |
| `svc power reboot` | Android 8+ | 回退 `reboot` |

## 4. 本机实测基线

```
ksud 4.3.0-r2 (uapi: 6)
runtime_mode = lkm
kernel 6.12.69-android16-6
```

`ksud soft-reboot`、`ksud module install`、`ksud insmod`、`ksud kpm *` 均存在，L1–L4 四档与热刷入全链路在本机可执行。
