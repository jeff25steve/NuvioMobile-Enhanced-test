# Voice Search Recognition Accuracy Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Improve the words the native recogniser hears for movie and TV titles, without uploading audio/transcripts or changing normal search behaviour.

**Architecture:** Keep native on-device ASR. Supply a small, profile-local, bounded vocabulary of actual catalogue titles as contextual bias hints where the platform supports it. On Android, use `RecognizerIntent.EXTRA_BIASING_STRINGS` (API 33+) while preserving the existing on-device recogniser, locale/model checks, partial/final callbacks and privacy boundary. Keep the common API optional so iOS can adopt native contextual phrases separately without breaking older implementations.

**Tech Stack:** Kotlin Multiplatform, Android SpeechRecognizer / RecognizerIntent, Kotlin tests, existing iOS Speech bridge.

**Spec:** `docs/superpowers/specs/2026-11-29-native-offline-voice-search-design.md` and `docs/superpowers/specs/2026-11-29-secure-voice-search-connected-source-fallback-design.md`.

## Global Constraints

- Android 12 (API 31) and newer use `SpeechRecognizer.createOnDeviceSpeechRecognizer()`.
- Android 13 (API 33) and newer check installed and supported on-device languages before starting recognition.
- Speech/audio and title transcripts are never persisted, logged, synchronised, or sent to Nuvio services.
- The feature never falls back to the ordinary/network recogniser.
- Only active-profile, already-persisted local catalogue metadata may supply contextual phrases; do not trigger catalogue refresh or network work.
- Keep normal Search tap, navigation gestures, waveform and chooser behaviour unchanged.
- No new speech engine or dependency in this pass.
- Do not run tests, builds, benchmarks or CI without explicit user authorisation.

## Review Focus

- Empty or unavailable local index: recognition starts normally with no contextual hints.
- Very large local catalogue: hints remain bounded and do not create a huge recognizer Intent.
- Duplicate titles and punctuation variants: hints are deduplicated without inventing aliases.
- Android below API 33: no unsupported extra is required for recognition.
- Context hints fail or are ignored by a recognition service: normal on-device recognition still proceeds.
- Profile switch/cancel: a previous profile's vocabulary must not leak into a later session.

---

### Task 1: Build a bounded, deterministic contextual title vocabulary

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/LocalVoiceTitleIndex.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/LocalTitleMatcher.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/LocalTitleMatcherTest.kt`

**Interfaces:**
- Produces `LocalVoiceTitleIndex.readContextualPhrases(maxPhrases: Int = 100): List<String>`.
- Reads only the existing active-profile cache and candidate metadata.
- Keeps canonical display titles; does not send or persist recognition output.

- [ ] Add tests proving title hints are unique, nonblank, bounded to 100 by default, stable in order, and empty when the index is empty.
- [ ] Implement the helper using existing indexed candidates only; do not add network calls or expand the 4,000-candidate index cap.
- [ ] Preserve useful source ordering instead of alphabetically sorting the entire candidate list; ensure a large Home snapshot cannot permanently starve Library/downloaded titles in the hint set.
- [ ] Do not run tests until separately authorised.

### Task 2: Add Android contextual bias without changing the ASR privacy model

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/PlatformVoiceSearch.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/VoiceSearchCoordinator.kt`
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/features/voice/PlatformVoiceSearch.android.kt`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/voice/PlatformVoiceSearchErrorTest.kt`

**Interfaces:**
- Change platform start to `start(sessionId: Long, contextualPhrases: List<String> = emptyList())`.
- Android request builder accepts the phrases and adds `EXTRA_BIASING_STRINGS` only on API 33+ and only when the sanitised list is nonempty.
- Existing on-device recognizer creation, support checks, selected locale, WEB_SEARCH model, partial callbacks and up-to-five final hypotheses remain intact.

- [ ] Add tests for sanitisation/deduplication, empty phrase omission, and the API-level gate.
- [ ] Pass the current profile's bounded vocabulary when the user activates voice search; ensure the list is created from the same profile snapshot used for matching.
- [ ] Add contextual bias to the existing recognition Intent only; never switch to generic/network `createSpeechRecognizer()`.
- [ ] Preserve fallback behaviour if hints are unsupported or ignored by the system service.
- [ ] Do not run tests until separately authorised.

### Task 3: Add Apple-native contextual phrase hints

**Files:**
- Locate and modify the existing Swift SpeechAnalyzer/SFSpeechRecognizer bridge that handles `NuvioVoiceSearchStart`.
- Modify: `composeApp/src/iosMain/kotlin/com/nuvio/app/features/voice/PlatformVoiceSearch.ios.kt`
- Add/extend the existing iOS voice-search tests where available.

**Interfaces:**
- Pass the bounded phrase list in the existing start notification payload.
- Apply it using the native request's contextual phrase API where supported by the current implementation and deployment target.
- Preserve on-device-only requirements and existing SpeechAnalyzer asset/lifecycle handling.

- [ ] Inspect the actual Swift bridge and deployment-target guards before changing it.
- [ ] Add tests for empty hints and bounded phrase propagation.
- [ ] Implement native contextual phrases without introducing a new speech dependency or relaxing on-device requirements.
- [ ] Do not run tests/builds until separately authorised.

### Task 4: Final source review

- [ ] Review the diff for privacy leaks, unsupported API calls, profile leakage and changes to ordinary search.
- [ ] Verify source compatibility by inspection only; no build/test/CI until authorised.
- [ ] Report exact changed files, commit SHA, and all validation not performed.
