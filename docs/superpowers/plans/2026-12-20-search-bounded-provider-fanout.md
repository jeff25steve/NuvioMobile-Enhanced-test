# Implementation plan: bounded Search provider fan-out

**Branch:** `perf/search-bounded-provider-fanout-20261220`
**Base:** `1bb241d44fceea415bd11f47a377311ddd81edff`
**Target:** `main-build-testing`

## Scope

Replace the unbounded child-job-per-provider pattern in global Search with the repository's existing FIFO bounded catalogue worker pool. Do not modify Discover or the Home scheduler's semantics.

## Steps

1. Add common coroutine tests for the Search scheduler adapter before implementing it.
2. Add a small Search adapter over `homeCatalogFetchResults`, using a six-request cap and stable request indices.
3. Replace the unbounded `loaders.mapIndexed { launch { ... } }` channel/join orchestration in `SearchRepository.search` with the adapter's progressive result Flow.
4. Keep `SearchProgressAccumulator`, generation checks, state publishing, empty-state logic, and final ordering unchanged.
5. Remove only imports made obsolete by the orchestration replacement.
6. Review cancellation, failure isolation, FIFO scheduling, empty-loader behavior and order preservation.
7. Run exact-head Android PR validation; inspect every failed step and compare source changes before reporting status.

## Acceptance criteria

- No more than six Search provider fetches are active concurrently.
- A freed worker immediately begins the next configured request.
- Result indices are unchanged and progressive success ordering remains stable.
- A single request failure does not prevent healthy providers from returning.
- Parent/query cancellation stops queued and active worker jobs.
- No UI, provider, cache, storage, dependency, Discover or public API changes.
- No performance claim until physical-device measurements exist.
