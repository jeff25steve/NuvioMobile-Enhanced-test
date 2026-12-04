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
- Use the approved 50 ms attack / 185 ms release follower across Android, iOS Core Graphics and Metal.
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

- [x] **Step 1: Write failing behavior tests**
  - `ribbonLayerOffsetsAreBalancedAcrossFourStrands`: assert the literal offsets `[-0.048f, -0.016f, 0.016f, 0.048f]`.
  - `particleRadiusIsVisibleWithoutBecomingAConfettiField`: assert the four repeating radii `[0.58f, 0.74f, 0.90f, 1.06f]`.
  - `travellingPacketsRiseAboveTheContinuousFilament`: assert an interior packet centre has greater envelope strength than the gap between adjacent packets.

- [ ] **Step 2: Run the targeted common test to verify RED** (not run; local checkout was unavailable).
- [x] **Step 3: Implement only the shared constants/helpers and packet-envelope refinement.**
- [ ] **Step 4: Run the targeted common test to verify GREEN** (not run; requires a test-running environment).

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

- [x] **Step 1: Add a regression assertion that four-strand geometry remains finite and spatially separated at both quiet and strong input levels.**
- [ ] **Step 2: Run the targeted common test to verify RED** (not run; local checkout was unavailable).
- [x] **Step 3: Replace the six-strand arrays/loops with the shared four-strand count. Make packet glow local and smaller, remove the fixed white-hot centre bloom, draw the anchor filament, cache glint strokes, and scale deterministic particle radii by Canvas density using the shared helper.**
- [ ] **Step 4: Run the targeted common test to verify GREEN** (not run; requires a test-running environment).

### Task 3: Match the native iOS renderers

**Files:**
- Modify: `iosApp/iosApp/NuvioVoiceSearch.metal`
- Modify: `iosApp/iosApp/NuvioSegmentedTabBar.swift`
- Modify only if the renderer interface proves necessary: `iosApp/iosApp/NuvioVoiceSearchMetalRenderer.swift`

**Interfaces:**
- Metal: four ribbon fields, three local travelling packet envelopes, a persistent narrow filament, reduced fixed centre ignition and a deterministic 137-point / seven-row particle veil with compact-density scaling.
- Core Graphics fallback: the same four-strand offsets, packet envelope, cool palette, broader particle veil and point-based particle sizing as the Metal/Compose renderers.
- Use the approved 50 ms / 185 ms audio follower. Keep the existing microphone-level input, frame pacing, Reduce Motion, window lifecycle, and status/cancel controls intact.

- [ ] **Step 1: Add/extend a focused iOS geometry test for the four balanced strand offsets and packet-envelope boundaries.** (No dedicated iOS test target was identified in the accessible repository search; shared geometry is covered by common tests.)
- [ ] **Step 2: Run the focused iOS test to verify RED** (no iOS test runner was available).
- [x] **Step 3: Update the Metal shader and Core Graphics fallback together; do not add a package or alter audio capture.**
- [ ] **Step 4: Run the focused iOS test to verify GREEN** (not run; requires an iOS test-running environment).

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


## Source implementation status — 4 December 2026

**Implemented on `main-build-testing` (source changes only):**

- Shared Kotlin geometry now defines exactly four balanced lanes, a packet Gaussian with sigma `0.15` and a continuous baseline of `0.12`, plus deterministic particle radii of `0.58 / 0.74 / 0.90 / 1.06 dp`.
- Android Compose now draws four cool-colour ribbon sheets, a fine continuous blue filament, smaller packet-local blooms, sparse gold particle glints, and display-density-scaled particles. The large fixed centre hotspot is removed; glint stroke variants are cached rather than constructed for every visible segment.
- iOS Core Graphics and Metal use the same four-lane geometry, three packet positions, packet envelope, blue filament and 50/185 ms audio follower. The fixed centre ignition is removed.
- Metal uses a deterministic 137-slot particle field with seven depth rows, separate broad particle-veil and local ribbon envelopes, actual drawable display scale for particle radii, and the same 36–137 compact/expanded density policy. The compact subset inverse mapping was checked for every integer particle count from 36 through 137.
- The microphone path, recogniser RMS fallback, floating-pill layout, navigation interactions, Reduce Motion handling, and iOS off-window lifecycle were left in place. No dependency was added.

**Verification status:** the common geometry tests were updated test-first, including a corrected packet test that samples an interior packet instead of the edge-tapered wrap point. The tests have not been executed. A local checkout could not be obtained because this environment could not resolve `github.com`; no build, test command, simulator/device run, benchmark or CI workflow was started. Static source checks and the compact particle-index mapping check were performed, but they are not substitutes for compilation or runtime tests.

