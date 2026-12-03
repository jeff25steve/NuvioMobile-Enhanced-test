# Library Studio Parity & Destination Polish — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Finish the Library Studio as a trustworthy, fully interactive preview of the four production destinations, then deliver a focused visual-quality pass that makes Saved, Downloaded, Cloud and Servers feel purpose-built without duplicating existing functionality.

**Architecture:** Keep the existing Library shell, destination state owners, repository projections and production composables. Improve the Studio by injecting deterministic local fixture data into the same components used in production, and prove its visible-surface selection and destination transitions with focused host tests. Refine only destination-specific presentation where source inspection shows a real gap; no new data or provider architecture is introduced.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, Material 3 1.13.0-rc01, kotlinx.coroutines 1.10.2, existing Nuvio UI tokens, Coil 3 and existing Liquid Glass renderer. No dependency changes.

**Spec:** `docs/superpowers/specs/2026-12-01-library-experience-redesign-design.md`  
**Existing parity plan:** `docs/superpowers/plans/2026-12-02-library-experience-studio-parity.md`

## Global Constraints

- Work only on `work/library-studio-correction-20261202`; do not merge or push to `main-build-testing` without explicit authorization.
- Preserve exactly four Library destinations: Saved, Downloaded, Cloud and Servers.
- Preserve repositories, provider APIs, domain models, metadata/poster resolution, provider ordering, playback, download transfer semantics and persisted preferences.
- Do not duplicate existing Saved search/facets, three browsing layouts, Cloud provider/type filters/search, result counts, file chooser, download retry/storage usage, or per-server loading/empty/error states.
- Do not add dependencies or upgrade pinned versions.
- Keep English and French parity for any new/changed visible strings; do not spend effort on additional languages.
- Use deterministic Studio-only fixture state. Never connect to live accounts, call real providers, mutate preferences or trigger playback/downloads from the preview.
- Keep Liquid Glass on functional navigation/control surfaces; use ordinary material for content and metadata.
- No Gradle tests, builds, benchmarks, CI, APK/AAB or device runs until explicitly authorized.

## Review Focus

- Remote artwork unavailable or slow: Studio layout and selectable surfaces remain deterministic and do not depend on network images.
- Cloud item with multiple files: file selection, Back and filter changes preserve a valid parent item and never retain a stale selected filename.
- Server shelf partial failure: healthy shelves remain visible and retry state changes only the preview failure fixture.
- Compact-height sheet or split window: preview does not overflow, collapse controls, or hide the selected surface behind the inspector.
- Large text and long translated labels: destination selector and editor controls remain reachable without clipping or shrinking tap targets.

---

## Current branch facts and completed work to preserve

The branch was rechecked at `38a3709fdb0ffcda592abf8c34e0441b80ea5192` (3 December 2026).

Already present; do not recreate:
- Saved search scoped to Saved, combined with existing facets, distinct search-clear versus all-filter-reset behavior.
- Shelves, Grid and List layouts, responsive poster columns and independent destination scroll states.
- Downloaded active/queued/paused/failed cards, retry actions, completed poster sections, storage usage and configured-location labelling.
- Cloud provider/type/search controls, clear-filter recovery, result counts, provider/type identity, larger file rows, explicit Play versus Choose-file semantics, and a reversible multi-file picker.
- Server shelf loading skeletons, per-library empty states, per-shelf failure/retry rendering.
- Measured Library pinned chrome, selected-tab reveal, destination-specific backdrop capture, and Studio fixture refresh restoration.
- Studio fixture sets for Saved, Downloaded, Cloud and Servers, including artwork URLs, Cloud file selection and server failure toggling; the source switch currently has `showServers = true`.
- Preview sizing helpers and extensive `LiquidGlassPreviewSizingTest` coverage.

