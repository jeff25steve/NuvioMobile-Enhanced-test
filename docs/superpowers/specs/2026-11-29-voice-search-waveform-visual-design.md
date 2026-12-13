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
- Multiple translucent, thread-like wave strands cross and fold around the line in distinct, localized packets.
- The packets travel along the horizontal beam rather than remaining fixed in the centre; their paths remain smooth through the animation loop.
- When sound is present, each packet becomes taller, thicker and more intertwined. During pauses, the packets contract close to the line while the blue edge glow remains.
- The brightest energy is concentrated in the central braid, with a subtle refracted/light-trail quality.

### Reference 2 — spectral particle wave

- A compact, horizontal wave made from a thin luminous band.
- Cyan, blue, violet and pink dominate, with occasional warmer glints.
- A dense but restrained field of fine points follows the horizontal energy surface, with several depth rows, cyan/blue/violet/pink highlights and occasional warmer glints.
- The particle surface moves with the audio-reactive shape rather than forming unrelated dots. Energy rises and spreads when speech is active, then gathers back toward a low horizontal line.
- The effect remains a narrow visual accent rather than a full-screen visualiser.

## Combined Nuvio direction

Synthesize the two references into one original compact rendering:

1. Keep the existing navigation-pill geometry unchanged. The waveform spans the full usable inner width of the existing glass pill. Its drawing height is at most 30 dp/pt and contracts vertically with the actual compact presentation; it never changes the pill's geometry.
2. Keep a thin electric-blue horizontal filament as the resting visual anchor.
3. Draw four translucent, closed ribbon surfaces that braid through three localized packets travelling along the centre filament. Each has a shaded body, a bright specular upper rim, a dark lower contour, a soft local bloom and a subtly different depth lane. Use a mostly cool palette (Nuvio accent, cyan, blue-violet and soft magenta), with restrained highlights rather than a full saturated rainbow.
4. Add a deterministic 137-point particle veil across the broader beam, with seven subtle vertical depth rows, audio-responsive vertical spread, restrained shimmer and a few warm-gold glints. The points follow the ribbon centre-lines while keeping the overall field narrow and contained inside the glass/backdrop.
5. Drive wave amplitude and particle spread from the recogniser's *actual microphone amplitude envelope*. A smooth periodic phase moves the three packet centres along the filament and gives the strands their flowing/intertwined shape; it is not an FFT or frequency analyser and must never be described as one.
6. Apply perceptual gain so quiet speech remains visible. Use fast attack and slower release to avoid jitter and preserve natural pauses.
7. While audio is quiet, let the ribbon thickness and vertical separation collapse toward the centre filament. On speech, raise and widen the ribbons, increase surface brightness and reveal more of the particle field while keeping the visual contained inside the existing navigation pill. Never run a loud canned equaliser animation that implies sound when the microphone is quiet.
8. Under Reduce Motion, freeze the continuously moving phase while keeping the static shape and any real amplitude response. Do not animate the glass material itself.
9. Stop the iOS frame driver when voice search is inactive or the view is off-window. The Android phase coroutine exists only while this voice-search composable is present.

## Platform implementation

- Android: Compose Canvas reuses eight local depth-bucket path sets, sample buffers, vertical gradient brushes and Stroke styles. The visual sample count scales from 32 to 96 with the measured navigation presentation height. The beam spans the full inner pill width in both states; only its vertical envelope and geometry detail contract as the bar compacts. Phase and the 50 ms attack / 185 ms release follower are sampled from the latest thread-safe StateFlow value on the frame clock, avoiding a Compose recomposition for every microphone callback. Compact presentation targets 30 Hz; expanded presentation may request 60 Hz. No new dependency.
- iOS: native UIKit/Core Graphics drawing with reusable UIBezierPath geometry, cached CGGradient surfaces, static particle placement tables and the same eight local depth buckets as Android. Sample count adapts from 32 to 96 and active particles from 36 to 137 using the actual waveform bounds. Its view spans the full usable inner capsule width, with a maximum 30 pt height that contracts for narrower compact capsules. Keep a CADisplayLink only while active/in-window and Reduce Motion disabled; prefer 30 Hz in compact geometry and 60 Hz in expanded geometry, with the system free to select a lower rate. Keep 50 ms attack / 185 ms release.
- Both renderers use matching strand count, wrapped three-packet spacing, normalized centreline/thickness/local-depth equations, eight depth buckets, packet/particle envelopes, particle positions and row offsets, colour family and presentation-scaled particle count. Android raw PCM (when provided by the recognizer) and iOS use the same -60 to -15 dBFS visual normalisation; Android recognizer-meter values remain a documented fallback when PCM callbacks are unavailable. Native UIKit stroke widths and particle radii are converted from equivalent Canvas pixels using the current display scale, preserving visual weight on Retina screens. The selected Nuvio accent participates in the first ribbon and the central filament. The dimensional treatment is a lightweight 2.5D projected ribbon surface, not a general-purpose 3D scene or frequency visualizer.

## Responsive expanded/compact presentation

The navigation bar remains the source of truth for presentation. Do not add an independent expansion state to Voice Search.

