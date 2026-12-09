#!/system/bin/sh
# hui-verify — run every static check. This is what CI runs before Gradle, because these
# checks fail in seconds while a Gradle round-trip costs minutes, and they cover the classes of
# error a rename or an automated refactor actually introduces.
#
#   ./hui-verify.sh [manager-dir]

set -u
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT="${1:-$HERE/../manager}"
ROOT=$(CDPATH= cd -- "$ROOT" && pwd) || { echo "no such dir: $ROOT"; exit 2; }

rc=0
step() {
  label="$1"
  shift
  printf '\n── %s ─────────────────────────────────────────\n' "$label"
  "$@" || rc=1
}

step "structure (brace depth)"   sh "$HERE/hui-structure.sh" "$ROOT"
step "symbols (imports resolve)" sh "$HERE/hui-symbols.sh" "$ROOT"
step "identity + resources"      sh "$HERE/hui-preflight.sh" "$ROOT"
step "code health (ratchets)"    sh "$HERE/hui-code-health.sh" "$ROOT"

printf '\n════════════════════════════════════════════════\n'
if [ "$rc" -eq 0 ]; then
  printf 'VERIFY: all checks passed\n'
else
  printf 'VERIFY: at least one check failed (see above)\n'
fi
exit "$rc"
