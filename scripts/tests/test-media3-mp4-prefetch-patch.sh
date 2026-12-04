#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_DIR="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
PATCH_DIR="$REPO_DIR/tools/media3/patches/1.11.1"
APPLIER="$REPO_DIR/tools/media3/apply-patches.sh"

MP4_PATCH="$PATCH_DIR/0001-mp4-out-of-band-text-prefetch.patch"
EBML_PATCH="$PATCH_DIR/0002-ebml-reader-unknown-element-reset.patch"
ZLIB_PATCH="$PATCH_DIR/0003-matroska-zlib-content-compression.patch"
TAIL_PATCH="$PATCH_DIR/0004-matroska-truncated-tail-recovery.patch"
NESTED_PATCH="$PATCH_DIR/0005-matroska-nested-seekhead.patch"
DV_PATCH="$PATCH_DIR/0006-matroska-stale-dolby-vision-config.patch"
HEVC_PATCH="$PATCH_DIR/0007-matroska-hevc-hlg-sei-detection.patch"
TRACKS_PATCH="$PATCH_DIR/0008-matroska-tracks-after-clusters.patch"
DTS_PATCH="$PATCH_DIR/0009-dts-uhd-detection-bounded-header-peek.patch"
HDMV_PATCH="$PATCH_DIR/0010-hdmv-pgs-truehd-streams.patch"

MP4_TEST="$PATCH_DIR/Mp4MuxLayoutTest.java"
ZLIB_CLASS="$PATCH_DIR/MatroskaZlibSampleDecompressor.java"
ZLIB_TEST="$PATCH_DIR/MatroskaZlibSampleDecompressorTest.java"
TAIL_TEST="$PATCH_DIR/MatroskaTruncatedTailTest.java"
NESTED_TEST="$PATCH_DIR/MatroskaNestedSeekHeadTest.java"
DV_TEST="$PATCH_DIR/MatroskaStaleDolbyVisionTest.java"
HEVC_HELPER="$PATCH_DIR/HevcAlternativeTransferSei.java"
HEVC_TEST="$PATCH_DIR/HevcAlternativeTransferSeiTest.java"
TRACKS_TEST="$PATCH_DIR/MatroskaTracksAfterClustersTest.java"
DTS_TEST="$PATCH_DIR/MatroskaDtsDetectionTest.java"
HDMV_PGS_SOURCE="$PATCH_DIR/HdmvPgsReader.java"
HDMV_TRUEHD_SOURCE="$PATCH_DIR/HdmvTrueHdReader.java"
HDMV_PGS_TEST="$PATCH_DIR/HdmvPgsReaderTest.java"
HDMV_TRUEHD_TEST="$PATCH_DIR/HdmvTrueHdReaderTest.java"
README="$PATCH_DIR/README.md"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

check_file() {
    [ -s "$1" ] || fail "Required Media3 source or test file is missing: $1"
}

