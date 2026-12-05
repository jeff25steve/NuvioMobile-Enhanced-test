# Android startup benchmark workflow — parallel phone bundle

**Date:** 5 December 2026  
**Target branch:** `main-build-testing`  
**Purpose:** replace the single-runner phone APK build with four isolated matrix legs while preserving the existing on-device benchmark contract.

## Decision

Adopt the four-leg matrix from the Claude proposal, but treat the pasted YAML as a design input rather than trusted implementation. The workflow remains manual-only (`workflow_dispatch`). It creates the profile-capture and R8 benchmark APK/test APK pairs for both `full` and `playstore`, then assembles one phone-ready artifact only after all four legs complete.

The app's existing `nonMinifiedRelease` and `benchmarkRelease` build types, isolated `.benchmark` application ID, profileability manifest, three comparison arms, ten measured cold starts per arm, and separate profile-capture flow are retained. Production application code, production signing configuration, runtime dependencies and the Media3 workstream are out of scope.

## Changes required before adoption

1. **Match Android Gradle Plugin's debug keystore contract.** The app build explicitly sets both benchmark build types to `signingConfigs.debug`. The shared temporary key therefore uses the default case-sensitive `AndroidDebugKey` alias, the `android` passwords and the JDK 17 default keystore type (PKCS12). The certificate SHA-256 is passed from preflight to the final bundle audit, which checks every app and instrumentation APK.
2. **Prevent parallel Cargo cache save races.** Four matrix legs are independent GitHub-hosted jobs. Their Gradle cache is already partitioned by Gradle Actions using job/matrix context. The three explicit Cargo cache domains are also keyed with `matrix.id`; otherwise concurrent misses can race to save the same immutable cache key.
3. **Fail closed on ambiguous outputs.** The bundle job requires exactly one app APK and exactly one instrumentation APK for every flavor/variant pair. It does not warn and select the first file.
4. **Preserve version-forward compatibility.** The wrapper is currently Gradle 9.9.3. The workflow checks a minimum of 9.9.2 using version-aware ordering, rather than requiring exact equality and rejecting a newer wrapper.
5. **Keep the four build tasks separate.** Each matrix leg invokes one of the four existing task pairs with two Gradle workers. Per-runner CPU, memory, cgroup, disk, process, Gradle and R8 diagnostics are retained and uploaded even when a build fails.

## Artifact and device safety

The final job audits package IDs, non-debuggable app manifests, `android:profileable android:shell="true"`, shared signing certificate, arm64-only native libraries, R8 mapping output and a non-empty packaged `assets/dexopt/baseline.prof` for each R8 benchmark APK. It creates eight APKs, the two existing runner scripts, a phone-specific `START-HERE.txt` and a SHA-256 manifest. The normal production package `com.nuvio.media` is never installed or removed by the phone runner; benchmark APKs use `com.nuvio.media.benchmark`.

The profile-capture APK does not silently rewrite the R8 APK. A newly generated candidate profile must be reviewed and then included in a subsequent authorized build before its performance is compared.

## Benchmark interpretation

The physical-device benchmark remains the source of startup-performance conclusions. CI matrix parallelism improves build throughput only; it is not evidence of faster app startup. Keep the existing three compilation arms and clean ten-iteration measurement contract unchanged. Do not mix the isolated ART/native heap diagnostic pass into the timing iterations.

## Verification status

This change updates workflow and shell-contract coverage. It does not claim that a GitHub-hosted Android build or a physical-device benchmark has passed. Those require an authorized workflow dispatch and a run on the target phone. The repository's existing CI build workflow is separate from this manual phone-bundle workflow.
