# Plan: Android download resume representation integrity

**Date:** 20 December 2026  
**Spec:** [Android download resume representation integrity](../specs/2026-12-20-download-resume-representation-integrity.md)  
**Status:** Implementation committed; exact-head CI validation pending

## Task 1 — Prove the gap with a regression test

- [x] Add a MockWebServer case with an existing partial prefix and saved strong ETag.
- [x] Return a syntactically valid `206` with the requested byte range and a different strong ETag, then enqueue a full `200` for the replacement representation.
- [x] Assert the output equals the complete replacement representation, not a mixture.
- [x] Assert the first request includes the old `Range` and `If-Range`; the retry includes neither.
- [x] Assert callbacks never observe/persist the rejected `206` validator.
- [x] Confirm by tracing the current transfer path that the previous implementation would append the mismatched suffix; local RED execution remains unavailable because this runtime has no checkout or Gradle wrapper.

## Task 2 — Encode compatibility rules as focused pure tests

- [x] Test exact, single ETag match.
- [x] Test different/weak ETag mismatch and duplicated ETag values.
- [x] Test known complete-length mismatch.
- [x] Test omitted response ETag and the absence of a determinable total as compatible.
- Keep the helper private/internal to the download transfer package; no public contract.

## Task 3 — Implement the smallest safe restart guard

- [x] In `transferAndroidDownload`, after validating the returned byte range and before `onHeaders` or opening the sink, validate the resumed response against the prior transfer ETag and known total length.
- [x] On contradiction, truncate the sink to zero, reset progress immediately, mark the existing restart budget consumed, and continue the loop.
- [x] Preserve the current `416` recovery budget and make truncate failure terminal.
- [x] Do not change behavior for an absent ETag or unknown total length.

## Task 4 — Extend adversarial integration coverage

- [x] Add a same-ETag/different-total case that proves total-length disagreement also restarts.
- [x] Add an omitted-ETag case that proves the safe compatibility path is unchanged.
- [x] Verify a matching ETag and total still uses the efficient range resume (existing test).
- [x] Add duplicate/multiple ETag coverage through the exact-header-count compatibility test.

## Task 5 — Review and validate

- [x] Re-read the complete transfer function, scheduler progress callbacks, and both file/document sink implementations.
- [x] Confirm the rejected 206 cannot update persisted validators; reset progress is emitted once immediately and bypasses normal progress throttling.
- [x] Reuse all ETag header values for exact compatibility checks and only persist a validator when exactly one strong ETag is present.
- [x] Confirm `FileDownloadSink` and `DocumentDownloadSink` both support the existing zero-length truncation contract.
- [x] Review the entire diff for unrelated edits, logging of signed URLs/headers, cancellation changes, or retry-loop expansion.
- Run the focused Android host tests in normal PR CI. The current execution environment has no repository checkout or Gradle wrapper, so no local Gradle result may be claimed.
- Open a draft PR against the current `main-build-testing` head; allow the normal PR checks to start automatically. Do not dispatch workflows manually and do not merge until exact-head checks and review are green.
