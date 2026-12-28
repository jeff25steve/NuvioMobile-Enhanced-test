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
STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v33-applied"
OLDER_V32_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v32-applied"
OLDER_V31_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v31-applied"
LEGACY_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v26-applied"
OLDER_V29_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v29-applied"
OLDER_V28_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v28-applied"
OLDER_V25_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v25-applied"
OLDER_V24_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v24-applied"
OLDER_V23_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v23-applied"
OLDER_V22_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v22-applied"
OLDER_V21_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v21-applied"
OLDER_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v20-applied"
OLDER_V19_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v19-applied"
OLDER_V18_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v18-applied"
OLDER_V17_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v17-applied"
OLDER_V16_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v16-applied"
OLDER_V15_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v15-applied"
OLDER_V14_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v14-applied"
OLDER_V13_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v13-applied"
OLDER_V12_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v12-applied"
OLDER_V11_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v11-applied"
OLDER_V10_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v10-applied"
OLDER_V9_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v9-applied"
OLDEST_V1_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-applied"
ACTUAL_COMMIT="$(git -C "$SOURCE_ROOT" rev-parse HEAD)"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

PREFLIGHT_INDEX=""
cleanup() {
    if [ -n "$PREFLIGHT_INDEX" ]; then
        rm -f "$PREFLIGHT_INDEX" "$PREFLIGHT_INDEX.lock"
    fi
}
trap cleanup EXIT
trap 'exit 1' HUP INT TERM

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

# These three files are intentional Nuvio overlays of existing upstream FFmpeg
# implementation files. Replace only the exact pinned upstream blob or an
# already-installed identical overlay; reject any unexpected local modification.
copy_or_compare_pinned_source() {
    source_file="$1"
    target_file="$2"
    mkdir -p "$(dirname -- "$target_file")"
    if [ -e "$target_file" ]; then
        if cmp -s "$source_file" "$target_file"; then
            return 0
        fi
        relative_path="${target_file#"$SOURCE_ROOT"/}"
        expected_blob="$(git -C "$SOURCE_ROOT" rev-parse "$EXPECTED_COMMIT:$relative_path" 2>/dev/null)" \
            || fail "Pinned upstream source is missing for $(basename -- "$target_file")."
        actual_blob="$(git -C "$SOURCE_ROOT" hash-object --no-filters "$target_file")" \
            || fail "Unable to hash existing $(basename -- "$target_file")."
        [ "$actual_blob" = "$expected_blob" ] \
            || fail "Existing $(basename -- "$target_file") differs from both pinned upstream and approved overlay."
    fi
    cp "$source_file" "$target_file"
}

[ "$ACTUAL_COMMIT" = "$EXPECTED_COMMIT" ] \
    || fail "Expected custom moneytoo/media 1.11.1 source commit $EXPECTED_COMMIT; found $ACTUAL_COMMIT."
grep -Eq '^releaseVersion = "1\.11\.1"$' "$SOURCE_ROOT/gradle/libs.versions.toml" \
    || fail "Pinned source checkout does not declare Media3 1.11.1."
grep -Eq '^compileSdkVersion = "36"$' "$SOURCE_ROOT/gradle/libs.versions.toml" \
    || fail "Pinned Media3 source checkout compileSdk changed; review the toolchain before proceeding."

MP4_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mp4/Mp4Extractor.java"
EBML_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mkv/DefaultEbmlReader.java"
MATROSKA_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mkv/MatroskaExtractor.java"
VARINT_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mkv/VarintReader.java"
ZLIB_CLASS_TARGET="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mkv/MatroskaZlibSampleDecompressor.java"

