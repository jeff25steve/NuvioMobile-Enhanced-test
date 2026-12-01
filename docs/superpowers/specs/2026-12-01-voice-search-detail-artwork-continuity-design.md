# Voice Search to Detail Artwork Continuity

**Date:** 2026-12-01

## Intent
When a person selects a voice-search result, the poster should remain visible while the detail provider resolves full metadata. The first detail artwork should crossfade over the poster already on screen, avoiding a blank interval or a second unrelated loading state.

## Existing architecture
- Voice search ranks local candidates and presents a chooser with poster fallback URLs.
- The poster-to-detail transition captures the actual displayed poster through posterCardClickable and PosterNavigationState.
- VoiceSearchNavigationTarget carries media identity and provider pin, but not the title/artwork already available in the chooser.
- MetaDetailsScreen shows a centered loading indicator until metadata arrives; mobile and tablet detail heroes then load their own backdrop independently.

## Design
- Carry the selected title and exact displayed artwork URL through VoiceSearchNavigationTarget and DetailRoute as optional initial display data.
- Validate the selected artwork URL against the candidate's declared primary/fallback artwork URLs.
- While metadata is loading, show the selected artwork as a full-bleed, darkened loading surface with the title and existing progress indicator.
- Once metadata arrives, keep the initial artwork underneath the mobile or tablet detail hero backdrop and crossfade it out as destination artwork is revealed.
- If the destination backdrop fails, retain the initial artwork rather than fading to an empty surface.
- Keep the fallback optional; non-voice-search detail routes preserve existing behavior.

## Constraints and non-goals
- No network calls, metadata lookups, or new dependencies.
- Initial artwork is presentation-only; it does not replace canonical metadata, posters, logos, or provider selection.
- Do not change detail loading, retry, caching, or navigation timing.
- Keep the transition cancellable through existing navigation/back-stack behavior.
- Support mobile and tablet detail hero backgrounds.
