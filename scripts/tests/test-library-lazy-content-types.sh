#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
fail() { echo "FAIL: $*" >&2; exit 1; }
require_content_type() {
  local file="$1"
  local type="$2"
  grep -Fq "contentType = \"$type\"" "$ROOT_DIR/$file" ||
    fail "$file is missing lazy contentType '$type'."
}
require_content_type_lambda() {
  local file="$1"
  local type="$2"
  grep -Fq "contentType = { \"$type\" }" "$ROOT_DIR/$file" ||
    fail "$file is missing lazy contentType lambda '$type'."
}

LIB="composeApp/src/commonMain/kotlin/com/nuvio/app/features/library"
require_content_type "$LIB/LibraryScreen.kt" "library_download_summary"
require_content_type "$LIB/LibraryScreen.kt" "library_download_storage"
require_content_type "$LIB/LibraryScreen.kt" "library_section_header"
require_content_type "$LIB/LibraryScreen.kt" "library_download_shelf"
require_content_type_lambda "$LIB/LibraryScreen.kt" "library_skeleton_row"
require_content_type "$LIB/LibraryScreen.kt" "library_empty_state"
require_content_type_lambda "$LIB/LibrarySectionsContent.kt" "library_horizontal_section"
require_content_type "$LIB/LibraryCloudContent.kt" "cloud_error"
require_content_type "$LIB/LibraryCloudContent.kt" "cloud_results_header"
require_content_type_lambda "$LIB/LibraryCloudContent.kt" "cloud_library_row"
require_content_type "$LIB/LibraryCloudContent.kt" "library_empty_state"
require_content_type "$LIB/LibraryCloudContent.kt" "cloud_connect_button"
require_content_type "$LIB/LibraryCloudContent.kt" "cloud_skeleton_toolbar"
require_content_type_lambda "$LIB/LibraryCloudContent.kt" "cloud_skeleton_row"
require_content_type "$LIB/LibraryServerContent.kt" "library_server_shelf_loading"
require_content_type "$LIB/LibraryServerContent.kt" "library_server_shelf_content"
require_content_type "$LIB/LibraryServerContent.kt" "library_server_shelf_empty"
require_content_type "$LIB/LibraryServerContent.kt" "library_server_shelf_failure"
if grep -Fq 'contentType = "library_server_shelf"' "$ROOT_DIR/$LIB/LibraryServerContent.kt"; then
  fail "server shelf states with different layouts must not share one content type."
fi
require_content_type_lambda "$LIB/LibraryServerContent.kt" "server_skeleton_row"
require_content_type "$LIB/LibraryServerContent.kt" "library_empty_state"
require_content_type_lambda "$LIB/LibraryListRows.kt" "library_list_tab"
require_content_type "$LIB/LibraryReleaseCalendarUi.kt" "calendar_empty_state"
require_content_type "$LIB/LibraryReleaseCalendarUi.kt" "calendar_month"
require_content_type "$LIB/LibraryReleaseCalendarUi.kt" "calendar_date_header"
require_content_type_lambda "$LIB/LibraryReleaseCalendarUi.kt" "calendar_event"
require_content_type "$LIB/LibraryReleaseCalendarUi.kt" "calendar_loading"
require_content_type "$LIB/LibraryReleaseCalendarUi.kt" "calendar_spacer"
require_content_type "$LIB/LibraryReleaseCalendarUi.kt" "calendar_agenda_header"
grep -Fq '.testTag("library_source_switch")' "$ROOT_DIR/$LIB/LibrarySourceControls.kt" || fail "Library source selector is missing its stable accessibility/test identity."
grep -Fq "FloatingNavigationBar(" "$ROOT_DIR/$LIB/LibrarySourceControls.kt" || fail "Library source selector must reuse the shared Jelly floating navigation."
grep -Fq "labelsOnly = true" "$ROOT_DIR/$LIB/LibrarySourceControls.kt" || fail "Library source selector must use the compact labels-only navigation layout."

echo "PASS: Library lazy items expose stable content types across Saved, Downloaded, Cloud, Server and Calendar destinations; the source selector uses the shared Jelly navigation contract."
