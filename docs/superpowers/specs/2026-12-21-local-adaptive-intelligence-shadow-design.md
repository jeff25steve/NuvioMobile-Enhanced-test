# Local Adaptive Intelligence and Shadow Scheduling — Design

**Date:** 2026-12-21
**Target:** Android phones and tablets, repository integration branch `main-build-testing`
**Implementation branch:** `perf/local-adaptive-intelligence-shadow-20261221`

## Intent

Build a local, privacy-preserving intelligence layer that can learn from task timing and application context to make better work-ordering decisions. The initial delivery must establish evidence before it is allowed to change request execution. The immediate objective is to determine whether intent-aware, learning-augmented scheduling improves user-visible responsiveness without increasing wasted work, battery cost, memory pressure, or regressions.

## Goals

- Collect bounded, low-cardinality task observations locally without recording titles, account identifiers, URLs, tokens, or other personal content.
- Estimate task duration and uncertainty from recent observations, with conservative cold-start defaults.
- Represent explicit application intent and task urgency using deterministic, testable signals.
- Produce a candidate ordering from task age, urgency, estimated remaining duration, dependency readiness, and starvation protection.
- Run the candidate policy in shadow mode alongside existing scheduling, recording disagreements and predicted outcomes without changing which work actually executes. Ordinary diagnostic failures must be contained and must never cancel fetch workers.
- Provide deterministic tests and benchmark/replay fixtures so the policy can be evaluated against FIFO and existing prioritisation.
- Keep the implementation dependency-free and compatible with the repository's Kotlin Multiplatform common code.

## Non-goals and anti-goals

- No cloud AI, remote analytics, telemetry upload, or server-side learning.
- No changes to playback, metadata, catalogue, cache, or navigation behaviour during the initial shadow stage.
- No global scheduler replacement and no assumption that CPU, network, image decoding, and provider limits are one shared resource.
- No preemption of running network operations; cancellation remains owned by existing repositories.
- No recording of viewing history, media titles, provider URLs, account data, or credentials in intelligence observations.
- No new dependency, settings screen, UI redesign, or persistent user profile data in the first stage.
- No claim of a performance improvement until controlled measurements demonstrate one.

## Approaches considered

1. **Replace the existing schedulers immediately.** Rejected because task durations, dependencies, and resource contention are not yet measured; this could delay critical work or waste battery.
2. **Build a cloud/AI prediction service.** Rejected because it adds network dependency, privacy exposure, latency, and operational complexity without being necessary for deterministic scheduling.
3. **Local learning-augmented policy with shadow evaluation, then narrowly gated adoption.** Selected. It lets us collect evidence from real execution, compare alternative decisions, and progressively integrate only where the measured result is positive.

## Proposed architecture

### Observation model

A bounded in-memory observer records only task class, lifecycle timestamps from a monotonic clock, outcome category, queue wait, execution duration, and coarse context/priority labels. It must not retain item IDs, titles, URLs, provider credentials, or user-specific content. Buffers and per-class estimates have strict size limits.

### Local estimator

A deterministic online estimator maintains robust per-task-class duration estimates and confidence. It uses conservative defaults when samples are insufficient, limits the influence of outliers, and decays stale observations. It must not assume that a fast historical provider remains fast indefinitely.

### Intent and candidate policy

A small explicit intent snapshot describes the active interaction (for example, foreground detail navigation, visible catalogue, active playback, or background warmup). The policy scores only queued/eligible tasks. It combines intent urgency, age, estimated duration/uncertainty, dependency readiness, and starvation protection. Unknown dependencies remain independent; the policy must not invent a dependency graph.

### Shadow evaluation

The current production scheduler remains authoritative. At each scheduling decision, the observer records what the existing policy selected and what the candidate policy would have selected. It records subsequent actual durations and outcomes so replay can compare policies. Shadow mode must not delay, reorder, cancel, or otherwise affect production work.

### Adoption gate

A later, separately reviewed stage may enable candidate ordering for one workload at a time, behind a safe fallback. Adoption requires repeatable improvements in first-useful-content and interaction latency, no material regression in completion/failure rates, bounded wasted work, and no unacceptable CPU, memory, or battery impact. Results must be compared on the same workloads and device conditions.

## Initial integration boundary

Start with the Home catalogue scheduler because it already has a bounded worker pool, prioritised input, progressive publication, and focused common tests. Instrument the queue and completion boundaries without changing the worker count, FIFO execution, request cancellation, timeouts, or publication behaviour. Detail, search, image prefetch, and playback remain separate follow-up integrations after evidence identifies shared constraints and useful signals.

## Acceptance criteria

- Shadow mode produces candidate-versus-current decision records while preserving the exact current execution order and concurrency.
- Observation storage is bounded and contains no media identity, URL, account, or credential data.
- Duration estimates remain bounded and deterministic under cold start, outliers, stale samples, and cancellation.
- Candidate scoring is deterministic, starvation-safe, and does not select ineligible or dependency-blocked tasks.
- Existing scheduler tests remain valid; new tests prove shadow mode cannot affect execution.
- Benchmarks/replay report decision disagreement, queue wait, completion latency, first-useful-content proxy, cancellations/wasted work, and estimator error.
- No performance claim is made until real-device evidence exists.

## Security, privacy, and lifecycle

