#!/system/bin/sh
# hui_root_probe.sh — read-only capability probe for the root screen.
#
# Runs under root via the su channel. Prints one KEY=VALUE per line, which RootProbe parses.
# Touches nothing: no lease writes, no profile writes, no property changes.
#
# Kept as a raw resource instead of a Kotlin string literal so the shell syntax stays readable
# and free of `$` escaping gymnastics.

p() { getprop "$1"; }

echo "model=$(p ro.product.model)"
echo "codename=$(p ro.product.device)"
echo "soc=$(p ro.soc.model)"
echo "android=$(p ro.build.version.release)"
echo "sdk=$(p ro.build.version.sdk)"
echo "patch=$(p ro.build.version.security_patch)"
echo "build_type=$(p ro.build.type)"
echo "tags=$(p ro.build.tags)"
echo "abi=$(p ro.product.cpu.abilist | cut -d, -f1)"
echo "selinux=$(getenforce)"
echo "kernel=$(uname -r)"
echo "vb=$(p ro.boot.verifiedbootstate)"
echo "flash_locked=$(p ro.boot.flash.locked)"

K=/data/adb/ksu/bin/ksud
ch=none
[ -x "$K" ] && ch=ksu
[ -x /data/adb/apd ] && ch=apatch
[ "$ch" = none ] && [ -x /data/adb/magisk/magisk ] && ch=magisk
[ "$ch" = none ] && command -v su >/dev/null 2>&1 && ch=su_only
echo "channel=$ch"

if [ "$ch" = ksu ]; then
  echo "ksud=$("$K" --version 2>/dev/null | tr -d '\n')"
  i=$("$K" debug info 2>/dev/null)
  echo "kver=$(echo "$i" | sed -n 's/^version: //p')"
  echo "uapi=$(echo "$i" | sed -n 's/^uapi_version: //p')"
  echo "mode=$(echo "$i" | sed -n 's/^runtime_mode: //p')"
  echo "feat=$(echo "$i" | sed -n 's/^features: //p')"
  "$K" temporary-root --help >/dev/null 2>&1 && echo "tr=1" || echo "tr=0"
  "$K" temporary-root apply --help >/dev/null 2>&1 && echo "trapply=1" || echo "trapply=0"
fi

[ -d /data/adb/ksu/temporary-root ] && echo "leasedir=1" || echo "leasedir=0"
pgrep -f 'temporary-root watch' >/dev/null 2>&1 && echo "watcher=1" || echo "watcher=0"

s=$(p persist.sys.hui.manager)
[ -z "$s" ] && s=$(settings get global ksu_manager 2>/dev/null)
echo "manager=$s"