**External rendering finding:** [Stream's voice visualization guidance](https://getstream.io/chat/docs/sdk/ios/ai-components/voice-visualizations/) describes a live 0–1 audio-level input with a smoothed wave and more immediate glow; it also documents reduced-motion and off-screen rendering behavior. This supports retaining Nuvio's existing frame-sampled, local RMS pipeline rather than adding a second audio engine. The user-provided [iOS Siri animation source](https://github.com/neeldedkawala/ios-siri-animation) informed phase-staggered harmonics and spindle taper only; its Three.js rendering stack and time-only input were not ported.


## Android-only performance refinement — 4 December 2026

**Implemented on `main-build-testing` (source changes only):**

- Added fixed-size remembered sample-grid and segment-midpoint depth buffers. Android now calculates each ribbon's depth once at those positions and reuses the values for projected normals, local depth buckets, contour paths and shadow paths instead of recalculating the same sine values repeatedly inside both geometry loops.
- Added a common geometry regression test that compares cached grid and midpoint values with the scalar depth function and checks that compact sampling leaves the unused buffer tail untouched.
- The full-detail source-level call-count estimate falls from approximately 3,225 depth evaluations in the prior expanded render loop (including exact per-particle depth) to approximately 913 after caching. This is roughly 72% fewer evaluations by loop-count analysis, not a measured frame-time or battery benchmark. Particle depth remains calculated at its exact x-position to preserve the existing visual placement.
- The three packet centres are now calculated once per envelope frame and reused across the entire sample buffer, instead of re-running packet wrapping/floor calculations for every horizontal sample.
- The Android-only AGSL bloom retains its cached `RuntimeShader` and `RenderEffect`, but now samples the base pixel plus four cardinal neighbours instead of the base plus eight neighbours. That halves neighbour taps (nine total texture reads to five, about 44% fewer total reads per output pixel); the existing Canvas ribbon contours still provide the main local glow. The residual luminance-driven white-core injection has also been removed so the bloom follows the ribbon colours.
- The blue anchor filament is drawn after the ribbon faces (above their fill and specular paths), so it remains visible across folds and pauses rather than being partially buried by later surface fills.
- No changes were made to Android microphone capture, the recogniser RMS fallback, frame cadence, navigation-pill layout or the Android 12-and-lower Canvas fallback.

**Current verification boundary:** the depth-buffer regression test is committed but not executed. The environment still cannot obtain a local checkout because it cannot resolve `github.com`; no build, test command, emulator/device run, benchmark or CI workflow was started. The call-count and shader-tap reductions above are source-level estimates only.

**Platform guidance consulted:** [Compose graphics overview](https://developer.android.com/develop/ui/compose/graphics/draw/overview) confirms Canvas drawing is pixel-based and recommends density conversion; [Compose graphics modifiers](https://developer.android.com/develop/ui/compose/graphics/draw/modifiers) documents draw-object caching; [Android AGSL guide](https://developer.android.com/develop/ui/views/graphics/agsl/using-agsl) confirms the runtime shader executes for drawn pixels. Context7 returned the current Compose Multiplatform graphics documentation but did not have an indexed `1.13.0-rc01` snapshot, so no new API or dependency was introduced.

## Android visual-polish refinement — 4 December 2026

**Implemented on `main-build-testing` (source changes only):**

The supplied `1000023864.mp4` was rechecked against the current Android source. The main weakness was not a lack of effects: the same narrow packet envelope controlled both ribbon displacement and surface thickness, so the four ribbons flattened together in the gaps. Meanwhile, a high, mostly fixed white specular edge stayed visible even when the microphone was quiet. The result looked like a thin, over-bright line rather than a layered light surface.

The Android renderer now separates *shape motion* from *packet light*:

- A bounded quadratic motion envelope, `e * (2 - e)`, now controls centreline movement and lane separation. It increases the inter-packet shape without changing the original packet envelope used for ribbon thickness and local bloom. It remains zero at both physical ends, so the spindle taper is preserved.
- The four balanced lane offsets are wider and keep a restrained minimum separation at low input. The centerline receives a slightly fuller base amplitude, and the ribbon faces have modestly more body. The brighter packet regions remain the thickest; the whole beam does not become an equaliser.
- The surface gradient is more hue-led (Nuvio accent, cyan, blue-violet and soft magenta) with less white in the filled face. The upper reflection is now an ice-blue tint whose alpha follows the smoothed microphone strength. The anchor filament remains cool blue but no longer competes with the live ribbons.
- Android's existing AGSL bloom keeps its five texture reads per output pixel, but the bright-crossing response is gentler and more hue-preserving. There is no white-core injection.
- Added a geometry regression test for the widened balanced lane offsets, the stronger inter-packet motion envelope, finite/invalid input handling and edge preservation.

**Research applied (not copied wholesale):**

- The user-provided [iOS Siri animation source](https://github.com/neeldedkawala/ios-siri-animation) demonstrates spindle taper and phase-staggered harmonics. Those ideas informed the shape treatment; its optional hot-core fusion was deliberately not copied because the observed Android issue was excessive white concentration.
- [VoiceOrbs](https://github.com/amunozdev/voiceorbs) documents a compact Siri Wave Line built from overlapping sine waves that flattens at rest and surges with live amplitude. This supports a visible but restrained idle contour with stronger audio-driven deformation, not a continuous fake equaliser.
- [HypnoticCanvas](https://github.com/mikepenz/HypnoticCanvas) demonstrates layered spectral aurora ribbons and gradient palette binding in Compose shaders. It informed the colour/depth hierarchy, but its texture-shader rendering stack was not introduced; the existing native Canvas/path renderer remains the better fit for this narrow pill and its established 30/60 Hz and compatibility constraints.
- [Stream's voice visualization guidance](https://getstream.io/chat/docs/sdk/ios/ai-components/voice-visualizations/) distinguishes the quicker glow response from the smoother waveform response and recommends feeding the visual from a live 0–1 audio level. Nuvio keeps its existing recognizer amplitude stream and 50 ms attack / 185 ms release follower.
- Context7 returned Compose Multiplatform Canvas/DrawScope examples for filled paths with radial/vertical gradient brushes. No new API or dependency was needed.

**Unchanged:** microphone permissions and capture, PCM and recognizer-RMS paths, transcript/search behavior, pill size and placement, cancel/touch semantics, navigation transitions, reduced-motion handling, frame cadence, and iOS-native renderer.

**Verification boundary:** the visual geometry regression was committed before the production geometry change, but no test was executed. No build, test command, emulator/device run, benchmark or CI workflow was started. Static GitHub source checks were performed after the commits; they are not compilation or screenshot/device evidence.

## Android direct AGSL renderer — 4 December 2026

**Supersedes the Android RenderEffect bloom pass described above.** The previous `VoiceSearchGpuBloom.android.kt` content-sampling effect has been removed. Android API 33+ now uses a direct, single-pass AGSL renderer defined in `composeApp/src/androidMain/kotlin/com/nuvio/app/core/ui/VoiceSearchGpuWaveform.android.kt`.

- The new shader is applied via the official Compose `RuntimeShader` + `ShaderBrush` + `Modifier.drawWithCache` path. Its RuntimeShader and ShaderBrush are remembered; resolution and display density are set in the size-dependent cache pass, while the existing smoothed microphone level, phase, presentation scale and Nuvio accent are refreshed in the draw pass.
- The AGSL pass draws the four ribbons, three wrapped packet envelopes, anchor filament and deterministic 137-slot particle veil directly into the waveform bounds. It deliberately omits `drawContent()`, so it replaces the previous Canvas rendering on supported devices rather than stacking a second complete waveform over it.
- Android versions below API 33, or devices where the existing RuntimeShader capability check reports unsupported, return an empty modifier; the shared Compose Canvas renderer continues drawing as the compatibility path. The iOS actual is a no-op, leaving its native Metal/Core Graphics path unchanged.
- The shader emits premultiplied output: final RGB is multiplied by output alpha before returning `half4`. Android's RuntimeShader reference explicitly requires this for transparent output. The previous post-process path returned the fused RGB separately from its halo alpha; that path is removed.
- Added Android host source-contract tests for declared uniforms, four strands/three packets, premultiplied-alpha output and absence of a second content-sampling shader. Added a common geometry regression verifying the sparse active-particle subset for each supported active count (36 through 137).
- No new library, permission, audio source, FFT, recording or upload was added. The existing microphone StateFlow, 50/185 ms audio follower, 30/60 Hz clock, Reduce Motion, accessibility, pill layout and cancel behavior are preserved.

**Research/API basis:** Android's [Compose AGSL brush guide](https://developer.android.com/develop/ui/compose/graphics/draw/brush) demonstrates RuntimeShader + ShaderBrush and API 33 fallback; the [RuntimeShader reference](https://developer.android.com/reference/android/graphics/RuntimeShader) documents AGSL output semantics; the [Compose drawing modifiers guide](https://developer.android.com/develop/ui/compose/graphics/draw/modifiers) documents drawWithCache. The project pins Compose Multiplatform 1.13.0-rc01; Context7 did not expose an indexed snapshot for that exact RC, so the current Compose docs and first-party Android API documentation were used without adding an API or dependency.

**Verification boundary as of this note:** static source inspection was performed after the implementation. GitHub Actions automatically queued Android Startup Profile Benchmark CI and iOS Test IPA workflows after the branch pushes. The Android workflow passed its source-freshness guard and was still at Java/Gradle toolchain verification; its host tests and APK builds had not yet reported a result at the time this note was written. No physical Galaxy device render, side-by-side visual comparison, GPU/battery measurement or on-device shader compile was available. A device-level visual win or performance improvement is therefore not claimed.
