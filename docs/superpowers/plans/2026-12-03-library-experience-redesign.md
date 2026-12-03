# Library Experience Redesign Implementation Plan

> **For agentic workers:** Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax.

**Goal:** Replace dated alphabet navigation and crowded Library chrome with a calm, responsive, content-first browsing experience while preserving all current Library capabilities.

**Architecture:** Keep the existing Saved projection and four destination model. Remove the A–Z-only projection/overlay, consolidate secondary facets into a contextual filter surface, and keep search/density state in the existing screen/Studio owners. Reuse shared production components in Studio; no domain or repository changes.

**Tech Stack:** Kotlin 2.4.21; Compose Multiplatform 1.13.0-rc01; Material 3 1.13.0-rc01; Coil 3.6.3.

**Spec:** `docs/superpowers/specs/2026-12-03-library-experience-redesign-design.md`

## Global Constraints
- Keep all four destinations and independent scroll states.
- Preserve Saved search, section/type/genre/year/watched filters, sort semantics, density preferences and grid/list/shelf modes.
- Preserve Downloaded queue/progress/retry/storage, Cloud provider/type/search/file-selection, and Servers loading/empty/error/retry behavior.
- Production and Liquid Glass Studio use the same controls; preview state stays local.
- No new dependencies or version changes; shared UI remains in commonMain.
- Localize new/changed strings in English and French.
- Do not run Gradle tests/builds/benchmarks/CI or device/simulator checks until explicitly authorized.
- Do not merge or push to main-build-testing without explicit authorization.

## Review Focus
- Search expanded/collapsed while a non-empty query exists: query must remain visible and never be silently discarded.
- Removing A–Z must not change projection order, active filters, list/grid scroll state or item selection.
- Draft filter-sheet changes must not mutate applied state until Apply; Cancel must restore the original state.
- Active filter chips must remain visible, removable and truthful when a selected value is no longer in the available facet list.
- Long localized labels, RTL, large text and compact width must not clip controls or reduce poster cells below safe geometry.

---

### Task 1: Remove alphabet navigation without touching collection semantics

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDisplaySettings.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibrarySavedContent.kt`
- Modify: English/French resource files
- Modify/remove: alphabet navigation tests and obsolete plan/spec statements

**Interfaces:**
- Preserve `LibraryVerticalProjection.entries`, sort/filter/query behavior and `LibraryModeScrollStates`.
- Remove only `LibraryLetterJump`, `libraryLetterJumps`, `shouldShowLibraryLetterRail`, `libraryJumpScrollIndex`, `LibraryLetterRail` and their screen state/overlay usage.

- [ ] Add/adjust tests proving sorted projection order and grid/list positions are unchanged without alphabet jump support.
- [ ] Remove the desktop rail, phone launcher, overlay, scrim and mobile rail state from `LibraryScreen.kt`.
- [ ] Remove A–Z helper types/functions from `LibraryDisplaySettings.kt` and rail composable/imports from `LibrarySavedContent.kt`.
- [ ] Remove now-unused localized strings and generated resource imports only after checking all references.
- [ ] Keep density settings and existing list/grid behavior intact.

**Expected result:** No permanent rail, floating A–Z launcher or hidden alphabet overlay; normal browsing remains full width.

### Task 2: Rework Saved controls into a progressive, compact hierarchy

**Files:**
- Modify: `LibrarySavedContent.kt`
- Modify: `LibraryScreen.kt`
- Modify: `LiquidGlassLibraryPreview.kt`
- Modify: English/French strings
- Test: `LibrarySavedContentTest.kt`, `LibrarySavedFiltersTest.kt`, Studio preview tests

**Interfaces:**
- Keep `LibrarySavedControls` as the shared production/Studio entry point.
- Keep current query/facet/sort callbacks and `LibraryVerticalProjection` as the source of truth.
- Add a small pure draft/apply/cancel filter-state reducer only if required; do not create a second projection or repository.

- [ ] Add tests for filter draft state, Apply, Cancel, Clear all, selected values missing from current options and active chip removal.
- [ ] Replace the expanded permanent facet rows with a single contextual Filters action and a sheet/dialog using the exact Material3 API available in the pinned dependency.
- [ ] Keep primary section/type/sort controls concise and preserve separate sort semantics.
- [ ] Keep active facet summary visible and individually removable outside the sheet.
- [ ] Keep search collapsed by default; tapping search reveals a clearly scoped Saved field; non-empty queries keep the field visible until cleared.
- [ ] Move density selection alongside the layout-mode choice or into a compact layout options control, avoiding a separate permanent row.
- [ ] Update scroll-anchor compensation to use actual measured chrome rather than fixed guessed insets.
- [ ] Mirror every interaction in Studio using local fixture state only.

**Expected result:** A short, clear control area above the poster collection; advanced filtering is available without permanently consuming poster space.

### Task 3: Responsive polish, parity and documentation

**Files:**
- Modify: `LibraryScreen.kt`, `LibrarySavedContent.kt`, `LibraryDestinationLayout.kt` only where needed
- Modify: `LiquidGlassLibraryPreview.kt` and preview tests
- Modify: `docs/superpowers/plans/2026-12-03-library-ux-follow-up.md`
- Add/update focused tests

- [ ] Verify adaptive layout uses measured width/font scale and preserves minimum poster-cell geometry.
- [ ] Verify Saved/Downloaded/Cloud/Servers each retain their distinct information hierarchy and state ownership.
- [ ] Verify Studio selectable surfaces correspond to visible production-equivalent controls.
- [ ] Audit English/French strings, RTL, accessibility semantics, focus, touch targets and reduced-motion behavior by source inspection.
- [ ] Record all unexecuted runtime/device verification explicitly; do not claim tests/builds pass.
- [ ] Commit as cohesive feature changes on the isolated work branch; do not merge or push to integration branch.

**Expected result:** The redesigned Library remains consistent across phone/tablet sizes and the Liquid Glass Studio preview accurately reflects production behavior.

