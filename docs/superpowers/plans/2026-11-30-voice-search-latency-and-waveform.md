# Voice Search Latency and Waveform Height Implementation Plan

> **For agentic workers:** Use this plan task-by-task. Do not run tests, builds, benchmarks, emulators, simulators, or CI until the user explicitly authorizes them.

**Goal:** Make the voice-search waveform use the actual navigation-bar content height in compact and expanded layouts, and reduce cold/warm title matching latency without changing local-only speech privacy or match decisions.

**Architecture:** Keep the existing 2.5D ribbon renderer and recognition backends. Use measured parent bounds for drawing on Android and actual glass-surface inner height on iOS. Move reusable title normalization/token preparation into the revisioned local index, avoid decoding the downloads payload twice on its first cold read, and surface the existing chooser skeleton only when the local index warmup is still pending.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, kotlinx.coroutines 1.10.2, Android SpeechRecognizer, Swift/UIKit/QuartzCore and iOS 26 SpeechAnalyzer.

**Spec:** User-approved voice-search improvement scope in the project conversation.

## Global Constraints

- Preserve on-device speech recognition; never add online audio/transcript fallback.
- Preserve match thresholds, ambiguity behavior, connected-source disclosure and cancellation/session fencing.
- Preserve waveform ribbon depth, particles, audio response, Reduce Motion behavior, navigation-bar geometry and jelly animation.
- Do not start tests, builds, benchmarks, emulators, simulators or CI in this pass.

## Review Focus

- Compact and expanded bars must both constrain the waveform to their actual inner content height.
- Transcript-visible layout must not clip the waveform or let it enlarge the navigation surface.
- Duplicate local titles must remain ambiguous; fuzzy threshold boundaries must remain unchanged.
- A cancelled or profile-switched warmup must not open a stale chooser.
- Connected-source search must retain its current disclosure gate and loading state.

---

### Task 1: Responsive waveform bounds

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveform.kt`
- Modify: `iosApp/iosApp/NuvioSegmentedTabBar.swift`

- [ ] Replace fixed Compose waveform heights/scaling with measured parent height while retaining the existing ribbon renderer.
- [ ] Size the iOS waveform to the available inner height of the active expanded or collapsed glass surface.

### Task 2: Lower local matching cost

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/LocalTitleMatcher.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/LocalVoiceTitleIndex.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/downloads/DownloadsRepository.kt`

- [ ] Precompute normalized title and word-set metadata when candidates are built.
- [ ] Reuse precomputed metadata during matching without changing scoring, thresholds or ambiguity rules.
- [ ] Return the decoded downloads snapshot with its metadata revision so the cold first read decodes the persisted payload once.

### Task 3: Earlier loading feedback

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/VoiceSearchCoordinator.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/MainTabsDestination.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchChoiceDialog.kt`

- [ ] When the final transcript arrives while index warmup is still running, show the existing chooser skeleton immediately.
- [ ] Distinguish local catalogue loading from connected-source loading in the status label.
- [ ] Keep fast warmed-index exact matches on the direct navigation path without flashing the chooser.

### Task 4: Regression coverage and review

**Files:**
- Modify: existing voice matcher/index/coordinator common tests as needed.

- [ ] Add regression assertions for precomputed matching metadata, unchanged scoring and early loading state.
- [ ] Review the final diff and branch head.
- [ ] Defer all test/build/performance execution until the user authorizes it.
