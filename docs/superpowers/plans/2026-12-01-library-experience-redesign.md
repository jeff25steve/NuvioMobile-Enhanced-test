# Library Experience Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use `superpowers:executing-plans` to implement this plan task-by-task. The work is divided into three substantial, reviewable commits; do not turn each file or cosmetic adjustment into its own commit.

**Goal:** Deliver the approved four-destination Library redesign with one navigation owner, isolated scroll state, restored Saved filters, clearer download/offline hierarchy, and an accurate four-mode Liquid Glass Studio preview.

**Architecture:** Keep Library repositories, provider APIs, download engines and server data contracts intact. Refine the presentation shell and mode projections, extracting small pure/state helpers where they create testable boundaries. Keep the existing Nuvio Liquid Glass source/consumer architecture and make the Studio preview reuse production components rather than static lookalikes.

**Tech Stack:** Kotlin 2.4.21; Compose Multiplatform 1.13.0-rc01; Material 3 1.13.0-rc01; Kyant Backdrop 2.0.1; Coil 3.6.3; Kotlin serialization; existing Nuvio Compose UI, state and resource systems.

**Spec:** [`docs/superpowers/specs/2026-12-01-library-experience-redesign-design.md`](../specs/2026-12-01-library-experience-redesign-design.md)

## Global Constraints

- Target repository: `jeff25steve/NuvioMobile-Enhanced-test`; target branch: `main-build-testing`.
- Branch baseline at plan creation: `ee0c2f16d743324b8e702095408b376781abfd4f`; re-read the branch head before every commit and reject stale updates.
- Kotlin remains `2.4.21`; Compose Multiplatform and Material 3 remain `1.13.0-rc01`; Kyant Backdrop remains `2.0.1`; Coil remains `3.6.3`.
- Do not add, remove or upgrade dependencies for this redesign.
- Preserve Library repositories, profile isolation, provider ordering, sync, metadata hydration, download scheduling/transfers/storage, Cloud APIs, Server APIs, playback hand-off and persisted settings formats.
- Keep Android and iOS supported from commonMain; verify platform-specific controls and fallbacks separately.
- Use current Nuvio typography, spacing, poster metrics, colours, icons and shapes. Do not introduce a parallel design system or decorative effects without a user-facing purpose.
- Liquid Glass remains in the functional/navigation layer. Do not add glass to poster cards or ordinary content rows.
- Keep preview fixtures local to the Studio preview. They must never read or mutate real accounts, repositories, credentials, saved items or download records.
- Preserve existing surface IDs and user customisations. Do not silently force Liquid Glass on or change persisted preferences.
- No build, test, benchmark, CI workflow or release is authorised by this plan. Tests must be authored with the changes, but execution of Gradle verification is held until the owner explicitly authorises it.
- Use the three commit messages specified below. Each commit contains its production changes and its focused regression tests; do not create one commit per file.

## Review Focus

1. **Mode switching during a fling or after process recreation:** the selected destination must restore its own scroll position and must never inherit another mode's offset. Pin this with `LibraryModeScrollStatesTest.switchingModesRestoresEachDestinationScrollPosition`.
2. **Long labels, large text and resizable windows:** navigation and Saved filters must remain reachable without clipping or overlapping when width or font scale changes. Pin selector ownership and adaptive grid breakpoints in Task 1, and filter-row visibility in Task 2.
3. **Mixed download state for one series:** downloading, queued, paused, failed and completed episodes can coexist. Failed-only series must remain visible as an attention state; completed titles must not be duplicated in the active shelf. Pin this with `LibraryDownloadedContentTest.failedOnlySeriesRemainsInActiveShelf` and `activeTitlesAreExcludedFromCompletedSections`.
4. **Cloud/server churn:** provider credentials can disappear while Cloud is open, a refresh can fail, and two servers can expose libraries with the same display title. The user must not become trapped in stale results or encounter duplicate LazyColumn keys. Keep the existing Cloud projection tests and add `LibraryServerContentTest.serverShelfKeysIncludeConnectionAndLibraryIdentity`.
5. **Glass source lifetime and contrast:** a Library can remain composed while inactive, a Cloud background can be bright or missing, and Saved posters can change behind pinned controls. Inactive screens must not keep recording; active controls must keep readable fallbacks. Pin this with `LibraryGlassLayoutTest.inactiveLibraryDoesNotCaptureAnyBackdrop` plus the existing backdrop-capture tests.

---

## File and component map

