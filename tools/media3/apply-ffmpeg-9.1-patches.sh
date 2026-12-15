#!/bin/sh
set -eu

if [ "$#" -lt 1 ]; then
    printf 'Usage: %s PATH_TO_PINNED_FFMPEG_9.1_CHECKOUT\n' "$0" >&2
    exit 2
fi
FFMPEG_DIR="$(CDPATH= cd -- "$1" && pwd)"
SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
PATCH_DIR="$SCRIPT_DIR/ffmpeg-patches/9.1"
TRUEHD_PATCH="$PATCH_DIR/0001-truehd-tail-padding.patch"
CHANNEL_COUNT_PATCH="$PATCH_DIR/0002-delayed-frame-channel-count.patch"
EXPECTED_COMMIT="6a99270c64693cc15df80e2fc8ce6b1628a954b5"
EXPECTED_VERSION="9.1"
GIT_DIR="$(git -C "$FFMPEG_DIR" rev-parse --absolute-git-dir 2>/dev/null)" || {
    printf 'FAIL: FFmpeg source path is not a Git checkout.\n' >&2
    exit 1
}
STATE_FILE="$GIT_DIR/nuvio-ffmpeg-9.1-patch-state"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

sha256_file() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" | awk '{ print $1 }'
    elif command -v shasum >/dev/null 2>&1; then
        shasum -a 256 "$1" | awk '{ print $1 }'
    else
        fail "sha256sum or shasum is required to verify FFmpeg patches."
    fi
}

sha256_stream() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum | awk '{ print $1 }'
    elif command -v shasum >/dev/null 2>&1; then
        shasum -a 256 | awk '{ print $1 }'
    else
        fail "sha256sum or shasum is required to verify FFmpeg source diffs."
    fi
}

for file in "$TRUEHD_PATCH" "$CHANNEL_COUNT_PATCH"; do
    [ -s "$file" ] || fail "Required FFmpeg 9.1 source patch is missing: $file"
    git apply --numstat "$file" >/dev/null || fail "Malformed FFmpeg patch: $file"
done

ACTUAL_COMMIT="$(git -C "$FFMPEG_DIR" rev-parse HEAD)"
[ "$ACTUAL_COMMIT" = "$EXPECTED_COMMIT" ] || fail "Expected FFmpeg 9.1 source $EXPECTED_COMMIT; found $ACTUAL_COMMIT."
[ -f "$FFMPEG_DIR/RELEASE" ] || fail "FFmpeg RELEASE file is missing."
ACTUAL_VERSION="$(tr -d '\r\n' < "$FFMPEG_DIR/RELEASE")"
[ "$ACTUAL_VERSION" = "$EXPECTED_VERSION" ] || fail "Expected FFmpeg release $EXPECTED_VERSION; found $ACTUAL_VERSION."

grep -Eq '^#define LIBAVCODEC_VERSION_MAJOR[[:space:]]+63
TRUEHD_PATCH_SHA="$(sha256_file "$TRUEHD_PATCH")"
CHANNEL_COUNT_PATCH_SHA="$(sha256_file "$CHANNEL_COUNT_PATCH")"
REFERENCE_FILE="$FFMPEG_DIR/tests/ref/fate/truehd-matroska-tail"

expected_paths() {
    printf '%s\n' "libavcodec/decode.c" "libavcodec/mlpdec.c" "tests/fate/truehd.mak" "tests/ref/fate/truehd-matroska-tail"
}

