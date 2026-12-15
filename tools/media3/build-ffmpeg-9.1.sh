#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
MEDIA3_ROOT="${1:-$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)}"
MODULE_PATH="$MEDIA3_ROOT/libraries/decoder_ffmpeg/src/main"
FFMPEG_DIR="$MODULE_PATH/jni/ffmpeg"
UPSTREAM_BUILD_SCRIPT="$MODULE_PATH/jni/build_ffmpeg.sh"
PATCH_APPLIER="$SCRIPT_DIR/apply-ffmpeg-9.1-patches.sh"
BUILD_HELPER_ADAPTER="$SCRIPT_DIR/prepare-ffmpeg-9.1-media3-build-script.sh"
PATCH_DIR="$SCRIPT_DIR/ffmpeg-patches/9.1"
FFMPEG_URL="https://github.com/FFmpeg/FFmpeg.git"
FFMPEG_COMMIT="6a99270c64693cc15df80e2fc8ce6b1628a954b5"
FFMPEG_VERSION="9.1"
EXPECTED_NDK_VERSION="29.0.14206865"
MIN_SDK=24
DECODERS="vorbis opus flac alac pcm_mulaw pcm_alaw mp3 amrnb amrwb aac ac3 eac3 dca mlp truehd"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

sha256() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" | awk '{ print $1 }'
    elif command -v shasum >/dev/null 2>&1; then
        shasum -a 256 "$1" | awk '{ print $1 }'
    else
        fail "sha256sum or shasum is required to fingerprint FFmpeg libraries."
    fi
}

sha256_stream() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum | awk '{ print $1 }'
    elif command -v shasum >/dev/null 2>&1; then
        shasum -a 256 | awk '{ print $1 }'
    else
        fail "sha256sum or shasum is required to fingerprint FFmpeg source diffs."
    fi
}

NDK_PATH="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
[ -n "$NDK_PATH" ] || fail "Set ANDROID_NDK_HOME to the pinned Android NDK installation."
[ -f "$NDK_PATH/source.properties" ] || fail "Android NDK source.properties not found: $NDK_PATH/source.properties"
[ -f "$UPSTREAM_BUILD_SCRIPT" ] || fail "Pinned Media3 FFmpeg build script is missing: $UPSTREAM_BUILD_SCRIPT"

NDK_VERSION="$(sed -n 's/^Pkg.Revision = //p' "$NDK_PATH/source.properties" | tr -d '\r')"
[ "$NDK_VERSION" = "$EXPECTED_NDK_VERSION" ] \
    || fail "Expected NDK $EXPECTED_NDK_VERSION, found $NDK_VERSION."

HOST_PLATFORM="${ANDROID_NDK_HOST:-}"
if [ -z "$HOST_PLATFORM" ]; then
    case "$(uname -s):$(uname -m)" in
        Linux:x86_64) HOST_PLATFORM="linux-x86_64" ;;
        Darwin:arm64) HOST_PLATFORM="darwin-arm64" ;;
        Darwin:x86_64) HOST_PLATFORM="darwin-x86_64" ;;
        MINGW*:x86_64|MSYS*:x86_64) HOST_PLATFORM="windows-x86_64" ;;
        *) fail "Unsupported NDK host platform. Set ANDROID_NDK_HOST explicitly." ;;
    esac
fi

if [ -d "$FFMPEG_DIR/.git" ]; then
    ORIGIN="$(git -C "$FFMPEG_DIR" remote get-url origin)"
    [ "$ORIGIN" = "$FFMPEG_URL" ] || fail "Existing FFmpeg checkout has unexpected origin: $ORIGIN"
    WORKTREE_CHANGES="$(git -C "$FFMPEG_DIR" status --porcelain --untracked-files=all -- . ':(exclude)android-libs' ':(exclude)android-libs/**')"
    CURRENT_COMMIT="$(git -C "$FFMPEG_DIR" rev-parse HEAD)"
    if [ "$CURRENT_COMMIT" != "$FFMPEG_COMMIT" ]; then
        [ -z "$WORKTREE_CHANGES" ] || fail "Refusing to change an FFmpeg source checkout with local or untracked changes."
    fi
    git -C "$FFMPEG_DIR" fetch --depth 1 origin "$FFMPEG_COMMIT"
    if [ "$CURRENT_COMMIT" != "$FFMPEG_COMMIT" ]; then
        git -C "$FFMPEG_DIR" checkout --detach "$FFMPEG_COMMIT"
    fi
