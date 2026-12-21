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
- Run the candidate policy in shadow mode alongside existing scheduling, recording disagreements and predicted outcomes without changing which work actually executes.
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

All learning and decisions execute locally. Initial samples are in-memory only and are cleared with process lifetime. No external telemetry is emitted. Cancellation and ownership remain with existing repositories. Any future persistence requires a separate privacy/retention review and explicit opt-in/approval if it stores user-derived behaviour.

## Rollout

1. Implement and test the pure local observation, estimator, intent, and scoring primitives.
2. Add a shadow observer to Home scheduling with zero effect on execution.
3. Add deterministic replay and benchmark instrumentation.
4. Collect representative Android device results and review policy disagreements.
5. Only then propose a narrowly scoped active scheduling experiment for the workload where evidence demonstrates a real bottleneck.
