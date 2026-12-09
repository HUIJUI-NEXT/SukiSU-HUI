# hui-decls.awk — emit every declared name in a Kotlin source file.
#
# Over-indexes on purpose (local vals are included). A symbol index that misses a declaration
# produces false "unresolved import" alarms, which trains people to ignore the check; indexing
# too much only makes the check quieter. Whitelisting generated names covers the rest.

function trim(s) { gsub(/^[ \t]+|[ \t]+$/, "", s); return s }

function last_segment(s,   n, parts) {
  n = split(s, parts, ".")
  return parts[n]
}

{
  line = $0
  gsub(/"[^"]*"/, "\"\"", line)

  # class / interface / object / typealias  (covers enum class, data class, sealed interface)
  if (match(line, /(^|[^A-Za-z0-9_.])(class|interface|object|typealias)[ \t]+[A-Za-z_][A-Za-z0-9_]*/)) {
    seg = substr(line, RSTART, RLENGTH)
    sub(/.*(class|interface|object|typealias)[ \t]+/, "", seg)
    sub(/[^A-Za-z0-9_].*/, "", seg)
    if (seg != "") print seg
  }

  # functions, including generics and extension receivers: fun <T> Foo.bar(
  if (match(line, /(^|[^A-Za-z0-9_])fun[ \t]+/)) {
    rest = substr(line, RSTART + RLENGTH)
    # drop generic parameter lists anywhere in the receiver chain: List<Foo>.bar -> List.bar
    while (match(rest, /<[^<>]*>/)) {
      rest = substr(rest, 1, RSTART - 1) substr(rest, RSTART + RLENGTH)
    }
    sub(/^[ \t]+/, "", rest)
    if (match(rest, /^[A-Za-z_][A-Za-z0-9_.]*[ \t]*\(/)) {
      name = substr(rest, 1, RLENGTH)
      sub(/[ \t]*\($/, "", name)
      name = last_segment(name)
      if (name != "") print name
    }
    # backticked names
    else if (match(rest, /^`[^`]*`/)) {
      name = substr(rest, RSTART + 1, RLENGTH - 2)
      if (name != "") print name
    }
  }

  # properties: val / var, including extension properties and generics
  if (match(line, /(^|[^A-Za-z0-9_])(val|var)[ \t]+/)) {
    rest = substr(line, RSTART + RLENGTH)
    while (match(rest, /<[^<>]*>/)) {
      rest = substr(rest, 1, RSTART - 1) substr(rest, RSTART + RLENGTH)
    }
    sub(/^[ \t]+/, "", rest)
    if (match(rest, /^[A-Za-z_][A-Za-z0-9_.]*/)) {
      seg = substr(rest, 1, RLENGTH)
      seg = last_segment(seg)
      if (seg != "") print seg
    }
  }
}
