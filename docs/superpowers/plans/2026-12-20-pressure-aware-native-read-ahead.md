# Plan: pressure-aware native playback read-ahead

**Date:** 20 December 2026  
**Spec:** [Pressure-aware native playback read-ahead](../specs/2026-12-20-pressure-aware-native-read-ahead-design.md)  
**Status:** Design reviewed; code not yet applied

## Task 1 — Prove current behavior and preserve the healthy path

- Re-read `PlaybackBuffering.android.kt`, `PlaybackMemoryInfo.android.kt`, `PlaybackMemoryInfo.kt`, and the Android host read-ahead tests at the target SHA.
- Confirm that native read-ahead is opt-in and that its current configured budget remains the baseline when Android does not report low memory.
- Keep all work confined to the Android read-ahead implementation and host tests; do not touch the separate bandwidth warm-start PR's `PlayerEngine.android.kt` or `PlaybackBandwidthMemory.kt` files.

## Task 2 — Test the pressure budget before implementation

- Add deterministic tests for unchanged configured capacity while healthy.
- Add tests for a 128 MiB cap under pressure, retaining a lower configured cap, and not increasing a zero/disabled budget.
- Inject a monotonic clock and memory-pressure reader to verify a maximum one-second sampling cadence, pressure recovery, and last-known-state preservation when a sample throws.
- Extend block recycling policy tests to prove that consumed blocks are released rather than recycled while pressure is active.

## Task 3 — Implement a throttled live pressure budget

- Add an internal budget object with injected `readLowMemory` and clock functions; production uses `ActivityManager.MemoryInfo.lowMemory` and `SystemClock.elapsedRealtime()`.
- Poll no more than once per second and cache the last valid decision.
- Leave `nativeReadAheadBytes()` unchanged as the healthy baseline; wrap only the native read-ahead capacity in the adaptive policy.
- Pass the budget to each `NativeReadAheadDataSource` instance.

## Task 4 — Apply back-pressure and reclaim reusable native blocks

- Replace the immutable capacity read with a current-capacity snapshot from the budget in the producer loop.
- When the queue reaches the active cap, wait with a bounded recheck interval; consumer reads already notify the same monitor and should wake the producer sooner.
- On a low-memory snapshot, take the free-block list under the session lock and release blocks outside the lock.
- While pressure remains active, free completed blocks rather than adding them to the reuse pool.
- Do not mutate or discard queued chunks; their data must be consumed in order.

## Task 5 — Review and validate

- Inspect lock ordering and ensure `ActivityManager.getMemoryInfo`, clock reads, and SharedMemory unmap/close never execute while holding the session queue lock.
- Verify pressure state is visible safely between producer and consumer threads.
- Verify a low-memory change cannot cause zero/negative read limits, overflow, busy spinning, missed notifications, or producer/consumer deadlock.
- Re-read close, cancellation, reader-finished and allocation-failure cleanup paths.
- Run targeted Android host tests through the normal PR workflow; this execution environment has no local repository checkout or Gradle wrapper, so no local Gradle result may be claimed.
- Open a draft PR against the current `main-build-testing` head after reviewing the full diff. Do not dispatch workflows manually, push more changes while required checks are validating the head, or merge before exact-head CI and review gates pass.