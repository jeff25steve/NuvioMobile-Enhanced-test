# Seek Preview Playback-Priority Gate Implementation Plan

> For agentic workers: REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** Suspend the optional Android precision-thumbnail player while the primary video is loading, then safely resume only the newest still-relevant preview request.

**Architecture:** Add a tiny identity-safe pending-target state and a pure precision-admission predicate in the existing common seek-preview policy file. Integrate both into the existing controller so buffering cancels and releases the secondary Media3 player, then resumes after a 750 ms settling delay if the same preview session is still eligible.

**Tech Stack:** Kotlin Multiplatform commonMain/commonTest; Android host JUnit tests; existing kotlinx.coroutines 1.11.0 and AndroidX Media3 1.11.1. No dependency changes.

**Spec:** docs/superpowers/specs/2026-12-20-seek-preview-playback-priority.md

## Global Constraints

- Target main-build-testing only; base SHA ecd00a6dca3c1c8e23e0f4d6296c1b544ca17676.
- Android phones/tablets only; no iOS, Android TV, Google TV or Fire TV changes.
- No dependencies, permissions, public API changes, main-player changes, renderer changes or stream-contract changes.
- Preserve the native thumbnail as the visible fallback.
- Do not merge without exact-head green relevant checks and independent review.
- No device-performance claim without physical-device traces.

## Review Focus

- Buffering begins while a precision request is active: cancel the capture before releasing its source; the native frame remains visible.
- A newer seek arrives during recovery: only the newest target may resume.
- The same timestamp is requested twice: an older completion must not clear the newer request.
- Preview controls become hidden while waiting: no delayed precision player may be reopened.
- The player remains loading when the resume delay expires: re-check admission and do not start.

---

### Task 1: Define testable buffering and deferred-target policies

**Files:**
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/seekpreview/SeekPreviewPrecisionPolicy.kt
- Test: composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/player/seekpreview/SeekPreviewPrecisionPolicyTest.kt

**Interfaces:**
- Produces shouldRunSeekPreviewPrecision(enabled: Boolean, playbackBuffering: Boolean, hasFeed: Boolean, disposed: Boolean): Boolean.
- Produces an identity-based SeekPreviewPrecisionTargetState with remember(positionMs, immediate), current(), clearIfCurrent(target), and clear().

- [ ] Step 1: Write failing tests
  - precisionRefinementIsBlockedWhileThePrimaryPlayerIsBuffering: enabled + feed + live controller is false while buffering and true when loading ends.
  - onlyTheNewestDeferredPrecisionTargetIsRetained: second target replaces the first and preserves its immediate/debounced mode.
  - staleCompletionCannotClearANewerTargetAtTheSameTimestamp: remember two distinct requests for the same timestamp; clearing the older object returns false and leaves the newer object current.
  - clearingDeferredTargetPreventsAnyLaterResume: explicit clear makes current null and cannot be cleared as a live request.

- [ ] Step 2: Run the Android host regression workflow to verify RED
  - Push only the test change.
  - Expected: SeekPreviewPrecisionPolicyTest fails to compile because the new predicate and target state are not defined.

- [ ] Step 3: Implement the minimal policy and identity-safe target state
  - Keep all policy in the existing commonMain file.
  - Make target objects identity-based (ordinary class, not value-equal data class) so a late completion cannot clear a newer same-timestamp request.

- [ ] Step 4: Verify GREEN
  - Run the exact-head Android host regression workflow.
  - Confirm the four new tests pass and the baseline checker reports no new failures.

- [ ] Step 5: Commit the policy and tests

### Task 2: Integrate playback-priority suspension into the controller

**Files:**
- Modify: composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/seekpreview/SeekPreviewController.kt
- Reuse: SeekPreviewPrecisionPolicy.kt and the target state from Task 1.

**Interfaces:**
- Buffering transition to true cancels prefetch, invalidates the precision request, cancels its job and releases the dedicated precision source while retaining the latest target.
- Buffering transition to false starts a cancellable 750 ms settling job; after the delay it rechecks the full admission predicate and resumes only if the retained target is still current.
- Preview disable/dispose clears pending targets and resume jobs.
- A close-enough native frame, successful precision frame, permanent unsupported failure or current transient failure resolves the corresponding pending target.
- No new external API; playbackBuffering remains the controller integration point.

- [ ] Step 1: Implement the buffering transition
  - Only run transition work when the boolean actually changes.
  - On true, cancel prefetch and precision before calling releasePrecisionSource().
  - Do not clear the deferred target on this transition.

- [ ] Step 2: Gate precision scheduling
  - Store the latest intent before checking buffering, so seeks made during loading are deferred.
  - Use the common admission predicate before opening or invoking a precision source.
  - Cancel an older delayed-resume job whenever a newer request arrives.

- [ ] Step 3: Resume after loading
  - On false, capture the identity of the current deferred target.
  - Delay 750 ms, check that the captured target is still current, then re-evaluate disposal, visibility, feed and buffering.
  - Schedule the target with its original immediate/debounced mode only if every condition still holds.

- [ ] Step 4: Clear/resolution handling
  - Clear the current target only when its matching precision request succeeds or fails, a close-enough native frame supersedes it, preview speculation is disabled, or the controller is disposed.
  - Do not let stale job completion clear a newer target.

- [ ] Step 5: Commit controller integration

### Task 3: Exact-head verification and PR

**Files:**
- Update: docs/superpowers/plans/2026-12-20-seek-preview-playback-priority.md
- Update: PR body with validation evidence.

- [ ] Step 1: Run Android host regression
  - Confirm new policy tests and the existing seek-preview suite are green.
  - Confirm no new failures relative to the verified host baseline.

- [ ] Step 2: Run Android build and startup contract
  - Require exact-head Full Debug APK build and startup benchmark contract to pass.
  - iOS checks are informational only and are not changed by this Android-only PR.

- [ ] Step 3: Inspect exact diff and all call sites
  - Confirm only the policy, controller, corresponding tests and docs changed.
  - Check disposal, source failure, same-timestamp seeks, repeated buffering transitions and controls-hidden path.

- [ ] Step 4: Create an isolated PR targeting main-build-testing
  - Include all 11 repository PR-template sections.
  - Record the standing owner authorization.
  - Explain the source-code hypothesis, safety boundaries, test evidence and absence of physical-device performance measurements.
  - Do not merge without independent review.

### Integration reconciliation — 23 December 2026

- Reconcile with `main-build-testing` at `0871c81027c08ccadf4879acf694b52cc4707d35`, preserving #460's blank-frame filter, cache and warmup fixes. Include the already-stacked #422 matching-target correction; the child ref and history are retained.
- The previous Android host compilation failed because five branch-only tests referred to `SeekPreviewBufferReserveGate`, an unimplemented buffer-reserve design outside this PR's approved buffering-transition scope. Remove only those orphan tests, not any target test, and retain every new buffering, identity and fallback regression test. Do not invent a separate reserve algorithm to compile abandoned tests.
- A completed blank precision result must resolve only the current pending intent, just as a successful result does. A stale/invalidated generation cannot clear newer work. The native fallback is retained; later buffering transitions must not re-open the decoder for an already completed blank attempt.
- Verified with Kotlin 2.5.0/JUnit: 44 actual policy/cache/content/scheduling/request-gate tests passed, including every current target precision-policy test. An isolated JVM harness compiling the real controller with fake platform bitmap/feed/source boundaries reproduced a repeated decoder open after a blank result (2 opens instead of 1); the corrected controller passed that scenario and the buffering-settle admission scenario (2/2). These are not physical-device measurements or a substitute for exact-head Android CI and independent review.
