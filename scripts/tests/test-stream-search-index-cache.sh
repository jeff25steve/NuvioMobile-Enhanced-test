#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
INDEX="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/streams/StreamSearchIndex.kt"
SCREEN="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/streams/StreamsScreen.kt"
TEST="$ROOT_DIR/composeApp/src/commonTest/kotlin/com/nuvio/app/features/streams/StreamSearchIndexTest.kt"

require() {
  grep -Fq "$2" "$1" || {
    echo "FAIL: $1 is missing '$2'." >&2
    exit 1
  }
}

for source in "$INDEX" "$SCREEN" "$TEST"; do
  [ -s "$source" ] || {
    echo "FAIL: stream search index source or regression tests are missing: $source" >&2
    exit 1
  }
done

for expected in \
  'internal class StreamSearchIndex(groups: List<AddonStreamGroup>)' \
  'stream.name?.let { append(it)' \
  'stream.title?.let { append(it)' \
  'stream.description?.let { append(it)' \
  'stream.sourceName?.let { append(it)' \
  'append(stream.addonName)' \
  'stream.behaviorHints.filename?.let { append(it)' \
  'stream.badges.forEach { badge -> append(badge.name)' \
  '}.lowercase()' \
  'internal class StreamSearchIndexCache' \
  'if (terms.isEmpty())' \
  'sourceGroups !== groups' \
  'if (cachedTerms == terms)'; do
  require "$INDEX" "$expected"
done

require "$SCREEN" 'val indexCache = remember { StreamSearchIndexCache() }'
require "$SCREEN" 'indexCache.filter(uiState.groups, terms)'
require "$SCREEN" 'StreamSearchResult(uiState, isEmptyBecauseOfSearch = false)'

if grep -Fq 'private fun StreamItem.matchesSearchTerms' "$SCREEN"; then
  echo "FAIL: StreamScreen still rebuilds and lowercases the combined search text per query." >&2
  exit 1
fi

for expected in \
  'search matches every term across combined stream fields case insensitively' \
  'search preserves original group and stream ordering' \
  'search cache reuses results for the same query and source list instance' \
  'search cache rebuilds when source group list instance changes' \
  'blank search returns original groups and clears the prepared result cache'; do
  require "$TEST" "$expected"
done

printf 'PASS: stream selection search reuses normalized text per group snapshot and clears its cache when search is blank.\n'
