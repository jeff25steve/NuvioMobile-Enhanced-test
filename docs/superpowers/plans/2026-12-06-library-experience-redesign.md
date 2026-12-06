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

## Tests changed or added

- Library destination fallback geometry reflects the removed permanent density row.
- Library source selector and Studio destination controls are asserted at 48dp.
- Saved search, primary filter chips, Cloud filters/refresh, Studio action controls and Display options have touch-target assertions.
- Compact Saved filters wrap instead of forcing horizontal scrolling; active facets remain visible.
- Calendar tests cover Month/Agenda switching, chronological date ordering, empty-state month navigation, agenda paging through the cache callback, 48dp previous/next/Today controls, and responsive month-grid height thresholds.
- Cloud tests cover result selection, direct play for one playable file, file selection for multiple files and lazy file lists.
- Studio tests cover single-file direct-play preview parity, multi-file chooser/back behavior, destination switching and selection semantics.
- Glass tests preserve the rule that Cloud content cards and playable rows are not Glass/backdrop capture targets, while functional controls remain selectable.
- Existing downloaded, server, list-management and release-cache behavior remains connected to the original repositories and callbacks.

## Required verification matrix

The PR workflow runs the Android host regression suite and benchmark-contract scripts for this Compose change. After those checks complete, inspect device screenshots/recordings at compact phone widths, short landscape height and 600dp+ tablet width. Include default and large font scale.

| Area | Scenarios to verify |
|---|---|
| Saved | Local and remote tracking sources; search expand/collapse; filter sheet; active facets; Display options; all three layouts; create/edit/delete where provider-supported |
| Downloaded | folder picker, active/queued dialog, offline content, display options, empty/loading/error states |
| Cloud | provider/type filtering, search, result counts, single-item play, multi-file chooser, back to results, long lazy file list, custom/default artwork background |
| Servers | enabled/disabled shelves, failure/retry behavior, destination switching |
| Calendar | Full-screen entry/exit, Month navigation, Today, selecting a release day, episode click, Agenda chronological ordering and paging, loading/failed/empty states, refresh/retry, phone/tall tablet/short landscape layouts |
| Liquid Glass | master off; per-surface off; native iOS 26 renderer; supported Compose renderer; unsupported fallback; backdrop unavailable; verify no content card is blurred/glassed |
| Studio | destination tabs; Saved actions and Display options; Cloud toolbar/results/file picker; single-file direct-play preview; legacy Cloud-card selection fallback; preview/live geometry parity |

## Verification status

- Repository source and call-site inspection: performed.
- User-supplied recording inspection: performed.
- Context7 Compose Multiplatform and Apple Human Interface Guidelines: consulted for responsive layout, safe-area and material decisions.
- PR #74 (APK signer fingerprint parser): merged into `main-build-testing` as `4cff3ea81475601738a1ad3bf9c044dd18b7a2db`; #75 includes that base update.
- PR #74 (APK signer fingerprint parser): merged into `main-build-testing` as `4cff3ea81475601738a1ad3bf9c044dd18b7a2db`; #75 includes that base update.
- PR #75: open, mergeable and targeting `main-build-testing`; current comparison is 42 commits ahead and 0 behind. The `enhanced` branch was not merged wholesale because it is independently divergent.
- PR-template validation on the latest source head before this documentation commit: passed (GitHub Actions run `47621767476`).
- Android Startup Benchmark Contract / Android host regression workflow: queued on the latest source head before this documentation commit (run `47621767478`); no final Android result is claimed.
- The current implementation head includes targeted Home premiere discovery, notification integration, saved-version invalidation, profile-aware retries and the additional regression tests described above.
- iOS simulator tests and iOS IPA builds: not run; they are not configured as checks for this PR.
- No local or device build is represented as passing.


## Additional calendar integration from `enhanced` — December 6, 2026

The current `enhanced` branch is structurally divergent from this feature branch, so calendar work was ported by behavior and dependency rather than merging the branch wholesale. The later upstream history no longer contains the standalone Calendar route introduced in an earlier commit; the active Library release surface remains the single calendar entry point.

### Followed-show selection and schedule data

- Follow targets now include recent watch-progress and watched history, followed Simkl states, and completed series after active follows.
- Simkl Dropped/On Hold entries, hidden provider items, and read-only MDBList dynamic/external/liked lists are excluded from premiere following.
- Tracking-provider sibling IDs are resolved before matching history, watched state, dropped state and canonical Library items.
- The regular release target set is bounded at 150; upcoming Next Up targets are retained beyond that cap, and up to 50 additional recent never-watched candidates are reserved for first-premiere discovery.
- Anime duplicate episodes are collapsed by title/season/episode/release identity, while separate release instants remain distinct.
- Release timestamps use the app's local episode-release date parser. Episode thumbnail URLs and video IDs are retained in persisted schedule entries so the UI can select artwork without losing direct-play metadata.

### Artwork, watched state and event labels

- Calendar episode rows use the shared Continue Watching episode-thumbnail and blur preferences, including when the Continue Watching layout is Poster.
- Only an actual unwatched episode thumbnail is blurred; series posters/backdrops are not blurred by the spoiler preference.
- Watched keys, completed progress and the existing Simkl anime watched fallback suppress spoiler blur.
- S1E1 is labelled as a Premiere, later-season E1 as New Season, and standard episodes retain the upcoming/available status.
- Premiere and new-season labels use the shared badge colors and localized English/Polish resource strings.

### Home premiere discovery and notifications

- Home discovers up to 50 recent, never-watched series independently from the main Library calendar refresh and merges eligible S1E1 events into Continue Watching.
- Future premieres enter the list up to seven days before release when the existing show-unaired preference is enabled; aired premieres remain visible for 60 days.
- Existing Next Up entries take precedence for the same show. Dismissed Next Up seeds and incomplete premiere metadata are excluded.
- Premiere labels change at date boundaries; the Home timer wakes for the lead-window, release and expiry boundaries.
- Targeted premiere refresh has an independent state/cache, only refreshes due candidates, respects the current profile, and uses exponential retry backoff from 30 seconds up to six hours.
- Release-notification reconciliation uses the same watch-history target selection and provider sibling mapping. It observes both the Continue Watching cache generation and the saved-snapshot version so cache writes are not missed.
- Clearing Continue Watching enrichment snapshots also expires and rebuilds the release calendar schedule.

### Additional tests

- Calendar target selection: recent history, dropped/read-only filtering, canonical provider aliases, active/completed ordering, upcoming preservation beyond the cap, premiere reserve, sibling progress exclusions and hidden content.
- Calendar artwork/status: watched/completed episode matching, anime watched fallback, thumbnail preference, spoiler blur conditions, anime deduplication, Premiere/New Season classification.
- Home premieres: 7-day lead and 60-day post-release window, unaired preference, dismissed/incomplete items, normal Next Up precedence, date-boundary wake-up and retry backoff.
