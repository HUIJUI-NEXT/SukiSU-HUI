#!/system/bin/sh
# hui-preflight — static checks that catch the mistakes a compiler would catch first,
# plus the identity regressions a rename always introduces. No JDK, no SDK needed.
#
#   ./hui-preflight.sh [manager-dir]
#
# Exit 0 = clean, 1 = findings.

set -u
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT="${1:-$SCRIPT_DIR/../manager}"
ROOT=$(CDPATH= cd -- "$ROOT" && pwd) || { echo "no such dir"; exit 2; }
cd "$ROOT" || { echo "no such dir: $ROOT"; exit 2; }

fail=0
say() { printf '%s\n' "$1"; }
section() { printf '\n== %s ==\n' "$1"; }

# ---------------------------------------------------------------- identity
section "1 · upstream identity leftovers"
l1=$(grep -rlF "com.sukisu.nova" app/src ai-api/src 2>/dev/null | head -10)
l2=$(grep -rlF "SukiSU_Nova" app/src ai-api/src 2>/dev/null | head -10)
l3=$(grep -rlF "sukisu_nova" app/src ai-api/src 2>/dev/null | head -10)
if [ -n "$l1$l2$l3" ]; then
  [ -n "$l1" ] && { say "com.sukisu.nova:"; echo "$l1"; fail=1; }
  [ -n "$l2" ] && { say "SukiSU_Nova:";   echo "$l2"; fail=1; }
  [ -n "$l3" ] && { say "sukisu_nova:";   echo "$l3"; fail=1; }
else
  say "ok: no upstream identifiers"
fi

# ---------------------------------------------------------------- JNI symbols
section "2 · JNI symbol prefix vs package"
NS=$(sed -n 's/^[[:space:]]*namespace = "\(.*\)"/\1/p' app/build.gradle.kts | head -1)
EXPECT="Java_$(printf '%s' "$NS" | tr '.' '_')_"
say "namespace      : $NS"
say "expected prefix: $EXPECT"
bad=0
for sym in $(grep -o 'Java_[A-Za-z0-9_]*' app/src/main/cpp/jni.cc 2>/dev/null | sort -u); do
  case "$sym" in
    "$EXPECT"*) ;;
    *) say "MISMATCH       : $sym"; bad=1; fail=1 ;;
  esac
done
if [ "$bad" -eq 0 ]; then
  n=$(grep -c 'Java_[A-Za-z0-9_]*' app/src/main/cpp/jni.cc 2>/dev/null)
  say "ok: all JNI symbols match ($n lines)"
fi

# FindClass strings must match too
for c in $(grep -o '"[a-z0-9/]*/Natives\$Profile"' app/src/main/cpp/jni.cc 2>/dev/null | tr -d '"'); do
  case "$c" in
    "$(printf '%s' "$NS" | tr '.' '/')"*) say "ok: FindClass $c" ;;
    *) say "MISMATCH FindClass: $c"; fail=1 ;;
  esac
done

# ---------------------------------------------------------------- resources
section "3 · R.string references resolve"
TMP=$(mktemp -d)
# Only the app's own R: exclude android.R / AiR / any other module-qualified R.
grep -rhoE "(^|[^A-Za-z0-9_.])R\.string\.[A-Za-z0-9_]*" app/src/main/java 2>/dev/null \
  | sed 's/.*R\.string\.//' | sort -u > "$TMP/used.txt"
for f in app/src/main/res/values/*.xml; do
  sed -n 's/.*<string name="\([A-Za-z0-9_]*\)".*/\1/p' "$f"
done | sort -u > "$TMP/defined.txt"
# app_name is injected by resValue() in build.gradle.kts, not by an XML file
printf 'app_name\n' >> "$TMP/defined.txt"
sort -u "$TMP/defined.txt" -o "$TMP/defined.txt"
comm -23 "$TMP/used.txt" "$TMP/defined.txt" > "$TMP/missing.txt" 2>/dev/null \
  || awk 'NR==FNR{d[$0];next} !($0 in d)' "$TMP/defined.txt" "$TMP/used.txt" > "$TMP/missing.txt"
MISSING=$(wc -l < "$TMP/missing.txt" | tr -d ' ')
say "used: $(wc -l < "$TMP/used.txt" | tr -d ' ')  defined: $(wc -l < "$TMP/defined.txt" | tr -d ' ')  missing: $MISSING"
if [ "$MISSING" != "0" ]; then
  head -20 "$TMP/missing.txt"; fail=1