verify_patched_tree() {
    status="$(git -C "$FFMPEG_DIR" status --porcelain --untracked-files=all -- . ':(exclude)android-libs' ':(exclude)android-libs/**')"
    status_paths="$(printf '%s\n' "$status" | sed '/^$/d; s/^..//')"
    line_count="$(printf '%s\n' "$status_paths" | sed '/^$/d' | wc -l | tr -d ' ')"
    [ "$line_count" -eq 4 ] || fail "Patched FFmpeg tree contains unexpected changes."
    expected_paths | while IFS= read -r path; do
        printf '%s\n' "$status_paths" | grep -Fxq "$path" || fail "Missing or unexpected patch path: $path"
    done
    git -C "$FFMPEG_DIR" apply --reverse --check "$TRUEHD_PATCH" || fail "TrueHD patch is not applied cleanly."
    git -C "$FFMPEG_DIR" apply --reverse --check "$CHANNEL_COUNT_PATCH" || fail "Channel-count patch is not applied cleanly."
    [ -s "$REFERENCE_FILE" ] || fail "TrueHD FATE reference is missing."
    grep -Fq '#sample_rate 0: 48000' "$REFERENCE_FILE" || fail "TrueHD FATE reference lost its sample-rate assertion."
    grep -Fq '0,        800,        800,       33,       66, 0xf52f1ddc' "$REFERENCE_FILE" || fail "TrueHD FATE reference is not exact."
    tracked_diff_sha="$(git -C "$FFMPEG_DIR" diff --binary HEAD -- libavcodec/decode.c libavcodec/mlpdec.c tests/fate/truehd.mak | sha256_stream)"
    reference_sha="$(sha256_file "$REFERENCE_FILE")"
    grep -Fxq "source_commit=$EXPECTED_COMMIT" "$STATE_FILE" || fail "Patch state belongs to another source commit."
    grep -Fxq "truehd_patch_sha256=$TRUEHD_PATCH_SHA" "$STATE_FILE" || fail "TrueHD patch file changed after application."
    grep -Fxq "channel_count_patch_sha256=$CHANNEL_COUNT_PATCH_SHA" "$STATE_FILE" || fail "Channel-count patch file changed after application."
    grep -Fxq "tracked_diff_sha256=$tracked_diff_sha" "$STATE_FILE" || fail "Patched source differs from recorded output."
    grep -Fxq "truehd_fate_reference_sha256=$reference_sha" "$STATE_FILE" || fail "TrueHD FATE reference differs from recorded output."
}

if [ -f "$STATE_FILE" ]; then
    verify_patched_tree
else
    [ ! -e "$STATE_FILE" ] || fail "Patch-state path exists but is not a regular file."
    status="$(git -C "$FFMPEG_DIR" status --porcelain --untracked-files=all -- . ':(exclude)android-libs' ':(exclude)android-libs/**')"
    [ -z "$status" ] || fail "Refusing to apply FFmpeg patches over existing source changes."
    git -C "$FFMPEG_DIR" apply --check "$TRUEHD_PATCH" || fail "TrueHD patch does not apply to pinned FFmpeg 9.1."
    git -C "$FFMPEG_DIR" apply --check "$CHANNEL_COUNT_PATCH" || fail "Channel-count patch does not apply to pinned FFmpeg 9.1."
    git -C "$FFMPEG_DIR" apply "$TRUEHD_PATCH"
    git -C "$FFMPEG_DIR" apply "$CHANNEL_COUNT_PATCH"
    status="$(git -C "$FFMPEG_DIR" status --porcelain --untracked-files=all -- . ':(exclude)android-libs' ':(exclude)android-libs/**')"
    status_paths="$(printf '%s\n' "$status" | sed '/^$/d; s/^..//')"
    line_count="$(printf '%s\n' "$status_paths" | sed '/^$/d' | wc -l | tr -d ' ')"
    [ "$line_count" -eq 4 ] || fail "Patch application did not produce the four expected source/test paths."
    expected_paths | while IFS= read -r path; do
        printf '%s\n' "$status_paths" | grep -Fxq "$path" || fail "Patch application did not produce: $path"
    done
    [ -s "$REFERENCE_FILE" ] || fail "TrueHD FATE reference was not created."
    grep -Fq '#sample_rate 0: 48000' "$REFERENCE_FILE" || fail "TrueHD FATE reference lost its sample-rate assertion."
    grep -Fq '0,        800,        800,       33,       66, 0xf52f1ddc' "$REFERENCE_FILE" || fail "TrueHD FATE reference is incorrect."
    tracked_diff_sha="$(git -C "$FFMPEG_DIR" diff --binary HEAD -- libavcodec/decode.c libavcodec/mlpdec.c tests/fate/truehd.mak | sha256_stream)"
    reference_sha="$(sha256_file "$REFERENCE_FILE")"
    temp_state="$(mktemp "$GIT_DIR/nuvio-ffmpeg-9.1-patch-state.XXXXXX")"
    {
        printf 'source_commit=%s\n' "$EXPECTED_COMMIT"
        printf 'truehd_patch_sha256=%s\n' "$TRUEHD_PATCH_SHA"
        printf 'channel_count_patch_sha256=%s\n' "$CHANNEL_COUNT_PATCH_SHA"
        printf 'tracked_diff_sha256=%s\n' "$tracked_diff_sha"
        printf 'truehd_fate_reference_sha256=%s\n' "$reference_sha"
    } > "$temp_state"
    mv "$temp_state" "$STATE_FILE"
