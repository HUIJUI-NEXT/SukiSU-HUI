#!/usr/bin/env bash
# CI/本机通用：把 FCL 的 native 库统一改到 16 KB 页对齐，并校验结果。
#
# 为什么需要：FCL 1.3.4.9 官方包里的 .so 仍是 4 KB 页对齐（p_align=0x1000），
# Android 15+ 会因此弹兼容性提示，16 KB 页设备上直接加载失败。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LIB="$ROOT/manager/FCL/src/main/jniLibs/arm64-v8a"
TOOL_SRC="$ROOT/tools/align16k.c"
BIN="$(mktemp -d)/align16k"

[ -d "$LIB" ] || { echo "缺少 $LIB，先跑 scripts/fetch-hcl-assets.sh" >&2; exit 1; }
[ -f "$TOOL_SRC" ] || { echo "缺少 $TOOL_SRC" >&2; exit 1; }

cc -O2 -o "$BIN" "$TOOL_SRC"

shopt -s nullglob
libs=("$LIB"/*.so)
[ "${#libs[@]}" -gt 0 ] || { echo "$LIB 下没有 .so" >&2; exit 1; }

"$BIN" "${libs[@]}"

bad=0
total=0
for f in "${libs[@]}"; do
    while read -r type off vaddr phys filesz memsz rest; do
        [ "$type" = "LOAD" ] || continue
        align="${rest##* }"
        o=$((off)); v=$((vaddr)); a=$((align))
        total=$((total + 1))
        if [ $(( (v - o) % 16384 )) -ne 0 ] || [ "$a" -lt 16384 ]; then
            echo "BAD $(basename "$f") offset=$off vaddr=$vaddr align=$align"
            bad=$((bad + 1))
        fi
    done < <(readelf -lW "$f" | grep ' LOAD' | tr -s ' ')
done

echo "checked=$total bad=$bad"
[ "$bad" -eq 0 ]
