# hui-fnlen.awk — report Kotlin functions whose body exceeds BUDGET lines.
#
# Usage: awk -v BUDGET=60 -v FILE=name.kt -f hui-fnlen.awk file.kt
#
# Handles the two shapes that a naive brace counter gets wrong:
#   1. multi-line parameter lists — the opening brace is several lines below `fun`
#   2. expression bodies (`fun f() = ...`) — no brace at all, so no line span to measure
#
# String literals are stripped before brace counting; `}` inside a summary string is common in
# this codebase and would otherwise end a function early.

function strip_strings(s,   out, i, c, n, q) {
  out = ""; q = 0
  n = length(s)
  for (i = 1; i <= n; i++) {
    c = substr(s, i, 1)
    if (c == "\"") { q = !q; out = out "x"; continue }
    if (q) { out = out "x"; continue }
    out = out c
  }
  return out
}

function brace_delta(s,   i, n, c, o, cl) {
  o = 0; cl = 0
  n = length(s)
  for (i = 1; i <= n; i++) {
    c = substr(s, i, 1)
    if (c == "{") o++
    else if (c == "}") cl++
  }
  return o - cl
}

# state: 0 = idle, 1 = seen `fun`, waiting for `{` or `=`, 2 = inside body
state == 0 && /(^|[^A-Za-z0-9_])fun[ \t]+[A-Za-z_<`]/ {
  name = $0
  sub(/.*fun[ \t]+/, "", name)
  sub(/[<(].*/, "", name)
  sub(/[^A-Za-z0-9_].*/, "", name)
  start = NR
  state = 1
  line = strip_strings($0)
  # single-line signature with a body brace
  if (index(line, "{") > 0) {
    depth = brace_delta(line)
    state = 2
    if (depth <= 0) { state = 0 }
  }
  # expression body: nothing to measure
  else if (index(line, "=") > 0) {
    state = 0
  }
  next
}

state == 1 {
  line = strip_strings($0)
  if (index(line, "{") > 0) {
    depth = brace_delta(line)
    state = 2
    if (depth <= 0) { state = 0 }
  } else if (index(line, "=") > 0 && index(line, ":") == 0) {
    state = 0
  }
  next
}

state == 2 {
  line = strip_strings($0)
  depth += brace_delta(line)
  if (depth <= 0) {
    len = NR - start + 1
    if (len > BUDGET) printf "%6d  %s :: %s\n", len, FILE, name
    state = 0
    depth = 0
  }
}