check_count() {
    actual="$(grep -c '^[[:space:]]*@Testfor file in \
    "$MP4_PATCH" "$EBML_PATCH" "$ZLIB_PATCH" "$TAIL_PATCH" "$NESTED_PATCH" \
    "$DV_PATCH" "$HEVC_PATCH" "$TRACKS_PATCH" "$DTS_PATCH" \
    "$MP4_TEST" "$ZLIB_CLASS" "$ZLIB_TEST" "$TAIL_TEST" "$NESTED_TEST" \
    "$DV_TEST" "$HEVC_HELPER" "$HEVC_TEST" "$TRACKS_TEST" "$DTS_TEST" \
    "$HDMV_PATCH" "$HDMV_PGS_SOURCE" "$HDMV_TRUEHD_SOURCE" "$HDMV_PGS_TEST" "$HDMV_TRUEHD_TEST" \
    "$README" "$APPLIER"; do
    check_file "$file"
done

# MP4 out-of-band text prefetch: bounded memory/work and correct seek reset.
grep -Fq 'private void prepareOutOfBandTextPrefetch()' "$MP4_PATCH" || fail "MP4 prefetch implementation is missing."
grep -Fq 'MAX_PREFETCHED_TEXT_BYTES = 4 * 1024 * 1024' "$MP4_PATCH" || fail "MP4 prefetch byte budget is missing."
grep -Fq 'MAX_OUT_OF_BAND_TEXT_RUNS = 32' "$MP4_PATCH" || fail "MP4 prefetch run limit is missing."
grep -Fq 'else if (!textPrefetchComplete)' "$MP4_PATCH" || fail "MP4 seek does not clear an interrupted prefetch."
grep -Fq 'minIt35TimestampUs <= minVideoTimestampUs' "$MP4_PATCH" || fail "MP4 ITU-T T.35 ordering is not preserved."
grep -Fq 'clusteredTx3gAtEndOfFile_isPrefetchedAndDoesNotReloadDuringPlayback' "$MP4_TEST" || fail "MP4 clustered tx3g regression test is missing."
grep -Fq 'thirtyThreeOutOfBandTextRuns_areNotPrefetchedButStillPlayed' "$MP4_TEST" || fail "MP4 run-limit regression test is missing."
grep -Fq 'scatteredEmptyTx3g_doesNotPrefetchOrReloadAndKeepsRealCues' "$MP4_TEST" || fail "MP4 empty-cue regression test is missing."
check_count "$MP4_TEST" 20
if grep -Eq 'acceptHeic|compressedMoov_endsWithoutASeekMap' "$MP4_TEST"; then
    fail "MP4 tests contain APIs or behavior unavailable in Media3 1.11.1."
fi

# EBML reader state reset after skipping an unknown-sized element.
grep -Fq 'elementContentSize = 0;' "$EBML_PATCH" || fail "EBML content size is not reset."
grep -Fq 'elementId = 0;' "$EBML_PATCH" || fail "EBML element ID is not reset."
grep -Fq 'unknownElementSkippedAndResetsStateBeforeNextElement' "$EBML_PATCH" || fail "EBML top-level regression test is missing."
grep -Fq 'unknownElementInsideMasterFollowedByValidElement' "$EBML_PATCH" || fail "EBML master-child regression test is missing."
if grep -Fq 'Assertions.checkStateNotNull' "$EBML_PATCH"; then
    fail "EBML patch uses an API unavailable in the pinned 1.11.1 source."
fi

# Matroska zlib content compression with bounded output and malformed-stream handling.
grep -Fq 'CONTENT_COMPRESSION_ZLIB' "$ZLIB_PATCH" || fail "Matroska zlib support is missing."
grep -Fq 'zlibSampleDecompressor.decompress(input, size)' "$ZLIB_PATCH" || fail "Matroska samples are not routed through the zlib decompressor."
grep -Fq 'MAXIMUM_DECOMPRESSED_SAMPLE_SIZE = 64 * 1024 * 1024' "$ZLIB_CLASS" || fail "Zlib output limit is missing."
grep -Fq 'Zlib inflater made no progress' "$ZLIB_CLASS" || fail "Zlib no-progress protection is missing."
grep -Fq 'decompress_rejectsOutputBeyondConfiguredLimit' "$ZLIB_TEST" || fail "Zlib output-limit test is missing."
grep -Fq 'decompress_rejectsTruncatedZlibStream' "$ZLIB_TEST" || fail "Zlib truncated-stream test is missing."
grep -Fq 'decompress_rejectsTrailingBytes' "$ZLIB_TEST" || fail "Zlib trailing-data test is missing."
check_count "$ZLIB_TEST" 10

# Conservative truncated-tail recovery.
grep -Fq 'trailingZerosAfterCompleteElement' "$TAIL_TEST" || fail "Truncated-tail zero-padding test is missing."
grep -Fq 'extractor_truncatedClusterTailAfterSeekMap_returnsEndOfInput' "$TAIL_TEST" || fail "Truncated cluster-tail integration test is missing."
check_count "$TAIL_TEST" 6

# Nested SeekHead traversal: bounded hops, cycle/backward guards and per-track CueTrack.
grep -Fq 'MAX_SEEK_HEAD_FOLLOWS = 4' "$NESTED_PATCH" || fail "Nested SeekHead hop limit is missing."
grep -Fq 'shouldFollowNestedSeekHead' "$NESTED_PATCH" || fail "Nested SeekHead decision helper is missing."
grep -Fq 'nextNestedSeekHeadPosition' "$NESTED_PATCH" || fail "Nested SeekHead position guard is missing."
grep -Fq 'extractor_nestedSeekHeadToTrailingCues_buildsSeekableSeekMap' "$NESTED_TEST" || fail "Nested SeekHead integration test is missing."
grep -Fq 'ebmlUint(0xF7, 1)' "$NESTED_TEST" || fail "Nested SeekHead fixture lacks the 1.11.1 CueTrack element."
check_count "$NESTED_TEST" 6

# Ignore stale container Dolby Vision private data only when explicit SDR metadata says it is stale.
grep -Fq 'isStaleContainerDolbyVisionConfig' "$DV_PATCH" || fail "Stale Dolby Vision guard is missing."
grep -Fq 'C.COLOR_TRANSFER_SDR' "$DV_PATCH" || fail "Stale Dolby Vision guard does not check SDR transfer."
grep -Fq 'extractor_sdrColorMetadataWithStaleDvConfig_keepsHevcMimeType' "$DV_TEST" || fail "Stale Dolby Vision SDR test is missing."
grep -Fq 'extractor_pqColorMetadataWithDvConfig_usesDolbyVisionMimeType' "$DV_TEST" || fail "Valid PQ Dolby Vision test is missing."
check_count "$DV_TEST" 4

# HEVC alternative-transfer SEI: bounded scan, payload type 147, no sample consumption.
grep -Fq 'maybeApplyHevcAlternativeTransfer' "$HEVC_PATCH" || fail "HEVC alternative-transfer integration is missing."
grep -Fq 'MAX_HEVC_ALTERNATIVE_TRANSFER_SAMPLES = 8' "$HEVC_PATCH" || fail "HEVC SEI scan is not bounded."
grep -Fq 'SEI_PAYLOAD_TYPE_ALTERNATIVE_TRANSFER = 147' "$HEVC_HELPER" || fail "HEVC alternative-transfer SEI payload type is missing."
grep -Fq 'C.COLOR_TRANSFER_HLG' "$HEVC_HELPER" || fail "HEVC HLG mapping is missing."
grep -Fq 'C.COLOR_TRANSFER_ST2084' "$HEVC_HELPER" || fail "HEVC PQ mapping is missing."
grep -Fq 'extractor_hevcSampleWithHlgAlternativeTransferSei_updatesTrackColorInfo' "$HEVC_TEST" || fail "HEVC HLG integration test is missing."
check_count "$HEVC_TEST" 10

# Tracks-after-Clusters: single detour and safe return from an invalid SeekHead pointer.
grep -Fq 'shouldSeekForTracksBeforeCluster' "$TRACKS_PATCH" || fail "Tracks-after-Clusters detour predicate is missing."
grep -Fq 'returnFromTracks' "$TRACKS_PATCH" || fail "Invalid Tracks SeekHead pointer recovery is missing."
grep -Fq 'tracksPlacedAfterCluster_triggerDetour' "$TRACKS_TEST" || fail "Tracks-after-Clusters predicate test is missing."
grep -Fq 'extractor_tracksAndCuesAfterCluster_readsTracksSeekMapAndSamples' "$TRACKS_TEST" || fail "Tracks/Cues-after-Clusters integration test is missing."
grep -Fq 'ebmlUint(0xF7, 1)' "$TRACKS_TEST" || fail "Tracks-after-Clusters fixture lacks CueTrack."
check_count "$TRACKS_TEST" 6

# DTS-UHD Profile 2 identification and bounded DTS-HD header parsing.
grep -Fq 'MAX_DTS_HD_HEADER_SIZE = 4096' "$DTS_PATCH" || fail "DTS-HD header bound is missing."
grep -Fq 'MimeTypes.AUDIO_DTS_UHD_P2' "$DTS_PATCH" || fail "DTS-UHD Profile 2 MIME detection is missing."
grep -Fq 'private static boolean peekBytes' "$DTS_PATCH" || fail "Bounded DTS peek helper is missing."
grep -Fq 'largeSample_peeksOnlyBoundedHeaderBytes' "$DTS_TEST" || fail "Large-sample bounded DTS test is missing."
grep -Fq 'getMaxPeekLimit()' "$DTS_TEST" || fail "DTS tests do not assert bounded peeking."
grep -Fq 'truncatedCoreHeader_returnsOriginalFormat' "$DTS_TEST" || fail "Truncated DTS core-header regression test is missing."
grep -Fq 'catch (EOFException e)' "$DTS_PATCH" || fail "Truncated DTS peeks are not handled safely."
check_count "$DTS_TEST" 11

# Blu-ray HDMV PGS/TrueHD payload readers use the 1.11.1 end-of-input lifecycle.
grep -Fq 'TS_STREAM_TYPE_HDMV_TRUEHD = 0x83' "$HDMV_PATCH" || fail "HDMV TrueHD stream type is missing."
grep -Fq 'TS_STREAM_TYPE_HDMV_PGS = 0x90' "$HDMV_PATCH" || fail "HDMV PGS stream type is missing."
grep -Fq 'new HdmvTrueHdReader' "$HDMV_PATCH" || fail "HDMV TrueHD reader is not registered."
grep -Fq 'new HdmvPgsReader' "$HDMV_PATCH" || fail "HDMV PGS reader is not registered."
grep -Fq 'public void endOfInputReached()' "$HDMV_PGS_SOURCE" || fail "PGS EOF cleanup is missing."
grep -Fq 'public void endOfInputReached()' "$HDMV_TRUEHD_SOURCE" || fail "TrueHD partial-chunk flush is missing."
if grep -Fq 'packetFinished(boolean' "$HDMV_PGS_SOURCE" "$HDMV_TRUEHD_SOURCE"; then
    fail "HDMV readers use the obsolete pre-1.11.1 packetFinished signature."
fi
grep -Fq 'reader.endOfInputReached()' "$HDMV_TRUEHD_TEST" || fail "TrueHD EOF flush test is missing."
grep -Fq 'endOfInputReached_discardsIncompleteDisplaySetAndSegment' "$HDMV_PGS_TEST" || fail "PGS EOF cleanup test is missing."
check_count "$HDMV_PGS_TEST" 3
check_count "$HDMV_TRUEHD_TEST" 3

# The source applier must validate and apply the exact pinned 1.11.1 source in a clean checkout.
grep -Fq 'git -C "$SOURCE_ROOT" apply --check "$patch_file"' "$APPLIER" || fail "Applier does not preflight patch application."
grep -Fq '7286492527b8db7116f56abe836cba62002e3029' "$APPLIER" || fail "Applier does not pin the exact Media3 source commit."
grep -Fq 'nuvio-media3-1.11.1-patches-v10-applied' "$APPLIER" || fail "Applier does not record the v10 completion marker."
grep -Fq 'LEGACY_STATE_FILE' "$APPLIER" || fail "Applier does not reject stale patch-set markers."
for patch_name in MP4_PATCH EBML_PATCH ZLIB_PATCH TAIL_PATCH NESTED_PATCH DV_PATCH HEVC_PATCH TRACKS_AFTER_CLUSTERS_PATCH DTS_PATCH HDMV_PATCH; do
    grep -Fq "$patch_name=" "$APPLIER" || fail "Applier is missing $patch_name."
done

printf 'PASS: all ten Media3 1.11.1 source patches, unified-diff hunk counts, regression fixtures and pinned-source applier checks are present. No Gradle task was run.\n'
 "$1" || true)"
    [ "$actual" -eq "$2" ] || fail "Expected $2 tests in $1; found $actual."
}

