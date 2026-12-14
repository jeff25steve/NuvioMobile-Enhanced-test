# Premium Voice Search Surface Implementation Plan

> **For agentic workers:** Follow the project's Superpowers TDD and verification workflows. Tasks are implemented on `feat/voice-search-premium-surface-20261213` and target `main-build-testing`.

**Goal:** Make on-device voice search discoverable, visually coherent and recoverable without weakening local-match quality or connected-source privacy consent.

**Architecture:** Keep `VoiceSearchCoordinator`, `PlatformVoiceSearch` and the existing four-ribbon renderer. Add a visible microphone action to the Search header; use explicit tap to enable the profile-local voice-search switch and start recognition. Add the missing connected-source setting row to the existing Layout page and wire it to its pre-existing disclosure dialog. Move the full-height reactive ribbon into the status surface, leaving a compact active indicator in the floating navigation pill.

**Tech Stack:** Kotlin, Compose Multiplatform, existing Android on-device SpeechRecognizer, existing GPU/Canvas waveform.

**Spec:** `docs/superpowers/specs/2026-11-30-voice-search-end-to-end-design.md`

## Global Constraints
- Android phones/tablets and shared Search/settings UI only; do not target Android TV.
- Speech audio and partial hypotheses stay on-device.
- Connected-source search stays off by default and requires the existing disclosure acknowledgement.
- Only the final recognized title and selected media type may be sent to opted-in connected sources.
- Do not change matcher thresholds, recognizer implementation, dependencies, DRM, playback or unrelated navigation behavior.
- Preserve reduced-motion and screen-reader semantics.

## Review Focus
- Connected-source opt-in is cancelled: the setting must remain disabled and disclosure unacknowledged.
- Connected-source opt-in is confirmed: both acknowledgement and enablement must persist per profile.
- Mic action tapped while voice search is off: enable only local voice search, not connected sources.
- Local match miss with a blank transcript: do not show an empty “You said” line.
- Recognition is busy but the RMS callback is silent: retain ambient waveform motion without implying a recognized title.

---

### Task 1: Connected-source setting reachability

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/LayoutSettingsPage.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/settings/SettingsSearchAnchorTest.kt`

- [x] Add the connected-source row at the existing Layout navigation-controls group, reusing its stable `voice-search-connected-sources` search anchor.
- [x] Keep the row disabled until the main Voice Search switch is enabled.
- [x] Route first enablement through the already-existing disclosure dialog; disable immediately without revoking acknowledgement.
- [x] Extend the anchor regression test to include connected sources and the artwork row.

### Task 2: Explicit Search microphone action

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/search/SearchScreen.kt`
- Modify: `composeApp/src/commonMain/composeResources/values/strings.xml`

- [x] Add a microphone action to the Search header with an accessible label.
- [x] On explicit tap, persist the profile-local Voice Search enablement and start the existing coordinator.
- [x] Preserve the existing long-press gesture as a secondary shortcut.

### Task 3: Premium listening and local-miss recovery surface

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/MainTabsDestination.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/FloatingNavigationBar.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchStatusPresentation.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/VoiceSearchStatusPresentationTest.kt`
- Modify: `composeApp/src/commonMain/composeResources/values/strings.xml`

- [x] Place the existing four-ribbon waveform in the primary status surface at a useful 88dp height.
- [x] Replace the tiny secondary nav waveform with a compact listening label; retain navigation lock while active.
- [x] Keep local-miss title, status and connected-search recovery instructions distinct.
- [x] Preserve typed Search fallback and explicit cancel.

### Task 4: Verification

- [ ] Run common voice/settings tests and Android host tests.
- [ ] Run Android debug and Play Store debug builds.
- [ ] Review exact-head GitHub Actions results; do not merge on a failed or incomplete required check.
- [ ] Validate mic permission, transcription, local match, local miss, opt-in disclosure and cancellation on a physical Android phone.
