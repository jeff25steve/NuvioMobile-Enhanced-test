# Secure Voice Search with Local-First Connected-Source Fallback

**Status:** Approved architecture; design revised against current Apple 2026 guidance for review  
**Date:** 2026-11-29  
**Target branch:** main-build-testing

## 1. Intent

Add an optional native voice-search mode to the existing Search navigation item. A press-and-hold transforms the floating Liquid Glass navigation surface into a listening surface with a Siri-like, microphone-responsive waveform. The user speaks a movie or TV title and opens the same standard detail page as an ordinary search result.

The feature must be understandable to an average user, private by default, local-first, native on Android and iOS, and have no noticeable idle cost.

## 2. Goals

- Voice Search is off by default.
- Speech recognition is on-device only. Audio is never sent to Nuvio, an add-on, a media server, analytics, or a speech cloud service.
- Search the active profile's local catalogue, Library and Downloads metadata first.
- Only after no strong local match, optionally search the user's enabled, search-capable add-ons and connected media servers.
- Connected sources receive only the final recognised title text and the minimal media-type filter. They never receive audio, partial hypotheses, microphone levels, or a voice-origin marker.
- Rank and disambiguate locally. Never silently open a weak or ambiguous match.
- Open the existing normal detail route, with full normal metadata, artwork, trailers, comments and other existing details.
- Respect Reduce Motion, accessibility and the existing JellyMotion bounce.
- Add no mandatory dependency, bundled model, background microphone work or idle indexer.

## 3. Non-goals and anti-goals

- No cloud speech recognition, LLM, generative title resolution or external AI matching.
- No upload or persistence of audio, raw transcript, partial transcript or waveform samples.
- No transcript in typed-search history, route arguments, saved state, logs, Sentry, analytics or crash attachments.
- No automatic enabling of connected-source search when Voice Search is enabled.
- No separate reduced-functionality voice-only details screen.
- No change to ordinary typed-search behaviour or history.
- No continuous listening after cancel, navigation away or result selection.

## 4. Approaches considered

### A. Strictly local search only

Recognise on-device and search local catalogue, Library, Downloads and cached metadata.

**Advantages:** strongest privacy boundary; no title query leaves the device.  
**Trade-off:** titles absent from the local index cannot be found even if the user has configured useful sources.

### B. Local-first connected-source fallback — selected

Recognise on-device, search locally first, and only when no strong local match exists optionally send the final title text to enabled search-capable sources. Rank and disambiguate returned results locally.

**Advantages:** retains local-first privacy and speed while using the user's configured sources when needed.  
**Trade-off:** opted-in sources can learn the final title text and may retain it under their own policies.

### C. Always search local and connected sources together

Search every enabled source for every recognised query.

**Advantages:** potentially broadest result set.  
**Trade-off:** shares queries unnecessarily, increases latency/network work, and is harder to explain.

**Decision:** Option B. It is approved. Option A is the default until the user separately opts into connected-source fallback. Option C is rejected.

## 5. User-facing settings and defaults

Place a dedicated **Voice Search** group under **Settings → Layout**.

### Voice Search

- **Title:** Voice Search
- **Description:** Press and hold Search to find a movie or TV show with your voice. Speech is recognised on this device.
- **Default:** Off.
- **Behaviour:** when off, the Search long-press keeps its current behaviour and no microphone permission is requested.

### Search connected sources

- **Title:** Search connected sources
- **Description:** If there is no strong match on this device, also search your enabled add-ons and connected media servers. The recognised title is sent as text; your microphone recording stays on this device.
- **Default:** Off.
- **Availability:** shown/enabled only while Voice Search is enabled.
- **Behaviour:** when off, matching remains local. When on, connected fallback is used only after the local matcher fails to find a strong result.

Movie and TV-show filters remain independently configurable and default to enabled, matching the current voice-search settings.

When the user first enables Search connected sources, show a concise confirmation:

> **Search enabled sources?**  
> If a title is not found on this device, Nuvio will send the recognised title as text to your enabled add-ons and connected media servers. Your microphone audio and partial speech are never sent. These sources may process or retain the text under their own privacy policies.

Actions: **Not now** and **Allow**. Do not imply that third parties cannot retain the query. The user can revoke the setting at any time.

## 6. Runtime flow