Known gaps confirmed by source/tree inspection:
- There is no `LiquidGlassLibraryPreviewTest` host test yet, despite the preview being a large stateful composition.
- Studio poster artwork uses remote TMDB image URLs. Fixture records are deterministic, but the rendered baseline is network/cache-dependent.
- Existing preview sizing tests cover helper calculations, not the actual four-mode preview composition, selection/back flow, or target-to-visible-surface contract.
- The standalone Downloaded summary visual-hierarchy plan exists; its production component already renders a location header and separate Ready/Unfinished metrics. Do not blindly reimplement it—verify the live Studio and production composition first.
- The existing parity plan's checkbox status is stale relative to its dated progress notes. This plan supersedes only the remaining work below; update the older plan's completion notes when the tasks are actually done.

## Approaches considered

### A. Keep polishing production screens and leave Studio untested

Fastest immediate visual iteration, but users could customise a surface that is absent from the preview or rely on a preview that silently diverges from production.

### B. Finish Studio fidelity and add targeted destination improvements (recommended)

First make the Studio deterministic and regression-tested using production components; then make only verified destination-specific improvements in the same Library feature. This provides a trustworthy design tool and visible UX progress while preserving the existing architecture.

### C. Replace the Studio and Library shell

A new editor architecture or navigation rewrite could be justified only by a proven limitation. It would duplicate substantial working code, increase cross-platform risk and is not supported by the current audit.

**Recommendation:** B. Keep the current shell and editor, fix fidelity and missing test coverage, and refine destination-specific content hierarchy where the current components demonstrate a real usability gap.

---

## Task 1: Make Studio fixtures deterministic and offline-safe

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/LiquidGlassLibraryPreview.kt`
- Review available assets under: `composeApp/src/commonMain/composeResources/`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/settings/LiquidGlassLibraryPreviewTest.kt` (create)

**Interfaces:**
- Keep `LibraryStudioArtwork` private to the Studio preview.
- Keep production models `MetaPreview`, `ActiveDownloadCard`, `CloudLibraryItem`, `CloudLibraryFile`, and `LibraryServerShelf`.
- Keep fixture state local to the preview; no repositories, provider calls, real preferences or account data.

- [ ] **Step 1: Inventory local image resources.** Identify existing bundled poster artwork usable for Arrival, Dune, Severance, Silo, Foundation, Blade Runner 2049 and The Matrix. If the repository has no suitable assets, choose a deterministic local fallback scene that uses the existing poster placeholder path; do not silently keep network-only dependencies.
- [ ] **Step 2: Add a host regression for fixture independence.** Assert the Studio fixture builder exposes stable IDs, non-empty local artwork/fallback references and no provider/repository dependency. Keep the test at the pure fixture/projection boundary where possible.
- [ ] **Step 3: Replace remote-only poster URLs.** Use bundled resources or deterministic in-app artwork fixtures; preserve aspect ratio and existing Coil/Compose image rendering contract.
- [ ] **Step 4: Add a repeatability test.** Rebuilding the fixture twice produces identical item IDs, ordering, artwork references, server names and Cloud file IDs.
- [ ] **Step 5: Static-review only and commit.** Confirm no live network calls, real user state, or production data paths were introduced.

**Expected result:** Studio opens into the same representative four-destination scene without depending on image-network availability or a warmed image cache.

## Task 2: Add real four-destination Studio interaction coverage

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/LiquidGlassLibraryPreview.kt` only if a small testable state/projection extraction is needed.
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/LiquidGlassPreviewSizing.kt` only for pure visible-target state logic.
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/settings/LiquidGlassLibraryPreviewTest.kt` (create)
- Existing tests: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/settings/LiquidGlassPreviewSizingTest.kt`

**Interfaces:**
- Preserve `libraryStudioSelectableSurfaces`, `libraryStudioPrimarySurface`, `libraryStudioResolvedPreviewSurface` unless a failing test demonstrates a contract defect.
- Preserve the existing `onSelectSurface` callback and production surface IDs.

