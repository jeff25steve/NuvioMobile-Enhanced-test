#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
HOME_FILE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeScreen.kt"
LIBRARY_FILE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt"
DETAILS_FILE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/MetaDetailsScreen.kt"
CATALOG_FILE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/catalog/CatalogScreen.kt"
SEARCH_FILE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/search/SearchScreen.kt"
SERVER_FILE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryServerContent.kt"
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

require "$CATALOG_FILE" 'items(count = columns * 3, key = { "catalog-skeleton:$it" }, contentType = { CATALOG_SKELETON_CONTENT_TYPE })'
require "$CATALOG_FILE" 'item(key = "catalog-empty-state", span = { GridItemSpan(maxLineSpan) }, contentType = CATALOG_EMPTY_CONTENT_TYPE)'
require "$CATALOG_FILE" 'item(key = "catalog-loading-footer", span = { GridItemSpan(maxLineSpan) }, contentType = CATALOG_FOOTER_CONTENT_TYPE)'

require "$SEARCH_FILE" 'item(key = "recent_searches", contentType = "search_recent_searches")'
require "$SEARCH_FILE" 'DuplicateSafeLazyKeysCache<HomeCatalogSection> { section -> section.key }'
require "$SEARCH_FILE" 'val keyedSearchSections = searchSectionKeyCache.getOrCreate(uiState.sections)'
require "$SEARCH_FILE" 'items = keyedSearchSections,'
require "$SEARCH_FILE" 'items(2, key = { "search-waiting-skeleton:$it" }, contentType = { SEARCH_SKELETON_CONTENT_TYPE })'
require "$SEARCH_FILE" 'items(2, key = { "search-loading-skeleton:$it" }, contentType = { SEARCH_SKELETON_CONTENT_TYPE })'
require "$SEARCH_FILE" 'item(key = "search-empty-state", contentType = SEARCH_EMPTY_CONTENT_TYPE)'

require "$SERVER_FILE" 'items(count = 3, key = { "server-skeleton:$it" }, contentType = { "server_skeleton_row" })'
require "$SERVER_FILE" 'item(key = "server-library-empty", contentType = "library_empty_state")'

# Run the poster renderer contract from the host regression workflow entrypoint.
bash "$ROOT_DIR/scripts/tests/test-home-poster-style-propagation.sh" "$ROOT_DIR"

echo "PASS: Home, Library and Details lazy items declare stable keys and structural content types."
