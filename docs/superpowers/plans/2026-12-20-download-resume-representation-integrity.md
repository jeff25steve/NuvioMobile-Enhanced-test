# Plan: Android download resume representation integrity

**Date:** 20 December 2026  
**Spec:** [Android download resume representation integrity](../specs/2026-12-20-download-resume-representation-integrity.md)  
**Status:** Design reviewed; code not yet applied

## Task 1 — Prove the gap with a regression test

- Add a MockWebServer case with an existing partial prefix and saved strong ETag.
- Return a syntactically valid `206` with the requested byte range and a different strong ETag, then enqueue a full `200` for the replacement representation.
- Assert the output equals the complete replacement representation, not a mixture.
- Assert the first request includes the old `Range` and `If-Range`; the retry includes neither.
- Assert callbacks never observe/persist the rejected `206` validator.
- Confirm the current implementation would append the mismatched suffix and fail this assertion (RED).

## Task 2 — Encode compatibility rules as focused pure tests

- Test exact, single ETag match.
- Test different/weak ETag mismatch and duplicated ETag values.
- Test known complete-length mismatch.
- Test omitted response ETag and unknown complete length as compatible.
- Keep the helper private/internal to the download transfer package; no public contract.

## Task 3 — Implement the smallest safe restart guard

- In `transferAndroidDownload`, after validating the returned byte range and before `onHeaders` or opening the sink, validate the resumed response against the prior transfer ETag and known total length.
- On contradiction, truncate the sink to zero, reset progress, mark the existing restart budget consumed, and continue the loop.
- Preserve the current `416` recovery budget and make truncate failure terminal.
- Do not change behavior for an absent ETag or unknown total length.

## Task 4 — Extend adversarial integration coverage

- Add a same-ETag/different-total case that proves total-length disagreement also restarts.
- Add an omitted-ETag case that proves the safe compatibility path is unchanged.
- Verify a matching ETag and total still uses the efficient range resume (existing test).
- Add duplicate/multiple ETag coverage if the host test server can express it clearly.

## Task 5 — Review and validate

- Re-read the complete transfer function, scheduler progress callbacks, and both file/document sink implementations.
- Confirm the rejected 206 cannot update persisted validators or progress before the reset.
- Confirm `FileDownloadSink` and `DocumentDownloadSink` both support the existing zero-length truncation contract.
- Review the entire diff for unrelated edits, logging of signed URLs/headers, cancellation changes, or retry-loop expansion.
- Run the focused Android host tests in normal PR CI. The current execution environment has no repository checkout or Gradle wrapper, so no local Gradle result may be claimed.
- Open a draft PR against the current `main-build-testing` head; allow the normal PR checks to start automatically. Do not dispatch workflows manually and do not merge until exact-head checks and review are green.