# Validate unified-diff hunk counts before handing patches to git apply.
# This catches malformed patch files even when their source markers look correct.
command -v python3 >/dev/null 2>&1 || fail "python3 is required for unified-diff validation."
python3 - "$PATCH_DIR" <<'PY'
import pathlib
import re
import sys

HEADER = re.compile(r"^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@")

def validate_patch_text(text, label):
    active = False
    expected_old = expected_new = old_count = new_count = 0

    def finish():
        if active and (old_count != expected_old or new_count != expected_new):
            raise ValueError(
                f"{label}: hunk expected -{expected_old}/+{expected_new} lines, "
                f"found -{old_count}/+{new_count}"
            )

    for line_number, line in enumerate(text.splitlines(), start=1):
        if line.startswith("diff --git "):
            finish()
            active = False
        elif line.startswith("@@ "):
            finish()
            match = HEADER.match(line)
            if not match:
                raise ValueError(f"{label}:{line_number}: malformed hunk header: {line}")
            expected_old = int(match.group(2) or 1)
            expected_new = int(match.group(4) or 1)
            old_count = new_count = 0
            active = True
        elif active:
            if line.startswith("\\"):
                continue
            if line.startswith("-"):
                old_count += 1
            elif line.startswith("+"):
                new_count += 1
            elif line.startswith(" "):
                old_count += 1
                new_count += 1
            else:
                raise ValueError(f"{label}:{line_number}: invalid hunk line: {line!r}")
    finish()

