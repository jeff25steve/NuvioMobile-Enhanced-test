# Android startup benchmark workflow — parallel phone bundle

**Date:** 5 December 2026  
**Target branch:** `main-build-testing`  
**Purpose:** replace the single-runner phone APK build with four isolated matrix legs while preserving the existing on-device benchmark contract.

## Decision

Adopt the four-leg matrix from the Claude proposal, but treat the pasted YAML as a design input rather than trusted implementation. The parallel workflow runs automatically for Android/build-relevant pushes to `main-build-testing`, including Gradle wrapper launcher changes, and remains available through `workflow_dispatch`. Its shared Android host-regression workflow is a blocking prerequisite; the four isolated APK matrix legs start only after host tests and preflight pass. It creates the profile-capture and R8 benchmark APK/test APK pairs for both `full` and `playstore`, then assembles one phone-ready artifact only after all four legs complete.

The app's existing `nonMinifiedRelease` and `benchmarkRelease` build types, isolated `.benchmark` application ID, profileability manifest, three comparison arms, ten measured cold starts per arm, and separate profile-capture flow are retained. Production application code, production signing configuration, runtime dependencies and the Media3 workstream are out of scope.

## Changes required before adoption

1. **Match Android Gradle Plugin's debug keystore contract.** The app build explicitly sets both benchmark build types to `signingConfigs.debug`. The shared temporary key therefore uses the default case-sensitive `AndroidDebugKey` alias, the `android` passwords and the JDK 17 default keystore type (PKCS12). The certificate SHA-256 is passed from preflight to the final bundle audit, which checks every app and instrumentation APK.
2. **Prevent parallel Cargo cache save races without losing cache reuse.** The three explicit Cargo cache domains use `matrix.id` before the content fingerprint so each matrix leg owns its immutable save key and its restore prefix actually matches. Compatible older/cross-matrix caches remain eligible as restore fallbacks. The compiled native target cache is saved only when Gradle created files, avoiding empty-cache save failures.
3. **Fail closed on ambiguous outputs.** The bundle job requires exactly one app APK and exactly one instrumentation APK for every flavor/variant pair. It does not warn and select the first file.
4. **Preserve the current Gradle level and remain version-forward.** The checked-in wrapper is Gradle 9.9.3. The workflow minimum is therefore 9.9.3—not 9.9.2—and the version-aware check accepts newer stable wrappers without requiring exact equality.
5. **Keep the four build tasks separate.** Each matrix leg invokes one of the four existing task pairs with two Gradle workers. Each leg retains a writable Gradle User Home cache because the task graphs differ; setup-gradle v6 incorporates job and matrix values into its cache key, so these writes do not collide and each graph can reuse its own outputs on the next run. Kotlin incremental compilation remains at its default enabled setting because JetBrains documents that it works with Gradle build cache and compilation avoidance; disabling it invalidates incremental caches and has no measured benefit here. Gradle VFS watching is disabled on disposable single-build runners to avoid watcher overhead. The resource monitor keeps its 45-second sampling cadence but exits promptly after Gradle finishes. Per-runner CPU, memory, cgroup, disk, process, Gradle and R8 diagnostics are retained and uploaded even when a build fails.

## Artifact and device safety

The final job audits package IDs, non-debuggable app manifests, `android:profileable android:shell="true"`, shared signing certificate, arm64-only native libraries, R8 mapping output and a non-empty packaged `assets/dexopt/baseline.prof` for each R8 benchmark APK. It creates eight APKs, the two existing runner scripts, a phone-specific `START-HERE.txt` and a SHA-256 manifest. The normal production package `com.nuvio.media` is never installed or removed by the phone runner; benchmark APKs use `com.nuvio.media.benchmark`.

The profile-capture APK does not silently rewrite the R8 APK. A newly generated candidate profile must be reviewed and then included in a subsequent authorized build before its performance is compared.

## Benchmark interpretation

The physical-device benchmark remains the source of startup-performance conclusions. CI matrix parallelism improves build throughput only; it is not evidence of faster app startup. Keep the existing three compilation arms and clean ten-iteration measurement contract unchanged. Do not mix the isolated ART/native heap diagnostic pass into the timing iterations.

## Verification status

The pull-request contract workflow parses the parallel, legacy and reusable host-workflow YAML and runs the existing shell contracts. Its pull-request path filter mirrors the push workflow's build inputs (`androidApp/**`, `baselineProfile/**`, `buildSrc/**`, `composeApp/**`, `native/**`, `gradle/**`, root Gradle files, wrapper launchers and `scripts/**`). It also calls the same reusable Android host-regression suite that gates the main-branch benchmark pipeline, including `:composeApp:testAndroidHostTest` and buildSrc tests. Relevant pushes to `main-build-testing` now select the parallel workflow; the legacy sequential runner no longer has a push trigger for that branch. The APK matrix builds and packages the phone-ready artifacts automatically, but physical-device measurements still require installing/running the supplied LADB commands on the target phone. No physical-device benchmark is claimed by CI.
