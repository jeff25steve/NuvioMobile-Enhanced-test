# Does a different Full APK improve the first usable Home visit?

Run a randomized within-phone comparison from a checkout. The unit is a pair of cold launches with the same test APK. A is the reference, B the candidate. A positive delta means greater cost. Use the existing three-mode phone procedure to qualify Baseline Profiles and the isolated profiler for heap attribution. An app revision comparison cannot answer those questions.

See the [local application comparison](host/README.md) for paired CPU and allocation experiments on progress, browsing, streams and audio sync. Host results cannot clear the device gate.

## Run locally

Use a trusted POSIX host with Python 3.11+, JDK 27, the Android SDK with adb, apkanalyzer and apksigner on PATH, and two trusted local checkouts with standard Nuvio build inputs. In each, build the Full ARM64 variant with the same local debug key and version code. The candidate must contain PairedHomeBenchmark. Use only builds with compatible persistent storage. The installed isolated benchmark app is replaced repeatedly and its data persists. The last tested build stays installed. There is no downgrade, resign, uninstall or production-package command. This is a host-driven facility; there is no supported phone-only execution or new application dependency.

```bash
./gradlew :androidApp:assembleFullBenchmarkRelease :baselineProfile:assembleFullBenchmarkRelease \
  -Pnuvio.android.distribution=full -Pnuvio.ios.distribution=appstore
```

Connect exactly one unlocked, authorized physical ARM64 phone/tablet, API 34+ and satisfying both APKs' minimum SDK. Use the active Android owner user (user 0); neither benchmark app nor its instrumentation package may be installed in another user/profile. Prepare one of the exact com.nuvio.media.benchmark APKs with a dedicated signed-in test account, reproducible content and a populated, horizontally scrollable catalogue visible after one vertical swipe. Do not use valuable personal data. Keep network, display, power and content conditions stable. AndroidX can clear its test package media root, so the runner refuses any pre-existing contents. If prior evidence exists, preserve it and do not start a new measurement until the previous instrumentation is known to have ended and the dedicated environment is safely prepared. Keep host results in private storage outside shared folders. Run a same-build control first, then compare from the candidate checkout.

```bash
bash scripts/run-android-startup-profile-benchmark.sh compare . . build/control --device-serial SERIAL --ack-persistent-state
bash scripts/run-android-startup-profile-benchmark.sh compare ../reference . build/comparison --device-serial SERIAL --ack-persistent-state
bash scripts/run-android-startup-profile-benchmark.sh replay build/comparison
```

Replace SERIAL with the exact intended authorized adb serial. The acknowledgement confirms compatible persistent test data and that the last tested APK remains installed. Every output path must be new. A noisy, inconclusive or directional same-build control is not clearance; investigate before interpreting another run. Exit 0 means improvement or within bounds for this journey, 1 regression, 2 invalid evidence or failed calibration, 3 inconclusive. Keep failures and inconclusive runs. A timed-out or interrupted local adb client does not prove that remote instrumentation stopped. The runner retains failed-run evidence/staging rather than erasing potentially active remote output; a failure marker invalidates replay and may flag continuing remote work. Do not retry until the isolated environment is known safe. Repeated retries until success invalidate the error budget. Never upload raw results: traces, fingerprints and app data can be sensitive. The harness has no network service. The app can still use its usual network connections.

## How to read the evidence

The format-2 plan freezes independently sampled AB or BA order, APK hashes, device build and budgets before the first launch. One pinned ADB transport rechecks serial, boot identity and active owner user and stages each APK once. Each slot reinstalls even when adjacent arms match. Both installed APK hashes, thermal status and Battery Saver are checked before and after instrumentation. A unique AndroidX payload links each result to the plan. A zero thermalThrottleSleepSeconds value is required but does not prove there was no throttling between checks. Format-2 replay validates the same stopping point, trace uniqueness, raw report and frame summaries, receipts, and the independently retained token-qualified timing record against its SHA-256. Legacy captures without that record are not replayable under format 2. Bounded input snapshots, finite numeric domains, strict JSON and streaming hashes reject malformed or inconsistent evidence. Hashes detect accidental changes; they do not authenticate a maliciously rewritten experiment or establish source provenance.

