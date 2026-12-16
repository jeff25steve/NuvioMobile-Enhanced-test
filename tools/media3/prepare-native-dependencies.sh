#!/bin/sh
set -eu

SOURCE_ROOT="${1:-}"
[ -n "$SOURCE_ROOT" ] || {
    printf 'Usage: %s PATH_TO_PINNED_MEDIA3_CHECKOUT\n' "$0" >&2
    exit 2
}
SOURCE_ROOT="$(CDPATH= cd -- "$SOURCE_ROOT" && pwd)"
SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_ROOT="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
MANIFEST="$REPO_ROOT/tools/media3/manifest/1.11.1.json"
VALIDATOR="$REPO_ROOT/scripts/media3/validate-aar-provenance.py"

MEDIA3_COMMIT="7286492527b8db7116f56abe836cba62002e3029"
DAV1D_URL="https://github.com/videolan/dav1d.git"
DAV1D_COMMIT="6c7bee685677fd997a431302be4fea8ea4017606"
DAV1D_VERSION="1.5.5"
CPU_FEATURES_URL="https://github.com/google/cpu_features.git"
CPU_FEATURES_COMMIT="81d13c49649f0714dd41fb56bb246398b6584085"
MPEGH_URL="https://github.com/Fraunhofer-IIS/mpeghdec.git"
MPEGH_COMMIT="335a2587fed4d769f8a21ae8816afd0aaa226b4f"
EXPECTED_NDK_VERSION="29.0.14206865"
EXPECTED_CMAKE_VERSION="3.31.6"
EXPECTED_MESON_VERSION="1.6.1"
EXPECTED_NINJA_VERSION="1.11.1"
EXPECTED_NASM_VERSION="2.16.03"
EXPECTED_PYTHON_VERSION="3.12.8"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

require_command() {
    command -v "$1" >/dev/null 2>&1 || fail "Required command not found: $1"
}

for command_name in git python3 cmake meson ninja nasm sha256sum; do
    require_command "$command_name"
done

[ -d "$SOURCE_ROOT/.git" ] || fail "Media3 source root is not a Git checkout: $SOURCE_ROOT"
ACTUAL_MEDIA3_COMMIT="$(git -C "$SOURCE_ROOT" rev-parse HEAD)"
[ "$ACTUAL_MEDIA3_COMMIT" = "$MEDIA3_COMMIT" ] \
    || fail "Expected Media3 source $MEDIA3_COMMIT; found $ACTUAL_MEDIA3_COMMIT."
python3 "$VALIDATOR" "$MANIFEST" >/dev/null

NDK_PATH="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
[ -n "$NDK_PATH" ] || fail "Set ANDROID_NDK_HOME to the pinned Android NDK."
[ -f "$NDK_PATH/source.properties" ] || fail "Android NDK source.properties is missing."
NDK_VERSION="$(sed -n 's/^Pkg.Revision = //p' "$NDK_PATH/source.properties" | tr -d '\r')"
[ "$NDK_VERSION" = "$EXPECTED_NDK_VERSION" ] \
    || fail "Expected NDK $EXPECTED_NDK_VERSION; found $NDK_VERSION."

CMAKE_VERSION="$(cmake --version | sed -n '1s/^cmake version //p')"
MESON_VERSION="$(meson --version)"
NINJA_VERSION="$(ninja --version)"
NASM_VERSION="$(nasm -v | sed -nE 's/^NASM version ([0-9.]+).*/\1/p')"
PYTHON_VERSION="$(python3 --version | awk '{ print $2 }')"
[ "$CMAKE_VERSION" = "$EXPECTED_CMAKE_VERSION" ] \
    || fail "Expected CMake $EXPECTED_CMAKE_VERSION; found $CMAKE_VERSION."
[ "$MESON_VERSION" = "$EXPECTED_MESON_VERSION" ] \
    || fail "Expected Meson $EXPECTED_MESON_VERSION; found $MESON_VERSION."
case "$NINJA_VERSION" in
    "$EXPECTED_NINJA_VERSION"|"$EXPECTED_NINJA_VERSION".*)
        ;;
    *)
        fail "Ninja version must be $EXPECTED_NINJA_VERSION (Kitware build suffixes are allowed); found $NINJA_VERSION."
        ;;
esac
PIP_NINJA_VERSION="$(python3 -m pip show ninja | sed -n 's/^Version: //p')"
[ "$PIP_NINJA_VERSION" = "$EXPECTED_NINJA_VERSION" ] \
    || fail "Pinned pip Ninja package must be $EXPECTED_NINJA_VERSION; found $PIP_NINJA_VERSION."
[ "$NASM_VERSION" = "$EXPECTED_NASM_VERSION" ] \
    || fail "Expected NASM $EXPECTED_NASM_VERSION; found ${NASM_VERSION:-unknown}."
