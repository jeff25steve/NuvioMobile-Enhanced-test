#!/bin/bash
set -euo pipefail
root="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd -P)"
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
source_dir="$temp/source"
upstream="$temp/upstream"
mkdir -p "$source_dir" "$upstream"
cp "$root"/{verify-attribution.sh,LICENSE,NOTICE.md} "$source_dir/"
cp "$root/LICENSE" "$upstream/LICENSE"
check() { bash "$source_dir/verify-attribution.sh" "$upstream" >/dev/null; }
reject() { if check; then echo 'FAIL: admitted invalid attribution' >&2; exit 1; fi; }
check
printf '\nmodified\n' >> "$source_dir/LICENSE"
cp "$source_dir/LICENSE" "$upstream/LICENSE"
reject
cp "$root/LICENSE" "$source_dir/LICENSE"
reject
cp "$root/LICENSE" "$upstream/LICENSE"
printf '\nmodified\n' >> "$source_dir/NOTICE.md"
reject
cp "$root/NOTICE.md" "$source_dir/NOTICE.md"
rm "$source_dir/LICENSE"
ln -s "$upstream/LICENSE" "$source_dir/LICENSE"
reject
rm "$source_dir/LICENSE"
cp "$root/LICENSE" "$source_dir/LICENSE"
check
echo 'PASS: exact attribution rejects altered copies, foreign upstream, altered notice and symlink'
