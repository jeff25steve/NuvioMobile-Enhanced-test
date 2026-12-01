# Library Experience Redesign — Design Specification

**Status:** Proposed design — awaiting owner approval  
**Date:** 1 December 2026  
**Repository:** `jeff25steve/NuvioMobile-Enhanced-test`  
**Target branch:** `main-build-testing`  
**Design baseline:** `a7721729192622a68330e17fcb4326c3f0d90c0a`  
**Scope:** Library presentation, navigation, mode-specific layouts, Liquid Glass integration, and the Library Liquid Glass Studio preview

> This document records the approved direction and the design contract for implementation. It does not authorize product-code changes, builds, tests, or CI execution. Those remain gated by the owner's approval of this specification and subsequent implementation plan.

---

## 1. Intent

Turn Library into a coherent, premium-feeling media workspace with four destinations — **Saved, Downloaded, Cloud, and Servers** — that share a predictable navigation system without being forced into one generic screen template.

The quality bar is not “more decoration” or “more glass.” It is a carefully composed interface in which the user's content is dominant, controls are easy to locate, metadata is trustworthy, motion is purposeful, and each destination makes its primary task immediately understandable.

The redesign must feel authored for Nuvio: use its existing type, spacing, poster, shape, colour and component language. It should not look like a collection of fashionable effects assembled from unrelated examples. Apple's guidance is a reference for hierarchy, adaptive materials, platform familiarity and motion — not a direction to copy Apple's interface wholesale.

The Library Liquid Glass Studio must accurately demonstrate the four production destinations and the actual surfaces available within each. A setting preview that looks impressive but does not represent the live screen is not acceptable.

## 2. Goals

1. Establish one clear, consistent Library navigation structure, with exactly one visible destination selector at a time.
2. Give Saved, Downloaded, Cloud and Servers distinct, task-appropriate compositions.
3. Improve the first-screen hierarchy so a user can identify where they are, what content is present and what the next useful action is without scanning several competing rows of controls.
4. Keep Saved poster browsing cinematic and efficient while retaining all existing filters and display preferences.
5. Make Downloaded feel like a managed offline media library, with active work and completed content clearly distinguished.
6. Make Cloud filtering, searching, refreshing and selecting files feel like one coherent workflow.
7. Make connected Server shelves, loading, failures and retry behaviour easy to understand without inventing server-management features.
8. Preserve stable, predictable scrolling when users switch destinations, change filters, rotate the device or resize a window.
9. Use Liquid Glass sparingly and intentionally, with a robust readable fallback and no unnecessary backdrop work.
10. Bring the Studio preview to parity with all four destinations, including Servers.
11. Preserve accessibility, responsive layouts, localisation, existing preferences and current Library actions.
12. Deliver a visually meaningful improvement without broadening the task into a redesign of Home, Search, Details, Player, Settings or global app navigation.

## 3. Non-goals and explicit boundaries

The work is a presentation and interaction redesign, not a rewrite of Library's data layer.

Do not change, unless a concrete presentation requirement proves it necessary and is separately justified:

- Library repositories, remote tracking providers, cloud provider APIs, server APIs, sync/reconciliation, identity matching, persistence formats or profile isolation.
- Download scheduling, transfer engines, retry policies, file storage, playback hand-off or download deletion semantics.
- Watch-state semantics, release-calendar calculations, metadata resolution, poster resolution or provider ordering.
- Player behaviour, playback engines, playback permissions or background playback.
- Global navigation outside the Library screen.
- The application's design-token system or typography system.
- Other features' Liquid Glass surfaces or their settings.
- Existing user customisations, saved filters, sort choices, layout choices, poster sizing or background settings.
- Dependencies or renderer libraries. No new dependency is proposed by this design.
- A new glass treatment on every poster, row or content card.

Do not add fabricated ratings, fake data to production, new provider status claims, or decorative UI which has no functional meaning. Preview fixtures are permitted only inside the Studio preview and must be clearly separated from production state.

## 4. Approaches considered

### A. Saved-first visual polish

Refine Saved's poster grid, pinned controls and glass material, while leaving Downloaded, Cloud, Servers and the editor preview largely as they are.

