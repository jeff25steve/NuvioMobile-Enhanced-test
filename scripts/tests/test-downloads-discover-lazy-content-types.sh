#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
DOWNLOADS="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/downloads/DownloadsScreen.kt"
CLOUD="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryCloudContent.kt"
DISCOVER="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/search/SearchDiscoverContent.kt"

fail() { echo "FAIL: $*" >&2; exit 1; }
require() { grep -Fq "$2" "$1" || fail "$1 is missing '$2'."; }

require "$DOWNLOADS" 'item(key = "empty", contentType = "downloads_empty")'
require "$DOWNLOADS" 'item(key = "summary", contentType = "downloads_summary")'
require "$DOWNLOADS" 'contentType = { "downloads_active_row" }'
require "$DOWNLOADS" 'is DownloadedEntry.Movie -> "downloads_movie_row"'
require "$DOWNLOADS" 'is DownloadedEntry.Show -> "downloads_show_row"'
require "$DOWNLOADS" '"downloads_completed_episode"'
require "$DOWNLOADS" '"downloads_active_episode"'

require "$CLOUD" 'stickyHeader(key = "cloud-library-search", contentType = "cloud_search_toolbar")'
require "$CLOUD" 'item(key = "cloud-library-empty-state", contentType = "library_empty_state")'
require "$CLOUD" 'key = { "cloud-library-skeleton-row:$it" }'

require "$DISCOVER" 'item(key = "discover-catalog-context", contentType = "discover_catalog_context")'
require "$DISCOVER" 'key = { "discover-skeleton:$it" }'
require "$DISCOVER" 'item(key = "discover-empty", contentType = "discover_empty_state")'
require "$DISCOVER" '"discover-row:${firstItem.type}:${firstItem.id}"'
require "$DISCOVER" 'item(key = "discover-loading-footer", contentType = "discover_loading_footer")'

echo "PASS: Downloads, Cloud Library and Discover lazy items have stable keys and structural content types."
