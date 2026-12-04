#!/bin/sh
set -eu

MEDIA3_ROOT="\${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
MODULE_PATH="$MEDIA3_ROOT/libraries/decoder_ffmpeg/src/main"
FFMPEG_DIR="$MODULE_PATH/jni/ffmpeg"
UPSTREAM_BUILD_SCRIPT="$MODULE_PATH/jni/build_ffmpeg.sh"
FFMPEG_URL="https://github.com/FFmpeg/FFmpeg.git"
FFMPEG_COMMIT="573f2b81ebd97da81def2ba762e81b0328547004"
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

NDK_PATH="\${ANDROID_NDK_HOME:-\${ANDROID_NDK_ROOT:-}}"
[ -n "$NDK_PATH" ] || fail "Set ANDROID_NDK_HOME to the pinned Android NDK installation."
[ -f "$NDK_PATH/source.properties" ] || fail "Android NDK source.properties not found: $NDK_PATH/source.properties"
[ -f "$UPSTREAM_BUILD_SCRIPT" ] || fail "Pinned Media3 FFmpeg build script is missing: $UPSTREAM_BUILD_SCRIPT"

NDK_VERSION="$(sed -n 's/^Pkg.Revision = //p' "$NDK_PATH/source.properties" | tr -d '\r')"
[ "$NDK_VERSION" = "$EXPECTED_NDK_VERSION" ] \
    || fail "Expected NDK $EXPECTED_NDK_VERSION, found $NDK_VERSION."

HOST_PLATFORM="\${ANDROID_NDK_HOST:-}"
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
    TRACKED_CHANGES="$(git -C "$FFMPEG_DIR" status --porcelain --untracked-files=no)"
    [ -z "$TRACKED_CHANGES" ] || fail "Existing FFmpeg checkout has tracked modifications; refusing to overwrite them."
    git -C "$FFMPEG_DIR" fetch --depth 1 origin "$FFMPEG_COMMIT"
elif [ -e "$FFMPEG_DIR" ]; then
    fail "FFmpeg source path exists but is not a Git checkout: $FFMPEG_DIR"
else
    mkdir -p "$(dirname "$FFMPEG_DIR")"
    git clone --filter=blob:none --no-checkout "$FFMPEG_URL" "$FFMPEG_DIR"
    git -C "$FFMPEG_DIR" fetch --depth 1 origin "$FFMPEG_COMMIT"
fi

git -C "$FFMPEG_DIR" checkout --detach "$FFMPEG_COMMIT"
ACTUAL_COMMIT="$(git -C "$FFMPEG_DIR" rev-parse HEAD)"
[ "$ACTUAL_COMMIT" = "$FFMPEG_COMMIT" ] || fail "FFmpeg checkout does not match the pinned commit."

# Remove only generated static-library outputs; never clean the source checkout.
rm -rf "$FFMPEG_DIR/android-libs"

# The upstream script builds the exact decoder set for armeabi-v7a, arm64-v8a,
# x86 and x86_64 using the NDK toolchain.
# shellcheck disable=SC2086
bash "$UPSTREAM_BUILD_SCRIPT" "$MODULE_PATH" "$NDK_PATH" "$HOST_PLATFORM" "$MIN_SDK" $DECODERS

for ABI in armeabi-v7a arm64-v8a x86 x86_64; do
    for LIB in avutil swresample avcodec; do
        OUTPUT="$FFMPEG_DIR/android-libs/$ABI/lib$LIB.a"
        [ -s "$OUTPUT" ] || fail "FFmpeg build output is missing: $OUTPUT"
    done
done

mkdir -p "$MODULE_PATH/assets"
[ -s "$FFMPEG_DIR/COPYING.LGPLv2.1" ] || fail "FFmpeg LGPL license text is missing from the pinned source."
cp "$FFMPEG_DIR/COPYING.LGPLv2.1" "$MODULE_PATH/assets/LICENSE-LGPL-2.1.txt"

REPORT_DIR="$MEDIA3_ROOT/build/reports"
mkdir -p "$REPORT_DIR"
REPORT="$REPORT_DIR/media3-ffmpeg-native-build.txt"
{
    printf 'ffmpeg_source_commit=%s\n' "$ACTUAL_COMMIT"
    printf 'ffmpeg_source_origin=%s\n' "$FFMPEG_URL"
    printf 'ndk_version=%s\n' "$NDK_VERSION"
    printf 'ndk_host=%s\n' "$HOST_PLATFORM"
    printf 'min_sdk=%s\n' "$MIN_SDK"
    printf 'abis=armeabi-v7a,arm64-v8a,x86,x86_64\n'
    printf 'enabled_decoders=%s\n' "$DECODERS"
    for ABI in armeabi-v7a arm64-v8a x86 x86_64; do
        for LIB in avutil swresample avcodec; do
            OUTPUT="$FFMPEG_DIR/android-libs/$ABI/lib$LIB.a"
            printf '%s\t%s\t%s\n' "$ABI" "$LIB" "$(sha256 "$OUTPUT")"
        done
    done
} > "$REPORT"

printf 'PASS: FFmpeg %s native static libraries built for four ABIs with NDK %s.\n' "$ACTUAL_COMMIT" "$NDK_VERSION"
printf 'Report: %s\n' "$REPORT"
