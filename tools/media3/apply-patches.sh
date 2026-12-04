#!/bin/sh
set -eu

SOURCE_ROOT="${1:-}"
[ -n "$SOURCE_ROOT" ] || {
    printf 'Usage: %s PATH_TO_PINNED_MEDIA3_CHECKOUT\n' "$0" >&2
    exit 2
}
[ -d "$SOURCE_ROOT/.git" ] || {
    printf 'FAIL: Media3 source checkout is not a Git repository: %s\n' "$SOURCE_ROOT" >&2
    exit 1
}

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_ROOT="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
PATCH_DIR="$REPO_ROOT/tools/media3/patches/1.11.1"
EXPECTED_COMMIT="7286492527b8db7116f56abe836cba62002e3029"
ACTUAL_COMMIT="$(git -C "$SOURCE_ROOT" rev-parse HEAD)"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

[ "$ACTUAL_COMMIT" = "$EXPECTED_COMMIT" ] \
    || fail "Expected custom moneytoo/media 1.11.1 source commit $EXPECTED_COMMIT; found $ACTUAL_COMMIT."

grep -Eq '^releaseVersion = "1\.11\.1"$' "$SOURCE_ROOT/gradle/libs.versions.toml" \
    || fail "Pinned source checkout does not declare Media3 1.11.1."
grep -Eq '^compileSdkVersion = "36"$' "$SOURCE_ROOT/gradle/libs.versions.toml" \
    || fail "Pinned Media3 source checkout compileSdk changed; review the toolchain before proceeding."

PATCH_FILE="$PATCH_DIR/0001-mp4-out-of-band-text-prefetch.patch"
TEST_SOURCE="$PATCH_DIR/Mp4MuxLayoutTest.java"
TARGET_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mp4/Mp4Extractor.java"
TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mp4/Mp4MuxLayoutTest.java"

[ -s "$PATCH_FILE" ] || fail "MP4 prefetch patch is missing."
[ -s "$TEST_SOURCE" ] || fail "MP4 layout regression test source is missing."
[ -s "$TARGET_SOURCE" ] || fail "Pinned Mp4Extractor.java is missing."

if grep -Fq 'private void prepareOutOfBandTextPrefetch()' "$TARGET_SOURCE"; then
    printf 'INFO: MP4 prefetch source patch is already applied.\n'
else
    git -C "$SOURCE_ROOT" diff --quiet -- "$TARGET_SOURCE" \
        || fail "Mp4Extractor.java has local modifications; refusing to overwrite them."
    git -C "$SOURCE_ROOT" apply --check "$PATCH_FILE" \
        || fail "MP4 prefetch patch does not apply cleanly to the pinned 1.11.1 source."
    git -C "$SOURCE_ROOT" apply "$PATCH_FILE"
fi

mkdir -p "$(dirname -- "$TEST_TARGET")"
if [ -e "$TEST_TARGET" ]; then
    cmp -s "$TEST_SOURCE" "$TEST_TARGET" \
        || fail "Existing Mp4MuxLayoutTest.java differs; refusing to overwrite it."
else
    cp "$TEST_SOURCE" "$TEST_TARGET"
fi

git -C "$SOURCE_ROOT" diff --check \
    || fail "Whitespace validation failed after applying the MP4 prefetch patch."

grep -Fq 'else if (!textPrefetchComplete)' "$TARGET_SOURCE" \
    || fail "MP4 seek interruption handling is missing."
grep -Fq 'minIt35TimestampUs <= minVideoTimestampUs' "$TARGET_SOURCE" \
    || fail "Upstream ITUT-T35-before-video priority was not preserved."

printf 'PASS: Nuvio MP4 prefetch patch and 20 layout regression tests installed on pinned Media3 1.11.1 source.\n'
