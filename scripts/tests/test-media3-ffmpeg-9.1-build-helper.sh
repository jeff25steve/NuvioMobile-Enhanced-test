#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_ROOT="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
ADAPTER="$REPO_ROOT/tools/media3/prepare-ffmpeg-9.1-media3-build-script.sh"
TEMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/nuvio-ffmpeg-build-helper-test.XXXXXX")"

cleanup() {
    rm -rf "$TEMP_DIR"
}
trap cleanup EXIT
trap 'exit 1' HUP INT TERM

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

SOURCE="$TEMP_DIR/build_ffmpeg.sh"
OUTPUT="$TEMP_DIR/build_ffmpeg-9.1.sh"
EXPECTED="$TEMP_DIR/expected.sh"

cat > "$SOURCE" <<'EOF_SOURCE'
#!/bin/bash
set -eu
COMMON_OPTIONS="
 --target-os=android
 --disable-static
 --disable-everything
 --disable-postproc
 --disable-avdevice
 --enable-swresample
"
printf '%s\n' "$COMMON_OPTIONS"
EOF_SOURCE

cat > "$EXPECTED" <<'EOF_EXPECTED'
#!/bin/bash
set -eu
COMMON_OPTIONS="
 --target-os=android
 --disable-static
 --disable-everything
 --disable-avdevice
 --enable-swresample
"
printf '%s\n' "$COMMON_OPTIONS"
EOF_EXPECTED

# Positive case: remove only the obsolete FFmpeg 9.1 option and preserve the
# upstream helper byte-for-byte everywhere else, including --disable-everything.
sh "$ADAPTER" "$SOURCE" "$OUTPUT"
cmp -s "$EXPECTED" "$OUTPUT" || fail "FFmpeg 9.1 adapter changed more than the obsolete postproc option."
if grep -Fq -- '--disable-postproc' "$OUTPUT"; then
    fail "Adapted FFmpeg 9.1 helper still contains --disable-postproc."
fi
grep -Fq -- '--disable-everything' "$OUTPUT" \
    || fail "Adapter removed the fail-closed --disable-everything configuration."

# Negative cases: never silently accept an already-different upstream helper.
NO_FLAG="$TEMP_DIR/no-postproc.sh"
sed '/--disable-postproc/d' "$SOURCE" > "$NO_FLAG"
if sh "$ADAPTER" "$NO_FLAG" "$TEMP_DIR/no-flag-output.sh" >/dev/null 2>&1; then
    fail "Adapter accepted a pinned helper without the expected obsolete option."
fi

DUPLICATE="$TEMP_DIR/duplicate-postproc.sh"
cat "$SOURCE" "$SOURCE" > "$DUPLICATE"
if sh "$ADAPTER" "$DUPLICATE" "$TEMP_DIR/duplicate-output.sh" >/dev/null 2>&1; then
    fail "Adapter accepted a helper with duplicate obsolete postproc options."
fi

NO_DISABLE_EVERYTHING="$TEMP_DIR/no-disable-everything.sh"
sed '/--disable-everything/d' "$SOURCE" > "$NO_DISABLE_EVERYTHING"
if sh "$ADAPTER" "$NO_DISABLE_EVERYTHING" "$TEMP_DIR/no-disable-output.sh" >/dev/null 2>&1; then
    fail "Adapter accepted a helper without --disable-everything."
fi

printf 'PASS: FFmpeg 9.1 Media3 helper adapter removes only the obsolete postproc option and fails closed on upstream drift.\n'
