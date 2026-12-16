#!/bin/sh
set -eu

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

[ "$#" -eq 2 ] || fail "Usage: $0 PINNED_MEDIA3_BUILD_SCRIPT OUTPUT_SCRIPT"

SOURCE_SCRIPT="$1"
OUTPUT_SCRIPT="$2"

[ -f "$SOURCE_SCRIPT" ] && [ ! -L "$SOURCE_SCRIPT" ] \
    || fail "Pinned Media3 FFmpeg build helper must be a regular file: $SOURCE_SCRIPT"
[ ! -e "$OUTPUT_SCRIPT" ] && [ ! -L "$OUTPUT_SCRIPT" ] \
    || fail "Refusing to overwrite an existing FFmpeg helper output: $OUTPUT_SCRIPT"

# Media3 1.11.1's helper predates FFmpeg 8.0 and still passes the
# --disable-postproc configure switch. FFmpeg 9.1 removed libpostproc and
# no longer recognizes that option. Require exactly one standalone occurrence
# so upstream helper drift cannot silently broaden this compatibility edit.
POSTPROC_OPTION_COUNT="$(grep -Ec '^[[:space:]]*--disable-postproc[[:space:]]*$' "$SOURCE_SCRIPT" || true)"
[ "$POSTPROC_OPTION_COUNT" -eq 1 ] \
    || fail "Expected exactly one obsolete --disable-postproc option in the pinned Media3 helper; found $POSTPROC_OPTION_COUNT."

DISABLE_EVERYTHING_COUNT="$(grep -Ec '^[[:space:]]*--disable-everything[[:space:]]*$' "$SOURCE_SCRIPT" || true)"
[ "$DISABLE_EVERYTHING_COUNT" -eq 1 ] \
    || fail "Pinned Media3 helper must retain exactly one --disable-everything option."

sed '/^[[:space:]]*--disable-postproc[[:space:]]*$/d' "$SOURCE_SCRIPT" > "$OUTPUT_SCRIPT"
[ -s "$OUTPUT_SCRIPT" ] || fail "Adapted FFmpeg 9.1 helper is empty."
if grep -Fq -- '--disable-postproc' "$OUTPUT_SCRIPT"; then
    fail "Adapted FFmpeg 9.1 helper still contains the obsolete postproc option."
fi
grep -Fq -- '--disable-everything' "$OUTPUT_SCRIPT" \
    || fail "Adapted FFmpeg 9.1 helper lost the fail-closed --disable-everything option."

printf 'PASS: removed exactly one obsolete FFmpeg 9.1 postproc configure option from a temporary Media3 helper copy.\n'
