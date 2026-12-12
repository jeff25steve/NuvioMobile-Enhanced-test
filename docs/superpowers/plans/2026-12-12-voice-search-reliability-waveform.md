# Voice Search Reliability and Waveform Refinement Plan

> **For agentic workers:** Follow the current Nuvio engineering rules and the target branch architecture. Implement this plan task-by-task and keep the work in one focused PR.

**Goal:** Make the voice-search no-match path actionable and make the listening waveform visibly centred, balanced and legible inside the floating Liquid Glass navigation pill.

**Architecture:** Keep Android speech recognition on-device and preserve the local-first catalogue matcher. Do not silently enable or send transcripts to connected sources. Render a compact waveform capped at 30 dp, centre the initial three-packet pattern symmetrically, increase shader contrast, and keep Android AGSL, the shared Canvas geometry and iOS Metal packet phases consistent.

**Tech Stack:** Kotlin/Compose Multiplatform, Android SpeechRecognizer/AGSL, iOS Metal, existing common and Android-host tests. No new dependencies.

**Spec:** `docs/superpowers/specs/2026-11-29-secure-voice-search-connected-source-fallback-design.md` and `docs/superpowers/specs/2026-11-29-voice-search-waveform-visual-design.md`.

## Global Constraints
- Android speech stays on-device; connected-source search remains opt-in and disclosure-gated.
- Keep audio, partial transcripts and waveform samples off network, logs and persistent storage.
- Preserve the existing floating bar geometry, liquid-glass material, navigation bounce and standard Search tap.
- Keep the waveform inside the bar, at a maximum of 30 dp, using the existing microphone envelope, 50 ms attack and 185 ms release.
- Keep Android and iOS packet placement in parity; do not add dependencies or a second microphone recorder.

## Review Focus
- Compact and expanded pill heights: the waveform must remain optically centred and never exceed 30 dp.
- Initial and wrapped packet phases: all three packets must remain evenly spaced, with a balanced initial centre.
- Quiet microphone input and translucent/dark backdrops: a visible filament and readable ribbon core must remain.
- No local result with connected search disabled: offer a direct route to ordinary Search without bypassing the opt-in boundary.
- Reduce Motion and lifecycle cancellation: preserve existing phase-freeze and session-fencing behavior.

---

### Task 1: Pin the geometry and shader regressions

**Files:**
- Modify: `composeApp/src/commonTest/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveformTest.kt`
- Modify: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/core/ui/VoiceSearchAgslSourceTest.kt`

- [x] Assert the initial packet centres are 1/6, 1/2 and 5/6 of the pill and average to its centre.
- [x] Assert compact waveform heights contract with the track and never exceed 30 dp.
- [x] Assert AGSL uses the same centred starting phase and an opacity budget that keeps the ribbon visible on glass.

**Additional iOS test:** `iosApp/iosAppTests/VoiceSearchLifecycleTests.swift` verifies expanded (30 pt), compact/collapsed (22 pt) and invalid-height fallback geometry.

### Task 2: Correct shared and platform rendering

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveformGeometry.kt`
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/core/ui/VoiceSearchGpuWaveform.android.kt`
- Modify: `iosApp/iosApp/NuvioVoiceSearch.metal`
- Modify: `iosApp/iosApp/NuvioSegmentedTabBar.swift`
- Modify: `iosApp/iosAppTests/VoiceSearchLifecycleTests.swift`

- [x] Cap and centre the Compose drawing viewport, with compact track heights contracting proportionally.
- [x] Cap and centre the iOS UIKit/Metal viewport at 30 pt, contracting it to 22 pt in compact/collapsed layouts.
- [x] Start the three packets symmetrically around the midpoint; retain wrapped 120-degree spacing.
- [x] Increase the AGSL/Metal core, filament and premultiplied alpha together without creating an opaque rectangle.
- [x] Keep quiet-state motion restrained, preserve microphone-driven intensity and existing Reduce Motion behavior.

### Task 3: Make local misses recoverable

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/MainTabsDestination.kt`
- Modify: `composeApp/src/commonMain/composeResources/values/strings.xml`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchStatusPresentation.kt`
- Modify: `composeApp/src/commonTest/kotlin/com/nuvio/app/VoiceSearchStatusPresentationTest.kt`

- [x] Shorten the local-miss message so its cause is not clipped.
- [x] Offer an explicit Open Search action for catalogue misses; cancel the transient voice session before switching to typed Search.
- [x] Keep connected-source search disabled unless the user has separately acknowledged its third-party query disclosure.

### Task 4: Verify and document

- [ ] Run the common voice-search and Android host test suites on the final PR head.
- [x] Confirm the PR head includes the exact new tests, Android/iOS renderer changes and no change to voice-search privacy defaults.
- [x] Record build/device-validation gaps explicitly; no device visual verification is claimed without a device run.


### Task 5: Premium independent Siri-class ribbon motion — 12 December 2026

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveformGeometry.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveform.kt`
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/core/ui/VoiceSearchGpuWaveform.android.kt`
- Modify: `iosApp/iosApp/NuvioVoiceSearch.metal`
- Modify: `iosApp/iosApp/NuvioSegmentedTabBar.swift`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveformTest.kt`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/core/ui/VoiceSearchAgslSourceTest.kt`

- [x] Add a test contract for four distinct integer temporal harmonics before changing production geometry.
- [x] Replace lockstep ribbon phase with independent spatial frequencies and loop-safe integer temporal harmonics (1×–4×), preserving a seamless 2π cycle.
- [x] Apply the same harmonic and phase model to Android Canvas/AGSL, iOS Metal and the iOS Core Graphics fallback; align packet starting phase and baseline.
- [x] Improve iOS Metal's signed ribbon cross-section so its upper specular rim and darker underside match the AGSL surface treatment.
- [x] Move the iOS Metal amplitude variable to the shared fragment scope so the particle surface uses a valid shared amplitude value.
- [x] Correct the stale common geometry test that still expected a 42–62 dp drawing height; the approved viewport is capped at 30 dp.
- [ ] Review the new common and Android-host tests in the automatically triggered PR workflows; no local Gradle test command was run.
- [ ] Obtain Android/iOS device captures and compare quiet, speech, pause, compact and expanded states (not run).

**Research applied:** Siri's independent curve timing/phase and spindle-like visual language informed the motion model; VoiceOrbs' smoothed, visibility-aware animation informed the motion discipline. The full WebGL renderer and browser microphone stack were not copied. The current local RMS audio pipeline, 50 ms attack / 185 ms release, 30/60 Hz cadence, reduced-motion behavior, lifecycle pause, existing Android AGSL/Compose and iOS Metal/Core Graphics paths remain in place. No dependency or new microphone path was added.

**Verification boundary:** GitHub automatically starts PR checks after branch updates. The current-head Android host regression, benchmark-contract, full Debug and Play Store Debug workflows must finish before merge. No manual workflow dispatch or local build/test command was run. Device captures are still required.
