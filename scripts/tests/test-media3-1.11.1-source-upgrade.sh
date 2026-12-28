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

grep -Fq '0030-media3-bidi-utils-rtl-locale-span-preservation.patch' "$REPO_ROOT/tools/media3/apply-patches.sh" \
    || { printf 'FAIL: the Media3 BidiUtils backport is not in the ordered patch series.\n' >&2; exit 1; }
grep -Fq 'BidiFormatter.getInstance(/* rtlContext= */ false)' "$PATCH_DIR/0030-media3-bidi-utils-rtl-locale-span-preservation.patch" \
    || { printf 'FAIL: the RTL-safe formatter context fix is missing.\n' >&2; exit 1; }
grep -Fq 'wrapText_rtlDefaultLocaleAndExplicitDirectionalControls_forcesLtrContextAndPreservesSpans' "$PATCH_DIR/0030-media3-bidi-utils-rtl-locale-span-preservation.patch" \
    || { printf 'FAIL: the RTL locale/span regression coverage is missing.\n' >&2; exit 1; }

grep -Fq '0031-exoplayer-progressive-retry-position.patch' "$REPO_ROOT/tools/media3/apply-patches.sh" \
    || { printf 'FAIL: progressive retry fix missing from ordered patches.\n' >&2; exit 1; }
grep -Fq 'else if (inputInitialized' "$PATCH_DIR/0031-exoplayer-progressive-retry-position.patch" \
    || { printf 'FAIL: progressive retry must require current load initialization.\n' >&2; exit 1; }
grep -Fq 'seekToUs_outsideBufferAndFirstOpenFails_retriesLoadFromSeekPosition' "$PATCH_DIR/0031-exoplayer-progressive-retry-position.patch" \
    || { printf 'FAIL: progressive seek retry test missing.\n' >&2; exit 1; }
grep -Fq 'continueLoading_openFailsAfterExtractorRequestedSeek_retriesLoadFromRequestedPosition' "$PATCH_DIR/0031-exoplayer-progressive-retry-position.patch" \
    || { printf 'FAIL: progressive reopen retry test missing.\n' >&2; exit 1; }

printf 'PASS: all Media3 1.11.1 patch files parse as valid unified diffs.\n'

sh "$SCRIPT_DIR/test-media3-aar-provenance.sh"
sh "$SCRIPT_DIR/test-media3-ffmpeg-9.1-source-upgrade.sh"
sh "$SCRIPT_DIR/test-media3-mp4-prefetch-patch.sh"
sh "$SCRIPT_DIR/test-media3-build-pipeline-contract.sh"

printf 'PASS: static Media3 1.11.1 source-upgrade contracts. No Gradle task or build was run.\n'
