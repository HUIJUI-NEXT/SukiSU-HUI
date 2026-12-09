# 补丁镜像命名

补丁产物的文件名由**将要刷入的分区**决定，不看调用参数，避免 boot 与 init_boot 混淆。

## 格式

```
<分区>_sukisuhui_<YYYYmmdd_HHMMSS>.img          从 stock 镜像打补丁后的产物
<分区>_sukisuhui_restore_<YYYYmmdd_HHMMSS>.img  从备份还原出来的镜像
```

实例：

```
init_boot_sukisuhui_20261207_061500.img
boot_sukisuhui_20261207_061500.img
init_boot_sukisuhui_restore_20261207_061500.img
```

`<分区>` 取 `boot`、`init_boot`、`vendor_boot` 之一。

## 为什么从路径推导

`ksud boot-patch` 在设备上不一定收到 `--boot`，此时分区由 `auto_boot_partition_path()` 依据 KMI 与
`/dev/block/by-name/` 实际存在情况决定。让文件名直接读取那次解析的结果，只有一处真相：
路径说 init_boot，文件名就是 init_boot。另设一个标志位传下去，迟早会与真实刷入目标不一致。

实现见 `boot_naming.rs::partition_kind`，匹配顺序是 `init_boot` → `vendor_boot` → `boot`，
因为 `init_boot` 包含 `boot` 子串，长匹配必须优先。

## 改动范围

| 文件 | 改动 |
|---|---|
| `userspace/ksud/src/boot_naming.rs` | 新增，含 8 个单元用例 |
| `userspace/ksud/src/main.rs` | 注册 `mod boot_naming;` |
| `userspace/ksud/src/boot_patch.rs` | 补丁与还原两处默认文件名改用 `partition_kind()` |

本仓库的 `ksud/` 目录保存了这三份改动后的源文件。要合入完整 Rust 工作区时，把它们覆盖到
`userspace/ksud/src/` 即可，其余文件无需改动。

## 验证

```
$ rustc --edition 2021 -O main.rs -o naming-test && ./naming-test
PASS /dev/block/by-name/init_boot               -> init_boot    (want init_boot)
PASS /dev/block/by-name/init_boot_a             -> init_boot    (want init_boot)
PASS /tmp/init_boot.img                         -> init_boot    (want init_boot)
PASS /dev/block/by-name/boot                    -> boot         (want boot)
PASS /dev/block/by-name/boot_a                  -> boot         (want boot)
PASS /sdcard/boot.img                           -> boot         (want boot)
PASS /dev/block/by-name/vendor_boot             -> vendor_boot  (want vendor_boot)
PASS /sdcard/x/whatever.img                     -> boot         (want boot)

8 cases, 0 failed
```

`cargo check` 在设备上以 Termux 提供的 `rustc 1.100.1 (aarch64-linux-android)` 通过，
`Finished dev profile in 15.53s`，无 error。交叉编译环境要点（踩过的坑，供复现）：

| 项 | 值 | 不设会怎样 |
|---|---|---|
| `CC_aarch64_linux_android` | `clang --target=aarch64-linux-android24` | `sys/cdefs.h` 直接 `#error Unversioned target triples` |
| `RUSTFLAGS` | `-L $PREFIX/lib -C link-arg=--target=aarch64-linux-android24` | `ld.lld: unable to find library -lunwind` |
| `CFLAGS` | `--target=...24 -I$PREFIX/include -I$PREFIX/include/aarch64-linux-android` | `zstd-sys` 找不到 `stdint.h` |
| `$PREFIX/include` 权限 | `644` | bindgen 读不到 `linux/ioctl.h` |
