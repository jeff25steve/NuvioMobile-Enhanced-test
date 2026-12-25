# Bounded progressive Cloud Library metadata lookups

## Intent

Make Cloud Library poster recognition complete faster for large cloud collections. Today, each distinct parsed title is looked up sequentially. A typical successful title may need a TMDB search and an external-IDs request, so one slow response delays every title queued behind it.

## User-visible outcome

Recognized cloud items should turn from filename fallback cards into poster/title cards progressively as individual lookups finish. Faster titles must not wait behind an earlier slow title.

## Approaches considered

1. Keep sequential lookups. Safest request profile, but preserves head-of-line blocking and makes large libraries slow.
2. Launch every title lookup concurrently. Reduces latency in ideal conditions but creates an unbounded request burst and many suspended coroutines; rejected.
3. Fixed bounded worker pool with a shared global permit. Four workers per request flow, plus one repository-wide semaphore of four active title lookups across overlapping requests. Results stream as they complete; this is the selected design.

## Behaviour and safety constraints

- Keep TMDB query construction, response parsing, title matching, manual overrides and negative-cache expiry unchanged.
- On Android, limit active title lookup operations globally to four. A title lookup performs its existing search/optional fallback search and external-ID lookup sequentially.
- Keep iOS at one worker per request batch and do not apply the Android global limiter there, preserving its existing sequential-per-batch behavior in this Android-focused pass.
- Use a bounded channel per batch with a buffer no larger than the worker count. Do not use an unlimited channel.
- Emit each result (including a negative result) as soon as that title finishes, independent of input order.
- One failed title must become the same negative-cache entry as today and must not cancel other titles.
- Propagate cancellation. Do not convert CancellationException into a negative cache result.
- Deduplicate lookup keys across overlapping request calls using the existing in-flight set.
- Keep publishing in existing flush batches/time cadence; serialize cache file writes so overlapping requests cannot race stale snapshots.
- Never alter poster identity, item grouping, playback, provider credentials or the visible card layout.
- Add no dependencies and make no changes to iOS-specific code.

## Out of scope

No new API key or TMDB auth model, no persistent schema change, no global API retry policy, no new metadata sources and no speculative poster prefetch changes.
