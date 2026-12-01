# Voice Search Adaptive Results Gallery Implementation Plan

> **For agentic workers:** Follow the project's Superpowers engineering rules. Implement this as one cohesive change and one commit.

**Goal:** Give voice-search result selection a responsive, poster-forward gallery on wider devices without compromising the phone layout.

**Architecture:** Replace the result and loading LazyColumns with one adaptive LazyVerticalGrid configuration. Keep candidate rows stateless apart from their existing per-item artwork state, retain stable keys/content types, and widen the sheet only enough to support two comfortable cards.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, Compose Foundation and Material3 1.13.0-rc01.

**Spec:** docs/superpowers/specs/2026-12-01-voice-search-adaptive-results-gallery-design.md

## Global Constraints
- Shared commonMain implementation only; no platform-specific adaptive dependencies.
- No recognition, matching, ranking, provider, metadata, or selection behavior changes.
- Preserve poster-first loading and the existing official title-logo setting.
- No dependency changes.
- No builds, tests, benchmarks, or CI without explicit authorization.

## Review Focus
- Typical phone widths must resolve to one column.
- Wide layouts must fit multiple cards without compressing poster or metadata.
- Loading skeletons must use the same grid dimensions and spacing as result cards.
- Stable identity keys must remain attached to candidates as streamed results are appended.
- Changing All/Movies/TV filters must return the gallery to its first item.

---

### Task 1: Convert the chooser to an adaptive media gallery

**Files:**
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchChoiceDialog.kt
- Create: docs/superpowers/specs/2026-12-01-voice-search-adaptive-results-gallery-design.md
- Create: docs/superpowers/plans/2026-12-01-voice-search-adaptive-results-gallery.md

- [x] Replace list imports/state with common lazy-grid APIs.
- [x] Use GridCells.Adaptive(minSize = 360.dp) for results and skeletons.
- [x] Expand the sheet max width to 920dp and increase poster/title-logo presentation size.
- [x] Preserve stable item keys, content types, incremental skeleton behavior, and filter scroll reset.
- [ ] Verify on Android and iOS when builds/device testing are authorized.