One cold packaged-profile launch supplies all endpoints through the first down/up interaction. The runner requires target-owned readiness, directional accessibility scroll events on the active feed and a scrollable catalogue. An accessibility event is a semantic scroll witness, not proof of a rendered frame, smooth animation or user-visible completion. AndroidX measures initial and full display. Ready and end timestamps also include automation delays. Frame costs span the entire journey. Summed CPU frame durations can overlap and are not total process CPU time. Max RSS counters are sampled separately. JIT plus verification time is a work indicator. See decision.py for the 11 provisional engineering margins. They need calibration by device class. Fixed paired phase trace markers (launch/readiness, down-swipe, shelf wait, up-swipe and final marker check) are an explicit diagnostic-only instrumentation opt-in, not enabled by the ordinary compare runner or profile qualification. Do not pool diagnostic traces with ordinary measurements.

For each metric, sort B minus A differences. At 11, 18 and 24 pairs keep the interval from ranks 1–11, 3–16 and 5–20 respectively. Exact binomial tails split family error of 0.05 across looks (0.012, 0.018, 0.020), directions and endpoints. This assumes independent pairs with a common median. Persistent state and carryover, changing content, thermal trends and correlated observations can violate the assumptions; random order and reinstalls do not guarantee isolation or identical state. Both orders need support. Frames and iterations within a launch are not independent experimental units. The decision logic rejects invalid observation shape, nonfinite values and arithmetic-overflow domains; these checks do not repair violations of the statistical assumptions. A sustained loss on any endpoint overrides a gain. A single observed loss above four margins vetoes clearance. An improvement requires full display, observed readiness or total journey to improve beyond its margin with guardrails satisfied.

Only a regression or mathematically unreachable clearance and regression may stop early. The latter counts how many contrary signs any remaining look could tolerate and exits inconclusive. The full window is required for favorable decisions. Inspect per-order medians and the paired worst-case traces in result.json. The after-first-draw, frame count, JIT and verification contrasts suggest where to investigate. Confirm a cause with an isolated revert or intervention. Effects beyond the window, other screens, energy, network, GPU and long-session costs remain open.

## Reproduce the challenges

```bash
python3 -B -m unittest discover -s benchmarks/android
python3 -B benchmarks/android/experiment.py
python3 -B benchmarks/android/experiment.py benchmarks/android/fixtures/*.csv
```

At a cap of 48 launches, seed 819, 200 simulated trials per scenario, only full-display time and any specified scroll intervention vary. Equal-budget estimation error is separate from early stopping.

| Challenge | Observed result |
|---|---|
| A/A with 4 ms drift per slot | Median absolute error 95.82 ms grouped, 1.80 ms ABBA/BAAB, 2.15 ms randomized pairs |
| A/A with a 150 ms midpoint step | 149.59, 1.94 and 1.82 ms respectively |
| A/A with 50 ms Gaussian noise | 186 inconclusive, 14 within bounds, zero directional calls |
| 80 ms slowdown or gain against drift | 200/200 each direction, mean 22.70 launches for loss, 48 for gain |
| 60 ms loss, 50 ms margin, 12 ms noise | 37/200 detected, 163 inconclusive. Final-look-only comparator detected 28 |
| 100 ms earlier draw, 180 ms slower scroll | 200/200 regressions |
| 600 ms stall at pair 20 during apparent gain | Symmetric early stopping missed all 200. Final policy withheld all 200 wins |

Four-slot blocks excelled at linear drift. With 48 launches they give 12 independent blocks. Pairs provide 24 and avoid averaging away isolated stalls. Savings are against a fixed paired cap. Reinstallation may cost more than grouped measurement in wall time.

