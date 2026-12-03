# Library & Browsing Experience Overhaul — Design

**Date:** 3 December 2026  
**Target:** `main-build-testing`  
**Repository:** `jeff25steve/NuvioMobile-Enhanced-test`

## Intent

Make Nuvio's high-frequency Library and catalogue journeys feel coherent, dependable and fast on Android and iOS. The goal is not to add a larger feature checklist: it is to make the existing sources, lists, cloud files, server shelves and catalogue destinations easier to understand, move between, recover and return to.

The work should be visible in ordinary use: fewer lost positions, fewer ambiguous controls, clearer loading/empty/error states, more direct list switching, and a more capable layout when screen space is available.

## What the target branch already contains

Verified against `main-build-testing` at baseline commit `c086c7a`:

- Saved, Cloud and Servers Library modes, with conditional server visibility.
- Saved search, combined filters, saved layouts, no-results recovery and list-management flows.
- Cloud provider/type filtering, search over loaded item/file names, refresh, provider error display, and single-vs-multiple playable-file routing.
- Server shelves loaded concurrently with per-shelf exceptions converted into failure values.
- Per-mode Library lazy-list state and saveable cloud source/query/selection state.
- Catalogue paging and in-memory scroll-position storage.
- Existing poster grid/shelf components, loading skeletons and shared design settings.

Do not re-add these capabilities or describe them as missing. The implementation must preserve their contracts.

## Observed gaps to address

1. **Server shelf outcome clarity:** `LibraryServerContent.kt` renders loading skeletons and an overall no-server empty state, but a successfully loaded shelf with zero items and no failure currently emits no shelf content. Failures are represented per shelf, yet the retry callback increments a shared request and reloads all shelves. The user needs a meaningful distinction between an empty library and a failed one, and recovery scoped to the affected shelf where practical.
2. **Cloud multi-file flow:** multiple playable files are routed into a selected-item state, but the file-picker presentation needs review for large file lists, clear media metadata, keyboard/accessibility behavior and predictable return state. Do not introduce nested scrolling inside the Library LazyColumn.
3. **Navigation continuity:** Library source/mode state and per-mode scroll state exist, but catalogue position storage is in-memory and cleared with repository lifecycle. Audit real entry/exit call sites and make restoration keyed by the full browsing context, not only a transient destination or title.
4. **Context hierarchy:** Saved search/filter features exist. Improve the distinction between domain/source navigation, active collection/provider/server context and result filters. Keep the active context obvious without adding another search/filter system.
5. **Responsive and accessible browsing:** use available width for readable poster density and appropriate control layouts; ensure whole controls are operable, selected/loading/error state is exposed semantically, and keyboard/IME behavior does not obscure or reset the active context.
6. **Large-screen and platform treatment:** improve shared layout behavior using supported common APIs and existing platform architecture. Do not introduce a second navigation owner or a new native iOS shell solely to imitate Liquid Glass.

## Goals

- Preserve the user's place when moving from a catalogue grid to detail and back, switching Library contexts, or returning from a file picker.
- Give every server shelf an explicit loading/content/empty/error/retry lifecycle without blocking successful siblings.
- Make retry scope explicit and avoid reloading unrelated shelves for a single-shelf failure.
- Make large multi-file selections lazy, readable, keyboard/screen-reader accessible and resilient to refresh.
- Clarify active source/list/provider/server context and make frequent Saved-list switching quicker, reusing existing list infrastructure.
- Improve adaptive poster grids and control arrangements for compact, medium and expanded windows.
- Preserve English-only UI work; do not add French translations or localization work.
- Add pure state/projection tests and focused UI/state regression coverage.

## Non-goals

- No duplicate search, provider/type filter, genre/year/watched filter, saved layout, list manager or no-results feature.
- No playback engine, stream selection, download engine, server protocol or account-auth changes.
- No speculative batch operations for cloud files unless existing product actions support them.
- No blanket Liquid Glass application to content cards/posters. Keep content surfaces readable and use glass only where the existing design system and platform guidance justify it.
- No dependency upgrades, new navigation framework, new persistence backend or broad architecture rewrite without a demonstrated need.
- No builds, benchmarks, tests that invoke Gradle, or CI workflows until separately authorized.

## Approaches considered

### A. Screen-by-screen patching

