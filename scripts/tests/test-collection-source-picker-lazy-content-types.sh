#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
FILE="composeApp/src/commonMain/kotlin/com/nuvio/app/features/collection/CollectionEditorScreen.kt"
fail() { echo "FAIL: $*" >&2; exit 1; }
require_pattern() { grep -Fq "$2" "$ROOT_DIR/$FILE" || fail "$FILE is missing '$2'."; }

require_pattern "$FILE" 'stickyHeader(key = "catalog_picker_header", contentType = COLLECTION_PICKER_HEADER_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "catalog_picker_description", contentType = CATALOG_PICKER_DESCRIPTION_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "catalog_group_$addonName", contentType = CATALOG_PICKER_GROUP_CONTENT_TYPE)'
require_pattern "$FILE" 'stickyHeader(key = "tmdb_source_picker_header", contentType = COLLECTION_PICKER_HEADER_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "tmdb_builder_mode", contentType = TMDB_BUILDER_MODE_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "tmdb_builder_help", contentType = TMDB_BUILDER_HELP_CONTENT_TYPE)'
require_pattern "$FILE" 'contentType = TMDB_SOURCE_INPUT_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = COLLECTION_PICKER_SECTION_HEADER_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = { TMDB_SEARCH_RESULT_CONTENT_TYPE }'
require_pattern "$FILE" 'contentType = TMDB_MEDIA_CONTROLS_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = TMDB_SORT_CONTROLS_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = TMDB_FILTER_CONTROLS_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = { _, _ -> TMDB_PRESET_CONTENT_TYPE }'
require_pattern "$FILE" 'stickyHeader(key = "trakt_source_picker_header", contentType = COLLECTION_PICKER_HEADER_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "trakt_source_input", contentType = TRAKT_SOURCE_INPUT_CONTENT_TYPE)'
require_pattern "$FILE" 'contentType = TRAKT_SORT_CONTROLS_CONTENT_TYPE'
require_pattern "$FILE" 'contentType = { TRAKT_RESULT_CONTENT_TYPE }'
require_pattern "$FILE" 'item(key = "genre_picker_header", contentType = GENRE_PICKER_HEADER_CONTENT_TYPE)'
require_pattern "$FILE" 'key = { _, genre -> genre }'
require_pattern "$FILE" 'contentType = { _, _ -> GENRE_PICKER_ROW_CONTENT_TYPE }'

echo "PASS: catalog, TMDB, Trakt and genre picker lazy lists declare stable keys and content types."
