# Library Experience and Liquid Glass Studio Parity Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Bring the production Library and its Liquid Glass Studio preview into demonstrable parity with the approved four-destination experience in the design specification, while preserving existing repository, provider, playback, download, and server behavior.

**Architecture:** Keep the existing Library state/data flow and its four independent scroll states. Correct the screen's pinned/header geometry and destination-specific presentation, then make the Studio exercise the same production composables with complete, deterministic preview fixtures. Do not duplicate business logic or use a static screenshot/mock where the production component is available.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform 1.13.0-rc01, Kotlin 2.4.21, Material 3 1.13.0-rc01, Kyant Backdrop 2.0.1, existing Nuvio UI tokens and glass renderer.

**Spec:** `docs/superpowers/specs/2026-12-01-library-experience-redesign-design.md`

## Global Constraints

- Target Android phones/tablets and iPhone/iPad; do not broaden this work to Android TV, Google TV, Fire TV, or unrelated screens.
- Preserve the four Library destinations: Saved, Downloaded, Cloud, and Servers.
- Keep repositories, provider APIs, domain models, metadata resolution, poster resolution, provider ordering, playback, download behavior, and persisted preferences unchanged unless a presentation-only requirement in the spec proves a necessary exception.
- Do not add dependencies or upgrade pinned versions as part of this work.
- Use existing Nuvio typography, spacing, shape, colour, poster metrics, backdrop and navigation primitives.
- Liquid Glass belongs to functional navigation/control surfaces; ordinary content and information surfaces use regular material. Clear material is reserved for rich media backdrops where contrast remains sufficient.
- Keep all preview fixtures local and deterministic. Never connect to a real account, mutate real user data, or depend on a live provider response from the Studio.
- Check exact pinned-version API documentation with Context7 before any framework/library API change. If exact-version documentation is unavailable, state that and verify against the pinned source/release documentation and existing repository usage.
- Preserve English and French resource parity for any new or changed visible copy.
- Do not run Gradle, tests, benchmarks, builds, or CI until the owner explicitly authorizes verification. Do not merge this branch into `main-build-testing` without explicit authorization.

## Review Focus

- **Narrow widths and split/landscape windows:** all four destinations and required actions remain discoverable without clipped or tiny controls.
- **Long translations and large text:** Saved filter rows, action labels, source names, and Studio controls reflow without overlap or lost actions.
- **State changes while scrolled:** changing filters, switching modes, opening/closing the file picker, and returning from a surface editor do not lose the wrong destination's scroll position.
- **Missing artwork and slow image loading:** poster cells retain stable geometry, show a legible fallback, and do not jump when artwork arrives.
- **Unavailable Cloud/Server states:** loading, disabled, disconnected, empty, retry, and selected-file/back states remain understandable and actionable.

---

