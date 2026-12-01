# Voice Search Live Status Surface — Design

## Intent
Give live voice-search feedback a stronger visual hierarchy while retaining the existing audio-reactive waveform as the primary live visual.

## Goals
- Replace the small plain status pill with a responsive, elevated status card.
- Distinguish listening, active preparation/search, and transient error feedback.
- Animate card entry and exit without changing recognition lifecycle or matching behavior.
- Keep status text outside the floating navigation pill so it does not cover the waveform.
- Reserve additional bottom content space while the taller status card is visible.

## Non-goals
- No changes to speech recognition, transcript ranking, title matching, metadata lookup, or result selection.
- No changes to native iOS tab-bar feedback behavior.
- No new dependencies, settings, or persisted preferences.
- No build, test, benchmark, or CI execution in this change.

## Approaches
1. Replace the waveform in the navigation pill with a larger voice-search panel. Rejected because the existing waveform is already purpose-built, audio-reactive, and shared across platforms.
2. Keep the existing status label and only adjust its position. Rejected because it does not materially improve hierarchy or state clarity.
3. Add a dedicated animated status card adjacent to the existing floating pill. Selected because it gives transcript/status text a clear surface, preserves the waveform, and stays within the existing navigation overlay.

## Design decisions
- Use existing Compose Multiplatform and Material3 dependencies.
- Keep the card centered and width-bounded on phones and tablets.
- Use microphone, search, and error icon states; show a compact progress indicator during preparation, finalization, and catalogue/source searches.
- Keep bottom-navigation status above the floating bar; retain top-navigation status below the top bar to avoid the system status-bar region.
- Increase reserved bottom overlay spacing only while voice-search status is active.