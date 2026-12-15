#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_DIR="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
MANIFEST="$REPO_DIR/tools/media3/manifest/1.11.1.json"
VALIDATOR="$REPO_DIR/scripts/media3/validate-aar-provenance.py"
PREPARE="$REPO_DIR/tools/media3/prepare-native-dependencies.sh"
FFMPEG_BUILDER="$REPO_DIR/tools/media3/build-ffmpeg-9.1.sh"
FFMPEG_PATCH_APPLIER="$REPO_DIR/tools/media3/apply-ffmpeg-9.1-patches.sh"
FFMPEG_TRUEHD_PATCH="$REPO_DIR/tools/media3/ffmpeg-patches/9.1/0001-truehd-tail-padding.patch"
FFMPEG_CHANNEL_PATCH="$REPO_DIR/tools/media3/ffmpeg-patches/9.1/0002-delayed-frame-channel-count.patch"
FFMPEG_UPGRADE_TEST="$REPO_DIR/scripts/tests/test-media3-ffmpeg-9.1-source-upgrade.sh"
APK_VERIFIER="$REPO_DIR/tools/media3/verify-apk-16k.sh"
BUILDER="$REPO_DIR/tools/media3/build-aar-family.sh"
WORKFLOW="$REPO_DIR/.github/workflows/build-media3-custom-aars.yml"
SOURCE_TEST_WORKFLOW="$REPO_DIR/.github/workflows/test-media3-source-patches.yml"
MAVEN_MIRROR_INIT="$REPO_DIR/.github/gradle/maven-central-mirror.init.gradle"
PATCH_APPLIER="$REPO_DIR/tools/media3/apply-patches.sh"
PROVENANCE_TEST="$REPO_DIR/scripts/tests/test-media3-aar-provenance.sh"
OUTPUT_BUFFER_HEADER="$REPO_DIR/tools/media3/patches/1.11.1/ffmpeg_output_buffer.h"
OUTPUT_FORMAT_HEADER="$REPO_DIR/tools/media3/patches/1.11.1/ffmpeg_output_format.h"
OUTPUT_BUFFER_TEST="$REPO_DIR/tools/media3/tests/ffmpeg_output_buffer_test.cc"
OUTPUT_BUFFER_RUNNER="$REPO_DIR/tools/media3/tests/test-downmix-math.sh"
PATCH_DIR="$REPO_DIR/tools/media3/patches/1.11.1"
MP4_SCOPE_FIX_PATCH="$PATCH_DIR/0024-mp4-video-reference-track-scope-fix.patch"
MATROSKA_COLOR_FIX_PATCH="$PATCH_DIR/0025-matroska-container-color-transfer-scope-fix.patch"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

for file in "$MANIFEST" "$VALIDATOR" "$PREPARE" "$FFMPEG_BUILDER" "$BUILDER" "$WORKFLOW" "$SOURCE_TEST_WORKFLOW" "$MAVEN_MIRROR_INIT" "$PATCH_APPLIER" "$PROVENANCE_TEST" "$APK_VERIFIER" "$OUTPUT_BUFFER_HEADER" "$OUTPUT_FORMAT_HEADER" "$OUTPUT_BUFFER_TEST" "$OUTPUT_BUFFER_RUNNER" "$MP4_SCOPE_FIX_PATCH" "$MATROSKA_COLOR_FIX_PATCH" "$FFMPEG_PATCH_APPLIER" "$FFMPEG_TRUEHD_PATCH" "$FFMPEG_CHANNEL_PATCH" "$FFMPEG_UPGRADE_TEST"; do
    [ -s "$file" ] || fail "Required Media3 build-pipeline file is missing or empty: $file"
done

command -v python3 >/dev/null 2>&1 || fail "python3 is required."
python3 "$VALIDATOR" "$MANIFEST" >/dev/null
sh -n "$PREPARE" || fail "Native dependency preparation script has invalid POSIX shell syntax."
sh -n "$FFMPEG_BUILDER" || fail "FFmpeg native build script has invalid POSIX shell syntax."
sh -n "$FFMPEG_PATCH_APPLIER" || fail "FFmpeg 9.1 patch applier has invalid POSIX shell syntax."
sh -n "$FFMPEG_UPGRADE_TEST" || fail "FFmpeg 9.1 source-upgrade test has invalid POSIX shell syntax."
python3 - "$FFMPEG_PATCH_APPLIER" <<'PY'
import pathlib
import sys

source = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
checks = {
    "single patch verification function": source.count("verify_patched_tree() {") == 1,
    "single patch application block": source.count('git -C "$FFMPEG_DIR" apply "$TRUEHD_PATCH"') == 1,
    "single success report": source.count("PASS: FFmpeg 9.1 decoder patches are applied and provenance-checked.") == 1,
    "FFmpeg 9.1 libavcodec ABI major guard": "LIBAVCODEC_VERSION_MAJOR[[:space:]]+63$" in source,
    "FFmpeg 9.1 libavutil ABI major guard": "LIBAVUTIL_VERSION_MAJOR[[:space:]]+61$" in source,
    "FFmpeg 9.1 libswresample ABI major guard": "LIBSWRESAMPLE_VERSION_MAJOR[[:space:]]+7$" in source,
}
for label, passed in checks.items():
    if not passed:
        raise SystemExit(f"FAIL: FFmpeg patch applier contract missing or duplicated: {label}")
PY
sh -n "$FFMPEG_UPGRADE_TEST" || fail "FFmpeg 9.1 source-upgrade test has invalid POSIX shell syntax."
sh -n "$BUILDER" || fail "AAR family build script has invalid POSIX shell syntax."
sh -n "$APK_VERIFIER" || fail "Final APK 16 KiB verification script has invalid POSIX shell syntax."

python3 - "$MANIFEST" "$PREPARE" "$FFMPEG_BUILDER" "$BUILDER" "$WORKFLOW" "$SOURCE_TEST_WORKFLOW" "$MAVEN_MIRROR_INIT" "$PATCH_APPLIER" "$PROVENANCE_TEST" "$APK_VERIFIER" "$OUTPUT_BUFFER_HEADER" "$OUTPUT_FORMAT_HEADER" "$OUTPUT_BUFFER_TEST" "$OUTPUT_BUFFER_RUNNER" <<'PY'
import json
import pathlib
import re
import sys

manifest_path, prepare_path, ffmpeg_builder_path, builder_path, workflow_path, source_test_workflow_path, maven_mirror_init_path, patch_applier_path, provenance_test_path, apk_verifier_path, output_buffer_header_path, output_format_header_path, output_buffer_test_path, output_buffer_runner_path = map(pathlib.Path, sys.argv[1:])
manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
prepare = prepare_path.read_text(encoding="utf-8")
ffmpeg_builder = ffmpeg_builder_path.read_text(encoding="utf-8")
builder = builder_path.read_text(encoding="utf-8")
workflow = workflow_path.read_text(encoding="utf-8")
source_test_workflow = source_test_workflow_path.read_text(encoding="utf-8")
maven_mirror_init = maven_mirror_init_path.read_text(encoding="utf-8")
patch_applier = patch_applier_path.read_text(encoding="utf-8")
provenance_test = provenance_test_path.read_text(encoding="utf-8")
apk_verifier = apk_verifier_path.read_text(encoding="utf-8")
output_buffer_header = output_buffer_header_path.read_text(encoding="utf-8")
output_format_header = output_format_header_path.read_text(encoding="utf-8")
output_buffer_test = output_buffer_test_path.read_text(encoding="utf-8")
output_buffer_runner = output_buffer_runner_path.read_text(encoding="utf-8")

