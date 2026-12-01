# Voice Search Results Sheet Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the centred voice-search chooser with a polished, adaptive Nuvio modal sheet and make result cards clearer and more responsive.

**Architecture:** Keep the chooser in commonMain and route presentation through the existing NuvioModalBottomSheet wrapper. Preserve the existing data and loading pipeline; change only the result surface, row presentation, and a small media-alias presentation helper.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, Material3 1.13.0-rc01, Coil 3.6.3.

**Spec:** `docs/superpowers/specs/2026-12-01-voice-search-results-sheet-design.md`

## Global Constraints

- Shared UI remains in commonMain; do not add platform-specific chooser implementations.
- Do not add or upgrade dependencies.
- Keep poster requests ahead of optional official title-logo requests.
- Preserve real IMDb metadata only; never show provider labels.
- Preserve live connected-source results and existing filter semantics.
- Do not alter speech recognition, title matching, or the waveform.
- Do not run builds, tests, benchmarks, or CI until the user authorizes them.

## Review Focus

- Narrow phone widths must keep the poster, title, year, and IMDb rating readable; metadata is stacked rather than forced into one row.
- Media aliases such as Film and TV Show must map to the correct movie/series presentation.
- A connected-source search with already-visible results must show only one continuation skeleton; no skeleton remains after search completion.
- Sheet dismissal must continue through the existing Nuvio wrapper and preserve native iOS presentation.
- Official title logos must remain optional and must not delay the poster request.

---

### Task 1: Pin media alias and incremental loading presentation rules

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchChoiceDialog.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/VoiceSearchChoiceFilterTest.kt`

**Interfaces:**
- Produce `isVoiceSearchMovie(mediaType: String): Boolean`.
- Produce `shouldShowVoiceSearchContinuationSkeleton(visibleChoiceCount: Int, isSearchingConnectedSources: Boolean): Boolean`.

- [ ] Add tests for Film/movie and TV Show/series classification.
- [ ] Add tests for continuation skeleton visibility with and without visible choices and active connected search.
- [ ] Implement the two pure helpers and use them from the chooser.

### Task 2: Replace the centred dialog with the Nuvio sheet

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchChoiceDialog.kt`

**Interfaces:**
- Use `NuvioModalBottomSheet(onDismissRequest, sheetState, modifier, showDragHandle, fullHeight)`.
- Use `rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))`.

- [ ] Remove the Dialog wrapper and its manual sheet-backdrop lifecycle bookkeeping.
- [ ] Render the chooser in the existing Nuvio modal sheet, expanded on Android and large-detent on iOS.
- [ ] Keep a 680dp maximum content width and a full-height weighted result list.

### Task 3: Redesign match cards and progressive loading

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchChoiceDialog.kt`

- [ ] Increase portrait poster size to 92×132dp and apply consistent rounded card surfaces and subtle borders.
- [ ] Increase title hierarchy and present media type/year and IMDb rating in separate compact pills.
- [ ] Keep poster loading and fallback order unchanged; retain the shared official-title-logo preference and text fallback.
- [ ] Match skeleton cards to the new poster/card dimensions.
- [ ] Append one skeleton card while connected sources continue searching after results are visible.
- [ ] Keep filter controls at least 46dp high and the dismissal action at least 48dp high.

### Task 4: Review the change against the design

**Files:**
- Review: all files above plus this spec and plan.

- [ ] Inspect the final source and test diff for import/API mismatches, narrow-width clipping, duplicate sheet backdrop ownership, provider-label leakage, and unintended search behavior changes.
- [ ] Record that builds/tests/CI were intentionally not run under the current user constraint.
- [ ] Commit the spec, plan, implementation, and regression tests as one cohesive UI commit.
