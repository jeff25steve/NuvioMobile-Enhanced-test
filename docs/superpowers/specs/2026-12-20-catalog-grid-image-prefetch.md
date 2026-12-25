# Catalogue grid image prefetch — cache-coherent directional warming

**Status:** Proposed implementation under the repository's standing Android performance authorization.
**Target:** `main-build-testing`
**Scope:** Catalogue's full-screen `LazyVerticalGrid`; no change to the shelf prefetcher.

## Hypothesis

A paginated catalogue already knows the next page's poster URLs before users scroll to them, but its grid currently starts Coil image loads only when each item enters composition. A small, direction-aware prefetch window may reduce the time between a poster entering the viewport and its artwork becoming visible.

The important constraint is cache coherence: a speculative request is useful only when the visible request can reuse its result. Catalogue poster tiles currently construct an `ImageRequest` with the poster URL and, where applicable, the same custom-poster fallback cache-key extra. The prefetch request must use that exact request identity and the exact cell image bounds, not a second cache-key convention.

This is an evidence-led hypothesis, not a claim that the technique is unprecedented or that a speedup has already been measured.

## Proposed policy

- Observe `LazyGridState.layoutInfo.visibleItemsInfo` through `snapshotFlow`, never directly in composition.
- Determine the current travel direction from the grid state.
- Skip one complete row immediately beyond the visible edge to avoid racing the nearest lazy-layout work.
- Warm at most eight poster requests from the next two rows in the current travel direction.
- Reuse the catalogue tile's exact primary URL and fallback extra, with `Scale.FILL` and the calculated poster image bounds.
- Retain requests whose index and target identity remain in the current window; dispose requests outside it or whose artwork identity changes.
- Dispose every outstanding request when the effect leaves composition.
- Re-evaluate the target list when pagination appends data; do not cancel valid requests merely because the list grows.

## Invariants

- Poster order, dimensions, aspect ratios, click/long-click handling, watched overlays, fallback behavior, pagination, and navigation remain unchanged.
- Prefetch is best-effort only. It never blocks or replaces a visible request.
- No new dependencies, persistent state, network policy, or public API.
- No speculative loading for skeletons, empty states, footer items, blank URLs, or positions outside the loaded poster list.
- Memory/network work is bounded and cancellations are deterministic.

## Validation

- Unit tests cover forward/backward windows, skipped rows, tablet caps, list-end clamping, invalid layout state and integer overflow.
- Android host CI must compile and execute the new common tests on the exact PR head.
- Device profiling is required before claiming lower poster latency, smoother scrolling, reduced jank or a measurable performance gain.
