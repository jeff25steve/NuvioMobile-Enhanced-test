#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_DIR="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0001-mp4-out-of-band-text-prefetch.patch"
EBML_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0002-ebml-reader-unknown-element-reset.patch"
ZLIB_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0003-matroska-zlib-content-compression.patch"
ZLIB_CLASS="$REPO_DIR/tools/media3/patches/1.11.1/MatroskaZlibSampleDecompressor.java"
ZLIB_TEST="$REPO_DIR/tools/media3/patches/1.11.1/MatroskaZlibSampleDecompressorTest.java"
TAIL_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0004-matroska-truncated-tail-recovery.patch"
TAIL_TEST="$REPO_DIR/tools/media3/patches/1.11.1/MatroskaTruncatedTailTest.java"
NESTED_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0005-matroska-nested-seekhead.patch"
NESTED_TEST="$REPO_DIR/tools/media3/patches/1.11.1/MatroskaNestedSeekHeadTest.java"
DV_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0006-matroska-stale-dolby-vision-config.patch"
DV_TEST="$REPO_DIR/tools/media3/patches/1.11.1/MatroskaStaleDolbyVisionTest.java"
HEVC_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0007-matroska-hevc-hlg-sei-detection.patch"
HEVC_HELPER="$REPO_DIR/tools/media3/patches/1.11.1/HevcAlternativeTransferSei.java"
HEVC_TEST="$REPO_DIR/tools/media3/patches/1.11.1/HevcAlternativeTransferSeiTest.java"
TRACKS_AFTER_CLUSTERS_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0008-matroska-tracks-after-clusters.patch"
TRACKS_AFTER_CLUSTERS_TEST="$REPO_DIR/tools/media3/patches/1.11.1/MatroskaTracksAfterClustersTest.java"
DTS_PATCH="$REPO_DIR/tools/media3/patches/1.11.1/0009-dts-uhd-detection-bounded-header-peek.patch"
DTS_TEST="$REPO_DIR/tools/media3/patches/1.11.1/MatroskaDtsDetectionTest.java"
TEST="$REPO_DIR/tools/media3/patches/1.11.1/Mp4MuxLayoutTest.java"
APPLIER="$REPO_DIR/tools/media3/apply-patches.sh"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

[ -s "$PATCH" ] || fail "MP4 prefetch patch is missing."
[ -s "$EBML_PATCH" ] || fail "EBML unknown-element reset patch is missing."
[ -s "$ZLIB_PATCH" ] || fail "Matroska zlib patch is missing."
[ -s "$ZLIB_CLASS" ] || fail "Bounded Matroska zlib decompressor source is missing."
[ -s "$ZLIB_TEST" ] || fail "Matroska zlib decompressor tests are missing."
[ -s "$TAIL_PATCH" ] || fail "Matroska truncated-tail patch is missing."
[ -s "$TAIL_TEST" ] || fail "Matroska truncated-tail tests are missing."
[ -s "$NESTED_PATCH" ] || fail "Matroska nested SeekHead patch is missing."
[ -s "$NESTED_TEST" ] || fail "Matroska nested SeekHead tests are missing."
[ -s "$DV_PATCH" ] || fail "Stale Matroska Dolby Vision patch is missing."
[ -s "$DV_TEST" ] || fail "Stale Matroska Dolby Vision tests are missing."
[ -s "$HEVC_PATCH" ] || fail "HEVC HLG SEI patch is missing."
[ -s "$HEVC_HELPER" ] || fail "HEVC alternative-transfer parser source is missing."
[ -s "$HEVC_TEST" ] || fail "HEVC alternative-transfer tests are missing."
[ -s "$TRACKS_AFTER_CLUSTERS_PATCH" ] || fail "Tracks-after-Clusters patch is missing."
[ -s "$TRACKS_AFTER_CLUSTERS_TEST" ] || fail "Tracks-after-Clusters tests are missing."
[ -s "$DTS_PATCH" ] || fail "DTS-UHD detection patch is missing."
[ -s "$DTS_TEST" ] || fail "DTS-HD/DTS-UHD regression tests are missing."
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
grep -Fq 'git -C "$SOURCE_ROOT" apply --check "$patch_file"' "$APPLIER" \
    || fail "Patch applier must validate each source patch before applying."
