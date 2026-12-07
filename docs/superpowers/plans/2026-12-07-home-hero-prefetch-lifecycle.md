# Home hero adjacent-image prefetch lifecycle — implementation plan

**Goal:** Keep useful previous/next hero artwork requests active only while relevant, cancel stale work, and keep Home metadata loading bounded to the currently rendered hero window.

**Implementation:** Use Coil 3.6.3 Disposable handles, a settled-page snapshotFlow, a set keyed by exact request URL/size/scale, and structured effect cleanup. Move shared metadata loading to the rendered previous/current/next window, retain off-window cache entries, and reuse MetaDetailsRepository.peek(). No dependencies or visible UI changes.

**Spec:** `docs/superpowers/specs/2026-12-07-home-hero-prefetch-lifecycle-design.md`

## Steps

1. Add pure common tests for adjacent page mapping, modulo wrapping, duplicate request de-duplication, stale request disposal, and empty-window cleanup.
2. Add pure helpers in `HeroImagePrefetch.kt` for deriving the active target set and disposing requests outside it.
3. Precompute the per-item target list using existing artwork-selection and sizing helpers. Key the effect by the target list rather than the whole metadata-rich hero list.
4. Convert the effect to a single settled-page `snapshotFlow`. Retain unchanged adjacent requests, dispose only obsolete ones, enqueue only missing targets, and clean up all remaining disposables in `finally`.
5. Add a shell source-contract test and wire it into `test-android-startup-readiness.sh`, which is already reached by the existing phone-benchmark test aggregator.
6. Move Home metadata scheduling into HomeHeroSection, derive unique visible item identities from the same pager window used for rendering, and retain cache entries for the full carousel without fetching off-window items.
7. Reuse completed metadata through MetaDetailsRepository.peek() and key the loader by stable item identity plus rating settings so hydration-only changes do not restart it.
8. Update the active engineering notes and older poster-prefetch review with the exact source finding, bounded change, Coil 3.6.3 references and verification limits.

## Review focus

- A page change must not restart the entire effect.
- Requests shared by previous and next pages must not be queued twice.
- Requests for the now-visible page and its neighbours must remain active.
- Requests that leave the current-plus-neighbours retention window must be disposed once and removed from the map.
- Only previous/next requests may be newly enqueued; the current page is retained only if it was already prefetched.
- All outstanding requests must be disposed when the effect ends.
- Existing image sizes/scales, artwork precedence, card/full-bleed differences, trailer behavior and visible image requests must remain unchanged.
- Do not claim a speedup without same-device instrumentation.

## Verification boundary

Android Startup Benchmark Contract and Android host regression CI both passed on 7 December 2026 for this PR. No physical-device benchmark, APK release validation or Perfetto trace was run; no numerical performance gain is claimed.
