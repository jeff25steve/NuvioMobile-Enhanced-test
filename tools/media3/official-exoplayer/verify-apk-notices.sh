#!/bin/bash
set -euo pipefail

root="$(CDPATH= cd -- "$(dirname -- "$0")/../../.." && pwd)"
source_dir="$root/tools/media3/official-exoplayer"
asset_dir="$root/androidApp/src/main/assets/licenses"
[[ "$#" -gt 0 ]]
bash "$source_dir/verify-attribution.sh"
cmp -s "$source_dir/LICENSE" "$asset_dir/media3-exoplayer.txt"
sed 's|\[LICENSE\](LICENSE)|[Apache License](media3-exoplayer.txt)|' "$source_dir/NOTICE.md" | cmp -s - "$asset_dir/media3-exoplayer_NOTICE.md"

for apk in "$@"; do
    [[ -f "$apk" && ! -L "$apk" ]]
    for name in media3-exoplayer.txt media3-exoplayer_NOTICE.md; do
        entry="assets/licenses/$name"
        count="$(unzip -Z1 "$apk" | awk -v expected="$entry" '$0 == expected { n++ } END { print n+0 }')"
        [[ "$count" == 1 ]]
        cmp -s "$asset_dir/$name" <(unzip -p "$apk" "$entry")
    done
    printf 'PASS: exact official ExoPlayer license and modification notice packaged: %s\n' "$apk"
done
