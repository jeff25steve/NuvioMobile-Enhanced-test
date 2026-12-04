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
ZLIB_PATCH="$PATCH_DIR/0003-matroska-zlib-content-compression.patch"
TAIL_PATCH="$PATCH_DIR/0004-matroska-truncated-tail-recovery.patch"
TAIL_TEST="$PATCH_DIR/MatroskaTruncatedTailTest.java"
ZLIB_CLASS="$PATCH_DIR/MatroskaZlibSampleDecompressor.java"
ZLIB_TEST="$PATCH_DIR/MatroskaZlibSampleDecompressorTest.java"
MP4_TEST="$PATCH_DIR/Mp4MuxLayoutTest.java"
MP4_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mp4/Mp4Extractor.java"
EBML_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mkv/DefaultEbmlReader.java"
MP4_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mp4/Mp4MuxLayoutTest.java"
EBML_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mkv/DefaultEbmlReaderTest.java"
MATROSKA_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mkv/MatroskaExtractor.java"
ZLIB_CLASS_TARGET="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mkv/MatroskaZlibSampleDecompressor.java"
ZLIB_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mkv/MatroskaZlibSampleDecompressorTest.java"
VARINT_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mkv/VarintReader.java"
TAIL_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mkv/MatroskaTruncatedTailTest.java"

[ -s "$MP4_PATCH" ] || fail "MP4 prefetch patch is missing."
[ -s "$EBML_PATCH" ] || fail "EBML state-reset patch is missing."
[ -s "$ZLIB_PATCH" ] || fail "Matroska zlib patch is missing."
[ -s "$TAIL_PATCH" ] || fail "Matroska truncated-tail patch is missing."
[ -s "$TAIL_TEST" ] || fail "Matroska truncated-tail regression test is missing."
[ -s "$ZLIB_CLASS" ] || fail "Bounded Matroska zlib decompressor source is missing."
[ -s "$ZLIB_TEST" ] || fail "Matroska zlib decompressor tests are missing."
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

if grep -Fq 'CONTENT_COMPRESSION_ZLIB' "$MATROSKA_SOURCE" \
    && grep -Fq 'zlibSampleDecompressor.decompress(input, size)' "$MATROSKA_SOURCE"; then
    if [ ! -s "$ZLIB_CLASS_TARGET" ] || [ ! -s "$ZLIB_TEST_TARGET" ] \
        || ! cmp -s "$ZLIB_CLASS" "$ZLIB_CLASS_TARGET" \
        || ! cmp -s "$ZLIB_TEST" "$ZLIB_TEST_TARGET"; then
        fail "Matroska zlib source patch is present but its bounded decompressor/test files are missing or divergent."
    fi
    printf 'INFO: Matroska zlib source patch is already applied.\n'
else
    git -C "$SOURCE_ROOT" diff --quiet -- "$MATROSKA_SOURCE" \
        || fail "MatroskaExtractor.java has local modifications; refusing to overwrite them."
    git -C "$SOURCE_ROOT" apply --check "$ZLIB_PATCH" \
        || fail "Matroska zlib patch does not apply cleanly to the pinned 1.11.1 source."
    git -C "$SOURCE_ROOT" apply "$ZLIB_PATCH"
fi

copy_or_compare() {
    source_file="$1"
    target_file="$2"
    mkdir -p "$(dirname -- "$target_file")"
    if [ -e "$target_file" ]; then
        cmp -s "$source_file" "$target_file" \
            || fail "Existing $(basename -- "$target_file") differs; refusing to overwrite it."
    else
        cp "$source_file" "$target_file"
    fi
}

copy_or_compare "$ZLIB_CLASS" "$ZLIB_CLASS_TARGET"
copy_or_compare "$ZLIB_TEST" "$ZLIB_TEST_TARGET"

if grep -Fq 'MAXIMUM_TRUNCATED_TAIL_PADDING_BYTES = 64 * 1024' "$MATROSKA_SOURCE" \
    && grep -Fq 'No valid varint length mask found: 0x' "$VARINT_SOURCE" \
    && grep -Fq 'peekFullyOrEnd' "$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mkv/DefaultEbmlReader.java"; then
    cmp -s "$TAIL_TEST" "$TAIL_TEST_TARGET" \
        || fail "Matroska truncated-tail patch is present but its regression test is missing or divergent."
    printf 'INFO: Matroska truncated-tail recovery patch is already applied.\n'
else
    git -C "$SOURCE_ROOT" diff --quiet -- "$MATROSKA_SOURCE" "$VARINT_SOURCE" \
        "$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mkv/DefaultEbmlReader.java" \
        "$TAIL_TEST_TARGET" \
        || fail "Matroska tail parser sources have local modifications; refusing to overwrite them."
    git -C "$SOURCE_ROOT" apply --check "$TAIL_PATCH" \
        || fail "Matroska truncated-tail patch does not apply cleanly to the pinned 1.11.1 source."
    git -C "$SOURCE_ROOT" apply "$TAIL_PATCH"
fi

copy_or_compare "$TAIL_TEST" "$TAIL_TEST_TARGET"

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
grep -Fq 'CONTENT_COMPRESSION_ZLIB' "$MATROSKA_SOURCE" \
    || fail "Matroska zlib content compression is missing."
grep -Fq 'zlibSampleDecompressor.decompress(input, size)' "$MATROSKA_SOURCE" \
    || fail "Matroska zlib samples are not routed through the bounded decompressor."
grep -Fq 'MAXIMUM_DECOMPRESSED_SAMPLE_SIZE = 64 * 1024 * 1024' "$ZLIB_CLASS_TARGET" \
    || fail "Matroska zlib decompression output is not bounded."
grep -Fq 'Zlib inflater made no progress' "$ZLIB_CLASS_TARGET" \
    || fail "Matroska zlib inflater has no no-progress guard."
grep -Fq 'MAXIMUM_TRUNCATED_TAIL_PADDING_BYTES = 64 * 1024' "$MATROSKA_SOURCE" \
    || fail "Matroska truncated-tail padding scan is not bounded."
grep -Fq 'No valid varint length mask found: 0x' "$VARINT_SOURCE" \
    || fail "VarintReader does not identify the invalid byte in diagnostics."
grep -Fq 'No valid varint length mask found: 0x00' "$MATROSKA_SOURCE" \
    || fail "Matroska tail recovery does not restrict invalid-varint handling to zero padding."

printf 'PASS: MP4 prefetch, EBML reset, bounded Matroska zlib and conservative truncated-tail patches with regression tests installed on pinned Media3 1.11.1 source.\n'