# Static and negative-fixture contracts must run before either workflow can start
# a native build or patch/host-test stage.
for test_name in (
    "test-media3-aar-provenance.sh",
    "test-media3-build-pipeline-contract.sh",
):
    for label, script in (
        ("AAR orchestrator", builder),
        ("AAR workflow preflight", workflow),
        ("source-test workflow preflight", source_test_workflow),
    ):
        if test_name not in script:
            raise SystemExit(f"FAIL: {label} does not run {test_name} before continuing.")

source_commit = manifest["source"]["commit"]
if source_commit not in builder:
    raise SystemExit("FAIL: AAR builder does not pin the reviewed Media3 source commit.")

# The build wrapper and plugin pins must stay aligned with the manifest and
# the wrapper checksum patch; otherwise a clean build fails before
# any Media3 source is compiled.
toolchain = manifest["toolchain"]
gradle_distribution = f"gradle-{toolchain['gradle']}-all.zip"
escaped_gradle_version = toolchain["gradle"].replace(".", r"\.")
gradle_wrapper_pattern = f"gradle-{escaped_gradle_version}-all\\.zip"
if gradle_wrapper_pattern not in builder:
    raise SystemExit(f"FAIL: AAR builder Gradle wrapper pin differs from manifest: {gradle_distribution}")
for key in ("android_gradle_plugin", "kotlin"):
    version = toolchain[key]
    if f'"{version}"' not in builder:
        raise SystemExit(f"FAIL: AAR builder {key} pin differs from manifest: {toolchain[key]}")
if "EXPECTED_WRAPPER_JAR_GIT_BLOB_SHA1" not in builder or 'git -C "$SOURCE_ROOT" hash-object' not in builder:
    raise SystemExit("FAIL: pinned Media3 wrapper JAR provenance is not checked.")
toolchain_patch = manifest["source_wrapper_integrity"]
if toolchain_patch["gradle_wrapper_jar_git_blob_sha1"] not in builder:
    raise SystemExit("FAIL: wrapper JAR source blob pin differs from the manifest.")
if toolchain_patch["gradle_distribution_sha256"] not in patch_applier:
    raise SystemExit("FAIL: Gradle distribution checksum differs from the manifest.")
if "distributionSha256Sum=61ba77b3ff7167e60962763eb4bae79db7120c189b9544358d0ade3c1e712a83" not in patch_applier:
    raise SystemExit("FAIL: isolated Gradle 9.6.1 all-distribution checksum is not enforced.")
patch_apply_pos = builder.index('sh "$REPO_ROOT/tools/media3/apply-patches.sh" "$SOURCE_ROOT"')
wrapper_check_pos = builder.index("distributionUrl=.*gradle-9")
agp_check_pos = builder.index('androidGradlePlugin = "9.1.1"')
if wrapper_check_pos < patch_apply_pos or agp_check_pos < patch_apply_pos:
    raise SystemExit("FAIL: the isolated Gradle/AGP/Kotlin pins must be validated after patch 0021 is applied.")
if "zipalign -c -P 16 -v 4" not in apk_verifier:
    raise SystemExit("FAIL: final APK verifier does not check 16 KiB ZIP alignment.")
if "llvm-readelf" not in apk_verifier or "PT_LOAD" not in apk_verifier:
    raise SystemExit("FAIL: final APK verifier does not inspect every packaged native ELF.")
for marker in ("checkedPcmBufferBytes", "checkedOutputCapacity", "outputWritePointer"):
    if marker not in output_buffer_header or marker not in output_buffer_test:
        raise SystemExit(f"FAIL: FFmpeg output-buffer regression coverage is missing: {marker}")
if "ffmpeg_output_buffer_test.cc" not in output_buffer_runner:
    raise SystemExit("FAIL: host regression runner does not compile the FFmpeg output-buffer test.")
for marker in ("PcmOutputFormat", "resolvePcmOutputFormat", "hasFixedOutputFormat"):
    if marker not in output_format_header:
        raise SystemExit(f"FAIL: fixed PCM output-format helper is missing: {marker}")
for marker in ("resolvePcmOutputFormat", "changed input format", "midstream layout change"):
    if marker not in output_buffer_test:
        raise SystemExit(f"FAIL: fixed PCM output-format regression case is missing: {marker}")
if "ffmpeg_output_format.h" not in manifest["ffmpeg"]["source_files"]:
    raise SystemExit("FAIL: manifest omits the fixed PCM output-format helper.")

if "trap cleanup EXIT" not in provenance_test or "trap 'exit 1' HUP INT TERM" not in provenance_test:
    raise SystemExit("FAIL: provenance test cleanup must run on EXIT and terminate on HUP/INT/TERM.")
if "trap 'rm -rf \"$TEMP_DIR\"' EXIT HUP INT TERM" in provenance_test:
    raise SystemExit("FAIL: provenance test must not continue after a handled termination signal.")

backports = manifest.get("source_backports", {})
if backports.get("target_media3_version") != "1.11.1" or backports.get("prerelease_artifacts_used") is not False:
    raise SystemExit("FAIL: source backports must remain source-only on Media3 1.11.1 stable.")
if len(backports.get("items", [])) != 9:
    raise SystemExit("FAIL: expected nine included source-only Media3 1.11.1 backports.")

# Every patch in the fail-closed manifest must be preflighted and applied.
if len(manifest["source_patch_files"]) != 26:
    raise SystemExit("FAIL: expected twenty-six reviewed source/build patch files.")
for patch_file in manifest["source_patch_files"]:
    if patch_file not in patch_applier:
        raise SystemExit(f"FAIL: patch applier omits manifest patch {patch_file}.")

expected_patch_refs = (
    '"$MP4_PATCH"', '"$EBML_PATCH"', '"$ZLIB_PATCH"', '"$TAIL_PATCH"',
    '"$NESTED_PATCH"', '"$DV_PATCH"', '"$HEVC_PATCH"', '"$DTS_PATCH"', '"$DTS_EOF_PATCH"', '"$DUPLICATE_TRACKS_PATCH"', '"$HDMV_PATCH"', '"$BDAV_PATCH"', '"$FFMPEG_PATCH"',
    '"$AV1_PATCH"', '"$BUFFER_SEGMENT_PATCH"', '"$TRUEHD_CODEC_PATCH"',
    '"$ID3_SNIFF_PATCH"', '"$AAC_GAPLESS_PATCH"', '"$EMPTY_TRUN_PATCH"',
    '"$ADTS_MIDFRAME_PATCH"', '"$MATROSKA_LEGACY_PATCH"',
    '"$WRAPPER_CHECKSUM_PATCH"', '"$ENDED_LOADING_PATCH"', '"$AD_SEEK_ACK_PATCH"',
    '"$MP4_VIDEO_SCOPE_FIX_PATCH"', '"$MATROSKA_COLOR_SCOPE_FIX_PATCH"',
)
patch_loop_start = patch_applier.find("for patch_file in ")
patch_loop_end = patch_applier.find("; do", patch_loop_start)
if patch_loop_start < 0 or patch_loop_end < 0:
    raise SystemExit("FAIL: patch applier has no complete fail-closed patch loop.")
patch_loop = patch_applier[patch_loop_start:patch_loop_end]
for patch_ref in expected_patch_refs:
    if patch_ref not in patch_loop:
        raise SystemExit(f"FAIL: manifest patch is declared but not applied: {patch_ref}")

# Validate all patches against a temporary index in order before touching the
# source checkout. This protects the clean pinned checkout from a late patch
# failure and preserves dependencies between patches in the series.
preflight_index_init = patch_applier.find('GIT_INDEX_FILE="$PREFLIGHT_INDEX" git -C "$SOURCE_ROOT" read-tree HEAD')
preflight_apply = patch_applier.find('GIT_INDEX_FILE="$PREFLIGHT_INDEX" git -C "$SOURCE_ROOT" apply --cached "$patch_file"')
working_tree_apply = patch_applier.find('git -C "$SOURCE_ROOT" apply "$patch_file"')
if min(preflight_index_init, preflight_apply, working_tree_apply) < 0:
    raise SystemExit("FAIL: ordered alternate-index patch preflight is missing.")