# Prove the validator rejects a deliberately malformed hunk before checking real patches.
invalid_fixture = "diff --git a/a b/a\n--- a/a\n+++ b/a\n@@ -1,2 +1,2 @@\n old\n+new\n"
try:
    validate_patch_text(invalid_fixture, "invalid-fixture")
except ValueError:
    pass
else:
    raise SystemExit("FAIL: unified-diff validator accepted a malformed fixture")

patch_dir = pathlib.Path(sys.argv[1])
patches = sorted(patch_dir.glob("*.patch"))
if not patches:
    raise SystemExit("FAIL: no Media3 source patches were found")
for patch in patches:
    validate_patch_text(patch.read_text(encoding="utf-8"), patch.name)
print(f"PASS: unified-diff hunk counts validated for {len(patches)} Media3 patches.")
PY

for file in \
    "$MP4_PATCH" "$EBML_PATCH" "$ZLIB_PATCH" "$TAIL_PATCH" "$NESTED_PATCH" \
    "$DV_PATCH" "$HEVC_PATCH" "$TRACKS_PATCH" "$DTS_PATCH" \
    "$MP4_TEST" "$ZLIB_CLASS" "$ZLIB_TEST" "$TAIL_TEST" "$NESTED_TEST" \
    "$DV_TEST" "$HEVC_HELPER" "$HEVC_TEST" "$TRACKS_TEST" "$DTS_TEST" \
    "$README" "$APPLIER"; do
    check_file "$file"