MP4_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mp4/Mp4MuxLayoutTest.java"
EBML_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mkv/DefaultEbmlReaderTest.java"
ZLIB_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mkv/MatroskaZlibSampleDecompressorTest.java"
TAIL_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mkv/MatroskaTruncatedTailTest.java"
NESTED_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mkv/MatroskaNestedSeekHeadTest.java"
DV_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mkv/MatroskaStaleDolbyVisionTest.java"
HEVC_HELPER_TARGET="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mkv/HevcAlternativeTransferSei.java"
HEVC_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mkv/HevcAlternativeTransferSeiTest.java"
TRACKS_AFTER_CLUSTERS_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mkv/MatroskaTracksAfterClustersTest.java"
DTS_UTIL_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/DtsUtil.java"
DTS_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mkv/MatroskaDtsDetectionTest.java"
HDMV_PGS_SOURCE_TARGET="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/ts/HdmvPgsReader.java"
HDMV_TRUEHD_SOURCE_TARGET="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/ts/HdmvTrueHdReader.java"
HDMV_PGS_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/ts/HdmvPgsReaderTest.java"
HDMV_TRUEHD_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/ts/HdmvTrueHdReaderTest.java"
BDAV_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/ts/BdavM2tsExtractorTest.java"
FFMPEG_DECODER_TARGET="$SOURCE_ROOT/libraries/decoder_ffmpeg/src/main/java/androidx/media3/decoder/ffmpeg/FfmpegAudioDecoder.java"
FFMPEG_RENDERER_TARGET="$SOURCE_ROOT/libraries/decoder_ffmpeg/src/main/java/androidx/media3/decoder/ffmpeg/FfmpegAudioRenderer.java"
FFMPEG_JNI_TARGET="$SOURCE_ROOT/libraries/decoder_ffmpeg/src/main/jni/ffmpeg_jni.cc"
FFMPEG_DOWNMIX_HEADER_TARGET="$SOURCE_ROOT/libraries/decoder_ffmpeg/src/main/jni/downmix_math.h"
FFMPEG_OUTPUT_BUFFER_HEADER_TARGET="$SOURCE_ROOT/libraries/decoder_ffmpeg/src/main/jni/ffmpeg_output_buffer.h"
FFMPEG_OUTPUT_FORMAT_HEADER_TARGET="$SOURCE_ROOT/libraries/decoder_ffmpeg/src/main/jni/ffmpeg_output_format.h"
FFMPEG_API_TEST_TARGET="$SOURCE_ROOT/libraries/decoder_ffmpeg/src/androidTest/java/androidx/media3/decoder/ffmpeg/FfmpegDownmixApiContractTest.java"
FFMPEG_RENDERER_POLICY_TEST_TARGET="$SOURCE_ROOT/libraries/decoder_ffmpeg/src/test/java/androidx/media3/decoder/ffmpeg/FfmpegAudioRendererPolicyTest.java"
FFMPEG_NOTICE_TARGET="$SOURCE_ROOT/libraries/decoder_ffmpeg/NOTICE.md"
FFMPEG_NOTICE_ASSET_TARGET="$SOURCE_ROOT/libraries/decoder_ffmpeg/src/main/assets/NOTICE.md"
FFMPEG_LICENSE_ASSET_TARGET="$SOURCE_ROOT/libraries/decoder_ffmpeg/src/main/assets/LICENSE-GPL-3.0.txt"
FFMPEG_CMAKE_SOURCE="$SOURCE_ROOT/libraries/decoder_ffmpeg/src/main/jni/CMakeLists.txt"
AV1_CMAKE_SOURCE="$SOURCE_ROOT/libraries/decoder_av1/src/main/jni/CMakeLists.txt"
TS_DURATION_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/ts/TsDurationReader.java"
TS_BINARY_SEARCH_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/ts/TsBinarySearchSeeker.java"
TS_UTIL_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/ts/TsUtil.java"
FILE_TYPES_SOURCE="$SOURCE_ROOT/libraries/common/src/main/java/androidx/media3/common/FileTypes.java"
DEFAULT_EXTRACTOR_INPUT_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/DefaultExtractorInput.java"
ID3_PEEKER_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/Id3Peeker.java"
ADTS_EXTRACTOR_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/ts/AdtsExtractor.java"
AC3_EXTRACTOR_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/ts/Ac3Extractor.java"
AC4_EXTRACTOR_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/ts/Ac4Extractor.java"
DEFAULT_EXTRACTOR_INPUT_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/DefaultExtractorInputTest.java"
DEFAULT_EXTRACTORS_FACTORY_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/DefaultExtractorsFactoryTest.java"
ID3_PEEKER_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/Id3PeekerTest.java"
BOX_PARSER_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mp4/BoxParser.java"
AAC_GAPLESS_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mp4/Mp4AacGaplessPaddingTest.java"
FRAGMENTED_MP4_EXTRACTOR_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/mp4/FragmentedMp4Extractor.java"
FRAGMENTED_MP4_EMPTY_TRUN_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mp4/FragmentedMp4ExtractorNonParameterizedTest.java"
ADTS_EXTRACTOR_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/ts/AdtsExtractor.java"
ADTS_SYNC_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/ts/AdtsExtractorNonParameterizedTest.java"
MATROSKA_LEGACY_TEST_TARGET="$SOURCE_ROOT/libraries/extractor/src/test/java/androidx/media3/extractor/mkv/MatroskaExtractorNonParameterizedTest.java"
BUFFER_SEGMENT_SOURCE="$SOURCE_ROOT/libraries/common/src/main/java/androidx/media3/common/C.java"
MIME_TYPES_SOURCE="$SOURCE_ROOT/libraries/common/src/main/java/androidx/media3/common/MimeTypes.java"
BUFFER_SEGMENT_TEST_TARGET="$SOURCE_ROOT/libraries/common/src/test/java/androidx/media3/common/BufferSegmentSizeTest.java"
TRUEHD_CODEC_TEST_TARGET="$SOURCE_ROOT/libraries/common/src/test/java/androidx/media3/common/TrueHdCodecMimeTypeTest.java"
GRADLE_VERSIONS_SOURCE="$SOURCE_ROOT/gradle/libs.versions.toml"
GRADLE_WRAPPER_PROPERTIES="$SOURCE_ROOT/gradle/wrapper/gradle-wrapper.properties"
EXOPLAYER_INTERNAL_SOURCE="$SOURCE_ROOT/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/ExoPlayerImplInternal.java"
EXOPLAYER_IMPL_SOURCE="$SOURCE_ROOT/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/ExoPlayerImpl.java"
EXOPLAYER_LOADING_TEST_TARGET="$SOURCE_ROOT/libraries/exoplayer/src/test/java/androidx/media3/exoplayer/ExoPlayerTest.java"
IMAGE_PLAYBACK_TEST_TARGET="$SOURCE_ROOT/libraries/exoplayer/src/test/java/androidx/media3/exoplayer/e2etest/ParameterizedImagePlaybackTest.java"
BIDI_UTILS_TARGET="$SOURCE_ROOT/libraries/ui/src/main/java/androidx/media3/ui/BidiUtils.java"
BIDI_UTILS_TEST_TARGET="$SOURCE_ROOT/libraries/ui/src/test/java/androidx/media3/ui/BidiUtilsTest.java"
PROGRESSIVE_PERIOD_SOURCE="$SOURCE_ROOT/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/source/ProgressiveMediaPeriod.java"
PROGRESSIVE_PERIOD_TEST="$SOURCE_ROOT/libraries/exoplayer/src/test/java/androidx/media3/exoplayer/source/ProgressiveMediaPeriodTest.java"
PRECACHE_HELPER_TEST_TARGET="$SOURCE_ROOT/libraries/exoplayer/src/test/java/androidx/media3/exoplayer/source/preload/PreCacheHelperTest.java"
TS_EXTRACTOR_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/ts/TsExtractor.java"
TS_PAYLOAD_FACTORY_SOURCE="$SOURCE_ROOT/libraries/extractor/src/main/java/androidx/media3/extractor/ts/DefaultTsPayloadReaderFactory.java"

