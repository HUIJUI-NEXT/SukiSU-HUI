#!/system/bin/sh
# Deprecated: kept so older notes keep working. Delegates to hui-preflight.sh,
# which covers identity, JNI symbols, resource keys, routes and syntax shape.
exec sh "$(dirname "$0")/hui-preflight.sh" "$@"
