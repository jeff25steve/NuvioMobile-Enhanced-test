# Media3 1.11.1 source patches

These patches are applied only to the pinned custom source checkout:

- Repository: `https://github.com/moneytoo/media.git`
- Custom branch: `1.11.1`
- Exact commit: `7286492527b8db7116f56abe836cba62002e3029`

The branch and official tag share the name `1.11.1`. The official tag does not contain the Just Player DV7/UI modifications required by Nuvio. Never use the ambiguous tag/branch name; use the exact commit SHA.

## 0001 — MP4 out-of-band text prefetch

Source origin: Nuvio fork commit `359711b60ff628b0d6c1076c070ee2087ecb2329`.

The patch ports the bounded moov-at-end tx3g prefetch behavior to the Media3 1.11.1 extractor while preserving the target branch's:
- ITUT-T35 metadata-before-video ordering
- SEF parsing and seek reset behavior
- chapter-track state resets
- current Media3 read-ahead and sample-table behavior

The prefetch policy remains bounded by the source implementation's per-sample, total-byte and run-count limits. It caches text samples before playback, avoids seeking away from interleaved audio/video while cached text is emitted, and clears partial cache state when an interrupted prefetch is abandoned.

Regression coverage is in `Mp4MuxLayoutTest.java` (20 tests). It covers 32-bit and 64-bit mdat/moov layouts, interleaved and non-interleaved tracks, chunk offsets, multiple mdat atoms, QuickTime/compatible brands, edit lists, clustered out-of-band tx3g samples, the 32-run boundary, empty tx3g samples and bounded reload behavior.

Two tests from the newer source snapshot were deliberately not carried over: the two-argument HEIC Sniffer API and compressed-moov test. The pinned 1.11.1 Sniffer has a one-argument API and the target extractor does not implement the newer compressed-moov path. The HEIC test was adapted to assert that the 1.11.1 MP4 sniffer does not claim HEIC.

## Applying

Run:

```sh
tools/media3/apply-patches.sh /path/to/clean/moneytoo-media-checkout
```

The script verifies the exact source commit and Media3 version, checks the patch before applying it, installs the regression test without overwriting divergent files, and runs `git diff --check`. It does not invoke Gradle or start a build.

## 0002 — EBML unknown-element state reset

Source origin: Nuvio fork commit `4a9018387011df21504fafa384a0a9218038f6e4`.

When an unknown EBML element is skipped, the reader now resets both `elementContentSize` and `elementId` before reading the next element. This prevents stale state from leaking into the next EBML element. The patch deliberately excludes an unrelated `Assertions.checkStateNotNull` API change from the newer fork snapshot so it remains compatible with the pinned Media3 1.11.1 source.

Two focused `DefaultEbmlReaderTest` cases cover an unknown top-level element followed by a valid element and an unknown child inside a master element followed by a valid child.