[ "$PYTHON_VERSION" = "$EXPECTED_PYTHON_VERSION" ] \
    || fail "Expected Python $EXPECTED_PYTHON_VERSION; found $PYTHON_VERSION."

HOST_PLATFORM="${ANDROID_NDK_HOST:-}"
if [ -z "$HOST_PLATFORM" ]; then
    case "$(uname -s):$(uname -m)" in
        Linux:x86_64) HOST_PLATFORM="linux-x86_64" ;;
        Darwin:arm64) HOST_PLATFORM="darwin-arm64" ;;
        Darwin:x86_64) HOST_PLATFORM="darwin-x86_64" ;;
        MINGW*:x86_64|MSYS*:x86_64) HOST_PLATFORM="windows-x86_64" ;;
        *) fail "Unsupported NDK host platform; set ANDROID_NDK_HOST explicitly." ;;
    esac
fi
TOOLCHAIN_DIR="$NDK_PATH/toolchains/llvm/prebuilt/$HOST_PLATFORM"
[ -d "$TOOLCHAIN_DIR" ] || fail "NDK toolchain directory not found: $TOOLCHAIN_DIR"
export ANDROID_NDK_HOME="$NDK_PATH"
export ANDROID_NDK_ROOT="$NDK_PATH"
export ANDROID_NDK_HOST="$HOST_PLATFORM"

ensure_pinned_checkout() {
    repository_url="$1"
    checkout_path="$2"
    expected_commit="$3"

    if [ -e "$checkout_path" ]; then
        [ -d "$checkout_path/.git" ] \
            || fail "Refusing to overwrite a non-Git native dependency path: $checkout_path"
        actual_origin="$(git -C "$checkout_path" remote get-url origin)"
        [ "$actual_origin" = "$repository_url" ] \
            || fail "Unexpected origin at $checkout_path: $actual_origin"
        worktree_status="$(git -C "$checkout_path" status --porcelain --untracked-files=all)"
        [ -z "$worktree_status" ] \
            || fail "Native dependency checkout has local or untracked changes: $checkout_path"
    else
        mkdir -p "$(dirname "$checkout_path")"
        git clone --filter=blob:none --no-checkout "$repository_url" "$checkout_path"
    fi

    git -C "$checkout_path" fetch --depth 1 origin "$expected_commit"
    git -C "$checkout_path" checkout --detach "$expected_commit"
    actual_commit="$(git -C "$checkout_path" rev-parse HEAD)"
    [ "$actual_commit" = "$expected_commit" ] \
        || fail "Native dependency did not resolve to the pinned commit: $checkout_path"
}

AV1_JNI="$SOURCE_ROOT/libraries/decoder_av1/src/main/jni"
DAV1D_PATH="$AV1_JNI/dav1d"
CPU_FEATURES_PATH="$AV1_JNI/cpu_features"
MPEGH_PATH="$SOURCE_ROOT/libraries/decoder_mpegh/src/main/jni/libmpegh"

ensure_pinned_checkout "$DAV1D_URL" "$DAV1D_PATH" "$DAV1D_COMMIT"
ensure_pinned_checkout "$CPU_FEATURES_URL" "$CPU_FEATURES_PATH" "$CPU_FEATURES_COMMIT"
ensure_pinned_checkout "$MPEGH_URL" "$MPEGH_PATH" "$MPEGH_COMMIT"

copy_license_asset() {
    source_file="$1"
    target_file="$2"
    [ -s "$source_file" ] || fail "Pinned third-party license file is missing: $source_file"
    mkdir -p "$(dirname "$target_file")"
    if [ -e "$target_file" ]; then
        cmp -s "$source_file" "$target_file" \
            || fail "Existing third-party license asset differs from its pinned source: $target_file"
    else
        cp "$source_file" "$target_file"
    fi
}

copy_license_asset "$DAV1D_PATH/COPYING" "$SOURCE_ROOT/libraries/decoder_av1/src/main/assets/LICENSE-DAV1D.txt"
copy_license_asset "$CPU_FEATURES_PATH/LICENSE" "$SOURCE_ROOT/libraries/decoder_av1/src/main/assets/LICENSE-CPU_FEATURES.txt"
copy_license_asset "$MPEGH_PATH/LICENSE.txt" "$SOURCE_ROOT/libraries/decoder_mpegh/src/main/assets/LICENSE-FRAUNHOFER-MPEGH.txt"

DAV1D_OUTPUT="$AV1_JNI/nativelib"
DAV1D_MARKER="$DAV1D_OUTPUT/.nuvio-media3-dav1d-source-commit"
# The pinned upstream build_dav1d.sh starts by deleting nativelib. Keep the
# ownership marker outside that directory so interrupted builds can be retried
# without treating their partial output as an unknown/user-owned directory.
DAV1D_IN_PROGRESS_MARKER="$AV1_JNI/.nuvio-media3-dav1d-build-in-progress"

if [ -L "$DAV1D_IN_PROGRESS_MARKER" ]; then
    fail "Refusing to follow a symlink at the AV1 build-recovery marker."