**Trade-off:** lower risk and quicker to deliver, but it does not resolve the inconsistent navigation structure or the fact that the destinations and editor previews do not feel like one complete feature. This does not meet the requested ambition.

### B. One generic layout for all four destinations

Create one shared header, toolbar and content template, then put all four destinations into the same visual structure.

**Trade-off:** it makes alignment easy, but the four destinations have different jobs. A poster-first saved collection, a download queue, a provider-backed cloud browser and server shelves should not all be forced into the same toolbar and card model. This risks producing a generic, “vibe-coded” template rather than a considered experience.

### C. Cohesive Library shell with destination-specific experiences and a four-mode Studio preview

Unify the navigation and shared interaction rules, but give each destination its own hierarchy and content composition. Use existing Nuvio components and models, then make the Studio preview accurately demonstrate the four live destinations.

**Chosen approach: C.** This is the direction approved by the owner. It offers consistency where consistency helps, and intentional differences where the task requires them.

## 5. What the current implementation tells us

The design is based on the current `main-build-testing` branch, not an earlier screenshot or historical branch.

### 5.1 Existing feature structure to preserve

- `LibraryViewMode` already defines Saved, Downloaded, Cloud and Servers. Saved and Downloaded share library-section presentation semantics.
- Saved already supports horizontal and vertical layouts, section selection, type, genre, year, watched filtering and sorting.
- Downloaded content is projected from download records into library sections. Existing active-download poster cards expose progress and status, including queued, downloading, paused and failed states.
- Cloud already has provider and type filtering, search, refresh, a selected-item/file-picker path, connection states and a dedicated custom-background treatment.
- Servers already loads server shelves and has skeleton, empty and per-shelf failure/retry presentations.
- Existing tests cover important Library glass layout and backdrop-capture decisions.
- The project already has Library-specific Liquid Glass settings and an established preview that reuses real production controls.

These are assets to build on. Do not replace these flows with static mock screens or new parallel components merely to obtain a different appearance.

### 5.2 Confirmed navigation composition defect

The current `LibraryScreen.kt` has three source-selector render sites across two shell areas: one inside the `sourceMode != Saved` header branch, one unconditionally in the shared header, and one in the Saved pinned overlay. Consequently, Downloaded/Cloud/Servers have two header call paths, while Saved has a shared-header call plus its pinned-overlay call. The exact visual overlap depends on the surrounding measurement and viewport layering, but the code has more than one owner for every destination.

The redesign assigns exactly one visible owner per mode: Saved uses the pinned overlay; Downloaded, Cloud and Servers use the standard header slot. The implementation must preserve the Saved top-inset reservation and the Cloud sticky toolbar while removing the other selector call paths.

### 5.3 Scroll and pinned chrome are coupled

Saved intentionally layers its source selector and filters above the scrolling poster content, while reserving initial list space using explicit insets. The content backdrop is captured separately from the overlay so the glass does not sample itself.

This arrangement is sensitive to coordination between the viewport, fixed controls, backdrop source and reserved top padding. Simplifying it must not reintroduce the previously reported symptoms of controls appearing in the wrong vertical position, filters moving to the bottom, or a full-width opaque bar obscuring poster artwork.

The current screen also uses a shared lazy-list state. The redesigned experience needs an explicit per-destination scroll policy; switching between Saved, Downloaded, Cloud and Servers must not accidentally carry an unrelated offset into another destination.

### 5.4 Cloud has its own visual context

Cloud currently uses a dedicated dark/custom-art background and a sticky toolbar. Its header scrim and toolbar background are separate concerns from Saved's poster backdrop. Preserve this distinction while making the boundary between the title area, destination selector and Cloud toolbar feel deliberate. A black strip or sudden opaque rectangle at the top is not an acceptable fallback for missing artwork.

### 5.5 Studio preview coverage is incomplete

The current Library Studio preview can select Saved, Downloaded and Cloud, but the source switch is constructed with `showServers = false`. Its representative content and glass controls are mainly designed around Saved and Cloud. Downloaded and Servers therefore do not have equally representative production-like previews.

The redesigned preview must expose all four destinations and demonstrate the correct content hierarchy for each. The preview should not claim parity simply because the same selector is visible.

