# Library Browsing Density & Navigation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Improve large Saved and Downloaded libraries with optional compact/denser presentation, conditional alphabetical quick navigation and responsive use of available space.

**Architecture:** Extend the existing persisted Library display preference model additively. Reuse `LibraryVerticalProjection.entries` as the single source of truth for filtered and sorted jump positions; attach the rail to existing list/grid viewport and preserve independent LazyListState anchors. Keep production and Studio on shared controls and existing commonMain Compose APIs.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, Material 3 1.13.0-rc01, Coil 3.6.3.

**Spec:** `docs/superpowers/specs/2026-12-03-library-browsing-density-and-navigation-design.md`

## Global Constraints
- No dependency or version changes.
- Shared UI and projection code in commonMain only.
- Existing HORIZONTAL / VERTICAL / LIST modes and poster customisations remain unchanged.
- Old stored preferences decode to Readable grid and Comfortable list.
- Preserve search/filter/sort and per-mode scroll anchors.
- New labels ship in English and French.
- Gradle/tests/builds/CI/simulators/devices are owner-gated; do not run.
- Do not merge or update main-build-testing.

## Review Focus
- Empty/single-letter/no-title-sort lists must not show a meaningless alphabet rail.
- Leading-article and non-Latin/numeric titles must map consistently without inventing letter positions.
- Query/facet changes must recalculate letter targets and hide the rail when no longer useful.
- Font scales >=1.3 and >=1.6 retain poster readability reductions even in Dense mode.
- Wide/RTL/long-localized controls must not clip, steal scroll gestures, or obscure row action buttons.

---

