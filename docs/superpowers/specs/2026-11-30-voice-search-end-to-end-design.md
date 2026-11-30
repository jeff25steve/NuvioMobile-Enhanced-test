# Voice Search End-to-End Design

## Intent

Make voice search fast, private and correct across Android and iOS. Recognition starts without waiting for catalogue work; matching uses trustworthy local and enabled connected metadata; selecting a result opens the exact item from the correct provider.

## Goals

- Keep speech recognition on-device; never send audio to connected sources.
- Start the voice surface and platform recogniser immediately while the profile-scoped title index warms independently.
- Reuse cached contextual phrases when available; rebuild them asynchronously for the next session.
- Preserve transcript alternatives and confidence values with their original hypotheses.
- Match ordered title tokens, allow deliberate grammatical omissions, and reject weak or ambiguous matches.
- Use verified metadata-backed alternate-title metadata only.
- Search enabled sources within bounded time, concurrency and request budgets; stream useful results progressively.
- Preserve provider identity through selection and details navigation.
- Keep compact/expanded waveform geometry correct, accessible and low-cost.
- Validate cancellation, profile changes, lifecycle transitions, reduced motion and stream completion.

## Non-goals

- No audio upload, remote transcription or automatic playback.
- No redesign of the chooser/navigation bar.
- No speculative fuzzy matching that increases false positives.
- No broad changes to normal search or unrelated details navigation.

## Constraints

- Repository: jeff25steve/NuvioMobile-Enhanced-test; integration target: main-build-testing.
- Deliver coordinated source and documentation changes in one consolidated commit; no intermediate feature commits.
- Version catalog: Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, kotlinx-coroutines 1.10.2, Coil 3.6.3.
- Common code uses common-compatible APIs; Android framework types stay in androidMain.
- Existing navigation and metadata behavior remains unchanged when no preferred voice provider is supplied.
- Do not trigger builds, tests, benchmarks, emulators, simulators or CI until explicitly authorised.

## Approaches considered

1. Wait briefly for index warm-up before starting recognition. Rejected: any cold-path wait is unnecessary.
2. Start with no hints and warm the index independently. Fast and safe, but discards immediately available warm hints.
3. Start immediately with the last in-memory hint snapshot and warm the index independently. Selected: zero cold-index wait, useful warm hints, and updated hints for the next session.

Provider identity must not rely on a display label. Use a stable non-secret provider key through the candidate and route, then constrain metadata lookup to that provider. Server-native items retain the existing encoded ServerItemRef identity.

## Architecture

- VoiceSearchCoordinator creates the session, exposes active UI, starts platform recognition immediately with cached phrases, and warms the index independently.
- The same index Deferred is reused by final matching. A completed warm-up refreshes the in-memory contextual phrase snapshot only if the profile remains current.
- Transcript hypotheses remain text/confidence pairs until matching completes. Invalid/missing confidence is neutral; confidence is only a small tie-breaker.
- Candidate identity includes media type and stable source identity. Add-on identity derives from manifest identity plus transport URL without placing raw URLs or credentials in navigation state.
- An optional preferred provider key flows through VoiceSearchNavigationTarget, DetailRoute, MetaDetailsScreen and MetaDetailsRepository. If supplied, details must use that enabled provider only; it must not silently substitute another provider for a colliding ID.
- Server-native results use ServerItemRef; server results mapped to add-on catalog metadata retain the selected metadata-provider key.
- Alternate titles are parsed from known metadata fields, normalized, deduplicated and persisted with backward-compatible defaults.
- Connected search interleaves hypotheses, fairly budgets add-on/server requests, caps concurrency and duration, and emits candidates progressively.
- The local title index retains fair source order for contextual hints and a separately cached sorted view for matching. Both views use the same complete profile/source revision tuple.
- A bounded profile-scoped revision cache lets a warm index hit skip both the persisted Library read and JSON parsing. The first cold index read computes a deterministic 64-bit FNV-1a fingerprint of the raw payload, and candidate items are decoded only when the revisioned candidate cache misses. Successful Library saves publish the new content revision; account-storage wipe clears the revision cache.
- Waveform geometry uses measured available bounds. Compact mode reduces detail; expanded mode restores it. Reduced motion uses event-driven updates.
- iOS native speech uses an explicit capture lifecycle gate so late callbacks from cancelled, replaced or interrupted sessions cannot publish final results.
- iOS waveform smoothing derives elapsed time from display-link timestamps instead of assuming a fixed display refresh rate.
- Chooser poster loading uses Coil AsyncImage callbacks in the lazy list, with explicit loading, success, failure and missing-artwork states. Avoid subcomposition in the results list.
- Platform adapters own framework objects, permission flows, cancellation and cleanup. Common code receives platform-neutral models only.

