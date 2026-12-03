# Library Reliability Pass — Design

**Date:** 2026-12-03  
**Target:** `work/library-studio-correction-20261202`  
**Starting commit:** `223fef8b8553739ba31d9d7afa365888315a4188`

## Intent

Repair the Library issues identified in the static review without changing the existing Library experience. The work focuses on correct media identity, dependable recovery of locally queued sync mutations, bounded background work, safe formatting, and clearer code ownership.

## Goals

- Use type-aware identities consistently for downloaded titles and their active actions, so a movie and series with the same provider ID remain distinct.
- Resume persisted pending library mutations after load, authentication recovery, and network reconnection; retry transient failures with bounded exponential backoff and preserve cancellation.
- Fetch missing release metadata only for the currently visible Library content rather than every item in a large collection.
- Avoid integer overflow in Cloud size formatting.
- Fingerprint release-calendar inputs without building a huge concatenated string.
- Bound concurrent server-shelf loading.
- Defend list management against providers that advertise no privacy choices.
- Separate Cloud and release-calendar implementation from the main screen while keeping public behavior and APIs stable.

## Non-goals and constraints

- No visual redesign or new Library features.
- No dependency additions or changes to platform APIs.
- Keep shared implementation in `commonMain`; do not introduce Android-only background scheduling into cross-platform repository code.
- Preserve profile-generation checks and local pending-mutation conflict semantics.
- Do not merge or alter other branches.
- Add regression tests, but do not run builds, tests, or CI in this pass.

## Chosen approach

Make focused, type-aware changes in the existing data pipeline, then split the Cloud and release-calendar code into responsibility-based files. A separate WorkManager integration was considered but is not suitable for this shared Android/iOS repository without a platform-specific design and broader lifecycle wiring. In-process retries will be combined with persisted pending keys and replay triggers on load, authentication recovery, and online transitions.

## Acceptance

The regression tests cover same-ID media collisions, visible-only metadata selection, large Cloud sizes, retry backoff, calendar fingerprint stability, empty privacy capabilities, and bounded shelf concurrency. Existing UI behavior remains unchanged. Build and runtime verification remain explicitly deferred until authorized.
