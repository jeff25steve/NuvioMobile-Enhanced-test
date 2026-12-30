# Local Adaptive Intelligence Shadow Implementation Plan

> **For agentic workers:** Follow the repository's Superpowers execution workflow. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a privacy-preserving local estimator and bounded, post-batch shadow replay for Home catalogue work without changing production scheduling.

**Architecture:** A process-local engine stores fixed-size per-class EWMA aggregates. The Home catalogue worker pool records monotonic timing/outcome observations while continuing to dispatch the existing FIFO queue at the existing concurrency. After a completed batch, a replay compares FIFO with shortest-predicted-first and a work-budget-guarded candidate using measured durations.

**Tech Stack:** Kotlin Multiplatform 2.5.0, kotlinx.coroutines 1.11.0, kotlin.test; existing dependencies only.

**Spec:** `docs/superpowers/specs/2026-12-21-local-adaptive-intelligence-shadow-design.md`

## Global Constraints
- Local process memory only; no persistence, cloud AI, network calls or external telemetry.
- The engine accepts only `HOME_CATALOG_MOVIE`, `HOME_CATALOG_SERIES` and `HOME_CATALOG_OTHER`.
- Never retain titles, URLs, addon/profile/account identifiers, tokens, request objects or raw event histories.
- Clamp queue wait and execution durations to 120,000 ms; cap one shadow replay at 128 tasks.
- Preserve FIFO dispatch, the existing worker count, cancellation propagation, 30-second per-request timeout and progressive result publication.
- Candidate ordering and the overtake guard are replay-only; neither can select or reprioritise production requests.
- No new dependencies, UI/settings changes, playback changes or iOS-specific changes.

## Review Focus
- Fast provider failures must not train a falsely short duration estimate.
- Parent cancellation must be recorded on the injected intelligence instance and then rethrown.
- A self-cancelled request must not silently kill a worker and stall later requests.
- Batches larger than 128 must still fetch all requests while replaying only the bounded prefix.
- Invalid worker counts, budgets, or mismatched replay arrays must be rejected before replay.
- Diagnostic failures must not change provider results or suppress subsequent requests.

---

### Task 1: Local estimator and bounded aggregates

**Files:**
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/intelligence/LocalAdaptiveIntelligence.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/core/intelligence/LocalAdaptiveIntelligenceTest.kt`

**Interfaces:**
- `LocalAdaptiveIntelligence.record(TaskObservation)`
- `LocalAdaptiveIntelligence.estimate(LocalTaskKind): TaskEstimate`
- `LocalAdaptiveIntelligence.snapshotEstimates(): EstimateSnapshot`

- [x] Use one fixed aggregate per coarse Home task class.
- [x] Track bounded sample, duration, queue-wait, failure and cancellation aggregates.
- [x] Train duration EWMA from successes and only slower-than-estimate failures; cancellations and fast failures do not train duration.
- [x] Require three duration samples before a learned estimate is used in a batch snapshot.
- [x] Clamp timing samples and bound counter growth.
- [x] Add deterministic common tests for cold start, clipping, outcome accounting and concurrent writers.

### Task 2: Bounded shadow replay

**Files:**
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/intelligence/ShadowReplay.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/core/intelligence/LocalAdaptiveIntelligenceTest.kt`

**Interfaces:**
- `replayBatch(predictedMillis, actualMillis, workerCount, maxOvertakeWorkMillis): BatchReplay`
- `LocalAdaptiveIntelligence.evaluateBatch(kinds, actualMillis, estimates, workerCount, maxOvertakeWorkMillis): BatchReplay`

- [x] Compare FIFO, stable shortest-predicted-first and guarded candidate replay.
- [x] Simulate worker availability using actual measured task durations.
- [x] Report mean flow time, maximum queue wait, maximum extra wait over FIFO and priority-ready time.
- [x] Reject mismatched or oversized replay inputs and non-positive worker counts.
- [x] Keep the replay independent of production dispatch.

### Task 3: Home catalogue instrumentation

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeCatalogFetchScheduler.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/home/HomeCatalogShadowTest.kt`
- Restore unchanged baseline regression tests: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/home/HomeCatalogFetchSchedulerTest.kt`

- [x] Measure queue wait and execution time using the monotonic time source.
- [x] Classify each request into one coarse task class.
- [x] Record success, failure and parent cancellation against the injected intelligence instance.
- [x] Record parent cancellation in a non-cancellable block, then rethrow cancellation.
- [x] Convert an inner/self-cancelled request into a request failure while preserving worker-pool progress.
- [x] Run one replay after a completed batch, using at most 128 measured requests.
- [x] Keep the normal scheduler FIFO and leave worker count/result publication unchanged.
- [x] Add integration tests for timing, classifier fallback, self-cancellation, parent cancellation, large batches and all three outcomes on an injected instance.

### Task 4: Documentation and integration review

**Files:**
- Modify: `docs/superpowers/plans/2026-12-21-local-adaptive-intelligence-shadow.md`
- Modify: `docs/superpowers/specs/2026-12-21-local-adaptive-intelligence-shadow-design.md`

- [x] Remove stale references to mid-batch rechecks, intent snapshots, dependency graphs and removed task kinds.
- [x] Explain that the bounded-overtaking calculation is only a replay parameter, not a production guarantee.
- [x] Preserve the approved scope and local-only privacy boundaries.
- [ ] Run the common/Android host test suite and Full Debug build after the owner authorises the build/CI cycle.
- [ ] Independently review the exact final commit and confirm required PR checks for that SHA before merge.

## Validation status

Claude's supplied handoff explicitly states that the replacement files were **not compiled and not tested** because no Kotlin toolchain was available. No compile/test pass is claimed by this plan. The exact final PR head must pass the repository-required common/Android host tests and Full Debug validation before merge. Physical-device performance is also unmeasured; the shadow replay alone is not evidence of a user-visible speedup.