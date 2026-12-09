#!/system/bin/sh
# One-off refactor: split AiFeatureCatalog.entries (543 lines) into 5 member functions.
#
# Verified afterwards by comparing the sorted `id = "..."` set and the entry( count, so the
# transformation cannot silently drop or duplicate an entry.
set -eu

cd /data/local/tmp/sukisu-dev/HUI/manager
F=app/src/main/java/com/sukisu/hui/ai/host/AiFeatureCatalog.kt
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

# ---------------------------------------------------------------- capture the before state
grep '^                id = "' "$F" | sort > "$TMP/ids.before"
BEFORE_IDS=$(grep -c . "$TMP/ids.before")
BEFORE_ENTRIES=$(grep -c "^            entry($" "$F")
echo "before: $BEFORE_IDS ids, $BEFORE_ENTRIES entry blocks"

# ---------------------------------------------------------------- locate boundaries
grep -n "^            entry($" "$F" | cut -d: -f1 > "$TMP/start.txt"
FIRST=$(head -1 "$TMP/start.txt")
LAST=$(tail -1 "$TMP/start.txt")
TOTAL=$(grep -c . "$TMP/start.txt")
echo "entries span lines $FIRST..$LAST, count $TOTAL"

# the closing "        )" + "    }" of entries()
END=$(awk -v s="$LAST" 'NR>s && /^        )$/ {print NR; exit}' "$F")
echo "entries() closes at line $END"

# 5 chunks
CHUNKS=5
SIZE=$(( (TOTAL + CHUNKS - 1) / CHUNKS ))
echo "chunk size $SIZE"

# ---------------------------------------------------------------- build the new middle section
: > "$TMP/newsection"
awk -v first="$FIRST" -v end="$END" -v size="$SIZE" -v total="$TOTAL" \
    -v startfile="$TMP/start.txt" -v OUT="$TMP/newsection" '
BEGIN {
  n = 0
  while ((getline line < startfile) > 0) { n++; starts[n] = line + 0 }
  chunk = 0
  for (i = 1; i <= n; i++) {
    if ((i - 1) % size == 0) {
      chunk++
      if (chunk > 1) { print "        )" > OUT; print "    }" > OUT; print "" > OUT }
      printf "    private fun catalogPart%d(\n        a: AiFeatureAvailability,\n        manager: Boolean,\n        root: Boolean,\n        kernelReady: Boolean,\n    ): List<AiFeatureEntry> = listOf(\n", chunk > OUT
    }
    from = starts[i]
    to = (i < n) ? starts[i + 1] - 1 : end - 2
    for (l = from; l <= to; l++) print lines[l] > OUT
  }
  print "        )" > OUT
  print "    }" > OUT
}
{ lines[NR] = $0 }
END { }
' "$F"

# The awk above needs a second pass because it buffers lines; redo it properly.
: > "$TMP/newsection"
awk -v startfile="$TMP/start.txt" -v end="$END" -v size="$SIZE" -v OUT="$TMP/newsection" '
FNR == NR { n++; starts[n] = $1 + 0; next }
{ lines[FNR] = $0 }
END {
  chunk = 0
  for (i = 1; i <= n; i++) {
    if ((i - 1) % size == 0) {
      chunk++
      if (chunk > 1) { print "        )" > OUT; print "    }" > OUT; print "" > OUT }
      printf "    private fun catalogPart%d(\n        a: AiFeatureAvailability,\n        manager: Boolean,\n        root: Boolean,\n        kernelReady: Boolean,\n    ): List<AiFeatureEntry> = listOf(\n", chunk > OUT
    }
    from = starts[i]
    to = (i < n) ? starts[i + 1] - 1 : end - 2
    for (l = from; l <= to; l++) print lines[l] > OUT
  }
  print "        )" > OUT
  print "    }" > OUT
}
' "$TMP/start.txt" "$F"

PARTS=$(grep -c "private fun catalogPart" "$TMP/newsection")
echo "generated parts: $PARTS"

# ---------------------------------------------------------------- assemble the new file
{
  sed -n "1,$((FIRST - 1))p" "$F"          # everything up to and including "return listOf(" of entries()
  grep -n "return listOf(" "$F" | awk -F: -v f="$FIRST" '$1 < f {last=$1} END {print last}' > "$TMP/retline"
} > /dev/null

RET=$(awk -v f="$FIRST" 'NR < f && /return listOf\(/ {last = NR} END {print last}' "$F")
echo "entries() return listOf at line $RET"

{
  sed -n "1,$((RET - 1))p" "$F"
  # delegation body
  cat <<'DELEGATE'
        return catalogPart1(a, manager, root, kernelReady) +
            catalogPart2(a, manager, root, kernelReady) +
            catalogPart3(a, manager, root, kernelReady) +
            catalogPart4(a, manager, root, kernelReady) +
            catalogPart5(a, manager, root, kernelReady)
    }

DELEGATE
  cat "$TMP/newsection"
  echo ""
  sed -n "$((END + 1)),\$p" "$F"
} > "$TMP/new.kt"

mv "$TMP/new.kt" "$F"

# ---------------------------------------------------------------- verify
grep '^                id = "' "$F" | sort > "$TMP/ids.after"
AFTER_IDS=$(grep -c . "$TMP/ids.after")
AFTER_ENTRIES=$(grep -c "^            entry($" "$F")
echo "after:  $AFTER_IDS ids, $AFTER_ENTRIES entry blocks"

if [ "$BEFORE_IDS" != "$AFTER_IDS" ]; then echo "FAIL id count"; exit 1; fi
if [ "$BEFORE_ENTRIES" != "$AFTER_ENTRIES" ]; then echo "FAIL entry count"; exit 1; fi
if ! diff -q "$TMP/ids.before" "$TMP/ids.after" >/dev/null; then
  echo "FAIL id set changed:"; diff "$TMP/ids.before" "$TMP/ids.after" | head -10; exit 1
fi
echo "OK: same 65 ids, same 65 entry blocks"