for patch_name in MP4_PATCH EBML_PATCH ZLIB_PATCH TAIL_PATCH NESTED_PATCH DV_PATCH HEVC_PATCH TRACKS_AFTER_CLUSTERS_PATCH DTS_PATCH; do
    grep -Fq "$patch_name=" "$APPLIER" || fail "Patch applier is missing $patch_name."
done
grep -Fq 'nuvio-media3-1.11.1-patches-v9-applied' "$APPLIER" \
    || fail "Patch applier must record a verified patch-set completion marker."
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
grep -Fq 'CONTENT_COMPRESSION_ZLIB' "$ZLIB_PATCH" \
    || fail "Matroska extractor patch does not add zlib content compression."
grep -Fq 'zlibSampleDecompressor.decompress(input, size)' "$ZLIB_PATCH" \
    || fail "Matroska extractor patch does not route samples through the zlib decompressor."
grep -Fq 'MAXIMUM_DECOMPRESSED_SAMPLE_SIZE = 64 * 1024 * 1024' "$ZLIB_CLASS" \
    || fail "Matroska zlib decompressor has no bounded output size."
grep -Fq 'Zlib inflater made no progress' "$ZLIB_CLASS" \
    || fail "Matroska zlib decompressor has no no-progress protection."
grep -Fq 'decompress_rejectsOutputBeyondConfiguredLimit' "$ZLIB_TEST" \
    || fail "Matroska zlib decompression-limit regression test is missing."
grep -Fq 'decompress_rejectsTruncatedZlibStream' "$ZLIB_TEST" \
    || fail "Matroska zlib truncated-stream regression test is missing."
grep -Fq 'decompress_rejectsTrailingBytes' "$ZLIB_TEST" \
    || fail "Matroska zlib trailing-data regression test is missing."
[ "$(grep -c '^[[:space:]]*@Test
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

grep -Fq 'MAX_SEEK_HEAD_FOLLOWS = 4' "$NESTED_PATCH" \
    || fail "Nested SeekHead hop limit is missing."
grep -Fq 'shouldFollowNestedSeekHead' "$NESTED_PATCH" \
    || fail "Nested SeekHead decision helper is missing."
grep -Fq 'nextNestedSeekHeadPosition' "$NESTED_PATCH" \
    || fail "Nested SeekHead cycle/backward-position guard is missing."
grep -Fq 'extractor_nestedSeekHeadToTrailingCues_buildsSeekableSeekMap' "$NESTED_TEST" \
    || fail "Nested SeekHead integration regression test is missing."
grep -Fq 'ebmlUint(0xF7, 1)' "$NESTED_TEST" \
    || fail "Nested SeekHead cue test must include the 1.11.1 per-track CueTrack element."
[ "$(grep -c '^[[:space:]]*@Test
 "$ZLIB_TEST")" -eq 10 ] \
    || fail "Expected exactly 10 Matroska zlib decompressor and extractor regression tests."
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
 "$NESTED_TEST")" -eq 6 ] \
    || fail "Expected exactly six nested SeekHead regression tests."

grep -Fq 'isStaleContainerDolbyVisionConfig' "$DV_PATCH" \
    || fail "Stale Matroska Dolby Vision SDR guard is missing."
grep -Fq 'C.COLOR_TRANSFER_SDR' "$DV_PATCH" \
    || fail "Stale Dolby Vision guard does not check SDR color transfer."
grep -Fq 'extractor_sdrColorMetadataWithStaleDvConfig_keepsHevcMimeType' "$DV_TEST" \
    || fail "Stale Dolby Vision SDR extractor regression test is missing."
grep -Fq 'extractor_pqColorMetadataWithDvConfig_usesDolbyVisionMimeType' "$DV_TEST" \
    || fail "Valid PQ Dolby Vision regression test is missing."
[ "$(grep -c '^[[:space:]]*@Test
 "$ZLIB_TEST")" -eq 10 ] \
    || fail "Expected exactly 10 Matroska zlib decompressor and extractor regression tests."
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
 "$DV_TEST")" -eq 4 ] \
    || fail "Expected exactly four stale Dolby Vision regression tests."

grep -Fq 'maybeApplyHevcAlternativeTransfer' "$HEVC_PATCH" \
    || fail "Matroska extractor patch does not apply the HEVC alternative-transfer detector."
grep -Fq 'MAX_HEVC_ALTERNATIVE_TRANSFER_SAMPLES = 8' "$HEVC_PATCH" \
    || fail "HEVC SEI scan is not bounded to a fixed number of samples."
