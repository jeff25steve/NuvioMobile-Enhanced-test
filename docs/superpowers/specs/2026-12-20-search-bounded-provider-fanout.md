# Bounded provider fan-out for global Search

**Status:** Implementation in progress on an isolated branch; exact-head CI and independent review remain required.
**Target:** `main-build-testing`
**Scope:** Existing global Search request orchestration only.

## Evidence and hypothesis

Global Search builds one loader for each enabled add-on search catalog and each configured server search target. The current `SearchRepository.search` launches every loader in a separate child coroutine and accumulates results as they complete. The number of simultaneously active requests therefore grows with the installed provider/catalog count.

Home catalogue loading already uses a FIFO worker pool capped at six concurrent catalogue requests. Search currently has no equivalent cap even though its request fan-out can be larger, and it runs inside the same app while other catalog, artwork and metadata work may also be active.

**Hypothesis:** Reusing the existing catalogue worker-pool implementation for Search, with the same six-request ceiling, will prevent a large provider configuration from creating an unbounded burst of simultaneous search requests. As each worker completes, it immediately takes the next configured request; successful sections continue to publish progressively and in the original source order.

This is a repository-specific resource-burst hypothesis, not a claim that six is universally optimal or that every query will become faster. It intentionally trades launching every request immediately for a bounded amount of in-flight network work. The initial six requests still start together; additional providers start as slots become available.

## Required invariants

- Preserve the exact request set and configured provider/catalog/server order.
- Preserve the existing case-insensitive query normalization, request signatures, refresh reuse, and query-generation guard.
- Preserve partial success, per-catalog error isolation, and progressive result delivery.
- Preserve `SearchProgressAccumulator` source-order rendering even when requests finish out of order.
- Preserve cancellation of obsolete query work when a query changes or the Search screen clears.
- Limit active Search catalog fetches to at most six; start queued requests as soon as a worker is free.
- Keep failures isolated to their catalog; fatal errors and cancellation retain the existing worker-pool semantics.
- Do not change Discover pagination, provider selection, result filtering, UI, persisted state, dependencies, or public APIs.

## Validation

- Common coroutine tests hold the first six requests open, verify no seventh request begins early, then release one worker and verify the next request starts immediately.
- Tests verify request indices/results remain associated and ordinary catalog failures do not block healthy providers.
- Existing `SearchProgressAccumulatorTest` verifies progressive successes are displayed in configured source order.
- Existing `HomeCatalogFetchSchedulerTest` verifies worker-pool concurrency, failure isolation and fatal-error propagation.
- Android host regression CI must compile and execute the exact PR head.
- Device profiling with small and large provider sets is required before claiming lower latency, reduced jank or a measurable performance improvement.

## Documentation fallback

The pinned dependency is kotlinx.coroutines 1.11.0. Context7's monthly quota and Exa's API credits were unavailable during this session, so implementation is checked against the official Kotlin coroutine and Flow documentation rather than claiming those tools supplied evidence.
