#!/system/bin/sh
# 预置 HCL（合并进 HUI 的启动器）运行时：JRE 17/21、JNA、LWJGL、caciocavallo。
#
# 为什么会话里需要它：HCL 的 assets 里带了 JRE 压缩包，但安装动作在
# FCL 的「设置 → 运行环境」里手动触发。这个脚本把同样的结果直接落盘，
# 重装 APK 后跑一次即可恢复到「开箱可用」。
#
# 不做的事：JRE 8（assets 里是 20 个 .pack 包，要用 libunpack200.so 解压，
# 只能在 app 进程内完成）——需要 Java 8 的旧版本 MC 请在 HCL 界面里点安装。
set -e

PKG=com.sukisu.hui
UID_APP=${UID_APP:-10296}
ASSETS=/data/local/tmp/sukisu-dev/HUI/manager/FCL/src/main/assets/app_runtime
DATA=/data/user/0/$PKG
RT=$DATA/app_runtime/runtime
STAGE=/data/local/tmp/jre-stage

NAT=$(dumpsys package $PKG | sed -n 's/.*legacyNativeLibraryDir=\([^ ]*\).*/\1/p' | head -1)
[ -d "$NAT" ] || NAT=$(dumpsys package $PKG | sed -n 's/.*nativeLibraryDir=\([^ ]*\).*/\1/p' | head -1)
[ -d "$NAT" ] || { echo "找不到 $PKG 的 nativeLibraryDir"; exit 1; }
NAT_ARM64="$NAT/arm64"
[ -d "$NAT_ARM64" ] || NAT_ARM64="$NAT"

mkdir -p "$RT/java" "$RT/jna" "$RT/lwjgl" "$RT/caciocavallo" "$RT/caciocavallo17"

# ---- JRE 17 / 21：解压 + patchJava 等价操作 ----
for v in 17 21; do
    if [ ! -d "$STAGE/jre$v" ]; then
        mkdir -p "$STAGE/jre$v"
        sh /data/local/tmp/hui-chroot.sh \
            "cd $ASSETS/java/jre$v && tar -xJf universal.tar.xz -C $STAGE/jre$v && tar -xJf bin-arm64.tar.xz -C $STAGE/jre$v"
    fi
    rm -rf "$RT/java/jre$v"
    cp -a "$STAGE/jre$v" "$RT/java/jre$v"
    [ -f "$NAT_ARM64/libawt_xawt.so" ] && cp -f "$NAT_ARM64/libawt_xawt.so" "$RT/java/jre$v/lib/libawt_xawt.so"
    [ -f "$NAT_ARM64/libjsound.so" ] && cp -f "$NAT_ARM64/libjsound.so" "$RT/java/jre$v/lib/libjsound.so"
    [ -f "$RT/java/jre$v/lib/libfreetype.so.6" ] && mv -f "$RT/java/jre$v/lib/libfreetype.so.6" "$RT/java/jre$v/lib/libfreetype.so"
    cp -f "$ASSETS/java/jre$v/version" "$RT/java/jre$v/version"
    chmod 755 "$RT/java/jre$v/bin/"* 2>/dev/null || true
    chmod 755 "$RT/java/jre$v/lib/jspawnhelper" 2>/dev/null || true
    echo "jre$v ok"
done

# ---- LWJGL：按版本拍平 natives ----
for v in $(ls "$ASSETS/lwjgl"); do
    src="$ASSETS/lwjgl/$v/natives/arm64-v8a"
    [ -d "$src" ] || continue
    mkdir -p "$RT/lwjgl/$v"
    cp -rf "$src"/. "$RT/lwjgl/$v"/
done

# ---- JNA ----
for v in $(ls "$ASSETS/jna"); do
    src="$ASSETS/jna/$v/natives/arm64-v8a"
    [ -d "$src" ] || continue
    mkdir -p "$RT/jna/$v"
    cp -rf "$src"/. "$RT/jna/$v"/
done

# ---- caciocavallo（AWT/Cacio 后端）----
cp -rf "$ASSETS/caciocavallo"/. "$RT/caciocavallo"/
cp -rf "$ASSETS/caciocavallo17"/. "$RT/caciocavallo17"/

chown -R "$UID_APP:$UID_APP" "$DATA/app_runtime" 2>/dev/null || true
restorecon -R "$DATA/app_runtime" >/dev/null 2>&1 || true

echo "== 完成 =="
du -sh "$RT"/* 2>/dev/null
