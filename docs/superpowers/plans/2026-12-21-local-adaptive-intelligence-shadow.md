# Local Adaptive Intelligence Shadow Implementation Plan

> **For agentic workers:** Use the executing-plans workflow to implement this plan task-by-task. Steps use checkbox syntax.

**Goal:** Add a privacy-preserving, bounded local learning core and shadow scheduler evaluation without changing current Home catalogue execution order or concurrency.

**Architecture:** A pure Kotlin common-code engine aggregates task-class timings into bounded online estimates, evaluates candidate ordering using urgency plus wait-age protection, and exposes only aggregate counters. The existing Home catalogue worker pool records timing observations and submits anonymous task-class descriptors for shadow comparison; it continues to execute the existing FIFO order.

**Tech Stack:** Kotlin Multiplatform 2.5.0, kotlinx.coroutines 1.11.0, kotlin.test; no new dependencies.

**Spec:** docs/superpowers/specs/2026-12-21-local-adaptive-intelligence-shadow-design.md

## Global Constraints
- Local process memory only; no persistence, cloud AI, external telemetry, or network calls.
- Never store titles, URLs, addon IDs, profile/account identifiers, tokens, or request objects in the intelligence engine.
- Bound all state and clamp untrusted timing values.
- Preserve FIFO assignment, worker count, cancellation propagation, timeouts and progressive publication.
- Candidate ordering is shadow-only and cannot affect production execution.
- No new dependencies or UI/settings changes.

## Review Focus
- Negative or extreme durations cannot poison estimates — test clamping and outlier resistance.
- Cold-start tasks remain schedulable without historical samples — test fallback estimates.
- Aged background work eventually gains priority — test starvation protection.
- Equal-priority work retains deterministic FIFO tie-breaking — test stable ordering.
- Cancellation remains cancellation and is not converted to a failure — test worker cancellation.

---

### Task 1: Pure local learning and shadow policy

**Files:**
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/intelligence/LocalAdaptiveIntelligence.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/core/intelligence/LocalAdaptiveIntelligenceTest.kt`

**Interfaces:**
- `LocalAdaptiveIntelligence.record(TaskObservation)`
- `LocalAdaptiveIntelligence.estimate(LocalTaskKind): TaskEstimate`
- `LocalAdaptiveIntelligence.compareShadow(List<ShadowTask>): ShadowComparison`

- [ ] Write tests for cold-start defaults, bounded EWMA, failure/cancellation counts, starvation protection and deterministic tie-breaking.
- [ ] Verify tests fail because the engine API is absent.
- [ ] Implement fixed-size per-kind aggregate state, robust duration clipping and deterministic shadow ranking.
- [ ] Run the common test target and verify the tests pass.

### Task 2: Instrument the existing Home worker pool

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeCatalogFetchScheduler.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/core/intelligence/LocalAdaptiveIntelligenceTest.kt`

- [ ] Record enqueue-to-start and execution durations using monotonic time.
- [ ] Submit only the `HOME_CATALOG` task class and sequence number to shadow evaluation.
- [ ] Preserve the original FIFO work queue and worker count exactly.
- [ ] Rethrow `CancellationException`; record cancellation without treating it as a failure.
- [ ] Verify scheduler ordering and cancellation tests.

### Task 3: Security and integration review

**Files:**
- Review: all files above.

- [ ] Confirm no user content or identifiers enter the engine.
- [ ] Confirm fixed-size state and no persistence/network dependency.
- [ ] Review the complete diff and run the relevant common/Android test tasks.
- [ ] Keep active scheduling disabled until measured shadow evidence supports a separate reviewed rollout.
