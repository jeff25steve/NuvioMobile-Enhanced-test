# Library title-list browsing mode — 2026-12-03

## Intent

Add a third, title-first way to browse Saved and Downloaded content alongside existing horizontal shelves and the vertical poster grid. Keep Nuvio's artwork-led experience intact, but provide a faster scanning path for large libraries, long titles, and poster artwork that is missing or not distinctive enough.

## Evidence and prior art

- Infuse community request thread, updated October 6, 2026: users managing large media archives explicitly asked for a readable list because repeated left-to-right scanning through poster grids and clipped names make file discovery difficult: https://community.firecore.com/t/list-view-for-direct-mode-emby-jellyfin-plex/51489
- Jellyfin Swiftfin filter/layout discussions and the September 25, 2026 merged tvOS filter-bar work show the trade-off between controls and visible content. The filter implementation keeps reset and filter focus states explicit and positions the track based on the available layout: https://github.com/jellyfin/Swiftfin/pull/2321
- Wholphin has separate maintained Compose grid and list implementations, with a LazyColumn, stable per-item position and list-specific details composition: https://github.com/damontecres/Wholphin/blob/main/app/src/main/java/com/github/damontecres/wholphin/ui/components/CollectionFolderList.kt
- Findroid uses actual available grid size and a minimum-column rule in its adaptive grid sizing helper rather than relying solely on device identity: https://github.com/jarnedemeulemeester/findroid/blob/main/app/phone/src/main/java/dev/jdtech/jellyfin/presentation/utils/GridCellsAdaptiveWithMinColumns.kt
- Apple HIG Layout and Android adaptive Compose guidance support using the available window constraints and preserving recognizable content hierarchy across size changes.

These are design signals, not instructions to copy another app. The list layout is a native Nuvio row, using Nuvio typography, card shapes, existing poster fallback, watched-state, and download actions.

## Product choices

- Add LibraryLayoutMode.LIST; existing HORIZONTAL and VERTICAL values and saved preferences remain valid.
- Cycle the existing view control through Shelves → Grid → List → Shelves.
- Reuse the same vertical projection for Grid and List so list/type/genre/year/watched/sort behavior stays identical.
- Show a poster thumbnail, full title, release information, media type, and source list when useful.
- Preserve active-download pause/resume/retry from Saved rows.
- Keep filters and active-filter chips in the same pinned hierarchy for Grid and List.
- Give Shelves, Grid and List independent scroll anchors, because a grid's row index and a title-list's item index are different.

## Non-goals

No provider, repository, data model, storage, download scheduling, playback, sync, network, or Liquid Glass surface changes. No dependency changes. No changes to global app navigation.

## Implementation and regression coverage

1. Add a persisted third layout enum value with backward-compatible decode of existing enum names.
2. Add a title-first list row with full title, useful secondary metadata, watched artwork state, and actionable download status.
3. Reuse the same filter projection and active facet behavior as the vertical grid.
4. Keep each destination and presentation's scroll state independent using stable keys and current list-item motion.
5. Add matching list skeleton rows and English/French resource strings.
6. Cover layout cycling, filter visibility, saved preference roundtrip, list-row title/click semantics and independent scroll anchors with tests.

## Verification constraints

Static source/diff review only. Do not execute Gradle tests, builds, benchmarks, or CI; the owner has not authorised those operations. Device screenshots and accessibility checks remain pending.