verify_patched_tree() {
    grep -Fq 'boolean inputInitialized = false;' "$PROGRESSIVE_PERIOD_SOURCE" \
        || fail "Progressive load retry is missing per-attempt input initialization."
    grep -Fq 'else if (inputInitialized' "$PROGRESSIVE_PERIOD_SOURCE" \
        || fail "Progressive retry must not reuse stale extractor position before init."
    grep -Fq 'seekToUs_outsideBufferAndFirstOpenFails_retriesLoadFromSeekPosition' "$PROGRESSIVE_PERIOD_TEST" \
        || fail "Progressive seek failed-open retry regression test is missing."
    grep -Fq 'continueLoading_openFailsAfterExtractorRequestedSeek_retriesLoadFromRequestedPosition' "$PROGRESSIVE_PERIOD_TEST" \
        || fail "Progressive extractor-requested reopen retry regression test is missing."
    grep -Fq 'BidiFormatter.getInstance(/* rtlContext= */ false)' "$BIDI_UTILS_TARGET" \
        || fail "Media3 BidiUtils must use an LTR formatter context independent of the system locale."
    grep -Fq 'TextDirectionHeuristics.FIRSTSTRONG_LTR' "$BIDI_UTILS_TARGET" \
        || fail "Media3 BidiUtils must preserve Unicode first-strong RTL paragraph direction."
    grep -Fq 'wrapText_rtlDefaultLocaleAndExplicitDirectionalControls_forcesLtrContextAndPreservesSpans' "$BIDI_UTILS_TEST_TARGET" \
        || fail "Media3 BidiUtils RTL-locale/span regression test is missing."
    grep -Fq 'case ID_CHAPTER_DISPLAY:' "$MATROSKA_SOURCE" \
        || fail "Matroska chapter-display element handling is missing."
    grep -Fq 'currentChapter == null' "$MATROSKA_SOURCE" \
        || fail "Matroska legacy 0x80 fallback is missing."
    grep -Fq 'skipDuplicateTracks = true;' "$MATROSKA_SOURCE" \
        || fail "Matroska replayed Tracks elements are not suppressed."
    grep -Fq 'if (skipDuplicateTracks && !isLevel1Element(id))' "$MATROSKA_SOURCE" \
        || fail "Matroska duplicate Tracks guard is missing."
    grep -Fq 'return EbmlProcessor.ELEMENT_TYPE_UNKNOWN;' "$MATROSKA_SOURCE" \
        || fail "Matroska duplicate Tracks children are not skipped as a complete element."
    grep -Fq 'read_withStray0x80InInfo_skipsElement' "$MATROSKA_LEGACY_TEST_TARGET" \
        || fail "Matroska legacy 0x80 regression test is missing."
    grep -Fq 'replaceMuxingAppWithLegacyElementId' "$MATROSKA_LEGACY_TEST_TARGET" \
        || fail "Matroska legacy 0x80 test fixture mutation is missing."
    grep -Fq 'FIXED_HEADER_MASK = 0xFFFEFDC0' "$ADTS_EXTRACTOR_SOURCE" \
        || fail "ADTS fixed-header synchronization mask is missing."
    grep -Fq 'private int findSyncOffset(ExtractorInput input, int startPosition)' "$ADTS_EXTRACTOR_SOURCE" \
        || fail "ADTS consistent-frame synchronizer is missing."
    grep -Fq 'currentFixedHeader != fixedHeader' "$ADTS_EXTRACTOR_SOURCE" \
        || fail "ADTS synchronizer does not enforce consistent headers."
    grep -Fq 'if (!startedPacket)' "$ADTS_EXTRACTOR_SOURCE" \
        || fail "ADTS synchronizer is not run before first packet after seek."
    grep -Fq 'synchronize(input);' "$ADTS_EXTRACTOR_SOURCE" \
        || fail "ADTS synchronizer is not run before reading the first packet."
    grep -Fq 'id3Peeker.peekId3Data(input, Id3Decoder.NO_FRAMES_PREDICATE' "$ADTS_EXTRACTOR_SOURCE" \
        || fail "ADTS synchronization must retain the bounded, non-allocating shared ID3 peeker."
    cmp -s "$PATCH_DIR/AdtsExtractorNonParameterizedTest.java" "$ADTS_SYNC_TEST_TARGET" \
        || fail "ADTS mid-frame/reconnect regression tests are missing or divergent."

    grep -Fq 'readTrunSampleCount(trun.data) > 0' "$FRAGMENTED_MP4_EXTRACTOR_SOURCE" \
        || fail "Fragmented MP4 parser still dispatches empty trun boxes."
    grep -Fq 'private static int readTrunSampleCount(ParsableByteArray trun)' "$FRAGMENTED_MP4_EXTRACTOR_SOURCE" \
        || fail "Fragmented MP4 trun sample-count helper is missing."
    grep -Fq 'read_withFragmentContainingEmptyTrun_outputsSamplesOfOtherFragments' "$FRAGMENTED_MP4_EMPTY_TRUN_TEST_TARGET" \
        || fail "Empty fragmented-MP4 trun regression test is missing."
    grep -Fq 'read_withEmptyTrunBeforeNonEmptyTrunInSameFragment_outputsSamplesUnchanged' "$FRAGMENTED_MP4_EMPTY_TRUN_TEST_TARGET" \
        || fail "Mixed empty/non-empty fragmented-MP4 trun regression test is missing."

    grep -Fq 'boolean isLastAacSampleShortened =' "$BOX_PARSER_SOURCE" \
        || fail "AAC shortened-last-sample gapless detection is missing."
    grep -Fq 'timestamps[timestamps.length - 1] + previousSampleDuration' "$BOX_PARSER_SOURCE" \
        || fail "AAC full decoded final-sample duration is not restored."
    grep -Fq 'paddingTimeUnits = decodedDuration - duration;' "$BOX_PARSER_SOURCE" \
        || fail "AAC sample-exact encoder padding derivation is missing."
    cmp -s "$PATCH_DIR/Mp4AacGaplessPaddingTest.java" "$AAC_GAPLESS_TEST_TARGET" \
        || fail "AAC MP4 gapless regression tests are missing or divergent."

    grep -Fq 'ensureSpaceForPeek(min(length, SCRATCH_SPACE_SIZE))' "$DEFAULT_EXTRACTOR_INPUT_SOURCE" \
        || fail "Incremental peek-buffer growth is missing."
    grep -Fq 'minorVersion < 0xFF' "$ID3_PEEKER_SOURCE" \
        || fail "ID3 minor-version validation is missing."
    grep -Fq '(scratch.peekInt() & 0x80808080) == 0' "$ID3_PEEKER_SOURCE" \
        || fail "ID3 synchsafe size-byte validation is missing."
    for id3_extractor_source in "$ADTS_EXTRACTOR_SOURCE" "$AC3_EXTRACTOR_SOURCE" "$AC4_EXTRACTOR_SOURCE"; do
        grep -Fq 'Id3Decoder.NO_FRAMES_PREDICATE' "$id3_extractor_source" \
            || fail "Audio extractor $(basename -- "$id3_extractor_source") still bypasses validated Id3Peeker logic."
    done
    grep -Fq 'advancePeekPosition_beyondEndOfInputWithLargeLength_throwsEofException' "$DEFAULT_EXTRACTOR_INPUT_TEST_TARGET" \
        || fail "Large peek request regression test is missing."
    grep -Fq 'createExtractors_corruptId3PrefixInShortInput_rejectsAllExtractors' "$DEFAULT_EXTRACTORS_FACTORY_TEST_TARGET" \
        || fail "Short corrupt-ID3 sniffing regression test is missing."
    grep -Fq 'peekId3Data_withInvalidSynchSafeSize_returnsNull' "$ID3_PEEKER_TEST_TARGET" \
        || fail "Invalid ID3 synchsafe-size regression test is missing."

    grep -Fq 'DEFAULT_BUFFER_SEGMENT_SIZE = 64 * 1024 - 16' "$BUFFER_SEGMENT_SOURCE" \
        || fail "ART page-efficient common buffer segment size is missing."
    grep -Fq "byte[] plus ART's 12-byte array header" "$BUFFER_SEGMENT_SOURCE" \
        || fail "ART buffer-segment alignment rationale is missing."
    cmp -s "$PATCH_DIR/BufferSegmentSizeTest.java" "$BUFFER_SEGMENT_TEST_TARGET" \
        || fail "ART buffer-segment alignment regression test is missing or divergent."
    grep -Fq 'codec.startsWith("mlpa")' "$MIME_TYPES_SOURCE" \
        || fail "MP4/HLS TrueHD mlpa codec-string mapping is missing."
    grep -Fq 'return MimeTypes.AUDIO_TRUEHD;' "$MIME_TYPES_SOURCE" \
        || fail "TrueHD codec-string mapping does not return the TrueHD MIME type."
    cmp -s "$PATCH_DIR/TrueHdCodecMimeTypeTest.java" "$TRUEHD_CODEC_TEST_TARGET" \
        || fail "TrueHD mlpa codec-string regression test is missing or divergent."

    grep -Fq 'private void prepareOutOfBandTextPrefetch()' "$MP4_SOURCE" \
        || fail "MP4 out-of-band text prefetch is missing."
    grep -Fq 'MAX_PREFETCHED_TEXT_SAMPLES = 4096' "$MP4_SOURCE" \
        || fail "MP4 text-prefetch sample-slot budget is missing."
    grep -Fq 'else if (!textPrefetchComplete)' "$MP4_SOURCE" \
        || fail "MP4 seek interruption handling is missing."
    grep -Fq 'minIt35TimestampUs <= minVideoTimestampUs' "$MP4_SOURCE" \
        || fail "MP4 ITUT-T35-before-video priority was not preserved."
    cmp -s "$PATCH_DIR/Mp4MuxLayoutTest.java" "$MP4_TEST_TARGET" \
        || fail "MP4 layout regression test is missing or divergent."

    grep -Fq 'elementContentSize = 0;' "$EBML_SOURCE" \
        || fail "Unknown EBML elements do not reset content size."
    grep -Fq 'elementId = 0;' "$EBML_SOURCE" \
        || fail "Unknown EBML elements do not reset element ID."
    grep -Fq 'peekFullyOrEnd' "$EBML_SOURCE" \
        || fail "DefaultEbmlReader EOF-aware resynchronization is missing."
    grep -Fq 'unknownElementSkippedAndResetsStateBeforeNextElement' "$EBML_TEST_TARGET" \
        || fail "Top-level EBML unknown-element regression test is missing."
    grep -Fq 'unknownElementInsideMasterFollowedByValidElement' "$EBML_TEST_TARGET" \
        || fail "Nested EBML unknown-element regression test is missing."

    grep -Fq 'CONTENT_COMPRESSION_ZLIB' "$MATROSKA_SOURCE" \
        || fail "Matroska zlib content compression is missing."
    grep -Fq 'zlibSampleDecompressor.decompress(input, size)' "$MATROSKA_SOURCE" \
        || fail "Matroska zlib samples are not routed through the bounded decompressor."
    grep -Fq 'MAXIMUM_DECOMPRESSED_SAMPLE_SIZE = 4 * 1024 * 1024' "$ZLIB_CLASS_TARGET" \
        || fail "Matroska zlib decompression output is not bounded."
    grep -Fq 'Zlib inflater made no progress' "$ZLIB_CLASS_TARGET" \
        || fail "Matroska zlib inflater has no no-progress guard."
    cmp -s "$PATCH_DIR/MatroskaZlibSampleDecompressorTest.java" "$ZLIB_TEST_TARGET" \
        || fail "Matroska zlib regression test is missing or divergent."

    grep -Fq 'MAXIMUM_TRUNCATED_TAIL_PADDING_BYTES = 64 * 1024' "$MATROSKA_SOURCE" \
        || fail "Matroska truncated-tail padding scan is not bounded."
    grep -Fq 'No valid varint length mask found: 0x' "$VARINT_SOURCE" \
        || fail "VarintReader does not identify invalid bytes in diagnostics."
    grep -Fq 'No valid varint length mask found: 0x00' "$MATROSKA_SOURCE" \
        || fail "Matroska tail recovery does not match the precise zero-varint error."
    cmp -s "$PATCH_DIR/MatroskaTruncatedTailTest.java" "$TAIL_TEST_TARGET" \
        || fail "Matroska truncated-tail regression test is missing or divergent."

    grep -Fq 'MAX_SEEK_HEAD_FOLLOWS = 4' "$MATROSKA_SOURCE" \
        || fail "Nested SeekHead hop limit is missing."
    grep -Fq 'shouldFollowNestedSeekHead' "$MATROSKA_SOURCE" \
        || fail "Nested SeekHead decision logic is missing."
    grep -Fq 'nextNestedSeekHeadPosition' "$MATROSKA_SOURCE" \
        || fail "Nested SeekHead cycle/backward-position guard is missing."
    cmp -s "$PATCH_DIR/MatroskaNestedSeekHeadTest.java" "$NESTED_TEST_TARGET" \
        || fail "Nested SeekHead regression test is missing or divergent."

    grep -Fq 'isStaleContainerDolbyVisionConfig' "$MATROSKA_SOURCE" \
        || fail "Stale Matroska Dolby Vision metadata guard is missing."
    grep -Fq 'containerColorTransfer != Format.NO_VALUE, containerColorTransfer' "$MATROSKA_SOURCE" \
        || fail "Matroska stale Dolby Vision guard does not use pinned container color fields."
    grep -Fq 'tracks[trackIndex].track.type == C.TRACK_TYPE_VIDEO' "$MP4_SOURCE" \
        || fail "MP4 prefetch reference-track selection must scan in-scope video tracks."
    grep -Fq 'Ignoring stale Matroska Dolby Vision config' "$MATROSKA_SOURCE" \
        || fail "Stale Matroska Dolby Vision metadata diagnostic is missing."
    cmp -s "$PATCH_DIR/MatroskaStaleDolbyVisionTest.java" "$DV_TEST_TARGET" \
        || fail "Stale Matroska Dolby Vision regression test is missing or divergent."

    grep -Fq 'maybeApplyHevcAlternativeTransfer' "$MATROSKA_SOURCE" \
        || fail "HEVC alternative-transfer SEI detection is missing."
    grep -Fq 'MAX_HEVC_ALTERNATIVE_TRANSFER_SAMPLES = 8' "$MATROSKA_SOURCE" \
        || fail "HEVC alternative-transfer sample scan is not bounded."
    grep -Fq 'NAL_UNIT_TYPE_PREFIX_SEI' "$HEVC_HELPER_TARGET" \
        || fail "HEVC prefix-SEI parser is missing."
    grep -Fq 'SEI_PAYLOAD_TYPE_ALTERNATIVE_TRANSFER = 147' "$HEVC_HELPER_TARGET" \
        || fail "HEVC alternative-transfer SEI payload type is not recognized."
    cmp -s "$PATCH_DIR/HevcAlternativeTransferSeiTest.java" "$HEVC_TEST_TARGET" \
        || fail "HEVC alternative-transfer regression test is missing or divergent."

    grep -Fq 'if (tracksContentPosition != C.INDEX_UNSET && !readTracks)' "$MATROSKA_SOURCE" \
        || fail "Pinned Media3 source is missing the upstream Tracks-after-Clusters fix (#3377)."
    grep -Fq 'if (seekPositionAfterReadingTracks != C.INDEX_UNSET)' "$MATROSKA_SOURCE" \
        || fail "Tracks-after-Clusters must prepare the seek map after reading the indexed Tracks."
    cmp -s "$PATCH_DIR/MatroskaTracksAfterClustersTest.java" "$TRACKS_AFTER_CLUSTERS_TEST_TARGET" \
        || fail "Tracks-after-Clusters regression test is missing or divergent."

    grep -Fq 'MAX_DTS_HD_HEADER_SIZE = 4096' "$DTS_UTIL_SOURCE" \
        || fail "DTS-HD header parsing is not bounded."
    grep -Fq 'MimeTypes.AUDIO_DTS_UHD_P2' "$DTS_UTIL_SOURCE" \
        || fail "DTS-UHD Profile 2 (DTS:X) detection is missing."
    grep -Fq 'private static boolean peekBytes' "$DTS_UTIL_SOURCE" \
        || fail "DTS header detection does not use bounded peek reads."
    if sed -n '/public static Format updateFormatWithDtsHdInfo/,/^  }/p' "$DTS_UTIL_SOURCE" | grep -Fq 'new ParsableByteArray(sampleSize)'; then
        fail "DTS MIME detection must not allocate a buffer for the entire sample."
    fi
    cmp -s "$PATCH_DIR/MatroskaDtsDetectionTest.java" "$DTS_TEST_TARGET" \
        || fail "DTS-HD/DTS-UHD regression test is missing or divergent."

    grep -Fq 'TS_STREAM_TYPE_HDMV_TRUEHD = 0x83' "$TS_EXTRACTOR_SOURCE" \
        || fail "HDMV TrueHD stream type is missing."
    grep -Fq 'TS_STREAM_TYPE_HDMV_PGS = 0x90' "$TS_EXTRACTOR_SOURCE" \
        || fail "HDMV PGS stream type is missing."
    grep -Fq 'new HdmvTrueHdReader' "$TS_PAYLOAD_FACTORY_SOURCE" \
        || fail "HDMV TrueHD payload reader is not registered."
    grep -Fq 'new HdmvPgsReader' "$TS_PAYLOAD_FACTORY_SOURCE" \
        || fail "HDMV PGS payload reader is not registered."
    grep -Fq 'public void endOfInputReached()' "$HDMV_PGS_SOURCE_TARGET" \
        || fail "HDMV PGS reader does not discard incomplete display sets at EOF."
    grep -Fq 'public void endOfInputReached()' "$HDMV_TRUEHD_SOURCE_TARGET" \
        || fail "HDMV TrueHD reader does not flush its partial rechunk at EOF."
    if grep -Fq 'packetFinished(boolean' "$HDMV_PGS_SOURCE_TARGET" "$HDMV_TRUEHD_SOURCE_TARGET"; then
        fail "HDMV readers use the obsolete pre-1.11.1 packetFinished signature."
    fi
    cmp -s "$PATCH_DIR/HdmvPgsReader.java" "$HDMV_PGS_SOURCE_TARGET" \
        || fail "HDMV PGS reader source is missing or divergent."
    cmp -s "$PATCH_DIR/HdmvTrueHdReader.java" "$HDMV_TRUEHD_SOURCE_TARGET" \
        || fail "HDMV TrueHD reader source is missing or divergent."
    cmp -s "$PATCH_DIR/HdmvPgsReaderTest.java" "$HDMV_PGS_TEST_TARGET" \
        || fail "HDMV PGS reader tests are missing or divergent."
    cmp -s "$PATCH_DIR/HdmvTrueHdReaderTest.java" "$HDMV_TRUEHD_TEST_TARGET" \
        || fail "HDMV TrueHD reader tests are missing or divergent."

    grep -Fq 'TS_BDAV_PACKET_SIZE = 192' "$TS_EXTRACTOR_SOURCE" \
        || fail "BDAV 192-byte packet size is missing."
    grep -Fq 'int requiredBytes =' "$TS_EXTRACTOR_SOURCE" \
        || fail "No-sniff partial-read buffering is missing."
    grep -Fq 'packetStrideDetected ? packetSize : TS_BDAV_PACKET_SIZE * SNIFF_TS_PACKET_COUNT' "$TS_EXTRACTOR_SOURCE" \
        || fail "No-sniff partial-read buffering does not collect packet-stride evidence."
    grep -Fq 'int packetSize' "$TS_DURATION_SOURCE" \
        || fail "PCR duration scanning is not packet-stride aware."
    grep -Fq 'int packetSize' "$TS_BINARY_SEARCH_SOURCE" \
        || fail "PCR binary seeking is not packet-stride aware."
    grep -Fq 'int packetSize)' "$TS_UTIL_SOURCE" \
        || fail "Packet-stride sync scanning is missing."
    grep -Fq 'EXTENSION_M2TS' "$FILE_TYPES_SOURCE" \
        || fail "M2TS URI type inference is missing."
    grep -Fq 'EXTENSION_MTS' "$FILE_TYPES_SOURCE" \
        || fail "MTS URI type inference is missing."
    cmp -s "$PATCH_DIR/BdavM2tsExtractorTest.java" "$BDAV_TEST_TARGET" \
        || fail "BDAV M2TS integration tests are missing or divergent."
    grep -Fq 'read_withoutSniff_withPartialReads_detectsPacketStrideBeforeParsing' "$BDAV_TEST_TARGET" \
        || fail "BDAV partial-read regression test is missing."

    cmp -s "$PATCH_DIR/FfmpegAudioDecoder.java" "$FFMPEG_DECODER_TARGET" \
        || fail "FFmpeg downmix decoder source is missing or divergent."
    cmp -s "$PATCH_DIR/FfmpegAudioRenderer.java" "$FFMPEG_RENDERER_TARGET" \
        || fail "FFmpeg downmix renderer source is missing or divergent."
    cmp -s "$PATCH_DIR/ffmpeg_jni.cc" "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg downmix JNI source is missing or divergent."
    cmp -s "$PATCH_DIR/downmix_math.h" "$FFMPEG_DOWNMIX_HEADER_TARGET" \
        || fail "FFmpeg center-mix math header is missing or divergent."
    cmp -s "$PATCH_DIR/ffmpeg_output_buffer.h" "$FFMPEG_OUTPUT_BUFFER_HEADER_TARGET" \
        || fail "FFmpeg output-buffer accounting header is missing or divergent."
    cmp -s "$PATCH_DIR/ffmpeg_output_format.h" "$FFMPEG_OUTPUT_FORMAT_HEADER_TARGET" \
        || fail "FFmpeg fixed-output-format policy header is missing or divergent."
    cmp -s "$PATCH_DIR/FfmpegDownmixApiContractTest.java" "$FFMPEG_API_TEST_TARGET" \
        || fail "FFmpeg downmix API contract test is missing or divergent."
    cmp -s "$PATCH_DIR/FfmpegAudioRendererPolicyTest.java" "$FFMPEG_RENDERER_POLICY_TEST_TARGET" \
        || fail "FFmpeg unknown-format renderer policy regression test is missing or divergent."
    cmp -s "$PATCH_DIR/NOTICE.md" "$FFMPEG_NOTICE_TARGET" \
        || fail "FFmpeg downmix NOTICE is missing or divergent."
    cmp -s "$PATCH_DIR/NOTICE.md" "$FFMPEG_NOTICE_ASSET_TARGET" \
        || fail "FFmpeg downmix NOTICE asset is missing or divergent."
    cmp -s "$PATCH_DIR/LICENSE-GPL-3.0.txt" "$FFMPEG_LICENSE_ASSET_TARGET" \
        || fail "GPL-3.0 license asset is missing or divergent."
    grep -Fq 'target_link_options(ffmpegJNI PRIVATE "-Wl,-z,max-page-size=16384")' "$FFMPEG_CMAKE_SOURCE" \
        || fail "FFmpeg JNI 16 KiB ELF page alignment is missing."
    grep -Fq 'target_link_options(dav1dJNI PRIVATE "-Wl,-z,max-page-size=16384")' "$AV1_CMAKE_SOURCE" \
        || fail "AV1 JNI 16 KiB ELF page alignment is missing."
    grep -Fq 'nuvio_media3::applyCenterMixDbOffset' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg JNI does not use the tested center-mix math helper."
    grep -Fq 'MAX_OUTPUT_BUFFER_SIZE = 64 * 1024 * 1024' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg native output buffer limit is missing."
    grep -Fq 'GetDirectBufferCapacity(outputData)' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg JNI direct-buffer capacity validation is missing."
    grep -Fq 'outputBufferBase = growBuffer(static_cast<int>(requiredOutputSize))' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg output growth must update the allocation base."
    grep -Fq 'outputWritePointer(outputBufferBase, outSize)' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg output growth must restore the cumulative write offset."
    grep -Fq 'av_packet_unref(packet)' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg must unreference its reusable decoder-context packet."
    grep -Fq 'AVFrame* frame = decoderContext->frame' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg must reuse its decoder-context frame."
    grep -Fq 'av_frame_unref(frame)' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg must release frame references between receives."
    grep -Fq 'checkedPcmBufferBytes' "$FFMPEG_OUTPUT_BUFFER_HEADER_TARGET" \
        || fail "FFmpeg packed PCM capacity arithmetic helper is missing."
    grep -Fq 'checkedOutputCapacity' "$FFMPEG_OUTPUT_BUFFER_HEADER_TARGET" \
        || fail "FFmpeg cumulative output capacity helper is missing."
    grep -Fq 'resolvePcmOutputFormat' "$FFMPEG_OUTPUT_FORMAT_HEADER_TARGET" \
        || fail "FFmpeg stable PCM output-format policy is missing."
    grep -Fq 'resolvePcmOutputFormat' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg JNI does not use the stable PCM output-format policy."
    grep -Fq 'av_channel_layout_uninit(&outputLayout)' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg failed output-layout resolution must release temporary layout ownership."
    grep -Fq 'shouldOutputFloat(inputFormat)' "$FFMPEG_RENDERER_TARGET" \
        || fail "FFmpeg renderer no longer preserves the upstream non-downmix float path."

    grep -Fq 'av_mallocz(paddedExtraDataSize)' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg extradata must be allocated with zeroed decoder padding."
    grep -Fq 'if (env->ExceptionCheck())' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg JNI must stop after Java extradata copy exceptions."
    grep -Fq 'char buffer[ERROR_STRING_BUFFER_LENGTH]' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg error logging must not allocate while handling allocation failures."
    grep -Fq 'if (!copyChannelLayout(&inputLayout, &cachedInputLayout))' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg input channel-layout cache allocation must be checked."
    grep -Fq 'if (cacheOutputFormat && !copyChannelLayout(&outputLayout, &cachedOutputLayout))' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg output channel-layout cache allocation must be checked."
    grep -Fq 'outputBufferBase = growBuffer(static_cast<int>(requiredOutputSize))' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg output growth must update the allocation base."
    grep -Fq 'outputWritePointer(outputBufferBase, outSize)' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg output growth must restore the cumulative write offset."
    grep -Fq 'av_channel_layout_uninit(&outputLayout)' "$FFMPEG_JNI_TARGET" \
        || fail "FFmpeg failed output-layout resolution must release temporary layout ownership."

    grep -Fq 'androidGradlePlugin = "9.1.1"' "$GRADLE_VERSIONS_SOURCE" \
        || fail "Isolated Media3 source build must use the upgraded AGP 9.1.1 pin."
    grep -Fq 'kotlinGradlePlugin = "2.5.0"' "$GRADLE_VERSIONS_SOURCE" \
        || fail "Isolated Media3 source build must use the upgraded Kotlin 2.5.0 pin."
    grep -Fq 'gradle-9.6.1-all.zip' "$GRADLE_WRAPPER_PROPERTIES" \
        || fail "Isolated Media3 source build must use the upgraded Gradle 9.6.1 wrapper."
    grep -Fq 'distributionSha256Sum=61ba77b3ff7167e60962763eb4bae79db7120c189b9544358d0ade3c1e712a83' "$GRADLE_WRAPPER_PROPERTIES" \
        || fail "Isolated Gradle 9.6.1 all-distribution checksum is missing or incorrect."

    grep -Fq 'state == Player.STATE_IDLE || state == Player.STATE_ENDED' "$EXOPLAYER_INTERNAL_SOURCE" \
        || fail "ExoPlayer terminal states must clear continued loading."
    grep -Fq 'playbackInfo.playbackState != Player.STATE_IDLE' "$EXOPLAYER_INTERNAL_SOURCE" \
        || fail "ExoPlayer updateIsLoading must ignore idle and ended states."
    grep -Fq 'playbackEndsWhileMediaPeriodIsLoading_isLoadingBecomesFalse' "$EXOPLAYER_LOADING_TEST_TARGET" \
        || fail "ExoPlayer ended/loading regression test is missing."
    grep -Fq '.setStuckPlayingNotEndingTimeoutMs(Integer.MAX_VALUE)' "$IMAGE_PLAYBACK_TEST_TARGET" \
        || fail "Parameterized image playback tests must disable only the synthetic stuck-without-ending timeout while retaining STATE_ENDED assertions."

    SEEK_METHOD_BLOCK="$(sed -n '950,1005p' "$EXOPLAYER_IMPL_SOURCE")"
    SEEK_AD_GUARD_LINE="$(printf '%s\\n' "$SEEK_METHOD_BLOCK" | grep -n -m 1 'if (isPlayingAd()) {' | cut -d: -f1)"
    SEEK_NOTIFY_LINE="$(printf '%s\\n' "$SEEK_METHOD_BLOCK" | grep -n -m 1 'analyticsCollector.notifySeekStarted();' | cut -d: -f1)"
    [ -n "$SEEK_AD_GUARD_LINE" ] && [ -n "$SEEK_NOTIFY_LINE" ] \
        || fail "ExoPlayer ad-seek guard/notification ordering cannot be checked."
    [ "$SEEK_AD_GUARD_LINE" -lt "$SEEK_NOTIFY_LINE" ] \
        || fail "Ignored ad seeks must return before analytics notifications and pending operation acknowledgements."

    grep -Fq 'runMainLooperUntil(() -> preCacheTerminated.get());' "$PRECACHE_HELPER_TEST_TARGET" \
        || fail "Repeated same-range pre-cache regression test does not wait for onPreCacheCompleted."
}