fi

printf 'PASS: FFmpeg 9.1 decoder patches are applied and provenance-checked.\n'
 "$FFMPEG_DIR/libavcodec/version_major.h" \
    || fail "Pinned FFmpeg 9.1 source does not expose libavcodec ABI major 63."
grep -Eq '^#define LIBAVUTIL_VERSION_MAJOR[[:space:]]+61
TRUEHD_PATCH_SHA="$(sha256_file "$TRUEHD_PATCH")"
CHANNEL_COUNT_PATCH_SHA="$(sha256_file "$CHANNEL_COUNT_PATCH")"
REFERENCE_FILE="$FFMPEG_DIR/tests/ref/fate/truehd-matroska-tail"

expected_paths() {
    printf '%s\n' "libavcodec/decode.c" "libavcodec/mlpdec.c" "tests/fate/truehd.mak" "tests/ref/fate/truehd-matroska-tail"
}

verify_patched_tree() {
    status="$(git -C "$FFMPEG_DIR" status --porcelain --untracked-files=all -- . ':(exclude)android-libs' ':(exclude)android-libs/**')"
    status_paths="$(printf '%s\n' "$status" | sed '/^$/d; s/^..//')"
    line_count="$(printf '%s\n' "$status_paths" | sed '/^$/d' | wc -l | tr -d ' ')"
    [ "$line_count" -eq 4 ] || fail "Patched FFmpeg tree contains unexpected changes."
    expected_paths | while IFS= read -r path; do
        printf '%s\n' "$status_paths" | grep -Fxq "$path" || fail "Missing or unexpected patch path: $path"
    done
    git -C "$FFMPEG_DIR" apply --reverse --check "$TRUEHD_PATCH" || fail "TrueHD patch is not applied cleanly."
    git -C "$FFMPEG_DIR" apply --reverse --check "$CHANNEL_COUNT_PATCH" || fail "Channel-count patch is not applied cleanly."
    [ -s "$REFERENCE_FILE" ] || fail "TrueHD FATE reference is missing."
    grep -Fq '#sample_rate 0: 48000' "$REFERENCE_FILE" || fail "TrueHD FATE reference lost its sample-rate assertion."
    grep -Fq '0,        800,        800,       33,       66, 0xf52f1ddc' "$REFERENCE_FILE" || fail "TrueHD FATE reference is not exact."
    tracked_diff_sha="$(git -C "$FFMPEG_DIR" diff --binary HEAD -- libavcodec/decode.c libavcodec/mlpdec.c tests/fate/truehd.mak | sha256_stream)"
    reference_sha="$(sha256_file "$REFERENCE_FILE")"
    grep -Fxq "source_commit=$EXPECTED_COMMIT" "$STATE_FILE" || fail "Patch state belongs to another source commit."
    grep -Fxq "truehd_patch_sha256=$TRUEHD_PATCH_SHA" "$STATE_FILE" || fail "TrueHD patch file changed after application."
    grep -Fxq "channel_count_patch_sha256=$CHANNEL_COUNT_PATCH_SHA" "$STATE_FILE" || fail "Channel-count patch file changed after application."
    grep -Fxq "tracked_diff_sha256=$tracked_diff_sha" "$STATE_FILE" || fail "Patched source differs from recorded output."
    grep -Fxq "truehd_fate_reference_sha256=$reference_sha" "$STATE_FILE" || fail "TrueHD FATE reference differs from recorded output."
}

