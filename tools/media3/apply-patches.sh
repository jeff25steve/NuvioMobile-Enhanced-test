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

MP4_PATCH="$PATCH_DIR/0001-mp4-out-of-band-text-prefetch.patch"
EBML_PATCH="$PATCH_DIR/0002-ebml-reader-unknown-element-reset.patch"
MP4_TEST="$PATCH_DIR/Mp4MuxLayoutTest.java"
MP4_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mp4/Mp4Extractor.java"
EBML_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mkv/DefaultEbmlReader.java"
MP4_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mp4/Mp4MuxLayoutTest.java"
EBML_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mkv/DefaultEbmlReaderTest.java"

[ -s "$MP4_PATCH" ] || fail "MP4 prefetch patch is missing."
[ -s "$EBML_PATCH" ] || fail "EBML state-reset patch is missing."
[ -s "$MP4_TEST" ] || fail "MP4 layout regression test source is missing."
[ -s "$MP4_SOURCE" ] || fail "Pinned Mp4Extractor.java is missing."
[ -s "$EBML_SOURCE" ] || fail "Pinned DefaultEbmlReader.java is missing."

if grep -Fq 'private void prepareOutOfBandTextPrefetch()' "$MP4_SOURCE"; then
    printf 'INFO: MP4 prefetch source patch is already applied.\n'
else
    git -C "$SOURCE_ROOT" diff --quiet -- "$MP4_SOURCE" \
        || fail "Mp4Extractor.java has local modifications; refusing to overwrite them."
    git -C "$SOURCE_ROOT" apply --check "$MP4_PATCH" \
        || fail "MP4 prefetch patch does not apply cleanly to the pinned 1.11.1 source."
    git -C "$SOURCE_ROOT" apply "$MP4_PATCH"
fi

mkdir -p "$(dirname -- "$MP4_TEST_TARGET")"
if [ -e "$MP4_TEST_TARGET" ]; then
    cmp -s "$MP4_TEST" "$MP4_TEST_TARGET" \
        || fail "Existing Mp4MuxLayoutTest.java differs; refusing to overwrite it."
else
    cp "$MP4_TEST" "$MP4_TEST_TARGET"
fi

if grep -Fq 'elementContentSize = 0;' "$EBML_SOURCE" \
    && grep -Fq 'elementId = 0;' "$EBML_SOURCE"; then
    if ! grep -Fq 'unknownElementSkippedAndResetsStateBeforeNextElement' "$EBML_TEST_TARGET" \
        || ! grep -Fq 'unknownElementInsideMasterFollowedByValidElement' "$EBML_TEST_TARGET"; then
        fail "EBML source reset is present but its regression tests are missing; use a clean source checkout."
    fi
    printf 'INFO: EBML unknown-element state-reset patch is already applied.\n'
else
    git -C "$SOURCE_ROOT" diff --quiet -- "$EBML_SOURCE" "$EBML_TEST_TARGET" \
        || fail "EBML reader or test source has local modifications; refusing to overwrite them."
    git -C "$SOURCE_ROOT" apply --check "$EBML_PATCH" \
        || fail "EBML state-reset patch does not apply cleanly to the pinned 1.11.1 source."
    git -C "$SOURCE_ROOT" apply "$EBML_PATCH"
fi

git -C "$SOURCE_ROOT" diff --check \
    || fail "Whitespace validation failed after applying the Media3 source patches."

grep -Fq 'else if (!textPrefetchComplete)' "$MP4_SOURCE" \
    || fail "MP4 seek interruption handling is missing."
grep -Fq 'minIt35TimestampUs <= minVideoTimestampUs' "$MP4_SOURCE" \
    || fail "Upstream ITUT-T35-before-video priority was not preserved."
grep -Fq 'elementContentSize = 0;' "$EBML_SOURCE" \
    || fail "Unknown EBML elements do not reset content size."
grep -Fq 'elementId = 0;' "$EBML_SOURCE" \
    || fail "Unknown EBML elements do not reset element ID."

printf 'PASS: MP4 prefetch and EBML state-reset patches with regression tests installed on pinned Media3 1.11.1 source.\n'