### Task 1 — shared Library shell and viewport state

- **Create** `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDestinationLayout.kt`: pure destination-to-navigation-slot policy.
- **Create** `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScrollStates.kt`: four independently remembered `LazyListState` instances and mode lookup.
- **Modify** `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`: one source-switch owner, per-mode list state, shared width-aware poster-grid logic.
- **Create** `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryDestinationLayoutTest.kt`: pure selector-ownership tests.
- **Create** `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibraryModeScrollStatesTest.kt`: Compose state-isolation tests.
- **Retain and extend** `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryGlassLayoutTest.kt`: Saved insets and selector-slot policy.

### Task 2 — destination content, Saved filters and download/offline hierarchy

- **Modify** `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibrarySavedContent.kt`: restore actual responsive composition of `leadingChips` and `facetChips`; add clear-filter action.
- **Modify** `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDisplaySettings.kt`: presentation-only clear method preserving layout and sort.
- **Modify** `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`: mode-specific Downloaded projection and active/completed ordering.
- **Modify** `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDownloadedContent.kt`: projection of unfinished/attention entries versus completed offline sections; failed-series visibility.
- **Create** `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryDownloadedContentTest.kt`: download projection and mixed-state tests.
- **Create** `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibrarySavedContentTest.kt`: restored filter-row presence and clear-action tests.
- **Extend** `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryDisplaySettingsTest.kt`: verify clear semantics preserve layout/sort.
- **Modify** `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryServerContent.kt`: collision-resistant shelf keys.
- **Extend** `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryServerContentTest.kt`: duplicate display-name identity test.
- **Modify as needed** the Cloud toolbar portion of `LibraryScreen.kt`; retain existing Cloud projection and connection semantics. Do not alter Cloud repository or provider code.

### Task 3 — four-mode Studio, glass lifecycle and final interaction polish

- **Create** `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/LiquidGlassLibraryPreview.kt`: extracted Library Studio preview and local fixtures for all four destinations.
- **Modify** `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/LiquidGlassPreviewSizing.kt`: pure mode-to-preview-surface selection helpers.
- **Modify** `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/LiquidGlassSurfacesSettingsSheet.kt`: call the extracted preview and remove its inline Library preview implementation.
- **Extend** `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/settings/LiquidGlassPreviewSizingTest.kt`: all-mode preview/surface-selection tests.
- **Modify** `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt` and `LibraryGlassLayoutTest.kt`: gate Library backdrop capture on the existing screen-active signal.
- **Do not modify** `core/ui/glass/LiquidGlass.kt` unless a specific defect is demonstrated by the Library tests or an actual-device trace.

---

## Task 1: Shared Library shell and viewport state

**Commit:** `refactor(library): unify navigation and viewport state`

**Interfaces:**

- `LibrarySourceSwitchSlot` is an internal enum with `SAVED_PINNED_OVERLAY` and `STANDARD_HEADER`.
- `librarySourceSwitchSlot(mode: LibraryViewMode): LibrarySourceSwitchSlot` returns the one permitted visual owner for the active destination.
- `LibraryModeScrollStates` stores `saved`, `downloaded`, `cloud` and `servers` as separate `LazyListState` values. `forMode(mode: LibraryViewMode): LazyListState` returns the active state; `all(): List<LazyListState>` returns all four for lifecycle cleanup.
- `rememberLibraryModeScrollStates(): LibraryModeScrollStates` remembers four `rememberLazyListState()` instances unconditionally and in a stable order.

- [ ] **Step 1: Add failing source-switch ownership tests.**

  Create `LibraryDestinationLayoutTest.kt` with `sourceSwitchHasExactlyOneOwnerAcrossAllModes`. Assert Saved maps to `SAVED_PINNED_OVERLAY`; Downloaded, Cloud and Servers map to `STANDARD_HEADER`.

- [ ] **Step 2: Run the focused common test and confirm it fails.**

  Run after test execution is authorised: `./gradlew :composeApp:testAndroidHostTest`.

  Expected before implementation: unresolved `LibrarySourceSwitchSlot` / `librarySourceSwitchSlot`.

- [ ] **Step 3: Implement `LibrarySourceSwitchSlot` and `librarySourceSwitchSlot(mode)`.**

  Put the pure mapping in `LibraryDestinationLayout.kt`. Do not add layout, animation or repository dependencies to the helper.