if { [ -f "$LEGACY_STATE_FILE" ] || [ -f "$OLDER_V32_STATE_FILE" ] || [ -f "$OLDER_V31_STATE_FILE" ] || [ -f "$OLDER_V29_STATE_FILE" ] || [ -f "$OLDER_V28_STATE_FILE" ] || [ -f "$OLDER_V25_STATE_FILE" ] || [ -f "$OLDER_V24_STATE_FILE" ] || [ -f "$OLDER_V23_STATE_FILE" ] || [ -f "$OLDER_V22_STATE_FILE" ] || [ -f "$OLDER_V21_STATE_FILE" ] || [ -f "$OLDER_STATE_FILE" ] || [ -f "$OLDER_V19_STATE_FILE" ] || [ -f "$OLDER_V18_STATE_FILE" ] || [ -f "$OLDER_V17_STATE_FILE" ] || [ -f "$OLDER_V16_STATE_FILE" ] || [ -f "$OLDER_V15_STATE_FILE" ] || [ -f "$OLDER_V14_STATE_FILE" ] || [ -f "$OLDER_V13_STATE_FILE" ] || [ -f "$OLDER_V12_STATE_FILE" ] || [ -f "$OLDER_V11_STATE_FILE" ] || [ -f "$OLDER_V10_STATE_FILE" ] || [ -f "$OLDER_V9_STATE_FILE" ] || [ -f "$OLDEST_V1_STATE_FILE" ]; } && [ ! -f "$STATE_FILE" ]; then
    fail "An earlier Media3 patch-set version was applied. Use a fresh pinned checkout before applying v33."
