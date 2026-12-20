# Plan: event-driven pressure-aware native read-ahead

**Date:** 20 December 2026  
**Spec:** [Event-driven pressure-aware native read-ahead](../specs/2026-12-20-pressure-aware-native-read-ahead-design.md)  
**Status:** Event-driven design revised; implementation in progress

## Task 1 — Prove current behavior and preserve the healthy path

- [x] Re-read `PlaybackBuffering.android.kt`, `PlaybackMemoryInfo.android.kt`, `PlaybackMemoryInfo.kt`, and the Android host read-ahead tests at the target SHA.
- [x] Confirm native read-ahead is opt-in and its current configured budget remains the baseline when no trim event is active.
- [x] Keep work separate from the bandwidth warm-start PR; do not touch `PlayerEngine.android.kt` or `PlaybackBandwidthMemory.kt`.

## Task 2 — Test pressure decisions before production integration

- [ ] Test that healthy process state preserves configured capacity exactly.
- [ ] Test that trim levels at/above `TRIM_MEMORY_RUNNING_MODERATE` constrain read-ahead and lower configured budgets are never increased.
- [ ] Test that Android `onLowMemory` state constrains read-ahead and foreground recovery clears it.
- [ ] Test that consumed blocks stop being recycled while constrained and retain the existing recycle behavior while healthy.
- [ ] Test 16 MiB healthy block allocation and the at-most-32 KiB already-read overflow during a pressure transition.

## Task 3 — Implement event-driven process pressure state

- [ ] Add a thread-safe Android pressure state updated by `NuvioApplication.onTrimMemory` and `onLowMemory`.
- [ ] Clear temporary pressure on `MainActivity.onStart` after returning to foreground.
- [ ] Remove ActivityManager polling, timestamps and Binder reads from the memory budget.
- [ ] Keep the existing capacity calculation as the healthy baseline; apply the 128 MiB ceiling only when the pressure flag is set.

## Task 4 — Apply back-pressure and reclaim reusable native blocks

- [ ] Apply pressure snapshots in both producer and consumer paths; the consumer check must be a cheap volatile read so it also catches pressure while upstream network reads stall.
- [ ] Store the one-time recycled-pool flush state under the session queue lock, detach blocks under lock and free them outside it.
- [ ] Stop recycling consumed blocks while the pressure flag is set.
- [ ] Preserve queued bytes, order, cancellation, close and failure semantics.
- [ ] Preserve the at-most-32 KiB in-flight read when the ceiling shrinks; do not allocate another 16 MiB block.

## Task 5 — Review and validate

- [ ] Check Android trim callback behavior and the API34+ gap against official docs; do not claim a foreground low-memory notification when the OS no longer supplies one.
- [ ] Inspect lock ordering and ensure SharedMemory unmap/close happens outside the session lock.
- [ ] Review complete source diff for UI, playback-default, dependency, schema, common or iOS changes.
- [ ] Run deterministic policy tests in the local isolated Kotlin harness; record that these are not the Android Gradle host-test suite.
- [ ] Run focused Android host tests and normal PR-required checks on the exact PR head. This execution runtime has no local checkout or Gradle wrapper, so no local Gradle result may be claimed.
- [ ] Open a draft PR against the current `main-build-testing` head. Do not dispatch workflows manually, push more changes while required checks validate the head, or merge before exact-head CI/review gates pass.