grep -Fq 'SEI_PAYLOAD_TYPE_ALTERNATIVE_TRANSFER = 147' "$HEVC_HELPER" \
    || fail "HEVC alternative-transfer SEI payload type 147 is not parsed."
grep -Fq 'C.COLOR_TRANSFER_HLG' "$HEVC_HELPER" \
    || fail "HEVC HLG transfer characteristic is not recognized."
grep -Fq 'C.COLOR_TRANSFER_ST2084' "$HEVC_HELPER" \
    || fail "HEVC PQ transfer characteristic is not recognized."
grep -Fq 'withColorTransfer' "$HEVC_HELPER" \
    || fail "HEVC SEI parser cannot update the track ColorInfo."
grep -Fq 'extractor_hlgAlternativeTransferSei_updatesTrackFormat' "$HEVC_TEST" \
    || fail "HEVC HLG Matroska integration regression test is missing."
[ "$(grep -c '^[[:space:]]*@Test
 "$ZLIB_TEST")" -eq 10 ] \
    || fail "Expected exactly 10 Matroska zlib decompressor and extractor regression tests."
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
 "$HEVC_TEST")" -eq 10 ] \
    || fail "Expected exactly ten HEVC alternative-transfer SEI regression tests."

grep -Fq 'shouldSeekForTracksBeforeCluster' "$TRACKS_AFTER_CLUSTERS_PATCH" \
    || fail "Tracks-after-Clusters detour decision is missing."
grep -Fq 'returnFromTracks' "$TRACKS_AFTER_CLUSTERS_PATCH" \
    || fail "Invalid Tracks SeekHead pointers cannot return to the original cluster."
grep -Fq 'tracksPlacedAfterCluster_triggerDetour' "$TRACKS_AFTER_CLUSTERS_TEST" \
    || fail "Tracks-after-Clusters detour unit test is missing."
grep -Fq 'extractor_tracksAndCuesAfterCluster_readsTracksSeekMapAndSamples' "$TRACKS_AFTER_CLUSTERS_TEST" \
    || fail "Tracks-and-Cues-after-Clusters integration test is missing."
grep -Fq 'ebmlUint(0xF7, 1)' "$TRACKS_AFTER_CLUSTERS_TEST" \
    || fail "Tracks-after-Clusters fixture lacks the 1.11.1 CueTrack element."
[ "$(grep -c '^[[:space:]]*@Test
 "$ZLIB_TEST")" -eq 10 ] \
    || fail "Expected exactly 10 Matroska zlib decompressor and extractor regression tests."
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
 "$TRACKS_AFTER_CLUSTERS_TEST")" -eq 6 ] \
    || fail "Expected exactly six Tracks-after-Clusters regression tests."

grep -Fq 'MAX_DTS_HD_HEADER_SIZE = 4096' "$DTS_PATCH" \
    || fail "DTS-HD header parsing is not bounded."
grep -Fq 'MimeTypes.AUDIO_DTS_UHD_P2' "$DTS_PATCH" \
    || fail "DTS-UHD Profile 2 (DTS:X) detection is missing."
grep -Fq 'private static boolean peekBytes' "$DTS_PATCH" \
    || fail "DTS detection does not use bounded peek reads."
grep -Fq 'largeSample_peeksOnlyBoundedHeaderBytes' "$DTS_TEST" \
    || fail "Large-sample bounded DTS header peek test is missing."
grep -Fq 'getMaxPeekLimit()' "$DTS_TEST" \
    || fail "DTS tests do not assert bounded sample peeking."
[ "$(grep -c '^[[:space:]]*@Test
 "$ZLIB_TEST")" -eq 10 ] \
    || fail "Expected exactly 10 Matroska zlib decompressor and extractor regression tests."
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
 "$DTS_TEST")" -eq 10 ] \
    || fail "Expected exactly ten DTS-HD/DTS-UHD regression tests."

printf 'PASS: MP4 prefetch, EBML reset, bounded Matroska zlib, conservative tail recovery, nested SeekHead, Tracks-after-Clusters, stale Dolby Vision, HEVC HLG SEI and DTS-UHD patches with regression tests are present.\n'
 "$ZLIB_TEST")" -eq 10 ] \
    || fail "Expected exactly 10 Matroska zlib decompressor and extractor regression tests."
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
