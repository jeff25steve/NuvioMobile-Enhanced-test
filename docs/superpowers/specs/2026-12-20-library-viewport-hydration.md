# Library viewport-coherent release metadata hydration

**Status:** Proposed focused Android performance correction.
**Target:** `main-build-testing`
**Scope:** Existing Library visible-poster release-date hydration only.

## Root-cause evidence

PR #311 changed release metadata hydration from sequential four-item batches with `awaitAll()` to a fixed four-worker `channelFlow` that emits results as they finish. That solved head-of-line waiting *within one visible batch*.

The caller in `LibraryScreen` still calls `libraryMetadataResults(missingItems) { ... }.collect { ... }` inside the lambda passed to the outer `snapshotFlow(...).collect { ... }`. The helper does not complete until every queued item in that batch has finished. Because Flow collectors invoke this lambda sequentially, later viewport emissions cannot be processed until the old batch finishes. A slow metadata request for a poster that has already scrolled away can therefore occupy a worker and delay metadata for newly visible posters.

The current worker helper also owns only a static list, so it cannot retain jobs for posters that remain visible while cancelling only posters that leave.

## Hypothesis

Replace one-batch-at-a-time hydration with a long-lived viewport-aware job scheduler. It will keep the same bounded concurrency of four, retain an in-flight lookup when its poster remains visible, cancel only lookups whose poster leaves the current viewport, and enqueue newly visible posters without waiting for the prior viewport's entire batch to drain.

This extends PR #311's progressive-result design rather than replacing it. The work is best-effort, stays within the existing metadata provider path and playback-idle guard, and adds no new network policy.

## Required invariants

- At most four metadata fetch operations may execute concurrently.
- Results are still published as soon as each lookup completes.
- A request for an item still visible across viewport changes is not duplicated or cancelled.
- An item leaving the viewport has its in-flight or queued job cancelled.
- A failed/null result is not retried repeatedly while the same item remains visible; it can be retried after leaving and re-entering.
- Cancelling the Library effect cancels all remaining hydration work.
- CancellationException propagates and is never converted to an empty metadata result.
- Cache peeks, the existing `PlaybackActivity.awaitIdle()` guard, provider selection, metadata request timeout, and visible candidate selection remain unchanged.
- No changes to player behavior, UI layout/styling, persistent data, provider contracts, dependencies, or iOS-specific code.

## Validation

- Common coroutine tests prove progressive result delivery, the four-request ceiling, offscreen cancellation, still-visible request retention, prompt scheduling of new visible items, per-viewport retry suppression, and cleanup when the collector is cancelled.
- Android host regression CI must compile and execute the exact PR head.
- Device profiling is required before claiming lower metadata latency or smoother Library scrolling.