- [ ] **Step 1: Test destination visibility.** Assert Saved, Downloaded, Cloud and Servers can each be selected and that the preview content for the selected mode is the corresponding production composition.
- [ ] **Step 2: Test Cloud's parent/child flow.** Select an item with multiple files, assert the file picker appears, select a file, return to results, and change a filter. Assert the selected filename is cleared when its parent is no longer visible and preserved only while the same valid item remains selected.
- [ ] **Step 3: Test Server fixture isolation.** Toggle the preview failure fixture, assert the intended shelf becomes unavailable, healthy shelves remain present, and retry restores only preview state.
- [ ] **Step 4: Test surface truth.** Every selectable surface must be visibly rendered in the selected destination; hidden surfaces are not selectable; switching destination resolves selection to a visible primary surface.
- [ ] **Step 5: Test local action isolation.** Download pause/resume, folder-info disclosure and Cloud file selection change only preview state; they must not invoke production playback, downloads, provider refresh or persisted preference callbacks.
- [ ] **Step 6: Implement only the smallest state extraction required by the tests.** Do not rewrite the 74 KB preview composable or create a parallel preview-only UI component library.
- [ ] **Step 7: Static-review and commit.** Tests are committed but not described as executed until verification is authorized.

**Expected result:** The Studio demonstrates actual destination-specific interactions and edits only surfaces that exist in the currently visible preview.

## Task 3: Refine Downloaded as an offline manager, not a second Saved grid