if [ -f "$STATE_FILE" ]; then
    verify_patched_tree
else
    [ ! -e "$STATE_FILE" ] || fail "Patch-state path exists but is not a regular file."
    status="$(git -C "$FFMPEG_DIR" status --porcelain --untracked-files=all -- . ':(exclude)android-libs' ':(exclude)android-libs/**')"
    [ -z "$status" ] || fail "Refusing to apply FFmpeg patches over existing source changes."
    git -C "$FFMPEG_DIR" apply --check "$TRUEHD_PATCH" || fail "TrueHD patch does not apply to pinned FFmpeg 9.1."
    git -C "$FFMPEG_DIR" apply --check "$CHANNEL_COUNT_PATCH" || fail "Channel-count patch does not apply to pinned FFmpeg 9.1."
    git -C "$FFMPEG_DIR" apply "$TRUEHD_PATCH"
    git -C "$FFMPEG_DIR" apply "$CHANNEL_COUNT_PATCH"
    status="$(git -C "$FFMPEG_DIR" status --porcelain --untracked-files=all -- . ':(exclude)android-libs' ':(exclude)android-libs/**')"
    status_paths="$(printf '%s\n' "$status" | sed '/^$/d; s/^..//')"
    line_count="$(printf '%s\n' "$status_paths" | sed '/^$/d' | wc -l | tr -d ' ')"
    [ "$line_count" -eq 4 ] || fail "Patch application did not produce the four expected source/test paths."
    expected_paths | while IFS= read -r path; do
        printf '%s\n' "$status_paths" | grep -Fxq "$path" || fail "Patch application did not produce: $path"
    done
    [ -s "$REFERENCE_FILE" ] || fail "TrueHD FATE reference was not created."
    grep -Fq '#sample_rate 0: 48000' "$REFERENCE_FILE" || fail "TrueHD FATE reference lost its sample-rate assertion."
    grep -Fq '0,        800,        800,       33,       66, 0xf52f1ddc' "$REFERENCE_FILE" || fail "TrueHD FATE reference is incorrect."
    tracked_diff_sha="$(git -C "$FFMPEG_DIR" diff --binary HEAD -- libavcodec/decode.c libavcodec/mlpdec.c tests/fate/truehd.mak | sha256_stream)"
    reference_sha="$(sha256_file "$REFERENCE_FILE")"
    temp_state="$(mktemp "$GIT_DIR/nuvio-ffmpeg-9.1-patch-state.XXXXXX")"
    {
        printf 'source_commit=%s\n' "$EXPECTED_COMMIT"
        printf 'truehd_patch_sha256=%s\n' "$TRUEHD_PATCH_SHA"
        printf 'channel_count_patch_sha256=%s\n' "$CHANNEL_COUNT_PATCH_SHA"
        printf 'tracked_diff_sha256=%s\n' "$tracked_diff_sha"
        printf 'truehd_fate_reference_sha256=%s\n' "$reference_sha"
    } > "$temp_state"
    mv "$temp_state" "$STATE_FILE"
fi

printf 'PASS: FFmpeg 9.1 decoder patches are applied and provenance-checked.\n'
 "$FFMPEG_DIR/libavutil/version.h" \
    || fail "Pinned FFmpeg 9.1 source does not expose libavutil ABI major 61."
grep -Eq '^#define LIBSWRESAMPLE_VERSION_MAJOR[[:space:]]+7
TRUEHD_PATCH_SHA="$(sha256_file "$TRUEHD_PATCH")"
CHANNEL_COUNT_PATCH_SHA="$(sha256_file "$CHANNEL_COUNT_PATCH")"
REFERENCE_FILE="$FFMPEG_DIR/tests/ref/fate/truehd-matroska-tail"

