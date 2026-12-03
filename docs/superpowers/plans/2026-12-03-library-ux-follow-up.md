# Library UX Follow-up Implementation Plan

> **For agentic workers:** execute task-by-task on the existing isolated feature branch. Tests are added before production changes. Gradle execution remains owner-gated.

**Goal:** Improve the everyday Library experience by keeping active filter choices visible, making Cloud filters globally reversible, surfacing offline storage usage and its true location, and ensuring destination navigation never leaves the selected tab clipped.

**Architecture:** Reuse the current Saved projection, Cloud filter callbacks, download-size accounting and platform storage stats. Keep each change presentation-only; do not modify repository/provider/playback behavior or storage permissions. Use the existing DeviceStorageBar rather than implementing a second storage meter.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform 1.13.0-rc01, Kotlin 2.4.21, Material 3 1.13.0-rc01, Kyant Backdrop 2.0.1.

**Spec:** `docs/superpowers/specs/2026-12-01-library-experience-redesign-design.md`

## Global Constraints

- Preserve the four Library destinations and their independent scroll state.
- Preserve repositories, providers, domain models, playback, download transfer semantics and persisted preferences.
- Do not add dependencies or upgrade pinned versions.
- Reuse Nuvio tokens, dropdown patterns, existing storage stats and existing resource conventions.
- Add English/French parity for new visible strings.
- Do not run Gradle tests, builds, benchmarks or CI until the owner explicitly authorizes verification.
- Do not merge this branch or push changes to `main-build-testing` without explicit authorization.

## Review Focus

- A collapsed Saved filter panel must disclose the *values* already applied, not merely a count.
- A Cloud result list with active filters must provide an obvious single-action reset before it reaches the zero-results state.
- A selected source tab that is only partially visible must be brought fully into the viewport; right-to-left and long localized labels must remain usable.
- Downloaded must report actual bytes on disk, distinguish the configured folder from the default device location, and never fabricate free-space values for custom Android storage access.

---

### Task 1: Keep active Saved facets visible while collapsed

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibrarySavedContent.kt`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibrarySavedContentTest.kt`

**Interface:** Extend the internal facet renderer to support showing only selected Genre, Year and Watched facets in the collapsed state. Expanded state continues to show all available facets.

- [x] Add a host test with selected genre, year and watched state; assert the selected chips remain visible while collapsed, unselected “All” chips remain hidden, and the same controls remain available after expansion.
- [x] Render active facet chips in one horizontally scrollable row between the More/Fewer row and the poster viewport.
- [x] Preserve the current primary/secondary filter hierarchy and clear action.
- [x] Commit the regression and implementation separately.

**Expected result:** People can see and amend the filters that are shaping their collection without opening the secondary filter panel.

### Task 2: Make Cloud filters globally reversible while results exist

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Modify: `composeApp/src/commonMain/composeResources/values/strings.xml`
- Modify: `composeApp/src/commonMain/composeResources/values-fr/strings.xml`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibraryCloudToolbarTest.kt`

**Interface:** Add an optional clear-filters action to `CloudLibraryToolbar`; default it off so existing Studio preview and other callers remain unchanged. Production supplies the active-filter state and `clearCloudLibraryFilters` callback.

- [x] Add a host test that the Clear filters action appears only when requested and invokes the supplied callback.
- [x] Show a compact, right-aligned localized action below the provider/type row when provider, type or query is active.
- [x] Reuse the single reset function that clears provider, type and query together; keep the zero-results Clear action intact.
- [x] Commit the regression and implementation separately.

**Expected result:** Cloud filters can be reset in one tap regardless of whether the current filters happen to produce results.

### Task 3: Make Downloaded storage and location truthful

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDownloadedContent.kt`
- Modify: `composeApp/src/commonMain/composeResources/values/strings.xml`
- Modify: `composeApp/src/commonMain/composeResources/values-fr/strings.xml`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibraryDownloadedContentTest.kt`

**Interface:** Add a location-kind parameter to `LibraryDownloadedSummary` and a small pure byte-total helper using the existing `DownloadItem.sizeOnDiskBytes` extension. Display the existing `DeviceStorageBar` below the summary.

- [x] Add tests for default-device versus custom-folder labels, plus actual byte totals for completed and partial downloads.
- [x] Observe the device-level `DownloadsSettingsRepository.downloadLocationUri` after ensuring it is loaded.
- [x] Add `DeviceStorageBar` to the Downloaded lazy content using the sum of on-disk bytes. Keep it alongside the summary only when downloaded/active content exists.
- [x] Display the configured location generically as “Custom folder”; never expose a persisted URI or claim the URI is valid.
- [x] Preserve platform safeguards: Android custom-folder stats return unavailable values, so the existing bar must show app-download usage without inventing filesystem free/total values.
- [x] Commit the regression and implementation separately.

**Expected result:** Downloaded identifies the real configured location and shows how much space Nuvio's offline media occupies.

### Task 4: Reveal a source tab when it is only partially visible

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDestinationLayout.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryDestinationLayoutTest.kt`

