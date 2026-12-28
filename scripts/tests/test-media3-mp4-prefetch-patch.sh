#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_DIR="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
PATCH_DIR="$REPO_DIR/tools/media3/patches/1.11.1"
APPLIER="$REPO_DIR/tools/media3/apply-patches.sh"

MP4_PATCH="$PATCH_DIR/0001-mp4-out-of-band-text-prefetch.patch"
MP4_VIDEO_SCOPE_FIX_PATCH="$PATCH_DIR/0024-mp4-video-reference-track-scope-fix.patch"
MATROSKA_COLOR_SCOPE_FIX_PATCH="$PATCH_DIR/0025-matroska-container-color-transfer-scope-fix.patch"
EBML_PATCH="$PATCH_DIR/0002-ebml-reader-unknown-element-reset.patch"
ZLIB_PATCH="$PATCH_DIR/0003-matroska-zlib-content-compression.patch"
TAIL_PATCH="$PATCH_DIR/0004-matroska-truncated-tail-recovery.patch"
NESTED_PATCH="$PATCH_DIR/0005-matroska-nested-seekhead.patch"
DV_PATCH="$PATCH_DIR/0006-matroska-stale-dolby-vision-config.patch"
HEVC_PATCH="$PATCH_DIR/0007-matroska-hevc-hlg-sei-detection.patch"
DTS_PATCH="$PATCH_DIR/0009-dts-uhd-detection-bounded-header-peek.patch"
DTS_EOF_PATCH="$PATCH_DIR/0026-matroska-dts-empty-stream-finalization.patch"
DUPLICATE_TRACKS_PATCH="$PATCH_DIR/0027-matroska-skip-duplicate-tracks-after-replay.patch"
PRECACHE_COMPLETION_PATCH="$PATCH_DIR/0028-precache-helper-completion-wait.patch"
IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH="$PATCH_DIR/0029-image-playback-not-ending-timeout.patch"
BIDI_UTILS_PATCH="$PATCH_DIR/0030-media3-bidi-utils-rtl-locale-span-preservation.patch"
PROGRESSIVE_RETRY_PATCH="$PATCH_DIR/0031-exoplayer-progressive-retry-position.patch"
HDMV_PATCH="$PATCH_DIR/0010-hdmv-pgs-truehd-streams.patch"
BDAV_PATCH="$PATCH_DIR/0011-bdav-m2ts-192-byte-packet-stride.patch"
FFMPEG_PATCH="$PATCH_DIR/0012-ffmpeg-16k-page-alignment.patch"
AV1_PATCH="$PATCH_DIR/0013-av1-16k-page-alignment.patch"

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
BDAV_TEST="$PATCH_DIR/BdavM2tsExtractorTest.java"
FFMPEG_DECODER="$PATCH_DIR/FfmpegAudioDecoder.java"
FFMPEG_RENDERER="$PATCH_DIR/FfmpegAudioRenderer.java"
FFMPEG_JNI="$PATCH_DIR/ffmpeg_jni.cc"
DOWNMIX_HEADER="$PATCH_DIR/downmix_math.h"
FFMPEG_API_TEST="$PATCH_DIR/FfmpegDownmixApiContractTest.java"
FFMPEG_NOTICE="$PATCH_DIR/NOTICE.md"
FFMPEG_LICENSE="$PATCH_DIR/LICENSE-GPL-3.0.txt"
BUILD_FFMPEG="$REPO_DIR/tools/media3/build-ffmpeg-9.1.sh"
DOWNMIX_MATH_TEST="$REPO_DIR/tools/media3/tests/downmix_math_test.cc"
DOWNMIX_MATH_RUNNER="$REPO_DIR/tools/media3/tests/test-downmix-math.sh"
README="$PATCH_DIR/README.md"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

check_file() {
    [ -s "$1" ] || fail "Required Media3 source or test file is missing: $1"
}

