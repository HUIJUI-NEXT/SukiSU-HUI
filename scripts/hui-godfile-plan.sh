#!/system/bin/sh
# hui-godfile-plan — for every file over the size budget, list its top-level declarations so the
# split seams are visible. Output is Markdown, ready to paste into docs/REFACTOR.md.
#
#   ./hui-godfile-plan.sh [manager-dir] > plan.md

set -u
ROOT="${1:-/data/local/tmp/sukisu-dev/HUI/manager}"
cd "$ROOT" || { echo "no such dir: $ROOT"; exit 2; }

LIMIT=800

echo "| file | lines | declarations | suggested seam |"
echo "|---|---|---|---|"

find app/src/main/java -name "*.kt" -exec wc -l {} + 2>/dev/null \
  | grep -v total | awk -v L="$LIMIT" '$1 > L {print $1, $2}' | sort -rn \
  | while read -r n f; do
      names=$(grep -nE "^(@[A-Za-z]+ )?(private |internal |public )?(data |sealed |enum |value )?(class|object|interface|fun) [A-Z][A-Za-z0-9_]*" "$f" 2>/dev/null \
        | sed -E 's/^[0-9]+:.*(class|object|interface|fun) ([A-Z][A-Za-z0-9_]*).*/\2/' | head -6 | tr '\n' ' ')
      seam=$(basename "$f" .kt)
      printf '| `%s` | %s | %s | split by renderer vs logic |\n' "$(basename "$f")" "$n" "${names:-—}"
    done