### Task 1: Persist presentation density compatibly

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDisplaySettings.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryDisplaySettingsTest.kt`

**Interfaces:**
- Add `enum class LibraryListDensity { COMFORTABLE, COMPACT }`.
- Add `enum class LibraryGridDensity { READABLE, DENSE }`.
- Extend `LibraryDisplaySettingsUiState` with `listDensity` and `gridDensity`.
- Expose `setListDensity(LibraryListDensity)` and `setGridDensity(LibraryGridDensity)`.
- Extend `StoredLibraryDisplaySettings` with optional/defaulted `list_density` and `grid_density`.

- [ ] Write failing tests for each density round-trip, missing legacy keys, unknown values and unchanged defaults.
- [ ] Verify profile changes reload both density values from the same existing profile-scoped payload.
- [ ] Implement enum/state/repository/serialization additions with fallback COMFORTABLE / READABLE.
- [ ] Review JSON compatibility and profile-scoped persistence call path.
- [ ] Commit: `feat(library): persist browsing density preferences`.

### Task 2: Compact title-list rendering

**Files:**
- Modify: `LibraryListContent.kt`, `LibrarySavedContent.kt`
- Test: `LibraryListContentTest.kt`, `LibrarySavedContentTest.kt`
- Modify: English/French `strings.xml`

**Interfaces:**
- `libraryListContent` accepts `density: LibraryListDensity = COMFORTABLE`.
- `LibrarySavedControls` accepts defaulted `listDensity` and `onListDensitySelected`.
- Selector appears only in LIST presentation.

- [ ] Add host tests that Comfortable retains existing title/details/download actions and Compact selects compact while retaining title/year/type/watched/download state.
- [ ] Add localized List density, Comfortable and Compact strings.
- [ ] Implement compact row geometry (poster 48×72 dp, padding 8 dp, tighter gaps, 88 dp minimum row) while retaining 40 dp download controls and full essential labels.
- [ ] Render matching compact skeleton geometry; keep existing comfortable dimensions exactly as default.
- [ ] Commit: `feat(library): add compact title list density`.

### Task 3: Density-aware adaptive poster grid

**Files:**
- Modify: `PosterGrid.kt`, `LibrarySavedContent.kt`, `LibraryScreen.kt`, `LiquidGlassLibraryPreview.kt`
- Test: `PosterGridColumnCountTest.kt`
- Modify: English/French `strings.xml`

**Interfaces:**
- Shared controls accept defaulted `gridDensity` and `onGridDensitySelected`.
- Add density-aware column calculation; existing `posterGridColumnCountForWidth(width, fontScale)` behavior remains unchanged for READABLE.
- Production uses persisted setting; Studio uses local preview state only.

- [ ] Test unchanged Readable counts and Dense increase capped at +1 only above minimum poster cell width; verify accessibility reductions at 1.3x and 1.6x.
- [ ] Add Grid density selector only in VERTICAL presentation, localized Readable/Dense labels.
- [ ] Implement pure density-aware column helper using width, font scale and poster minimum cell width.
- [ ] Wire production grid columns and Studio preview to the shared calculation.
- [ ] Commit: `feat(library): add adaptive poster grid density`.

### Task 4: Filter-aware alphabetical navigation model

**Files:**
- Modify: `LibrarySavedContent.kt`
- Test: `LibraryDisplaySettingsTest.kt`

**Interfaces:**
- Add `data class LibraryLetterJump(val letter: Char, val entryIndex: Int)`.
- Add `fun libraryLetterJumps(entries: List<LibraryVerticalEntry>): List<LibraryLetterJump>`.
- Add `fun shouldShowLibraryLetterRail(entries: List<LibraryVerticalEntry>, sortOption: LibrarySortOption): Boolean`.

- [ ] Test TITLE_ASC/TITLE_DESC behavior, first currently-visible entry per letter, leading English articles using same normalization as title sorting, numeric/punctuation/non-Latin handling via #, case folding, stable original order and duplicate initials.
- [ ] Test eligibility boundaries (35/36 entries, 3/4 groups), empty/single-group lists and suppression for non-title sorts.
- [ ] Implement grouping from exact existing projection sequence (do not sort again); use same article-normalization helper; map non A–Z initials to #.
- [ ] Keep pure logic independent of Compose/runtime.
- [ ] Commit: `feat(library): derive alphabet jumps from visible titles`.

### Task 5: Accessible A–Z overlay and position restoration

**Files:**
- Modify: `LibraryScreen.kt`
- Modify: English/French `strings.xml`
- Test: `LibraryListContentTest.kt`, `LibrarySavedContentTest.kt`

**Interfaces:**
- Rail accepts `jumps: List<LibraryLetterJump>`, `selectedLetter: Char?` and `onJump(letter: Char)`.
- Derive visible letter from current `activeScrollState.layoutInfo.visibleItemsInfo`; map visible grid row to its first entry.
- Selecting a letter scrolls the active list/grid state.

- [ ] Test semantics expose letter labels and selected state; no rail when eligibility fails.
- [ ] Add host coverage for Saved and Downloaded projection content, including a Downloaded row with an active download action, to ensure the overlay does not intercept row actions.
- [ ] Test List uses entry index and Grid converts to row index using current column count.
- [ ] On viewports >=600 dp, place a persistent RTL-aware trailing rail in a 52 dp lane only when poster cells remain >=112 dp after gutters; below 600 dp, expose a 44 dp A–Z launcher that opens the temporary rail with a dismissible scrim.
- [ ] Keep the rail's 44 dp touch targets, readable surface and selected-state semantics.
- [ ] The overlay must not cover the download action column in list mode or the first/last poster hit region; keep an edge inset and inspect the Compose hit-test bounds statically.
- [ ] Animate nearby jumps; use immediate scroll for far jumps, with threshold documented and tested.
- [ ] Recompute when projection/sort/columns change; never use stale indexes.
- [ ] Commit: `feat(library): add accessible alphabetical quick navigation`.

### Task 6: Shared Studio parity

**Files:**
- Modify: `LiquidGlassLibraryPreview.kt`
- Test: `LiquidGlassLibraryPreviewHostTest.kt`, `LibraryStudioSavedPreviewTest.kt`

**Interfaces:**
- Reuse same `LibrarySavedControls` density callbacks.
- Studio preview state remains local; it must not write production display settings.

- [ ] Add tests for both density selectors, including no mutation of `LibraryDisplaySettingsRepository`.
- [ ] Ensure Studio explicitly supplies the presentation mode and local density value so it never writes through production repository setters.
- [ ] Wire local state and same geometry/helpers as production.
- [ ] Ensure no new Liquid Glass surface or backdrop capture is introduced.
- [ ] Commit: `test(settings): cover library density studio parity`.

### Task 7: Integrated static review and documentation

**Files:**
- Modify this plan only if scope changes.

- [ ] Review all touched code paths against spec and prior plans.
- [ ] Inspect branch diff for unrelated files and preservation of old defaults.
- [ ] Review English/French resources and RTL/dynamic-type behavior statically.
- [ ] Record static-review findings and exact unrun verification commands. Do not mark tests passing.
- [ ] Keep runtime verification pending explicit owner authorization.


## Execution record — 3 December 2026

Implementation has been committed to `work/library-studio-correction-20261202` in three grouped commits, preserving the test-first order:

- `test(library): cover browsing density and alphabet navigation` — preference migration, projection grouping, list/grid mapping, compact-row, rail interaction and density selector coverage.
- `feat(library): improve large-library density and navigation` — persisted settings, compact list rows, adaptive poster columns, Saved/Downloaded controls, filter-aware A–Z navigation and Studio parity.
- `docs(library): document adaptive library browsing` — design evidence, implementation boundaries, execution rulings and verification status.

### Rulings

- Ruling: `PosterGrid` accepts a plain `dense: Boolean` rather than importing `LibraryGridDensity` — the shared Home poster component should not depend on Library feature state; the Library boundary maps its persisted enum to the generic presentation flag — cost if wrong: a future poster density mode may need another generic parameter.
- Ruling: the alphabet rail is implemented with existing commonMain Compose controls rather than adding the early-stage third-party fast-scroll dependency — the approved plan prohibits dependencies and the feature is a title index, not a generic scrollbar — cost if wrong: users who expect drag-to-scrub scrolling will need a later dedicated interaction.
- Ruling: verification remains pending — the project instruction explicitly owner-gates Gradle, tests, builds, CI, simulators and device runs, and the approval here authorized implementation only — cost if wrong: compilation or runtime regressions may remain undetected until verification is authorized.

### Verification status

- Tests were authored before the corresponding production changes, but the RED/GREEN runs were not executed.
- Explicit Downloaded-row coverage for active-download pause/retry actions remains deferred; the Saved/Downloaded screens share the same list renderer, but this path should be included in the authorized regression run before merge.
- Studio preview state is wired locally, but a dedicated host test proving it never mutates the production display-settings repository remains deferred.
- No Gradle task, test, build, benchmark, CI run, simulator or device run was started.
- Do not mark implementation tasks complete under the Superpowers verification contract until the owner authorizes the focused tests and they pass.
- The branch was edited through the connected GitHub repository interface; no local checkout/worktree was available in this session.


- Ruling: compact-width A–Z navigation uses a 44 dp A–Z launcher and temporary overlay below 600 dp, while wider layouts use a persistent rail with a poster-cell safety check — a permanently reserved 52 dp lane would make portrait phone posters too narrow and could lower the visible column count — cost if wrong: phone users need one extra tap to open the index, and the tablet rail occupies a narrow trailing lane.


- Ruling: density selection is exposed in the Downloaded standard header as well as Saved controls — both destinations share the same persisted presentation and users should not need to switch back to Saved to change how their offline library is displayed — cost if wrong: an extra compact control row appears in Downloaded when grid/list mode is active.