elif [ -e "$FFMPEG_DIR" ]; then
    fail "FFmpeg source path exists but is not a Git checkout: $FFMPEG_DIR"
else
    mkdir -p "$(dirname "$FFMPEG_DIR")"
    git clone --filter=blob:none --no-checkout "$FFMPEG_URL" "$FFMPEG_DIR"
    git -C "$FFMPEG_DIR" fetch --depth 1 origin "$FFMPEG_COMMIT"
    git -C "$FFMPEG_DIR" checkout --detach "$FFMPEG_COMMIT"
fi
ACTUAL_COMMIT="$(git -C "$FFMPEG_DIR" rev-parse HEAD)"
[ "$ACTUAL_COMMIT" = "$FFMPEG_COMMIT" ] || fail "FFmpeg checkout does not match the pinned commit."
[ -f "$FFMPEG_DIR/RELEASE" ] || fail "FFmpeg RELEASE file is missing."
ACTUAL_VERSION="$(tr -d '\r\n' < "$FFMPEG_DIR/RELEASE")"
[ "$ACTUAL_VERSION" = "$FFMPEG_VERSION" ] \
    || fail "Expected FFmpeg release $FFMPEG_VERSION, found $ACTUAL_VERSION."

[ -f "$PATCH_APPLIER" ] || fail "Pinned FFmpeg decoder patch applier is missing."
[ -f "$BUILD_HELPER_ADAPTER" ] || fail "FFmpeg 9.1 Media3 build-helper adapter is missing."
sh "$PATCH_APPLIER" "$FFMPEG_DIR"

# Keep the immutable Media3 source checkout untouched. FFmpeg 9.1 removed
# libpostproc, so adapt only the obsolete configure option in a temporary copy
# of the pinned Media3 helper. The adapter fails closed if upstream changes.
TEMP_BUILD_DIR="$(mktemp -d "${TMPDIR:-/tmp}/nuvio-media3-ffmpeg-9.1.XXXXXX")"
cleanup_temp() {
    rm -rf "$TEMP_BUILD_DIR"
}
trap cleanup_temp EXIT
trap 'exit 1' HUP INT TERM
PATCHED_BUILD_SCRIPT="$TEMP_BUILD_DIR/build_ffmpeg.sh"
sh "$BUILD_HELPER_ADAPTER" "$UPSTREAM_BUILD_SCRIPT" "$PATCHED_BUILD_SCRIPT"
sh -n "$PATCHED_BUILD_SCRIPT" || fail "Adapted Media3 FFmpeg build helper has invalid shell syntax."

# Never delete an unowned or user-provided native output directory. An
# in-progress marker distinguishes interrupted builds from verified output.
OUTPUT_ROOT="$FFMPEG_DIR/android-libs"
OUTPUT_MARKER="$OUTPUT_ROOT/.nuvio-media3-ffmpeg-source-commit"
OUTPUT_IN_PROGRESS="$OUTPUT_ROOT/.nuvio-media3-ffmpeg-build-in-progress"
if [ -e "$OUTPUT_ROOT" ]; then
    [ -d "$OUTPUT_ROOT" ] && [ ! -L "$OUTPUT_ROOT" ] \
        || fail "FFmpeg android-libs output path is not a regular directory."
    [ -f "$OUTPUT_MARKER" ] && [ ! -L "$OUTPUT_MARKER" ] \
        || fail "Refusing to overwrite an FFmpeg output directory without its regular provenance marker."
    [ "$(cat "$OUTPUT_MARKER")" = "$FFMPEG_COMMIT" ] \
        || fail "Existing FFmpeg output directory belongs to a different source revision."
    if [ -e "$OUTPUT_IN_PROGRESS" ]; then
        [ -f "$OUTPUT_IN_PROGRESS" ] && [ ! -L "$OUTPUT_IN_PROGRESS" ] \
            || fail "FFmpeg in-progress marker must be a regular file."
        [ "$(cat "$OUTPUT_IN_PROGRESS")" = "$FFMPEG_COMMIT" ] \
            || fail "FFmpeg in-progress marker belongs to another source revision."
    elif [ -d "$OUTPUT_ROOT/armeabi-v7a" ] || [ -d "$OUTPUT_ROOT/arm64-v8a" ] || [ -d "$OUTPUT_ROOT/x86" ] || [ -d "$OUTPUT_ROOT/x86_64" ]; then
        fail "Refusing to replace unverified FFmpeg outputs without an in-progress marker."
    fi
    rm -rf "$OUTPUT_ROOT"
