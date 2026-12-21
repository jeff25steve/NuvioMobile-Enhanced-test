# Local Adaptive Intelligence and Home Shadow Replay — Design

**Date:** 2026-12-21  
**Repository:** `jeff25steve/NuvioMobile-Enhanced-test`  
**Integration target:** `main-build-testing`  
**Implementation branch:** `perf/local-adaptive-intelligence-shadow-20261221`

## Intent

Introduce a privacy-preserving, process-local estimator for Home catalogue task durations and use it to compare scheduling policies after a batch has completed. The purpose of this phase is to collect bounded evidence about possible scheduling alternatives without changing the order in which production requests execute.

## Goals

- Maintain fixed-size per-class timing and outcome aggregates in process memory.
- Use only three non-identifying task classes: `HOME_CATALOG_MOVIE`, `HOME_CATALOG_SERIES` and `HOME_CATALOG_OTHER`.
- Estimate task execution duration with a conservative cold-start fallback and a robust online EWMA.
- Measure queue wait and execution duration using a monotonic time source.
- Compare FIFO, shortest-predicted-first and guarded candidate schedules in a deterministic replay after a completed Home fetch batch.
- Use measured batch durations as replay execution costs, and predicted per-class durations captured before the batch as candidate-ordering inputs.
- Keep production scheduling FIFO, with the same worker count, timeout, cancellation ownership and progressive result publication.
- Keep all observations local; do not retain user content, provider/request identity or individual event history.

## Non-goals and anti-goals

- No live or production scheduling changes.
- No reordering, delaying, cancelling or preempting real Home catalogue requests.
- No cloud model, network request, telemetry upload, persistence or account/profile learning.
- No media titles, URLs, addon IDs, profile/account identifiers, credentials or request objects in the intelligence engine.
- No playback, detail, search, image-prefetch, cache-policy, UI/settings or iOS changes.
- No new dependencies or invented provider progress callbacks.
- No claim of better real-world performance until the same workloads are measured on representative Android devices.

## Approaches considered

1. **Replace FIFO with learned scheduling now.** Rejected because the initial estimator and replay do not establish device-level performance or safety under live provider contention. A live policy could change completion order and user-visible loading behavior before evidence exists.
2. **Use a remote/cloud predictor.** Rejected because network dependency, privacy exposure, latency and service complexity are unnecessary for this deterministic, low-cardinality workload.
3. **Keep production FIFO and perform bounded post-batch shadow replay.** Selected. It gives a deterministic comparison using actual completed durations while guaranteeing that shadow decisions do not affect production dispatch.

## Architecture

### Coarse task model

`LocalTaskKind` contains only:
- `HOME_CATALOG_MOVIE`
- `HOME_CATALOG_SERIES`
- `HOME_CATALOG_OTHER`

The classifier trims and lowercases the existing catalogue type string. Unknown types fall back to `HOME_CATALOG_OTHER`. The engine never receives the original string or a request object.

### Local estimator

`LocalAdaptiveIntelligence` maintains one aggregate per task class under a coroutine `Mutex`. Aggregate state includes:
- bounded observation and duration sample counts;
- execution-duration EWMA;
- queue-wait EWMA;
- mean-absolute-error EWMA;
- failure and cancellation counters.

Queue wait is clamped to 120,000 ms and execution time to the range 1–120,000 ms. Counters saturate at a fixed maximum. No per-request samples or identifiers are retained.

A successful fetch trains the execution estimate. A failed fetch increments its failure counter; a failure slower than the current estimate may raise the estimate because it occupied a worker for longer, while a fast failure (for example, an immediate provider error) does not make the class look artificially cheap. Cancellation increments the cancellation counter but never trains execution duration. Duration samples are clipped to 0.5–4 times the previous estimate before EWMA update, limiting the influence of a single outlier. The batch snapshot uses learned duration estimates only after at least three duration-bearing observations; otherwise it uses the task class's 3,000 ms cold-start estimate.

`EstimateSnapshot` is captured before workers start, so the batch does not use its own actual durations to predict its initial candidate ordering.

### Home worker pool

`homeCatalogFetchResults` continues to use the existing bounded FIFO work queue and the existing concurrency limit. It records monotonic queue-wait and execution durations. Requests still execute in FIFO dequeue order; completed results are progressively sent to the collector as workers finish.

