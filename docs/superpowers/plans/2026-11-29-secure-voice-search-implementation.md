# Secure Voice Search Implementation Plan

## Voice-search UI/UX completeness pass — 29 November 2026

- The complete existing floating glass pill is now the Android cancel target while Voice Search is active, matching native iOS. The pill does not move or change dimensions/material; waveform description semantics merge into one accessible cancel action.
- Ambiguous results show Movie or TV show alongside the provider/source label. Long titles and source names are safely truncated inside the chooser.
- Runtime errors use semantic status identifiers resolved through Compose string resources instead of hard-coded English strings.
- The chooser is included in Voice Search navigation ownership so Back cancels/dismisses the chooser instead of escaping to the underlying screen.
- The Android Canvas uses the shared waveform-displacement function covered by common tests. Strand and particle envelopes taper at both ends, and integer phase multipliers make the 2π animation loop continuous on Android and iOS.
- Existing Voice Search Settings controls were verified as searchable and profile-scoped on both platform stores; no duplicate settings UI or preference migration was needed.

No build, test, benchmark, device run or CI workflow was started. Source changes and updated test cases remain unverified until the separately authorised validation pass.


## Visual waveform refinement — 29 November 2026

Implemented to match the two supplied visual references without changing waveform placement:
- Keep a thin electric-blue centre filament and build four luminous, interwoven strands around it.
- Blend Nuvio's selected accent with cyan, blue-violet and restrained magenta; add sparse micro-glints from the particle reference.
- Scale the braid using the actual recogniser amplitude envelope with perceptual gain and smoothing, so pauses collapse toward the filament and quiet speech remains visible.
- Android reuses Compose paths, advances a composition-scoped phase only while the voice surface exists, applies 50 ms attack / 185 ms release time constants (exponential smoothing) envelope smoothing, and draws the effect within the same 96 × 30 dp viewport.
- iOS draws with Core Graphics and a 30 fps `preferredFrameRateRange` only while the voice surface is active and attached to a window. It smooths microphone levels with 50 ms attack / 185 ms release and stops the display link for inactive/off-window/Reduce Motion states.
- Reduce Motion freezes procedural strand movement but preserves genuine amplitude feedback. No FFT/spectral claims are made because the current platform pipeline provides only a normalised amplitude level.
- No Liquid Glass, navigation geometry, placement, navigation transitions, gestures or speech/privacy behaviour was changed.

The primary design contract is recorded in `docs/superpowers/specs/2026-11-29-voice-search-waveform-visual-design.md`. No builds, tests, benchmarks, device checks or CI runs were started, per the existing validation boundary.


## UI/UX refinement pass — 29 November 2026

A focused source review against Apple's current Motion HIG and WWDC26 Search / interface-layer guidance identified concrete polish opportunities:

- The initial seven-bar waveform used a cached immutable bar profile to avoid per-draw array allocation; the later multi-strand renderer described above supersedes that design.
- The visible Android waveform remains 96 × 30 dp, with a 104 × 48 dp interactive touch target. Its tint follows the selected Search accent.
- Android now crossfades only the navigation foreground over 170 ms. The existing Liquid Glass surface, backdrop, dimensions and stored material settings remain outside the transition. Reduce Motion skips the fade, and outgoing tab targets / accessibility actions are disabled immediately.
- Android assistive technology receives state-specific descriptions for permission, preparation, listening, processing, local search, connected search, choices and detail opening.
- iOS uses a short 220 ms interruptible ease-in-out foreground transition rather than a long spring for an alpha-only content change, while preserving the same UIKit glass surface and geometry.
- The initial iOS bar waveform cached its static profile and constrained waveform width to the active pill in collapsed mode. The current multi-strand renderer replaces those bars; compact sizing, tap-to-cancel and the VoiceOver custom cancel action remain.

The normal Search tap remains unchanged; long-press is supplementary. The glass material itself is not faded, recreated or replaced. Apple guidance reviewed: HIG Motion, WWDC26 “Design intuitive search experiences”, WWDC26 “Communicate your brand identity on iOS”, and “Adopting Liquid Glass”.

No builds, tests, benchmarks, device checks or CI runs were started for this pass. These changes remain source-reviewed and unverified until the separately authorised validation pass.

## Current handoff status — 29 November 2026

The source implementation for the approved native Voice Search flow is present on `main-build-testing`: profile-scoped settings and disclosure, cached local title index, deterministic matching, optional bounded connected-source fallback, Android on-device SpeechRecognizer, iOS 26 SpeechAnalyzer plus legacy on-device SFSpeechRecognizer, session-safe cancellation, the glass-preserving waveform/navigation transformation, candidate chooser, and canonical standard-detail navigation.

The source-level CI repair is committed as `e0316841c0e232f8679d17430afcca6ae210a6ce`. It restores a silent default level flow for non-voice navigation callers, corrects the stale coordinator surface-state property, preserves Android permission-dialog sessions while restoring Activity-stop cancellation, and makes iOS startup authorization cancellable while requesting legacy Speech authorization only before iOS 26. Two coordinator state regression cases were added.

### Failed-run findings and validation boundary