### Task 1: Make the Library chrome geometry follow the content it contains

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDestinationLayout.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScrollStates.kt` only if a state-ownership defect is found
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibraryModeScrollStatesTest.kt`
- Create: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibraryDestinationLayoutTest.kt`

**Interfaces:**
- Keep `librarySourceSwitchSlot(mode)` as the single source of truth for selector ownership.
- Keep `rememberLibraryModeScrollStates()` and `LibraryModeScrollStates.forMode(mode)` as the per-destination viewport owner.
- Keep the existing top-padding contract; replace guessed height inputs with values measured from the chrome actually composed.

- [ ] **Step 1: Add failing layout-contract tests.** Assert Saved owns the pinned-overlay selector and each other mode owns the standard-header selector; assert the content inset is the sum of the measured selector/action and Saved-controls regions plus their intentional spacing, with no second selector owner.
- [ ] **Step 2: Run the targeted host tests after verification is authorized.** The expected initial result is failure for any newly asserted geometry or selector invariant.
- [ ] **Step 3: Replace the fixed Saved-controls inset in `LibraryScreen.kt`.** Measure the rendered selector/action region and `LibrarySavedControls` region, convert the pixel measurements through the current density, and feed the measured values into the existing content top-padding calculation. Remove the hard-coded `112.dp` reservation. Keep backdrop capture and pointer/input ownership on the same visual layers.
- [ ] **Step 4: Re-check the four mode compositions.** Preserve exactly one visible selector, Saved's pinned behavior, the standard header for Downloaded/Cloud/Servers, per-mode `LazyListState`, stable item keys, and the Cloud sticky toolbar. Do not create a shared scroll offset.
- [ ] **Step 5: Run the targeted host tests after authorization and commit.** Confirm the inset updates when the actual controls wrap, localize, or scale.

**Expected result:** No black/opaque seam, double selector, clipped filter row, or guessed blank reservation. Scrolling content passes beneath only the chrome intended to be pinned.

### Task 2: Finish the Saved filter hierarchy without sacrificing poster space

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibrarySavedContent.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt` only for wiring/placement
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibrarySavedContentTest.kt`
- Modify: `composeApp/src/commonMain/composeResources/values/strings.xml` and `composeApp/src/commonMain/composeResources/values-fr/strings.xml` if copy changes are required

**Interfaces:**
- Keep the existing `LibrarySavedControls` inputs and callbacks; do not move filter selection into a new data layer.
- Keep the existing provider-order and sort semantics.

- [ ] **Step 1: Expand the UI tests.** Cover the primary order (remote list/section where applicable, type, sort), secondary Genre/Year/Watched disclosure, active-filter count, Clear behavior, and horizontal poster layout behavior.
- [ ] **Step 2: Run the Saved host tests after authorization and confirm the new cases fail against the current composition.**
- [ ] **Step 3: Refine `LibrarySavedControls`.** Keep the primary controls concise and immediately discoverable; disclose contextual facets behind the existing More/Fewer control; make the active count and Clear action reflect actual selected facets; do not render empty/irrelevant facets or add permanent rows that dominate poster space.
- [ ] **Step 4: Validate responsive flow.** Use existing Nuvio spacing/metrics and responsive width constraints. Do not reduce controls to unreadable micro-chips; when the available width is insufficient, prefer a deliberate overflow/disclosure behavior over clipping.
- [ ] **Step 5: Run the Saved host tests after authorization and commit.** Add assertions for 320, 360, 412, and tablet-width arrangements, as well as a long localized label.

**Expected result:** The Saved destination reads as a poster-first collection. Its primary controls are clear; less-frequent facets remain available without being permanently stacked above the media.

### Task 3: Enforce each destination's distinct production behavior

**Files:**
- Modify only where visual behavior is deficient: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Review/preserve: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDownloadedContent.kt`
- Review/preserve: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryServerContent.kt`
- Review/preserve: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/cloud/CloudLibraryModels.kt`
- Test: existing host tests under `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/`; add focused tests only for changed behavior.

**Interfaces:**
- Preserve `ActiveDownloadCard`, `CloudLibraryItem`, `CloudLibraryFile`, `LibraryServerShelf`, and the existing destination projections.
- Do not create a second Cloud file-selection or Downloaded queue model for visual purposes.

- [ ] **Step 1: Add/adjust focused regression tests before changing a destination.** Cover active/queued/paused/failed downloads versus completed offline titles, Cloud filter/search/refresh and item-to-file/back flow, plus server shelf labels and retry/loading states.
- [ ] **Step 2: Run only the targeted host tests after authorization.**
- [ ] **Step 3: Audit Downloaded against the spec.** Keep active/queued/paused/failed work visibly separate from completed offline poster sections; keep progress/status/actions and the folder/location action discoverable. Preserve the existing download queue, poster resolver, and offline metadata flow.
- [ ] **Step 4: Audit Cloud against the spec.** Keep provider and type filters grouped with search/refresh, preserve the Cloud artwork background and sticky-toolbar relationship, and keep file selection reversible with a clear back action. Treat result cards as content first; retain a Glass target only when the surface is a real functional control and its existing setting has a justified purpose.
- [ ] **Step 5: Audit Servers against the spec.** Keep one shelf per available server with source identity, readable poster rows, and distinct loading/empty/failure/retry handling. Do not add server-management functionality.
- [ ] **Step 6: Run the focused regression tests after authorization and commit.**

