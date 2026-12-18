#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_ROOT="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
PATCH_DIR="$REPO_ROOT/tools/media3/patches/1.11.1"

# Parse every unified diff before any source checkout/build starts. This catches malformed
# hunk framing and line-count errors independently of whether a patch happens to apply.
for patch in "$PATCH_DIR"/*.patch; do
    if ! git apply --numstat "$patch" >/dev/null 2>&1; then
        printf 'FAIL: malformed Media3 source patch: %s\n' "$(basename -- "$patch")" >&2
        exit 1
    fi
done

grep -Fq '0029-image-playback-not-ending-timeout.patch' "$REPO_ROOT/tools/media3/apply-patches.sh" \
    || { printf 'FAIL: the image-playback detector fix is not in the ordered patch series.\n' >&2; exit 1; }
grep -Fq '.setStuckPlayingNotEndingTimeoutMs(Integer.MAX_VALUE)' "$PATCH_DIR/0029-image-playback-not-ending-timeout.patch" \
    || { printf 'FAIL: the test-only not-ending timeout override is missing.\n' >&2; exit 1; }

printf 'PASS: all Media3 1.11.1 patch files parse as valid unified diffs.\n'

sh "$SCRIPT_DIR/test-media3-aar-provenance.sh"
sh "$SCRIPT_DIR/test-media3-ffmpeg-9.1-source-upgrade.sh"
sh "$SCRIPT_DIR/test-media3-mp4-prefetch-patch.sh"
sh "$SCRIPT_DIR/test-media3-build-pipeline-contract.sh"

printf 'PASS: static Media3 1.11.1 source-upgrade contracts. No Gradle task or build was run.\n'
