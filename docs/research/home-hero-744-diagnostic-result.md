# Home hero #744: exact owner-change diagnostic

Reference head: `d6904f4c31dfb87848d2b7bf21a5d494cea21364`. No source or test edits to #744.

- [Unmodified focused reproduction](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/actions/runs/52435854942): 1 executed, 1 failure, 0 errors/skipped, original line 173: Hero 1 only in unmerged semantics.
- [Isolated diagnostic run](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/actions/runs/52440527766/job/162222178905) at research commit `792fcfc35e031013bcf0487869c6b1ed0aa79624`, 1 executed, 1 failure, 0 errors/skipped. Raw artifact 18112290369, 19,221 bytes, verified SHA256 `c60df708b4f3c04ddb6e233fc6b27174c41d5b495879a54d17a76520f3964a0f`. Context confirms exact detached target and diagnostic source/test blobs.

| Observation | Outer owner/pager | Visible content | Current and settled stable key |
|---|---|---|---|
| Original failing frame | fixture-owner-a / pager2 | Hero 3 | movie:hero-3 |
| One additional frame | fixture-owner-b / new pager3 | Hero 1 | movie:hero-1 |
| Additional frames 2–6 | fixture-owner-b / pager3 | Hero 1 | movie:hero-1 |

The original assertion fails before the new owner has been observed by either composition stage. Once observed, both stages select the new owner's first item with a new pager immediately; both current and settled identities are correct. Evidence does not support retained incorrect pager state or outer/visible discrepancy. Instrumentation retained original assertion and rethrows original failure. This does not justify weakening the assertion, accepting unmerged hidden text, adding an arbitrary delay, or changing the pager factory.

A distinct current-main concern remains: HomeRepository publishes feed states without an exact source-owner association while ProfileRepository can publish a changed row before clearing Home. Capture ownership at feed admission, not by relabeling old items with a freshly read profile. Investigate separately with explicit owner-publication/regression coverage; do not infer this from the isolated #744 fixture.

This research record is not a production fix, Android gate, or physical-device performance measurement.