**Expected result:** Downloaded feels like offline management, Cloud feels like a filtered provider/file browser, and Servers feels like grouped server libraries. They do not become four copies of the Saved grid.

### Task 4: Make the Studio preview use complete fixtures and production-equivalent interactions

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/LiquidGlassLibraryPreview.kt`
- Modify only if required for preview sizing: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/LiquidGlassPreviewSizing.kt`
- Reuse fixture fields: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeModels.kt` (`MetaPreview.poster`) and `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDownloadedContent.kt` (`ActiveDownloadCard.poster`)
- Reuse Cloud preview models: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/cloud/CloudLibraryModels.kt`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/settings/LiquidGlassPreviewSizingTest.kt`
- Create: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/settings/LiquidGlassLibraryPreviewTest.kt`

**Interfaces:**
- Reuse the production `LibrarySourceSwitch`, `LibrarySavedControls`, `CloudLibraryToolbar`, `CloudLibrarySearchField`, `ActiveDownloadPosterCard`, `HomeCatalogRowSection`, and `serverLibraryContent` components already used by the preview.
- Keep fixture state local to the preview. Use existing poster URL/assets and the existing image-loading path; do not add live repository calls to produce preview data.

- [ ] **Step 1: Add failing Studio parity tests.** Assert the four destinations are selectable; Saved exposes its remote section/list, type and sort controls plus contextual facets; Downloaded exposes active and completed sections; Cloud exposes provider/type/search/results and a reversible selected-file view; Servers exposes distinct named shelves.
- [ ] **Step 2: Run the Studio host tests after authorization.**
- [ ] **Step 3: Replace poster-less fixtures.** Populate `MetaPreview.poster` and `ActiveDownloadCard.poster` with deterministic artwork fixtures from the repository's existing supported artwork path. Ensure saved, active, queued/failed, completed, and server examples have artwork or a deliberate tested fallback; do not pass `null` for every Studio poster.
- [ ] **Step 4: Correct the Saved fixture.** Use a remote tracking source and a populated section projection so the preview actually renders the list/section control that exists in production. Supply representative genre/year/watched facets and selected/unselected examples without changing real preferences.
- [ ] **Step 5: Complete the Downloaded fixture.** Retain active progress and queued/failed states, add paused/completed examples where they represent production states, and include the offline summary/location action described in the spec. All fixture actions remain local to the preview.
- [ ] **Step 6: Complete the Cloud fixture.** Use local `CloudLibraryItem` and `CloudLibraryFile` fixtures to demonstrate a result list, opening the file-selection state, and returning with Back. Keep search/filter selection functional and do not fake a provider network response.
- [ ] **Step 7: Complete the Server fixture.** Reuse `serverLibraryContent` with distinct source labels, artwork-bearing items, and a deterministic loading/failure/retry preview state where the existing component supports it.
- [ ] **Step 8: Run the Studio host tests after authorization and commit.**

**Expected result:** The preview is no longer a decorative thumbnail of the Library. Every destination demonstrates the real controls, representative media, and the meaningful state transitions a user would encounter.

### Task 5: Align Studio sizing, selectable Glass targets, and accessibility behavior

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/LiquidGlassLibraryPreview.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/LiquidGlassPreviewSizing.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/LiquidGlassSurfacesSettingsSheet.kt` only for Studio/editor hierarchy or focus issues
- Modify English/French resources only where labels or descriptions need correction
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/settings/LiquidGlassPreviewSizingTest.kt` and `LiquidGlassLibraryPreviewTest.kt`

**Interfaces:**
- Keep `libraryStudioSelectableSurfaces(mode, calendarVisible, cloudCardsVisible)` aligned with surfaces that are visibly present and actually editable.
- Keep the current renderer/fallback path. Do not substitute screenshots or claim native Apple Liquid Glass parity for the Compose renderer.