if not (preflight_index_init < preflight_apply < working_tree_apply):
    raise SystemExit("FAIL: all ordered patches must preflight before source checkout mutation.")
second_patch_loop_start = patch_applier.find("for patch_file in ", patch_loop_end + 1)
second_patch_loop_end = patch_applier.find("; do", second_patch_loop_start)
if second_patch_loop_start < 0 or second_patch_loop_end < 0:
    raise SystemExit("FAIL: patch applier must have a separate application loop after preflight.")
apply_loop = patch_applier[second_patch_loop_start:second_patch_loop_end]
for patch_ref in expected_patch_refs:
    if patch_ref not in apply_loop:
        raise SystemExit(f"FAIL: preflighted manifest patch is missing from apply loop: {patch_ref}")
if 'HLS_FRAME_RATE_PATCH' in patch_applier:
    raise SystemExit("FAIL: HLS source patch must remain deferred until a custom HLS AAR is integrated.")
for legacy_marker in (
    'OLDER_V19_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v19-applied"',
    'OLDER_V18_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v18-applied"',
    'OLDER_V17_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v17-applied"',
):
    if legacy_marker not in patch_applier:
        raise SystemExit(f"FAIL: patch applier does not reject the prior marker: {legacy_marker}")
if 'rm -f "$PREFLIGHT_INDEX"' not in patch_applier:
    raise SystemExit("FAIL: temporary index must be removed before read-tree initialisation.")
if 'trap cleanup EXIT' not in patch_applier or "trap 'exit 1' HUP INT TERM" not in patch_applier:
    raise SystemExit("FAIL: patch preflight index cleanup must run on exit and signals.")

for marker in (
    'STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v24-applied"',
    'STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v29-applied"',
    'OLDER_V28_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v28-applied"',
    'LEGACY_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v26-applied"',
    'OLDER_V25_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v25-applied"',
    'OLDER_V24_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v24-applied"',
    'OLDER_V23_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v23-applied"',
    'OLDER_V22_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v22-applied"',
    'OLDER_V21_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v21-applied"',
    'OLDER_V19_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v19-applied"',
    'OLDER_V18_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v18-applied"',
    'OLDER_V17_STATE_FILE="$SOURCE_ROOT/.git/nuvio-media3-1.11.1-patches-v17-applied"',
    'BUFFER_SEGMENT_PATCH="$PATCH_DIR/0014-art-large-object-buffer-segment.patch"',
    'TRUEHD_CODEC_PATCH="$PATCH_DIR/0015-truehd-mlpa-codec-string.patch"',
    'ID3_SNIFF_PATCH="$PATCH_DIR/0016-id3-sniff-peek-buffer-hardening.patch"',
    'AAC_GAPLESS_PATCH="$PATCH_DIR/0017-mp4-aac-gapless-padding.patch"',
    'EMPTY_TRUN_PATCH="$PATCH_DIR/0018-fmp4-empty-trun-guard.patch"',
    'ADTS_MIDFRAME_PATCH="$PATCH_DIR/0019-adts-midframe-synchronization.patch"',
    'MATROSKA_LEGACY_PATCH="$PATCH_DIR/0020-matroska-legacy-muxingapp-id.patch"',
    'WRAPPER_CHECKSUM_PATCH="$PATCH_DIR/0021-gradle-wrapper-checksum.patch"',
    'ENDED_LOADING_PATCH="$PATCH_DIR/0022-exoplayer-ended-loading-and-ad-seek-fixes.patch"',
    'AD_SEEK_ACK_PATCH="$PATCH_DIR/0023-exoplayer-ad-seek-ack-fix.patch"',
    'MP4_VIDEO_SCOPE_FIX_PATCH="$PATCH_DIR/0024-mp4-video-reference-track-scope-fix.patch"',
    'MATROSKA_COLOR_SCOPE_FIX_PATCH="$PATCH_DIR/0025-matroska-container-color-transfer-scope-fix.patch"',
    'DUPLICATE_TRACKS_PATCH="$PATCH_DIR/0027-matroska-skip-duplicate-tracks-after-replay.patch"',
    'currentChapter == null',
    'MAXIMUM_DECOMPRESSED_SAMPLE_SIZE = 4 * 1024 * 1024',
    'containerColorTransfer != Format.NO_VALUE, containerColorTransfer',
    'skipDuplicateTracks = true;',
    'if (skipDuplicateTracks && !isLevel1Element(id))',
    'return EbmlProcessor.ELEMENT_TYPE_UNKNOWN;',
    'tracks[trackIndex].track.type == C.TRACK_TYPE_VIDEO',
    'read_withStray0x80InInfo_skipsElement',
    'replaceMuxingAppWithLegacyElementId',
    'FIXED_HEADER_MASK = 0xFFFEFDC0',
    'private int findSyncOffset(ExtractorInput input, int startPosition)',
    'currentFixedHeader != fixedHeader',
    'synchronize(input);',
    'id3Peeker.peekId3Data(input, Id3Decoder.NO_FRAMES_PREDICATE',
    'copy_or_compare "$PATCH_DIR/AdtsExtractorNonParameterizedTest.java" "$ADTS_SYNC_TEST_TARGET"',
    'copy_or_compare_pinned_source()',
    'expected_blob="$(git -C "$SOURCE_ROOT" rev-parse "$EXPECTED_COMMIT:$relative_path" 2>/dev/null)"',
    'actual_blob="$(git -C "$SOURCE_ROOT" hash-object --no-filters "$target_file")"',
    'copy_or_compare_pinned_source "$PATCH_DIR/FfmpegAudioDecoder.java" "$FFMPEG_DECODER_TARGET"',
    'copy_or_compare_pinned_source "$PATCH_DIR/FfmpegAudioRenderer.java" "$FFMPEG_RENDERER_TARGET"',
    'copy_or_compare_pinned_source "$PATCH_DIR/ffmpeg_jni.cc" "$FFMPEG_JNI_TARGET"',
    'FFMPEG_OUTPUT_FORMAT_HEADER_TARGET="$SOURCE_ROOT/libraries/decoder_ffmpeg/src/main/jni/ffmpeg_output_format.h"',
    'copy_or_compare "$PATCH_DIR/ffmpeg_output_format.h" "$FFMPEG_OUTPUT_FORMAT_HEADER_TARGET"',
    'readTrunSampleCount(trun.data) > 0',
    'private static int readTrunSampleCount(ParsableByteArray trun)',
    'read_withFragmentContainingEmptyTrun_outputsSamplesOfOtherFragments',
    'read_withEmptyTrunBeforeNonEmptyTrunInSameFragment_outputsSamplesUnchanged',
    'boolean isLastAacSampleShortened =',
    'timestamps[timestamps.length - 1] + previousSampleDuration',
    'paddingTimeUnits = decodedDuration - duration;',
    'copy_or_compare "$PATCH_DIR/Mp4AacGaplessPaddingTest.java" "$AAC_GAPLESS_TEST_TARGET"',
    'ensureSpaceForPeek(min(length, SCRATCH_SPACE_SIZE))',
    'minorVersion < 0xFF',
    '(scratch.peekInt() & 0x80808080) == 0',
    'peekId3Data_withInvalidSynchSafeSize_returnsNull',
    'createExtractors_corruptId3PrefixInShortInput_rejectsAllExtractors',
    'copy_or_compare "$PATCH_DIR/BufferSegmentSizeTest.java" "$BUFFER_SEGMENT_TEST_TARGET"',
    'copy_or_compare "$PATCH_DIR/TrueHdCodecMimeTypeTest.java" "$TRUEHD_CODEC_TEST_TARGET"',
    'av_mallocz(paddedExtraDataSize)',
    'if (env->ExceptionCheck())',
    'char buffer[ERROR_STRING_BUFFER_LENGTH]',
    'if (!copyChannelLayout(&inputLayout, &cachedInputLayout))',
    'if (cacheOutputFormat && !copyChannelLayout(&outputLayout, &cachedOutputLayout))',
    'playbackInfo.playbackState != Player.STATE_IDLE',
    'playbackEndsWhileMediaPeriodIsLoading_isLoadingBecomesFalse',
):
    if marker not in patch_applier:
        raise SystemExit(f"FAIL: Media3 patch applier is missing common-layer backport safeguard: {marker}")