- [ ] **Step 4: Add failing Compose scroll-state isolation coverage.**

  Create `LibraryModeScrollStatesTest.switchingModesRestoresEachDestinationScrollPosition`. Compose a small test host using `rememberLibraryModeScrollStates()` and `LazyColumn(state = states.forMode(activeMode))`. Scroll Saved, switch to Downloaded and scroll it, then return to Saved. Assert each state's first visible index remains independent. Also verify the other two destinations start at their own initial position.

- [ ] **Step 5: Implement `LibraryModeScrollStates` and `rememberLibraryModeScrollStates()`.**

  Add them to `LibraryScrollStates.kt`. Use four normal `rememberLazyListState()` calls so Compose's existing saver handles configuration/process recreation. Do not store list contents or model objects in saveable state.

- [ ] **Step 6: Give the production Library exactly one destination selector.**

  In `LibraryScreen.kt`:
  - Replace the single shared `rememberLazyListState()` with `rememberLibraryModeScrollStates()`; pass `states.forMode(sourceMode)` into `NuvioScreen(listState = ...)`.
  - Use `librarySourceSwitchSlot(sourceMode)` to render Saved's switch only in the pinned overlay and the other three modes' switch only in the standard header.
  - Remove the other selector render sites. Keep `sourceSwitchTrailingActions` on the one visible instance so Saved layout/calendar/list actions and Cloud/Downloads contextual actions are not lost.
  - Keep the existing Saved top-inset reservation and pinned-filter placement; do not remove the sibling overlay or merge it into the scrolling list.
  - When the Library becomes inactive, stop all four remembered list states, not only whichever one happened to be visible at the time.

- [ ] **Step 7: Use the existing width-aware poster-grid helper.**

  Replace the Library-only `libraryGridColumnCount(isLandscape, isTablet)` calculation with `rememberPosterGridColumnCount(maxWidth)` from `features/home/components/PosterGrid.kt`. This uses the actual available viewport width while retaining Nuvio's existing portrait/landscape/tablet column policy. Remove the now-unused Library helper and imports. Do not invent a second set of poster width thresholds.

- [ ] **Step 8: Extend the layout tests.**

  Add assertions that the Saved content top inset still reserves the pinned switch and filter rows, while Downloaded/Cloud/Servers do not receive Saved-only insets. Keep all existing tests in `LibraryGlassLayoutTest.kt`.

- [ ] **Step 9: Review and commit Task 1 as one coherent change.**

  Before commit, review the complete diff for exactly one selector call path per mode, four distinct list states, preserved Saved overlay order and unchanged settings persistence. Commit production files and tests together using the Task 1 message above.

---

## Task 2: Destination content, Saved filters and download/offline hierarchy

**Commit:** `feat(library): refine destination content and download states`

**Interfaces:**

- `DownloadedLibraryEntry(val libraryItem: LibraryItem, val activeCard: ActiveDownloadCard)` carries the source item for existing poster/detail actions and the active status card for progress rendering.
- `DownloadedLibraryProjection(val activeEntries: List<DownloadedLibraryEntry>, val completedSections: List<LibrarySection>)` partitions the current Downloaded destination without changing the source `DownloadItem` model.
- `projectDownloadedLibrary(sections: List<LibrarySection>, downloadItems: List<DownloadItem>): DownloadedLibraryProjection` preserves section order, deduplicates titles and separates unfinished/attention items from completed offline titles.
- `LibraryDisplaySettingsRepository.clearFilters()` clears only Saved's selected section/type; it must not change layout mode or sort option. Screen-local genre/year/watched filters are cleared by the screen callback.
- `libraryServerShelfKey(ref: ServerLibraryRef, sectionKey: String): String` includes connection and library identity as well as the section key.

- [ ] **Step 1: Add failing Saved-filter composition tests.**

  Create `LibrarySavedContentTest.librarySavedControlsRenderExpectedFilterRows` in `androidHostTest`. Host the real `LibrarySavedControls` with representative vertical projection data and assert the List, Type, Sort, Genre, Year and Watched controls are exposed when their corresponding values are present. Add a horizontal-layout case asserting its supported leading controls remain available. Use localized strings or stable test tags; do not add visible debug labels.