### 5.6 Saved filter controls are not currently composed

The current `LibrarySavedControls` implementation in `LibrarySavedContent.kt` creates the `facetChips` and `leadingChips` composable lambdas, but the function returns without invoking either lambda. The `LibraryFilterRow` helper is also defined but has no call site in the current file. The 17 November 2026 version of this file (`39c7d61f153ec1a1a144320d5ee6eb06c613e28f`) contains the missing responsive composition: it chooses one row when the available width permits, otherwise keeps leading filters in a horizontal row and places facets in a second row.

This is a confirmed presentation regression in the current branch snapshot. The implementation must restore the responsive composition using the existing helpers and current Nuvio spacing/width rules, then add UI-level regression coverage that proves the active filter controls are present. Do not copy the historical file wholesale; reconcile the intended layout with current signatures, glass-preview parameters and the new clear-filter action.

## 6. Experience architecture

### 6.1 One Library shell

Use one consistent Library shell with these responsibilities:

- **Title/context:** identify the active destination. For Saved, preserve the current tracking-source context where applicable. Downloaded identifies the offline destination. Cloud and Servers identify their active content context without inventing metadata unavailable from the model.
- **Destination navigation:** one selector for Saved, Downloaded, Cloud and Servers, with Servers shown only when the current availability rules allow it.
- **Contextual actions:** actions remain in predictable positions and appear only when relevant to the active destination. The same action should not move between unrelated corners as the user changes modes.
- **Content viewport:** each destination owns its layout, scroll state and top inset policy.
- **Transient UI:** sheets, dialogs, file selection and calendar presentation remain layered above the content and retain existing dismissal and action semantics.

The selector is a navigation control, not a decorative row of chips. It must remain easy to find and must never be rendered twice. Its geometry should be consistent across destinations even when contextual actions differ.

For compact widths, the selector may use the existing native segmented-control path where available and the existing Compose fallback elsewhere. For wider layouts, adapt spacing and available width rather than stretching text or clipping controls. Do not introduce a second app-wide sidebar or new global navigation in this task.

### 6.2 Saved — cinematic collection

**Primary job:** browse and organise the user's saved media.

Composition:

- Keep posters and their artwork as the visual centre of the screen.
- Give the title and active tracking source a clear but restrained header.
- Keep the destination selector in the shared navigation slot.
- Put the relevant Saved controls in a compact, coordinated filter area close to the top of the collection.
- Make selected filters legible at a glance and provide a clear path to reset them.
- Respect the existing horizontal/vertical layout preference, poster metrics, provider section order and current sort/filter semantics.
- Preserve the release calendar action and its existing modal flow.

Filter organisation should have a clear primary/secondary hierarchy. Section/list, type and sort are primary controls when the current layout/source supports them. Genre, year and watched status are contextual facets. Do not cram every facet into a permanently expanded row on small phones. Use the existing dropdown/menu patterns for overflow rather than inventing a tiny icon-only control with an unclear meaning.

When the user changes a filter, the selected value must remain visible, the collection must update without a confusing jump, and a reset must restore the correct unfiltered state. Keep horizontal and vertical layout behaviour aligned.

### 6.3 Downloaded — offline media library

**Primary job:** answer “what can I watch offline?” and “what is happening with my downloads?”

Composition:

- Begin with a concise offline-library identity and useful summary when data exists.
- Keep the current download-folder action discoverable.
- Give active/queued/paused/failed work a clear area before or separate from completed offline titles. The exact visual grouping should reuse current download state and must not invent a second queue.
- Retain the current progress representation, status meaning, pause/resume, open, retry, cancel and remove actions.
- Completed downloads should use the existing artwork/poster treatment and section grouping where available.
- Distinguish an empty offline library from an active queue with no completed titles.
- Provide an explicit, helpful state when the configured storage folder is missing or inaccessible, rather than implying files have been deleted.

Do not turn this screen into a generic file-manager table. The user is managing media, so artwork, title identity, series grouping and offline availability remain central. Avoid putting Liquid Glass around every progress card; status and progress need strong contrast and stable rendering.

