<div align="center">

# Nuvio Mobile Enhanced

**Your library. Your sources. An Android-focused development fork.**

[Android development builds](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/actions?query=branch%3Amain-build-testing) · [What's different](#what-this-fork-adds-over-enhanced) · [Build from source](#build-from-source) · [Luqman's Enhanced](https://github.com/luqmanfadlli/NuvioMobile-Enhanced)

**Android phones & tablets** · **Development branch: `main-build-testing`** · **GPL-3.0**

</div>

> **Unofficial development fork of [Luqman's Nuvio Enhanced](https://github.com/luqmanfadlli/NuvioMobile-Enhanced)**, itself based on [Nuvio Mobile](https://github.com/NuvioMedia/NuvioMobile). This project focuses on Android playback, discoverability, customisation, reliability and engineering quality. Bring your own sources; the app does not supply a content library. It is not affiliated with or supported by either upstream team.

## What this fork adds over Enhanced

This is a **difference list**, not a list of everything Nuvio can do. It compares our [`main-build-testing`](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/tree/main-build-testing) with Luqman's actual [`enhanced`](https://github.com/luqmanfadlli/NuvioMobile-Enhanced/tree/enhanced) branch.

- **Added** — functionality or a distinct option in this fork that was not present in the compared Enhanced source.
- **Improved** — an existing Enhanced feature with a specific additional capability, correctness fix or resource optimisation in this fork.
- **Engineering** — changes to the development, build and verification pipeline, not user-facing features.

The comparison is a snapshot of merged code, not a promise that every device or content provider behaves identically. Research-only, rejected and unmerged work is excluded.

### At a glance

| Area | Distinguishing work in this fork |
| --- | --- |
| **Search** | On-device Android voice search, local title matching, optional consent-based connected search. |
| **Appearance & organisation** | Expanded Liquid Glass Studio, per-catalog typography, session-stable poster shuffle, additional Library layouts. |
| **Playback** | Media3 1.11.1, precision seek previews, extra libmpv rendering controls, adaptive startup, decoder and HDR matching. |
| **Discovery & offline** | Progressive metadata and catalogue loading, more resilient downloads, bounded background work, Library calendar and offline refinements. |
| **Reliability & privacy** | Keystore-backed session and sensitive transfer metadata storage on Android, generation-aware account and cache boundaries, guarded provider requests. |

### Playback, video & audio

- **Improved — Android Media3 stack.** Media3 **1.11.1** rather than the parent's 1.8.0, with maintained patched UI/native build preparation and additional decoder, startup, seeking and stall-recovery checks. [#108](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/108)
- **Improved — Precision timeline previews.** Hardware-assisted refinement on compatible SDR streams, with native thumbnails as a fallback; bounded preview-frame caching and demand-based scheduling help avoid unnecessary decode work around scrubbing. [Seek preview work](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/376) · [Scheduling notes](docs/engineering/seek-preview-demand-scheduling-2026-12-13.md)
- **Added — Advanced libmpv rendering controls.** Select rendering quality, adjust upscaling, downscaling and chroma filters independently, and optionally enable debanding. These are playback-rendering preferences, not a promise of higher resolution or source quality.
- **Improved — Device-aware quality and HDR matching.** Additional codec/display capability checks for H.264, HEVC and AV1, 4K and HDR formats including HLG and HDR10+ fallback handling. The HLS quality list also shows HDR/SDR and frame-rate information when the stream provides it; Auto keeps adaptive master-playlist playback. [#295](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/295) · [#299](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/299) · [#525](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/525)
- **Improved — System frame-rate preferences.** Android display matching respects the system preference and eligible active video surfaces; the actual frame-rate switch depends on display support.
- **Improved — Adaptive streaming startup.** Recent, bounded, in-process bandwidth measurements per network type help inform initial quality. They expire rather than being persisted indefinitely. [#393](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/393)
- **Improved — Playback recovery.** More selective transient HTTP/transport recovery, decoder fallback guards, seek and startup watchdogs, and MPV cache-progress detection avoid inappropriate recovery or engine switches. Native memory-pressure expiry is also guarded against stale events. [#429](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/429) · [#521](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/521) · [#544](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/544)
- **Improved — Next episode and stream switching.** Earlier preloading around post-credits skip points, skipping duplicate current-episode entries, cancellation-safe source inspection, and ownership checks that prevent late source results replacing a newer selection. Automatic advance is deferred while choosing episodes, and a selected future episode's availability is refreshed at its release deadline while the player remains open. [#508](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/508) · [#680](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/680) · [#129](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/129) · [#506](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/506) · [#526](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/526) · [#541](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/541)
- **Improved — Automatic subtitle sync.** Refinements to the inherited AutoSync/AudioSync feature, including corrected WebVTT inline-timestamp retiming, dense MKV subtitle timing fallback and cancellation-safe cleanup. [#248](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/248) · [#500](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/500) · [#432](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/432)

### Voice search & discovery

- **Added — Android voice title search.** Enable Voice Search in Layout settings; tap the Search microphone or hold the navigation Search control. On Android 12+ with an available on-device speech recognizer/language model, a local title index matches movie and TV-show names. A listening waveform accompanies speech; the result chooser shows artwork/title logos, year and IMDb rating when available, with All/Movies/TV filters and an optional compact list.
- **Added — Local-first voice privacy controls.** Voice search is off by default and its profile preferences stay on the device. Connected add-on and media-server search is a separate opt-in with disclosure; only final recognised text is passed to enabled connected sources when allowed. Microphone audio, partial speech and waveform/session data are not sent by the app's connected search. Recognition availability depends on the device's offline speech support.
- **Improved — More responsive catalogue search.** A bounded scheduler checks up to six catalogue requests concurrently while preserving progressive results and source order. Request ownership and cancellation prevent older Search/Discover results replacing newer ones. Empty successful responses are distinct from provider errors, preventing an empty source from being treated as a failed one. Discover also retains loaded posters and the exact next-page cursor after a failed continuation, so Retry can resume without resetting the grid. [#688](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/688) · [#410](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/410) · [#532](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/532)
- **Added — Connected voice title lookup.** When separately enabled, bounded add-on and media-server lookups use request deadlines and preserve title identity/artwork on selection. Connected lookup is independent of the local speech-recognition stage and depends on provider availability.

### Appearance, Home & Library

- **Added — Liquid Glass Studio for app surfaces.** Separate controls and interactive previews for the player, stream filters/results, Details headers/chips/actions, Search, Library, calendar, category headers, settings and sheets. Adjust frosted/liquid/clear material where supported, curvature, blur, refraction, tint, highlights, vibrancy, shadows, chromatic aberration, depth and supported icon colours; link effects across related controls, switch individual areas off or reset them independently. Find it in **Settings → Appearance → Customize Liquid Glass**. Navigation-bar customization itself is inherited.
- **Added — Library presentation controls.** Animated selected-lens switching between Saved, Downloaded, Cloud and Servers (when configured), searchable Saved titles with configurable title lists (comfortable/compact rows) or vertical poster grids (readable/dense density), and independent glass filter/search controls. The underlying library source types, grids, sorting and calendar are inherited.
- **Improved — Cloud Library controls.** Independent glass search/filter controls, provider/type chips, result count and clear-filter affordance in the redesigned Cloud view; existing Cloud providers and search functionality are inherited.
- **Added — Skip startup logo animation.** An optional Appearance preference (off by default) skips the logo animation while retaining normal profile/loading flow, with support for the platform reduced-motion preference.
- **Improved — Responsive calendar layout.** Switch between a month grid and scrolling release agenda with Today/month navigation, open titles/episodes from events, and use a two-pane layout when the safe window is at least 600dp in both dimensions. Calendar glass is separately configurable. The calendar itself is inherited.
- **Added — Per-catalog heading style.** Set an individual Home catalogue’s font (including a supported local subtitle font), 16–32sp size, bold text and colour, with a live preview/reset and fallback on devices without the font. Find it in **Settings → Layout → Home Layout**. Existing catalogue renaming is inherited.
- **Added — Optional poster shuffle.** Optionally enable **Shuffle catalog posters** (off by default). Each catalogue can receive a different order on a fresh app process; the order stays stable during the session, while the shelves keep their chosen order.
- **Improved — Settings search.** Relevance ranking, aliases, punctuation/case normalisation and bounded typo-tolerant matching, with scrolling to and temporary highlighting of the matched setting on supported phone/tablet screens. Basic settings search is inherited.
- **Improved — Home artwork and loading.** Targeted artwork prefetch warms the same cache keys used by visible posters, and catalogue work is scheduled and published progressively using a fixed-worker scheduler with stable mapped sections; the parent also supports progressive Home loading. [#414](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/414)
- **Improved — Library release calendar.** The inherited calendar now publishes completed series results as they become available, with bounded parallel fetching and retry/status improvements instead of waiting for every series. [#416](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/416)
- **Improved — Offline Library organisation.** Ready/unfinished title counts, actual device-storage usage/location and custom-location indication above the existing download shelves, plus restoration of saved title/episode information, make download status easier to understand.

### Metadata, artwork & details

- **Added — Public-source metadata fallback when no TMDB key is configured.** With TMDB Enrichment enabled and a blank effective API key, eligible movies and shows can recover missing cast/credits, artwork, episode/season data, production and network information from sources such as TVmaze, Wikidata/Wikimedia and verified local catalogue matches. Coverage varies; this is not a replacement for every TMDB field, a workaround for an invalid configured key, or an active fallback in private viewing. [#463](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/463) · [#482](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/482)
- **Added — Public person and entity routes.** Eligible person, studio/network pages, season/gallery artwork and related-title ranking can use the fallback's structured public/local metadata when available. Identity, episode alignment, source provenance and valid artwork are checked; original enabled provider functionality remains.
- **Improved — Progressive Details data and caching.** Useful metadata can be presented while slower enrichment completes, with bounded profile-local public-response reuse governed by freshness and response validity. This reduces repeated lookups rather than promising every title is complete. [#482](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/482)

- **Improved — Metadata and rating request efficiency.** An eight-slot shared OMDb episode-rating request budget limits queue pressure; generation-bound writes prevent outdated background requests from repopulating invalidated shared metadata. Watched badges use a purpose-specific lookup that skips optional presentation enrichment without changing the full Details path. [#548](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/548) · [#499](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/499) · [#633](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/633)
- **Improved — Continue Watching and watch-history projection.** Episode metadata is indexed once for repeated rows instead of rescanning all episodes per row; saved history expansion avoids unnecessary intermediate copies while retaining ordering and fallback behaviour. [#519](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/519) · [#447](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/447)

### Downloads & offline reliability

- **Improved — Safer Android download resuming.** Strong remote file identity and byte ranges are validated before appending. A changed representation restarts safely, and old partial data is durably cleared before replacement metadata is recorded. [#397](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/397) · [#543](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/543)
- **Improved — Interrupted jobs and transfer ownership.** Stale Android system download job records and late transfer updates are guarded against duplicate or obsolete work. Unmetered-only downloads also handle network transitions more carefully, treating unknown connectivity conservatively. [#288](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/288) · [#208](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/208)
- **Improved — Season planning and queue selection.** Batch only the requested episode-availability keys, stop scanning when no slot or all keys are found, and choose the oldest eligible item without repeatedly sorting the entire queue. [#529](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/529) · [#495](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/495)
- **Improved — Smart Downloads source isolation.** Background episode source discovery has independent request state so it cannot overwrite the currently visible player episode panel. This extends the parent's existing Smart Downloads feature. [#507](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/507)

### Privacy, account integrity & networking

- **Added — Protected Android session storage.** Native Supabase session records use AES-256-GCM with non-exportable Android Keystore keys, URL-scoped backend isolation, verified migration from old plaintext session records and backup exclusions for the secure preferences. This is specific to session records, not blanket encryption of every app file. [#108](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/108)
- **Improved — Sensitive download metadata storage.** Transient source URLs, request headers and subtitle source metadata are stored in the Keystore-backed encrypted storage rather than plaintext transfer JSON; failed decryption preserves ciphertext instead of discarding it. [#294](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/294) · [#332](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/332)
- **Improved — Profile and backend isolation.** Deferred add-on sync captures the initiating account/backend and client, rejecting stale operations after changes. Deferred video-hash/subtitle data and background-image updates use the originating profile or a generation check. Cloud refresh/playback and WebDAV editing are bound to the initiating account/profile and provider credential identity; outdated debrid credential dialogs cannot save into a different owner's settings. [#653](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/653) · [#669](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/669) · [#113](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/113) · [#186](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/186) · [#322](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/322)
- **Improved — Usenet indexer request handling.** Bounded Newznab HTTPS redirects refuse downgrades and loops and strip credential parameters across authority changes; Android indexer lookups honour the configured DNS selection. [#294](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/294) · [#324](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/324)
- **Improved — Configured DNS-over-HTTPS.** Concurrent IPv4/IPv6 resolution with a short optional IPv6 preference window, TTL-aware caching and generation checks for late results. This extends the parent's existing DoH option and does not change system DNS, external web login or every playback engine. [#321](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/321)

### Engineering, performance & build quality

**Engineering** — the Android development branch also contains build, runtime and validation changes beyond the parent. Performance claims are grounded in the specific operation tested, not a blanket claim that the app is faster on every device.

<details>
<summary><strong>Android toolchain comparison</strong></summary>

| Component | Luqman's Enhanced | This fork |
| --- | --- | --- |
| Media3 | 1.8.0 | **1.11.1** |
| Gradle | 9.8.2 | **9.9.4** |
| Android Gradle Plugin | 9.4.0 | **9.5.3** |
| Kotlin | 2.4.10 | **2.5.0** |
| Kotlin coroutines | 1.10.2 | **1.11.0** |
| Kotlin serialization | 1.10.0 | **1.13.0** |
| Ktor | 3.4.1 | **3.6.2** |
| AndroidX Biometric | 1.1.0 | **1.4.0** |
| Android debug build JDK | 17 | **Checksum-pinned Temurin 27.0.1.1+4** |

Compose Multiplatform 1.13.0, Coil 3.6.3 and the configured Android minimum/target SDK are not fork-only upgrades in this comparison. The app bytecode target is Java 11; specialist build preparation, application builds and release signing have distinct qualified Java requirements. See the [version catalog](gradle/libs.versions.toml) and [runbook](docs/engineering/android-build-workflow-runbook-2026-11-26.md).

</details>

- Dedicated Android host regression gates, Full and Play Store APK validation, minified R8 benchmark builds and non-minified profile-capture builds, phone benchmark tooling, native 16 KiB alignment and APK provenance checks. Existing release minification/shrinking is preserved.
- Exact-input Gradle cache improvements, deterministic decoder AAR classpath ordering, less redundant capture compilation, narrower validated fixture-only routing and resilient checksum-pinned Java provisioning. [#562](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/562) · [#567](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/567) · [#588](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/588) · [#640](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/640)
- Startup content-readiness and splash/overlay signalling, bounded background metadata and image-cache work, and Android phone benchmark/profile instrumentation. These are implementation differences; a controlled parent-versus-fork device benchmark is still needed for a comparative startup/FPS claim.

<details>
<summary><strong>Examples of measured work reduction (specific fixtures, not overall speed)</strong></summary>

| Operation | Measured result |
| --- | --- |
| Continue Watching episode metadata projection ([#519](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/519)) | 255,150 → at most 1,000 metadata reads, on a 300-row/1,000-episode fixture. |
| Download availability planning ([#529](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/529)) | 205,050 → at most 2,100 reads, on a 100-episode/2,100-download fixture. |
| OMDb episode-rating request admission ([#548](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/548)) | Peak loopback HTTP queue 88 → 1; all 96 ratings preserved. |
| Parallel Android host regression ([#559](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/559)) | 176.12 → 124.08 seconds in the successful corrected qualification; all 5,681 cases retained, no new failures against the historical baseline. |
| Startup benchmark contract ([#558](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/558)) | About 6½ minutes → 56 seconds in the measured contract step, not the entire build. |

These are measured operation/CI fixture results, not an FPS, APK-size, whole-app or whole-pipeline speedup against Luqman's latest release.

</details>

## Android downloads and release status

This is an active development branch. **There is not a published stable Android release of this fork yet.** GitHub’s repository default is currently `enhanced`; use the [`main-build-testing` branch](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/tree/main-build-testing) for the code and documentation described here.

- Open [main-build-testing Actions](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/actions?query=branch%3Amain-build-testing) and select a successful Android build. Where APK artifacts are available, use the appropriate Android APK for your device and configuration. Artifacts expire and GitHub may require sign-in.
- Development/benchmark artifacts are not production-signed releases. Do not treat them as a stable upgrade path or assume they can replace another Nuvio build without signature/application-ID compatibility checks.
- **Full** is the sideload distribution; **Play Store** refers to a restricted build flavour, not a claim that this fork is available in Google Play.
- Android 7.0 (API 24) and newer is the configured minimum. Individual playback features depend on hardware, content, providers and device support. Before a stable release, the Android release candidate will need full build, device-playback, package and regression qualification.

If you want Luqman's current published APK or IPA instead, see the [parent Enhanced releases](https://github.com/luqmanfadlli/NuvioMobile-Enhanced/releases). Those packages are **not** this fork's builds and do not contain its fork-only changes. iOS source is retained, but this development effort and its qualification focus on Android phones and tablets.

## Build from source

Clone this fork and its Android integration branch:

```bash
git clone --branch main-build-testing https://github.com/jeff25steve/NuvioMobile-Enhanced-test.git
cd NuvioMobile-Enhanced-test
```

Install the Android SDK, native toolchain and Java versions documented in the [Android build runbook](docs/engineering/android-build-workflow-runbook-2026-11-26.md). The branch uses the pinned Gradle wrapper; the Android application bytecode target is separate from the JDK used to run Gradle. Media3/native preparation and application builds may need different Java/toolchain settings. With JDK 21 and Android SDK 36 installed, prepare both exact public Media3 backports once (no API keys or prebuilt private artifact needed):

```bash
sh tools/media3/prepare-patched-ui-for-app-build.sh
bash tools/media3/prepare-patched-exoplayer-for-app-build.sh
```

Switch to the application build JDK in the runbook before compiling. The ExoPlayer preparation is idempotent and strictly checks the four qualified publication files; no unpatched Maven fallback is allowed.

```bash
./gradlew :androidApp:assembleFullDebug
./gradlew :androidApp:assemblePlaystoreDebug
```

See the runbook for patched Media3 AAR preparation, Android NDK/Rust dependencies, host tests, signing/provenance checks and the phone benchmark workflow. Never commit credentials or local signing configuration.

## Inherited features and upstream differences

This fork remains built on Luqman's work. Inherited functionality includes Live TV, Smart Streams, profile insights, trackers, custom fonts, subtitle styles, player controls and the parent's existing glass UI and automatic subtitle/audio sync. The [parent feature catalog](https://github.com/luqmanfadlli/NuvioMobile-Enhanced/blob/enhanced/README.md) is the authoritative reference for what Enhanced adds to the original Nuvio project.

The branches have diverged and this fork is **not a complete superset** of current Enhanced. This comparison uses actual source and behaviour, not the Git ahead/behind count; equivalent changes can exist under different commit IDs. Recent Android parity work restores the parent's Show End Time setting and four Night Mode choices (Off, Light, Medium, Strong), with default and existing preference behavior preserved. Home hero metadata and trailer-description subtitles have also been restored; this fork additionally recovers meaningful descriptions from duplicate trailer metadata without replacing the selected trailer's identity. [#645](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/645) · [#647](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/647) · [#659](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/659) · [#692](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/692)

The compared parent still includes a working Cloud poster/list toggle and an optional Home order following add-ons, with collection placement between add-on groups. Its additional Anime enhancement presets and scope, and motion smoothing and scope, are specifically iOS controls. On Android, both projects have Anime4K upscaling and line sharpening; this fork now applies the selected sharpening quality to both playback engines. [#646](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/646) Features and releases from either project can change independently. We intend to close meaningful Android gaps before a stable release rather than assert blanket superiority.

<details>
<summary><strong>Comparison and evidence</strong></summary>

- Snapshot: **27 December 2026**
- Original fork comparison: [`d48b051`](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/tree/d48b051136ba19a9c53e31c6cc3184f7948dddf4)
- Android parity and reliability updates verified through: [`00612ec`](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/tree/00612ec52e0ffd569009f826e20ace8e94c8dc16)
- Luqman's Enhanced compared source: [`a69544a`](https://github.com/luqmanfadlli/NuvioMobile-Enhanced/tree/a69544a06b9faf283939e5abbb1e4a5395b98d82)
- [Merged work and evidence](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pulls?q=is%3Apr+is%3Amerged+base%3Amain-build-testing)
- [Engineering notes](docs/engineering) · [Android verification runbook](docs/engineering/android-build-workflow-runbook-2026-11-26.md)

</details>

## Credits and license

- [NuvioMedia / Nuvio Mobile](https://github.com/NuvioMedia/NuvioMobile) — original application and its contributors.
- [Luqman Fadlli / Nuvio Enhanced](https://github.com/luqmanfadlli/NuvioMobile-Enhanced) — parent fork whose work this branch builds on.
- [Nuvio Mobile Enhanced development fork](https://github.com/jeff25steve/NuvioMobile-Enhanced-test) — Android-focused changes and engineering work documented above.

If you enjoy Nuvio, [support the original project](https://nuvio.tv/support). Please report fork-specific issues to [this repository](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/issues), not to either upstream project unless you can reproduce the issue there.

Licensed under the [GNU General Public License v3.0](LICENSE). Third-party licenses and attributions remain in their corresponding source/asset directories and the app's license screen.