1. User long-presses Search while Voice Search is enabled.
2. Run the existing navigation bounce and transform into the listening surface. Request microphone/speech permission only when needed.
3. Start the platform's on-device recogniser for the selected locale. Never silently substitute a network recogniser.
4. Stream only a bounded transient audio-level envelope to the waveform. Do not persist audio buffers or partial transcript text.
5. On final recognition, normalise the title locally and discard partial hypotheses.
6. Query the active profile's local voice-title index: catalogue, Library and Downloads metadata.
7. If a strong local match exists, skip connected-source search. If no strong match exists and the user opted in, send the final title string to enabled search-capable add-ons and connected media servers.
8. Merge/deduplicate results and rank locally using deterministic signals such as normalised title, available aliases, year, media type and provider identifiers.
9. If one clearly strong result exists, open it. If candidates are close or confidence is low, show a compact chooser with title, year and movie/series type. Never guess.
10. Open the normal detail route with only the canonical media type and media ID. Clear transient voice state before navigation.
11. Stop and release the recogniser on success, cancellation, permission failure, timeout, lifecycle stop or navigation away.

## 7. Privacy and security boundaries

### Permitted outbound data

- **Speech recognition:** none. Audio and transcript stay on-device.
- **Local-only mode:** no voice-search network request.
- **Connected fallback:** only final normalised title text plus the minimal movie/series filter required for the source query.
- **Standard detail page:** after selection, normal detail repositories may request metadata using the selected canonical media type and ID. A provider can infer the selected title from that ID, but receives no audio, transcript or voice-origin marker.

### Prohibited data sinks

Never write the recognised title or partial transcript into:
- typed-search history or suggestions;
- Kermit/InAppLogger or debug logs;
- Sentry events, breadcrumbs, feedback or crash attachments;
- analytics, telemetry, usage metrics or performance traces;
- route parameters, deep links, saved state, preferences or persistent databases.

Use query-free diagnostic events only, such as voice_search_started, local_match_found, connected_fallback_used, ambiguous_results and voice_search_cancelled. Do not include title, transcript, query URL or provider response payload.

Use existing secure transport and source configuration. Do not create a new Nuvio backend endpoint. Query only enabled sources with search capability. Cancel in-flight work where supported; ignore late results from an old session using a monotonically increasing session token.

### Honest privacy boundary

Nuvio can ensure its voice pipeline does not upload or persist microphone audio or transcript. It cannot guarantee that a third-party add-on or media server will not log the final text it receives in connected-source mode. Settings copy and first-use confirmation must state this plainly.

## 8. Native recognition

### Android

- Use the dedicated on-device SpeechRecognizer API (createOnDeviceSpeechRecognizer) where supported.
- Check on-device recogniser availability and installed language support before starting.
- Do not fall back to the ordinary potentially network-backed SpeechRecognizer path.
- If the engine or selected language pack is unavailable, show an actionable unavailable/offline-language state. Never route audio to remote recognition.
- Use the platform's supported language-pack installation flow only when requested. Installing a language asset is an inbound download, not speech upload.
- Respect recogniser lifecycle, callback and threading requirements.

### iOS

- Prefer native iOS 26 SpeechAnalyzer/SpeechTranscriber on-device recognition where supported.
- On older supported versions, use SFSpeechRecognizer only when the locale supports on-device recognition and explicitly require it.
- If local recognition is unavailable for the device/locale, fail closed. Do not use cloud recognition.
- Request microphone authorisation on activation. On pre-iOS 26 devices, also request Speech authorisation for the legacy SFSpeechRecognizer fallback; iOS 26 SpeechAnalyzer does not request legacy Speech authorization because recognition uses on-device assets.

Both platforms expose a common session state model: Idle, RequestingPermission, PreparingOnDeviceRecognizer, Listening, ProcessingFinalResult, SearchingLocal, SearchingConnectedSources, ShowingChoices, OpeningDetail, Unavailable and Error. State transitions are session-scoped so stale callbacks cannot revive a cancelled session.

## 9. Matching and connected-source orchestration

Use a dedicated voice-search orchestration layer rather than invoking the ordinary typed-search repository directly. The typed-search repository owns UI state/history behaviour; voice must not inherit those side effects.

Responsibilities:

- **PlatformVoiceSearch:** native recogniser adapter; final result and audio-level callback only.
- **VoiceSearchCoordinator:** lifecycle/session owner; starts/stops recognition and enforces settings.
- **LocalVoiceTitleIndex:** per-active-profile searchable index derived from catalogue, Library and Downloads metadata.
- **LocalTitleMatcher:** normalisation, exact/alias matching, fuzzy ranking, confidence thresholds, category filtering and ambiguity detection.
- **ConnectedVoiceSearchFallback:** calls existing add-on/server search primitives only after a local miss; no new backend.
- **VoiceSearchResultResolver:** deduplicates and ranks candidates; returns canonical media type/ID.
- **VoiceSearchResultStore:** transient in-memory session results; clear on cancel, completion, profile switch or navigation away.

Index updates are incremental and driven by existing catalogue/Library/Downloads changes. Do not scan the entire catalogue on each activation. Separate index state by active profile, bound memory, and rebuild only when source data changes. Run matching/ranking off the UI thread. Do not introduce a mandatory database or model dependency.

Bound connected-source concurrency, timeout and result count; deduplicate identical in-flight requests. Do not query disabled or non-search-capable sources.

## 10. Standard detail-page integration

Voice results must use the same normal detail destination and repository path as an ordinary search result.

- Pass only canonical media type and canonical media ID.
- Do not pass transcript, original query, voice session ID, source list or a localOnly flag.
- Do not route to LocalVoiceSearchDetailsScreen; retire that separate path once all call sites migrate.
- Allow normal detail repositories to load metadata, artwork, trailers, comments, cast/crew, ratings and actions according to existing source configuration.
- Preserve playback, Library, watch-state, profile and add-on behaviour.

This gives the user the expected full detail experience. It also means the selected media ID is disclosed to providers the standard detail page already contacts; do not promise that the selected title is invisible to all services.

## 11. Motion and interaction design

The animation must feel like one continuous transformation of the existing floating Liquid Glass navigation surface, not a modal appearing over it.

### Entry and transformation

- Use the existing iOS long-press threshold (approximately 450 ms) and align Android to the same perceived threshold.
- Trigger the existing JellyMotion.bounce() path used by navigation preview/settings. Do not introduce a competing spring system.
- Keep the floating glass pill and its material/backdrop continuously present. Never fade out, replace or rebuild the glass surface.
- During the bounce, smoothly remove tab icons, labels and the selected lens from the foreground. The lens must not remain visible or refract ghosted icons beneath the waveform.
- Centre the waveform optically in the same pill, preserving bounds, corner radius, edge highlights and material response.
- Drive glass surface, tab content, lens and waveform from one coordinated transition state.
- Reserve pill dimensions and animate content within them. Do not change navigation placement or content insets while listening.

### Waveform

- Render a bounded, smoothed amplitude envelope, not raw microphone samples as UI state.
- Update visual amplitude at display cadence with smoothing/clamping. Avoid recomposition of the whole navigation host for each audio callback.
- During silence, use only subtle low-amplitude idle motion; never imply capture when recognition is inactive.
- Use a small number of high-quality symmetric bars or a continuous wavelength, retaining the Siri-like responsiveness requested without copying branded assets.
- On final recognition, transition to a brief processing state, then results/detail, without flashing or resetting the glass surface.

### Exit and cancellation

- Back, explicit cancel, permission denial, recogniser error, lifecycle stop and navigation away end the session safely.
- Reverse the same transition to the ordinary navigation state. Never leave the bar expanded after cancellation.
- On result selection, animate listening content out before navigating to standard details; avoid competing bar-collapse and detail-push animations.

### Current Apple design direction (2026 guidance)

This custom interaction must fit Apple's current design system without pretending that Apple specifies a Siri waveform inside a navigation bar.