### 6.4 Cloud — remote provider library

**Primary job:** find and open content already available from the user's configured cloud providers.

Composition:

- Present provider, media type and search as one related control area.
- Keep refresh and connection actions in predictable locations.
- Make active provider/type/search filters obvious and reversible.
- Preserve the current file-picker route and its back-to-results behaviour.
- Use the Cloud background only as a content backdrop, not as a reason to reduce text contrast.
- Keep the sticky toolbar's top edge, header scrim and destination navigation visually integrated.
- When no provider is connected, disabled, refreshing or empty, use the existing appropriate action/state and do not render a misleading blank grid.

Search should remain easy to access without forcing the user through multiple unrelated expansion steps. A selected item/file picker is a focused task state; its back affordance and context must be clear.

### 6.5 Servers — connected home libraries

**Primary job:** browse content from the servers the user has configured.

Composition:

- Preserve one shelf per available server library.
- Give each shelf a clear title/source context based on the existing server reference and available data.
- Keep poster dimensions and shelf spacing aligned with the rest of Nuvio.
- Retain loading skeletons, per-shelf failure messages and retry.
- If there are no enabled servers, preserve the existing mode availability/fallback behaviour rather than exposing a dead destination.
- Do not add a new server management or connection wizard in this redesign.

Server shelf ordering, item limits and repository calls remain owned by existing server logic. Visual polish must not increase server requests or eagerly load unrelated library data.

## 7. Scrolling, layout and responsive behaviour

### 7.1 Scroll ownership

Each destination must have a deliberate scroll-state policy. Prefer independent remembered list state for Saved, Downloaded, Cloud and Servers, or an equivalent explicit save/restore design if the current `NuvioScreen` constraints make that safer.

Acceptance behaviour:

- Switching away from a destination and returning restores its meaningful position.
- An explicit scroll-to-top request continues to scroll the currently active destination to the top.
- Changing a filter that invalidates the current item should move to a sensible valid position without a large arbitrary jump.
- Changing layout mode should not leave the viewport halfway through an unrelated row.
- Stable item keys must be used for dynamic collections and shelves.
- A destination with no content must not inherit the previous destination's overscroll, pinned-header position or stale selection.

The implementation plan must inspect the exact state and inset behaviour of `NuvioScreen` before selecting the state-holder shape. Do not introduce a scroll framework or dependency.

### 7.2 Phone, landscape and larger windows

The layout must be checked at minimum across:

- Narrow phone portrait.
- Large phone portrait.
- Phone landscape.
- Tablet portrait and landscape.
- Resized/narrow window contexts where the platform supports them.

Use existing Nuvio breakpoints, density and poster metrics. The poster grid should use the available width sensibly; controls should reflow or move into supported menus before they overlap or truncate. Larger screens may use more columns and more available metadata, but the feature must still read as the same Library.

### 7.3 Insets and safe areas

The title, destination selector, sticky toolbar, scroll viewport and system bars must have one clear inset contract. Avoid compensating for the same top or bottom inset in multiple nested containers. Preserve the existing safe drawing and native tab-bar auto-hide behaviour.

## 8. Visual language and craft

The redesign should look deliberately designed, not generated from a generic “modern streaming app” template.

- Use existing Nuvio typography, colour, spacing, shape and poster tokens. Introduce a new token only if the existing system cannot express a documented need.
- Keep hierarchy visible through alignment, spacing, contrast and typographic weight before adding background treatments.
- Poster art provides the expression and colour; chrome should be quiet enough for artwork to remain the focus.
- Align poster crops/aspect ratios, grid gutters, section baselines, filter heights and icon sizes to the existing system.
- Prefer consistent, recognisable action placement over novel icon-only controls.
- Keep iconography semantically correct and consistent. Do not substitute text for official branding or invent provider marks.
- Use shadows only where they establish useful depth or protect legibility. Avoid stacked shadows, decorative outlines on every component, excessive gradients, neon accents, random floating pills and gratuitous blur.
- Loading, empty, error and offline states are designed parts of the experience, not afterthoughts.
- Avoid layout shifts as posters load. Artwork placeholders should reserve the final geometry, and metadata that becomes available later must not cause controls or posters to jump.
- Make labels and selected values understandable at larger text scales and in localisation.

