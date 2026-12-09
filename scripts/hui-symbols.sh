#!/system/bin/sh
# hui-symbols — resolve every in-project import to a declaration.
#
# A compiler does this properly. Without one, this catches the failure mode refactors actually
# cause: a symbol gets renamed or deleted, the import stays, and the build dies two minutes into
# CI. It is a safety net, not a type checker.
#
#   ./hui-symbols.sh [manager-dir]
#
# Generated names (R, BuildConfig) have no source declaration; they are whitelisted.

set -u
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT="${1:-$SCRIPT_DIR/../manager}"
ROOT=$(CDPATH= cd -- "$ROOT" && pwd) || { echo "no such dir"; exit 2; }
cd "$ROOT" || { echo "no such dir: $ROOT"; exit 2; }

SRC="app/src/main/java ai-api/src core/designsystem/src/main/kotlin"
AWKDECL="$SCRIPT_DIR/hui-decls.awk"
[ -f "$AWKDECL" ] || { echo "missing helper: $AWKDECL"; exit 2; }

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

# ---------------------------------------------------------------- index
: > "$WORK/decls"
for d in $SRC; do
  [ -d "$d" ] || continue
  # Kotlin and Java both count: magica/ is Java and its classes are imported by name.
  find "$d" -name "*.kt" -exec awk -f "$AWKDECL" {} + 2>/dev/null >> "$WORK/decls"
  find "$d" -name "*.java" -exec awk -f "$AWKDECL" {} + 2>/dev/null >> "$WORK/decls"
done
# names the build system generates, plus AIDL/parcelize output
cat >> "$WORK/decls" <<'GEN'
R
BuildConfig
gen
GEN
sort -u "$WORK/decls" -o "$WORK/decls"

echo "== declaration index: $(grep -c . "$WORK/decls") names =="

# ---------------------------------------------------------------- imports
for d in $SRC; do
  [ -d "$d" ] || continue
  grep -rEh "^import io\.github\.mangi\.hui\." "$d" 2>/dev/null
done | sed -E 's/^import //; s/[ \t]+$//' | sort -u > "$WORK/imports"

echo "== in-project imports: $(grep -c . "$WORK/imports") =="
echo

: > "$WORK/missing"
while read -r imp; do
  [ -n "$imp" ] || continue
  # "Foo as Bar" -> Foo
  base=$(printf '%s' "$imp" | sed -E 's/[ \t]+as[ \t]+.*$//')
  case "$base" in
    *"*") continue ;;
  esac
  last=$(printf '%s' "$base" | sed -E 's/.*\.//')
  printf '%s' "$last" | grep -qE '^[A-Za-z_][A-Za-z0-9_]*$' || continue

  if grep -qx "$last" "$WORK/decls"; then
    continue
  fi

  # Enum entries and companion constants are imported through the enclosing type
  # (UninstallType.NONE), so resolve the parent instead of the entry itself.
  if printf '%s' "$base" | grep -qE '\.[A-Z][A-Z0-9_]*$'; then
    parent=$(printf '%s' "$base" | sed -E 's/\.[A-Z][A-Z0-9_]*$//' | sed -E 's/.*\.//')
    if grep -qx "$parent" "$WORK/decls"; then
      continue
    fi
  fi

  printf '%-40s <- %s\n' "$last" "$imp" >> "$WORK/missing"
done < "$WORK/imports"

N=$(grep -c . "$WORK/missing" 2>/dev/null | tr -d ' ')
if [ "${N:-0}" -gt 0 ]; then
  echo "== unresolved ($N) =="
  head -40 "$WORK/missing"
  echo
  echo "RESULT: $N unresolved imports"
  exit 1
fi

echo "RESULT: every in-project import resolves"
exit 0
