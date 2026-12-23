# Library Viewport Hydration Scheduler Implementation Plan

> **For agentic workers:** Follow the repository's Superpowers workflow and implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Keep Library release-metadata hydration responsive to the latest visible posters while preserving work for items that remain in view.

**Architecture:** Replace the finite list-based worker batch with a flow-driven scheduler. It owns one job per stable library item key, cancels jobs that leave the current visible set, retains overlapping jobs, and gates work through the existing four-fetch concurrency limit. The current visible-poster selection and fetch/cache/playback-idle logic remain at the call site.

**Tech Stack:** Kotlin 2.5.0, kotlinx.coroutines 1.11.0, Compose Multiplatform 1.13.0.

**Spec:** `docs/superpowers/specs/2026-12-20-library-viewport-hydration.md`

## Global Constraints

- Target `main-build-testing`; Android phones/tablets and shared Library logic only.
- Keep the maximum metadata fetch concurrency at four.
- Keep PR #311's progressive result publication.
- Preserve the existing playback-idle guard and provider/cache logic.
- Add no dependencies, persistent state, or public APIs.

## Review Focus

- A poster that remains visible across viewport changes must retain exactly one in-flight request.
- A poster leaving the viewport must cancel both a running request and a job waiting for a concurrency permit.
- A quick scroll into a new row must not wait for unrelated previous-row requests to finish.
- A failed result must not spin/retry continuously while the same item remains visible.
- Effect cancellation must cancel all owned jobs and allow later re-entry to retry.

---

### Task 1: Flow-driven keyed scheduler

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryMetadataHydration.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryMetadataResultsTest.kt`

**Interface:**
- `libraryMetadataResults(items: Flow<List<T>>, keyOf: (T) -> K, maxConcurrent: Int = 4, fetch: suspend (T) -> R?): Flow<Pair<K, R>>`.

- [x] **Step 1: Write tests for changing viewports, retention/cancellation, progressive output, concurrency, retry suppression, and collector cancellation.**
- [ ] **Step 2: Run the focused common tests and confirm the new flow-based scheduler contract fails against the old finite-list helper.**
- [x] **Step 3: Implement one-job-per-key ownership, visible-set reconciliation, lazy job registration, and Semaphore.withPermit.**
- [ ] **Step 4: Run the focused common tests and full Android host regression suite.**

### Task 2: Connect the real Library viewport to the scheduler

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`

- [x] **Step 1: Keep the existing layout-key snapshot and visible metadata selection, but expose candidates as a Flow<List<LibraryItem>>.**
- [x] **Step 2: Collect scheduler results independently of viewport updates and update hydrated release labels as results arrive.**
- [x] **Step 3: Remove the obsolete static-batch requested-key bookkeeping without changing retry-after-reentry behavior.**

### Task 3: Verify scope and evidence

**Files:**
- Review helper, tests, LibraryScreen call site and spec.

- [x] **Step 1: Verify concurrency, cancellation, overlap, retry and playback-idle invariants against the final diff.**
- [ ] **Step 2: Run exact-head Android host CI; record all results and blockers.**
- [ ] **Step 3: Open a focused PR; do not merge until required checks and independent review pass.**

**Execution note:** The session container has no working repository checkout and could not resolve GitHub for a local clone, so no local Gradle execution or true red run can be claimed. Exact-head Android host validation remains mandatory.