## 9. Liquid Glass policy

### 9.1 Material hierarchy

Apple's current guidance places Liquid Glass in the functional layer — navigation and important controls — and standard materials in the content layer. It explicitly discourages spreading Liquid Glass across cards and content rows.

Apply that principle as follows:

- **Shared Library destination selector:** the principal Library glass surface when enabled.
- **Saved filters/sort:** retain the existing independently configurable surfaces; apply glass only to these actual controls.
- **Cloud filters/search:** retain the existing configured surfaces where the control is visible.
- **Cloud cards:** do not expand use of the existing Cloud card glass merely because a card exists. Keep the current user setting and verify whether that surface is a true interactive control or content presentation; default design should prefer a standard content surface if it is only a content card.
- **Calendar:** retain its existing separate modal surface.
- **Downloaded posters, progress badges and Server shelves:** use ordinary content surfaces and artwork. Do not add per-card glass in this scope.

Use a regular/frosted-like treatment for controls with text or substantial information. A clearer media-backed treatment is acceptable only where the background is genuinely rich and the text remains legible. Bright poster art may need dimming/contrast support; do not assume one fixed alpha works for all images.

### 9.2 One backdrop source, active consumers only

Preserve the existing Nuvio backdrop source/consumer architecture:

- One correctly scoped captured content source for the currently visible Library composition.
- Foreground consumers sample that source; the source must not record its own glass controls.
- Capture only when a visible, active surface requires it.
- Release or clear source coordinates using the existing lifecycle.
- Do not record each poster/card independently.
- Do not add an extra capture layer or a second glass renderer to solve a composition problem.

The Haze issue discussed in the research is a useful performance warning: several independent effects over a changing feed can cause repeated source recording. However, Haze is not the renderer used by Nuvio, so its frame timings must not be copied as if they were Nuvio measurements. Use it to justify disciplined capture ownership and later profiling, not an unverified claim that Nuvio has the same cost.

### 9.3 Contrast, user control and fallback

- Preserve the existing global Liquid Glass enable/disable control and the per-surface settings.
- Do not silently force glass on when the global setting is off.
- Solid/static fallbacks must maintain the same shapes, hierarchy and contrast.
- Test light and dark themes and bright/dark poster backdrops.
- Respect any available system accessibility signals. Where a system-level transparency preference is not available on a platform, retain the app's own controls rather than pretending the platform exposes one.
- Avoid low-contrast placeholder text or thin icon strokes over busy artwork.
- Never let clear glass be the only visual signal for selection, status or an enabled control.

The shared Compose renderer is Nuvio's implementation; it must not be represented as guaranteed pixel/behaviour parity with Apple's native SwiftUI/UIKit Liquid Glass. Use the existing platform-specific native-control gate where it is already supported, and maintain an honest fallback on platforms where an effect is unavailable.

## 10. Motion and interaction

Motion should explain state changes and maintain spatial continuity. It must not be used to make a static screen look busy.

- Destination selection should have a clear, restrained state transition.
- Switching between different content types should avoid a full-screen carousel-like slide that makes the user lose context.
- A small selection indicator/material response is preferable to multiple simultaneous scale, blur and parallax effects.
- Filter expansion should preserve the user's context and should not unexpectedly move the poster grid.
- Poster loading should not animate layout dimensions.
- Press feedback should be immediate and proportionate; avoid elastic movement on every control.
- No continuously animated blur, refractive sampling or decorative glass effects while the user is simply browsing.
- Do not run Library glass work while the user is watching media elsewhere.
- If Reduce Motion is enabled, replace movement/scale/elasticity with a short dissolve, highlight or colour-state change; avoid animated blur and parallax.

The plan should reuse established motion conventions and existing animation helpers where possible. Exact spring/timing values should be selected after inspecting the current tokens and components, not invented in the design doc.

## 11. Accessibility and semantics

Every custom or adapted control must have:

- A meaningful accessible name.
- Correct selected/checked/expanded state.
- A useful role and action description.
- Logical screen-reader traversal order.
- A visible focus state where keyboard/focus navigation applies.
- A text or icon-plus-text status that does not rely on colour alone.