Fix empty states and picker layout in place. Lowest structural risk, but it does not solve context restoration and repeated navigation behavior consistently.

### B. Shared browsing-state and destination architecture (recommended)

Keep the existing navigation and repositories, but define a stable browsing-context identity and lifecycle contract. Apply it across Library modes, catalogue entry/return, and cloud file selection. Introduce focused shelf-state and file-picker presentation units. Improve responsive layout at the shared component level. This addresses the repeated failure modes without replacing the app's navigation architecture.

### C. Replace navigation and persistence architecture

Adopt a new navigation framework/native iOS shell and durable state storage. This could provide stronger lifecycle ownership, but it is disproportionate before proving the current stack cannot meet the requirements, adds platform risk, and may create duplicate back-stack/state ownership.

**Recommendation:** B. Use existing commonMain Compose APIs and current app navigation. Only introduce platform-specific adapters if the audit proves a concrete platform limitation.

## Design decisions

- A browsing context must include the profile/account scope and the relevant source/provider/server plus collection/list/catalog identity. Never key by display title alone.
- Persist lightweight state only: stable item anchor, scroll offset, selected IDs, query/filter/sort values. Re-resolve content through current repositories. Do not serialize whole media result graphs.
- When the prior anchor no longer exists after refresh, restore to the nearest valid position and preserve the user's filter/query; never jump silently to an unrelated item.
- Server shelves should expose independent state and retry identity. Successful shelves remain usable when siblings fail.
- Cloud file selection remains one vertical scroll owner. Large file lists should use lazy item emission within the existing parent list; selected file state must be reconciled against refreshed playable-file IDs.
- Source/list navigation and result filtering must look and behave like different levels of hierarchy.
- Responsive layout must be based on available constraints, not hardcoded device labels. Use stable keys and semantics on interactive lazy items.
- Existing Liquid Glass preferences remain user-controlled and authoritative. Do not silently override them.
- Keep the implementation split into reviewable, substantial commits grouped by behavior: state/restoration foundation; server shelf lifecycle; cloud file picker; hierarchy/responsive/accessibility; docs/regression coverage.

## Acceptance criteria

- Library mode/source round-trips restore independent positions and do not leak state across profiles.
- Catalogue → detail → back returns to the same stable item/nearby offset when the item still exists.
- A server library with zero results displays an intentional empty state; a failed shelf can retry independently while successful shelves remain interactive.
- Refreshing cloud items does not leave a stale file selection or unexpectedly discard a still-valid selection.
- A large multi-file item does not eagerly compose every file row and does not create nested vertical scrolling.
- Controls expose selected state and meaningful labels to TalkBack/VoiceOver; keyboard focus and IME behavior remain predictable.
- Compact and expanded layouts preserve readable poster sizes and reachable controls.
- Existing search/filter/list-management, playback routing, Liquid Glass customization and download behavior remain unchanged.
- No claim of build/test/benchmark success without the corresponding authorized execution and fresh evidence.

## Research and version constraints

- Project version baseline read from `gradle/libs.versions.toml`: Kotlin `2.4.10`, Compose Multiplatform `1.13.0-beta01`, kotlinx.coroutines `1.10.2`. Resolve exact pinned APIs with Context7 before implementation; do not assume a later sample or prerelease API is available.
- Context7's current Compose Multiplatform material supports stable common APIs such as `BoxWithConstraints`, `rememberLazyListState` and stable item keys for shared adaptive/restoration behavior. Newer Navigation 3 and adaptive artifacts must not be added without confirming their exact version and compatibility.
- Apple HIG: preserve standard content surfaces; use Liquid Glass as a functional navigation/control layer, not a universal card material.
- Android guidance: adaptive navigation/layout should follow available window space; interactive targets and selected-state semantics must remain accessible.
- External Exa research compared Apple HIG, Android/Compose guidance, Findroid, Streamyfin, Seerr, Plex practitioner discussions and Jellyfin community discussions. Those sources are reference evidence, not permission to copy their architecture or assume their releases match this branch.

## Remaining implementation choices

The implementer must inspect exact call sites and tests before choosing state-holder placement, shelf request signatures and file-picker decomposition. Prefer the smallest changes that satisfy the acceptance criteria. Any change that requires a new persistence backend, navigation framework or platform shell returns for design review rather than being smuggled into this scope.
