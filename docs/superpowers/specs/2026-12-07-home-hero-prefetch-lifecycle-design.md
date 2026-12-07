# Home hero adjacent-image prefetch lifecycle

**Date:** 7 December 2026  
**Target branch:** `main-build-testing`  
**Implementation branch:** `perf/home-hero-metadata-dedup`

## Intent

Prevent Home hero neighbour-image prefetch requests from continuing to consume network, decode and memory resources after their pages leave the small adjacent-page lookahead window. Preserve the existing one-page-before / one-page-after behaviour and visible image rendering.

## Source-verified problem

- `HomeHeroSection` used `LaunchedEffect(pagerState.settledPage, ...)`, so each settled-page change restarted the effect.
- That effect called Coil 3.6.3 `ImageLoader.enqueue(request)` and ignored the returned `Disposable`.
- Coil 3.6.3 documents that `enqueue` returns a `Disposable` that can cancel the request; `Disposable.dispose()` cancels work and releases held resources.
- The poster-row prefetcher already maintains a target window, disposes requests outside it, and disposes all remaining requests when its effect ends. The hero path did not have equivalent request ownership.
- The hero target list is derived from artwork URL, logo URL, viewport dimensions, logo dimensions, style and scale. Title, rating and synopsis updates do not inherently change those image requests, but the prior broad `items` effect key could restart work for such updates.

## Selected design

1. Precompute each hero item's bounded artwork/logo request list using the existing helper and image geometry. Keep equality based on the actual `HeroPrefetchTarget` values so metadata-only changes do not restart useful requests when image inputs are unchanged.
2. Keep one `LaunchedEffect` for the pager and request-list identity. Observe `pagerState.settledPage` with `snapshotFlow` inside that effect instead of restarting it for every settled page.
3. For each settled page, derive two sets: the previous/next request set to enqueue, and a retention set containing the current page plus those neighbours. This keeps a prefetch alive if its page becomes visible before the request completes. Dispose requests outside the retention set and enqueue only missing neighbour targets.
4. Dispose every remaining Coil request when the effect is cancelled, the request inputs change, or the hero leaves composition.

## Preserved behavior

- Keep the existing previous/next neighbour policy, wrapping/index mapping, artwork URL selection, logo eligibility, target pixel dimensions and crop/fit scale.
- Keep visible AsyncImage requests, pager animation, layout, hero trailer resolution, catalogue prefetch and Continue Watching prefetch unchanged.
- Home metadata loading is separately bounded to the unique previous/current/next visible hero items. Already-resolved metadata for all carousel items is retained, and MetaDetailsRepository.peek(type, id) is checked before starting a new provider lookup.
- Identical artwork requests shared by adjacent items are represented once in the active set.
- No dependency or image-loader configuration change.


## Home metadata loading boundary

The shared Home metadata loader is scheduled from HomeHeroSection using the same previous/current/next page window as the rendered hero layers. Only unique item identities in that window are fetched; a two-item carousel does not schedule the same item twice. Metadata already resolved for other carousel entries is retained so it can be reused when those entries later become visible.

Before fetching, the loader checks MetaDetailsRepository.peek(type, id) and reuses a completed app-wide cache entry. Its effect keys are stable type:id identities plus rating settings, so title, rating and synopsis hydration does not restart the same work. Original-title preference remains a presentation mapping over cached details.

## Validation

- Common tests cover page-window mapping, wrap-around, single-item behavior, duplicate artwork, retaining current/adjacent requests, disposing out-of-window requests, and clearing all requests when the window empties.
- A source-contract guard is wired into the existing Android startup-readiness regression aggregator.
- Static review checks that Coil handles are stored and disposed and that settled-page changes no longer restart the whole effect.
- The Android Startup Benchmark Contract and Android host regression CI checks passed on 7 December 2026 for this PR. No physical-device run, image-cache trace or performance benchmark was performed. The change is expected to reduce unnecessary queued/fetch/decode work during rapid paging, but no measured latency, memory or frame-time improvement is claimed.

## References

- Coil 3.6.3 `ImageLoader.enqueue`: https://github.com/coil-kt/coil/blob/3.6.3/coil-core/src/commonMain/kotlin/coil3/ImageLoader.kt
- Coil 3.6.3 `Disposable`: https://github.com/coil-kt/coil/blob/3.6.3/coil-core/src/commonMain/kotlin/coil3/request/Disposable.kt
- Compose `snapshotFlow`: https://developer.android.com/develop/ui/compose/side-effects#snapshotFlow
- Existing Nuvio implementation: `PosterImagePrefetch.kt` request-window lifecycle.
