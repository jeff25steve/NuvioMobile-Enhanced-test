# Android download resume representation integrity

**Date:** 20 December 2026  
**Status:** Implemented; exact-head CI validation pending  
**Target:** `main-build-testing`  
**Scope:** Android phone/tablet download transfer integrity only

## Problem

The Android downloader already resumes a partial file using a strong saved ETag in `If-Range`. It validates that a resumed `206 Partial Content` response starts at the requested byte offset and that the response body length agrees with `Content-Range`.

One integrity check is still missing: the downloader does not compare the returned representation validator with the validator attached to the bytes already on disk before appending. It persists the returned validator and appends the response body. A non-conforming or misconfigured origin, reverse proxy, CDN, or cache that returns `206` despite a changed `If-Range` validator can therefore cause the old prefix and new suffix to be assembled into one file. Equal file lengths do not detect this.

The server-side contract is clear: RFC 9110 §13.1.5 requires a recipient to ignore `Range` when `If-Range` does not match; the normal result is a full `200 OK`, not a partial response. This change is defense in depth for the case where a server or intermediary violates that contract. Combining partial responses is only safe when they share the same strong validator (RFC 9110 §15.3.7.3).

## Intended result

Before Nuvio appends any resumed `206` body, it checks whether the response still identifies the same representation as the saved partial file.

A resumed response is contradictory and must be restarted from byte zero when either condition holds:

1. The response includes one or more `ETag` fields, but does not contain exactly one value equal to the saved strong ETag. Comparison is exact and case-sensitive, as required for strong entity-tag comparison.
2. Both the saved transfer and response provide a known positive complete representation length, but those lengths differ.

Unknown information is not treated as a mismatch:

- If the response omits `ETag`, retain current compatibility behavior; do not force a full re-download solely because the field is absent.
- If neither an explicit `Content-Range` total nor the downloader's existing `offset + Content-Length` calculation can establish the response total, do not reject on length grounds. A `Content-Range` total of `*` is still comparable when the response length is known and the existing calculation can derive the complete length.
- The existing initial-resume rule remains: never append when there is no saved strong validator.

On a contradiction:

1. Do not call `onHeaders` with the rejected partial response; in particular, do not overwrite the saved validator with a validator for a different representation.
2. Truncate the same `DownloadSink` to zero. This applies to both app-managed files and SAF/document-backed exports through the existing sink contract.
3. If truncation fails, stop with an `InvalidDownloadRangeException`; never proceed to append.
4. Reset persisted/displayed progress to zero and unknown total.
5. Retry once without `Range` or `If-Range`. The next response must establish the new validator and total length from its own headers.
6. If a safe restart cannot be completed, fail visibly and retain the current no-corrupt-final-file guarantees.

The existing one-restart budget is shared with the existing `416 Range Not Satisfiable` recovery path. No unbounded retry loop is introduced.

## Non-goals

- No changes to stream selection, playback, UI design, download scheduling, queue policy, filenames, persisted schema, storage permissions, or cross-platform code.
- No new dependencies or HTTP stack changes.
- No forced re-download solely because a provider omits ETag or the response total cannot be determined.
- No claim that standards-compliant servers routinely return mismatched `206` responses.

## Alternatives considered

- **Trust `If-Range` alone:** smallest change, but leaves the client vulnerable to a non-conforming intermediary and the exact missing integrity check.
- **Always restart when a resumed response omits ETag:** safer under a stricter interpretation but needlessly discards valid partial data from existing providers; rejected for compatibility.
- **Compare only byte ranges and body length:** these checks already exist and cannot detect a same-length representation replacement.
- **Use a content hash of the partial prefix:** not feasible without re-downloading or retaining a trusted expected digest; it cannot establish that the suffix belongs to the same representation.
- **Add a new dependency or change download architecture:** unnecessary for this localized check; `DownloadSink.truncate(0)` already exists.

## Acceptance criteria

- A mismatched response ETag on a valid-looking `206` is never appended.
- Multiple or ambiguous ETag fields are never stored as a future resume validator.
- A contradictory known complete length is never appended.
- The downloader clears progress immediately (without waiting for the normal progress throttle) and retries from byte zero without Range headers.
- A failed truncate stops the operation and does not append.
- Matching ETag and length retain normal resume behavior.
- Missing ETag and unknown total length retain existing compatibility behavior.
- The existing 416, malformed-range, truncated-body, cancellation, and retry tests remain unchanged and passing.
- No persisted schema, UI, platform, dependency, or download scheduling changes are introduced.

## Validation

Use Android host tests with MockWebServer and the existing FileDownloadSink. Test the successful restart path end-to-end, including request headers on both requests, callback ordering (rejected headers are not persisted), exact final bytes, matching-validator resume, omitted-ETag compatibility, length contradiction, and rollback failure. Run the focused Android host test suite through the normal PR-required CI; do not manually dispatch workflows.