done

# MP4 out-of-band text prefetch: bounded memory/work and correct seek reset.
grep -Fq 'private void prepareOutOfBandTextPrefetch()' "$MP4_PATCH" || fail "MP4 prefetch implementation is missing."
grep -Fq 'MAX_PREFETCHED_TEXT_BYTES = 4 * 1024 * 1024' "$MP4_PATCH" || fail "MP4 prefetch byte budget is missing."
grep -Fq 'MAX_OUT_OF_BAND_TEXT_RUNS = 32' "$MP4_PATCH" || fail "MP4 prefetch run limit is missing."
grep -Fq 'else if (!textPrefetchComplete)' "$MP4_PATCH" || fail "MP4 seek does not clear an interrupted prefetch."
grep -Fq 'minIt35TimestampUs <= minVideoTimestampUs' "$MP4_PATCH" || fail "MP4 ITU-T T.35 ordering is not preserved."
grep -Fq 'clusteredTx3gAtEndOfFile_isPrefetchedAndDoesNotReloadDuringPlayback' "$MP4_TEST" || fail "MP4 clustered tx3g regression test is missing."
grep -Fq 'thirtyThreeOutOfBandTextRuns_areNotPrefetchedButStillPlayed' "$MP4_TEST" || fail "MP4 run-limit regression test is missing."
grep -Fq 'scatteredEmptyTx3g_doesNotPrefetchOrReloadAndKeepsRealCues' "$MP4_TEST" || fail "MP4 empty-cue regression test is missing."
check_count "$MP4_TEST" 20
if grep -Eq 'acceptHeic|compressedMoov_endsWithoutASeekMap' "$MP4_TEST"; then
    fail "MP4 tests contain APIs or behavior unavailable in Media3 1.11.1."
fi