**Files:**
- Review/modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDownloadedContent.kt`
- Modify wiring only if required: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Modify matching Studio fixture only if the production presentation changes: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/LiquidGlassLibraryPreview.kt`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibraryDownloadedContentTest.kt`

**Interfaces:**
- Preserve `LibraryDownloadedSummary`, `ActiveDownloadCard`, existing download projections, `DeviceStorageBar`, and current pause/resume/retry/remove callbacks.
- No changes to transfer scheduling, file verification, storage permissions or repository semantics.

- [ ] **Step 1: Audit current production and Studio composition.** Verify the Ready/Unfinished metric meanings against the projection and inspect whether active work and completed offline media have a clear section hierarchy at first glance.
- [ ] **Step 2: Add regression assertions for the current intended hierarchy.** Cover zero completed titles with active transfers, completed titles with no active transfers, both groups populated, custom-folder labelling and large text/narrow width.
- [ ] **Step 3: If the audit confirms a presentation gap, refine the existing summary and section labels.** Make “Available offline” and “Transfers / Needs attention” visually distinct; do not count failed/incomplete transfers as playable offline content. Keep storage usage and folder action discoverable without making the summary dominate the poster viewport.
- [ ] **Step 4: Reuse the same production summary and section components in Studio.** Keep preview counts clearly fixture-derived.
- [ ] **Step 5: Static-review and commit.** If the existing presentation already satisfies the contract, record the evidence and do not make a cosmetic-only change.

**Expected result:** Users can distinguish media ready to watch offline from work that is still downloading or needs attention, without changing download behavior.

## Task 4: Make Cloud and Servers communicate source context more clearly

**Files:**
- Review/modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Review/modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryServerContent.kt`
- Review/modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/cloud/CloudLibraryModels.kt` only if presentation metadata already exists but is not projected.
- Reuse: `CloudLibraryRow`, `CloudLibraryFilePicker`, `CloudLibraryToolbar`, `serverLibraryContent`, `HomeCatalogRowSection`.
- Tests: existing Cloud and Server host/common tests; add focused cases only for changed behavior.

**Interfaces:**
- Keep provider IDs, server connection/library IDs, cloud file IDs and existing callback contracts intact.
- Do not invent folder hierarchies, ratings, playable states, provider capabilities or server-management actions.

- [ ] **Step 1: Audit Cloud item versus file hierarchy.** Confirm the row communicates provider identity, item name/type, file count/size/status and the action that opens the file picker. Confirm the picker communicates the exact filename and useful file metadata without truncation on compact widths.
- [ ] **Step 2: Add targeted Cloud presentation tests.** Cover long provider names, long filenames, multiple files, zero playable files, and Back after selecting a file. Ensure provider/type/search filters remain separate from item/file identity.
- [ ] **Step 3: Audit Server shelf identity.** Confirm each shelf title makes the owning server and library understandable when multiple connections have similarly named libraries. Do not display credentials, raw addresses or sensitive identifiers.
- [ ] **Step 4: Add targeted Server presentation tests.** Cover duplicate library titles on two server connections, long server names, healthy plus failed shelves, and successful empty shelves.
- [ ] **Step 5: Refine only the deficient shared production components.** Use clear typographic hierarchy and standard content surfaces; preserve independent shelf loading and existing retry semantics.
- [ ] **Step 6: Reuse the refined components in Studio and commit.**

**Expected result:** Cloud reads as a provider-backed file browser, and Servers reads as multiple identifiable remote libraries rather than an anonymous stack of poster rows.

## Task 5: Final Studio viewport, accessibility and feature review

**Files:**
- Modify only if required: `LiquidGlassLibraryPreview.kt`, `LiquidGlassPreviewSizing.kt`, `LiquidGlassSurfacesSettingsSheet.kt`
- Test: `LiquidGlassPreviewSizingTest.kt`, `LiquidGlassLibraryPreviewTest.kt`, and focused Library host tests.

- [ ] **Step 1: Review compact, short-landscape and expanded sheet constraints.** Confirm the preview uses the measured available height, selected surface remains visible, and the inspector does not force the content viewport beyond the sheet.
- [ ] **Step 2: Review semantic labels and focus.** Destination selector, surface selector, Cloud file rows, download controls and server retry state expose role, selected/expanded value and meaningful action labels.
- [ ] **Step 3: Review visual fallbacks.** Check no Glass, reduced transparency, bright/dark artwork, large text and long labels. Content cards remain standard readable surfaces.
- [ ] **Step 4: Re-read the complete diff against the design spec.** Verify no repository/provider/playback/download behavior, global navigation or unrelated Liquid Glass surfaces changed.
- [ ] **Step 5: Update the older parity plan's progress notes and this plan's checkboxes using only source evidence.**
- [ ] **Step 6: Commit the complete reviewable batch on the work branch.** Do not merge or push to `main-build-testing`.

## Verification handoff

- Static source/diff review only while owner authorization is withheld.
- Host tests, Gradle compilation, Android/iOS builds, screenshots, TalkBack/VoiceOver, large-text, reduced-transparency and device checks remain pending.
- A test file being authored or committed is not evidence that it passed.
- If a task reveals a domain-model, persistence, offline manifest, download scheduler or identity migration requirement, stop and write a separate design proposal; do not fold backend work into this presentation plan.


## Implementation progress — 3 December 2026

### Task 1 — Studio fixtures (source implementation complete; not runtime-verified)

- Removed the seven remote TMDB poster URLs from `LiquidGlassLibraryPreview.kt`. Studio Saved, Downloaded and Server fixture cards now deliberately use the app's local no-art renderer rather than requiring a network/cache hit.
- Added the shared `NuvioPosterFallbackArtwork` presentation in `ShelfComponents.kt`. Missing artwork now receives a theme-aware, deterministic gradient and a title initial. The normal poster image path is unchanged.
- Reused that fallback in active Downloaded poster placeholders, so failed/queued work and the rest of the Library share the same fallback language.
- Added `PosterFallbackPaletteTest` for deterministic, bounded palette selection, including an empty palette.

### Task 2 — Studio interaction coverage (test sources committed; not executed)

- Extended the existing `LiquidGlassLibraryPreviewHostTest` rather than creating a duplicate class. Added destination navigation coverage for Saved, Downloaded, Cloud and Servers, plus Cloud item → file picker → Back.
- Existing pure preview tests already covered local Saved projection and per-server failure fixture isolation; these were preserved.
- The Studio still uses real production controls and fixture-only state. No live provider calls, playback, download actions, or actual library mutation were introduced.

### Task 3 — Downloaded presentation (source implementation complete; not runtime-verified)

- Existing production behavior already separates active/queued/paused/failed work from completed offline sections and exposes the configured location/storage usage. It was preserved.
- Fixed one confirmed layout defect: the Ready offline and Unfinished metric labels were forced to one line. They now allow two lines and their metric surfaces have a 72 dp minimum height.
- Added a host case for narrow width with 1.6 font scale. The host test has not been run.

### Task 4 — Cloud and Servers (Cloud source implementation complete; Server presentation retained)

- Converted Cloud file selection from `files.forEach` inside one parent-list item to `cloudLibraryFilePickerContent`, which emits a picker header followed by stable-keyed file rows directly into the existing Library `LazyColumn`. This preserves a single vertical scroll owner and avoids eager composition of large remote file lists.
- Updated both the production Library and Liquid Glass Studio to use the same parent-list picker composition.
- Captured the Cloud results list's first visible index and pixel offset before opening a multi-file picker; entering the picker scrolls its new header to the top, and Back restores the original result position. This compensates for the file rows now occupying independent parent-list indices.
- Added an 80-file host regression source asserting the first file is present and the distant final file is not composed initially. Existing tap-target coverage now runs through the same lazy-list contract. Tests have not been run.
- Retained the current Server presentation. Existing code and tests already distinguish each server/library shelf, successful empty shelves, disabled servers, and a failed shelf without hiding healthy siblings. No speculative server management or duplicate loading UI was added.

### Explicit rulings and constraints

- **Ruling:** Use the shared theme-derived poster fallback rather than adding bundled movie artwork or a new image dependency — the inspected common Compose resources do not contain a suitable movie-poster pack, and a local drawable fallback makes Studio reliable offline while preserving the existing image path when artwork exists. Cost if wrong: the fallback is less cinematic than real artwork, but it does not pretend remote images are available.
- **Ruling:** Keep the existing Cloud results anchor when entering and leaving the lazy file picker — because the picker now has one parent-list item per file, the previous results index would otherwise be interpreted as a file-row index and could open halfway down the picker or return to an unrelated result. The implementation resets to the picker header and restores the captured index/offset on Back. Cost if wrong: when results change independently while the picker is open, the old index may land on a neighboring result; current picker Back does not mutate filters, and no new provider behavior was introduced.
- **Ruling:** Keep Server retry behavior unchanged in this presentation pass — the existing shelf UI is per-library, but its production retry callback currently re-triggers the combined shelf load. True per-library retry would change request ownership/cancellation and needs its own focused state/load design rather than a superficial callback rename. Cost if wrong: retrying one failed library can still refresh successful siblings.
- No Gradle host tests, common tests, compilation, Android/iOS builds, benchmarks, CI, or device runs were started, as explicitly requested by the owner. All newly added test code is therefore **unexecuted**; source review is not a pass claim.

### Remaining Task 5 — static whole-feature review

- Recheck all new/modified call sites, lazy keys, semantics, preview surface selection, resource imports and the full changed-file set.
- Record any deferred minor findings and ensure no Library data, provider, playback, download, navigation or Liquid Glass preference contract was changed.


## Final review — self-review (no subagent tool), 3 December 2026

**Review range:** `ad2fcab6a28c21f7311582af00c3224b432f0a55` → `c36881a2d98e27c087e3fd666d4b056b9af78052`

**Changed-file scope:** nine files: Library poster presentation, Downloaded content presentation, Library screen Cloud file composition, Studio fixture presentation, focused Library/Studio host and common tests, and this implementation plan. No dependency/version catalog, provider repository, domain model, playback, download scheduler, profile, global navigation, or unrelated feature file changed.

### Static checks performed

- Confirmed the old eager `CloudLibraryFilePicker` call/import is absent from production, Studio and host-test call sites; all use `cloudLibraryFilePickerContent` with the same `cloudItem` argument name as the helper.
- Confirmed Cloud file rows are emitted by the parent `LazyListScope.items` with stable keys and a content type. No nested vertical list was introduced.
- Confirmed entry to a multi-file picker captures the results index/offset, moves the new picker to its header, and Back restores the previous results position. Changing provider/type/search discards any pending return anchor so a stale index is not applied to a different result set.
- Confirmed the preview contains no `image.tmdb.org` or `LibraryStudioArtwork` references and the shared missing-art surface is locally drawn.
- Confirmed the Downloaded summary remains a standard content surface; no Liquid Glass material was added to progress/content cards.
- Confirmed the new/updated Studio host and poster palette test files are present in the final branch tree.
- Confirmed no new dependencies or resource strings were introduced.
- Re-read the modified composition entry points and test sources after the final changes.

### Deferred / unverified

- **Build and tests:** no compilation, host tests, common tests, Android/iOS builds, benchmarks, CI, or device checks were executed, as requested. The regression sources are committed but unexecuted; no green status is claimed.
- **Cloud scroll continuity:** source implementation was statically checked, but there is no dedicated production Library host assertion for the captured-index/offset round-trip yet; its back-stack/scroll behavior still needs a device/host interaction check once verification is authorized.
- **Server retry scope:** retry still reloads the combined server shelf collection. A scoped retry requires explicit per-shelf loading/cancellation ownership and is documented above as a separate follow-up rather than changing data request behavior in this UI pass.
- **Visual validation:** narrow phone, large text, short landscape, tablet, TalkBack and VoiceOver checks remain pending.

**Assessment:** source changes are internally consistent by static inspection and remain isolated to the approved Library scope. This is not a build-verified or merge-ready claim; verification and visual checks remain owner-gated.

Final review: self-review (no subagent tool).


### Follow-on update — 3 December 2026: Server retry isolation

The earlier ruling to leave the combined Server retry behavior unchanged was a scope boundary for this Studio/destination polish batch, not a permanent product decision. The follow-on plan `docs/superpowers/plans/2026-12-03-library-server-retry-isolation.md` is now implemented on the same work branch: retry is keyed by connection/library, fetches through the existing single-library `ServerCatalog.librarySection` path, shows loading only on the failed shelf, preserves healthy shelf data/order, and cancels work when the destination or server configuration changes. No ServerRepository/provider API or persistence contract changed. Regression test sources are committed but unexecuted; owner verification remains disabled.


### Task 5 — Studio destination accessibility audit (source correction committed; runtime verification pending)

- The shared Library destination selector uses selectable tab semantics, but the Compose fallback chip only sized its clickable surface to the label plus 8 dp vertical padding. The parent row's minimum height did not enlarge the individual tab hit regions.
- Added a 48 dp minimum height to each selectable Library destination tab. The same shared selector serves production Library and the Studio preview, so both now receive the corrected target size.
- Increased the native iOS segmented-control host view to 48 dp so its interaction frame is not constrained to the former 32 dp height.
- Added stable tags to the four destination tab containers so the host regression measures the clickable container itself (not just its text), then verifies selected state after activation.
- Review found the non-native destination tabs already expose Role.Tab and selected semantics; Cloud file controls, Downloaded expand/collapse, and server fixture toggles retain their existing labelled/state semantics. The shared surface preview hotspots had role/name semantics but only a visual selected border; they now also expose the selected property, with a host regression for the selected hotspot. Full VoiceOver/TalkBack and large-text device review remains pending.
- The test and iOS layout change are source-only. No Gradle test, build, simulator, device, screenshot or CI execution was performed; the host test remains unverified until authorized.
