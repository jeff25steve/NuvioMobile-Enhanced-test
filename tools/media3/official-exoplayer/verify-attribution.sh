#!/bin/bash
set -euo pipefail

root="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd -P)"
license_sha=cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30
source_notice_sha=2cde498111319a8fd97c30c11bd9cb1b607c8207d472a782055c90012b5e802f
require_exact() {
    local file="$1" expected="$2"
    [[ -f "$file" && ! -L "$file" && "$(realpath -e "$file")" == "$file" ]]
    [[ "$(sha256sum "$file" | awk '{print $1}')" == "$expected" ]]
}
[[ "$#" -le 1 ]]
require_exact "$root/LICENSE" "$license_sha"
require_exact "$root/NOTICE.md" "$source_notice_sha"
if [[ "$#" == 1 ]]; then
    upstream="$(realpath -e "$1")/LICENSE"
    require_exact "$upstream" "$license_sha"
    cmp -s "$upstream" "$root/LICENSE"
fi
echo 'PASS: exact official ExoPlayer license and modification notice attribution'
