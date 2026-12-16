#!/bin/sh
set -eu

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

[ "$#" -eq 2 ] || fail "Usage: $0 MEDIA3_SOURCE_ROOT MODULE"
SOURCE_ROOT="$1"
module="$2"

case "$module" in
    common|extractor|exoplayer|ui|decoder_av1|decoder_ffmpeg|decoder_mpegh)
        ;;
    *)
        fail "Unknown Media3 AAR module: $module"
        ;;
esac

aar_dir="$SOURCE_ROOT/libraries/$module/buildout/outputs/aar"
[ -d "$aar_dir" ] || fail "AAR output directory is missing for $module: $aar_dir"
printf '%s\n' "$aar_dir"