# EBML reader state reset after skipping an unknown-sized element.
grep -Fq 'elementContentSize = 0;' "$EBML_PATCH" || fail "EBML content size is not reset."
grep -Fq 'elementId = 0;' "$EBML_PATCH" || fail "EBML element ID is not reset."
grep -Fq 'unknownElementSkippedAndResetsStateBeforeNextElement' "$EBML_PATCH" || fail "EBML top-level regression test is missing."
grep -Fq 'unknownElementInsideMasterFollowedByValidElement' "$EBML_PATCH" || fail "EBML master-child regression test is missing."
if grep -Fq 'Assertions.checkStateNotNull' "$EBML_PATCH"; then
    fail "EBML patch uses an API unavailable in the pinned 1.11.1 source."
fi

# Matroska zlib content compression with bounded output and malformed-stream handling.
grep -Fq 'CONTENT_COMPRESSION_ZLIB' "$ZLIB_PATCH" || fail "Matroska zlib support is missing."
grep -Fq 'zlibSampleDecompressor.decompress(input, size)' "$ZLIB_PATCH" || fail "Matroska samples are not routed through the zlib decompressor."
grep -Fq 'MAXIMUM_DECOMPRESSED_SAMPLE_SIZE = 64 * 1024 * 1024' "$ZLIB_CLASS" || fail "Zlib output limit is missing."
grep -Fq 'Zlib inflater made no progress' "$ZLIB_CLASS" || fail "Zlib no-progress protection is missing."
grep -Fq 'decompress_rejectsOutputBeyondConfiguredLimit' "$ZLIB_TEST" || fail "Zlib output-limit test is missing."
grep -Fq 'decompress_rejectsTruncatedZlibStream' "$ZLIB_TEST" || fail "Zlib truncated-stream test is missing."
grep -Fq 'decompress_rejectsTrailingBytes' "$ZLIB_TEST" || fail "Zlib trailing-data test is missing."
check_count "$ZLIB_TEST" 10

# Conservative truncated-tail recovery.
grep -Fq 'trailingZerosAfterCompleteElement' "$TAIL_TEST" || fail "Truncated-tail zero-padding test is missing."
grep -Fq 'extractor_truncatedClusterTailAfterSeekMap_returnsEndOfInput' "$TAIL_TEST" || fail "Truncated cluster-tail integration test is missing."
check_count "$TAIL_TEST" 6

# Nested SeekHead traversal: bounded hops, cycle/backward guards and per-track CueTrack.
grep -Fq 'MAX_SEEK_HEAD_FOLLOWS = 4' "$NESTED_PATCH" || fail "Nested SeekHead hop limit is missing."
grep -Fq 'shouldFollowNestedSeekHead' "$NESTED_PATCH" || fail "Nested SeekHead decision helper is missing."
grep -Fq 'nextNestedSeekHeadPosition' "$NESTED_PATCH" || fail "Nested SeekHead position guard is missing."
grep -Fq 'extractor_nestedSeekHeadToTrailingCues_buildsSeekableSeekMap' "$NESTED_TEST" || fail "Nested SeekHead integration test is missing."
grep -Fq 'ebmlUint(0xF7, 1)' "$NESTED_TEST" || fail "Nested SeekHead fixture lacks the 1.11.1 CueTrack element."
check_count "$NESTED_TEST" 6

# Ignore stale container Dolby Vision private data only when explicit SDR metadata says it is stale.
grep -Fq 'isStaleContainerDolbyVisionConfig' "$DV_PATCH" || fail "Stale Dolby Vision guard is missing."
grep -Fq 'C.COLOR_TRANSFER_SDR' "$DV_PATCH" || fail "Stale Dolby Vision guard does not check SDR transfer."
grep -Fq 'extractor_sdrColorMetadataWithStaleDvConfig_keepsHevcMimeType' "$DV_TEST" || fail "Stale Dolby Vision SDR test is missing."
grep -Fq 'extractor_pqColorMetadataWithDvConfig_usesDolbyVisionMimeType' "$DV_TEST" || fail "Valid PQ Dolby Vision test is missing."
check_count "$DV_TEST" 4