- Latest Android run `46229707305` and latest iOS run `46229748810` both failed Kotlin compilation because the newly required `voiceSearchLevel` argument was missing at existing navigation call sites. The default flow in the source-repair commit addresses those call-site failures without changing non-voice navigation behavior.
- An earlier Android run `46227911204` reported transient parser/scope errors in `FloatingNavigationBar.kt`, `JellyTabs.kt`, and `LocalVoiceTitleIndex.kt`. The later Android compiler run no longer reported those errors; the current index uses the profile model's actual `userId` field.
- An earlier iOS run `46229293005` failed before compilation while cloning the private `MPVKit` submodule. That is a checkout-access failure, separate from the Kotlin call-site regression.
- No build, test, benchmark, or workflow was started for this handoff. The repair is source-reviewed, **not build-verified**. The previous runs remain failed historical records; do not call the feature or either platform build green until a separately authorised validation pass succeeds.

The task checkboxes below remain intentionally unchecked as release/verification gates. Do not mark platform compilation, integration, privacy regression, performance, accessibility, or manual device-matrix work as passing without evidence from the separately authorised checks.


> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Complete the approved, privacy-first native Voice Search flow on Android and iOS, from the Search-tab long-press through local/connected title resolution to the app's standard detail page.

**Architecture:** Extend the existing voice-search foundation rather than replace it. Keep recognition native and on-device, resolve cached local metadata first, and invoke a dedicated bounded search adapter only when the local result is not decisive and the user has explicitly enabled connected-source search. Keep all transient query/session state in memory, route only canonical media type and ID, and transform the existing navigation surface without changing its configured glass material or geometry.

**Tech Stack:** Kotlin Multiplatform 2.4.21, Compose Multiplatform 1.13.0-rc01, kotlinx-coroutines 1.10.2, Android SpeechRecognizer (on-device), Apple Speech framework (SpeechAnalyzer/SpeechTranscriber on iOS 26 and on-device SFSpeechRecognizer fallback), existing SwiftUI/UIKit tab-bar host. No new dependency is planned.

**Spec:** `docs/superpowers/specs/2026-11-29-secure-voice-search-connected-source-fallback-design.md`

## Global Constraints

- Voice Search and connected-source fallback both default to OFF; movie and TV filters default to ON.
- Speech recognition stays on-device. Never fall back to remote/cloud transcription.
- Audio, partial hypotheses, waveform samples, and voice-origin metadata never leave the device.
- Local matching uses only already-available catalogue, Library, and Downloads metadata; do not trigger repository initialisation, sync, or network work to build the index.
- Connected fallback queries only enabled, search-capable add-ons and media servers, and only after no decisive local match.
- Connected sources receive only the final recognised title text and the minimal movie/series filter; disclose third-party query retention before the first connected search.
- Never persist or log a title/transcript in typed-search history, logs, Sentry, analytics, telemetry, routes, saved state, preferences, or databases.
- Navigation to details carries only the canonical media type and media ID and uses the normal detail destination/repository path.
- Preserve the exact active navigation-bar glass configuration and same glass surface during the voice transition. Do not create a voice-specific glass preset or alter stored glass preferences.
- Keep the existing navigation pill's bounds, position, corner treatment, backdrop, content insets, and material response stable while its foreground changes.
- Use the existing JellyMotion/navigation transition behavior; honour Reduce Motion, increased contrast, reduced transparency, and assistive-technology focus/announcements.
- Keep title matching, source fan-out, and response ranking off the UI thread; bound work, result counts, memory, and execution time; reject stale sessions.
- Reuse existing native APIs and project dependencies. Do not add an alpha speech SDK, LLM, cloud service, or mandatory model dependency.
- Do not start Gradle builds, tests, benchmarks, or GitHub Actions/CI until the user separately authorizes validation. Write tests alongside implementation; execute them only after that authorization.
- Work only on `main-build-testing`; inspect current HEAD/worktree before each implementation session, preserve unrelated changes, and never force-push.

## Review Focus

- **Similar titles across films/series, remakes, aliases, and close fuzzy scores:** never auto-open an ambiguous or weak candidate; test that the chooser contains all near matches and a unique strong match alone can open automatically. (Tasks 2, 3, 6.)
- **Missing microphone permission, unavailable on-device recognizer, unsupported locale, or unavailable language asset:** fail closed with actionable copy and no cloud fallback. (Task 4.)
- **Cancellation, a rapid second session, app backgrounding, or profile switching while a provider request is running:** late callbacks/results must be ignored and must not open a detail page. (Tasks 1, 4, 6.)
- **Connected providers and shared HTTP diagnostics:** only the final title and required type filter may enter provider requests; no query text may enter logs, crash reports, analytics, history, or persistent state. (Task 3.)
- **Custom glass settings, Reduce Motion, increased contrast, and changing the glass preference mid-listen:** the same configured surface and geometry remain; only the foreground transition changes and accessibility still communicates the current state. (Task 5.)

---