fi
if [ -e "$DAV1D_IN_PROGRESS_MARKER" ]; then
    [ -f "$DAV1D_IN_PROGRESS_MARKER" ] \
        || fail "AV1 build-recovery marker is not a regular file."
    [ "$(cat "$DAV1D_IN_PROGRESS_MARKER")" = "$DAV1D_COMMIT" ] \
        || fail "AV1 partial-build recovery marker belongs to a different dav1d commit."
fi

if [ -L "$DAV1D_OUTPUT" ]; then
    fail "Refusing to remove a symlink at the AV1 nativelib output path."
fi
if [ -e "$DAV1D_OUTPUT" ]; then
    [ -d "$DAV1D_OUTPUT" ] \
        || fail "AV1 nativelib output path is not a directory."
    if [ -e "$DAV1D_MARKER" ] || [ -L "$DAV1D_MARKER" ]; then
        [ -f "$DAV1D_MARKER" ] && [ ! -L "$DAV1D_MARKER" ] \
            || fail "AV1 source ownership marker is not a regular file."
        [ "$(cat "$DAV1D_MARKER")" = "$DAV1D_COMMIT" ] \
            || fail "Existing AV1 native outputs belong to a different dav1d commit."
    elif [ -f "$DAV1D_IN_PROGRESS_MARKER" ]; then
        # The previous run started this exact pinned build but did not finish.
        # Its output is ours to discard and regenerate.
        :
    else
        fail "Refusing to overwrite unowned AV1 nativelib outputs."
    fi
    rm -rf "$DAV1D_OUTPUT"
fi

# A validated stale marker denotes an interrupted earlier attempt. Remove it
# before writing a fresh marker for the next invocation.
rm -f "$DAV1D_IN_PROGRESS_MARKER"

[ -x "$AV1_JNI/build_dav1d.sh" ] || [ -f "$AV1_JNI/build_dav1d.sh" ] \
    || fail "Media3 dav1d build script is missing."
printf '%s\n' "$DAV1D_COMMIT" > "$DAV1D_IN_PROGRESS_MARKER"
bash "$AV1_JNI/build_dav1d.sh" \
    "$SOURCE_ROOT/libraries/decoder_av1/src/main" "$NDK_PATH" "$HOST_PLATFORM"

for abi in armeabi-v7a arm64-v8a x86 x86_64; do
    [ -s "$DAV1D_OUTPUT/$abi/libdav1d.a" ] \
        || fail "AV1 static library is missing for $abi."
done
printf '%s\n' "$DAV1D_COMMIT" > "$DAV1D_MARKER"
rm -f "$DAV1D_IN_PROGRESS_MARKER"

REPORT_DIR="$SOURCE_ROOT/build/reports"
mkdir -p "$REPORT_DIR"
REPORT="$REPORT_DIR/media3-native-dependencies.txt"
{
    printf 'media3_source_commit=%s\n' "$ACTUAL_MEDIA3_COMMIT"
    printf 'dav1d_version=%s\n' "$DAV1D_VERSION"
    printf 'dav1d_commit=%s\n' "$DAV1D_COMMIT"
    printf 'cpu_features_commit=%s\n' "$CPU_FEATURES_COMMIT"
    printf 'mpeghdec_commit=%s\n' "$MPEGH_COMMIT"
    printf 'dav1d_license_asset=%s\n' 'assets/LICENSE-DAV1D.txt'
    printf 'cpu_features_license_asset=%s\n' 'assets/LICENSE-CPU_FEATURES.txt'
    printf 'mpegh_license_asset=%s\n' 'assets/LICENSE-FRAUNHOFER-MPEGH.txt'
    printf 'ndk_version=%s\n' "$NDK_VERSION"
    printf 'cmake_version=%s\n' "$CMAKE_VERSION"
    printf 'meson_version=%s\n' "$MESON_VERSION"
    printf 'ninja_version=%s\n' "$NINJA_VERSION"
    printf 'nasm_version=%s\n' "$NASM_VERSION"
    printf 'python_version=%s\n' "$PYTHON_VERSION"
    printf 'ndk_host=%s\n' "$HOST_PLATFORM"
    printf 'av1_abis=armeabi-v7a,arm64-v8a,x86,x86_64\n'
    for abi in armeabi-v7a arm64-v8a x86 x86_64; do
        printf 'dav1d_static_%s_sha256=%s\n' "$abi" "$(sha256sum "$DAV1D_OUTPUT/$abi/libdav1d.a" | awk '{ print $1 }')"
    done
} > "$REPORT"

printf 'PASS: AV1 and MPEG-H source inputs are pinned and AV1 native libraries exist for four ABIs.\n'
printf 'FFmpeg native build is a separate step: sh tools/media3/build-ffmpeg-9.1.sh %s\n' "$SOURCE_ROOT"
printf 'Report: %s\n' "$REPORT"