- [ ] **Step 2: Restore the responsive filter composition.**

  In `LibrarySavedContent.kt`, preserve the existing `facetChips`, `leadingChips`, `LibraryFilterRow` and width constants, but actually compose them inside `BoxWithConstraints` and a `Column`. Restore the existing width-aware policy from commit `39c7d61f153ec1a1a144320d5ee6eb06c613e28f`: when a vertical filter set fits the capped width and minimum chip widths, compose leading and facet controls in a single shrink-to-fit `LibraryFilterRow`; otherwise compose leading controls in their horizontal row and facets in a separate row. Keep existing 8 dp spacing, 112 dp minimum chip width and 960 dp maximum row width. Preserve current glass callbacks and preview parameters; do not copy the old file wholesale.

- [ ] **Step 3: Verify filter visibility for the narrow and wide layouts.**

  Extend `LibrarySavedContentTest` with a narrow-width case proving controls remain reachable via the intended horizontally scrollable row and a wide-width case proving the filters collapse into one row without clipping. Retain the current content-inset tests; the controls must not move to the bottom of the list.

- [ ] **Step 4: Add failing Downloaded projection tests.**

  Create `LibraryDownloadedContentTest.kt`:
  - `activeTitlesAreExcludedFromCompletedSections`: a movie with an unfinished download appears once in `activeEntries` and not in any completed section.
  - `completedTitlesRemainInTheirOriginalSections`: completed titles preserve the Saved section order where applicable.
  - `failedOnlySeriesRemainsInActiveShelf`: a series whose only unfinished episodes are Failed produces an active entry with `DownloadStatus.Failed`.
  - `mixedSeriesStatesAppearOnceAndRetainSegmentProgress`: a series with completed, queued, downloading and failed episodes appears once in the active shelf and keeps the existing per-episode progress projection.

- [ ] **Step 5: Implement the Downloaded projection in `LibraryDownloadedContent.kt`.**

  Derive active entries from the already-built Downloaded `LibrarySection` titles and `activeDownloadShelfItem(item, downloadItems)`. Preserve section and item ordering. Remove active IDs from completed sections; retain only non-empty completed sections. Do not flatten or rewrite download repository state.

- [ ] **Step 6: Fix failed-only series visibility.**

  In `activeDownloadShelfItem`, treat `counts.failed > 0` as an attention state instead of returning null. Preserve current priority for actively downloading and queued episodes; when neither is present, prefer the Failed badge over a merely Paused badge so an item needing recovery is not hidden. Keep the existing status badge and active/queued dialog retry path; do not invent a new retry engine.

- [ ] **Step 7: Add the active shelf ahead of completed offline media.**

  In `LibraryScreen.kt`, derive `DownloadedLibraryProjection` when the active mode is Downloaded. Render a compact active shelf using the existing `ActiveDownloadPosterCard` and the same pause/resume callback. Keep the active/queued dialog accessible. Render `completedSections` below under the existing `downloads_section_downloaded` title. When there are only active items, show the active shelf without the misleading empty-library state. When there are no active or completed items, retain the existing Downloaded empty state.

  Preserve the existing detail/play action for poster items and completed download opening. Do not show an item in both shelves.

- [ ] **Step 8: Add a reliable Saved clear-filters action.**

  Add `LibraryDisplaySettingsRepository.clearFilters()` in `LibraryDisplaySettings.kt`; it clears `selectedSectionKey` and `selectedType` and persists only when values changed. Add `libraryHasActiveSavedFilters(...)` as a pure helper that accounts for section, type, genre, year and watched state. Pass `onClearFilters` into `LibrarySavedControls`; display a compact `Res.string.action_clear` action only when one or more facets are active. Its screen callback also clears the local genre, year and watched values. Do not reset the user's layout or sort preference.

- [ ] **Step 9: Test Saved filter reset semantics.**

  Extend `LibraryDisplaySettingsTest` with `clearFiltersResetsSelectionWithoutChangingLayoutOrSort`. Extend `LibrarySavedContentTest` with `clearActionIsVisibleOnlyWhenAFacetIsActive` and assert that the ALL/default state does not show the action.

- [ ] **Step 10: Make Server shelf identity collision-resistant.**

  In `LibraryServerContent.kt`, use `libraryServerShelfKey(shelf.ref, section.key)` instead of `server-shelf:(sectionKey)`. Keep failure keys and per-shelf retry behaviour. Extend `LibraryServerContentTest` with `serverShelfKeysIncludeConnectionAndLibraryIdentity`, verifying two different server/library refs with the same display section key produce distinct keys.

