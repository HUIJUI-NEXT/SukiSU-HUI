# hui-depth.awk — validate that a Kotlin file's brace depth never goes negative and ends at 0.
#
# This is the check that would have caught a botched 543-line split instantly: a misplaced
# closer makes depth go negative mid-file, and a dropped opener leaves it positive at EOF.
# String literals and line comments are stripped first, otherwise every `}` inside a summary
# string produces a false alarm.

{
  line = $0
  gsub(/"[^"]*"/, "\"\"", line)
  gsub(/\/\/.*$/, "", line)
  for (i = 1; i <= length(line); i++) {
    c = substr(line, i, 1)
    if (c == "{") depth++
    else if (c == "}") {
      depth--
      if (depth < 0) {
        printf "NEGATIVE at line %d\n", NR
        exit 1
      }
    }
  }
}
END {
  if (depth != 0) {
    printf "UNCLOSED: final depth %d\n", depth
    exit 2
  }
}
