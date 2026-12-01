# Voice Search to Detail Artwork Continuity Implementation Plan

> **For agentic workers:** Follow the project's Superpowers engineering rules. Implement the change as one cohesive commit; do not start Gradle builds or CI without authorization.

**Goal:** Carry the selected voice-search poster into the detail loading surface and crossfade it into the final detail artwork.

**Architecture:** Extend the existing voice-search navigation payload and serializable detail route with optional title/artwork display data. Reuse Coil and Compose alpha transitions in the existing loading branch and mobile/tablet hero backdrop layers; do not add another navigation animation.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, Navigation 3 1.2.0, Coil 3.6.3.

**Spec:** docs/superpowers/specs/2026-12-01-voice-search-detail-artwork-continuity-design.md

## Global Constraints
- Preserve existing route constructors through default values for new fields.
- Do not alter metadata loading, retries, provider pinning, playback, or poster-navigation timing.
- Validate a chooser's displayed poster against its candidate's declared primary/fallback artwork URLs.
- Keep the feature optional and presentation-only.
- Support both mobile and tablet detail layouts.
- No new dependencies; no Gradle build or CI without authorization.

## Review Focus
- A selected fallback poster, not just the candidate's original URL, is carried into details.
- An arbitrary URL supplied by a caller is rejected by the artwork handoff helper.
- No artwork URL preserves the current spinner-only loading state and hero behavior.
- A failed destination backdrop keeps the initial artwork visible instead of fading to blank.
- Existing detail routes with no initial artwork remain unchanged.

---

### Task 1: Carry validated voice-search artwork into navigation

**Files:**
- Create: composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/VoiceSearchArtworkHandoff.kt
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/VoiceSearchCoordinator.kt
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchChoiceDialog.kt
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/navigation/Routes.kt
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/MainAppContent.kt
- Test: composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/VoiceSearchArtworkHandoffTest.kt

- [x] Add failing tests for displayed fallback selection, invalid URL rejection, fallback-only candidates, and blank URLs.
- [x] Verify the tests fail before adding the helper.
- [x] Add voiceSearchHandoffArtworkUrl and wire it into direct and chooser selection paths.
- [x] Pass the selected title and artwork URL into DetailRoute using optional route data.

### Task 2: Preserve the poster while detail artwork loads

**Files:**
- Create: composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/DetailArtworkHandoff.kt
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/DetailsDestinations.kt
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/MetaDetailsScreen.kt
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/components/DetailHero.kt
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/components/TabletDetailHero.kt
- Test: composeApp/src/commonTest/kotlin/com/nuvio/app/features/details/DetailArtworkHandoffTest.kt

- [x] Add failing tests for no initial artwork, full placeholder visibility, inverse crossfade, completion, clamping, and failed destination artwork.
- [x] Verify the tests fail before adding the helper.
- [x] Implement detailInitialArtworkAlpha and retain the fallback after destination image failure.
- [x] Show the initial artwork and selected title during metadata loading.
- [x] Keep the initial image under mobile/tablet hero backdrops until destination artwork reveals.

### Task 3: Verify and review

- [x] Compile and run both isolated Kotlin helper harnesses (10 assertions passed).
- [x] Inspect changed files and compare against the expected branch head.
- [ ] Do not run Gradle tests, Android/iOS builds, or CI until authorized.
- [ ] Push one cohesive commit to main-build-testing with a fast-forward-only expected-head check.
