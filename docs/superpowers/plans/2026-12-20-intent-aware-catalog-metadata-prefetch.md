# Intent-aware Catalogue Detail Prefetch Implementation Plan

> For agentic workers: use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** Make ordinary Home catalogue poster opens faster by warming only the most likely next detail record after a visible, stationary dwell.

**Architecture:** Observe each catalogue shelf's actual clipped window bounds and LazyRow viewport. After a 600 ms stable dwell, select the visible item nearest the horizontal centre and call a cancellable metadata-prefetch entry point. The repository uses the exact detail request key/provider identity, existing manifest resolution and bounded LRU; a global try-lock prevents concurrent speculative bursts.

**Tech Stack:** Kotlin 2.5.0, Compose Multiplatform 1.13.0 common UI APIs, kotlinx.coroutines 1.11.0, existing MetaDetailsRepository and common tests.

**Spec:** docs/superpowers/specs/2026-12-20-intent-aware-catalog-metadata-prefetch.md

## Global Constraints

- Target branch: main-build-testing; Android phone/tablet delivery only.
- Do not change iOS runtime behavior.
- Do not add dependencies, settings, persistent state, user-visible UI or player changes.
- Preserve the exact request identity used by MetaDetailsRepository.load.
- Never start speculative work for off-window, moving, inactive, unfocused or offline surfaces.
- Keep the existing provider priority, TMDB fallback, timeout, cancellation and LRU limits.
- Do not run workflow dispatch or claim test/build success without fresh output.

## Review Focus

- Empty or invalid viewport and stale LazyList indices must select no candidate.
- A tie for viewport-centre distance must be deterministic.
- A row precomposed outside the real window must not prefetch.
- Vertical parent movement and horizontal scrolling must restart the dwell.
- Opening a title mid-prefetch must cancel speculation; no result may overwrite an entry populated by the real detail load.
- Provider/catalogue pin changes must use distinct cache entries.

---

### Task 1: Centre-weighted candidate policy

**Files:**
- Create: composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/components/CatalogDetailPrefetchPolicy.kt
- Test: composeApp/src/commonTest/kotlin/com/nuvio/app/features/home/components/CatalogDetailPrefetchPolicyTest.kt

**Interface:**
- CatalogDetailPrefetchPosition(index: Int, offset: Int, size: Int)
- selectCatalogDetailPrefetchIndex(visibleItems, viewportStartOffset, viewportEndOffset, itemCount): Int?

- [ ] Add tests for centre-nearest selection, invalid/out-of-range entries, empty/invalid viewports, stable ties and integer-overflow safety.
- [ ] Implement a pure, allocation-bounded selection helper using Long arithmetic for pixel distances.
- [ ] Run the focused policy test.

### Task 2: Exact-key repository prefetch

**Files:**
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/MetaDetailsRepository.kt

**Interface:**
- Add suspend fun prefetch(type, id, preferredMetaProviderKey, catalogMetaProviderKey).
- Use metaDetailsRequestKey and findReadyMetaManifestCandidates with the same provider arguments as load.
- Reuse fetchFirstAvailableMeta, and the ordinary TMDB fallback when addon results are unavailable.
- Use one non-queued Mutex.tryLock permit across catalogue prefetches.
- Cache only if the request remains uncached and no active user-facing load owns the key; never mutate uiState.

- [ ] Add the method without changing existing load/fetch behaviour.
- [ ] Check cancellation and online state before network work and before cache publication.
- [ ] Preserve the current LRU bounds and do not call offline-save side effects.
- [ ] Inspect the diff against all open detail/TMDB PRs.

### Task 3: Visible dwell and cancellation integration

**Files:**
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/components/HomeCatalogSection.kt

- [ ] Track the shelf's clipped boundsInWindow and actual intersection with LocalWindowInfo.containerSize.
- [ ] Use ScreenActivityEffect so route inactivity cancels the effect.
- [ ] On Android only, observe the idle LazyRow centre candidate together with window position/focus; delay 600 ms and use collectLatest so any movement/scroll cancels it.
- [ ] Require a poster-click navigation callback and let the repository enforce offline/global-permit/cache checks.
- [ ] Pass the preview's displayed artwork and catalogue provider identity through to the repository.
- [ ] Leave poster rendering, image prefetch, navigation callbacks and iOS runtime behaviour unchanged.

### Task 4: Review and verification

- [ ] Re-read the spec and compare each contract to the branch diff.
- [ ] Run focused common tests and the repo-required Android verification when a local runner is available.
- [ ] If local execution is unavailable, state that explicitly and rely on the automatic PR checks without claiming success.
- [ ] Confirm no changes overlap active stream, player, TMDB or comments PRs.
- [ ] Open a focused PR against main-build-testing; do not merge without independent CI verification.
