# Voice Search Poster-to-Detail Handoff

**Date:** 2026-12-01

## Intent

Make selecting a voice-search result feel continuous with the destination detail page. The poster that the user taps should travel into the detail screen using Nuvio's existing poster-navigation transition, reducing the abruptness of the chooser-to-detail change.

## Existing architecture

- `MainAppContent` owns `PosterNavigationState` and provides `LocalPosterClickAnchor` when the local poster transition is enabled.
- `PosterNavigationState.navigate` accepts a recent, liftable `PosterZoomAnchor` when navigating to a `DetailRoute`.
- `posterNavigationEntry` and `PosterNavigationArtwork` perform the existing poster-to-detail motion and defer destination content until the poster handoff reaches its reveal point.
- `Modifier.posterCardClickable` captures the rendered poster in a `PosterLiftSource`, stashes the anchor, and invokes the click callback.

The voice-search chooser already lives inside the same navigation composition, but its result poster was a plain image inside a clickable row and did not publish an anchor.

## Design

- Attach `posterCardClickable` to the poster image container in `VoiceSearchChoiceRow`.
- Only enable the poster's navigation callback after the current poster image reports `Loaded`. This avoids animating a loading spinner or placeholder as if it were the selected artwork.
- Pass the exact displayed artwork URL and the current animated poster corner radius to the anchor.
- Keep the row's existing click target. Taps on title/metadata, unavailable artwork, or a poster that is still loading continue to navigate normally without a poster animation.
- Reuse the current `PosterNavigationState`, motion timings, sheet dismissal, route behavior, and platform fallback. Do not introduce a second animation system or new dependencies.

## Preserved behavior

- Candidate ranking, identity, filtering, metadata, source privacy, and selection callback remain unchanged.
- Poster-first loading and artwork fallback order remain unchanged.
- Official title-logo preference remains unchanged.
- When poster navigation is disabled or an external/native navigation callback is in use, the existing normal navigation path remains in effect.
- No changes to detail-page data loading or playback behavior.

## Accessibility and motion

- Keep the existing row-level button semantics and full-card click target.
- The poster's nested click uses the existing poster interaction/anchor infrastructure.
- The transition remains governed by the existing poster-transition setting and platform capability gate.