fi

if [ -f "$STATE_FILE" ]; then
    verify_patched_tree
    git -C "$SOURCE_ROOT" diff --check \
        || fail "Whitespace validation failed in the patched Media3 source tree."
    printf 'PASS: verified previously applied Nuvio Media3 1.11.1 source patch set. No Gradle task was run.\n'
    exit 0
fi

[ -z "$(git -C "$SOURCE_ROOT" status --porcelain)" ] \
    || fail "Use a clean checkout of the pinned Media3 source before applying the patch set."

MP4_PATCH="$PATCH_DIR/0001-mp4-out-of-band-text-prefetch.patch"
EBML_PATCH="$PATCH_DIR/0002-ebml-reader-unknown-element-reset.patch"
ZLIB_PATCH="$PATCH_DIR/0003-matroska-zlib-content-compression.patch"
TAIL_PATCH="$PATCH_DIR/0004-matroska-truncated-tail-recovery.patch"
NESTED_PATCH="$PATCH_DIR/0005-matroska-nested-seekhead.patch"
DV_PATCH="$PATCH_DIR/0006-matroska-stale-dolby-vision-config.patch"
HEVC_PATCH="$PATCH_DIR/0007-matroska-hevc-hlg-sei-detection.patch"
DTS_PATCH="$PATCH_DIR/0009-dts-uhd-detection-bounded-header-peek.patch"
HDMV_PATCH="$PATCH_DIR/0010-hdmv-pgs-truehd-streams.patch"
BDAV_PATCH="$PATCH_DIR/0011-bdav-m2ts-192-byte-packet-stride.patch"
FFMPEG_PATCH="$PATCH_DIR/0012-ffmpeg-16k-page-alignment.patch"
AV1_PATCH="$PATCH_DIR/0013-av1-16k-page-alignment.patch"
BUFFER_SEGMENT_PATCH="$PATCH_DIR/0014-art-large-object-buffer-segment.patch"
TRUEHD_CODEC_PATCH="$PATCH_DIR/0015-truehd-mlpa-codec-string.patch"
ID3_SNIFF_PATCH="$PATCH_DIR/0016-id3-sniff-peek-buffer-hardening.patch"
AAC_GAPLESS_PATCH="$PATCH_DIR/0017-mp4-aac-gapless-padding.patch"
EMPTY_TRUN_PATCH="$PATCH_DIR/0018-fmp4-empty-trun-guard.patch"
ADTS_MIDFRAME_PATCH="$PATCH_DIR/0019-adts-midframe-synchronization.patch"
MATROSKA_LEGACY_PATCH="$PATCH_DIR/0020-matroska-legacy-muxingapp-id.patch"
WRAPPER_CHECKSUM_PATCH="$PATCH_DIR/0021-gradle-wrapper-checksum.patch"
ENDED_LOADING_PATCH="$PATCH_DIR/0022-exoplayer-ended-loading-and-ad-seek-fixes.patch"
AD_SEEK_ACK_PATCH="$PATCH_DIR/0023-exoplayer-ad-seek-ack-fix.patch"
MP4_VIDEO_SCOPE_FIX_PATCH="$PATCH_DIR/0024-mp4-video-reference-track-scope-fix.patch"
MATROSKA_COLOR_SCOPE_FIX_PATCH="$PATCH_DIR/0025-matroska-container-color-transfer-scope-fix.patch"
DTS_EOF_PATCH="$PATCH_DIR/0026-matroska-dts-empty-stream-finalization.patch"
DUPLICATE_TRACKS_PATCH="$PATCH_DIR/0027-matroska-skip-duplicate-tracks-after-replay.patch"
PRECACHE_COMPLETION_PATCH="$PATCH_DIR/0028-precache-helper-completion-wait.patch"
IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH="$PATCH_DIR/0029-image-playback-not-ending-timeout.patch"
BIDI_UTILS_PATCH="$PATCH_DIR/0030-media3-bidi-utils-rtl-locale-span-preservation.patch"
PROGRESSIVE_RETRY_PATCH="$PATCH_DIR/0031-exoplayer-progressive-retry-position.patch"