- [ ] **Step 1: Add tests for preview target truth.** Every selectable surface must be visibly rendered in the selected destination; hidden surfaces must not be selectable; a selected target must correspond to the exact component being edited.
- [ ] **Step 2: Run the preview tests after authorization.**
- [ ] **Step 3: Rework the preview viewport only where the current width-only 440/520 dp sizing truncates the content or makes it too small to inspect.** Derive constraints from the actual sheet/window space; test compact, tall, short, and tablet layouts. Keep preview geometry and scroll relationships aligned with the live screen.
- [ ] **Step 4: Apply Apple's two-layer guidance.** Keep navigation and real controls in the functional Glass layer; use regular material for content cards and substantial information. Keep clear material only where rich artwork is behind it and readable contrast is demonstrable. Avoid stacked blur layers and decorative Glass on Downloaded/Servers poster cards.
- [ ] **Step 5: Verify accessibility semantics on custom controls.** Each control exposes its purpose, selected/expanded value, available action, and meaningful feedback. Check focus order, touch target size, contrast, large text, reduced transparency, and reduced motion. Prefer familiar platform behavior for menus, sheets, and selection controls.
- [ ] **Step 6: Run targeted tests after authorization and commit.** Record manual VoiceOver/TalkBack and reduced-transparency/reduced-motion checks separately from automated test results.

**Expected result:** The Studio edits only real, visible targets, remains legible in fallback modes, and is usable beyond touch-only visual interaction.

### Task 6: Whole-feature review and verification handoff

**Files:**
- Review the full diff across Tasks 1–5.
- Update this plan's completion notes only after evidence exists.

- [ ] **Step 1: Re-read every acceptance criterion in the design spec against the final diff.** Confirm no domain/provider, playback, download, profile, or non-Library regression was introduced.
- [ ] **Step 2: Inspect localization, semantics, stable keys, per-mode scroll restoration, backdrop ownership, loading/error/empty states, and preview fixture isolation.**
- [ ] **Step 3: After owner authorization, run targeted host tests, then the agreed Android/iOS builds and visual checks.** Do not trigger CI by pushing to `main-build-testing` until the owner explicitly approves that handoff.
- [ ] **Step 4: Capture actual screenshots/device observations for narrow phone, large phone, landscape, and tablet.** Do not claim visual parity based only on source inspection.
- [ ] **Step 5: Commit the complete verified correction as one cohesive feature commit on the review branch; ask before merging or pushing to the CI-triggering target branch.**

## Apple guidance and implementation references

Use these as design constraints, not as instructions to copy SwiftUI APIs into Compose:

