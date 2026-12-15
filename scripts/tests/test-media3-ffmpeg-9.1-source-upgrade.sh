#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_ROOT="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
MANIFEST="$REPO_ROOT/tools/media3/manifest/1.11.1.json"
VALIDATOR="$REPO_ROOT/scripts/media3/validate-aar-provenance.py"
BUILDER="$REPO_ROOT/tools/media3/build-ffmpeg-9.1.sh"
PATCH_APPLIER="$REPO_ROOT/tools/media3/apply-ffmpeg-9.1-patches.sh"
MEDIA3_BUILD_CONTRACT="$REPO_ROOT/scripts/tests/test-media3-build-pipeline-contract.sh"
PATCH_DIR="$REPO_ROOT/tools/media3/ffmpeg-patches/9.1"
JNI_SOURCE="$REPO_ROOT/tools/media3/patches/1.11.1/ffmpeg_jni.cc"
RENDERER_SOURCE="$REPO_ROOT/tools/media3/patches/1.11.1/FfmpegAudioRenderer.java"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

for file in "$MANIFEST" "$VALIDATOR" "$BUILDER" "$PATCH_APPLIER" "$MEDIA3_BUILD_CONTRACT" \
    "$PATCH_DIR/0001-truehd-tail-padding.patch" \
    "$PATCH_DIR/0002-delayed-frame-channel-count.patch" \
    "$PATCH_DIR/0003-audio-gapless-flush-maintenance.patch" "$JNI_SOURCE" "$RENDERER_SOURCE"; do
    [ -s "$file" ] || fail "Required FFmpeg 9.1 source-upgrade file is missing: $file"
done

python3 "$VALIDATOR" "$MANIFEST" >/dev/null
sh -n "$BUILDER" || fail "FFmpeg 9.1 native build script has invalid POSIX shell syntax."
sh -n "$PATCH_APPLIER" || fail "FFmpeg 9.1 patch applier has invalid POSIX shell syntax."
python3 - "$PATCH_APPLIER" "$BUILDER" "$MEDIA3_BUILD_CONTRACT" <<'PY'
import pathlib
import sys

applier, builder, contract = map(lambda value: pathlib.Path(value).read_text(encoding="utf-8"), sys.argv[1:])
assert applier.count("verify_patched_tree() {") == 1
assert applier.count('git -C "$FFMPEG_DIR" apply "$TRUEHD_PATCH"') == 1
assert 'AUDIO_MAINTENANCE_PATCH="$PATCH_DIR/0003-audio-gapless-flush-maintenance.patch"' in applier
assert applier.count('git -C "$FFMPEG_DIR" apply "$AUDIO_MAINTENANCE_PATCH"') == 1
assert "PASS: FFmpeg 9.1 decoder and audio-maintenance patches are applied and provenance-checked." in applier
assert "LIBAVCODEC_VERSION_MAJOR[[:space:]]+63$" in applier
assert "LIBAVUTIL_VERSION_MAJOR[[:space:]]+61$" in applier
assert "LIBSWRESAMPLE_VERSION_MAJOR[[:space:]]+7$" in applier
assert "OUTPUT_IN_PROGRESS" in builder and 'rm -f "$OUTPUT_IN_PROGRESS"' in builder
assert "ffmpeg_native_library_majors=avcodec:63,avutil:61,swresample:7" in builder
assert "source_patch_provenance.txt" in contract
assert "ffmpeg_source_patch_sha256." in contract or 'ffmpeg_source_patch_sha256.' in contract
PY