The recorded JVM experiment compares the real FFT in [#747](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/747) and its parent. All 64 input windows matched, with a checksum checked per sample. For a fresh run, extract Fft.kt from commit 4130bdafe and its parent into After.kt and Before.kt, append .after and .before to their package names, compile with fixtures/FftExperiment.kt, Kotlin 2.5.0 and atomicfu 0.32.1. Run FftExperimentKt on JDK 27 with -Dtransforms=8192. The 4096 and 16384 exploratory runs used shuffled balanced order. The 8192 replication uses independent coins. Each CSV has 24 pairs per intervention. Replay uses a one-metric log ratio with a factor 1.05 margin. All three rollbacks were detected, all same-code controls inconclusive, only the 16384 gain confirmed. The 8192 gain had a large contrary spike. These are shared-host CPU results.

Astra reported a separate historical local fixture result of 9306.5 to 1353.1 ms (five alternating trials, 30 distinct 1 MiB traces and identical sorted manifests); the raw timing table was not supplied. An independent local replay used a complete synthetic three-case report and 30 distinct 1 MiB fixture traces. Across five rotated-order captures per arm (one warm-up excluded), median collector time was 1128.6 ms for the baseline, 132.7 ms for Astra's streaming collector, and 123.5 ms for the subsequently hardened collector before the final directory-chain check; every copied byte/hash and sorted manifest matched. The hardened pre-chain median was 89.1% lower (9.14×) than baseline on this local host. The final chain checks were separately regression-tested and were not timed. These results concern synthetic host collection only, not Android launch latency, physical-device behavior or hosted build/CI speed.

The collector validates the exact staged JSON, bounds trace copying to the inventoried byte count with an EOF probe, verifies stable regular inode/size/timestamps and rejects links, duplicate per-iteration content, stale or undeclared trace files and mixed-device evidence. Owner-only trace/manifest permissions and canonical root/effective-user-owned directory ancestry protect the output path: nonsticky group/world-writable ancestors are denied, trusted sticky ancestors are allowed with trusted-owned children, and missing private destination components are created only after the nearest existing ancestor passes. Final directory publication uses the host's exclusive no-replace rename primitive; unsupported hosts/filesystems fail closed. Controlled termination signals unwind staging, while SIGKILL and mutation by the same trusted owner cannot be guaranteed safe. Raw results remain private; the source root/variant canonical chain is checked, not a universal proof of source freshness or trusted-producer authenticity.

For PRs targeting main-build-testing, the reviewed path classifier can select host benchmark contracts for its explicit analysis-only paths; unknown paths and Android source or benchmark implementation changes keep their required build/validation lanes. Main-branch and ordinary Full/profile qualification are not replaced by this local comparison. No device farm or new job. The complete paired journey has not yet been qualified on a physical Android device; no application performance improvement is established by these host tests.

## Basis and scope

[PR #819](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/819) was superseded by [#830](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/830). Routine Full capture and R8, explicit Store qualification, signing and provenance remain. See [distribution qualification](../../docs/engineering/android-distribution-qualification.md). [#929](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/pull/929) illustrates why first useful content and completion can move independently.

- [Android metrics](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics) and [physical-device guidance](https://developer.android.com/topic/performance/benchmarking/benchmarking-in-ci). Metric names, payloads and output behavior checked against AndroidX 1.6.0-alpha03.
- [NIST drift cancellation](https://www.itl.nist.gov/div898/handbook/mpc/section3/mpc3312.htm) and [Chromium same-device trials](https://chromium.googlesource.com/chromium/src/%2B/lkgr/docs/speed/perf_trybots.md) motivated competing schedules.
- [Detectability-guided testing](https://sense.eng.uwaterloo.ca/pubs/ASE2026_StopWhenItMatters.pdf) and [AdapBench preprint](https://arxiv.org/abs/2611.01255) motivated the futility experiment. [Coz](https://www.usenix.org/conference/atc16/technical-sessions/presentation/curtsinger) motivated testing interventions.
- iOS remains advisory. Replicate the journey with XCTest launch, signpost and hitch metrics on a physical device. Calibrate independently and never pool platforms.
