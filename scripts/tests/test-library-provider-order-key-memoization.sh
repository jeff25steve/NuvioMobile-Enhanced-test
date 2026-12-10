#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
MODEL="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryProviderOrders.kt"
SCREEN="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt"
TEST="$ROOT_DIR/composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryProviderOrdersTest.kt"

for source in "$MODEL" "$SCREEN" "$TEST"; do
  [ -s "$source" ] || {
    echo "FAIL: Library provider-order key source or test is missing: $source" >&2
    exit 1
  }
done

grep -Fq 'internal fun libraryProviderOrderListKeys(' "$MODEL" || {
  echo "FAIL: provider order key derivation helper is missing." >&2
  exit 1
}

for expected in \
  'val orderListKeys = remember(' \
  'displayedModeSections,' \
  'sourceMode,' \
  'displaySettings.layoutMode,' \
  'displaySettings.selectedSectionKey,' \
  'libraryProviderOrderListKeys('; do
  grep -Fq "$expected" "$SCREEN" || {
    echo "FAIL: LibraryScreen does not memoize provider order keys with '$expected'." >&2
    exit 1
  }
done

if grep -Fq 'displayedModeSections.map { it.type }' "$SCREEN"; then
  echo "FAIL: LibraryScreen still maps section identities on every composition." >&2
  exit 1
fi

for expected in \
  'provider order keys preserve horizontal sections and selected vertical fallback' \
  'provider order keys are empty outside saved and downloaded modes' \
  'provider order keys stay empty for an empty vertical section list'; do
  grep -Fq "$expected" "$TEST" || {
    echo "FAIL: provider order key behavior coverage is missing '$expected'." >&2
    exit 1
  }
done

printf 'PASS: Library provider-order keys are memoized across unrelated recompositions with layout and source inputs covered.\n'