### Task 1: Session State, Cancellation, and Profile-Scoped Settings

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/VoiceSearchCoordinator.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/PlatformVoiceSearch.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/VoiceSearchSettingsRepository.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/ThemeSettingsStorage.kt`
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/features/settings/ThemeSettingsStorage.android.kt`
- Modify: `composeApp/src/iosMain/kotlin/com/nuvio/app/features/settings/ThemeSettingsStorage.ios.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/VoiceSearchCoordinatorTest.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/settings/VoiceSearchSettingsRepositoryTest.kt`

**Interfaces:**
- Produces `VoiceSearchPhase`: `Idle`, `RequestingPermission`, `PreparingOnDeviceRecognizer`, `Listening`, `ProcessingFinalResult`, `SearchingLocal`, `SearchingConnectedSources`, `ShowingChoices`, `OpeningDetail`, `Unavailable`, and `Error`.
- Produces `VoiceSearchCandidate(mediaId: String, mediaType: String, title: String, sourceLabel: String, score: Int)`.
- Produces `VoiceSearchUiState(phase: VoiceSearchPhase, statusMessage: String?, choices: List<VoiceSearchCandidate>)`.
- Exposes `VoiceSearchCoordinator.uiState: StateFlow<VoiceSearchUiState>`, a separate `audioLevel: StateFlow<Float>`, and `results: Flow<VoiceSearchCandidate>`. Exposes `selectCandidate(candidate: VoiceSearchCandidate)` to complete a chooser selection without storing it.
- Defines `VoiceSearchPlatformError` values `PermissionDenied`, `OnDeviceUnavailable`, `LanguageUnavailable`, `NoSpeech`, `RecognizerBusy`, `Interrupted`, and `Unknown`.
- Exposes session-scoped callbacks `receivePlatformLevel(sessionId: Long, level: Float)`, `receivePlatformTranscript(sessionId: Long, spokenTitle: String)`, `receivePlatformError(sessionId: Long, error: VoiceSearchPlatformError)`, and `receivePlatformEnded(sessionId: Long)`.
- Changes the platform contract to `PlatformVoiceSearch.start(sessionId: Long)`, `PlatformVoiceSearch.stop(sessionId: Long)`, and `PlatformVoiceSearch.setVoiceSurfaceVisible(sessionId: Long, visible: Boolean)`. Android's Compose surface reads the common phase; the iOS implementation bridges visibility to its SwiftUI host. A callback from any non-current session is ignored.
- Extends `VoiceSearchSettingsState` with `connectedSourcesEnabled: Boolean = false` and `connectedSourcesDisclosureAcknowledged: Boolean = false`. Keep the existing `enabled = false`, `moviesEnabled = true`, and `tvShowsEnabled = true` defaults.

- [ ] **Step 1: Write state-machine and settings tests first.** Cover: Voice Search disabled prevents platform start; both media filters disabled prevents start; session IDs reject old transcript/error/level callbacks; cancel clears choices and level; profile switch resets the active session; connected-source and disclosure settings default to false and remain profile-scoped.
- [ ] **Step 2: Implement the common session model and coordinator.** Replace the current listening boolean/status-only model with the phase state above. Start a monotonically increasing session ID, own one cancellable search job per session, clear state on cancel/profile switch, and keep the audio-level flow separate from the UI state so amplitude updates do not recompose the navigation host.
- [ ] **Step 3: Implement profile-scoped setting storage.** Add Android and iOS storage keys and expect/actual accessors for connected-source enablement and disclosure acknowledgement. Keep these local-only and out of profile sync. Add setters that cannot enable connected fallback before acknowledgement.
- [ ] **Step 4: Add query-free platform error values.** Use stable error codes rather than forwarding platform exception text or recognised content. Map them to localised UI strings at the presentation boundary.
- [ ] **Step 5: Review API callers and commit.** Update the existing Android/iOS adapter call sites to compile against the session-token contract in their later platform task; do not begin builds or tests without validation permission.

