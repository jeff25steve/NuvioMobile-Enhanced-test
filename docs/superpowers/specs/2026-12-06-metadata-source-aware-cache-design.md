# Metadata Source-Aware Cache Design

## Intent
A detail request can be pinned to a preferred catalog/voice provider while a compatible fallback supplies the first successful metadata response. The current cache key records the requested provider but the cache entry loses the actual supplying provider. As a result, a fallback result can be treated as final on later visits without giving the preferred provider another opportunity.

## Goals
- Retain the actual metadata source on every cached result: add-on instance, TMDB, server, or offline download.
- Revalidate only when a preferred provider is requested, the cached result did not come from it, and that preferred provider is currently installed and compatible with the item.
- Keep the cached metadata visible while revalidation is in progress.
- Do not consume a retry window while offline.
- Rebuild required detail-screen enrichment when its settings fingerprint is stale before a preferred-provider retry can short-circuit the existing cache path.
- Use a five-minute per-preferred-provider retry backoff after an unsuccessful revalidation.
- Preserve the last known-good cached metadata when the preferred provider fails, times out, or is cancelled.
- Keep provider ordering, compatible fallback availability, existing artwork handoff, and snapshot behavior unchanged.

## Non-goals
- No provider-priority redesign or changes to the existing fallback list.
- No new metadata source or dependency.
- No duplicate add-on cleanup layer: AddonRepository already normalizes/deduplicates installed manifest URLs at profile load and server sync.
- No change to artwork, navigation, UI styling, or playback.

## Design
Cached entries carry a typed source. Add-on entries store the existing non-secret provider key derived from the transport URL; TMDB, server, and offline entries use explicit source variants. A pinned detail load compares the requested provider key to the cached source. If they differ, the repository resolves currently compatible manifests and retries only the preferred manifest. An unavailable preferred provider does not trigger a retry. An unsuccessful retry updates the backoff timestamp but does not replace the cached metadata. A successful retry replaces the entry and records the actual source.

The refresh attempt state is scoped to the preferred provider key. A different preferred provider can be attempted immediately. Clock rollback does not bypass the backoff. Offline visits do not trigger a retry or advance the cooldown. When existing detail-screen enrichment is missing or stale and still required, the repository runs its established enrichment path before attempting preferred-provider revalidation on a later visit. Existing unpinned cache behavior remains unchanged.

## Verification
Unit tests cover source identity, provider availability, same-provider cache hits, retry cooldown/expiry, changed provider keys, clock rollback, offline suppression, and enrichment-ordering suppression. The Android host regression suite validates integration and compilation.
