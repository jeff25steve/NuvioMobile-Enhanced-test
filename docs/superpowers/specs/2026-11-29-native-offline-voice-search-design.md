# Native Offline Voice Search

## User experience

Voice search is an optional navigation action. It is off by default and is configured in **Settings → Layout**.

The setting is titled **Voice search** with the description:

> Press and hold Search to find a movie or TV show by speaking. Speech is processed on this device.

Movies and TV shows are separate category switches. Both are enabled by default when Voice search is enabled.

A normal Search tap remains unchanged. When enabled, holding Search uses the navigation's existing long-press interaction:
- Android and the Compose navigation bar reuse Foundation's platform long-press gesture, as used by the cancelled one-hand-operation implementation. No custom hold timer is added.
- The iOS 26 native Glass tab bar reuses its existing 450 ms UIKit long-press recogniser.

On activation, the navigation's existing glass surface remains visible while its tab content and selected lens are hidden. A small audio-level waveform is rendered in the surface. The waveform uses the native recogniser's audio level and does not open a second microphone recorder.

Back cancels the listening session and restores the normal navigation bar. Audio interruptions and app backgrounding also stop capture. Reduce Motion suppresses the spring bounce and keeps a steady waveform indicator.

## Matching and data boundary

This feature is not an AI title-search feature. It uses the operating system's native speech-to-text engine to produce a local transcript, then a deterministic local string matcher to compare that transcript with titles already stored on the device.

The candidate index reads only:
- the active profile's persisted home-catalogue snapshot;
- the active profile's locally persisted Library items;
- the local Downloads payload and its stored offline show metadata.

It deliberately does not call SearchRepository, add-on repositories, catalogue refresh, profile sync, TMDB, Trakt, or any other remote search/metadata service. Exact and close string matches are ranked locally. Tied or near-tied results are treated as ambiguous instead of choosing one arbitrarily. Weak matches return no match.

A successful match is handed to the detail route in process memory. The route carries only the local media identifier and a local-only flag. The local-only detail surface displays metadata already present in the local index; it does not reuse the standard detail loader, because that loader can enrich metadata, load remote comments, resolve artwork and trailers, and update remote tracking state.

Audio, transcripts and matching queries are not persisted, logged, synchronised, or sent to Nuvio services. Language-model downloads, where the operating system requires them, are incoming OS speech assets only; they are not recordings or transcripts.

## Native speech implementations

### Android

- Android 12 (API 31) and newer use `SpeechRecognizer.createOnDeviceSpeechRecognizer()` after `isOnDeviceRecognitionAvailable()` succeeds.
- Android 13 (API 33) and newer check installed and supported on-device languages before starting recognition.
- Android 14 (API 34) and newer may request an OS-managed on-device language pack with `triggerModelDownload()` when the requested language is supported but not installed.
- Runtime microphone permission is requested only after the user activates Voice search.
- The audio-level waveform uses `RecognitionListener.onRmsChanged()`; no second recorder is created.
- The recogniser is cancelled and destroyed on Back, Activity stop and error.
- If the on-device recogniser or language is unavailable, the feature reports that limitation. It never falls back to the ordinary/network recogniser. Normal keyboard Search remains available, including on Android 11 and older.

### iOS

- iOS 26 and newer use `SpeechAnalyzer` with `SpeechTranscriber` and Apple's asset installation flow.
- Earlier supported iOS versions use `SFSpeechRecognizer` only when `supportsOnDeviceRecognition` is true, and set `requiresOnDeviceRecognition` on the request.
- Microphone permission is requested only when the feature starts. iOS 26 SpeechAnalyzer does not request legacy speech-recognition authorization; earlier SFSpeechRecognizer fallback versions request both microphone and Speech authorization at activation.
- A single `AVAudioEngine` tap supplies both the recogniser input and waveform level. Audio-session settings are restored after the session so the app's existing player is not deliberately deactivated.
- The analyser/recognition task is cancelled on Back, app backgrounding, interruption and error.
- If on-device speech is unavailable for the device or language, the app reports that limitation and leaves keyboard Search available. It never falls back to network recognition.

## Failure and accessibility behaviour

- Permission denied: explain which permission is needed and where to enable it.
- On-device recogniser unavailable: show a clear message; do not use a cloud recogniser.
- Language pack missing or unsupported: explain that the offline language is not ready; do not upload speech.
- No match: explain that no close match exists in the local catalogue and suggest ordinary Search.
- Ambiguous match: ask the user to say the full title rather than guessing.
- Back, an audio interruption, or app backgrounding: stop recognition and restore the normal bar.
- Reduce Motion: remove the spring transition and keep the waveform steady.
- Normal taps, normal tab selection and standard keyboard Search remain unchanged.

## Verification coverage

The change adds common tests for exact matching, punctuation/case normalisation, small recognition errors, category filtering, ambiguous candidates and weak/no matches; settings search and anchor tests; and an Android-host gesture test proving that holding Search requests voice search without selecting the Search tab.

Builds and CI must be run separately when explicitly authorised.
