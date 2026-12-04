# Voice Search AGSL Renderer Implementation Plan

> **For agentic workers:** Use test-driven development. Keep the existing Compose Canvas renderer as the compatibility fallback. Do not start a build, test command, emulator/device run, benchmark or CI without user authorisation.

**Goal:** Replace Android 13+ Voice Search's Canvas-plus-post-process path with a single-pass AGSL ribbon renderer while preserving the original interaction and the Canvas fallback.

**Architecture:** Keep the existing microphone level and Compose frame-clock state in commonMain. Pass those state holders, the measured presentation scale and the selected accent into a platform renderer modifier. On supported Android devices, a remembered RuntimeShader/ShaderBrush draws the four-ribbon/three-packet/particle field directly with drawWithCache; the shader modifier intentionally replaces Canvas drawing. On Android versions without RuntimeShader, and on iOS, the established renderer remains active.

**Tech Stack:** Kotlin 2.4.21; Compose Multiplatform 1.13.0-rc01; Android compile SDK 37.1/min SDK 24; Android RuntimeShader/AGSL API 33+; Compose ShaderBrush and Modifier.drawWithCache. No new dependencies.

**Spec:** docs/superpowers/specs/2026-11-29-voice-search-waveform-visual-design.md

## Global Constraints

- Keep the existing 50 ms attack / 185 ms release audio follower and actual microphone amplitude source.
- Keep four balanced ribbons, three travelling packets, the narrow blue anchor, deterministic 137-particle veil, edge taper, 30 Hz compact / 60 Hz expanded cadence and Reduce Motion behavior.
- Keep the navigation pill's dimensions, position, glass material, bounce, touch/cancel semantics and accessibility unchanged.
- Keep the shared Canvas renderer for Android API below 33 or when RuntimeShader support is unavailable; keep the iOS Metal/Core Graphics path unchanged.
- Use Android color uniforms with layout(color) and setColorUniform, and return premultiplied AGSL output (RGB multiplied by alpha).
- No new dependencies, permissions, recording, upload, FFT, persistent audio-derived data or synthetic audio response.

## Review Focus

- API 32 and below: RuntimeShader symbols must never be reached and Canvas fallback must remain visible.
- API 33+ with hardware shader support: shader replaces Canvas content rather than compositing two complete renderers.
- Reduce Motion: phase freezes while live microphone amplitude still updates the drawn surface.
- Compact and expanded pills: visual scale controls geometry/particle count without changing parent layout.
- Transparent pixels and weak/strong speech: output remains correctly premultiplied, clipped to bounds and colour-led rather than white-hot.

---

### Task 1: Add regression contracts before implementation

**Files:**
- Modify: composeApp/src/commonTest/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveformTest.kt
- Create: composeApp/src/androidHostTest/kotlin/com/nuvio/app/core/ui/VoiceSearchAgslSourceTest.kt

- [ ] Add/extend tests for the shader's four-strand layout, packet-centre spacing, spindle edge taper, compact-to-expanded particle count and shared centreline equation.
- [ ] Add Android host source-contract tests that assert the AGSL return multiplies final RGB by output alpha and that the renderer declares its dynamic uniforms and four-ribbon/three-packet limits.
- [ ] Run focused tests to verify RED (not run until user authorises tests).
- [ ] Commit the failing-test contract before production source changes.

### Task 2: Implement the single-pass Android shader

**Files:**
- Modify: composeApp/src/androidMain/kotlin/com/nuvio/app/core/ui/VoiceSearchGpuBloom.android.kt
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/VoiceSearchGpuBloom.kt
- Modify: composeApp/src/iosMain/kotlin/com/nuvio/app/core/ui/VoiceSearchGpuBloom.ios.kt

**Interface:**
rememberVoiceSearchGpuBloomModifier(level: State<Float>, phase: State<Float>, visualScale: Float, tint: Color): Modifier

- [ ] Replace the content-sampling RenderEffect shader with a direct AGSL shader drawn through a remembered ShaderBrush.
- [ ] Cache the RuntimeShader and ShaderBrush; set resolution/density in the draw-cache size pass and update microphone, phase and tint uniforms in the draw pass.
- [ ] Implement the same shared ribbon centre/width/packet geometry and the deterministic sparse particle mapping; use local surface shading and restrained coloured reflection rather than a separate white hotspot.
- [ ] Return premultiplied AGSL output and avoid a second post-process or a second full Canvas draw on shader-capable devices.
- [ ] Keep API 33 and existing RuntimeShader-capability guards; unsupported devices return Modifier and use Canvas. iOS remains a no-op modifier.
- [ ] Commit the platform renderer.

### Task 3: Wire the platform renderer without changing behavior

**Files:**
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveform.kt

- [ ] Pass the existing animated level, phase, presentation scale and selected Nuvio accent to the platform modifier after those states are created.
- [ ] Keep the existing Canvas renderer as the fallback; its drawing callback must be skipped when the Android shader modifier owns drawing.
- [ ] Preserve the Box semantics and cancel/touch surface, frame-clock cadence, RMS follower, Reduce Motion and lifecycle.
- [ ] Commit the common wiring.

### Task 4: Source review and documentation

**Files:**
- Modify: this plan with the actual implementation/verification boundary.
- Review: docs/superpowers/specs/2026-11-29-voice-search-waveform-visual-design.md

- [ ] Verify API gating, no double-render, uniform names/types, premultiplied alpha, color-space-aware tint, particle indexing, and exact fallback behavior by source inspection.
- [ ] Confirm microphone capture, the recognizer RMS fallback, navigation layout and iOS renderer are unchanged.
- [ ] Do not claim a visual or performance win until an authorized device comparison measures the old and new paths at the same sizes and audio input.
- [ ] Commit documentation.

## Research and API decisions

- Android's [AGSL Compose Brush guide](https://developer.android.com/develop/ui/compose/graphics/draw/brush) demonstrates RuntimeShader + ShaderBrush, drawWithCache, setColorUniform, setFloatUniform, and API 33 gating.
- Android's [RuntimeShader reference](https://developer.android.com/reference/android/graphics/RuntimeShader) explicitly requires premultiplied output: RGB must be multiplied by alpha.
- Android's [graphics modifiers guide](https://developer.android.com/develop/ui/compose/graphics/draw/modifiers) describes cache lifetime and why size-dependent draw objects belong in drawWithCache.
- Compose Multiplatform 1.13.0-rc01 is the project's pinned version. Context7 has no indexed snapshot for this exact RC, so the current Compose Multiplatform docs were consulted and the first-party Android Compose/AGSL documentation was used for Android-specific API decisions.
- No shader dependency or third-party renderer is adopted. The existing Compose Canvas is retained as a fallback and comparison baseline.
