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

### Results

Paired median changes on the JDK host, 24 pairs per case. The combined workload includes the Home and picker stages. Each conclusion evaluates both thread CPU time and allocated bytes. A smaller value means less work.

| Reference | Case | CPU | Allocated bytes | Joint result |
| --- | --- | ---: | ---: | --- |
| [Original](journeys/21f34a6a9.csv) | Combined | −75.4% | −45.2% | Improvement |
| Original | Home | −76.3% | −25.9% | Improvement |
| Original | Picker | −73.7% | −51.9% | Improvement |
| [Previous optimization](journeys/e5a6e3f28.csv) | Combined | −75.9% | −45.1% | Improvement |
| Previous optimization | Home | −73.1% | −25.1% | Inconclusive |
| Previous optimization | Picker | −74.8% | −51.9% | Improvement |
| Previous optimization | Local history | −6.5% | −2.4% | Inconclusive |
| Previous optimization | All providers already ready | −6.5% | −2.5% | Inconclusive |
| Previous optimization | All lists rebuilt on every update | +4.6% | +0.3% | Inconclusive |

Allocation per mix fell from 2,171,080 bytes originally and 2,164,832 previously to 1,189,016. Recreating every stream list adds 4,440 bytes over the prior picker. That scenario defeats the identity check. The small-history, one-title, no-mapping, publication-only and empty cases all remained inconclusive. The separate Home result against the previous optimization failed the joint rule despite its large median change. The raw files include every case.

**An experiment that failed.** In the first reverse runs the unchanged candidate appeared to regress by 71.6% and 64.6% on CPU with identical allocation. Only the unchanged control loader skipped most workloads. The runner now exercises the third loader once after each timed pair, including during warm-up, and verifies its checksum. It pays an extra execution per pair on the host. Android CI sampling and thresholds are unchanged. Replaying historical CSVs does not retroactively fix their controls.

With equal work, same-code CPU medians were −3.1% and +8.2% in the forward runs and −2.2% and −4.8% after reversing loader roles. All four controls were inconclusive with identical allocation. In fresh JVMs with the candidate loaded first, replacing it with the [original](journeys/21f34a6a9-reversed.csv) or [previous version](journeys/e5a6e3f28-reversed.csv) registered a regression. The within-run rollback controls agreed. The order seed and fixture are shared. Treat the results as evidence of work eliminated in this fixture. They cannot establish a percentage improvement in app latency, jank, battery life or physical Android memory use.

### Reproduce and resume

The production checkpoint is `5e2a49ffc` on `perf/android-work-reduction`. The branch also contains the harness and raw results. The full `:composeApp:compileAndroidMain` task passed, followed by 311 focused JUnit tests against the fresh Android classes. The host emitted a non-fatal Android Log stub warning. The paired harness compiled each revision's selected Kotlin files against common supporting Android classes from `e5a6e3f28`. It reused the same candidate JAR across the two comparisons. To run locally, see [classpath setup](README.md#reproduce). Set `APP_CLASSES` to a saved Android main classes directory to pin supporting classes. Otherwise the script uses the current build.

```sh
dir=benchmarks/android/host
for file in "$dir"/journeys/*.csv; do
    python3 -B "$dir/replay.py" "$file" --journeys
done
python3 -B -m unittest discover -s benchmarks/android -p 'test_*.py'

# Fresh comparisons after classpath setup. Use trusted revisions and an idle host.
for base in 21f34a6a9 e5a6e3f28; do
    "$dir/compare.sh" "$base" --journeys > "$work/$base.csv"
    "$dir/compare.sh" "$base" --journeys --reverse > "$work/$base-reversed.csv"
done
```

**Next validation on Android.** No attached device or KVM was available in Cloud. Use the existing [paired Android protocol](../README.md) on the same physical phone with fixed local fixtures, first comparing the branch with `e5a6e3f28`. Keep the launch and first-scroll checks. Add traces for the first usable Continue Watching tile, time to a selectable stream while providers finish, late provider reorder, playback threshold crossings and retained heap after leaving the picker. Include one provider, many providers, changing lists, profile switches and local-only history. Check frame overruns, first frame of playback and network request counts separately before making a user-visible speed claim.
