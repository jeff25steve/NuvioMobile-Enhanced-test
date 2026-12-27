# Progressive Library calendar episode hydration — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Publish exact per-series episode calendar events as each metadata lookup finishes instead of waiting for the slowest series.

**Architecture:** Add a common structured worker Flow capped at four concurrent lookups. Keep a single collector responsible for converting results and merging each successful series into the current calendar state; the existing full aggregate remains authoritative for readiness and persistence.

**Tech Stack:** Kotlin Multiplatform, kotlinx.coroutines 1.11.0 (Channel, Flow, channelFlow, structured concurrency), kotlinx.serialization/storage untouched.

**Spec:** `docs/superpowers/specs/2026-12-20-library-calendar-progressive-series.md`

## Global Constraints

- Target branch is `main-build-testing`; no edits to `enhanced`.
- Preserve the existing maximum of four active series metadata fetches.
- Preserve `PlaybackActivity.awaitIdle()`, `MetaDetailsRepository.fetch`, `useCache` selection, cancellation, failure isolation and retry behavior.
- Do not change provider contracts, request count, target limits, cache format, UI, public APIs, dependencies or iOS code.
- Keep all workers structured under the existing warm/month job; no app-global worker scope.
- Do not claim a measurable performance gain without physical-device profiling.

## Review Focus

- **Slow first series / fast second series:** the fast series must publish before the slow lookup completes. Test: `fastSeriesPublishesBeforeSlowSiblingCompletes`.
- **Concurrency oversubscription:** active fetch count must never exceed four and the next queued series must start when a slot is freed. Test: `seriesFetchesStayWithinConfiguredConcurrency`.
- **One provider failure:** a failure must be reported for that series without cancelling healthy work. Test: `oneSeriesFailureDoesNotBlockHealthySeries`.
- **Warm/month cancellation:** cancelling the collector must cancel every active/queued child. Test: `cancellingCalendarCollectorCancelsSeriesFetches`.
- **Stale data replacement:** successful outcomes replace only that series' episode events for the requested months; failed outcomes preserve old data and unrelated series/months. Tests: `successfulSeriesReplacesOnlyItsTargetMonths`, `failedSeriesKeepsPreviousEvents`.
- **Successful lookup with no dated episodes:** clear stale same-series episode rows but retain the item fallback. Test: `successfulEmptySeriesKeepsItemFallback`.

---

### Task 1: Add a bounded progressive series-fetch Flow

**Files:**
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryReleaseCalendarFetch.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryReleaseCalendarProgressTest.kt`

**Interface:**
- Produce: `internal fun <T, R> libraryCalendarSeriesFetchResults(items: List<T>, maxConcurrent: Int, fetch: suspend (T) -> R): Flow<Pair<T, Result<R>>>`
- Results are associated with their original request item and emitted in completion order.
- Use a bounded input queue and at most `min(maxConcurrent, items.size)` structured child workers.
- Rethrow `CancellationException`; wrap other `Throwable` failures in `Result.failure`, matching the current per-series failure isolation.

- [ ] **Step 1: Write the failing concurrency/streaming tests.** Include the four test names in Review Focus. Hold a slow and fast request with `CompletableDeferred`; assert fast arrives while slow is still incomplete.
- [ ] **Step 2: Run the targeted common test in exact-head Android host CI to verify the expected missing-helper/compiler failure.** No production code is present yet.
- [ ] **Step 3: Implement the worker Flow with `Channel`, `channelFlow` and structured child `launch` workers.**
- [ ] **Step 4: Re-run the targeted test path in Android host CI and verify all scheduler tests pass.**
- [ ] **Step 5: Review queue closure, empty input, zero concurrency validation, ordinary errors and collector cancellation.**

### Task 2: Make per-series calendar outcomes mergeable and test their semantics

**Files:**
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryReleaseCalendarProgress.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryReleaseCalendar.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryReleaseCalendarProgressTest.kt`

**Interface:**
- Produce: `internal data class LibraryCalendarSeriesProgress(val item: LibraryItem, val events: List<LibraryCalendarEvent>?)`
- Produce: `internal fun mergeLibraryCalendarSeriesProgress(currentEvents: List<LibraryCalendarEvent>, progress: LibraryCalendarSeriesProgress, targetMonthKeys: Set<String>): List<LibraryCalendarEvent>`
- `events == null` denotes a failed lookup and retains the current event list.
- A non-null empty list denotes a successful lookup without dated episode events: remove stale episode events for that series in target months but keep its item-level fallback.
- A non-empty list replaces same-series episode events only in target months, preserves other series/months, and removes fallback rows superseded by episode events.

- [ ] **Step 1: Add the three merge behavior tests before implementation.**
- [ ] **Step 2: Verify they fail because the progress model/merge function is absent.**
- [ ] **Step 3: Implement the progress model and merge helper in the focused file.**
- [ ] **Step 4: Run the targeted merge tests and verify failure retention, month isolation and successful-empty behavior.**

### Task 3: Stream episode metadata into the initial calendar warm

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryReleaseCalendar.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryReleaseCalendarProgressTest.kt`

**Interface changes:**
- `buildLibraryEpisodeCalendarEvents(..., onSeriesProgress: (LibraryCalendarSeriesProgress) -> Unit = {})`
- `buildLibraryReleaseCalendarEvents(..., onSeriesProgress: (LibraryCalendarSeriesProgress) -> Unit = {})`
- The builder must still return its complete `LibraryCalendarBuildResult` with deterministic final events and failed-series keys.

- [ ] **Step 1: Replace the `async { ... }` / `awaitAll()` barrier with `libraryCalendarSeriesFetchResults`.**
- [ ] **Step 2: Convert each successful series result immediately; add its events and invoke the progress callback from the single collector.**
- [ ] **Step 3: In `runWarm`, merge successful outcomes into the current StateFlow as they arrive. Publish the first success immediately; batch subsequent successes in groups of four and flush any remainder before returning the final aggregate.**
- [ ] **Step 4: Keep final cache-ready state, failed-series tracking, retry scheduling and persistence unchanged.**

### Task 4: Stream lazy month loads and run exact-head verification

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryReleaseCalendar.kt`

- [ ] **Step 1: Wire the same progress callback into `ensureMonth`; append/merge per-series results while keeping the month absent from `loadedMonthKeys` until the existing completion path finishes.**
- [ ] **Step 2: Verify cancelled month/warm jobs cannot publish after generation/cache-key changes.**
- [ ] **Step 3: Review the complete diff against the spec and current `main-build-testing` base.**
- [ ] **Step 4: Run exact-head Android Startup Benchmark Contract / Android host regression, PR Full Debug and other repository-required PR checks.**
- [ ] **Step 5: Inspect all failed logs and fix only attributable failures; no merge until independent review and required exact-head gates pass.**

