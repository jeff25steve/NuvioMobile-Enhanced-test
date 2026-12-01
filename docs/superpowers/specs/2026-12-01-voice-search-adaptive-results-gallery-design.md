# Voice Search Adaptive Results Gallery — Design

## Intent
Make voice-search choices feel like a first-class media discovery surface on tablets and landscape layouts while preserving a focused single-column experience on phones.

## User-visible changes
- The chooser can expand to a wider, centered gallery on large screens.
- Result cards automatically reflow into as many columns as fit at a 360dp minimum cell width; phones remain single-column.
- Poster artwork is larger and the title-logo area gets more room, while IMDb rating and media/year metadata remain visible.
- Loading skeletons use the same grid geometry as real results to avoid layout jumps.
- Filter changes reset the grid to the first result.
- Existing poster-first loading priority, official-title-logo preference, provider-label omission, and incremental connected-source results remain intact.

## Constraints
- Keep the implementation in commonMain; no Android-only adaptive APIs.
- Do not change recognition, transcript matching, candidate ranking, metadata lookup, or result selection.
- Keep stable candidate identity keys and content types.
- No dependency changes.
- No build, test, benchmark, or CI execution without explicit authorization.

## Technical decision
Use Compose Foundation's common lazy-grid APIs with GridCells.Adaptive(minSize = 360.dp). Expand the sheet's maximum width to 920dp, allowing two comfortable columns on wider devices while keeping a single column on typical phones. Keep each card's horizontal poster-and-details composition so existing content hierarchy and artwork loading behavior are preserved.
