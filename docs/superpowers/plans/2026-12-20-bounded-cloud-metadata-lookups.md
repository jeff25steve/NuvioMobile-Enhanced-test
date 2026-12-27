# Bounded progressive Cloud Library metadata lookup plan

**Goal:** Replace sequential per-title Cloud Library metadata resolution with a bounded worker pool that returns each completed title independently.

**Architecture:** Add a common cloudMetadataLookupResults flow backed by a bounded channel and fixed workers. In CloudMetadataRepository, all overlapping lookup flows share one Semaphore(4) so total active title lookups remain bounded across calls. Results are collected immediately into the existing flush batch, while preserving the not-found cache and persistence cadence.

**Exact versions:** Kotlin 2.5.0, kotlinx.coroutines 1.11.0, serialization 1.13.0; no dependency changes.

**Spec:** docs/superpowers/specs/2026-12-20-bounded-cloud-metadata-lookups.md

## Constraints

- Target: main-build-testing, Android phone/tablet product scope; shared code remains platform neutral, with concurrency enabled only on Android.
- Do not change TMDB search query parameters, title selection or external-ID extraction.
- Keep four as the maximum global active title lookups. Never launch one coroutine per collection item.
- Bounded per-flow queue, no unlimited buffer.
- Preserve negative caching, manual result precedence and cancellation.
- No UI/layout/player/navigation or persistent schema changes.
- Only a fresh CI run on the final PR head can validate the Kotlin multiplatform build.

## Task 1 — RED: result-flow contract

Files:
- Create composeApp/src/commonMain/kotlin/com/nuvio/app/features/cloud/CloudMetadataLookupQueue.kt
- Create composeApp/src/commonTest/kotlin/com/nuvio/app/features/cloud/CloudMetadataLookupQueueTest.kt

Tests cover:
- Later fast results are emitted before an earlier slow item.
- Peak concurrent fetches never exceed worker count.
- A per-item exception becomes a null result without stopping queued items.
- Cancelling collection cancels in-progress lookup work.
- A zero worker count is rejected.

## Task 2 — GREEN: bounded lookup flow

- Implement a bounded Channel and exactly min(workerCount, itemCount) workers.
- Catch ordinary per-item exceptions and emit null; rethrow CancellationException.
- Keep output collection order-independent.

## Task 3 — repository integration

File:
- Modify composeApp/src/commonMain/kotlin/com/nuvio/app/features/cloud/CloudMetadataRepository.kt

- Add a shared Semaphore(4) across request invocations.
- Run the bounded flow under that shared permit and preserve the existing checked-at negative-cache entry.
- Keep batch publishing and periodic persistence; serialize cache file writes.
- Clear only the keys owned by that request in finally.

## Task 4 — verification and review

- Compile/run the new common tests and relevant Cloud Library tests in CI.
- Inspect all changed files and compare against the spec.
- Verify only the expected files changed and active PRs have no overlapping paths.
- Open a focused draft PR against main-build-testing. Do not mark ready or merge until current-head checks pass.
