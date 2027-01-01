# Application work comparison

[Home, stream selection and playback experiments](JOURNEYS.md) cover the next production changes.

This local experiment compares Android host implementations from `21f34a6a9` and `26087bd77`. Its primary question is whether eliminating repeated work saves CPU and allocation across a fixed mix. It cannot establish app-wide latency or energy savings. The [paired Android journey](../README.md) remains the physical-device check for launch and first scroll.

## Replication after the journey changes

The [equal-work replication](integrated-equal.csv) at the second production checkpoint `5e2a49ffc` repeated the original workload against `21f34a6a9`. It showed −61.6% paired thread CPU and −69.7% allocated bytes. The unchanged-code comparison remained inconclusive (−4.9%, identical allocation), and rollback registered a regression (+166.7% CPU and +230.0% allocation). The host now exercises the third class loader after each pair. The [journey report](JOURNEYS.md) describes the failed control that led to this change. The historical results below predate that correction.

## First Android build

The full production source task `:composeApp:compileAndroidMain` passed with JDK 27, Kotlin 2.5.0 and AGP 9.5.3. The four pinned ExoPlayer publication files passed the repository verifier. The cached Sherpa 2.0.4 AAR matched the SHA-256 from the build file, so the redundant download task was excluded locally. All 210 focused JUnit tests passed against these fresh classes, plus 39 existing paired-runner tests and two stream UI source checks. The host test run emitted an Android Log stub warning. These checks do not exercise Android rendering.

[Integrated replication](integrated.csv) recompiles both arms against the newly built Android production classes. It measured **65.7% lower paired thread CPU time and 69.7% fewer allocated bytes** for the mix. Reversing the change raised CPU 167.2% and allocations 230.0%, triggering a regression. The unchanged-code comparison remained inconclusive (+5.9% CPU, identical allocations). Save, restore, poster checks, stream classification and the late audio query cleared both counters. The individual calendar and Continue Watching rows stayed inconclusive, as did old-format restore, cached lookup, every-calendar-reply-changed and frame ingestion. Compare the earlier run below to see how individual CPU decisions vary.

A separate size check ran AGP's D8 9.5.29 with min API 24 on the selected production classes from the earlier paired run, excluding fixtures and adapter. The unshrunk DEX grew by 4,864 bytes (555,616 to 560,480). Final R8 output, installed size and retained heap remain unmeasured.

## Earlier comparison

Paired median changes on the second run, from [paired.csv](paired.csv). Negative means lower cost. The decision applies to both counters together for each row.

| Operation | Thread CPU | Allocated bytes | Joint decision |
| --- | ---: | ---: | --- |
| Combined workload | −56.5% | −69.7% | Improvement |
| Same original code in independent loaders | +2.2% | 0% | Inconclusive |
| Reverse the combined change | +178.4% | +230.0% | Regression |
| Encode history | −52.2% | −40.0% | Improvement |
| Decode a snapshot from the same revision | −49.7% | −48.3% | Inconclusive |
| Decode the same legacy snapshot | −4.2% | 0% | Inconclusive |
| Select Continue Watching | −22.1% | −13.4% | Inconclusive |
| Check watched badges | −48.3% | −76.3% | Improvement |
| Classify uncached streams | −63.0% | −33.0% | Inconclusive |
| Revisit cached streams | −5.9% | 0% | Inconclusive |
| Mixed calendar replies | −74.8% | −79.9% | Improvement |
| Every calendar reply changes state | −2.1% | +608 B | Inconclusive |
| Query a late audio window | −98.5% | −97.9% | Improvement |
| Record 8,192 new frames | −11.1% | +8 B | Inconclusive |

The combined workload went from 9,240,768 to 2,800,560 allocated bytes. The calendar contributes 4,846,112 of the 6,440,208 bytes saved. The mix intentionally gives calendar refresh substantial weight. Users who never open it will see a different distribution. The history fixture encoded to 145,249 UTF-8 bytes versus 338,270 previously. Old data retains its old cost until the next regular save. No migration or additional write was introduced.

