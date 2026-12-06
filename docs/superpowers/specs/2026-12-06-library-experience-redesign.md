# Library experience redesign — December 6, 2026

## Goal

Rebuild the Library as a media collection and release-tracking destination for movies and television, not as a generic gallery or a control-heavy file browser. The visual hierarchy must prioritize titles, posters, seasons, episodes, collection context and release dates.

## Problems confirmed in the supplied recordings and current implementation

- The destination switch and oversized title/header consume too much of the first viewport.
- Saved actions are split into a second toolbar row, with separate filter and density controls below; the result repeats functions and pushes posters down.
- Downloaded has another set of folder, queue and density actions competing for attention.
- Poster/list rows are oversized for the amount of useful media information shown, and the floating bottom navigation overlaps the final content region.
- The release calendar is presented as one large glass container, while the actual calendar grid, agenda and episode rows are nested inside it. Glass is being used as a content panel rather than as a restrained functional control material.
- The Liquid Glass editor preview overlays controls on top of the sample, making the result hard to evaluate and clipping longer destination labels.
- Existing design intent in the December 1 and December 3 Library redesign records has drifted in the live implementation.

## Design direction

1. **Media first.** Keep posters and episode artwork as the dominant visual content. Use consistent poster geometry, predictable gutters, readable metadata and compact row density. Do not introduce gallery-style image-management affordances.
2. **One primary destination control.** Saved, Downloaded, Cloud and Servers remain a single segmented destination switch. Keep it close to the title and avoid a second full-width action toolbar.
3. **Progressive disclosure.** Keep only the most-used action visible in the active destination. Put secondary actions (layout, list management, refresh, folder/queue actions) in one contextual overflow surface. Search remains directly accessible when it is an active workflow.
4. **One filter hierarchy.** Type/section and sort are primary; genre/year/watched are advanced filters presented together. Density belongs with layout/display settings, not as a repeated row of chips.
5. **Stable geometry.** Use consistent 16dp page gutters, 8/12/16dp spacing steps, aligned control heights, restrained corner radii and a clear compact/expanded breakpoint. Keep large touch targets without making every icon a standalone button.
6. **Liquid Glass with purpose.** Apply it only to functional controls and navigation surfaces. Do not wrap posters, agenda rows or the full calendar content in glass. Keep a solid, legible fallback when backdrop capture is unavailable, and do not capture/blur content when no visible glass consumer needs it.
7. **Calendar as a media release destination.** Preserve Nuvio's existing release-event repository, caching, episode resolution and profile behavior. Present Month and Agenda as a coherent calendar workflow with month navigation, day selection, release counts and actionable movie/episode rows. On compact screens use a month-to-agenda flow; on wide screens use a balanced two-pane month/agenda layout.
8. **Navigation clearance.** Respect the shared app shell's existing floating-tab/native-tab and system-inset reservation. Do not add a second Library-only bottom inset; investigate the actual measured overlap before changing shared navigation geometry.
9. **Accessibility and localization.** Preserve semantic selected states and content descriptions, allow translated destination labels to size naturally, support large text, and keep calendar day labels meaningful.

## Implementation constraints

- Reuse the current Library data, filtering, watched state, downloads, cloud providers, server shelves and release calendar repository.
- Do not replace the data engine with a second implementation or import unrelated upstream state management.
- Do not change global navigation, app-wide glass behavior, build configuration, dependencies, persistence schema or playback behavior as part of this redesign.
- Keep the Liquid Glass Studio preview wired to the same composables and layout decisions as the live Library.
- Add focused common tests for geometry decisions, control hierarchy, glass fallback, calendar layout selection and bottom-navigation clearance.
- Integrate current upstream calendar behavior selectively into the existing Library release destination; do not restore obsolete duplicate navigation routes or import unrelated branch history.
- Keep episode release discovery profile-scoped, bounded, cache-aware, preference-aware and consistent with Continue Watching and release notifications.

## Verification

Run the repository's focused Library host/common test suites and existing script/contract checks. Compare screenshots/recordings at compact phone and expanded widths, including large font scale, Saved/Downloaded/Cloud/Servers, empty/loading/error states, calendar month navigation and poster/episode clicks. Do not claim completion until checks and platform builds report their actual status.
