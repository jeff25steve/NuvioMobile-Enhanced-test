#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
MODEL="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryProviderOrders.kt"
SCREEN="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt"
TEST="$ROOT_DIR/composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryProviderOrdersTest.kt"

require() {
  grep -Fq "$2" "$1" || {
    echo "FAIL: $1 is missing '$2'." >&2
    exit 1
  }
}

for source in "$MODEL" "$SCREEN" "$TEST"; do
  [ -s "$source" ] || {
    echo "FAIL: Library provider-order key source or test is missing: $source" >&2
    exit 1
  }
done

require "$MODEL" 'internal fun libraryProviderOrderListKeys('
require "$MODEL" 'if (!sourceMode.showsLibrarySections) return emptyList()'
require "$MODEL" 'sections.map(LibrarySection::type)'
require "$MODEL" 'sections.firstOrNull { it.type == selectedSectionKey }?.type'
require "$MODEL" 'sections.firstOrNull()?.type'

for expected in \
  'val orderListKeys = remember(' \
  'displayedModeSections,' \
  'sourceMode,' \
  'displaySettings.layoutMode,' \
  'displaySettings.selectedSectionKey,' \
  'libraryProviderOrderListKeys('; do
  require "$SCREEN" "$expected"
done

if grep -Fq 'displayedModeSections.map { it.type }' "$SCREEN"; then
  echo "FAIL: LibraryScreen still maps section identities on every composition." >&2
  exit 1
fi

for expected in \
  'provider order keys preserve horizontal sections and selected vertical fallback' \
  'provider order keys are empty outside saved and downloaded modes' \
  'provider order keys stay empty for an empty vertical section list'; do
  require "$TEST" "$expected"
done

printf 'PASS: Library provider-order keys are memoized across unrelated recompositions with layout and source inputs covered.\n'