[The exploratory run](exploration.csv) measured −58.7% CPU and −69.7% allocation on the mix before the negative-position correction, calendar publication retry and expanded checks. It also rejected the rollback and left the same-code control inconclusive. All three runs share a workload and order seed. Keep them separate. CPU was noisy on the shared two-core host with concurrent builds. In particular, do not claim the large stream or restore CPU estimates as confirmed. An inconclusive control leaves possible harm unresolved.

## Reproduce

Replay any file with Python 3.11+ from the repository root.

```sh
python3 -B benchmarks/android/host/replay.py benchmarks/android/host/integrated-equal.csv
python3 -B benchmarks/android/host/replay.py benchmarks/android/host/integrated.csv
python3 -B benchmarks/android/host/replay.py benchmarks/android/host/paired.csv
python3 -B benchmarks/android/host/replay.py benchmarks/android/host/exploration.csv
```

For new measurements, use a trusted Linux checkout, JDK 27, Kotlin 2.5.0 and the Gradle dependency cache and classes from an Android host build. Use the same classpath for both revisions. To obtain it during a local host test, an optional init script can write the resolved classpath outside the repo.

```sh
work=$(mktemp -d)
cat > "$work/host.gradle" <<'GRADLE'
allprojects {
    tasks.withType(org.gradle.api.tasks.testing.Test).configureEach {
        if (path == ':composeApp:testAndroidHostTest') {
            doFirst { new File(System.getenv('HOST_CP_FILE')).text = classpath.asPath }
        }
    }
}
GRADLE
export HOST_CP_FILE="$work/classpath"
./gradlew --no-configuration-cache -I "$work/host.gradle" :composeApp:testAndroidHostTest \
  --tests '*WatchProgressRulesTest' -Pnuvio.android.distribution=full -Pnuvio.ios.distribution=appstore
export HOST_CLASSPATH="$(cat "$HOST_CP_FILE")"
benchmarks/android/host/compare.sh 21f34a6a9 > "$work/results.csv"
python3 -B benchmarks/android/host/replay.py "$work/results.csv"
```

All runs used cached Android host dependencies. The first two runs used compiled app classes from the Cloud cache (older checkout `d6b2c71f8`, overridden with `APP_CLASSES`). The script explicitly recompiles the selected Kotlin sources of both revisions with the same compiler, plugins, and supporting classes. It reads the candidate from disk. Review the file list when expanding coverage. The legacy calendar adapter reproduces its former inline callback under a current generation and cache key. The measured calendar scope includes the merge and destination check, excluding the flow write, scheduling, persistence and remote fetch. The host runner never contacts a provider.

## Design and limits

* Each arm has an isolated class loader and fixtures. A third loader runs the unchanged baseline. Before timing, compare decoded rows, stream descriptions, every calendar state and 512 seeded histories with duplicate identities, ties, aliases and malformed positions. Every timed pair must also match its result checksum.
* One mix runs restore and selection over 480 rows, 120 poster checks, ten calendar replies over 120 saved series, 64 release classifications, one audio query after seeking, then a save. These are separate calls with fixed synthetic inputs. Two replies change state, two fail and six are empty. The late audio window covers frames 220,000 through 221,874. The controls separately cover unchanged-format reads, cache hits, all-changing calendar replies and extra work on the recording path.
* Six warm-up rounds precede 24 measured pairs. Shuffle cases and flip arm order independently per case using seed 819963. Use JDK thread CPU and allocated-byte counters with synchronous tier-1 compilation. Small operations use 12 repeats per sample. Never count them as independent observations. Replay the complete window with the existing paired decision rule on log ratios and a factor of 1.05. Its order and single-spike checks can veto large median effects. Each row is a separate exploratory comparison. There is no family-wise claim across scenarios or assertion that shared-process samples are independent.
* Heap allocation traffic differs from retained memory. ART, Android regex implementations, storage writes, rendering, network, GPU, GC pauses and thermal effects need separate evidence. A smaller output and fewer redundant resolutions are directly observable. Timing transfer needs a physical Android comparison. Keep the existing CI and device gates. See [Android benchmarking guidance](https://developer.android.com/topic/performance/benchmarking/benchmarking-overview), [startup analysis](https://developer.android.com/topic/performance/appstartup/analysis-optimization) and [Grambow et al. on microbenchmark coverage](https://arxiv.org/abs/2212.09515).
