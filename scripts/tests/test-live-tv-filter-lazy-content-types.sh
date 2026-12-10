#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
FILE="composeApp/src/commonMain/kotlin/com/nuvio/app/features/livetv/LiveTvFilterPanelRow.kt"
fail() { echo "FAIL: $*" >&2; exit 1; }
require_pattern() { grep -Fq "$2" "$ROOT_DIR/$1" || fail "$1 is missing '$2'."; }

require_pattern "$FILE" 'contentType = LIVE_TV_FILTER_TITLE_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = LIVE_TV_FILTER_SEARCH_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = LIVE_TV_FILTER_ALL_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = LIVE_TV_FILTER_FAVORITES_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = LIVE_TV_FILTER_CATEGORIES_HEADER_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = LIVE_TV_FILTER_EMPTY_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = { LIVE_TV_FILTER_CATEGORY_CONTENT_TYPE }'

echo "PASS: Live TV category filter sheet exposes content types for all lazy item shapes."