fi
mkdir -p "$OUTPUT_ROOT"
printf '%s\n' "$FFMPEG_COMMIT" > "$OUTPUT_MARKER"
printf '%s\n' "$FFMPEG_COMMIT" > "$OUTPUT_IN_PROGRESS"

# The pinned Media3 helper builds all four Android ABIs in sequence.
# Its fourth positional argument is the Android API level, not an ABI selector.
# shellcheck disable=SC2086
bash "$PATCHED_BUILD_SCRIPT" "$MODULE_PATH" "$NDK_PATH" "$HOST_PLATFORM" "$MIN_SDK" $DECODERS

LLVM_NM="$NDK_PATH/toolchains/llvm/prebuilt/$HOST_PLATFORM/bin/llvm-nm"
[ -x "$LLVM_NM" ] || fail "Pinned NDK llvm-nm is missing: $LLVM_NM"

for ABI in armeabi-v7a arm64-v8a x86 x86_64; do
    for LIB in avutil swresample avcodec; do
        OUTPUT="$FFMPEG_DIR/android-libs/$ABI/lib$LIB.a"
        [ -s "$OUTPUT" ] || fail "FFmpeg build output is missing: $OUTPUT"
    done

    # Verify the actual archive, not just the requested configure arguments.
    # This catches disabled, renamed or accidentally omitted decoders per ABI.
    AV_CODEC_ARCHIVE="$FFMPEG_DIR/android-libs/$ABI/libavcodec.a"
    "$LLVM_NM" --defined-only "$AV_CODEC_ARCHIVE" > "$FFMPEG_DIR/android-libs/$ABI/avcodec-defined-symbols.txt" \
        || fail "llvm-nm could not inspect FFmpeg libavcodec.a for $ABI."
    for decoder in $DECODERS; do
        grep -Eq "[[:space:]]ff_${decoder}_decoder$" "$FFMPEG_DIR/android-libs/$ABI/avcodec-defined-symbols.txt" \
            || fail "FFmpeg decoder symbol is missing for $ABI: $decoder"
    done
done

mkdir -p "$MODULE_PATH/assets"
[ -s "$FFMPEG_DIR/COPYING.LGPLv2.1" ] || fail "FFmpeg LGPL license text is missing from the pinned source."
LICENSE_ASSET="$MODULE_PATH/assets/LICENSE-LGPL-2.1.txt"
if [ -L "$LICENSE_ASSET" ]; then
    fail "Refusing to overwrite a symlink at the FFmpeg LGPL license asset path: $LICENSE_ASSET"
elif [ -e "$LICENSE_ASSET" ]; then
    [ -f "$LICENSE_ASSET" ] || fail "FFmpeg LGPL license asset path is not a regular file: $LICENSE_ASSET"
    cmp -s "$FFMPEG_DIR/COPYING.LGPLv2.1" "$LICENSE_ASSET" \
        || fail "Existing FFmpeg LGPL license asset differs from its pinned source: $LICENSE_ASSET"
else
    cp "$FFMPEG_DIR/COPYING.LGPLv2.1" "$LICENSE_ASSET"
fi

