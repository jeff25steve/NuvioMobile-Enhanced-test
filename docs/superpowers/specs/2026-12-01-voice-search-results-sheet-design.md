# Voice Search Results Sheet Design

**Date:** 2026-12-01

## Intent

Make choosing a voice-search match feel like a deliberate, polished media-browsing action rather than a small generic dialog. The results surface should be immediately recognisable, easy to scan, and consistent with Nuvio's existing cross-platform sheet and Liquid Glass infrastructure.

## Goals

- Present matches in the existing Nuvio modal-sheet system: Material modal sheet on Android and the existing native iOS page sheet where enabled.
- Expand the result surface for browsing while retaining a visible drag handle and dismissal affordance.
- Make artwork the strongest visual element, with larger portrait posters and a consistent card treatment.
- Establish a clear title hierarchy and compact metadata treatment for media type, release year, and real IMDb ratings.
- Preserve the existing official-title-logo preference, text fallback, poster-first loading, artwork fallback sequence, provider-independent presentation, live connected-source results, and All/Movies/TV filtering.
- Show a continuation skeleton when connected sources are still being searched after initial results have appeared.
- Correct the existing row-level media-type classification so aliases such as Film and TV Show display the right icon and label.

## Non-goals

- Do not change speech recognition, title matching, ranking, provider search, or navigation behavior.
- Do not display provider/source names or invent ratings.
- Do not trigger an offline speech-pack download during a second search.
- Do not alter the voice waveform or floating search surface.
- Do not add dependencies or platform-specific UI code to commonMain.

## Approaches considered

1. **Keep the centred Dialog and restyle its cards.** Lowest risk, but it retains the cramped dialog presentation and does not use Nuvio's established sheet behavior.
2. **Call Material3 ModalBottomSheet directly.** Good Android behavior, but bypasses Nuvio's native iOS page-sheet bridge and its shared sheet/glass policy.
3. **Use NuvioModalBottomSheet with an expanded shared layout (chosen).** Reuses the app's Android Material sheet and iOS native page sheet, including the existing glass integration and dismissal handling. This is the closest fit to the platform behavior already established in the project.

## Design decisions

- Use `NuvioModalBottomSheet` with the partially-expanded state disabled and `fullHeight = true`; the iOS implementation maps this to its large native sheet detent.
- Constrain content to 680dp on wider screens and use the available sheet height for the result list.
- Use 92×132dp posters, rounded bordered cards, stronger title typography, and separate media/year and IMDb metadata pills. Metadata stacks vertically so narrow phone widths do not clip the rating.
- Keep the existing logo preference and defer logo loading until poster loading settles.
- Append one matching skeleton card while connected sources are still returning results.
- Normalize media aliases before choosing the movie/TV icon and label.
- Keep provider identity internal for navigation and de-duplication only; it is not presentation content.

## Constraints

- Kotlin 2.4.21.
- Compose Multiplatform and Compose Material3 1.13.0-rc01.
- Coil 3.6.3.
- Shared implementation remains in `composeApp/src/commonMain`.
- No new dependencies.
- Builds and tests remain unrun until explicitly authorized.