**Interface:** Add a pure `librarySourceTabIsFullyVisible(itemStartPx, itemEndPx, viewportStartPx, viewportEndPx)` predicate and use it with the current `LazyListLayoutInfo`.

- [x] Add tests for fully visible, left-clipped, right-clipped and zero-width items.
- [x] In the fallback source selector, animate to the selected item whenever it is missing or not wholly inside the layout viewport.
- [x] Preserve the native segmented-control path and one-line scrollable layout.
- [x] Commit the regression and implementation separately.

**Expected result:** The selected destination label is fully readable after switching, including when a previous scroll position left it partly clipped at a viewport edge.

### Task 5: Preserve retry access for mixed-status series

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDownloadedContent.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryDownloadedContentTest.kt`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibraryDownloadedContentTest.kt`

**Interface:** Expose the failed-episode count on a series' active-download card. Keep the existing primary pause/resume action and show a second Retry control when failed episodes coexist with queued/downloading/paused episodes.

- [x] Add projection and host UI regression coverage for mixed-status series.
- [x] Show Retry as a secondary poster action without replacing Pause/Resume.
- [x] Retry only failed episodes for a series; do not silently resume unrelated paused episodes.
- [x] Commit regression coverage and implementation separately.

**Expected result:** A failed episode remains recoverable from the series card even while other episodes continue downloading.


### Task 6: Make Cloud browsing easier to scan and act on

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Modify: `composeApp/src/commonMain/composeResources/values/strings.xml`
- Modify: `composeApp/src/commonMain/composeResources/values-fr/strings.xml`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibraryCloudContentTest.kt`

**Interface:** Add `CloudLibraryResultsHeader(resultCount: Int)`; retain the existing Cloud projection and callbacks.

- [x] Add UI coverage for singular/plural result counts, provider/type identity, prominent card playback, and file-row selection.
- [x] Separate provider/type identity from file-summary and status lines in Cloud cards.
- [x] Make the primary card Play action a distinct 48 dp target while retaining whole-card activation.
- [x] Give playable file rows an 80 dp minimum row height, a contained file icon and a visible trailing Play affordance.
- [x] Show the filtered match count above non-empty results.
- [x] Localise new result-count copy in English and French.
- [x] Keep production and Studio preview on the same shared Cloud row components.

**Expected result:** People can identify where each item came from, what kind of item it is, how many files are playable, and which area starts playback without reading a dense, truncated metadata line.



### Task 7: Add a genuinely local Saved-library search

**Files:**
- Modify: `LibraryDisplaySettings.kt`, `LibrarySavedContent.kt`, `LibraryScreen.kt`
- Modify: `LibraryStudioSavedPreview.kt`, `LiquidGlassLibraryPreview.kt`
- Modify: English and French common resources
- Test: `LibrarySavedFiltersTest.kt`, `LibrarySavedContentTest.kt`, `LibraryStudioSavedPreviewTest.kt`

**Interface:** Add `filterLibrarySectionsByQuery(sections, query)`; add optional `searchQuery: String = ""` to `buildLibraryVerticalProjection` and the Studio fixture projection; add query and change callback to `LibrarySavedControls`.

- [x] Add test-first coverage for case-insensitive title matching, section preservation, blank-query identity, search combined with genre filtering, the active-filter reset condition and the Studio fixture projection.
- [x] Add a full-width, standard-surface Search field to Saved controls with a leading Search icon, explicit Saved scope, IME Search action and a trailing clear action only while text is present; include the field in the timeout inset fallback used for scroll-anchor compensation.
- [x] Filter horizontal poster shelves and vertical/list entries using the same trimmed, case-insensitive title match; intersect search with existing type, genre, year and watched filters.
- [x] Keep search state scoped to Saved, preserve it while switching destinations, and leave Cloud search, global search, source data, sorting and release-calendar data untouched.
- [x] Make Clear filters reset Saved query and existing Saved facets together; clearing the search field alone preserves the other facets.
- [x] Replace a blank zero-result screen with a localized no-match state that includes the query and offers the appropriate reset action.
- [x] Update the Liquid Glass Studio fixture state and shared production controls so the preview search is interactive and does not touch live account data.

**Expected result:** People can quickly find a title in a large Saved list without leaving the Library; a query combines predictably with existing facets, and a no-match state explains what happened and how to recover.



### Task 8: Make Cloud card actions truthful and screen-reader clear

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Modify: English and French common resources
- Modify: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibraryCloudContentTest.kt`

