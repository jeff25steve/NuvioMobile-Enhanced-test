# Responsive Calendar Layouts Implementation Plan

> **For agentic workers:** Implement the tasks in order on the isolated PR branch. Keep each task testable and preserve the existing calendar lifecycle behavior.

**Goal:** Bring the Enhanced responsive calendar layouts into `main-build-testing` while keeping the existing calendar refresh lifecycle and improving tablet portrait selection.

**Architecture:** Add a pure layout resolver for phone portrait, compact phone landscape and wide tablet layouts. Extract the current phone calendar into a dedicated composable, add compact and wide layouts, and adapt shared calendar content components. Keep `ScreenActivityEffect` in the top-level `CalendarScreen` so target refreshes remain active only while the calendar route is visible.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, existing Nuvio calendar components. No new dependencies.

**Spec:** Repository owner's explicit request on 2026-12-09 to continue integrating the preferred Enhanced calendar into `main-build-testing`.

## Global Constraints

- Target branch: `main-build-testing`.
- Keep the calendar inside the existing Nuvio Library/navigation flow.
- Preserve calendar data, notifications, premiere handling, watch state, thumbnail and blur preferences.
- Preserve `ScreenActivityEffect` lifecycle gating for target refreshes.
- No iOS-specific navigation or Swift changes in this PR.
- No new dependencies or unrelated player changes.
- Android phones, landscape phones and tablets are the validation priority.

## Review Focus

- Phone portrait remains the existing vertically scrolling calendar.
- Phone landscape uses a compact side-by-side month/day view without clipping the month grid.
- Tablet portrait and landscape use the wide layout with a readable month panel and day list.
- Empty and loading states remain reachable in every layout.
- Month navigation, selected-day changes and entry clicks remain consistent across layouts.
- Artwork preference and blur-unwatched behavior remain consistent in rows and poster cards.
- The calendar refresh collector is stopped when the route becomes inactive.

---

### Task 1: Layout selection contract

**Files:**
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/calendar/CalendarLayoutPolicy.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/calendar/CalendarLayoutPolicyTest.kt`

**Interfaces:**
- Produces `CalendarLayoutType` with `PHONE`, `COMPACT_LANDSCAPE`, and `WIDE`.
- Produces `resolveCalendarLayout(width: Dp, height: Dp): CalendarLayoutType`.
- Use a 600.dp minimum short-side threshold for wide landscape/tablet agenda layouts. Portrait month view uses the wide split only from 840.dp width so the fixed-width day panel does not squeeze the month grid.

- [ ] Write tests for phone portrait, phone landscape, portrait tablet agenda, portrait tablet month at 800/840.dp, landscape tablet and the 599/600.dp boundary.
- [ ] Run the layout policy tests and confirm they fail because the resolver is absent.
- [ ] Implement the pure resolver.
- [ ] Run the layout policy tests and confirm they pass.

### Task 2: Shared calendar content for responsive layouts

**Files:**
- Modify: `CalendarAgendaContent.kt`
- Modify: `CalendarDays.kt`
- Modify: `CalendarEpisodeRow.kt`
- Modify: `CalendarMonthContent.kt`
- Modify: `CalendarMonthPanel.kt`
- Create: `CalendarEpisodeCard.kt`
- Modify: `CalendarDaysTest.kt`

**Interfaces:**
- Preserve existing `CalendarEntry` semantics and date-selection callbacks.
- Add a column-count option to agenda content.
- Add `MonthDays` and `DayList` reusable content functions.
- Expose artwork selection and blur helpers for both row and poster-card layouts.

- [ ] Port only the shared layout support changes from Enhanced commit `d5e0e58` and `c6e378b`.
- [ ] Keep episode thumbnail preference and blur rules unchanged; verify with common tests.
- [ ] Run calendar policy and days tests.

### Task 3: Phone, compact and wide layout surfaces

**Files:**
- Create: `CalendarPhoneLayout.kt`
- Create: `CalendarCompactLayout.kt`
- Create: `CalendarWideLayout.kt`
- Modify: `CalendarScreen.kt`

**Interfaces:**
- `CalendarScreen` selects layout using `resolveCalendarLayout(maxWidth, maxHeight)`.
- Phone layout preserves the existing collapsible month header and scroll behavior.
- Compact landscape layout uses a side-by-side month/day view and a two-column agenda.
- Wide layout uses a month/day split view and horizontal episode cards in agenda mode.

- [ ] Extract the existing phone behavior without changing its scroll/collapse semantics.
- [ ] Add compact and wide layouts from the reviewed Enhanced implementation.
- [ ] Preserve `ScreenActivityEffect` and invoke `CalendarRepository.refreshOnTargetChanges()` only while the route is active.
- [ ] Use wide layout for landscape tablets and tablet agenda; use the portrait month split only when width is at least 840.dp.
- [ ] Run Android host regression tests and fullDebug build.

### Task 4: Review and visual verification

**Files:**
- No additional source files unless review finds a focused defect.

- [ ] Review the final diff against the target branch and the two Enhanced layout commits.
- [ ] Confirm no iOS Swift/navigation changes or player changes are included.
- [ ] Verify month selection, month navigation, agenda selection, loading/empty states, artwork and blur behavior.
- [ ] Capture before/after Android screenshots for phone portrait, phone landscape and tablet layouts before marking the PR ready.