for patch in "$PATCH_DIR"/*.patch; do
    git apply --numstat "$patch" >/dev/null || fail "Malformed FFmpeg 9.1 source patch: $(basename -- "$patch")"
done

grep -Fq 'decoderContext->input_sample_format != inputSampleFormat' "$JNI_SOURCE" \
    || fail "JNI must compare the current decoded AVFrame format with the configured frame format."
grep -Fq 'decoderContext->input_sample_rate != inputSampleRate' "$JNI_SOURCE" \
    || fail "JNI must compare the current decoded AVFrame sample rate with the configured frame rate."
grep -Fq 'frame->format' "$JNI_SOURCE" || fail "JNI no longer uses the decoded AVFrame sample format."
grep -Fq 'frame->sample_rate > 0 ? frame->sample_rate : codecContext->sample_rate' "$JNI_SOURCE" \
    || fail "JNI no longer prefers the current AVFrame sample rate."
grep -Fq 'copyChannelLayout(&frame->ch_layout, inputLayout)' "$JNI_SOURCE" \
    || fail "JNI must retain the actual decoded frame channel layout."

grep -Fq 'case SINK_FORMAT_SUPPORTED_DIRECTLY:' "$RENDERER_SOURCE" \
    || fail "Renderer must prefer PCM float only when the AudioSink supports it directly."
grep -Fq 'return !MimeTypes.AUDIO_AC3.equals(inputFormat.sampleMimeType);' "$RENDERER_SOURCE" \
    || fail "Renderer float-selection policy changed without review."
grep -Fq 'return sinkSupportsFormat(inputFormat, C.ENCODING_PCM_16BIT, outputChannelCount)' "$RENDERER_SOURCE" \
    || fail "Renderer must retain its sink-checked PCM16 fallback."
grep -Fq 'downmixNormalizationEnabled && outputEncoding == C.ENCODING_PCM_FLOAT' "$RENDERER_SOURCE" \
    || fail "Optional downmix normalization must remain float/downmix-specific."
grep -Fq 'return copyChannelLayout(inputLayout, outputLayout);' "$JNI_SOURCE" \
    || fail "JNI must preserve the decoded channel layout unless an actual downmix is requested."
grep -Fq 'inputLayout->nb_channels >' "$JNI_SOURCE" \
    || fail "JNI downmix must be gated on the source having more channels than the requested output."

python3 - "$MANIFEST" "$JNI_SOURCE" <<'PY'
import json
import pathlib
import sys

manifest = json.loads(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"))
jni = pathlib.Path(sys.argv[2]).read_text(encoding="utf-8")
native = manifest["native_dependencies"]["ffmpeg"]
build = manifest["ffmpeg"]["native_build"]
assert manifest["media3_version"] == "1.11.1"
assert native["ref"] == "release/9.1"
assert native["version"] == "9.1"
assert native["commit"] == "6a99270c64693cc15df80e2fc8ce6b1628a954b5"
assert build["library_majors"] == {"avcodec": 63, "avutil": 61, "swresample": 7}
assert build["status"] == "authored_not_executed"
assert len(build["source_patches"]) == 3
assert build["source_patches"][0]["commit"] == "1183e23bb98cf8e89a4bad8804e8179a3edf3221"
assert build["source_patches"][1]["commit"] == "ee30cfa7f73c03cfa822107f678e65182948093f"
assert build["source_patches"][2]["upstream_commits"] == [
    "5cb7e42bf726a0ce64ae4bfe93de117008797bb7",
    "d5327166cf26da2dc46bf06cd3718cf7af654709",
    "c02ac4a9e071d5cfbea82318fa8d9f6cb55b353e",
    "0cdc6d42235e0c0599b04646d21d71a816b9b1a0",
    "111393a78b3af7b66c717288bed0ac047bec07bb",
]
assert manifest["ffmpeg"]["decoder_review"]["dts_x_height_channels"]["status"] == "deferred_experimental"
assert manifest["ffmpeg"]["decoder_review"]["mlp_truehd_rewrite"]["status"] == "excluded"
assert "decoderContext->input_sample_format != inputSampleFormat" in jni
assert "decoderContext->input_sample_rate != inputSampleRate" in jni
policy = manifest["ffmpeg"]["native_build"]["runtime_output_format_policy"]
assert policy["status"] == "single_format_per_decoder_instance"
assert "not dynamically reconfigured" in policy["risk"]
assert len(manifest["ffmpeg"]["native_build"]["release_validation"]) >= 6
assert "decoderContext->output_sample_format,\n                                   inputSampleRate, &inputLayout,\n                                   inputSampleFormat, inputSampleRate" in jni
PY

printf 'PASS: FFmpeg 9.1 source pins, upstream backports, JNI frame-metadata contracts and Media3 AAR manifest are internally consistent.\n'
printf 'NOTE: Static checks do not replace FFmpeg patch application, FATE, NDK compilation, AAR builds or device playback tests.\n'
