#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
SOURCE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/livetv/LiveTvScreen.kt"
TEST="$ROOT_DIR/composeApp/src/commonTest/kotlin/com/nuvio/app/features/livetv/LiveTvChannelGridLayoutTest.kt"

[ -s "$SOURCE" ] && [ -s "$TEST" ] || {
  echo "FAIL: Live TV channel-grid source or regression tests are missing." >&2
  exit 1
}

for expected in \
  'internal fun liveTvChannelGridRowCount(' \
  'internal fun liveTvChannelGridRowStartIndex(' \
  'count = liveTvChannelGridRowCount(channels.size, columns)' \
  'contentType = { LIVE_TV_CHANNEL_GRID_ROW_CONTENT_TYPE }' \
  'contentType = { LIVE_TV_CHANNEL_LIST_ITEM_CONTENT_TYPE }' \
  'contentType = { LIVE_TV_SEARCH_CATEGORY_CONTENT_TYPE }' \
  'contentType = LIVE_TV_SEARCH_HEADER_CONTENT_TYPE' \
  'for (channelIndex in rowStartIndex until rowEndExclusive)' \
  'channels[channelIndex]'; do
  grep -Fq "$expected" "$SOURCE" || {
    echo "FAIL: Live TV channel-grid optimization is missing '$expected'." >&2
    exit 1
  }
done

if grep -Fq 'channels.chunked(columns)' "$SOURCE"; then
  echo "FAIL: Live TV channel-grid must not rebuild chunked channel sublists in its lazy-list builder." >&2
  exit 1
fi

for expected in \
  'row count uses ceiling division without materializing chunks' \
  'row start indexes preserve channel order and final partial row' \
  'row start rejects invalid columns and out of range rows'; do
  grep -Fq "$expected" "$TEST" || {
    echo "FAIL: Live TV channel-grid regression tests are missing '$expected'." >&2
    exit 1
  }
done

printf 'PASS: Live TV grid uses indexed rows with bounded row ranges and reusable homogeneous content types.\n'