- Treat the interface as two distinct layers: a functional navigation/action layer above the content layer. Keep the voice surface within the existing navigation layer; do not add glass treatments to unrelated content surfaces. Apple's WWDC26 design session stresses that custom components deserve refinement where they have the greatest impact, while standard components and their native transitions should be preferred where they fit.
- Preserve the existing Search entry point and its role in the app's single, clearly identifiable search location. Apple's June 8, 2026 search guidance recognises search as a tab, including standard and button appearances, and says placement should reflect the app's content and navigation. The voice gesture supplements normal Search; it must not replace tap-to-search or make search discoverability depend on a hidden gesture.
- Make long-press discoverable through concise supporting text or a first-use hint, and retain an ordinary tap path. Apple’s current Gestures guidance says custom gestures should be discoverable, straightforward, distinct and supplementary rather than the only way to perform an important action.
- Preserve the user's exact configured navigation-bar glass appearance throughout Voice Search. The listening state must inherit the same selected glass/material style and all existing user-controlled values (including tint, transparency/opacity, blur, corner radius, border/edge highlights, and any project-specific glass intensity or appearance options); do not substitute a voice-specific preset, reset values, or hard-code a new treatment. The same underlying navigation glass surface remains in place while only its foreground contents transition. If a glass preference changes while Voice Search is active, reflect that change without restarting the session or losing the recognised audio state. Do not stack another glass surface or add decorative glass inside the content layer. Continue respecting system Liquid Glass appearance/tint preferences and accessibility adaptations.
- Reuse the established JellyMotion navigation bounce, but refine it to be short, precise and causally tied to the long-press. The bounce should communicate the control changing state, not act as decoration. Keep it interruptible; cancellation must not wait for the animation to finish. Avoid a perpetual bounce or attention-seeking pulse.
- The waveform remains a custom Nuvio voice indicator, not an imitation of Apple's branded Siri artwork. Use the audio envelope to produce restrained, legible movement that is clearly tied to live input. Avoid sustained idle oscillation. Listening, processing, failure and completion must also be communicated with text/semantics, not animation alone.
- Keep the bar's geometry and placement stable during the transformation. The tab content and selected lens may transition out within the pill, but the pill itself must not disappear, flash, resize the content viewport or create a second floating control. The transition should preserve spatial continuity between Search and listening.
- Respect Reduce Motion and platform animation/accessibility preferences. Reduced-motion mode removes elastic bounce and decorative waveform movement, using a short state change or restrained crossfade while keeping the listening state clear. Also validate increased contrast, reduced transparency and alternate Liquid Glass appearances.
- Keep VoiceOver/TalkBack focus stable. Announce “Listening”, “Searching” and “Choose a match”; expose an explicit cancel/stop action to assistive technologies. Decorative waveform elements remain excluded from traversal.
- Test the interaction on real devices against varied backgrounds and system appearance/accessibility settings. Verify legibility, no overlapping controls, no dropped frames and that animation remains responsive to touch.

