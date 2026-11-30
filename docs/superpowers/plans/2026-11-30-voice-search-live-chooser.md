# Voice Search Live Chooser Implementation Plan

> **For agentic workers:** Use the native inline execution method; work task-by-task and preserve the branch's existing changes.

**Goal:** Make voice search display live transcript feedback and a fast, artwork-rich Liquid Glass chooser while restoring reliable full-track navigation layout.

**Architecture:** Keep recognition and matching in the existing platform adapters/coordinator. Enrich the existing candidate model from cached metadata, stream connected-source hits into the coordinator, and render a dedicated centred Compose dialog using the app's existing sheet-glass surface. Keep the navigation bar's outer geometry untouched and render transcript plus beam within its existing bounds.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, Coil 3.6.3, Android SpeechRecognizer, Apple Speech/SpeechAnalyzer, SwiftUI host.

**Spec:** `docs/superpowers/specs/2026-11-30-voice-search-live-chooser-design.md`

## Global Constraints
- Do not change the nav bar's track height, position, tab order, scroll/collapse state or Jelly physics.
- Partial transcript and audio remain on-device; connected search receives only the final spoken title when explicitly enabled.
- Preserve session/profile checks and current matching/ranking thresholds.
- No new dependency; reuse Coil 3.6.3 and existing Liquid Glass infrastructure.
- No build, tests, benchmarks, emulator/simulator runs or CI without explicit user approval.

## Review Focus
- Platform recogniser emits no partial hypotheses: listening prompt and final result must still work.
- No artwork URL or image request failure: stable placeholder and title selection still work.
- Connected searches finish out of order: identity deduplication and relevance ordering remain stable.
- Filter leaves no visible candidates: clear empty-filter feedback and reset path remain usable.
- Navigation switches compact/expanded during voice search: pill geometry and transcript stay within full track bounds.

---

### Task 1: Partial transcript and candidate artwork model

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/VoiceSearchCoordinator.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/LocalTitleMatcher.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/LocalVoiceTitleIndex.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/ConnectedVoiceSearchFallback.kt`
- Modify: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/VoiceSearchCoordinatorTest.kt`
- Modify: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/ConnectedVoiceSearchFallbackTest.kt`

- [ ] Test partial-transcript phase acceptance and candidate artwork propagation.
- [ ] Implement transient transcript state and optional artwork URLs.
- [ ] Reuse cached local landscapePoster/banner/poster and offline background/poster.
- [ ] Carry connected preview landscapePoster/banner/poster through candidate mapping.

### Task 2: Recognition callbacks and progressive connected search

**Files:**
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/features/voice/PlatformVoiceSearch.android.kt`
- Modify: `iosApp/iosApp/ContentView.swift`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/ConnectedVoiceSearchFallback.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/VoiceSearchCoordinator.kt`

- [ ] Add Android EXTRA_PARTIAL_RESULTS and forward transient onPartialResults callbacks.
- [ ] Forward interim SpeechAnalyzer and legacy iOS result text while preserving finalization.
- [ ] Publish local ambiguous matches immediately; stream connected-source hits into the same chooser.
- [ ] Keep a loading-only chooser visible when local search has no match but connected search is enabled.
- [ ] Preserve final single-match navigation and cancellation/session guards.

### Task 3: Live waveform/transcript and Liquid Glass chooser

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveform.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/FloatingNavigationBar.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/MainTabsDestination.kt`
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchChoiceDialog.kt`
- Modify: `composeApp/src/commonMain/composeResources/values/strings.xml`

- [ ] Keep full-width beam and show one-line transcript/status in the same existing pill bounds.
- [ ] Replace stock AlertDialog with centred custom Dialog using Nuvio's frosted sheet glass recipe.
- [ ] Render stable 16:9 artwork rows, title, media type and source using Coil AsyncImage.
- [ ] Add filter menu (All, Movies, TV shows), fixed header/footer, lazy list stable keys, connected-loading state and empty-filter state.
- [ ] Wire cancellation, candidate selection and Back without changing navigation behavior.

### Task 4: Navigation and chooser regression coverage

**Files:**
- Modify: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/core/ui/FloatingNavigationBarGestureTest.kt`
- Modify: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/VoiceSearchCoordinatorTest.kt`
- Modify: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/ConnectedVoiceSearchFallbackTest.kt`

- [ ] Cover full-width targets and waveform, plus return to full-width targets after voice deactivation.
- [ ] Cover live transcript acceptance only while Listening and progressive candidate merging/deduplication.
- [ ] Record that tests are committed but not executed until explicit user approval.
