# Library Browsing Density & Navigation — Design

**Status:** Proposed scope — the direction was approved in conversation; this document defines the implementation boundaries for review.
**Date:** 3 December 2026
**Repository:** `jeff25steve/NuvioMobile-Enhanced-test`
**Target branch:** `work/library-studio-correction-20261202`
**Baseline:** `6776745b7bd74af6d25035d80c7cc1079bf553e2`

## Intent

Make large Saved and Downloaded libraries faster to scan and navigate without replacing Nuvio's artwork-led identity or disrupting existing preferences. Deliver the agreed package: optional compact title-list density, optional poster-grid density, filtered alphabetical quick navigation, clearer item identity, and responsive use of wide viewports.

## Evidence and what it supports

- Plex's first-party mobile update of March 30, 2025 lists shipped fast scroll, alphabetical library scrolling, improved A–Z navigation, scrolling performance and tablet improvements: https://forums.plex.tv/t/the-new-experience-is-coming-to-mobile-what-to-expect/909623. This is product precedent, not proof all users prefer the same layout.
- Emby Community, August 25, 2025, phone/tablet feature request asks for a draggable fast-scroller and position context on large grids: https://emby.media/community/topic/142021-feature-request-add-fast-scroll-bar-in-image-browsing-date-overlay-while-scrolling-android/. A staff reply says the feature is desired, not that it shipped.
- VidHub App Store reviews include individual requests for an alphabet rail and reports of excessive scrolling: https://apps.apple.com/us/app/vidhub-video-library-player/id1659622164?platform=iphone&see-all=reviews. These reviews are qualitative anecdotes, not representative research.
- Infuse community thread, with an additional post dated October 6, 2026, requests title-first list browsing for large archives where poster thumbnails and filenames are not useful: https://community.firecore.com/t/list-view-for-direct-mode-emby-jellyfin-plex/51489.
- Wholphin's Compose implementation provides an implementation reference for mapping letters to positions, separate grid/list scrolling and visible A–Z controls: https://github.com/damontecres/Wholphin/blob/main/app/src/main/java/com/github/damontecres/wholphin/ui/detail/CardGrid.kt. Its Android TV focus code is not to be copied into Nuvio's shared mobile UI.
- Android adaptive app guidance recommends reacting to actual window dimensions rather than merely stretching the same layout: https://developer.android.com/develop/ui/compose/layouts/adaptive.
- Context7 was queried for Compose Multiplatform. Official shared examples support stable LazyColumn keys, saveable list state and BoxWithConstraints in commonMain. The retrieved docs did not establish a dedicated shared fast-scroller component; no new dependency or unverified API is proposed.

The evidence supports offering optional density and faster navigation. It does not support a universal default density, a permanent alphabet rail on every library, or date overlays when the sort key is not date-based.

## Current implementation to preserve

- `LibraryLayoutMode` already contains HORIZONTAL, VERTICAL and LIST; do not add another view mode.
- `LibraryVerticalProjection.entries` is the authoritative filtered and sorted sequence shared by Grid/List and already combines selected list/section, type, genre, year, watched, search and provider order.
- `LibraryDisplaySettingsUiState` is persisted as tolerant JSON. Extend it additively and keep old payloads valid.
- `LibraryModeScrollStates` gives Saved and Downloaded distinct grid/list anchors; preserve them.
- `PosterGrid.kt` selects 3–7 columns from measured width and reduces columns for larger font scales. Preserve those accessibility reductions and existing poster-style customisation.
- `LibrarySavedControls` is reused by Liquid Glass Studio. Density controls must be shared and preview state must remain local.
- List rows already expose full title, release/type details, watched overlay and download actions. Preserve those actions.

## Approaches considered

**A. Compact list only.** Low risk but leaves the grid's large-library navigation problem unresolved. Rejected as too narrow.

**B. Permanent alphabet rail and more columns everywhere.** Visually busy, wastes space on short lists, ignores active sort and risks unreadable posters at high font scales. Rejected.

**C. Context-aware density + conditional A–Z navigation + responsive layout.** Offer opt-in densities; show a letter rail only when useful; jump within the filtered, sorted sequence; preserve width/font-scale limits; share controls with Studio. **Chosen.**

## Product behavior

