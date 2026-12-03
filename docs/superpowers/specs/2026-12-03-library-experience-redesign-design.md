# Library Experience Redesign — Research-backed Design

**Status:** Approved direction — implementation plan follows
**Date:** 3 December 2026
**Repository:** `jeff25steve/NuvioMobile-Enhanced-test`
**Branch:** `work/library-studio-correction-20261202`
**Baseline:** `c1b14fc7f484a211f75bbf701870d95cf544183e`

## Intent

Make Nuvio's personal media Library feel calm, fast and content-first without sacrificing the controls people rely on. The Library should help people resume, locate, filter, organise and manage their own movies and shows with minimal friction. Artwork remains the visual identity; familiar platform behavior supplies the interaction model.

## Research synthesis

### Prior project research

Earlier Library research and plans already established:
- Apple WWDC26 search guidance: search placement should communicate scope; show results quickly; suggestions should be directly relevant and limited; visible filtering should not be replaced entirely by hidden tokens; provide a useful no-results state.
- Apple HIG Layout: progressive disclosure reduces choice overload; group related controls; adapt to actual available window space, orientation, multitasking and text size.
- Apple HIG Materials / WWDC26 design principles: distinguish functional controls from content, avoid crowded layers, preserve familiarity and agency, and use brand identity through content/artwork rather than custom controls everywhere.
- Community feedback on Plex, Infuse and other media clients: people value fast access to their own libraries, list/grid choice, readable filenames/titles and custom organisation; complaints focus on extra steps, lost useful controls, poster-only browsing for archives, slow interfaces and clutter.
- Existing Nuvio research already found the value of a title list for large archives, but the prior A–Z solution is now rejected because a permanent alphabet rail or launcher feels visually dated and unnecessarily prescriptive.

### Additional 2026 research

Research reviewed current 2026 product/community evidence, including:
- Plex community threads from June and August 2026 describing extra clicks, clunky navigation, slow library browsing, oversized home content, missing customisation and frustration when useful library controls disappear. These are qualitative user reports, not representative surveys:
  - https://forums.plex.tv/t/hate-the-new-ui-so-so-much/939733
  - https://forums.plex.tv/t/the-new-interface-is-horrible/941407
  - https://forums.plex.tv/t/new-tv-app-feedback/941835
- Plex mobile 2026.23.1 coverage dated 26 November 2026 reports list/grid options for library folders, opening folders without leaving the library, and menu actions for playback/shuffle:
  - https://stadt-bremerhaven.de/plex-mobile-app-2026-23-1-bringt-neuen-player-metadaten-editor-und-pin-verwaltung/
- Emby 4.10 home-screen coverage dated 29 November 2026 highlights configurable sections, sorting/filtering rules, reorderable groups and featured artwork:
  - https://www.xda-developers.com/i-went-back-to-emby-after-years-of-using-jellyfin-and-i-wasnt-expecting-it-to-be-this-good-now/
  - This is a practitioner-oriented product review, not user telemetry.
- Infuse community request updated 6 October 2026 explains why poster grids can be poor for archives where filenames and dates matter, reinforcing the need to preserve Nuvio's list mode:
  - https://community.firecore.com/t/list-view-for-direct-mode-emby-jellyfin-plex/51489
- Apple WWDC26, “Design intuitive search experiences” (8 June 2026):
  - https://developer.apple.com/videos/play/wwdc2026/292/
- Apple HIG Layout:
  - https://developer.apple.com/design/human-interface-guidelines/layout
- Apple WWDC26 “Principles of great design”:
  - https://developer.apple.com/videos/play/wwdc2026/250/

### What the evidence supports

1. **Personal-library access must stay direct.** Do not bury Saved, Downloaded, Servers or Cloud behind unrelated discovery/promotional surfaces.
2. **Preserve user agency.** Keep grid/list, sort, filtering and layout preferences. Make customisation discoverable but not permanently dominant.
3. **Do not force one browsing mode.** Poster grid is the default visual identity, while list mode remains important for large or poorly-artworked archives.
4. **Reduce chrome, not capability.** Remove permanent alphabet navigation; use progressive disclosure for secondary controls. Never add steps to common actions just to make the screen look minimal.
5. **Search should be contextual.** A compact search action can expand into a clearly scoped field. Filter the Saved collection immediately, preserve active facets, and make clearing/recovery obvious.
6. **Filters need visible state.** Keep applied selections visible and removable. Separate sorting from filtering.
7. **Responsive means adaptive, not stretched.** Use measured window width, font scale, safe areas and localization. Keep poster cells legible and avoid arbitrary fixed side rails.
8. **Performance is part of design.** Avoid expensive background effects and unnecessary transitions; preserve stable lazy item keys and per-destination scroll state.

