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
3. Draw four fine, translucent strands that braid around the centre. Use a mostly cool palette (Nuvio accent, cyan, blue-violet and soft magenta), with restrained highlights rather than a full saturated rainbow.
4. Add sparse, tiny deterministic glints close to the central wave, including a few restrained warm-gold sparks. Do not create a large particle field or cover the glass/backdrop.
5. Drive wave amplitude from the recogniser's *actual microphone amplitude envelope*. A smooth procedural phase gives the strands their flowing/intertwined shape; it is not an FFT or frequency analyser and must never be described as one.
6. Apply perceptual gain so quiet speech remains visible. Use fast attack and slower release to avoid jitter and preserve natural pauses.
7. While audio is quiet, keep the wave close to the centreline. On speech, let the braid swell vertically and brighten, but keep its full-height movement restrained so it remains a fine nav accent. Never run a loud canned equaliser animation that implies sound when the microphone is quiet.
8. Under Reduce Motion, freeze the continuously moving phase while keeping the static shape and any real amplitude response. Do not animate the glass material itself.
9. Stop the iOS frame driver when voice search is inactive or the view is off-window. The Android phase coroutine exists only while this voice-search composable is present.

## Platform implementation

- Android: Compose Canvas paths reused between draws; phase and microphone envelope use composition-scoped Animatable values; 52 ms attack / 180 ms release; no new dependency.
- iOS: native UIKit/Core Graphics drawing with a 30 fps CADisplayLink preferredFrameRateRange only while active/visible and Reduce Motion disabled; 50 ms attack / 185 ms release; no extra layer per particle or per frame.
- Both renderers use matching strand count, amplitude/envelope maths, centre weighting, colour family and particle density. The selected Nuvio accent participates in the strand palette as well as the baseline highlight.

## Unchanged constraints

- Waveform stays inside the floating navigation bar.
- Existing Liquid Glass surface, sizing, placement, bounce and tab transitions remain unchanged.
- Voice Search stays off by default; local-only speech-recognition privacy rules are unchanged.
- No recording, audio upload, transcript persistence, analytics, or background microphone work.
- Reduce Motion and screen-reader status/cancel affordances remain supported.

## Verification boundary

The user asked to defer builds and tests until the feature is fully implemented. This visual pass is source-only: no build, test, benchmark, device run, or CI workflow is to be started without explicit authorisation.
