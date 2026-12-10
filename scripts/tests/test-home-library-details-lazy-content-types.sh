#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
HOME_FILE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeScreen.kt"
LIBRARY_FILE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt"
DETAILS_FILE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/MetaDetailsScreen.kt"
fail() { echo "FAIL: $*" >&2; exit 1; }
require() { grep -Fq "$2" "$1" || fail "$1 is missing '$2'."; }

require "$HOME_FILE" 'items(3, key = { "home_skeleton_row:$it" }, contentType = { HOME_SKELETON_ROW_CONTENT_TYPE })'
require "$HOME_FILE" 'item(key = "home_addon_error", contentType = "home_error_state")'
require "$HOME_FILE" 'item(key = "home_empty_state", contentType = "home_error_state")'

require "$LIBRARY_FILE" 'items(count = 3, key = { "library-horizontal-skeleton:$it" }, contentType = { "library_skeleton_row" })'
require "$LIBRARY_FILE" 'item(key = "library-load-error", contentType = "library_empty_state")'
require "$LIBRARY_FILE" 'item(key = "library-empty", contentType = "library_empty_state")'

require "$DETAILS_FILE" 'item(key = "detail-hero", contentType = "detail_hero")'
require "$DETAILS_FILE" 'item(key = "detail-rating-map", contentType = "detail_rating_map")'
require "$DETAILS_FILE" 'item(key = "detail-bottom-spacer", contentType = "detail_bottom_spacer")'
require "$DETAILS_FILE" 'item(key = key, contentType = "detail_configured_section")'

echo "PASS: Home, Library and Details lazy items declare stable keys and structural content types."
