#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
HERO_SOURCE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/components/HomeHeroSection.kt"
PREFETCH_SOURCE="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/components/HeroImagePrefetch.kt"
UNIT_TEST_SOURCE="$ROOT_DIR/composeApp/src/commonTest/kotlin/com/nuvio/app/features/home/components/HomeHeroPrefetchTest.kt"
PREFETCH_REVIEW="$ROOT_DIR/docs/engineering/poster-prefetch-review.md"

fail() {
  echo "FAIL: $*" >&2
  exit 1
}

for source in "$HERO_SOURCE" "$PREFETCH_SOURCE" "$UNIT_TEST_SOURCE" "$PREFETCH_REVIEW"; do
  [ -s "$source" ] || fail "Home hero prefetch lifecycle source is missing or empty: $source"
done

# Prefetch work is owned by a long-lived effect, observes settled-page changes,
# preserves requests still adjacent, and cancels stale requests and on disposal.
grep -Fq 'snapshotFlow { pagerState.settledPage }.collect { settled ->' "$HERO_SOURCE" ||
  fail "Hero prefetch must react to settled-page updates without restarting its effect."
grep -Fq 'val activeRequests = mutableMapOf<HeroPrefetchTarget, Disposable>()' "$HERO_SOURCE" ||
  fail "Hero prefetch must retain Coil cancellation handles by request identity."
grep -Fq 'heroNeighbourPrefetchTargets(' "$HERO_SOURCE" ||
  fail "Hero prefetch must limit new prefetch work to the adjacent page window."
grep -Fq 'heroActivePrefetchTargets(' "$HERO_SOURCE" ||
  fail "Hero prefetch must retain the current page and its neighbours."
grep -Fq 'internal fun heroActivePrefetchTargets(' "$PREFETCH_SOURCE" ||
  fail "The active-target helper must include current-page request identities."
grep -Fq 'page % targetsByItem.size' "$PREFETCH_SOURCE" ||
  fail "Hero neighbour selection must preserve unbounded-pager index wrapping."
grep -Fq 'staleRequests?.forEach(dispose)' "$PREFETCH_SOURCE" ||
  fail "The target-window helper must remove stale requests before invoking disposal callbacks."
grep -Fq 'disposeHeroPrefetchRequestsOutsideWindow(' "$HERO_SOURCE" ||
  fail "Hero prefetch must cancel requests that leave the adjacent page window."
grep -Fq 'activeRequests[target] = imageLoader.enqueue(request)' "$HERO_SOURCE" ||
  fail "Hero prefetch must store each Coil request's Disposable."
grep -Fq 'activeRequests.values.forEach { request -> request.dispose() }' "$HERO_SOURCE" ||
  fail "Hero prefetch must dispose all outstanding requests when the effect ends."
if grep -Fq 'LaunchedEffect(pagerState.settledPage,' "$HERO_SOURCE"; then
  fail "Settled-page changes must not cancel and restart the entire hero prefetch effect."
fi

for expected in \
  'fun heroNeighbourPrefetchTargetsWrapAcrossTheEndOfCarousel()' \
  'fun heroNeighbourPrefetchTargetsDeduplicateSharedArtwork()' \
  'fun heroActivePrefetchTargetsKeepCurrentAndAdjacentPages()' \
  'fun heroNeighbourPrefetchTargetsAreEmptyWhenThereIsOnlyOneItem()' \
  'fun staleHeroPrefetchRequestsAreDisposedButStillAdjacentRequestsAreKept()' \
  'fun staleRequestsAreRemovedBeforeDisposalCallbacksRun()' \
  'fun staleHeroPrefetchRequestsAreRemovedInOnePassWithoutTouchingRetainedRequests()' \
  'fun heroActivePrefetchTargetsCanReuseAnAlreadyComputedNeighbourSet()' \
  'fun allHeroPrefetchRequestsAreDisposedWhenTheWindowBecomesEmpty()'; do
  grep -Fq "$expected" "$UNIT_TEST_SOURCE" ||
    fail "Hero prefetch lifecycle regression tests are missing '$expected'."
done

grep -Fq 'Home hero neighbour prefetch — retain adjacent requests and cancel stale work' "$PREFETCH_REVIEW" ||
  fail "The poster-prefetch review must record the lifecycle follow-up and validation boundary."

printf 'PASS: Home hero image prefetch keeps useful adjacent requests and disposes stale work.\n'
