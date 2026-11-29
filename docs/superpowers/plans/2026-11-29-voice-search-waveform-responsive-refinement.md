# Voice Search Waveform Responsive Refinement Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the voice-search waveform proportionally follow the navigation bar's actual expanded or compact presentation on Android and iOS, while improving sampling density, frame pacing and audio-state handoff without changing the glass pill.

**Architecture:** Keep the existing common Compose geometry and native UIKit renderer. Compose derives its visual scale from the already animated `trackHeight`; iOS derives it from the actual child-view bounds that are constrained by the existing `isExpanded` state. Both reuse bounded buffers; the waveform always fills the pill's inner width and caps drawing height at 30 dp/pt.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, kotlinx.coroutines 1.10.2, Swift/UIKit/Core Graphics, CADisplayLink.

**Spec:** `docs/superpowers/specs/2026-11-29-voice-search-waveform-visual-design.md`

## Global Constraints

- Keep the navigation pill's placement, outer dimensions, glass material, bounce, gestures and selected-tab behaviour unchanged.
- Keep the voice-search toggle off by default and preserve local-only audio/transcript privacy.
- Keep the waveform at the full usable inner width of the pill with a maximum 30 dp/pt drawing height; compact presentation contracts it vertically without narrowing the beam.
- Keep four ribbon strands, eight local depth buckets, three moving packets and a deterministic 137-particle source table (36–137 active points according to presentation size).
- Keep 50 ms attack / 185 ms release smoothing and the actual microphone amplitude as the only audio-reactive input.
- Add no visualisation dependency, no extra microphone session, no per-frame path allocation and no recorded audio history.
- Respect Reduce Motion: freeze travelling phase while continuing the true audio-level response.
- Do not run builds, tests, benchmarks, device runs or CI without explicit authorisation.

## Review Focus

- A very narrow iOS capsule must never clip the waveform or draw outside the actual glass content bounds.
- A SwiftUI/Compose expansion animation must not introduce a stale second expansion flag or jump the waveform scale.
- The 36–137 active particles must index valid active samples at both minimum and maximum sampling density.
- Reduce Motion must stop continuous phase travel but must not freeze real microphone-level changes.
- High-rate microphone callbacks must not trigger unnecessary Compose recompositions.

---

### Task 1: Add responsive waveform presentation geometry

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveformGeometry.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveformTest.kt`

**Interfaces:**
- Produce `VoiceSearchWaveformPresentation(scale: Float, sampleCount: Int, particleCount: Int, frameIntervalNanos: Long)`. The frame interval follows the navigation's existing expanded/compact state.
- Produce `voiceSearchWaveformPresentation(scale: Float, isExpanded: Boolean): VoiceSearchWaveformPresentation`.
- Extend the reusable sample-fill helpers with an optional active sample count, defaulting to their current full-buffer range.

- [ ] Add tests first for the waveform semantic surface spanning the full measured floating track, tab targets returning to the full track after voice mode, compact scale producing fewer than 96 samples, expanded scale producing 96 samples, compact requesting a 30 Hz interval, expanded requesting a 60 Hz interval, and sample-fill helpers populating valid geometry at minimum and maximum sample counts.
- [ ] Defer executing the tests until the user authorises validation; builds/tests are explicitly outside this source-only pass.
- [ ] Implement clamped presentation scaling (1/3–1.0), 32–96 active samples and 36–137 active particles and 16,666,667/33,333,333 ns presentation intervals.
- [ ] Keep the single-point geometry contract and existing callers source-compatible.

### Task 2: Make the shared Compose renderer follow the pill's measured presentation

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/FloatingNavigationBar.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/VoiceSearchWaveform.kt`
- Consume: Task 1's `VoiceSearchWaveformPresentation` and active-sample helpers.

**Interfaces:**
- Pass `presentationScale = (trackHeight.value / expandedTrackHeight).coerceIn(0.70f, 1f)`, where expanded height is 52 dp for inline labels, 56 dp for compact-size layout and 64 dp for the standard bar. Pass `navigationExpanded = labelFraction >= 0.5f` from the existing animation.
- Keep the root semantic surface at the full measured track width and maximum 30 dp height; scale only the Canvas vertically in compact mode.

- [ ] Pass the already animated navigation track-height ratio to the voice waveform call site; do not create a new expansion state.
- [ ] Remove per-microphone-callback Compose collection/recomposition. Read the thread-safe latest `level.value` inside the existing frame-clock loop.
- [ ] Sample 32–96 active ribbon segments into max-sized remembered buffers and remap 36–137 sparse samples from the deterministic 137-particle source table.
- [ ] Use 30 Hz while `labelFraction < 0.5f` and 60 Hz while expanded, with the frame-clock coroutine cancelled when the composable leaves composition.
- [ ] Preserve amplitude response and current phase-freeze behaviour under Reduce Motion.

### Task 3: Couple native iOS waveform bounds and drawing to the actual capsule

**Files:**
- Modify: `iosApp/iosApp/NuvioSegmentedTabBar.swift`

**Interfaces:**
- Add a waveform-height constraint alongside the existing `voiceWaveformWidthConstraint`.
- Use the full available inner capsule width (`currentSurfaceWidth - 12`) and cap the child waveform height at 30 pt; retain the existing outer capsule constraints.
- Derive active segment count (32–96) and particle count (36–137) from the actual waveform UIView bounds.

- [ ] Couple waveform width and height in `applyState()`, retaining the outer glass width/height/leading constraints unchanged.
- [ ] Expand reusable sample buffers to 97 points and use active sample and particle counts when building ribbons and mapping the cached particle source set.
- [ ] Scale native line weights and particle radii against the actual compact/expanded geometry while preserving display-scale normalization.
- [ ] Change the CADisplayLink preferred range to best-effort 30–60 Hz, preferring 30 Hz in compact bounds and 60 Hz in expanded bounds.
- [ ] Keep the driver stopped when inactive, off-window or Reduce Motion is enabled.

### Task 4: Update the visual specification and review the complete source change

**Files:**
- Modify: `docs/superpowers/specs/2026-11-29-voice-search-waveform-visual-design.md`
- Review: all files above and the existing voice-search geometry tests.

- [ ] Update the spec to document measured compact/expanded sizing, adaptive sample count, latest-value frame sampling and best-effort frame pacing.
- [ ] Read back the branch head and each changed file from GitHub; inspect all changed source and documentation.
- [ ] Commit one atomic fast-forward update to `main-build-testing` only if its head still matches the inspected base.
- [ ] Record explicitly that executable verification remains deferred.

