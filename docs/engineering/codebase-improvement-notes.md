# Nuvio Mobile Enhanced — Engineering Improvement Notes

**Repository:** `jeff25steve/NuvioMobile-Enhanced-test`  
**Working branch:** `main-build-testing`  
**Review started from:** `e86df525fa0c633adc753467220592d45bb0a1f9`  
**This continuation rechecked:** `a9f6d930cb6ee436046bf54b9e1e4533e993cf62`  
**This continuation (8 November) rechecked:** `943bdb1c71ad5f4f523f9dd1b61138a608cbeeec`  
**Live TV continuation base:** `75fa9c2d6fcabb104320ff2b41c9d1ee2e9e4217`  
**This continuation (8 November, Android resumable-download audit) rechecked:** `1edc2294d8da643abe0a81e6583036f972ca0dc1`  
**This continuation (8 November, shared/iOS range audit) rechecked:** `6874836063dde2282d301feaaa7cd92d267a643f`  
**Scope:** Android phones/tablets and iPhone/iPad. Shared Kotlin is reviewed with both targets in mind.

These notes are cumulative. Re-check the live branch before using any item: later commits may already contain a fix.

## Media3 custom AAR compatibility recovery and player review (24 November 2026)

### Compatibility baseline and why it is pinned

AndroidX Media3's current stable release is 1.11.1; 1.12.0-beta01 is pre-release. NuvioMobile's current official `main` still uses Media3 1.8.0 with custom local AARs. Therefore 1.8.0 is the latest *verified Nuvio custom-binary baseline*, not the latest upstream Media3 release. Do not change the version alias alone: the Nuvio AARs contain APIs absent from generic upstream binaries, including Dolby Vision Profile 7 mapping and FFmpeg downmix controls. A safe 1.11.1/1.12 migration requires rebuilding and testing every affected custom AAR against the same Media3 source/API.

NuvioTV issue [#2098](https://github.com/NuvioMedia/NuvioTV/issues/2098) remains open and explicitly describes the static Media3 AAR strategy as a black-box maintenance problem. PR #2747 links a public Media3 fork branch for its common/extractor updates, but the other restored custom AARs are still pinned binaries without a fully reproducible source/build pipeline. This limits source-auditability and is a real reason not to claim A+ dependency maintainability.

The earlier 1.12.0-beta01 experiment was incompatible with the generic binaries then present on both target branches. CI run #62 failed at `:composeApp:compileAndroidMain` with nine missing Nuvio-specific APIs. The earlier 1.8.0 attempt in run #61 also failed because some source had not been fully ported back to 1.8.0 (`StuckPlayerException`, the newer `Flags` registry, `ElementaryStreamReader.endOfInputReached` and `Decoder.Callback`). The compatibility recovery restored the known-good custom AAR set and aligned affected source signatures.

### Latest official extractor/common fixes now available

NuvioMobile merged [PR #2747](https://github.com/NuvioMedia/NuvioMobile/pull/2747) on 23 November. Its only changed files are the Media3 1.8.0 common and extractor AARs, built from the Nuvio Media3 fork branch `nuvio-mobile-exo-engine` at `87a95a878a`. The updated AAR fingerprints are:

- `lib-common-release.aar`: `698c8940b9487ead519d0b4391b457514b1f4e14`
- `lib-extractor-release.aar`: `77f6cc09f13b291caf52b23ed3eb52dd111e93c8`

The port includes Matroska unknown-EBML recovery, zlib-compressed subtitle samples, stale Dolby Vision metadata handling in SDR, HLG SEI detection, DTS-HD MA/DTS:X identification, truncated-tail and nested-SeekHead/Cues recovery, plus BDAV 192-byte M2TS and HDMV TrueHD/PGS support and malformed DTS header guards. PR #2747 reports 133/133 Media3 host tests, 14/14 FFmpeg-generated playback/seek tests on a Xiaomi 15 (Android 16), and live NuvioMobile playback checks. These are upstream verification results, not claims that this fork has independently repeated the same device tests.

The integration adds those two AARs, excludes the matching Maven `media3-common` and `media3-extractor` modules to avoid duplicate classes, and pins their Guava and annotation-experimental runtime dependencies. The other five custom AARs remain the known-good run #52 binaries; the separate newer ExoPlayer native-allocator AAR was not mixed in because its associated native-memory/VOD configuration is not ported in this fork.

The fork's Blu-ray path has an important distinction: `BdavM2tsDataSource` strips the four-byte prefix from 192-byte BDAV packets before the extractor sees them, and `BdavTsPayloadReaderFactory` still routes HDMV PGS/TrueHD to the fork's custom readers. Therefore the upstream extractor's native 192-byte packet handling and default HDMV readers are not the active implementation on that custom path; the Matroska/DTS/HLG/Dolby Vision fixes still apply, and the local BDAV readers were independently aligned to the upstream zero-copy buffer pattern. Do not claim the upstream BDAV reader tests directly validate the fork's custom path.

### Dolby Vision: source review of the uploaded Grok analysis

The video's assertion that this branch does not override renderer decoder ordering is stale/incorrect for the reviewed commit. `PlayerEngine.android.kt` already has `DolbyVisionSoftMatchVideoRenderer.getDecoderInfos()`: on a Dolby Vision-capable display it calls `MediaCodecUtil.getDecoderInfosSoftMatch()` and `getDecoderInfosSortedByFormatSupport()`, preserving Media3 1.8's functional-support ordering. It preserves the secure-decoder and tunneling arguments and falls back to the superclass if the soft-match list is empty. The factory replaces only the platform MediaCodec renderer in-place; extension renderer ordering and the software renderer insertion path remain intact.

It rebuilds that renderer with the selector, codec-adapter factory, joining time, decoder-fallback setting, event handler/listener, dropped-frame notification threshold and assumed minimum codec rate currently configured by this app. Optional experimental factory flags remain at their defaults here; if any are enabled later, they must be mirrored in the custom builder. The Grok warning is valid as a future-maintenance constraint, not evidence of a current mismatch in configured settings.

AndroidX Media3 1.11.1 source confirms that its context-aware `getDecoderInfosSortedByFormatSupport(context, infos, format)` sorts by `MediaCodecInfo.isFormatFunctionallySupported(context, format)`, which explicitly ignores performance-capability limits. The pinned 1.8.0 equivalent uses `isFormatFunctionallySupported(format)` with the same profile-vs-performance distinction. The fork is not running Media3 1.11.1, but the renderer-ordering mechanism the video says is missing is already present on the 1.8.0 API. A remaining version gap is that 1.11.1's support evaluation is context-aware; moving to it still requires a complete custom-AAR rebuild.

A second real inefficiency was found in the existing implementation: `getDecoderInfos()` eagerly evaluated `displaySupportsDolbyVision(context)` for every MIME type because it was passed as a Boolean argument. It now uses a lazy predicate that checks the MIME first, so SDR, HDR10, HLG and HEVC decoder lookups do not query display HDR capabilities. A regression test verifies the display-query lambda is not invoked for non-Dolby-Vision formats.

The separate `supportsFormat()` promotion is intentionally limited to Dolby Vision Profile 8 PQ on a Dolby Vision display. A concrete edge case remained: it treated *any* native Dolby Vision MIME decoder as sufficient, even if that decoder did not functionally support the stream profile. The predicate now also requires `MediaCodecInfo.isFormatFunctionallySupported(format)`. Media3 1.8's implementation checks sample MIME/profile while deliberately skipping performance/level limits, which preserves the under-reported-level workaround but prevents a Profile 5-only decoder or HEVC fallback from incorrectly promoting Profile 8. Host tests cover native/profile-compatible, native/profile-incompatible and HEVC-fallback cases.

Just Player issue [#761](https://github.com/moneytoo/Player/issues/761) is an open, single-device report from a Lenovo Tab P12 Pro/Snapdragon 870. It describes a Dolby Vision decoder that advertises Profile 8 only to FHD30 but decodes UHD DV successfully. The issue's workaround is a renderer `getDecoderInfos` ordering override. The current fork already implements that pattern; the remaining uncertainty is real-device validation on an under-reporting Dolby Vision device, not absence of the renderer override. Just Player commit `7941d07` is decoder diagnostics, not a merged fix.

AndroidX issue [#3486](https://github.com/androidx/media/issues/3486) is closed with a verified Profile 7-to-HEVC/HDR10 fallback fix in Media3 main. This fork's custom AAR exposes the Nuvio Profile 7 mapping setting; do not confuse that with Profile 5 GPU tone mapping, which remains out of scope.

### BDAV allocation and Media3 1.8 source compatibility

The custom BDAV PGS and TrueHD readers were allocating a fresh byte array for every emitted display set/chunk and copying a TrueHD syncframe prefix. They now reuse `ParsableByteArray` wrappers over their existing buffers and a fixed syncframe scratch array, matching the allocation pattern in Nuvio's newer `HdmvPgsReader`/`HdmvTrueHdReader` implementations. Existing BDAV reader tests verify sample data, timestamps, chunking and seek reset behaviour.

The 1.8.0 host-test sources previously still referenced post-1.8 APIs even though the app source had been ported. Those stale tests were corrected; the 1.12-only duration-to-progress flag test was removed because that flag does not exist on 1.8.0. The pre-Gradle compatibility guard now checks both production and host-test source, all seven AAR fingerprints, matching Maven exclusions, the Dolby Vision functional-profile predicate and BDAV buffer reuse. CI now runs `:composeApp:testAndroidHostTest` before native setup and the expensive release APK build. The first execution of that gate caught two remaining references to the removed 1.12-only duration-to-progress flag in `NuvioApplication.kt` (the import and startup call). Both were removed; Media3 1.8.0 has no corresponding global flag. The preflight now rejects any such reference anywhere under Android main source.

### Recovery boundary and remaining evidence gaps

`setEnableDecoderFallback(true)` is enabled and covers decoder initialization failures. AndroidX [PR #3422](https://github.com/androidx/media/pull/3422), “Continue playback on another decoder when one fails mid-stream,” remains open and unmerged. Do not claim Media3's proposed renderer-native mid-stream recovery is present, and do not port an unmerged renderer recovery implementation speculatively.

Media3 1.8.0 does not provide the newer `StuckPlayerException` API. The current pinned stack classifies its supported IO/EOF and read-position failures; it does not have the newer upstream no-progress exception classification. The obsolete host tests asserting that unavailable API were removed rather than faked. This is a documented limitation until the custom AAR stack can be upgraded safely or an upstream-compatible recovery API is released.

The video is right that authored host tests are not device playback proof. Upstream PR #2747 has strong Xiaomi 15 extractor/device evidence, but it does not prove this fork's Dolby Vision under-report workaround on the Lenovo device in #761. Do not assign A+ field-quality or ship-confidence grades without a Dolby Vision-capable under-report device run, plus a separate SDR-only/HDR10/HLG device matrix. Existing player diagnostics record decoder initialization, video size, rendered first frame and dropped frames, but the current `onVideoInputFormatChanged` callback only updates frame-rate state; it does not log the full MIME/codec/color metadata. Community reports reinforce that decoder selection and display-mode handoff can fail separately. The next useful diagnostic is a targeted HDR/Dolby Vision format-change log (MIME, codec string, dimensions, color transfer/space, bit depth and whether static HDR metadata exists), emitted only for HDR/DV formats, followed by a real-device OSD check. Do not add broad per-frame telemetry.


## Engineering rules carried forward

- Treat the target branch and its actual callers as the source of truth; compare upstream, do not copy it blindly.
- Prove ordering, duplicate, freshness, fallback, profile and cancellation semantics before replacing a collection pipeline.
- Prefer bounded traversal when the caller consumes only a small prefix. Prefer a one-time index when the same stable list is searched repeatedly.
- A map/set has construction and memory costs. Do not replace a short list lookup on a tiny collection automatically.
- Avoid blanket conversion to `Sequence`; its iterator/function overhead can outweigh allocation savings, especially for short mobile lists and sorting/flattening pipelines.
- Do not conflate a structural complexity reduction with a measured user-visible speedup. Benchmark representative Android and iOS workloads when builds/benchmarks are authorised.
- Leave website-managed settings, UI/layout, animations, Liquid Glass Editor and navigation untouched during backend/data-path optimisation passes.
- Keep profile boundaries, authentication and cancellation behaviour intact. Avoid stale snapshots where the previous code deliberately rereads live state.

## Dependency context inspected

At the review baseline, `gradle/libs.versions.toml` specified Kotlin 2.4.10, Compose Multiplatform 1.13.0-beta01 and kotlinx.coroutines 1.10.2. No dependency or build configuration changes are part of this work.

## Previously implemented improvement batches

The following work was already present at the review baseline. Do not repeat it without finding a distinct new defect:

- **Library/watch progress:** one-pass identity resolution and progress projections; stable freshness/duplicate behaviour; targeted dirty-key and removal handling; efficient local deletion and embedded-stream candidate resolution.
- **Home hero projection:** reuses poster overlays and collects distinct hero candidates in source order.
- **Watched data:** one-pass watched normalization/snapshot operations; bulk watched-badge completion ID indexing; watched-key parsing without repeated split collections.
- **Anime episode mapping:** exact mapping priority, otherwise greatest earlier episode; first-in-input tie handling; direct regression coverage.
- **Stream ordering and auto-play:** one-pass group bucketing and candidate filtering; preserved preferred/debrid/add-on/plugin priority and binge-only behaviour.
- **Cloud progress lookup:** direct provider/file traversal; first exact file match and unambiguous single-playable-file fallback preserved.

## Documentation structure and update rule

`codebase-improvement-notes.md` is the active summary and recent-cycle log. Detailed records through 19 November 2026 have been moved, not deleted, to [the historical engineering-notes archive](codebase-improvement-notes-history-through-2026-11-19.md). The archive labels old handoff sections as historical so they are not mistaken for current tasks.

Add one section per genuinely new change. For a continuation or hardening of an existing change, update that existing section instead of copying its explanation into another near-duplicate entry. Keep measured results separate from source-level allocation/traversal claims. Before proposing work, check this active log and search the archive for the feature/path.
## Home and detail poster rails — reuse the parent poster-style snapshot (Cycle 94, 20 November 2026)

The high-traffic Home catalogue path already collected `PosterCardStyleUiState` once in `HomeCatalogRowSectionContent` to derive poster prefetch targets and row layout. However, every visible/prefetched `HomePosterCard` called `rememberPosterCardStyleUiState()` again, and the nested `NuvioPosterCard` called it again. The helper resolves a CompositionLocal when present, otherwise it subscribes to `PosterCardStyleRepository.uiState` with `collectAsState()`. The detail poster rail had the same parent snapshot available but did not pass it through.

Changed:
- Added an optional `posterCardStyle: PosterCardStyleUiState?` input to `HomePosterCard` and `NuvioPosterCard`.
- Each component resolves the optional input once and retains the repository-backed fallback for standalone callers.
- `HomeCatalogRowSectionContent` passes its already-collected snapshot through `HomePosterCard` to `NuvioPosterCard`.
- `DetailPosterRailSection` passes its existing screen-level snapshot through the same path.
- Card sizing, image selection, fallback art, labels, watched badges, keys, click handling and the visual layout are unchanged.

This removes the redundant per-card style-state reads/Flow collection fallback from Home catalogue and detail poster rails. The performance claim is limited to reducing repeated state reads and avoiding up to two additional fallback `collectAsState()` calls per composed card when no poster-style CompositionLocal provider is active; no frame-time or scroll benchmark was run, so no millisecond improvement is claimed. Other callers that do not supply a shared snapshot preserve the previous behavior.

Added `scripts/tests/test-home-poster-style-propagation.sh` and wired it into `scripts/tests/test-nuvio-phone-benchmark.sh`. The guard protects both caller pass-through paths, the nested pass-through, and the standalone fallback.

### Evidence and verification boundary

- Android Developers [Compose performance best practices](https://developer.android.com/develop/ui/compose/performance/bestpractices) recommends hoisting shared Flow collection and CompositionLocal reads above lazy layouts and passing resolved values to item composables.
- Android Developers [Where to hoist state](https://developer.android.com/develop/ui/compose/state-hoisting) recommends placing state at the lowest common ancestor and passing immutable state to consumers.
- Context7 was queried for Compose state collection and the exact pinned Coil 3.6.3 Compose API. Coil's official 3.6.3 documentation confirms that `AsyncImage` is restartable/skippable and should remain the normal choice; this change does not replace it or modify image requests.
- The focused shell guard was exercised against an old-structure fixture and failed at the expected missing-parameter assertion (RED). It was then exercised against a fixture representing the updated pass-through structure and passed (GREEN). These checks are isolated fixtures, not execution of the committed regression file against a full local repository.
- The updated production sources, aggregator wiring, test guard and engineering note were re-fetched from GitHub for static review. The committed shell regression was not run from a complete checkout; no Kotlin compilation, Gradle test, build, CI, APK, device run, Macrobenchmark or Perfetto capture was performed.

## Library vertical poster rows — resolve row slices on demand (Cycle 95, 20 November 2026)

The Saved Library's vertical layout stores one sorted, filtered and deduplicated LibraryVerticalProjection.entries list. Its LazyColumn previously called projection.entries.chunked(columns) when declaring content. Kotlin's chunked operation eagerly creates an outer list and one list for every row, even though the LazyColumn virtualizes row composition and only needs a small visible/prefetched window.

Changed:
- Added LibraryVerticalProjection.rowCount(columns) and rowAt(index, columns).
- rowAt returns a bounded subList view of the already-sorted entries; it validates the row index before offset arithmetic and uses Long arithmetic for the offset/end calculation.
- libraryVerticalContent now uses items(count = ...) and resolves only the requested row in the item lambda.
- Preserved the exact first-entry-based row key, existing row content type, row conversion, custom poster handling, watched state, callbacks, ordering and filtering.
- Existing entries remains available for current callers and tests.

This removes the eager outer row-list plus per-row list allocations from the vertical LazyColumn content declaration. It does not remove the flattened projection itself or its sort/filter/dedup work, and it does not change MetaPreview conversion within a composed row. The benefit scales with the number of rows compared with the visible/prefetched row window; it has not been measured on-device, so no frame-time or percentage gain is claimed.

Added scripts/tests/test-library-vertical-row-window.sh, which protects indexed row count/access, stable row-key identity and the removal of eager chunked(columns). It is invoked by scripts/tests/test-nuvio-phone-benchmark.sh. Added unit-test cases for row ordering, final partial rows, invalid indices and invalid column counts.

### Evidence and verification boundary

- The branch's existing LibraryDisplaySettingsTest already protects vertical projection section selection, type filtering and sort ordering. The added unit cases exercise the new row access contract.
- Android Developers [Compose performance best practices](https://developer.android.com/develop/ui/compose/performance/bestpractices) recommends avoiding unnecessary calculation and collection work during composition and virtualized list use. The source change removes full-projection chunking from the lazy item provider.
- Context7 was queried for the pinned Compose Multiplatform API surface; the available result exposes key-based lazy item patterns but did not include the exact 1.13.0-beta01 lazy-list API version. This change uses the existing LazyListScope.items(count, key, contentType) form already present elsewhere in this repository, so it introduces no new framework API or dependency.
- Exa search checked official Android guidance on lazy layout item composition and remember; it also reinforced avoiding micro-optimizing small non-lazy Row loops, so no such changes were made.
- GitHub source was re-fetched after editing for static inspection. No local complete checkout was available to execute the committed unit test or shell regression against production files. No Kotlin compilation, Gradle test, build, CI, APK, device run, Macrobenchmark or Perfetto capture was started.

## Home Continue Watching / Next Up — single-pass completion aggregation (Cycles 96–97, 20 November 2026)

`WatchingState.latestCompletedBySeries` previously created separate progress/watched `groupBy` maps, retained per-content record lists, and invoked a resolver that filtered those groups again and built another completion-marker list to select one maximum. Home Next Up calls this calculation from a `remember` block keyed by progress, hidden-content, watched-history and preference inputs; it is a recomputation on meaningful input changes, not ordinary poster-row scrolling.

Final implementation:
- One `LinkedHashMap<WatchingContentRef, WatchingCompletedEpisode?>` records exact first-seen `(type, id)` order and the best completion for each key. A null value retains a key first seen in incomplete progress without incorrectly including it in the result.
- Progress entries pass through `normalizedCompletion()` and the existing `shouldUseAsCompletedSeedForContinueWatching()` eligibility check. Watched timestamps still pass through `normalizeWatchedMarkedAtEpochMs`.
- The accumulator applies the existing furthest-season/episode or latest-timestamp comparator. Equal comparator values keep the first candidate, matching the original `maxWithOrNull` selection.
- The final non-null result map is populated directly in accumulator order. No separate ordered key set, grouped record lists, per-series completion-marker lists or intermediate key/value-pair list remains.

This removes grouped-list allocations and repeated scans while preserving ordering and completion policy. The source-level saving is concrete; no runtime percentage or frame-time gain is claimed.

Regression coverage includes both selection policies, interleaved series, exact type/ID identity, timestamp normalization, the existing 200-series × 80-episode watched-history case, first-seen order when completion appears later, and omission of incomplete-only keys.

### Evidence and verification boundary

- Kotlin's official [collection grouping documentation](https://kotlinlang.org/docs/collection-grouping.html) describes `groupBy` as constructing per-key lists; the direct map accumulator retains only the required maximum value.
- Exa cross-checked Android Developers [Compose performance best practices](https://developer.android.com/develop/ui/compose/performance/bestpractices). The Home caller already memoizes this derived data by its source inputs, so an additional Compose cache was not added.
- Context7 was used to check Kotlin collection grouping/aggregation documentation. The project pins Kotlin 2.4.10; no newer or version-specific API and no dependency were introduced.
- The updated source and regression tests were reviewed remotely. They have not been executed: no complete local checkout is available, and no Gradle test/build, CI, device run or Macrobenchmark was authorised.
## Cloud Library search — filter provider lists without flattening (Cycle 98, 20 November 2026)

`cloudLibraryContent` is the `LazyListScope` content builder for the Cloud Library. The search query is an input to the library screen, so each query update recomputes its projection. Previously the path materialized `CloudLibraryUiState.items` through `providers.flatMap`, then allocated additional provider-filtered and type-filtered lists before producing the text-filtered result. `reconcileCloudLibrarySelectedItemKey` separately accessed the same flattening getter to validate the current selection.

Changed:
- Added `projectCloudLibraryItems`, which reads each provider's existing item list directly. Its first pass collects available types from items whose own `providerId` matches the effective provider; its second pass applies the same item-level provider predicate before building the final filtered result.
- Kept available-type ordering by enum ordinal, provider/item encounter order, stale selected-type fallback to no type filter, trimmed query behavior, case-insensitive item-name matching and nested-file-name matching.
- Changed selected-item reconciliation to search provider item lists directly, avoiding a separate flattened list allocation.
- Kept `CloudLibraryUiState.items` available for existing callers; this hot UI path no longer depends on it.
- Added common regression cases for provider isolation/order, item-name and file-name search, unavailable selected types, valid type filtering, selection reconciliation, null-key no-iteration behavior and item-level provider ID mismatch.

This removes the full flattened catalog copy and intermediate filter lists from the query-update path, and removes the second flattened copy used by selection validation. The final `filteredItems` list and sorted type list remain because the lazy list and toolbar consume them. No cache keyed by the flattened list was added: that getter creates a fresh list, making it a poor stable memoization key. No user-visible filtering or playback behavior was intentionally changed.

### Evidence and verification boundary

- Kotlin's official [collection filtering documentation](https://kotlinlang.org/docs/collection-filtering.html) and [collection transformations documentation](https://kotlinlang.org/docs/collection-transformations.html) describe collection operations that return new lists; Context7 also checked Kotlin grouping/collection documentation. The implementation uses direct nested traversal and one destination list rather than a chain of intermediate list results.
- Exa checked Android Developers [Compose performance best practices](https://developer.android.com/develop/ui/compose/performance/bestpractices), including guidance to keep expensive collection transformations out of frequently recomposed UI and to avoid unnecessary `remember` keys for large collections.
- The dependency catalog pins Kotlin 2.4.10 and Compose Multiplatform 1.13.0-beta01. This change uses only existing Kotlin collection operations and does not add framework APIs or dependencies.
- The added `CloudLibraryFilterTest` and existing Cloud Library tests have not been executed; source and test files were statically reviewed from GitHub. No Gradle test/build, CI, device run or benchmark was started. This is a structural allocation/traversal improvement, not a measured performance result.

## Cloud Library — skip selected-item scan when no item is selected (Cycle 99, 20 November 2026)

After Cycle 98, the normal Cloud Library browse state still called `filteredItems.firstOrNull { it.stableKey == selectedCloudItemKey }` on every filter recomposition. `selectedCloudItemKey` is nullable and defaults to null in the Library screen. With no selection, the predicate could never match, but it still traversed the full filtered list and evaluated the interpolated `stableKey` getter for each item.

Changed:
- Added `findCloudLibraryItemByKey`, which returns immediately when the selected key is null and otherwise retains the original first-match lookup.
- Replaced the unguarded `firstOrNull` call in `cloudLibraryContent` with the helper.
- Added a common test whose list throws if accessed, proving the null-key path must return without reading or iterating the list; retained assertions for matching and unknown non-null keys.

This removes an avoidable O(n) scan and per-item stable-key string construction from the ordinary no-selection browse path. It does not change the selected-item path or list ordering. No time/percentage gain is claimed.

### Verification boundary

- The regression source was added before the production helper, then both were statically re-read from GitHub after integration. The common tests were not executed because no complete local checkout is available; no Gradle tasks, build, CI or benchmark were run.


## Search catalogue projections — ordered single-pass builders (Cycles 100–101, 20 November 2026)

The Search repository built per-addon request/source lists with repeated eager collection transformations: mapNotNull created addon/manifest pairs, flatMap flattened each addon's catalog results, and nested filter/map calls created additional lists. Search request projection runs after settled query changes; Discover source projection runs when its source configuration is refreshed.

### Cycle 100 — Search request projection

- Replaced the addon/manifest pair projection, per-addon capability filter and mapped-list flattening with one buildList and nested source-order loops.
- Preserved missing-manifest skipping, the exact supportsSearch() predicate, query propagation, pagination support, and addon/catalog encounter order.
- Exposed the pure builder internally so the existing SearchRequestStateTest can assert the actual projection without initiating network requests.

### Cycle 101 — Discover source projection

- Replaced the corresponding addon/manifest pair and per-addon filter/map/flatten chain with one buildList and nested source-order loops.
- Preserved missing-manifest skipping, the exact supportsDiscover() predicate, stable source keys, addon display metadata, genre options/required state, pagination support, and source order.
- Extended the same request-state test suite to cover supported/unsupported catalogs, required genre options and empty required-genre rejection.

Both changes reduce temporary collection materialization while retaining the final list consumed by the repository. They do not change network concurrency, partial search publication, cancellation/generation handling, cache keys, request signatures or UI rendering. No runtime time, allocation count or user-visible speedup is claimed without profiling.

### Evidence and verification boundary

- Context7 checked the Kotlin standard-library collection builder and transformation documentation for the project's pinned Kotlin 2.4.10 line. The implementation uses established buildList and direct nested loops; no experimental API or dependency was added.
- Exa cross-checked the official [Kotlin collection transformations](https://kotlinlang.org/docs/collection-transformations.html), [collection builders](https://kotlinlang.org/docs/constructing-collections.html) and [Sequences](https://kotlinlang.org/docs/sequences.html) guidance. The first two explain that transformations create new collections and that builders support direct population; the Sequence guide notes its lazy pipeline overhead can matter for smaller collections, so this change does not blanket-convert the paths to sequences.
- Regression tests were committed before the production builder changes. They cover stable order, query and addon metadata, search/discover capability filters, pagination and genre metadata. They were not executed: no Gradle test, build, CI, device run or benchmark was started.
- The final production source and test additions were re-fetched from the remote branch and checked for the new single-pass builders, absence of the old builder chains, retained capability predicates, expected constructor fields and regression assertions. This was an author static self-review; no subagent-dispatch tool was available. It is not compilation or runtime verification.

## MetaDetails parser collection projections — ordered name merge and season poster maps (Cycles 102–103, 20 November 2026)

Two independent MetaDetails parsing paths created avoidable intermediate collections while building final consumer-facing values. These changes keep the parser API and parsed values unchanged.

### Cycle 102 — director and writer name merge

- Replaced each `(topLevel + extra + linked).map(trim).filter(notBlank).distinct()` chain with one shared ordered merge helper using a membership set and one result list.
- Preserved group precedence (top-level, app extras, linked credits), first-seen order, trimming, blank exclusion and case-sensitive duplicate handling.
- Added parser-level coverage for exact duplicates, case-only distinctions, whitespace and ordering across all three source groups.

### Cycle 103 — season poster maps

- Replaced the episode-season `mapNotNull/filter/distinct/sorted` chain with one `buildSet` traversal followed by a single sort; count positive seasons without materializing a separate filtered list.
- Build positional poster maps directly rather than creating indexed pairs and converting them with `toMap`.
- Build keyed poster maps directly with `buildMap`, preserving invalid-entry skipping and last-value-wins when different numeric key strings parse to the same season number.
- Added coverage for numeric key aliases, overwrite precedence, invalid keys, blank/null/object values and keyed-map precedence. Existing positional tests continue to cover specials, sparse seasons, duplicate episode seasons and null poster slots.

These are structural allocation reductions in the metadata parsing path; no parsing-time or memory percentage is claimed without measurement. No public API, JSON field precedence, player behavior, UI or dependency was changed.

### Evidence and verification boundary

- Context7 checked Kotlin standard-library buildSet/buildMap semantics and insertion-order behavior against the Kotlin documentation. The project pins Kotlin 2.4.10; only established common standard-library APIs are used.
- Exa cross-checked official [Kotlin collection transformations](https://kotlinlang.org/docs/collection-transformations.html), [collection builders](https://kotlinlang.org/docs/constructing-collections.html), and [collection types](https://kotlinlang.org/docs/collections-overview.html). Kotlin documents transformation results as new collections; builders support direct population, and the default linked set/map implementations preserve insertion order.
- Regression tests were added before their corresponding production changes, but were not executed because the instruction forbids builds/CI and no test execution was authorized. Consequently, red/green behavior and compilation remain unverified.
- Final source/test files and commit diffs were re-fetched from GitHub and statically reviewed. No independent reviewer agent was available in this session; this was author self-review only.

## Search history and Library provider rank projections — bounded traversal and direct map construction (Cycles 104–106, 20 November 2026)

Three small collection paths still performed work that their consumers did not need. These changes preserve public APIs, ordering and selection semantics; they only remove avoidable traversal or intermediate collection materialization.

### Cycle 104 — stop search-history normalization at its output limit

- `normalizeSearchHistoryEntries` previously continued iterating the full decoded history after collecting the requested number of unique entries. The result could no longer change once the limit was reached.
- Changed the traversal to stop immediately at the limit.
- Added a regression input whose third element throws, proving that a two-entry result does not read beyond its required prefix.
- The configured repository limit remains 10; this is a bounded-work improvement for oversized or legacy stored payloads, not a claim that ordinary ten-entry history is a major hotspot.

### Cycle 105 — build the updated search history without concatenating lists

- `applySearchHistoryEntry` previously allocated `listOf(query) + current` and then passed that temporary list through normalization.
- It now appends the trimmed query first and traverses existing entries directly into the final bounded result, using the same case-insensitive duplicate check and minimum query length.
- Added a regression input that throws if the existing history is read beyond the number of entries needed to fill the result.
- Preserved query-first order, trim behavior, case-insensitive de-duplication, limit handling and the existing immutable return value.

### Cycle 106 — construct provider rank maps directly

- The combined provider-order Flow previously converted each emission with `mapNotNull { ... }.toMap()`, materializing an intermediate pair list before creating the final rank map.
- Replaced that conversion with `buildMap` and a direct loop. Null provider results remain omitted; non-null entries retain the source order.
- Extended the horizontal-list regression to assert provider-key encounter order as well as independent rank values for each list.

### Evidence and verification boundary

- Context7 checked the Kotlin standard-library builder and traversal documentation for the pinned Kotlin 2.4.10 line. The changes use established `buildList`/`buildMap` APIs and direct iteration; no new dependency or framework API was introduced.
- Exa cross-checked the official [Kotlin collection builders](https://kotlinlang.org/docs/constructing-collections.html), [collection operations](https://kotlinlang.org/docs/collection-operations.html), and [buildList API](https://kotlinlang.org/api/core/kotlin-stdlib/kotlin.collections/build-list.html). The documentation confirms that builders populate a destination collection and that ordinary transformation operations return new collections.
- Regression assertions were committed before their corresponding production changes. They were not executed: no Gradle tests, builds, benchmarks, device runs or CI were started.
- Production and test files plus this note were re-fetched from GitHub for static review. This was author self-review; no independent reviewer agent was available. No runtime performance percentage or user-visible latency claim is made.

## Home shuffle and Continue Watching data projections — indexed progress and fused filtering (Cycles 107–108, 20 November 2026)

This cycle pair changes only common Kotlin data-processing helpers. No Compose UI source, layout, component, modifier, styling, navigation, interaction or presentation model was changed.

### Cycle 107 — index episode progress once for Home shuffle resume selection

- `applyHomeShuffle` previously scanned the complete progress list separately for each resumable Home item using `progress.filter(...).maxOfOrNull(...)`.
- Built a lookup of the latest update timestamp per exact parent metadata ID, season and episode in one traversal, then used constant-time map lookups while selecting the latest resumable item per show.
- Preserved the prior missing-match default of zero, maximum timestamp behavior (including negative timestamps), parent/season/episode identity, group encounter order and the existing `maxBy` tie behavior.
- Added a regression test with an instrumented progress list. It asserts the same latest episode is selected and that progress is traversed once rather than once per candidate item.

### Cycle 108 — remove intermediate lists from Continue Watching result projection

- The final projection previously built an identity list before converting it to a set, then created two successive filtered lists.
- Changed identity collection to `mapTo(mutableSetOf())` and combined identity membership with the existing active-progress predicate in one filter pass.
- Kept the domain selector, identity keys, completion/in-progress predicate, and descending `lastUpdatedEpochMs` sort unchanged.
- Added coverage combining completed and active entries to pin the visible active-result order.

### UI and behavior boundary

- No UI files were edited. No composable, component, layout, style, animation, navigation or user interaction code was touched.
- The intended user-facing item selection and ordering remain the same; these are internal data projection changes only. They do not add or remove UI elements or alter their appearance.
- No measured frame-time, latency or allocation percentage is claimed.

### Evidence and verification boundary

- Context7 checked Kotlin collection filtering and destination collection operations against the project's pinned Kotlin 2.4.10 line. Exa cross-checked the official [Kotlin collection filtering](https://kotlinlang.org/docs/collection-filtering.html), [collection operations](https://kotlinlang.org/docs/collection-operations.html), and [filterTo API](https://kotlinlang.org/api/core/kotlin-stdlib/kotlin.collections/filter-to.html) references.
- Regression tests were committed before their production changes. They were not executed because no test/build execution was authorized. Compilation and runtime behavior therefore remain unverified.
- The production and test sources and this note were re-fetched from GitHub for static review. This was author self-review; no independent reviewer agent was available.

## MetaDetails embedded proxy headers — direct map construction (Cycle 109, 20 November 2026)

`JsonObject.stringMap()` is used to parse request and response proxy headers for embedded video streams. It previously built a temporary list of key/value `Pair` objects with `mapNotNull`, then copied those pairs into the final map with `toMap`.

Changed:
- Populate the final map directly with `buildMap` and `put`.
- Preserve the original primitive-only acceptance rule, whitespace-only value exclusion, untrimmed header values, JSON entry encounter order and exact header keys.
- Added a parser regression case covering both request and response headers with multiple entries.

This removes the intermediate mapped pair list and per-entry pair objects from this proxy-header parsing path. It does not change network request behavior, header normalization or stream selection. No runtime timing or allocation percentage is claimed.

### Evidence and verification boundary

- Context7 checked Kotlin's standard-library `buildMap` and map insertion semantics for the project's Kotlin 2.4.10 dependency line. `buildMap` returns a read-only map populated directly; the default linked map preserves insertion order.
- Exa checked official Kotlin [collection builders](https://kotlinlang.org/docs/constructing-collections.html), [collection transformations](https://kotlinlang.org/docs/collection-transformations.html) and [buildMap API](https://kotlinlang.org/api/core/kotlin-stdlib/kotlin.collections/build-map.html). The docs confirm that `mapNotNull` creates a result collection, `toMap` consumes pairs, and `buildMap` supports direct population.
- Regression coverage was added before the production change. No tests, Gradle tasks, builds, CI, device runs or benchmarks were run, per the explicit authorization boundary. Compilation and runtime behavior remain unverified.
- The final production source and regression test were re-fetched from GitHub and statically inspected. This is author review, not an independent review or runtime verification.

## MetaDetails CSV name parsing — fuse trim and blank filtering (Cycle 110, 20 November 2026)

`JsonObject.stringListOrCsv()` handles comma-separated director, writer and cast values. Its CSV branch previously called `split`, `map(String::trim)` and `filter(String::isNotBlank)`, creating two additional intermediate lists after tokenization.

Changed:
- Retained the same comma splitting, then trim and blank-check each token directly into one `buildList` destination.
- Preserved token order, case, trimming, empty-token removal and the existing array-valued JSON path.
- Reused the existing parser regression coverage for comma-separated directors, writers and cast, including whitespace and blank tokens; no duplicate test fixture was added.

This removes the intermediate trimmed and filtered lists from CSV metadata parsing. The split token list and final result remain; this is a bounded allocation reduction, not a claim of zero-allocation parsing or measured latency improvement.

### Verification boundary

- Context7 and Exa evidence recorded in Cycle 109 applies to the same pinned Kotlin 2.4.10 collection-builder semantics; this change introduces no new API or dependency.
- Existing parser regression cases were inspected remotely but not executed. No tests, Gradle tasks, builds, CI, device runs or benchmarks were started.
- The updated source and active note were re-fetched from GitHub for static review; compilation and runtime behaviour remain unverified.

## StreamParser proxy headers — direct map construction (Cycle 111, 20 November 2026)

`StreamParser` parses provider-supplied proxy request and response headers for selectable stream results. Its `JsonObject.stringMap()` duplicated the same `mapNotNull` → `Pair` list → `toMap` allocation pattern removed from `MetaDetailsParser` in Cycle 109.

Changed:
- Populate the returned map directly with `buildMap` and `put`, removing the intermediate pair list.
- Preserve primitive-only values, whitespace-only exclusion, untrimmed header values, exact key casing and source entry order.
- Added a focused regression case covering multiple headers, blank values, null values and nested-object values, including the retained key order.
- Existing tests for proxy response headers and forcing `notWebReady` remain unchanged.

This applies the same verified collection-builder approach to the separate stream-provider parsing path. It does not alter stream eligibility, proxy behavior, network requests or header normalization. No runtime performance percentage is claimed.

### Evidence and verification boundary

- Context7 resolved the Kotlin documentation and checked `buildMap` common standard-library semantics for the project's Kotlin 2.4.10 line.
- Exa cross-checked official Kotlin [buildMap API](https://kotlinlang.org/api/core/kotlin-stdlib/kotlin.collections/build-map.html), [collection transformations](https://kotlinlang.org/docs/collection-transformations.html), [mapNotNull API](https://kotlinlang.org/api/core/kotlin-stdlib/kotlin.collections/map-not-null.html) and [collection builders](https://kotlinlang.org/docs/constructing-collections.html). These confirm direct builder population and that `mapNotNull` returns a separate list.
- Regression coverage was added before the production change. No tests, Gradle tasks, builds, CI, device runs or benchmarks were executed, per the authorization boundary; compilation and runtime behavior remain unverified.
- Final source, test and existing engineering notes were re-fetched from GitHub and statically reviewed. This was author self-review; no independent reviewer agent was available.

## MetaDetails app_extras cast CSV — direct person-list construction (Cycle 112, 20 November 2026)

The primitive-string branch of `JsonObject.people("cast")` parsed comma-separated `app_extras.cast` values with `split → map(trim) → filter(notBlank) → map(MetaPerson)`. This materialized three transformation results before returning the final people list.

Changed:
- Retain the same comma tokenization, then trim and reject blank tokens while adding `MetaPerson` values directly to one `buildList`.
- Preserve encounter order, case, duplicate entries, trimming and blank exclusion.
- Added a parser regression case for leading/trailing whitespace, empty tokens and duplicate cast names.

This removes the intermediate trimmed-string, filtered-string and mapped-person lists from this CSV path. The split token list and final result remain; no runtime latency or allocation percentage is claimed. JSON-array cast parsing and all director/writer paths are unchanged.

### Evidence and verification boundary

- Context7 checked Kotlin standard-library collection operations and the stable `buildList` builder. The project remains pinned to Kotlin 2.4.10; no dependency or API change was introduced.
- Exa cross-checked the official Kotlin [buildList API](https://kotlinlang.org/api/core/kotlin-stdlib/kotlin.collections/build-list.html), [collection builders](https://kotlinlang.org/docs/constructing-collections.html) and [collection transformations](https://kotlinlang.org/docs/collection-transformations.html). The docs confirm builder population and that map/filter transformations return new collections.
- Regression coverage was committed before the production change. No tests, Gradle tasks, builds, CI, device runs or benchmarks were executed, per the authorization boundary; compilation and runtime behavior remain unverified.
- Production, test and note files were re-fetched from the target branch for final static review. This is author self-review; no independent reviewer agent was available.

## MetaDetails cast merge — avoid temporary top-level person projection (Cycle 113, 20 November 2026)

The cast parser converted top-level cast names to a temporary `List<MetaPerson>` with `map`, then immediately traversed that list inside `mergePeople`. The merge helper only needs each name to create or enrich the final keyed result.

Changed:
- Pass the already-parsed top-level cast names directly into `mergePeople`.
- Append app-extras people, top-level names and linked cast entries in the original precedence order.
- Keep the existing case-insensitive merge key, first-seen output order, normalized display name, and first-non-null role/photo enrichment behavior.
- Added a regression test asserting order, case-insensitive duplicate collapse, and preservation of app-extras role/photo metadata.

This removes one intermediate mapped list and its temporary top-level `MetaPerson` instances. The original names list and final merged result remain. No output, metadata precedence, or public API change is intended; no runtime speedup is claimed.

### Evidence and verification boundary

- Context7 checked Kotlin 2.4.10 collection transformation semantics and iteration-order behavior. Exa cross-checked the official [collection transformations](https://kotlinlang.org/docs/collection-transformations.html) and [collection builders](https://kotlinlang.org/docs/constructing-collections.html) documentation.
- The new regression test was committed before the production change. No tests, Gradle tasks, builds, CI, device runs or benchmarks were executed; compilation and runtime behavior remain unverified.
- Source, test and notes were re-fetched from GitHub for static self-review. No independent reviewer agent was available.

## Addon manifest resources — single-pass parse and blank-name filtering (Cycle 114, 20 November 2026)

`AddonManifestParser.resources()` previously mapped every manifest resource into an `AddonResource` and then filtered blank names, creating an intermediate list that was immediately discarded.

Changed:
- Parse each resource and append it directly to a `buildList` only when its name is nonblank.
- Preserve primitive resource handling, object resource parsing, inherited default types and ID prefixes, explicit per-resource overrides, and original resource order.
- Added parser coverage for primitive and object resources, blank primitive-name filtering, default metadata inheritance and explicit overrides. Object resources with missing or blank required names continue to fail validation before filtering.

This removes the intermediate all-resources list while retaining the final filtered list. It does not change manifest acceptance rules or addon capabilities. No runtime parsing-time or allocation percentage is claimed.

### Evidence and verification boundary

- Context7 checked Kotlin 2.4.10 collection builder and transformation semantics. Exa cross-checked the official [buildList API](https://kotlinlang.org/api/core/kotlin-stdlib/kotlin.collections/build-list.html), [collection builders](https://kotlinlang.org/docs/constructing-collections.html) and [collection transformations](https://kotlinlang.org/docs/collection-transformations.html).
- Regression coverage was added to `main-build-testing` after the production change because the initial file-create request used the repository default branch; that misplaced test file was immediately removed from `enhanced`, then recreated on the target branch with the corrected primitive-only blank-name fixture. No tests, Gradle tasks, builds, CI, device runs or benchmarks were executed; compilation and runtime behavior remain unverified.
- Production source, tests and this existing engineering note were re-fetched from GitHub for static self-review. No independent reviewer agent was available.


### Startup Profile and benchmark review — 20 November 2026

Reviewed the live Android Baseline Profile and startup benchmark path across the producer module, app build variants, Java profile journeys, shared readiness helper, desktop runner, LADB runner, manual-only GitHub Actions workflow and existing regression guards.

- The profile collection split is consistent: launcher startup contributes to both the Startup Profile and Baseline Profile; the separate Home browse journey contributes Baseline Profile rules only. The R8 benchmark variant is isolated from production under the `.benchmark` application ID, and profile capture uses the matching non-minified variant.
- The benchmark implementation has three cold-start arms, each configured for ten measured iterations: no compilation; partial compilation without the profile and three warm-up iterations; and partial compilation requiring the packaged profile. Both StartupTimingMetric and ArtMetric are requested. The phone runner already validates all three result names, TTID/TTFD data and per-iteration output.
- Hardened the desktop runner's result gate so each flavor log must contain all three JUnit case names and at least three occurrences of each expected TTID, TTFD and ART metric before the run is summarized.
- Corrected the workflow-generated `START-HERE.txt`, which previously described only the no-compilation and profile-enabled arms. It now documents the middle partial-without-profile arm and three warm-up launches, matching the source and LADB runner.
- Updated the existing Baseline Profile regression guard to protect desktop-runner case/metric validation and the generated phone instructions. No separate guide was added.
- Added a source guard requiring `SentryInitializer.start(application)` exactly once inside the measured `Nuvio.Startup.preSuper` block and before `super.onCreate`, preserving both the trace boundary and early crash-capture ordering.
- Wired `test-android-startup-initialization.sh` into the existing `test-nuvio-phone-benchmark.sh` aggregator. The initialization guard (including the app-icon and startup-trace checks) was previously present but not reached by that aggregate path; the manual workflow invokes the aggregator, so this closes a real regression-coverage gap.
- Corrected the Startup Insights version guard to check `androidx-benchmark-macro = "1.6.0-alpha02"` rather than the separate Baseline Profile Gradle plugin alias `androidx-benchmark = "1.5.0"`. No dependency versions were changed.
- Rechecked the pinned UI Automator 2.4.1 scroll-to-element contract and Activity Compose `ReportDrawnWhen` behavior. The Home browse wait and Activity TTFD bridge use the documented APIs; no source change was warranted.
- Confirmed the main-manifest `<profileable android:shell="true" />` is intentional for release-like profiling: Android's official Macrobenchmark and profiling guidance requires a profileable target and explicitly describes the low-overhead release configuration. It was not removed from production variants.
- The active notes and historical archive remain the intentional summary/archive split. The older startup incident log, design documents and implementation plans have distinct historical purposes; no new guide or duplicate notes file was created, and no historical record was deleted.

### Review and verification boundary

- Checked exact pinned versions: AGP 9.4.0, Gradle 9.8.2, Baseline Profile plugin 1.5.0, Macrobenchmark 1.6.0-alpha02, UI Automator 2.4.1, ProfileInstaller 1.4.1 and Activity 1.12.2.
- Cross-checked the API and metric contracts with Context7 and current Android Developers documentation/release notes. Macrobenchmark's StartupTimingMetric supplies TTID and TTFD; its JSON stores per-iteration runs and median/minimum/maximum statistics. The benchmark uses physical-device cold launches and the profile is required explicitly in the profile arm.
- Re-fetched all changed files and the current branch state after the edits for static review. No build, Gradle task, shell test, CI, instrumentation, profile collection, device benchmark or Perfetto capture was run, as requested. The edits are therefore statically reviewed but not executed or compiled. No runtime startup improvement is claimed.
- This was a source-level self-review; no independent reviewer agent was used.

## Addon manifest logo URLs — preserve origin for root-relative and scheme-relative paths (Cycle 115, 20 November 2026)

The manifest parser resolves addon-provided logo references against the manifest URL. Its previous root-relative branch derived the host by splitting the already-truncated manifest directory at the first slash. For a normal URL such as `https://addons.example.test/catalogs/addon/manifest.json`, that split returned `https:` rather than the origin, so `/images/logo.png` was incorrectly joined beneath the manifest directory. Scheme-relative references were also always forced to HTTPS instead of inheriting the manifest scheme.

Changed:
- Extract the manifest origin from the scheme/authority boundary and the directory from the manifest path, after removing query and fragment components from the base URL.
- Resolve root-relative paths against the origin, ordinary relative paths against the manifest directory, and scheme-relative paths with the manifest's own scheme.
- Preserve already-absolute HTTP(S) and data URLs unchanged; no URL library, dependency or public API was added.
- Added regression cases for a nested manifest with a query string and a root-relative logo, plus an HTTP manifest with a scheme-relative CDN logo.

This corrects concrete logo URL construction without changing the manifest transport URL or the resource/catalog parsing rules. The implementation intentionally covers the reference forms already handled by this helper; it does not claim to implement every RFC 3986 dot-segment normalization case.

### Evidence and verification boundary

- Exa checked RFC 3986 URI-reference semantics for root-relative and scheme-relative references. A scheme-relative reference inherits the base URI scheme; a root-relative reference replaces the path while retaining the authority.
- Context7 was consulted for Ktor URL handling, but its available documentation did not expose a direct common URL-reference resolution API for the exact pinned Ktor 3.4.1. No Ktor API was introduced; the targeted fix uses the existing string-based helper and no new dependency.
- Regression tests were committed before the production change. No tests, Gradle tasks, builds, CI, device runs or benchmarks were executed. The new cases and source were re-fetched for static review; compile/runtime verification remains outstanding.

## Stream provider parsing — ignore malformed optional JSON field types (Cycle 116, 20 November 2026)

`StreamParser` consumes JSON supplied by external addons. Its optional-field helpers used kotlinx.serialization's `jsonPrimitive` extension directly. That extension casts and throws when a field is actually a `JsonObject` or `JsonArray`; one malformed optional field (for example an object-valued stream name or array-valued file index) could therefore abort parsing of the entire provider response, including otherwise valid sibling metadata.

Changed:
- Read optional scalar fields through safe `as? JsonPrimitive` checks before accessing string, integer, long or boolean content.
- Apply the same safe primitive check to string and integer arrays, skipping only malformed elements while retaining valid entries in their original order.
- Preserve existing handling of valid primitive values, numeric-string fallback for integer/long fields, blank string filtering, proxy-header parsing and stream selection.
- Added a regression case containing object/array values across top-level stream fields, client-resolve metadata, parsed season/episode arrays and behavior hints, while asserting the valid stream and valid sibling values remain available.

This is a defensive parsing improvement for untrusted addon responses: malformed optional metadata no longer makes the whole stream list fail. It does not weaken validation of the required top-level JSON object or alter playback eligibility for valid responses.

### Evidence and verification boundary

- Context7 resolved kotlinx.serialization documentation, but the exact pinned 1.10.0 version was not listed in the available version set (1.9.0 and 1.11.0 were available). The official Kotlin JSON-elements documentation confirms that `jsonPrimitive` throws on a mismatched element type and that `JsonPrimitive`, `JsonArray` and `JsonObject` are distinct element types. The fix uses only stable type checks and casts; no dependency or serialization configuration changed.
- Exa cross-checked the official [Kotlin JSON elements documentation](https://kotlinlang.org/docs/serialization-json-elements.html) and kotlinx.serialization API references for `JsonPrimitive`.
- Regression coverage was committed before the production helper changes. No tests, Gradle tasks, builds, CI, device runs or benchmarks were executed. The source and regression file were re-fetched for static review; compilation and runtime behavior remain unverified.

## Catalog page loads — prevent cancelled and superseded requests from publishing (Cycle 117, 20 November 2026)

The catalog repository runs page requests on `Dispatchers.Default`, but previously identified the active operation only by `CatalogRequest` equality. A forced refresh of the same catalog keeps that key unchanged. The previous job is cancelled, but its `runCatching` converted the cancellation into a failure result; its failure handler could then pass the same-key check and overwrite the new request's loading/results state. The internal Library observer also checked only the request key before and after poster settings were loaded, leaving a same-key replacement window. The repository's active request and job references were plain mutable fields shared between caller and Default-dispatcher code.

Changed:
- Added request ownership checks that require both the immutable request key and the exact active `Job` identity. A same-key replacement can no longer inherit the previous job's permission to publish.
- Start jobs lazily, publish the new job reference before starting it, and clear the active reference before cancelling the previous job. This closes the window where a cancelled job could still appear current.
- Recheck ownership after suspending poster-settings loading and immediately before publishing the page or Library state.
- Rethrow `CancellationException` from page failure handling rather than converting cancellation into a visible catalog failure.
- Store the active job and request in AtomicFU atomic references. This makes the cross-dispatcher ownership reads/writes visible and atomic; the pinned catalog already includes AtomicFU 0.32.1, so no dependency was added.
- Added focused ownership tests for same-key/different-job replacement and changed request keys.

The correction affects cancellation/replacement state handling only. It preserves page requests, pagination offsets, merge/dedupe rules, poster selection and Library state projection. No speed or network-call reduction is claimed.

### Evidence and verification boundary

- The original code path was traced from `load` / `loadMore` through `fetchPage` and `observeInternalLibrary`: cancellation was captured by `runCatching`, and publication was guarded by request equality rather than operation identity.
- Context7 was queried for the project's pinned AtomicFU API; the version catalog specifies 0.32.1. The available API reference confirms volatile `AtomicRef.value` access and atomic `getAndSet`, which are used for the active request/job slots. Context7's coroutines results were from 1.10.1 because the exact pinned 1.10.2 was not listed.
- Exa checked the official [Kotlin cancellation guidance](https://kotlinlang.org/docs/cancellation-and-timeouts.html) and kotlinx.coroutines' [CancellationException/runCatching issue](https://github.com/Kotlin/kotlinx.coroutines/issues/1814). Both describe cancellation as control flow that must not be swallowed; the issue also documents why blindly treating every CancellationException as proof of the current job's cancellation is not universally correct. This repository rethrows the caught exception and independently guards request ownership.
- Added the regression test before the production change. No test, Gradle task, build, CI, device run or benchmark was executed. The test and implementation were re-fetched and statically reviewed; compilation and runtime verification remain outstanding.

## Metadata detail loads — cancel and fence stale addon/server responses (Cycle 118, 20 November 2026)

`MetaDetailsRepository.load` launched addon-backed loads without retaining their jobs. Navigating to another title or calling `clear()` did not stop the previous operation. The normal addon path could then publish its result or fallback error without checking whether its request was still selected. The server-backed path did check `activeRequestKey`, but a sequence such as A → B → A could make an old A job pass the key check again. Enrichment also wrote the shared metadata cache from inside `withContext(Dispatchers.Default)`, even though the cache is an ordinary mutable map owned by the repository's Main-dispatcher workflow.

Changed:
- Centralized active metadata load creation in a lazy-start helper that cancels the previous job, installs the new job identity and request key, then starts the new job.
- Added exact job-identity plus request-key checks before addon/server success and failure publication, and after suspending provider resolution, fetch and enrichment operations.
- Made `clear()` cancel and detach the active job before resetting the request key and UI state, preventing late responses from repopulating a cleared detail screen.
- Applied the same ownership fence to cached-base enrichment and server-backed details, not only the primary addon request path.
- Moved the enriched-cache write out of the `Dispatchers.Default` enrichment function and back to the repository's Main-dispatcher continuation after ownership is rechecked. This avoids concurrent mutation of the ordinary metadata cache from the worker dispatcher.
- Added focused tests proving that the same metadata key cannot authorize a superseded job and that a cleared/changed request is rejected.

This preserves the existing provider priority, timeout values, fallback behavior, metadata cache keys, enrichment settings and detail UI models. It changes which request is allowed to publish; it does not claim faster metadata fetching.

### Evidence and verification boundary

- The source review traced the normal addon path, cached-enrichment path, server-details path, `publishLoadedMeta`, `enrichForMetaScreen` and `clear()`. The stale-publication gap and off-dispatcher cache mutation were visible in those call paths.
- Context7's kotlinx.coroutines 1.10.1 documentation was checked for cancellation propagation and retrieving the current `Job` from `currentCoroutineContext()`; exact 1.10.2 docs were not available in the resolved version set. The implementation uses the stable `Job` identity contract and lazy coroutine start.
- Exa checked official Kotlin cancellation guidance and the kotlinx.coroutines issue linked above. A cancelled request must not continue publishing state; ownership checks also cover non-cooperative or already-completed work that returns after a newer request takes ownership.
- Added the regression test before the production change. No test, Gradle task, build, CI, device run or benchmark was executed. The production source and test were re-fetched for static review; compilation and runtime verification remain outstanding.

## Addon manifest parsing — ignore malformed optional values without discarding valid resources

**Engineering cycle:** 119

Addon manifests are supplied by external providers. The parser previously used the throwing `jsonPrimitive` and `jsonObject` convenience accessors for optional values and nested resource/catalog entries. A manifest containing a valid required header plus one optional field with the wrong JSON shape (for example, an object-valued `description`, array-valued `logo`, or scalar entry in `catalogs`) could therefore fail the entire manifest parse. A malformed item in `resources` or `catalogs` could also prevent valid sibling entries from being retained.

Changed:
- Replaced optional primitive access with safe `as? JsonPrimitive` checks for strings, booleans, integers and string arrays.
- Validate resource and catalog entries as `JsonObject` before reading them; skip malformed entries and entries missing their required per-entry identifiers.
- Validate nested catalog extras before reading their names/options, preserving valid extras in their original order.
- Treat a wrong-shaped `behaviorHints` value as absent defaults.
- Keep the top-level manifest object and required manifest identity fields strict; this does not turn an invalid manifest into a valid one.

Added a focused common test containing malformed optional values and mixed valid/invalid resource, catalog and extra entries. It asserts that valid sibling metadata remains available.

### Evidence and verification boundary

- The original failure path was traced through `resources`, `catalogs`, `behaviorHints`, `optionalString`, `stringList`, `boolean` and `int`: these used throwing subtype accessors on provider-controlled JSON.
- Context7 resolved kotlinx.serialization but did not offer the project's pinned 1.10.0 in its version list; the available official library documentation was queried at its listed version. It confirms that `jsonPrimitive` and `jsonObject` throw `IllegalArgumentException` when the element has a different JSON subtype.
- Exa independently returned the official [Kotlin JSON elements guide](https://kotlinlang.org/docs/serialization-json-elements.html) and the [kotlinx.serialization JsonElement implementation](https://github.com/Kotlin/kotlinx.serialization/blob/master/formats/json/commonMain/src/kotlinx/serialization/json/JsonElement.kt), confirming the subtype-cast behavior and the three distinct JSON element types.
- The new regression test and changed parser were re-fetched from `main-build-testing` and statically inspected. No test, Gradle task, build, CI, device run or benchmark was executed; compilation and runtime behavior remain unverified.

## Metadata response parsing — isolate malformed optional fields from valid detail data

**Engineering cycle:** 120

The metadata parser accepts responses from addon/provider services. Its scalar helpers and array readers used the throwing `jsonPrimitive` accessor for optional fields. A single wrong-shaped value in genres, director/cast lists, video fields, trailer fields or embedded stream metadata could throw while parsing the whole title, even when the required `id`, `type` and `name` and other sibling fields were valid. This is separate from stream-list parsing: it affects the detail metadata response and its nested credits, episodes, trailers and embedded streams.

Changed:
- Make optional string, integer, long and boolean reads use safe `JsonPrimitive` subtype checks.
- Filter malformed elements from string arrays and CSV/list-backed credit fields instead of throwing.
- Keep required title identity fields required; malformed required values still fail the metadata response rather than silently fabricating identity.
- Preserve valid links, people, videos, trailers, season posters and embedded streams when malformed optional siblings are present.

Added a focused common test with mixed valid and malformed metadata values across genres, credits, episode fields, trailers, behavior hints, season posters and embedded streams. It asserts that valid title and episode data survives.

### Evidence and verification boundary

- The parser was traced from `parse` through its scalar helpers, `stringList`, `stringListOrCsv`, people/credit parsing, video/trailer parsing and embedded stream parsing. The unsafe subtype reads were all optional-value paths; required identity remains strict.
- The same official Context7 and Exa JSON DOM references documented above apply: the convenience accessors throw for mismatched JSON subtypes, while explicit subtype checks let callers decide how to handle unknown structures.
- The changed parser and regression test were re-fetched from `main-build-testing`; static inspection confirmed the parser no longer calls `jsonPrimitive` and the regression case is present. No test, Gradle task, build, CI, device run or benchmark was executed; compilation and runtime behavior remain unverified.

## Home poster shelves — reuse duplicate-safe lazy keys across recompositions

**Engineering cycle:** 121

The shared `NuvioShelfSection` previously called `entries.withDuplicateSafeLazyKeys(key)` inside the `LazyRow` content builder. That helper performs a full key-counting pass, allocates a count map and occurrence map, then allocates a second list of wrapper entries. The work was repeated whenever the shelf content recomposed, even when its entries and key function were unchanged. This shared component is used by the Home catalog and continue-watching shelves, so the cost was in a high-visibility scrolling path.

Changed:
- Move duplicate-safe key derivation into a `remember(entries, key)` calculation outside the `LazyRow` DSL.
- Rebuild the key list only when the row entries or key function changes.
- Preserve the existing key values, duplicate suffix order, lazy item identity and item rendering paths. Unkeyed rows still use the original entries directly.

The existing duplicate-key regression test continues to cover deterministic key values and occurrence suffixes. No UI structure, prefetch window or visual behaviour was changed.

### Evidence and verification boundary

- The full path was inspected in `ShelfComponents.kt` and `DuplicateSafeLazyKeys.kt`: the key helper did two collection passes and created multiple temporary collections before the lazy items were declared.
- Context7 queried the official AndroidX Compose Runtime `remember(key1, key2)` reference. It confirms the cached calculation is reused while both keys remain equal and recalculated when either changes. Context7's Compose Multiplatform version list did not include the project's pinned 1.13.0-beta01, so the API reference was checked against the official AndroidX Compose Runtime reference rather than claiming an exact-version lookup.
- Exa returned the official [Compose performance best practices](https://developer.android.com/develop/ui/compose/performance/bestpractices), which explicitly demonstrates moving expensive list transformations out of lazy-list content and caching them with `remember`.
- The modified shelf source and existing key regression test were re-fetched from `main-build-testing` for static review. No test, Gradle task, build, CI, device run or benchmark was executed; runtime scroll smoothness and compilation remain unverified.

## Home catalog publication — cache custom-poster transformations for unchanged sections

**Engineering cycle:** 122

Home publishes progressively as catalog requests complete. In each publication, `publishCurrentState` previously reapplied the custom-poster URL pattern to every already-loaded section. `reapplyCustomPosterUrls` maps the full item list and reconstructs poster metadata even when the source section and active pattern have not changed. The existing per-publication map only avoided duplicate work between the visible rows and hero calculation in that single publication; it did not reuse the transformation for the next publication.

Changed:
- Added a bounded-by-active-catalog-key cache of transformed sections, keyed by catalog cache key, source section identity and active poster pattern.
- Reuse the transformed section across subsequent progressive publications while both the immutable source section and pattern remain unchanged.
- Recompute when a catalog refresh replaces the source section or when custom-poster settings change.
- Prune entries when the active catalog definition set changes and clear the cache when Home state is cleared.
- Protect cache reads, writes and pruning with AtomicFU's multiplatform `SynchronizedObject` lock because Home publication and settings refresh paths can run on different dispatchers.

Added a regression test asserting that an unchanged section/pattern reuses the same transformed object, while a changed pattern, replaced source section or pruned cache entry triggers transformation again.

### Evidence and verification boundary

- The repeated work was traced in `HomeRepository.publishCurrentState`: each call creates a fresh local overlay map, then invokes `reapplyCustomPosterUrls` for every section reached by both row publication and hero candidate selection. The catalog completion loop can publish multiple times as different sections arrive.
- The cache uses source object identity rather than structural section equality. A new fetch creates a new immutable `HomeCatalogSection`, and a pattern change is an explicit cache key; this avoids scanning full poster lists just to decide whether the cached transformation is reusable.
- Context7 queried the project's AtomicFU lock API. The available official reference documents `SynchronizedObject` and `synchronized` across JVM and Native; the project pins AtomicFU 0.32.1, but Context7 did not provide a version-specific 0.32.1 page. The cache only holds its lock for map access; poster transformation happens outside the critical section.
- Exa's official Compose performance guidance was also used for Cycle 121. No performance percentages or frame-time improvements are claimed here: this change removes repeated full-section poster transformations from unchanged progressive publications, but the actual user-visible effect still requires a permitted device benchmark.
- The new cache regression test and modified production files were re-fetched from `main-build-testing` and statically reviewed. No test, Gradle task, build, CI, device run or benchmark was executed; compilation and runtime behaviour remain unverified.

## Catalogue poster grid — reuse duplicate-safe keys by source identity (Cycle 123, 20 November 2026)

The main `CatalogScreen` previously called `withDuplicateSafeLazyKeys` from inside the `LazyVerticalGrid` content builder. That helper performs a key-counting traversal, allocates a key-count map and occurrence map, then maps the full catalogue into wrapper entries. Recomposition of the grid could repeat this full-list work even when the repository had not replaced the item list.

Changed:
- Added a single-entry `DuplicateSafeLazyKeysCache` that keys its cached projection by source-list reference identity (`===`), avoiding a structural equality scan on every composition.
- The cache is remembered for the lifetime of the catalogue screen and rebuilds only when `CatalogUiState.items` is replaced.
- Kept the existing duplicate suffix algorithm and encounter order unchanged. The existing helper remains available to other callers.

Regression coverage now checks stable duplicate suffixes, projection identity reuse for the same list instance, and rebuilding for a different list instance with equal contents.

### Evidence and verification boundary

- The live `CatalogScreen` call site and `DuplicateSafeLazyKeys.kt` were inspected. The former performed the complete key projection inside the lazy grid DSL; the latter does two key-selector passes and creates maps plus a mapped wrapper list.
- Exa returned Android Developers' official [Compose performance best practices](https://developer.android.com/develop/ui/compose/performance/bestpractices), which recommends moving expensive collection transformations out of lazy content and caching the result. The cache uses reference identity rather than a large collection as a `remember` key, avoiding structural equality checks.
- Context7 resolved the project's Compose Multiplatform documentation, but its indexed release list did not include the pinned 1.13.0-beta01 for a version-specific `remember` API page. The implementation retains the existing `remember` API already used in this source file and adds no Compose API or dependency.
- This is a source-level reduction in repeated catalogue-wide work; no frame-time or scroll-latency percentage is claimed.
- Regression tests and production sources were re-fetched from `main-build-testing` for static review. No Kotlin test, Gradle task, build, CI, device run or Macrobenchmark was executed. The test-first RED/GREEN run therefore remains outstanding.

## Local Library snapshots — reuse item-list copies for metadata-only revisions (Cycle 124, 20 November 2026)

`LibraryLocalState.snapshotLocked()` previously copied `itemsById.values` into a new list on every snapshot, including transitions that changed only revision metadata or pending-push state. The state already tracks `contentRevision` separately from the general `revision`, so the code can distinguish content mutations from metadata-only transitions without comparing the full item collection.

Changed:
- Retain one immutable list snapshot for the current `contentRevision`.
- Reuse that list when a new snapshot is requested after a metadata-only revision.
- Rebuild it lazily after a content revision changes. Profile load/reset paths already advance content revision, so a profile switch cannot reuse the previous profile's item list.

Regression coverage asserts that push-completion metadata changes reuse the exact item-list instance, while a subsequent content mutation produces a new list instance.

### Evidence and verification boundary

- The existing `LibraryLocalSnapshot.contentRevision` and all content mutation paths in `LibraryLocalState` were inspected. Snapshot creation was copying the item map values regardless of whether the content revision had changed.
- The cache is a single current-revision list, guarded by the same existing state lock as the mutable map; it adds no new lock or dependency and has bounded retention.
- No ordering, membership, profile, pending-push, or persistence semantics are changed.
- The focused regression test and implementation were re-fetched for static review. No Kotlin test, Gradle task, build, CI, device run or benchmark was executed; the RED/GREEN run remains outstanding.

## Local Library publication — cache sorting and section grouping by content revision (Cycle 125, 20 November 2026)

The local-library branch of `LibraryRepository.publish()` sorted all saved items by descending save time, grouped them by media type, created section objects and sorted those sections on every publication. `publish()` can run for provider-connection changes, source-setting updates and other repository events even when the local saved-content collection is unchanged. The existing profile token and `contentRevision` provide a precise cache key for this projection.

Changed:
- Added a one-entry `LibraryContentProjectionCache`, keyed by both `LibraryProfileToken` and `contentRevision`.
- Reuse the sorted item list and grouped/sorted sections when a publication changes only non-content state.
- Recompute when saved content changes or the active profile generation changes.
- Keep sorting/grouping outside the cache lock; the lock protects only cache reads and publication of the completed projection.
- Provider-backed Library publication remains untouched.

Regression coverage checks that a metadata-only revision reuses the same projection, retains descending save-time order, and rebuilds after a content mutation.

### Evidence and verification boundary

- The live `LibraryRepository.publish()` path was inspected: sorting, `groupBy`, section mapping and section sorting were performed unconditionally for local mode. The repository already exposes the profile token and distinct content revision needed for safe invalidation.
- Context7 resolved the AtomicFU documentation and verified the existing `SynchronizedObject` / `synchronized` API for multiplatform cache protection. The project pins AtomicFU 0.32.1; Context7 returned the official API reference but not a version-specific 0.32.1 page. No new dependency or API was introduced.
- The cache retains only one projection and includes the profile generation in its key. It does not cache provider-backed projections or alter the visible sort/group order.
- Regression tests and source files were re-fetched from `main-build-testing` for static review. No Kotlin test, Gradle task, build, CI, device run or Macrobenchmark was executed; the RED/GREEN run remains outstanding.

## Search progressive results — skip full-list projection for failed sources (Cycle 126, 20 November 2026)

The search repository runs add-on and server catalog requests concurrently and stores each completion in an indexed result array so visible sections retain configured source order. Before this change, every completion — including a failed request with no section — called `orderedSections()`, scanning the full result array and allocating a new list. A failed source cannot change the visible section list, so this work was unnecessary.

Changed:
- Added `SearchProgressAccumulator` to own indexed completions and preserve configured source order.
- `record()` stores every success or failure, but only builds the progressive section snapshot when a result contains a section.
- Final error aggregation still sees every completed result; final section order and loading/error behavior remain unchanged.
- Added regression coverage for failed-only completions, out-of-order successful arrivals, stable source ordering, and errors arriving after visible sections.

### Evidence and verification boundary

- The live `SearchRepository.search()` loop was inspected. It previously ran `results.orderedSections()` for every channel message, even when `result.section == null`.
- `MutableStateFlow` uses equality-based conflation, so identical `SearchUiState` assignments do not notify collectors. This change is therefore documented as eliminating redundant full-array scans and list allocations on failures, not as eliminating recompositions. Context7 and the official kotlinx.coroutines API confirm the equality-based conflation behavior.
- The request fan-out, cancellation generation, error aggregation, and configured source ordering are unchanged.
- The focused regression tests and implementation were re-fetched for static review. No test, Gradle task, build, CI, device run or benchmark was executed.

## Player embedded streams — avoid rescanning episode metadata for root stream lookup (Cycle 127, 20 November 2026)

When playback requests streams using the parent metadata ID, `findEmbeddedStreamsForMeta()` first scanned all videos to detect multiple stream-bearing episodes, then performed a second full scan with `flatMap` to collect their streams. For series with embedded streams across many episodes, that repeated traversal and intermediate list allocation occurs on the playback stream-resolution path.

Changed:
- While performing the existing lookup pass, collect the combined stream list only when the lookup is for the root metadata ID and a second stream-bearing video is encountered.
- Append later episode streams in their existing video order.
- Return the accumulated list for the root fallback rather than traversing all videos again.
- Exact video-ID, season/episode coordinate, and prefix lookup precedence is unchanged. Non-root lookups do not allocate the aggregate list.

Regression coverage checks root aggregation order and verifies exact episode lookup still returns the original episode stream-list instance.

### Evidence and verification boundary

- The live `findEmbeddedStreamsForMeta()` implementation was inspected. Its root fallback explicitly performed `meta.videos.flatMap { it.streams }` after already traversing `meta.videos` to determine whether more than one episode contained streams.
- The new accumulation starts only after the second stream-bearing video and only for a root-ID lookup, avoiding an extra collection allocation on direct episode lookups and single-video cases.
- No stream selection policy, episode matching priority, or ordering was changed.
- The focused regression tests and implementation were re-fetched for static review. No test, Gradle task, build, CI, device run or benchmark was executed.



## Smart Streams Best Match and Android startup diagnostics review (21 November 2026)

Source changes are isolated on `review/playback-startup-best-match-20261121`; not merged into `main-build-testing`.

- Smart Streams Best Match candidates now apply the active Smart Streams filters to the full source state and the selected provider filter, while remaining independent of the separate free-text stream-list search. Ranking weights, low-quality fallback and stable order tie-break remain unchanged.
- Added common regression-test source for resolution filtering, Instant Only/unresolved torrent exclusion, provider selection and free-text search separation.
- Android Media3 1.8.0 diagnostics now record the first manifest and media load starts/completions per player listener, including elapsed realtime, load duration, bytes and track type. Started URLs use existing redaction; completion logs are bounded to one per type, and negative elapsed events are ignored. Review found that these guards are per listener lifetime, not per prepare, and `EventTime` event identity is not compared with current player identity; the logged attempt is therefore not authoritative when callbacks are delayed or pre-buffering another item. Do not use this as per-attempt timing until that correlation is fixed and verified.
- No playback buffer, HLS adaptation, source fallback, DNS, or stream-link cache policy was changed.

**Verification:** static remote source re-fetch and review only. No RED/GREEN test run, Kotlin compilation, Android build, CI, physical-device playback, Macrobenchmark or measured latency comparison was performed. No startup speedup is claimed. See [player startup optimization and diagnostics](player-stream-startup-optimization-2026-11-19.md) and the review design/plan in `docs/superpowers/specs` and `docs/superpowers/plans`.


## Android release profile audit — verify flavor-specific Baseline Profile artifacts before tuning startup (Cycle 128, 21 November 2026)

A separate cold-start audit checked the Android Baseline Profile wiring rather than changing playback or Compose behavior.

Findings:
- `androidApp/src/main/baseline-prof.txt` exists but is zero bytes. This alone does **not** prove that release variants ship without a profile: `androidApp/build.gradle.kts` sets `baselineProfile.mergeIntoMain = false`, so the generic main source-set file is not the expected place to judge the generated release profiles.
- The app applies the Baseline Profile plugin, depends on `:baselineProfile`, and includes ProfileInstaller. The generator module targets `:androidApp` and declares matching `full` and `playstore` distribution flavors.
- Profile persistence is configured with `saveInSrc = true`, while `automaticGenerationDuringBuild = false`. A normal release build therefore must not be assumed to refresh the profile; profile generation is an explicit workflow.
- The app has separate optimized `benchmarkRelease` and non-minified `nonMinifiedRelease` build types with the same `.benchmark` application ID suffix, consistent with separating profile capture from optimized release packaging.
- The Android manifest declares `com.nuvio.app.launcher.AppIconDefault` as the default launcher activity. Other launcher aliases are also declared for icon variants; the profile journey must launch through the real app entry point rather than accidentally profile an internal activity.

Decision:
- Do not hand-author ART profile rules or copy guessed rules into `src/main`. That would be speculative and could optimize the wrong classes or omit real critical journeys.
- Before calling the profile complete, inspect the actual generator test source and the generated output for each distribution flavor, confirm that startup capture is marked for startup-profile inclusion, and inspect the final release APK/AAB for a non-empty compiled profile at the documented packaging location.
- Include only measured, representative critical user journeys in the general Baseline Profile; keep startup-only interactions distinct from later navigation/playback journeys so non-startup code does not pollute the Startup Profile.
- Compare cold TTID/TTFD on the same physical device and equivalent signed-in state with profile compilation disabled versus required Baseline Profile compilation. Keep profile changes only when repeated measurements show a real improvement without regressions.

Evidence and limits:
- Re-fetched the live `androidApp/build.gradle.kts`, `baselineProfile/build.gradle.kts`, `gradle/libs.versions.toml`, main Android manifest and profile source file from this review branch. The repository pins AGP 9.4.0, AndroidX Benchmark Macro 1.6.0-alpha02 and ProfileInstaller 1.4.1.
- Context7 and Android Developers guidance confirm that generated profile output is variant-sensitive, that `includeInStartupProfile` should be reserved for startup journeys, and that the compiled profile must be checked in the packaged release artifact. A zero-byte `src/main/baseline-prof.txt` is not enough to infer whether flavor-specific generated profiles are present.
- The GitHub file connector could not resolve the generator source file's package path or enumerate the module directory. Therefore generator coverage and the generated flavor-specific profile contents remain **unverified**, not declared missing.
- No source behavior, profile rules, Gradle configuration or dependencies were changed. No Gradle task, profile generation, APK/AAB build, CI, physical-device benchmark or performance measurement was run.


## Android first-frame critical path — trace-gated initialization audit (Cycle 129, 21 November 2026)

A second new-area review traced the Android launcher Activity before Compose content is installed.

Confirmed call-path facts:
- `MainActivity.onCreate()` performs several groups of initialization synchronously on the main thread before `showContent()` calls `setContent`: `preSuper`, `identityNetwork`, `coreStorage`, `profileMetadata`, and `integrationsDownloads`.
- The existing `traceStartupSection` helper wraps each group with Android `Trace.beginSection/endSection`, so the code already exposes coarse Perfetto slices for those blocks.
- `SentryInitializer.start(application)` is inside the `preSuper` trace. Its first `SentrySettingsRepository.ensureLoaded()` and `applyEnabled(...)` calls run synchronously on the caller. If Sentry is enabled and a DSN is configured, `applyEnabled` calls `SentryAndroid.init` before the Activity proceeds to `super.onCreate()`.
- The profile/home/watch-progress critical preload is a separate coroutine phase. Profile payload decoding explicitly switches to IO; watched/watch-progress and the independent Home snapshot preload run through the existing IO dispatcher. The post-frame warmup is deliberately deferred until after a Compose frame.

Decision:
- Do not move Sentry initialization or storage initialization to another dispatcher based only on source inspection. Android lifecycle ordering, SDK threading guarantees, early crash coverage and synchronous preference access need to be respected.
- The next evidence-producing step is a Perfetto/System Trace capture on the physical device, comparing the five named Activity initialization slices and the first Compose frame. Repeat with Sentry enabled and disabled in otherwise identical app state to determine whether `SentryAndroid.init` is a material contributor rather than assuming it is.
- If one section dominates, inspect its individual initializer call sites and move only work proven safe to defer or execute off-main. Preserve storage readiness before dependent repositories and preserve startup error-reporting requirements.

Verification boundary:
- Re-fetched `MainActivity.kt`, `NuvioApplication.kt`, `StartupPreloader.kt`, `ProfileRepository.kt`, and the Sentry initializer from the live review branch. This is a source call-graph audit, not a performance measurement.
- No startup code, lifecycle ordering, Sentry configuration, storage behavior, or preload scheduling was changed. No tests, Gradle tasks, build, CI, Perfetto capture or device benchmark was run. No startup improvement is claimed.


## Theme settings first-composition storage audit (Cycle 130, 21 November 2026)

The Android startup path initializes `ThemeSettingsStorage` in the already-traced `Nuvio.Startup.preSuper` section. Later, `MainActivity.showContent()` calls `setContent`, and the root `AppEnvironment` composable executes `ThemeSettingsRepository.ensureLoaded()` inside a Compose `remember` calculation before collecting the selected theme. This is a distinct first-composition path from the five Activity initialization groups audited in Cycle 129.

The source call chain is concrete:
- `ensureLoaded()` calls `loadFromDisk()` synchronously on the caller when `hasLoaded` is false.
- `loadFromDisk()` reads the theme and multiple appearance preferences, decodes the stored Liquid Glass settings, and applies the effective theme before returning.
- On Android, `ThemeSettingsStorage.loadCustomSettingsBackgroundImageUri()` also clears a legacy preference and checks `File.isFile` and `File.length()`; `loadCustomLibraryCloudBackgroundImageUri()` performs another file existence/length check. These calls occur inside that same synchronous load.
- The caller is the initial Compose composition path, not a coroutine or an explicit IO dispatcher. The Android storage uses SharedPreferences and local files; the two background-image metadata checks are filesystem operations.

**Decision:** do not move this wholesale to IO or convert it to DataStore without a migration design. Theme values, Liquid Glass overrides, profile-scoped preferences, language application, legacy migration writes and native tab bridge publication have ordering/first-frame implications. A safe next change needs an explicit loading/readiness contract that prevents an incorrect default-theme flash, plus tests for profile switching, migration, missing/corrupt settings and custom background image publication. Measure this path with a dedicated trace section around `ensureLoaded` and compare cold/warm TTID/TTFD before choosing the scope. This audit identifies synchronous work; it does not establish that it is a significant delay or claim a startup speedup.

### Evidence and verification boundary

- Re-fetched `MainActivity.kt`, `App.kt`, `ThemeSettingsRepository.kt`, the common storage contract and Android storage implementation from the live review branch.
- Context7 checked the exact pinned Coil 3.6.3 singleton-loader guidance separately; it confirms the existing Android `SingletonImageLoader.Factory` and Compose Multiplatform root factory are supported patterns. No image-loader change is indicated by this audit.
- Context7's Android DataStore documentation confirms its asynchronous Flow-based read model, but adopting it would be a storage migration, not a safe mechanical dispatcher change.
- No production code or tests were changed. No test, Gradle task, build, CI, Perfetto capture or device benchmark was run.


## Coil singleton image-loader lifecycle audit (Cycle 131, 21 November 2026)

Reviewed the two platform configuration paths rather than changing image loading speculatively:
- Android `NuvioApplication` implements `SingletonImageLoader.Factory`; the loader is configured before Activity composition and includes the app's custom artwork interceptors, shared OkHttp-backed Ktor fetcher, cache-control strategy, request de-duplication, SVG and API-level GIF decoder.
- The common `AppEnvironment` installs `setSingletonImageLoaderFactory` only when `platformProvidesImageLoader` is false. This is the Compose Multiplatform entrypoint path and does not unconditionally replace the Android Application factory.
- Both paths enable memory/disk caching and concurrent request de-duplication. The Android factory's shared HTTP engine configuration is intentional and preserves the app's shared network behavior; no second Android loader creation path was established from the inspected source.

Context7 was queried against the exact catalog-pinned Coil 3.6.3 documentation. It explicitly supports `SingletonImageLoader.Factory` on Android and `setSingletonImageLoaderFactory` near the root composable for Compose Multiplatform. The current platform split is consistent with those documented patterns. No production change is justified; replacing this with another loader or altering cache policy without request-level evidence risks losing custom artwork handling, shared networking, or cache reuse.

**Verification boundary:** `App.kt`, `NuvioApplication.kt` and `gradle/libs.versions.toml` were fetched from the review branch. No runtime request trace, image-cache benchmark, test, build, CI or device run was performed. No image-loading speedup is claimed.


## Android DoH dual-stack resolution wait audit (Cycle 132, 21 November 2026)

Inspected the custom Android `NuvioDns` path and its actual `DohClient` implementation.

Confirmed behavior:
- For non-system DNS providers, `NuvioDns.lookup()` calls `DohClient.resolve()` synchronously from OkHttp's `Dns.lookup` contract.
- `resolveDohAnswers()` starts the AAAA query asynchronously, executes the A query synchronously, then calls an un-timed `CountDownLatch.await()` before returning the combined addresses.
- The DoH OkHttp client has connect=5s, read=5s and call=8s timeouts. Therefore a slow or unresponsive AAAA response can hold a successful A lookup until that independent call finishes or times out; the caller does not receive the usable IPv4 answer immediately.
- If the A query fails, the outstanding AAAA request is cancelled. If AAAA fails, the failure is treated as optional and IPv4 is returned. Successful address responses are cached only after the combined resolution returns; late AAAA completion is not retained after the resolver has returned.
- The outer resolver falls back to system DNS on DoH `IOException`, but the AAAA wait itself is not separately bounded by a resolution-delay policy.

External standards check: RFC 8305 §3 says dual-stack clients should issue A/AAAA queries close together and should not wait for both responses before attempting connection establishment; after an A response it recommends a 50ms resolution delay for a pending AAAA response. This is relevant evidence that waiting for a slow optional family can delay usable connectivity. However, this app currently implements OkHttp's synchronous `Dns.lookup(hostname): List<InetAddress>` contract, which returns one completed address list; adopting the full asynchronous RFC behavior would require understanding OkHttp's address/connection-attempt lifecycle or introducing a carefully designed bounded wait and late-result cache.

**Decision:** no arbitrary 50ms cutoff or dropped-IPv6 change was made. That would change address ordering and could discard IPv6 for the current connection; a correct implementation must preserve late AAAA results for later requests and handle provider changes, cancellation, cache TTL and duplicate completion. Next step is a regression-tested resolver design plus device/network fault-injection measurements (fast A/slow AAAA, slow A/fast AAAA, both fail, provider switch during lookup). No code or tests changed; no DNS benchmark, device test, build or CI was run. No connection-speed improvement is claimed.

### Evidence

- Re-fetched `NuvioDns.kt`, `DnsPlatform.android.kt`, `SharedOkHttpClient.kt` and the live branch's startup/network sources.
- Exa reviewed RFC 8305 and OkHttp DNS API/source guidance. Context7 was used for Android platform API documentation in the preceding audit; the RFC is the relevant normative source for dual-stack behavior.


## Startup preloader profile-cache dispatch audit (Cycle 133, 21 November 2026)

Inspected the critical preload coordinator and its profile-cache dependency.

- `StartupPreloader` owns a `Dispatchers.Main` scope and starts the critical phase from that scope.
- `ProfileRepository.loadCachedProfiles()` explicitly switches payload decoding to `Dispatchers.IO`; `applyStoredPayload()` also switches PIN-cache synchronization to IO. The profile payload read and PIN-cache synchronization are therefore not synchronous main-thread work, despite the Main-scope call site.
- After applying the cached profile, `loadCachedProfiles()` calls `ThemeSettingsRepository.onProfileChanged()` on the caller dispatcher. That method calls the synchronous theme settings loader identified in Cycle 130. It is the same shared settings path, not a separate profile-cache optimization target.
- `runStartupPreloadWork()` schedules independent reads and ordered watched/watch-progress reads on the supplied IO dispatcher. Existing tests cover the helper's overlap behavior.

**Decision:** retain the existing IO dispatch for profile payload decoding and PIN-cache sync. Trace the shared theme settings loader at both entry points before changing its readiness contract. This avoids duplicate work and prevents misreporting the profile payload read as main-thread disk I/O.

**Verification:** re-fetched `StartupPreloader.kt`, `ProfileRepository.kt`, `ProfileStorage.android.kt` and `StartupPreloaderTest.kt`. Tests were inspected but not run. No code or tests changed; no Gradle task, build, CI, device trace or benchmark was run.


## Home snapshot preload dispatcher audit — correction (Cycle 134, 21 November 2026)

The initial Cycle 134 conclusion that Home snapshot file I/O and JSON decoding ran on Main was incorrect. Re-inspection of the full call chain shows that `StartupPreloader.preloadCriticalPhase()` invokes `runStartupPreloadWork(dispatcher = Dispatchers.IO)`; its independent Home snapshot callback is launched with `async(dispatcher)`. Therefore `HomeRepository.preloadSnapshot()`, `HomeSnapshotStore.load()`, Android `AppFileCache.read()`, JSON decoding and model mapping execute on the supplied IO dispatcher in this startup path. The fact that the owning `StartupPreloader.scope` uses Main does not override the explicit dispatcher used for this independent task.

**Decision:** withdraw the proposed dispatcher change. It would duplicate existing IO dispatch and add no demonstrated benefit. The earlier Cycle 134 main-thread finding must not be used as a performance candidate or as justification for a production change. The current `StartupPreloaderTest` verifies that independent startup reads overlap the ordered critical reads, but it does not assert the actual Home snapshot thread; no new test is required to justify a dispatcher fix because no such fix is needed on this path.

This correction was established by tracing `StartupPreloader.preloadCriticalPhase()` → `runStartupPreloadWork(Dispatchers.IO)` → `async(dispatcher)` → `HomeRepository.preloadSnapshot()`. No production code changed. No tests, build, CI, StrictMode capture, Perfetto trace or device benchmark was run.


## Media3 startup diagnostic ownership audit (Cycle 135, 21 November 2026)

Re-opened the isolated playback-hardening branch's actual `PlayerEngine.android.kt` implementation and checked the callback contract against the repository-pinned Media3 version.

**Confirmed root cause**
- The listener currently computes elapsed time from the mutable `PlaybackDiagnostics.prepareStartedAtMs`, then labels the callback with the mutable `PlaybackDiagnostics.attempt` at callback-delivery time.
- It does not inspect `AnalyticsListener.EventTime.timeline`, `windowIndex`, `mediaPeriodId`, or their `current*` counterparts. Resetting the one-time flags in `beginAttempt()` therefore does not establish which prepare attempt owns a load event.
- Android's official Analytics documentation explicitly says the event's timeline/window/mediaPeriod identify the item to which the event belongs, while `currentTimeline/currentWindowIndex/currentMediaPeriodId` describe the item current at callback time; those can differ when the event belongs to a pre-buffered next item.
- The official API also defines `EventTime.timeline` as the most recent timeline containing the event position, and `windowIndex` as a prospective index when the timeline is not yet known and empty. A null `mediaPeriodId` is valid for events not associated with a specific period.

**Important initial-HLS limitation**
- An initial manifest event can legitimately arrive before the timeline is populated. In that case, event identity may be only a prospective window index, with no event media-period ID. Comparing the event item to the current item is not a proof of ownership in that state.
- Consequently, a simple equality check against `currentMediaPeriodId`, or a timestamp check against the latest prepare start, is insufficient. Blindly rejecting all empty-timeline events would also discard legitimate initial manifest observations.
- The current logs must remain provisional; they must not be used to compare per-attempt manifest/media startup timings or to justify buffer-policy changes.

**Decision**
- No speculative callback filter or media-item-ID rewrite was added. A safe production fix requires a source-level ownership design that can associate each load event with the exact MediaSource/prepare generation, including the initial manifest before a timeline exists. The next implementation investigation must trace how the app constructs and wraps each MediaSource (including merged audio/subtitles and the HLS compatibility wrapper), then define testable ownership semantics for start, completion, retry, cancellation, prepare replacement and player rebuild.
- Preserve the existing diagnostics and their URL redaction until that ownership contract is implemented. Do not describe this as fixed.

**Evidence and verification boundary**
- Re-fetched the branch's `PlayerEngine.android.kt`, `PlaybackDiagnosticsTest.kt` and `gradle/libs.versions.toml`; the catalog pins Media3 1.8.0.
- Context7 resolved AndroidX Media3 but did not expose an exact 1.8.0 documentation version; its nearest indexed version was 1.8.1. No 1.8.1-only API was assumed.
- Exa subsequently fetched the exact AndroidX Media3 1.8.0 tagged `AnalyticsListener.java`, `MediaSourceEventListener.java`, `WrappingMediaSource.java` and `MergingMediaSource.java` sources. Context7's indexed 1.8.1 release notes were used only for the historical 1.5.0 merged-source event change, not to assume a 1.8.1-only API.
- The existing host tests cover counter reset/limits only; they do not exercise event identity, empty timelines, previous-item events or prepare replacement.
- No production code or tests changed. No Gradle test task, build, CI, benchmark, device run or playback experiment was started.


## HLS parameter-set inspection critical-path audit (Cycle 136, 21 November 2026)

Inspected `HlsParameterSetInitDataSource.open()`, `HlsParameterSetInit.withParameterSetInit()` and `HlsParameterSetInitTest` as a new playback-startup path, separate from the Media3 callback race.

**Confirmed call sequence**
- For a position-zero HLS playlist request, `open()` opens the upstream source and fully reads the playlist before invoking the optional SPS/PPS inspection.
- Only finished clear media playlists with at least two segments and without an existing map, byte ranges, discontinuities or encryption qualify for inspection.
- The inspection runs inside `resultWithin(CHECK_TIMEOUT_MS = 3_000)`. That helper starts a daemon thread but synchronously waits on `FutureTask.get(3 seconds)` before returning the original or rewritten playlist.
- The inspection fetches the second segment head first. Healthy streams stop after that one fetch; streams whose second segment lacks SPS/PPS then fetch the first segment head and may construct an init segment.

**Concrete latency implication**
- The 3-second timeout bounds only the optional segment-inspection wait; it does not bound the preceding playlist `upstream.open()` or `readAll()`.
- A slow segment host can therefore hold the playlist `open()` call for up to the full 3-second inspection timeout even when the stream is healthy and will ultimately be served unchanged. The nearby source comment says a slow segment host must not hold up startup, but the synchronous wait still permits this bounded delay.
- On timeout, `FutureTask.cancel(true)` interrupts the inspection worker. The existing test proves the helper returns within a broad bound for an interruptible `Thread.sleep`, but it does not prove every network `DataSource` promptly honors interruption or closes its socket. A lingering worker is a risk to test, not a confirmed leak.

**Decision**
- Do not lower the 3-second cap arbitrarily: on affected streams the inspection is the mechanism that creates the init segment needed to avoid the observed mid-stream H.264 no-frame stall. Do not move it asynchronously after returning the playlist, because the playlist must contain `EXT-X-MAP` before ExoPlayer parses it.
- The next safe improvement needs a testable policy that distinguishes the optional healthy-stream check from the required repair path, plus a controllable DataSource test for slow open/read, timeout, interruption, close and fallback-to-original-playlist behavior. Measure the impact on first playlist readiness and confirm the SPS/PPS workaround still activates on affected VOD before changing the timeout or execution strategy.

**Verification boundary**
- Re-fetched `HlsParameterSetInitDataSource.kt`, `HlsParameterSetInit.kt` and `HlsParameterSetInitTest.kt` from the review branch.
- Existing tests cover parser correctness, playlist eligibility, extractor behavior and the generic timeout helper; they do not cover the end-to-end DataSource `open()` latency or non-interruptible network operations.
- No source behavior or tests changed. No test task, build, CI, benchmark, network fault injection or physical-device playback was run.

### Media3 merged-source diagnostic attribution (Cycle 137, 21 November 2026)

Reconciled the exact AndroidX Media3 1.8.0 sources with the app's `setPlaybackMediaItem()` construction path.

- When `sourceAudioUrl` is present, the app builds separate video and audio `MediaSource` instances and wraps them in `MergingMediaSource`, then in `AudioDelayMediaSource`.
- Media3 release notes document that since 1.5.0, `MergingMediaSource` reports load events from secondary sources too, including sideloaded subtitles; duplicate load events can therefore reach `AnalyticsListener` for one logical playback item. This behavior is present in the repository-pinned 1.8.0 line.
- The current diagnostics claim the first manifest/media event by data type only. They do not distinguish video-source events from separate audio or subtitle-source events. A first media event may therefore describe a secondary source rather than the video whose first-frame latency is the primary startup target.
- `MediaSourceEventListener` in the exact 1.8.0 source exposes source-local `windowIndex` and nullable `MediaPeriodId`; `WrappingMediaSource` provides a supported single-child wrapping abstraction. This makes source-local attribution a viable investigation direction, but it still needs to handle merged sources and pre-timeline manifest loads explicitly.

**Decision:** do not use the current first-media log as a video-startup metric for dual-source playback. Future diagnostics should separate video/audio/subtitle source roles and include the prepare boundary. Keep the existing logs provisional until this is covered by source-level tests. No production code or tests changed; no test task, build, CI or device measurement was run.


## ExoPlayer prepare-entry-point coverage audit (Cycle 138, 21 November 2026)

Counted every `exoPlayer.prepare()` call and every `PlaybackDiagnostics.beginAttempt()` call in the branch's `PlayerEngine.android.kt`.

**Confirmed call-site coverage**
- There are six ExoPlayer `prepare()` call sites in this file.
- Only the initial `preparePlayback` path calls `playbackDiagnostics.beginAttempt()` before preparing ExoPlayer.
- The other five prepare paths are: Blu-ray title selection/recovery (`playDiscTitle`), the player-control manual retry, external subtitle attachment (`setSubtitleUri`), external subtitle removal (`clearExternalSubtitle`), and external subtitle removal plus built-in track selection (`clearExternalSubtitleAndSelect`).
- The separate mpv `LaunchedEffect` also calls `beginAttempt`, but that does not cover any of the six ExoPlayer paths.

**Impact**
- These paths can prepare/reprepare the same ExoPlayer while retaining the existing diagnostic attempt number and first-event guards. Logs for a retry, disc-title change or subtitle reload can therefore be omitted by already-consumed guards or attributed to the previous prepare start.
- The six paths are not semantically identical: manual retry re-prepares the current source; Blu-ray recovery changes the active title; subtitle operations replace the MediaItem at the current position. The eventual shared attempt API must make the boundary explicit at each caller rather than blindly incrementing from an AnalyticsListener callback.

**Decision**
- This follow-up was implemented in Cycle 143: one explicit ExoPlayer diagnostic attempt-start helper now covers all six call sites, while keeping player rebuild/listener lifecycle distinct from a new prepare attempt. Event identity correlation and stale-callback tests remain open.
- No source code or tests changed in this audit. No test task, build, CI, benchmark or device run was started.

**Evidence**
- Re-fetched the complete `PlayerEngine.android.kt` and counted the six `exoPlayer.prepare()` occurrences and the ExoPlayer/MPV `beginAttempt()` occurrences directly from the remote branch.
- The implementation plan now tracks these missing boundaries and the separate audio/subtitle event attribution requirement.


## VOD disk-cache setting lifetime audit (Cycle 139, 21 November 2026)

Inspected the complete Android `PlaybackBuffering.android.kt` cache owner, the common `PlayerSettingsRepository` setters, the playback-buffer settings UI and the exact AndroidX Media3 1.8.0 cache implementation.

**Confirmed behavior**
- `PlaybackDiskCache` stores one process-wide `SimpleCache` in a nullable singleton field. `get(context, settings)` returns that same instance on every later call once initialized.
- The first call computes the `LeastRecentlyUsedCacheEvictor` maximum from either the configured `vodDiskCacheSizeMb` or one-fifth of current usable cache-directory space (clamped to 256 MiB–10 GiB), then permanently captures that value in the evictor.
- `PlayerSettingsRepository.setVodDiskCacheAutoSize()` and `setVodDiskCacheSizeMb()` publish and persist changes but do not notify, invalidate or reconfigure `PlaybackDiskCache`.
- The Media3 1.8.0 `LeastRecentlyUsedCacheEvictor` stores `maxBytes` in a `private final long` and exposes no setter. Its `evictCache()` uses that captured value when spans are added or a file is started.
- Therefore changing the cache size mode or configured size while the app process is alive does not change the active cache's eviction limit. The new setting is used only if the singleton is newly created in a later process lifetime. Auto-size likewise does not react to changing free disk space after first initialization.

**Impact**
- The settings UI can display a newly selected cache limit while the active cache continues enforcing its previous limit. This is a real settings/application mismatch, not a measured playback-startup regression.
- Simply constructing a second `SimpleCache` over the same directory is not a safe fix: Media3 1.8.0 documents that only one `SimpleCache` instance may own a directory at a time, and active `CacheDataSource` instances may still hold the existing cache.

**Safe implementation direction**
- Introduce a cache owner that can update its eviction policy without opening a second `SimpleCache` on the same directory. The most direct candidate is a small mutable LRU `CacheEvictor` implementing Media3 1.8.0's `CacheEvictor` callbacks, tracking current spans and enforcing the latest byte limit. It must evict immediately when a new lower limit is applied, not wait for the next cache write.
- Keep the active cache and its directory lock stable while updating the policy. Serialize policy updates with cache callbacks and verify startup, active reads/writes, profile/settings changes, and cache release/recreation.
- Add tests proving that an existing cache owner enforces a changed lower limit immediately, an increased limit is honored on subsequent writes, auto-size recomputation is explicit, and only one SimpleCache owns the directory.

**Evidence and verification boundary**
- Re-fetched `PlaybackBuffering.android.kt`, `PlayerSettingsRepository.kt`, `PlaybackBufferSettings.kt` and the Media3 1.8.0 `LeastRecentlyUsedCacheEvictor.java` and `SimpleCache.java` sources.
- Confirmed the two settings setters only persist/publish; no cache invalidation or reconfiguration call exists in the repository's playback cache owner.
- No production code or tests changed. No Gradle test, build, CI, cache I/O experiment or device benchmark was run.


## Runtime VOD cache-limit implementation and concurrency review (Cycle 140, 21 November 2026)

Implemented the Cycle 139 settings-lifetime fix in the existing Android cache owner, retaining the single process-wide SimpleCache and its directory lock.

**Production change**
- Replaced the immutable LeastRecentlyUsedCacheEvictor with AdjustableLruCacheEvictor, which keeps the same LRU ordering semantics and accepts a new byte limit at runtime.
- The active SimpleCache is not recreated when the configured size changes. A process-lifetime IO coroutine observes the settings flow and applies changes to the existing evictor. The initial get(context, settings) call uses the initial settings snapshot only when creating the cache; after creation, the live repository flow is the sole authority for policy changes.
- Lowering the limit triggers eviction from the IO settings collector, not from the playback setup caller; increasing it affects subsequent writes without clearing existing cache entries.
- Auto-size is recalculated when the auto-size mode or configured-size setting changes, using one-fifth of current usable cache-directory space and retaining the existing 256 MiB–10 GiB clamp. It is not continuously polled for unrelated disk-space changes.
- The cache's LRU tree is updated from Media3's add/remove/touch callbacks. The evictor never holds its own state lock while calling Cache.removeSpan(). This avoids the lock inversion that would occur if a settings thread held the evictor lock while waiting for the synchronized SimpleCache, as callbacks execute under the cache monitor. Media3 1.8.0 SimpleCache.removeSpan() reports removal synchronously, allowing the tracked byte count to converge after each eviction.

**Regression coverage added**
- Added Android host tests for immediate eviction after lowering the limit, allowing subsequent writes after increasing it, LRU recency updates after a span touch, auto-size calculation/clamps, and known/unknown write-length reservation behavior.
- The tests use a focused Cache proxy to exercise the real evictor callback behavior without opening a second SimpleCache or depending on Android filesystem/database setup.

**Review boundaries and remaining verification**
- Exact Media3 1.8.0 CacheEvictor, Cache, CacheSpan, SimpleCache and LeastRecentlyUsedCacheEvictor sources were fetched from the AndroidX repository through Exa. Context7 resolved AndroidX Media3 but returned no matching API documentation for this cache-specific query; no API claims rely on a newer version.
- Source review confirms cache callbacks are invoked synchronously from SimpleCache operations, which are synchronized. The implementation releases its own lock before calling back into the cache.
- The Android host test source was added but not executed. The available GitHub integration can inspect and update remote files but cannot run the repository's Gradle test task. No Gradle task, APK build, CI, benchmark, cache I/O experiment or device run was started.
- The runtime settings collector and interaction with concurrent real CacheDataSource reads/writes still require focused host/integration execution before merge. No playback speedup is claimed; this change corrects settings application only.


## Review correction — stale player settings snapshot on cache reuse (Cycle 141, 21 November 2026)

A second review of the new cache owner found that PlayerEngine captures PlayerSettingsRepository.uiState.value in a remember block. That value is a player-composition snapshot, not a live settings stream. The first Cycle 140 implementation reapplied the settings argument whenever PlaybackDiskCache.get() returned an existing cache.

**Root cause and correction**
- A live settings update could be applied correctly by the StateFlow collector, then later be overwritten by a subsequent get() call carrying the older player snapshot. This could make the cache limit revert while the UI continued showing the new setting.
- The same active-cache branch could call Cache.removeSpan synchronously on the caller that creates playback DataSources. Lowering the limit across many spans could therefore put disk deletion work on a playback setup path.
- Removed the active-cache setMaxBytes call. The initial snapshot is now used only when creating the SimpleCache; after creation, the process-lifetime IO collector is the sole owner of live policy updates and eviction.
- This also prevents a stale player snapshot from undoing a newer repository setting and keeps limit-reduction work off the playback setup caller.

**Verification boundary**
- Confirmed the player settings value is captured with remember and the repository exposes a StateFlow updated by publish(). The live observer collects that flow and maps only the two cache policy fields.
- Re-fetched the modified cache owner after the correction. The Android host tests remain unexecuted; no Gradle task, APK build, CI or device benchmark was run.
- The fix improves correctness and avoids synchronous cache eviction during player setup. It is not evidence of measured playback-startup improvement.


## Review correction — HLS inspection timeout telemetry (Cycle 142, 21 November 2026)

The HLS playlist inspection log previously inferred `timedOut` by comparing total elapsed wall time with the configured timeout. That is not the same event as `FutureTask.get()` throwing `TimeoutException`: scheduling and return overhead can make the elapsed duration cross the threshold after a successful result, or clock granularity can make a timeout appear slightly below the threshold.

**Correction**
- Added an explicit timeout callback to resultWithin(). It runs only in the TimeoutException branch after the worker task is cancelled.
- HLS inspection now logs this explicit outcome instead of deriving it from elapsed milliseconds. Elapsed time remains a separate duration metric.
- Added a host test for the timeout callback firing on timeout and remaining false on a successful fast result.

**Remaining boundary**
- The worker is still interrupted and left daemonized if its DataSource ignores interruption. The existing HLS follow-up remains valid: use a controllable DataSource to test open/read interruption and close behavior before attempting cancellation/close coordination or changing the 3-second timeout.
- The new host test source was added but not run. No Gradle test task, build, CI, network fault injection or device measurement was performed.


## Review correction — ExoPlayer prepare-attempt coverage (Cycle 143, 21 November 2026)

Completed the missing diagnostic attempt boundaries identified in Cycle 138. A single local beginExoPlayerPrepareAttempt(reason, details) helper now increments PlaybackDiagnostics and resets first-load/completion guards immediately before each ExoPlayer prepare sequence.

**Covered call sites**
- Initial media preparation.
- Blu-ray title/recovery preparation.
- Manual retry.
- External subtitle attachment/reload.
- External subtitle removal/reload.
- External subtitle removal followed by built-in subtitle selection/reload.

**Why this matters**
- Previously, only initial media preparation began a new attempt. Loads following retry, disc-title navigation or subtitle-driven MediaItem replacement could be consumed by stale first-event guards or attributed to the previous attempt.
- The helper is called once at each of the six prepare boundaries; MPV retains its separate beginAttempt path.
- Event identity correlation is still not solved. A delayed callback from a previous media item may have a non-negative elapsed timestamp and still be misattributed; the current diagnostics remain provisional until event-specific timeline/window/period identity is correlated.

**Verification boundary**
- Re-fetched PlayerEngine.android.kt and counted six exoPlayer.prepare() calls, each preceded by exactly one beginExoPlayerPrepareAttempt call. Existing PlaybackDiagnosticsTest covers guard reset semantics but was not executed in this session.
- No Gradle task, Kotlin compile, APK build, CI, physical-device playback or startup benchmark was run.



## Android animated-image policy parity audit (Cycle 144, 22 November 2026)

Audited the shared `NuvioAsyncImage` contract against both platform implementations and the repository-pinned Coil version.

**Confirmed implementation mismatch**
- The common `NuvioAsyncImage` API exposes `animateIfPossible` with a default of `false`.
- The iOS implementation branches on that value: when false, it uses the static-image fallback path; when true and the URL looks animated, it uses the bounded animated-frame path.
- The Android implementation accepts `animateIfPossible` but never reads it. It always delegates to Coil `AsyncImage`.
- Android's process-wide `NuvioApplication.newImageLoader()` unconditionally registers `AnimatedImageDecoder.Factory()` on API 28+ and `GifDecoder.Factory()` on older API levels. The pinned `coil-gif` 3.6.3 module automatically detects GIFs from their file headers, and its animated decoder also supports animated WebP (and animated HEIF on supported API levels).
- Consequently, the Android call path does not enforce the shared opt-in flag: animated formats can be decoded as animations even when a caller passes `animateIfPossible = false`. This differs from the explicit iOS policy and can cause unnecessary frame decoding for static-preview use cases.

**Why no production change was made in this cycle**
- Coil 3.6.3 supports a request-specific `decoderFactory`, so the setting can be enforced without disabling the network fetcher globally. However, selecting a safe static decoder is format- and API-sensitive: Android's `BitmapFactoryDecoder` does not establish a supported static-frame path for every animated format (notably GIF on all supported API levels).
- Disabling Coil's service-loader registration globally is not a safe shortcut here: the app relies on its shared loader's custom network fetcher, SVG decoder, poster interceptors and shared cache behavior. A second loader would also introduce cache/lifecycle duplication.
- A correct fix needs an explicit static-frame decoder policy for GIF/WebP/HEIF across minSdk 24 through current Android, while preserving the existing custom fetcher/interceptor chain. That should be implemented with format-specific tests and a platform test proving that false produces a still frame and true animates, rather than replacing the decoder factory with a decoder that may reject GIF data.

**Evidence**
- Re-fetched `NuvioAsyncImage.kt`, `NuvioAsyncImage.android.kt`, `NuvioAsyncImage.ios.kt`, `NuvioApplication.kt`, `PlatformImageLoader.android.kt` and `gradle/libs.versions.toml` from `main-build-testing`.
- The version catalog pins Coil 3.6.3. Context7 resolved and queried the exact `/coil-kt/coil/3.6.3` documentation. The Coil 3.6.3 GIF guide confirms header-based animated-format detection and the platform decoder choices; the exact tagged `BitmapFactoryDecoder.kt` and `ImageRequest.kt` sources confirm the available static bitmap decoder and request-level decoder-factory override.
- Exa reviewed the Coil 3.6.3 GIF guide, Compose `AsyncImage` documentation, decoder API and the upstream discussion of per-request animation policy. The upstream discussion recommends request-specific decoder selection rather than disabling all service-loaded components.
- No production code or tests changed. No Gradle task, Kotlin compilation, build, CI, device playback or image-decoding benchmark was started. This is a confirmed cross-platform behavior gap, not a measured performance regression or a claimed fix.



## Android phone benchmark runner — clean-stage action dispatch review (Cycle 145 correction, 22 November 2026)

**Correction to the earlier finding**
- The earlier claim that `collect` needs the BenchmarkRelease APK pair copied into the staging directory was incorrect.
- Although `apk_paths()` contains `full:collect` and `playstore:collect` mappings, the helper is called only by `install_variant()`. The `collect` action calls `run_instrumentation` directly against the already-installed profile-generation variant; it does not install from those APK paths.
- The `measure` action likewise runs instrumentation against an already-installed BenchmarkRelease variant and does not call `apk_paths()`.
- Therefore, adding `collect` or `measure` to the APK-copy staging case would be unnecessary and would encode the wrong dependency. The earlier proposed clean-stage APK regression for those actions is withdrawn.

**Cycle 149 — CLI help parity implemented on the review branch**
- Added `collect`, `install` and `measure` examples for both flavors to the usage output.
- Documented the required installed-variant preconditions so profile collection and measurement are not presented as standalone install operations.
- Added host regression assertions that invoke `help` through same-directory staging aliases and check the rendered output for these commands.

**Evidence and verification boundary**
- Re-fetched the complete runner and host test. Traced every `apk_paths()` call: the only call is inside `install_variant()`; the `collect` and `measure` dispatcher branches call `run_instrumentation` without invoking installation.
- The host test intentionally performs `install-profile` before profile collection and later exercises measurement against installed-state variants; its shared stage directory does not establish a missing-APK defect for these instrumentation-only actions.
- No production script or test was changed. This correction withdraws the false positive rather than introducing an unnecessary staging change. No test, build, CI, APK, device run, profile collection or benchmark was started.


## Android phone benchmark runner — staging path normalization gap (Cycle 146, 22 November 2026)

**Confirmed defect**
- The runner computes `SCRIPT_DIR` as an absolute directory path, but compares it directly with the raw `NUVIO_PHONE_STAGE_DIR` environment value.
- A relative stage directory is valid when it resolves to a distinct directory. The defect occurs when a relative spelling (from the current working directory) or a trailing-slash spelling resolves to the same directory as `SCRIPT_DIR` but does not compare equal as a string.
- In that same-directory case, the staging branch attempts to copy the runner onto its own file path before re-executing it. POSIX specifies that `cp` must not copy a source onto the same file and may emit a diagnostic; the exact exit behavior is implementation-dependent, so the reliable finding is the missed same-directory guard, not a guaranteed specific `cp` failure. The existing test sets an absolute stage path without a trailing slash, so these aliases are not covered.

**Required regression**
- Exercise the runner with a relative `NUVIO_PHONE_STAGE_DIR` and an absolute path with a trailing slash; both should normalize to the same canonical stage directory and execute the requested action once.
- Retain the existing absolute-path fixture and verify that staging still copies only the action's required APK pair.

**Cycle 148 — implementation on review branch `fix/phone-benchmark-stage-paths`**
- The runner now prefixes relative stage paths with `./` before passing them to `mkdir` (including relative names beginning with a dash), creates the directory, and resolves it with POSIX `cd -P`/`pwd` while suppressing `CDPATH` output.
- The script path is likewise made option-safe before `dirname`, and `SCRIPT_DIR` uses the same physical-directory policy. Trailing-slash and relative aliases of the runner directory therefore compare consistently; distinct relative staging directories remain supported.
- Added host regression fixtures for a trailing-slash alias and a relative path that resolves to the bundle directory. Both invoke the help action and assert it appears exactly once, which catches the previous same-file self-copy/re-exec path.
- The CLI help now documents the supported `collect`, `install` and `measure` commands and their installed-state preconditions (see the Cycle 145 correction section).

**Verification boundary**
- Re-fetched the updated runner and test source from the review branch and inspected the changed regions. At the time this cycle was recorded, a local checkout/command runner was unavailable: GitHub clone failed because this environment could not resolve `github.com`. Neither `sh -n` nor the focused host regression script was executed before integration. The changes were subsequently fast-forwarded into `main-build-testing` at `70c103992c7995b6d449596c205968820aeb655a`; source integration is confirmed, but shell syntax and host regression execution remain unverified. No Gradle task, build, CI, APK, device run or benchmark was started.


## Android phone benchmark runner — normalize staging-directory identity (Cycle 147, 22 November 2026)

**Confirmed path-identity defect**
- The runner computes `SCRIPT_DIR` as an absolute path, but compares it with the unnormalized `NUVIO_PHONE_STAGE_DIR` value.
- If the configured staging path resolves to the same directory but has a different spelling (for example, a trailing slash, or a relative path from a working directory that makes it resolve to the script directory), the string comparison incorrectly enters the staging branch.
- The runner then passes its own script as both the source and destination of the `cp` operation. POSIX specifies that when source and destination refer to the same file, `cp` does not copy it and may emit a diagnostic. The runner's current flow does not correctly identify this same-directory case before attempting the copy/re-exec sequence.
- A relative path that resolves to a genuinely different staging directory is valid and should continue to work; the regression must distinguish that normal case from a relative spelling of the script directory.

**Required regression and correction**
- Normalize the staging directory after creating it, using portable shell directory resolution, before comparing it with `SCRIPT_DIR`.
- Compare both paths using the same physical/logical resolution policy. Avoid introducing non-POSIX utilities or changing symlink semantics unintentionally.
- Add fixtures for an absolute path with a trailing slash and a relative path that resolves to the script directory. Also retain a relative path to a distinct staging directory to prove normal staging still works.
- Assert that the same-directory cases execute the requested action exactly once and never invoke `cp` with identical source/destination files.

**Evidence and verification boundary**
- The original finding was confirmed by re-fetching the top-level guard and existing host fixture. POSIX.1-2024 specifies that when source and destination refer to the same file, `cp` must not copy it and may diagnose the condition.
- The source correction and alias fixtures are integrated into `main-build-testing` at `70c103992c7995b6d449596c205968820aeb655a`. Their execution remains pending because no local checkout/command runner was available in this environment.


### Android HLS repair eligibility and bounded inspection (Cycles 151–152, 22 November 2026)

- Cycle 151 corrected H.264 segment classification: only a second segment whose first coded slice is an IDR (NAL type 5) can trigger SPS/PPS init-map insertion. A P/B first slice depends on reference pictures that SPS/PPS alone cannot restore. Added a non-IDR regression fixture.
- Cycle 152 gave the optional segment-head probe its own HTTP DataSource factory backed by a derived OkHttp client with a 2.5-second whole-call timeout. It inherits the shared playback client's connection pool, dispatcher, DNS, TLS policy and interceptors, including Authorization injection and request headers. The regular HLS playback DataSource keeps its existing 15-second network timeouts; the outer 3-second FutureTask deadline remains as a fallback. The full flavor's YouTube chunked route deliberately retains its prior fallback rather than bypassing its transport.
- Added a host regression fixture verifying that segment probes use the dedicated factory. Host tests and Kotlin compilation remain unexecuted; no build, CI, network fault injection, device playback or benchmark was run. These changes correct repair eligibility and bound optional inspection I/O; no numerical playback improvement is claimed.


### Progressive audio selection and DataSource factory invalidation (Cycles 153–154, 22 November 2026)

- Cycle 153 now classifies video and separate audio URLs independently for VOD buffering. Video response headers/stream type no longer misclassify the separate audio resource; opaque audio URLs without a recognizable MIME hint fail closed and are not assumed progressive. Added host coverage for progressive audio with HLS video, adaptive audio with progressive video, response-header isolation, unknown and blank audio URLs.
- Cycle 154 fixed stale Compose factory captures: the DataSource factory now remembers the complete `playerSourceKey`, the current network-byte counter instance, subtitles, live-stream state and context. This ensures audio URL, stream type and byte-counter changes cannot leave a factory incrementing an obsolete counter or applying stale buffering decisions.
- Compose `remember` key behavior was checked against Android Developers documentation and Context7. The repository pins Compose Multiplatform 1.13.0-beta01; Context7 did not expose that exact prerelease as a versioned entry. Tests and Kotlin compilation remain unexecuted; no Gradle task, build, CI, device playback or benchmark was started. No measured playback speedup is claimed.


### HLS playlist rewrite memory bound (Cycles 155–156, 22 November 2026)

- Cycle 155: known-length HLS manifests larger than 256 KiB bypass the optional SPS/PPS rewrite without reading their bodies during DataSource open().
- Cycle 156: unresolved-length manifests are read only through the 256 KiB + 1-byte sentinel. Oversized manifests replay that exact prefix and continue from the open upstream source, avoiding truncation or data loss. Small manifests retain the existing repair path.
- Added host regression cases for both paths. Media3 1.8.0 DataSource contract was checked from the exact AndroidX source after Context7 returned 1.8.1 rather than 1.8.0. Tests/compilation remain unexecuted; no build, CI, device playback or benchmark was run. No speedup is claimed.


### Media3 1.11.1 playback and local-buffer policy (Cycles 157–158, 22 November 2026)

- Cycle 157 upgrades all catalogued Media3 artifacts together from 1.8.0 to 1.11.1. Upstream changes include a guard on automatic LoadControl memory sizing and custom MIME track classification, eligible-video seek improvements, more efficient late-frame dropping, and further OOM protection under memory pressure. 1.11.1 also fixes Matroska seekability and HLS EOF retry behavior.
- Updated LiveStartLoadControl to forward Media3 1.11.1 player-scoped allocator and preloading calls. Added host tests for delegation.
- Cycle 158 uses Media3's separate local/streaming buffer APIs. Custom and native-memory policies are explicit for both; normal network defaults are streaming-only; the small downloaded-file policy is local-only. content: URIs including DownloadsProvider now follow the local policy, matching Media3's own URI classification. Added host coverage for file/content/HTTP classification.
- Context7 and Exa checked 1.11.1 docs, release notes and tagged source. Tests and compilation were not run; no Gradle task, build, CI, device playback or benchmark was started. No measured speedup is claimed.


### Video software-renderer priority correction (Cycle 159, 22 November 2026)

- The custom `SoftwareVideoRenderer` was appended after `super.buildVideoRenderers()`. That is correct for Media3's `EXTENSION_RENDERER_MODE_ON`, but it silently contradicted `EXTENSION_RENDERER_MODE_PREFER`: Media3 inserts preferred extension renderers before the core MediaCodec renderer, and ExoPlayer's default track selector chooses the first suitable renderer.
- Added a mode-aware insertion index. `PREFER` inserts the app software renderer at index 0, `ON` appends it after the existing renderers, and `OFF` does not register it. This preserves hardware-first behavior in ON mode while making the configured preferred-software mode actually prefer the app decoder for formats it reports as supported.
- Added host regression tests for all three modes. The change is limited to renderer ordering; supported formats, decoder capabilities, codec implementation, and default hardware-first selection are unchanged.

**Evidence and verification boundary**
- Context7 resolved AndroidX Media3 1.11.1 and documented that PREFER places extension renderers before core renderers, while ON places them after. Exa fetched the exact 1.11.1 `DefaultRenderersFactory` source and official Android Developers API reference. The same Media3 docs state that ExoPlayer uses the first renderer supporting the input format when a custom renderer is added.
- Tests were added but not run because no build/test task was authorized. No Kotlin compilation, Gradle task, APK build, CI, device playback or benchmark was started. This is a correction to configured decoder-selection behavior, not a measured frame-rate or startup-time claim.


### FFmpeg software-decoder input safety (Cycles 160–161, 22 November 2026)

- Cycle 160: `SoftwareVideoDecoder` allocated direct `DecoderInputBuffer` instances with the default zero-byte padding. The JNI layer passed the buffer's raw address directly to FFmpeg 8.0 `avcodec_send_packet`. FFmpeg 8.0 requires `AV_INPUT_BUFFER_PADDING_SIZE` (64) additional zero bytes after every compressed input packet; the previous Media3 buffer did not reserve those bytes. The decoder now reserves the required 64-byte tail and explicitly zeroes it for every sample before the native call. It keeps the sample in its original direct buffer and avoids an extra compressed-packet copy.
- Added host regression tests for reserved capacity, zeroed padding, unchanged sample limit/content, and rejection of insufficient capacity.
- Cycle 161: added a JNI-side direct-buffer capacity check before FFmpeg receives the pointer. Native code rejects non-direct, negative-size, or undersized buffers instead of allowing FFmpeg to read beyond the Java buffer allocation.

**Evidence and verification boundary**
- The checked-in FFmpeg headers declare `LIBAVCODEC_VERSION_MAJOR 62` (FFmpeg 8.0). Context7 queried the versioned FFmpeg 8.0 docs; they state that packet input requires 64 additional bytes and warn that non-zero padding can cause overreads and crashes. The exact 8.0 `av_new_packet` implementation was also checked and confirms that FFmpeg's packet allocator zeroes this padding. The exact Media3 1.11.1 `DecoderInputBuffer` source confirms its default constructor uses padding size 0 and its two-argument constructor reserves the requested extra capacity.
- Tests were added but not executed because no Gradle/test task was authorized. No C/C++ compilation, Kotlin compilation, build, CI, device playback or benchmark was started. The buffer contract correction is source-verified; runtime stability and playback impact remain unverified.


### Per-frame video colour metadata (Cycle 162, 22 November 2026)

- Removed the decoder-wide mutable `frame_data_space` value. The decode thread previously overwrote it as soon as each frame was decoded, while the playback thread applied it later when rendering a queued output buffer. When decoding ran ahead, a frame could therefore be rendered with a later frame's Android dataspace (primaries, transfer and range), particularly relevant to HDR transfer metadata.
- `nativeReceiveFrame` now returns the frame's Android dataspace alongside its timestamp, dimensions and Media3 colour-space value. Kotlin stores that value in the corresponding `VideoDecoderOutputBuffer.decoderPrivate` field, and `nativeRender` receives it from that exact output buffer. The native window only changes dataspace when the currently rendered frame requires a different one.
- Added a host regression test proving two queued output buffers retain independent dataspace values when the second frame is decoded before the first is rendered.

**Evidence and verification boundary**
- The exact AndroidX Media3 1.11.1 `VideoDecoderOutputBuffer` source documents `decoderPrivate` as decoder-private per-buffer data and shows output buffers are individually queued and later rendered by `DecoderVideoRenderer`. The app's existing native code computed a complete Android dataspace from each `AVFrame` but stored it on the shared decoder object. The source trace confirms the decode/render hand-off can be asynchronous, so the global field did not preserve frame association.
- A final static diff review also caught and corrected the JNI metadata array declaration to hold all five values written by `SetLongArrayRegion`; this was corrected before branch integration. Test added but not run. No Gradle task, native/Kotlin compilation, build, CI, device playback or visual HDR validation was started. This corrects per-frame metadata association; no measured visual or performance result is claimed.


### Native video dataspace error handling (Cycle 163, 22 November 2026)

- `ANativeWindow_setBuffersDataSpace` returns 0 on success and `-EINVAL` when the window is invalid or the requested dataspace is unsupported. The renderer previously ignored this return value and cached the requested dataspace as active even after failure. It now caches only successful applications and logs a failed dataspace application once per distinct attempted dataspace on the current surface. Surface replacement resets the attempt state, allowing a fresh attempt on the new window.
- Context7 and the Android NDK Native Window API reference confirm the return-value contract. No native compilation, build, CI or device validation was run.

### Playback critical-path and diagnostic audit (Cycle 164, 22 November 2026)

- Rechecked the current Media3 pin: `gradle/libs.versions.toml` specifies 1.11.1. Older 1.8.0 references in earlier dated audits are historical and must not be copied into current implementation decisions.
- Corrected the playback startup note's analytics description. `PlaybackDiagnostics.beginAttempt()` resets first-load and completion guards, and all six prepare call sites use `beginExoPlayerPrepareAttempt()`. The remaining correctness gap is event-to-media ownership: a delayed load callback can still be attributed to a newer attempt without matching its event timeline/window/period to the intended source. Keep these timings provisional until that correlation has a testable implementation.
- Confirmed the standard HLS segment-inspection path uses a dedicated OkHttp client with a 2.5-second whole-call timeout, while the outer `FutureTask` deadline is 3 seconds. This covers standard OkHttp response-body reads; the full-flavor YouTube chunked fallback uses its own transport and must be considered separately. The older generic statement that every timed-out worker can outlive the timeout was too broad.
- Identified a separate local-video entry-path candidate: `playbackMediaItemFromUrl()` can synchronously wait for up to 4 KiB of `file://`/`content://` header inspection through `runBlocking(Dispatchers.IO)` when called from Compose setup. Do not remove this sniff globally: it can prevent misleading `.m3u8`/`.mpd`/`.ism` file names from selecting adaptive MediaSources. Media3 1.11.1 `DefaultMediaSourceFactory` routes adaptive MIME types to adaptive sources and otherwise uses `ProgressiveMediaSource` with `DefaultExtractorsFactory` sniffing.
- Next safe implementation step for the local-file candidate is a test-first fast path that retains payload inspection only when the path-derived MIME would select an adaptive MediaSource, with coverage for correct adaptive files, progressive containers carrying misleading adaptive extensions, content URIs and unreadable providers. No code was changed because the required RED/GREEN regression run could not be performed without a local command runner; no Gradle task, test task, build, CI or device benchmark was started.
- Detailed evidence and the versioned Media3 references are in [player stream startup optimization](player-stream-startup-optimization-2026-11-19.md). This cycle is a source-level audit and documentation correction, not a measured startup improvement.

### Local progressive-video MIME fast path (Cycle 165, 22 November 2026)

- Implemented the Cycle 164 candidate in `PlaybackMediaItems.android.kt`. Local `file://` and `content://` sources with a known progressive path MIME (MP4, Matroska, WebM, TS, MOV, AVI, MPEG, etc.) now skip the pre-prepare 4 KiB payload read and its main-thread `runBlocking(Dispatchers.IO)` wait. Media3's `ProgressiveMediaSource` still performs its normal extractor sniff after its DataSource opens.
- Kept payload inspection for unknown local path MIME values and adaptive-looking paths (`.m3u8`, `.mpd`, `.ism`/`.isml`). This preserves correction of mislabeled adaptive extensions before `DefaultMediaSourceFactory` selects HLS/DASH/SmoothStreaming versus progressive playback. Explicit stream type and response-header MIME hints still take precedence.
- Added `PlaybackLocalMimeInspectionTest` host coverage for progressive local fast-path selection, adaptive extension inspection, unknown local paths and network URI exclusion.
- Evidence: the exact Media3 1.11.1 `DefaultMediaSourceFactory` source and API docs confirm adaptive MIME routing and progressive fallback; the progressive fallback uses `DefaultExtractorsFactory` to sniff the actual container. Context7 resolved the exact 1.11.1 library and Exa retrieved the official source/API contract.
- The host test was added but not executed, and no Gradle task, Kotlin compilation, build, CI, device playback or startup benchmark was run. This removes a known synchronous pre-read from common local progressive paths; the size of the user-visible improvement remains unmeasured. Unknown-extension content URIs may still require inspection and can still block the synchronous caller.

### Native read-ahead memory-window enforcement (Cycle 166, 22 November 2026)

- Fixed a mismatch in `NativeReadAheadDataSource`: the queue was bounded by `capacityBytes`, but each backing allocation was always 16 MiB and each upstream read always requested 32 KiB. This could allocate more mapped memory than the configured queue window, especially for small custom buffer settings, and could overshoot the queue cap by one read.
- Backing blocks are now sized to the lesser of 16 MiB and the remaining configured queue capacity. Upstream reads are also limited to the currently available queue capacity. Chunk fill/consume boundaries now use the actual mapped block capacity, including recycled blocks.
- Added host coverage for small configured windows, remaining-window block sizes, the 16 MiB upper bound and invalid zero-remaining requests. Test not run.
- Android's `SharedMemory.create(name, size)` allocates the requested size and `mapReadWrite()` maps the whole region; the exact Android API confirms this is real mapped native memory, not just a logical queue accounting value. Context7 confirmed the branch's Media3 1.11.1 dependency; Exa retrieved the Android SharedMemory API and Media3 DataSource contract.
- No Gradle task, compilation, build, CI, device playback or memory benchmark was run. The code now bounds the size of new blocks and the bytes requested per read to the configured window; runtime memory savings have not been measured.

### Read-ahead DataSource lifecycle metadata (Cycle 167, 22 November 2026)

- Corrected `NativeReadAheadDataSource` metadata ownership. Its `openedUri` and `openedHeaders` previously remained populated after `close()`, so callers querying a closed wrapper could observe the previous resource's URI and response headers.
- Metadata is now cleared after close, including when close/join exits exceptionally. Before a new open, prior metadata is cleared; if the upstream open fails, the wrapper captures the upstream's attempted-open URI and headers until the caller closes it, matching the Media3 1.11.1 DataSource contract.
- The exact Media3 DataSource API says URI/headers describe the currently open source, and Media3 1.11.1 release notes explicitly require failed-open URI/headers to remain observable until the subsequent close. This avoids stale-source attribution without changing network requests or buffering policy.
- No test, compilation, build, CI or device playback was run. The lifecycle change is source-reviewed only.


### Read-ahead final-block reclamation (Cycle 168, 22 November 2026)

- The native read-ahead consumer recycled a block only when `consumed == block.capacity`. A short final block is smaller than its capacity, so after the reader reached EOF and the consumer drained its written bytes, that mapped block remained retained in the session until `DataSource.close()`.
- The consumer now removes and frees a partially filled block once all written bytes have been consumed and the producer has reached EOF or finished after a terminal read failure. Full blocks continue to enter the reusable block pool; a partial block is never freed while the producer can still append to it.
- Added host coverage for partial-block release after producer completion, retaining a partial block while the producer may append, and recycling a full block before producer completion. Tests not run.
- This is bounded native-memory reclamation at end of input, not a measured playback speedup. No Gradle task, compilation, build, CI, device playback or memory benchmark was run.

### Read-ahead close error propagation (Cycle 169, 22 November 2026)

- `NativeReadAheadDataSource.close()` previously wrapped `upstream.close()` in `runCatching`, silently discarding close failures. That hid resource-cleanup errors from Media3 and made a failed close appear successful.
- Close now always attempts the reader wait even if upstream close fails, then propagates the upstream failure. If both operations fail, the reader-wait failure remains primary and the upstream-close failure is attached as suppressed. URI and response-header metadata are still cleared in `finally`.
- Added host coverage for propagation, ensuring the reader wait still runs, and retaining both failures when both cleanup steps fail. Tests not run.
- Context7's exact Media3 1.11.1 API documents `DataSource.close()` as a potentially failing operation; the 1.11.1 DataSource contract requires callers to close after open failures. Exa inspected the Media3 OkHttpDataSource close implementation and OkHttp response-body cleanup guidance. This preserves cleanup diagnostics; it does not claim faster playback.
- No Gradle task, compilation, build, CI, device playback or benchmark was run.


### Reclaim the reusable native read-ahead pool after producer completion (Cycle 170, 23 November 2026)

- The previous EOF fix released partially filled terminal blocks, but full blocks already returned to `freeBlocks` remained mapped until `DataSource.close()`. Once the producer has reached EOF or terminated, no further reads can reuse those blocks.
- The reader's completion path now frees the reusable pool immediately. A full block consumed after the producer has finished is freed rather than returned to that pool; full blocks remain reusable while the producer is active.
- Added host coverage distinguishing reusable full blocks from terminal full blocks. Tests not run. This shortens native-memory lifetime at EOF; no playback-speed or peak-memory benchmark was run.

### Recover selective buffered sources after close failure (Cycle 171, 23 November 2026)

- `SelectiveBufferedDataSource.close()` previously cleared `active` only after the delegate closed successfully. A thrown close error left the wrapper pointing at the failed delegate, and the same potentially invalid instance could be selected again on the next open.
- The wrapper now clears `active` in `finally` and invalidates only the delegate whose close failed, allowing the next open to create a fresh source. Successful delegates remain reusable, preserving the existing fast path.
- Added a host regression case that simulates a first-close failure, checks that the wrapper no longer exposes the old URI, and verifies that the next open creates a replacement delegate. Test not run. Media3's DefaultDataSource implementation was inspected as a reference for clearing the selected delegate in a `finally` block.

### Apply response-header overrides using HTTP field-name semantics (Cycle 172, 23 November 2026)

- `ResponseHeaderOverridingDataSource` previously merged overrides with case-sensitive map keys. HTTP field names are case-insensitive (RFC 9110 §5.1), so an upstream `content-type` and an override `Content-Type` could coexist. Consumers could then observe the upstream MIME value instead of the intended override, affecting MIME inference and adaptive source selection.
- Overrides now remove every existing key equal under case-insensitive comparison before inserting the override. Empty overrides return the upstream map unchanged.
- Added host coverage for differently cased keys, duplicate case variants, preserving unrelated headers and the no-copy empty-override path. Tests not run. RFC 9110 §5.1 was checked through Exa.

### Clean up partially created native read-ahead allocations (Cycle 173, 23 November 2026)

- Native block allocation could leak its SharedMemory descriptor if `mapReadWrite()` failed. The pre-27 file-backed fallback could also leave its temporary file or RandomAccessFile open if opening or mapping failed.
- Allocation now closes/unmaps any resource acquired before a failed mapping, removes the fallback temporary file, and preserves the original allocation failure while attaching cleanup failures as suppressed exceptions. Successful block release also retries deletion of the fallback file.
- Added host coverage for cleanup on allocation failure, preserving both the original and cleanup failures, and not running cleanup on success. Tests not run. The official Android SharedMemory API confirms `close()` and `unmap()` are separate lifecycle operations and mappings remain valid until unmapped.
- No Gradle task, Kotlin compilation, build, CI, device playback or benchmark was run for these cycles.


### Complete SharedMemory cleanup even when unmapping fails (Cycle 174, 23 November 2026)

- The native allocation cleanup added in Cycle 173 still called `SharedMemory.close()` only after `SharedMemory.unmap()` returned normally. If unmapping failed, the backing file descriptor could remain open despite the allocation failure being reported.
- Shared-memory cleanup now always attempts descriptor close after unmap, both for failed allocation rollback and normal block release. If both operations fail, the descriptor-close failure is propagated with the unmap failure attached as suppressed. The file-backed fallback likewise attempts temporary-file deletion even when closing its RandomAccessFile fails.
- Added host coverage for descriptor close after unmap failure and preservation of both cleanup failures. Tests not run. Android's SharedMemory API specifies that closing the descriptor does not itself unmap existing mappings, so both operations remain necessary.
### Make seek-preview teardown cancel promptly and reject stale work (Cycles 175–180, 23 November 2026)

**Cycle 175 — cancel a pending ExoPlayer frame wait**
- The ExoPlayer-backed seek-preview source inherited the default no-op SeekPreviewFrameSource.cancel(). Its CompletableFuture.get() wait could therefore remain blocked for the full 20-second frame timeout after the controller asked it to cancel.
- The source now cancels the pending frame future, immediately unblocking the waiting decode thread with CancellationException. Decoder release uses the same cancellation path.

**Cycle 176 — detach the exact source before asynchronous close**
- releaseConnection() and dispose() previously scheduled a coroutine that read the mutable source field later. If a new source was installed before that coroutine ran, cleanup could close the replacement rather than the source being released.
- Teardown now increments the generation, detaches the current source and resets open state synchronously under a lock. It cancels that captured instance immediately and closes that same instance asynchronously. A source that finishes opening after its generation was invalidated is rejected and closed rather than installed.

**Cycle 177 — reject results from an invalidated source generation**
- The frame worker now carries the generation captured before decoding and checks it again before treating a result as success or failure, caching the bitmap, or publishing it to Compose state.
- A late frame or late failure from a released/disposed source can no longer overwrite the current preview or count against the replacement source's failure budget.

**Cycle 178 — stop native thumbnail decode and delivery after feed close**
- Native thumbnail feed closure is now an atomic, immediate state transition instead of being set only after its queued native close operation runs.
- The JPEG decode path checks that state both before and after decoding, and main-thread success/error callbacks check it again before delivery. Late callbacks no longer spend CPU decoding thumbnails for a closed preview or update a disposed controller.

**Cycle 179 — make the initial frame cancellable too**
- The first ExoPlayer grabber is now published to the source as soon as it is constructed, before waiting for its first frame. Previously the source did not retain the grabber until after the first-frame wait returned, so cancellation could not reach the initial wait.
- Grabber release is idempotent to safely handle cancellation, timeout cleanup and normal close racing with one another.

**Cycle 180 — suppress queued open errors after close**
- The asynchronous feed-open failure callback now checks the same closed flag on the main thread, matching the success callback and preventing a late error from reopening fallback work after teardown.

**Cycle 181 — do not reattach a grabber after teardown**
- The initial open path already publishes the new grabber inside openAndAwait(), before waiting for its first frame. A second assignment after openGrabber() returned was redundant and could race with close(), reattaching a grabber that had just been detached and released. Removed the second assignment so source ownership has one publication point.

**Cycle 182 — keep the preview worker alive after expected source cancellation**
- Source teardown can now cancel an in-flight frame wait without cancelling the long-lived StateFlow collector. The worker first checks its own coroutine Job is still active; if cancellation came from an already-invalidated source generation, it discards that request and continues collecting. Actual worker/scope cancellation still propagates immediately.
- Added a host regression contract distinguishing stale-generation cancellation from cancellation in the current generation. Test not run.

**Regression coverage added (not executed)**
- Added composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/player/seekpreview/SeekPreviewLifecycleTest.kt covering pending-future cancellation, stale/disposed generation rejection, skipping thumbnail decode after close, and discarding a decode that overlaps close.
- Context7 was attempted for the coroutine and API documentation but its monthly quota was exhausted. The repository's pinned versions were checked directly (kotlinx-coroutines 1.10.2 and Media3 1.11.1). Exa retrieved the official Kotlin coroutine cancellation documentation and Oracle CompletableFuture API documentation; Oracle specifies that cancelling a CompletableFuture completes it with CancellationException and unblocks waiters. No dependency versions or APIs were changed.
- These changes target seek-preview cancellation latency, stale-frame correctness and avoiding obsolete thumbnail CPU work. No measured latency or battery improvement is claimed.
- No tests, Kotlin compilation, Gradle tasks, builds, CI, device playback, Macrobenchmark or Perfetto capture were run. Static review and remote-source verification only.
### Improve software video color conversion, native surface safety and frame timing (Cycles 183–187, 23 November 2026)

**Cycle 183 — preserve a usable timestamp when FFmpeg omits frame PTS**
- The JNI frame metadata previously collapsed AVFrame.pts and best_effort_timestamp into one value. When both were AV_NOPTS_VALUE, Kotlin passed Long.MIN_VALUE into Media3 as the output frame presentation time, which could make the frame fail the output-start-time check or carry an invalid timestamp.
- Native frame metadata now returns PTS and best-effort timestamp independently. Kotlin prefers PTS, then best-effort timestamp, and uses the input packet's Media3 timestamp only when FFmpeg has neither.
- Added host tests for all three precedence cases. Tests not run.

**Cycle 184 — configure FFmpeg YUV matrix and range explicitly**
- The software decoder converted source frames to YUV420P with swscale defaults, while separately attaching a dataspace derived from the source frame. The conversion path did not explicitly provide the source matrix or range, risking a mismatch between converted pixel values and the output dataspace on BT.709, BT.2020 and full-range material.
- The native converter now selects FFmpeg's ITU-601, ITU-709 or BT.2020 coefficient table from the decoded frame metadata and explicitly applies the frame's full/limited range to both sides of the YUV conversion. Failure to configure the conversion is surfaced as a frame-conversion failure instead of silently using mismatched defaults.
- FFmpeg 8.0's official libswscale API documents sws_getCoefficients() and sws_setColorspaceDetails(), including the source and destination range flags. No HDR tone-mapping claim is made; this change corrects matrix/range configuration for the existing 8-bit YUV output path.

**Cycle 185 — always unlock a successfully locked native surface buffer**
- nativeRender() previously returned an error if ANativeWindow_lock() succeeded but supplied a null buffer.bits pointer. That return path skipped ANativeWindow_unlockAndPost(), leaving a successfully acquired window buffer locked and potentially blocking later frame presentation.
- The successful-lock/null-bits error path now attempts unlockAndPost() before returning, and logs an unlock failure. A failed lock is still not unlocked; the existing -ENODEV surface-loss path still releases the native window and drops the frame.
- Android NDK documentation defines unlockAndPost() as the operation that unlocks a surface buffer after it has been locked.

**Cycle 186 — declare the packet timestamp time base to FFmpeg**
- The JNI bridge writes Media3's microsecond presentation timestamps directly into AVPacket.pts, but the AVCodecContext did not set pkt_timebase. FFmpeg documents pkt_timebase as the time base in which input packet PTS/DTS values are expressed and requires decoders to set it.
- The decoder now sets pkt_timebase to 1/1,000,000 before avcodec_open2(), matching the microsecond values supplied by Kotlin and making FFmpeg's output timestamp interpretation explicit.

**Cycle 187 — retain the correct color-space slot in Media3's output buffer**
- Expanding the JNI metadata to return separate PTS and best-effort timestamps shifted the frame-info array indices. Review caught that initForYuvFrame() was temporarily receiving the frame height in its colorspace argument.
- The decoder now reads the colorspace from its dedicated metadata slot through a small helper, and a regression test uses distinct height/colorspace values to catch this exact index mix-up.

**Validation and remaining decoder limitation**
- Media3 1.11.1's official SimpleDecoder source was inspected. Its decode loop handles an end-of-stream input buffer directly by emitting an EOS output buffer; it does not invoke the subclass decode() method for EOS. Therefore the current SimpleDecoder-based FFmpeg wrapper cannot drain delayed B-frames by adding a flush branch inside SoftwareVideoDecoder.decode(). Correct FFmpeg EOS draining needs a deliberate Decoder implementation or another architecture that can intercept EOS; that larger redesign is recorded as a follow-up rather than hidden behind an ineffective patch.
- Context7 resolved and queried AndroidX Media3 1.11.1, Android NDK native-window reference documentation and FFmpeg 8.0. Exa independently retrieved the official FFmpeg 8.0 send/receive and libswscale references and Android NDK native-window documentation. The repository pins Media3 1.11.1 and includes FFmpeg 8.0 headers in the native target.
- Added SoftwareVideoFrameTimestampTest.kt with four host regression cases covering PTS precedence, best-effort fallback, packet timestamp fallback and colorspace metadata indexing. Tests not run.
- No CMake/NDK build, Kotlin compilation, Gradle task, test execution, CI, device playback, HDR validation or performance benchmark was run. Source-level review and remote GitHub verification only; no measured playback improvement is claimed.

### Software video output-buffer and YV12 surface validation (Cycles 188–191, 23 November 2026)

**Cycle 188 — validate I420 output-buffer layout in Kotlin**
- Added an overflow-aware requiredSoftwareYuv420BufferSize() helper. It rejects non-positive dimensions, undersized luma/chroma strides, arithmetic overflow and capacities that cannot fit a Java ByteBuffer.
- The decoder checks the allocated direct output buffer's capacity before passing it to FFmpeg. Surface rendering repeats the check before crossing JNI, so both conversion and presentation boundaries enforce the expected I420 layout.

**Cycle 189 — validate direct-buffer capacity again at the JNI boundary**
- nativeConvertFrame() and nativeRender() now obtain the direct-buffer capacity and validate it against the required I420 byte count before calculating plane offsets or calling swscale/copying pixels.
- A non-direct buffer, negative JNI capacity, invalid stride or undersized buffer is rejected before native pointer arithmetic. The size calculation uses checked size_t multiplication/addition to avoid wraparound.

**Cycle 190 — reject incomplete native-window buffers instead of posting clipped frames**
- nativeRender() previously clipped the copy to the smaller of the requested frame and locked buffer dimensions. That could post a partial image if the native window returned an unexpected geometry.
- It now validates the locked buffer dimensions and luma stride before writing any plane. Invalid locked buffers are unlocked and rejected rather than publishing a partially copied frame.
- The JNI surface global reference is also checked; if NewGlobalRef() fails after acquiring the native window, both acquired resources are released.

**Cycle 191 — enforce the Android YV12 layout contract**
- Android's YV12 layout requires even width and height and a 16-pixel-aligned luma stride. The native renderer now rejects odd frame dimensions before requesting YV12 geometry, and validates the returned buffer's even dimensions and 16-aligned stride before calculating chroma-plane offsets.
- Kotlin applies the even-dimension check before calling JNI. The I420 conversion helper still supports odd frame sizes; the stricter rule applies only to the YV12 native-window presentation path.
- Added host regression cases for odd-sized I420 buffer calculations, invalid/undersized strides, Java ByteBuffer capacity limits, and even-dimension YV12 surface requirements. These tests were added but not executed.

### Evidence and verification boundary
- Context7 resolved Android NDK reference documentation and confirmed that ANativeWindow_lock() returns a buffer for CPU writing and ANativeWindow_unlockAndPost() is the required unlock/post operation. The repository's Media3 version remains 1.11.1; no Media3 API or dependency was changed.
- Exa retrieved the Android platform ImageFormat.YV12 definition and AOSP NdkImage YV12 plane-layout handling. Those sources specify even dimensions, 16-pixel luma-stride alignment, c_stride = ALIGN(y_stride / 2, 16), and the Y/Cr/Cb plane offsets. The native renderer now validates the constraints it relies on before writing.
- This is defensive correctness and native-memory safety work at the software-decoder output boundary. It is not a measured frame-rate, startup or playback-smoothness improvement.
- No Kotlin tests, Gradle tasks, CMake/NDK build, compilation, CI, APK, device playback, HDR validation, Macrobenchmark or Perfetto capture was run. Static source review and GitHub re-fetch only.
- The separate FFmpeg send/receive queue issue remains open: FFmpeg 8.0 requires receiving available frames until EAGAIN before retrying a packet and supports zero or multiple output frames per input packet. The current SimpleDecoder wrapper still cannot intercept its EOS input to drain delayed B-frames. A correct fix requires a deliberate decoder/renderer queue redesign; these buffer guards do not claim to solve it.

### Software decoder queue, multi-frame delivery and EOS drain (Cycles 192–198, 23 November 2026)

**Cycle 192 — replace the one-input/one-output SimpleDecoder wrapper with a bounded asynchronous Decoder**
- Replaced SimpleDecoder inheritance with the Media3 Decoder interface and a dedicated worker thread. This is necessary because SimpleDecoder consumes EOS before invoking the subclass decode method, preventing FFmpeg drain signaling.
- Preserved the renderer's callback/executor contract and input/output buffer ownership. Six direct input buffers and six reusable output buffers bound queue memory and apply backpressure when the renderer is holding frames.
- Input buffers now grow on demand instead of preallocating the previous default 768 KiB for every slot. Media3's DecoderInputBuffer still reserves FFmpeg's 64-byte packet padding.

**Cycle 193 — retain packets across EAGAIN and drain every available frame**
- Native packet submission now returns a distinct EAGAIN status instead of internally receiving one frame and retrying once. The Kotlin worker retains the exact input buffer until FFmpeg accepts that packet.
- After an accepted packet, the worker repeatedly receives and publishes frames until FFmpeg returns EAGAIN. It does not submit the next packet while output remains available in FFmpeg, and it pauses receiving when the bounded output pool is exhausted.
- A decoded AVFrame remains owned by the native decoder until conversion or explicit discard completes. New JNI discard support consumes seek-preroll frames without converting them.

**Cycle 194 — send an explicit FFmpeg end-of-stream packet and drain delayed frames**
- EOS input is now handled by the custom Decoder rather than SimpleDecoder. The worker sends a null AVPacket, retries it only after receiving pending output when send returns EAGAIN, then receives until AVERROR_EOF.
- The Media3 EOS output buffer is queued only after FFmpeg reports EOF, so delayed B-frames and other buffered frames are delivered before the renderer sees end-of-stream. The same path is used when DecoderVideoRenderer signals EOS before a format-driven decoder replacement.

**Cycle 195 — serialize flush, seek and release against native decode work**
- Decoder flush is a non-blocking worker barrier. It immediately returns queued/dequeued input ownership and releases queued outputs, marks the new decode epoch, then lets the worker finish any in-flight native call, release the pending packet, call avcodec_flush_buffers() and reset queue/drain state before processing new input. This follows SimpleDecoder's non-blocking flush behavior and avoids making the playback thread wait for software decode during seeks.
- The decoder preserves the Media3 setOutputStartTimeUs contract: the start timestamp can be changed before the first queued input or after a completed flush, not merely when the input pool happens to become empty.
- Native release is serialized on the worker after it exits. Callback dispatch is suppressed while flushing or after release, and the renderer clears its reference after releasing the decoder.

**Cycle 196 — avoid YUV conversion when a frame cannot be presented**
- Frames earlier than Media3's output start timestamp are discarded before swscale conversion, while FFmpeg still processes reference pictures to preserve subsequent decode correctness.
- DecoderVideoRenderer intentionally leaves its underlying decoder output mode unchanged when output is removed. SoftwareVideoRenderer now observes MSG_SET_VIDEO_OUTPUT and sets the software decoder mode to NONE when the payload is cleared or unsupported. Frames decoded during that interval are discarded without allocating/converting I420 output; conversion resumes when a valid Surface or VideoDecoderOutputBufferRenderer is attached.
- Output mode is snapshotted once per frame to avoid inconsistent mode checks during a surface transition.

**Cycle 197 — reconcile input samples with decoded frames at drain completion**
- The custom decoder tracks total queued input samples and produced frames. At FFmpeg EOF, any remaining input samples that produced no frame are reported through skippedOutputBufferCount on the EOS output, keeping DecoderVideoRenderer's in-flight buffer accounting aligned for format transitions and stream end.
- Skipped-output counts now saturate at Int.MAX_VALUE instead of overflowing. Regression tests cover packets retained over EAGAIN, multiple frames per packet, output-pool backpressure, EOS retry/drain, flush reset, no-output/seek skipping, sample reconciliation and counter saturation.

**Cycle 198 — release the renderer's last decoder reference**
- SoftwareVideoRenderer now clears its decoder field in a finally block after the base renderer releases the decoder. The decoder detaches its callback/executor and clears queued/dequeued buffers at release, preventing stale renderer references and buffer pools from being retained across format changes or disable/re-enable cycles.

**Cycle 199 — make flush non-blocking on the playback thread**
- The first custom-Decoder implementation waited for the worker to finish its in-flight native operation before returning from flush(). Review against Media3's SimpleDecoder flush contract showed this could stall the playback thread during a seek.
- flush() now immediately clears queued input/output ownership, clears stale decoder exceptions and posts a flush barrier. The worker completes the current native call, discards its stale output, releases any pending input, calls avcodec_flush_buffers() and processes newly queued input only after the barrier.
- New-epoch input can be queued immediately after setOutputStartTimeUs(); the worker prioritizes the flush barrier, and it dispatches input-available again after completing the barrier so the renderer can refill any buffer that was still in flight.
- Decode failures from the stale pre-flush operation are suppressed rather than reported against the new seek position. No build or seek benchmark was run, so reduced seek stalls are an architectural expectation, not a measured result.

**Cycle 200 — fail fast on an impossible dual-EAGAIN decoder state**
- FFmpeg 8.0 explicitly forbids send and receive from both returning EAGAIN at the same time. The flow state now records when a send was blocked and requires at least one received frame before accepting receive-side EAGAIN and retrying the packet/EOS signal.
- Added a regression test for this invalid state so a future API or state-machine regression fails explicitly instead of allowing an endless send/receive retry loop.

**Cycle 201 — report native flush failures without retrying a broken barrier forever**
- Worker failures from the flush action are now distinguished from stale decode failures. A native flush failure clears the pending barrier, releases queued input ownership and is surfaced through the Decoder exception callback instead of being suppressed as pre-seek work and retried indefinitely.
- Errors from an in-flight decode operation that belongs to the old seek epoch remain suppressed when a flush is already pending.

**Cycle 202 — use Media3 scrubbing mode for interactive ExoPlayer timeline drags**
- The standard, legacy and folded Compose timelines now report drag lifecycle separately from ordinary touch/tap interactions. ExoPlayer enters scrubbing mode only while the user is actively dragging; it receives seek updates during the drag and a final seek on release.
- Tap-to-seek, MPV playback and party-locked seeking retain their existing single-seek behavior. The shared controller API defaults to a no-op so engines without a matching native mode are unaffected.
- Scrubbing mode is explicitly disabled when the timeline interaction ends or the ExoPlayer surface is disposed.

**Cycle 203 — scale scrubbing seek tolerance to the actual timeline width**
- The timeline measures its laid-out width and converts a 2dp touch tolerance into Media3's fractional seek tolerance. The fraction is recomputed when width or display density changes, avoiding a fixed time tolerance that would be inaccurate across short and long media.
- The player clears the temporary fractional tolerance when scrubbing ends, restoring the player's ordinary seek parameters for normal playback and isolated seeks.
- Added host tests for drag-only activation, disabled/zero-duration cases, density-independent tolerance and invalid layout measurements.

**Cycle 204 — keep remote Cast playback on its existing seek path**
- Added an explicit player-controller capability for interactive scrubbing rather than inferring it only from the underlying engine name.
- The Cast-aware controller disables the capability while a remote session is active and prevents scrubbing-mode commands from reaching the paused local ExoPlayer. This also prevents repeated drag updates from becoming a burst of remote Cast seek requests.
- The default capability is enabled only for ExoPlayer-backed controllers; MPV and other implementations remain on their existing behavior.

**Cycle 205 — make scrub cleanup safe across player disposal**
- The ExoPlayer controller now ignores late timeline cleanup callbacks after its player has been released. The release path explicitly exits scrubbing mode before marking the instance released and calling release(), preventing a disposed timeline from sending a command to a dead player.

**Cycle 206 — honor Android's explicit frame-rate matching opt-out**
- The ExoPlayer surface now reads Android 12+ DisplayManager's Match content frame rate preference and disables Media3's Surface frame-rate requests when the user selects Never. On older Android versions, unknown preference values and allowed preferences, the existing Media3 seamless-only strategy remains in place.
- Deliberate compatibility boundary: Media3 1.11.1 exposes OFF and ONLY_IF_SEAMLESS strategies, but no ALWAYS strategy. This change does not force non-seamless refresh-rate switches or claim to implement the system's Always behavior; that would require app-managed Surface.setFrameRate handling using a reliable source frame-rate signal and explicit surface lifecycle cleanup.
- Added host coverage for Never, Seamless only, Always, and unknown preference mapping.

**Cycle 207 — reduce idle ExoPlayer snapshot wakeups**
- ExoPlayer's UI snapshot loop now keeps its 250ms cadence while actively playing, but stops polling entirely while paused. Player.Listener publishes snapshots immediately for state changes, position discontinuities and timeline changes; the 250ms ticker is active only while the player is actually playing.
- Added immediate snapshot publication for position discontinuities and timeline changes, so paused seeks and duration/timeline updates do not wait for the slower fallback poll.
- Added host tests for the active polling interval and the absence of an idle polling interval.

**Cycle 208 — transfer software-decoded frames without an intermediate pixel buffer**
- The Media3 surface-YUV path now transfers a reference-counted FFmpeg AVFrame through VideoDecoderOutputBuffer.decoderPrivate and initForPrivateFrame(). The frame remains owned until Media3 renders or releases that output buffer.
- This removes the per-frame Java direct YUV buffer allocation and avoids the former full-frame copy from that buffer into the Android surface. The alternate VIDEO_OUTPUT_MODE_YUV path retains the existing direct-buffer conversion for GL/output-buffer renderers.
- Private-frame ownership is transferred exactly once, cleared before output-buffer reuse, and released when the renderer releases or drops a frame. Queued frames are also released on flush, decoder failure, and decoder shutdown. The fixed six-output-buffer pool bounds outstanding native frame references.

**Cycle 209 — convert directly into the device's locked YV12 surface**
- The native renderer now passes the locked ANativeWindow_Buffer planes and actual device strides directly to FFmpeg sws_scale(). It writes the Y plane and the reversed V/U chroma planes in the Android YV12 layout, eliminating the intermediate-frame copy.
- The native path validates the actual surface pixel format, even frame dimensions, buffer geometry, stride alignment, chroma stride, and plane-offset arithmetic. Every successful surface lock is paired with unlock/post, including validation and conversion failures.
- The existing FFmpeg color matrix/range handling and Android dataspace selection are retained, now using the retained AVFrame's metadata at render time.

**Cycle 210 — keep output modes and native-frame ownership isolated**
- Private AVFrame ownership is used only for VIDEO_OUTPUT_MODE_SURFACE_YUV; the VIDEO_OUTPUT_MODE_YUV path continues to use Media3's regular YUV planes and dataspace metadata. This avoids treating the legacy dataspace value as a native pointer.
- A reused output buffer has its previous private value cleared before a new frame is initialized. Odd-sized frames are rejected before private-frame transfer because the YV12 surface layout requires even dimensions.
- Added host coverage for the surface-only private-frame mode and one-time native handle transfer. These tests were added but not executed.

**Cycle 211 — release retained GL buffers when switching to native surface output**
- When a pooled decoder output switches from the GL/YUV data-buffer mode to native surface mode, the decoder now clears the previous direct ByteBuffer and its plane/stride views before retaining the AVFrame. This prevents an old full-frame YUV allocation from remaining reachable in a reused surface output buffer.
- Added host coverage proving all three retained YUV storage references are cleared during the mode transition. The test was added but not executed.

### Evidence and validation boundary
- Context7 resolved the repository's AndroidX Media3 1.11.1, Kotlin 2.4.10 and FFmpeg 8.0 documentation. The exact Media3 1.11.1 Decoder, SimpleDecoder, DecoderVideoRenderer, DecoderInputBuffer and VideoDecoderOutputBuffer sources were inspected. Kotlin's JVM interop guidance was used for the Java monitor wait/notify implementation.
- Exa independently retrieved FFmpeg 8.0's official send/receive API documentation. It confirms that a send-side EAGAIN requires receiving output before retrying the same packet; receive must be repeated until EAGAIN; a packet may produce zero or multiple frames; and EOS requires a null packet followed by receive calls through AVERROR_EOF. The AndroidX renderer source confirms that its callback executor wakes the playback thread and that it queues EOS during decoder replacement.
- The software surface path now removes a per-frame Java YUV allocation and an intermediate full-frame surface copy by construction. The real-world frame-time, dropped-frame, CPU, memory and thermal impact remains unmeasured; no measured smoothness or performance percentage is claimed.
- Added host regression tests for the playback and decoder changes (cycles 202–211) but did not execute them. No Gradle task, Kotlin compilation, CMake/NDK build, CI, APK, device playback, HDR validation or benchmark was run, as requested.
- The output-count reconciliation is aggregate: it accounts for input samples that produce no frame once draining completes. Media3's renderer itself tracks buffers per input sample, so codec-specific cases where a single compressed sample expands into multiple independent video frames remain a renderer-contract edge case to validate with real media before claiming universal coverage.


**Cycle 212 — reuse native AVFrame owners across Media3 output-buffer reuse**
- Added a bounded six-entry native frame-handle pool, matching the decoder's six output buffers. A released surface output returns its AVFrame owner struct to the pool; the next surface frame reuses it with av_frame_unref() before av_frame_ref() attaches the newly decoded frame's reference-counted pixel buffers.
- The native transfer consumes a reused handle on both success and failure. Decoder shutdown drains pooled handles; output frames released after shutdown are freed directly. The GL/YUV output mode remains unchanged.
- Added host coverage for FIFO reuse, empty acquisition, capacity bounds and shutdown draining. The tests were added but not executed.

**Cycle 213 — cache swscale color-matrix configuration between metadata changes**
- The direct YV12 surface path and legacy GL/YUV conversion path cache swscale matrix/range configuration by source dimensions, pixel format, colorspace and full/limited range.
- FFmpeg's coefficient lookup and sws_setColorspaceDetails() are performed only when one of those inputs changes, rather than for every decoded frame. The actual matrix/range values and pixel conversion path are unchanged. Cycle 216 then isolates each cache in its own context to preserve this optimization without cross-thread sharing.

**Cycle 214 — recover the missing attempt-safe playback diagnostics integration from PR #31**
- The current branch already contained PR #31's separate-audio buffering/source-selection work, but its load diagnostics still used one boolean per data type. The missing task correlation was ported without replacing the newer source-selection implementation.
- Initial manifest loads and audio/video media loads are now tracked by loadTaskId and track type. Completion events must match the exact task that started in the current prepare attempt; stale completions from an earlier attempt are rejected using LoadEventInfo.elapsedRealtimeMs minus loadDurationMs.
- Rebuffer starts/completions are independently tracked per media track and task, including completion callbacks that arrive after the player has returned to READY. Added host coverage for stale completions, task mismatches, separate audio/video tracks and rebuffer completion ordering.

**Cycle 215 — honor Android's explicit Match content frame rate = Always preference**
- On Android 12/API 31+, the Always preference now uses the displayed PlayerView SurfaceView's Surface.setFrameRate() with the exact input Format.frameRate, FRAME_RATE_COMPATIBILITY_FIXED_SOURCE and CHANGE_FRAME_RATE_ALWAYS. Media3 remains seamless-only until the app-managed non-seamless request is eligible; only while that direct request is active is Media3's strategy switched OFF, preventing competing requests.
- Surface requests are cleared when playback is paused, idle or ended, and re-applied after Surface creation/reconfiguration. Buffering retains the request. Live playback and VOD with a known duration of at least five minutes are eligible; short VOD clips retain seamless matching to avoid disruptive non-seamless switches for brief content. The latest input frame rate is retained so a SurfaceView attached after the format callback still receives the correct request.
- Never still disables frame-rate matching. Seamless-only and unknown preferences continue using Media3's seamless-only strategy. Added host coverage for preference routing, playback-state gating and the long-content boundary.

### Follow-up evidence and validation boundary (cycles 212–215)
- Context7 was used for AndroidX Media3 1.11.1 and FFmpeg 8.0. The FFmpeg documentation supports reusing AVFrame structs by unreferencing before taking a new frame reference. Android platform SDK documentation was not indexed by Context7, so the Surface.setFrameRate overload, strategy constants, clear-with-zero behavior and long-running-video guidance were checked against the official Android Developers Surface API reference and media frame-rate guide. AndroidX Media3 source was inspected for PlayerView's default SurfaceView and AnalyticsListener.onVideoInputFormatChanged().
- AndroidX Media3 LoadEventInfo source confirms elapsedRealtimeMs is the timestamp of each load event, loadDurationMs is the duration up to that event, and loadTaskId identifies the load task. This supports rejecting stale completion events by subtracting duration from the completion event timestamp.
- The software-decoder changes remove per-frame AVFrame struct allocation/free and repeated swscale matrix configuration by construction; the Always path adds the system-requested refresh-rate mode switch where supported. No CPU/frame-time, dropped-frame, thermal or visual improvement is claimed as measured.
- Host regression tests were added first, but not executed. No Gradle tests, Kotlin compilation, CMake/NDK build, CI, APK, device playback, or benchmarks were run. Static source inspection only; runtime/device validation remains required before treating these changes as release-verified.


**Cycle 216 — isolate swscale contexts across decoder and playback threads**
- The worker thread can convert a GL/YUV output while the playback thread renders a previously queued private AVFrame to the Android surface. Both paths previously shared one mutable SwsContext and called sws_getCachedContext/sws_scale concurrently.
- Added independent SwsConversionState instances for GL/YUV conversion and direct-surface rendering. Each owns its own SwsContext and cached matrix/range key; decoder destruction frees both contexts.
- This removes the cross-thread context mutation/reconfiguration race during output-mode changes while preserving the existing conversion algorithm and per-path metadata cache.

- Exa inspected FFmpeg's libswscale implementation: sws_scale mutates per-context internal state, and sws_getCachedContext can replace/free the supplied context when parameters change. Separate contexts are therefore used for the concurrently active output paths rather than sharing one mutable instance.


### Branch and pull-request integration audit — 23 November 2026
- Started from `main-build-testing` at `6a38b85c206d5a68ae3262ef278c2b68557c34df`. The playback feature branch was 18 commits ahead and zero behind. It was fast-forwarded without force to `675ab868e51bf0791d3250d91cd1efca50c74cf2`; GitHub now reports `main-build-testing` and the feature branch identical.
- The repository has no open pull requests. The PRs with an actual GitHub merge timestamp are #12, #14, #15, #17 and #18.
- Playback PRs #31–#34 are closed without a GitHub merge. Their source state was checked rather than assuming closure meant integration: #32's bounded HLS rewrite and #33's Media3 1.11.1 upgrade are already present; #34's scrubbing/frame-rate/idle-polling work (cycles 202–211) is already present; #31's separate-audio source-selection work is present but its task-correlated diagnostics were missing and are now ported as cycle 214.
- Download/network PRs #19–#30 are also closed without merge and are outside this playback change set. The audit found outstanding work still not integrated: the unknown-SAF-size export guard from #25/#27, generation-guarded store removal from #26/#29, per-file keyed lock integration from #22/#23/#30, and duplicate network-interceptor removal from #19–#21/#30. The strong-validator/weak-ETag resume check from #24/#28 is present in the current transfer code. These closed PRs must not be described as merged.
- PR #11, titled “Merge upstream enhanced: integrate 206 missing commits”, is closed without merge. The live branch comparison now reports `enhanced` 3,155 commits ahead and `main-build-testing` 11 commits ahead of it. The closure comment states the legacy React Native app is being discontinued for a Compose Multiplatform rewrite and that rewrite PR intake is not open. No bulk merge was attempted because this is a large, divergent codebase transition, not a safe fast-forward or a playback-only integration.
- PR #31 and #34 also carry the maintainer wind-down notice. No replacement PR was opened. This work was integrated only into the user's `main-build-testing` branch as requested.
- The new head has no associated GitHub Actions workflow runs. No build, test task, CI workflow, APK generation or device validation was started.


**Cycle 217 — enable Media3 hardware-video duration-to-progress scheduling**
- The custom SubtitleOffsetRenderersFactory now enables setEnableMediaCodecVideoRendererDurationToProgressUs(true) only on Android 12/API 31+, where Media3's asynchronous MediaCodec queueing is enabled by default. This lets the hardware video renderer report the next output-frame progress deadline to Media3's dynamic playback scheduler rather than relying on its default polling interval.
- Media3 1.11.0 enabled dynamic ExoPlayer work-loop scheduling by default. Its 1.10.0 release added the renderer-side duration-to-progress hint; the exact 1.11.1 DefaultRenderersFactory source documents that this hint only takes effect for asynchronous MediaCodec decoders with a registered callback and can increase CPU idle time/reduce power use.
- The custom FFmpeg SoftwareVideoRenderer is not changed: this opt-in is specifically the MediaCodec renderer capability and does not pretend to provide a next-frame deadline for the software decoder.
- Added host coverage for the API 30/31 eligibility boundary. The test was added before the helper and renderer wiring, but no local test runner was available to establish a RED/GREEN execution.

**Cycle 218 — capture actual dropped-frame and frame-processing diagnostics**
- Added source-session dropped-video-frame totals to PlaybackDiagnostics, with non-negative accumulation and saturation at Long.MAX_VALUE. The counter deliberately survives prepare-attempt changes because delayed AnalyticsListener callbacks may arrive after a retry begins.
- The Media3 analytics listener now logs dropped-frame batches with the source-session cumulative count, event playback position, callback interval and decoder name. It also logs Media3's aggregated video-frame processing offset as an average per frame, omitting invalid zero/negative frame-count samples.
- These signals make decoder/render pressure observable on real devices instead of relying only on first-frame and decoder-initialization timestamps. They are diagnostics only and do not change frame dropping, buffering, track selection or playback timing.
- Added host test source for dropped-frame accumulation across prepare attempts, saturating overflow behavior and processing-offset averaging. The tests were not executed; no Gradle test, Kotlin compilation, Android build, CI, device playback or benchmark was started.
- Exact dependency is Media3 1.11.1. Context7 checked its versioned release notes/API surface; Exa independently checked Android Developers' Media3 analytics and customization guidance and the exact AndroidX DefaultRenderersFactory implementation. The relevant sources are [Media3 1.11.1 DefaultRenderersFactory](https://github.com/androidx/media/blob/1.11.1/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/DefaultRenderersFactory.java), [Media3 release notes](https://github.com/androidx/media/blob/1.11.1/RELEASENOTES.md), [asynchronous buffer queueing](https://developer.android.com/media/media3/exoplayer/customization) and [Media3 analytics](https://developer.android.com/media/media3/exoplayer/analytics). Android Developers documents that async MediaCodec queueing is default from API 31 and that renderer duration-to-progress scheduling only activates for asynchronous MediaCodec callbacks.

### Verification boundary — cycles 217–218
- GitHub source was edited on an isolated feature branch based on main-build-testing at 4e0356ffdadf30bad486c436e61bc131cb0a4ba0. The API-eligibility and dropped-frame accounting tests were committed before their corresponding production wiring. The frame-offset average assertion was added after its pure helper and is not claimed as TDD-verified. Host tests were not run because this environment has no repository checkout/Gradle execution environment; no build or CI was started.
- Static self-review completed against freshly re-fetched files: the exact 1.11.1 setter and AnalyticsListener callback signatures match; the API 30/31 policy and overflow helper are covered by host-test source; dropped-frame totals remain source-session scoped; the note matches the implementation. No compiler or test runner was available, so source-level review is not compilation or test execution. No runtime, battery, thermal, frame-drop or power improvement is claimed as measured.


**Cycle 219 — make Android download resumption, deletion, export, and lock lifecycle safe**
- Resumable transfers now send a Range request only when the persisted validator is a syntactically valid strong entity tag. Legacy Last-Modified values, weak ETags, malformed tags, or missing validators cause the partial sink to be truncated and the transfer to restart from byte zero. Only strong response ETags are persisted; Last-Modified is no longer used as an unverified If-Range substitute.
- Download-store removal now requires the exact transfer generation and returns the removed record only when that generation is still current. The scheduler cancels the system job only after that guarded removal succeeds. Delayed cleanup remains serialized with transfer execution and rechecks that no replacement generation has appeared before deleting files.
- SAF export now counts bytes actually read and written and verifies that count against the source file length. It compares the destination's reported DocumentFile length only when the provider reports a positive value; AndroidX DocumentFile returns 0 when COLUMN_SIZE is unavailable, so 0 is not treated as proof of an incomplete non-empty copy.
- Replaced the scheduler's permanently growing filename-to-Mutex map with a reference-counted keyed mutex. Each caller is counted before it can wait, including cancelled waiters; entries are removed only when the reference count reaches zero and tryLock confirms the mutex is idle. The count and removal decision are serialized with ConcurrentHashMap.compute for the key.
- Evidence: RFC 9110 §13.1.5 defines If-Range and prohibits weak entity tags; an HTTP-date is permitted only when it is a strong validator. This implementation deliberately uses strong ETags only because it does not persist the response Date needed to establish a strong Last-Modified validator. The AndroidX DocumentFile source documents length() as a COLUMN_SIZE query with a default of 0 when unavailable. The exact kotlinx.coroutines 1.10.2 Mutex source confirms cancellable lock acquisition, unlock-on-cancellation after acquisition, fairness, tryLock behavior, and withLock's finally-based unlock.
- Validation boundary: no test sources were added or executed, and no Gradle task, compilation, build, CI, APK generation, or device test was started. The changes received source-level review only; runtime and regression verification remain outstanding.

**Correction to the closed-PR audit above**
- The earlier statement that strong-validator resume handling from PR #24/#28 was already present was incorrect. At baseline commit 66e1142, AndroidDownloadTransfer still fell back to Last-Modified and could issue Range without a strong validator. Cycle 219 closes that gap by requiring a strong ETag before resuming.


**Cycle 220 — preserve FFmpeg software-video colorimetry through both output paths**
- Expanded the native decoded-frame metadata contract to return FFmpeg 8.0 color_primaries, color_trc, and color_range independently from the YUV matrix classification. Android display standard is now derived from source primaries when specified; the matrix is used only as a fallback for unspecified primaries. This corrects cases where BT.2020 primaries were labelled BT.709 because the YUV matrix differed.
- Added explicit Android dataspace mappings for BT.709, BT.470M, BT.601 625/525, BT.2020, Film, DCI-P3 and the exact Display-P3/sRGB/full-range combination. Transfer mapping now distinguishes linear, sRGB, gamma 2.2, 2.6 and 2.8, SMPTE 170M-family transfer, PQ and HLG instead of collapsing all non-PQ/HLG transfers into SDR. Full versus limited range is retained.
- Both the direct ANativeWindow YV12 path and the Media3 YUV output path now receive the same per-frame dataspace. In direct-surface mode the dataspace is carried in the output buffer's otherwise-unused colorspace field while decoderPrivate continues to own the native AVFrame handle; this avoids losing color metadata when using the zero-intermediate-copy surface path.
- Added host regression coverage for matrix/primaries independence, explicit PAL/NTSC primaries, Film/DCI-P3/Display-P3, transfer-function mappings, full/limited range, unknown-metadata fallback and per-frame output-buffer ownership.
- Sources checked: FFmpeg 8.0 libavutil/pixfmt.h (the exact enum values used by JNI), Android NDK ADataSpace definitions and ANativeWindow buffer API, and the exact Media3 1.11.1 VideoDecoderOutputBuffer contract. No Media3 dependency bump was made; 1.11.1 remains the stable release, while 1.12.0-beta01 was reviewed but not adopted without a full compile/regression pass.
- Validation boundary: regression tests were added but not executed. No Kotlin compilation, native C/C++ compilation, Gradle task, build, CI, APK generation or device playback run was started. This is source-reviewed only; actual device colour output still needs verification on SDR, HDR10/PQ and HLG material.

**Cycle 221 — avoid duplicate native seek-preview work for exact cached frames**
- Native thumbnail scrubbing now reuses an exact-position cached frame without issuing another feed decode request. Any delayed, not-yet-issued request is cancelled when the exact cached frame is already available. Nearby cached frames still act as visual placeholders but do not suppress a request for the exact requested position.
- Background warm-up now checks for an exact cached anchor frame before requesting another decode. When a prior feed frame is already available, it reuses that frame and continues the normal prefetch schedule rather than restarting decode work.
- Added host regression coverage for exact cached positions, nearby-but-not-exact positions, and cache misses.
- Validation boundary: tests were added but not run; no build or CI was started. The expected benefit is fewer redundant thumbnail decode/feed requests during repeated scrubbing; no frame-time or network reduction is claimed as measured.


**Cycle 222 — keep seek-preview scrubbing requests latest-wins**
- The Android native thumbnail adapter previously submitted every scrub position to a single-thread executor's unbounded work queue. When native thumbnail work took longer than the scrub event cadence, obsolete positions could accumulate ahead of the current thumb position.
- Replaced per-position executor submissions with a single atomic latest-request slot and one scheduled drain. A burst of positions now retains only the newest pending target while a native request is in flight; the drain consumes the latest request and loops only if another target arrived. The close path clears pending work, and late requests are ignored once closed.
- Added host regression coverage for latest-position retention, empty-after-take behavior and clearing pending work during close.
- This bounds queued scrub work to one pending target plus the currently executing native call. It is a queue/backlog guarantee, not a measured thumbnail latency or frame-rate improvement.

**Cycle 223 — preserve the complete seek-preview frame across orientations**
- The ExoPlayer preview grabber previously used `Presentation.createForHeight` with a height derived from a 16:9 assumption. Portrait sources therefore received a very narrow decode target, and the preview bubble then used `ContentScale.Crop`, cutting off substantial parts of portrait frames and ultrawide edges.
- Switched the Media3 1.11.1 preview effect to `Presentation.createForShortSide`, which sizes from the shorter side regardless of orientation. The overlay now uses `ContentScale.Fit` so the complete decoded frame remains visible inside its existing bounded preview bubble; black letterboxing is preferred over silently cropping source content. The bubble's existing 1.0–2.4 aspect-ratio bounds remain unchanged.
- Extracted the short-side sizing and display-aspect-ratio calculations into pure helpers and added host test source for landscape scaling, portrait bounds, ultrawide bounds and invalid dimensions.
- Context7 confirmed `Presentation.createForShortSide` is present in Media3 1.11.1 (introduced in 1.8.0). This does not change the player renderer or the main playback output path.



**Cycle 224 — skip GPU readback when no seek-preview request is waiting**
- The ExoPlayer preview effect previously performed `glReadPixels`, allocated an ARGB bitmap and copied the pixel buffer for every frame reaching the reader, even after the pending frame future had been cancelled or the grabber had been released.
- Added a request/release guard before the GPU readback. When no active waiter exists, the shader now immediately calls `onInputFrameProcessed` to return the input texture to the effect pipeline without transferring pixels to CPU memory or allocating a bitmap. Active requests retain the existing readback and delivery path.
- Added host test source for active, cancelled/no-waiter and released states.
- Expected effect: avoid unnecessary GPU-to-CPU readback and bitmap allocation for stale/cancelled preview frames. No measured GPU time, memory allocation or scrub latency improvement is claimed.

**Verification boundary — cycles 222–224**
- Source changes and regression-test source were committed on `feature/seek-preview-quality-responsiveness`; the feature branch is intended for fast-forward integration into `main-build-testing` only after remote source review.
- No Gradle test task, Kotlin compilation, Android build, CI, APK generation or device playback was run, in accordance with the no-build/no-CI instruction. Tests are added but unexecuted; this is source-level review, not a passing test or visual-device validation.
- The queue design was reviewed for offer/take/close races, including the handoff between clearing the scheduled flag and rescheduling a newly arrived request. Device-level scrubbing responsiveness still needs measurement under slow native thumbnail extraction.
- The portrait/ultrawide framing change is grounded in the Media3 1.11.1 Presentation API, but preview appearance still needs visual verification on real portrait, 16:9 and ultrawide samples. The preview should not be described as device-verified.
- The cancelled-frame readback guard preserves the GL effect's input-release callback even when pixel extraction is skipped. Its test source was added but not executed; actual allocation and latency savings have not been profiled.


**Cycle 225 — use explicit AVC bit depth when deciding on the software fallback**
- `SoftwareVideoDecoder.needsSoftwareDecoding` previously depended on the AVC profile ID (High 10, High 4:2:2, High 4:4:4 and CAVLC 4:4:4). If the container omitted the codec string but supplied explicit Media3 `ColorInfo.lumaBitdepth` or `chromaBitdepth`, the software renderer could incorrectly report the stream as outside its handled formats.
- AVC selection now also recognises explicit luma or chroma bit depth above 8. This is only a software-renderer capability signal: the normal hardware renderer retains its existing priority, so hardware-capable devices are not forced onto FFmpeg by this change.
- Added host-test source for 10-bit AVC with no codec string and for ordinary 8-bit AVC remaining on the existing path.

**Cycle 226 — recover AVC/HEVC profile detection from later codec entries and AVC SPS**
- The previous profile parsers stopped at the first matching codec prefix even when that token was malformed. AVC's SPS fallback was also skipped whenever any `avc1.`/`avc3.` token existed, even if its profile field could not be parsed.
- AVC and HEVC parsers now inspect every matching comma-separated codec entry rather than stopping at the first valid profile, so a later high-bit-depth/range-extension declaration cannot be hidden by an earlier lower profile. AVC also scans every `Format.initializationData` entry for a usable Annex-B/raw SPS profile, even when a codec-string profile is present, so actual SPS evidence is not hidden by a stale container hint.
- This improves fallback selection when codec metadata is incomplete or malformed but the stream's own AVC SPS still identifies a high-bit-depth profile. No changes were made to Media3's general codec-string parser or to manifest track selection.
- Added host-test source for malformed-first and mixed-profile AVC/HEVC codec lists, AVC SPS fallback after malformed or conflicting codec hints, and SPS discovery in a later initialization-data entry.

**Cycle 227 — add a 12-bit HEVC fallback without displacing Main10 hardware decoding**
- HEVC Range Extensions profile 4 already selected the software renderer. Explicit 12-bit `ColorInfo` now does too, covering streams whose codec string is missing or does not identify the range-extension profile.
- The threshold is deliberately above 10 bits: ordinary HEVC Main10 remains on the hardware-first path. The software decoder still converts to its existing 8-bit YV12 output, so this is a compatibility fallback rather than a claim of 12-bit output preservation.
- Added a diagnostic reason for each software-decoder selection (AVC profile, AVC bit-depth metadata, HEVC Range Extensions, 12-bit HEVC, VC-1, or generic capability fallback) and log the reported luma/chroma bit depths when the decoder is created.
- Added host-test source for 12-bit HEVC fallback, Main10 remaining on the hardware path, and the new reason labels.

**Verification boundary — cycles 225–227**
- Media3 remains pinned to the existing 1.11.1 version; no dependency or native ABI changes were made. The exact tagged Media3 1.11.1 `Format.java` and `ColorInfo.java` sources confirm the initialization-data and bit-depth fields used here. Context7 did not return a direct `ColorInfo` API snippet for this query, so the implementation was checked against those official version-tagged source files.
- The new regression-test source is present but was not executed. No Gradle tasks, Kotlin compilation, native compilation, Android builds, CI, APK generation or device playback were started, as instructed.
- The 10-bit AVC and 12-bit HEVC paths still need device verification with real streams. The software output path remains 8-bit YV12 and can lose precision relative to a capable high-bit-depth hardware decoder; the default renderer ordering keeps hardware first.
- Investigated the current Dolby Vision Profile 7 fallback issue and the open HEVC compatibility-flags report in Media3 1.11.1. No beta upgrade or custom manifest rewrite was introduced: the former requires careful device capability handling through the project's patched ExoPlayer AAR, and the latter remains an open upstream report without a confirmed app-level parser hook in the current pipeline.


**Cycle 228 — recover Media3 stuck-player no-progress failures**
- Android ExoPlayer now classifies Media3 1.11.1 stuck-player exceptions for buffering-not-loading, buffering-no-progress and playing-no-progress as a bounded same-source reopen at the current playhead, using the existing one-reopen-per-ready-session recovery mechanism.
- Playback suppression and playing-not-ending are excluded to avoid network reloads for focus/lifecycle/policy states or a playhead already beyond declared duration. Existing Media3 default detection timeouts are retained.
- Added common and Android host test source for safe stuck recovery, suppression exclusion, one-shot recovery and unknown-duration rejection.

**Cycle 229 — bind first-load diagnostics to the actual media item**
- Each ExoPlayer prepare attempt now records its target media identity using mediaId, falling back to URI. Media3 load callbacks resolve the event-specific timeline/window identity and are counted only when they match the prepared item.
- This closes the stale/prebuffered-next-item ambiguity in the previous elapsed-time-only correlation. Missing event identity is rejected when the attempt has a known target; identity is not logged.
- Added host test source for matching, mismatched and absent identities.

**Verification boundary — cycles 228–229**
- Confirmed the branch dependency is Media3 1.11.1 and checked the versioned StuckPlayerException and AnalyticsListener.EventTime APIs through Context7 and AndroidX source.
- Regression-test source was committed before production changes. Tests were not executed; no Gradle task, compilation, build, CI, APK/AAB or device playback was run because no build/CI authorisation was given. Static source inspection does not establish compilation or runtime correctness.


**Cycle 230 — verify current Media3 video-seek and scheduling defaults**
- The exact Media3 1.11.1 DefaultRenderersFactory source already defaults AV1 sample-dependency parsing to enabled; no redundant setter was added.
- The 15 ms late decoder-input drop threshold is already the Media3 default. Dynamic player scheduling is enabled by Media3 1.11.0, and this app already enables the renderer duration-to-progress hint on API 31+.
- Renderer prewarming was not enabled: the app replaces one media item per prepare and its custom renderer factory does not provide the matching secondary video renderer required by Media3 when buildVideoRenderers is overridden.
- This is a deliberate no-op after exact-version source inspection, not a claimed code improvement or measured performance gain.


### Cycle 231 — bidirectional decoder recovery without losing track choices

- The Android renderer factory inserts the custom software video renderer before platform renderers in PREFER mode and after platform renderers in ON mode. The prior recovery branch only handled a configured ON preference, so a failure while the app renderer was preferred could leave the user stuck even though the platform decoder was still available.
- Decoder failures now trigger at most one opposite-priority player rebuild for either configured ON or PREFER: ON retries with app renderers preferred; PREFER retries with platform renderers preferred. OFF remains respected and is never overridden. The active priority must still equal the configured priority, which prevents a second fallback loop after the first retry.
- Before rebuilding, the current audio track selection and text-track ordinal are captured. A selected subtitle track is restored after the replacement player discovers text tracks; a stored -1 also restores the user's explicit subtitles-disabled state when text tracks were available.
- Pending audio/subtitle restoration is now keyed to the source identity: same-source renderer rebuilds retain the pending selection, while switching to a different source clears it. Subtitle restoration no longer consumes a positive track index on an earlier video/audio-only track update before text tracks have appeared.
- Added host-test contracts for both decoder-priority directions, one-shot behavior, respecting OFF, non-decoder errors, and waiting for text tracks. Test source was committed before production changes. Tests were not executed because no build/test task was authorised.

#### Versioned source evidence

- [Media3 1.11.1 DefaultRenderersFactory](https://github.com/androidx/media/blob/1.11.1/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/DefaultRenderersFactory.java) documents that ON places extension renderers after core renderers, while PREFER places them before core renderers.
- [Media3 1.11.1 ExoPlaybackException](https://github.com/androidx/media/blob/1.11.1/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/ExoPlaybackException.java) distinguishes renderer failures from source failures and documents its internal recoverable-renderer state. ExoPlayer performs its own disable/re-enable recovery for errors marked recoverable; this app-side opposite-priority rebuild remains limited to terminal decoder failures delivered to onPlayerError.
- The custom software renderer's insertion policy was verified in SubtitleOffsetRenderersFactory.buildVideoRenderers and softwareVideoRendererInsertionIndex; no assumption about generic Media3 extension ordering was substituted for the app's actual code.

#### Verification boundary

- Final diff review caught and corrected the AndroidView constructor named argument to match `NuvioLibmpvView.initialRenderQuality`; this was found by source inspection, not compilation.

- Static review checked the new helper call sites, source-key lifetime, capture-before-rebuild ordering, text-track gating and the existing one-retry guard.
- No Gradle task, test execution, compilation, build, CI, APK/AAB, Macrobenchmark, Perfetto capture or physical-device playback was run. No measured playback or decoder-recovery improvement is claimed.


### Cycle 232 — preserve speed and audio choice through video-renderer rebuilds

- The same-source player is rebuilt when the ASS video-effect renderer is activated or anime video effects are changed. These rebuilds already preserved the playhead and some subtitle state, but they did not consistently preserve the selected audio track or non-default playback speed.
- The ASS-triggered video-effect rebuild now captures the selected audio track before replacing the player. It already preserves the selected ASS subtitle ordinal; the previous player replacement therefore no longer silently resets the audio choice.
- Decoder fallback, anime-effect rebuild and ASS video-effect rebuild now capture the current non-default playback speed before the player is replaced. The replacement player reapplies that speed once, then clears the pending value so later player instances do not inherit stale speed state. Normal 1.0x playback remains on Media3's default path.
- Added host-test coverage for valid non-default speeds and rejection of 1.0x, zero, NaN and infinite values. Test source was committed before implementation; tests were not executed.
- This is a continuity/correctness improvement across existing player rebuilds, not a claim of higher decoder throughput or measured frame-rate improvement.

#### Verification boundary

- Static source inspection checked every existing renderer/player rebuild trigger found in this file, capture-before-key-change ordering, and one-shot speed restoration.
- No Gradle task, test execution, compilation, build, CI, APK/AAB, Macrobenchmark, Perfetto capture or physical-device playback was run. No measured performance gain is claimed.


### Cycle 233 — distinguish disabled subtitles from automatic no-selection

- The review of the new rebuild-preservation path found an important edge case: Media3 can report no selected text track both when the user explicitly disabled subtitles and when automatic selection simply has not selected a compatible text track. Treating every -1 ordinal as an explicit disable could suppress subtitles after a rebuild.
- Subtitle rebuild state now preserves a positive selected ordinal, or preserves -1 only when the text track type is explicitly present in TrackSelectionParameters.disabledTrackTypes. A missing automatic selection is left to Media3's normal track-selection policy.
- Added host-test cases for selected text tracks, explicit disable, automatic no-selection and sources without text tracks. Test source was committed before the implementation correction; tests were not executed.
- This narrows the previous cycle's subtitle-state preservation to the exact state the user had chosen, without overriding automatic subtitle selection.

#### Versioned source evidence

- Media3 1.11.1 TrackSelectionParameters exposes disabledTrackTypes as the authoritative set of explicitly disabled track types; this is used instead of inferring explicit user intent from selectedTextTrackOrdinal() alone.

#### Verification boundary

- Static inspection checked both decoder-fallback and anime-effect rebuild capture sites and confirmed the helper reads the current player parameters before the replacement player is created.
- No Gradle task, test execution, compilation, build, CI, APK/AAB or device playback was run.


### Cycle 234 — remove the forced low-quality MPV renderer default

- The Android libmpv view previously ran `apply-profile fast` unconditionally. The current upstream mpv `fast` profile explicitly changes upscaling and downscaling to bilinear, disables dithering, disables corrected and linear downscaling, disables sigmoid upscaling and disables automatic HDR peak computation.
- mpv's own GPU output documentation says its unprofiled defaults are balanced for quality and performance; `fast` is for maximum performance and `high-quality` is a separate opt-in. New installs and users without a saved quality choice now use the native balanced defaults instead of being forced into `fast`.
- This restores mpv's normal Lanczos-based scaling and automatic dithering/downscaling behavior without forcing an expensive EWA scaler on every Android device.

### Cycle 235 — selectable and synchronized MPV render-quality modes

- Added three Android libmpv render choices: Balanced (mpv native defaults), High quality (upstream `high-quality` profile), and Performance (upstream `fast` profile).
- High quality is deliberately opt-in. The upstream EWA Lanczos sharp filter can be demanding on mobile GPUs and community reports document aliasing on some Android devices; the user can compare it on their hardware or return to Balanced.
- The setting is profile-scoped, persisted on Android and represented in the existing settings-sync payload. iOS storage implements the shared storage contract, but the Android-only setting is not shown in iOS UI.
- The selection is passed through the existing Android libmpv surface, so changing the setting while MPV is open applies it to the running renderer rather than waiting for the next app launch.

### Cycle 236 — reversible live profile changes and HDR/display-path audit

- mpv runtime profiles are destructive: applying a second profile overwrites only the options that second profile contains, leaving unrelated values from the first profile behind. The MPV view now sets `profile-restore=copy`, restores the currently active profile, then applies the next profile. Returning to Balanced therefore restores mpv's original values rather than leaving a partial Performance/High-quality mix.
- Added common tests for preset-to-profile mapping, Balanced defaults, no-op same-profile selection and restore-before-apply transitions. Added Android host tests for persisted selection and settings-sync round trips. These test sources were committed before the production implementation where applicable; none were executed because no build/test task was authorized.
- Audited Media3 1.11.1 `PlayerView`: its default surface is `SurfaceView`, and its documentation recommends `surface_view` for video applications. The current ExoPlayer path therefore retains the native SurfaceView path; no TextureView conversion was made.
- Community investigation found Findroid reports of HDR color-shift/banding and the difference between MPV and ExoPlayer output. Stock Android MPV HDR passthrough remains a limitation in the cited project discussion; the app's ExoPlayer path remains the safer HDR-display choice. The MPV quality preset is not presented as an HDR passthrough fix.
- Did not force `video-sync=display-resample` or `display-fps-override`: mpv documents that `container-fps` may be bogus and `estimated-vf-fps` is a rolling 10-frame estimate that can be unstable. Android community reports also show display-resample timing issues on some devices. This needs device-specific frame-pacing validation before becoming a default.
- Reviewed the newer `mpv-android-lib 0.2.2` source delta over 0.2.1: it adds Vulkan 1.1 function lookup compatibility for Android below API 28 and adds `estimated-frame-number` to MPV tick notifications. The dependency was not upgraded in this pass because it changes native binaries and requires authorized build/device validation.

#### External source review

- [mpv current built-in profiles](https://github.com/mpv-player/mpv/blob/master/etc/builtin.conf) and [GPU output documentation](https://mpv.io/manual/master/#video-output-drivers-gpu): confirms the exact `fast` and `high-quality` profile roles and balanced native defaults.
- [mpv scaler discussion #12082](https://github.com/mpv-player/mpv/issues/12082): developers explain the quality/performance tradeoffs between Lanczos, spline36 and EWA Lanczos, including ringing and aliasing.
- [mpv-android EWA aliasing issue #560](https://github.com/mpv-android/mpv-android/issues/560): Android users reported aliasing and GPU intensity with EWA Lanczos on mobile hardware.
- [Findroid HDR issue #645](https://github.com/jarnedemeulemeester/findroid/issues/645) and [high-quality profile PR #652](https://github.com/jarnedemeulemeester/findroid/pull/652): community reports motivated the selectable profile and reinforce that MPV HDR output and scaling quality are separate concerns.
- [Media3 1.11.1 PlayerView source](https://github.com/androidx/media/blob/1.11.1/libraries/ui/src/main/java/androidx/media3/ui/PlayerView.java): documents SurfaceView as the default and recommended video surface.
- [mpv-android-lib 0.2.1 to 0.2.2 diff](https://github.com/abdallahmehiz/mpv-android/compare/v0.2.1...v0.2.2.diff): exact upstream native patch set reviewed but not adopted without build verification.

#### Verification boundary

- Re-fetched all changed files from `main-build-testing`; static checks cover default Balanced selection, preset mappings, profile restoration order, Android/iOS storage contract, sync serialization, UI exposure and live MPV application.
- No Gradle task, test execution, compilation, build, CI, APK/AAB, benchmark, Perfetto trace or physical-device playback was run. No measured image-quality, frame-rate or battery improvement is claimed.


### Cycle 237 — optional live debanding for gradient banding

- Added an Android libmpv Debanding switch, disabled by default. It changes mpv's GPU `deband` option live through the documented `options/deband` runtime property; no playback restart is required.
- The setting is profile-scoped, persisted on Android, implemented in the iOS storage actual for the shared contract, and included in Android settings sync.
- Kept debanding separate from the High-quality profile. Upstream removed debanding from that profile because one fixed strength cannot improve already-clean material without risking detail loss; the community discussion recommends enabling it only when needed. The UI warns that hardware-decoder paths may limit the effect and that GPU processing can soften fine detail.
- Updated renderer descriptions to explain the Android HDR distinction: the stock libmpv path tone-maps HDR to SDR, while ExoPlayer's Media3 PlayerView retains its recommended SurfaceView output for native HDR when the device/display supports it. This avoids implying that a sharper scaler enables HDR passthrough.
- Added common and Android host test source for the disabled default, persistence, and settings-sync round trip. Tests were not executed.

#### Additional source review
- The same 2026 Findroid discussion also reviews an experimental HDR-capable Vulkan MPV fork and reports that it cannot use MediaCodec-copy/HW+ and may stutter on large high-bitrate files; this is not a safe default engine switch without device testing.

- [mpv debanding option and runtime properties](https://github.com/mpv-player/mpv/blob/master/DOCS/man/options.rst) and [libmpv option property API](https://github.com/mpv-player/mpv/blob/master/DOCS/man/input.rst#property-list): confirms the option and runtime `options/<name>` setter.
- [mpv PR #13731](https://github.com/mpv-player/mpv/pull/13731): upstream discussion explains why debanding is not enabled in default quality profiles and why excessive debanding can blur details.
- [mpv hardware-decoding quality notes](https://github.com/mpv-player/mpv/blob/master/DOCS/man/options.rst): documents that some hardware-decoding output paths force RGB conversion and may prevent filters such as debanding from operating ideally.
- [mpv-android issue #1137](https://github.com/mpv-android/mpv-android/issues/1137): a real Android TV report attributes dropped output frames to the GPU-next rendering path despite zero decoder drops; this reinforces keeping expensive processing opt-in.
- [Emby Android TV discussion](https://emby.media/community/topic/76912-mpv-on-android-tv/): community experience highlights that refresh-rate matching can improve cadence, but this older thread does not establish a safe universal Android implementation.

#### Verification boundary

- Static review checked the deband option is initialized before playback, applied through the runtime option property on changes, and guarded against redundant writes. Renderer descriptions and HDR claims were rechecked against the cited sources.
- No Gradle task, test execution, compilation, build, CI, benchmark, Perfetto trace or physical-device playback was run. No measured improvement in banding, sharpness, frame pacing or GPU cost is claimed.


### Cycle 238 — keep the independent deband preference stable across profile changes

- Render profiles and the Debanding toggle are independent controls. The renderer now reapplies the user's current deband value after every profile transition, so a future upstream profile that starts modifying `deband` cannot silently override the explicit user choice.
- This preserves the deband toggle whether the user changes quality first, debanding first, or switches repeatedly between profiles. The command remains on the existing serialized MPV dispatcher.
- Static review verified the reapplication occurs after restore/apply commands and uses the latest requested value; no build or test task was run.


### Cycle 239 — preserve exact Media3 subtitle cue geometry

- Replaced the lossy left/centre/right and top/middle/bottom-only mapping for supported horizontal Media3 text cues with normalized `position`, `positionAnchor`, fractional `line`, `lineAnchor`, explicit `size` and independent `textAlignment`.
- The custom commonMain `Layout` measures each cue before applying its anchor. Explicit cue sizes are bounded by the available space around the anchor. When size is unset, the text is measured to its actual content width and wrapping is limited to the available region; it is not stretched to a full-width cue box.
- Media3's unset anchor behavior is START, as implemented in Media3 1.11.1 `SubtitlePainter`; missing text alignment remains CENTER. Non-finite/out-of-range coordinates are ignored.
- Different geometry and text alignment values remain separate blocks. Bitmap, vertical-writing and numbered-line cues are routed to Media3's native subtitle output instead of being incorrectly drawn by the horizontal custom overlay.

### Cycle 240 — preserve embedded subtitle window colors

- The presenter now carries `Cue.windowColor` only when `windowColorSet` is true. A supplied window color overrides the user's subtitle background for that cue; an unset window color continues to use the configured user background.
- For an explicitly sized cue, the custom background fills the cue box; for an unset size, it remains sized to the measured text box. Window color is part of the grouping key so cues with different colors are not merged.

### Cycle 241 — preserve embedded cue font sizes

- The presenter carries Media3's `Cue.textSize` and `textSizeType` through the common model.
- Absolute values are treated as pixels; fractional values use the fitted video-frame height minus padding; fractional-ignore-padding values use the raw fitted video-frame height. The full-bleed overlay has no additional padding, so both fractional inputs resolve to the fitted frame height.
- Resolved pixel sizes are converted through Compose `Density.toSp()`, preserving the intended rendered pixel size while leaving the user's configured font size as the fallback when the cue supplies no embedded size.

### Cycle 242 — anchor subtitle coordinates to the fitted video frame

- `SubtitleVideoBoundsPx` now includes `left` and `top` offsets as well as width/height. Fit mode records positive letterbox offsets; Zoom records negative crop offsets; Fill remains the full container.
- Subtitle positions, widths, default bottom/top insets, font scaling, outline sizing and fractional embedded text sizes are now based on the fitted video bounds rather than the outer player container.
- The custom overlay clips to the player container, so Zoom-cropped video coordinates cannot draw outside the player. Default bottom-centre cues remain inside the actual video frame when Fit introduces letterboxing.
- Added common test source for Fit/Fill/Zoom offsets, fractional anchor placement, bounded cue widths, invalid metadata, native fallbacks, embedded window colors and all supported text-size modes.

#### Research and source checks

- [Media3 1.11.1 Cue source](https://github.com/androidx/media/blob/1.11.1/libraries/common/src/main/java/androidx/media3/common/text/Cue.java): source fields, anchors, cue size, window color and text-size types.
- [Media3 1.11.1 SubtitlePainter](https://github.com/androidx/media/blob/1.11.1/libraries/ui/src/main/java/androidx/media3/ui/SubtitlePainter.java): exact position/line anchor behavior, cue-box sizing and text alignment.
- [Media3 1.11.1 CanvasSubtitleOutput](https://github.com/androidx/media/blob/1.11.1/libraries/ui/src/main/java/androidx/media3/ui/CanvasSubtitleOutput.java) and [SubtitleViewUtils](https://github.com/androidx/media/blob/1.11.1/libraries/ui/src/main/java/androidx/media3/ui/SubtitleViewUtils.java): distinction between raw view height and height after padding for cue text size.
- [Media3 PlayerView layout](https://github.com/androidx/media/blob/1.11.1/libraries/ui/src/main/res/layout/exo_player_view.xml) places `SubtitleView` inside `exo_content_frame` (`AspectRatioFrameLayout`). [AspectRatioFrameLayout.onMeasure](https://github.com/androidx/media/blob/1.11.1/libraries/ui/src/main/java/androidx/media3/ui/AspectRatioFrameLayout.java) applies the same Fit/Zoom sizing and offsets mirrored by `subtitleVideoBoundsPx`.
- [AndroidX Media issue #2977](https://github.com/androidx/media/issues/2977#issuecomment-3705708252) is a TV-oriented request to render subtitles outside the video bounds into black bars. The maintainer explains that subtitle formats commonly position content relative to the video and that PlayerView behaves accordingly. The outside-video behavior was deliberately not implemented because this project targets phones/tablets and avoids TV-specific scope.
- [ExoPlayer issue #7243](https://github.com/google/ExoPlayer/issues/7243): maintainer discussion of WebVTT position, anchor, size and alignment interactions.
- [Stack Overflow discussion on custom ExoPlayer subtitle positioning](https://stackoverflow.com/questions/68802859/how-to-change-exoplayer-subtitle-position-in-android): older community workaround considered as context only; implementation follows current Media3 source instead.
- Exa searches of Reddit and current forum discussions did not surface a stronger reproducible implementation. Current Media3 source and maintainer issue discussion were treated as the source of truth.
- Context7 was queried for the project's Compose Multiplatform 1.13.0-beta01 Layout/Density APIs but did not return version-matched documentation. The stable common Compose API signatures were cross-checked against official JetBrains/Compose API sources; no dependency upgrade was made.

#### Verification boundary

- Static remote-source review checked Cue mapping, anchor defaults, width bounds, grouping keys, embedded window-color/text-size handling, Fit/Fill/Zoom offsets, video-frame-relative layout and native fallbacks.
- Common and Android host regression tests were added but **not executed**. No Gradle task, compilation, build, CI, benchmark, Perfetto trace or physical-device playback was run. No runtime improvement is claimed until authorized validation is performed.

## Media3 1.12.0-beta01 — HDR metadata, Dolby Vision fallback and buffer memory (23 November 2026)

### Integrated on `main-build-testing`

- Updated the single `androidx-media3` version-catalog alias from `1.11.1` to `1.12.0-beta01`; all catalog-managed Media3 modules continue to share that alias.
- The project already declares `android-minSdk = "24"`, matching Media3 1.12's new minimum SDK. No minimum-SDK increase was made.
- Media3 1.12 beta parses HLS `VIDEO-RANGE=PQ` and `VIDEO-RANGE=HLG` from `EXT-X-STREAM-INF` and `EXT-X-I-FRAME-STREAM-INF` into `Format.colorInfo` (upstream change #3441). This gives the existing Media3 track-selection/rendering path actual dynamic-range metadata instead of relying on an absent field.
- Media3 1.12 beta allows HEVC fallback for backward-compatible Dolby Vision Profile 7 streams and fixes decoder selection so a Dolby Vision decoder for the wrong profile is not selected as a false-positive primary decoder (upstream change #3486).
- Media3 1.12 beta reduces `C.DEFAULT_BUFFER_SEGMENT_SIZE` from 65,536 to 65,520 bytes so each allocation including the array header fits whole OS pages. Google's release notes report about 6% lower sample-buffer memory on 4 KiB-page devices and 20% on 16 KiB-page devices; these are upstream estimates, not Nuvio measurements.
- Added `scripts/tests/test-media3-112-beta-compatibility.sh`. It checks the exact shared version, minSdk >= 24, catalog module alignment, and known removed API references (`DashUtil.buildDataSpec`, `setAsyncCryptoSynchronizationEnabled`, `TextureAssetLoader`).

### Compatibility and risk boundaries

- The beta enables load-only-selected-tracks by default for progressive sources, filtering unselected video/image tracks. This can reduce unnecessary sample loading, but a later switch to another progressive video track may require additional loading/buffering. This behavior must be tested with multi-video-track MP4/MKV samples before production release.
- Existing HLS Auto quality remains Media3-adaptive; no custom variant rewriting or quality policy was changed.
- Existing custom `DefaultRenderersFactory` video/audio/text renderer overrides remain in place. No MediaCodec renderer prewarming was enabled because Nuvio supplies a custom video renderer but no matching secondary renderer.
- HAGC metadata parsing remains enabled. The 1.11.1 `DefaultExtractorsFactory` already defaults `setParseHagcMetadata` to true, so no redundant flag was added.
- The beta minimum SDK is compatible with the current project minSdk 24. The removed-API repository searches returned no references; the committed guard now protects these known removals.

### Evidence and verification boundary

- Official release notes: https://github.com/androidx/media/releases/tag/1.12.0-beta01
- HLS HDR metadata parsing: https://github.com/androidx/media/issues/3441
- Dolby Vision Profile 7 and profile-aware decoder selection: https://github.com/androidx/media/issues/3486
- Media3 1.12 AndroidX release page: https://developer.android.com/jetpack/androidx/releases/media3
- Context7 resolved `/androidx/media` only through stable 1.11.1; the beta was checked against the official 1.12.0-beta01 release notes and upstream source instead of claiming Context7 beta documentation.
- The compatibility guard was exercised against positive and negative fixture cases: valid catalog passed; wrong module version, minSdk 23 and removed-API references each failed as intended. The repository script itself was not run against a local checkout.
- GitHub source searches found no references to the known removed APIs, and the live version catalog confirms minSdk 24 and all Media3 artifacts use the shared alias.
- No Gradle tasks, tests, compilation, build, CI, APK/AAB, benchmark, Perfetto capture or physical-device playback was run. This is a testing-branch beta adoption, not a production-ready validation claim. Before release, run Android builds/tests and validate HLS SDR/PQ/HLG, Dolby Vision Profile 7, unsupported profiles, progressive multi-track switching, subtitle continuity and software-decoder fallback on representative API 24+ devices.

## HLS quality chooser — dynamic-range and frame-rate visibility (23 November 2026)

### Integrated on `main-build-testing`

- Extended the common `PlayerQualityVariant` model with optional `videoRange` and `frameRate` metadata, preserving existing constructor call sites with null defaults.
- The custom HLS master resolver now retains `VIDEO-RANGE` (PQ, HLG or SDR) and parses only finite positive `FRAME-RATE` values from `#EXT-X-STREAM-INF`.
- The existing quality chooser subtitle now includes `HDR (PQ)`, `HDR (HLG)` or `SDR`, plus a concise frame-rate label such as `23.98 fps`, alongside codec and bandwidth. Unknown ranges and invalid/missing frame rates are omitted.
- No panel layout, Auto behavior, manual playback URL, recommendation, renderer, decoder or adaptive track-selection behavior was changed. The sanitized playlist continues to preserve the original stream-info line for Media3.

### Research and decision boundary

- AndroidX Media issue #3441 documents a reproducible equal-bandwidth HLS PQ/SDR selection failure.
- AndroidX Media PR #3461 describes the more complete fix: rank HDR only when the default display supports its HDR type, keep SDR/PQ/HLG/Dolby Vision out of the same adaptive group, and reselect when display HDR capabilities change. It was not included in the 1.12.0-beta01 release notes at the time of this change. Do not treat the new labels as an HDR selection or rendering fix.
- Jellyfin Android TV issue #5245 contains a real-device report where an SDR fallback was selected instead of a PQ remux on initial playback. The issue and maintainer discussion are more reproducible and technically specific than the Reddit results returned in this search; no stronger independent Reddit implementation was found.
- Context7 resolved AndroidX Media but only exposed versioned docs through 1.11.1; the 1.12.0-beta01 release behavior was cross-checked against Google's official release notes and upstream issue/PR sources. The implementation itself uses no new Media3 API.

### Verification boundary

- Added common tests for PQ/HLG/SDR labels, unknown values, finite-positive frame-rate parsing, fractional formatting and unchanged labels when metadata is absent.
- Tests were authored before the production-code update, but the RED/GREEN execution cycle was not run because Gradle test/build execution has not been authorized. No compilation, Gradle tests, build, CI, benchmark or physical-device playback was run. No runtime or HDR output improvement is claimed.


## Playback format fidelity and diagnostics — Dolby Vision, HLS and source color details (23 November 2026)

### Integrated on `main-build-testing`

- Corrected ExoPlayer playback-info and track-badge Dolby Vision detection to recognize `dvhe`, `dvh1`, `dvav`, `dva1` and `dav1` codec strings even when the selected track exposes a fallback HEVC/AVC/AV1 MIME type. Dolby Vision profile extraction now covers the same codec families. PQ badges now say `HDR (PQ)` rather than claiming HDR10 without proof; Dolby Vision + PQ base-layer signals remain separately visible.
- Corrected libmpv dynamic-range classification to use explicit Dolby Vision profile/codec/decoder or `video-params/colormatrix=dolbyvision`, and PQ/HLG/SDR transfer information. BT.2020 primaries alone no longer imply HDR; a wide-gamut SDR source must not be labelled HDR.
- ExoPlayer and libmpv playback-info JSON now include source bit depth and normalized source color range when the active engine exposes them. The shared Playback Info modal shows these fields and omits unavailable values.
- The selected/recommended HLS quality details now show the variant's declared dynamic range and frame rate. Auto mode labels these as recommended metadata, not the currently adaptive-selected rendition.
- Extracted and tested HLS metadata normalization. URI rewriting now uses a replacement lambda so dollar-sign tokens in resolved URLs remain literal instead of being interpreted as regex replacement groups.

### Audit corrections and research

- Today's earlier HLS resolver history briefly contained a double-escaped quote-regex edit in commit `654543b`; the subsequent `fc8ddb4` correction restored the original correct quoted-URI pattern. The current branch was re-fetched and verified to use the corrected pattern. The new regression test covers replacement values containing `$1` and `$token`.
- The previous HLS metadata test set covered display helpers but not parser metadata extraction. This cycle adds direct tests for the extracted parser helper and URI rewrite path.
- Media3 PR #3461 remains open. It is the upstream solution for display-HDR-capability ranking, dynamic-range-separated adaptive selections and re-selection after display changes; Nuvio does not partially reimplement it. No custom HDR selection or display lifecycle logic was added.
- The Dolby Vision codec families were cross-checked against Nuvio's existing `Format.hdrFormats()` / `exoVideoCodec()` handling. The mpv metadata mapping follows the official property names `video-params/pixelformat`, `video-params/colorlevels`, `video-params/colormatrix` and `video-params/gamma`.
- Community/source review included maintained [Just Player](https://github.com/moneytoo/Player), AndroidX Media PR #3461, mpv discussion #14024, and Jellyfin's reported Realtek Dolby Vision decoder teardown case #5908. Nuvio already keys its ExoPlayer instance by source URL, so the reported same-instance next-item failure did not justify a duplicate workaround here.

### Verification boundary

- Added four common HLS resolver metadata tests, three common `PlayerMediaInfo` tests and five Android host playback-format tests (including all five Dolby Vision codec families, transfer-function classification, BT.2020-only SDR, color range, bit depth and consistent PQ/DV badges).
- Source files, test sources, the Media3 catalog and compatibility guard were re-fetched and reviewed. No Gradle test, compilation, build, CI, benchmark or device playback was run because authorization has not been given. No runtime playback improvement is claimed until those checks and representative device tests pass.


### Follow-up — libmpv source/post-filter format fidelity and FPS diagnostics (23 November 2026)

The earlier format-fidelity cycle exposed source bit depth and color range, but a further review of the libmpv JSON builder found that its `pixelFormat` came from `video-out-params` (after video filters) while `bitDepth` came from `video-params` (decoded/source). The shared modal labelled these simply Pixel Format and Source Bit Depth, which could make a deliberate 10-bit-to-`yuv420p` filter conversion look like 10-bit output. It also presented mpv's `container-fps` as an unqualified Frame Rate.

Changed:
- Expanded `mpvBitDepth` to recognize common 8-, 9-, 10-, 12-, 14- and 16-bit formats, including P010/P016 and packed RGB48/RGBA64. Unknown and hardware-only pixel formats remain unset rather than defaulting to a guessed depth.
- Kept `bitDepth` and `colorRange` as decoded/source values, added the source pixel-format field, and added post-filter bit depth and color range from mpv's `video-out-params`.
- Playback Info now distinguishes Source Pixel Format / Source Bit Depth / Source Color Range from Post-filter Pixel Format / Post-filter Bit Depth / Post-filter Color Range. “Post-filter” deliberately does not claim to describe the final physical display scan-out.
- Kept mpv's existing `container-fps` value for compatibility but label it Container FPS. Added Estimated Output FPS from `estimated-vf-fps`, shown only when finite and positive. ExoPlayer's existing selected-format Frame Rate row is unchanged.
- Added common regression cases for the pixel-format depth families, unknown/hardware-only formats and invalid estimated-FPS values.

Evidence:
- mpv's [property manual](https://mpv.io/manual/stable/#command-interface-properties) defines `video-params` as decoder output and `video-out-params` as the format after video filters; it explicitly warns that `container-fps` can contain bogus values and defines `estimated-vf-fps` as a recent-frame output estimate.
- mpv's [video-filter manual](https://mpv.io/manual/stable/#video-filters) documents that the `format` filter converts to the requested pixel format, which is why source and post-filter bit depths must not be combined into one label.
- Community evidence: [mpv-android issue #423](https://github.com/mpv-android/mpv-android/issues/423) records the maintainer-confirmed trade-off that forcing `vf=format=yuv420p` converts high-bit-depth input down to 8-bit and can also reduce chroma information. [Findroid issue #701](https://github.com/jarnedemeulemeester/findroid/issues/701) includes real-device reports of 10-bit playback varying across MediaCodec/GPU paths. These reports support making the source/post-filter distinction visible; they do not justify changing Nuvio's decoder or filter defaults. A targeted Reddit search did not return a reproducible implementation, so no Reddit-only claim was used.

Verification boundary:
- Updated common and Android host test sources and re-fetched the changed production/test files from `main-build-testing` for static review.
- Gradle tests, compilation, builds, CI, benchmarks and physical-device playback were not run. The new regression sources remain unexecuted; no rendering or performance improvement is claimed.


### Android libmpv independent scaling filters — 23 November 2026

Research and implementation:
- Reviewed the current upstream mpv stable manual and mpv 0.42.0 built-in profile definitions. The `high-quality` profile sets `scale=ewa_lanczossharp`, anti-ringing and stronger HDR analysis; `fast` sets bilinear scaling, disables dithering and removes several quality corrections. The default downscaler is Hermite. These profile values are mirrored only when the user's corresponding filter selection is Default.
- Reviewed official [mpv-android MPVView.kt](https://github.com/mpv-android/mpv-android/blob/master/app/src/main/java/is/xyz/mpv/MPVView.kt), which exposes separate upscaling and downscaling filter preferences and passes them to libmpv. Nuvio now exposes the additional chroma filter independently as well.
- Added three Android libmpv settings: Upscaling Filter (`scale`), Downscaling Filter (`dscale`) and Chroma Scaling Filter (`cscale`). Choices include Bilinear, Mitchell, Spline36, Lanczos, EWA Lanczos, EWA Lanczos Sharp, Hermite and Catmull-Rom.
- The Default choice follows the selected Balanced / High Quality / Performance profile. Chroma Default follows the resolved upscaler. Explicit user choices override only their own axis.
- Filter values are applied after the initial mpv render-quality profile and are reapplied after a profile change, so selecting a new profile does not erase explicit scaling preferences. Runtime changes use libmpv's writable `options/<name>` properties on the existing serialized mpv dispatcher; media is not reloaded.
- Added profile-scoped persistence, Android settings-sync fields, iOS storage contract parity, settings rows and existing choice dialogs. Existing installs remain on Default and retain their current profile behavior.

Evidence and cautions:
- [mpv GPU renderer manual](https://mpv.io/manual/stable/#gpu-renderer-options) documents `scale`, `dscale` and `cscale` for gpu/gpu-next/libmpv, and states that cscale defaults to the selected upscaler.
- [mpv builtin.conf](https://github.com/mpv-player/mpv/blob/master/etc/builtin.conf) is the source of the built-in fast/high-quality profile values used by the resolver.
- [mpv-android issue #13886](https://github.com/mpv-player/mpv/issues/13886) records polar-scaler artifacts on some Android legacy-GPU GLES drivers; gpu-next did not reproduce the same artifact in that report. EWA filters remain user-selectable, never forced as a global default, and the settings descriptions explain their higher GPU cost and ringing risk.
- Checked current Maven metadata and upstream library tags: 0.2.2 is newer than Nuvio's 0.2.1 dependency, but its tagged changes are Vulkan symbol-loading compatibility and estimated-frame-number tick notifications, not a demonstrated scaler-quality improvement. No dependency upgrade was made without build/device verification.

Regression coverage authored:
- Common tests cover Balanced, High Quality and Performance profile defaults, independent per-axis overrides, chroma following the upscaler and profile changes retaining explicit selections.
- Android host tests cover profile-scoped persistence, settings-sync round-trip and invalid stored values falling back to Default.

Verification boundary:
- Re-fetched the changed production, settings, storage and test sources from `main-build-testing` for static review.
- No Gradle tests, compilation, builds, CI, benchmarks or device playback were run. The new tests remain unexecuted and visual quality gains have not been measured on hardware.


## Playback subtitle fidelity and late add-on recovery — 23 November 2026

### Research basis
- Reviewed upstream Nuvio Mobile PR #2698 (open at research time, updated 21 November): restore ASS/SSA font sizing while preserving authored styling by default, with an explicit opt-in for full ASS customization across Android libass, Android libmpv and iOS mpv.
- Reviewed upstream Nuvio Mobile PR #2734 (open at research time, updated 22 November): addon subtitles were incorrectly blocked when Nuvio's own backend was unreachable, asynchronous subtitle state did not invalidate Compose while paused/loading, and preferred-language selection could finish before slow addons responded.
- Checked mpv's current manual: `sub-ass-override=no` preserves authored scripts; `scale` applies `sub-scale` without forcing all style overrides; `force` applies user overrides and can disrupt authored layout. Therefore default styling remains untouched and the full override is explicitly opt-in.
- Primary implementation references: [Nuvio PR #2698](https://github.com/NuvioMedia/NuvioMobile/pull/2698), [Nuvio PR #2734](https://github.com/NuvioMedia/NuvioMobile/pull/2734), and the [mpv subtitle options manual](https://mpv.io/manual/stable/#options-sub-ass-override). Both upstream PRs were still open and unmerged when checked on 23 November; this fork ports the relevant changes independently.
- Community corroboration: [Clapper's ASS/SSA discussion](https://github.com/Rafostar/clapper/discussions/482) explains why overriding authored ASS can misplace signs and positioned text; [Kodi's subtitle forum](https://forum.kodi.tv/showthread.php?tid=349960) confirms ASS/SSA sizing is not equivalent to SRT sizing; [mpv-android issue #325](https://github.com/mpv-android/mpv-android/issues/325) records real Android user demand for adjustable subtitle size. A targeted Reddit search did not surface a comparably useful, verifiable implementation, so no Reddit claims were used.
- Community discovery also surfaced Nuvio issue #2739 requesting pinch-to-zoom. It remains an open proposal without an upstream implementation; it was not copied speculatively. Existing resize/zoom behavior was left unchanged.

### Integrated on `main-build-testing`
- Added ASS/SSA override classification: preserve authored styles at the default size, use mpv's scale-only mode when the user changes subtitle size, and use full ASS override only after enabling **Customize ASS/SSA styling**.
- Added an opt-in control only for mpv engines. ExoPlayer's libass path receives the same font-scale setting, but does not advertise unsupported full ASS styling.
- Applied font scaling to ExoPlayer libass both when the player is created and when the user changes subtitle size; invalidate the overlay for immediate preview updates.
- Applied the same scale/override/position/bold-reset behavior to Android libmpv and iOS mpv. The scale-only path restores original ASS vertical positioning instead of moving authored dialogue when font size changes.
- Fixed Android ExoPlayer libass lifecycle cleanup by routing release through `releaseWithAssSupportCompat()`, which removes the handler's scale callback state and releases the handler.
- Changed mpv overlay selection to use `usesStyledOverlay`, so non-default outline blur is not silently ignored.
- Post-integration review caught and corrected an iOS bridge forwarding omission; the Swift bridge now forwards both `customizeAss` and `assScale`, while the existing `SubtitleStyleSettings` PiP snapshot remains unchanged. New optional UI parameters were placed at the end of signatures to preserve existing positional call compatibility.
- Made addon subtitle collections/loading flags observable Compose state; distinguish no internet from an unreachable Nuvio backend; keep preferred-language auto-selection pending until addon subtitle loading has completed.

### Regression coverage authored
- Added pure ASS mode/default tests for authored-style preservation, scale-only resizing, explicit full override, non-ASS isolation and backward-compatible default preference.
- Added a Compose-state regression test for addon subtitles arriving while playback is paused/loading.
- Added a host regression test for preferred-language addon subtitles arriving after the first track scan.

### Verification boundary
- Source files, upstream PR patches and mpv manual semantics were inspected. Remote branch source changes and the final commit are checked after integration.
- No Gradle tests, compilation, build, CI, benchmark or device playback were run, respecting the instruction not to start builds or CI without authorization. Test sources are authored but remain unexecuted; runtime visual parity is not claimed until authorized Android/iOS device checks.


### Tablet subtitle readability, libass idempotence and iOS recovery audit — 23 November 2026

- Ported the concrete Android tablet subtitle-size fix from upstream Nuvio PR #2709: Android range is now 12–60sp, while iOS remains 6–40sp. Android libmpv's corresponding native font-size ceiling is raised from 122 to 183 (60 × 55/18), so the engine does not silently clamp the new UI range back to the old 40sp maximum. Upstream reports device verification on a Lenovo Xiaoxin Pad Pro GT 11.1 (Android 16); this fork's device behavior remains unverified until authorized.
- The custom Nuvio libass source confirms `AssRender.setFontScale()` advances renderer generation and the native libass setter reconfigures rendering when the scale changes. The fork previously invoked it and invalidated the overlay during repeated PlayerView recompositions even when the requested scale was unchanged. `applyAssFontScaleCompat` now normalizes non-finite values, supports the full 60sp ratio (up to 4.0x), registers the lazy-render callback once, returns whether the scale actually changed, and only triggers renderer updates/overlay invalidation on a real change.
- Audited mpv `sub-ass-override=force` against mpv issue #14800 and the option manual. `sub-ass-style-overrides` is ignored in `force` mode; the player already applies the generic `sub-bold` option, which is the correct `sub-*` override under `force`. Removed the ineffective `change-list` calls and their redundant state on Android and iOS.
- Found a real iOS recovery omission in the prior integration: the Swift `SubtitleStyleSettings` snapshot did not retain `customizeAss` or `assScale`, and the device-loss recovery path called the new style method without those required values. The snapshot now stores both fields and recovery forwards them, preserving the user's ASS mode and size after mpv device recovery. The iOS core-rebuild path also clears cached applied subtitle properties and stale PiP/Compose subtitle text before remembered settings are replayed; otherwise stale cache values from the destroyed core could suppress required writes to the new mpv instance or leave the previous cue visible.
- Evidence: [Nuvio PR #2709](https://github.com/NuvioMedia/NuvioMobile/pull/2709) (open at research time; includes tablet testing), [mpv issue #14800](https://github.com/mpv-player/mpv/issues/14800), [mpv subtitle override manual](https://mpv.io/manual/stable/#options-sub-ass-override), [Nuvio libass source](https://github.com/NuvioMedia/nuvio-libass), and [Media3 SubtitleView API](https://github.com/androidx/media/blob/release/libraries/ui/src/main/java/androidx/media3/ui/SubtitleView.java). Context7 confirms Media3 `SubtitleView.setFractionalTextSize()` sizes captions relative to the view height; the upstream PiP-specific scaling fix was already present in this fork and was not duplicated.
- Community research included mpv-android's [subtitle settings issue #495](https://github.com/mpv-android/mpv-android/issues/495), the [Plex ASS/SSA Android discussion](https://forums.plex.tv/t/is-it-so-hard-to-support-ass-subtitles-on-android-device/784751), and Reddit searches for HDR/subtitle readability. Reddit did not return a reproducible implementation worth porting; no unsupported community claim was used.
- Added regression sources for Android/iOS font range policy, the 60sp-to-183 mpv mapping, and idempotent libass scale changes. These tests were not executed.
- A fresh iOS compile, Android host tests, full build, CI, benchmark or device playback was not run. The iOS recovery correction and new Android range/performance changes are source-audited only pending authorization.


## Android manual frame-rate matching follows playback speed — 23 November 2026

The Android player's Match content frame rate → Always path manually calls Surface.setFrameRate(..., CHANGE_FRAME_RATE_ALWAYS) after disabling Media3's seamless-only Surface request. The source format's frame rate was previously passed through unchanged. That diverged from Media3's VideoFrameReleaseHelper, which derives the Surface playback frame rate as surfaceMediaFrameRate * playbackSpeed and recalculates it when playback speed changes.

Changed:
- Added the pure playbackSurfaceFrameRate(mediaFrameRate, playbackSpeed) resolver. Unknown, non-positive, non-finite and overflowed values resolve to 0f, clearing a stale request instead of sending an invalid rate.
- Centralized the manual controller's frame-rate refresh inside updateAlwaysFrameRateState, using the active ExoPlayer.playbackParameters.speed. Format changes, player state changes and controller creation now share the same update path.
- onPlaybackParametersChanged now refreshes the manual Surface request immediately, so speed changes update the display hint without waiting for a track or state transition.
- Added host regression cases for 24 fps at 1.5x (36 fps), 23.976 fps at 1.25x (29.97 fps), half-speed playback, invalid inputs and multiplication overflow.

Compatibility:
- The system preference still controls whether the manual non-seamless mode is used.
- The existing long-VOD/live eligibility gate, short-clip seamless-only behaviour, pause/end clearing, Surface lifecycle, Media3 default mode and libmpv path are unchanged.
- No dependency version, renderer, decoder, HDR pipeline or global refresh-rate policy was changed.

Evidence:
- AndroidX Media3 VideoFrameReleaseHelper source documents onPlaybackSpeed(float) and computes surfaceMediaFrameRate * playbackSpeed before calling Surface.setFrameRate: https://github.com/androidx/media/blob/release/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/video/VideoFrameReleaseHelper.java
- Android's frame-rate API documentation says video surfaces should report their intended fixed source rate and that platform switching is a hint, not a guarantee: https://developer.android.com/media/optimize/performance/frame-rate
- Context7 documentation for AndroidX Media3 confirms that VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF is required when the app owns CHANGE_FRAME_RATE_ALWAYS requests.
- Community research also surfaced unresolved 4K AV1 output-frame drops in mpv-android across renderer/decoder combinations on some devices. That is device-specific evidence, not a safe basis for globally changing Nuvio's renderer.

Verification boundary:
- Source-level checks confirm the manual request uses the current playback speed and is refreshed by the playback-parameters callback.
- Kotlin host tests were added but not executed. No Gradle task, compilation, build, CI, benchmark or device playback was run, as requested. The visual effect still needs a device check on a 24 fps source at 1.5x and a 23.976 fps source at 1.25x, with Android's system preference set to Always.


## HDR track selection research — 23 November 2026 (deferred pending upstream)

A separate display-quality audit found a more substantial future target in Media3's HDR adaptive-track selection:

- The project pins AndroidX Media3 1.12.0-beta01. Its release notes include the HLS VIDEO-RANGE PQ/HLG parsing change and an earlier Dolby Vision/SDR track-selection correction.
- AndroidX Media3 issue #3441 documents a reproducible HLS case where a PQ variant and SDR fallback share the same BANDWIDTH and the SDR variant can win the initial adaptive selection.
- AndroidX Media3 PR #3461 (still open when checked on 23 November 2026) proposes display-HDR-capability-aware ranking, separating SDR/PQ/HLG/Dolby Vision into distinct adaptive selections, and invalidating selections when display HDR capabilities change. This is a meaningful picture-quality issue: it can avoid selecting SDR when HDR is supported and avoid selecting unsupported HDR when an SDR fallback exists.
- The PR changes Media3's internal DefaultTrackSelector/VideoTrackInfo selection logic and display-listener lifecycle. It is not a safe one-line app-side comparator change, and it is not merged. Do not copy it blindly or replace the current player with an experimental fork. Revisit after upstream merge or after a complete app-side design with real HDR/SDR capability tests.
- mpv-android issue #1320 reports reproducible 4K AV1 output drops on a MediaTek 8450 across gpu/gpu-next and MediaCodec modes, while 1080p AV1 and 4K HEVC behave better. This is device-specific and does not justify globally forcing gpu-next or a decoder mode.
- The mpvRx repository advertises thermal-aware shader budgets, Anime4K throttling and automatic black-bar cropping. Those features are custom shader/rendering pipelines, not drop-in settings. No such pipeline was copied without profiling against Nuvio's existing shader path.

Sources: https://developer.android.com/jetpack/androidx/releases/media3 ; https://github.com/androidx/media/issues/3441 ; https://github.com/androidx/media/pull/3461 ; https://github.com/mpv-android/mpv-android/issues/1320 ; https://github.com/Riteshp2001/mpvRx

This research did not change HDR track selection, renderer choice, shader policy or decoder configuration. The next high-value display project is to revisit PR #3461's design against the exact pinned Media3 API once upstream status changes, then add device-capability and adaptive-switch regression coverage before implementation.

## AV1 HLS quality recommendation no longer assumes software decoding — 23 November 2026

- Fixed a concrete quality-selection false negative: the HLS resolver previously classified every AV1 variant as software-decoded solely from the playlist codec string, excluded it from the recommended-quality pool, and displayed a software-decode warning. Android decoder availability depends on the actual device, AV1 profile/bit depth, resolution and frame rate; the CODECS attribute alone cannot prove that this device must use software decoding.
- AV1 capability is now represented as unknown (null) at playlist-inspection time. Unknown AV1 variants remain eligible for the quality recommendation and are no longer labelled as software-only or shown with a confirmed software-decoding warning. No decoder is forced and no playback engine settings change.
- Added common regression coverage for unknown AV1 capability, accurate quality labels and retaining a higher-resolution AV1 variant in the recommendation pool.
- This is a conservative correction, not a claim that AV1 is hardware accelerated on every device. A follow-up can provide actual Android capability data by checking the selected stream's MIME/profile/level/size/rate against MediaCodec capabilities, while preserving iOS/mpv behavior.
- Evidence: https://developer.android.com/media/optimize/performance/codec ; https://developer.android.com/reference/android/media/MediaCodecList ; https://github.com/androidx/media/blob/release/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/video/MediaCodecVideoRenderer.java
- Verification boundary: tests were authored but not executed. No Gradle test, compilation, build, CI, benchmark or device playback was run, respecting the no-build/no-CI instruction.


## Runtime decoder failure recovery — upstream status and app gap (23 November 2026)

A separate resilience review checked whether the existing `setEnableDecoderFallback(true)` protects playback when a decoder initializes successfully and crashes later during playback. It does not: Media3's built-in fallback covers decoder initialization failures, not runtime codec crashes.

Findings:
- AndroidX Media3 issue [#3421](https://github.com/androidx/media/issues/3421) documents real mid-stream decoder crashes, including a MediaTek HEVC failure after successful initialization.
- AndroidX Media3 PR [#3422](https://github.com/androidx/media/pull/3422) proposes excluding the failed decoder and continuing with another decoder. It remained open and unmerged when checked on 23 November 2026. Its approach changes Media3 renderer/decoder selection and recovery internals; it is not part of the project's pinned 1.12.0-beta01 release.
- Jellyfin Android TV PR [#5827](https://github.com/jellyfin/jellyfin-androidtv/pull/5827) describes a device-verified app-side workaround using a failed-decoder tracker, a custom `MediaCodecSelector`, and local re-prepare/seek. The PR was closed without merging. Its author reports recovery on one Philips/MediaTek TV, but that is not broad device validation and the implementation was not copied.
- Nuvio already enables initialization fallback and logs the selected video decoder, dropped-frame events and processing offsets. The Android `AnalyticsListener` currently does not override `onVideoCodecError`, so a codec error that Media3 recovers from is not separately recorded with its decoder identity and playback position. Adding this telemetry is a small, testable next step; automatic runtime decoder exclusion/retry is a separate, higher-risk behavior change.

Decision:
- Do not implement an app-level runtime decoder retry in this pass. It can change decoder choice, DRM/secure decoder behavior, playback position and recovery lifecycle. Upstream PR #3422 remains active, and Jellyfin's device-specific workaround is not sufficient evidence for a global policy.
- Do not change decoder ordering, force software decoding, or claim that initialization fallback handles runtime crashes.
- Before any retry implementation, add failing host tests for decoder exclusion lifetime, repeat failures, no-alternative-decoder behavior, retry position/state restoration and queue-item reset. Then validate on affected physical devices with a real runtime decoder failure.

Sources: https://github.com/androidx/media/issues/3421 ; https://github.com/androidx/media/pull/3422 ; https://github.com/jellyfin/jellyfin-androidtv/pull/5827 ; https://developer.android.com/reference/androidx/media3/exoplayer/analytics/AnalyticsListener

Verification boundary:
- Repository source inspection confirmed the current fallback flag, decoder initialization logging, dropped-frame logging and missing codec-error callback.
- No production code or tests were changed in this research-only cycle. No Gradle task, compilation, build, CI, benchmark or device playback was run, respecting the no-build/no-CI instruction.


## Playback colour-pipeline visibility and codec-error telemetry — 23 November 2026

A targeted display audit found that Nuvio already captured source colour metadata and some libmpv post-filter values in the detailed playback-info JSON, but did not expose the full source-versus-output colour path in the compact Stream Info overlay. The compact `PlayerMediaInfo` model also omitted those values. This made it unnecessarily difficult to distinguish an HDR source from the colour parameters and pixel format produced after libmpv's video filters.

Implemented:
- Extended the shared `PlayerMediaInfo` model with source primaries, transfer function, matrix and range, plus decoded/post-filter output dimensions, pixel format, bit depth, primaries, transfer, matrix and range. Values remain nullable when the engine does not expose them.
- Populated the source and post-filter fields from libmpv's `video-params/*` and `video-out-params/*` properties. The output properties are explicitly the post-filter output parameters, not a claim about the physical panel's final scanout or measured display gamut.
- Populated ExoPlayer source colour primaries, transfer and range from Media3 `Format.colorInfo`, and its decoded dimensions from `Player.videoSize`. Media3 does not expose an equivalent complete post-filter colour tuple here, so those fields are intentionally left unknown rather than copied from source metadata.
- Added a separate Decoded Video Output section to Stream Info, and extended Playback Info to show decoded output dimensions and libmpv post-filter primaries, transfer function and matrix alongside the existing pixel-format, bit-depth and range details. This makes HDR-to-SDR conversion and resolution changes easier to inspect without altering playback colour transforms.
- Added Android host regression cases for distinct source/output colour metadata and for unavailable output properties remaining unknown.
- Added Media3 `onVideoCodecError` and `onAudioCodecError` diagnostic callbacks. Logs include decoder identity, playback position, playback attempt and the existing sanitized throwable chain. These callbacks are diagnostic only; no automatic retry or user-visible error is triggered because Media3 explicitly says codec-error callbacks may be non-fatal and playback may recover internally.

Evidence and community research:
- Android's [HDR playback guidance](https://developer.android.com/media/grow/hdr-playback) recommends SurfaceView for HDR; TextureView can force HDR-to-SDR conversion with possible clipped colours and banding on Android 13+. The existing player already uses SurfaceView, so no duplicate renderer change was made.
- The mpv [property manual](https://mpv.io/manual/stable/#property-list) distinguishes decoded/source `video-params` from post-filter `video-out-params`. Upstream mpv's [stats.lua](https://github.com/mpv-player/mpv/blob/master/player/lua/stats.lua) reads both sets, corroborating the source/output separation used here.
- Community reports include [Nuvio HDR colour complaints](https://github.com/MustardChef/WSABuilds/issues/716), [Wholphin's HDR-to-SDR issue](https://github.com/damontecres/Wholphin/issues/545), [Findroid's MPV colour-shift reports](https://github.com/jarnedemeulemeester/findroid/issues/645), and [mpv-android's hardware-decoding colour issue](https://github.com/mpv-android/mpv-android/issues/1074). These reports vary by device, renderer and decoder; they support better source/output diagnostics, not a universal shader, forced tone-map or decoder policy.
- AndroidX Media3's [AnalyticsListener source](https://github.com/androidx/media/blob/release/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/analytics/AnalyticsListener.java) documents the codec-error callbacks as diagnostic, with fatal playback errors handled through `Player.Listener.onPlayerError`.

Safety/compatibility decisions:
- No global tone mapping, shader, scaling kernel, decoder ordering, SurfaceView/TextureView switch, or Media3 internal fork was introduced. Community evidence shows these paths are device-specific and can trade image quality for dropped frames or unsupported output.
- The output metadata is descriptive only. It must not be presented as proof of panel HDR support, successful HDR passthrough, or visually correct tone mapping.
- Runtime decoder exclusion/retry remains deferred while upstream Media3 PR [#3422](https://github.com/androidx/media/pull/3422) is open. The new codec callbacks only record evidence.

Verification boundary:
- Source files and existing property semantics were reviewed against Media3 Context7 documentation, Android HDR guidance, the mpv property manual and upstream mpv stats.lua.
- Regression tests were authored but not executed at the user's request. No test task, compilation, build, CI, benchmark or physical-device playback was run. The UI labels and actual output values still require manual playback review later, especially HDR10/PQ input converted to SDR output and a resolution-changing mpv filter chain.


## Display-aware HDR track selection for ExoPlayer — 23 November 2026

A display-quality review found a concrete Android fallback gap in the pinned Media3 1.12.0-beta01 selector. HLS PQ/HLG signalling is parsed in this release, but Media3's separate display-capability-aware selection change remains an open upstream pull request. The current selector can prefer a decoder-supported HDR track even when the default display does not report support for that HDR type, including mixed HDR/SDR groups when the display is SDR-only or has HDR disabled.

Implemented on Android ExoPlayer:
- Added `DisplayAwareDefaultTrackSelector`, a small app-side subclass that evaluates the current default display's `Display.getHdrCapabilities().supportedHdrTypes` during video selection.
- When a renderer has a supported SDR alternative, the selector masks only signalled PQ/HLG/Dolby Vision formats that the display cannot present. It delegates the actual quality, viewport, language, decoder and adaptive selection algorithm to Media3, so SDR adaptive selection remains available across the remaining supported formats.
- If the default display itself is unavailable or capability lookup throws, the selector leaves Media3's original format support untouched. Android's documented `null` HDR-capabilities result for an available display is normalized to an empty HDR-type set (SDR-only), rather than being mistaken for unknown. If no supported SDR alternative exists, HDR-only playback remains available rather than being disabled.
- Dolby Vision decoded with a fallback MIME type is evaluated using its PQ/HLG base-layer transfer. Dolby Vision decoded by a primary Dolby Vision decoder requires display Dolby Vision support. PQ requires HDR10 specifically; an HDR10+ capability alone is not treated as sufficient because Media3 Format does not expose the dynamic metadata needed to distinguish that case.
- A default-display listener refreshes the capability snapshot and calls Media3's supported track-selection invalidation path when HDR types change. It is unregistered when the selector is released.
- The implementation copies Media3's renderer-support matrix before masking formats; it never mutates the framework-owned capability arrays.
- Added regression cases for PQ/HDR10, HLG, Dolby Vision primary/fallback decoder paths, HDR10+ without HDR10, unknown display capabilities, unsupported decoder formats, preserving HDR-only streams, and ensuring the explicit force-lowest-bitrate policy bypasses the display filter.

Research and source evidence:
- AndroidX Media3 [PR #3461](https://github.com/androidx/media/pull/3461) remains open and contains the upstream display-aware ranking, HDR/SDR adaptive separation, and display-change invalidation design. Its behavior is the reference for the conservative app-side fallback here; no unmerged Media3 internals were copied.
- AndroidX Media3 [PR #3446](https://github.com/androidx/media/pull/3446) is merged and its HLS PQ/HLG `VIDEO-RANGE` parsing is included in the 1.12.0 alpha/beta line used by this repository. This gives the selector real transfer metadata for those HLS variants.
- Media3's exact pinned `DefaultTrackSelector` source exposes the protected `selectAllTracks` extension point. `TrackSelector.invalidate(null)` is documented as callable from application or playback threads and re-evaluates selections without replacing user parameters.
- The upstream PR specifically maps PQ to HDR10, HLG to HLG, and primary Dolby Vision decoding to Dolby Vision. It also documents that HDR10+ without HDR10 must not be treated as sufficient for PQ when dynamic metadata is not represented in `Format`.
- mpv-android [issue #874](https://github.com/mpv-android/mpv-android/issues/874), updated 19 November 2026, remains an open native-HDR request. Community reports continue to show device- and renderer-specific behavior; they do not justify changing Nuvio's global mpv output or tone-mapping configuration in this pass.
- The [Kodi Android HDR/tone-mapping forum thread](https://forum.kodi.tv/showthread.php?tid=374021) describes the key platform trade-off: MediaCodec Surface output leaves tone mapping to the device/vendor path, while app-controlled GPU tone mapping requires a different render path and can be too expensive for 4K HDR on mobile hardware. This is why no forced software tone mapper was added.
- The mpv [HDR-to-SDR gpu-next discussion](https://github.com/mpv-player/mpv/discussions/14757) contains useful community profiles, but contributors report that some shaders struggle on Android; it is not a device-independent default. The Reddit/community search did not surface a reproducible Android HDR recipe with enough device, codec and display detail to justify changing defaults.
- mpv's current manual recommends `gpu-next` and provides separate fast/high-quality profiles. Nuvio already exposes Balanced/Performance/High Quality render profiles, scaling filters and debanding settings. Those controls were not duplicated or globally changed. The manual and mpv maintainer discussion also caution that scaling preference is content-dependent and GPU-heavy processing can fail on mobile GPUs.

Compatibility and non-goals:
- Only the Android ExoPlayer track selector changes. libmpv, iOS, SurfaceView, renderer choice, video effects, frame-rate matching, decoder priority and user quality settings are unchanged.
- Explicit user track overrides are still applied by Media3 after automatic selection, preserving the user's deliberate manual choice. The app-side HDR preference is bypassed when `forceLowestBitrate` is enabled, matching Media3's upstream exception.
- This is not an HDR tone-mapping implementation and does not claim to fix every washed-out image. It prevents automatic selection of a signalled HDR format that the current default display does not advertise support for when a supported SDR fallback exists.
- If the display reports no capability information, or a format has no reliable PQ/HLG/Dolby Vision signal, the selector deliberately leaves the format eligible.

Verification boundary:
- Added Android host regression sources; they were not executed, as requested.
- Source-level review checked the override signature, support-flag APIs, Dolby Vision fallback decoder flag, display listener lifecycle, and invalidation contract against the exact Media3 1.12.0-beta01 source.
- No Gradle tests, compilation, build, CI, benchmark or physical-device playback was run. The visual result still requires later device validation with HDR10, HLG, Dolby Vision, SDR fallback, HDR-only content, and display HDR toggling.


### Follow-up: preserve explicit lowest-bitrate selection

The app-side display filter now bypasses itself when Media3's `forceLowestBitrate` parameter is enabled. This keeps the user's explicit lowest-bitrate policy ahead of display HDR preference, matching the exception in upstream PR #3461. Added focused regression coverage for the bypass and for unknown display capabilities.


### Follow-up: handle Android's forced-SDR capability response

The source review identified that `Display.getHdrCapabilities()` may return `null` when the default display is forced to SDR. The selector now normalizes a present display with null HDR capabilities to an empty supported-type set, while still treating a missing display service/display or a capability-query exception as unknown. This distinction is necessary for the SDR fallback to activate when HDR has been disabled in Android display settings. Added regression coverage for null capabilities mapping to SDR-only and for retaining reported HDR types.


### Follow-up: only count genuinely supported SDR alternatives

A source review against the pinned Media3 1.12.0-beta01 RendererCapabilities contract found an edge case in the display-aware selector: isFormatSupported(flags, true) treats FORMAT_EXCEEDS_CAPABILITIES as supported. That value is explicitly a last-resort format outside the renderer's declared capabilities, not proof that the decoder can reliably play the track. The selector could therefore treat an unsupported SDR rendition as a usable fallback and mask an HDR rendition that was actually supported, potentially turning a stream with no playable SDR alternative into an avoidable playback failure.

Correction:
- The selector now uses strict renderer support (allowExceedsCapabilities = false) both when deciding whether an SDR fallback exists and when deciding whether to mask an HDR format.
- Added focused regression coverage for SDR/HDR formats marked FORMAT_EXCEEDS_CAPABILITIES, supported SDR fallback recognition, positive HLG display support, and Dolby Vision fallback-MIME codec strings using their PQ base layer.
- This preserves Media3's own final fallback policy; it only prevents the display filter from treating a marginal/unsupported SDR format as a safe replacement.

Evidence:
- Pinned source: [Media3 1.12.0-beta01 RendererCapabilities.java](https://github.com/androidx/media/blob/1.12.0-beta01/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/RendererCapabilities.java). Its isFormatSupported implementation explicitly allows FORMAT_EXCEEDS_CAPABILITIES only when the caller passes true.
- Context7 confirms that allowExceedsCapabilities = true includes FORMAT_EXCEEDS_CAPABILITIES; strict support uses false.
- Upstream [Media3 PR #3461](https://github.com/androidx/media/pull/3461) remains open as of this review. Its HDR/SDR adaptive separation work is not present in the app-side selector and is not being approximated by masking an entire range, because that would remove bitrate adaptation and could cause avoidable stalls.

Verification boundary:
- Regression tests were added but not executed, as requested. No tests, compilation, build, CI or device playback were run.


### Follow-up: keep HDR fallback detection inside the same TrackGroup

A subsequent review found that the first app-side selector implementation searched every video TrackGroup on a renderer for any supported SDR track, then used that single result to decide whether to mask HDR formats in every group. This is too broad: Media3 defines a TrackGroup as alternate formats of the same content, while separate groups may represent a different camera angle or video feed. An unrelated SDR feed must not be treated as a fallback for an HDR-only group.

Correction:
- Moved the SDR fallback check inside the per-TrackGroup loop. An HDR format is now masked only when a genuinely supported SDR alternative exists in that same group.
- Kept the strict renderer-support check, existing display capability rules, and Media3's own selection/quality algorithm unchanged.
- Added host regression cases for an HDR-only group alongside a separate SDR group, and for HDR/SDR variants within the same group.

Evidence:
- The exact pinned Media3 1.12.0-beta01 `TrackGroup.java` documentation states that all tracks in a group present the same content, and gives separate camera angles as separate groups.
- The exact pinned Media3 `DefaultTrackSelector.selectTracksForType` implementation creates adaptive candidates within each TrackGroup; it does not combine tracks across groups.

Verification boundary:
- The implementation and regression sources were updated on `main-build-testing`; tests were not run. No compilation, build, CI or device playback was performed.

### Android Auto engine: recognize standardized HDR transfer labels

The Auto engine resolver previously recognized only the consumer labels `HDR`, `HDR10`, `HDR10+`, `DV`, and `Dolby Vision`. This left real-world metadata forms such as `HLG`, `PQ`, `ST 2084`, `SMPTE ST 2084`, `BT.2100`, `ARIB STD-B67`, `HDR10Plus`, `DOVI`, and separator variants of Dolby Vision undetected. When an anime identifier/genre was also present, the resolver could consequently choose libmpv instead of the ExoPlayer path that Nuvio already uses for HDR-tagged streams.

Changes:
- Expanded whole-token detection for HDR10/HDR10+, HLG/HLG10, PQ, Dolby Vision/DOVI and standardized PQ/HLG transfer identifiers.
- Accepted common punctuation/spacing variants while preserving boundaries, so strings such as `DVDRip`, `PQ10`, and suffixed unrelated words do not trigger HDR routing.
- Kept the existing priority order: an explicit engine choice is never overridden; in Auto mode recognized HDR/Dolby Vision metadata takes precedence over anime routing; non-HDR anime selection is unchanged.
- Updated the Android playback-engine setting descriptions to explain that Auto routes tagged HDR/Dolby Vision to ExoPlayer and that ExoPlayer provides native HDR output when the device/stream support it. libmpv's Android GPU path tone-maps HDR to SDR rather than providing native HDR passthrough.

Evidence:
- The pinned app dependency is `io.github.abdallahmehiz:mpv-android-lib:0.2.1`; its upstream README describes it as a libmpv Android wrapper, while the upstream mpv-android native-HDR discussion documents the Vulkan-specific path and limitations. Nuvio's Android libmpv choices are `gpu-next` and `gpu`, and both already describe Android HDR-to-SDR tone mapping in `PlayerModels.kt`.
- Android's [HDR playback guidance](https://developer.android.com/media/grow/hdr-playback) recommends ExoPlayer for HDR and `SurfaceView` for native HDR output; it warns that `TextureView` converts HDR to SDR on Android 13+ with potential detail loss.
- mpv-android [issue #874](https://github.com/mpv-android/mpv-android/issues/874) documents that native Android HDR requires the Vulkan output path; the standard OpenGL path tone-maps HDR. This is community/maintainer evidence, not a claim that every custom mpv build has identical capabilities.
- Android's [HDR format guidance](https://developer.android.com/media/grow/hdr) identifies HLG/PQ transfer standards and SMPTE ST 2084; these are valid HDR identifiers beyond the consumer "HDR10" label.

Verification boundary:
- Expanded common-test regression cases cover HLG/HLG10, PQ, HDR10Plus, DOVI, Dolby Vision punctuation, SMPTE ST 2084, BT.2100, ARIB STD-B67 and false-positive token boundaries. Tests were authored but not run, as requested.
- No Gradle tests, compilation, build, CI, benchmark or physical-device playback was run. Auto routing remains metadata-driven: if an addon supplies no HDR/Dolby Vision signal in filename, name, description or title, this resolver cannot infer the bitstream's actual transfer characteristics before playback.

## Selected subtitle format controls Android cue normalization — 23 November 2026

A focused playback-path review found a concrete metadata lookup defect in Android ExoPlayer's `presentCues` callback: it found a selected text `Tracks.Group` but always read `getTrackFormat(0)`. A group can contain multiple tracks and the selected subtitle need not be index zero, so the presenter could classify a different format from the one selected by the user. For SSA subtitles, this can route cues through the wrong position-normalization policy and visibly shift authored subtitle placement.

Correction:
- Added `selectedSubtitleFormat(Tracks)` to walk text groups and read the format at an index for which Media3 reports `isTrackSelected(index)`.
- Routed Android ExoPlayer cue presentation through that selected format.
- Preserved the existing SSA normalization expression, sidecar suppression, and sidecar subtitle handling unchanged; this pass does not alter subtitle policy.
- Added `SelectedSubtitleFormatTest` cases for a selected non-zero track index, no selected subtitle track, and ignoring selected audio groups.

Evidence:
- The AndroidX Media3 [Tracks.Group source](https://github.com/androidx/media/blob/release/libraries/common/src/main/java/androidx/media3/common/Tracks.java) exposes `isTrackSelected(index)` and `getTrackFormat(index)`. Its documentation explicitly says multiple tracks may be selected in adaptive groups and that `Tracks.Group` does not expose which selected format is currently active. The helper reads the first selected text format only for format classification; it does not claim to identify the active adaptive rendition.
- The implementation uses the existing Media3 track metadata API and adds no dependencies or renderer changes.

Verification boundary:
- Test source was added before the production edit. The tests were not executed because no Gradle test/build or CI run was authorised in this cycle. No build, CI, benchmark or device playback was run.
- This is a source-level correction to subtitle format classification; the visual result still requires later playback validation with SSA/ASS and non-SSA tracks, including a subtitle group where the selected track is not index zero.
- The separate NuvioTV HLG alternative-transfer-SEI implementation was reviewed. It modifies a Matroska extractor at sample-read time; this app currently wires `DefaultExtractorsFactory`, so transplanting that implementation without an extractor integration plan would be a broad, risky fork. No speculative HDR parser fork or mpv tone-map default was introduced.

## MPV stream information uses measured output FPS — 23 November 2026

The MPV stream-information reader displayed `container-fps` as the video's frame rate. The official mpv property manual explicitly warns that `container-fps` can contain bogus values and is often incorrect for modern container formats/codecs. The repository already had `mpvPlaybackEstimatedFps` and tests for finite, positive measured FPS, but `mpvMediaInfo` did not use that validated estimate.

Correction:
- Read `estimated-vf-fps`, which mpv defines as the estimated/measured output FPS based on recent frame durations.
- Pass the parsed value through the existing finite/positive validator and reject values that overflow when converted to the model's `Float`.
- Do not silently fall back to `container-fps`; if a measured estimate is unavailable, the overlay leaves the frame-rate field blank rather than displaying a known-unreliable nominal value.
- Added regression cases where container FPS disagrees with measured output FPS and where measured output FPS is unavailable.

Evidence:
- The [mpv property list](https://mpv.io/manual/stable/#property-list) states that `container-fps` can easily contain bogus values, while `estimated-vf-fps` is calculated from recent output frame durations. The same documentation warns that measured FPS can be inaccurate during frame dropping or after precise seeks, so this is an estimate of current output cadence, not a claim about the source's immutable nominal frame rate.
- Reused the existing `mpvPlaybackEstimatedFps` validation helper; no new dependency or playback pipeline change was needed.

Verification boundary:
- Regression tests were authored before the production edit but were not executed because no Gradle test/build or CI run was authorised. No build, CI, benchmark or device playback was run.
- The displayed value is now a measured output estimate. It can fluctuate with frame dropping and may be unavailable before enough frames have been observed; those are documented mpv property semantics, not a source-FPS guarantee.

## Playback research: native subtitle timing and HDR extractor follow-up — 23 November 2026

This follow-up reviewed newer Media3 work and recent Jellyfin-family playback reports against the current Android playback implementation. It records actionable leads without transplanting code whose integration boundary has not yet been proven.

### Native sideloaded-subtitle timing

The project pins AndroidX Media3 `1.12.0-beta01`. AndroidX Media3 PR [#3370](https://github.com/androidx/media/pull/3370) added `MediaItem.SubtitleConfiguration.timeOffsetUs` (available from Media3 1.12.0-alpha01 onward) for sideloaded subtitle tracks. Its implementation updates cue timestamps in the media-source/period layer and supports in-place `replaceMediaItem` updates when only subtitle offsets change. The PR deliberately avoids a generic renderer-position workaround and includes tests for positive/negative offsets and changing the offset during playback without rebuffering.

The current Nuvio Android backend instead wraps text renderers in `SubtitleOffsetRenderer`, shifting the renderer's input position for every text track using the live subtitle and audio delay providers. That behavior also covers embedded tracks and is coupled to the app's ASS handler and sidecar path. Therefore, replacing the wrapper wholesale with the new sideloaded-only API would regress embedded subtitle delay and could double-apply offsets if both paths were active.

A safe follow-up must first classify the selected source as embedded, MediaItem-sideloaded, or sidecar/libass; then route each path to exactly one timing mechanism. For sideloaded tracks, test whether updating only `timeOffsetUs` through `replaceMediaItem` preserves the current period and playback position in this app's actual MediaSource setup. Preserve audio-delay compensation and the current behavior for embedded/ASS/sidecar tracks. Do not add a fixed HLS correction: Media3 already corrects HLS video timestamps, and separately fetched SRT/ASS subtitles may not carry the same transport-stream padding.

Evidence:
- AndroidX [PR #3370](https://github.com/androidx/media/pull/3370) documents the native API, its sideloaded-only scope, the in-place media-item update contract, and why renderer-time shifting is not the general solution.
- Moonfin [PR #1578](https://github.com/Moonfin-Client/Moonfin-Core/pull/1578) and [issue #1624](https://github.com/Moonfin-Client/Moonfin-Core/issues/1624) document a reproducible roughly ten-second early-subtitle regression caused by applying an HLS video timestamp correction again to separately extracted subtitles. Their fix removed only the duplicate automatic correction and retained Media3's own HLS handling.
- The project's Android code currently creates subtitle configurations and applies manual timing in `SubtitleOffsetRenderer`; the implementation must keep those distinct paths from being double-shifted.

### External subtitle loading and transcode stalls

Moonfin 2.7.0 release notes describe a separate issue where eagerly attached external subtitle sources could hold a transcoded video behind a subtitle source that was still extracting, and where attaching multiple subtitle tracks caused repeated playback restarts. This is a useful regression target for Nuvio, but it is not yet established as a Nuvio defect: the helper that creates startup subtitle configurations and the exact source loading behavior must be traced before changing the startup selection strategy.

Evidence:
- [Moonfin 2.7.0 release notes](https://newreleases.io/project/github/Moonfin-Client/Moonfin-Core/release/2.7.0) summarize the fix.
- [Moonfin issue #1849](https://github.com/Moonfin-Client/Moonfin-Core/issues/1849) is a report of subtitle drift without diagnostic logs; it is not proof of the eager-source stall itself.

### HLG alternative-transfer SEI

The NuvioTV [HevcAlternativeTransferSei implementation](https://github.com/NuvioMedia/NuvioTV/blob/b70adbb8357e5c5042c35824ed1f060cd9fa973a/app/src/main/java/com/nuvio/tv/core/player/dvmkv/HevcAlternativeTransferSei.java) reads HEVC prefix SEI payload type 147 and uses the preferred transfer characteristic to recover HLG signaling that may be absent from Matroska/container colour metadata. It peeks the sample's length-prefixed NAL units and uses SPS metadata as fallback for colour space/range/bit depth.

This is still not a drop-in utility: it requires access to sample-level Matroska extractor reads and safe propagation of corrected `Format.colorInfo` before decoder configuration. The app currently builds its extractor chain from `DefaultExtractorsFactory` and composes AutoSync/ASS extractor wrappers. Before implementation, map the exact Media3 1.12.0-beta01 Matroska sample pipeline and define a narrowly scoped extractor decorator with tests for malformed SEI, absent SEI, existing PQ/HLG metadata, and non-HEVC tracks. Do not rewrite all Matroska extraction or change HDR defaults.

### Verification boundary

This section is research and implementation guidance only. No player code, dependencies, playback settings, tests, or build configuration were changed by this research pass. No Gradle tests, compilation, build, CI, benchmark, or device playback was run. The next implementation should be limited to a path with a testable source-level contract and should be playback-validated before any claim of improved visual output.
## Android subtitle geometry follows the selected resize mode — 23 November 2026

A source-level display audit found that ExoPlayer subtitle bitmap geometry was calculated as FIT regardless of the selected player resize mode. In FILL mode Media3 deliberately ignores the source aspect ratio, but Nuvio was still applying a letterbox rectangle to bitmap subtitle cues. That can shrink or offset PGS/VobSub subtitles relative to the stretched video. The geometry calculation also did not mirror Media3's 1% aspect-ratio tolerance, which could create tiny but unnecessary cue offsets for near-matching aspect ratios.

The same audit found that PiP subtitle scaling always applied a FIT-height calculation. In FILL mode the subtitle view occupies the full player frame while the video is stretched, so the FIT calculation underestimates the video-frame height and makes PiP subtitle sizing inconsistent. The subtitle view is a child of Media3's AspectRatioFrameLayout and shares its coordinate space with the video surface; in ZOOM mode that child can intentionally be larger than the outer PlayerView. The PiP reference must remain in that shared video/subtitle coordinate space, while the height calculation must respect the selected resize mode.

Corrections:
- Added PlayerVideoGeometry.android.kt with a shared normalized video-bounds calculation for FIT (contain), FILL (full viewport), and ZOOM (cover/crop).
- Matched Media3's MAX_ASPECT_RATIO_DEFORMATION_FRACTION = 0.01f tolerance so near-matching aspect ratios remain full-frame instead of applying a spurious inset.
- Reject invalid/non-finite dimensions and aspect ratios before calculating normalized bounds.
- Routed ExoPlayer bitmap subtitle remapping through the selected PlayerResizeMode, so FILL no longer applies FIT letterboxing and ZOOM can represent crop bounds outside the viewport.
- Extracted the bitmap cue coordinate transform into a tested helper covering position, size, fractional line, and bitmap height; the renderer now uses the same helper the regression tests exercise.
- Kept PiP's saved reference dimensions in the SubtitleView/content-frame coordinate space shared with the video surface, including the intentional expansion used by ZOOM.
- Kept the renderer's resize-mode provider current with rememberUpdatedState, so changing Fit/Fill/Zoom during an active session does not leave the cue geometry using the mode captured when the renderer factory was created.
- Made PiP subtitle reference height mode-aware: FIT uses the contained video height; FILL uses the stretched frame height; ZOOM uses the expanded video-frame height so subtitle text scales with the same source-video coordinate space as the rendered picture.

Regression coverage:
- Added PlayerVideoGeometryTest cases for ultrawide FIT letterboxing, FILL full-frame bounds, ZOOM crop bounds, Media3's 1% tolerance, invalid geometry, and PiP text sizing for FIT/FILL/ZOOM including the expanded frame for a narrow source in ZOOM mode.

Evidence:
- AndroidX AspectRatioFrameLayout source: https://github.com/androidx/media/blob/8c6678b657ede1e7883fc164ef73ed483c7796c3/libraries/ui/src/main/java/androidx/media3/ui/AspectRatioFrameLayout.java defines FIT as decreasing one dimension, ZOOM as increasing one dimension, FILL as ignoring the target aspect ratio, and applies a 1% deformation tolerance before resizing.
- AndroidX PlayerView source: https://github.com/androidx/media/blob/8c6678b657ede1e7883fc164ef73ed483c7796c3/libraries/ui/src/main/java/androidx/media3/ui/PlayerView.java places SubtitleView inside the AspectRatioFrameLayout, so the subtitle child can inherit the resized/expanded frame rather than the visible outer viewport.
- Community reports Jellyfin Android TV #4234 and AndroidX Media3 #2977 document real subtitle size/position problems with ultrawide video and letterboxing. AndroidX maintainers note that bitmap/explicitly positioned subtitle formats must remain relative to video, which is why this change fixes resize-mode geometry rather than moving every subtitle format into display-wide coordinates.
- The Emby Community's [Android TV subtitle rendering discussion](https://emby.media/community/topic/150151-subtitle-rendering-affected-by-resolution/) independently reports subtitle-size inconsistency on letterboxed media; the author later reports it resolved in an app update. This corroborates the user-visible symptom, but does not establish that the same defect or fix applies to Nuvio.
- Context7 documentation for AndroidX Media3 was consulted. Its indexed version list did not include the project's exact 1.12.0-beta01 pin, so the resize-mode behavior was cross-checked against AndroidX source rather than assuming a different published API version.

Verification boundary:
- Tests were added before the implementation changes but were not run: the user explicitly prohibited builds and CI, and this environment's Android host-test task would require a build/test invocation. No compilation, Gradle test, build, CI, benchmark or physical-device playback was run.
- Review was source-level against the final remote files. The new tests still need execution, and visual validation should cover PGS/VobSub in FIT/FILL/ZOOM plus PiP transitions on a device. No claim of measured playback improvement is made until that validation occurs.

Follow-up deliberately deferred:
- Moving unpositioned SRT/VTT text cues into the display's black-bar area is a separate presentation policy. It must selectively leave PGS/VobSub bitmaps and explicitly positioned ASS/SSA/WebVTT cues in source-video coordinates. AndroidX maintainers call out this exact distinction in issue #2977; no global SubtitleView reparenting or black-bar behavior change was made here.


## Video metadata validation prevents stale display geometry and refresh-rate requests — 23 November 2026

A follow-up audit of the Android video-size and frame-rate callbacks found two related state-retention defects:

- `onVideoSizeChanged` only updated the stored aspect ratio when both dimensions were positive. When Media3 reported `VideoSize.UNKNOWN` or invalid pixel-aspect metadata, Nuvio retained the previous video's aspect ratio. Subtitle geometry and the custom overlay could therefore continue using an obsolete shape after a video-track reset.
- `onVideoInputFormatChanged` copied `Format.frameRate` directly into the value used by the manual `CHANGE_FRAME_RATE_ALWAYS` surface controller. Media3 uses an unset sentinel for unknown frame rates; carrying that through the controller also made it possible for the prior video's frame-rate request to remain active across a stream transition.

Corrections:
- Added `videoAspectRatioFromSize(VideoSize)` as the single validated conversion used by PiP sizing and the player callback. It validates dimensions, pixel width/height ratio, and the final finite positive aspect ratio while preserving anamorphic content.
- `onVideoSizeChanged` now explicitly resets the aspect ratio to the unknown state when Media3 reports invalid/unknown dimensions, rather than retaining stale geometry.
- When the video size becomes unknown, the active manual surface frame-rate state is cleared by invalidating the previous source rate and refreshing the frame-rate policy.
- Added `normalizedVideoFrameRate(Float)` to preserve exact fractional rates such as 23.976/29.97 while rejecting unset, zero, NaN, and infinite metadata.
- The frame-rate callback now normalizes metadata before updating the always-match controller, so an unknown incoming rate cannot reuse a previous stream's cadence.
- Added regression tests for anamorphic pixel aspect ratio, unknown dimensions, invalid/non-finite pixel ratios, PiP height calculation, fractional frame rates, and invalid/unset frame rates.

Research and implementation constraints:
- Context7 documentation for AndroidX Media3 was consulted. Its indexed Media3 versions did not include the project's exact 1.12.0-beta01 pin, so the relevant behavior was checked against AndroidX PlayerView source. PlayerView computes the display aspect ratio from width × pixelWidthHeightRatio ÷ height; the shared helper follows that same contract rather than applying an extra rotation swap.
- Android's [frame-rate guidance](https://developer.android.com/media/optimize/performance/frame-rate) confirms that Surface.setFrameRate is a request rather than a guarantee, that the exact source rate should be passed, and that a visible but idle surface should clear its frame-rate request.
- The mpv-android project sets `display-fps-override` from Android's reported display refresh rate. However, current mpv documentation explicitly warns that an incorrect override can ruin playback and should only be set when automatic detection is known to be wrong. Nuvio's libmpv path does not currently establish that condition, so this setting was not copied blindly.
- mpv documentation also warns that `container-fps` can contain bogus values. That makes it unsuitable as a blind source for `Surface.setFrameRate`; no unverified libmpv refresh-rate request was added. A safe cross-engine implementation needs reliable fixed-cadence detection and the same user preference semantics as ExoPlayer.
- AndroidX Media3 issue [#3035](https://github.com/androidx/media/issues/3035) documents device-specific high-frame-rate drops, while maintainers caution that a decoder that cannot keep up cannot be fixed by changing frame-release thresholds alone. The proposed TV-only threshold changes were not transplanted into this mobile app.

Verification boundary:
- Regression tests were authored but not run. No compilation, Gradle test, build, CI, benchmark, or physical-device playback was started, per the user's instruction.
- Remote source review and branch comparison were completed after the documentation update. Visual validation is still needed for source switches between video and audio-only media and for streams with missing or malformed frame-rate metadata.
- No measured improvement in playback smoothness or display refresh switching is claimed until device playback is authorised and measured.


## Prefer display-supported HDR over same-group SDR fallback — 23 November 2026

A new HDR track-selection pass was based on the concrete AndroidX Media3 HLS report [#3441](https://github.com/androidx/media/issues/3441): an HLS PQ variant and SDR fallback at equal BANDWIDTH can share one adaptive selection, and the cold-start bandwidth estimate can select SDR even when the display supports HDR10. The related upstream [PR #3461](https://github.com/androidx/media/pull/3461) remains open as of this checkpoint; it is not available in the pinned Media3 1.12.0-beta01 artifact.

Nuvio already has DisplayAwareDefaultTrackSelector, which masks an HDR format when the display cannot present it and a supported SDR fallback exists in the same TrackGroup. The missing symmetric case was that, on an HDR-capable display, a supported HDR format did not cause its same-group SDR fallback to be excluded. Media3 could therefore still choose SDR from the mixed adaptive group.

Changed:
- Added same-TrackGroup detection for a renderer-supported HDR format whose required HDR type is present in the current default display's supported HDR capabilities.
- When such an HDR alternative exists, supported SDR alternatives in that same group are marked FORMAT_UNSUPPORTED_TYPE before delegating to DefaultTrackSelector. This prevents the equal-bandwidth SDR fallback from winning the adaptive selection on an HDR-capable display.
- Preserved the existing opposite path: unsupported HDR is masked only when a supported SDR fallback exists. HDR-only content remains selectable.
- Kept the existing forceLowestBitrate bypass. Corrected the null-capabilities edge case: a null HDR capability array now remains unknown, while a non-null empty array means the display is known to report no HDR types.
- Added host tests for PQ/HDR10 recognition, SDR fallback masking, unsupported HLG on an HDR10-only display, unsupported HDR decoder capability, preservation of SDR when the display cannot present the available HDR type, the distinction between unknown and explicitly empty HDR capabilities, HDR-only content, and the force-lowest-bitrate bypass.

Scope and trade-offs:
- This is deliberately a same-TrackGroup fix. It addresses the reported HLS equal-bandwidth adaptive-group case without treating unrelated TrackGroups (which can represent different feeds or camera angles) as interchangeable.
- It does not yet implement all of PR #3461: global HDR ranking across separate groups, explicit separation of every HDR transfer type into its own adaptive selection, and the upstream display-change invalidation refinements remain open follow-up work.
- Choosing supported HDR ahead of SDR is a picture-quality preference and can choose a higher-bitrate HDR variant. The existing force-lowest-bitrate mode bypasses this preference for users prioritizing bitrate.
- No codec, decoder, tone-mapping, renderer, or Media3 dependency was changed.

Evidence:
- AndroidX issue [#3441](https://github.com/androidx/media/issues/3441) includes a reproducible HLS playlist with equal-bandwidth PQ and SDR variants and explains why the SDR variant can win the first chunk selection.
- AndroidX PR [#3461](https://github.com/androidx/media/pull/3461) was checked directly and remains open; it implements broader ranking and adaptive-group separation. Nuvio's change is limited to the concrete same-group case and does not claim parity with that PR.
- The project's pinned Media3 1.12.0-beta01 already includes HLS VIDEO-RANGE PQ/HLG parsing from 1.12.0-alpha01, so the custom selector receives ColorInfo for those HLS variants. The exact ColorInfo builder and RendererCapabilities support flags were checked against the pinned AndroidX source.

Verification boundary:
- Regression tests were authored but not run. No compilation, Gradle tests, build, CI, benchmark, or device playback was started.
- The changed selector and test sources were fetched back from the remote branch for source-level review. Runtime selection still needs an authorised HLS test using equal-bandwidth PQ/SDR variants on HDR10 and SDR displays, including a low initial bandwidth estimate.


## Compose video surface synchronization and ASS source-geometry reset — 23 November 2026

A source-level audit found two separate display defects in the Android playback path.

### Android 14 SurfaceView sizing inside Compose

Nuvio creates Media3 `PlayerView` directly inside Compose `AndroidView` using `PlayerView(viewContext)`. Media3's default surface is `SurfaceView`, which is the correct choice for HDR fidelity, frame timing, power efficiency, and secure video output. However, Android 14 has a platform SurfaceControl transaction issue where a `SurfaceView` hosted in Compose `AndroidView` can retain stale bounds after resize and appear stretched, cropped, or at the wrong aspect ratio.

Changed:
- Added `shouldEnableComposeSurfaceSyncWorkaround(sdkInt)`, which returns true only for API 34.
- Enabled Media3's `PlayerView.setEnableComposeSurfaceSyncWorkaround(true)` in the PlayerView factory before attaching the player, and only when the helper says API 34.
- Left API 35+ untouched. Media3's workaround is itself explicitly API-34-only; Android 15 platform changes are the expected fix path, and forcing the API-34 workaround there would be a no-op.
- Kept SurfaceView as the video output. Switching to TextureView is not an acceptable workaround because Android documents HDR output limitations and reduced frame-timing/power characteristics for TextureView.
- Added a policy regression test proving the workaround is enabled for API 34 and disabled for API 33, 35 and 36.

Trade-off:
- Media3 documents that this workaround can affect XML-based shared-element transitions. The player is created inside Compose `AndroidView`, not an XML PlayerView transition. The opt-in is scoped to API 34 only, matching Media3's own implementation and documented limitation.

Evidence:
- AndroidX Media3 issue [#1237](https://github.com/androidx/media/issues/1237) identifies the dropped SurfaceView bounds transaction and confirms the PlayerView workaround.
- AndroidX Media3 issue [#1594](https://github.com/androidx/media/issues/1594) explains why the workaround became opt-in.
- AndroidX Media3 issue [#2158](https://github.com/androidx/media/issues/2158) and [#2811](https://github.com/androidx/media/issues/2811) document later API 35 / API 34 edge cases; the Media3 maintainers distinguish the Android 14 workaround from Android 15 platform fixes.
- The exact `PlayerView.java` source at the app's pinned Media3 1.12.0-beta01 branch was inspected. The setter is annotated `@UnstableApi` and its implementation checks `SDK_INT == 34` and SurfaceView.

### Clear stale ASS geometry on unknown video size

The separate AIOStreams/libmpv ASS renderer retained its previous source `videoWidth` and `videoHeight` when Media3 reported `VideoSize.UNKNOWN` or invalid dimensions. This can occur while a player is rebuilt for a new source before its new video format is known. Because the ASS engine is remembered across player rebuilds, an early subtitle track could otherwise be laid out using the previous source's coordinate space.

Changed:
- Added `assVideoDimensionsFromSize(VideoSize)` to return dimensions only when both are positive.
- `AiostreamsAssEngine.onVideoSizeChanged` now writes zero dimensions for unknown/invalid video sizes instead of returning and retaining stale dimensions.
- ASS track selection is gated on valid source dimensions. When a new player initially reports `VideoSize.UNKNOWN`, the previous ASS track is hidden; the selected track is restored only after valid dimensions arrive.
- The valid-size path is unchanged and still passes encoded source dimensions to libass, preserving the subtitle script's source coordinate system.
- Added tests for valid 1920×1080 geometry, unknown/zero/negative dimensions, and the rule that ASS tracks remain hidden until valid source coordinates exist.

Additional upstream research:
- The separate bundled `nuvio-libass-release.aar` is a binary artifact. Its GitHub content metadata provides a blob SHA but not the embedded source revision, so its exact upstream commit could not be established from the checked-in binary alone.
- The public [NuvioMedia/nuvio-libass](https://github.com/NuvioMedia/nuvio-libass) repository has newer source commits worth carrying into a future AAR refresh: [#3bada55](https://github.com/NuvioMedia/nuvio-libass/commit/3bada555ca12e9c1ed7628c54e8ecbdfc5ff44be) adds atomic ASS track replacement so AutoSync can avoid blanking the old track while parsing a retimed copy; [#34b11d6](https://github.com/NuvioMedia/nuvio-libass/commit/34b11d620336f5d0007a3936a3a7bf30dc351f09) fixes sans-serif fallback ordering for missing glyphs; [#c9879b8](https://github.com/NuvioMedia/nuvio-libass/commit/c9879b843c76b14c353e0d75d239ea50ef31d468) fixes native library load ordering for frame timestamps.
- These upstream changes were not transplanted into app code or represented as already included in the AAR. Updating the binary requires rebuilding the library and validating ABI/native packaging, which was not authorised in this task.

Verification boundary:
- Added tests were not run. No Gradle build, tests, CI, benchmark, AAR rebuild, or physical-device playback was started.
- Final remote source review and branch comparison were performed after the changes. The API-34 surface correction still needs visual validation on a real Android 14 device after a resize/orientation transition; the ASS reset needs validation during a source switch where the next player initially reports `VideoSize.UNKNOWN`.

## HDR fallback selection respects ambiguous color metadata and supported HDR alternatives — 23 November 2026

A follow-up review of the existing `DisplayAwareDefaultTrackSelector` found two edge cases in its same-TrackGroup HDR filtering.

### Do not classify every non-PQ/HLG format as SDR

The previous `isSdrFallbackFormat` treated any format that was not signalled as PQ, HLG, or Dolby Vision as SDR. That is too broad: Media3's `ColorInfo.isTransferHdr` only recognises ST2084 and HLG, so an unset transfer characteristic is not proof of SDR. A format can carry BT.2020 and 10-bit metadata while its transfer characteristic is unknown; treating it as SDR could cause a supported HDR alternative to mask that ambiguous format.

Changed:
- Use Media3's `ColorInfo.isEquivalentToAssumedSdrDefault` as the standard SDR/default-metadata check.
- Continue recognising explicit SDR, gamma 2.2, and sRGB transfer characteristics as SDR when HDR static metadata is absent, including explicitly SDR BT.2020/10-bit variants.
- Keep Dolby Vision codec signalling out of the SDR classification, including fallback-MIME representations.
- Leave genuinely ambiguous wide-gamut/high-bit-depth metadata unclassified as an SDR fallback rather than guessing.

### Mask unsupported HDR when another supported HDR alternative exists

The previous HDR mask required an SDR fallback. In an HDR-only TrackGroup containing HDR10 and HLG, an HDR10-capable display could therefore leave unsupported HLG eligible even though the same group contained a renderer-supported HDR10 alternative.

Changed:
- Mask an unsupported HDR format when either a supported SDR fallback or another renderer-supported HDR format that the display can present exists in the same TrackGroup.
- Keep HDR-only content selectable when there is no supported SDR or HDR alternative.
- Preserve the same-TrackGroup boundary; unrelated groups may represent different feeds or camera angles and are not treated as interchangeable.

Regression coverage authored:
- Ambiguous BT.2020/10-bit color metadata with an unset transfer is not treated as SDR.
- Unset ColorInfo remains eligible for Media3's assumed-SDR default, and explicit gamma 2.2 is recognised as SDR.
- Unsupported HLG is masked when supported HDR10 is available without an SDR variant.
- Unsupported HDR remains selectable when no supported alternative exists.

Evidence:
- Context7 documentation for AndroidX Media3 was consulted, and the exact `ColorInfo.java` source from the pinned `1.12.0-beta01` tag was inspected. Media3 documents `isTransferHdr` as checking only HLG/ST2084 and exposes `isEquivalentToAssumedSdrDefault` to distinguish standard SDR/default metadata from ambiguous color information.
- AndroidX Media3 [PR #3461](https://github.com/androidx/media/pull/3461) remains an open upstream proposal for broader HDR ranking, adaptive-group separation, and display-change reselection. This change does not claim to implement that full proposal.
- The official NuvioTV 1.2.0-beta.3 release notes mention ExoPlayer back-buffer clamping and low-RAM Dolby Vision Profile 7 runtime overrides. The linked upstream low-RAM investigation concerns specific 1 GB MediaTek Android TVs and a largeHeap misclassification. Those TV-specific memory changes were not copied into this mobile-focused branch without equivalent phone/tablet evidence.
- Community reports in [NewPipe #5329](https://github.com/TeamNewPipe/NewPipe/issues/5329) and [Stremio #1112](https://github.com/Stremio/stremio-features/issues/1112) independently confirm that refresh-rate matching and display cadence are visible playback concerns; Nuvio already has its own Media3/system-preference frame-rate path, so no duplicate refresh-rate controller was added.

Verification boundary:
- Regression tests were authored first and the implementation was reviewed against the exact pinned Media3 source, but tests were not run. No Gradle compilation, tests, build, CI, benchmark, or device playback was started, per the user's instruction.
- Remote source review and branch comparison are required after this documentation update. HDR selection still needs authorised HLS playback validation on HDR10-only, HLG-capable, and SDR-only displays, including an HDR-only group with mixed transfer types.

## Optional display-relative SRT/WebVTT subtitles for cinematic aspect ratios — 23 November 2026

A review of the current Compose subtitle path found that Nuvio already renders styled text cues in a Compose overlay that is a sibling of the Media3 `PlayerView`. That means it can use the full player viewport without moving or modifying Media3's internal `SubtitleView`. The existing overlay nevertheless positioned every default-bottom cue relative to the fitted video bounds and sized its text from the fitted video height. For cinematic sources (for example 2.35:1/2.39:1 on a 16:9 viewport), this kept plain captions above the lower black bar and made them smaller than captions on 16:9 sources.

Changed:

- Added an opt-in `placeUnpositionedTextInLetterbox` appearance preference. It defaults to false, is stored in the existing versioned subtitle-device preference payload, and legacy appearance/device records decode to false without a migration or version bump.
- Exposed the control only when the active Android engine advertises the new `supportsLetterboxTextSubtitles` capability. The ExoPlayer controller advertises it; libmpv and iOS keep the default false, so this does not silently change their subtitle paths.
- Enabled the Compose styled overlay when the preference is enabled, even if the user has not selected another custom appearance option.
- Limited display-relative routing to unpositioned text cues from Media3 SubRip, WebVTT, and MP4 WebVTT tracks. A cue must have unset line and position and no vertical writing mode. Explicitly positioned cues remain video-relative; ASS/SSA, bitmap PGS/VobSub/DVB cues and unsupported MIME types remain on their native renderers.
- Scaled eligible plain-text cue typography and outline geometry against the full player viewport rather than the fitted video height. This removes the aspect-ratio-dependent font-size drop for cinematic video and remains consistent in Fit, Fill, and Zoom.
- Moved the default bottom cue to the display bottom only when its complete measured height and bottom inset fit within the available lower letterbox. If the bar is too short, it falls back to the original video-relative bottom position rather than straddling the picture and black bar. When there is no lower bar (including full-screen Fill/Zoom), it uses the display bottom, which coincides with the visible video edge.
- Used the display width as the horizontal layout reference for eligible cues, so wide/cropped Zoom content does not pull the caption off the visible viewport.
- Preserved embedded foreground, background, bold, italic and underline text spans in the Compose overlay; the background-span path now has regression coverage.
- Applied the same MIME gating to embedded tracks and the external sidecar subtitle controller. The preference is re-evaluated when style changes while a cue remains visible.
- When the preference is enabled, bypassed the existing external-WebVTT line-normalization step so explicitly positioned VTT cues are not converted into apparently unpositioned cues before classification. With the preference off, the previous normalization behaviour is unchanged. The MIME/normalization gate also prevents a cue normalized before a live preference change from being reclassified as display-relative on refresh.

Regression coverage authored:

- Added 12 new regression test cases across four existing test files; none were executed in this cycle.
- Default-off behaviour, Compose-overlay activation, reset behaviour, legacy JSON decoding, and device-preference round-tripping.
- Display-bottom placement when the full cue fits, fallback when the letterbox is too short, full-frame/Zoom placement, and invalid/offscreen inset handling.
- Distinct layout grouping for video-relative versus display-relative cues.
- SRT/WebVTT/MP4 WebVTT MIME gating; unpositioned versus explicitly positioned cues; unsupported-format native fallback; preservation of explicit WebVTT line positions; live style changes; and preservation of embedded background spans.

Research and design constraints:

- AndroidX Media3 [issue #2977](https://github.com/androidx/media/issues/2977) describes the same visible issue: unset-position captions become too small on cinematic aspect ratios because `PlayerView` draws them in the video frame. Media3 maintainer feedback explicitly warns that many subtitle formats position text relative to the picture (for example translations of on-screen signs) and that splitting a line across bright picture content and black bars can reduce readability. This implementation therefore requires an explicit user opt-in, moves only cues with unset position, and uses the lower bar only if the whole caption fits.
- The maintainer of [Just (Video) Player](https://github.com/moneytoo/Player) described moving `SubtitleView` outside the video area for plaintext subtitles, while noting legacy PGS behaviour differs. Nuvio already has a full-viewport Compose overlay, so this change uses that existing layer instead of patching Media3 internals or moving its native bitmap/ASS subtitle view.
- Jellyfin Android TV [PR #4816](https://github.com/jellyfin/jellyfin-androidtv/pull/4816) and [PR #4825](https://github.com/jellyfin/jellyfin-androidtv/pull/4825) document user-visible font-size/position problems and real-world validation. PR #4816 was later abandoned after maintainers raised concerns about modifying Media3 internals and reports exposed edge cases with non-standard resolutions. Its approach was not copied.
- The [Emby community request](https://emby.media/community/topic/149019-allow-text-subtitles-in-the-black-bar-below-video-on-android-tv/) from August 2026 independently confirms demand for an opt-in black-bar placement setting.
- Context7 was consulted for the pinned Compose Multiplatform `1.13.0-beta01` line and Media3 cue API. The indexed Compose docs showed the shared `BoxWithConstraints`/`Layout` measure-and-place API used here; Media3's `Cue` contract confirms the unset-position, line, vertical and bitmap fields used for safe classification.

Verification boundary:

- Tests were added but not run. No Gradle compilation, tests, build, CI, benchmark, or device playback was started, as requested.
- Remote source review confirms the overlay is a sibling of the full-size `AndroidView`/Media3 `PlayerView`, the setting is only exposed by the ExoPlayer controller, and native/explicit subtitle routes remain intact.
- Device validation is still required for SRT and WebVTT on 16:9, 2.35:1, portrait, Fit, Fill and Zoom content; include a bright scene near the lower picture edge and a letterbox too short to fit the full caption. No claim of measured visual improvement is made before that validation.


## Seek-preview precision and memory bounds — 23 November 2026

A source-level review of the existing seek-preview pipeline found two concrete issues in the fallback path and retained thumbnail caches.

### Changes

- Reduced the duration-derived fallback frame bucket ceiling from 5,000 ms to 2,000 ms while preserving the existing 1,000 ms minimum. On long titles this halves the worst-case time quantization, so the fallback preview is less likely to show a frame several seconds away from the seek target.
- Bounded fallback cached-frame reuse to 2,000 ms from the requested bucket. When no nearby cached frame exists, the overlay returns to its existing loading state instead of retaining an unrelated old frame while the new request is decoded.
- Added a shared insertion-order cache trimmer for both the native thumbnail feed cache and the ExoPlayer-decoded frame cache. Both retain the existing 100-entry ceiling and now also use a 24 MiB estimated RGBA bitmap budget. The oldest entries are evicted first; an individual frame larger than the budget is not retained.
- Kept the native thumbnail feed, custom ExoFrameGrabber, HTTP request headers, GL readback path, MPV playback, iOS, HDR playback output, decoder selection, and player buffering unchanged.
- Added regression-test source for bucket quantization, stale-frame distance, endpoint clamping at negative/Long.MAX positions, LRU entry/byte eviction, oversized images, invalid accounting inputs, saturated byte totals, and Long-range timestamp distance.

### Research and rationale

- Context7 was used for the pinned AndroidX Media3 1.12.0-beta01 API surface and Kotlin collection iterator semantics. The official [Media3 FrameExtractor guide](https://developer.android.com/media/media3/inspector/extract-frames) confirms the modern API, but it is not substituted in this change: its documented default prefers software decoding, its API is Unstable, and its reference warns about color inaccuracies and differences between HLG bitmaps and SurfaceView output. A FrameExtractor migration needs a separate source-header parity review and real-device validation.
- The current code already coalesces pending thumbnail requests, caches decoded frames, uses a native thumbnail feed where available, and releases the fallback connection after idle. Replacing that pipeline wholesale would duplicate existing work and introduce risk.
- The 24 MiB cap is a deterministic cache-retention policy based on the decoded bitmap's estimated RGBA storage (width × height × 4). It is not a claim about total heap/GPU allocation.

### Verification boundary

- Regression tests were authored but not executed because Gradle test execution/compilation was not authorized under the no-build/no-CI constraint. The TDD RED result and GREEN result therefore remain unverified.
- No Gradle tasks, compilation, build, CI, benchmark, APK/AAB generation, or physical-device playback was started.
- Remote source review and branch-head verification are recorded with this change. Device validation is still required to compare preview accuracy on short and feature-length sources, verify memory pressure during repeated scrubbing, and check native-feed fallback behavior.

## Android AV1 film-grain processing follows renderer capability — 23 November 2026

The Android libmpv initializer forced `vd-lavc-film-grain=cpu` for every video output. That workaround was originally appropriate for older libplacebo builds: the GPU film-grain shader had an OpenGL ES vertical-flip defect on some Android targets when video was presented at 1:1 scale. It is no longer appropriate for the current bundled native library.

### Verified dependency evidence

- The repository pins `io.github.abdallahmehiz:mpv-android-lib:0.2.1`.
- I inspected the upstream `0.2.1` release build workflow and its completed build-job log (13 November 2026). The actual Android artifact build reports **libplacebo 7.392.0**, not an assumed version inferred from a release date: https://github.com/abdallahmehiz/mpv-android/actions/runs/43492969458/job/132154520894
- The upstream libplacebo 7.387.0 release includes the fix for AV1 film-grain vertical flipping on flipped render targets. The artifact's 7.392.0 is newer: https://github.com/haasn/libplacebo/releases/tag/v7.387.0
- mpv's current option documentation says `vd-lavc-film-grain=auto` selects GPU synthesis only when the active video output advertises film-grain support; otherwise it retains CPU synthesis. Only `gpu-next` currently advertises that capability. The same documentation says GPU synthesis can reduce frame copies when hardware decoding is active: https://github.com/mpv-player/mpv/blob/master/DOCS/man/options.rst
- The earlier Android OpenGL ES issue is documented in mpv #14651; it was fixed upstream in libplacebo 7.387.0: https://github.com/mpv-player/mpv/issues/14651
- The current 4K AV1 Android issue #1320 still reports device-specific stutter even across multiple renderers and hardware-decoder modes. This change does not claim to solve every 4K AV1 performance problem: https://github.com/mpv-android/mpv-android/issues/1320

### Changes

- Added a renderer-aware film-grain policy: `gpu-next` uses mpv's capability-aware `auto` mode; the legacy `gpu` renderer remains explicitly on CPU synthesis.
- Replaced the unconditional CPU override in the Android libmpv initializer with that policy.
- Added the selected film-grain mode to the existing MPV initialization diagnostic and route option-setting failures through the existing MPV error logger.
- Added common regression tests for both renderer paths.
- Did not upgrade the native dependency: the existing 0.2.1 artifact is already verified to bundle libplacebo 7.392.0, so a dependency bump is unnecessary for this fix.
- Left the ExoPlayer path, decoder selection, scaling filters, debanding, HDR routing, video output selection, iOS, and playback buffering unchanged.

### Expected user-visible effect and limits

For AV1 sources carrying film-grain metadata on the Android libmpv `gpu-next` path, grain synthesis can now run in the GPU renderer instead of always consuming CPU decode resources. On hardware-decoded streams, mpv documents that this can also avoid extra frame copies. The actual frame-time/CPU improvement depends on the device, codec path and source; no percentage or frame-drop reduction is claimed without a device benchmark. The legacy `gpu` output retains CPU grain synthesis to avoid requesting an unsupported GPU feature.

### Verification boundary

- Added two regression tests; they were not executed because no Gradle tasks, compilation, tests, builds or CI were authorized.
- Re-fetched the changed production and test sources from the remote branch for static review. The historical upstream build log was inspected read-only; no upstream or project build was triggered.
- Runtime validation is still required with AV1 grain/no-grain clips at 1:1 and scaled sizes on Android OpenGL ES devices, using both GPU Next and legacy GPU output. Compare dropped frames, CPU use, visual grain orientation and decoder path before calling this measured improvement.



## Android libmpv native refresh for current GPU-next frame handling — 24 November 2026

### Verified current state and source freshness

- The previous branch pinned `io.github.abdallahmehiz:mpv-android-lib:0.2.1`. Maven Central published **0.2.2 on 22 November 2026**, and its Android AAR is present as `mpv-android-lib-android-0.2.2.aar` (81,322,147 bytes). The Gradle module metadata resolves the Android variant through the existing root dependency coordinate; no coordinate or source API migration is required.
- Upstream tag `v0.2.2` points to commit `ad0cee3dc001960086d089d9c5b2ccc9902b8339`. Its upstream GitHub Actions run **45005493369** completed successfully for armv7l, arm64, x86 and x86_64 on 22 November: https://github.com/abdallahmehiz/mpv-android/actions/runs/45005493369
- The exact v0.2.1 → v0.2.2 source comparison contains four changed files: the build dependency downloader, two native patches, and the library build configuration. The patches add Vulkan 1.1 function loading through `vkGetInstanceProcAddr` and include `estimated-frame-number` in `MPV_EVENT_TICK` observed properties. The public Kotlin `MPV` interface is unchanged.
- The v0.2.2 build script clones upstream mpv and libplacebo at their then-current default-branch heads (rather than pinning a release tag); FFmpeg is pinned to n9.0.2 in its CI build configuration. The 22 November successful build is newer than the 13 November v0.2.1 artifact build. **The exact mpv/libplacebo commit IDs and resulting libplacebo version for the 0.2.2 AAR were not available in the inspected build metadata, so no exact bundled native version is claimed.**
- Upstream mpv 0.42.0 was released on 5 November 2026 and includes GPU-next fixes for upload synchronization and retaining hardware-decoded frames while the render queue holds them, plus deriving hardware-decoder surface-pool size from video-output requirements: https://github.com/mpv-player/mpv/releases/tag/v0.42.0
- The latest 4K AV1 Android report found in this investigation is mpv-android issue #1320 (opened 31 August, last updated 9 September 2026). Its maintainer identified OpenGL rendering/memory-bandwidth overhead at 4K and GPU-next hardware-decoder inefficiency as contributing factors. This report predates mpv 0.42.0 and the v0.2.2 build; it is useful problem evidence, **not proof that the problem remains or is fixed in the refreshed artifact**: https://github.com/mpv-android/mpv-android/issues/1320

### Changes

- Updated the version catalog from `mpv-android-lib:0.2.1` to the published `0.2.2` Android library.
- Kept Nuvio's existing `vo=gpu-next` / `vo=gpu` selection, `hwdec=auto` policy, SurfaceView lifecycle, render profiles, scaling filters, HDR handling, subtitles and playback buffering unchanged.
- Did not force `mediacodec_embed`: mpv documents that this output omits important features including subtitle/OSD rendering and video filters, so it is not a safe replacement for Nuvio's current player pipeline.
- Did not apply desktop-only zero-copy, D3D11, or HDR peak-detection tuning to Android. Those settings are not evidence-backed for this Android build.
- The new native library contains an estimated-frame-number tick-property patch, but Nuvio does not currently consume that event; no new telemetry or user-facing diagnostic is claimed in this change.

### Expected effect and limits

The dependency refresh brings the app onto a newer upstream mpv/libplacebo snapshot, including the released GPU-next hardware-frame queue and upload-synchronization fixes. This is a concrete native-stack improvement relevant to GPU-next playback, but **no 4K AV1 frame-drop or frame-time improvement is claimed without same-device playback measurements**. Device/SoC-specific MediaCodec and memory-bandwidth limits can remain.

### Verification boundary

- Confirmed the 0.2.2 Maven Central Android variant, artifact size and Gradle metadata; inspected the upstream v0.2.1 → v0.2.2 diff, native build scripts, and the successful four-ABI upstream build run.
- Updated the dependency pin and re-fetched the changed version catalog and this note from the remote branch for static review.
- No Gradle task, dependency resolution, compilation, test, build, CI, benchmark, APK/AAB generation or physical-device playback was started, in accordance with the no-build/no-CI authorization boundary.
- Required before claiming a measured playback win: compare 4K AV1 SDR and HDR clips on the same Android devices and display mode, record decoder/output dropped frames and render timing, and compare the prior 0.2.1 artifact with 0.2.2. Also verify audio/video sync, subtitle timing, seek/resume and non-AV1 playback.


## Android playback cadence matching and render diagnostics — 24 November 2026

### Fresh upstream and community evidence

- Android's current frame-rate guidance recommends setting the actual fixed source cadence with `FRAME_RATE_COMPATIBILITY_FIXED_SOURCE`; non-seamless `CHANGE_FRAME_RATE_ALWAYS` is intended for long-running video only when the user opts into Match content frame rate. The system should be returned to its default choice by requesting 0 fps when the video surface is paused or no longer showing video: https://developer.android.com/media/optimize/performance/frame-rate
- API support matters: `SurfaceControl.Transaction.setFrameRate(SurfaceControl, float, int)` is available from API 30 and is seamless-only; the four-argument overload with an explicit `CHANGE_FRAME_RATE_ALWAYS` strategy is available from API 31. The implementation uses the 3-argument overload on Android 11/API 30 and the strategy-aware overload on Android 12/API 31+.
- Current mpv property documentation exposes `current-tracks/video/demux-fps` as the selected track's demuxer-reported frame rate, but warns that demuxer frame-rate metadata is not always accurate. The implementation does not guess a cadence from `estimated-vf-fps` or rounded values when this property is missing/invalid; it clears the hint instead: https://github.com/mpv-player/mpv/blob/master/DOCS/man/input.rst
- Media3 1.12.0-beta01 (already pinned by Nuvio; published 11 November 2026) contains Dolby Vision backward-compatible base-layer decoder fallback. Current upstream source maps compatible Dolby Vision profiles to HEVC, AVC or AV1 base-layer decoders when a Dolby Vision decoder/display path is unavailable: https://developer.android.com/jetpack/androidx/releases/media3 and https://github.com/androidx/media/blob/release/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/mediacodec/MediaCodecUtil.java
- A recent real-world Android TV report, Stremio issue #2899 (opened 27 October and updated 11 November 2026), describes NVIDIA Shield frame-rate matching failing to switch 23.976 fps content from 59.94 Hz and HDR10 appearing dim until the display mode changes. It reports Vimu switching successfully and a local preferred-display-mode patch restoring HDR. This is a device/display-stack warning, not proof that every app or SurfaceControl path has the same defect: https://github.com/Stremio/stremio-bugs/issues/2899
- Plezy issue #2302 (opened 9 September, updated 5 November 2026) contains first-hand reports of Android TV 4K HEVC stutter, HDR signalling and audio/video sync symptoms; the discussion shows display-resolution switching and GPU effects can interact with HDR and performance. It is not used as a blanket configuration recommendation: https://github.com/edde746/plezy/issues/2302
- mpv-android issue #1320 (31 August–9 September 2026; older than the last-30-day window) reports 4K AV1 frame drops on a MediaTek 8450/Android 16 device. The maintainer identified rendering/memory-bandwidth overhead and GPU-next hardware-frame handling as factors. The report predates the newer 0.2.2 native artifact and is not evidence that the issue persists or is solved: https://github.com/mpv-android/mpv-android/issues/1320
- Targeted Reddit/forum searches did not surface a newer first-hand report with enough technical detail to justify a separate code change. The actionable community evidence above comes from dated GitHub issue discussions and was cross-checked against official Android/mpv/Media3 source.

### Changes

- Added system-aware display frame-rate hints to the Android libmpv SurfaceControl video layer. The selected video's `current-tracks/video/demux-fps` is multiplied by the current playback speed, matching the existing ExoPlayer cadence calculation.
- Respects Android's Match content frame rate preference: Never clears the hint; seamless/default preferences use seamless-only matching; Always uses a non-seamless switch only for live playback or VOD of at least five minutes. Short clips never request a non-seamless display transition.
- Clears the MPV layer's requested rate while paused or at end-of-file, when frame-rate metadata is invalid/missing, and when the player view is released. Requests are cached to avoid repeating identical SurfaceControl transactions. The request is re-applied after surface recreation, file load and video-track changes.
- Added policy regression-test source for 23.976 fps at non-1x speed, long VOD Always, live Always, short-clip seamless-only behavior, Never/pause clearing and invalid/overflowed metadata.
- Added MPV rendering telemetry to the existing Playback Info panel when the native output exposes it: decoder drops, output drops, delayed and mistimed frames, estimated frame number, A/V sync difference, display refresh and presentation delay. Unavailable values remain hidden; estimates are labelled as estimates.
- Exposed ExoPlayer's existing AnalyticsListener dropped-video-frame total in the same Playback Info panel and invalidated its media-info cache when the count changes, so the displayed number does not remain stale.
- Added regression tests for Media3's Dolby Vision Profile 7 HEVC fallback capability: the custom display-aware selector treats a fallback-MIME decoder as an HDR10 base-layer path rather than incorrectly requiring Dolby Vision display support, while a primary Dolby Vision decoder still requires Dolby Vision display support.
- Kept HDR mode selection, decoder priorities, `hwdec=auto`, `vo=gpu-next`/legacy GPU selection, scaling filters, tone mapping, subtitle renderers and buffering policies unchanged. No speculative decoder override, interpolation, sharpening or tone-mapping preset was added.

### Native dependency audit: 0.2.2

- Re-inspected the exact upstream v0.2.2 dependency scripts rather than assuming the AAR's contents from its version number. The source pins Mbed TLS 3.6.7, curl 8.23.0, nghttp2 1.70.0, libxml2 2.15.4 and FFmpeg n9.0.2 for CI.
- Mbed TLS's upstream build script explicitly sets `MBEDTLS_PLATFORM_DEV_RANDOM="/dev/urandom"`, with a source comment explaining that Mbed TLS 3.6.6 changed the default to potentially blocking `/dev/random`. This confirms the relevant Android entropy-blocking workaround is already included in the v0.2.2 native build; Nuvio does not need a duplicate patch.
- The dependency script shallow-clones mpv and libplacebo default branches rather than recording immutable commit IDs in the published artifact metadata. The artifact is a newer snapshot, but the exact bundled mpv/libplacebo commit SHAs were not verified from the AAR; do not claim exact upstream versions or reproducible native source revisions without an upstream build manifest.

### Verification boundary and known limits

- Re-fetched the changed Android surface, MPV engine, ExoPlayer snapshot/cache, Playback Info UI, frame-rate policy tests and Dolby Vision selector tests from the remote branch for static review.
- Regression tests were authored but not executed. No Gradle task, dependency resolution, compilation, test, build, CI, benchmark, APK/AAB generation or physical-device playback was started.
- Runtime validation is still required on API 30, API 31+ phones and Android TV devices, including NVIDIA Shield: verify seamless and Always preference behavior, no refresh switch for short clips, pause/resume/surface recreation clearing, 23.976/24/25/29.97/50/59.94 fps, speed changes, live streams and HDR10 signalling before calling cadence matching verified.
- `demux-fps` is source metadata and can be inaccurate. The hint is a display request, not proof of actual display mode or rendered cadence. The new diagnostics expose frame drops and timing so device tests can confirm whether the display actually improved.
- The Shield report indicates that Surface frame-rate hints may not fix every vendor-specific HDR/display-mode defect. Do not add a preferred-display-mode override without device-specific evidence; it can change resolution and HDR mode in ways that regress other displays.


### Additional upstream changes checked after the 0.2.2 build

- The current libplacebo master head is `70c50593b8d6e7551ebc16ecfd4b48b2cdfd9200` (23 November 2026). It fixes unnecessary CPU mapping/invalidation of imported Vulkan DMA-BUF memory when host visibility was not requested. The upstream commit reports approximately 8 ms per 4K 10-bit frame on RK3588/Mali-G610/PanVK UMA devices: https://github.com/haasn/libplacebo/commit/70c50593b8d6e7551ebc16ecfd4b48b2cdfd9200
- This fix is **not in the 0.2.2 artifact**: the artifact's upstream build began 22 November at 09:01 UTC, before the libplacebo commit on 23 November. However, mpv's Android graphics-context selection deliberately prefers OpenGL over Vulkan, and the Android Vulkan support PR remains open with hardware-decoder interop limitations. Nuvio does not explicitly select Vulkan. Therefore this Vulkan-only allocator fix is recorded as a high-priority native refresh candidate for a future Vulkan-enabled build, but it is not a reason to force Vulkan or claim a current-path improvement: https://github.com/mpv-player/mpv/pull/15095 and https://github.com/mpv-android/mpv-android/pull/596
- mpv master also fixed `target-gamut=auto` parsing on 22 November (commit `c2a42f414fcb5f8a21c9cd9a311d65932a5ef0cc`). Nuvio does not set `target-gamut=auto` or another explicit target-gamut option, so this specific regression does not justify a Nuvio override. Do not add a speculative target-gamut value: https://github.com/mpv-player/mpv/commit/c2a42f414fcb5f8a21c9cd9a311d65932a5ef0cc
- The 22 November upstream mpv build started at 09:01:17 UTC, only 7 seconds after the mpv-android tag commit. Several GPU-next queue/reference-white changes landed around that time; the public AAR metadata does not identify the exact mpv checkout SHA. Their inclusion in 0.2.2 is therefore unverified.
- No mpv-android 0.2.3 artifact or later Maven Central version was published by the 24 November audit. Keep 0.2.2 pinned rather than referencing a nonexistent release. Revisit the native artifact once the upstream library publishes a build that includes the 23 November libplacebo fixes and exposes immutable dependency SHAs.


## Android video research follow-up: Dolby Vision decoder under-reporting and motion interpolation — 24 November 2026

### High-impact Dolby Vision regression found

- Just Player issue #761 (opened 10 November 2026) reports a reproducible Dolby Vision 8.1 regression on a Lenovo Tab P12 Pro (Snapdragon 870, Dolby Vision display): the device decoder advertises only FHD30 support for Dolby Vision Profile 8, despite decoding UHD successfully. Media3 1.12's Dolby Vision path uses `getDecoderInfosSoftMatchFilteredByFormatSupport`; this drops the under-reporting decoder, leaving the HEVC alternative and causing the display to enter HDR10 instead of Dolby Vision. The reporter tested a renderer override restoring Media3 1.11's functional-support ordering, which restored Dolby Vision on that device: https://github.com/moneytoo/Player/issues/761
- The pinned Nuvio dependency is `androidx-media3 = 1.12.0-beta01`. Its exact upstream `MediaCodecVideoRenderer.java` source confirms the Dolby Vision-specific filtered lookup. The matching public APIs are `MediaCodecUtil.getDecoderInfosSoftMatch`, `getDecoderInfosSortedByFormatSupport`, and the protected `MediaCodecVideoRenderer.getDecoderInfos` hook: https://github.com/androidx/media/blob/1.12.0-beta01/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/video/MediaCodecVideoRenderer.java and https://developer.android.com/reference/androidx/media3/exoplayer/mediacodec/MediaCodecUtil
- Nuvio's existing `DisplayAwareDefaultTrackSelector` handles display HDR filtering and the Profile 7 HEVC base-layer compatibility flag. It does not override the renderer's Dolby Vision decoder lookup, so it does not address this Profile 8.1 under-reporting case.
- This is a high-value candidate because the observed result is a real HDR mode downgrade on a Dolby Vision-capable display, not a theoretical quality tweak. A narrowly gated workaround would only use functional-support ordering for Dolby Vision formats when the active display explicitly reports Dolby Vision support; secure-decoder and tunneling requirements must be preserved.
- **Not integrated in this cycle.** Nuvio's current `SubtitleOffsetRenderersFactory` also carries decoder-priority, software-renderer insertion, AV1 scheduling, Dolby Vision Profile 7 mapping, tunneling, and video-effect behavior. Replacing its core MediaCodec renderer without preserving every existing factory option could regress already-supported playback. The custom renderer must retain the current Profile 7-to-HEVC behavior and MediaCodec adapter/scheduling configuration, then be validated with Profile 8.1 and Profile 7 streams on real Dolby Vision hardware. No build/test/device validation was authorized in this session.

### Dolby Vision Profile 7 work already covered upstream

- Media3 issue #3486 (October 2026) documented incorrect Profile 7 decoder selection on Dolby Vision displays without a Profile 7 decoder. The upstream fix landed in commits `70e94470587f19072e2ab572f9c7100337869187` and `23f30658c9cf978cd148006e1b274c7e7f06a8a7`; the reporter verified HDR10 base-layer output with correct colours on the affected Realtek TV: https://github.com/androidx/media/issues/3486
- Nuvio's existing Profile 7 fallback tests already cover the relevant HDR10-compatible base-layer path. Do not duplicate that work or replace the current tests with another generic DV7 patch.

### Motion interpolation: promising, not production-ready for this stack

- The newly surfaced `smoothmotion-android` project implements real-time frame interpolation through a Media3 video-effect pipeline and requires capable GLES hardware (the project documents GLES 3.2). Its own integration notes identify Media3-version coupling and video-size/aspect-ratio handling requirements: https://github.com/Ivorisnoob/smoothmotion-android
- The project was validated against Media3 1.11.0, while Nuvio is pinned to 1.12.0-beta01 and already composes anime shader effects, asynchronous libass effects, tunneling, custom video geometry and multiple playback render paths. It is not safe to add this as a dependency or silently enable interpolation without confirming API compatibility, effect ordering, HDR preservation, frame pacing, thermal/battery behavior, and fallback on devices below GLES 3.2.
- Treat interpolation as a separately gated feature candidate, not a default-on playback change. Required evidence is a real device matrix covering 24/30/60 fps sources, HDR and SDR, subtitles, seeking, playback-speed changes, PiP, tunneling, sustained thermals and battery draw. No interpolation code or dependency was added.

### Community player and native renderer audit

- The current mpvNova project contains active Android-player work and custom native subtitle/rendering changes: https://github.com/Laskco/mpvNova
- Those changes are not directly transplantable into Nuvio's `io.github.abdallahmehiz:mpv-android-lib:0.2.2` AAR. Changes to libass, mpv or libplacebo require a compatible native artifact/build, not just Kotlin option changes. The 0.2.2 artifact audit above remains authoritative; no later published Nuvio-compatible artifact was verified.
- The 23 November libplacebo DMA-BUF optimization remains Vulkan-specific, while Nuvio's current Android graphics-context selection prefers OpenGL and does not explicitly select Vulkan. Do not force Vulkan or claim the upstream 4K timing result applies to Nuvio's current path.
- Targeted Reddit/forum searches did not produce a newer first-hand technical report with reproducible steps and source-level remediation beyond the dated GitHub issues above. No speculative sharpening, frame interpolation, tone-mapping, or renderer preset was copied from social posts.

### Verification and next engineering gate

- This follow-up is a research/decision record only; no production code, dependency, or test source was changed in this section.
- The remote branch was inspected at `871583aa077008303385097182fe64b69f154ad1`. No build, Gradle task, test, CI, benchmark, APK/AAB generation or device playback was run.
- The next defensible code candidate is the narrowly display-gated Dolby Vision 8.1 functional-decoder fallback. Before implementation, preserve the existing Profile 7 mapping, secure/tunneled decoder handling, decoder priorities, software renderer ordering, and Media3 scheduling behavior; add a regression test first; then obtain authorization for local verification and Dolby Vision device playback.


### Dolby Vision 8.1 workaround implementation details — source verification, 24 November 2026

A second source pass resolved the renderer extension point and the important tunnelling caveat:

- In the exact pinned Media3 1.12.0-beta01 source, `MediaCodecVideoRenderer.getDecoderInfos(MediaCodecSelector, Format, boolean)` is a **protected overridable instance method** used by the codec initialization path. It delegates to a private static format-aware helper, so overriding the protected method changes the actual decoder candidates used at codec initialization; it does not replace Media3's static format-capability calculation.
- The Just Player #761 workaround is therefore not a `MediaCodecSelector` ordering tweak. It subclasses `MediaCodecVideoRenderer` and, only for Dolby Vision on a display advertising Dolby Vision, obtains candidates through `MediaCodecUtil.getDecoderInfosSoftMatch` and orders them with `getDecoderInfosSortedByFormatSupport`. This retains a decoder whose reported maximum level/resolution is wrong but whose functional format check succeeds. The issue reporter tested that exact approach on the affected Snapdragon 870 tablet.
- The issue's illustrative snippet passes `requiresTunnelingDecoder = false`. Nuvio exposes tunnelling playback, so copying that snippet literally would be incorrect. The renderer can read its active `RendererConfiguration` through inherited protected `getConfiguration()`; the implementation must pass `getConfiguration().tunneling` alongside the original `requiresSecureDecoder` value. This keeps secure and tunneled decoder requirements intact. That accessor is only valid after the renderer is enabled, which matches the protected decoder-initialization call path.
- Nuvio's `SubtitleOffsetRenderersFactory.buildVideoRenderers` already delegates to `super`, then inserts its software renderer according to extension priority. The compatible integration point is to replace only the generated platform `MediaCodecVideoRenderer` instance in the resulting list with the subclass, leaving VP9/AV1 extension renderers and the software renderer at their existing positions.
- The replacement must retain `getCodecAdapterFactory()`, the incoming `MediaCodecSelector`, `allowedVideoJoiningTimeMs`, `enableDecoderFallback`, event handler/listener and dropped-frame notification threshold. Media3's factory keeps its late-input-drop and early-scheduling values private; Nuvio does not set custom values for those in this factory, but the replacement must explicitly retain the exact 1.12.0-beta01 defaults or use a construction path that preserves them. The existing API-31+ duration-to-progress setting also needs to remain enabled exactly as it is today.
- The subclass's protected decoder lookup is called after renderer enablement, so using `getConfiguration().tunneling` is valid there. The static support calculation remains Media3's existing implementation and may still report `FORMAT_EXCEEDS_CAPABILITIES` for the under-reporting decoder; the real-world workaround relies on Media3 still considering the track and then using the subclass's corrected codec list at initialization. This must be tested against Nuvio's display-aware selector and track-selection parameters, not assumed from the Just Player report alone.
- A targeted search of the AndroidX Media repository and release source found no upstream fix for the specific 10 November 2026 issue by this audit. The issue remains open: https://github.com/moneytoo/Player/issues/761

**Implementation gate:** This is now a concrete, narrowly scoped renderer patch candidate, not a generic recommendation. Before production code is changed, add host tests for DV8.1 display-gated candidate selection, non-DV unchanged delegation, secure decoder preservation, tunnelling preservation, no-DV-display fallback, and renderer ordering/extension preservation. Then verify the regression on the reported class of under-reporting hardware and on a normal DV decoder. No code was changed here because the required host-test/build verification and device validation have not been authorized; do not ship an uncompiled renderer replacement.


## ExoPlayer renderer audit — Media3 1.12.0-beta01 (24 November 2026)

### Current branch facts

- Re-fetched `gradle/libs.versions.toml`: Nuvio pins `androidx-media3 = 1.12.0-beta01`; do not repeat the earlier 1.11 upgrade work or add a second Media3 dependency.
- Re-fetched `composeApp/src/androidMain/kotlin/com/nuvio/app/features/player/PlayerEngine.android.kt`. The Android ExoPlayer path already enables decoder fallback, preserves the app's software renderer ordering, applies the Media3 renderer duration-to-progress scheduling hook, and uses `DisplayAwareDefaultTrackSelector`.
- The custom `SubtitleOffsetRenderersFactory` is declared in `PlayerEngine.android.kt`, not a separate factory file. Its `buildVideoRenderers` currently delegates to `super` and inserts the software renderer at the configured priority position.
- `DisplayAwareDefaultTrackSelector` clones renderer capability arrays before display-HDR filtering and only masks formats when a supported alternative exists. Preserve this behavior and the existing Profile 7 HEVC base-layer handling.

### New, source-verified findings

1. **Dolby Vision 8.1 decoder capability under-reporting remains a concrete candidate.** Just Player issue #761 reports a Snapdragon 870 tablet whose Dolby Vision decoder advertises only FHD30 although it can decode UHD Profile 8.1. The current Media3 1.12.0-beta01 renderer source calls `getDecoderInfosSoftMatchFilteredByFormatSupport` for Dolby Vision. The issue reporter's workaround uses functional decoder support ordering on DV-capable displays. This is distinct from the Profile 7 fallback already covered by Nuvio.
2. **The workaround must be a renderer-level change, not a selector-only change.** The pinned Media3 source exposes protected `MediaCodecVideoRenderer.getDecoderInfos(MediaCodecSelector, Format, boolean)`; the renderer's internal Dolby Vision filtered lookup is separate from the public `MediaCodecSelector`. Changing the selector alone cannot reliably restore a codec filtered by the renderer's format-support path.
3. **A replacement renderer has a high preservation burden.** The exact 1.12.0-beta01 `DefaultRenderersFactory` creates its platform renderer with a codec adapter factory, selector, joining time, decoder fallback, event handler/listener, dropped-frame threshold, late-input-drop threshold and early-scheduling threshold. Nuvio also has tunneling, software-renderer ordering, video effects, and a duration-to-progress scheduling hook. A replacement that silently drops any of these is not acceptable.
4. **Dolby Vision DASH SDR fallback selection has a separate release-status issue.** Dolby's 21 September 2026 advisory describes Media3 selecting SDR instead of an available Dolby Vision representation when a DASH manifest contains both. The fix was reported merged to Media3 main through PR #3344, but the advisory says it was not yet in a public release at publication. Verify the exact 1.12.0-beta01 source/behavior before deciding whether Nuvio needs a workaround; do not assume the main-branch fix is in this beta.
5. **SurfaceView remains the correct HDR output baseline.** Android's current HDR guidance says TextureView can convert HDR to SDR with loss of detail on Android 13+, and recommends SurfaceView. Nuvio's ExoPlayer PlayerView uses its normal video surface; do not change the output type to TextureView for Compose convenience.
6. **Player pooling is not a safe default for Nuvio's current lifecycle.** Reddit's engineering write-up measured lower startup latency by retaining READY players and reusing them, but it also explains the need to stop/release when reassigning a player to different media to avoid stale frames. Nuvio rebuilds players for decoder-priority and video-effect changes and holds source-specific subtitle, audio-delay, Blu-ray, and diagnostics state. Any pool proposal must first define ownership and reset semantics for all of those resources; no pool was added.

### Decision and next implementation gate

- The Dolby Vision 8.1 case is the highest-value next code candidate because it can preserve the intended Dolby Vision output on affected hardware rather than silently downgrading to HDR10.
- Do not patch the renderer until its subclass can preserve every current factory option and the software renderer's ordering. In particular, retain codec adapter configuration, joining time, decoder fallback, secure and tunneled decoder requirements, early/late scheduling thresholds, event callbacks, and the duration-to-progress behavior. Also verify that renderer capabilities reported to `DisplayAwareDefaultTrackSelector` remain coherent with the corrected codec lookup.
- The current code already has decoder-priority rebuild fallback and dropped-frame diagnostics; avoid duplicating those systems. A separate decoder-failure blacklist/retry is only justified if telemetry shows failures that the existing priority rebuild does not recover.
- The DASH Dolby Vision SDR-selection advisory needs an exact source-level comparison against the pinned beta before any patch. Do not apply a global track-selection preference that could suppress valid SDR fallbacks on non-DV displays.
- This is a research and source-audit update only. No production code, dependency, or test source was changed in this pass. No Gradle task, test, build, CI, benchmark, APK/AAB generation, or device playback was run.


### Additional Media3 1.12.0-beta01 playback fixes verified — 24 November 2026

- Re-checked the official 1.12.0-beta01 release notes and upstream issue #3362. The release includes HLS recovery fixes for failed/cancelled media chunks: partially buffered samples are discarded or spliced correctly, load positions no longer fall back to stale seek positions, and retry behavior avoids repeatedly downloading the same excluded variant. These address real live-stream stalls, timestamp regressions and playback jumps reported against older Media3 versions. Nuvio already consumes these fixes through its pinned 1.12.0-beta01 dependency; do not add a parallel retry/rewind workaround without a reproduction on this version.
- The same beta enables `setLoadOnlySelectedTracks(true)` by default for `ProgressiveMediaSource` and `DefaultMediaSourceFactory`. The optimization intentionally filters unselected video/image tracks while retaining audio and text tracks for seamless switching. Nuvio constructs `DefaultMediaSourceFactory` for its normal ExoPlayer path, so an explicit duplicate flag is not a meaningful code improvement. Revisit only if a custom media-source path bypasses the default or a measured memory regression appears.
- Media3 1.12.0-beta01 also fixes an adaptive HLS seek failure when seeking to the start of a buffered segment after a variant switch, and fixes HLS Content Steering pathway-switch playback issues. These are upstream-covered; no local patch is warranted absent a current-version reproduction.
- The 1.12.0-beta01 release notes additionally fix pre-warming renderers during period transitions and track reselections. This matters to any future playlist/preload integration, but Nuvio's current Android path builds individual sources and does not currently establish a verified multi-item preload pipeline. Do not bolt on `DefaultPreloadManager` until the actual next-episode/playlist ownership and lifecycle are mapped.
- Source: official [Media3 release notes](https://developer.android.com/jetpack/androidx/releases/media3), upstream [HLS partial-load recovery issue #3362](https://github.com/androidx/media/issues/3362), and [Media3 1.12.0-beta01 release](https://github.com/androidx/media/releases/tag/1.12.0-beta01).
- Implementation decision: these are upstream improvements already present in the dependency, not new Nuvio code. Keep the Dolby Vision 8.1 renderer workaround as the next concrete renderer-level candidate; its preservation requirements and validation gate remain unchanged.


### ExoPlayer callback responsiveness — 24 November 2026

- Removed suspend resource lookup from the ExoPlayer error callback's synchronous path. `PlaybackException.toDisplayMessage()` now runs in the existing Compose coroutine scope; a newer error cancels the prior message job, and disposing the player effect cancels any pending message lookup. This prevents localized error rendering from blocking ExoPlayer's application looper during a failure.
- Moved the Blu-ray-extra failure toast's suspend string lookup into the same coroutine scope instead of using `runBlocking` in the player callback. Playback recovery decisions, decoder-priority fallback, source probing and stall-resume behavior are unchanged.
- This is a responsiveness fix for failure handling, not a claim that normal playback startup or steady-state frame throughput has changed. It requires compilation and playback-error regression verification before release; no build or test was run in this pass.
- Follow-up source review: upstream Media3 issue [#3572](https://github.com/androidx/media/issues/3572) reports an API 30 Shield TV H.264 MBAFF MPEG-TS repeat freeze, and issue [#3556](https://github.com/androidx/media/issues/3556) reports DASH-LL availability-time-offset bandwidth-estimation distortion. Neither currently provides a safe general Nuvio-side workaround for all streams/devices; do not add broad retry, track-selection or decoder overrides without a reproduction on Nuvio's pinned 1.12.0-beta01.


### Media3 1.12 renderer-aware scheduling flag — 24 November 2026

- The branch pins `androidx-media3 = 1.12.0-beta01`. In that exact tag, `DefaultRenderersFactory.setEnableMediaCodecVideoRendererDurationToProgressUs` is no longer present; the previous call in `PlayerEngine.android.kt` targeted the 1.10/1.11 API and did not match the pinned beta's public source.
- Media3 1.12 moved this behavior to the process-wide `androidx.media3.common.Flags` registry. `Flags.FLAG_VIDEO_RENDERER_DURATION_TO_PROGRESS` defaults to false and must be enabled before creating Media3 components. `FLAG_DYNAMIC_SCHEDULING` is statically enabled by default.
- Nuvio now enables the video renderer duration-to-progress flag in `NuvioApplication.onCreate`, before constructing any player or renderer, and removes the stale factory setter/SDK gate. The optimization is effective with asynchronous MediaCodec output; it does not change decoder selection, buffers, playback speed, or output surface.
- This is intended to align ExoPlayer work scheduling with the next renderable video output, reducing unnecessary CPU wakeups while waiting for asynchronous codec frames. It is not a claim of improved frame rate or startup time; power and scheduling impact still needs device measurement.
- Updated the existing `PlaybackVideoSchedulingTest` to assert the Media3 1.12 flag is enabled. The test was added but not run because Gradle/test execution has not been authorized.
- Sources: [Media3 1.12.0-beta01 release notes](https://developer.android.com/jetpack/androidx/releases/media3), [Media3 Flags API](https://developer.android.com/reference/androidx/media3/common/Flags), [Media3 1.12.0-beta01 renderer source](https://github.com/androidx/media/blob/1.12.0-beta01/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/video/MediaCodecVideoRenderer.java).


### 24-hour playback change audit — 24 November 2026

- Re-audited the live `main-build-testing` history and current Android player sources rather than relying on the earlier checkpoint. The branch had advanced beyond the prior reported head to `e48e1bff16204729353b0c75e2d9b6fa4c867c50`; the intervening changes include Android frame-rate matching for libmpv, ExoPlayer manual `Always` Surface requests, frame-pacing diagnostics, video-only diagnostics gating, API 30/31 SurfaceControl transaction handling, API 34 Compose SurfaceView synchronization, and the Media3 1.12 renderer scheduling flag.
- Reviewed the follow-up fix commits in the frame-rate/diagnostics sequence. The final source uses Android's exact `DisplayManager.MATCH_CONTENT_FRAMERATE_SEAMLESSS_ONLY` identifier (the triple-`S` spelling is the actual public API constant), uses the 3-argument `SurfaceControl.Transaction.setFrameRate` overload on API 30 and the 4-argument strategy overload on API 31+, stores the API-29+ SurfaceControl reference as `Any` to avoid eager resolution on older Android, and hides Exo output-drop metrics when no video format is selected. These earlier intermediate regressions are corrected in the current branch; do not reapply the single-`S` spelling or the chained-if transaction form.
- Verified the ExoPlayer speed-change callback updates the manual frame-rate controller, and MPV refreshes its Surface hint on pause/EOF, duration/speed changes, video track changes, and file-loaded events. The request is cleared for invalid FPS/speed, paused/ended playback and the user's Never preference. Existing host tests cover fractional cadence, playback-speed multiplication, short-VOD versus live behavior, and invalid/overflow metadata. Tests were inspected but not run.
- Confirmed the Android HDR guidance still supports the existing SurfaceView path: Android warns that TextureView may convert HDR to SDR on Android 13+ and recommends SurfaceView. Community reports of Dolby Vision judder are device/TV-firmware dependent; they do not justify global renderer or motion-processing changes.
- Freshly rechecked Just Player issue [#761](https://github.com/moneytoo/Player/issues/761): Media3 1.12 can filter a functional Dolby Vision decoder when its advertised level/resolution is too low, causing UHD Profile 8.1 to fall back to HEVC/HDR10 on an affected Snapdragon 870 tablet. This remains a concrete visible-quality issue, not a general fix for all DV streams. The proposed renderer override must preserve the active secure/tunneled decoder requirements and Media3's scheduling/factory settings. Replacing the renderer also changes the exact-class check used by Media3's optional renderer prewarming path. The pinned source confirms these integration constraints. At the time of this audit no renderer override had been pushed; the subsequent implementation and its validation boundary are recorded in the later Dolby Vision Profile 8.1 section below.
- Exa community/source review also found Jellyfin Android reports for DV Profile 5/7 black screens on devices without native DV decoders. The HEVC base-layer fallback can prevent black screen for compatible Profile 7/8 content, but is not true Dolby Vision output and must not be described as such. Nuvio's existing Profile 7 mapping and tests must remain intact.
- Context7 resolved the AndroidX Media3 and Compose Multiplatform libraries, but did not provide documentation for the exact 1.12.0-beta01 global Flags API. The exact tagged AndroidX source was therefore used as the authority: `Flags.FLAG_VIDEO_RENDERER_DURATION_TO_PROGRESS` is statically false by default and can be explicitly enabled through `Flags.enableFlag`; Nuvio now does so in `Application.onCreate` before player construction. The current host test opts into the relevant experimental APIs. No duplicate renderer setter or SDK gate should be reintroduced.
- A static scan found two remaining `runBlocking { getString(...) }` fallbacks for missing audio/subtitle track labels. One is in Exo audio-track extraction and can be reached through the synchronous controller API; the other runs on the libmpv worker. They are not in the ExoPlayer error callback anymore. Removing them without losing Compose-resource locale formatting requires changing the synchronous track-label data flow; no hard-coded English fallback was substituted in this audit.
- No additional production patch was justified by source evidence in this pass. In particular, no arbitrary buffering changes, renderer replacement, interpolation dependency, or decoder override was added. No Gradle task, build, test, benchmark, APK/AAB generation, CI, or device playback was run.

### HLS HDR rendition selection cross-check — 24 November 2026

- Revisited AndroidX Media3 issue [#3441](https://github.com/androidx/media/issues/3441), which reports HLS selecting an SDR HEVC rendition instead of a PQ rendition when both have the same advertised bandwidth. The issue's original report was against a Media3 main-branch commit; it must not be assumed to describe Nuvio's pinned dependency unchanged.
- Inspected the exact `1.12.0-beta01` `HlsPlaylistParser` source. It parses `VIDEO-RANGE=PQ` into `ColorInfo` with `COLOR_TRANSFER_ST2084`, and `VIDEO-RANGE=HLG` into `COLOR_TRANSFER_HLG`. The older claim that PQ is discarded is therefore not true for Nuvio's pinned beta.
- Inspected Nuvio's `DisplayAwareDefaultTrackSelector`: within a single HLS variant group, it masks the SDR alternative when a supported HDR alternative matches the display, and masks unsupported HDR when a supported SDR alternative exists. The selector's existing per-group policy is specifically relevant to the equal-bandwidth adaptive-selection failure in #3441; it also avoids treating a different group/camera/feed as an interchangeable fallback.
- Added a host regression that parses an actual two-variant HLS master manifest (PQ HEVC and SDR HEVC at equal bandwidth), verifies the parser's PQ transfer metadata, then checks the selector's fallback decision for both an HDR10 display and an SDR-only display. This protects the parser-to-selector behavior rather than only testing isolated helper functions.
- The pinned parser and selector already contain the production behavior; no duplicate parser rewrite, blanket HDR preference, or global bitrate preference was added. The new host test has **not** been run. No Gradle task, build, CI, benchmark, APK/AAB generation, or device playback was run.

### New Dolby Vision Profile 5 renderer research — 24 November 2026

- Reviewed the 19 November 2026 Yonto Player technical write-up describing Dolby Vision Profile 5 reconstruction on devices without a native Dolby Vision decoder. Its approach is a full alternate render pipeline: HEVC Main 10 decode, per-access-unit RPU extraction and CRC validation, decode/presentation timestamp association for B-frames, RPU state restoration after seeks, raw YUV sampling through `GL_EXT_YUV_target`, and GPU reconstruction/tone mapping using a 3D LUT.
- The article reports that Media3's `setVideoEffects` path is unsuitable for this particular reconstruction because the effect pipeline converts decoder output to RGB before the effect receives it; the IPT code values required by the RPU are already lost. This is not a shader that can safely be appended to Nuvio's current Anime/ASS effects list.
- The reported implementation also explicitly falls back when the GPU extension or Main 10 decoder is unavailable and outputs SDR rather than native HDR. Its author reports device-specific measurements, but those are not evidence for Nuvio's devices or current MPV/Media3 integration.
- Decision: keep this as a separate, opt-in renderer research project. Do not route all Profile 5 content through an unverified custom decoder, replace the current HDR SurfaceView path, or claim native Dolby Vision output from a software reconstruction. A viable Nuvio implementation would need a standalone renderer prototype, parser validation against Dolby test vectors, GPU capability gating, seek/flush lifecycle tests, and physical-device performance/colour validation.

### Next-episode media preloading — integration boundary confirmed — 24 November 2026

- Nuvio already has a next-episode source-preload path: it starts fetching the next episode's available streams before the next-episode card/auto-play threshold, then the auto-play selector can consume the cached stream state. This is source discovery/resolution, not decoded media or buffered segment preloading.
- Media3's `DefaultPreloadManager` requires a shared player/preload-manager construction path for the media source factory, bandwidth meter, load control, renderer factory, track-selector factory, and playback looper. It also hands a stateful preloaded `MediaSource` to the player and requires explicit removal/release of items.
- Nuvio's current player creates a source-specific data-source/extractor pipeline, a display-aware selector, a custom renderer factory, custom load control (including live and local-file variants), separate audio-source merging, Blu-ray media sources, and a one-item playback lifecycle. Next-episode source selection is asynchronous and may resolve to a downloaded file, a normal stream, a separate audio stream, or an addon/debrid URL with its own headers.
- Decision: do not bolt `DefaultPreloadManager` onto the current ExoPlayer builder or pre-buffer an arbitrary candidate stream. The next meaningful preload implementation must first preserve the selected stream's full source identity and all of its source-specific headers/audio/subtitle/DRM semantics, then hand off the exact prepared media source on the same playback looper. Until that lifecycle is designed, the existing source prefetch is the safe improvement; no competing network preload was added.
### LL-HLS recovery and device-specific decoder issue cross-check — 24 November 2026

- Investigated AndroidX Media3 issue [#3311](https://github.com/androidx/media/issues/3311), a real LL-HLS A/V-sync failure after playlist refresh removes partial chunks and replaces them with a full segment. The maintainer confirmed the root cause: after the buffer was discarded, the reload position could revert to the last seek point and replay old audio.
- Inspected the exact `1.12.0-beta01` `HlsSampleStreamWrapper` source. Its `discardUpstream()` now sets `pendingResetPositionUs` to `max(lastSeekPositionUs, firstRemovedChunk.startTimeUs)` when the queue is emptied, which is the forward-safe reset described by the maintainer. The affected path is therefore already corrected upstream in Nuvio's pinned beta; no local fork of HLS internals or extra timestamp correction was added.
- Also reviewed AndroidX issue [#3185](https://github.com/androidx/media/issues/3185), a Pixel 10-specific AVC decoder freeze during bitrate switches. The report says a firmware correction was merged by the platform team; the proposed renderer workaround can produce a black frame, and forcing software decode reduces quality. No app-wide codec restriction is justified by this device-specific report.
- These findings were added to the same playback engineering notes file. Neither issue is being presented as a new Nuvio production-code fix because the relevant correction is already in the pinned upstream source or is platform-firmware-specific.

### Dolby Vision Profile 8.1 decoder soft-match and synchronous track-label cleanup — 24 November 2026

#### Dolby Vision Profile 8.1

- Revisited Just Player issue [#761](https://github.com/moneytoo/Player/issues/761) and the exact AndroidX Media3 1.12.0-beta01 sources. The default MediaCodecVideoRenderer uses getDecoderInfosSoftMatchFilteredByFormatSupport for Dolby Vision. On some Dolby Vision-capable devices, the hardware decoder advertises a lower profile level or maximum resolution than it actually decodes. Media3 then filters that decoder out and may select the HEVC base-layer fallback, so a UHD Profile 8.1 file is output as HDR10 instead of Dolby Vision.
- Added a narrowly gated DolbyVisionSoftMatchVideoRenderer. It changes decoder ordering only for video/dolby-vision while the current default display explicitly reports Dolby Vision HDR capability. It uses MediaCodecUtil.getDecoderInfosSoftMatch and sorts by functional format support, matching the previously working Media3 1.11 ordering described in the issue.
- The replacement is applied only to the exact default MediaCodecVideoRenderer instance returned by DefaultRenderersFactory; it retains that renderer's position. The builder reuses the factory's current codec-adapter factory, passed codec selector, decoder-fallback setting, allowed joining time, event handler/listener and dropped-frame notification threshold. Builder scheduling defaults match the factory's defaults in the pinned 1.12.0-beta01 source. Secure-decoder requirements are passed through unchanged, and the active renderer configuration's tunneling requirement is preserved for decoder lookup. The software renderer is still inserted at its previous extension-mode position.
- The display capability check mirrors Media3's own default-display Dolby Vision check and is evaluated during decoder lookup rather than cached for the entire player lifetime. Non-Dolby-Vision formats, SDR/HDR10-only displays, API levels below 26, and missing display capability data continue through the original superclass lookup. No global codec blacklist, software-decoder preference, or forced Dolby Vision selection was introduced.
- The factory does not enable Media3's experimental secondary-renderer prewarming. If prewarming is enabled in a future change, its exact renderer-class/secondary-renderer integration must be revisited because this replacement is a subclass.
- Added DolbyVisionDecoderSelectionTest for the strict MIME/display gate and track-label fallback order. These tests were added but not executed. This is a targeted compatibility fix for devices that under-report Dolby Vision decoder capability; it is not a guarantee that every Dolby Vision profile or device will work. It still requires compilation and physical-device verification on a known affected Dolby Vision device before release.

#### Track-label callback responsiveness

- Removed the two remaining runBlocking { getString(...) } track-number fallbacks from the Android player source. They were reachable from synchronous ExoPlayer audio-track extraction and the libmpv track worker. Track labels now resolve synchronously from the existing localized Media3 track name, format label, language, codec, stable track ID, then a numeric ordinal as the final metadata-free fallback.
- Applied the same resolver to ExoPlayer subtitle labels, which previously allowed an empty DefaultTrackNameProvider result to reach the UI.
- This removes blocking coroutine/resource lookup from the track-list paths and prevents blank subtitle labels when the source has usable format metadata. It does not change track selection, language preference, forced-subtitle inference, or stream decoding. The final numeric-only fallback is intentionally language-neutral rather than a hard-coded English label.
- The source diff was re-fetched after the commits. No Gradle task, unit/host test, build, CI, benchmark, APK/AAB generation, or physical-device playback was run, per the authorization restriction.

#### Additional community and platform cross-check

- Jellyfin Android issue [#1810](https://github.com/jellyfin/jellyfin-android/issues/1810) reports Dolby Vision fallback on a realme GT 6T with a Snapdragon 7+ Gen 3, including Profile 8.1, and contrasts its internal Media3 path with Just Player. This supports treating decoder capability under-reporting as a real user-visible compatibility class, but does not prove the same root cause on every listed device/profile.
- Android's [Media3 surface guidance](https://developer.android.com/media/media3/ui/surface) continues to recommend SurfaceView for regular playback because it offers lower power use on many devices, more accurate frame timing, higher-quality HDR output, and secure output. Nuvio's existing PlayerView surface path was retained; no TextureView migration was made.
- The separate Dolby Vision + HDR10+ mixed-metadata issue remains unresolved by this change. No HEVC SEI/NAL rewriting was added; the open Media3 proposal and Kodi's opt-in metadata sanitizer require a separate, parser-backed compatibility design.



### Dolby Vision Profile 8 PQ track-selection capability alignment — 24 November 2026

- A second source-level pass found an integration gap in the existing soft-match renderer: Media3 1.12.0-beta01's protected MediaCodecVideoRenderer.getDecoderInfos override is used during codec initialization, but its supportsFormat implementation calls a private static decoder query. That query uses getDecoderInfosSoftMatchFilteredByFormatSupport, so it can still reject the under-reporting native Dolby Vision decoder before track selection.
- Nuvio's DisplayAwareDefaultTrackSelector intentionally treats FORMAT_EXCEEDS_CAPABILITIES as unsupported when deciding whether a display-compatible HDR rendition can be selected over an SDR alternative. Without matching renderer capability reporting, mixed HDR/SDR groups could therefore select SDR even though the runtime renderer would attempt the retained native DV decoder.
- Added a narrow supportsFormat override: only Dolby Vision MIME formats with a dvhe.08.* or dvh1.08.* codec string, PQ/ST 2084 transfer, and a default display that explicitly advertises Dolby Vision are eligible. The soft-match query must also return a native Dolby Vision codec (not merely an HEVC fallback), and secure-decoder requirements are preserved.
- The override promotes only FORMAT_UNSUPPORTED_SUBTYPE or FORMAT_EXCEEDS_CAPABILITIES to FORMAT_HANDLED. It preserves Media3's adaptive, tunnelling, hardware-acceleration and decoder-preference capability bits. Unsupported DRM and other unsupported formats remain untouched. HLG/Profile 8.4, Profile 7, non-DV MIME types, SDR displays, and codec strings without the Profile 8 signature are not promoted.
- Added regression cases for Profile 8 PQ gating, HLG/Profile 7/non-DV/display rejection, capability-bit preservation, lack of a native DV codec, and DRM rejection.
- Exact Media3 1.12.0-beta01 source was checked: supportsFormat is protected and overridable; its static helper bypasses the subclass getDecoderInfos override; RendererCapabilities exposes the component getters and five-argument create method used here. The DisplayAwareDefaultTrackSelector source was checked to confirm that only FORMAT_HANDLED is considered a supported HDR fallback.
- This is still a compatibility heuristic for known decoder under-reporting, not proof that every Profile 8 stream or decoder will work. It requires a physical device with an affected native DV decoder and a mixed DV/SDR track group for runtime validation. Host tests were authored but not run; no Gradle task, build, CI or device playback was started.

### Runtime decoder recovery decision retained

- AndroidX Media3 issue #3421 and its proposed upstream PR #3422 remain open as of 24 November 2026. The PR moves recovery into MediaCodecRenderer itself, records decoders that fail during decoding, and retries with another candidate; the author reports a real Philips/MediaTek HEVC reproduction recovering to the Android software decoder.
- Nuvio's earlier engineering notes explicitly deferred an app-level decoder blacklist while this upstream change is under review. That decision is retained: do not add a second player-rebuild retry path on top of the existing renderer-priority fallback until PR #3422 is merged/rejected or a Nuvio-specific runtime decoder failure is reproduced. This avoids shipping a duplicate workaround with more player lifecycle risk than the upstream renderer-native approach.


## Playback clone-NPE report and host-test gate repair — 24 November 2026

### Evidence from the uploaded screenshot and app log

The screenshot shows an ExoPlayer failure with `ERROR_CODE_UNSPECIFIED` and `Attempt to invoke virtual method 'java.lang.Object java.lang.Object.clone()' on a null object reference`. The roughly 45 KB uploaded app log adds repeated ExoPlayer teardown/recreation, repeated stream-search activity, 320 Torrentio results and 8 Comet results, media-duration metadata, and an initial `startPositionMs=0`. It does not contain the complete exception frames; stream URLs are redacted and the export does not establish the device/API level or the exact failing renderer.

This is an unexpected player runtime error, not a confirmed HTTP, container or decoder-init failure. The absence of stack frames still prevents a definitive attribution of the null receiver.

### Recovery-path defect found and corrected in source

The actual common UI error pipeline is credential refresh, then auto-source fallback, then `maybeFailoverPlaybackEngine`. The previous note claiming that the mobile surface had no general-purpose engine switch was incorrect: when `autoSwitchPlaybackEngineOnError` is enabled, the existing method switched to the opposite engine for any non-null error message, without checking the Media3 error category. That explains why an unspecified ExoPlayer failure could result in a Libmpv switch.

There was a second overly broad policy: a URL containing recognized credential query parameters could trigger a forced addon refresh on any player error, even when the failure was an internal renderer/runtime exception. The source-fallback path and final cache invalidation also did not distinguish a broken source from a broken player.

The new common `PlaybackErrorRecoveryPolicy` applies these boundaries:
- Signed URL refresh is limited to HTTP 401, 403 and 410.
- Server-source retry is limited to source/transport and parsing failures.
- Next-source fallback is limited to source, parsing, decoder and renderer failures.
- Automatic engine failover is limited to decoder, audio/video renderer and parsing failures. `ERROR_CODE_UNSPECIFIED` is surfaced instead of being hidden by an engine switch.
- The reusable stream link is removed only for clearly stale HTTP statuses or a file-not-found error. Unknown runtime failures preserve the cached source.

Messages without a Media3 error-code suffix retain Libmpv recovery for non-HTTP errors. Explicit HTTP statuses are still classified across engines, and only 401, 403 and 410 refresh credentialed URLs. When automatic engine switching is enabled, source fallback is deferred only for decoder/renderer/parser errors that the alternate engine may address, so network errors still try another source. Regression tests cover the unspecified-error case, auth statuses, network errors, decoder/render failures, parsing failures and stale-link cache invalidation. These tests have been added but not run yet.

### The direct clone call and renderer-capability hardening

The Kotlin coroutine reports [#1866](https://github.com/Kotlin/kotlinx.coroutines/issues/1866) and [#3031](https://github.com/Kotlin/kotlinx.coroutines/issues/3031) remain a separate hypothesis only if the captured stack includes coroutine stack-trace recovery / `Throwable.getStackTrace()`; their known platform report concerns older Android versions. They do not establish the source of this incident.

The reviewed player implementation had one direct `.clone()` call: `DisplayAwareDefaultTrackSelector.selectAllTracks` cloned each Media3 renderer-format-support array before applying HDR filtering. This executes during track selection, close to the failure timing. Media3 1.8.0's `MappingTrackSelector` normally constructs non-null arrays, so the uploaded error still does not prove this is the failing call. However, this was an avoidable unguarded assumption in the player path.

The selector now copies each capability array into a correctly sized array, treats missing/truncated entries as `FORMAT_UNSUPPORTED_TYPE`, and records a targeted warning when a mapped renderer group has no support array. All subsequent HDR fallback checks use the defensive copy. Host regression tests cover null arrays, padding and copy isolation. This prevents a missing capability array from crashing the HDR-selection pass and allows Media3 to continue with other valid renderer candidates.

### Initial-position reset and the upstream Media3 issue

The app log records `startPositionMs=0`. The Android player previously called `setMediaItem(item, 0)` (or the equivalent `setMediaSource(source, 0)`) whenever a nullable start position was present, even though zero is exactly Media3's default start. The player now uses the default `setMediaItem`/`setMediaSource` path for null, zero and negative values, and supplies an explicit start position only for positive resume positions. This removes an unnecessary position reset during ordinary playback startup.

This is also relevant to upstream Media3 issue [#2965](https://github.com/androidx/media/issues/2965), which reports a separate early-seek NPE in `DecoderVideoRenderer.processOutputBuffer` when a decoder extension is sought before the first output frame. The upstream fix [d661699](https://github.com/androidx/media/commit/d661699d1ad2bdfb21d0c1cbe02d69685efb2261) restores format propagation after a position reset and was cherry-picked to the 1.9 release line. Its reported stack is a `Preconditions.checkNotNull` failure, not the `Object.clone()` message in this incident, so it is related evidence rather than a proven match. This repository remains on its custom-AAR-compatible Media3 1.8.0 baseline; no dependency bump was made. The zero-position change does not eliminate the upstream risk for positive resume seeks with a decoder extension. A later Media3 upgrade still requires rebuilding/validating the custom AAR set.

### Diagnostics now reach the exported app log

The `ExoPlayer/Android` error event now includes Media3 failure type, renderer identity/format context, cause chain and a bounded stack-frame summary in `InAppLogger`, not only in Android Logcat. Stack-trace access is guarded against `Throwable.getStackTrace()` itself throwing, so a diagnostic failure cannot replace the original playback error. A host test covers a Throwable whose stack-trace accessor throws. The existing Logcat diagnostic remains in place.

### CI run #66: actual failure and source repairs

Run #66 (24 November 2026) failed at `:composeApp:compileAndroidHostTest`, before native or release APK compilation. The host-test gate exposed stale test code, not a production Android playback compilation regression. Compiler diagnostics identified:
- Home catalog tests invoking suspend sync methods outside `runTest`, plus a malformed serialized-key assertion.
- A cache-evictor test passing `C.LENGTH_UNSET` as Int where the Media3 1.8.0 callback expects Long.
- Display HDR tests not handling the nullable capability set.
- Live load-control tests written against later PlayerId-bearing APIs rather than the pinned Media3 1.8.0 `LoadControl` signatures.
- Seek-preview tests reaching a file-private helper and using a String future where the lifecycle helper owns Bitmap futures.
- Software-decoder tests missing the 1.8.0 output-buffer import and getter for the per-frame dataspace metadata stored in `decoderPrivate`.

Those host-test source issues were repaired in the current `main-build-testing` line. The broad host-test gate remains enabled; do not remove it merely to make CI green.

### Verification boundary

No Gradle build, APK build or CI run has been started for these new playback changes, as requested. The regression tests are committed but remain unexecuted. The exact original clone-NPE call site also remains unconfirmed until a reproduction exports the new `failureContext` and stacktrace fields. Do not report the playback issue or the branch as verified until those tests and a real-device playback attempt are run.


## Cross-player playback architecture audit — 24 November 2026

### Repositories and primary evidence reviewed

- [Wholphin PR #481](https://github.com/damontecres/Wholphin/pull/481), merged 17 December 2025, moves libmpv commands from UI-thread calls to a dedicated `HandlerThread`/Looper. The author explicitly cites internal libmpv mutex waits blocking the UI thread. Nuvio already has a dedicated single-thread `NuvioLibmpv` coroutine dispatcher and routes most player commands through `executeMpv`; do not replace it with another queue/HandlerThread. The transferable review item is to audit every native entry point (initialization, observer registration, event/property access, surface operations, close) for confinement and lifecycle ordering.
- [Just Player Pro](https://github.com/Zain-Imam/just-player-pro), current dual Media3/mpv Android player, was inspected at source level. Its `MpvPlayer` uses Media3's `Player` surface callbacks and directly calls `setOptionString("vo", "null")`, `setOptionString("force-window", "no")`, and `detachSurface()` in `surfaceDestroyed`. This is useful production prior art, but it repeats the upstream detach pattern and does not prove completion before return; do not copy it as a stronger teardown solution.
- [mpv-android library source](https://github.com/abdallahmehiz/mpv-android/tree/library) was inspected at commit `ad0cee3dc001960086d089d9c5b2ccc9902b8339`, matching the 22 November 2026 publication date of the project's `mpv-android-lib:0.2.2` source artifact. In `lib/src/androidMain/jni/render.cpp`, `attachSurface` stores a JNI global reference and calls `mpv_set_option(..., "wid", ...)`; `detachSurface` sets `wid=0` and immediately deletes the JNI global reference. There is no wait, completion callback, event acknowledgement or VO-deinitialization barrier in this JNI method. `nativeDestroy` does join the event thread and call `mpv_terminate_destroy`, but that is full player destruction, not a surface-only detach primitive.
- [Android SurfaceView API](https://developer.android.com/reference/android/view/SurfaceView) states that the SurfaceView's parent SurfaceControl lifetime follows the Surface lifetime and permits it to be used as a parent for app-owned child SurfaceControls. The current Nuvio implementation attaches mpv to an app-owned child layer (`Surface(layer)`), not `holder.surface`, and reparents that child to null before asynchronous detach/release. This is an important distinction: the standard `surfaceDestroyed` contract must not be applied mechanically to the child output without examining transaction ordering and ownership. `Transaction.apply()` submission is not, by itself, proof that SurfaceFlinger committed the reparent before the parent lifetime ends.
- On API 24–28, Nuvio uses `TextureView`; returning `false` from `onSurfaceTextureDestroyed` transfers release responsibility to the app. The existing delayed release of the app-owned Surface/SurfaceTexture is consistent with that ownership model in principle, provided stale generations and final release cannot race it.

### Conclusions and changes to the investigation

1. Nuvio's single-thread dispatcher is already at least as strong as the threading direction adopted by Wholphin. The next improvement is not another thread abstraction; it is making initialization, callbacks, native surface ownership, stale work rejection and close part of one auditable serialized lifecycle.
2. The pinned mpv JNI detach method does **not** expose a native completion primitive. Do not describe `detachSurface()` returning as proof that VO teardown is complete.
3. The current API 29+ child-SurfaceControl design may intentionally avoid using the SurfaceView-owned surface directly. Its safety depends on child-layer reparent/transaction ordering and native ownership, which must be verified before changing callback synchronization or adding blocking.
4. Do not import Just Player Pro's decoder/cache tuning as-is. Its README describes device measurements and workload-specific choices, but Nuvio's existing settings, API floor, content mix and custom renderer stack differ. Any candidate requires same-device A/B evidence and regression coverage.
5. The libplacebo sync-file FD leak report/backport remains a separate native artifact-provenance check. The 0.1.12 PR's binary patch is not transferable to 0.2.2 without proving the exact shipped native libraries lack the fix.

### Candidate improvements retained for evidence-led follow-up

- SurfaceControl child-layer reparent commit/ownership and rapid recreation race tests.
- Full native-call thread-confinement audit, including initialization and observer setup before declaring dispatcher ownership complete.
- Confirmed native FD leak regression check against exact 0.2.2 AAR contents/build provenance.
- Selective Media3 runtime decoder fallback only after upstream issue [#3421](https://github.com/androidx/media/issues/3421) / PR #3422 status or a Nuvio-specific reproducible runtime decoder failure changes the current deferral decision.
- Keep Media3 1.8.0 custom AAR compatibility pinned until the entire AAR family can be rebuilt and linkage-checked together.

### Verification boundary

This was a source/research audit only. No production code, dependency, build, test, device run or CI workflow was changed or started. Exa Steve Main returned an authentication error during a later fetch; the alternate New main connection succeeded for the Maven artifact and mpv manual search. No Twitter/X review is claimed.


### Newly confirmed libmpv cold-start main-thread work

A follow-up source trace found a separate, directly actionable startup issue in the same player path:

- `LibmpvPlayerSurface` calls `Utils.copyAssets(viewContext)` and `initialize(...)` directly inside `AndroidView(factory = ...)`. Android's official Compose interop documentation guarantees that the AndroidView factory runs on the UI thread.
- The exact pinned mpv-android 0.2.2 Android source (`lib/src/androidMain/kotlin/is/xyz/mpv/MPV.android.kt`, upstream commit `ad0cee3dc001960086d089d9c5b2ccc9902b8339`) constructs the native core in the `MPV` initializer: it calls `nativeCreate(context)`, `nativeInit()`, starts the event session, then configures options. Nuvio's `MpvSurfaceView.mpv` is lazy, so the first `mpv.setConfigDir(...)` access in `initialize()` constructs this object on the UI thread.
- Nuvio then runs `initOptions()` and `observeProperties()` synchronously on that same caller thread. These execute multiple JNI/libmpv calls. `Utils.copyAssets` opens/copies the CA bundle, deletes an obsolete file and writes `fonts.conf` synchronously before native initialization.
- This is not merely a generic best-practice concern: it is a concrete UI-thread initialization path. It is especially relevant to cold-start latency and startup jank. Wholphin's merged [PR #481](https://github.com/damontecres/Wholphin/pull/481) documents momentary main-thread blocking from libmpv internal mutex waits and moves ordinary player commands to a dedicated HandlerThread. Nuvio already has a dedicated single-thread coroutine dispatcher, so the correct candidate is to route MPV construction, asset preparation, pre-init options, init, observer registration and all subsequent native operations through that existing dispatcher—not create a second thread.
- The view itself and Android SurfaceView/TextureView callbacks must still be created/registered on the UI thread. Startup must enqueue native initialization before any attach/load/property work, and it must publish a deterministic initialized/failed state so callbacks cannot call an uninitialized MPV instance. A failed initialization must fail pending work and avoid hanging `surfaceReady` or silently attempting attach.
- This is a candidate for the first production improvement after deterministic tests are added. Do not change initialization until tests cover callback-before-init-completion, init failure, release-during-init, queued load/attach ordering and repeated initialize/release. No test or build was run.

## libmpv startup thread-confinement implementation — 25 November 2026

- Implemented the first production slice from the existing 24 November MPV lifecycle spec/plan; updated those existing documents rather than creating duplicate notes.
- MpvSurfaceView.initialize now moves asset preparation (Utils.copyAssets), first lazy MPV construction, config/cache setup, initOptions() and observeProperties() onto the existing single-thread mpvDispatcher. No extra HandlerThread/executor or dependency was introduced.
- Android View creation and insertion remain on Dispatchers.Main.immediate; SurfaceView/TextureView callbacks remain UI-thread-owned. Initialization is enqueued with CoroutineStart.UNDISPATCHED before playerViewRef-triggered Compose effects can queue later native operations.
- Added an initialized gate to queued MPV operations. Initialization failure completes surfaceReady exceptionally, and loadSource exits cleanly on initialization/surface failure while still propagating caller cancellation. This avoids a permanently suspended source-load effect.
- Event/log observer registration and removal now execute through the same native dispatcher. The remaining codec-context diagnostic was moved off direct UI-thread access to the lazy MPV property and onto the dispatcher.
- The host-test dependency gap found in the latest CI diagnostic was also corrected: androidx.media3:media3-decoder is now an explicit androidHostTest dependency, using the existing version-catalog alias pinned to Media3 1.8.0.
- Static repository review confirms no remaining view.mpv direct accesses in PlayerEngine.android.kt, the expected imports/dependency aliases exist, and the modified call sites match the current APIs already used in the project.
- Not verified by compilation or execution: per the user's instruction, no Gradle tasks, builds, tests, device runs or CI were started. Static inspection is not a compiler result. The surface-generation/reparent/teardown-completion work remains unresolved and must not be inferred as fixed by this startup change.

## libmpv surface-attach failure propagation — 25 November 2026

- Follow-up review of the current surface path found that executeMpv logged and swallowed every operation exception, while attach() completed surfaceReady only on success. loadSource() awaited that deferred and returned silently for every non-cancellation failure. A thrown JNI/native attach failure could therefore leave the player with no source and no user-visible error.
- Added a small MpvSurfaceReadiness gate around CompletableDeferred<Unit>, with explicit success, failure and release-cancellation operations. Android host tests cover successful release of waiters, failure propagation and release cancellation.
- executeMpv now preserves CancellationException and supports a per-operation failure callback. The surface attach operation completes the readiness gate exceptionally on a thrown failure. loadSource propagates readiness failure, and the existing Compose LaunchedEffect reports a sanitized diagnostic through the existing onError callback instead of silently returning.
- Context7 documentation for kotlinx.coroutines 1.10.1 (the project pins 1.10.2) confirms runTest/runCurrent scheduling semantics and deferred exception-await behavior. The tests use the already-declared androidHostTest kotlinx-coroutines-test dependency; no new dependency was added.
- Exact mpv-android 0.2.2 source at upstream commit ad0cee3dc001960086d089d9c5b2ccc9902b8339 confirms attachSurface is a void JNI call, while setOptionString and setPropertyString return integer status codes. This change only handles thrown attach-path failures; it does not claim to inspect every libmpv status code or prove surface detach completion.
- Verification boundary: tests were authored but not run. No Gradle task, build, APK, device playback or CI was started. Surface-generation invalidation and native detach completion remain unresolved.

## libmpv surface generations and failure-safe cleanup — 25 November 2026

- Added per-surface generation identity to the Android libmpv SurfaceView and TextureView callbacks. A destroyed generation is invalidated synchronously before detach is queued; attach and resize tasks re-check the generation on the existing single-thread MPV dispatcher, and a generation invalidated during attach is detached before subsequent queued work proceeds. Final release invalidates all generations and rejects new surface generations.
- Added host-test cases for stale generation invalidation, a stale destroy not invalidating a newer surface, and terminal release. These tests are committed but were not executed.
- Surface operation setters now inspect their native integer return codes and turn negative results into failures. Detach still calls the JNI detach method if the preceding vo=null / force-window=no changes fail, but it preserves the failure rather than silently reporting a successful cleanup job. Surface and SurfaceControl cleanup callbacks are only run after a successful detach job; failed cleanup is deferred until final mpv.close() succeeds.
- A later surface-attachment failure after the first successful attach is now forwarded to the existing player error callback instead of merely attempting to fail an already-completed readiness deferred. TextureView returns true from onSurfaceTextureDestroyed when no app-owned texture generation was created, leaving release to the framework; when the app did retain the texture, it returns false and owns release.
- This improves stale-work rejection and prevents the existing swallowed-error path from releasing Java surface wrappers after a reported detach failure. It does not prove that libmpv's video output has stopped using the surface: the exact pinned mpv-android-lib:0.2.2 JNI detachSurface() is void, writes wid=0, and drops its global reference without a completion acknowledgement. SurfaceControl.Transaction.apply() is asynchronous; its commit callback is API 33+ and does not prove buffer release. Android's SurfaceHolder.Callback.surfaceDestroyed contract still requires rendering to stop before callback return. The native detach completion / child-layer ownership question remains an explicit blocker; no delay or main-thread wait was introduced.
- Verification boundary: source and test files were re-fetched from main-build-testing for static inspection. The new host tests were not run; no Gradle task, build, APK, device playback, or CI was started. This is not a compile result or runtime validation.


## libmpv surface teardown completion barrier — 25 November 2026

- Replaced the previous best-effort `detachSurface()` return assumption with an event-backed native VO teardown barrier. The app first reads `current-vo`; if an Android VO is active, it registers an `MPV.EventObserver`, sets `vo=null`, and waits for `MPV_EVENT_VIDEO_RECONFIG`. Each matching event triggers a `current-vo` query on the existing MPV dispatcher. The gate opens only when the property is unavailable (no `video_out`) or the selected VO is `null`. The app then calls JNI `detachSurface()` to set `wid=0` and delete the JNI global Surface reference. The observer is removed in `finally`.
- This signal is grounded in mpv source: `options/options.c` marks `vo` with `UPDATE_VO`; `player/video.c::uninit_video_out()` calls `vo_destroy()`; `video/out/vo.c::vo_destroy()` sends the terminate command to the VO dispatch thread, calls `mp_thread_join()` on the VO thread, then frees the VO. Only after that does `uninit_video_out()` clear `mpctx->video_out` and emit `MPV_EVENT_VIDEO_RECONFIG`; `player/command.c::mp_property_vo()` returns no value when `video_out` is absent. The pinned mpv-android event thread forwards native events to the Kotlin `MPV.EventObserver`. Sources inspected: [mpv options](https://github.com/mpv-player/mpv/blob/9465b30a/options/options.c), [mpv video teardown](https://github.com/mpv-player/mpv/blob/9465b30a/player/video.c), [mpv VO thread join](https://github.com/mpv-player/mpv/blob/9465b30a/video/out/vo.c), [mpv current-vo property](https://github.com/mpv-player/mpv/blob/9465b30a/player/command.c), [mpv client event contract](https://github.com/mpv-player/mpv/blob/9465b30a/include/mpv/client.h), and [pinned mpv-android JNI](https://github.com/abdallahmehiz/mpv-android/blob/ad0cee3dc001960086d089d9c5b2ccc9902b8339/lib/src/androidMain/jni/render.cpp).
- Added one `Mutex` for attach, resize, detach, source replacement and terminal close. Removed the redundant `surfaceAttached` boolean; `attachedSurfaceGeneration` is now the single native-attachment source of truth under the Mutex. A new generation cannot attach until the prior generation's VO teardown barrier has completed; `loadSource()` now takes the same lock so a file replacement cannot interleave with detach. Surface generations are invalidated synchronously in callbacks, stale attach/resize work is rejected, duplicate attach of the same generation is ignored, TextureView callback identity is mapped to its exact SurfaceTexture generation, and each generation retains its own captured Surface/SurfaceControl/SurfaceTexture release closure to prevent delayed cleanup from releasing a newer callback's mutable resources. SurfaceView creation/resize/reparent exceptions and TextureView Surface creation exceptions are routed through the existing player error callback; never-attached resources are cleaned locally, while generations that may have reached native attach remain retained until the detach barrier or final native close.
- SurfaceView API 29+ renders to an app-owned child `SurfaceControl` Surface, never `holder.surface`. On destruction, the child layer is hidden and reparented to null inside the callback; the native producer and child control are retained until the event barrier completes. AOSP calls the SurfaceHolder destruction callback before `releaseSurfaces()` removes the parent SurfaceControl, so the child detach is submitted before parent removal. Source: [AOSP SurfaceView](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/view/SurfaceView.java). TextureView returns false for owned textures and releases the retained SurfaceTexture only after the same native barrier. Duplicate destroy callbacks continue returning false while the app still owns the retained texture.
- Final `releaseMpv()` uses the same barrier before native close and releases remaining generation resources only after `mpv.close()` returns. If `current-vo` is absent at the initial check, the app still sets `vo=null` before `wid=0` so a pending first VO initialization cannot pick up the old Surface. If an active VO disappears between the first property read and observer setup, the app re-reads `current-vo` after registering the observer and skips waiting only when the VO is already gone. Observer property-query failures fail the gate instead of being misread as a null VO; an atomic observer-active guard prevents queued event callbacks from querying MPV after timeout/observer removal; attach-path timeout failures are also reported through the existing error callback. Lifecycle ON_STOP remains a pause (except PiP retention); source replacement continues through `loadSource()` on the same player; `AndroidView.onRelease` remains terminal. Existing observer, now-playing, subtitle and audio-focus DisposableEffects retain their cleanup responsibilities.
- Added host tests for the VO release gate: active `current-vo` does not release; null/unavailable `current-vo` does; the `null` VO is accepted; observer query failure fails the gate. Together with existing generation/readiness tests, these are authored but unexecuted. Expanded the existing `MpvSurfaceTest` instrumented regression to repeat Activity stop/start surface recreation twice, in addition to seeking and view removal/recreation; it is also unexecuted.
- Important provenance caveat: mpv-android 0.2.2's build script shallow-clones mpv master and does not record a fixed mpv commit in the published source metadata. The inspected mpv source revision establishes the documented event ordering, but the exact mpv core revision inside the published AAR is not independently attested. The 5-second timeout fails closed: it does not detach or release the old Surface wrapper. Final `mpv.close()` remains the ultimate native teardown fallback. If that exceptional timeout path occurs, the JNI global Surface reference may remain until process exit because the pinned `nativeDestroy()` does not delete `ctx->surface`. This is an explicit runtime validation item, not a claimed normal-path outcome.
- Verification boundary: source-level re-fetch/review only. No Gradle tasks, tests, build, APK, device playback or CI were run, in accordance with the standing authorization restriction. Tests remain unexecuted; no compile or runtime pass is claimed.

## ExoPlayer full-stack review — 25 November 2026

**Reviewed branch:** `main-build-testing`  
**Review base:** `551e39422bdedbbd47da599d5f3f8c2c917ba2d6`  
**Initial renderer/error changes:** `522f9d0d0ffab136921b6222a2465b78008828f3`  
**Additional timing/subtitle changes:** `b4c4c2e6d39466bcd5f3f6b072602d1370e57831`  
**Scope:** Media3 1.8.0 player construction, custom renderer selection, software decoder lifecycle, renderer error classification, source/parser recovery, buffering/data-source seams, subtitle routing, Blu-ray integration, and current external implementations. This is a continuing audit; the remaining items below are deliberately not marked complete.

### Dependency and upstream compatibility

- The actual catalog still pins the complete Media3 dependency family to **1.8.0**. Seven local AARs and explicit Maven exclusions make this a coordinated binary migration, not a one-line version bump.
- The official 1.8.0 `DefaultRenderersFactory.buildVideoRenderers()` configures codec adapter, selector, joining time, decoder fallback, event callbacks and dropped-frame notifications. Nuvio's custom platform renderer rebuild mirrors the values actually configured by the app. The 1.8.0 experimental AV1 dependency parser and late-input-drop flags remain at their upstream defaults (false and `C.TIME_UNSET`); do not claim a current mismatch. If either is enabled in Nuvio later, mirror it in the custom builder.
- Media3 1.11.1 release notes contain relevant fixes: renderer prewarming/surface restoration and stalls, HLS fully-consumed chunk EOF retry, Matroska seekability, AudioSink release-count cleanup after a dead playback thread, concurrent Opus decoder initialization memory corruption, and MPEG-H memory/leak fixes. These are evidence for a future coordinated AAR rebuild, not permission to replace the current binaries with Maven artifacts.
- Media3 1.12.0-beta01 adds Dolby Vision Profile 7 HEVC fallback and more precise profile selection, plus a 65,520-byte buffer segment intended to reduce sample-buffer memory on 4 KiB/16 KiB page devices. It remains pre-release and is not a safe current dependency target.
- Upstream [issue #3421](https://github.com/androidx/media/issues/3421) and [PR #3422](https://github.com/androidx/media/pull/3422) remain open: Media3's `setEnableDecoderFallback` retries initialization failures, not every decoder that crashes after successful initialization. Do not represent this as fixed upstream.

### Concrete Nuvio defects found and source changes made

1. **Nested extractor failures were misclassified.** Two source/container recovery checks searched only `error.cause.toString()` for `UnrecognizedInputFormatException`. That misses an extractor exception wrapped by an intermediate `IOException`, even though the display-message path already walks the complete cause chain. Both checks now use `PlaybackException.hasUnrecognizedInputFormatCause()`, backed by the existing generic `findCause<T>()` traversal. A nested-cause regression test was added.
2. **The hardware-to-software video fallback did not necessarily select software.** The software renderer intentionally reports ordinary hardware-compatible H.264/HEVC as `FORMAT_EXCEEDS_CAPABILITIES` during normal playback, so simply moving it ahead of the platform renderer cannot make it win while the platform renderer still reports `FORMAT_HANDLED`. The player now identifies a failed renderer using the Media3 1.8.0 `ExoPlaybackException.rendererIndex` and `ExoPlayer.getRendererType()` APIs. Only a video-renderer failure that is actually switching from hardware-first `ON` to `PREFER` enables a per-source forced software capability. The software renderer can then claim supported H.264/HEVC/VC-1 formats for the one recovery rebuild, while normal playback remains hardware-first. Audio failures do not force the video decoder.
3. **Regression coverage was added** for nested parser causes, video-vs-audio renderer classification, forced software capability, unchanged hardware-first capability, and intrinsically software-required formats.

These are source changes only. No compile, host test, Gradle task, APK, device run or CI was executed. The tests are committed but unexecuted; do not claim the new recovery path compiles or works on a device until authorized verification is completed.

### Maintained external implementations compared

- [NextLib](https://github.com/anilbeesetti/nextlib), current 0.19.0 line, uses Media3 1.11.1. Its `NextRenderersFactory`, `DecoderRendererController` and `DecoderManager` demonstrate per-track renderer enablement, a MediaCodec selector that filters hardware/software decoder categories, active decoder tracking, and explicit analytics-listener detach. Its lifecycle tests cover renderer disable/reuse and stale reuse callbacks. This is useful architectural prior art, but its Media3 baseline and FFmpeg renderer/AAR family do not match Nuvio's 1.8.0 custom binaries; do not transplant those classes or dependency coordinates directly.
- [NextPlayer](https://github.com/anilbeesetti/nextplayer), especially the recent decoder-recovery changes in commit [431d34c](https://github.com/anilbeesetti/nextplayer/commit/431d34cd33b122f8b5a6e8f49caa65413bbaf88f), adds a per-media-item failed-mode set, distinct video/audio recovery, bounded HW → HW+ → software attempts, parser-reader recovery, and explicit handling for user-selected unsupported modes. Its tests exercise the recovery manager and reader fallback. The transferable design principle is to track failed modes per item rather than repeatedly trying a known-bad decoder. Nuvio's current one-shot renderer-priority fallback is narrower and is not equivalent to NextPlayer's manager.
- [Jellyfin Android TV](https://github.com/jellyfin/jellyfin-androidtv) is actively maintained (repository commits observed on 24 November 2026). Its Media3 implementation separates `ExoPlayerBackend`, `ExoPlayerAudioPipeline`, options, decoder-support mapping and surface view responsibilities. This is a useful maintainability boundary for a later Nuvio extraction. Its simple DefaultRenderersFactory setup is not a replacement for Nuvio's Dolby Vision, Blu-ray, FFmpeg, sidecar subtitle and custom buffering stack.
- [Just Player](https://github.com/moneytoo/Player) remains useful for decoder diagnostics and Media3 compatibility reports, but individual issue workarounds must be traced to merged code and matching Media3 versions before reuse.

### Preserved Nuvio-specific behavior

Do not remove or replace the custom Dolby Vision soft-match renderer, display-aware track selector, FFmpeg audio sink/processors, custom software decoder, libass/AIOStreams subtitle routing, Blu-ray media/session path, external audio delay source, custom VOD/buffering data sources, source MIME probing, decoder diagnostics, frame-rate matching, PiP handling or playback-state restoration. Generic ExoPlayer examples and third-party renderer factories do not cover these integration requirements.

### Remaining audit work — not yet complete

- Trace every ExoPlayer creation/rebuild and teardown path, including listener removal, `PlayerView` detachment, surface replacement, PiP, Activity stop/start and stale controller calls.
- Complete the audio pipeline audit: passthrough/downmix/PCM-only sink interaction, FFmpeg audio renderer ordering, audio delay stream timestamp handling, audio decoder runtime recovery and audio-session lifecycle.
- Complete the custom buffering/data-source audit: reader cancellation, close ordering, partial reads, cache ownership, seek/read-ahead cancellation, upstream errors and Blu-ray source replacement.
- Complete subtitle routing review: native text vs libass vs sidecar selection, renderer reconfiguration, subtitle view attach/detach and timeline/seek resets.
- Compare Nuvio's per-source decoder fallback with NextPlayer's per-item failed-mode tracking. Do not blacklist a decoder globally: the same codec may fail on one format/device and work on another. The key should include media identity/format and decoder identity, with bounded lifetime.
- Establish a reproducible source/build provenance path for all custom AARs before considering Media3 1.11.1 or 1.12.0-beta01. The current black-box AARs prevent safely backporting upstream internal fixes.
- Only after source review is complete, request authorization for host tests, compilation, release builds and a same-device playback matrix. No performance or reliability improvement is verified until those runs are completed.

### Verification boundary

The first renderer/error source commit ended at `522f9d0d0ffab136921b6222a2465b78008828f3`; the later timing, subtitle, selected-audio and multichannel changes are recorded in the following addenda. The latest source-only commit in this review is `a016709076c96f68a8a21f0d322603cc1430cf3e`. Follow-up commits after that are documentation-only; always inspect the live `main-build-testing` HEAD before continuing rather than treating a note's historical HEAD as current. The compare view confirms the change set is limited to ExoPlayer playback code, its focused Android host-test coverage, and this canonical engineering note. No build, test, CI or device validation has been performed.

### Additional timing and subtitle correctness fixes — 25 November 2026

4. **Audio-delay timestamps now preserve sentinel/EOS buffers.** Media3 1.8.0's `Buffer.isEndOfStream()` contract explicitly says all other attributes of an EOS buffer must be ignored. `AudioDelaySampleStream.readData()` previously subtracted the configured delay from every `C.RESULT_BUFFER_READ`, including EOS and `C.TIME_UNSET` timestamps. It now shifts only ordinary timestamped samples. This avoids meaningless sentinel arithmetic/overflow and leaves EOS untouched.
5. **Audio delay is now conditional on a selected audio track.** The source wrapper shifts video timestamps to create perceived audio delay because audio is normally the master clock. It previously did so even when no audio track was selected (silent video or disabled audio). `AudioDelayMediaPeriod.selectTracks()` now checks the selected MIME types and only wraps video streams when an audio track is selected. This also handles the separate-audio case because the delay wrapper is applied around the merged media source.
6. **Unsorted sidecar cue fallback no longer truncates captions.** The legacy scan was selected precisely when cues were not chronologically sorted, but it still stopped at the first future cue. It now continues scanning the complete list and sorts active entries chronologically before flattening. The regression test places a future cue before two active cues and verifies both active captions are returned in start-time order.

New host-test source files: `AudioDelayMediaSourceTest.kt` and `SidecarSubtitleControllerTest.kt`. The tests remain unexecuted under the existing authorization restriction.

The current remote branch head at the time of this addendum is `b4c4c2e6d39466bcd5f3f6b072602d1370e57831`. All source changes remain limited to ExoPlayer playback/recovery, software video renderer capability, audio/video timing, and sidecar subtitle handling. No build, test, CI or device run was started.

### Audio-output and subtitle follow-up — 25 November 2026

7. **Audio-delay behavior is now consistent across video and subtitle paths.** The delay media period checks selected audio tracks before shifting video timestamps. A source-key-scoped atomic selected-audio flag is updated from `Player.Listener.onTracksChanged`; the same effective-delay provider is now used by `SubtitleOffsetRenderersFactory`, the ASS-compatible player builder, and `SidecarSubtitleController`. With no selected audio track, video and subtitle clocks both use zero audio delay. The media-source wrapper still uses its own track-selection check, including the separate-audio merged-source case.
8. **Configured multichannel FFmpeg output is no longer immediately collapsed to stereo.** The PCM processor previously enabled its stereo downmix whenever passthrough was off, even when the app FFmpeg downmix was explicitly configured for 5.1 or 7.1. The new `shouldStereoDownmixPcm()` policy preserves explicit non-stereo output layouts while retaining the default stereo behavior when app downmix is disabled and bypassing PCM downmix for passthrough.
9. **New regression coverage** now includes audio-delay activation with/without a selected audio track, EOS and unset timestamp preservation, and preservation of 5.1/7.1 FFmpeg output. `PlayerOutputAudioProcessorTest.kt` is added alongside the existing audio-delay tests.

The latest source-only commit before this note update is `a016709076c96f68a8a21f0d322603cc1430cf3e`. Tests remain authored but unexecuted. This is still not a verified build or runtime result.

## Expanded current-project comparison — 25 November 2026

**Research base:** live `main-build-testing` at `d73ae10cd239bf2e5f088c7e929d34b328dc1d52`. This section extends the existing ExoPlayer review; it is not a second implementation plan. Repository activity dates below are from GitHub repository metadata and commit history observed during this review.

### Newly identified high-value projects

#### 1. Mpv∞ — `ZHINFINITY/Mpv-infinity`

- Repository: https://github.com/ZHINFINITY/Mpv-infinity
- Latest observed push: 24 November 2026. Latest commit inspected: `1075b4ee6c77c9e74da50ae7b82cd09f9ace66a1` (24 November), titled “Server-switch race, background restore, USB/thumbnail speed, buffering, music format fixes”.
- Relevant implementation: `NativeMedia3Engine.kt`, `Media3FlowRenderersFactory.java`, `NativePlaybackRecoveryPolicy.kt`, `PlaybackEngineHandoffPolicy.kt`, `PlayerLifecyclePolicy.kt`, `MPVView.kt`, `MpvNativeWork.kt`, `NativeCallbackGate.kt`.
- Why it matters: a current dual-engine Android implementation (libmpv + Media3) with HDR/Dolby Vision, ASS/libass, custom video-sink/interpolation work and extensive lifecycle/concurrency policy.
- Specific transferable *design* observations:
  - Its engine handoff is fenced by generation, media identifier, playable URI, queue stable ID and original URI. This is a useful stale-callback defence to compare against Nuvio's source-key-scoped player state and existing diagnostic media-identity checks.
  - Native callback admission is closed and drained before core retirement; native work is serialized. This is useful prior art for lifecycle races, although Nuvio's 24 November MPV surface-lifecycle spec already selects a coordinated dispatcher/Mutex/generation/native-VO barrier approach.
  - The 24 November change uses persistent HTTP connections, deeper mpv readahead, a larger mpv demuxer budget, longer Media3 online buffer durations and a five-minute background renderer-rebuild threshold. These are *reported project-specific settings*, not generally superior defaults. Larger buffers can increase memory and initial buffering; the five-minute surface threshold is tied to that project's OEM reports. Do not copy values without Nuvio-specific measurement.
  - Its `Media3FlowRenderersFactory` injects a custom GPU video sink and SDR transfer handling for interpolation. This is a specialised path, not a drop-in replacement for Nuvio's Dolby Vision renderer, FFmpeg renderer and software decoder.
- **Licensing gate:** the repository's current LICENSE is custom permission-only terms, not an OSI-approved open-source licence. Treat it as a behavioural/architectural reference only; do not copy its source into Nuvio without separate express permission and rights review.

#### 2. OwnTV Core + OwnTV Mobile — `ahXN00/OwnTV_Core`, `ahXN00/OwnTV_Mobile`

- Repositories: https://github.com/ahXN00/OwnTV_Core and https://github.com/ahXN00/OwnTV_Mobile
- Core latest observed push: 24 November 2026; Mobile latest observed commit: 22 November 2026, pinning Core 1.0.72. Core README identifies Media3 1.11.1 and a shared libmpv + ExoPlayer engine.
- Relevant implementation: `LivePreviewEngine.kt`, `LiveExoWatchdog.kt`, `NoFrameWatchdog.kt`, `FirstFrameGate.kt`, `LiveLadder.kt`, `ExoAudioGate.kt`, `AudioOutputPolicy.kt`, `OwnTVRenderersFactory`.
- Most important finding: OwnTV has a real rendered-frame/progress watchdog, not just an error listener. Its live engine counts frames from a `VideoFrameMetadataListener`, tracks selected video presence and playback-position progress, detects a video track that never renders while the clock/audio progresses, distinguishes audio-only media, and separately detects a picture that freezes after frames have begun. A one-shot `noVideoDetected` signal hands the still-current tune to a bounded cross-engine ladder.
- Its watchdog also handles provider-refused HLS segments and an open that never reaches PLAYING or ERROR. Every handoff is gated by a `stillOurs` ownership check so an old watchdog cannot stop a newer tune.
- The `FirstFrameGate` deliberately opens on the playback thread after the new source command has been applied; this avoids counting frames from the previous item on a reused player as the new item's first frame.
- `AudioOutputPolicy` has a session-scoped stereo safety latch for confirmed silent/dead output, based on audio progress and underrun evidence. This is worth comparing with Nuvio's FFmpeg/Media3 output path, but must not be introduced without a reliable signal that distinguishes a broken sink from a silent source.
- `OwnTVRenderersFactory` disables MediaCodec asynchronous queueing for specific known problematic Realtek/Amlogic/Fire TV decoder paths. This is explicitly a device-workaround, not a recommendation to disable asynchronous queueing globally.
- **Nuvio gap confirmed by source inspection:** Nuvio's `Player.Listener.onRenderedFirstFrame()` currently records diagnostics, while `PlaybackStallResume` is driven by terminal `PlaybackException` cases. The inspected ExoPlayer path does not yet have an equivalent selected-video/no-first-frame and rendered-frame-freeze watchdog. This is the strongest new reliability target from the expanded research. A Nuvio implementation must gate on a selected video track, avoid audio-only and intentional Audio Mode, require genuine playback progress, be one-shot per source generation, and cancel on first frame, item replacement, pause/stop and player disposal. Do not copy OwnTV's timeout constants without validating Nuvio's startup/decoder distributions.
- Core and NextPlayer/NextLib use GPL-3.0; Nuvio is also GPL-3.0. Any source reuse still needs exact file-level provenance, preserved notices and review of embedded third-party portions.

#### 3. NextPlayer + NextLib — `anilbeesetti/nextplayer`, `anilbeesetti/nextlib`

- Repositories: https://github.com/anilbeesetti/nextplayer and https://github.com/anilbeesetti/nextlib
- NextPlayer latest relevant commit: 20 November 2026, `431d34cd33b122f8b5a6e8f49caa65413bbaf88f`, “Align video decoder fallback with MX Player”. NextLib 0.19.0 was released 18 November; repository latest observed push was 24 November.
- Relevant implementation: NextPlayer `DecoderRecoveryManager.kt`, `ApiMediaSourceFactory.kt`, `DecoderRecoveryManagerTest.kt`, `CompatibilityServiceTest.kt`; NextLib `NextRenderersFactory`, `DecoderManager`, `DecoderRendererController`, and `DECODER_SWITCHING.md`.
- The current recovery manager keeps video and audio recovery separate, records failed modes per media item, remembers the last working video mode, rejects duplicate attempts, supports a bounded HW → HW+ → FFmpeg path and clears the relevant state on item changes or explicit user selection.
- Its parser recovery checks that the parser failure belongs to the primary media URI. A sidecar/external-audio parser failure must not be misclassified as the primary video's extractor failure.
- Important semantic distinction: NextPlayer's **HW+ is not simply another hardware codec**. It uses NextLib's FFmpeg progressive extractor with hardware decoding. Nuvio's current FFmpeg software video renderer and custom AAR setup are different. Do not add an “HW+” label or copy that ladder unless Nuvio implements and verifies the corresponding reader path.
- The transferable improvement is the per-item, per-track failed-mode state machine, last-working-mode preference and parser/source identity checks—not the dependency coordinates or the exact mode names.

#### 4. Just Player Pro — `Zain-Imam/just-player-pro`

- Repository: https://github.com/Zain-Imam/just-player-pro
- Latest observed release/documentation commit: 3 November 2026, version 5.1.0. README identifies Media3 1.10.0 patched AARs and mpv 0.41.0 / FFmpeg n8.1.
- Relevant implementation: `engine/Media3SeekStall.java`, `engine/PatientLoadControl.java`, `engine/StallPatience.kt`, `engine/RangedDataSource.kt`, `BufferProfile.java`.
- `Media3SeekStall` distinguishes a seek that is merely slow from one where network bytes keep arriving but the buffered position does not approach the target. It samples periodically, stops when buffering ends or the target has enough data, reports a stall after 15 seconds plus at least 4 MiB of new data, and caps its observation at 120 seconds.
- Its device/battery/live buffer profiles are useful as a comparison framework, not as constants to transplant. Nuvio already has a custom memory-aware load control, selective VOD cache and native read-ahead; any change must preserve those policies and be justified by measurements.
- This is a candidate for Nuvio's seek-stall diagnostics, not evidence that current Nuvio seeks are broken.

### Additional projects screened

- **Jellyfin Android TV** — https://github.com/jellyfin/jellyfin-androidtv — actively updated 24 November 2026. Useful for separation of Media3 backend, audio pipeline, decoder support and surface/UI ownership; its default renderer setup is not a replacement for Nuvio's custom decoder stack.
- **Just Player** — https://github.com/moneytoo/Player — latest observed update 12 November 2026, moving to Media3 1.12.0-beta01. Useful as a current Media3 compatibility signal, but beta adoption is not a reason to move Nuvio's 1.8.0/custom-AAR family.
- **GSYVideoPlayer** — https://github.com/CarGuo/GSYVideoPlayer — latest observed commits 19–23 November 2026. Recent IJK/AudioTrack fixes include larger AudioTrack buffers on reopen and a SoundTouch PTS-jitter fix across ABIs. Relevant only as a native audio-output edge-case reference; it is not a direct Media3 renderer model.
- **MediaMP** — https://github.com/open-ani/mediamp — updated 22 November 2026. Its Compose Multiplatform backend abstraction is interesting, but its Android backend is ExoPlayer and MPV is used on desktop JVM targets; it does not provide a superior Android dual-engine implementation.
- **NeriPlayer** — updated 24 November 2026, but it is primarily a music/audio player; exclude it from video-renderer rankings.
- **VoidTV** — last relevant source commit observed 30 January 2026; do not use as a current implementation baseline.

### Media3 1.8.0/1.8.1 clarification

- The exact-version Context7 docs available during this review were for 1.8.1; the repository remains pinned to 1.8.0, so compatibility decisions continue to use the tagged 1.8.0 source and the local AAR constraints.
- The MergingMediaSource memory-leak issue #2338 is not a new 1.8.1 fix: the 1.8.0 release notes already list the fix. Do not use that issue as justification for a dependency bump from the current 1.8.0 baseline.
- The inspected 1.8.0 → 1.8.1 source compare showed the 1.8.1-specific code change in `GlUtil` that explicitly sets GL draw/read buffer state when restoring a GL 3+ surface after a surfaceless context. This is relevant only if Nuvio exercises that precise GL context transition; it does not justify a broad Media3 migration by itself.
- Media3 1.11.1/1.12.0-beta improvements remain candidates for a coordinated rebuild only after the seven custom AARs, Maven exclusions and compatibility checks have reproducible source/build provenance.

### Nuvio-specific next actions, ranked by evidence

1. **Implement a no-first-frame/frozen-frame watchdog for ExoPlayer.** This is a confirmed capability gap in the inspected Nuvio ExoPlayer path, not a claim that every stream currently exhibits it. Start with deterministic policy tests; track source generation, selected video track, actual playback progress and rendered-frame count. Do not trigger on audio-only, user Audio Mode, pause, buffering without progress or a stale item. Emit a diagnostic reason first; only hand off to the other engine once the failure is positively classified and the current source identity still matches.
2. **Replace the single priority toggle with a per-item/per-track recovery state machine.** Preserve Nuvio's current custom renderer/AAR architecture. Track last working decoder, attempted decoder/backend and the format/source identity; keep audio and video recovery independent; cap attempts; clear state on new item or explicit user selection. Do not blacklist a codec globally.
3. **Add seek-stall observability before changing recovery behavior.** Correlate bytes received, buffered position, seek target, loading state and time spent buffering. Distinguish slow upstream delivery from a seek/read-ahead deadlock. Do not adopt Just Player Pro's 15-second/4-MiB thresholds without Nuvio measurements.
4. **Complete the ExoPlayer surface/background lifecycle review.** Compare Activity/PiP/background surface loss against the already-landed MPV lifecycle owner. Do not copy Mpv∞'s five-minute rebuild threshold or OwnTV's device-specific codec workarounds without matching Nuvio device evidence.
5. **Continue the audio-sink health review.** Compare audio progress, underrun rate, passthrough and multichannel capability. A stereo safety latch is only appropriate after proving output failure; it must not hide a genuinely silent source or discard user-selected surround output.

### Reuse and verification boundaries

- Nuvio's root license is GPL-3.0; OwnTV Core, NextPlayer and NextLib report GPL-3.0. This permits considering compatible source reuse, but does not waive file-level attribution, third-party notices or dependency/native-code provenance.
- Mpv∞ currently uses custom permission-only terms. No Mpv∞ source was copied or proposed for direct reuse in Nuvio.
- This expanded pass changed documentation only. No playback source, dependency, custom AAR, test source, build, test execution, device run or CI was changed or started.

### ExoPlayer no-first-frame diagnostics — 25 November 2026

A first reliability slice is now implemented on `main-build-testing`:

- Added `ExoVideoStartupWatchdog`, scoped to the current prepare-attempt generation. It only starts its clock while ExoPlayer is `STATE_READY`, reports `isPlaying=true`, and a video track is selected. Pause, buffering, loss of selected video, invalid monotonic time, a new attempt, or the first rendered frame disarms/resets the active window.
- Wired the watchdog into the existing `PlayerEngine.android.kt` lifecycle. The polling coroutine is keyed to the current ExoPlayer instance and is cancelled with that player/composition. The watchdog is disarmed from `AnalyticsListener.onRenderedFirstFrame(EventTime, output, renderTimeMs)`, and the event-time timeline identity must match the current prepare diagnostics identity. This is stronger than reading `currentMediaItem` from the identity-less `Player.Listener.onRenderedFirstFrame()` callback and rejects delayed first-frame events belonging to an older playlist item.
- The 20-second threshold is deliberately **diagnostic-only** and is measured from uninterrupted active playback, not from the initial network request. It logs the attempt, current position and buffered-ahead duration. It does not switch engines, change decoder priority, or interrupt playback. This threshold is a conservative initial observation window, not a benchmark-derived production recovery threshold.
- Added six focused host-test cases for selected-video gating, READY/playing gating, one-shot reporting, first-frame disarm, stale-attempt fencing, pause/buffering/track-loss resets, and fail-closed media-identity matching.
- Added `VideoFrameOutputGapWatchdog` and a `FrameMonitoringPlayerView` that attaches Media3's `VideoFrameMetadataListener` from the same view component that owns the output surface. The callback is supported by both Media3 1.8.0's `MediaCodecVideoRenderer` and `DecoderVideoRenderer`; the latter is the base of Nuvio's custom FFmpeg software renderer. The view detaches the listener when its player changes or is released, and its Compose callback is refreshed during AndroidView updates. Each listener instance captures the player it was attached to, preventing a delayed callback from a detached player being attributed to its replacement. Because the callback has no `AnalyticsListener.EventTime`, the current-item identity check remains best-effort for queued frames crossing a seamless transition within the same player; this signal is diagnostic-only and is not used for automatic recovery.
- The frame-gap diagnostic is deliberately conservative: it requires a known nominal frame rate of at least 5 fps, five seconds without another frame-metadata callback, at least two seconds of media-position progress, a selected video track, READY state and active playback. Pausing, buffering, losing the video track, seeking backwards, a new prepare attempt, or a new frame resets/re-arms the window. It logs once per gap and never changes engine or decoder selection.
- This detects a **video frame-output pipeline gap**, not proof that the physical display is frozen: Media3 calls the metadata listener when a frame is about to be rendered, not after compositor presentation. Unknown/low frame-rate streams are intentionally excluded rather than guessed.
- Added six additional host-test cases for frame-rate gating, clock-vs-frame progress, paused/buffering/audio-only exclusions, re-arming after a new frame, backward-seek reset, and stale-attempt callbacks. The host test file now contains twelve cases across both watchdog policies.

**Compatibility research:** the exact Media3 1.8.0 tagged sources confirm the metadata callback and that both hardware and decoder-based renderers handle its renderer message. Media3's public `StuckPlayerDetector` and built-in stuck-playback detection arrived in 1.9.0, so they are not available to this pinned 1.8.0 integration; no version upgrade was made. The frame-output gap policy remains app-owned and diagnostic-only.

Source commits for this slice: policy `8abb1b5d1c34f0ae53e53b0a6d8f4a2e4567a059` (subsequently simplified in `e71c6c40be30abbdec457537a401ced7800e6732`); player integration `0f20362bcb46a59f77c15ae420977fd3265298ac` (lifecycle/key refinement `543b9e92c220c17325efaab00dc4c763b6f8c5da`); final regression tests `46e168899601df9bb72a52d5241c0728d5d87222` and backward-seek coverage `ee27a90834b46706e0af1f587adec2a9da16eb08`; frame identity limitation comment `d4d497f6caf7fd51f4b09362cc65f8ea701d169d`; per-player listener ownership fix `27dd39d9b0287e4ac2b191db418ba1a8c2d32a72`.

**Verification boundary:** source, tests, dependencies and the existing notes were re-fetched from the live branch. The comparison against `e9afc4cf62760177185f0514204ddf972df8d7a9` contains the existing startup-watchdog files plus the frame-gap helper, player integration and this notes update; no dependency files changed. Media3 remains at 1.8.0. The twelve host tests are authored but unexecuted, and no build, CI or device run was started, per the standing authorization restriction.


### Additional player-ecosystem review — 25 November 2026

This follow-up reviewed new phone/tablet clients and playback stacks not covered in the first comparison. The detailed source comparison is kept in `docs/engineering/player-decoder-recovery-comparison-2026-11-25.md`; this canonical notes entry records only the decisions and updated priorities.

- **Sashimi Android** (`bitstorm-labs/sashimi-android`, MIT; pushed 24 November): a new native Kotlin/Compose Jellyfin client for phones/tablets. Its pure `PlaybackRecoveryPlan` separates STALL/NETWORK from DECODE/SOURCE/OTHER and bounds recovery attempts. Its recovery ladder relies on Jellyfin server-side direct-play/transcode negotiation and bitrate tiers, so it is not directly transplantable to Nuvio's addon/debrid stream sources. The useful transferable principle is to keep failure categories and recovery budgets explicit; Nuvio's existing error policy already does part of this.
- **Silo Android** (`Silo-Server/silo-android`, AGPL-3.0; pushed 24 November): a phone + TV client with unusually detailed Media3 infrastructure. Reviewed its `PlaybackPreflightListener`, selected-track capability detector, network snapshot monitor, retry helper, timeline seek policy, seek-error classifier and teardown gate. Its preflight validates selected audio/video against the currently planned route and live output/display capability. Nuvio already has display-aware HDR selection and per-track renderer fallback, so copying a second preflight layer would duplicate responsibilities. Its network retry helper waits for connectivity and uses bounded exponential delays; that helper belongs to Silo's session/network recovery and is not evidence that an indefinitely retrying media DataSource is safe. Its seek classifier is covered by unit tests, but repository code search surfaced the helper and tests rather than a live call site; treat it as a policy example, not proven production behavior.
- **Jellyfin Android** (`jellyfin/jellyfin-android`, GPL-2.0-only; pushed 24 November): the integrated native Media3 player is part of a larger web-wrapper client. Source review covered `PlayerViewModel`, `MediaSourceResolver`, `TrackSelectionHelper` and `DeviceProfileBuilder`. Its useful patterns are server-informed source negotiation, explicit distinction between in-player track switches and source restarts, and runtime codec/device capability reporting. Its decoder fallback is primarily an initialization-time hardware/software selection and does not supersede Nuvio's custom renderer stack. GPL-2.0-only source is not a direct reuse candidate for this GPL-3.0 project.
- **Nexio** (`johnneerdael/nexio`) was found through its technical documentation, which describes progressive-only VOD caching, parallel HTTP range reads and warm-ahead gated until first frame/rebuffer recovery. The repository is archived and Android-TV-first, so it is not an up-to-date implementation baseline. Nuvio already has selective progressive caching, native read-ahead and post-first-frame warm-ahead constraints; no parallel downloader or cache policy was copied.
- **MediaMP** (`open-ani/mediamp`) is a useful Compose Multiplatform abstraction reference, but its Android backend remains ExoPlayer; MPV is used on desktop JVM. It does not provide a superior Android dual-engine architecture.

#### Nuvio priority status after the 25 November cycles

The earlier ranked actions below are now status-tracked so they are not repeatedly proposed as untouched work:

1. **No-first-frame and frame-output gap observability — implemented, diagnostic-only.** The selected-video/READY/playing gates, source/attempt fencing and rendered-frame metadata observation are present. Automatic cross-engine recovery remains intentionally unimplemented until the signal is proven and measured.
2. **Per-item/per-track decoder recovery — partially implemented.** Audio and video renderer-priority overrides are now independent and covered by source-level regression tests. A complete last-known-good decoder-mode history, per-item failed-mode set and format/source identity state machine has not been added.
3. **Seek-stall observability — partially implemented.** Nuvio records seek target and prolonged post-seek buffering, but does not yet correlate the seek window with bytes received and buffered-position movement as Just Player Pro's diagnostic approach does. A seek-specific same-route recovery policy is only a research candidate; any implementation must require a current seek intent and matching source generation, and must exclude ordinary network, decoder and audio-sink failures.
4. **ExoPlayer surface ownership — source audit complete; no confirmed detach defect.** The Compose `AndroidView` uses no `onReset` (so it is not opted into view reuse); a player-keyed disposal effect already detaches the exact player, removes listeners and cancels subtitle work; `FrameMonitoringPlayerView` owns and replaces its per-player frame metadata listener; the Activity observer pauses outside PiP and releases the player when the owning composition is disposed. Official Media3 guidance and issue #3011 do not establish a missing synchronous surface-clear requirement. The remaining question is whether a stopped, non-PiP Activity retains a live composition/player/decoder longer than intended; this needs a device lifecycle/resource trace before any release/recreate change.
5. **Audio-sink health review — still open.** Do not add an automatic stereo safety fallback without evidence that distinguishes sink failure from intentionally silent content and respects user-selected passthrough.

No source code, dependencies, custom AARs, tests, builds, CI or device playback were changed or started in this research/documentation increment.


### ExoPlayer lifecycle audit outcome — 25 November 2026

The Activity/PiP/Compose-owned surface audit is recorded in `docs/engineering/player-decoder-recovery-comparison-2026-11-25.md`. The important correction is that the ExoPlayer path is not missing player detachment: the existing `DisposableEffect(exoPlayer)` clears `PlayerView.player` when it still owns that player, removes player/analytics listeners, cancels jobs and stops sidecar subtitle work. `FrameMonitoringPlayerView` separately detaches the previous frame-metadata listener when its player changes. The `AndroidView` has no `onReset`, so Compose view reuse is not enabled for this player view.

The lifecycle observer restores requested playback on `ON_START`, pauses on `ON_STOP` except while in PiP (and pauses if finishing), and releases ExoPlayer when the owning composition is disposed. Media3's Compose surface documentation and the maintainer response on issue #3011 do not support adding an unconditional synchronous clear or a duplicate `onRelease` detach as a generic fix. The current PlayerView/ExoPlayer surface ownership should be preserved.

The only remaining evidence-led question is whether a non-PiP Activity stop leaves the composition/player/decoder retained for a material length of time. This is not yet proven to be harmful or unintended. Measure Home/app-switch, PiP, player-route navigation and Activity finish on device, including composition disposal, player release, codec allocation and return latency, before changing release/recreation policy. No source code, dependencies, tests, builds, CI or device runs were changed or started in this audit.


### External project review — sukerxi Jellyfin Android with MPV — 25 November 2026

Reviewed [sukerxi/jellyfin-android-with-mpv](https://github.com/sukerxi/jellyfin-android-with-mpv), current `main` HEAD `886300bc68a2fd2e14466d020c8568491d00821c` (20 November), release `3.0.0-68` (20 November). This is a Jellyfin Android fork with MPV and ExoPlayer backends, not a generic Nuvio/addon player. Its declared license is GPL-2.0-only; do not copy its source into Nuvio's GPL-3.0 project without separate permission/legal review.

Source review covered `MpvCore`, `MpvPlayer`, `PlaybackStallWatchdog`, its 15-case virtual-scheduler test, `PlayerViewModel`, `QueueManager`, `MediaSourceResolver`, `PlayerGestureHandler`, `MpvConfigManager`, the version catalog and build dependencies. Key decisions are recorded in the existing `docs/engineering/player-decoder-recovery-comparison-2026-11-25.md` (no duplicate document created):

- **Progress-based MPV stall watchdog — important new candidate.** The fork found an MPV HLS outage where segments repeatedly failed, `paused-for-cache` was not reliable, audio underruns continued and media position crawled by milliseconds. Its policy samples every 3 seconds, first waits for five healthy warm-up intervals after first frame, then reports after five consecutive samples below 15% of expected media progress (scaled by playback speed). Pause/stop cancels, seek re-baselines, new item resets; it stops the old MPV file before exposing a timeout so old segment retries do not continue beside fallback. Its author reports 15 virtual-scheduler tests passed and one API 34 emulator/Jellyfin 720p HLS failure/recovery test. These thresholds are scenario-specific and must not be copied into Nuvio. Compare this signal with Nuvio's existing first-frame/frame-metadata gap diagnostics and current MPV position observability before implementation.
- **First-frame-driven seek HUD — high-value UX reference.** It waits on a shared StateFlow tick advanced by MPV `PLAYBACK_RESTART` or ExoPlayer `onRenderedFirstFrame`. The fork experimentally rejected `onPositionDiscontinuity(SEEK)` because it can fire synchronously before the frame returns. This is a better semantic signal for dismissing a seek overlay, provided Nuvio fences callbacks by active source/player generation.
- **Surface size coalescing — benchmark candidate.** The fork applies a 32 ms settle window because each mpv `android-surface-size` change rebuilds VO/EGL/swapchain. Nuvio's native surface owner already has stronger generation and teardown barriers, but currently forwards accepted size changes immediately. Only add a Nuvio-native debounce if device traces show repeated resize-triggered VO rebuilds or visible rotation stutter; keep first attach immediate and generation-safe.
- **MPV IPC threading — compare, don't duplicate.** The fork serializes native calls on one background executor and caches hot properties to keep Media3 `getState()` reads off the mpv core lock. Nuvio already has a single-thread MPV dispatcher, surface mutex and generation fencing; inspect its property-read path before proposing further threading or caching.
- **Jellyfin-specific fallback is not portable.** Its direct play → direct stream → transcode retry ladder requires Jellyfin PlaybackInfo and server-side transcode negotiation. Nuvio's arbitrary addon/debrid sources do not share that contract. Only bounded attempts, resume-position preservation, stop-before-retry and source-generation ownership are transferable principles.

The fork pins Media3 1.11.1 and `dev.jdtech.mpv:libmpv:1.1.0` (commented as mpv 0.42.0 + FFmpeg 9.0.2), with AGP 9.4.0/Kotlin 2.4.20. This does not override Nuvio's Media3 1.8.0/custom-AAR compatibility gate. No Nuvio source, dependency, test, build, CI or device playback was changed or started in this review.

### MPV playback-progress stall detection — 25 November 2026

A Nuvio-native, diagnostic-only MPV media-clock watchdog is now integrated. It samples the existing snapshot every three seconds, scales expected progress by playback speed, requires five healthy warm-up samples, and reports once after five consecutive under-progress samples. It is fenced by the current prepare attempt and gated by MPV playback restart, user pause, seek and EOF state. It does not depend on `paused-for-cache`, and it does not stop playback or initiate fallback. The polling job is cancelled with the existing observer effect. Five host regression tests were added but not executed; no build, CI or device run was started. Details and rationale are in `player-decoder-recovery-comparison-2026-11-25.md`.

Follow-up audit: MPV progress monitoring now avoids native snapshot reads while idle, user-paused, seeking or after END_FILE, and keeps cache-stall sampling active. The speed-scaling test now exercises the actual 2x under-progress threshold. See the dated player decoder comparison note for details. Not built or executed.


### HDR/Dolby Vision diagnostics and decoder-lifecycle review — 25 November 2026

- Added a format-boundary-only HDR/DV diagnostic in the existing Media3 AnalyticsListener. It logs the signalled MIME/codec, dimensions, frame rate, color space/range/transfer, bit depth, static-HDR-metadata presence and known decoder name. No per-frame logging or dependency was added. This proves Media3's input format metadata only; physical DV output still needs device/display OSD validation.
- Verified AndroidX Media issue #3379: secure Amlogic decoder NO_MEMORY is device/resource related; upstream recommends correct player.release() at playback end/background. Nuvio's player disposal already detaches its owned PlayerView player, removes listeners, cancels scoped work and releases ExoPlayer. No unconditional background teardown was added because PiP/resume semantics must remain intact until device traces prove a leak.
- Verified AndroidX Media issue #3148 maintainer guidance: paused audio playback should generally retain foreground-service status for up to ten minutes after pause, rather than stop the service immediately. Nuvio's Activity-owned video player does not share that service contract. No generic decoder-error 4003 retry was added; a reproduced Nuvio lifecycle/error case is required before a bounded, generation-fenced prepare retry is safe to justify.
- AndroidX Media PR #3422 / issue #3421 remains the upstream mid-stream decoder-recovery proposal. Nuvio keeps its existing initialization-time decoder fallback and defers app-level mid-stream decoder rebuilds until upstream support lands or a reproducible Nuvio-specific failure validates a safe workaround.
- Media3 remains pinned to 1.8.0 with the custom AAR set; no alias-only version bump. Dolby Vision under-report remains a device-validation task, and the existing frame-rate policy needs no code change.
- Detailed source evidence and interpretation boundaries are in player-decoder-recovery-comparison-2026-11-25.md. No build, compiler, tests, CI or device validation was run.


### Reddit-inspired playback timeline improvement — 25 November 2026

Reviewed Reddit's Android video-player rewrite and follow-up engineering material against Nuvio's main-build-testing implementation, current Media3 guidance, and the existing cache/decoder/lifecycle engineering records.

**Adopted**
- Frame-synchronised timeline interpolation in the common Compose player timeline and the legacy seekbar.
- Interpolation is based on withFrameNanos, the latest 250 ms playback snapshot position, and the current playback speed.
- Animation is only eligible while playback is active, the duration is known and positive, the timeline is not being interacted with, and playback speed is finite and positive.
- Known duration is a hard upper bound; unknown duration is not fabricated. Invalid elapsed time/speed does not advance the displayed position; arithmetic saturates safely.
- Frame-driven state stays inside the timeline components. The existing 250 ms snapshot publication continues to serve diagnostics, buffering, watch-progress and the rest of the player UI.
- Frame callbacks update presentation state only. They do not invoke player APIs, seek, alter load control, or issue network requests.

**Not adopted / deferred**
- No Reddit-style multi-player pool or READY-player prewarming. Reddit's feed-first workload keeps several candidate videos ready; Nuvio's normal playback is one active content video, with hardware-decoder limits and custom renderer/audio/subtitle pipelines. A generic pool risks competing for decoder slots.
- No aggressive or speculative provider prefetch. Reddit's own experiments found parallel HTTP latency costs; Nuvio does not have a stable, source-known next-media item in all provider flows.
- No DefaultPreloadManager integration yet. It requires shared stateful MediaSource ownership, playback looper, media-source factory, renderers, track selector and load control. Nuvio's custom components need a separate integration design around a concrete next-item use case.
- No cached MediaSource sharing. Nuvio creates per-prepare Blu-ray/merged sources and does not currently establish Reddit's cross-player source/looper bug.
- No extra cache initializer or cache prewarm thread. The existing lazy selected-DataSource path defers cache-backed DataSource construction to DataSource.open() on the Media3 Loader worker. Media3 1.8.0 SimpleCache starts its own index/directory initialization thread; the earlier duplicate wrapper was correctly removed.
- No Media3 version/AAR change. gradle/libs.versions.toml remains at AndroidX Media3 1.8.0; the custom AAR family is fingerprinted by scripts/tests/test-media3-custom-aar-compatibility.sh, with seven required hashes and API constraints. An alias-only upgrade to 1.11.x/1.12.x would not replace the bundled ExoPlayer/common/extractor/UI binaries and could produce a mixed API/runtime graph. A future upgrade requires verified source/patch provenance, rebuilding the complete aligned AAR family, refreshing fingerprints and performing the authorized compatibility/device matrix. This is also why Media3's newer PlayerTransferState API is not used.

**Files changed**
- composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/PlayerTimeline.kt
  - Added shouldAnimatePlaybackTimeline(...).
  - Added pure interpolatePlaybackPositionMs(...).
  - Added rememberFrameSynchronizedPositionMs(...) using produceState + withFrameNanos.
  - Wired the common timeline slider and seek-preview overlay to the frame-driven position.
- composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/PlayerControls.kt
  - Passed playback state and speed into the legacy seekbar.
  - Wired its slider, tap-to-seek current-position reference, preview and optional time row to the frame-driven position.
- composeApp/src/commonTest/kotlin/com/nuvio/app/features/player/PlayerTimelineInterpolationTest.kt
  - Added contracts for normal/fractional speed, pause/interacting/unknown-duration/invalid-speed eligibility, negative elapsed time, duration clamping, negative position and overflow saturation.
- Design and plan: docs/superpowers/specs/2026-11-25-reddit-playback-principles-design.md and docs/superpowers/plans/2026-11-25-reddit-playback-principles.md.

**Verification status**
- Changed Kotlin files, imports, function signatures, the only legacy seekbar call site, test source, Media3 version alias and the existing custom-AAR compatibility guard were re-fetched from GitHub and statically inspected.
- The test source was authored before the corresponding interpolation/eligibility implementation, but the focused common test has not been run; a RED result is therefore not claimed.
- No Gradle task, compilation, test, build, CI, benchmark, APK/AAB or device playback was run. Compilation and runtime behavior remain unverified until separately authorized.


### Reddit-inspired decoder recovery improvement — 25 November 2026

Added a codec-specific retry layer to complement the existing per-track renderer-priority fallback, using APIs confirmed in AndroidX Media3 1.8.0 source.

- Extract failed codec identities from Media3's MediaCodecDecoderException.codecInfo and MediaCodecRenderer.DecoderInitializationException.codecInfo, including nested initialization fallback exceptions.
- Keep exclusions local to the active source/player session and separate for audio and video. The set is thread-safe because Media3 calls the selector from the playback thread while the UI/player callback triggers a replacement.
- Limit codec-specific exclusions to two distinct codec identities per track/source.
- Filter only candidates returned by the exact active MediaCodecSelector.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder) query. Do not derive query requirements from MediaCodecInfo.secure or MediaCodecInfo.tunneling, which are capability fields rather than necessarily the original query flags.
- If filtering would remove all candidates for a query, return the original list. That leaves the existing renderer-priority and software/FFmpeg fallback paths available.
- Preserve audio track, subtitle track, playback speed and current playback position before rebuilding. The existing priority fallback reuses this same preservation helper.
- Applied the wrapper to the platform video renderer and audio renderer while retaining Nuvio's Dolby Vision soft-match renderer and Dolby-free audio selector.

**Files**
- Added composeApp/src/androidMain/kotlin/com/nuvio/app/features/player/FailedMediaCodecSelector.android.kt.
- Added composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/player/FailedMediaCodecSelectorTest.kt.
- Updated composeApp/src/androidMain/kotlin/com/nuvio/app/features/player/PlayerEngine.android.kt.

**Verification**
- Confirmed the exception fields, selector API, decoder-info MIME/name, and exact Media3 1.8.0 API surface against AndroidX Media 1.8.0 source.
- Added Robolectric host-test source for codec identity, query filtering, empty-result fallback, bounded/deduplicated exclusions, and extraction from initialization/decode failures.
- The new host tests have not been executed. No compile, Gradle, build, CI, benchmark or device playback was run. This is source-level implementation, not a proven device-level recovery result.


### Bluetooth DVC feasibility — 28 November 2026

Reviewed Poweramp DVC against Android public audio APIs, Poweramp guidance and current user reports, Apple Settings guidance, and Nuvio playback code.

- **Do not add a generic DVC toggle.** Android has no universal public API to force a direct hardware volume path for arbitrary Bluetooth outputs. Poweramp documents device/firmware dependencies and Absolute Volume conflicts, including Android 17 Bluetooth silence regressions.
- Nuvio ExoPlayer already detects Bluetooth output and prefers FFmpeg with stereo 2.0 downmix. This is more directly relevant to movie dialogue on stereo headphones/speakers; this review does not claim the same policy for libmpv.
- Keep Audio passthrough and tunneled playback separate; neither is DVC. Do not add Shizuku, root/hidden APIs, system-setting mutation or a dependency to imitate it. Leave Android media volume and Bluetooth Absolute Volume under system/user control.
- Revisit only if a public Android API can safely expose and control the active route, followed by measured A/V-sync and real-device compatibility testing.

Documentation-only decision. No Kotlin, settings, dependencies, tests, builds, CI or device playback were changed or run.


### Optional startup logo animation — 28 November 2026

- Added a device-local, off-by-default **Skip startup logo animation** preference in Appearance → Display. It is persisted in app-private Android SharedPreferences / iOS NSUserDefaults, is intentionally not profile-scoped or synced, and is searchable under Appearance.
- When enabled, Nuvio shows a static wordmark instead of the decorative Compose intro animation and releases only the intro's startup hold immediately. Authentication, profile cache loading, profile choice, PIN/biometric checks, and the profile-to-main transition remain unchanged.
- The preference also respects the system Reduce Motion / animator-disabled setting (Android API 26+ via public ValueAnimator.areAnimatorsEnabled and API 24–25 via the read-only public animator-scale setting; iOS via the public UIKit UIAccessibilityIsReduceMotionEnabled() binding). No system setting is changed, no permission or dependency is added, and the OS-managed splash screen remains under platform control.
- Apple HIG recommends purposeful, optional and brief motion, and avoiding making users wait for recurring animation. Android's SplashScreen guidance recommends logo motion no longer than 1,000 ms and says it must be comfortably skippable. Search for recent community consensus did not establish a reliable majority preference; no such claim is made. Maintained Jellyfin Android uses the platform splash rather than requiring a separate branded Compose intro.
- Regression sources added for default-off policy, user/system skip, gate release, settings search anchoring and unknown-key fallback. Not executed. No Gradle compile/test/build/CI/device run was started.

Sources: Apple HIG Motion https://developer.apple.com/design/human-interface-guidelines/motion ; Apple Accessibility https://developer.apple.com/design/human-interface-guidelines/accessibility ; Android SplashScreen https://developer.android.com/develop/ui/views/launch/splash-screen ; Android ValueAnimator https://developer.android.com/reference/android/animation/ValueAnimator ; Apple UIAccessibility Reduce Motion https://developer.apple.com/documentation/uikit/uiaccessibility/isreducemotionenabled ; Jellyfin Android https://github.com/jellyfin/jellyfin-android .


## Home hero neighbour artwork prefetch — bounded request lifetime (7 December 2026)

The Home hero's previous/next artwork prefetch used bounded pixel sizes but did not own the Coil requests it enqueued. The effect was keyed by `pagerState.settledPage`; every settled-page change restarted the effect, while each `ImageLoader.enqueue` return value was ignored. The resulting requests could continue after their pages left the adjacent-page lookahead window.

Changed:
- Build the per-item hero request targets with the existing URL selection, measured size and crop/fit rules. Use the resulting target-list equality as the effect key, so changes to ratings/title/synopsis do not restart unchanged artwork prefetch.
- Collect settled-page changes in one `snapshotFlow` effect.
- Track Coil 3.6.3 `Disposable` handles by exact target identity (URL, pixel dimensions and scale).
- Retain requests for the visible page and its previous/next neighbours, cancel requests beyond that window, de-duplicate shared artwork, and dispose remaining work when the effect leaves composition. Only the neighbours are enqueued; the current page is retained if it was previously prefetched.

Preserved previous/next page selection, pager wrapping, artwork and logo precedence, full-bleed/card behaviour, actual visible `AsyncImage` loading, trailer resolution, shared Home metadata ownership, catalogue poster prefetch and Continue Watching prefetch.

Evidence: Coil 3.6.3 `ImageLoader.enqueue` returns `Disposable`; its `dispose()` cancels request work and releases resources. The existing poster-row prefetcher already uses the same bounded-window lifecycle pattern. References: https://github.com/coil-kt/coil/blob/3.6.3/coil-core/src/commonMain/kotlin/coil3/ImageLoader.kt ; https://github.com/coil-kt/coil/blob/3.6.3/coil-core/src/commonMain/kotlin/coil3/request/Disposable.kt ; https://developer.android.com/develop/ui/compose/side-effects#snapshotFlow .

Added common regression cases for page mapping, wrapping, shared-target de-duplication, retained requests and stale-request cancellation, plus a shell source guard wired to the existing startup-readiness aggregate. No test, compile, build, CI, APK, device trace or benchmark was run; no numerical performance gain is claimed.


## Home hero metadata — visible-window loading and shared-cache reuse (7 December 2026)

The shared Home hero metadata loader previously received the entire carousel (up to eight entries), even though the pager renders only the previous, current and next page. It also checked only its own Home cache before calling MetaDetailsRepository.fetch, missing details already cached elsewhere in the app.

- Move the load effect into HomeHeroSection and schedule only unique item identities in the rendered previous/current/next window.
- Retain loaded metadata for the full carousel, so an off-window item's completed result remains available when the user swipes to it.
- Check MetaDetailsRepository.peek(type, id) before fetching; this reuses completed details loaded by other app surfaces.
- Key the effect by stable item identities and rating settings, not metadata-rich model values, so hydration-only updates do not restart the same work.
- Remove per-HeroContentBlock detail requests and keep the existing trailer-specific lookup gated to enabled in-app trailer playback.

Regression coverage: visible-window mapping, first-page/single-item/empty-window boundaries, global cache reuse, synopsis/release fallback and title-language presentation. Android Startup Benchmark Contract and Android host regression CI passed on 7 December 2026. No device benchmark or measured performance improvement is claimed.