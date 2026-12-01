# Voice Search End-to-End: Consolidated Implementation and Validation

> **For agentic workers:** This is the current source-of-truth handoff. Preserve the one-commit delivery rule and update this document whenever later validation is completed.

**Goal:** Make voice search start immediately, identify local and connected media accurately, preserve provider identity, and behave safely across Android and iOS.

**Architecture:** Recognition remains native and on-device. Common code owns session fencing, title indexing and candidate ranking. Platform adapters own speech/audio lifecycle. Local catalogue work is profile-scoped and runs independently of microphone startup; the chooser uses progressive results and bounded image requests.

**Tech Stack:** Kotlin 2.4.21; Compose Multiplatform 1.13.0-rc01; kotlinx-coroutines 1.10.2; Coil 3.6.3; Android SpeechRecognizer; iOS 26 SpeechAnalyzer/DictationTranscriber with legacy on-device Speech for older supported systems.

**Spec:** docs/superpowers/specs/2026-11-30-voice-search-end-to-end-design.md

## Global Constraints

- Never upload audio or send transcripts to connected metadata providers.
- Keep Android framework APIs in androidMain; keep shared code common-compatible.
- Do not delay recognizer start for a cold local-index read or contextual phrase generation.
- Keep profiles, providers and server-native IDs isolated.
- Do not use transcript confidence to override materially stronger title evidence.
- Keep matching deterministic; only metadata-backed alternate titles are valid aliases.
- Deliver coordinated source and documentation changes as one commit on main-build-testing; no intermediate commits.
- Do not trigger builds, tests, benchmarks or CI without explicit authorization.

## Review Focus

- Cold profile index construction with a large persisted Library.
- Cancellation/profile switch/interruption while an index or speech request is in flight.
- Android on-device recognizer restart/error callback ordering.
- iOS finalization completing after the user cancels or the audio session is interrupted.
- Duplicate media IDs across providers and server connections.
- Compact/expanded waveform rendering at variable display refresh rates.
- Poster load failure/disposal and assistive-technology navigation.

---

## Source changes in this coordinated pass

### Local index and matching

- Kept the source-order candidate cache for fair contextual hints and added a second cache for the deterministic sorted matching view, keyed by the same full profile/source revision tuple.
- Added a bounded profile-scoped Library payload fingerprint cache. Cold reads compute a deterministic 64-bit FNV-1a fingerprint of the raw persisted text; warm candidate-cache hits reuse that revision without re-reading the persisted value or parsing it. LibraryRepository refreshes the cached revision after successful saves and clears it on account-storage wipe. Candidate payloads are decoded only when the revisioned index cache needs rebuilding.
- Added tests for profile-scoped fingerprint reuse, successful-write invalidation, bounded profile retention, account-wipe clearing, sorted-view reuse and invalidation.
- Expanded deterministic text-matcher coverage to 43 real film and series titles, including metadata-backed alternate titles An Cailín Ciúin / The Quiet Girl and La Casa de Papel / Money Heist.
- Fixed the missing kotlin.test.assertTrue import in the matcher test source.

### Native iOS lifecycle and waveform

- Added a session-generation state gate with explicit preparing, listening, finalizing and terminal states.
- Audio callbacks are accepted only while listening; final transcripts are publishable only after input finalization begins.
- Cancellation, interruption, failure and completion retire the generation, preventing stale callbacks from a prior capture from updating the current search.
- Added test coverage for cancellation during preparation/listening, interruption during finalization, replacement sessions and invalid phase transitions.
- Derived waveform smoothing delta from actual display-link timestamps, retaining compact/expanded 30/60 Hz targets while handling 24/30/60/120/144 Hz elapsed-time samples and long pauses.
- Added tests for refresh-rate deltas, first-frame defaults, non-monotonic timestamps and pause clamping.

### Chooser artwork

- Replaced blank loading/error surfaces with explicit artwork loading, success, failure and missing states.
- Kept the non-subcomposed Coil AsyncImage path in the lazy list; show a small progress indicator while loading and a movie/series icon when a poster is missing or fails.
- Artwork state is keyed to candidate identity and URL. Coil cancels the painter request when its composition is forgotten; the chooser does not retain a separate image-request job.
- Added deterministic tests for the four presentation states.

