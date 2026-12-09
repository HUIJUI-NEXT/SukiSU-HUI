#!/system/bin/sh
# 只给没有显式 theme 的 activity 补 Theme.FoldCraftLauncher（就地改，不动既有 process）。
# 原因：合并进 HUI 后 <application android:theme> 被宿主 tools:replace 成 Theme.KernelSU，
# 不带 AppCompat 血统，FCL 的 AppCompatActivity 会抛
# "You need to use a Theme.AppCompat theme (or descendant) with this activity"。
set -e
F=/data/local/tmp/sukisu-dev/HUI/manager/FCL/src/main/AndroidManifest.xml
[ -f "$F.bak-theme" ] || cp -p "$F" "$F.bak-theme"

awk '
BEGIN { inTag = 0; buf = "" }
{
    if (!inTag && $0 ~ /^[[:space:]]*<(activity|activity-alias)[[:space:]]*$/) {
        inTag = 1; buf = $0 "\n"; next
    }
    if (inTag) {
        buf = buf $0 "\n"
        if ($0 ~ /\/>[[:space:]]*$/ || $0 ~ /^[[:space:]]*>/) {
            if (buf !~ /android:theme=/) {
                sub(/\n/, "\n            android:theme=\"@style\/Theme.FoldCraftLauncher\"\n", buf)
            }
            printf "%s", buf
            inTag = 0; buf = ""
            next
        }
        next
    }
    print
}' "$F.bak-theme" > "$F"

echo "activity 带 theme 数: $(grep -c 'android:theme="@style/Theme.FoldCraftLauncher"' "$F")"
echo "LAUNCHER 残留: $(grep -c 'category.LAUNCHER' "$F")"