expected_paths() {
    printf '%s\n' "libavcodec/decode.c" "libavcodec/mlpdec.c" "tests/fate/truehd.mak" "tests/ref/fate/truehd-matroska-tail"
}

verify_patched_tree() {
    status="$(git -C "$FFMPEG_DIR" status --porcelain --untracked-files=all -- . ':(exclude)android-libs' ':(exclude)android-libs/**')"
    status_paths="$(printf '%s\n' "$status" | sed '/^$/d; s/^..//')"
    line_count="$(printf '%s\n' "$status_paths" | sed '/^$/d' | wc -l | tr -d ' ')"
    [ "$line_count" -eq 4 ] || fail "Patched FFmpeg tree contains unexpected changes."
    expected_paths | while IFS= read -r path; do
        printf '%s\n' "$status_paths" | grep -Fxq "$path" || fail "Missing or unexpected patch path: $path"
    done
    git -C "$FFMPEG_DIR" apply --reverse --check "$TRUEHD_PATCH" || fail "TrueHD patch is not applied cleanly."
    git -C "$FFMPEG_DIR" apply --reverse --check "$CHANNEL_COUNT_PATCH" || fail "Channel-count patch is not applied cleanly."
    [ -s "$REFERENCE_FILE" ] || fail "TrueHD FATE reference is missing."
    grep -Fq '#sample_rate 0: 48000' "$REFERENCE_FILE" || fail "TrueHD FATE reference lost its sample-rate assertion."
    grep -Fq '0,        800,        800,       33,       66, 0xf52f1ddc' "$REFERENCE_FILE" || fail "TrueHD FATE reference is not exact."
    tracked_diff_sha="$(git -C "$FFMPEG_DIR" diff --binary HEAD -- libavcodec/decode.c libavcodec/mlpdec.c tests/fate/truehd.mak | sha256_stream)"
    reference_sha="$(sha256_file "$REFERENCE_FILE")"
    grep -Fxq "source_commit=$EXPECTED_COMMIT" "$STATE_FILE" || fail "Patch state belongs to another source commit."
    grep -Fxq "truehd_patch_sha256=$TRUEHD_PATCH_SHA" "$STATE_FILE" || fail "TrueHD patch file changed after application."
    grep -Fxq "channel_count_patch_sha256=$CHANNEL_COUNT_PATCH_SHA" "$STATE_FILE" || fail "Channel-count patch file changed after application."
    grep -Fxq "tracked_diff_sha256=$tracked_diff_sha" "$STATE_FILE" || fail "Patched source differs from recorded output."
    grep -Fxq "truehd_fate_reference_sha256=$reference_sha" "$STATE_FILE" || fail "TrueHD FATE reference differs from recorded output."
}

if [ -f "$STATE_FILE" ]; then
    verify_patched_tree