### Task 2: Cached Local Title Index and Deterministic Matching

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/LocalVoiceTitleIndex.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/LocalTitleMatcher.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeSnapshot.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryRepository.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/downloads/DownloadsRepository.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/LocalTitleMatcherTest.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/LocalVoiceTitleIndexTest.kt`

**Interfaces:**
- Keeps the existing `LocalVoiceTitleIndex.readCandidates(): List<LocalTitleCandidate>` call shape as the cached active-profile read path; it must not call `ensureLoaded()`, `refresh()`, or any network-backed repository method.
- Exposes source revisions for the Home snapshot, Library title metadata, and Downloads title metadata. Home uses its persisted `savedAtMillis`; Library reuses its local content revision; Downloads adds a monotonic title-metadata revision that does not change for byte-progress-only updates.
- Keeps `LocalTitleMatcher.match(spokenTitle, candidates, includeMovies, includeTvShows)` deterministic and independent of provider/network code.

- [ ] **Step 1: Add matcher fixtures.** Test exact case/punctuation-insensitive matches, a small recognition error, disabled media types, duplicate IDs from different local sources, sequel/remake collisions, close-score ambiguity, blank/too-short titles, and a weak score that must not auto-open.
- [ ] **Step 2: Add revision-aware index tests.** Test one build per profile/revision tuple, no rebuild when source revisions are unchanged, rebuild when any source revision changes, and complete isolation/invalidation on profile switch.
- [ ] **Step 3: Add source revision accessors.** Expose the already-existing Home snapshot timestamp and Library local content revision. Add a Downloads title-metadata revision that changes only when the indexed title/identity/artwork metadata changes, not on periodic byte progress.
- [ ] **Step 4: Implement a bounded per-profile in-memory index.** Read/decode persisted Home, Library, and Downloads metadata only when its source revision changes. Build normalised title entries once, deduplicate by canonical `mediaType:mediaId`, keep the most complete metadata record, and discard old profile indexes when the active profile changes. Do not persist the derived voice index.
- [ ] **Step 5: Refine matching without guessing.** Keep exact and word-set matches ahead of fuzzy matching; preserve the current strong-match floor of 820 and minimum 35-point margin unless added fixtures justify a measured adjustment. Pre-normalise indexed titles and avoid expensive full edit-distance work for candidates with impossible length/score bounds.
- [ ] **Step 6: Commit the local-index task.** The coordinator consumes this task's candidates on `Dispatchers.Default`; no UI-thread index build is permitted.

### Task 3: Connected-Source Fallback and Privacy-Safe Provider Requests

**Files:**
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/ConnectedVoiceSearchFallback.kt`
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/VoiceSearchPrivacy.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/search/SearchRepository.kt` only if a lower-level add-on search primitive must be exposed without invoking typed-search UI/history state.
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/catalog/CatalogData.kt` only if a request-level privacy-safe logging hook is required.
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/servers/ServerCatalog.kt` only if a request-level privacy-safe logging hook is required.
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/ConnectedVoiceSearchFallbackTest.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/VoiceSearchPrivacyTest.kt`

**Interfaces:**
- Exposes `ConnectedVoiceSearchFallback.search(query: String, includeMovies: Boolean, includeTvShows: Boolean, sessionId: Long): List<VoiceSearchCandidate>`.
- Reuses `SearchRepository.buildSearchRequests(...)` only to enumerate enabled add-on catalogues; fetches the underlying `CatalogPage.items` through `fetchCatalogPage(..., search = query)`, not `SearchRepository.search()` or its UI-oriented `toSection()`.
- Reuses `ServerCatalog.searchTargets()` and `ServerCatalog.search(ref, query)`, filtering targets to enabled movie/series search capabilities.
- Applies a concurrency limit of 4, an 8-second overall timeout, a maximum of 20 candidates per source, and a maximum of 50 merged candidates per session. Propagate cancellation and reject stale session IDs.
- Deduplicates by canonical `mediaType:mediaId`; source labels remain in-memory presentation metadata only.

- [ ] **Step 1: Write fallback tests with fake add-on/server search functions.** Cover fallback disabled, local strong match suppressing all provider requests, enabled add-on-only search, server-only search, media-type filtering, deduplication, bounded fan-out, timeout, cancellation, and stale-session result rejection.
- [ ] **Step 2: Write privacy-boundary tests.** Assert only the final title and required media-type filter are passed to a provider; no partial text, audio, amplitude, session identifier, or voice-origin marker is included in a provider payload or diagnostic event.
- [ ] **Step 3: Implement the dedicated fallback.** Enumerate only enabled/search-capable sources; use the existing lower-level add-on and server search primitives; map provider results to common candidates; apply bounded concurrency/timeouts/result caps; propagate `CancellationException` rather than converting cancellation into an empty success.
- [ ] **Step 4: Audit the actual transport and diagnostic path.** Inspect add-on `fetchAddonResponseText/httpGetText`, Ktor/OkHttp logging, server-provider diagnostics, Kermit, `InAppLogger`, and Sentry breadcrumbs. If any path records a search URL or query, redact the `search` parameter at that boundary and add a regression test proving the title cannot appear. Do not disable unrelated diagnostics or log the query in a new place.
- [ ] **Step 5: Integrate with the coordinator.** Run fallback only after a local result is not a unique strong match and only when the profile has both enabled connected search and acknowledged disclosure. Merge and rank local and remote candidates; a unique candidate may auto-open only when it meets the same strong score/margin rule. Otherwise expose choices in `VoiceSearchUiState`.
- [ ] **Step 6: Commit the fallback and privacy boundary.**

### Task 4: Harden Native On-Device Recognition and Lifecycle