- [ ] **Step 11: Refine Cloud controls without changing provider behaviour.**

  Keep `CloudLibraryToolbar` and `CloudLibrarySearchField` as the real production controls. Align provider, type, refresh and search into one coherent sticky control area; keep active selection visible and reversible; retain the current file-picker/back path and per-provider error states. Preserve existing stable item keys and stale-provider reconciliation. Do not add network requests or change provider sorting.

- [ ] **Step 12: Commit Task 2 as one coherent change.**

  Review the restored filter layout, active/completed partition, failed-only series, Saved clear action, Server keys and Cloud transitions together. Confirm no download engine, API or persisted item schema changed. Commit production files and tests together using the Task 2 message above.

---

## Task 3: Four-mode Studio, glass lifecycle and final interaction polish

**Commit:** `feat(glass): complete Library Studio preview and lifecycle`

**Interfaces:**

- `libraryStudioSelectableSurfaces(mode: LibraryViewMode, calendarVisible: Boolean): Set<LiquidGlassSurface>` returns only surfaces that actually exist in the visible preview.
- `libraryStudioPrimarySurface(mode: LibraryViewMode): LiquidGlassSurface` returns the meaningful surface to select when the user changes preview destination.
- `LiquidGlassLibraryPreview(...)` becomes an internal composable in `LiquidGlassLibraryPreview.kt`; its fixture data remains private to that file.
- The active Library backdrop helpers accept `screenActive: Boolean` (defaulting to true in pure helpers where necessary for source compatibility in tests) and return false for inactive screens.

- [ ] **Step 1: Add failing Studio surface-selection tests.**

  Extend `LiquidGlassPreviewSizingTest.kt`:
  - `savedPreviewExposesOnlySavedSurfacesAndVisibleCalendar`
  - `downloadedPreviewDoesNotExposeSavedOrCloudFilterSurfaces`
  - `cloudPreviewExposesCloudToolbarAndSearchSurfaces`
  - `serversPreviewExposesOnlyItsNavigationSurface`
  - `previewModeChangeSelectsASurfaceThatExistsInThatMode`

- [ ] **Step 2: Implement the pure Studio mode/surface mapping.**

  Add `libraryStudioSelectableSurfaces` and `libraryStudioPrimarySurface` to `LiquidGlassPreviewSizing.kt`. Preserve existing surface IDs and allow the calendar surface only when its preview is visible. Keep Cloud's existing configurable surface targets for backwards compatibility; do not create a new content-card glass target.

- [ ] **Step 3: Extract the Library preview from the large settings sheet.**

  Move `LiquidGlassCloudPreviewItem`, the Library poster/Cloud backdrop helpers and `LiquidGlassLibraryPreview` from `LiquidGlassSurfacesSettingsSheet.kt` to `LiquidGlassLibraryPreview.kt`. Keep the preview function internal and keep its fixture types private. Update the settings sheet to call the extracted composable. Preserve preview settings composition locals and current live property updates.

- [ ] **Step 4: Make the source selector expose all four preview destinations.**

  Set `showServers = true` only in the Library Studio preview. Do not change the production call, which must continue to use actual enabled-server availability. Use `libraryStudioPrimarySurface(mode)` in `onPreviewModeSelected`; do not select the Saved type-filter surface when switching to Downloaded or Servers.

- [ ] **Step 5: Build real-looking, isolated preview content for each mode.**

  Reuse production components:
  - Saved: `LibrarySourceSwitch`, `LibrarySavedControls`, poster grid and the existing calendar preview.
  - Downloaded: `ActiveDownloadPosterCard`, completed poster sections, active/completed labels and representative queued/downloading/paused/failed states.
  - Cloud: `CloudLibraryToolbar`, `CloudLibrarySearchField`, result rows and selected-file/back state.
  - Servers: the same shelf-row component and layout used by `serverLibraryContent`, populated with local preview-only fixtures.
  
  Fixtures must be deterministic and must not call repositories, servers, providers, download storage or account services. Use stable keys. The preview should allow tapping the same real control to select the matching existing surface recipe.

- [ ] **Step 6: Test inactive Library backdrop capture.**

  Extend the pure capture policy helpers in `LibraryScreen.kt` with `screenActive`. Pass `LocalScreenActive.current` from the real screen into static, scrolling-content and combined capture decisions. Extend `LibraryGlassLayoutTest` with `inactiveLibraryDoesNotCaptureAnyBackdrop`; verify all three capture paths return false when inactive, even if glass is enabled and a surface preference is on.

