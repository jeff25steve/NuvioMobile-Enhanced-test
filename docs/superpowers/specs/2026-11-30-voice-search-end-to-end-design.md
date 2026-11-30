# Voice Search End-to-End Design

## Intent
Make voice search fast, private and correct across Android and iOS. Recognition starts without waiting for catalogue work; matching uses trustworthy local and enabled connected metadata; selecting a result opens the exact item from the correct provider.

## Goals
- Keep speech recognition on-device; never send audio to connected sources.
- Start the voice surface and platform recogniser immediately while the profile-scoped title index warms independently.
- Reuse in-memory contextual hints when already available; refresh them asynchronously for the next session.
- Preserve transcript alternatives and confidence values with their original hypotheses.
- Match ordered title tokens, allow only deliberate grammatical omissions, and reject weak/ambiguous matches.
- Parse and persist verified alternate-title metadata.
- Search enabled sources within bounded time, concurrency and request budgets; stream useful results progressively.
- Preserve provider identity through selection and details navigation.
- Keep compact/expanded waveform geometry correct, accessible and low-cost.
- Verify cancellation, profile changes, lifecycle transitions, reduced motion and stream completion.

## Non-goals
- No audio upload, remote transcription or automatic playback.
- No redesign of the chooser/navigation bar.
- No speculative fuzzy matching that increases false positives.
- No broad changes to normal search or unrelated details navigation.

## Constraints
- Repository: `jeff25steve/NuvioMobile-Enhanced-test`; integration target: `main-build-testing`.
- Work on isolated branch `voice-search-quality-staging-20261130` until verified.
- Version catalog: Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, kotlinx-coroutines 1.10.2.
- Common code uses only common-compatible APIs; Android framework types stay in `androidMain`.
- Existing navigation and metadata behavior remains unchanged when no preferred voice provider is supplied.
- Do not trigger additional CI until the coordinated source changes are ready for final verification.

## Approaches considered
1. Wait briefly for index warm-up before starting recognition. Rejected: any cold-path wait is unnecessary.
2. Start with no hints and warm the index independently. Fast and safe, but discards immediately available warm hints.
3. Start immediately with the last in-memory hint snapshot and warm the index independently. Selected: zero cold-index wait, useful warm hints, and updated hints for the next session.

Provider identity must not rely on a display label. The design uses a stable non-secret provider key through the candidate and route, then constrains metadata lookup to that provider. Server-native items retain the existing encoded `ServerItemRef` identity.

## Architecture
- `VoiceSearchCoordinator.start()` creates the session, exposes active UI, starts platform recognition immediately with cached phrases, and warms the index independently.
- The same index Deferred is reused by final matching. A completed warm-up refreshes the in-memory contextual hint snapshot only if the profile remains current.
- Transcript hypotheses remain text/confidence pairs until matching completes. Invalid/missing confidence is neutral; confidence is only a small tie-breaker.
- Candidate identity includes media type and stable source identity. Add-on identity derives from manifest identity plus transport URL without placing raw URLs or credentials in navigation state.
- An optional preferred provider key flows through `VoiceSearchNavigationTarget`, `DetailRoute`, `MetaDetailsScreen` and `MetaDetailsRepository`. If supplied, details must use that enabled provider only; it must not silently substitute another provider for a colliding ID.
- Server-native results use `ServerItemRef`; server results mapped to add-on catalog metadata retain the selected metadata-provider key.
- Alternate titles are parsed from known metadata fields, normalized, deduplicated and persisted with backward-compatible defaults.
- Connected search interleaves hypotheses, fairly budgets add-on/server requests, caps concurrency and duration, and emits candidates progressively.
- Waveform geometry uses actual measured available bounds. Compact mode reduces detail; expanded mode restores it. Reduced motion uses a static/low-motion presentation with live accessibility status.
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
- Waveform fits compact/expanded measured height and respects reduced motion.
- Common, Android host, iOS simulator and CI tests pass. Real-device accuracy and performance are reported separately.

## Validation limits
The current execution environment has no repository checkout, adb executable or attached Android device. CI can validate host tests/build targets, but OEM recognition, Irish-English accuracy, measured microphone startup, GPU cost and physical-device frame time require real-device measurements and must not be claimed without evidence.


## Implementation delta

The implementation follows the design with additional end-to-end safeguards:

- Voice recognition starts before cold index decoding; warm-up is profile-scoped and reused across sessions.
- ASR confidence remains attached to its original hypothesis and has a bounded 2% effect on ranking.
- Provider identity is a non-secret transport fingerprint and is preserved through local index, chooser, navigation, cached details and provider-specific lookup.
- Provider-pinned lookups fail visibly rather than silently substituting another provider.
- iOS final transcript publication waits for analyzer finalisation.
- Android startup milestones are instrumented without logging transcript text or audio.

Validation remains pending on the isolated branch. The target-branch CI failures were traced to common Kotlin compilation blockers; those fixes are present in the implementation but have not yet been verified by a new build.