- Compose passes the same animated `trackHeight` ratio used by the actual floating pill, normalized by that layout's expanded height: 52 dp for inline labels, 56 dp for compact-size layout, and 64 dp for the standard bar. The waveform's expanded visual scale is 1.0; compact scale follows the actual height ratio.
- The waveform fills the full inner track width and uses a maximum 30 dp/pt drawing height, reduced vertically in compact mode. Its semantic/cancel surface remains separate from the parent pill's full-width hit target; the glass surface, tab selection, spring/bounce and touch ownership are unchanged.
- Compose uses a reusable 97-point maximum geometry buffer. Each frame samples 32–96 segments and draws 36–137 particles according to the presentation scale; the fixed 137-particle source table is sparsely sampled so compact mode remains evenly distributed.
- Compose chooses its frame target from the existing navigation label-visibility animation (`labelFraction >= 0.5` means expanded); it does not create a second expansion flag. The renderer samples `StateFlow.value` at its own frame cadence. StateFlow is thread-safe and conflated; intermediate microphone callbacks are intentionally not sent as separate Compose state/recomposition events.
- Compact presentation targets 30 Hz; expanded presentation requests up to 60 Hz. On iOS this is a best-effort `CADisplayLink` preference (30–60 Hz); the OS may choose a lower rate due to refresh capability, power, thermal state or accessibility. Reduce Motion still stops phase travel while preserving actual microphone-level response.
- iOS derives scale, 32–96 path segments and 36–137 active particles from the waveform UIView's actual bounds. The existing outer capsule's expanded/collapsed dimensions and placement are not changed; only the child waveform width/height constraints are coupled to the same state in `applyState()`.

## Unchanged constraints

- Waveform stays inside the floating navigation bar.
- Existing Liquid Glass surface, sizing, placement, bounce and tab transitions remain unchanged.
- Voice Search stays off by default; local-only speech-recognition privacy rules are unchanged.
- No recording, audio upload, transcript persistence, analytics, or background microphone work.
- Reduce Motion and screen-reader status/cancel affordances remain supported.

## Travelling packet and particle constraints

- Keep three spatially separated packet centres moving at constant speed on a wrapped horizontal track with 120-degree circular spacing. Start the wrapped phase at 1/6 cycle so the initial centres are 1/6, 1/2 and 5/6 of the beam; this keeps the first visible frame balanced around the pill centre instead of hiding one packet under the edge taper. Their Gaussian envelopes taper to zero at both physical edges, concealing the wrap without two packets colliding.
- Keep the persistent blue filament visible between packets; the ribbon envelope must return to the filament at both physical ends of the drawing area.
- The particle veil uses its own broader horizontal envelope so it can echo the full beam of reference 2 while the brighter braided ribbons remain localized into packets.
- Particle coordinates and strand/sample/row mappings are deterministic and cached. Draw 36–137 active points from the same 137-point source table according to available drawing space. No particle history is stored and no audio-derived signal leaves the device.

## Dimensional rendering constraints

- Use closed filled ribbon paths with normals derived from the sampled centreline so apparent width remains stable as ribbons fold.
- Use an upper specular contour and a darker lower contour to make the surface readable against the Liquid Glass pill.
- Resolve ribbon order locally in eight back-to-front depth buckets across 32–96 sampled segments, allowing over/under relationships to change at individual crossings without a separate 3D engine.
- Keep the particle field deterministic and attached to the sampled ribbons; do not spawn or retain microphone-derived particle histories.
- Prefer local path fills and cached gradients over a full-view per-pixel shader pass. No new dependency or MetalKit/RuntimeShader requirement is introduced.

## Verification boundary

The user asked to defer builds and tests until the feature is fully implemented. This visual pass is source-only: no build, test, benchmark, device run, or CI workflow is to be started without explicit authorisation. Geometry tests are updated for ribbon thickness, speech response, edge taper, strand separation, input clamping, phase periodicity, three travelling packet locations, movement of the packets, broad particle coverage and parity between point geometry and preallocated sample buffers. They remain unexecuted until authorised.


## Rendering references consulted

- Jetpack Compose gradient brush documentation: https://developer.android.com/develop/ui/compose/graphics/draw/brush
- Android AGSL documentation (considered; the small local path surface did not need a whole-layer per-pixel shader): https://developer.android.com/develop/ui/views/graphics/agsl/using-agsl
- Apple WWDC26 — Compose advanced graphics effects with SwiftUI: https://developer.apple.com/videos/play/wwdc2026/322/
- UIKit trait display scale, used to normalise native point-based strokes to Android Canvas pixel weight: https://developer.apple.com/documentation/uikit/uitraitcollection/displayscale
- UIBezierPath Core Graphics path lifecycle: https://developer.apple.com/documentation/uikit/uibezierpath/cgpath
- Android SpeechRecognizer PCM callback contract and RMS meter: https://developer.android.com/reference/android/speech/RecognitionListener
- Apple Accelerate full-buffer RMS measurement: https://developer.apple.com/documentation/accelerate/vdsp_rmsqv
- Compose frame-clock synchronisation: https://developer.android.com/reference/kotlin/androidx/compose/runtime/MonotonicFrameClock
