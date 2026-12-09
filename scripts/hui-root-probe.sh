#!/system/bin/sh
# hui-root-probe — capability probe for SukiSU HUI root acquisition.
# Read-only: never mutates leases, profiles or kernel state.
# Output is line-oriented KEY=VALUE so the manager can parse it directly.

set -u
KSUD=/data/adb/ksu/bin/ksud
APD=/data/adb/apd

say() { echo "$1"; }
kv()  { echo "$1=$2"; }

# ---------------------------------------------------------------- device
kv device.model      "$(getprop ro.product.model)"
kv device.codename   "$(getprop ro.product.device)"
kv device.soc        "$(getprop ro.soc.model)"
kv device.android    "$(getprop ro.build.version.release)"
kv device.sdk        "$(getprop ro.build.version.sdk)"
kv device.patch      "$(getprop ro.build.version.security_patch)"
kv device.build_type "$(getprop ro.build.type)"
kv device.tags       "$(getprop ro.build.tags)"
kv device.abi        "$(getprop ro.product.cpu.abilist | cut -d, -f1)"
kv device.selinux    "$(getenforce)"
kv device.kernel     "$(uname -r)"

# ---------------------------------------------------------------- boot chain
kv boot.verified     "$(getprop ro.boot.verifiedbootstate)"
kv boot.flash_locked "$(getprop ro.boot.flash.locked)"
kv boot.lockstate    "$(getprop ro.secureboot.lockstate)"

# ---------------------------------------------------------------- root channel
channel=none
[ -x "$KSUD" ] && channel=ksu
[ -x "$APD" ]  && channel=apatch
[ "$channel" = none ] && [ -x /data/adb/magisk/magisk ] && channel=magisk
[ "$channel" = none ] && command -v su >/dev/null 2>&1 && channel=su_only
kv root.channel "$channel"

if [ "$channel" = ksu ] && [ -x "$KSUD" ]; then
  kv root.ksud_version "$($KSUD --version 2>/dev/null | tr -d '\n')"
  info=$($KSUD debug info 2>/dev/null)
  kv root.kernel_version "$(echo "$info" | sed -n 's/^version: //p')"
  kv root.uapi_version   "$(echo "$info" | sed -n 's/^uapi_version: //p')"
  kv root.runtime_mode   "$(echo "$info" | sed -n 's/^runtime_mode: //p')"
  kv root.lkm            "$(echo "$info" | sed -n 's/^lkm: //p')"
  kv root.features_mask  "$(echo "$info" | sed -n 's/^features: //p')"

  # ------------------------------------------------------------ temporary root tier
  # Tier is decided by CLI surface + kernel UAPI, never by device model.
  tier=UNSUPPORTED
  if $KSUD temporary-root --help >/dev/null 2>&1; then
    tier=NATIVE
  fi
  kv temporary_root.tier "$tier"
  kv temporary_root.lease_dir_exists "$([ -d /data/adb/ksu/temporary-root ] && echo 1 || echo 0)"
  kv temporary_root.watcher_running "$(pgrep -f 'temporary-root watch' >/dev/null 2>&1 && echo 1 || echo 0)"

  # apply 需要 profile JSON 路径；有 apply 才能原子写 profile+lease
  kv temporary_root.apply "$($KSUD temporary-root apply --help >/dev/null 2>&1 && echo 1 || echo 0)"
  kv temporary_root.set_max_seconds 604800

  # manager binding: 租约的 as_manager() 需要 manager 的 appid 与 kernel 记录一致
  kv root.manager_pkg "$(getprop persist.sys.hui.manager 2>/dev/null || settings get global ksu_manager 2>/dev/null || echo '')"
fi

# ---------------------------------------------------------------- one-click paths
kv path.fastboot_boot "$([ "$(getprop ro.boot.flash.locked)" = 1 ] && echo blocked || echo possible)"
kv path.lkm          "$([ "$channel" = ksu ] && echo available || echo needs_install)"
kv path.kernel_exploit "$(echo none_known)"

# ---------------------------------------------------------------- summary
echo
echo "SUMMARY"
echo "-------"
echo "root channel      : $channel"
echo "temp-root tier    : $( [ "$channel" = ksu ] && echo "${tier:-NATIVE}" || echo N/A )"
echo "one-click path    : $( if [ "$channel" != none ]; then echo 'grant_su'; else echo 'none_on_this_image'; fi )"
