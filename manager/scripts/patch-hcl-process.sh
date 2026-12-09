#!/system/bin/sh
# 给 FCL 的每个组件标签加 :hcl 进程，已有 process 的改为 :hcl:<原值>
set -e
SRC=/data/local/tmp/sukisu-dev/HUI/manager/FCL/src/main/AndroidManifest.xml.pre-process
OUT=/data/local/tmp/sukisu-dev/HUI/manager/FCL/src/main/AndroidManifest.xml

awk '
BEGIN { inTag = 0; buf = "" }
{
    if (!inTag && $0 ~ /^[[:space:]]*<(activity|activity-alias|service|provider|receiver)[[:space:]]*$/) {
        inTag = 1; buf = $0 "\n"; next
    }
    if (inTag) {
        buf = buf $0 "\n"
        if ($0 ~ /\/>[[:space:]]*$/ || $0 ~ /^[[:space:]]*>/) {
            if (buf ~ /android:process=":crash"/) gsub(/android:process=":crash"/, "android:process=\":hcl:crash\"", buf)
            if (buf ~ /android:process=":jvm"/)   gsub(/android:process=":jvm"/,   "android:process=\":hcl:jvm\"", buf)
            if (buf !~ /android:process=/) sub(/\n/, "\n            android:process=\":hcl\"\n", buf)
            printf "%s", buf
            inTag = 0; buf = ""
            next
        }
        next
    }
    print
}' "$SRC" > "$OUT"

echo "== 组件进程分布 =="
awk '/<(activity|activity-alias|service|provider)[[:space:]]*$/ {c++} /android:process=/ {split($0,a,"\""); p[a[2]]++} END {print "组件块:", c; for (k in p) print "  " k ": " p[k]}' "$OUT"
echo "== 残留的重复 process 检查（应为空）=="
awk '/android:process/ {n++} END {print "process 行数:", n}' "$OUT"
