#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
HOME_CARD="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/components/HomePosterCard.kt"
SHELF="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/ShelfComponents.kt"
HOME_ROW="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/components/HomeCatalogSection.kt"
DETAIL_RAIL="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/components/DetailPosterRailSection.kt"
POSTER_GRID="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/components/PosterGrid.kt"

for source in "$HOME_CARD" "$SHELF" "$HOME_ROW" "$DETAIL_RAIL" "$POSTER_GRID"; do
  [ -f "$source" ] || {
    echo "FAIL: missing poster performance source: $source" >&2
    exit 1
  }
done

# The shared Home row/rail snapshot must flow through both composables so
# visible and LazyRow-prefetched cards don't each subscribe to the same StateFlow.
grep -Fq 'posterCardStyle: PosterCardStyleUiState? = null' "$HOME_CARD" || {
  echo "FAIL: HomePosterCard must accept a caller-provided poster style snapshot." >&2
  exit 1
}
grep -Fq 'val resolvedPosterCardStyle = posterCardStyle ?: rememberPosterCardStyleUiState()' "$HOME_CARD" || {
  echo "FAIL: standalone HomePosterCard callers must retain the repository-backed fallback." >&2
  exit 1
}
grep -Fq 'posterCardStyle = resolvedPosterCardStyle' "$HOME_CARD" || {
  echo "FAIL: HomePosterCard must pass its resolved snapshot to NuvioPosterCard." >&2
  exit 1
}
grep -Fq 'posterCardStyle: PosterCardStyleUiState? = null' "$SHELF" || {
  echo "FAIL: NuvioPosterCard must accept a caller-provided poster style snapshot." >&2
  exit 1
}
grep -Fq 'val resolvedPosterCardStyle = posterCardStyle ?: rememberPosterCardStyleUiState()' "$SHELF" || {
  echo "FAIL: standalone NuvioPosterCard callers must retain the repository-backed fallback." >&2
  exit 1
}
grep -Fq 'posterCardStyle = posterCardStyle' "$HOME_ROW" || {
  echo "FAIL: Home catalog rows must pass their existing shared style snapshot to HomePosterCard." >&2
  exit 1
}
grep -Fq 'posterCardStyle = posterCardStyle' "$DETAIL_RAIL" || {
  echo "FAIL: detail poster rails must pass their existing shared style snapshot to HomePosterCard." >&2
  exit 1
}

# Poster artwork must use the shared platform renderer. Its default static policy avoids
# decoding GIF/WebP animation in dense shelves and grids; logo overlays retain their own path.
grep -Fq 'NuvioAsyncImage(' "$SHELF" || {
  echo "FAIL: shelf poster artwork must use the shared NuvioAsyncImage renderer." >&2
  exit 1
}
grep -Fq 'animateIfPossible = false' "$SHELF" || {
  echo "FAIL: shelf poster artwork must opt out of unnecessary animation decoding." >&2
  exit 1
}
grep -Fq 'fallbackImageUrl = fallbackImageUrl' "$SHELF" || {
  echo "FAIL: shelf poster artwork must preserve original-artwork fallback." >&2
  exit 1
}
grep -Fq 'NuvioAsyncImage(' "$POSTER_GRID" || {
  echo "FAIL: poster-grid artwork must use the shared NuvioAsyncImage renderer." >&2
  exit 1
}
grep -Fq 'animateIfPossible = false' "$POSTER_GRID" || {
  echo "FAIL: poster-grid artwork must opt out of unnecessary animation decoding." >&2
  exit 1
}
grep -Fq 'fallbackImageUrl = posterImageUrls.fallbackUrl' "$POSTER_GRID" || {
  echo "FAIL: poster-grid artwork must preserve original-artwork fallback." >&2
  exit 1
}
if grep -Fq 'import coil3.compose.AsyncImage' "$POSTER_GRID"; then
  echo "FAIL: poster-grid artwork must not bypass the shared static image policy." >&2
  exit 1
fi

printf 'PASS: shelf and grid poster artwork use the shared static image policy and retain fallbacks.\n'