else
    [ ! -e "$STATE_FILE" ] || fail "Patch-state path exists but is not a regular file."
    status="$(git -C "$FFMPEG_DIR" status --porcelain --untracked-files=all -- . ':(exclude)android-libs' ':(exclude)android-libs/**')"
    [ -z "$status" ] || fail "Refusing to apply FFmpeg patches over existing source changes."
    git -C "$FFMPEG_DIR" apply --check "$TRUEHD_PATCH" || fail "TrueHD patch does not apply to pinned FFmpeg 9.1."
    git -C "$FFMPEG_DIR" apply --check "$CHANNEL_COUNT_PATCH" || fail "Channel-count patch does not apply to pinned FFmpeg 9.1."
    git -C "$FFMPEG_DIR" apply "$TRUEHD_PATCH"
    git -C "$FFMPEG_DIR" apply "$CHANNEL_COUNT_PATCH"
    status="$(git -C "$FFMPEG_DIR" status --porcelain --untracked-files=all -- . ':(exclude)android-libs' ':(exclude)android-libs/**')"
    status_paths="$(printf '%s\n' "$status" | sed '/^$/d; s/^..//')"
    line_count="$(printf '%s\n' "$status_paths" | sed '/^$/d' | wc -l | tr -d ' ')"
    [ "$line_count" -eq 4 ] || fail "Patch application did not produce the four expected source/test paths."
    expected_paths | while IFS= read -r path; do
        printf '%s\n' "$status_paths" | grep -Fxq "$path" || fail "Patch application did not produce: $path"
    done
    [ -s "$REFERENCE_FILE" ] || fail "TrueHD FATE reference was not created."
    grep -Fq '#sample_rate 0: 48000' "$REFERENCE_FILE" || fail "TrueHD FATE reference lost its sample-rate assertion."
    grep -Fq '0,        800,        800,       33,       66, 0xf52f1ddc' "$REFERENCE_FILE" || fail "TrueHD FATE reference is incorrect."
    tracked_diff_sha="$(git -C "$FFMPEG_DIR" diff --binary HEAD -- libavcodec/decode.c libavcodec/mlpdec.c tests/fate/truehd.mak | sha256_stream)"
    reference_sha="$(sha256_file "$REFERENCE_FILE")"
    temp_state="$(mktemp "$GIT_DIR/nuvio-ffmpeg-9.1-patch-state.XXXXXX")"
    {
        printf 'source_commit=%s\n' "$EXPECTED_COMMIT"
        printf 'truehd_patch_sha256=%s\n' "$TRUEHD_PATCH_SHA"
        printf 'channel_count_patch_sha256=%s\n' "$CHANNEL_COUNT_PATCH_SHA"
        printf 'tracked_diff_sha256=%s\n' "$tracked_diff_sha"
        printf 'truehd_fate_reference_sha256=%s\n' "$reference_sha"
    } > "$temp_state"
    mv "$temp_state" "$STATE_FILE"
fi

printf 'PASS: FFmpeg 9.1 decoder patches are applied and provenance-checked.\n'
 "$FFMPEG_DIR/libswresample/version_major.h" \
    || fail "Pinned FFmpeg 9.1 source does not expose libswresample ABI major 7."

TRUEHD_PATCH_SHA="$(sha256_file "$TRUEHD_PATCH")"
CHANNEL_COUNT_PATCH_SHA="$(sha256_file "$CHANNEL_COUNT_PATCH")"
REFERENCE_FILE="$FFMPEG_DIR/tests/ref/fate/truehd-matroska-tail"

expected_paths() {
    printf '%s\n' "libavcodec/decode.c" "libavcodec/mlpdec.c" "tests/fate/truehd.mak" "tests/ref/fate/truehd-matroska-tail"
}

verify_patched_tree() {
    status="$(git -C "$FFMPEG_DIR" status --porcelain --untracked-files=all -- . ':(exclude)android-libs' ':(exclude)android-libs/**')"
    status_paths="$(printf '%s\n' "$status" | sed '/^$/d; s/^..//')"
    line_count="$(printf '%s\n' "$status_paths" | sed '/^$/d' | wc -l | tr -d ' ')"
    [ "$line_count" -eq 4 ] || fail "Patched FFmpeg tree contains unexpected changes."
    expected_paths | while IFS= read -r path; do
        printf '%s\n' "$status_paths" | grep -Fxq "$path" || fail "Missing or unexpected patch path: $path"
    done
    git -C "$FFMPEG_DIR" apply --reverse --check "$TRUEHD_PATCH" || fail "TrueHD patch is not applied cleanly."
    git -C "$FFMPEG_DIR" apply --reverse --check "$CHANNEL_COUNT_PATCH" || fail "Channel-count patch is not applied cleanly."
    [ -s "$REFERENCE_FILE" ] || fail "TrueHD FATE reference is missing."
    grep -Fq '#sample_rate 0: 48000' "$REFERENCE_FILE" || fail "TrueHD FATE reference lost its sample-rate assertion."
    grep -Fq '0,        800,        800,       33,       66, 0xf52f1ddc' "$REFERENCE_FILE" || fail "TrueHD FATE reference is not exact."
    tracked_diff_sha="$(git -C "$FFMPEG_DIR" diff --binary HEAD -- libavcodec/decode.c libavcodec/mlpdec.c tests/fate/truehd.mak | sha256_stream)"
    reference_sha="$(sha256_file "$REFERENCE_FILE")"
    grep -Fxq "source_commit=$EXPECTED_COMMIT" "$STATE_FILE" || fail "Patch state belongs to another source commit."
    grep -Fxq "truehd_patch_sha256=$TRUEHD_PATCH_SHA" "$STATE_FILE" || fail "TrueHD patch file changed after application."
    grep -Fxq "channel_count_patch_sha256=$CHANNEL_COUNT_PATCH_SHA" "$STATE_FILE" || fail "Channel-count patch file changed after application."
    grep -Fxq "tracked_diff_sha256=$tracked_diff_sha" "$STATE_FILE" || fail "Patched source differs from recorded output."
    grep -Fxq "truehd_fate_reference_sha256=$reference_sha" "$STATE_FILE" || fail "TrueHD FATE reference differs from recorded output."
}