# Preflight the complete ordered patch series in a temporary Git index. Later
# patches intentionally depend on earlier ones (for example 0019 follows the
# ID3-hardened ADTS source from 0016), so checking each against the original
# working tree would give false failures. The alternate index validates the
# sequence without mutating the checkout.
PREFLIGHT_INDEX="$(mktemp "$SOURCE_ROOT/.git/nuvio-media3-preflight-index.XXXXXX")"
rm -f "$PREFLIGHT_INDEX"
GIT_INDEX_FILE="$PREFLIGHT_INDEX" git -C "$SOURCE_ROOT" read-tree HEAD \
    || fail "Could not initialise the temporary Media3 patch preflight index."

for patch_file in "$MP4_PATCH" "$EBML_PATCH" "$ZLIB_PATCH" "$TAIL_PATCH" "$NESTED_PATCH" "$DV_PATCH" "$HEVC_PATCH" "$DTS_PATCH" "$HDMV_PATCH" "$BDAV_PATCH" "$FFMPEG_PATCH" "$AV1_PATCH" "$BUFFER_SEGMENT_PATCH" "$TRUEHD_CODEC_PATCH" "$ID3_SNIFF_PATCH" "$AAC_GAPLESS_PATCH" "$EMPTY_TRUN_PATCH" "$ADTS_MIDFRAME_PATCH" "$MATROSKA_LEGACY_PATCH" "$WRAPPER_CHECKSUM_PATCH" "$ENDED_LOADING_PATCH" "$AD_SEEK_ACK_PATCH" "$MP4_VIDEO_SCOPE_FIX_PATCH" "$MATROSKA_COLOR_SCOPE_FIX_PATCH" "$DTS_EOF_PATCH" "$DUPLICATE_TRACKS_PATCH" "$PRECACHE_COMPLETION_PATCH" "$IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH" "$BIDI_UTILS_PATCH" "$PROGRESSIVE_RETRY_PATCH"; do
    [ -s "$patch_file" ] || fail "Required Media3 source patch is missing: $(basename -- "$patch_file")"
    if [ "$patch_file" = "$IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH" ]; then
        indexed_line="$(GIT_INDEX_FILE="$PREFLIGHT_INDEX" git -C "$SOURCE_ROOT" show ":libraries/exoplayer/src/test/java/androidx/media3/exoplayer/e2etest/ParameterizedImagePlaybackTest.java" | sed -n '81p')"
        [ "$indexed_line" = '            .setStuckPlayingDetectionTimeoutMs(Integer.MAX_VALUE)' ] \
            || fail "Pinned image playback test no longer has the expected timeout setter at line 81."
        GIT_INDEX_FILE="$PREFLIGHT_INDEX" git -C "$SOURCE_ROOT" apply --cached --unidiff-zero "$patch_file" \
            || fail "Ordered image playback timeout insertion failed for pinned Media3 1.11.1."
    else
        GIT_INDEX_FILE="$PREFLIGHT_INDEX" git -C "$SOURCE_ROOT" apply --cached "$patch_file" \
            || fail "Ordered patch preflight failed for pinned Media3 1.11.1: $(basename -- "$patch_file")"
    fi
