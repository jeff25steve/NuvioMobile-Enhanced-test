# Voice Search End-to-End Implementation Plan

> **For agentic workers:** Execute task-by-task with tests first. Keep changes isolated on `voice-search-quality-staging-20261130`; do not integrate until available verification is green.

**Goal:** Make voice search start immediately, identify titles and providers correctly, and remain reliable and efficient across Android and iOS.

**Architecture:** Keep speech capture platform-native and matching/provider policy common. Start recognition with cached hints while local indexing warms independently; preserve hypothesis confidence; carry stable provider identity through metadata navigation; keep chooser work progressive and bounded.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, kotlinx-coroutines 1.10.2, Android SpeechRecognizer, iOS 26 SpeechAnalyzer/DictationTranscriber, SwiftUI/UIKit.

**Spec:** `docs/superpowers/specs/2026-11-30-voice-search-end-to-end-design.md`

## Global Constraints
- Preserve local-only speech processing; never send audio to connected sources.
- Keep Android framework types in `androidMain`.
- Do not make recognition wait for cold catalogue I/O or contextual-hint generation.
- Do not merge unrelated providers based on media ID alone.
- Do not silently route a provider-specific ID to a different provider.
- Existing routes without a provider key retain current behavior.
- Keep request, concurrency, candidate and timeout budgets bounded.
- No CI dispatch during implementation; one final verification after coordinated changes.

## Review Focus
- Cold index read stalls: recognition starts before an incomplete index Deferred completes.
- Stale profile/session: cancelled or replaced sessions cannot update hints, UI or navigation.
- Confidence index drift: blank/duplicate hypotheses retain original confidence values.
- Provider ID collisions: identical IDs from different providers remain distinct and open their own metadata.
- Audio finalisation race: normal end-of-input finishes results; cancellation cannot publish late output.
- Compact geometry/reduced motion: waveform fits measured bar bounds and does not animate when reduced motion is enabled.

---

### Task 1: Immediate recognition and independent index warm-up

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/VoiceSearchCoordinator.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/VoiceSearchCoordinatorTest.kt`

**Interfaces:** Keep `LocalVoiceTitleIndex.readCandidates(): List<LocalTitleCandidate>`; reuse the same `Deferred<List<LocalTitleCandidate>>` for final matching.

- [ ] Add a test proving platform start is invoked while an intentionally incomplete index Deferred remains incomplete.
- [ ] Run the test and confirm it fails because start currently waits for contextual phrase preparation.
- [ ] Add an in-memory cached contextual-phrase snapshot scoped to the active profile.
- [ ] Start the platform recogniser immediately using the last snapshot (empty on a cold first run).
- [ ] Warm candidates and rebuild the phrase snapshot independently; publish only for the still-active profile.
- [ ] Confirm final matching awaits the same Deferred and does not decode the index twice.
- [ ] Run coordinator and index-cache tests.

### Task 2: Confidence-preserving title matching

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/VoiceSearchCoordinator.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/LocalTitleMatcher.kt`
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/features/voice/PlatformVoiceSearch.android.kt`
- Modify: `iosApp/iosApp/ContentView.swift`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/LocalTitleMatcherTest.kt`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/voice/PlatformVoiceSearchErrorTest.kt`

**Interfaces:** Preserve `VoiceSearchTranscriptAlternative(text, confidence)` until matching completes; matcher accepts optional aligned confidence values with defaults for existing callers.

- [ ] Test confidence alignment through blank entries, duplicate normalization and invalid values.
- [ ] Test confidence is only a small tie-breaker and cannot override a materially stronger title match.
- [ ] Run tests and confirm new cases fail against current text-only matching.
- [ ] Pass transcript/confidence pairs to local scoring without independently sorting the lists.
- [ ] Use confidence as a bounded 2% ranking contribution; absent confidence is neutral.
- [ ] Run matcher, coordinator and Android host tests.

### Task 3: Provider identity from search through details

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/addons/AddonModels.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/ConnectedVoiceSearchFallback.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/VoiceSearchCoordinator.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/navigation/Routes.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/MainAppContent.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/DetailsDestinations.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/MetaDetailsScreen.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/MetaDetailsRepository.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/ConnectedVoiceSearchFallbackTest.kt`
- Test: details/navigation tests under `composeApp/src/commonTest/kotlin/com/nuvio/app/features/details/`

**Interfaces:** Add optional `sourceIdentity` and `preferredMetaProviderKey` to voice candidates/targets; add optional `preferredMetaProviderKey: String? = null` to `DetailRoute` and `MetaDetailsScreen`; add `MetaDetailsRepository.load(type, id, preferredMetaProviderKey = null)`.

- [ ] Test identical IDs from distinct add-ons remain separate.
- [ ] Test preferred provider key filters metadata lookup to its exact enabled manifest.
- [ ] Test missing/disabled preferred provider fails safely rather than resolving a different provider's colliding ID.
- [ ] Test server-native items retain `ServerItemRef` identity.
- [ ] Implement stable non-secret source identity and propagate it from connected search.
- [ ] Propagate the optional provider key through navigation and details loading.
- [ ] Run voice, details, server and navigation tests.

