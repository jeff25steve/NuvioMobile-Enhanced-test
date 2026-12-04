# Voice Search Waveform Refinement Implementation Plan

> **For agentic workers:** Follow the approved waveform visual design and use test-driven development. Keep platform renderers visually aligned.

**Goal:** Make the listening waveform read as a fuller, more balanced and genuinely audio-reactive light surface inside the existing floating navigation pill.

**Architecture:** Retain the current shared microphone-level pipeline and platform-specific rendering. Correct the shared Compose renderer and native iOS Metal/Core Graphics paths to use the approved four-ribbon, three-packet design, with a persistent fine filament, restrained moving glow and visibly resolved particles. Do not replace the visualiser or add a rendering dependency.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, Canvas/DrawScope; Swift/UIKit/Core Graphics; Metal Shading Language.

**Spec:** `docs/superpowers/specs/2026-11-29-voice-search-waveform-visual-design.md`

## Global Constraints

- Preserve the existing floating navigation pill size, material, position, bounce, hit target and cancel behavior.
- Keep the existing device-local microphone amplitude path; do not introduce FFT/spectrum claims, audio recording, upload, or new microphone permissions.
- Keep the existing reduced-motion and off-window pause behavior.
- Keep the 30 Hz compact / 60 Hz expanded rendering cadence and current frame-clock sampling model.
- Reuse the current Compose Canvas paths, sample buffers, brushes and Metal full-screen-triangle renderer; no new dependencies.
- Do not run builds, tests, benchmarks, simulator/device runs, or CI until the user authorizes them.

## Review Focus

- Quiet speech and short pauses: the thin anchor filament remains readable while packets decay naturally instead of collapsing to a disappearing line.
- Loud speech/clipping: ribbon surfaces and packet glows remain inside the existing pill without blooming into an opaque white seam.
- Compact pill and expanded pill: four balanced ribbons and particles remain legible at both scales.
- Reduce Motion / inactive / off-window state: animation remains frozen or stopped as it is today, while microphone-level accessibility and cancellation semantics remain unchanged.
- Renderer parity: Android Canvas, iOS Metal and the iOS Core Graphics fallback use the same four-ribbon/three-packet visual language and restrained palette.

---

### Task 1: Lock the shared geometry contract with tests

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveformGeometry.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveformTest.kt`

**Interfaces:**
- Produce `VOICE_SEARCH_WAVEFORM_RIBBON_COUNT: Int = 4`.
- Produce `voiceSearchRibbonLayerOffset(strand: Int): Float`, symmetric around the beam centre.
- Produce `voiceSearchParticleRadiusDp(particleIndex: Int): Float`, returning a deterministic, legible sub-1.1 dp particle size.

- [ ] **Step 1: Write failing behavior tests**
  - `ribbonLayerOffsetsAreBalancedAcrossFourStrands`: assert the literal offsets `[-0.048f, -0.016f, 0.016f, 0.048f]`.
  - `particleRadiusIsVisibleWithoutBecomingAConfettiField`: assert the four repeating radii `[0.58f, 0.74f, 0.90f, 1.06f]`.
  - `travellingPacketsRiseAboveTheContinuousFilament`: assert a packet centre has greater envelope strength than the gap between adjacent packets.

- [ ] **Step 2: Run the targeted common test to verify RED** (requires user authorization).
- [ ] **Step 3: Implement only the shared constants/helpers and packet-envelope refinement.**
- [ ] **Step 4: Run the targeted common test to verify GREEN** (requires user authorization).

### Task 2: Refine the Compose waveform surface

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveform.kt`
- Uses: Task 1 geometry helpers.
- Tests: `composeApp/src/commonTest/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveformTest.kt`

**Interfaces:**
- Use exactly four ribbon surfaces.
- Use the existing three travelling packet positions and the shared four-strand offsets.
- Keep a fine, continuous cool-blue anchor filament across the usable pill width.
- Use a restrained four-colour ribbon palette (accent/cyan/blue-violet/soft magenta); reserve occasional warm glints for particles only.
- Sample the audio level from the existing StateFlow on the existing frame clock.

- [ ] **Step 1: Add a regression assertion that four strand geometry remains finite and spatially separated at both quiet and strong input levels.**
- [ ] **Step 2: Run the targeted common test to verify RED** (requires user authorization).
- [ ] **Step 3: Replace the six-strand arrays/loops with the shared four-strand count. Make packet glow local and smaller, reduce the fixed white-hot centre bloom, draw the anchor filament, and scale the deterministic particle radii by Canvas density using the shared helper.**
- [ ] **Step 4: Run the targeted common test to verify GREEN** (requires user authorization).

### Task 3: Match the native iOS renderers

**Files:**
- Modify: `iosApp/iosApp/NuvioVoiceSearch.metal`
- Modify: `iosApp/iosApp/NuvioSegmentedTabBar.swift`
- Modify only if the renderer interface proves necessary: `iosApp/iosApp/NuvioVoiceSearchMetalRenderer.swift`

**Interfaces:**
- Metal: four ribbon fields, three local travelling packet envelopes, a persistent narrow filament, reduced fixed centre ignition and a more visible but sparse deterministic particle veil.
- Core Graphics fallback: the same four-strand offsets, packet envelope, cool palette and particle scale as the Metal/Compose renderers.
- Keep the current microphone-level uniform, frame pacing, attack/release smoothing, Reduce Motion, window lifecycle, and status/cancel controls intact.

- [ ] **Step 1: Add/extend a focused iOS geometry test for the four balanced strand offsets and packet-envelope boundaries in the existing `iosAppTests` target.**
- [ ] **Step 2: Run the focused iOS test to verify RED** (requires user authorization).
- [ ] **Step 3: Update the Metal shader and Core Graphics fallback together; do not add a package or alter audio capture.**
- [ ] **Step 4: Run the focused iOS test to verify GREEN** (requires user authorization).

### Task 4: Source review and documentation alignment

**Files:**
- Review: `docs/superpowers/specs/2026-11-29-voice-search-waveform-visual-design.md`
- Review: `docs/superpowers/plans/2026-11-30-voice-search-end-to-end.md`
- Review: `docs/superpowers/plans/2026-12-01-voice-search-live-status-surface.md`

- [ ] **Step 1:** Confirm the implementation preserves every approved interaction, privacy and lifecycle constraint.
- [ ] **Step 2:** Add a short implementation note only where the documents need to distinguish the shared four-ribbon geometry from platform-specific rendering details.
- [ ] **Step 3:** Perform a source-level static review for strand-count parity, unused six-strand constants, allocation regressions, and accidental changes to pill geometry or audio capture.
- [ ] **Step 4:** Do not start a build or CI run without separate explicit authorization.

---

## External implementation references reviewed

- `mahdidavoodi7/expo-thinking-orbs`: UI-thread shared audio values and smooth state blending; useful for avoiding per-sample UI recomposition.
- `enso-works/expo-orb-animation`: native SwiftUI and Jetpack Compose renderer split; useful for keeping platform rendering native.
- `neelakandanz/ai-wave-animation-package`: Gemini-style layered ribbons and a separate Perplexity live-meter design; useful for ribbon layering and shape hierarchy.
- `jakubantalik/libraries.dev/VoiceGlowKit`: Metal-rendered soft voice glow; useful for packet-local bloom.
- `charlesponti/waveform`: real-time audio ring handoff and explicit RMS timing; useful as a reference, but Nuvio retains its current recognizer RMS input rather than introducing a new audio engine.
