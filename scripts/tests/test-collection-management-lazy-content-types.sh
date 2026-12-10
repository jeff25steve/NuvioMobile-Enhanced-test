#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
fail() { echo "FAIL: $*" >&2; exit 1; }
require_pattern() {
  grep -Fq "$2" "$ROOT_DIR/$1" || fail "$1 is missing '$2'."
}

require_pattern "composeApp/src/commonMain/kotlin/com/nuvio/app/features/collection/CollectionEditorScreen.kt" 'contentType = { _, _ -> COLLECTION_EDITOR_FOLDER_CONTENT_TYPE }'
require_pattern "composeApp/src/commonMain/kotlin/com/nuvio/app/features/collection/CollectionManagementScreen.kt" 'contentType = { _, _ -> COLLECTION_MANAGEMENT_ITEM_CONTENT_TYPE }'

echo "PASS: reorderable collection editor and management lists declare reusable content types."
