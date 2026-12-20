# Intent-aware catalogue detail metadata prefetch

## User-visible goal

Reduce the time between tapping a normal Home catalogue poster and seeing useful detail-page metadata. Home currently preloads metadata for a small hero carousel, while ordinary catalogue shelves only warm artwork. The detail route also carries preferred/catalogue provider keys; any warm cache entry must use that exact identity or it cannot be reused reliably.

## Behaviour contract

- Only Android runs this optimisation in this pass; iOS behaviour stays unchanged.
- Only a Home catalogue row that is actually intersecting the app window, while its screen is active and the window is focused, may nominate a candidate.
- A candidate is the visible poster nearest the horizontal viewport centre.
- Candidate selection must remain unchanged for a 600 ms dwell window. Horizontal scrolling or vertical movement of the row resets the dwell and cancels in-flight speculative work.
- At most one catalogue detail prefetch may run globally. Busy work is skipped, never queued.
- Offline state, missing click navigation, no visible candidate, disposed rows, inactive screens and iOS must not start a prefetch.
- The prefetch request uses the exact (type, id, preferredMetaProviderKey, catalogMetaProviderKey) request key used by the eventual detail route.
- Existing provider ordering, TMDB enrichment/fallback, metadata validation and bounded LRU rules remain authoritative.
- Prefetch does not publish to the visible detail UI, write offline metadata, alter navigation, or change displayed artwork.
- When the user opens a warmed title, the normal detail load consumes the cache entry and continues its normal settings-dependent enrichment/provider revalidation.

## Safety and scope

No new dependency, persistent store, API key, user setting, player change, artwork request, cache-size increase or cross-platform UI change. The speculative path is cancellable and uses the existing metadata pipeline; no new parallel source-selection rules are introduced. A single global non-queued permit bounds the work.