**Interface:** Cloud item card and playable file row each expose one action label that includes the item/file title.

- [x] Add regression coverage for one-playable-file direct playback, multi-file chooser navigation, and named file-row actions.
- [x] Use “Play [title]” for single-file cards and “Choose a file for [title]” for multi-file cards.
- [x] Keep the card as the one interactive action target; render its trailing icon as a non-interactive visual cue and use a forward chevron when the card opens a chooser.
- [x] Give each file row a single named Play action, removing the duplicate decorative icon description.
- [x] Localise the action descriptions in English and French without changing playback or file-selection callbacks.

**Expected result:** The visual cue, accessible action name and resulting interaction agree. People do not hear “Play” when the next step is actually choosing a file, and nested controls no longer expose duplicate actions.

## Verification and handoff

- Static source/diff review only during this task.
- Gradle host tests, iOS/Android builds, device screenshots and accessibility checks remain pending until explicitly authorized.
- In the final report, distinguish committed test coverage from tests that have actually executed.


## Implementation notes — 2026-12-03

All four implementation tasks are committed on `work/library-studio-correction-20261202`:

- **Task 1 — Saved facets:** collapsed filter UI now shows the selected Genre, Year and Watched values in a compact horizontal row. The menu preserves each selected value as a removable option even when it is absent from the current facet projection.
- **Task 2 — Cloud filters:** a localized Clear filters action is shown whenever provider, type or query filters are active, even while matches remain. It reuses the shared reset for provider/type/query. The Liquid Glass Studio preview derives the same visibility from its preview provider/type/query state and clears any focused item/file selection with the reset.
- **Task 3 — Downloaded storage:** the destination now uses the existing DeviceStorageBar with actual download bytes from `DownloadItem.sizeOnDiskBytes`. The summary reflects the device-level configured download-location setting with “This device” or “Custom folder”; no persisted URI is shown. Android's existing unavailable-stat behavior for custom SAF folders remains intact.
- **Task 4 — Source-tab visibility:** the fallback LazyRow checks the selected item's full bounds against the layout viewport, not merely whether the key exists in visibleItemsInfo, and scrolls the tab into view when partially clipped.

Regression coverage was added for selected Saved facets, Cloud Clear filters visibility/action, offline location and byte totals, and full source-tab visibility. Studio reuses the tested Cloud toolbar component and now mirrors the active-filter state.

**Verification status:** static source review only. The new/updated tests have not been executed. Gradle host tests, iOS/Android builds, device screenshots, TalkBack/VoiceOver, RTL, dynamic-type and reduced-motion checks remain pending explicit owner authorization.


## Implementation notes — mixed-status series recovery

Task 5 is implemented in two commits after its regression coverage:

- The series projection now exposes `failedEpisodeCount` independently of the card's headline status.
- A series that is downloading/queued/paused and also has failed episodes keeps its existing Pause/Resume control and gains a separate 48 dp Retry action at the lower corner. Failed-only cards keep the existing upper-corner Retry action.
- Series retry selection is isolated in `failedSeriesDownloadIds`, which returns only failed episodes belonging to the selected show. Paused/queued/completed episodes and failures from other shows are excluded.
- Regression tests cover mixed-status card actions, failed-episode projection and precise retry-ID selection.

These tests are committed but **not executed**. The build, host-test and device verification authorization gate remains in force.


## Implementation notes — Cloud browsing hierarchy

Task 6 updates shared production/Studio Cloud components. Result counts appear above non-empty filtered results; cards separate provider/type from playable-file and status information; the primary play affordance is larger and distinct; file-choice rows have a clearer icon/name/size/action hierarchy and larger tap area. English and French result-count labels are included. UI regression cases are committed but remain unexecuted under the owner’s verification gate.


## Implementation notes — Saved title search

Task 7 adds a query scoped to the Saved destination. Horizontal shelves filter by title while preserving their section structure; vertical poster grids and the dense list intersect title search with their existing type, genre, year and watched filters. The search field is part of the Saved controls, and the same production field is interactive in the isolated Liquid Glass Studio fixture. Query clearing leaves other filters intact; the Clear filters/no-results reset clears the full Saved filter state. The measured pinned chrome includes the new field, and the timeout fallback inset was increased to account for its height. English and French copy is included.

Regression tests were added first for case-insensitive matching, blank queries, facet intersection, reset visibility and Studio fixture search. They remain unexecuted under the existing verification gate.


