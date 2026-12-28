# Full Kotlin package graph research

Pinned source baseline: `8eaf7a41cbe68ab23ddd400ae600a162d522f9f5`. This isolated push-only branch has
no application, Gradle, compiler, host, R8, APK, validation or cache changes.
It runs a read-only Python standard-library graph screen on the tracked Full
`commonMain`, `androidMain`, `androidFull` and `fullCommonMain` Kotlin sources.
The workflow verifies exact HEAD/parent and exactly four research-only changed
paths before running. There is no PR, production ref, Gradle invocation,
dependency download, artifact upload, source dump or secret input.

The report distinguishes direct explicit imports between tracked packages
(a lower-bound subgraph of this analyzer's lexical candidate graph, not a bound on true semantic dependency edges) from an
augmented **candidate** graph of known wildcard/nested imports and app-qualified
body references. Unused imports can overstate actual semantic calls, omitted
same-package/extension/implicit/interpolated/generated/dependency declarations
can hide dependencies, and package grouping is intentionally conservative.
Both graphs report strongly connected components, condensation edges,
outgoing-leaf components, and a bounded family cut screen (tracked source bytes,
direct crossing package edges and distinct imported-path counts, candidate
edges and unresolved occurrences). Import paths, source content, classfiles
and runtime configuration are never emitted. Only aggregate counts and bounded
public package labels appear in job logs.

Prior #639 lexical zero-outgoing-leaf screen and #642 SettingsSearch complete
body ablation did not establish a robust minute-scale source change. This
research considers whether a weighted SCC/interface cut geometry supports a
different, larger architecture hypothesis before any source refactor or
expensive compile. Counts and bytes are not elapsed time, resolved public ABI,
minimal feedback cut, safe module boundary, or a performance result. Any
credible candidate requires exact declaration visibility, lifecycle and
dependency review, balanced actual compiler qualification and all existing
Android quality/security gates before a separate production proposal.

Synthetic fixtures verify comments/string masking, alias/wildcard/nested
accounting, package ambiguity, SCC distinction, directional interface counts,
determinism and non-emission of imported symbols.