if [ -f "$STATE_FILE" ]; then
    verify_patched_tree
else
    [ ! -e "$STATE_FILE" ] || fail "Patch-state path exists but is not a regular file."
    status="$(git -C "$FFMPEG_DIR" status --porcelain --untracked-files=all -- . ':(exclude)android-libs' ':(exclude)android-libs/**')"
    [ -z "$status" ] || fail "Refusing to apply FFmpeg patches over existing source changes."
    git -C "$FFMPEG_DIR" apply --check "$TRUEHD_PATCH" || fail "TrueHD patch does not apply to pinned FFmpeg 9.1."
    git -C "$FFMPEG_DIR" apply --check "$CHANNEL_COUNT_PATCH" || fail "Channel-count patch does not apply to pinned FFmpeg 9.1."
    git -C "$FFMPEG_DIR" apply "$TRUEHD_PATCH"
    git -C "$FFMPEG_DIR" apply "$CHANNEL_COUNT_PATCH"
    status="$(git -C "$FFMPEG_DIR" status --porcelain --untracked-files=all -- . ':(exclude)android-libs' ':(exclude)android-libs/**')"
    status_paths="$(printf '%s\n' "$status" | sed '/^$/d; s/^..//')"
    line_count="$(printf '%s\n' "$status_paths" | sed '/^$/d' | wc -l | tr -d ' ')"
    [ "$line_count" -eq 4 ] || fail "Patch application did not produce the four expected source/test paths."
    expected_paths | while IFS= read -r path; do
        printf '%s\n' "$status_paths" | grep -Fxq "$path" || fail "Patch application did not produce: $path"
    done
    [ -s "$REFERENCE_FILE" ] || fail "TrueHD FATE reference was not created."
    grep -Fq '#sample_rate 0: 48000' "$REFERENCE_FILE" || fail "TrueHD FATE reference lost its sample-rate assertion."
    grep -Fq '0,        800,        800,       33,       66, 0xf52f1ddc' "$REFERENCE_FILE" || fail "TrueHD FATE reference is incorrect."
    tracked_diff_sha="$(git -C "$FFMPEG_DIR" diff --binary HEAD -- libavcodec/decode.c libavcodec/mlpdec.c tests/fate/truehd.mak | sha256_stream)"
    reference_sha="$(sha256_file "$REFERENCE_FILE")"
    temp_state="$(mktemp "$GIT_DIR/nuvio-ffmpeg-9.1-patch-state.XXXXXX")"
    {
        printf 'source_commit=%s\n' "$EXPECTED_COMMIT"
        printf 'truehd_patch_sha256=%s\n' "$TRUEHD_PATCH_SHA"
        printf 'channel_count_patch_sha256=%s\n' "$CHANNEL_COUNT_PATCH_SHA"
        printf 'tracked_diff_sha256=%s\n' "$tracked_diff_sha"
        printf 'truehd_fate_reference_sha256=%s\n' "$reference_sha"
    } > "$temp_state"
    mv "$temp_state" "$STATE_FILE"
fi

printf 'PASS: FFmpeg 9.1 decoder patches are applied and provenance-checked.\n'