### Provider identity and privacy

- Existing tests already cover duplicate IDs across providers, server-native ID scoping, stable non-secret provider identity, provider-pinned filtering and collision-safe connected-result merging.
- Those already-correct routes were left intact in this pass.
- Android startup timing remains privacy-safe and logs elapsed milestones only; no transcript text/audio is logged.

## Source-level test additions (not executed in this pass)

- LibraryPayloadFingerprintCacheTest
- LocalVoiceTitleIndexCacheTest additions for sorted-view reuse and invalidation
- LocalTitleMatcherTest 43-title corpus and missing import repair
- VoiceSearchLifecycleTests and VoiceSearchWaveformFrameDeltaTests (iOS)
- VoiceSearchArtworkPresentationTest

**Execution status:** Test code is authored but has not been run. No Gradle/Xcode builds or CI workflows were started. Context7 was unavailable due its monthly quota; exact dependency versions were checked in the version catalog, and current APIs were cross-checked against Android/Apple primary documentation and Coil 3.6.3 source.

## Remaining validation — required before claiming 10/10

| Priority | Work still required | Evidence needed |
|---|---|---|
| P0 | Run common matcher/index/cache tests and Android host tests | Fresh green test output |
| P0 | Run iOS lifecycle and app test targets | Fresh green Xcode test output |
| P0 | Validate SpeechAnalyzer finalization, cancellation during finalization, interruption and immediate restart on supported iPhones | Device test logs and reproducible results |
| P0 | Evaluate real speech against the title corpus on target Android/iOS devices | Recorded top-1/false-positive results by locale/device; text matcher tests are not ASR accuracy |
| P1 | Measure cold local-index construction for large Library catalogues | Profile-switch/cold-start timings and decode/candidate build trace |
| P1 | Measure first useful hypothesis on Samsung hardware | Repeatable median/p95 timing from recognizer start to first useful partial/final text |
| P1 | Measure waveform render cost in compact and expanded modes | Frame-time distribution and GPU trace on actual devices |
| P1 | Verify source identity against the actual enabled connected-provider set | Provider-identity matrix with colliding IDs |
| P2 | Exercise poster loading, network failure and lazy-row disposal | UI tests with deterministic image responses |
| P2 | Complete TalkBack and VoiceOver traversal/actions | Accessibility test results on Android and iOS |
| P2 | Test compact/expanded navigation and waveform clipping across real refresh-rate devices | Screenshot/frame-time matrix for supported display modes |

A 10/10 score is not justified until those runtime and device criteria have evidence. Code-review scores must be described as source-review estimates, not measured performance or ASR accuracy.


## CI compile failures found after the source pass (2026-12-01)

The latest Android and iOS workflow logs on commit `2ec626801749e55055127266b830e3532dbc5fbb` were inspected. Both jobs failed before their regression suites could execute because of common Kotlin compilation errors. Android additionally reported that its `PlatformVoiceSearch` actual object omitted the expected `showFeedback(message)` member. The common errors included a missing Compose `setValue` delegate import in `MainTabsDestination`, the Coil 3 `crossfade` extension import and unsupported integer argument (Coil 3.6.3 expects a Boolean), nullable artwork fallback lists passed where non-null strings are required, and an IMDb merge assignment that called the two-argument metadata helper without its arguments.

This source-only repair adds the missing imports, switches the chooser to Coil 3.6.3's supported `.crossfade(true)` API, filters nullable fallback URLs with `listOfNotNull`, preserves the already-merged IMDb value, and supplies the Android no-op implementation because Android voice feedback is rendered by the Compose navigation surface while the native notification bridge is iOS-only. The Android and iOS workflow logs both reported the same shared-source failures; these fixes address those observed diagnostics at their source.

**Validation status:** Source edits were reviewed against the current branch, the exact CI diagnostics, Compose Multiplatform state-delegation guidance, and Coil 3.6.3 request APIs. No Gradle tasks, tests, builds, benchmarks, simulators, or CI workflows were run or started, as requested. The fixes are therefore not yet compile-verified; run the Android and iOS regression stages only after explicit authorization.