- [ ] **Step 7: Keep material and motion restrained.**

  Do not add glass to Downloaded posters, Server shelves or ordinary Cloud content rows. Keep the single shared navigation surface, existing Saved/Cloud control surfaces, standard content materials and solid fallbacks. Reuse existing press/selection feedback. If a new transition is needed, use a short opacity/selection response and respect `systemReduceMotionEnabled`; do not add full-screen parallax, continuously animated blur or a second glass renderer.

- [ ] **Step 8: Run static and test review before the final commit.**

  Review the extracted preview for missing imports/private visibility, verify each mode exposes only its own available surface targets, and verify fixture data cannot reach production repositories. Keep the existing `LiquidGlassPreviewSizingTest` recipes and `LibraryGlassLayoutTest` capture tests intact.

- [ ] **Step 9: Commit Task 3 as one coherent change.**

  Commit the Studio extraction, four-mode fixture preview, capture lifecycle gate and tests together using the Task 3 message above.

---

## Verification commands (held for explicit authorisation)

The Gradle module defines `androidHostTest` with Compose UI test dependencies and an iOS simulator test task. When the owner authorises test execution, start with:

```bash
./gradlew :composeApp:testAndroidHostTest
```

Then, when an iOS simulator is available and the owner authorises it:

```bash
./gradlew :composeApp:iosSimulatorArm64Test
```

Do not trigger aggregate build, APK/AAB, iOS distribution or CI tasks as a substitute for these focused tests. No performance claim is acceptable without a real-device comparison. A physical-device pass should cover at least Android Samsung hardware and an iPhone/iPad target, with scrolling media beneath glass, artwork changing, and the Library inactive while another destination is foregrounded.

## Self-review against the approved design

- **Intent and goals:** Task 1 supplies the unified shell and state ownership; Task 2 provides destination-specific Saved/Downloaded/Cloud/Servers presentation; Task 3 finishes the Studio and material lifecycle.
- **Non-goals:** no repository, provider, server, download engine, playback or dependency rewrites are planned.
- **Approaches:** implements the approved cohesive-shell/destination-specific approach, not a Saved-only polish or generic one-template screen.
- **Responsive/accessibility:** Task 1 uses the existing width-aware poster grid and one consistent selector slot; Task 2 restores the Saved filters' width-aware composition and keeps textual filter actions; Task 3 reuses existing semantic controls and respects reduced-motion behaviour.
- **Scroll and pinned chrome:** four independent saveable list states coexist with the Saved pinned overlay and Cloud sticky toolbar; existing content insets remain tested.
- **Liquid Glass:** Task 3 retains Nuvio's renderer and surface preferences, adds no glass to content cards, and gates capture on `LocalScreenActive`.
- **Studio:** all four modes receive deterministic fixtures and production controls; selection surfaces are constrained by the active preview.
- **Review Focus coverage:** Task 1 covers mode scroll isolation, selector ownership and width-based grids; Task 2 covers Saved filter visibility, mixed downloads, filter reset and duplicate server keys; Task 3 covers all preview modes and inactive capture.

### Known implementation/verification limit

The installed Context7 source for Compose Multiplatform is not tagged specifically to the repository's `1.13.0-rc01` pin, and the Backdrop documentation does not identify a `2.0.1`-specific API snapshot. The implementation therefore must reuse APIs already present in the branch and verify any new calls against the pinned source/dependency metadata before writing them. The connected repository workflow currently provides GitHub file/tree/commit operations, not a local Gradle runtime; do not claim a test passed unless a supported runner is actually used and returns success.


---

## Implementation handoff — 2026-12-01

Implementation is authored on `work/library-experience-redesign` and is ready for final integration review. The feature work is grouped into four substantive implementation commits plus one focused regression-test hardening commit:

- Shared destination selector ownership, independent scroll state, width-aware poster grid and inactive backdrop lifecycle.
- Responsive Saved filters, a non-destructive Clear action, active/completed Downloaded partition, failed-only series visibility, and unique server shelf keys.
- Four-mode Liquid Glass Studio preview extracted to its own file, with deterministic local Downloaded and Servers fixtures and mode-aware surface selection.
- Regression coverage for Saved control composition, clear semantics, per-mode scroll retention, download projection and metadata hydration, server keys, preview surface selection, and inactive capture.

**Verification status:** tests and builds have not yet been executed. The repository connector does not provide a local Gradle runtime. The completed integration update is intended to trigger the repository's configured Android and iOS CI workflows once; test/build status must be taken from those workflow results, not inferred from the source diff.