check_count() {
    actual="$(grep -c '^[[:space:]]*@Test$' "$1" || true)"
    [ "$actual" -eq "$2" ] || fail "Expected $2 tests in $1; found $actual."
}

# Validate the complete patch inventory against the manifest. Patch syntax and
# application are proven against the pinned source by apply-patches.sh's ordered
# alternate-index git apply --cached preflight, not by a hand-written hunk counter.
command -v python3 >/dev/null 2>&1 || fail "python3 is required for manifest validation."
python3 - "$REPO_DIR/tools/media3/manifest/1.11.1.json" "$PATCH_DIR" <<'PY'
import json
import pathlib
import sys

manifest = json.loads(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"))
patch_dir = pathlib.Path(sys.argv[2])
patches = manifest.get("source_patch_files", [])
if not patches or len(patches) != len(set(patches)):
    raise SystemExit("FAIL: manifest source-patch inventory is empty or contains duplicate entries.")
for name in patches:
    path = patch_dir / name
    if not path.is_file() or path.stat().st_size == 0:
        raise SystemExit(f"FAIL: manifest patch is missing or empty: {name}")
    content = path.read_text(encoding="utf-8")
    if "diff --git " not in content or "--- " not in content or "+++ " not in content:
        raise SystemExit(f"FAIL: not a Git unified patch: {name}")
print(f"PASS: all {len(patches)} manifest patches exist and have Git diff structure.")
PY

for file in \
    "$MP4_PATCH" "$EBML_PATCH" "$ZLIB_PATCH" "$TAIL_PATCH" "$NESTED_PATCH" \
    "$DV_PATCH" "$HEVC_PATCH" "$DTS_PATCH" "$DTS_EOF_PATCH" "$DUPLICATE_TRACKS_PATCH" "$PRECACHE_COMPLETION_PATCH" "$IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH" "$BIDI_UTILS_PATCH" "$PROGRESSIVE_RETRY_PATCH" "$HDMV_PATCH" "$BDAV_PATCH" \
    "$MP4_TEST" "$ZLIB_CLASS" "$ZLIB_TEST" "$TAIL_TEST" "$NESTED_TEST" \
    "$DV_TEST" "$HEVC_HELPER" "$HEVC_TEST" "$TRACKS_TEST" "$DTS_TEST" \
    "$HDMV_PGS_SOURCE" "$HDMV_TRUEHD_SOURCE" "$HDMV_PGS_TEST" "$HDMV_TRUEHD_TEST" \
    "$BDAV_TEST" "$FFMPEG_PATCH" "$AV1_PATCH" "$MP4_VIDEO_SCOPE_FIX_PATCH" "$MATROSKA_COLOR_SCOPE_FIX_PATCH" "$FFMPEG_DECODER" "$FFMPEG_RENDERER" "$FFMPEG_JNI" \
    "$DOWNMIX_HEADER" "$FFMPEG_API_TEST" "$FFMPEG_NOTICE" "$FFMPEG_LICENSE" \
    "$BUILD_FFMPEG" "$DOWNMIX_MATH_TEST" "$DOWNMIX_MATH_RUNNER" "$README" "$APPLIER"; do
    check_file "$file"
done

# The repeated-range regression must wait for the real completion callback before
# requesting the same range again. Preserve the test and its original assertion.
grep -Fq 'preCacheAgainWithSameTimeRange_afterDownloadCompleted_startNewPreCacheRequest()' "$PRECACHE_COMPLETION_PATCH" || fail "PreCacheHelper completion-race regression target is missing."
grep -Fq '.onPreCacheCompleted(any());' "$PRECACHE_COMPLETION_PATCH" || fail "PreCacheHelper regression patch does not observe the completion callback."
grep -Fq 'runMainLooperUntil(() -> preCacheTerminated.get());' "$PRECACHE_COMPLETION_PATCH" || fail "PreCacheHelper regression patch does not wait for the completion callback."
grep -Fq 'assertThat(createMediaSourceLatch.await(TIMEOUT_MS, MILLISECONDS)).isTrue();' "$PRECACHE_COMPLETION_PATCH" || fail "PreCacheHelper patch must retain the original second-request assertion."

# MP4 out-of-band text prefetch: bounded memory/work and correct seek reset.
grep -Fq 'private void prepareOutOfBandTextPrefetch()' "$MP4_PATCH" || fail "MP4 prefetch implementation is missing."
grep -Fq 'MAX_PREFETCHED_TEXT_BYTES = 4 * 1024 * 1024' "$MP4_PATCH" || fail "MP4 prefetch byte budget is missing."
grep -Fq 'MAX_PREFETCHED_TEXT_SAMPLES = 4096' "$MP4_PATCH" || fail "MP4 prefetch sample-slot budget is missing."
grep -Fq 'MAX_OUT_OF_BAND_TEXT_RUNS = 32' "$MP4_PATCH" || fail "MP4 prefetch run limit is missing."
grep -Fq 'else if (!textPrefetchComplete)' "$MP4_PATCH" || fail "MP4 seek does not clear an interrupted prefetch."
grep -Fq 'minIt35TimestampUs <= minVideoTimestampUs' "$MP4_PATCH" || fail "MP4 ITU-T T.35 ordering is not preserved."
grep -Fq 'clusteredTx3gAtEndOfFile_isPrefetchedAndDoesNotReloadDuringPlayback' "$MP4_TEST" || fail "MP4 clustered tx3g regression test is missing."
grep -Fq 'thirtyThreeOutOfBandTextRuns_areNotPrefetchedButStillPlayed' "$MP4_TEST" || fail "MP4 run-limit regression test is missing."
grep -Fq 'oversizedOutOfBandTextSampleTable_isNotPrefetchedButStillPlayed' "$MP4_TEST" || fail "MP4 oversized sample-table regression test is missing."
grep -Fq 'scatteredEmptyTx3g_preservesCueClearSamplesAndRealCues' "$MP4_TEST" || fail "MP4 empty-cue regression test is missing."
check_count "$MP4_TEST" 21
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
grep -Fq 'MAXIMUM_COMPRESSED_SAMPLE_SIZE = 1 * 1024 * 1024' "$ZLIB_CLASS" || fail "Zlib compressed-input limit is missing."
grep -Fq 'MAXIMUM_DECOMPRESSED_SAMPLE_SIZE = 4 * 1024 * 1024' "$ZLIB_CLASS" || fail "Zlib output limit is missing."
grep -Fq 'inputLength - inputPosition' "$ZLIB_CLASS" || fail "Zlib input size is not checked against remaining source length."
grep -Fq 'Zlib inflater made no progress' "$ZLIB_CLASS" || fail "Zlib no-progress protection is missing."
grep -Fq 'decompress_rejectsOutputBeyondConfiguredLimit' "$ZLIB_TEST" || fail "Zlib output-limit test is missing."
grep -Fq 'decompress_rejectsTruncatedZlibStream' "$ZLIB_TEST" || fail "Zlib truncated-stream test is missing."
grep -Fq 'decompress_rejectsTrailingBytes' "$ZLIB_TEST" || fail "Zlib trailing-data test is missing."
check_count "$ZLIB_TEST" 12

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
grep -Fq 'extractor_tracksAndCuesAfterCluster_readsTracksSeekMapAndSamples' "$TRACKS_TEST" || fail "Tracks/Cues-after-Clusters integration test is missing."
grep -Fq 'ebmlUint(0xF7, 1)' "$TRACKS_TEST" || fail "Tracks-after-Clusters fixture lacks CueTrack."
check_count "$TRACKS_TEST" 2
grep -Fq 'tracksContentPosition != C.INDEX_UNSET && !readTracks' "$APPLIER" || fail "Pinned source does not verify the upstream Tracks-after-Clusters fix."
grep -Fq 'seekPositionAfterReadingTracks != C.INDEX_UNSET' "$APPLIER" || fail "Pinned source does not verify Tracks-after-Clusters seek-map finalization."
if grep -Fq 'TRACKS_AFTER_CLUSTERS_PATCH' "$APPLIER"; then
    fail "Do not apply a duplicate custom Tracks-after-Clusters patch over the pinned upstream fix."
fi

# DTS-UHD Profile 2 identification and bounded DTS-HD header parsing.
grep -Fq 'MAX_DTS_HD_HEADER_SIZE = 4096' "$DTS_PATCH" || fail "DTS-HD header bound is missing."
grep -Fq 'MimeTypes.AUDIO_DTS_UHD_P2' "$DTS_PATCH" || fail "DTS-UHD Profile 2 MIME detection is missing."
grep -Fq 'private static boolean peekBytes' "$DTS_PATCH" || fail "Bounded DTS peek helper is missing."
grep -Fq 'largeSample_peeksOnlyBoundedHeaderBytes' "$DTS_TEST" || fail "Large-sample bounded DTS test is missing."
grep -Fq 'getMaxPeekLimit()' "$DTS_TEST" || fail "DTS tests do not assert bounded peeking."
grep -Fq 'truncatedCoreHeader_returnsOriginalFormat' "$DTS_TEST" || fail "Truncated DTS core-header regression test is missing."
grep -Fq 'catch (EOFException e)' "$DTS_PATCH" || fail "Truncated DTS peeks are not handled safely."
grep -Fq 'waitingForDtsAnalysis' "$DTS_EOF_PATCH" || fail "Empty-stream DTS finalization is missing."
grep -Fq 'maybeEndTracks();' "$DTS_EOF_PATCH" || fail "Empty-stream DTS does not complete track finalization."
grep -Fq 'skipDuplicateTracks && !isLevel1Element(id)' "$DUPLICATE_TRACKS_PATCH" || fail "Duplicate Tracks replay must preserve EBML level-one boundaries."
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

# BDAV M2TS: 192-byte cadence, PCR seeking and no-sniff partial-read buffering.
grep -Fq 'TS_BDAV_PACKET_SIZE = 192' "$BDAV_PATCH" || fail "BDAV packet-size constant is missing."
grep -Fq 'EXTENSION_M2TS' "$BDAV_PATCH" || fail "M2TS URI inference is missing."
grep -Fq 'EXTENSION_MTS' "$BDAV_PATCH" || fail "MTS URI inference is missing."
grep -Fq 'TS_STREAM_TYPE_HDMV_DTS_HD_MA' "$BDAV_PATCH" || fail "HDMV DTS-HD MA stream mapping is missing."
grep -Fq 'requiredBytes' "$BDAV_PATCH" || fail "No-sniff partial-read buffering is missing."
grep -Fq '.setSimulatePartialReads(simulatePartialReads)' "$BDAV_TEST" || fail "BDAV partial-read input configuration is missing."
grep -Fq 'read_withoutSniff_withPartialReads_detectsPacketStrideBeforeParsing' "$BDAV_TEST" || fail "BDAV partial-read integration test is missing."
grep -Fq 'simulatePartialReads= */ true' "$BDAV_TEST" || fail "BDAV partial-read test does not enable partial reads."
check_count "$BDAV_TEST" 5

# FFmpeg downmix source port, API contract, 16 KiB ELF alignment and pinned native toolchain.
grep -Fq 'target_link_options(ffmpegJNI PRIVATE "-Wl,-z,max-page-size=16384")' "$FFMPEG_PATCH" || fail "FFmpeg 16 KiB linker alignment is missing."
grep -Fq 'target_link_options(dav1dJNI PRIVATE "-Wl,-z,max-page-size=16384")' "$AV1_PATCH" || fail "AV1 16 KiB linker alignment is missing."
grep -Fq 'requestedOutputLayoutName' "$FFMPEG_DECODER" || fail "FFmpeg decoder does not accept a requested output layout."
grep -Fq 'userCenterMixLevelDb' "$FFMPEG_DECODER" || fail "FFmpeg decoder does not pass center-mix control to JNI."
grep -Fq 'shouldOutputFloat(inputFormat)' "$FFMPEG_RENDERER" || fail "FFmpeg renderer does not preserve the upstream float path for non-downmix playback."
grep -Fq 'setAudioOutputChannels' "$FFMPEG_RENDERER" || fail "FFmpeg renderer channel-layout API is missing."
grep -Fq 'setDownmixNormalizationEnabled' "$FFMPEG_RENDERER" || fail "FFmpeg renderer normalization API is missing."
grep -Fq 'nuvio_media3::applyCenterMixDbOffset' "$FFMPEG_JNI" || fail "FFmpeg JNI does not use the tested center-mix math."
grep -Fq 'MAX_OUTPUT_BUFFER_SIZE = 64 * 1024 * 1024' "$FFMPEG_JNI" || fail "FFmpeg native output buffer limit is missing."
grep -Fq 'GetDirectBufferCapacity(outputData)' "$FFMPEG_JNI" || fail "FFmpeg JNI direct-buffer capacity check is missing."
grep -Fq 'AV_FRAME_DATA_DOWNMIX_INFO' "$FFMPEG_JNI" || fail "FFmpeg downmix metadata is not consumed."
grep -Fq 'AVPacket* packet = decoderContext->packet' "$FFMPEG_JNI" || fail "FFmpeg must reuse one packet per decoder context."
grep -Fq 'AVFrame* frame = decoderContext->frame' "$FFMPEG_JNI" || fail "FFmpeg must reuse one frame per decoder context."
grep -Fq 'av_packet_unref(packet)' "$FFMPEG_JNI" || fail "FFmpeg must unreference reusable packet data."
grep -Fq 'av_frame_unref(frame)' "$FFMPEG_JNI" || fail "FFmpeg must unreference reusable frame data."
grep -Fq 'getGeometricOutputBufferCapacity' "$FFMPEG_DECODER" || fail "FFmpeg output buffer growth must be geometric."
grep -Fq 'return currentChapter == null' "$REPO_DIR/tools/media3/patches/1.11.1/0020-matroska-legacy-muxingapp-id.patch" || fail "Matroska legacy 0x80 classification must use the active ChapterAtom state."
grep -Fq 'av_channel_layout_uninit(&inputLayout)' "$FFMPEG_JNI" || fail "FFmpeg input layout failure must release partial layout ownership."
grep -Fq 'scatteredEmptyTx3g_preservesCueClearSamplesAndRealCues' "$MP4_TEST" || fail "MP4 zero-length cue-clear coverage is missing."
check_count "$FFMPEG_API_TEST" 4
grep -Fq '6a99270c64693cc15df80e2fc8ce6b1628a954b5' "$BUILD_FFMPEG" || fail "FFmpeg source commit is not pinned."
grep -Fq '29.0.14206865' "$BUILD_FFMPEG" || fail "FFmpeg NDK revision is not pinned."
grep -Fq 'MIN_SDK=24' "$BUILD_FFMPEG" || fail "FFmpeg build does not preserve the app minimum SDK."
grep -Fq 'truehd' "$BUILD_FFMPEG" || fail "FFmpeg TrueHD decoder is missing from the enabled decoder set."
grep -Fq 'LICENSE-LGPL-2.1.txt' "$BUILD_FFMPEG" || fail "FFmpeg LGPL license is not packaged."
grep -Fq 'applyCenterMixDbOffset(minus3Db, -3)' "$DOWNMIX_MATH_TEST" || fail "Center-mix dB-offset regression test is missing."
grep -Fq 'CXX:-c++' "$DOWNMIX_MATH_RUNNER" || fail "Portable host C++ test runner is missing."
grep -Fq 'GPL-3.0-only' "$FFMPEG_NOTICE" || fail "FFmpeg module license provenance is missing."
grep -Fq 'LICENSE-GPL-3.0.txt' "$FFMPEG_NOTICE" || fail "GPL-3.0 license asset is not documented."
grep -Fq 'SPDX-License-Identifier: GPL-3.0-only' "$FFMPEG_JNI" || fail "FFmpeg JNI GPL license marker is missing."

# The source applier must validate and apply the exact pinned 1.11.1 source in a clean checkout.
grep -Fq 'GIT_INDEX_FILE="$PREFLIGHT_INDEX" git -C "$SOURCE_ROOT" read-tree HEAD' "$APPLIER" || fail "Applier does not initialise the ordered alternate-index preflight."
grep -Fq 'GIT_INDEX_FILE="$PREFLIGHT_INDEX" git -C "$SOURCE_ROOT" apply --cached "$patch_file"' "$APPLIER" || fail "Applier does not preflight the complete ordered patch series."
grep -Fq '7286492527b8db7116f56abe836cba62002e3029' "$APPLIER" || fail "Applier does not pin the exact Media3 source commit."
grep -Fq 'nuvio-media3-1.11.1-patches-v33-applied' "$APPLIER" || fail "Applier does not record the v33 completion marker."
grep -Fq 'OLDER_V31_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v31-applied"' "$APPLIER" || fail "Applier does not reject the v31 completion marker."
grep -Fq '.setStuckPlayingNotEndingTimeoutMs(Integer.MAX_VALUE)' "$IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH" || fail "Image playback test-only watchdog override is missing."
grep -Fq 'BidiFormatter.getInstance(/* rtlContext= */ false)' "$BIDI_UTILS_PATCH" || fail "Media3 RTL wrapper must force LTR formatter context."
grep -Fq 'wrapText_rtlDefaultLocaleAndExplicitDirectionalControls_forcesLtrContextAndPreservesSpans' "$BIDI_UTILS_PATCH" || fail "Media3 RTL/span regression test is missing."
grep -Fq 'LEGACY_STATE_FILE' "$APPLIER" || fail "Applier does not reject stale patch-set markers."
grep -Fq 'else if (inputInitialized' "$PROGRESSIVE_RETRY_PATCH" || fail "Progressive retry initialization guard missing."
grep -Fq 'seekToUs_outsideBufferAndFirstOpenFails_retriesLoadFromSeekPosition' "$PROGRESSIVE_RETRY_PATCH" || fail "Progressive retry regression test missing."
for patch_name in MP4_PATCH EBML_PATCH ZLIB_PATCH TAIL_PATCH NESTED_PATCH DV_PATCH HEVC_PATCH DTS_PATCH DTS_EOF_PATCH DUPLICATE_TRACKS_PATCH PRECACHE_COMPLETION_PATCH IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH BIDI_UTILS_PATCH PROGRESSIVE_RETRY_PATCH HDMV_PATCH BDAV_PATCH FFMPEG_PATCH AV1_PATCH BUFFER_SEGMENT_PATCH TRUEHD_CODEC_PATCH ID3_SNIFF_PATCH AAC_GAPLESS_PATCH EMPTY_TRUN_PATCH ADTS_MIDFRAME_PATCH MATROSKA_LEGACY_PATCH WRAPPER_CHECKSUM_PATCH ENDED_LOADING_PATCH AD_SEEK_ACK_PATCH MP4_VIDEO_SCOPE_FIX_PATCH MATROSKA_COLOR_SCOPE_FIX_PATCH; do
    grep -Fq "$patch_name=" "$APPLIER" || fail "Applier is missing $patch_name."
done

printf 'PASS: all thirty Media3 1.11.1 source/build patches, FFmpeg downmix source fixtures and pinned-source applier checks are present. No Media3 build was run.\n'
