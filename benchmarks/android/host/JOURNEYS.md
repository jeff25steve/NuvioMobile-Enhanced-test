# Home, streams and playback on Android

The second pass starts from `e5a6e3f28` on `perf/android-work-reduction`. The original comparison point is `main-build-testing` at `21f34a6a9`. All experiment data is synthetic and local.

## What changed

* Home used to treat a progressive save as an input change. The new session belongs to one active visit, profile, progress source and cache generation. A save refreshes the projection while outstanding requests continue. A different owner gets new state. Changed seeds, provider readiness and connectivity still restart resolution. Initial and deferred batches publish only changed results, with a fallback if nothing was published and a retry if saving failed.
* One progress read supplies rows, hidden IDs and load state. Metadata candidates are selected before sorting so equal timestamps keep source order. The repository checks the profile, generation and source before resolving. No inactive local snapshot is needed for remote progress. Empty overlays can skip per-row lookup keys.
* The provider episode mapper receives the existing per-title index when the provider owns completion history. Local reconciliation still sees every row because two titles can share a playback ID. The 60-title, 480-row test gives a full-list mapper 480 row visits instead of 28,800, after the same initial index build. This count excludes networking and does not imply fewer requests.
* A movie's ordered recommendations are shared between the overlay and visibility effect. Only the stage and dismissal state key the effect. Watched state, metadata and the current title still invalidate the projection. Media decoding and buffering are unchanged.

## Behavioral controls

`HomeNextUpSessionTest` uses Robolectric 4.18, API 34, Compose, the production screen activity effect and Android cache storage. A suspended job stands in for outstanding requests. Each of 12 distinct persisted replies is followed by a Compose idle boundary. The original effect started 13 times and cancelled 12 times. The new effect started once with no cancellation and all 12 updates were observed. The test then changes seeds, invalidates the cache, leaves and returns, switches provider and switches profile. The test does not render the entire Home screen or count HTTP calls.

`PlayerMovieRecommendationTest` performs one initial lookup plus 28,801 reads over simulated 250 ms positions from zero to two hours. All ten results must stay in order. The old getter read 288,020 source elements. The new getter read 10. Watched keys, title, source replacement and clearing are then changed to catch stale results. These are getter calls, not observed player frame counts or wall time.

To reproduce the negative controls, use a disposable checkout of `e5a6e3f28`. Copy the two Android tests from this branch to the same paths. For Home also copy [LegacyHomeSession.kt](LegacyHomeSession.kt) beside its test, and replace `if (!running)` with `if (!running || !projection.current())` to preserve the original generation guard. The two count assertions should fail as above. The Home effect and recommendation getter in the two earlier revisions are identical.

Run the new checks from this branch with the normal Android SDK, JDK 27 and project dependencies.

```sh
./gradlew :composeApp:testAndroidHostTest -Pnuvio.android.distribution=full -Pnuvio.ios.distribution=appstore \
  --tests '*HomeNextUp*Test' --tests '*HomeScreenTest' --tests '*ContinueWatchingEnrichmentStorageTest' \
  --tests '*WatchProgress*Test' --tests '*PlayerMovieRecommendationTest' --tests '*PlayerNextEpisodeRulesTest' \
  --tests '*SmartPickerTest' --tests '*SmartStreamRankingTest' --tests '*SmartAutoPlayExecutionTest'
```

The Cloud checks used JUnitCore with the Android host classpath, cached instrumented Android jars and the existing ASM 9.11.1 jars first on the Java 27 classpath. This avoids changing the app or lowering the Java version for Robolectric.

## Stream selection

`StreamsRepository.publishAddonGroup` and scraper completions keep the row lists of unaffected providers. The picker now reuses the filter result, scores and winner for those lists during loading. It compares list identity as well as the scoring inputs. The picker reassembles rows in the current provider order before a stable sort. The original source index could be stale when an earlier provider finished late. Free-text searches bypass the cache, preserving the global Best Match. Actual autoplay and retries use their existing ranking.

The cache is per request and confined to the existing serial ranking dispatcher. A final update can use the previous cache but retains none of its groups. No new cache is kept for a search or a list above 3,000 rows. This trades transient references for fewer rescans. Retained heap on a phone still needs measurement.

`SmartPickerTest` counts input list visits for 24 providers with 80 rows each, one completed group per update. The earlier implementation read 24,000 elements. The new implementation read 1,920. This excludes sorting and constructing the displayed list, which still run. Differential checks cover every sort mode, ties, duplicate provider IDs, reordering, replacements, selection, text search, debrid, duration and filters. In a separate test the completed and oversized caches are empty.

## Paired experiment

One mix publishes a progress snapshot, selects Continue Watching, resolves 60 titles from 480 rows, then processes 12 provider updates of 40 streams each. Each arm uses the same fixed input, including equal timestamps and low-quality releases. This is a stress case for a busy profile. The two stages are sequential host calls, with no navigation, cache persistence, network, Compose drawing or media engine in the timed region. The behavioral checks above are independent of these counters.

The adapters reproduce the old and new repository call sequences around production Kotlin functions. The provider returns a fixed snapshot and episode remapping adds one to matching episode numbers. This preserves the full-list traversal of a mapping provider while removing external lookups. The picker uses real scoring and warm quality classification. Before measuring, the harness compares ordered results, missing metadata, displayed streams, winners and counts across isolated class loaders. It also checks each timed checksum. See the [paired method](README.md#design-and-limits) for sampling and decision rules.
