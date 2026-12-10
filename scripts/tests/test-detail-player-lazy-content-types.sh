#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
fail() { echo "FAIL: $*" >&2; exit 1; }
require_pattern() {
  local file="$1"
  local pattern="$2"
  grep -Fq "$pattern" "$ROOT_DIR/$file" || fail "$file is missing '$pattern'."
}
require_count() {
  local file="$1"
  local pattern="$2"
  local expected="$3"
  local actual
  actual="$(grep -Fc "$pattern" "$ROOT_DIR/$file" || true)"
  [[ "$actual" -ge "$expected" ]] || fail "$file has $actual occurrences of '$pattern'; expected at least $expected."
}

DETAIL="composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/components/DetailSeriesContent.kt"
PLAYER="composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/PlayerStreamList.kt"

require_count "$DETAIL" 'contentType = { DETAIL_SEASON_CHIP_CONTENT_TYPE }' 1
require_count "$DETAIL" 'contentType = { DETAIL_SEASON_POSTER_CONTENT_TYPE }' 1
require_pattern "$DETAIL" 'contentType = { _, _ -> DETAIL_EPISODE_CARD_CONTENT_TYPE }'
require_pattern "$PLAYER" 'contentType = PLAYER_STREAM_CARD_CONTENT_TYPE'
require_pattern "$PLAYER" 'contentType = { _, _ -> PLAYER_STREAM_CARD_CONTENT_TYPE }'
require_pattern "$PLAYER" 'contentType = PLAYER_STREAM_SKELETON_CONTENT_TYPE'

echo "PASS: Details season/episode and Player stream lazy items declare reusable content types."