required_tasks = {artifact["build_task"] for artifact in manifest["artifacts"]}
for task in required_tasks:
    if task not in builder:
        raise SystemExit(f"FAIL: AAR builder omits required Gradle task {task}.")
if ":lib-decoder-ffmpeg:compileDebugAndroidTestJavaWithJavac" not in builder:
    raise SystemExit("FAIL: FFmpeg Android API contract test source must compile before AAR publication.")

# FFmpeg license assets must not silently overwrite divergent files in the pinned source tree.
license_guard = [
    'LICENSE_ASSET="$MODULE_PATH/assets/LICENSE-LGPL-2.1.txt"',
    'if [ -L "$LICENSE_ASSET" ]; then',
    'Refusing to overwrite a symlink at the FFmpeg LGPL license asset path',
    'elif [ -e "$LICENSE_ASSET" ]; then',
    '[ -f "$LICENSE_ASSET" ] || fail',
    'cmp -s "$FFMPEG_DIR/COPYING.LGPLv2.1" "$LICENSE_ASSET"',
    'Existing FFmpeg LGPL license asset differs from its pinned source',
    'cp "$FFMPEG_DIR/COPYING.LGPLv2.1" "$LICENSE_ASSET"',
]
positions = [ffmpeg_builder.find(token) for token in license_guard]
if any(position < 0 for position in positions) or positions != sorted(positions):
    raise SystemExit("FAIL: FFmpeg LGPL asset must be copied only when absent or byte-identical to the pinned source.")

for name, dependency in manifest["native_dependencies"].items():
    source_text = ffmpeg_builder if name == "ffmpeg" else prepare
    assignment = "FFMPEG_COMMIT" if name == "ffmpeg" else {
        "dav1d": "DAV1D_COMMIT",
        "cpu_features": "CPU_FEATURES_COMMIT",
        "mpegh": "MPEGH_COMMIT",
    }.get(name)
    if assignment is None:
        raise SystemExit(f"FAIL: no builder pin mapping exists for native dependency {name}.")
    match = re.search(rf'^{assignment}="([^"]+)"$', source_text, re.MULTILINE)
    pinned_commit = match.group(1) if match else None
    if pinned_commit != dependency["commit"]:
        raise SystemExit(
            f"FAIL: native dependency {name} builder pin {pinned_commit!r} "
            f"does not match manifest {dependency['commit']!r}."
        )

for required in ("build_dav1d.sh", "build-ffmpeg-9.1.sh", "libmpegh", "checkout --detach"):
    if required not in prepare and required not in builder and required not in ffmpeg_builder:
        raise SystemExit(f"FAIL: native build pipeline is missing required step: {required}")


if "OUTPUT_IN_PROGRESS" not in ffmpeg_builder or 'rm -f "$OUTPUT_IN_PROGRESS"' not in ffmpeg_builder:
    raise SystemExit("FAIL: FFmpeg native builder must distinguish an interrupted build from a completed four-ABI build.")
for marker in ("libavcodec_version_major=63", "libavutil_version_major=61", "libswresample_version_major=7"):
    if marker not in ffmpeg_builder:
        raise SystemExit(f"FAIL: FFmpeg native build provenance omits ABI version: {marker}")

if "source-patch-provenance.txt" not in builder:
    raise SystemExit("FAIL: AAR builder does not archive source-patch provenance.")
if "ffmpeg_source_patch_sha256." not in builder:
    raise SystemExit("FAIL: AAR provenance does not fingerprint the FFmpeg 9.1 patch applier and native source backports.")
if "libraries/decoder_ffmpeg/src/main/jni/ffmpeg_output_format.h" not in builder:
    raise SystemExit("FAIL: AAR provenance omits the fixed PCM output-format helper overlay.")
for marker in ("ffmpeg_build_wrapper_sha256", "media3_upstream_ffmpeg_build_script_sha256", "ffmpeg_configure_script_sha256", "ndk_clang_version"):
    if marker not in ffmpeg_builder:
        raise SystemExit(f"FAIL: FFmpeg build provenance is missing: {marker}")

if "composeApp/libs" in builder:
    raise SystemExit("FAIL: AAR builder must not replace the app's committed AARs.")
if "INVENTORY_SCRIPT" not in builder or "BASELINE_INVENTORY" not in builder:
    raise SystemExit("FAIL: AAR builder must compare generated ABIs with the committed AAR baseline.")
# FFmpeg's requested decoder list is not proof that the linked static archives
# actually contain the decoder implementations for every ABI.
for marker in (
    'LLVM_NM="$NDK_PATH/toolchains/llvm/prebuilt/$HOST_PLATFORM/bin/llvm-nm"',
    '"$LLVM_NM" --defined-only "$AV_CODEC_ARCHIVE"',
    'ff_${decoder}_decoder',
    'FFmpeg decoder symbol is missing for',
):
    if marker not in ffmpeg_builder:
        raise SystemExit(f"FAIL: FFmpeg per-ABI decoder symbol audit is missing: {marker}")

if "llvm-readelf" not in builder or '"$LLVM_READELF" -h -lW "$native_file"' not in builder:
    raise SystemExit("FAIL: AAR builder must inspect the ELF machine type of every packaged native library.")
for marker in (
    '"$LLVM_READELF" -h -lW "$native_file"',
    '"armeabi-v7a": {"ARM"}',
    '"arm64-v8a": {"AArch64", "AArch64 (ILP32)"}',
    '"x86": {"Intel 80386"}',
    '"x86_64": {"Advanced Micro Devices X86-64"}',
    'has no native library for ABI',
):
    if marker not in builder:
        raise SystemExit(f"FAIL: AAR native ABI verification is missing: {marker}")
if "prepare-native-dependencies.sh" not in builder or "build-ffmpeg-9.1.sh" not in builder:
    raise SystemExit("FAIL: AAR builder must invoke the pinned AV1/MPEG-H and FFmpeg native preparation steps.")
if 'mv "$STAGING_ROOT" "$OUTPUT_ROOT"' not in builder:
    raise SystemExit("FAIL: AAR builder must publish its output directory atomically after verification.")
for report in ("media3-native-dependencies.txt", "media3-ffmpeg-native-build.txt", "native-build/"):
    if report not in builder:
        raise SystemExit(f"FAIL: final AAR artifact bundle omits native build provenance: {report}")
if 'validate-aar-provenance.py" "$STAGING_ROOT/build-result.json"' not in builder:
    raise SystemExit("FAIL: generated build-result manifest must be revalidated before publication.")

if "workflow_dispatch:" not in workflow:
    raise SystemExit("FAIL: custom AAR workflow must be manually dispatchable.")
if "android-actions/setup-android@v4" not in workflow:
    raise SystemExit("FAIL: workflow must use the current Android SDK setup action.")