Apple references (current sources reviewed 2026-11-29):
- [Apple Design — What's new](https://developer.apple.com/design/whats-new/) — records 2026 updates to Search, design principles, Liquid Glass, motion and related guidance.
- [HIG — Searching](https://developer.apple.com/design/human-interface-guidelines/searching) — updated June 8, 2026.
- [HIG — Search fields](https://developer.apple.com/design/human-interface-guidelines/search-fields) — updated June 8, 2026.
- [HIG — Gestures](https://developer.apple.com/design/human-interface-guidelines/gestures).
- [HIG — Tab bars](https://developer.apple.com/design/human-interface-guidelines/tab-bars) — updated June 8, 2026.
- [HIG — Motion](https://developer.apple.com/design/human-interface-guidelines/motion).
- [HIG — Design principles](https://developer.apple.com/design/human-interface-guidelines/design-principles) — reintroduced June 8, 2026.
- [Adopting Liquid Glass](https://developer.apple.com/documentation/technologyoverviews/adopting-liquid-glass).
- [WWDC26 — Design intuitive search experiences](https://developer.apple.com/videos/play/wwdc2026/292/).
- [WWDC26 — Communicate your brand identity on iOS](https://developer.apple.com/videos/play/wwdc2026/251/).
- [WWDC26 — What's new in SwiftUI](https://developer.apple.com/videos/play/wwdc2026/269/).

## 12. Performance budget

- No recogniser, microphone, audio session, network request or waveform loop while Voice Search is inactive.
- No startup work or first-frame blocking to build the local index.
- Isolate audio-level processing from the main navigation composable; publish a throttled scalar level only.
- Reuse existing navigation backdrop and JellyMotion machinery. Do not create a second backdrop capture or extra full-screen blur layer.
- Avoid per-frame allocations, unbounded result lists, repeated full-catalogue scans and unnecessary image prefetching.
- Use incremental profile-scoped indexing, bounded search concurrency and cancellation.
- Measure idle cost, long-press-to-listening latency, local/fallback latency, memory and frame pacing on representative Android/iOS devices.

## 13. Failure states

- Permission denied: explain how to enable microphone/speech access and offer retry.
- On-device engine/language unavailable: explain local recognition is unavailable for this language/device; never silently use cloud recognition.
- No local result and connected fallback off: say no local match was found and offer typed search.
- Connected sources unavailable/timed out: preserve local results, explain connected search could not complete, offer retry/typed search.
- Ambiguous result: show chooser; never auto-open the first result.
- Empty/low-confidence transcript: do not issue a blank query; offer retry.
- Cancel/profile switch: stop recognition, cancel requests, clear transient title/results and discard stale callbacks.

## 14. Verification and acceptance criteria

### Privacy/security

- Voice Search defaults off; connected-source fallback defaults off.
- Local mode produces zero outbound voice-search requests.
- Connected fallback sends only final title text and necessary type filter to enabled search-capable sources.
- No audio, partial transcript, waveform samples or voice-origin marker in network payloads.
- No title/transcript in logs, Sentry, analytics, typed-search history, route args, saved state or persistent storage.
- Third-party query-retention caveat disclosed before first use.
- Profile switching cannot reuse another profile's index/results.
- Cancellation/timeout prevents stale results opening details.

### Matching and navigation

- Exact local title opens the correct normal detail page.
- A strong local match suppresses connected requests.
- Local miss invokes fallback only when opted in.
- Movie/TV filters apply to both local and connected paths.
- Duplicates merge; close scores trigger chooser; weak results never auto-open.
- Standard details load normal metadata/artwork/trailers/comments and preserve existing actions.

### Motion/accessibility

- Long-press threshold feels consistent across platforms.
- Existing JellyMotion bounce is reused.
- Glass surface remains continuous; no black/transparent flash, clipping, lens ghosting or layout jump.
- Waveform responds smoothly without whole-screen recomposition or dropped frames.
- Reduce Motion disables bounce and decorative idle motion while retaining clear state changes.
- VoiceOver/TalkBack announces state and choices without reading decorative bars.

### Regression/performance

- Ordinary typed search/history remain unchanged.
- Voice Search off has no measurable background CPU, network, audio or meaningful memory cost beyond stored settings.
- Local index updates are incremental and profile-scoped.
- Test offline/no-language-pack and permission-denied cases on supported Android/iOS versions.
- Targeted unit tests, platform compiles, UI/accessibility tests and device profiling happen only after implementation is separately approved.

## 15. Existing project touchpoints

The current branch already contains a native voice-search foundation to extend rather than replace:

- VoiceSearchCoordinator
- PlatformVoiceSearch.android.kt and the iOS platform recogniser adapter
- LocalTitleMatcher
- LocalVoiceTitleIndex
- LocalVoiceSearchResultStore
- FloatingNavigationBar.kt and MainTabsDestination.kt
- MetaDetailsRepository and the standard detail destination in DetailsDestinations.kt
- Existing SearchRepository, catalogue/server search primitives and active-profile Library/Downloads metadata

The ordinary SearchRepository owns typed-search UI/history state. Voice must reuse lower-level provider primitives through a dedicated coordinator, not invoke the typed-search screen/repository unchanged.

## 16. Builder decisions

- Validate local matcher confidence thresholds against title/alias/year fixtures; tune thresholds from tests.
- Identify the smallest reusable provider-search primitive that avoids typed-search history/UI side effects.
- Confirm canonical media ID/type mapping for each supported source and standard details route.
- Verify exact OS/API availability and lifecycle constraints against pinned SDKs before implementation.
- Add only query-free instrumentation that proves privacy/performance.
- Add no dependency unless existing native APIs/project code demonstrably cannot meet the requirement.

## 17. Research references

- [Android SpeechRecognizer API](https://developer.android.com/reference/android/speech/SpeechRecognizer) — dedicated on-device recogniser path; fail closed when unavailable.
- [Apple Speech framework](https://developer.apple.com/documentation/speech) — native speech analysis/transcription and on-device capability.
- [WWDC25 — Speech recognition updates](https://developer.apple.com/videos/play/wwdc2025/277/) — SpeechAnalyzer/SpeechTranscriber platform direction.
- [OWASP MASTG sensitive-data guidance](https://mas.owasp.org/MASTG/best-practices/MASTG-BEST-0022/) — minimise sensitive-data exposure and diagnostics.
- [Google ML Kit GenAI Speech Recognition](https://developers.google.com/ml-kit/genai/speech-recognition) — reviewed as an Android alternative; not selected because the API is alpha/device-dependent and reports show availability/runtime limitations on some recent devices. Keep the existing native on-device recogniser unless device-matrix evidence supports a future change.

---

**Approval scope:** local-first connected-source fallback, privacy defaults/disclosure, standard detail-page routing, and motion/accessibility direction. This does not approve replacing native speech with an alpha model SDK or starting builds/CI without separate explicit instruction.
