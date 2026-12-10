#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
FILE="composeApp/src/commonMain/kotlin/com/nuvio/app/features/streams/StreamsScreen.kt"
fail() { echo "FAIL: $*" >&2; exit 1; }
require_pattern() { grep -Fq "$2" "$ROOT_DIR/$1" || fail "$1 is missing '$2'."; }

require_pattern "$FILE" 'contentType = STREAM_SHARED_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = STREAM_LOADING_STATE_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = STREAM_EMPTY_STATE_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = STREAM_GROUP_HEADER_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = STREAM_SOURCE_HEADER_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = { _, _ -> STREAM_CARD_CONTENT_TYPE }'
require_pattern "$FILE" 'contentType = STREAM_LOADING_FOOTER_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = STREAM_BOTTOM_SPACER_CONTENT_TYPE'
require_pattern "$FILE" 'key = "loading_state"'
require_pattern "$FILE" 'key = "empty_state"'
require_pattern "$FILE" 'key = "loading_footer"'
require_pattern "$FILE" 'key = "bottom_spacer"'

echo "PASS: provider stream sections expose explicit lazy content types."