if "SDK_ROOT=" not in workflow or "ANDROID_SDK_ROOT" not in workflow or "ANDROID_HOME" not in workflow:
    raise SystemExit("FAIL: workflow must resolve the Android SDK root from the runner or setup action.")
if "cmake;" not in workflow or "/cmake/" not in workflow or "/bin" not in workflow:
    raise SystemExit("FAIL: installed Android CMake package must be added to PATH.")
if "meson==1.6.1" not in workflow or "ninja==1.11.1" not in workflow:
    raise SystemExit("FAIL: workflow must install the pinned Meson and Ninja versions.")
if "python -m pip install" not in workflow or "--user" not in workflow:
    raise SystemExit("FAIL: workflow must install Meson and Ninja into the user Python environment.")
if re.search(r"^\s*(pull_request|schedule):", workflow, re.MULTILINE):
    raise SystemExit("FAIL: custom AAR workflow must not run for pull requests or schedules.")
if not re.search(r"^\s*push:\s*\n\s*branches:\s*\n\s*- main-build-testing\s*$", workflow, re.MULTILINE):
    raise SystemExit("FAIL: custom AAR workflow push trigger must be restricted to main-build-testing.")
for required_path in (
    "tools/media3/apply-patches.sh",
    "tools/media3/build-aar-family.sh",
    "tools/media3/build-ffmpeg-9.1.sh",
    "tools/media3/apply-ffmpeg-9.1-patches.sh",
    "tools/media3/prepare-native-dependencies.sh",
    "tools/media3/verify-apk-16k.sh",
    "tools/media3/manifest/**",
    "tools/media3/patches/**",
    "!tools/media3/patches/**/*.md",
):
    if required_path not in workflow:
        raise SystemExit(f"FAIL: custom AAR workflow push trigger is missing its path filter: {required_path}")
for excluded_path in ("scripts/media3/**", "scripts/tests/test-media3-*", "tools/media3/tests/**"):
    if excluded_path in workflow:
        raise SystemExit(f"FAIL: validation-only input must not trigger the expensive native AAR rebuild: {excluded_path}")
trigger_paths = workflow.split("paths:", 1)[1].split("permissions:", 1)[0]
if "tools/media3/generated-aars/" in trigger_paths:
    raise SystemExit("FAIL: generated AAR staging commits must not retrigger the custom source build.")
if "tools/media3/generated-aars/" not in workflow or "composeApp/libs/" in workflow:
    raise SystemExit("FAIL: verified AARs must be staged outside the app until the dependency/API integration is ready.")
if 'case "$NINJA_VERSION" in' not in builder or 'PIP_NINJA_VERSION=' not in builder:
    raise SystemExit("FAIL: AAR builder must validate the pinned Ninja package version while allowing Kitware binary suffixes.")
if "actions/upload-artifact" not in workflow:
    raise SystemExit("FAIL: manual workflow must publish the staged AAR family as an artifact.")

if "workflow_dispatch:" not in source_test_workflow or "pull_request:" not in source_test_workflow:
    raise SystemExit("FAIL: source-patch qualification must support both PR validation and manual dispatch.")

# Robolectric SDK 36 requires Java 21; keep the source-test workflow toolchain aligned.
if "java-version: '21'" not in source_test_workflow or "Set up Java 21" not in source_test_workflow:
    raise SystemExit("FAIL: Media3 SDK 36 host tests must run on Java 21.")
if "java-version: '17'" in source_test_workflow:
    raise SystemExit("FAIL: Media3 SDK 36 host tests cannot run on Java 17.")
if not re.search(r"^\s*branches:\s*\[main-build-testing\]", source_test_workflow, re.MULTILINE):
    raise SystemExit("FAIL: source-patch PR qualification must target main-build-testing.")
if re.search(r"^\s*(push|schedule):", source_test_workflow, re.MULTILINE):
    raise SystemExit("FAIL: source-patch qualification must not run as a push/scheduled AAR publisher.")
if not re.search(r"^permissions:\s*\n\s*contents:\s*read\s*$", source_test_workflow, re.MULTILINE):
    raise SystemExit("FAIL: source-patch PR qualification must remain read-only.")

# Maven Central can rate-limit shared GitHub-hosted runner egress. Route
# central artifacts through the Google-hosted Central mirror first, preserve
# Maven Central as a last-resort freshness fallback, and keep Plugin Portal
# marker resolution intact. Never paper over repository failures with retries.
for marker in (
    "https://maven-central.storage-download.googleapis.com/maven2/",
    "https://repo.maven.apache.org/maven2/",
    "beforeSettings {",
    "settingsEvaluated {",
    "pluginManagement.repositories",
    "dependencyResolutionManagement.repositories",
    "gradlePluginPortal()",
    "project.tasks.withType(org.gradle.api.tasks.testing.Test).configureEach",
    "robolectric.dependency.repo.url",
    "robolectric.dependency.repo.id",
    "mavenCentralGoogleMirror",
):
    if marker not in maven_mirror_init:
        raise SystemExit(f"FAIL: Maven Central mirror init script is missing required behavior: {marker}")
if "clear()" in maven_mirror_init or "sleep(" in maven_mirror_init or "retry" in maven_mirror_init.lower():
    raise SystemExit("FAIL: Maven Central mirror must preserve repositories and must not retry rate-limited requests.")
mirror_install = source_test_workflow.find("Install Maven Central mirror init script")
gradle_setup = source_test_workflow.find("Set up Gradle with read-only cache")
host_tests = source_test_workflow.find("Run common and extractor host tests")
if min(mirror_install, gradle_setup, host_tests) < 0 or not (gradle_setup < mirror_install < host_tests):
    raise SystemExit("FAIL: Maven Central mirror init script must be installed after Gradle setup and before host tests.")
if "GRADLE_USER_HOME" not in source_test_workflow or "init.d" not in source_test_workflow or ".github/gradle/maven-central-mirror.init.gradle" not in source_test_workflow:
    raise SystemExit("FAIL: source-test workflow must install the reviewed Maven mirror init script into Gradle user home.")
aar_mirror_install = workflow.find("Install Maven Central mirror init script")
aar_build = workflow.find("Build and verify the seven-AAR family")
if min(aar_mirror_install, aar_build) < 0 or aar_mirror_install > aar_build:
    raise SystemExit("FAIL: trusted AAR workflow must install the Maven mirror before running Gradle.")
if "GRADLE_USER_HOME" not in workflow or "init.d" not in workflow or ".github/gradle/maven-central-mirror.init.gradle" not in workflow:
    raise SystemExit("FAIL: trusted AAR workflow must install the same reviewed Maven mirror init script.")
if chr(92) + chr(36) + "{" in workflow or chr(92) + chr(36) + "{" in source_test_workflow:
    raise SystemExit("FAIL: workflow shell expressions must not be escaped literally.")
if ":lib-extractor:test" not in source_test_workflow or "apply-patches.sh" not in source_test_workflow:
    raise SystemExit("FAIL: source-patch test workflow must apply patches and run extractor host tests.")

# Gradle's pinned Media3 checkout redirects module outputs to buildout/ and
# Android library unit tests use the DebugUnitTest report variant. Keep both
# machine-readable XML and human-readable HTML for every requested module.
for report_path in (
    "media3-source/libraries/*/buildout/reports/tests/testDebugUnitTest/",
    "media3-source/libraries/*/buildout/test-results/testDebugUnitTest/",
):
    if report_path not in source_test_workflow:
        raise SystemExit(f"FAIL: source-test workflow does not archive actual Gradle report output: {report_path}")
if "if: always() && needs.plan.result == 'success'" not in source_test_workflow:
    raise SystemExit("FAIL: source-test report collection must run after test failures.")