All learning and decisions execute locally. Initial samples are in-memory only and are cleared with process lifetime. No external telemetry is emitted. Cancellation and ownership remain with existing repositories. Engine models are module-internal, anonymous sequence identities must be strictly increasing, and malformed descriptors are rejected before shadow replay. Diagnostic write failures retain only a bounded aggregate count; exception text, stack traces, task objects and provider data are never retained. Shadow comparison exceptions are contained so they cannot cancel sibling fetch workers, while cancellation from the owning flow still propagates. Any future persistence requires a separate privacy/retention review and explicit opt-in/approval if it stores user-derived behaviour.

## Rollout

1. Implement and test the pure local observation, estimator, intent, and scoring primitives.
2. Add a shadow observer to Home scheduling with zero effect on execution.
3. Add deterministic replay and benchmark instrumentation.
4. Collect representative Android device results and review policy disagreements.
5. Only then propose a narrowly scoped active scheduling experiment for the workload where evidence demonstrates a real bottleneck.


## 2026 research alignment and Phase 1 implementation boundary

The Phase 1 implementation uses the following findings as design constraints, not as evidence that the policy is faster on Nuvio devices:

- **Gradually revealed processing times.** The ESA 2026 work *Online Flow Time Minimization with Gradually Revealed Jobs* studies scheduling when job lengths are not fully known at arrival and can be revealed as work progresses. Home provider fetches currently expose a completion/failure boundary rather than a reliable progress stream, so this phase does not invent intra-request progress. It learns only from completed success/failure durations and keeps the initial estimate conservative.
- **Starvation versus average flow time.** 2026 work on starvation mitigation reinforces that a short-job preference can improve average flow while worsening an individual job's wait. Candidate evaluation therefore reports both estimated mean flow time and each job's maximum estimated extra queue wait relative to FIFO.
- **Asymmetric prediction errors.** In the paper's sealed CodeBench workload at the busiest tested load, correcting the largest 1% duration underestimates recovered 0.84–0.86 of the p99 gap to SJF, compared with 0.18–0.27 for the largest overestimates. The authors explicitly tie this to their fitted predictor and workload, so it is evidence of a risk, not a universal ratio. This phase therefore limits each subsequent duration sample to 0.5–4 times the previous estimate before EWMA update (the upper side retains its existing 1-second floor). With the current 0.25 EWMA weight, one short outlier can lower a trained estimate by at most 12.5%; repeated fast observations still adapt it. This is an estimator robustness heuristic, not a scheduler guarantee.
- **Work-based bounded overtaking.** The November 2026 paper *Prediction-Driven Non-Preemptive Scheduling with Bounded Overtaking: A Per-Job Wait Guarantee* derives a work budget for non-preemptive, work-conserving multi-server queues when completed work costs are known. With Home's 30-second request timeout and a 90-second target over FCFS, the paper's expression
  `B_max = k × (G - (3 - 2/k) × L)`
  gives a 60-second overtake-work budget for worker counts 1–6. This implementation uses that budget only in a **predicted shadow replay**, charging historical task-class mean durations. Because those are predictions rather than actual per-job completion costs, this is not the paper's formal guarantee and must not be described as one.

### Concrete Phase 1 behavior

- Home catalog types are reduced to three non-identifying classes: movie, series, and other. The engine receives only the class, an ephemeral sequence number, monotonic wait duration, and measured timing/outcome values.
- Each class has its own execution and queue-wait estimate. At least three completed duration observations are required before the learned execution estimate can affect candidate ranking; cancellations do not count as completed duration samples.
- Queue age contributes in one-second buckets, capped at 120 seconds. Shadow input is capped at 128 tasks per comparison, with at most eight queue-drain re-evaluations plus the initial comparison per Home refresh.
- The shadow result contains FIFO, learned-candidate, and guarded-candidate orderings, predicted mean flow time, maximum queue wait, maximum extra wait over FIFO, guard-fire count, and a bounded aggregate count of instrumentation failures.
- Home task classification is performed once per request. The bounded shadow-prefix descriptors supply the same class to the FIFO request; requests outside that prefix are classified once when enqueued. Ordinary classifier exceptions increment only the bounded instrumentation-failure counter and use `HOME_CATALOG_OTHER`, so advisory metadata cannot prevent a provider fetch; cancellation and fatal errors are not swallowed.
- Shadow comparisons run as asynchronous diagnostics with ordinary failures isolated from the parent fetch flow. The real bounded Channel worker pool continues to dequeue and fetch in the original FIFO order. Shadow sorting, replay and overtake guard decisions never select, delay, cancel, or reprioritize production requests. Observation failures never change a provider success into a catalog failure or suppress later requests; cancellation is still rethrown.
- Successes and failures update the injected intelligence instance. Cancellation is recorded against that same instance in a non-cancellable recording block, then cancellation is rethrown. Cancelled work does not update the duration estimator.

### Explicit Phase 1 exclusions

This is a process-local, Home-catalog shadow experiment. It does not persist observations, emit telemetry, call a cloud model, store media/provider/profile identifiers, add dependencies, alter the UI, or change production scheduling. It does not yet supply progress callbacks for opaque provider requests, wall-clock decay of stale estimates, dependency graphs for independent Home catalog jobs, cross-feature task classification, or device Macrobenchmark evidence. Those are separate follow-on investigations rather than silently assumed capabilities.

A production scheduler change remains blocked on exact-head CI, independent review, reproducible on-device benchmarking, and a separate adoption decision. No user-visible speedup is claimed by this Phase 1 PR.
