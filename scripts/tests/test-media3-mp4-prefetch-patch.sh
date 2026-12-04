#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_DIR="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0001-mp4-out-of-band-text-prefetch.patch"
EBML_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0002-ebml-reader-unknown-element-reset.patch"
TEST="$REPO_DIR/tools/media3/patches/1.11.1/Mp4MuxLayoutTest.java"
APPLIER="$REPO_DIR/tools/media3/apply-patches.sh"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

[ -s "$PATCH" ] || fail "MP4 prefetch patch is missing."
[ -s "$EBML_PATCH" ] || fail "EBML unknown-element reset patch is missing."
[ -s "$TEST" ] || fail "MP4 layout regression test is missing."
[ -s "$APPLIER" ] || fail "Pinned-source patch applier is missing."

grep -Fq 'private void prepareOutOfBandTextPrefetch()' "$PATCH" \
    || fail "Patch does not add the bounded prefetch implementation."
grep -Fq 'MAX_PREFETCHED_TEXT_BYTES = 4 * 1024 * 1024' "$PATCH" \
    || fail "Patch does not enforce the 4 MiB total prefetch budget."
grep -Fq 'MAX_OUT_OF_BAND_TEXT_RUNS = 32' "$PATCH" \
    || fail "Patch does not enforce the 32-run prefetch limit."
grep -Fq 'else if (!textPrefetchComplete)' "$PATCH" \
    || fail "Patch does not clear an interrupted prefetch on seek."
grep -Fq 'minIt35TimestampUs <= minVideoTimestampUs' "$PATCH" \
    || fail "Patch does not retain upstream ITUT-T35 ordering."
if grep -Fq 'else if (parserState == STATE_READING_SAMPLE)' "$PATCH"; then
    fail "Patch contains an invalid seek-state condition."
fi
grep -Fq 'git -C "$SOURCE_ROOT" apply --check "$MP4_PATCH"' "$APPLIER" \
    || fail "Patch applier must validate MP4 applicability before applying."
grep -Fq 'git -C "$SOURCE_ROOT" apply --check "$EBML_PATCH"' "$APPLIER" \
    || fail "Patch applier must validate EBML applicability before applying."
grep -Fq '7286492527b8db7116f56abe836cba62002e3029' "$APPLIER" \
    || fail "Patch applier must pin the exact custom Media3 source commit."
grep -Fq 'elementContentSize = 0;' "$EBML_PATCH" \
    || fail "EBML unknown-element patch does not reset element content size."
grep -Fq 'elementId = 0;' "$EBML_PATCH" \
    || fail "EBML unknown-element patch does not reset element ID."
grep -Fq 'unknownElementSkippedAndResetsStateBeforeNextElement' "$EBML_PATCH" \
    || fail "EBML unknown-element top-level regression test is missing."
grep -Fq 'unknownElementInsideMasterFollowedByValidElement' "$EBML_PATCH" \
    || fail "EBML unknown-element master-child regression test is missing."
if grep -Fq 'Assertions.checkStateNotNull' "$EBML_PATCH"; then
    fail "EBML patch contains an unrelated post-1.11.1 Assertions API change."
fi
grep -Fq 'clusteredTx3gAtEndOfFile_isPrefetchedAndDoesNotReloadDuringPlayback' "$TEST" \
    || fail "Core clustered tx3g regression test is missing."
grep -Fq 'thirtyThreeOutOfBandTextRuns_areNotPrefetchedButStillPlayed' "$TEST" \
    || fail "Prefetch run-count boundary test is missing."
grep -Fq 'scatteredEmptyTx3g_doesNotPrefetchOrReloadAndKeepsRealCues' "$TEST" \
    || fail "Empty tx3g cue regression test is missing."
[ "$(grep -c '^[[:space:]]*@Test$' "$TEST")" -eq 20 ] \
    || fail "Expected exactly 20 Media3 1.11.1-compatible MP4 layout regression tests."
if grep -Eq 'acceptHeic|compressedMoov_endsWithoutASeekMap' "$TEST"; then
    fail "Test source still references post-1.11.1 APIs or behavior."
fi

printf 'PASS: MP4 prefetch and EBML state-reset patches, pinned-source applier and regression tests are present.\n'