## Implementation notes — truthful Cloud card actions

Task 8 aligns the Cloud card's action semantics with its actual callback. A one-file card exposes a direct Play action; a multi-file card exposes a Choose file action and uses a forward cue. The outer card remains the sole interaction target, and each file row exposes one named Play action. English/French labels and host UI regression cases are included; they remain unexecuted under the owner verification gate.


## Follow-on — progressive disclosure for Saved search (3 December 2026)

### Evidence

- Apple's [Search Fields guidance](https://developer.apple.com/design/human-interface-guidelines/search-fields) (updated 8 June 2026) describes a toolbar search button that expands into a field when activated, adapting between button and field according to available space.
- Apple's [Layout guidance](https://developer.apple.com/design/human-interface-guidelines/layout) (updated 9 September 2026) recommends progressive disclosure when controls begin to crowd content and keeping related actions consistently grouped.
- Plex users discussing the 2026 interface repeatedly criticised extra steps to reach their libraries and control-heavy layouts: [Plex navigation feedback](https://www.reddit.com/r/PleX/comments/1vqwk5v/navigation_updates_coming_to_preview_users/), [complaints about more clicks and bloat](https://www.reddit.com/r/PleX/comments/1unp07h/new_plex_interface_is_annoying/), and [the broader redesign discussion](https://forums.plex.tv/t/feedback-on-the-new-ui-for-android-tv/941827). These posts are qualitative signals, not a representative survey.
- Nuvio already has Grid, List and Shelves, saved-title search, visible active facets, and Clear filters. The concrete gap is that an unused search field permanently occupies a full row in the pinned Saved chrome.

### Product decision

Keep search one tap away in the existing Saved toolbar. Collapse the empty field into a labelled Search action; expand the existing full-width field on activation and request keyboard focus. Keep the field visible whenever a query is active, including after destination changes or saved-state restoration. The field's clear action removes only the query; the toolbar's Cancel action collapses the field only when the query is empty. Do not remove or move existing filter controls, layout actions, calendar, or active-filter chips.

### Implementation

- Added a shared LibrarySavedSearchToggle and a pure visibility rule; production Library and the Liquid Glass Studio preview use the same control.
- Added focus-on-open with common Compose focus APIs; closing clears focus so the keyboard can dismiss.
- Reused the pinned chrome's measured-height and scroll-anchor compensation for both search disclosure and More/Fewer filters. Updated the timeout fallback inset for the optional 60 dp search row.
- Added common and host regression sources for field visibility, active-query safety, toolbar expansion/collapse, and fallback inset calculations.
- No resource strings, dependencies, repository behavior, search matching or filter semantics changed.

**Verification:** source-only review. New and existing tests remain unexecuted; no Gradle task, build, CI, simulator, or device run was performed.


## Follow-on — responsive Saved filter controls (3 December 2026)

### Evidence and product interpretation

- The Plex redesign feedback shows both sides of navigation density: users praised fast, persistent access to their own libraries, while others complained about long horizontal menus, hidden controls and extra directional actions. See the [August 2026 navigation thread](https://www.reddit.com/r/PleX/comments/1vqwk5v/navigation_updates_coming_to_preview_users/) and [September 2026 Roku feedback](https://forums.plex.tv/t/plex-experience-roku-feedback/942753). This is a TV/remote example, so the specific sidebar solution is not transferred to phones; the underlying lesson is to keep important choices discoverable.
- Android's official [Flow layouts guidance](https://developer.android.com/develop/ui/compose/layouts/flow) specifically presents FlowRow as a responsive layout for chip/filter controls that moves items onto another row when the available width runs out.
- In Nuvio, the Saved controls used horizontalScroll when three primary filters did not fit, and repeated the same pattern for active and expanded facets. That required a gesture to reach controls which are core to browsing.

### Product decision and implementation

- Keep the compact one-row treatment when all primary controls fit.
- When width or font scaling prevents the full row from fitting, wrap primary filters to additional rows instead of placing them in a horizontally scrolling strip.
- Wrap selected active facets and expanded More filters as well; don't let the user activate a hidden row and then discover its controls still need another horizontal gesture.
- The collapsed Saved search row recovers enough pinned-header height to offset the additional row only when filters need to wrap. No filter order, labels, selection semantics, sort behavior or data projection changed.
- Added host regression sources for a 280 dp viewport, verifying the primary controls, selected facets and expanded facets are rendered in a non-scrollable wrapping container.

**Verification:** source-only self-review. Host/common test sources remain unexecuted; no Gradle task, build, CI, simulator, or device run was performed.