### List density
- Comfortable preserves existing 64×94 dp poster, 12 dp padding and text hierarchy.
- Compact uses 48×72 dp poster, 8 dp padding and tighter gaps; title, release/type, watched and download status remain available.
- Download actions retain accessible 40 dp controls; do not clip content to force compact fit.
- Preference persists; missing/unknown value decodes to Comfortable.

### Grid density
- Readable preserves existing 3–7 column breakpoints and font-scale reductions.
- Dense adds at most one column only when measured width and font scale allow it; enforce a minimum effective poster cell width derived from existing geometry.
- Existing poster customisation remains authoritative. Dense does not silently hide labels or change shape.
- Preference persists; missing/unknown value decodes to Readable.

### Alphabetical quick navigation
- Eligibility: active sort is TITLE_ASC or TITLE_DESC; at least 36 visible entries; at least 4 distinct normalized initial groups.
- Normalize leading English articles with the same helper used by title sorting. A–Z maps to the first matching currently visible item; numeric/punctuation/non A–Z entries map to #.
- Rail uses compact vertically scrollable buttons with 44 dp interaction targets and selected-state semantics. On viewports >=600 dp it uses a reserved 52 dp trailing lane only when poster cells remain >=112 dp after gutters; on narrower phones a 44 dp A–Z launcher opens the rail as a temporary overlay with a dismissible scrim, preserving the normal poster-grid width.
- Selecting a letter moves the existing layout LazyListState. List maps item index directly; Grid maps item index to row index with current column count.
- Selection changes only scroll position; it does not alter filters/search/sort or persisted content.
- Hide for provider-order/added-date/release-date sorts, short lists, empty results and insufficient initial groups.
- Recalculate when query/facets/sort/column count changes; never reuse stale indexes.

### Responsive layout
- Continue basing layout decisions on measured viewport width, not device names.
- Keep phone poster grids full-width by using an A–Z launcher/temporary rail below 600 dp; use the persistent trailing rail only when the measured width and poster-cell floor permit it.
- On wide viewports, center content within existing maximum widths and increase poster columns within current width/font-scale constraints.
- Do not introduce a permanent sidebar or two-pane detail view.
- Preserve phone, split-screen, landscape, tablet, long translations and dynamic type.

## Non-goals / anti-goals

No provider/repository/network/download/watch-state/sync/playback/server changes. No dependencies or version changes. No defaults changing existing presentation. No letter rail for non-title sorts. No timer-driven overlays or background animation. No forced compact presentation or extra columns on every device. No blanket glass surfaces or unrelated Library shell/navigation refactor.

## Constraints

- Kotlin 2.4.21; Compose Multiplatform 1.13.0-rc01; Material 3 1.13.0-rc01; Coil 3.6.3.
- Shared code stays in commonMain; no Android-only code for rail, density state or projection logic.
- Reuse Nuvio tokens, NuvioDropdownChip and current lazy-list APIs with stable keys.
- Localize visible strings in English and French.
- Do not run Gradle/tests/builds/benchmarks/CI/simulators/devices until explicitly authorized.
- Do not merge this branch or push into main-build-testing.
- Preserve all current branch work; the branch is divergent from main-build-testing.

## Scope of implementation files

- `LibraryDisplaySettings.kt`: persisted grid/list density enums and backward-compatible decoding.
- `LibrarySavedContent.kt`: density controls plus pure quick-jump eligibility/grouping helpers.
- `LibraryListContent.kt`: compact row and skeleton geometry.
- `PosterGrid.kt`: density-aware column calculation retaining font-scale safeguards.
- `LibraryScreen.kt`: wire settings; draw A–Z rail overlay and scroll existing grid/list state.
- `LiquidGlassLibraryPreview.kt`: local preview density state using the same shared controls.
- `LibraryDisplaySettingsTest.kt`, `PosterGridColumnCountTest.kt`, `LibrarySavedContentTest.kt`, `LibraryListContentTest.kt`: regression coverage.
- English/French `strings.xml`: density and rail labels.

## Success criteria

Old preference payloads retain the same UI and defaults. Alphabet jumps target first matching entries in the current filtered sequence. Rail is hidden for non-title sorts, small/empty/single-group results. Compact rows save vertical space while retaining identity and actions. Dense grid increases visible posters only where measured width/font scale permit. Studio preview mirrors controls but never changes production settings. Static review clean; runtime verification remains owner-gated.