- Apple HIG, [Materials](https://developer.apple.com/design/human-interface-guidelines/materials/): functional/navigation layer versus content layer; regular versus clear materials; contrast and legibility.
- Apple, [Adopting Liquid Glass](https://developer.apple.com/documentation/technologyoverviews/adopting-liquid-glass): clear navigation hierarchy, avoid crowded/stacked glass controls, scroll-edge legibility, concentric shapes.
- Apple HIG, [Layout](https://developer.apple.com/design/human-interface-guidelines/layout): updated September 9, 2026; adapt to available window space, size classes, and multitasking configurations.
- WWDC26, [Principles of great design](https://developer.apple.com/videos/play/wwdc2026/250/): purpose, agency, familiarity, flexibility, simplicity, craft and delight.
- WWDC26, [Communicate your brand identity on iOS](https://developer.apple.com/videos/play/wwdc2026/251/): familiar functional navigation; express product identity mainly through content, artwork, typography and purposeful colour.
- WWDC26, [Refine accessibility for custom controls](https://developer.apple.com/videos/play/wwdc2026/220/): communicate control purpose, value, actions and feedback to assistive technologies.
- Apple HIG, [Motion](https://developer.apple.com/design/human-interface-guidelines/motion): motion should communicate state; respect Reduce Motion.

## Comparative implementation research

- [Spotube LibraryScreen.kt at the December 1, 2026 v6.1.0 release commit](https://github.com/team-spotube/spotube/blob/29cf840cb8f68a7c31e4dcb34aa0b55ddc0a65fd/composeApp/src/commonMain/kotlin/org/spotube/spotube/modules/library/LibraryScreen.kt): a current Compose Multiplatform example of adaptive Library navigation, a distinct toolbar/action area, tab layout changes at larger widths, and separate destination screens. Reuse the adaptive hierarchy/state-ownership lesson, not its music-specific IA or custom visual theme.
- [Sodalite FilteredGridView.swift](https://github.com/superuser404notfound/Sodalite/blob/37401344fe46bfd26c5eabf185173df8cb769d68/Sodalite/Features/Library/FilteredGridView.swift) and [LibraryFilterTests.swift](https://github.com/superuser404notfound/Sodalite/blob/37401344fe46bfd26c5eabf185173df8cb769d68/SodaliteTests/LibraryFilterTests.swift): a native SwiftUI Jellyfin client example of a compact watch-status control, a dedicated filter sheet that commits a draft once, sort preferences, context-aware facets, and tests for filter/query semantics. Port the interaction principles only; do not copy SwiftUI implementation.
- [Jellyfin Android downloads migration](https://github.com/jellyfin/jellyfin-android/commit/b2ecdaf2ed7cbfc687a54f3ac90168bd103dde07): useful production reference for keeping downloads UI and download state in a dedicated Compose screen/ViewModel rather than making it a poster-grid variant.

## Plan self-review

- Every destination has an owning task; all four Studio previews have parity requirements.
- Production state/data paths are explicitly preserved; fixture-only behavior is isolated.
- The five most likely user-facing failure classes are listed in Review Focus and mapped to tests.
- Apple materials/layout/accessibility recommendations are translated into cross-platform design constraints rather than native API instructions.
- Verification remains owner-gated; no test/build/CI execution is implied by this plan.


## Progress notes — 2026-12-03

Implementation updates committed on `work/library-studio-correction-20261202`:

- **Pinned chrome measurement:** Replaced the first-frame guessed Saved inset and `onSizeChanged` composition feedback with `LibraryPinnedChromeViewport`, which measures the pinned selector/filter chrome and the scrolling viewport in one coordinated layout pass. The measured height is now used directly by `NuvioScreen`; the remaining measured filter height is used only for scroll-anchor compensation.
- **Destination selector:** Compose fallback tabs use natural label width in a single horizontally scrollable row and reveal the selected destination when needed. This avoids ellipsizing longer translations on compact phones without permanently increasing the header height.
- **Cloud recovery:** The search toggle announces Search or Cancel according to its current action and clears focus on dismissal. A filtered-empty state now offers a localized Clear action that resets provider, type and query together.
- **Downloaded recovery:** Failed movie/show cards expose a 48 dp Retry action that re-queues the matching resumable download items. Existing pause/resume behavior remains separate.
- **Backdrop cost:** Library backdrop capture layers are allocated only while an active destination has a visible consumer. Studio Saved, Downloaded, Cloud and Servers backdrops now follow their production counterparts.
- **Server/Studio correctness:** Successful empty server libraries render a per-library empty state; Cloud Studio refresh state is transient and does not replay after restoration.
- **Localization:** Filled the audited French gaps for Saved filters, calendar, Downloaded, Cloud, Servers, AniList, WeTrakr, PublicMetaDB and Liquid Glass Studio.

Regression coverage was added for measured first-frame chrome height, tab scrollability/selection, Cloud filter clearing, failed-download retry, successful empty server shelves, Studio refresh restoration and destination-specific preview backdrops.

**Verification remains pending by owner instruction:** no Gradle tests, builds, benchmarks or CI workflows have been run. These changes must not be described as build- or test-verified until the focused verification tasks and phone/tablet visual checks are explicitly authorized and completed. In particular, check the pinned viewport on compact-height landscape and large text, verify the Cloud search focus/cancel path with TalkBack, and check failed series with mixed queued/failed episodes before handoff.