**Files:**
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/features/voice/PlatformVoiceSearch.android.kt`
- Modify: `composeApp/src/iosMain/kotlin/com/nuvio/app/features/voice/PlatformVoiceSearch.ios.kt`
- Modify: `iosApp/iosApp/ContentView.swift` (existing `NuvioOfflineVoiceSearchEngine`)
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/MainActivity.kt` only if permission/lifecycle wiring needs adjustment.
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/voice/PlatformVoiceSearchAndroidTest.kt` (create if the current host-test source set can exercise the adapter through an injected factory).
- Test: `iosApp/iosAppTests/VoiceSearchSessionTests.swift` (create only for testable state/lifecycle behavior; hardware recognition remains a device test).

**Interfaces:**
- Both native adapters implement the Task 1 contract: `start(sessionId: Long)`, `stop(sessionId: Long)`, and `setVoiceSurfaceVisible(sessionId: Long, visible: Boolean)`.
- Native callbacks call the common coordinator with the same session ID; stale callbacks are discarded at both native and common boundaries.
- Android keeps `SpeechRecognizer.createOnDeviceSpeechRecognizer` and checks `isOnDeviceRecognitionAvailable` and installed on-device language support before listening.
- iOS keeps the existing SpeechAnalyzer/SpeechTranscriber implementation on iOS 26 and the existing SFSpeechRecognizer fallback only when `supportsOnDeviceRecognition` and `requiresOnDeviceRecognition = true`.

- [ ] **Step 1: Add platform lifecycle tests/fakes before changing the adapters.** Assert offline-unavailable, language-unavailable, permission-denied, error, cancellation, and old-session callbacks all fail closed and never invoke an online recognizer.
- [ ] **Step 2: Harden Android thread/lifecycle ownership.** Ensure every SpeechRecognizer create/listener/start/check/cancel/destroy call is marshalled to the main thread. Retain the Android S+ guard, create the on-device recognizer only, check installed language support, and keep the supported OS language-pack installation flow user-initiated. Always destroy recognizers; never fall back to `createSpeechRecognizer`.
- [ ] **Step 3: Harden Android callbacks.** Pass the coordinator session ID through listener/support/model-download callbacks; ignore all stale callbacks; map only stable error codes; publish the bounded RMS level separately. Do not forward partial results.
- [ ] **Step 4: Harden iOS session and audio-session ownership.** Preserve the existing AVAudioEngine, AVAudioSession restoration, interruption handling, SpeechAnalyzer path, and on-device legacy path. Pass the common session ID through the existing start/stop notification bridge and discard results after cancellation, interruption, or replacement session.
- [ ] **Step 5: Enforce final-only iOS transcript delivery.** Only emit final SpeechAnalyzer segments or final SFSpeechRecognizer results. Remove any path that promotes a partial hypothesis into a final query after a timer or recognizer error. On missing final text, return an empty-result/retry state instead.
- [ ] **Step 6: Verify offline asset behavior and privacy copy.** Model/language assets may be downloaded from the platform when the user requests the offline language setup; speech audio itself remains local. Do not silently change to remote transcription if assets are unavailable.
- [ ] **Step 7: Commit the native adapters.**

### Task 5: Smooth Navigation Transformation, Waveform, and Exact Glass Preservation

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/FloatingNavigationBar.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveform.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/MainTabsDestination.kt`
- Modify: `iosApp/iosApp/NuvioGlassTabBar.swift`
- Modify: `iosApp/iosApp/NuvioSegmentedTabBar.swift`
- Inspect/reuse: existing `JellyMotion` implementation under `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/jelly/`.
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/core/ui/FloatingNavigationBarVoiceSearchTest.kt`
- Test: extend `composeApp/src/androidHostTest/kotlin/com/nuvio/app/core/ui/FloatingNavigationBarGestureTest.kt`.

**Interfaces:**
- `FloatingNavigationBar` continues to receive the existing `glassStyle`, `liquidGlassBarEffects`, `liquidGlassSelectionEffects`, `backdrop`, tint/colour, and layout inputs unchanged while voice mode is active.
- The waveform consumes the separate audio-level state at its own drawing boundary; it must not cause recomposition of the entire tabs/navigation host for each RMS update.
- The iOS native glass view remains the existing `glassView`; voice mode changes only its child presentation and does not replace/reconfigure its material. The SwiftUI host uses a bridged voice-surface-visible state (not microphone `isListening` alone) so the pill stays transformed during local matching, connected fallback, and the result chooser.

- [ ] **Step 1: Add UI tests for the transition.** Assert normal tap still opens typed Search; long-press enters listening once; tab icons and selected lens disappear; waveform is centred; cancellation restores tabs/lens; the outer pill keeps its same bounds; and custom glass settings remain unchanged before/during/after.
- [ ] **Step 2: Coordinate the Compose transition.** Use one transition state for tab foreground, selected lens, and waveform. Reuse the existing JellyMotion bounce for the voice-state change. Keep the outer glass container, backdrop, corner radius, material, user effects, placement, and content insets unchanged. Do not capture/render a hidden selection lens while voice mode is active.
- [ ] **Step 3: Isolate audio-rate updates.** Keep amplitude out of the parent `VoiceSearchUiState`; smooth/clamp it in the waveform child and defer fast-changing reads into Canvas/draw phase. Avoid per-callback allocations and unbounded recomposition. Keep the waveform bounded and restrained during silence.
- [ ] **Step 4: Make waveform contrast/accessibility adaptive.** Use the app's active navigation foreground/theme tokens rather than fixed white; provide a state-sensitive listening description and keep decorative bars out of traversal. In Reduce Motion mode remove elastic bounce and idle animation while retaining a clear static listening indicator.
- [ ] **Step 5: Correct the native iOS geometry and phase bridge.** In `NuvioSegmentedTabBar.setVoiceSearch`, do not switch the bar to the fixed 160-point `voiceWidth` or collapsed height. Preserve the currently laid-out bounds/constraints and existing `glassView`; animate only tab/lens foreground out and waveform in within the same surface. Bridge the common presentation-active state to `NuvioGlassTabBar` so the glass remains transformed during matching/fallback/choices after microphone capture ends. Keep the existing UIKit spring interaction interruptible, align long-press timing with the approximately 450 ms design target, and honour `UIAccessibility.isReduceMotionEnabled`.
- [ ] **Step 6: Verify settings passthrough.** Confirm every user-configured glass/material value continues to reach the existing surface and that changing a glass preference during listening updates that same surface without stopping recognition or recreating the voice session.
- [ ] **Step 7: Commit the transition and add a manual device-check list.**

### Task 6: Settings Consent, Discoverable Entry, and Ambiguous-Result Chooser

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/LayoutSettingsPage.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/SettingsSearch.kt`
- Modify: `composeApp/src/commonMain/composeResources/values/strings.xml`
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/VoiceSearchMatchChooser.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/MainTabsDestination.kt`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/voice/VoiceSearchMatchChooserTest.kt`
- Test: extend the settings repository/UI tests from Task 1.

