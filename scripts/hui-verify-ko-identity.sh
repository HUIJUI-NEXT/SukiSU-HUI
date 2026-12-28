#!/usr/bin/env bash
set -euo pipefail

if [[ $# -lt 3 || ! "$2" =~ ^[0-9a-f]{64}$ ]]; then
    echo "Usage: $0 <manager.package> <certificate-sha256> <module.ko> [...]" >&2
    exit 2
fi

package=$1
digest=$2
shift 2

for module in "$@"; do
    if [[ ! -s "$module" ]]; then
        echo "FAIL: missing kernel module: $module" >&2
        exit 1
    fi
    embedded_strings=$(LC_ALL=C strings -a -- "$module")
    if ! grep -Fxq -- "$package" <<< "$embedded_strings" ||
       ! grep -Fxq -- "$digest" <<< "$embedded_strings"; then
        echo "FAIL: kernel module does not match the manager package and signing certificate: $module" >&2
        exit 1
    fi
done