if "if-no-files-found: warn" not in source_test_workflow:
    raise SystemExit("FAIL: report upload must not mask an earlier source/Gradle failure when no reports exist.")
report_verify = source_test_workflow.find("Verify host test reports after successful Gradle run")
report_upload = source_test_workflow.find("Upload host test reports")
if report_verify < 0 or report_upload < 0 or report_verify > report_upload:
    raise SystemExit("FAIL: successful Gradle host tests must verify reports before artifact upload.")
if "id: host_tests" not in source_test_workflow or "steps.host_tests.outcome == 'success'" not in source_test_workflow:
    raise SystemExit("FAIL: report existence must be required only after the Gradle test command succeeds.")
if "find media3-source/libraries -path" not in source_test_workflow:
    raise SystemExit("FAIL: successful host tests must verify that XML JUnit reports were actually generated.")
if "summarize-media3-junit.py --self-test" not in source_test_workflow:
    raise SystemExit("FAIL: source-test workflow must self-test its JUnit diagnostics parser.")
if "summarize-media3-junit.py" not in source_test_workflow.split("Upload host test reports", 1)[1]:
    raise SystemExit("FAIL: source-test workflow must summarize retained JUnit reports after artifact upload.")
if "summarize-media3-junit.py --allow-empty" not in source_test_workflow:
    raise SystemExit("FAIL: JUnit summary must tolerate missing reports when earlier validation prevented Gradle tests from running.")
if "cmake;" in source_test_workflow or "ndk;" in source_test_workflow:
    raise SystemExit("FAIL: source-only workflow must not install native build toolchains.")
if re.search(
    r"^\s*(?:bash|sh)\s+(?!-n\b)tools/media3/(?:build-aar-family|build-ffmpeg-6\.1)\.sh(?:\s|$)",
    source_test_workflow,
    re.MULTILINE,
):
    raise SystemExit("FAIL: source-patch test workflow must not execute native AAR builder scripts.")


# The upstream Media3 dav1d helper deletes nativelib before compiling. Keep an
# external ownership marker so a failed/interrupted partial build is recoverable.
progress_markers = (
    'DAV1D_IN_PROGRESS_MARKER="$AV1_JNI/.nuvio-media3-dav1d-build-in-progress"',
    'if [ -L "$DAV1D_OUTPUT" ]; then',
    'Refusing to overwrite unowned AV1 nativelib outputs.',
    'printf \'%s\\n\' "$DAV1D_COMMIT" > "$DAV1D_IN_PROGRESS_MARKER"',
    'bash "$AV1_JNI/build_dav1d.sh"',
    'printf \'%s\\n\' "$DAV1D_COMMIT" > "$DAV1D_MARKER"',
    'rm -f "$DAV1D_IN_PROGRESS_MARKER"',
)
progress_positions = [prepare.find(token) for token in progress_markers[:-1]] + [prepare.rfind(progress_markers[-1])]
if any(position < 0 for position in progress_positions) or progress_positions != sorted(progress_positions):
    raise SystemExit("FAIL: AV1 native build must safely own partial outputs and clear its recovery marker only after all ABI checks.")
if 'if [ -L "$DAV1D_IN_PROGRESS_MARKER" ]; then' not in prepare or '[ -f "$DAV1D_IN_PROGRESS_MARKER" ]' not in prepare:
    raise SystemExit("FAIL: AV1 in-progress marker must be a regular, non-symlink file.")
if '[ "$(cat "$DAV1D_IN_PROGRESS_MARKER")" = "$DAV1D_COMMIT" ]' not in prepare:
    raise SystemExit("FAIL: AV1 recovery marker must match the exact pinned dav1d commit.")
if 'for abi in armeabi-v7a arm64-v8a x86 x86_64; do' not in prepare:
    raise SystemExit("FAIL: AV1 finalization must cover every required ABI.")
if '[ -s "$DAV1D_OUTPUT/$abi/libdav1d.a" ]' not in prepare:
    raise SystemExit("FAIL: AV1 finalization must verify a nonempty libdav1d.a for each ABI.")

print("PASS: seven-module source pins, native dependency pins, baseline ABI preservation, atomic output and manual-only workflows.")
PY

printf 'PASS: Media3 1.11.1 build-pipeline static contract. No Gradle task or native build was run.\n'
grep -Fq 'tools/media3/apply-ffmpeg-9.1-patches.sh' "$FFMPEG_BUILDER" \
    || fail "FFmpeg 9.1 native builder must apply the pinned decoder patch series."
grep -Fq 'ffmpeg_source_patch_sha256.' "$BUILDER" \
    || fail "Seven-AAR provenance must fingerprint the FFmpeg native source patches."
grep -Fq 'runtime_output_format_policy' "$REPO_DIR/tools/media3/manifest/1.11.1.json" \
    || fail "Manifest must record Media3's single-output-format-per-decoder limitation."
grep -Fq 'decoderContext->input_sample_format != inputSampleFormat' "$REPO_DIR/tools/media3/patches/1.11.1/ffmpeg_jni.cc" \
    || fail "FFmpeg JNI must compare frame metadata against the configured resampler input."
grep -Fq 'tools/media3/ffmpeg-patches/9.1/**' "$WORKFLOW" \
    || fail "Native FFmpeg source patch changes must be included in the custom-AAR workflow path filter."

, source_text, re.MULTILINE) if name == "ffmpeg" else None
    if name == "ffmpeg":
        pinned_commit = match.group(1) if match else None
        if pinned_commit != dependency["commit"]:
            raise SystemExit(
                f"FAIL: FFmpeg builder commit {pinned_commit!r} does not match manifest {dependency['commit']!r}."
            )
    elif dependency["commit"] not in source_text:
        raise SystemExit(f"FAIL: native dependency {name} is not pinned in its build script.")

for required in ("build_dav1d.sh", "build-ffmpeg-9.1.sh", "libmpegh", "checkout --detach"):
    if required not in prepare and required not in builder and required not in ffmpeg_builder:
        raise SystemExit(f"FAIL: native build pipeline is missing required step: {required}")


if "OUTPUT_IN_PROGRESS" not in ffmpeg_builder or 'rm -f "$OUTPUT_IN_PROGRESS"' not in ffmpeg_builder:
    raise SystemExit("FAIL: FFmpeg native builder must distinguish an interrupted build from a completed four-ABI build.")
for marker in ("libavcodec_version_major=63", "libavutil_version_major=61", "libswresample_version_major=7"):
    if marker not in ffmpeg_builder:
        raise SystemExit(f"FAIL: FFmpeg native build provenance omits ABI version: {marker}")

if "source-patch-provenance.txt" not in builder:
    raise SystemExit("FAIL: AAR builder does not archive source-patch provenance.")
if "ffmpeg_source_patch_sha256." not in builder:
    raise SystemExit("FAIL: AAR provenance does not fingerprint the FFmpeg 9.1 patch applier and native source backports.")
if "libraries/decoder_ffmpeg/src/main/jni/ffmpeg_output_format.h" not in builder:
    raise SystemExit("FAIL: AAR provenance omits the fixed PCM output-format helper overlay.")
for marker in ("ffmpeg_build_wrapper_sha256", "media3_upstream_ffmpeg_build_script_sha256", "ffmpeg_configure_script_sha256", "ndk_clang_version"):
    if marker not in ffmpeg_builder:
        raise SystemExit(f"FAIL: FFmpeg build provenance is missing: {marker}")

if "composeApp/libs" in builder:
    raise SystemExit("FAIL: AAR builder must not replace the app's committed AARs.")
if "INVENTORY_SCRIPT" not in builder or "BASELINE_INVENTORY" not in builder:
    raise SystemExit("FAIL: AAR builder must compare generated ABIs with the committed AAR baseline.")