Also verify:

- Large text and font scaling.
- Increased contrast and reduced transparency.
- Reduce Motion / system animation scale.
- Dynamic background contrast in light and dark themes.
- Touch target size using current Nuvio conventions.
- Filter dropdowns and file-picker actions with TalkBack and VoiceOver.
- That decorative artwork and glass highlights do not pollute the accessibility tree.

Do not remove textual labels from important actions merely to fit more icons into the header.

## 12. Liquid Glass Studio preview

The Studio preview is part of the feature, not a separate illustrative mockup.

It must provide all four destinations:

| Mode | Preview content and controls |
|---|---|
| Saved | Real `LibrarySourceSwitch`, real `LibrarySavedControls`, representative poster grid, Saved filter/sort surfaces and calendar entry point |
| Downloaded | Active and queued download example, completed offline poster sections, location/queue summary, production-equivalent navigation and contextual actions |
| Cloud | Real `CloudLibraryToolbar`, provider/type selection, search control, representative results and file-picker/back state |
| Servers | Representative server shelves, source labels, poster rows, and production-equivalent navigation |

Requirements:

- Include Servers in the source switch when the preview explicitly represents it, independently of whether a real server is configured on the device.
- Keep preview fixture data isolated from real repositories, credentials, history and download state.
- Reuse the production components, surface enum, recipes, shapes, text-contrast scope and control geometry. Avoid static lookalike controls.
- A control must only offer surface editing when that surface exists in the visible preview.
- Selection highlighting must identify the exact control being edited without changing its normal appearance more than necessary.
- Changes to radius, tint, blur, refraction and other supported properties should update the preview immediately using the same production surface code.
- The preview must demonstrate the correct backdrop and scroll relationship, not merely place a glass panel over a static screenshot.
- Avoid an oversized preview that crops the important interaction or a fake “live” preview that is visually disconnected from production.

## 13. Implementation boundaries and likely touchpoints

Expected primary touchpoints (confirm exact paths and signatures again at implementation time):

- `features/library/LibraryScreen.kt` — navigation ownership, header composition, mode-specific viewport, scroll state, insets and active backdrop policy.
- `features/library/LibrarySavedContent.kt` — Saved control hierarchy and filter layout, only as needed.
- `features/library/LibraryDownloadedContent.kt` — existing download presentation composition, only as needed.
- `features/library/LibraryServerContent.kt` — server shelf composition and state presentation, only as needed.
- `core/ui/glass/LiquidGlass.kt` — only if the current source/consumer contract has a demonstrated defect; avoid broad renderer changes.
- `core/ui/glass/LiquidGlassSurfaceSettings.kt` — preserve existing surface IDs/settings unless a genuine missing need is proven.
- `features/settings/LiquidGlassSurfacesSettingsSheet.kt` and `LiquidGlassPreviewSizing.kt` — four-mode Studio preview and sizing.
- Existing Library and glass layout tests, with additional tests for new contracts.

Prefer extracting small presentation components or pure layout helpers when that makes responsibilities testable. Do not split files merely to reduce their line count, and do not build a parallel design system. Keep data projection and repository work in current domain layers.

## 14. Test and acceptance criteria

These are design acceptance requirements, not a claim that tests have run.

### Navigation and layout

- Exactly one destination selector is visible for each active mode.
- Destination labels and selected state remain legible and correctly exposed to assistive technology.
- Contextual actions are in predictable locations and do not overlap the selector.
- No top black strip, stray opaque rectangle or backdrop seam appears when switching modes or loading/failing a Cloud background.
- Saved pinned controls do not duplicate or obscure their title/navigation context.
- Saved filters remain at the top of the content experience, never unexpectedly at the bottom.
- Insets are applied once and remain correct in portrait, landscape and larger layouts.

### Destination behaviour

- Saved retains all existing filtering, sorting, layout, poster and release-calendar functionality.
- Downloaded accurately distinguishes active, queued, paused, failed and completed downloads; existing actions still work.
- Cloud retains provider/type/search, refresh, connect, file selection and return paths.
- Servers retains shelf data, loading skeletons, per-shelf failure and retry.
- Empty, loading, offline, disabled and failure states remain distinct and helpful.

