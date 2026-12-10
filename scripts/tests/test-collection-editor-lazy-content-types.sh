#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
FILE="composeApp/src/commonMain/kotlin/com/nuvio/app/features/collection/CollectionEditorScreen.kt"
fail() { echo "FAIL: $*" >&2; exit 1; }
require_pattern() { grep -Fq "$2" "$ROOT_DIR/$FILE" || fail "$FILE is missing '$2'."; }

require_pattern "$FILE" 'stickyHeader(key = "collection_editor_header", contentType = COLLECTION_EDITOR_HEADER_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "collection_editor_title", contentType = COLLECTION_EDITOR_TEXT_INPUT_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "collection_editor_backdrop", contentType = COLLECTION_EDITOR_TEXT_INPUT_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "collection_editor_pin", contentType = COLLECTION_EDITOR_PIN_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "collection_editor_view_mode", contentType = COLLECTION_EDITOR_VIEW_MODE_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "collection_editor_show_all", contentType = COLLECTION_EDITOR_SHOW_ALL_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "collection_editor_folders_header", contentType = COLLECTION_EDITOR_FOLDER_HEADER_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "collection_editor_folder_list", contentType = COLLECTION_EDITOR_FOLDER_LIST_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "collection_editor_empty_folders", contentType = COLLECTION_EDITOR_EMPTY_FOLDERS_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "folder_editor_help", contentType = FOLDER_EDITOR_HELP_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "folder_editor_basics", contentType = FOLDER_EDITOR_BASICS_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "folder_editor_appearance", contentType = FOLDER_EDITOR_APPEARANCE_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "folder_editor_catalog_sources", contentType = FOLDER_EDITOR_SOURCES_CONTENT_TYPE)'
require_pattern "$FILE" 'item(key = "folder_editor_bottom_spacer", contentType = COLLECTION_EDITOR_SPACER_CONTENT_TYPE)'

echo "PASS: Collection Editor and Folder Editor expose stable keys and content types for their lazy items."