# FFmpeg's requested decoder list is not proof that the linked static archives
# actually contain the decoder implementations for every ABI.
for marker in (
    'LLVM_NM="$NDK_PATH/toolchains/llvm/prebuilt/$HOST_PLATFORM/bin/llvm-nm"',
    '"$LLVM_NM" --defined-only "$AV_CODEC_ARCHIVE"',
    'ff_${decoder}_decoder',
    'FFmpeg decoder symbol is missing for',
):
    if marker not in ffmpeg_builder:
        raise SystemExit(f"FAIL: FFmpeg per-ABI decoder symbol audit is missing: {marker}")

if "llvm-readelf" not in builder or '"$LLVM_READELF" -h -lW "$native_file"' not in builder:
    raise SystemExit("FAIL: AAR builder must inspect the ELF machine type of every packaged native library.")
for marker in (
    '"$LLVM_READELF" -h -lW "$native_file"',
    '"armeabi-v7a": {"ARM"}',
    '"arm64-v8a": {"AArch64", "AArch64 (ILP32)"}',
    '"x86": {"Intel 80386"}',
    '"x86_64": {"Advanced Micro Devices X86-64"}',
    'has no native library for ABI',
):
    if marker not in builder:
        raise SystemExit(f"FAIL: AAR native ABI verification is missing: {marker}")
if "prepare-native-dependencies.sh" not in builder or "build-ffmpeg-9.1.sh" not in builder:
    raise SystemExit("FAIL: AAR builder must invoke the pinned AV1/MPEG-H and FFmpeg native preparation steps.")
if 'mv "$STAGING_ROOT" "$OUTPUT_ROOT"' not in builder:
    raise SystemExit("FAIL: AAR builder must publish its output directory atomically after verification.")
for report in ("media3-native-dependencies.txt", "media3-ffmpeg-native-build.txt", "native-build/"):
    if report not in builder:
        raise SystemExit(f"FAIL: final AAR artifact bundle omits native build provenance: {report}")
if 'validate-aar-provenance.py" "$STAGING_ROOT/build-result.json"' not in builder:
    raise SystemExit("FAIL: generated build-result manifest must be revalidated before publication.")

if "workflow_dispatch:" not in workflow:
    raise SystemExit("FAIL: custom AAR workflow must be manually dispatchable.")
if "android-actions/setup-android@v4" not in workflow:
    raise SystemExit("FAIL: workflow must use the current Android SDK setup action.")
if "SDK_ROOT=" not in workflow or "ANDROID_SDK_ROOT" not in workflow or "ANDROID_HOME" not in workflow:
    raise SystemExit("FAIL: workflow must resolve the Android SDK root from the runner or setup action.")
if "cmake;" not in workflow or "/cmake/" not in workflow or "/bin" not in workflow:
    raise SystemExit("FAIL: installed Android CMake package must be added to PATH.")
if "meson==1.6.1" not in workflow or "ninja==1.11.1" not in workflow:
    raise SystemExit("FAIL: workflow must install the pinned Meson and Ninja versions.")
if "python -m pip install" not in workflow or "--user" not in workflow:
    raise SystemExit("FAIL: workflow must install Meson and Ninja into the user Python environment.")
if re.search(r"^\s*(pull_request|schedule):", workflow, re.MULTILINE):
    raise SystemExit("FAIL: custom AAR workflow must not run for pull requests or schedules.")
if not re.search(r"^\s*push:\s*\n\s*branches:\s*\n\s*- main-build-testing\s*$", workflow, re.MULTILINE):
    raise SystemExit("FAIL: custom AAR workflow push trigger must be restricted to main-build-testing.")
for required_path in (
    "tools/media3/apply-patches.sh",
    "tools/media3/build-aar-family.sh",
    "tools/media3/build-ffmpeg-9.1.sh",
    "tools/media3/apply-ffmpeg-9.1-patches.sh",
    "tools/media3/prepare-native-dependencies.sh",
    "tools/media3/verify-apk-16k.sh",
    "tools/media3/manifest/**",
    "tools/media3/patches/**",
    "!tools/media3/patches/**/*.md",
):
    if required_path not in workflow:
        raise SystemExit(f"FAIL: custom AAR workflow push trigger is missing its path filter: {required_path}")
for excluded_path in ("scripts/media3/**", "scripts/tests/test-media3-*", "tools/media3/tests/**"):
    if excluded_path in workflow:
        raise SystemExit(f"FAIL: validation-only input must not trigger the expensive native AAR rebuild: {excluded_path}")
trigger_paths = workflow.split("paths:", 1)[1].split("permissions:", 1)[0]
if "tools/media3/generated-aars/" in trigger_paths:
    raise SystemExit("FAIL: generated AAR staging commits must not retrigger the custom source build.")
if "tools/media3/generated-aars/" not in workflow or "composeApp/libs/" in workflow:
    raise SystemExit("FAIL: verified AARs must be staged outside the app until the dependency/API integration is ready.")
if 'case "$NINJA_VERSION" in' not in builder or 'PIP_NINJA_VERSION=' not in builder:
    raise SystemExit("FAIL: AAR builder must validate the pinned Ninja package version while allowing Kitware binary suffixes.")
if "actions/upload-artifact" not in workflow:
    raise SystemExit("FAIL: manual workflow must publish the staged AAR family as an artifact.")

if "workflow_dispatch:" not in source_test_workflow or "pull_request:" not in source_test_workflow:
    raise SystemExit("FAIL: source-patch qualification must support both PR validation and manual dispatch.")

# Robolectric SDK 36 requires Java 21; keep the source-test workflow toolchain aligned.
if "java-version: '21'" not in source_test_workflow or "Set up Java 21" not in source_test_workflow:
    raise SystemExit("FAIL: Media3 SDK 36 host tests must run on Java 21.")
if "java-version: '17'" in source_test_workflow:
    raise SystemExit("FAIL: Media3 SDK 36 host tests cannot run on Java 17.")
if not re.search(r"^\s*branches:\s*\[main-build-testing\]", source_test_workflow, re.MULTILINE):
    raise SystemExit("FAIL: source-patch PR qualification must target main-build-testing.")
if re.search(r"^\s*(push|schedule):", source_test_workflow, re.MULTILINE):
    raise SystemExit("FAIL: source-patch qualification must not run as a push/scheduled AAR publisher.")
if not re.search(r"^permissions:\s*\n\s*contents:\s*read\s*$", source_test_workflow, re.MULTILINE):
    raise SystemExit("FAIL: source-patch PR qualification must remain read-only.")

# Maven Central can rate-limit shared GitHub-hosted runner egress. Route
# central artifacts through the Google-hosted Central mirror first, preserve
# Maven Central as a last-resort freshness fallback, and keep Plugin Portal
# marker resolution intact. Never paper over repository failures with retries.
for marker in (
    "https://maven-central.storage-download.googleapis.com/maven2/",
    "https://repo.maven.apache.org/maven2/",
    "beforeSettings {",
    "settingsEvaluated {",
    "pluginManagement.repositories",
    "dependencyResolutionManagement.repositories",
    "gradlePluginPortal()",
    "project.tasks.withType(org.gradle.api.tasks.testing.Test).configureEach",
    "robolectric.dependency.repo.url",
    "robolectric.dependency.repo.id",
    "mavenCentralGoogleMirror",
):
    if marker not in maven_mirror_init:
        raise SystemExit(f"FAIL: Maven Central mirror init script is missing required behavior: {marker}")
if "clear()" in maven_mirror_init or "sleep(" in maven_mirror_init or "retry" in maven_mirror_init.lower():
    raise SystemExit("FAIL: Maven Central mirror must preserve repositories and must not retry rate-limited requests.")