REPORT_DIR="$MEDIA3_ROOT/build/reports"
mkdir -p "$REPORT_DIR"
REPORT="$REPORT_DIR/media3-ffmpeg-native-build.txt"
{
    printf 'ffmpeg_source_commit=%s\n' "$ACTUAL_COMMIT"
    printf 'ffmpeg_version=%s\n' "$FFMPEG_VERSION"
    printf 'libavcodec_version_major=63\n'
    printf 'libavutil_version_major=61\n'
    printf 'libswresample_version_major=7\n'
    printf 'ffmpeg_source_origin=%s\n' "$FFMPEG_URL"
    printf 'ndk_version=%s\n' "$NDK_VERSION"
    printf 'ndk_host=%s\n' "$HOST_PLATFORM"
    printf 'min_sdk=%s\n' "$MIN_SDK"
    printf 'abis=armeabi-v7a,arm64-v8a,x86,x86_64\n'
    printf 'requested_decoders=%s\n' "$DECODERS"
    printf 'ffmpeg_build_wrapper_sha256=%s\n' "$(sha256 "$SCRIPT_DIR/build-ffmpeg-9.1.sh")"
    printf 'media3_upstream_ffmpeg_build_script_sha256=%s\n' "$(sha256 "$UPSTREAM_BUILD_SCRIPT")"
    printf 'media3_effective_ffmpeg_build_script_sha256=%s\\n' "$(sha256 "$PATCHED_BUILD_SCRIPT")"
    printf 'media3_ffmpeg_build_helper_adapter_sha256=%s\\n' "$(sha256 "$BUILD_HELPER_ADAPTER")"
    printf 'ffmpeg_obsolete_postproc_option_removed=true\\n'
    printf 'ffmpeg_configure_script_sha256=%s\n' "$(sha256 "$FFMPEG_DIR/configure")"
    printf 'ndk_clang_version=%s\n' "$("$NDK_PATH/toolchains/llvm/prebuilt/$HOST_PLATFORM/bin/clang" --version | sed -n '1p')"
    printf 'decoder_symbol_verification=passed_for_all_four_abis\n'
    printf 'ffmpeg_native_abis=armeabi-v7a,arm64-v8a,x86,x86_64\n'
    printf 'ffmpeg_native_library_majors=avcodec:63,avutil:61,swresample:7\n'
    printf 'ffmpeg_patch_applier_sha256=%s\n' "$(sha256 "$PATCH_APPLIER")"
    printf 'truehd_tail_patch_sha256=%s\n' "$(sha256 "$PATCH_DIR/0001-truehd-tail-padding.patch")"
    printf 'delayed_frame_channel_count_patch_sha256=%s\n' "$(sha256 "$PATCH_DIR/0002-delayed-frame-channel-count.patch")"
    printf 'opus_silk_narrowband_patch_sha256=%s\n' "$(sha256 "$PATCH_DIR/0003-opus-silk-narrowband-resampler.patch")"
    printf 'patched_source_diff_sha256=%s\n' "$(git -C "$FFMPEG_DIR" diff --binary HEAD -- libavcodec/decode.c libavcodec/mlpdec.c libavcodec/opus/dec.c libavcodec/aac/aacdec.c libavcodec/aac/aacdec.h libavcodec/aac/aacdec_proc_template.c libavcodec/aacsbr.h libavcodec/aacsbr_template.c tests/fate/truehd.mak tests/fate/opus.mak | sha256_stream)"
    printf 'truehd_fate_reference_sha256=%s\n' "$(sha256 "$FFMPEG_DIR/tests/ref/fate/truehd-matroska-tail")"
    for ABI in armeabi-v7a arm64-v8a x86 x86_64; do
        for LIB in avutil swresample avcodec; do
            OUTPUT="$FFMPEG_DIR/android-libs/$ABI/lib$LIB.a"
            printf '%s\t%s\t%s\n' "$ABI" "$LIB" "$(sha256 "$OUTPUT")"
        done
    done
} > "$REPORT"

rm -f "$OUTPUT_IN_PROGRESS"

printf 'PASS: FFmpeg %s (%s) native static libraries built for four ABIs with NDK %s after pinned decoder backports.\n' "$FFMPEG_VERSION" "$ACTUAL_COMMIT" "$NDK_VERSION"
printf 'Report: %s\n' "$REPORT"
