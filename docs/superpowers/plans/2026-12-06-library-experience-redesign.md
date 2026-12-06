# Library experience redesign implementation plan — December 6, 2026

## Source review

Reviewed the three user-supplied Library recordings, the current Library and Liquid Glass Studio implementations, the existing December 1 and December 3 Library design records, the November 9 Liquid Glass audit, and the original NuvioMobile release-calendar Month/Agenda interaction.

The recordings highlighted a crowded destination/action hierarchy, excess vertical chrome, repeated density/filter controls, inconsistent spacing, a full-panel Glass calendar, content surfaces using Glass, and a Studio preview that did not match the live Library structure.

## Completed on this branch

### Live Library and action hierarchy
- Move destination-specific actions into the screen title's existing action slot rather than keeping a second action row below the destination selector.
- Saved: retain Search as the direct action; move Calendar, Display options and (where supported) Create list into More.
- Downloaded: retain the folder action; move Display options and Active/Queued access into More.
- Keep the destination selector independent, naturally sized and 48dp high across native and Compose rendering.
- Use a compact Library title style without changing other app screen headers.
- Move layout and density preferences into a dedicated Display options sheet. Keep collection filters in the filter surface.
- Keep the list-management dialog host composed independently of the conditional menu so dismissing More does not dispose an active create/edit dialog.
- Preserve the unavailable-provider case: Calendar and Display options remain available, while Create list is omitted if the selected source cannot manage lists.
- Reduce header/selector spacing and update the Saved chrome fallback inset after removing the permanent density row.
- Do not add a second floating-navigation inset: the app shell already accounts for the shared floating pill/native tab bar and system insets.

### Calendar
- Present the calendar as a full-screen Library destination surface, matching the original NuvioMobile CalendarScreen rather than a small centered popup card.
- Retain Nuvio's current release-event cache, exact-date data, profile behavior, episode resolution and click handlers.
- Add a Month/Agenda switch and a chronological, date-grouped release timeline.
- Month mode keeps the month grid visible with a separately scrolling selected-day agenda when phone height permits.
- Short-height/landscape phone layouts scroll month and agenda together; wide/tall layouts use two panes.
- Use artwork sparingly inside release-date cells, with a legibility scrim, selected/today indication and accessible release-count labels.
- Keep media/event rows on standard content surfaces. Restrict Liquid Glass to the calendar's functional view/refresh/close controls.
- Match the Studio calendar preview to the live toolbar controls, Month/Agenda state and content/material hierarchy.
- Add localized descriptions for the Month/Agenda toggle.

### Cloud and Liquid Glass
- Render Cloud result cards, file-picker header and playable-file rows on standard content surfaces, not Liquid Glass.
- Preserve Glass for the Cloud filter/search controls.
- Remove Cloud content cards from the editable Library Glass group and preview target selection.
- Keep the legacy `LIBRARY_CLOUD_CARDS` serialized enum/override/recipe so older settings can still be decoded, but do not expose or render that legacy content surface.
- Ensure an old Studio selection for the legacy Cloud-card surface resolves to a currently visible functional target, and that hidden toolbar targets do not remain selected when the file picker is open.

### Documentation
- `docs/superpowers/specs/2026-12-06-library-experience-redesign.md` records the media-first design constraints and scope boundaries.
- This plan records the actual implementation and outstanding verification.

## Tests changed or added (not run)

- Library destination fallback geometry reflects the removed permanent density row.
- Library source selector is asserted to be 48dp.
- Calendar view-mode transition, chronological date ordering and width/height breakpoints have common tests.
- Glass capture tests assert Cloud content cards do not trigger backdrop capture.
- Cloud content tests continue to exercise result selection, direct play, file selection and lazy file lists using the new standard-surface composables.
- Liquid Glass settings tests ensure the Library group excludes Cloud cards, default content shadows are disabled, and the legacy Cloud-card preference remains serializable but is not exposed as an editable surface.
- Studio sizing/selection tests cover Cloud-results and file-picker target fallback.

## Required verification matrix

Run the repository's focused Library and Liquid Glass host/common test tasks only after build/test authorization is given. Then inspect real screenshots/recordings at 360–430dp phone widths, short landscape height and 600dp+ tablet width. Include 1.0x and large font scale.

| Area | Scenarios to verify |
|---|---|
| Saved | Local and remote tracking sources; search expand/collapse; filter sheet; active facets; Display options; all three layouts; create/edit/delete where provider-supported |
| Downloaded | folder picker, active/queued dialog, offline content, display options, empty/loading/error states |
| Cloud | provider/type filtering, search, result counts, single-item play, multi-file chooser, back to results, long lazy file list, custom/default artwork background |
| Servers | enabled/disabled shelves, failure/retry behavior, destination switching |
| Calendar | Full-screen entry/exit, Month navigation, Today, selecting a release day, episode click, Agenda chronological ordering, loading/failed/empty states, refresh/retry, phone/tall tablet/short landscape layouts |
| Liquid Glass | master off; per-surface off; native iOS 26 renderer; supported Compose renderer; unsupported fallback; backdrop unavailable; verify no content card is blurred/glassed |
| Studio | destination tabs; Saved actions and Display options; Cloud toolbar/results/file picker; legacy Cloud-card selection fallback; preview/live geometry parity |

## Verification status

- Repository source and call-site inspection: performed.
- User-supplied recording inspection: performed.
- Context7 Compose Multiplatform 1.13.0 guidance consulted.
- Apple Human Interface Guidelines checked for material and layout principles.
- Tests: not run.
- Android/iOS builds: not run.
- GitHub Actions/CI: not triggered.
- Pull request: not opened. A PR would trigger repository checks; it will be opened after explicit authorization to start checks.
