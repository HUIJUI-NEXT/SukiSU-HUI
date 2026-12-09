#!/system/bin/sh
# hui-code-health — measures the manager tree so refactoring is driven by numbers, not opinion.
#
#   ./hui-code-health.sh [manager-dir] [--top N] [--write baseline.txt]
#
# Reports: size distribution, god files, long functions, draw-phase animation coverage,
# coroutine hygiene, and state-holder count. Exit 1 when a hard budget is exceeded.

set -u
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
# First argument is the manager dir only when it is not a flag.
case "${1:-}" in
  --*) ROOT="$SCRIPT_DIR/../manager" ;;
  "")  ROOT="$SCRIPT_DIR/../manager" ;;
  *)   ROOT="$1"; shift ;;
esac
ROOT=$(CDPATH= cd -- "$ROOT" && pwd) || { echo "no such dir"; exit 2; }
TOP=15
OUT=""
while [ $# -gt 0 ]; do
  case "$1" in
    --top) TOP="$2"; shift 2 ;;
    --write) OUT="$2"; shift 2 ;;
    *) shift ;;
  esac
done

cd "$ROOT" || { echo "no such dir: $ROOT"; exit 2; }

SRC=app/src/main/java
DS=core/designsystem/src/main/kotlin

# ---------------------------------------------------------------- budgets
# Ratchets, not targets. Each constant is set to the value the tree measures *today*; CI fails
# when a number grows. Lower a constant in the same commit that removes the offending code.
BUDGET_P95=669          # p95 file length (measured 669)
BUDGET_MAX=3024         # largest file (measured 3024, SettingsViewModel.kt)
BUDGET_LONG_FN=120      # a function body over this is a split candidate
BUDGET_LONG_COUNT=39   # functions over BUDGET_LONG_FN (measured 39)
BUDGET_GOD=15           # files over 800 lines (measured 15)

fail=0

emit() {
  if [ -n "$OUT" ]; then printf '%s\n' "$1" >> "$OUT" 2>/dev/null || true; fi
  # 输出可能被 `| head -n` 提前关闭（SIGPIPE），不能让它把整脚本判成失败
  printf '%s\n' "$1" 2>/dev/null || true
}

[ -n "$OUT" ] && : > "$OUT"

# ---------------------------------------------------------------- inventory
FILES=$(find $SRC $DS -name "*.kt" 2>/dev/null)
N=$(printf '%s\n' "$FILES" | grep -c . )
LINES=$(cat $FILES 2>/dev/null | wc -l | tr -d ' ')
SORTED=$(find $SRC $DS -name "*.kt" -exec wc -l {} + 2>/dev/null | grep -v total | sort -n)

emit "== inventory =="
emit "kotlin files   : $N"
emit "total lines    : $LINES"
if [ "$N" -gt 0 ]; then
  MEDIAN=$(printf '%s\n' "$SORTED" | awk '{a[NR]=$1} END{print a[int((NR+1)/2)]}')
  P95=$(printf '%s\n' "$SORTED" | awk '{a[NR]=$1} END{print a[int(NR*0.95)]}')
  MAX=$(printf '%s\n' "$SORTED" | awk 'END{print $1}')
  emit "median file    : $MEDIAN lines"
  emit "p95 file       : $P95 lines   (ratchet $BUDGET_P95)"
  emit "max file       : $MAX lines   (ratchet $BUDGET_MAX)"
  [ "$MAX" -gt "$BUDGET_MAX" ] && { emit "OVER BUDGET: largest file $MAX > $BUDGET_MAX"; fail=1; }
  [ "$P95" -gt "$BUDGET_P95" ] && { emit "OVER BUDGET: p95 $P95 > $BUDGET_P95"; fail=1; }
fi

# ---------------------------------------------------------------- god files
emit ""
emit "== god files (top $TOP by length) =="
printf '%s\n' "$SORTED" | sort -rn | grep -v total | head -"$TOP" | while read -r n f; do
  emit "$(printf '%6s  %s' "$n" "$(basename "$f")")"
done
GOD=$(printf '%s\n' "$SORTED" | awk '$1>800' | wc -l | tr -d ' ')
emit "files > 800 lines: $GOD   (ratchet $BUDGET_GOD)"
[ "$GOD" -gt "$BUDGET_GOD" ] && { emit "OVER BUDGET: $GOD god files > $BUDGET_GOD"; fail=1; }