**Interfaces:**
- Adds a `Search connected sources` switch beneath the existing Voice Search setting. It is disabled while Voice Search is off, defaults off, and cannot become enabled until the user accepts a first-use disclosure explaining that enabled third-party sources receive the final title text and may retain/log it.
- The existing Movie and TV show filters remain enabled by default and retain their current profile-scoped behavior.
- `VoiceSearchMatchChooser(candidates: List<VoiceSearchCandidate>, onSelect: (VoiceSearchCandidate) -> Unit, onDismiss: () -> Unit)` presents ambiguous/weak results with title, media type, and source label only.
- Search remains available by ordinary tap; long-press is a supplementary gesture and is discoverable through the settings description/first-use hint.

- [ ] **Step 1: Add settings tests for consent.** Verify the connected-source switch defaults off, remains off when the disclosure is dismissed, turns on only after explicit acceptance, and is disabled when Voice Search is off. Verify consent is stored profile-locally and survives app restart.
- [ ] **Step 2: Add the connected-source preference UI.** Extend the existing navigation-bar settings group in `LayoutSettingsPage.kt`, not a duplicate settings page. Use the repository setter only after disclosure acceptance. Preserve existing Voice Search and Movie/TV rows.
- [ ] **Step 3: Add the privacy disclosure and discoverability copy.** Add English base resources for the connected-source description, third-party retention warning, acceptance/cancel labels, and “press and hold Search” hint. Keep copy explicit that audio is never sent and third-party providers may log the final text.
- [ ] **Step 4: Add settings-search indexing.** Add a stable `voice-search-connected-sources` anchor to the Layout anchor-index map and search entries/terms so the new switch is discoverable through Settings Search.
- [ ] **Step 5: Implement the result chooser.** Reuse the project's existing Nuvio modal/bottom-sheet row patterns. A chooser is shown for ambiguous or weak matches; selecting a row emits the candidate to the coordinator result flow. Dismissal clears transient title/candidate state and cancels any remaining work.
- [ ] **Step 6: Connect settings and chooser to MainTabsDestination.** Keep the normal Search tap unchanged, start listening only from the long-press when enabled, expose listening/searching/chooser/error states to accessibility, and provide an explicit cancel/stop action.
- [ ] **Step 7: Commit the settings/chooser task.**

