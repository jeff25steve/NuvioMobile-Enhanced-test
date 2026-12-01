# Apple-Guided Voice Search Results Surface

**Date:** 2026-12-01

## Intent

Make the voice-search chooser feel like a deliberate, native-quality media discovery surface. Improve visual hierarchy and scanning without changing search behaviour or making Nuvio look like a literal copy of another product.

## Apple guidance applied

- **Search fields:** Start with a broad scope, make category filters clear, prioritise results, and keep the query context visible.
  - https://developer.apple.com/design/human-interface-guidelines/search-fields/
- **Accessibility:** Use familiar controls, maintain perceivable contrast, and make the interface understandable through assistive technologies rather than colour alone.
  - https://developer.apple.com/design/human-interface-guidelines/accessibility/
- **Layout:** Order content by importance, align related information, and use restrained grouping and progressive disclosure.
  - https://developer.apple.com/design/human-interface-guidelines/layout/
- **2026 search guidance:** Distinguish the user's query from suggestions, keep results central, and use an intentional empty state that does not leave a blank screen.
  - https://developer.apple.com/videos/play/wwdc2026/292/

## Design decisions

- Keep the recognised phrase visible in a distinct query-context surface above the results.
- Show the count for the active filter, while each scope control retains its own count.
- Keep All as the default broad scope; preserve Movies and TV as accessible radio-style scope controls.
- Give the poster and title the strongest visual weight. Increase portrait artwork and title hierarchy while keeping release year, media type, and only valid IMDb ratings secondary.
- Use a dedicated search-icon empty state and retain the translated no-results message.
- Keep loading status visually distinct from the result cards. Initial skeletons and streamed continuation skeletons retain the same adaptive grid geometry.
- Keep the live recognised phrase visible while local and connected-source matching continues; show the current voice-search phase as secondary context rather than replacing the query with a generic progress message.
- Give the active search surface an explicit, accessible cancel action and a clear phase label, with error styling that does not obscure the recognised query.
- Avoid decorative motion that could distract or conflict with reduced-motion preferences; use the existing sheet and platform transitions.
- Keep the existing Nuvio modal-sheet bridge, including its iOS native sheet behavior.

## Preserved behaviour

- No changes to speech recognition, transcript matching, candidate ranking, metadata lookup, provider lookup, or result selection.
- No provider/source names in the presentation.
- Preserve stable candidate identity keys and content types.
- Preserve poster-first loading, artwork fallback ordering, and the official title-logo preference.
- Preserve incremental connected-source results and filter scroll reset.
- No new dependencies or platform-specific code in commonMain.


## Ranked result hierarchy

- Keep the existing ranked result order and score calculation unchanged.
- Give only the first result in the currently selected scope a full-line featured card, with a larger poster, stronger but restrained accent border, and a localized “Closest match” label.
- Place the remaining choices under a localized “More matches” heading in the existing adaptive grid.
- The closest-match label describes relative ordering from the existing descending matcher score. Never expose the raw score as a confidence percentage or imply calibrated probability.
- Apply the emphasis after filtering so the first result in All, Movies, or TV is always the highest-ranked result in that visible scope.
- Preserve stable candidate identity keys, poster-first loading, artwork fallback order, IMDb/year metadata, official-title-logo preference, hidden provider names, and the existing selection callback.


## Motion and transition refinement

- Keep the existing iOS native page sheet and Android Material 3 modal sheet as the presentation layer; do not stack a second custom sheet animation on top.
- Use brief, low-bounce spring placement and keyed lazy-grid fade transitions for result insertion, removal, and reordering.
- Animate filter selection with restrained colour transitions, and scroll the result grid smoothly back to the top when a scope changes.
- Keep the query/header anchored while loading status enters and exits with a short fade and restrained height transition.
- Crossfade between initial loading, results, and empty states rather than sliding or scaling the entire content surface.
- Smooth the featured-card-to-alternative visual change in place without changing candidate identity or poster request priority.
- Respect the existing platform Reduce Motion setting: replace spatial placement/scrolling and card resizing with brief fades or immediate layout changes, while keeping state changes perceivable.
- Keep all transitions interruptible; no animation may delay result selection or sheet dismissal.
