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
- Shadow exceptions and observation-write exceptions must not cancel fetch workers or rewrite provider results; cancellation still propagates.
- No new dependencies or UI/settings changes.

## Review Focus
- Negative or extreme durations cannot poison estimates — test clamping and outlier resistance.
- Cold-start tasks remain schedulable without historical samples — test fallback estimates.
- Aged background work eventually gains priority — test starvation protection.
- Equal-priority work retains deterministic FIFO tie-breaking — test stable ordering.
- Sequence identities are strictly increasing — test duplicate and reordered descriptors are rejected before diagnostics change.
- Shadow and observation failures are isolated — test the FIFO worker pool continues and successful provider results stay successful.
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


## 2026 research-aligned extension — implementation status

- [x] Separate Home movie, series, and fallback task classes without retaining request identifiers.
- [x] Require three completed duration observations before learned runtimes influence candidate ranking.
- [x] Use bounded one-second queue-aging buckets and preserve stable FIFO sequence as the final tie-break.
- [x] Keep each comparison to at most 128 task descriptors and at most eight post-dispatch re-evaluations per Home batch.
- [x] Replay FIFO, learned candidate, and work-budget-guarded candidate schedules over the actual worker count; report estimated mean flow time and per-job extra wait over FIFO.
- [x] Keep comparisons off the fetch-start path and preserve FIFO production execution.
- [x] Record success, failure, and cancellation against the injected intelligence instance; cancelled work is excluded from completed-duration sample maturity.
- [x] Reject duplicate or out-of-order anonymous FIFO sequence values before shadow maps and counters are touched.
- [x] Contain ordinary shadow comparator failures and count them without retaining exception content or cancelling fetch workers.
- [x] Keep observation recording outside the provider-result classification path so diagnostic failures cannot turn a successful fetch into a failure or stop later requests.
- [x] Evaluate each request's task-classifier callback once; reuse the bounded shadow-prefix classification for the real FIFO request.
- [x] Isolate ordinary task-classifier exceptions with the coarse `HOME_CATALOG_OTHER` fallback and bounded instrumentation-failure count; preserve cancellation and fatal-error propagation.
- [x] Restrict intelligence models and engine implementation to module-internal visibility.
- [ ] Validate the exact final commit with the Android host regression suite and Full Debug build; do not infer success from planner/affected-test analysis.
- [ ] Complete independent review and record the review outcome before any merge or production adoption.

### Estimator underprediction hardening
- [x] Clip each subsequent execution-duration sample to 0.5–4 times the previous class estimate before EWMA update; retain the existing upper-bound floor.
- [x] Verify one extremely short sample cannot sharply lower a trained estimate, while six repeated genuinely faster samples still lower it over time.
- [x] Keep this protection process-local and shadow-only; no raw sample history, identifiers, network calls or persistent state are introduced.

**Research constraints:** the 2026 bounded-overtaking result assumes actual completed work costs. Nuvio's implementation uses historical class means in shadow simulation only, so the mathematical guarantee is not claimed. The 2026 gradually revealed-jobs results do not justify inventing progress callbacks for the current opaque provider API. No new dependency or production scheduling change is permitted in this phase.