### Scroll and performance

- Each destination preserves its own useful scroll position.
- Explicit scroll-to-top works for the active destination.
- Filtering and layout changes do not introduce large, unnecessary scroll jumps.
- Poster loading does not move surrounding controls.
- Backdrop capture occurs only while a visible active control requires it.
- No glass is needlessly sampled/rendered while the Library is inactive or another feature is playing video.
- Performance is measured on real Android and iOS targets before making claims; no unverified frame-rate or battery-life promises.

### Studio preview

- All four destinations are selectable in preview.
- Each shows production components and the correct available surface targets.
- Downloaded and Servers are not static copies of Saved.
- Live property edits update the same surface logic used by the app.
- Preview interaction never modifies a real repository, account, download or saved item.

### Regression protection

- Existing persisted Library settings remain compatible.
- Existing repository, provider, server, download and playback behaviour is untouched.
- Existing Library/glass tests are retained and extended rather than deleted to make a new implementation pass.
- Android and iOS are both reviewed; one platform's fallback must not be described as native parity with the other.

## 15. Verification strategy and authorisation gates

1. Inspect the current implementation and Gradle task graph before choosing exact test tasks.
2. Add/adjust focused pure tests for navigation ownership, inset/backdrop gating, per-mode state and Studio mode availability.
3. Add UI-level regression coverage for one selector, active actions, filter visibility and each destination's representative states where the existing test harness supports it.
4. After the owner authorizes tests/builds, run the focused tests first, then the agreed Android and iOS verification sequence.
5. Visually review devices or simulators in portrait, landscape, light/dark, large text, reduced transparency/contrast and Reduce Motion.
6. Compare scroll/frame timing against a baseline on actual target hardware, including scroll under active glass and while content/artwork is changing.

**No build, test, benchmark, CI run or release is authorized by this design document.** The owner must explicitly authorize the verification work when ready. Do not trigger a workflow merely to validate this documentation commit.

## 16. Research and design evidence

The following sources informed the design. Official Apple documentation is normative design guidance for the Apple platform; community reports and independent projects are evidence for trade-offs and implementation risks, not rules to copy.

### Apple primary sources