else
  say "ok: all R.string references exist"
fi

section "4 · zh-rCN covers every HUI string file"
for path in app/src/main/res/values/strings_hui_*.xml; do
  [ -f "$path" ] || continue
  name=$(basename "$path")
  zh="app/src/main/res/values-zh-rCN/$name"
  if [ ! -f "$zh" ]; then say "missing zh-rCN/$name"; fail=1; continue; fi
  sed -n 's/.*<string name="\([A-Za-z0-9_]*\)".*/\1/p' "$path" | sort -u > "$TMP/a"
  sed -n 's/.*<string name="\([A-Za-z0-9_]*\)".*/\1/p' "$zh" | sort -u > "$TMP/b"
  if cmp -s "$TMP/a" "$TMP/b"; then
    say "ok: $name ($(wc -l < "$TMP/a" | tr -d ' ') keys)"
  else
    say "KEY MISMATCH: $name"; diff "$TMP/a" "$TMP/b" 2>/dev/null | head -12; fail=1
  fi
done

# ---------------------------------------------------------------- routes
section "5 · Route objects have nav entries"
for r in $(sed -n 's/.*data object \([A-Za-z0-9_]*\) : Route.*/\1/p' app/src/main/java/com/sukisu/hui/ui/navigation3/Routes.kt); do
  if grep -qF "entry<Route.$r>" app/src/main/java/com/sukisu/hui/ui/MainActivity.kt; then :; else
    case "$r" in
      # composite screens reached through their pager hosts, not a standalone entry
      Home|SuperUser|Module|Settings) : ;;
      *) say "no entry<Route.$r>"; fail=1 ;;
    esac
  fi
done
[ "$fail" -eq 0 ] && say "ok: every Route object has an entry"

# ---------------------------------------------------------------- syntax shape
section "6 · brace balance (new files)"
for f in \
  app/src/main/java/com/sukisu/hui/rootx/RootProbe.kt \
  app/src/main/java/com/sukisu/hui/rootx/OneClickRoot.kt \
  app/src/main/java/com/sukisu/hui/rootx/TemporaryRootLease.kt \
  app/src/main/java/com/sukisu/hui/hotops/HotReboot.kt \
  app/src/main/java/com/sukisu/hui/hotops/HotModuleInstaller.kt \
  app/src/main/java/com/sukisu/hui/hotops/ModuleLevelDetector.kt \
  app/src/main/java/com/sukisu/hui/ui/screen/rootx/RootAcquisitionScreen.kt \
  app/src/main/java/com/sukisu/hui/ui/screen/rootx/RootSections.kt \
  app/src/main/java/com/sukisu/hui/ui/screen/hotops/HotOpsScreen.kt \
  app/src/main/java/com/sukisu/hui/ui/screen/hotops/HotOpSections.kt \
  app/src/main/java/com/sukisu/hui/ui/screen/settings/tools/HuiHotToolsSection.kt \
  core/designsystem/src/main/kotlin/com/sukisu/hui/design/theme/HuiTheme.kt \
  core/designsystem/src/main/kotlin/com/sukisu/hui/design/motion/HuiTransitions.kt \
  core/designsystem/src/main/kotlin/com/sukisu/hui/design/motion/HuiDrawMotion.kt \
  core/designsystem/src/main/kotlin/com/sukisu/hui/design/component/HuiSurfaces.kt \
  core/designsystem/src/main/kotlin/com/sukisu/hui/design/component/HuiTiles.kt \
  core/designsystem/src/main/kotlin/com/sukisu/hui/design/component/HuiPulse.kt \
  core/designsystem/src/main/kotlin/com/sukisu/hui/design/component/HuiStatus.kt \
  core/designsystem/src/main/kotlin/com/sukisu/hui/design/component/HuiNavigation.kt ; do
  [ -f "$f" ] || { say "absent: $f"; fail=1; continue; }
  o=$(tr -cd '{' < "$f" | wc -c | tr -d ' ')
  c=$(tr -cd '}' < "$f" | wc -c | tr -d ' ')
  if [ "$o" = "$c" ]; then :; else say "UNBALANCED $f  { $o  } $c"; fail=1; fi
done
[ "$fail" -eq 0 ] && say "ok: balanced"

rm -rf "$TMP"
printf '\n'
if [ "$fail" -eq 0 ]; then say "RESULT: clean"; else say "RESULT: findings above"; fi
exit "$fail"
