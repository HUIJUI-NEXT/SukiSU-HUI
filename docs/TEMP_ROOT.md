# 临时 root：能力矩阵与支持判定

本文件定义 SukiSU HUI 如何判定「这台机器能不能拿到会过期的 root」。判定依据是**内核能力 + CLI 表面**，不是机型。

## 1. 为什么不是机型列表

`ksud temporary-root` 的实现（`userspace/ksud/src/temporary_root.rs`）是一条纯用户态租约通道，不碰任何 SoC 相关代码：

- 租约落在 `/data/adb/ksu/temporary-root/leases.conf`，XChaCha20-Poly1305 加密，密钥 `state.key`（32 字节），目录 0700；
- 每条租约记录 `uid / key / manager / boot_id / deadline`；
- `deadline = CLOCK_BOOTTIME + seconds`，并与 `/proc/sys/kernel/random/boot_id` 配对，**重启后即使文件还在也不生效**；
- 执行者是 `ksud temporary-root watch`：1 Hz 的 `sweep()`，到期把 `allow_su` 置 false 并零化 union 里的 root 配置，走 `KSU_IOCTL_SET_APP_PROFILE`；
- 因此它在源码注释里自陈 `not kernel-enforced` —— 用户态尽力而为。

这条通道对 MTK / 高通 / 三星 / Tensor 一视同仁。所以「扩展支持机型」不是移植漏洞，而是**把客户端补齐并把降级路径写对**。

## 2. 三档能力

| 档位 | 判定条件 | 到期回收 | 重启失效 | 客户端行为 |
|---|---|---|---|---|
| `NATIVE` | `ksud temporary-root` 存在，且 `apply` 子命令存在 | ✅ 1 Hz 看门狗 | ✅ boot_id 校验 | 完整租约 UI：时长选择、倒计时、立即撤销 |
| `COMPAT_PROFILE` | 仅 App Profile IOCTL 可用（`uapi_version ≥ 4`），无租约子命令 | ❌ | ❌ | 只能永久授权；租约相关按钮全部隐藏，文案说明原因 |
| `UNSUPPORTED` | 无 ksud 通道，或 UAPI 低于 4 | ❌ | ❌ | 只展示探测结果，不提供授权入口 |

判定代码：`app/src/main/java/com/sukisu/hui/rootx/RootProbe.kt`。

## 3. 硬性约束（由 ksud 强制，客户端必须镜像）

`set <UID> <KEY> <MANAGER> <SECONDS>` 的守卫条件，违反任一条直接 `invalid temporary root lease or caller`：

| 条件 | 值 | 含义 |
|---|---|---|
| 调用者 | `uid == 0` | 必须先有 root 才能发租约 |
| 目标 | `uid >= 2000` | 系统 UID（< 2000）不接受租约 |
| 目标 ≠ 管理器 | `uid != manager` | 不能给自己发 |
| 时长 | `<= 604800` | 上限 7 天 |
| `KEY` | 必须等于 app_profile 的 `key` | 否则 `profile identity changed` |

`as_manager()` 的做法是 fork 后 `setresuid(manager, 0, 0)`，让内核把调用者认成管理器。所以**管理器 appid 绑定是前置条件**，没绑定则所有租约调用失败。

`apply <MANAGER> <LEASE> <EXPECTED_ROOT> <JSON>` 是原子路径：同一次加锁内校验并写入 profile + 租约，避免「profile 改了但租约没写」的半状态。过期租约还会被拒：`temporary root lease expired; reload before granting again`。

## 4. 本机实测（2026-12-05）

`scripts/hui-root-probe.sh` 输出：

```
device.model=2604FRK1EC          device.codename=prague
device.soc=MT6993                device.android=17  sdk=37
device.patch=2026-10-01          device.kernel=6.12.69-android16-6-g586bfab1b9c5
device.selinux=Enforcing         device.build_type=user  device.tags=release-keys
boot.verified=green              boot.flash_locked=1      boot.lockstate=locked
root.channel=ksu                 root.ksud_version=ksud 4.3.0-r2 (uapi: 6)
root.uapi_version=6              root.runtime_mode=lkm    root.features_mask=0x2714
temporary_root.tier=NATIVE       temporary_root.watcher_running=1
temporary_root.apply=1           temporary_root.set_max_seconds=604800
path.fastboot_boot=blocked       path.kernel_exploit=none_known
```

结论：`NATIVE`，租约通道完整可用，看门狗已在跑。

## 5. 漏洞路径的真实状态

对本机（内核 6.12.69、补丁 2026-10-01、SELinux Enforcing、bootloader 锁定 + verified boot green），逐条核对：

| 路径 | 依赖 | 本机 | 依据 |
|---|---|---|---|
| mtk-su | CVE-2020-0069（MTK cmdq 驱动） | ❌ 驱动不在 6.12 主线 | ASB 2020-03-01 |
| Dirty Pipe | CVE-2022-0847，≤5.16.11 | ❌ 早已修复 | dirtypipe.cm4all.com |
| overlayfs 提权 | CVE-2023-0386，mainline 6.2-rc6 修 | ❌ | Debian Tracker |
| StackRot | CVE-2023-3269，仅 6.1–6.4 | ❌ 6.12 无此代码 | Debian Tracker（5.10 标 vulnerable code not present） |
| nf_tables double free | CVE-2024-1086，6.8-rc2 修 | ❌ | Debian Tracker / CISA KEV |
| uvcvideo OOB | CVE-2024-53104，6.13-rc1 修 | ❌ | Debian Tracker |
| Zygote 注入 | CVE-2024-31317，Android 12–14 | ❌ Android 17 不在 affected 列表，且拿到的是被冒充应用 uid，非 0 | NVD |
| run-as 任意应用 | CVE-2024-0044，Android 12–15 | ❌ 同上 | NVD |
| `fastboot boot` 补丁镜像 | 需解锁 bootloader | ❌ `flash_locked=1` | 实测 |
| LKM late-load | 需已有 root 会话 | ✅ 但本机已是 root，无意义 | 实测 `runtime_mode=lkm` |

即：**这台机器不存在可用的公开提权路径，也不需要** —— 它已经有内核级 root。所谓「一键提权」在本机的正确语义是「一键确认已有授权并绑定管理器」，不是「一键打洞」。

## 6. 支持的实质边界

一台设备支持临时 root，当且仅当同时满足：

1. 内核侧有可用的 `KSU_IOCTL_GET_APP_PROFILE` / `KSU_IOCTL_SET_APP_PROFILE`（UAPI ≥ 4）；
2. `ksud` 带 `temporary-root` 子命令（实测 4.3.0-r2 有）；
3. 管理器 appid 已绑定到内核；
4. 目标应用有 `app_profile`，且其 `key` 与调用方传入的一致。

任一不满足 → 降档到 `COMPAT_PROFILE` 或 `UNSUPPORTED`，UI 按档位收敛，不给出会失败的按钮。