# HEVC alternative-transfer SEI: bounded scan, payload type 147, no sample consumption.
grep -Fq 'maybeApplyHevcAlternativeTransfer' "$HEVC_PATCH" || fail "HEVC alternative-transfer integration is missing."
grep -Fq 'MAX_HEVC_ALTERNATIVE_TRANSFER_SAMPLES = 8' "$HEVC_PATCH" || fail "HEVC SEI scan is not bounded."
grep -Fq 'SEI_PAYLOAD_TYPE_ALTERNATIVE_TRANSFER = 147' "$HEVC_HELPER" || fail "HEVC alternative-transfer SEI payload type is missing."
grep -Fq 'C.COLOR_TRANSFER_HLG' "$HEVC_HELPER" || fail "HEVC HLG mapping is missing."
grep -Fq 'C.COLOR_TRANSFER_ST2084' "$HEVC_HELPER" || fail "HEVC PQ mapping is missing."
grep -Fq 'extractor_hevcSampleWithHlgAlternativeTransferSei_updatesTrackColorInfo' "$HEVC_TEST" || fail "HEVC HLG integration test is missing."
check_count "$HEVC_TEST" 10

# Tracks-after-Clusters: single detour and safe return from an invalid SeekHead pointer.
grep -Fq 'shouldSeekForTracksBeforeCluster' "$TRACKS_PATCH" || fail "Tracks-after-Clusters detour predicate is missing."
grep -Fq 'returnFromTracks' "$TRACKS_PATCH" || fail "Invalid Tracks SeekHead pointer recovery is missing."
grep -Fq 'tracksPlacedAfterCluster_triggerDetour' "$TRACKS_TEST" || fail "Tracks-after-Clusters predicate test is missing."
grep -Fq 'extractor_tracksAndCuesAfterCluster_readsTracksSeekMapAndSamples' "$TRACKS_TEST" || fail "Tracks/Cues-after-Clusters integration test is missing."
grep -Fq 'ebmlUint(0xF7, 1)' "$TRACKS_TEST" || fail "Tracks-after-Clusters fixture lacks CueTrack."
check_count "$TRACKS_TEST" 6

# DTS-UHD Profile 2 identification and bounded DTS-HD header parsing.
grep -Fq 'MAX_DTS_HD_HEADER_SIZE = 4096' "$DTS_PATCH" || fail "DTS-HD header bound is missing."
grep -Fq 'MimeTypes.AUDIO_DTS_UHD_P2' "$DTS_PATCH" || fail "DTS-UHD Profile 2 MIME detection is missing."
grep -Fq 'private static boolean peekBytes' "$DTS_PATCH" || fail "Bounded DTS peek helper is missing."
grep -Fq 'largeSample_peeksOnlyBoundedHeaderBytes' "$DTS_TEST" || fail "Large-sample bounded DTS test is missing."
grep -Fq 'getMaxPeekLimit()' "$DTS_TEST" || fail "DTS tests do not assert bounded peeking."
grep -Fq 'truncatedCoreHeader_returnsOriginalFormat' "$DTS_TEST" || fail "Truncated DTS core-header regression test is missing."
grep -Fq 'catch (EOFException e)' "$DTS_PATCH" || fail "Truncated DTS peeks are not handled safely."
check_count "$DTS_TEST" 11

# The source applier must validate and apply the exact pinned 1.11.1 source in a clean checkout.
grep -Fq 'git -C "$SOURCE_ROOT" apply --check "$patch_file"' "$APPLIER" || fail "Applier does not preflight patch application."
grep -Fq '7286492527b8db7116f56abe836cba62002e3029' "$APPLIER" || fail "Applier does not pin the exact Media3 source commit."
grep -Fq 'nuvio-media3-1.11.1-patches-v9-applied' "$APPLIER" || fail "Applier does not record the v9 completion marker."
grep -Fq 'LEGACY_STATE_FILE' "$APPLIER" || fail "Applier does not reject stale patch-set markers."
for patch_name in MP4_PATCH EBML_PATCH ZLIB_PATCH TAIL_PATCH NESTED_PATCH DV_PATCH HEVC_PATCH TRACKS_AFTER_CLUSTERS_PATCH DTS_PATCH; do
    grep -Fq "$patch_name=" "$APPLIER" || fail "Applier is missing $patch_name."
done

printf 'PASS: all nine Media3 1.11.1 source patches, regression fixtures and pinned-source applier checks are present. No Gradle task was run.\n'
