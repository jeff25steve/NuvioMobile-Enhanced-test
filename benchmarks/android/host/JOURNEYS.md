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
