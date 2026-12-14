# Home Shelf Alignment and Poster Detail Routing Implementation Plan

> **For agentic workers:** Execute inline with superpowers:executing-plans. Steps use checkbox syntax.

**Goal:** Keep every Home catalog arrow pinned to the trailing edge and make poster taps enter the same metadata-preserving detail route used by the richer detail flow.

**Architecture:** Keep the shared shelf header as the single source of layout truth, using one expanding title slot followed by the trailing action. Route poster opens through the common DetailRoute/MetaDetailsScreen while preserving the original catalog ID, source-provider pin, and selected artwork.

**Tech Stack:** Kotlin, Compose Multiplatform 1.13.0, Navigation 3, commonTest, Android host tests.

**Spec:** User request and screenshot in the 2026-12-13 project conversation.

## Global Constraints
- Scope is Nuvio Mobile Enhanced on Android phones/tablets and shared mobile UI.
- Keep the existing provider-first detail resolution and artwork fallback behavior.
- Do not change unrelated catalog, library, playback, or poster long-press behavior.
- Use the existing Compose and Navigation 3 dependencies; no dependency upgrades.

## Review Focus
- Short and long localized shelf titles with and without item counts.
- Shelf sections with no view-all callback retain layout but do not expose an action.
- Catalog posters keep their originating addon/provider and exact displayed artwork.
- TMDB-prefixed poster IDs remain intact for their originating add-on; compatible IMDb providers use the resolved ID as fallback.
- Server collection cards retain their collection navigation behavior.

---

### Task 1: Pin Home shelf actions to the trailing edge

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/ShelfComponents.kt`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/core/ui/HomeShelfHeaderLayoutTest.kt`

**Interfaces:**
- Consumes: `NuvioShelfSection` and its existing `NuvioViewAllPill`.
- Produces: the header title owns the remaining width; count and view-all action remain trailing siblings.

- [ ] Write a failing host test asserting the view-all action's right edge remains 16 dp from a 360 dp shelf parent for short and long titles.
- [ ] Run the focused host test and confirm it fails against the current header layout.
- [ ] Change the title to `Modifier.weight(1f)` and remove the extra weighted spacer, preserving count/text-label behavior.
- [ ] Run the focused host test and confirm the right-edge invariant passes.

### Task 2: Unify poster opens with the shared detail resolver

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/DetailsDestinations.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/PosterDetailsNavigation.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/MainAppContent.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/CatalogDestination.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/PosterDetailsNavigationTest.kt`

**Interfaces:**
- Consumes: `rememberOpenMeta(navController)`, `MetaPreview.withCatalogDetailsProvider`, and `MetaPreview.toDetailRoute`.
- Produces: a source-aware shared open handler that resolves TMDB IDs before navigating while preserving the original catalog target, provider pin, and displayed-artwork fallback chain.

- [ ] Add tests proving source add-ons receive the original catalog ID and compatible IMDb providers receive only the resolved ID.
- [ ] Run the focused common test and confirm it fails before the helper exists.
- [ ] Extend `rememberOpenMeta` with an optional `CatalogTarget?` source; preserve the original catalog ID and open with that source.
- [ ] Use the shared resolver for Home/Search/Settings poster taps and catalog-screen poster taps.
- [ ] Run focused common tests and Android host tests.

### Final verification

- [ ] Inspect the complete diff and ensure long-press poster actions and collection routing are unchanged.
- [ ] Run the full relevant CI workflows on the PR branch.
- [ ] Review the branch independently before integration.