mirror_install = source_test_workflow.find("Install Maven Central mirror init script")
gradle_setup = source_test_workflow.find("Set up Gradle with read-only cache")
host_tests = source_test_workflow.find("Run common and extractor host tests")
if min(mirror_install, gradle_setup, host_tests) < 0 or not (gradle_setup < mirror_install < host_tests):
    raise SystemExit("FAIL: Maven Central mirror init script must be installed after Gradle setup and before host tests.")
if "GRADLE_USER_HOME" not in source_test_workflow or "init.d" not in source_test_workflow or ".github/gradle/maven-central-mirror.init.gradle" not in source_test_workflow:
    raise SystemExit("FAIL: source-test workflow must install the reviewed Maven mirror init script into Gradle user home.")
aar_mirror_install = workflow.find("Install Maven Central mirror init script")
aar_build = workflow.find("Build and verify the seven-AAR family")
if min(aar_mirror_install, aar_build) < 0 or aar_mirror_install > aar_build:
    raise SystemExit("FAIL: trusted AAR workflow must install the Maven mirror before running Gradle.")
if "GRADLE_USER_HOME" not in workflow or "init.d" not in workflow or ".github/gradle/maven-central-mirror.init.gradle" not in workflow:
    raise SystemExit("FAIL: trusted AAR workflow must install the same reviewed Maven mirror init script.")
if chr(92) + chr(36) + "{" in workflow or chr(92) + chr(36) + "{" in source_test_workflow:
    raise SystemExit("FAIL: workflow shell expressions must not be escaped literally.")
if ":lib-extractor:test" not in source_test_workflow or "apply-patches.sh" not in source_test_workflow:
    raise SystemExit("FAIL: source-patch test workflow must apply patches and run extractor host tests.")

# Gradle's pinned Media3 checkout redirects module outputs to buildout/ and
# Android library unit tests use the DebugUnitTest report variant. Keep both
# machine-readable XML and human-readable HTML for every requested module.
for report_path in (
    "media3-source/libraries/*/buildout/reports/tests/testDebugUnitTest/",
    "media3-source/libraries/*/buildout/test-results/testDebugUnitTest/",
):
    if report_path not in source_test_workflow:
        raise SystemExit(f"FAIL: source-test workflow does not archive actual Gradle report output: {report_path}")
if "if: always() && needs.plan.result == 'success'" not in source_test_workflow:
    raise SystemExit("FAIL: source-test report collection must run after test failures.")
if "if-no-files-found: warn" not in source_test_workflow:
    raise SystemExit("FAIL: report upload must not mask an earlier source/Gradle failure when no reports exist.")
report_verify = source_test_workflow.find("Verify host test reports after successful Gradle run")
report_upload = source_test_workflow.find("Upload host test reports")
if report_verify < 0 or report_upload < 0 or report_verify > report_upload:
    raise SystemExit("FAIL: successful Gradle host tests must verify reports before artifact upload.")
if "id: host_tests" not in source_test_workflow or "steps.host_tests.outcome == 'success'" not in source_test_workflow:
    raise SystemExit("FAIL: report existence must be required only after the Gradle test command succeeds.")
if "find media3-source/libraries -path" not in source_test_workflow:
    raise SystemExit("FAIL: successful host tests must verify that XML JUnit reports were actually generated.")
if "summarize-media3-junit.py --self-test" not in source_test_workflow:
    raise SystemExit("FAIL: source-test workflow must self-test its JUnit diagnostics parser.")
if "summarize-media3-junit.py" not in source_test_workflow.split("Upload host test reports", 1)[1]:
    raise SystemExit("FAIL: source-test workflow must summarize retained JUnit reports after artifact upload.")
if "summarize-media3-junit.py --allow-empty" not in source_test_workflow:
    raise SystemExit("FAIL: JUnit summary must tolerate missing reports when earlier validation prevented Gradle tests from running.")
if "cmake;" in source_test_workflow or "ndk;" in source_test_workflow:
    raise SystemExit("FAIL: source-only workflow must not install native build toolchains.")
if re.search(
    r"^\s*(?:bash|sh)\s+(?!-n\b)tools/media3/(?:build-aar-family|build-ffmpeg-6\.1)\.sh(?:\s|$)",
    source_test_workflow,
    re.MULTILINE,
):
    raise SystemExit("FAIL: source-patch test workflow must not execute native AAR builder scripts.")


# The upstream Media3 dav1d helper deletes nativelib before compiling. Keep an
# external ownership marker so a failed/interrupted partial build is recoverable.
progress_markers = (
    'DAV1D_IN_PROGRESS_MARKER="$AV1_JNI/.nuvio-media3-dav1d-build-in-progress"',
    'if [ -L "$DAV1D_OUTPUT" ]; then',
    'Refusing to overwrite unowned AV1 nativelib outputs.',
    'printf \'%s\\n\' "$DAV1D_COMMIT" > "$DAV1D_IN_PROGRESS_MARKER"',
    'bash "$AV1_JNI/build_dav1d.sh"',
    'printf \'%s\\n\' "$DAV1D_COMMIT" > "$DAV1D_MARKER"',
    'rm -f "$DAV1D_IN_PROGRESS_MARKER"',
)
progress_positions = [prepare.find(token) for token in progress_markers[:-1]] + [prepare.rfind(progress_markers[-1])]
if any(position < 0 for position in progress_positions) or progress_positions != sorted(progress_positions):
    raise SystemExit("FAIL: AV1 native build must safely own partial outputs and clear its recovery marker only after all ABI checks.")
if 'if [ -L "$DAV1D_IN_PROGRESS_MARKER" ]; then' not in prepare or '[ -f "$DAV1D_IN_PROGRESS_MARKER" ]' not in prepare:
    raise SystemExit("FAIL: AV1 in-progress marker must be a regular, non-symlink file.")
if '[ "$(cat "$DAV1D_IN_PROGRESS_MARKER")" = "$DAV1D_COMMIT" ]' not in prepare:
    raise SystemExit("FAIL: AV1 recovery marker must match the exact pinned dav1d commit.")
if 'for abi in armeabi-v7a arm64-v8a x86 x86_64; do' not in prepare:
    raise SystemExit("FAIL: AV1 finalization must cover every required ABI.")
if '[ -s "$DAV1D_OUTPUT/$abi/libdav1d.a" ]' not in prepare:
    raise SystemExit("FAIL: AV1 finalization must verify a nonempty libdav1d.a for each ABI.")

print("PASS: seven-module source pins, native dependency pins, baseline ABI preservation, atomic output and manual-only workflows.")
PY

printf 'PASS: Media3 1.11.1 build-pipeline static contract. No Gradle task or native build was run.\n'
grep -Fq 'tools/media3/apply-ffmpeg-9.1-patches.sh' "$FFMPEG_BUILDER" \
    || fail "FFmpeg 9.1 native builder must apply the pinned decoder patch series."
grep -Fq 'ffmpeg_source_patch_sha256.' "$BUILDER" \
    || fail "Seven-AAR provenance must fingerprint the FFmpeg native source patches."
grep -Fq 'runtime_output_format_policy' "$REPO_DIR/tools/media3/manifest/1.11.1.json" \
    || fail "Manifest must record Media3's single-output-format-per-decoder limitation."
grep -Fq 'decoderContext->input_sample_format != inputSampleFormat' "$REPO_DIR/tools/media3/patches/1.11.1/ffmpeg_jni.cc" \
    || fail "FFmpeg JNI must compare frame metadata against the configured resampler input."
grep -Fq 'tools/media3/ffmpeg-patches/9.1/**' "$WORKFLOW" \
    || fail "Native FFmpeg source patch changes must be included in the custom-AAR workflow path filter."

