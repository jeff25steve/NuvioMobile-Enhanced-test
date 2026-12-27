# Progressive episode hydration for the Library release calendar

**Status:** Approved implementation direction under the repository owner's standing Android responsiveness authorization; exact-head validation and review required.
**Target:** `main-build-testing`
**Scope:** Existing Library release-calendar episode metadata loading only.

## Problem and evidence

The Library release calendar selects a bounded set of series, keeps metadata concurrency at four, and starts one asynchronous lookup per selected series. The current `buildLibraryEpisodeCalendarEvents` waits for `awaitAll()` before converting any fetched `MetaDetails.videos` into calendar events. The caller therefore receives no new episode events until the slowest selected series finishes, even when several other lookups have already completed.

The calendar already publishes lightweight item-level fallback events while its cache is warming. Those fallbacks keep the screen populated, but they do not contain individual episode dates, titles or episode artwork. A slow metadata provider can therefore hold back all richer episode information.

**Hypothesis:** Keep the existing maximum of four active series lookups, but stream each completed series result to the calendar as soon as it resolves. The current calendar can then progressively replace fallback entries with exact episode events instead of waiting for the slowest unrelated series.

This is a repository-specific scheduling hypothesis, not a claim that the network fetch itself becomes faster. It changes result publication timing while preserving the bounded request set and final cache result.

## Approaches considered

1. **Increase concurrency:** Rejected. It adds network and provider load, does not remove the wait for the slowest result, and changes an established resource limit.
2. **Publish from every worker directly into global StateFlow:** Rejected. It would spread cache mutation across concurrent workers and make ordering, invalidation and cancellation harder to reason about.
3. **Bounded structured worker stream with one collector:** Selected. Four workers emit indexed/associated series results through a channel-backed Flow. A single collector updates the calendar state progressively and still assembles the same complete final result for existing cache persistence.

## Goals

- Preserve the existing four-fetch concurrency ceiling.
- Emit each series result as soon as its metadata lookup completes.
- Keep the current fallback events visible until a successful series result supplies episode events.
- Replace stale episode events only for the series and target months successfully re-resolved.
- Preserve other series, other months, provider ordering where relevant, final event sorting, de-duplication, failed-series bookkeeping, retry rules and persisted snapshot format.
- Apply progressive updates to the initial calendar warm and lazy month loading.
- Keep all fetch jobs structured under the existing warm/month job so cancellation still stops queued and active work.

## Non-goals and anti-goals

- No increase in network concurrency, request count, target count, retry frequency or timeout.
- No changes to add-on/provider contracts, metadata cache policy, playback-idle protection, calendar selection/filtering or displayed UI.
- No dependency, storage schema, public API, iOS or architecture changes.
- No claim of faster upstream metadata fetches or a measurable device performance improvement without profiling.
- Never remove cached episode events for a series whose lookup failed or was cancelled.

## Design

1. Introduce a small internal worker-Flow helper that accepts the existing ordered series list, a positive concurrency limit and a suspend fetch function. It runs at most four workers and emits `Pair<T, Result<R>>` in completion order. Cancellation propagates; ordinary/fatal lookup failures remain isolated as the current implementation does.
2. Replace the `async { ... }` plus `awaitAll()` fan-out in `buildLibraryEpisodeCalendarEvents` with that helper. Convert each successful `MetaDetails` result to events immediately and retain the same final aggregate and failed-series set.
3. Represent one series' progressive outcome explicitly: `events == null` means the lookup failed (retain current events); a non-null empty list means the lookup succeeded and supplied no episode events; a non-empty list replaces the existing episode events for that series in the target months.
4. In the main calendar warm, merge successful series outcomes into the current `LibraryReleaseCalendarCacheState.events` as results arrive. Use a small publication batch to avoid excessive sorting/recomposition if providers complete in a burst, with the first success published immediately. Flush pending updates before the final aggregate is applied.
5. Apply the same per-series merge while a previously unloaded month is fetched. Do not mark the month loaded or persist a completed snapshot until the existing whole-month completion path succeeds.
6. Keep the existing final state builder and persistence path authoritative. Progressive results are provisional visible state; final cache readiness, loaded-month tracking, failed-series retries and snapshot persistence remain unchanged.

## Validation

- Common coroutine tests prove a fast series emits before an earlier slow sibling completes.
- Tests prove no more than four fetches run concurrently, later work starts as a worker becomes available, and one series failure does not prevent healthy series results.
- Tests verify cancelling the collector cancels all worker fetches.
- Merge tests cover failure retention, same-series replacement limited to target months, other-series preservation, and successful empty metadata retaining fallback events.
- Exact-head Android host regression CI must compile and execute the new common tests.
- No local Gradle execution is claimed when no repository checkout is available; no physical-device calendar profile has been run.

## Documentation evidence

The pinned dependency is kotlinx.coroutines 1.11.0. Context7's monthly quota was exhausted during this session, so current official Kotlin documentation was used as the fallback:
- Channels: https://kotlinlang.org/docs/channels.html
- channelFlow API: https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines.flow/channel-flow.html
- Structured cancellation: https://kotlinlang.org/docs/coroutines-tutorial-cancel-coroutines.html
The channel-backed collector is kept as a child of the existing warm/month coroutine; no external scope or new dependency is introduced.