### Task 7: Standard Detail Navigation and Removal of the Local-Only Route

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/MainAppContent.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/DetailsDestinations.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/navigation/Routes.kt`
- Delete after call-site migration: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/LocalVoiceSearchDetailsScreen.kt`
- Delete after call-site migration: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/voice/LocalVoiceSearchResultStore.kt`
- Test: update/add `composeApp/src/commonTest/kotlin/com/nuvio/app/features/voice/VoiceSearchNavigationTest.kt`.

**Interfaces:**
- The result callback from `MainTabsDestination` is `onVoiceSearchResult: (mediaType: String, mediaId: String) -> Unit`.
- Voice results navigate using `DetailRoute(type = mediaType, id = mediaId)`; no title/transcript/source/session/local-only metadata is included.
- `DetailRoute` no longer has a `localOnly` property. All detail destinations use the same `MetaDetailsScreen`/normal detail repository path.

- [ ] **Step 1: Add route assertions.** Verify voice selection constructs only canonical media type and ID and that the standard detail destination is selected.
- [ ] **Step 2: Migrate the voice callback.** Remove the `LocalVoiceSearchResultStore.put(...)` call and navigate directly to the standard `DetailRoute(type, id)`.
- [ ] **Step 3: Remove the special-case detail branch.** Delete the `route.localOnly` branch from `DetailsDestinations.kt`, remove `localOnly` from `DetailRoute`, and search all repository call sites/serialization fixtures for constructor or property references before deleting the local-only screen/store.
- [ ] **Step 4: Verify standard detail behavior remains intact.** Keep normal add-on/TMDB metadata resolution, artwork, trailers, cast/crew, episodes, ratings, comments, profile, Library, playback, and connected-source behavior unchanged.
- [ ] **Step 5: Commit the route migration.**

### Task 8: Integration Coverage and Release Readiness Review

**Files:**
- Modify: existing voice-search unit/host tests created in Tasks 1–7.
- Modify: `docs/superpowers/specs/2026-11-29-secure-voice-search-connected-source-fallback-design.md` only if implementation reveals a necessary approved-detail clarification.

**Interfaces:**
- No new production API. This task verifies the public behavior defined by Tasks 1–7.

- [ ] **Step 1: Add coordinator integration cases.** Test local exact unique result opens immediately and suppresses fallback; local ambiguity/weak score invokes fallback only when opted in; merged duplicates are removed; close scores show the chooser; selection opens only the standard detail route.
- [ ] **Step 2: Add privacy regression cases.** Verify blank/partial transcript never queries providers; local-only mode produces zero voice-search requests; provider calls contain only final title plus required media-type filter; no title reaches history, logs, Sentry, analytics, routes, persistence, or crash metadata.
- [ ] **Step 3: Add cancellation/profile cases.** Verify cancel, timeout, backgrounding, tab navigation, and profile switch stop the recognizer and provider jobs, clear transient data, and reject every old-session callback.
- [ ] **Step 4: Complete manual platform matrix.** Android S+ with supported/unsupported offline language packs and microphone denial; iOS 26 SpeechAnalyzer with/without assets; older iOS on-device SFSpeechRecognizer support/unsupported locale; offline airplane mode; playback/audio-session interruption; Reduce Motion; increased contrast/reduced transparency; varied backgrounds and all relevant custom navigation glass presets.
- [ ] **Step 5: Validate performance budgets.** Measure inactive CPU/audio/network cost (must be zero), long-press-to-listening latency, local match latency, connected fallback latency, candidate count/memory, waveform frame pacing, and no full catalogue decode on repeat activation.
- [ ] **Step 6: Run authorised verification only.** After the user separately authorizes tests/builds, run the focused common/host tests first, then Android and iOS compile/test workflows. Do not trigger CI or upload artifacts without separate authorization. Record exact commands, commit SHA, and results; never label an unrun validation as passing.
- [ ] **Step 7: Perform a whole-branch privacy, accessibility, glass-preservation, regression, and build-log review.** Fix only issues attributable to this feature; do not introduce unrelated refactors.

---

## Implementation Research References

Pinned project versions were read from `gradle/libs.versions.toml`; this plan does not upgrade them speculatively. API decisions were checked against current official documentation and current implementations:

- Android `SpeechRecognizer`: https://developer.android.com/reference/android/speech/SpeechRecognizer
- Android `RecognitionListener`: https://developer.android.com/reference/android/speech/RecognitionListener
- Android `RecognitionSupport`: https://developer.android.com/reference/android/speech/RecognitionSupport
- Android `ModelDownloadListener`: https://developer.android.com/reference/android/speech/ModelDownloadListener
- Android on-device recogniser implementation: https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/speech/SpeechRecognizer.java
- Jetpack Compose performance guidance: https://developer.android.com/develop/ui/compose/performance
- Jetpack Compose gesture guidance: https://developer.android.com/develop/ui/compose/touch-input/pointer-input/understand-gestures
- Compose Multiplatform benchmarks: https://github.com/JetBrains/compose-multiplatform/tree/master/benchmarks
- Apple Speech framework: https://developer.apple.com/documentation/speech
- Apple SpeechTranscriber: https://developer.apple.com/documentation/speech/speechtranscriber
- Apple HIG Search and Motion guidance: https://developer.apple.com/design/human-interface-guidelines/searching and https://developer.apple.com/design/human-interface-guidelines/motion
- The spec contains the current Apple 2026 design references and approved privacy/motion requirements.

**Implementation rule:** Reuse the current native engines and the existing nav glass code path. Do not replace working components to chase a newer API; adopt newer APIs only where they are supported by the project's pinned targets and demonstrably improve correctness, privacy, accessibility, or performance.


## Waveform visual-performance refinement — 29 November 2026

The two user-supplied reference videos are the visual source of truth for waveform behaviour, not layout. The waveform remains in the existing floating navigation bar; do not move it, expand it into a separate surface, or alter the Liquid Glass container.

Observed reference characteristics:
- A thin, luminous horizontal energy line with several intertwined, flowing sine-like strands.
- Blue/cyan/violet/pink colour blending, restrained bloom, and a brighter central energy line.
- A calm near-flat trace during silence; the strands swell and become more expressive with speech.
- The second reference adds a dense but restrained coloured particle surface around the active wave. The first reference's braided wave packets travel along the baseline; the particles form a broader veil and gather around the signal rather than behaving like an unrelated looping equalizer.
- No vertical bar/equalizer appearance and no large orb.

Implementation direction:
- Replace the seven rounded bars on Android and iOS with four closed, translucent ribbon surfaces, a central accent filament, and a compact deterministic particle surface.
- Use a perceptual level response so quiet microphone input remains visible without exaggerating silence. Ribbon surfaces taper to the centre filament at both ends, increase thickness and vertical separation with the live microphone level, and use an upper specular rim plus darker underside shading.
- The iOS native view uses its existing interruptible foreground transition while its ribbon geometry is rebuilt from the smoothed live amplitude; Android uses the same frame-clock-driven 50 ms / 185 ms exponential follower in its small Canvas leaf. Motion is driven by live microphone samples plus the procedural packet phase, not a canned audio loop.
- Keep the existing 104 × 48 dp Android touch surface, iOS pill constraints, cancel interaction, phase-specific accessibility, and all existing Liquid Glass geometry/material unchanged.
- Reduce Motion freezes procedural packet/strand phase and skips the foreground transition on both platforms while retaining direct, truthful microphone-amplitude feedback.
- Shared pure ribbon geometry has common tests authored for quiet-signal visibility, audio response, surface thickness, edge tapering, strand separation, input clamping and seamless phase wrap. They are intentionally not executed because the user has deferred all test/build/CI validation until the feature is finished.

Source references: user-provided 2438073f33cf84c6e5bcf114a1b678a6.mp4 and d2194ac9c4366e179da92547b87d7b9a.mp4. Compose Multiplatform 1.13.0-rc01 Canvas/animation documentation and Apple Core Animation CAShapeLayer.path / UIKit drawing guidance were consulted. The Core Animation path property supports explicit path animation; implicit animation is not provided.


## Final reference-parity and hot-path refinement — 29 November 2026

A full-duration frame review exposed two omitted reference behaviours in the first dimensional pass: the first clip moves multiple local braided packets along the horizontal beam instead of keeping all energy around one fixed centre, and the second uses a fuller particle veil than the earlier 41-point approximation. The renderer now addresses both.

The original clips were inspected across their full duration. Reference 1 uses a luminous blue filament with several thin translucent ribbon packets that move along the beam, cross, fold and gather back to a line. Reference 2 uses a broader multicolour particle veil that expands with voice and contracts when speech stops. The waveform remains in the current floating navigation surface; its placement, bar geometry, material and existing bounce/cancel interactions are unchanged.

Implementation:
- Shared VoiceSearchRibbonPoint geometry supplies normalized centreline, surface half-width and periodic depth for four ribbons. Three Gaussian packet envelopes move on phase-offset sinusoidal paths (120 degrees apart), with a sine edge taper so all strips merge back into the horizontal filament. The wider particle envelope remains visible between the brighter packets.
- Android reuses Compose Path instances with buffer-preserving rewind, preallocated sample buffers and an in-place depth sort. Filled surfaces use cached vertical gradient brushes and cached Stroke styles, local-normal edge offsets, upper specular contours, lower shaded contours and dynamic depth ordering. A deterministic 137-point particle veil uses seven vertical rows and follows the ribbon samples.
- iOS mirrors the same packet, ribbon and particle formulas in native Core Graphics, reuses UIBezierPath objects, caches the four CGGradient instances and particle tables, and sorts a preallocated depth-order array in place. The existing 30 fps active-window-only display link, audio smoothing and Reduce Motion handling remain.
- No new graphics engine, dependency, microphone data history, FFT, or whole-view RuntimeShader pass was introduced. This is a carefully controlled 2.5D surface approximation inside the nav pill, not a true 3D scene.
- VoiceSearchWaveformTest.kt now covers surface thickness growth, end taper, separation between ribbons, input clamping, periodic geometry, three distinct packet locations, packet travel, broad particle coverage and parity between point geometry and preallocated sample buffers. Tests remain unexecuted by request.
- Commits are marked [skip ci]. Do not start builds, tests, benchmarks or CI until the user explicitly authorises validation.


Platform parity note: Android Compose Canvas coordinates use physical pixels while UIKit drawing uses points. The native renderer therefore scales line widths, bloom radii and particle sizes by UITraitCollection.displayScale so the apparent ribbon weight remains aligned with Android across Retina densities. Ribbon amplitude and half-width are deliberately restrained to keep the wave as a narrow nav accent, with the larger visual change coming from filled surface shading rather than simply making the wave taller.


## Rendering references consulted

- Jetpack Compose gradient brush documentation: https://developer.android.com/develop/ui/compose/graphics/draw/brush
- Android AGSL documentation (considered; the small local path surface did not need a whole-layer per-pixel shader): https://developer.android.com/develop/ui/views/graphics/agsl/using-agsl
- Apple WWDC26 — Compose advanced graphics effects with SwiftUI: https://developer.apple.com/videos/play/wwdc2026/322/
- UIKit trait display scale, used to normalise native point-based strokes to Android Canvas pixel weight: https://developer.apple.com/documentation/uikit/uitraitcollection/displayscale
- UIBezierPath Core Graphics path lifecycle: https://developer.apple.com/documentation/uikit/uibezierpath/cgpath


Platform hot-path note: Android uses Compose `Path.rewind()` rather than `reset()` to retain internal path buffers, which is supported by the common Compose Path API; four `Stroke` styles are cached in composition, and the four-item ribbon draw order is insertion-sorted in a remembered IntArray. Android sample generation fills the existing FloatArrays directly, avoiding a `VoiceSearchRibbonPoint` allocation for every sample. iOS precomputes 137 particle positions/strand/sample/row mappings and updates its four-element depth order in place. Its particle colour alpha is applied through the Core Graphics context rather than constructing per-particle UIColor variants. These are source-level allocation reductions, not benchmark claims.
