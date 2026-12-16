#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_ROOT="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
RESOLVER="$REPO_ROOT/tools/media3/resolve-aar-output-dir.sh"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

[ -s "$RESOLVER" ] || fail "AAR output directory resolver is missing."
TEMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TEMP_DIR"' EXIT

for module in common extractor exoplayer ui decoder_av1 decoder_ffmpeg decoder_mpegh; do
    mkdir -p "$TEMP_DIR/libraries/$module/buildout/outputs/aar"
    expected="$TEMP_DIR/libraries/$module/buildout/outputs/aar"
    actual="$(sh "$RESOLVER" "$TEMP_DIR" "$module")"
    [ "$actual" = "$expected" ] || fail "Resolver returned $actual for $module; expected $expected."
done

legacy_root="$TEMP_DIR/legacy-only"
mkdir -p "$legacy_root/libraries/common/build/outputs/aar"
if sh "$RESOLVER" "$legacy_root" common >/dev/null 2>&1; then
    fail "Resolver incorrectly accepted the stale Gradle build/outputs/aar layout."
fi

if sh "$RESOLVER" "$TEMP_DIR" ../common >/dev/null 2>&1; then
    fail "Resolver accepted an invalid module path."
fi

printf 'PASS: all seven AAR modules resolve buildout/outputs/aar and reject the stale build layout.\n'