### Task 4: Metadata aliases, fair index and bounded connected fallback

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeCatalogParser.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeModels.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeSnapshot.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/LocalVoiceTitleIndex.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/ConnectedVoiceSearchFallback.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/home/HomeCatalogParserTest.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/LocalVoiceTitleIndexFairnessTest.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/ConnectedVoiceSearchFallbackTest.kt`

- [ ] Test supported aliases/original titles, duplicate normalization, malformed metadata and old snapshots without aliases.
- [ ] Test fair candidate caps and same-provider merges without cross-provider collisions.
- [ ] Test interleaved transcript requests and redistribution of unused source-family budget.
- [ ] Keep aliases from canonical metadata only; never invent aliases from fragments.
- [ ] Confirm progressive results are session-safe and cancellation stops outstanding requests.
- [ ] Run catalog, index and connected fallback tests.

### Task 5: iOS finalisation and cancellation hardening

**Files:** `iosApp/iosApp/ContentView.swift`; existing iOS simulator speech/lifecycle tests.

- [ ] Cover normal input finish, empty final result, timeout, cancellation during finalisation, interruption and late stream events.
- [ ] Verify the input builder is finished before analyzer finalisation.
- [ ] Ensure finalisation/result consumption are bounded and correctly ordered.
- [ ] Ensure all exits cancel tasks, release analyzer/audio resources and restore audio-session state.
- [ ] Run iOS simulator tests and the iOS build workflow.

### Task 6: Waveform geometry, frame work and accessibility

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveformGeometry.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveform.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/FloatingNavigationBar.kt`
- Modify: `iosApp/iosApp/NuvioSegmentedTabBar.swift`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveformTest.kt`

- [ ] Test min/max compact and expanded heights, narrow widths and non-finite geometry.
- [ ] Test reduced-motion static presentation.
- [ ] Derive amplitude and clipping from actual measured available height and width.
- [ ] Reuse drawing buffers and avoid per-frame allocations/state writes.
- [ ] Verify compact mode reduces detail/frame target without changing audio-level mapping.
- [ ] Run waveform tests; measure GPU/frame time only on an actual device.

### Task 7: Full validation and integration

- [ ] Run focused common tests and Android host tests.
- [ ] Run iOS simulator regression tests.
- [ ] Run Android and iOS builds once the coordinated branch is ready.
- [ ] Inspect workflow logs and resolve failures before integration.
- [ ] Test Samsung Android, Irish English, interruptions, profile switching, compact/expanded navigation and reduced motion on physical devices.
- [ ] Capture repeatable cold-start/first-useful-hypothesis timings and waveform frame-time/GPU evidence.
- [ ] Request a full code review and address critical/high findings.
- [ ] Squash source changes into one integration commit on `main-build-testing`; clearly report any device-only criteria that remain unverified.


## Implementation delta and verification status

The coordinated implementation now also includes:

- Recognition starts synchronously from the already-cached contextual phrase snapshot; cold profile index reads and phrase generation run in the background.
- An in-flight profile index warm-up is reused across normal voice-search sessions and cancelled only by explicit cancellation or profile changes.
- Android records privacy-safe elapsed-time milestones for permission, recognition support, model preparation, recogniser readiness, first useful hypothesis and final result. These are instrumentation points, not measured device benchmarks.
- A physical-device Macrobenchmark journey now captures voice-waveform `FrameTimingMetric` distributions (CPU frame duration and frame overrun where supported); it skips when the on-device recogniser is unavailable.
- Transcript confidence is retained with its original hypothesis and contributes a bounded 2% tie-breaker to local and connected title ranking.
- Distinctive sequel/franchise words cannot be silently dropped by prefix matching; ordered function-word omissions and verified metadata aliases remain supported.
- Canonical titles and up to eight bounded alternate titles are normalised once when local/connected candidates are built, not repeatedly during each match.
- Provider identity is carried from add-on/server results through local snapshots, candidate deduplication, navigation and provider-pinned details loading. A pinned lookup never silently falls back to another provider.
- iOS waits for the analyzer finalisation task before publishing the final transcription, while the existing bounded timeout owns stalled finalisation.
- Compact waveform rendering uses fewer depth passes; reduced-motion behaviour has an explicit geometry test.
- Regression coverage now includes Irish English locale preference, provider-ID collisions, server-native IDs, malformed aliases, confidence weighting, a fixed title evaluation corpus and warm-up reuse.

**Verification is still pending.** The latest observed Android and iOS CI runs were on the unmodified target-branch head and failed on common Kotlin compilation errors. The isolated implementation branch fixes those reported blockers, but its tests and builds have not yet run. No real-device latency, microphone interruption, iOS 26 finalisation, or GPU/frame-time measurements are claimed complete.
