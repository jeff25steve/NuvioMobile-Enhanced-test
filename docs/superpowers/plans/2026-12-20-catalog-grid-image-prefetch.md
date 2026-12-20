# Catalogue Grid Image Prefetch Implementation Plan

> **For agentic workers:** Follow the repository's Superpowers workflow and implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Warm a bounded set of catalogue-grid poster images before they enter view, using the exact cache identity and image geometry of the displayed tile.

**Architecture:** Keep the existing `LazyVerticalGrid` and visible image path. Extract the catalogue poster request builder so visible and speculative requests cannot drift, then add a small common Compose effect that observes the grid viewport and owns/disposes its Coil requests. Only pure range/size policies are added to the common test suite.

**Tech Stack:** Kotlin 2.5.0, Compose Multiplatform 1.13.0, Coil 3.6.3, kotlinx.coroutines 1.11.0.

**Spec:** `docs/superpowers/specs/2026-12-20-catalog-grid-image-prefetch.md`

## Global Constraints

- Target branch: `main-build-testing`; Android phones/tablets remain the delivery focus.
- Do not change displayed artwork, poster size, poster order, pagination, navigation, or iOS-specific implementations.
- Add no dependencies, persistent state, or new public APIs.
- Keep prefetch bounded to at most eight image requests and dispose stale work.
- Do not claim runtime performance improvements without device measurements.

## Review Focus

- A partially visible final row must not trigger invalid footer/skeleton prefetches.
- A catalogue append must preserve still-valid in-flight requests and update newly available targets.
- A URL/fallback change at an existing index must invalidate that index's old request.
- Rapid direction changes must cancel the previous directional window.
- Very wide grids and large item indices must not expand the request count or overflow arithmetic.

---

### Task 1: Pure catalogue grid prefetch policy

**Files:**
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/catalog/CatalogGridImagePrefetch.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/catalog/CatalogGridImagePrefetchTest.kt`

**Interfaces:**
- Produces `catalogGridPosterPrefetchRange(firstVisibleIndex: Int, lastVisibleIndex: Int, itemCount: Int, columnCount: Int, scrollingBackward: Boolean): IntRange?`.
- Produces a poster image size from the measured grid cell width and the poster shape's aspect ratio.

- [x] **Step 1: Write the failing policy tests** — forward/backward windows, one-row skip, eight-request cap, end clamping, invalid state and overflow.
- [ ] **Step 2: Run the common test target and confirm the missing policy fails as expected.**
- [x] **Step 3: Implement the pure range and image-size helpers with safe Long arithmetic.**
- [ ] **Step 4: Run the focused catalogue test and the repository's Android host regression suite.**

### Task 2: Cache-coherent request reuse and lifecycle

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/catalog/CatalogScreen.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/catalog/CatalogGridImagePrefetch.kt`

**Interfaces:**
- Produces `catalogPosterImageModel` and `catalogPosterImageRequest`, derived from one shared URL/fallback cache-identity policy.
- Produces `CatalogGridImagePrefetchEffect(state, targets, columnCount)`, using `LazyGridState`, `snapshotFlow`, and Coil's `ImageLoader.enqueue`.

- [x] **Step 1: Preserve the visible tile's existing request identity in a shared builder.**
- [x] **Step 2: Add bounded, direction-aware target selection and size-matched Coil requests.**
- [x] **Step 3: Retain same-index requests only when their URL, fallback and dimensions still match; dispose the rest.**
- [ ] **Step 4: Run static/diff checks, focused tests and exact-head Android host CI.**

### Task 3: Final review and evidence

**Files:**
- Review the new helper, effect, catalogue integration, tests and spec.

- [x] **Step 1: Verify the full diff against the stated invariants and all open PRs.**
- [ ] **Step 2: Record exact test/CI outcomes; identify physical-device measurement still outstanding.**
- [ ] **Step 3: Open/update a focused PR against `main-build-testing`; do not merge until required checks and independent review pass.**


**Execution note:** The session container has no GitHub network access and no repository checkout, so no local Gradle target or true TDD red run was executed. Exact-head Android host CI and review remain required gates before completion or merge.
