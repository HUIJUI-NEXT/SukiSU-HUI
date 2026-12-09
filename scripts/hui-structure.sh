#!/system/bin/sh
# hui-structure — brace-depth validation across the whole app.
#
# Catches the failure mode that automated refactors create: a closer that no longer has an
# opener, or an opener whose closer was swallowed. A compiler catches this too, but it catches
# it two minutes into CI; this catches it in one second, before pushing.
#
#   ./hui-structure.sh [manager-dir]

set -u
# Resolve everything to absolute paths BEFORE cd: a relative helper path breaks the moment the
# working directory changes, and busybox awk then fails once per file instead of once.
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT="${1:-$SCRIPT_DIR/../manager}"
ROOT=$(CDPATH= cd -- "$ROOT" && pwd) || { echo "no such dir"; exit 2; }
cd "$ROOT" || { echo "no such dir: $ROOT"; exit 2; }

AWK="$SCRIPT_DIR/hui-depth.awk"
[ -f "$AWK" ] || { echo "missing helper: $AWK"; exit 2; }

SRC="app/src/main/java core/designsystem/src/main/kotlin ai-api/src"
BAD=0
CHECKED=0

for d in $SRC; do
  [ -d "$d" ] || continue
  for f in $(find "$d" -name "*.kt" 2>/dev/null); do
    CHECKED=$((CHECKED + 1))
    out=$(awk -f "$AWK" "$f" 2>&1)
    if [ -n "$out" ]; then
      printf '%-70s %s\n' "${f#$ROOT/}" "$out"
      BAD=$((BAD + 1))
    fi
  done
done

echo
echo "checked $CHECKED files, $BAD unbalanced"
if [ "$BAD" -gt 0 ]; then
  echo "RESULT: structure broken"
  exit 1
fi
echo "RESULT: every file is brace-balanced"
exit 0