done

# Only mutate the clean source checkout after the entire ordered series passed.
for patch_file in "$MP4_PATCH" "$EBML_PATCH" "$ZLIB_PATCH" "$TAIL_PATCH" "$NESTED_PATCH" "$DV_PATCH" "$HEVC_PATCH" "$DTS_PATCH" "$HDMV_PATCH" "$BDAV_PATCH" "$FFMPEG_PATCH" "$AV1_PATCH" "$BUFFER_SEGMENT_PATCH" "$TRUEHD_CODEC_PATCH" "$ID3_SNIFF_PATCH" "$AAC_GAPLESS_PATCH" "$EMPTY_TRUN_PATCH" "$ADTS_MIDFRAME_PATCH" "$MATROSKA_LEGACY_PATCH" "$WRAPPER_CHECKSUM_PATCH" "$ENDED_LOADING_PATCH" "$AD_SEEK_ACK_PATCH" "$MP4_VIDEO_SCOPE_FIX_PATCH" "$MATROSKA_COLOR_SCOPE_FIX_PATCH" "$DTS_EOF_PATCH" "$DUPLICATE_TRACKS_PATCH" "$PRECACHE_COMPLETION_PATCH" "$IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH" "$BIDI_UTILS_PATCH" "$PROGRESSIVE_RETRY_PATCH"; do
    if [ "$patch_file" = "$IMAGE_PLAYBACK_STUCK_TIMEOUT_PATCH" ]; then
        actual_line="$(sed -n '81p' "$IMAGE_PLAYBACK_TEST_TARGET")"
        [ "$actual_line" = '            .setStuckPlayingDetectionTimeoutMs(Integer.MAX_VALUE)' ] \
            || fail "Pinned image playback test changed after preflight; refusing a line-number-only insertion."
        git -C "$SOURCE_ROOT" apply --unidiff-zero "$patch_file" \
            || fail "Image playback timeout insertion failed after successful preflight."
    else
        git -C "$SOURCE_ROOT" apply "$patch_file" \
            || fail "Patch application failed after successful preflight: $(basename -- "$patch_file")"
    fi
