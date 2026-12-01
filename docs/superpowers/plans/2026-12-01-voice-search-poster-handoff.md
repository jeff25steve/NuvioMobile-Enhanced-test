# Voice Search Poster-to-Detail Handoff Implementation Plan

> **For agentic workers:** Follow the project's Superpowers engineering rules. Implement this as one cohesive change and one commit.

**Goal:** Connect loaded voice-search result posters to Nuvio's existing poster-to-detail transition.

**Architecture:** Reuse `Modifier.posterCardClickable` on the poster container in `VoiceSearchChoiceRow`. The existing `LocalPosterClickAnchor`, `PosterNavigationState`, and `posterNavigationEntry` own the transition; no new animation or navigation state is introduced.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, existing Nuvio poster-navigation implementation.

**Spec:** `docs/superpowers/specs/2026-12-01-voice-search-poster-handoff-design.md`

## Global Constraints

- Modify shared `commonMain` only for the feature.
- No new dependencies or platform-specific code.
- Preserve the existing full-card click target and all voice-search selection behavior.
- Animate only a successfully loaded poster; never lift a loading placeholder.
- Reuse the current poster-transition setting and capability gates.
- Do not run builds, tests, benchmarks, or CI without authorization.

## Review Focus

- A loaded poster click publishes a liftable anchor before the detail route is pushed.
- A loading, missing, or failed poster still selects the candidate normally.
- Tapping title/metadata still uses the row-level click path.
- External/native navigation and disabled poster transitions retain the normal navigation behavior.
- The existing detail destination reveal timing and back cancellation behavior remain unchanged.

---

### Task 1: Connect the voice-search poster to the existing handoff

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchChoiceDialog.kt`

**Interfaces:**
- Consumes: `VoiceSearchArtworkLoadState`, the existing `onClick` callback, current `artworkUrl`, and `posterCornerRadius`.
- Produces: a poster-level `posterCardClickable` anchor that is consumed by the existing navigation host.

- [x] Add the existing `posterCardClickable` import.
- [x] Attach the modifier to the poster container with the current artwork URL and corner radius.
- [x] Enable the poster click callback only while artwork state is `Loaded`.
- [x] Retain the outer row click callback for all other card regions and non-loaded artwork.
- [ ] Verify on Android and iOS when builds/device testing are authorized.

### Task 2: Record the integration design

**Files:**
- Create: `docs/superpowers/specs/2026-12-01-voice-search-poster-handoff-design.md`
- Create: `docs/superpowers/plans/2026-12-01-voice-search-poster-handoff.md`

- [x] Document the existing transition architecture and the narrow integration point.
- [x] Record preserved behavior, accessibility, and fallback constraints.
