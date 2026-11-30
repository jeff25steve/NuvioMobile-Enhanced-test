# Voice Search Live Transcript and Artwork Chooser

## Intent
Make Nuvio voice search feel immediate, understandable and recognisable while preserving the current floating navigation geometry and on-device-first privacy model.

## Goals
- Show transient partial speech text while the recogniser is listening, inside the existing voice pill above a full-width responsive waveform.
- Keep the navigation bar's measured track, placement, expanded/compact response, Jelly motion and cancellation ownership unchanged.
- Show the chooser as soon as useful local matches exist; do not wait for every connected source.
- Stream connected-source matches into the open chooser as they arrive.
- Show recognisable landscape artwork (roughly 16:9) beside title, media type and source.
- Provide an accessible filter control for All, Movies and TV shows.
- Use the app's existing frosted Liquid Glass sheet recipe and theme tokens for a centred dialog.
- Preserve title ranking, candidate identity, explicit selection/cancel, back handling and profile/session invalidation.
- Reserve stable artwork dimensions and use Coil's constraint-aware asynchronous image loading.

## Non-goals
- No online speech recognition or upload of microphone audio/partial transcripts.
- No per-result metadata fetch just to populate artwork.
- No changes to matching thresholds, result ranking or automatic open for an unambiguous local match.
- No navigation-bar position, track height, Jelly physics or tab order redesign.
- No build, test, benchmark, simulator or CI run without explicit approval.

## Approaches
1. Keep the current AlertDialog and enrich the text rows. Rejected: the stock modal cannot achieve the consistent Liquid Glass treatment and still blocks on connected-source completion.
2. Move the chooser to a bottom sheet. Viable but changes the familiar centred selection interaction.
3. Recommended: a custom centred Nuvio dialog using the existing regular/frosted bottom-sheet glass recipe. It preserves interaction placement and supports a stable header, transcript, filter, lazy artwork list and fixed cancel action.

## Interaction
- During Listening, display the latest on-device partial transcript in the floating pill. If no words are recognised yet, show a concise listening prompt. Keep the waveform visible and audio-reactive beneath it.
- When local results are ambiguous, open the chooser immediately with those candidates and a small connected-search progress state. Merge newly returned connected matches into the same list without closing it.
- When no local match exists but connected search is enabled, open the chooser in a loading/empty state immediately, then populate it progressively. If the search completes empty, close and show the existing no-match feedback.
- Filter locally by media type; do not rerun searches or reorder the relevance score.
- Selecting a row opens the existing canonical media target and cancels further work. Cancel/back invalidates the session and all in-flight results.

## Visual and accessibility
- Use regular/frosted glass rather than clear glass for the text-heavy chooser; keep contrast high and let the list remain content, not glass.
- Provide 16:9 artwork in a stable, visible landscape thumbnail beside the title.
- Use stable lazy-list keys and a minimum 56dp result row target; make the filter and cancel controls comfortably tappable.
- Keep the header and footer fixed while results scroll.
- Respect Reduce Motion, larger text and system contrast; avoid time-based dismissal.

## Source data and performance
- Extend existing profile-scoped local title metadata with already-cached artwork URLs.
- Carry landscape poster/banner/poster URLs from connected catalog results without additional lookups.
- Request Android partial results and forward transient recognition hypotheses.
- Forward SpeechTranscriber non-final results on iOS 26 and SFSpeechRecognizer partial results on older iOS.
- Stream each connected catalog/server response as it completes; keep the existing concurrency and timeout bounds.

## Constraints
- Existing Compose Multiplatform version: 1.13.0-rc01.
- Existing Coil version: 3.6.3.
- No new runtime dependencies.
- Preserve the profile/session guard on every platform callback and asynchronous result.
