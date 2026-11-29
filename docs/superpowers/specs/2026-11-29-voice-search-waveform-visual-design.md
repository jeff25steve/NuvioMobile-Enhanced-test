# Voice Search Waveform — Visual Design Specification

**Date:** 29 November 2026  
**Status:** Approved for implementation from the two user-supplied video references  
**Target:** `main-build-testing`

## Intent

Refine only the *appearance and behaviour* of the Voice Search waveform already displayed inside the floating navigation bar. The waveform must not move to another screen or change the navigation bar's placement, dimensions, glass material, navigation bounce, cancel affordance, or ordinary Search interaction.

## Source references

The two user-supplied MP4 clips are the primary visual references.

### Reference 1 — luminous blue braided wave

- A very fine, luminous horizontal blue energy line anchors the animation.
- Multiple translucent, thread-like wave strands cross and fold around the centre of the line.
- The central strands become taller and more intertwined when sound is present.
- During pauses, the strands contract close to the line; the blue edge glow remains.
- The brightest energy is concentrated in the central braid, with a subtle refracted/light-trail quality.

### Reference 2 — spectral particle wave

- A compact, horizontal wave made from a thin luminous band.
- Cyan, blue, violet and pink dominate, with occasional warmer glints.
- Fine points/particles sit close to the moving wave rather than forming a large cloud.
- Energy rises and spreads when speech is active, then gathers back toward a low horizontal line.
- The effect remains a narrow visual accent rather than a full-screen visualiser.

## Combined Nuvio direction

Synthesize the two references into one original compact rendering:

1. Keep the current 104 × 48 dp Android content target and existing iOS navigation-pill geometry. Keep the visible wave within the current 96 × 30 dp Android drawing area / corresponding native iOS view.
2. Keep a thin electric-blue horizontal filament as the resting visual anchor.
3. Draw four translucent, closed ribbon surfaces that braid around the centre. Each has a shaded body, a bright specular upper rim, a dark lower contour, a soft local bloom and a subtly different depth lane. Use a mostly cool palette (Nuvio accent, cyan, blue-violet and soft magenta), with restrained highlights rather than a full saturated rainbow.
4. Add a compact deterministic particle surface that follows the ribbons, with varied vertical rows, restrained shimmer and a few warm-gold glints. Keep particles close to the active wave rather than creating a large cloud or covering the glass/backdrop.
5. Drive wave amplitude from the recogniser's *actual microphone amplitude envelope*. A smooth procedural phase gives the strands their flowing/intertwined shape; it is not an FFT or frequency analyser and must never be described as one.
6. Apply perceptual gain so quiet speech remains visible. Use fast attack and slower release to avoid jitter and preserve natural pauses.
7. While audio is quiet, let the ribbon thickness and vertical separation collapse toward the centre filament. On speech, raise and widen the ribbons, increase surface brightness and reveal more of the particle field while keeping the visual contained inside the existing navigation pill. Never run a loud canned equaliser animation that implies sound when the microphone is quiet.
8. Under Reduce Motion, freeze the continuously moving phase while keeping the static shape and any real amplitude response. Do not animate the glass material itself.
9. Stop the iOS frame driver when voice search is inactive or the view is off-window. The Android phase coroutine exists only while this voice-search composable is present.

## Platform implementation

- Android: Compose Canvas paths and sample buffers are reused between draws. Draw closed ribbon surfaces with cached vertical gradient brushes, normal-offset upper/lower edges and dynamically ordered depth lanes. Keep the 52-sample geometry, 41 restrained particles, and composition-scoped amplitude/phase animation; 52 ms attack / 180 ms release; no new dependency.
- iOS: native UIKit/Core Graphics drawing with reusable UIBezierPath geometry and cached CGGradient surfaces. Draw the same closed ribbons, edge shading, depth order and 41-particle field as Android. Keep the 30 fps CADisplayLink only while active/visible and Reduce Motion disabled; 50 ms attack / 185 ms release; no extra view/layer per strand or particle.
- Both renderers use matching strand count, normalized centreline/thickness/depth equations, envelope taper, colour family and particle count. Native UIKit stroke widths and particle radii are converted from equivalent Canvas pixels using the current display scale, preserving visual weight on Retina screens. The selected Nuvio accent participates in the first ribbon and the central filament. The dimensional treatment is a lightweight 2.5D projected ribbon surface, not a general-purpose 3D scene or frequency visualizer.

## Unchanged constraints

- Waveform stays inside the floating navigation bar.
- Existing Liquid Glass surface, sizing, placement, bounce and tab transitions remain unchanged.
- Voice Search stays off by default; local-only speech-recognition privacy rules are unchanged.
- No recording, audio upload, transcript persistence, analytics, or background microphone work.
- Reduce Motion and screen-reader status/cancel affordances remain supported.

## Dimensional rendering constraints

- Use closed filled ribbon paths with normals derived from the sampled centreline so apparent width remains stable as ribbons fold.
- Use an upper specular contour and a darker lower contour to make the surface readable against the Liquid Glass pill.
- Change ribbon draw order using periodic depth values to suggest over/under crossings without a separate 3D engine.
- Keep the particle field deterministic and attached to the sampled ribbons; do not spawn or retain microphone-derived particle histories.
- Prefer local path fills and cached gradients over a full-view per-pixel shader pass. No new dependency or MetalKit/RuntimeShader requirement is introduced.

## Verification boundary

The user asked to defer builds and tests until the feature is fully implemented. This visual pass is source-only: no build, test, benchmark, device run, or CI workflow is to be started without explicit authorisation. Geometry tests are updated for ribbon thickness, speech response, edge taper, strand separation, input clamping and phase periodicity, but remain unexecuted until authorised.


## Rendering references consulted

- Jetpack Compose gradient brush documentation: https://developer.android.com/develop/ui/compose/graphics/draw/brush
- Android AGSL documentation (considered; the small local path surface did not need a whole-layer per-pixel shader): https://developer.android.com/develop/ui/views/graphics/agsl/using-agsl
- Apple WWDC26 — Compose advanced graphics effects with SwiftUI: https://developer.apple.com/videos/play/wwdc2026/322/
- UIKit trait display scale, used to normalise native point-based strokes to Android Canvas pixel weight: https://developer.apple.com/documentation/uikit/uitraitcollection/displayscale
- UIBezierPath Core Graphics path lifecycle: https://developer.apple.com/documentation/uikit/uibezierpath/cgpath
