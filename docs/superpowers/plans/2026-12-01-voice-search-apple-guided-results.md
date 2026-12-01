# Apple-Guided Voice Search Results Surface Implementation Plan

> **For agentic workers:** Follow the project's Superpowers engineering rules. Implement this as one cohesive change and one commit.

**Goal:** Give the voice-search results chooser a clearer, more polished Apple-guided hierarchy while preserving all search and selection behaviour.

**Architecture:** Keep the chooser in commonMain and reuse the existing Nuvio modal-sheet bridge, adaptive lazy grid, Coil artwork requests, title-logo preference, and localized strings. Extract the primary content-state decision into a small pure helper so results/loading/empty precedence is covered by focused common tests.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, Material3 1.13.0-rc01, Coil 3.6.3.

**Spec:** docs/superpowers/specs/2026-12-01-voice-search-apple-guided-results-design.md

## Global Constraints

- Keep all UI in commonMain; no Android-only adaptive APIs.
- Do not change speech recognition, transcript matching, ranking, provider lookup, metadata lookup, or selection.
- Preserve poster-first loading, artwork fallback ordering, stable candidate keys, and the official title-logo preference.
- No dependency changes.
- No builds, benchmarks, emulator runs, or CI in this task.

## Review Focus

- Results remain visible while connected sources are still loading.
- Initial loading appears only before the first matching result arrives.
- The floating voice-search status card keeps the recognised phrase visible during local/connected search and exposes an accessible cancel action.
- The empty state appears only after both local and connected searches finish.
- Poster and skeleton geometry remain identical to prevent layout shifts.
- Narrow phone widths retain one column and readable metadata; wider screens use the existing adaptive grid.
- The selected filter remains exposed as a selected radio-style control to accessibility services.

---

### Task 1: Model chooser content precedence

**Files:**
- Create: composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchChoicePresentation.kt
- Create: composeApp/src/commonTest/kotlin/com/nuvio/app/VoiceSearchChoicePresentationTest.kt

- [x] Add a pure Results / InitialLoading / Empty state resolver.
- [x] Cover results-during-streaming, local initial loading, connected initial loading, and completed empty search.

### Task 2: Refresh the shared results surface

**Files:**
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchChoiceDialog.kt

- [x] Separate the recognised phrase into a clearly grouped query-context surface.
- [x] Make the header count follow the active filter.
- [x] Refine scope controls, status surface, and the search empty state.
- [x] Increase poster/title prominence and keep skeleton geometry identical.
- [x] Preserve stable grid keys, adaptive layout, IMDb/year metadata, poster-first loading, and official title logos.

### Task 3: Keep live query context through search handoff

**Files:**
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/MainTabsDestination.kt
- Create: composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchStatusPresentation.kt
- Create: composeApp/src/commonTest/kotlin/com/nuvio/app/VoiceSearchStatusPresentationTest.kt

- [x] Preserve the recognised phrase as the primary text while search-phase feedback remains secondary.
- [x] Give the floating status surface a visible, accessible cancel action and phase label.
- [x] Restore the missing shared `Row` import that caused both Android and iOS compilation to fail.

### Task 4: Verify

- [x] Run focused standalone Kotlin compiler harnesses for the pure chooser and status-content resolvers.
- [ ] Run the Compose Multiplatform common test task when a local checkout/build environment is available.
- [ ] Verify Android and iOS presentation when device builds are authorised.


### Task 5: Feature the highest-ranked result

**Files:**
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchChoiceDialog.kt
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchChoicePresentation.kt
- Modify: composeApp/src/commonMain/composeResources/values/strings.xml
- Test: composeApp/src/commonTest/kotlin/com/nuvio/app/VoiceSearchChoicePresentationTest.kt

- [x] Add a pure presentation resolver distinguishing the first ranked result from alternatives.
- [x] Make the first filtered result span the full adaptive grid width.
- [x] Give the first result a larger poster, stronger accent treatment, and localized “Closest match” label.
- [x] Add a “More matches” heading before the remaining alternatives.
- [x] Preserve stable keys and do not display uncalibrated matcher scores as percentages.


### Task 6: Apple-guided motion and transitions

**Files:**
- Create: composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchMotion.kt
- Create: composeApp/src/commonTest/kotlin/com/nuvio/app/VoiceSearchMotionTest.kt
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/VoiceSearchChoiceDialog.kt

- [x] Define one tested motion profile for normal and Reduce Motion settings.
- [x] Use keyed lazy-grid fades and restrained spring placement for result changes.
- [x] Animate scope selection colours and return-to-top scrolling without delaying selection.
- [x] Fade/resize the connected-search status and crossfade loading/results/empty states.
- [x] Smooth featured-card size and colour changes; snap spatial changes under Reduce Motion.
- [ ] Run the common tests and platform builds when authorised; do not start CI in this task.