done

copy_or_compare "$PATCH_DIR/Mp4MuxLayoutTest.java" "$MP4_TEST_TARGET"
copy_or_compare "$PATCH_DIR/MatroskaZlibSampleDecompressor.java" "$ZLIB_CLASS_TARGET"
copy_or_compare "$PATCH_DIR/MatroskaZlibSampleDecompressorTest.java" "$ZLIB_TEST_TARGET"
copy_or_compare "$PATCH_DIR/MatroskaTruncatedTailTest.java" "$TAIL_TEST_TARGET"
copy_or_compare "$PATCH_DIR/MatroskaNestedSeekHeadTest.java" "$NESTED_TEST_TARGET"
copy_or_compare "$PATCH_DIR/MatroskaStaleDolbyVisionTest.java" "$DV_TEST_TARGET"
copy_or_compare "$PATCH_DIR/HevcAlternativeTransferSei.java" "$HEVC_HELPER_TARGET"
copy_or_compare "$PATCH_DIR/HevcAlternativeTransferSeiTest.java" "$HEVC_TEST_TARGET"
copy_or_compare "$PATCH_DIR/MatroskaTracksAfterClustersTest.java" "$TRACKS_AFTER_CLUSTERS_TEST_TARGET"
copy_or_compare "$PATCH_DIR/MatroskaDtsDetectionTest.java" "$DTS_TEST_TARGET"
copy_or_compare "$PATCH_DIR/HdmvPgsReader.java" "$HDMV_PGS_SOURCE_TARGET"
copy_or_compare "$PATCH_DIR/HdmvTrueHdReader.java" "$HDMV_TRUEHD_SOURCE_TARGET"
copy_or_compare "$PATCH_DIR/HdmvPgsReaderTest.java" "$HDMV_PGS_TEST_TARGET"
copy_or_compare "$PATCH_DIR/HdmvTrueHdReaderTest.java" "$HDMV_TRUEHD_TEST_TARGET"
copy_or_compare "$PATCH_DIR/BdavM2tsExtractorTest.java" "$BDAV_TEST_TARGET"
copy_or_compare_pinned_source "$PATCH_DIR/FfmpegAudioDecoder.java" "$FFMPEG_DECODER_TARGET"
copy_or_compare_pinned_source "$PATCH_DIR/FfmpegAudioRenderer.java" "$FFMPEG_RENDERER_TARGET"
copy_or_compare_pinned_source "$PATCH_DIR/ffmpeg_jni.cc" "$FFMPEG_JNI_TARGET"
copy_or_compare "$PATCH_DIR/downmix_math.h" "$FFMPEG_DOWNMIX_HEADER_TARGET"
copy_or_compare "$PATCH_DIR/ffmpeg_output_buffer.h" "$FFMPEG_OUTPUT_BUFFER_HEADER_TARGET"
copy_or_compare "$PATCH_DIR/ffmpeg_output_format.h" "$FFMPEG_OUTPUT_FORMAT_HEADER_TARGET"
copy_or_compare "$PATCH_DIR/FfmpegDownmixApiContractTest.java" "$FFMPEG_API_TEST_TARGET"
copy_or_compare "$PATCH_DIR/FfmpegAudioRendererPolicyTest.java" "$FFMPEG_RENDERER_POLICY_TEST_TARGET"
copy_or_compare "$PATCH_DIR/NOTICE.md" "$FFMPEG_NOTICE_TARGET"
copy_or_compare "$PATCH_DIR/NOTICE.md" "$FFMPEG_NOTICE_ASSET_TARGET"
copy_or_compare "$PATCH_DIR/LICENSE-GPL-3.0.txt" "$FFMPEG_LICENSE_ASSET_TARGET"
copy_or_compare "$PATCH_DIR/BufferSegmentSizeTest.java" "$BUFFER_SEGMENT_TEST_TARGET"
copy_or_compare "$PATCH_DIR/TrueHdCodecMimeTypeTest.java" "$TRUEHD_CODEC_TEST_TARGET"
copy_or_compare "$PATCH_DIR/Mp4AacGaplessPaddingTest.java" "$AAC_GAPLESS_TEST_TARGET"
copy_or_compare "$PATCH_DIR/AdtsExtractorNonParameterizedTest.java" "$ADTS_SYNC_TEST_TARGET"

git -C "$SOURCE_ROOT" diff --check \
    || fail "Whitespace validation failed after applying the Media3 source patches."
verify_patched_tree
printf 'Nuvio Media3 1.11.1 source patches applied.\n' > "$STATE_FILE"

printf 'PASS: 30 Media3 1.11.1 source patches, legacy Matroska 0x80 compatibility, ADTS mid-frame synchronization, empty fMP4 trun handling, AAC MP4 gapless trim, bounded ID3 sniffing, common buffer/TrueHD backports, FFmpeg downmix Java/JNI port, 16 KiB linker alignment and license assets installed on pinned source. No Gradle or native build was run.\n'