- [Materials — Apple Human Interface Guidelines](https://developer.apple.com/design/human-interface-guidelines/materials/) — functional/content layer separation; regular versus clear materials; sparing use and contrast over rich backgrounds.
- [Adopting Liquid Glass — Apple Developer](https://developer.apple.com/documentation/technologyoverviews/adopting-liquid-glass) — navigation hierarchy, avoiding crowded controls, scroll-edge legibility and accessibility adaptation.
- [WWDC26: Principles of great design](https://developer.apple.com/videos/play/wwdc2026/250/) — purposeful features, predictable placement/behaviour, familiarity, flexibility, simplicity and craft.
- [WWDC26: Communicate your brand identity on iOS](https://developer.apple.com/videos/play/wwdc2026/251/) — keep global UI/navigation familiar while using the content layer to express the product's identity; responsive typography and motion.
- [WWDC26: Platforms State of the Union](https://developer.apple.com/videos/play/wwdc2026/102/) — current Liquid Glass legibility refinements, personalisation and scroll-edge treatment.
- [WWDC26: Refine accessibility for custom controls](https://developer.apple.com/videos/play/wwdc2026/220/) — semantics, names, values, actions and feedback for custom controls.
- [Accessibility — Apple Human Interface Guidelines](https://developer.apple.com/design/human-interface-guidelines/accessibility) — reduced motion, contrast and adapting effects for accessibility.

### Community feedback

- [MacRumors: Where are you setting your Liquid Glass slider? (14 September 2026)](https://forums.macrumors.com/threads/where-are-you-setting-your-liquid-glass-slider.2489367/) — 107 self-selected poll votes were nearly evenly split between clear (36.4%), tinted/readability (31.8%) and middle (31.8%). This is not a representative usability study; it is a useful reminder not to assume one transparency preference suits everyone.
- [MacRumors: Liquid Glass modifications for a better supportable mode (14 November 2026)](https://forums.macrumors.com/threads/liquid-glass-modifications-for-a-better-supportable-mode.2494422/) — qualitative reports about legibility, contrast and the desire to control material intensity. Small sample; treated as anecdotal.

### Projects and implementation evidence

- [Spotube v6.0.0 release notes](https://github.com/team-spotube/spotube/releases/tag/v6.0.0) and [current LibraryScreen source](https://github.com/team-spotube/spotube/blob/master/composeApp/src/commonMain/kotlin/org/spotube/spotube/modules/library/LibraryScreen.kt) — the current implementation separates title/actions from library tabs/content, uses responsive navigation and distinct downloads presentation. Its November 2026 commit history includes library toolbar alignment and local library work. The product is a music player, so only structural patterns are relevant.
- [Jellyfin Android 2.7.0 release](https://github.com/jellyfin/jellyfin-android/releases/tag/v2.7.0) — recent Compose downloads migration, rewritten download support, multi-select deletion and explicit empty/inaccessible-storage handling.
- [ARVIO LibraryViewport helper](https://github.com/ProdigyV21/ARVIO/blob/main/app/src/main/kotlin/com/arflix/tv/ui/screens/watchlist/LibraryViewport.kt) and [its tests](https://github.com/ProdigyV21/ARVIO/blob/main/app/src/test/kotlin/com/arflix/tv/ui/screens/watchlist/LibraryViewportTest.kt) — a useful example of isolating scroll/reveal geometry into pure functions and testing that already-visible items do not move. This is a helper pattern, not a design to copy.
- [Haze issue #1611](https://github.com/chrisbanes/haze/issues/1611) — detailed 2026 report and maintainer reproduction showing that multiple independent glass consumers over a changing feed can replay source content. The measurements are specific to Haze on Android and must not be treated as Nuvio Kyant Backdrop performance measurements.
- [Haze PR #1614](https://github.com/chrisbanes/haze/pull/1614) — maintainer-authored opt-in shared-input implementation and measurements. The experiment remained off by default because it added GPU memory without saving CPU time on the maintainer's device; the findings are Haze-specific, not Nuvio performance data.
- [Kyant Backdrop documentation](https://kyant.gitbook.io/backdrop/api/backdrops) — explicit source/consumer ownership and coordinate-dependent backdrop model. Nuvio already has its own `NuvioBackdrop` source/consumer implementation; this documentation supports preserving that separation, not replacing it with another renderer.
- [LiquidGlass project development status (18 November 2026)](https://liquidglass.shayxo.dev/development-status/) and [accessibility notes](https://liquidglass.shayxo.dev/accessibility/) — current community implementation status and known platform-parity/accessibility limitations. Its unreleased snapshot is not a dependency recommendation.

### Usability research

- [Usability Evaluation and UI/UX Redesign of the Letterboxd Mobile App Using User-Centered Design](https://jurnal.kdi.or.id/index.php/bt/article/view/3772) (10 August 2026) — a small study with nine active users using interviews, cognitive walkthrough and usability measures; reports improved task completion after a user-centred redesign. The sample is too small to generalise, but it supports validating concrete Library tasks rather than judging screenshots alone.

## 17. Technical constraints to resolve during implementation planning

- The repository pins Compose Multiplatform `1.13.0-rc01`, Kotlin `2.4.21`, Material 3 `1.13.0-rc01` and Kyant Backdrop `2.0.1`.
- Context7 resolved Compose Multiplatform, but did not have the exact `1.13.0-rc01` documentation indexed. Its returned current documentation is not sufficient authority for version-specific API changes. The implementation plan must keep to APIs verified against the pinned source/artifacts or official release documentation.
- Context7 resolved the Kyant Backdrop documentation but not an exact `2.0.1`-tagged API set. Preserve the existing implementation unless a specific issue requires a verified change.
- No dependency upgrade is planned.
- The connected GitHub view does not expose a developer's uncommitted local working tree. This design is based on the branch snapshot identified above; any local changes must be reconciled in a real checkout before source implementation.

---

**Approval requested:** review this design specification. Product-code implementation must not begin until the owner approves it. After approval, the next deliverable is a separate implementation plan.