## Acceptance criteria

- Cold index reads do not delay first platform recognition start.
- Warm cached phrases are used without suspension.
- Confidence stays attached to its original transcript through filtering/ranking/deduplication.
- Reordered titles and titles missing distinctive words are not promoted as exact matches.
- Verified metadata aliases can resolve alternate spoken titles.
- Same media IDs from different providers remain distinct unless canonical identity is proven.
- Selecting a connected result opens details from the correct provider.
- Cancellation, profile changes, interruptions and leaving the screen cannot publish stale results or leak audio/session resources.
- Waveform fits compact/expanded measured height and respects reduced motion across common refresh rates.
- Poster loading and failure are visible and accessible.
- Common, Android host and iOS tests pass. Real-device accuracy and performance are reported separately.

## Current implementation delta

This consolidated source pass adds:

- A sorted local-index view cached by the same source-revision tuple as the fair source-order view; unchanged warm sessions no longer sort up to 4,000 candidates again.
- A bounded profile-scoped Library revision cache: cold reads compute a deterministic 64-bit FNV-1a fingerprint of the raw payload, warm candidate-cache hits skip the persistent read entirely, candidate JSON is decoded only on an index-cache miss, successful saves refresh the cached content revision, and account wipe clears it.
- A deterministic 43-title movie/series matcher corpus, including official alternate-title forms. This evaluates text matching, not acoustic speech-recognition accuracy.
- An iOS native lifecycle state gate covering preparing, listening, finalizing and terminal states; final results are accepted only after finalization begins, and terminal transitions retire the session generation.
- iOS waveform frame-delta calculation from actual display-link timestamps, with bounded pause recovery and a compact/expanded initial frame target.
- Chooser artwork loading/success/failure/missing states using Coil 3.6.3 AsyncImage callbacks.
- Existing provider identity and collision behavior retained; the current tests already cover same-ID collisions, server scoping, stable non-secret keys and provider-pinned lookup.

## Validation status and limits

No builds or tests were run in this implementation pass. New and expanded test sources are authored but remain unexecuted. No Samsung device or supported iPhone was attached, so OEM recognition accuracy, SpeechAnalyzer finalisation under real audio interruptions, first-useful-hypothesis latency, GPU cost and physical-device frame time remain unmeasured. Do not infer those results from source review or from the existence of benchmark code.

The version catalog was checked for exact dependency versions. Context7 documentation lookup was unavailable because the connected service had exhausted its monthly quota; current API decisions were cross-checked against official Android and Apple documentation and Coil 3.6.3 source instead.

## Remaining validation

- Run focused common tests, Android host tests and iOS tests after explicit build/test authorization.
- Exercise SpeechAnalyzer finalisation, cancellation during finalisation, audio interruption and immediate restart on supported iPhones.
- Measure cold Library index construction and time to first useful hypothesis on target Samsung hardware.
- Capture waveform frame-time distributions and GPU traces on real devices in compact and expanded navigation.
- Verify poster loading, HTTP failure and request disposal in the actual UI.
- Complete TalkBack and VoiceOver interaction testing.
- Verify provider identity collisions against the actual enabled connected-provider set, not only deterministic fixtures.

A 10/10 rating is not justified until these runtime and device criteria have evidence.

## Research references

- [Android SpeechRecognizer API](https://developer.android.com/reference/kotlin/android/speech/SpeechRecognizer) — main-thread ownership, listener setup, on-device availability and stop/cancel/destroy contract.
- [Apple WWDC25: Meet the Speech Analyzer](https://developer.apple.com/videos/play/wwdc2025/277/) — current SpeechAnalyzer architecture and asynchronous finalization.
- [Coil 3.6.3 AsyncImage source](https://github.com/coil-kt/coil/blob/3.6.3/coil-compose-core/src/commonMain/kotlin/coil3/compose/AsyncImage.kt) — loading/success/error callbacks used by the chooser; SubcomposeAsyncImage is avoided in the lazy list because its source warns that subcomposition is slow.
- [Wholphin voice-search implementation](https://github.com/damontecres/Wholphin/commit/d725821011dad6d99186507006200e393b6aaded) — current Android SpeechRecognizer restart/lifecycle patterns and tests.
- [Nitro Speech on-device guidance](https://github.com/NotGeorgeMessier/nitro-speech/blob/main/docs/features/on-device.md) — on-device capability, locale support and model availability distinctions.
- [Capacitor Speech Recognition issues](https://github.com/capacitor-community/speech-recognition/issues) and [Apple Developer Speech forums](https://developer.apple.com/forums/tags/speech?page=2) — practitioner-reported restart, availability and finalization edge cases. Treat these as risk signals, not platform guarantees.