## Approaches considered

- **A — Minimal removal:** remove A–Z and leave the rest unchanged. Low risk, but it does not address the remaining control density.
- **B — Search-first redesign:** make search dominant and hide most other controls. Rejected because users often want to browse, not formulate a query; it also risks burying useful filters.
- **C — Content-first with contextual controls (chosen):** poster-led browsing remains dominant; search expands only when requested; common sort/type/layout controls remain close to the collection; less-used facets are disclosed contextually; active filters remain visible and reversible. This balances discoverability, speed and visual calm.

## Product design

### Library shell
- Preserve the four destinations and their independent scroll state.
- Remove the A–Z rail, mobile A–Z launcher, alphabet-jump projection and related eligibility logic.
- Do not replace A–Z with another permanent side rail, floating fast-scroll control or gesture-only navigation.
- Preserve the destination selector and its current adaptive behavior.

### Saved browsing
- Poster grid remains the primary view; Shelves and List remain available.
- Keep contextual Saved search collapsed until requested, with immediate local filtering, clear/cancel behavior and explicit Saved scope.
- Keep the primary controls concise: section/list where relevant, media type and sort.
- Move less-frequently used Genre, Year and Watched facets into one organised filter sheet or equivalent contextual disclosure. Draft selections should be reversible and applied in one predictable action; preserve the current selected values and counts.
- Show active filters as removable chips/labels outside the sheet and expose Clear all when relevant.
- Keep sort separate from filters and make the active sort obvious.
- Keep grid/list density preferences, but do not add another permanent row of controls. Place density near the current layout choice or in a compact layout options surface.
- Preserve empty/no-match messaging and recovery.

### Downloaded, Cloud and Servers
- Keep these destinations purpose-specific; do not make them clones of Saved.
- Preserve Downloaded active/completed grouping, progress, pause/resume/retry, storage usage and folder location.
- Preserve Cloud provider/type/query filtering, result count, reversible item/file navigation and refresh.
- Preserve server grouping and loading/empty/error/retry states.
- Apply only shell-level improvements that are shared and truthful; do not alter repositories or transfer semantics.

### Liquid Glass Studio
- Production and Studio must share the same controls and behavior.
- All preview state remains local; no live account/repository mutation.
- Preview only offers editing for visible, real controls.
- Avoid adding decorative Glass surfaces; use Glass for functional navigation/control surfaces and regular material for content.

### Accessibility and motion
- Maintain minimum 48 dp targets for touch actions.
- Provide meaningful labels, selected/expanded state and logical focus order.
- Support large text, RTL, split-screen, landscape and compact widths.
- Motion communicates state and respects reduced-motion settings.
- Do not reduce poster size below existing safe geometry to make room for controls.

## Non-goals

No provider, repository, sync, playback, download transfer, storage permission or server behavior changes. No dependency/version upgrades. No global navigation redesign. No recommendation engine, analytics or cloud search expansion. No permanent alphabet rail or equivalent fast-scroll decoration. No new glass layers or background capture cost.

## Technical constraints

- Kotlin 2.4.21; Compose Multiplatform 1.13.0-rc01; Material 3 1.13.0-rc01; Coil 3.6.3.
- Shared behavior remains in commonMain.
- Reuse existing Nuvio controls, tokens, projections, stable lazy keys and per-mode scroll state.
- Localize new visible strings in English and French.
- Do not run Gradle tests/builds/benchmarks/CI or device/simulator checks without explicit authorization.
- Do not merge or push to `main-build-testing` without explicit authorization.

## Expected outcome

The first impression is a focused media collection, not a control panel. Common actions remain one tap away; less-used controls are available when needed; no existing library capability is removed; and the Studio preview accurately represents production.
