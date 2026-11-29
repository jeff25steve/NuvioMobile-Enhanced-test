# Voice Search Waveform — Visual Behaviour Specification

**Date:** 2026-11-29  
**Target branch:** main-build-testing  
**Status:** Implemented in source; pending authorised validation

## 1. Scope and layout lock

The user supplied two video references specifically for how the waveform performs. They do not authorise any layout or placement changes.

- Keep the waveform inside the existing floating navigation bar.
- Keep its existing alignment, footprint, pill dimensions, touch target, collapse/expand behaviour and surrounding navigation layout.
- Keep the existing Liquid Glass surface, backdrop, material, clipping and geometry. Do not fade, replace, recreate or enlarge the glass container.
- Preserve the ordinary Search tap and existing long-press activation.
- Preserve tap-to-cancel, VoiceOver cancellation and phase-specific accessibility descriptions.

## 2. Visual language from the references

### Reference A — blue/violet interference wave

- A very thin horizontal luminous baseline.
- Several intertwined, smooth, sine-like strands.
- Blue and violet light with a restrained bloom around the strands.
- The wave swells into a compact central energy shape when speech is present.
- During pauses it relaxes toward a nearly flat, quiet trace.

### Reference B — colourful Siri-like particle wave

- A thin horizontal energy line with a brighter centre.
- Cyan, blue, violet, pink and small warm-coloured accents.
- Sparse particles flicker/gather close to the active wave.
- The wave becomes more energetic with spoken input, then settles between phrases.
- The particle field supports the signal; it must not become visual noise or a separate animation.

## 3. Motion and audio mapping

- The visual amplitude is driven by the platform's live microphone level only. No synthetic always-moving equalizer loop.
- Apply a square-root response to make quieter speech perceptible without turning silence into a large wave.
- Five smooth, phase-shifted strands share a tapered envelope that reaches the centre line at both ends.
- A persistent fine energy line provides a visual anchor at very low levels.
- The particle field remains sparse and gathers around the live signal.
- Smooth incoming audio changes over a short interval; it should feel fluid but must not lag behind syllables.
- When the input falls quiet, the wave settles rather than continuing to perform an unrelated idle animation.

## 4. Colour and rendering

- Cyan/blue/violet/pink strands, with a brighter Nuvio-accent central energy line.
- Subtle soft bloom behind crisp, hairline paths.
- Keep contrast against both light and dark content; do not use a broad opaque panel behind the wave.
- No rounded equalizer bars and no large orb.

## 5. Accessibility and performance

- Respect Reduce Motion: remove path-morph/phase movement and use a restrained, honest audio-level trace.
- Keep the existing state-specific voice-search description and cancellation action available to assistive technology; do not expose individual strands or particles as separate elements.
- Keep audio-level updates isolated to the waveform leaf.
- No audio, waveform samples, transcript or partial recognition data are persisted or sent to connected sources.
- Do not add dependencies, continuous background animation or idle microphone work.

## 6. Source-derived verification boundary

The reference videos were inspected frame-by-frame. The implementation source has been updated on Android and iOS. Common geometry tests have been authored but not executed. No build, test, benchmark, device run or CI workflow has been started. Runtime fidelity, frame pacing, colour appearance and accessibility behaviour remain pending the user's authorised validation pass.
