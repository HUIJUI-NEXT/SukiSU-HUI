#!/system/bin/sh
# 把 HCL-Pro 需要的 Gradle 版本目录条目并入 HUI 的 libs.versions.toml（只加缺失键）
set -e
T=/data/local/tmp/sukisu-dev/HUI/manager/gradle/libs.versions.toml
[ -f "$T.orig-hcl" ] || cp -p "$T" "$T.orig-hcl"
SRC="$T.orig-hcl"

TMPV=/data/local/tmp/.hcl_versions.toml
TMPP=/data/local/tmp/.hcl_plugins.toml
TMPL=/data/local/tmp/.hcl_libraries.toml

cat > "$TMPV" <<'EOF'

# ---- HCL-Pro (MC launcher framework) ----
compileSdk = "37"
minSdk = "26"
targetSdk = "37"
datastore = "1.2.1"
coreKtx = "1.17.0"
recyclerview = "1.4.0"
coroutines = "1.10.2"
nanohttpd = "2.3.1"
opennbt = "1.5"
lz4 = "1.10.4.1"
gson = "2.11.0"
appcompat = "1.7.1"
viewpager2 = "1.1.0"
material = "1.13.0"
constraintlayout = "2.2.1"
glide = "4.16.0"
touchcontroller = "0.0.5"
paletteKtx = "1.0.0"
gamepadRemapper = "2.0.3"
commonsIo = "2.16.1"
tomlj = "1.1.1"
constantPoolScanner = "1.2"
jsoup = "1.18.3"
jelf = "0.9.0"
bytehook = "1.0.10"
chardet = "2.5.0"
junrar = "7.5.5"
jspecify = "1.0.0"
androidxTestExtJunit = "1.2.1"
androidxTestRunner = "1.6.2"
room = "2.8.5"
ksp = "2.4.20-1.0.28"
EOF

cat > "$TMPP" <<'EOF'

# ---- HCL-Pro plugins ----
android-library = { id = "com.android.library", version.ref = "agp" }
ksp = { id = "com.google.devtools.ksp", version.ref = "ksp" }
EOF

cat > "$TMPL" <<'EOF'

# ---- HCL-Pro (MC launcher framework) ----
desugar-jdk-libs = { group = "com.android.tools", name = "desugar_jdk_libs", version.ref = "desugarJdkLibs" }
core-ktx = { group = "androidx.core", name = "core-ktx", version.ref = "coreKtx" }
lifecycle-runtime-ktx = { group = "androidx.lifecycle", name = "lifecycle-runtime-ktx", version.ref = "lifecycle" }
lifecycle-viewmodel = { group = "androidx.lifecycle", name = "lifecycle-viewmodel", version.ref = "lifecycle" }
lifecycle-viewmodel-ktx = { group = "androidx.lifecycle", name = "lifecycle-viewmodel-ktx", version.ref = "lifecycle" }
recyclerview = { group = "androidx.recyclerview", name = "recyclerview", version.ref = "recyclerview" }
coroutines-android = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-android", version.ref = "coroutines" }
datastore = { module = "androidx.datastore:datastore", version.ref = "datastore" }
nanohttpd = { group = "org.nanohttpd", name = "nanohttpd", version.ref = "nanohttpd" }
opennbt = { group = "com.github.steveice10", name = "opennbt", version.ref = "opennbt" }
lz4 = { group = "org.glavo", name = "lz4-java", version.ref = "lz4" }
gson = { group = "com.google.code.gson", name = "gson", version.ref = "gson" }
appcompat = { group = "androidx.appcompat", name = "appcompat", version.ref = "appcompat" }
androidx-viewpager2 = { group = "androidx.viewpager2", name = "viewpager2", version.ref = "viewpager2" }
material = { group = "com.google.android.material", name = "material", version.ref = "material" }
constraintlayout = { group = "androidx.constraintlayout", name = "constraintlayout", version.ref = "constraintlayout" }
glide = { group = "com.github.bumptech.glide", name = "glide", version.ref = "glide" }
touchcontroller = { group = "top.fifthlight.touchcontroller", name = "proxy-client-android", version.ref = "touchcontroller" }
palette-ktx = { group = "androidx.palette", name = "palette-ktx", version.ref = "paletteKtx" }
gamepad-remapper = { group = "com.github.Mathias-Boulay", name = "android_gamepad_remapper", version.ref = "gamepadRemapper" }
commons-io = { group = "commons-io", name = "commons-io", version.ref = "commonsIo" }
tomlj = { group = "org.tomlj", name = "tomlj", version.ref = "tomlj" }
constant-pool-scanner = { group = "org.jenkins-ci", name = "constant-pool-scanner", version.ref = "constantPoolScanner" }
jsoup = { group = "org.jsoup", name = "jsoup", version.ref = "jsoup" }
jelf = { group = "net.fornwall", name = "jelf", version.ref = "jelf" }
bytehook = { group = "com.bytedance", name = "bytehook", version.ref = "bytehook" }
chardet = { module = "org.glavo:chardet", version.ref = "chardet" }
junrar = { group = "com.github.junrar", name = "junrar", version.ref = "junrar" }
jspecify = { module = "org.jspecify:jspecify", version.ref = "jspecify" }
androidx-test-ext-junit = { group = "androidx.test.ext", name = "junit", version.ref = "androidxTestExtJunit" }
androidx-test-runner = { group = "androidx.test", name = "runner", version.ref = "androidxTestRunner" }
room-runtime = { group = "androidx.room", name = "room-runtime", version.ref = "room" }
room-ktx = { group = "androidx.room", name = "room-ktx", version.ref = "room" }
room-compiler = { group = "androidx.room", name = "room-compiler", version.ref = "room" }
EOF

# versions 插到 [plugins] 前；plugins 插到 [libraries] 前；libraries 追加到末尾
awk -v v="$(cat "$TMPV")" -v p="$(cat "$TMPP")" '
  /^\[plugins\]/ && !d1 { print v; d1=1 }
  /^\[libraries\]/ && !d2 { print p; d2=1 }
  { print }
' "$SRC" > "$T.new"
cat "$TMPL" >> "$T.new"
mv "$T.new" "$T"
rm -f "$TMPV" "$TMPP" "$TMPL"

echo "== 行数 =="; wc -l "$T"
echo "== 重复键(应为空) =="; grep -o "^[a-zA-Z0-9._-]* = " "$T" | sort | uniq -d
echo "== 段顺序 =="; grep -n "^\[" "$T"