# ---------------------------------------------------------------- long functions
emit ""
emit "== functions over $BUDGET_LONG_FN lines =="
LONG=0
AWK="$SCRIPT_DIR/hui-fnlen.awk"
[ -f "$AWK" ] || AWK="$ROOT/../scripts/hui-fnlen.awk"
: > /tmp/hui-longfn.$$
for f in $FILES; do
  awk -v BUDGET="$BUDGET_LONG_FN" -v FILE="$(basename "$f")" -f "$AWK" "$f" 2>/dev/null >> /tmp/hui-longfn.$$
done

sort -rn /tmp/hui-longfn.$$ 2>/dev/null | head -"$TOP" | while read -r line; do emit "$line"; done
LONG=$(grep -c . /tmp/hui-longfn.$$ 2>/dev/null | tr -d ' ')
emit "over threshold: $LONG functions   (ratchet $BUDGET_LONG_COUNT, may not grow)"
[ "$LONG" -gt "$BUDGET_LONG_COUNT" ] && { emit "OVER BUDGET: $LONG > $BUDGET_LONG_COUNT"; fail=1; }
rm -f /tmp/hui-longfn.$$

# ---------------------------------------------------------------- animation
emit ""
emit "== animation coverage =="
av=$(grep -rn "AnimatedVisibility" $SRC 2>/dev/null | wc -l | tr -d ' ')
ac=$(grep -rn "AnimatedContent" $SRC 2>/dev/null | wc -l | tr -d ' ')
# busybox grep needs -E for alternation; plain "a\|b" silently matches nothing.
af=$(grep -rEn "animate(Float|Dp|Color|Int|Offset)AsState" $SRC 2>/dev/null | wc -l | tr -d ' ')
gl=$(grep -rn "graphicsLayer" $SRC $DS 2>/dev/null | wc -l | tr -d ' ')
it=$(grep -rn "rememberInfiniteTransition" $SRC $DS 2>/dev/null | wc -l | tr -d ' ')
ut=$(grep -rn "updateTransition" $SRC $DS 2>/dev/null | wc -l | tr -d ' ')
emit "AnimatedVisibility     : $av"
emit "AnimatedContent        : $ac   (content swaps)"
emit "animate*AsState        : $af"
emit "graphicsLayer          : $gl   (draw-phase transforms; 0 means every animation pays relayout)"
emit "rememberInfiniteTransition: $it   (shimmer / breathing)"
emit "updateTransition       : $ut   (coordinated multi-property)"
[ "$gl" -eq 0 ] && { emit "GAP: no draw-phase transforms — animated properties are recomposing layout"; }

# ---------------------------------------------------------------- hygiene
emit ""
emit "== coroutine / thread hygiene =="
gs=$(grep -rn "GlobalScope" $SRC 2>/dev/null | wc -l | tr -d ' ')
rb=$(grep -rn "runBlocking" $SRC 2>/dev/null | wc -l | tr -d ' ')
ts=$(grep -rn "Thread.sleep" $SRC 2>/dev/null | wc -l | tr -d ' ')
npe=$(grep -rEn '!!([^.=]|$)' $SRC 2>/dev/null \
  | sed -E 's://.*$::' \
  | grep -E '!!([^.=]|$)' \
  | wc -l | tr -d ' ')
todo=$(grep -rn 'TODO(' $SRC 2>/dev/null | wc -l | tr -d ' ')
emit "GlobalScope            : $gs   (budget 0)"
emit "runBlocking            : $rb"
emit "Thread.sleep           : $ts   (budget 0)"
emit "!! assertions          : $npe   (budget 0)"
emit "TODO()                 : $todo"
[ "$gs" -gt 0 ] && { emit "OVER BUDGET: GlobalScope"; fail=1; }
[ "$ts" -gt 0 ] && { emit "OVER BUDGET: Thread.sleep"; fail=1; }
[ "$npe" -gt 0 ] && { emit "OVER BUDGET: !! assertions"; fail=1; }

# ---------------------------------------------------------------- structure
emit ""
emit "== structure =="
objs=$(grep -rEn "^(internal |private )?object " $SRC 2>/dev/null | wc -l | tr -d ' ')
vms=$(grep -rln ": ViewModel()" $SRC 2>/dev/null | wc -l | tr -d ' ')
compos=$(grep -rn "@Composable" $SRC $DS 2>/dev/null | wc -l | tr -d ' ')
emit "top-level objects      : $objs   (manual singletons; DI would be fewer)"
emit "ViewModels             : $vms"
emit "@Composable functions  : $compos"

emit ""
if [ "$fail" -eq 0 ]; then emit "RESULT: within budget"; else emit "RESULT: budget exceeded"; fi
exit "$fail"
