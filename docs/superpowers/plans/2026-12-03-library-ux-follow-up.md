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

- [ ] Add a host test with selected genre, year and watched state; assert the selected chips remain visible while collapsed, unselected “All” chips remain hidden, and the same controls remain available after expansion.
- [ ] Render active facet chips in one horizontally scrollable row between the More/Fewer row and the poster viewport.
- [ ] Preserve the current primary/secondary filter hierarchy and clear action.
- [ ] Commit the regression and implementation separately.

**Expected result:** People can see and amend the filters that are shaping their collection without opening the secondary filter panel.

### Task 2: Make Cloud filters globally reversible while results exist

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Modify: `composeApp/src/commonMain/composeResources/values/strings.xml`
- Modify: `composeApp/src/commonMain/composeResources/values-fr/strings.xml`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibraryCloudToolbarTest.kt`

**Interface:** Add an optional clear-filters action to `CloudLibraryToolbar`; default it off so existing Studio preview and other callers remain unchanged. Production supplies the active-filter state and `clearCloudLibraryFilters` callback.

- [ ] Add a host test that the Clear filters action appears only when requested and invokes the supplied callback.
- [ ] Show a compact, right-aligned localized action below the provider/type row when provider, type or query is active.
- [ ] Reuse the single reset function that clears provider, type and query together; keep the zero-results Clear action intact.
- [ ] Commit the regression and implementation separately.

**Expected result:** Cloud filters can be reset in one tap regardless of whether the current filters happen to produce results.

### Task 3: Make Downloaded storage and location truthful

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDownloadedContent.kt`
- Modify: `composeApp/src/commonMain/composeResources/values/strings.xml`
- Modify: `composeApp/src/commonMain/composeResources/values-fr/strings.xml`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibraryDownloadedContentTest.kt`

**Interface:** Add a location-kind parameter to `LibraryDownloadedSummary` and a small pure byte-total helper using the existing `DownloadItem.sizeOnDiskBytes` extension. Display the existing `DeviceStorageBar` below the summary.

- [ ] Add tests for default-device versus custom-folder labels, plus actual byte totals for completed and partial downloads.
- [ ] Observe the device-level `DownloadsSettingsRepository.downloadLocationUri` after ensuring it is loaded.
- [ ] Add `DeviceStorageBar` to the Downloaded lazy content using the sum of on-disk bytes. Keep it alongside the summary only when downloaded/active content exists.
- [ ] Display the configured location generically as “Custom folder”; never expose a persisted URI or claim the URI is valid.
- [ ] Preserve platform safeguards: Android custom-folder stats return unavailable values, so the existing bar must show app-download usage without inventing filesystem free/total values.
- [ ] Commit the regression and implementation separately.

**Expected result:** Downloaded identifies the real configured location and shows how much space Nuvio's offline media occupies.

### Task 4: Reveal a source tab when it is only partially visible

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDestinationLayout.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryDestinationLayoutTest.kt`

**Interface:** Add a pure `librarySourceTabIsFullyVisible(itemStartPx, itemEndPx, viewportStartPx, viewportEndPx)` predicate and use it with the current `LazyListLayoutInfo`.

- [ ] Add tests for fully visible, left-clipped, right-clipped and zero-width items.
- [ ] In the fallback source selector, animate to the selected item whenever it is missing or not wholly inside the layout viewport.
- [ ] Preserve the native segmented-control path and one-line scrollable layout.
- [ ] Commit the regression and implementation separately.

**Expected result:** The selected destination label is fully readable after switching, including when a previous scroll position left it partly clipped at a viewport edge.

## Verification and handoff

- Static source/diff review only during this task.
- Gradle host tests, iOS/Android builds, device screenshots and accessibility checks remain pending until explicitly authorized.
- In the final report, distinguish committed test coverage from tests that have actually executed.
