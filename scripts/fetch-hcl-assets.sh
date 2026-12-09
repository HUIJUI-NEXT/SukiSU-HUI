#!/usr/bin/env bash
# 拉取 HCL 启动器所需的二进制资产（不入库，由 CI 或本机按需下载）。
#
# 为什么不在仓库里：FCL 的 native 库（33 个 .so，65 MB）与 JRE/LWJGL/JNA
# 运行时（139 MB）合计 204 MB，GitHub 上大仓库 clone 与推送都吃不消。
# 这些文件在上游 release 里是公开的，构建前取一次即可。
#
# 用法：
#   ./scripts/fetch-hcl-assets.sh                    # 默认 1.3.4.9 / arm64-v8a
#   FCL_VER=1.3.5.1 ./scripts/fetch-hcl-assets.sh
#   ABIS="arm64-v8a armeabi-v7a" ./scripts/fetch-hcl-assets.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
FCL_VER="${FCL_VER:-1.3.4.9}"
ABI="${ABI:-arm64-v8a}"
MIRROR="${MIRROR:-}"           # 可选：https://ghfast.top/
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

APK="FCL-release-${FCL_VER}-${ABI}.apk"
URL="${MIRROR}https://github.com/FCL-Team/FoldCraftLauncher/releases/download/${FCL_VER}/${APK}"

echo "==> 下载 ${APK}"
curl -L --retry 3 --retry-delay 2 --connect-timeout 30 -o "$TMP/fcl.apk" "$URL"
echo "    大小: $(du -h "$TMP/fcl.apk" | cut -f1)"

echo "==> 解包 native 与 app_runtime"
( cd "$TMP" && unzip -q -o fcl.apk "lib/${ABI}/*" "assets/app_runtime/*" )

DEST_LIB="$ROOT/manager/FCL/src/main/jniLibs/${ABI}"
DEST_ASSETS="$ROOT/manager/FCL/src/main/assets/app_runtime"
mkdir -p "$DEST_LIB" "$DEST_ASSETS"

# bytehook / libc++_shared / datastore_shared_counter 由 Gradle 依赖提供，
# 且 HUI 侧已经升级到 16 KB 对齐的版本，这里不覆盖。
for f in "$TMP/lib/${ABI}"/*.so; do
    n="$(basename "$f")"
    case "$n" in
        libbytehook.so|libc++_shared.so|libdatastore_shared_counter.so)
            echo "    skip $n"
            continue
            ;;
    esac
    cp -f "$f" "$DEST_LIB/$n"
done

rm -rf "$DEST_ASSETS"
cp -rf "$TMP/assets/app_runtime" "$DEST_ASSETS"

echo "==> 结果"
echo "    jniLibs: $(ls "$DEST_LIB" | wc -l) 个 .so / $(du -sh "$DEST_LIB" | cut -f1)"
echo "    assets : $(du -sh "$DEST_ASSETS" | cut -f1)"
echo
echo "注意：这些 .so 若来自 1.3.4.9，LOAD 段是 4 KB 对齐。"
echo "      需要 16 KB 对齐时，用 align16k（见 docs/HCL_MERGE.md 第 6.5 节）再处理一遍。"