All outcome observations are written to the `LocalAdaptiveIntelligence` instance injected into that invocation (or the process-scoped default when no instance is injected). If the parent flow is cancelled, cancellation is recorded inside `NonCancellable` and then rethrown. If an individual fetch self-cancels while the worker's parent remains active, the request is represented as a failure and the worker continues, avoiding a silently lost worker. Ordinary diagnostic/classifier failures are counted without changing provider results; cancellation and fatal errors are not swallowed.

### Post-batch replay

After the worker scope completes normally, the scheduler may run one replay. A replay is skipped when the batch has fewer than two tasks, the estimator snapshot is unavailable, the batch was cancelled, or the bounded prefix does not have complete duration measurements. The replay input is capped at 128 requests; larger batches still fetch all requests, but only the first 128 FIFO entries are included in replay.

The replay compares:
1. **FIFO:** the real batch's existing request order.
2. **Candidate:** stable shortest-predicted-first order, using the pre-batch class estimates.
3. **Guarded candidate:** shortest-predicted-first with a work-based overtake guard.

The simulator runs a non-preemptive, work-conserving worker model using measured task durations as the simulated execution costs. It reports mean flow time, maximum queue wait, maximum extra wait over FIFO, and the time when the first four FIFO-priority requests would all have completed. These values are replay estimates, not measured alternative production outcomes.

### Overtake-budget calculation and its limits

The default guard budget uses the expression:

`B_max = k × (G - (3 - 2/k) × L)`

with `L = 30,000 ms` (the existing Home request timeout) and `G = 90,000 ms` (the selected FCFS wait-overrun target). This yields a 60,000 ms work budget for worker counts 1–6.

The related bounded-overtaking research derives a per-job wait guarantee for a non-preemptive, work-conserving online scheduling algorithm when completed work costs are available. This Nuvio implementation does **not** apply that algorithm to production requests. It uses the budget only in a deterministic replay after the batch has already completed, and it uses measured durations to simulate what would have happened. Therefore the paper's formal guarantee does not apply to Nuvio's live runtime, and no such runtime guarantee is claimed.

Reference: Guo et al., “Prediction-Driven Non-Preemptive Scheduling with Bounded Overtaking: A Per-Job Wait Guarantee,” *Mathematics* 14(21), 4020 (2026), https://doi.org/10.3390/math14214020.

## Acceptance criteria

- The engine stores only fixed-size aggregates for the three allowed task classes.
- All timing inputs are clamped and all retained counters are bounded.
- Fast failures and cancellations do not train the execution-duration estimate.
- A learned estimate is used for prediction only after three duration-bearing samples.
- The Home scheduler executes every request in its existing FIFO order and retains the existing worker limit.
- Success, failure and cancellation observations go to the injected intelligence instance.
- Parent cancellation is recorded and still propagates; self-cancelled requests do not remove a worker from the pool.
- Replay is deterministic, capped at 128 tasks, and uses the exact measured durations for its simulated execution costs.
- Replay and observation failures cannot change provider results or production dispatch.
- The old scheduler regression tests remain intact; new shadow tests live in `HomeCatalogShadowTest.kt`.
- No performance claim is made before device measurements.

## Security, privacy, resource and lifecycle boundaries

All state is process-local and cleared with process lifetime. The estimator stores no raw events, user content, media identity, provider URLs, profile/account identifiers or credentials. The model accepts only a closed enum of task classes. Timing values are clamped, counters saturate, and replay has a hard 128-task input limit. The last replay retains only bounded positional metrics (at most 128 integer indices), not request identities.

The worker pool retains its established cancellation ownership. Parent cancellation is explicitly recorded in a non-cancellable section and rethrown. Ordinary diagnostic failures do not suppress fetches; fatal errors and cancellation are not silently converted into ordinary provider failures. No future persistence, broader task taxonomy or live scheduling adoption is implied by this phase.

## Validation status and rollout

The supplied Claude handoff says the replacement files are **not compiled and not tested** because a Kotlin toolchain was unavailable. The exact final PR head must pass common/Android host regression tests and the Full Debug build before merge. The code review and CI status must be tied to that exact SHA. Physical-device timing, battery, memory and first-useful-content measurements are separate follow-up evidence.

Rollout:
1. Keep this phase in shadow mode and preserve FIFO production execution.
2. Validate common tests and Android host/full-debug builds.
3. Collect representative on-device measurements and compare actual FIFO outcomes against replay predictions.
4. Only propose live candidate scheduling in a separately approved and reviewed change, gated by measured responsiveness, completion/failure rates, resource use and a safe FIFO fallback.