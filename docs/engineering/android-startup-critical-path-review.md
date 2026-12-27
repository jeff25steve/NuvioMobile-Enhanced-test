# Android cold-start critical-path review

Date: 12 November 2026
Branch: main-build-testing

## Findings
Grok's central diagnosis is correct: Android keeps the splash screen until StartupPreloader finishes, before MainActivity calls Compose setContent. The preloader waited for Library, watched, watch progress, Continue Watching preferences, Player, P2P, Server, Meta Screen, release notifications and Live TV as well as profile and Home snapshot work. MainAppContent repeated several feature ensureLoaded calls in its first composition, so changing only the preloader would leave a second bottleneck.

Home requires a narrower set:
- Profile cache first; HomeSnapshotStore.currentProfileKey depends on the active profile.
- Watched history, watch progress and Continue Watching preferences are consumed by Home.
- The profile-keyed Home snapshot must load after profile restoration.
- Downloader platform recovery remains parallel with Home-critical reads.

LibraryRepository.ensureLoaded prepares tracking providers and provider refresh work, but is not needed to draw Home's Continue Watching shelf. It moves after first draw. LibraryScreen retains its own ensure; the Home poster action overlay ensures Library before checking local/remote membership.

## Implementation
- Added a single-flight coordinator for critical and post-frame phases.
- Android Activity awaits only critical work before setContent.
- A Compose effect waits for a frame and starts post-frame warmup.
- Critical: profile cache, watched, watch progress, Continue Watching preferences and Home snapshot.
- Critical: lightweight Android downloader scheduler construction remains in parallel with Home-critical repository restoration; the transfer-record scan is deferred.
- Post-frame: Android transfer-record scan on IO, DownloadsRepository manifest restore, Live TV, Player, P2P, Server, Meta Screen and Library.
- Android root first-composition feature ensures are deferred; iOS eager behavior is preserved.
- Notification refresh waits for a frame on Android; iOS timing is preserved.
- LiveTvUiState records when playlist preferences are restored. Initial and native tab decisions wait for this signal, preventing a valid Live TV startup route from being redirected while the default state is visible.
- Home catalog refresh waits for the Server repository's first loaded revision.
- DownloadsUiState.isLoaded gates initial offline fallback until the active profile's saved manifest is restored.

## Regression tests added
- Coordinator: critical await does not run post-frame work; concurrent waiters share initialization; post-frame waits for critical completion and only starts once.
- Offline route: waits for manifest restore, Home readiness and known network state; does not repeat after handling.

## Research consulted
Context7: Compose Multiplatform frame/effect APIs and Kotlin Coroutines structured concurrency. Existing versions remain Compose Multiplatform 1.13.0-beta01, Kotlin 2.4.10 and kotlinx-coroutines 1.10.2; no dependency changes.

Exa / Android Developers:
- https://developer.android.com/topic/performance/appstartup/analysis-optimization
- https://developer.android.com/topic/performance/appstartup/best-practices
- https://developer.android.com/topic/performance/issues/launch-time
- https://developer.android.com/develop/ui/views/launch/splash-screen/migrate
- https://medium.com/androiddevelopers/dont-prewarm-app-features-118e0a2d4bb1

Android guidance warns background prewarming still contends for CPU, storage and network. No unrelated image/cache work is added.

## Follow-up optimization — 14 November 2026

Two further non-essential operations were removed from the Android pre-`setContent` path:

- Episode-release notification platform initialization now stores context only. It no longer performs the notification-manager channel check or first-install channel creation before Compose draws. The permission, scheduling, test-send, and due-delivery paths retain channel creation; due delivery performs the check on `Dispatchers.IO`.
- Add-on HTTP client construction is deferred until the first add-on request. Previously the provider built a default client and immediately replaced it with a second client configured with the 50 MiB cache. The provider now builds one configured client lazily. Both current request entry points already execute inside `Dispatchers.IO`.

The app pins OkHttp 4.12.0. Its tagged `Cache.kt` documents that journal loading is performed by explicit `Cache.initialize()`, while normal cache initialization is lazy on first use. Nuvio did not call `Cache.initialize()`; no startup disk-journal scan was claimed or optimized. The demonstrated saving is limited to removing the duplicate/eager client construction and moving its first creation off the UI startup path.

Regression tests cover deferred channel creation and lazy, single-instance client creation under concurrency. Context7 was attempted for the exact library documentation but its monthly quota was exhausted; Exa checked the tagged Square OkHttp source and official Android startup guidance.

No launch-time benchmark, Macrobenchmark, Gradle/Xcode test, build, CI run, or device verification was performed. The changes are expected to reduce pre-first-frame work, but the actual user-visible latency improvement is unmeasured.

## Validation
Focused regression tests are added but not run. No measured latency improvement is claimed; physical-device timing is required. No Gradle build, CI run or Macrobenchmark is claimed. No GitHub Actions workflow is dispatched.

## Follow-up optimization — defer Android transfer-record loading

The Android startup critical phase previously called `DownloadsPlatformDownloader.prepareForStartup()` on IO and awaited it before `setContent`. Although the work was off the main thread, constructing `AndroidDownloadScheduler` constructed `AndroidDownloadStore`, whose StateFlow initializer synchronously enumerated the transfer directory and decoded every persisted JSON record. The Activity still waited for this storage work to finish.

Changes:
- `AndroidDownloadStore` now initializes its transfer StateFlow lazily with Kotlin's synchronized lazy mode. Constructing the scheduler no longer scans or decodes transfer records.
- The critical phase still constructs the lightweight Android scheduler in parallel with Home-critical work, but lazy store initialization means it no longer scans transfer files.
- The post-frame phase explicitly touches the transfer store on `Dispatchers.IO` before restoring the common DownloadsRepository manifest on its existing Main-thread path. `DownloadsScreen` also awaits this preload on IO if opened before post-frame warm-up completes.
- The iOS implementation of the new preload hook is a no-op. iOS background URLSession behavior and the existing profile-manifest restore ordering are unchanged.
- First access remains single-initialization and thread-safe; subsequent reads use the same StateFlow. Download record format, IDs, generations, scheduling, resume and pause behavior are unchanged.

Regression coverage added (not executed):
- Store construction leaves the transfer store uninitialized.
- First access initializes the store.
- A persisted transfer is restored from disk on first access.

Kotlin's official standard-library documentation states that `LazyThreadSafetyMode.SYNCHRONIZED` uses a lock to ensure one initializer and safe publication to all threads: https://kotlinlang.org/api/core/kotlin-stdlib/kotlin/-lazy-thread-safety-mode/-s-y-n-c-h-r-o-n-i-z-e-d/. Context7 was attempted but its monthly quota was exhausted, so the exact-library Context7 requirement could not be satisfied for this cycle. No dependency was changed.

Expected benefit: transfer-directory enumeration and JSON decoding no longer delay the initial Android screen. The work is intentionally retained after first frame and remains on IO; no reduction in total work or measured launch-time improvement is claimed.

## First-frame safety follow-up

A final call-site audit found that users can open Downloads immediately after the first frame, before post-frame warm-up completes. To avoid a race in which the lazy store would otherwise be loaded synchronously from the screen's composition path, `DownloadsScreen` now awaits the transfer-store preload on IO before restoring the common manifest. The screen retains its normal list/empty state after restoration and shows a loading indicator while restoration is pending. Lightweight scheduler construction remains critical, preserving immediate availability of the platform scheduler; only the file scan and JSON decoding move out of the first-frame wait.


## Sentry Android startup optimization — 14 November 2026

The startup path still called `SentryAndroid.init(application)` synchronously from `MainActivity.onCreate`, before `super.onCreate`. The app was pinned to Sentry Android SDK 8.47.0 and Sentry Android Gradle Plugin 6.14.0.

Integrated:
- Upgraded the existing `sentry-android` dependency from 8.47.0 to 8.64.0.
- Upgraded the existing Sentry Android Gradle Plugin from 6.14.0 to 6.27.0.
- Explicitly enabled `runtimeOptimizations` in the existing Sentry plugin block. The plugin can resolve manifest metadata and optional SDK class availability at build time, avoiding corresponding runtime manifest/reflection work where supported.
- Preserved early Sentry initialization in Activity startup, so startup crashes remain eligible for reporting. No background-thread or post-first-frame deferral was introduced.
- Preserved `autoInstallation=false`, `tracingInstrumentation=false`, DSN handling, ProGuard mapping configuration, telemetry opt-out, PII/screenshot/view-hierarchy settings, event filtering, and breadcrumb/network settings.

Evidence:
- Sentry's 20 October 2026 engineering report measured 20–30% lower Sentry SDK initialization duration comparing SDK 8.43.0 with 8.54.0, using the Sentry team's Macrobenchmark on a Pixel 3. This is a result for Sentry initialization, not a promised 20–30% improvement in Nuvio's total launch time: https://blog.sentry.io/android-sdk-faster-startup/.
- Sentry SDK 8.64.0 release notes (11 November 2026) include fixes to prevent main-thread stalls during app startup/foreground transitions while registering network/telephony listeners and to avoid blocking Activity `onCreate` while the frame-metrics thread starts: https://github.com/getsentry/sentry-java/releases/tag/8.64.0.
- Sentry Android Gradle Plugin 6.27.0 is the latest release observed (13 November 2026): https://github.com/getsentry/sentry-android-gradle-plugin/releases/tag/6.27.0. The plugin's documented runtime optimizations resolve manifest metadata and optional class availability at build time; default runtime optimization configuration is enabled, and Nuvio now states this explicitly.
- Maven Central publishes `io.sentry:sentry-android:8.64.0`: https://central.sonatype.com/artifact/io.sentry/sentry-android/8.64.0.
- Context7 resolution was attempted for the exact Sentry SDK/plugin documentation but the monthly quota was exhausted. Official Sentry release notes, source, plugin documentation and Maven Central were used instead.

Validation boundary:
- Static GitHub review only. No Gradle build, compile, tests, Macrobenchmark, device run or CI was performed, as requested.
- The SDK and plugin release tags are verified, but Nuvio's binary compatibility and generated manifest/bytecode optimizations remain unverified until an authorized build.
- No Nuvio launch-time improvement is measured or claimed. The expected benefit is lower Sentry initialization cost and fewer startup main-thread stalls; actual TTID/TTFD impact needs an authorized device benchmark.


## Android Baseline Profile preparation — 14 November 2026

The Android app included AndroidX ProfileInstaller 1.4.1 and a legacy app-owned `androidApp/src/main/baseline-prof.txt` containing approximately 1.4 MB of source rules (present since September 2026). What was missing was a Baseline Profile producer module, per-flavor `fullRelease` / `playstoreRelease` profile generation, and a Macrobenchmark collection journey. ProfileInstaller installs profile data packaged with an app; it does not generate Nuvio-specific profile rules.

Integrated:
- Added the stable AndroidX Baseline Profile Gradle plugin and Macrobenchmark 1.5.0 to the version catalog, together with the Android test plugin and its test dependencies.
- Added the isolated `:baselineProfile` producer module. It targets `:androidApp` and mirrors the app's `distribution` dimension with `full` and `playstore` flavors.
- Applied the consumer plugin to `:androidApp`, connected the producer through the `baselineProfile` configuration, and enabled source-controlled variant-specific profile output.
- Explicitly disabled automatic generation during release assembly. Normal release builds do not launch an emulator or run profile instrumentation tests.
- Added a single startup-only `BaselineProfileRule` collection test for package `com.nuvio.media`, using the actual launcher start and marking that journey for the Startup Profile. The app's debug application-ID override remains untouched; generation targets the non-minified release profile variant.

Why this matters:
- ART can AOT-compile code paths in a shipped Baseline Profile for users' first launch after install/update. Android's overview describes roughly 30% faster code execution from the first launch as a general platform result, not an Nuvio-specific guarantee: https://developer.android.com/topic/performance/baselineprofiles/overview.
- Startup Profiles additionally inform DEX layout for the app's startup path. Android recommends combining Baseline Profiles and Startup Profiles for startup optimization: https://developer.android.com/topic/performance/baselineprofiles/overview.
- Macrobenchmark 1.5.0 is the current stable release, and its 1.5.0 release line includes the AGP 9 new-DSL compatibility fix: https://developer.android.com/jetpack/androidx/releases/benchmark.
- AGP 9.4.0 requires Gradle 9.6.0 or later; this repository's wrapper is Gradle 9.8.2: https://developer.android.com/build/releases/agp-9-4-0-release-notes.

Validation boundary:
- Static repository review only. No Gradle configuration, build, compile, test, Macrobenchmark, emulator/device operation, or CI task was run.
- The source integration creates the mechanism to produce profiles; it does not yet ship a usable Nuvio profile. The existing empty legacy `src/main/baseline-prof.txt` remains unchanged until real generated rules are captured and reviewed.
- Generated `baseline-prof.txt` / `startup-prof.txt` files for both flavors, binary packaging, and build/plugin compatibility still need authorized validation.
- No Nuvio startup speedup is measured or claimed. The Android 30% figure is general guidance only. A repeated cold-start TTID/TTFD comparison on the same physical device is required before claiming benefit.
- Context7 was attempted for the exact AndroidX Baseline Profile plugin documentation but returned a monthly quota limit. Android Developers' official docs, AndroidX release notes and current AndroidX source were used instead.

## Baseline Profile quality hardening — 14 November 2026

Latest API/source review confirmed the stable Macrobenchmark 1.5.0 collection API and exposed two quality issues in the initial producer setup.

### Improvement cycle 40 — Make collection deterministic and reject unstable rules

Integrated:
- BaselineProfileGenerator.startup() now calls pressHome() before startActivityAndWait() on every collection iteration. The profile collection starts from the device launcher instead of depending on whichever app screen happened to be foregrounded.
- Set strictStability = true while retaining 15 maximum iterations and 3 stable iterations. If the profile does not stabilize within the configured limit, collection fails rather than silently accepting an unstable rule set.
- Raised only the :baselineProfile instrumentation module's minSdk to maxOf(28, app minSdk). AndroidX documents collection on API 33+ without root, or API 28+ on rooted devices. The actual Nuvio app minSdk remains 24; this change affects only the generator/test APK.

API evidence:
- The stable BaselineProfileRule API includes the Java-callable overload with package name, iteration limits, output prefix, Startup Profile flag, strict stability flag, filter predicate and profile block. The existing Java call matches that overload.
- AndroidX source documents pressHome() as the launcher reset for a startup journey and strictStability as the option to enforce stable output.
- API reference: https://developer.android.com/reference/androidx/benchmark/macro/junit4/BaselineProfileRule
- AndroidX API/source and release notes: https://developer.android.com/jetpack/androidx/releases/benchmark

### Improvement cycle 41 — Add a cold-start A/B benchmark that requires the profile

Integrated:
- Added StartupBenchmark with two explicit scenarios:
  - CompilationMode.None() — cold startup with no AOT compilation.
  - CompilationMode.Partial(BaselineProfileMode.Require) — cold startup that must install and use the packaged Baseline Profile.
- Both scenarios use StartupMode.COLD, reset to Home before launch, collect StartupTimingMetric, and run 10 iterations.
- The Require mode fails when the profile or ProfileInstaller is missing instead of silently falling back to an unprofiled run.
- The benchmark is an explicit instrumentation test. It does not run as part of release assembly or CI. Run with the Macrobenchmark instrumentation rule enabled (androidx.benchmark.enabledRules=macrobenchmark) on a physical device after a generated profile has been built into the target variant.

Measurement caveat:
- Android's current startup guidance recommends comparing CompilationMode.None() with CompilationMode.Partial(BaselineProfileMode.Require) and using median cold-start results on a physical device: https://developer.android.com/topic/performance/baselineprofiles/measure-baselineprofile.
- StartupTimingMetric can report TTID and TTFD, but TTFD requires the app to explicitly signal fully drawn. Current Android MainActivity/Compose app wiring does not pass an app-ready callback to Android's Compose ReportDrawnWhen API. The current benchmark therefore guarantees TTID; do not treat TTFD as validated until a separate, correctly scoped readiness signal is added and the benchmark waits for that state.
- Android's Compose-specific guidance recommends ReportDrawn, ReportDrawnWhen or ReportDrawnAfter rather than manually calling Activity.reportFullyDrawn(): https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics.
- The initial profile journey still represents the currently installed app's launcher state. It does not fabricate an authenticated account, onboarding completion, catalog data, add-on setup or network response. A repeatable, representative signed-in Home journey needs a safe test fixture before it can be included.

Validation boundary:
- Static API/source and remote repository review only. No Gradle configuration, compilation, test, Baseline Profile generation, Macrobenchmark, emulator/device operation, or CI was run.
- No profile file has been generated or packaged yet. No Nuvio performance result or speedup is claimed.
- The benchmark harness is added but not executed; its build compatibility and task wiring must be validated in an authorized Gradle/device session.
- Context7 resolution for the exact AndroidX Macrobenchmark 1.5.0 documentation again returned the service monthly-quota error. The official Android Developers API/reference pages, AndroidX source/API signatures, AndroidX release notes and the pinned repository versions were consulted instead.


### Improvement cycle 42 — Connect real Compose readiness to Android TTFD

Integrated:
- MainActivity now passes App's existing onAppReady callback into remembered Compose state and uses ReportDrawnWhen. The Activity reports fully drawn only after AppGate's existing main-content-ready condition becomes true; no timer, fake delay, network shortcut or changed startup order was added.
- A Compose semantics test tag, nuvio_startup_ready, is exposed as a resource ID only when that same state is true. It is test infrastructure, not visible UI or an accessibility announcement.
- The marker is attached to the existing full-size root wrapper rather than adding an extra nested layout wrapper.
- StartupBenchmark waits for the marker after startActivityAndWait(), allowing StartupTimingMetric to capture TTFD as well as TTID. A 30-second condition-based timeout fails clearly when the signed-in Home journey is not ready.
- This benchmark must use a preconfigured signed-in test install. Logged-out/onboarding states do not satisfy the Home readiness marker and are deliberately not counted as successful Home startup.

Evidence:
- Android StartupTimingMetric defines TTFD as the interval until the app reports fully drawn: https://developer.android.com/topic/performance/benchmarking-macrobenchmark-metrics.
- Android's Macrobenchmark codelab explicitly requires the benchmark measure block to wait for the content-ready UI element after startActivityAndWait(), otherwise it may finish before TTFD is recorded: https://developer.android.com/codelabs/android-macrobenchmark-inspect.
- Compose ReportDrawnWhen is the recommended state-driven API: https://developer.android.com/reference/kotlin/androidx/activity/compose/ReportDrawnWhen.composable.
- Compose-to-UIAutomator testTag resource-ID mapping is documented here: https://developer.android.com/develop/ui/compose/testing/interoperability.
- UI Automator stable release 2.4.1 (4 November 2026) is pinned for the marker wait: https://developer.android.com/jetpack/androidx/releases/test-uiautomator.

Validation boundary:
- Static remote source and API review only. No build, Gradle configuration, compile, test, profile generation, Macrobenchmark, device operation or CI was run.
- Context7 was attempted for AndroidX Activity Compose and UI Automator but its monthly quota was exhausted. Exa research of Android Developers API/codelab docs and AndroidX official release references was used instead.
- The TTFD path is wired in source but remains unverified at runtime until an authorized physical-device benchmark. No speedup is claimed.


### Improvement cycle 43 — Do not mark Home fully drawn underneath an exiting launch overlay

Root-cause review found that MainAppContent's prior onRootContentReady callback forwarded initialHomeReady immediately. The launch overlay is driven by a separate MutableTransitionState and can still be in its exit animation after the underlying Home data is ready. That made the newly added TTFD signal potentially early by the remaining overlay animation duration.

Integrated:
- The readiness effect now observes launchOverlayState.currentState and launchOverlayState.isIdle in addition to rootContentReady.
- It reports true only when the Home root is ready AND the launch overlay is fully idle and no longer visible. It reports false for loading and while the exit transition is running.
- This changes only the readiness callback's meaning to match the visible, interactive app; it does not delay rendering, alter the overlay animation, or change navigation.
- MainActivity's ReportDrawnWhen and UI Automator marker now inherit this stricter visible-ready condition without another timer or sleep.

Validation boundary:
- Static source inspection only; no Compose test, build, Gradle configuration, Macrobenchmark, device operation or CI was run.
- This corrects a measurement semantic gap. It is not a claim that app startup itself is faster.


## Authorized R8 startup-profile build follow-up — 14 November 2026

The user authorized an optimized Android build for this validation. The measurement path now distinguishes production signing from the build type required for Macrobenchmark:

- AndroidX Baseline Profile 1.5.0 creates `nonMinifiedRelease` for profile collection and `benchmarkRelease` for measurement. The latter is non-debuggable, profileable, R8/minified and resource-shrunk. Nuvio explicitly assigns the Android debug signing config to both profiling-only build types; production release signing remains unchanged. This is the supported release-mirrored benchmark build, not a debug build and not a production-signed release APK.
- The application Gradle split predicate now excludes `BenchmarkRelease` and `NonMinifiedRelease` task variants, keeping benchmark APKs universal while preserving ABI splits for actual `assemble*Release` production outputs.
- The Baseline Profile generator waits for the existing `nuvio_startup_ready` UI Automator resource marker. It fails if the signed-in Home state is not reached, rather than accepting onboarding, login or the first frame as a completed profile journey.
- The physical-device runner generates per-flavor profiles with `generateFullReleaseBaselineProfile` and `generatePlaystoreReleaseBaselineProfile`, then runs 10 cold starts with `CompilationMode.None()` and 10 with `CompilationMode.Partial(BaselineProfileMode.Require)` on each flavor. It uses the same package, device and signed-in install across both arms, checks the compiled profile against Android's 1.5 MB binary limit, and retains raw Gradle benchmark logs.
- Generated profile output is variant-specific: `androidApp/src/fullRelease/generated/baselineProfiles` and `androidApp/src/playstoreRelease/generated/baselineProfiles`. The existing shared `src/main/baseline-prof.txt` is retained; it is not overwritten or removed by this measurement preparation.

Build status at note update: the GitHub Actions job for R8 benchmark APK packaging is compiling the `full` benchmark variant. Earlier attempts to build production-signed APKs stopped before compilation because this fork has no production keystore/local-properties secrets. The workflow was therefore changed to package the R8 `benchmarkRelease` variants using that explicit debug signing config; production release signing remains unchanged. A benchmark-key APK cannot update a production-key-installed copy; a one-time uninstall and sign-in to the benchmark build is needed before physical testing. The `full` and `playstore` benchmark variants share the benchmark signing key and package ID, so the signed-in benchmark test state should then be retained between them.

No physical-device Macrobenchmark has run in this environment. No TTID/TTFD medians or startup improvement are claimed, and no newly generated profile is accepted or committed until the same-device signed-in comparison shows repeatable improvement in both metrics without regressions.

References:
- AndroidX build variants and per-variant profile output: https://developer.android.com/topic/performance/baselineprofiles/configure-baselineprofiles
- Release-like, minified and profileable Macrobenchmark targets: https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview
- TTID and TTFD comparison guidance: https://developer.android.com/topic/performance/baselineprofiles/measure-baselineprofile


## R8 benchmark APK build verified — 14 November 2026

GitHub Actions run 43645267759 completed successfully from commit 88bdfa82d650ede1fde0ee779370f589ee558517.

Verified completed steps:
- assembleFullBenchmarkRelease and matching Macrobenchmark instrumentation APK.
- assemblePlaystoreBenchmarkRelease and matching Macrobenchmark instrumentation APK.
- Phone bundle assembly, SHA-256 manifest generation and artifact upload.

Artifact:
- ID: 14134457830
- Name: nuvio-android-startup-profile-88bdfa82d650ede1fde0ee779370f589ee558517
- Size: 344,398,688 bytes
- Expiry: 28 November 2026
- SHA-256: 489a7409b7608b96d7e08064b99c54f207013405e190e295811b6e4e69dcc702

The downloaded archive was checked locally: all four APK entries, the start-here instructions, checksum manifest and runner script passed ZIP integrity testing. It contains both R8 benchmarkRelease app/test pairs. This verifies APK production, not a physical-device performance result.

Still open:
- Run the updated branch's scripts/run-android-startup-profile-benchmark.sh with exactly one supported physical Android device connected over ADB.
- Sign in to the benchmark installation and allow the generator and Macrobenchmark to run both flavors.
- Review TTID/TTFD medians and binary profile sizes; do not commit or retain generated profiles unless both metrics improve repeatably without regressions.
- No physical-device run has yet been performed; no Nuvio startup speedup is claimed.


## Improvement cycles 44–46 — isolate Android profile runs and make device validation phone-only (14 November 2026)

### Upstream NuvioMobile comparison

Compared the live upstream repository `NuvioMedia/NuvioMobile` (branch `cmp-rewrite`, commit `9d1386b83fb18488b4547a5a20f6e89ee83b1d8d`) with this fork's `main-build-testing` implementation.

- Upstream has broader Baseline Profile collection journeys: launcher startup, Home scrolling, hero/poster detail screens and tabs. This is useful as a future profile-coverage reference.
- The upstream generator uses fixed sleeps for screen transitions and catches journey exceptions to log warnings. That can produce incomplete coverage while allowing a nominally successful collection. I did not copy those failure semantics or arbitrary waits.
- The upstream search did not find a `MacrobenchmarkRule`, `StartupTimingMetric` or controlled cold-start A/B benchmark. Its generator is a broader profile producer, not a better TTID/TTFD measurement harness.
- The enhanced fork retains the stronger startup comparison: `StartupTimingMetric`, cold launches, 10 iterations per arm, `CompilationMode.None` against `CompilationMode.Partial(BaselineProfileMode.Require)`, and a real Home-ready marker that fails the run when sign-in/onboarding is incomplete.
- Broader journeys remain a follow-up candidate. They should be added only with condition-based UI Automator waits, stable selectors and failing assertions; fixed sleeps and swallowed journey failures are not acceptable evidence.

### Cycle 44 — protect production app identity and signed-in data

- Added `.benchmark` application-ID suffix to both AndroidX profiling-only build types: `benchmarkRelease` and `nonMinifiedRelease`. Production `release` retains `com.nuvio.media` and its release signing configuration is unchanged.
- Both profiling build types deliberately share the same `com.nuvio.media.benchmark` identity and debug signing config. Within one workflow artifact, switching from non-minified profile capture to the R8 Macrobenchmark build, and from full to playstore, updates the same isolated install rather than deleting its signed-in state.
- Removed hardcoded `com.nuvio.media` targets from the producer and benchmark tests. Both resolve the installed target ID with the instrumentation's target application context, so the tests follow the variant actually under test.
- Updated the desktop runner to launch and report the isolated benchmark package. Its failure guidance now says to remove only the isolated `.benchmark` package when an older artifact's signing key conflicts; it never asks the user to uninstall production Nuvio.

### Cycle 45 — collect and measure directly on the Samsung phone

- Added `scripts/nuvio-phone-benchmark.sh`, a POSIX shell runner for LADB / Android Wireless Debugging. It uses Android's shell `pm install` and `am instrument` commands, so no computer, local Gradle checkout, USB ADB host, or manual APK paths are required.
- The bundle now includes eight APKs: nonMinifiedRelease app/test pairs for profile capture and R8 benchmarkRelease app/test pairs for measurement, for both full and playstore.
- Enforced sequence per flavor: install non-minified pair, collect the real startup profile, install the R8 benchmark pair, and measure the two cold-start compilation modes. A state guard refuses collection/measurement against the wrong installed variant.
- Runner validates a physical Android API 33+ device, discovers the instrumentation component from Package Manager rather than hardcoding its test APK package, waits for the instrumentation process, and copies newly written profile text, benchmark JSON and traces from Android shared media output into `Download/NuvioStartupBenchmark`.
- Profile text collected on the phone is a candidate only. It is not silently injected into the R8 APK. The currently packaged profile is what the A/B macrobenchmark measures; after reviewing candidate text, a separate source update and explicitly authorized build are needed to measure the new profile.
- Added `scripts/tests/test-nuvio-phone-benchmark.sh` with mocked Android shell commands. It covers both flavors, API 32 rejection, invalid run-order rejection, profile/JSON export and the invariant that production `com.nuvio.media` is never uninstalled.

### Cycle 46 — prevent accidental builds and document the no-computer route

- Changed `.github/workflows/android-startup-profile-benchmark.yml` to `workflow_dispatch` only. Pushing source changes to `main-build-testing` cannot trigger this Android build; a separate explicit manual dispatch is required.
- The manual workflow now assembles the nonMinifiedRelease and benchmarkRelease app/test pairs for both flavors, validates the phone runner and its mock test, packages the eight APKs and LADB instructions, and uploads a 14-day artifact.
- Updated the artifact's instructions to explain the LADB pairing steps, the exact commands to paste, the production-app isolation, the results folder and the distinction between collected candidate rules and rules already packaged in the measured APK.

### Verification and limits

- Passed local static checks: `sh -n scripts/nuvio-phone-benchmark.sh`, `bash -n scripts/run-android-startup-profile-benchmark.sh`, and the mocked-shell test `sh scripts/tests/test-nuvio-phone-benchmark.sh`. The test reports PASS for both variants, unsupported API rejection, run-order guards and profile/benchmark output copying.
- Re-fetched the source/workflow files from GitHub after updates. This is source/API and shell-mock verification, not Android device verification.
- Context7 exact-library resolution was attempted but the service returned its monthly quota limit. The Android package/Instrumentation decisions were checked against Android Developers API/build-variant documentation and AndroidX source through Exa; no successful Context7 retrieval is claimed.
- No Gradle task, build, GitHub Actions run, Macrobenchmark, profile generation or physical-device instrumentation was started for this follow-up, in accordance with the current no-build/no-CI instruction.
- The previous four-APK artifact is stale for this flow: it uses the production package ID and does not include the two nonMinifiedRelease pairs. Do not install that older artifact. The new eight-APK bundle requires one explicitly authorized manual workflow dispatch.
- No TTID/TTFD medians, generated profile acceptance or Nuvio speedup are claimed. Physical-device results remain outstanding.

References:
- Android Baseline Profile generation: https://developer.android.com/topic/performance/baselineprofiles/overview
- Macrobenchmark instrumentation from shell / CI: https://developer.android.com/topic/performance/benchmarking/macrobenchmark-instrumentation-args
- Android instrumentation target context: https://developer.android.com/reference/android/app/Instrumentation#getTargetContext()
- Android build variants and application ID suffix: https://developer.android.com/build/build-variants
- LADB pairing procedure and implementation: https://github.com/tytydraco/LADB


## Benchmark runner follow-up review — 14 November 2026

The first two phone-bundle workflow dispatches failed before Gradle compilation:

- Run [43651971737](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/actions/runs/43651971737) stopped at `bash -n` because the desktop runner's `find` expression had doubled escapes around its parentheses and semicolon. This was repaired on `main-build-testing` in `ef269d2e31c8b4f32bf391aa6c1bb8cbbf45a831`.
- Run [43652152841](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/actions/runs/43652152841) passed the desktop syntax check but the mocked phone-runner test resolved its script from the wrong directory. This was repaired on `main-build-testing` in `d0d6017cae697ae4c87940000d631e9be7db123f`.
- Run [43652201558](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/actions/runs/43652201558) passed the pre-build validation and Rust target setup, then entered the full non-minified profile-capture APK task. Its last observed status was `in_progress` at 23:14:13 UTC. It was already active when this review began; this review did not dispatch or rerun it.

A further static audit found two desktop-runner issues and fixed them on the isolated review branch:

1. All six ADB output cleanup commands now use `tr -d '\r'` rather than `tr -d '\\r'`. GNU `tr` previously received a literal backslash plus the letter `r`, leaving carriage-return bytes in API level, model, hardware, emulator and root-check strings.
2. The desktop runner now collects profiles through `generateFullNonMinifiedReleaseBaselineProfile` and `generatePlaystoreNonMinifiedReleaseBaselineProfile`, and inspects `src/<flavor>NonMinifiedRelease/generated/baselineProfiles`. Its prior `generate*ReleaseBaselineProfile` tasks and `src/<flavor>Release` path selected the production release build type instead of the isolated `.benchmark` profile-capture build type. This aligns the desktop runner with the APK pairs used by the phone-only workflow and leaves production `com.nuvio.media` isolated.

The mocked runner test now asserts the CR escape, both non-minified task names and the correct generated source-set path. The new checks were exercised with a focused local fixture: they rejected the old task/path and accepted the corrected variant. The CR-removal behavior was confirmed with a literal CR byte; representative updated shell fragments passed `bash -n`. The complete repository mock suite has not been rerun locally after these new assertions were added.

The corrections are committed on `fix/android-startup-profile-shell-validation` pending final review and fast-forward integration. No build or CI was started by this follow-up. Context7 lookup for AndroidX Baseline Profile 1.5.0 hit the monthly quota; Android Developers' official Baseline Profile variant documentation and AndroidX plugin source were used through Exa instead. No device performance result or startup speedup is claimed.

References:
- https://developer.android.com/topic/performance/baselineprofiles/configure-baselineprofiles
- https://developer.android.com/topic/performance/baselineprofiles/create-baselineprofile
- https://www.gnu.org/software/bash/manual/bash.html#Quoting


### Integration record — 14 November 2026

- Final review compared `fix/android-startup-profile-shell-validation` against the then-current `main-build-testing` head `8dca68e7b1c92997af5d9eb6e4b2187872d19c4e`: 8 commits ahead, 0 behind, with changes limited to the desktop benchmark runner, its mock-test script and four engineering/design notes.
- Fast-forward integrated the reviewed branch into `main-build-testing` at `ef23a761d5a27b40866ed0bace6cb5cdcb242797`. No force update or merge conflict was used.
- The integrated diff does not modify `androidApp/build.gradle.kts`, application IDs, manifests, Kotlin/Compose app source, the production release signing configuration or the phone-only runner.
- No new Actions run was triggered by this integration. The only observed active benchmark run remains [43652201558](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/actions/runs/43652201558), which was already in flight from the separate CI-dispatch branch. At the latest check, both `nonMinifiedRelease` profile-capture build steps had succeeded and `Build full R8 benchmark APK pair` was in progress. Do not treat this as a completed artifact until the workflow reports success and the artifact is verified.
- The full updated mock suite has not been rerun locally after adding the new assertions. The focused local RED/GREEN regression fixture and shell syntax fixture passed; no Gradle build, CI run, Macrobenchmark or device test was started by this integration.


## Evidence-based startup follow-up — 15 November 2026

A source-only cross-check against Android's current startup guidance and the Gojek/Reddit/Sentry practitioner reports identified one useful next audit surface, but did not establish a safe code change.

### MainActivity initializer inventory

At branch HEAD `8eae9b6290df3041cf998a59f21ff5ea6311d835`, `MainActivity.onCreate` calls 78 explicit `.initialize(...)` methods before `showContent()` and the first Compose composition. This is worth inspecting in the next Startup Insights/Perfetto capture, but it must not be treated as 78 expensive initializations. Representative implementations inspected in this pass are lightweight context/reference setup:

- `P2pStreamingEngine.initialize` stores the application context; engine creation is deferred until a stream/cache operation.
- `AppFileCache.initialize` stores a cache-directory reference.
- `EpisodeReleaseNotificationPlatform.initialize` and `AndroidAppUpdaterPlatform.initialize` store application context; the notification HTTP client is lazy.
- `ProfileBiometricAuth.initialize` stores a weak activity reference and launches legacy Keystore cleanup on an IO coroutine rather than blocking the main thread.
- `DownloadsPlatformDownloader.initialize` stores context and initializes export support; scheduler/store preparation is separately awaited by the startup preloader.

The list therefore needs per-call trace evidence before any initializer is moved. The call count alone does not demonstrate a launch regression.

### Existing startup split is already aligned with guidance

The current `StartupPreloader` awaits profile cache, watched data, watch progress, continue-watching preferences and the Home snapshot in its critical phase, while starting download-platform preparation concurrently. Its post-frame phase warms Live TV, player/P2P settings, servers, metadata settings, library and download transfer state. Android's current guidance supports deferring nonessential work after the first frame, but Nuvio already has this split; moving additional work requires proving that it is not needed for first Home readiness, offline routing, or notification/download correctness.

The application-owned manifests inspected here declare a FileProvider, while dependency-merged manifest providers cannot be confirmed without a merged-manifest artifact. Do not add AndroidX App Startup solely to follow generic advice: Gojek's 2026 report says its own adoption saved only a few milliseconds and was dropped. First establish whether Nuvio has multiple relevant eager providers and whether they are on the measured path.

### Evidence-led priority

1. R8 Configuration Analyzer report for the broad package keep rules (already identified in the benchmark note).
2. Primary DEX Startup Profile verification in the next authorized artifact.
3. Perfetto inspection of the 78 pre-composition initializer calls and the critical preloader steps; optimize only a measured expensive operation.

No runtime source or configuration change was made in this pass. No build, Gradle task, benchmark, device session or CI was run.

References: [Android startup best practices](https://developer.android.com/topic/performance/appstartup/best-practices), [Gojek Project Butter](https://www.gojek.io/blog/project-butter-a-journey-for-app-performance-improvement), [Reddit R8 case study](https://developer.android.com/blog/posts/how-reddit-used-the-r8-optimizer-for-high-impact-performance-improvements), [Sentry Android startup report](https://blog.sentry.io/android-sdk-faster-startup/).


## Benchmark fidelity audit — 15 November 2026, 22:36 UTC

A fresh inspection of the exact benchmark variant configuration found a higher-priority issue than changing runtime startup code:

1. `androidApp/build.gradle.kts` configures production `release` with R8 minification/resource shrinking (both default true) and `composeApp/proguard-rules.pro`. The custom `benchmarkRelease` build type only sets `.benchmark` application ID suffix and debug signing; it does not use `initWith(release)`. Android's AGP guidance says `initWith` is the mechanism for copying a build type's configuration. The phone runner uses `BenchmarkRelease` for Macrobenchmark, so the measured artifact does not inherit the explicitly configured production optimizer settings. Recommended correction: inherit release configuration, then override only suffix/signing; keep `nonMinifiedRelease` for profile collection. Regression-check both flavors, R8/resource shrink flags, profile packaging, non-debuggable/profileable state and install identity before any benchmark.
2. API 33 unrooted Macrobenchmark reset uninstalls and reinstalls the target APK, which clears app data. Nuvio's current startup benchmark requires an authenticated Home route. The runner currently accepts API 33 and reports only an ART comparability caveat after the run. It should preflight root capability and reject API 33 unrooted sessions for this authenticated Home benchmark; API 34+ is the preferred non-rooted path. AndroidX source documents the root vs reinstall distinction, and Android's current Macrobenchmark guide recommends API 34+ to persist state.
3. AndroidX Benchmark 1.5.0 exposes `ArtMetric` for JIT compilation, runtime class verification and supported-device class loading. Nuvio currently records only StartupTimingMetric/TTID/TTFD plus Startup Insights. Adding ArtMetric to both arms is a useful benchmark-only next step to check whether the packaged profile reduces runtime JIT/class-load work. Class-load tracepoints require API 35+ or API 31+ with ART Mainline >= `341511000`; optional metrics must remain optional. The 1.5.0 release includes an R8/AGP 9.1+ ArtMetric class-load fix, relevant to Nuvio's AGP 9.4.0.
4. The two JUnit arms each run ten iterations in separate batches. Sentry's October 2026 report used four interleaved rounds of ten runs per version with locked clocks. For Nuvio, repeat paired sessions with reversed/balanced arm order and retain per-arm environment snapshots/traces before claiming small gains.

No source/build configuration was changed because no local checkout was available to run the required test-first regression checks. These findings are documented in `android-startup-benchmark-phone-fix-2026-11-15.md`. No Gradle task, build, device benchmark or CI was run.

References: [AGP build variants](https://developer.android.com/build/build-variants), [Macrobenchmark overview](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview), [AndroidX CompilationMode source](https://github.com/androidx/androidx/blob/androidx-main/benchmark/benchmark-macro/src/main/java/androidx/benchmark/macro/CompilationMode.kt), [ArtMetric API](https://developer.android.com/reference/androidx/benchmark/macro/ArtMetric), [Benchmark 1.5.0 release notes](https://developer.android.com/jetpack/androidx/releases/benchmark), [Sentry methodology](https://blog.sentry.io/android-sdk-faster-startup/).


## Correction — generated benchmarkRelease is plugin-configured — 15 November 2026, 23:10 UTC

Withdraw the previous statement that Nuvio's custom `benchmarkRelease` block omits R8 because it lacks `initWith(release)`. The pinned AndroidX Baseline Profile Gradle plugin 1.5.0 creates and configures this build type. Android's official plugin guide explicitly says these generated variants are configured for their use case and shows a custom `create("benchmarkRelease")` block changing only signingConfig. Nuvio's signing and applicationIdSuffix overrides follow this customization model. Do not add `initWith` based on the earlier audit.

The concrete outstanding checks are artifact-level: confirm the resolved benchmark APK is non-debuggable/profileable and minified with the intended release ProGuard rules, and confirm it uses the isolated benchmark package/signing identity. These require an authorized diagnostic build; no such build was run.

API 33: the app-data-loss path applies only when AndroidX Macrobenchmark's instrumentation shell is neither root nor able to run `su root id`. Rooted API 33 uses `cmd package compile --reset` and preserves app data. The outer LADB shell's UID alone does not establish the instrumentation shell's root capability. API 34+ remains the simplest non-rooted reproducible benchmark platform.

References: [Baseline Profile plugin configuration](https://developer.android.com/topic/performance/baselineprofiles/configure-baselineprofiles), [Macrobenchmark setup](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview), [AndroidX CompilationMode source](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/benchmark/benchmark-macro/src/main/java/androidx/benchmark/macro/CompilationMode.kt).

## 15 November 2026 — deeper benchmark mechanics and launch-path cross-check

### Confirmed benchmark strengths

- The target source manifest explicitly declares `<profileable android:shell="true" />`. This enables shell profiling at source level; the final merged APK manifest still needs artifact-level verification.
- Nuvio's Compose TTFD contract is correctly connected: `MainActivity` uses `ReportDrawnWhen` tied to the `appReady` value received from AppGate. The UI Automator marker `nuvio_startup_ready` is emitted from the same state, and the benchmark also waits for `nuvio_benchmark_home`. TTID therefore remains first frame while TTFD waits for the usable Home state.
- AndroidX `StartupMode.COLD` clears the target shader cache, kills the target process, drops the kernel page cache, and verifies the process is stopped before each measured launch. Nuvio's ProfileInstaller 1.4.1 exceeds the ProfileInstaller minimum for the shader-cache broadcast. API 31+ supports the kernel page-cache operation without root, so the runner's API 33+ device floor is covered. Do not add duplicate cache clearing to the shell runner.
- These controls are separate from compilation-state preparation. API 33's unrooted pre-34 reinstall fallback can still erase the authenticated target app's data before measurement; a rooted instrumentation shell instead uses `cmd package compile --reset` and preserves it. An outer LADB shell UID is not proof of the instrumentation shell's root or `su` capability.

### ART diagnostics and reporting contract

AndroidX Benchmark 1.5.0 `ArtMetric` is a public API. Its exact result names are `artJitCount`, `artJitSumMs`, `artVerifyClassCount`, `artVerifyClassSumMs`, and conditionally `artClassLoadCount` / `artClassLoadSumMs`. Class-load data requires API 35+, or API 31+ with ART Mainline >= `341511000`. Release classes are normally verified at install time, so runtime class-verification metrics may legitimately be zero. Nuvio currently captures only `StartupTimingMetric` and its phone report only parses TTID/TTFD; optional ART output would need parser and regression-fixture support before it is useful. This is a benchmark instrumentation improvement, not an app runtime change.

AndroidX 1.5.0 also supports `androidx.benchmark.requireLockedClocks` for rooted physical devices. The current runner records the reported `cpuLocked` field but does not attempt to lock a non-rooted handset. Macrobenchmark is an end-to-end app benchmark, and Android guidance reserves forced clock locking primarily for Microbenchmark. Keep clock state as context rather than adding a root-only requirement to normal phone runs.

### New practice evidence

Genvi's Oct/Nov 2026 report measured 7.3 s to 3.2 s on its release app after deferring large tool modules, tab setup and the second blank-to-populated Home draw; its sample was five launches and should be treated directionally. TrulyMadly's Nov 7 practitioner post describes skipping unnecessary launch network calls when cache is fresh, removing obsolete screen configuration and moving hidden screens/noncritical work off the first-frame path, but provides no comparable timing series. RKMovies' Nov 13 post reports 250–350 ms TTID on one low-end phone after minimizing launch providers and delaying video surface creation; it is self-published and not a comparable Nuvio baseline. These are hypotheses to test against Nuvio traces, not a prescription to disable providers or defer required Home/offline state.

### Next evidence gates

1. R8 Configuration Analyzer for the minified production variants; AGP 9.4 meets the minimum, but no Gradle task was run.
2. Confirm Startup Profile primary-DEX placement in the built artifact.
3. Extend ArtMetric only with optional-field parser coverage and per-arm reporting.
4. Inspect actual Perfetto/Startup Insights before touching startup initialization. Keep paired sessions and raw traces for borderline gains.

References: [Macrobenchmark cold-start source](https://github.com/androidx/androidx/blob/androidx-main/benchmark/benchmark-macro/src/main/java/androidx/benchmark/macro/Macrobenchmark.kt), [MacrobenchmarkScope cache APIs](https://developer.android.com/reference/androidx/benchmark/macro/MacrobenchmarkScope), [ArtMetric implementation](https://github.com/androidx/androidx/blob/androidx-main/benchmark/benchmark-macro/src/main/java/androidx/benchmark/macro/Metric.kt), [R8 Configuration Analyzer](https://developer.android.com/topic/performance/app-optimization/r8-configuration-analyzer), [Genvi case study](https://genvi.co/blog/cutting-phone-cold-start-from-7-to-3-seconds), [TrulyMadly practitioner report](https://www.linkedin.com/posts/pulkitloya_android-kotlin-androiddevelopment-activity-7524833478069399552-UzGB), [RKMovies practitioner post](https://dev.to/hammiwor/why-my-1.17-mb-player-opens-in-under-400-ms-cold-zero-content-providers-lazy-init-and-a-startup-1i1h).

## 15 November 2026, 23:38 UTC — field variance and ART reset cross-check

- The phone runner already captures uptime (`/proc/uptime`), `sys.boot_completed`, battery and thermal-service data before and after the whole Macrobenchmark invocation. Do not add duplicate collection. The current snapshots do not provide per-arm timestamps or stratified summaries, so interpret the raw snapshots and, if needed, repeat complete paired runs both shortly after reboot and after several hours of uptime.
- Shubham Singh Bisht's October 2026 field report (one week of telemetry from thousands of classroom panels) found more than half of cold launches within two minutes of boot; the median was about 4.5 s overall and about 2.5 s after four hours uptime. It also showed how API-level/device cohort mismatch can make Play Console and local lab results disagree. The app-specific changes (WebView inflation, hidden ComposeView composition, 4K View hierarchy, bitmap decoding) are not directly transferable to Nuvio's Compose Multiplatform startup.
- The same report shows why TTID alone is insufficient: background initialization can compete with the UI thread on low-core devices and worsen the first usable/full-display result. Keep TTID and Nuvio's Home-ready TTFD together as acceptance criteria.
- Google/Grab's 19 Oct 2026 case study reports ~35% cumulative cold-start improvement from R8, Baseline/Startup Profiles, Full Mode and keep-rule refinement. Its key additional lesson is that Cloud Profiles can miss app-specific startup journeys; explicit Baseline Profile coverage of those journeys complements them. Nuvio already has the profile infrastructure, so Analyzer output and compiled artifact inspection are the evidence gates.
- Pinned AndroidX Benchmark 1.5.0 already includes ART runtime-image controls for API 34+ so the no-compilation arm does not become artificially faster after the first launch. It clears runtime images where supported and uses a poisoning workaround where necessary. Do not add custom ART image clearing.
- AndroidX Benchmark 1.6.0-alpha01 (7 Oct 2026) adds optional heap profiling in a separate profiling pass and broader fixed-performance clock locking. It remains alpha; clock-lock support is primarily useful for Microbenchmark and is not a reason to change Nuvio's Macrobenchmark. Retain 1.5.0 as the comparison baseline.
- No code/configuration change was justified. No Gradle task/build, profile collection, device benchmark or CI was run.

References: [Teachmint startup case study](https://shubhamsinghbisht.com/articles/android-app-start-25-percent-faster/), [Grab R8/profile-guided optimization](https://developer.android.com/blog/posts/grab-r8-profile-guided-optimization-anr-startup-time), [AndroidX Benchmark release notes](https://developer.android.com/jetpack/androidx/releases/benchmark), [AndroidX CompilationMode](https://github.com/androidx/androidx/blob/androidx-main/benchmark/benchmark-macro/src/main/java/androidx/benchmark/macro/CompilationMode.kt).

## 17 November 2026 — R8 Analyzer as the next concrete optimization input

AGP 9.4.0 satisfies the AGP 9.3+ requirement for the R8 Configuration Analyzer. A normal minified benchmark build should produce `configanalyzer.html` alongside its mapping file. Nuvio's existing shrinker file contains several wide keep scopes (Supabase/Ktor, dynamic plugins, P2P/JNI, Media3/ExoPlayer and MPV), but their necessity cannot be judged from their breadth alone: reflection, generated serialization, runtime plugin loading, native method names and player integration can make some scopes contractually required.

The startup optimization decision is therefore to collect the reports for `fullBenchmarkRelease` and `playstoreBenchmarkRelease`, inspect each blocking rule and its origin, and then confirm runtime contracts before narrowing any keep rule. The benchmark workflow now preserves those reports, Gradle profile HTML, build logs and per-distribution elapsed timings as a separate diagnostic artifact. No ProGuard/R8 rule was modified and no runtime startup speedup is claimed.

References: [R8 Configuration Analyzer](https://developer.android.com/topic/performance/app-optimization/r8-configuration-analyzer), [Grab R8/profile case study](https://developer.android.com/blog/posts/grab-r8-profile-guided-optimization-anr-startup-time), [Tinder keep-rule case study](https://developer.android.com/blog/posts/tinder-cuts-app-cold-starts-by-47-with-new-r8-configuration-analyzer).


### CI cache-key contract follow-up — 17 November 2026

The Rust compiler fingerprint is now emitted as a step output and referenced via `steps.rust-toolchain.outputs.cache-key`. GitHub's `env` expression context does not include arbitrary environment variables inherited from a previous step through `GITHUB_ENV`; using a step output avoids a silently empty compiler segment in the Cargo target cache key. The pinned `cargo-ndk` binary cache is independently keyed by its exact tool version. The bundle static contract now checks this distinction.

## External performance research follow-up — 18 November 2026

### Evidence reviewed

The live branch was inspected at `main-build-testing`; the earlier checkpoint commit remains `42e3dcdc4e6506f5c652e7040d4ce226b9f4372e`. Relative to the current `enhanced` branch, GitHub reports that `main-build-testing` is 133 commits ahead and 2,249 behind, with merge base `0ce28ba7e64b887f1666196490be4cad14d58462`. This is a divergent-history comparison, not the previous screenshot's 24-ahead/0-behind comparison-base metric. Keep the benchmark measurement baseline separate from source-branch ancestry.

Pinned versions on `main-build-testing`:
- Android Gradle Plugin 9.4.0
- AndroidX Macrobenchmark 1.5.0
- Coil 3.6.3
- Compose Multiplatform 1.13.0-beta01
- Kotlin 2.4.10
- kotlinx-coroutines 1.10.2

Context7 verified Coil 3.6.3 documentation for request sizing, Compose painter sizing and cache preloading. Android Developers' current docs and AndroidX release notes were checked separately. Exa was not used.

### 1. Baseline Profile distribution is a first-order performance variable

Community reports in r/Nuvio repeatedly compare noticeably smoother Play Store installs with sideloaded GitHub APKs:
- The 6 August post includes a side-by-side cold-start GUI comparison of Play Store and GitHub builds and was reported with 374 votes.
- The follow-up guide, updated 11 November, describes forcing ART compilation on the sideloaded Android TV build and reports smoother behavior afterward.

These are user reports, not controlled Android phone benchmarks, and the Reddit posters' explanations should not be treated as proof of the precise cause. However, Android's official documentation confirms that Baseline Profiles provide install-time optimization when delivered/installed correctly, and explicitly warns that non-Play distribution channels may not get equivalent install-time application; benefits may wait for background dexopt. Official verification is to inspect the built APK and confirm `assets/dexopt/baseline.prof` exists and is non-empty. Profile source text alone is not proof that ART received an installable profile.

Implication for our measurement:
- Keep the existing `CompilationMode.None()` vs `CompilationMode.Partial(BaselineProfileMode.Require)` cold-start A/B.
- Validate each actual benchmark APK's compiled profile and package identity before installing.
- Record installation path and ART compilation state; distinguish raw sideloaded first launch from a profile-installed/compiled install.
- Do not claim “beats official Nuvio” based only on a profile-required Macrobenchmark arm. Also measure the ordinary distribution path that a user actually installs.

References:
- https://www.reddit.com/r/Nuvio/comments/1vgyx6q/nuvio_github_apk_vs_google_playstore_gui/
- https://www.reddit.com/r/Nuvio/comments/1vw6vil/how_to_get_sideloadedgithub_nuvio_to_run_faster/
- https://developer.android.com/topic/performance/baselineprofiles/overview
- https://developer.android.com/topic/performance/baselineprofiles/debug-baseline-profiles

### 2. Official Nuvio has since made performance-focused changes worth accounting for

The official Nuvio profile generator at upstream commit `81f836d40070ad96f17d8ff132fc7b72dfb4aef6` has separate Startup Profile and non-startup Baseline Profile collection passes. The non-startup pass exercises home scrolling, hero details, poster details and tab visits. This is a stronger coverage model than a startup-only journey; Enhanced's own current profile and benchmark sources must be compared directly before claiming profile-coverage superiority.

Upstream PR #2239 (`Optimize custom poster URL resolving performance`) explains a concrete Compose scrolling bottleneck:
- Regex compilation, temporary maps and repeated string replacement occurred per custom-poster URL resolution.
- The fix caches tokenized patterns and fills URLs with one StringBuilder pass.
- Continue Watching custom poster URLs are remembered to avoid repeat resolution during recomposition.
- The PR explicitly calls out allocation pressure, GC frequency, CPU spikes and UI stutter as the motivation; it reports manual output-equivalence checks, not a numeric benchmark.

Enhanced's `CustomPosterUrlResolver.kt` already contains the same class of optimisation: a synchronized bounded prepared-pattern cache, one-pass token scanning and StringBuilder replacement. Do not port the upstream PR blindly; first verify the Home/Continue Watching call-site memoization and test that list recomposition does not redo URL resolution. The resolver internals are already implemented in the inspected branch.

Upstream PR #2278 records separate fixes for binge reuse identity (filename, then infoHash fallback) and a bounded minimum lead time for next-episode prefetch. This is playback prefetch reliability rather than app cold-start performance, so keep it out of startup claims; it may inform a distinct player-responsiveness benchmark.

References:
- https://github.com/NuvioMedia/NuvioMobile/blob/81f836d40070ad96f17d8ff132fc7b72dfb4aef6/baselineprofile/src/main/kotlin/com/nuvio/baselineprofile/BaselineProfileGenerator.kt
- https://github.com/NuvioMedia/NuvioMobile/pull/2239
- https://github.com/NuvioMedia/NuvioMobile/pull/2278

### 3. Coil 3.6.3 audit: catalog prefetch is bounded; Home hero prefetch merits a trace

Enhanced's existing `PosterImagePrefetch.kt` explicitly computes the rendered poster dimensions (from its DpSize or card-shape width/aspect ratio) and passes a pixel `Size` to each upcoming catalogue request. This is a good existing optimization; do not replace it with custom `rememberAsyncImagePainter` calls or add a second prefetch layer without trace evidence.

In `HomeHeroSection.kt`, neighbor backdrop and logo prefetch requests are enqueued with `ImageRequest.Builder(context).data(url).build()` and no explicit size. Coil 3.6.3 documents that `rememberAsyncImagePainter` defaults to `Size.ORIGINAL` unless a constraints resolver is supplied; `AsyncImage` has its own constraints-aware sizing behavior. A request enqueued without a target does not inherit the displayed AsyncImage's measured constraints. This is a candidate for unnecessary original-size decode/cache memory, particularly for original-resolution backdrop URLs, but the exact decoded dimensions, cache-key reuse and runtime cost have not been measured in Nuvio.

Next evidence step:
1. Inspect `heroArtworkUrl` output variants and actual image source dimensions for the benchmark dataset.
2. Use a trace to count prefetch decode sizes, concurrent decodes, memory cache entries and time overlapping first interaction.
3. Compare current behavior against explicit bounds matched to actual hero view dimensions. Also compare disk-only preloading via Coil's documented `BlackholeDecoder` path, with memory cache disabled.
4. Retain whichever path improves first display / scroll smoothness without increasing network waits, repeat fetches or memory pressure. A disk-only preload is not automatically faster for the first visible image.

Coil 3.6.3 API evidence:
- `rememberConstraintsSizeResolver()` is intended when a custom painter needs on-screen constraints; it must be applied both to the ImageRequest and the Image modifier.
- `ImageLoader.enqueue(ImageRequest)` preloads to disk and memory cache by default.
- Coil's documented disk-only path disables memory cache and uses `BlackholeDecoder.Factory()` to avoid bitmap decoding; this is appropriate for warming disk cache only, not necessarily for a next-frame visible image.
- Current Coil 3.6.3 upgrade docs confirm that the painter defaults to `Size.ORIGINAL` and that Compose image APIs are restartable/skippable.

References:
- https://github.com/coil-kt/coil/blob/3.6.3/coil-compose/README.md
- https://github.com/coil-kt/coil/blob/3.6.3/docs/faq.md
- https://github.com/coil-kt/coil/blob/3.6.3/docs/upgrading_to_coil3.md

### 4. Composition tracing should be added to the measurement-only configuration

The Google `android/performance-samples` repository currently includes Macrobenchmark, Compose recomposition tracing and JankStats examples. Android Developers' current Macrobenchmark tracing instructions require:
- `androidx.compose.runtime:runtime-tracing` in the target app variant.
- `androidx.tracing:tracing-perfetto` and `tracing-perfetto-binary` in the Macrobenchmark test module, not the production app.
- `androidx.benchmark.fullTracing.enable=true` as the instrumentation argument. The old `perfettoSdkTracing` name is deprecated.

The existing project already retains Perfetto trace output for its startup A/B. Next step is to check whether Compose runtime tracing is present in the benchmark variant and the instrumentation arg is enabled; ordinary system traces alone do not guarantee named composable slices. If absent, add dependencies only to the benchmarkable app/test variants and preserve the production APK size boundary. Use the trace to locate high-cost Home rows, hero layers and first composition rather than assuming which component is slow.

References:
- https://github.com/android/performance-samples
- https://developer.android.com/develop/ui/compose/tooling/tracing
- https://developer.android.com/topic/performance/benchmarking/macrobenchmark-instrumentation-args

### 5. Separate first frame, usable Home and browse/jank

The actual MainActivity source uses `ReportDrawnWhen { appReady.value }` and passes readiness from AppGate. This correctly makes TTFD more meaningful than a first-frame-only metric. The existing instrumentation also waits for a separate Home route marker and fully drawn marker. Preserve both; a route-mounted marker must not replace the app's readiness contract.

The next benchmark matrix should report:
- Cold TTID (first frame)
- Cold TTFD (visible and usable Home, with the existing fully-drawn signal)
- Home first-content readiness / first representative catalog poster only as separate supplementary milestones; do not redefine Android TTFD to wait for every remote catalog.
- Browse: fixed scroll distance through a deterministic, preloaded set of poster rows with frame timing/jank metrics.
- Navigation: fixed root-tab journey after warm-up, recording frame timing and transition latency.
- Startup compilation: no compilation, required Baseline Profile, partial/profile-required; full compilation retained only as a diagnostic.

Use the same APK signing/package, profile state, device, display refresh, network fixture, catalog data, account state, thermal/battery conditions and repeat count across arms. Report median and distribution, not a single run. Capture the profile output and Perfetto trace associated with every arm.

Official Android docs define TTID as first UI frame and TTFD as first frame after `reportFullyDrawn`; Compose `ReportDrawn` APIs should represent actual user readiness. Median cold-start measurements on a physical device are the recommended comparison.

References:
- https://developer.android.com/reference/kotlin/androidx/benchmark/macro/StartupTimingMetric
- https://developer.android.com/topic/performance/issues/launch-time
- https://developer.android.com/topic/performance/baselineprofiles/measure-baselineprofile
- https://developer.android.com/codelabs/jetpack-compose-performance

### 6. Community reports: separate app performance from add-on/network latency

Public r/Nuvio and GitHub reports include complaints about slow poster/catalogue display, cold-start delay and sluggish UI. They are useful symptom reports, not controlled evidence that Nuvio's own renderer or networking is the cause:
- A mobile issue reports slow metadata/poster and catalog rows; maintainer response says catalogue/add-on metadata is upstream of Nuvio.
- A separate report says Cinemeta-fed posters lagged while another add-on loaded art quickly; it is anecdotal and tied to one provider.
- Android TV users compare Play Store and GitHub builds and report significant differences; platform/device and distribution-specific results cannot be generalized to Android phone results.

This reinforces a benchmark control requirement: fixed local or deterministic fixture content is required to isolate app rendering from third-party add-on response time. Run a second end-to-end benchmark with real catalogs after the isolated app benchmark, recording server/network wait separately.

References:
- https://github.com/NuvioMedia/NuvioMobile/issues/1486
- https://github.com/NuvioMedia/NuvioMobile/issues/1129
- https://www.reddit.com/r/Nuvio/comments/1wvzreb/android_tv_latest_update_takes_2030_seconds_stuck/

### 7. Current priority order

1. **Profile delivery audit:** inspect each actual full/playstore benchmark APK for non-empty `assets/dexopt/baseline.prof`; validate candidate profile paths and whether the user-facing distribution installs or applies it. Do not alter `mergeIntoMain=false` until variant output/package paths are proven.
2. **Benchmark trace coverage:** confirm runtime-tracing is included in the benchmark variant and fullTracing instrumentation arg is set; use named composable slices for the Home startup and scroll trace.
3. **Complete user-journey profile coverage:** the generator now adds a separate Home feed + catalogue shelf browse pass. Next, add hero/poster detail and root-tab journeys only when deterministic seeded content and selectors exist; keep each journey fail-fast.
4. **Image prefetch decode/cache parity:** bounded Home hero prefetch and display-matched shelf scale are implemented. Use Coil/Perfetto traces to verify memory-cache reuse, decoded pixel sizes and transition behavior before claiming a measurable improvement.
5. **Allocation/CPU audit:** inspect Continue Watching custom poster URL call-site memoization; resolver internals already cache tokens and use one-pass replacement.
6. **R8/startup DEX analysis:** inspect Configuration Analyzer output, Startup Profile rule composition and primary DEX contents before applying keep-rule changes. Avoid broad keep rules; measure the resulting binary and startup.
7. **Browse and navigation benchmark:** add measured frame timing/jank metrics for deterministic vertical scroll, horizontal shelves and root-tab journeys; Baseline Profile collection alone does not quantify frame performance.

### Research coverage and limitations

- GitHub: inspected Enhanced's branch source, existing benchmark research/phone notes, Baseline Profile configuration, Home hero, poster prefetch and custom poster URL resolver; inspected upstream Nuvio's profile generator and PRs #2239/#2278.
- Public social/forum search: found Reddit r/Nuvio reports relevant to APK distribution, startup and poster loading. Targeted X/Twitter searches did not return verifiable relevant posts in this pass. Do not claim X/Twitter investigation produced findings.
- Exa was unavailable during the earlier research snapshot but was restored on 18 November. This follow-up used Exa to cross-check Coil 3.6.3 image sizing/cache guidance, practitioner Baseline Profile journeys and current AndroidX profile/UIAutomator guidance.
- No production code, tests, build scripts, generated profiles, APKs, device runs or CI were changed or started in this research cycle. This document update is research-only. No Enhanced-vs-official speed superiority is claimed; it requires matched physical-device results.


## 18 November 2026 — improvement cycle 49: benchmark diagnostics and source contracts

### Startup Insights in both cold-start comparison arms

- Enabled AndroidX Benchmark Startup Insights for the existing `startupNoCompilation` and `startupWithBaselineProfile` tests using `ExperimentalConfig(null, new StartupInsightsConfig(true))`.
- Updated the Java `MacrobenchmarkRule.measureRepeated` call to the AndroidX 1.5.0 experimental-config overload. Its argument order is package, metrics, iterations, experimental config, compilation mode, startup mode, setup block and measure block.
- The measurement still emits only the two existing `StartupTimingMetric` result records and keeps ten cold iterations per arm. Startup Insights adds trace-based diagnostic insight; it does not add application runtime work or change the app's startup behavior.
- Kept `ArtMetric` deferred. The current result contract deliberately requires exactly the two timing arms and validates TTID/TTFD samples and traces. Optional ART fields need their own parser/report fixtures before they can safely join this run.

API evidence:
- AndroidX Benchmark 1.5.0 is the repository-pinned stable version.
- The public MacrobenchmarkRule API exposes the `ExperimentalConfig` overload with the parameter order now used by StartupBenchmark.
- Startup Insights is enabled through `StartupInsightsConfig` inside `ExperimentalConfig`.

### Regression-contract corrections

- Updated the readiness regression to assert the actual multiline Compose semantics block and the `testTag = "nuvio_startup_ready"` mapping used by MainActivity.
- Restricted the no-swallowed-selector-exception assertion to `StartupReadiness.markerVisible`. Best-effort diagnostic helpers may legitimately return an unavailable state; they do not turn marker-query failures into timeouts.
- Updated the metric-contract test to check Java's `CompilationMode.None.INSTANCE` interop and the actual `CompilationMode.Partial(BaselineProfileMode.Require)` construction.
- Updated the phone test to check the shared `StartupReadiness` helper instead of expecting diagnostic methods to be duplicated in both benchmark callers.

Verification boundary:
- Source was re-fetched from `main-build-testing` after the changes. The shell regression scripts were not executed because this environment has no mounted repository checkout.
- No Gradle task, APK build, device run, profile generation, Macrobenchmark or CI was started.
- This improves benchmark diagnosis and prevents stale preflight assertions; it is not an app startup speedup. No TTID/TTFD improvement is claimed.

References:
- https://developer.android.com/reference/androidx/benchmark/macro/junit4/MacrobenchmarkRule
- https://developer.android.com/reference/androidx/benchmark/ExperimentalConfig
- https://developer.android.com/jetpack/androidx/releases/benchmark

## 18 November 2026 — improvement cycle 50: protect authenticated API 33 benchmark state

- The phone runner now distinguishes profile collection/variant installation from authenticated Home measurement. On API 33, only `run` and `measure` require the shell to pass an already-rooted `id` or `su root id` check.
- This avoids starting Macrobenchmark on an unrooted API 33 device where AndroidX's pre-34 compilation reset may uninstall/reinstall the target app and erase the signed-in benchmark Home state.
- API 33 profile collection without root remains supported; API 34+ measurement remains available without root.
- Applied the equivalent capability check to the desktop ADB runner, whose combined workflow always proceeds from profile capture to authenticated measurement. API 28–33 require the root-capable shell; API 34+ remains the preferred non-rooted path.
- Extended the mocked phone-runner fixture to cover API 33 unrooted profile capture, unrooted measurement rejection before `am instrument`, successful measurement through `su root id`, and an already-root shell. Added static assertions for the desktop runner's matching guard.

This is a benchmark-state preservation and measurement-validity fix, not a runtime performance optimization.

Verification boundary:
- All changed files were re-fetched from the remote target branch and their expected guard/configuration fragments were confirmed.
- The mocked shell suite has not been executed in this environment; the new fixtures therefore remain pending execution. No build, Gradle task, CI workflow, physical-device measurement or profile collection was started.
- The current benchmark remains unauthorised for API 33 unrooted authenticated measurement. Use API 34+ for the normal unrooted path.
- No Nuvio-vs-official performance advantage is claimed. Equivalent device measurements are still required.

References:
- https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview
- https://developer.android.com/reference/androidx/benchmark/macro/junit4/MacrobenchmarkRule


## 18 November 2026 — improvement cycle 51: bound Home hero neighbour image prefetch

### Finding

The Home hero prefetch effect previously enqueued neighbour backdrop and logo requests using a bare `ImageRequest.Builder(context).data(url).build()`. Unlike the visible `AsyncImage`, this request did not inherit the image's measured Compose constraints.

Coil 3.6.3's defaults leave an un-sized `ImageRequest.Builder` at `Size.ORIGINAL`. The visible hero backdrop is measured to the Home hero viewport and rendered with `ContentScale.Crop`; the full-bleed logo is constrained to its content area and rendered with `ContentScale.Fit`.

### Change

- Added `HeroImagePrefetch.kt` with pure, allocation-light sizing and target-selection helpers.
- Backdrop prefetch requests now specify positive pixel dimensions derived from the measured hero viewport and map the existing crop rendering to Coil `Scale.FILL`.
- Full-bleed logo requests now specify pixel dimensions derived from the same content width fraction, content maximum width, logo width fraction and horizontal content/vertical-bar padding as the displayed logo. The 2.6:1 aspect ratio is used to derive logo height, and Coil `Scale.FIT` matches the visible content scale.
- Invalid/non-finite/zero bounds or blank URLs skip optional prefetch instead of falling back to an unbounded original-size request.
- The existing neighbour selection, prefetch timing, singleton image loader, metadata prefetch and displayed image composables are unchanged.

### Evidence

- Coil 3.6.3 documentation confirms `AsyncImage` determines image size from composable constraints, whereas `rememberAsyncImagePainter` defaults to original dimensions unless a resolver is supplied; the Coil request defaults also use `Size.ORIGINAL`.
- Coil 3.6.3 exposes `ImageRequest.Builder.size(width, height)` and `scale(Scale)`; `Scale.FILL` corresponds to crop/fill and `Scale.FIT` to fit behavior.
- The existing catalogue poster prefetcher already passes rendered pixel sizes and was deliberately left unchanged.

References:
- https://github.com/coil-kt/coil/blob/3.6.3/coil-compose/README.md
- https://github.com/coil-kt/coil/blob/3.6.3/coil-core/src/commonMain/kotlin/coil3/request/ImageRequest.kt
- https://github.com/coil-kt/coil/blob/3.6.3/coil-core/src/commonMain/kotlin/coil3/size/Scale.kt

## 18 November 2026 — improvement cycle 52: omit hidden card-hero logo prefetch

Card-style Home hero renders its poster/backdrop artwork but does not render the overlaid `HeroContentBlock` or its logo. The previous neighbour prefetch nevertheless queued each neighbour's logo URL in this layout.

- The pure target selector now emits a logo target only when the hero is full-bleed, the URL is non-blank and the computed pixel bounds are valid.
- The Compose layer avoids calculating logo bounds at all for card style. Backdrop artwork prefetch remains enabled.
- Full-bleed tablet and phone content use their corresponding vertical-bar/edge padding calculations; card style does not enter the logo path.
- Added commonTest cases for full-bleed crop/fit targets, card-style logo omission, aspect-ratio-derived logo dimensions, max-width/padding/fraction limits, narrow viewport, invalid dimensions and blank URLs.

### Validation boundary

- A local standalone `kotlinc` fixture compiled the fetched `HeroImagePrefetch.kt` helper source and executed eight behavioral assertions successfully.
- The repository's Compose Multiplatform `commonTest` suite was not run. No Gradle task, build, CI, emulator or physical-device benchmark was started.
- No memory, decode-time, transition-latency or user-perceived speedup is measured. The expected effect is to bound the neighbour backdrop/logo decode requests to useful rendered dimensions and avoid the hidden card-style logo request; Perfetto/Coil tracing and device comparison are still needed to quantify the impact.
- No changes were made to catalogue poster prefetch, visible hero image rendering, trailer behavior or metadata-fetch ordering. No Enhanced-vs-official performance advantage is claimed.


## 18 November 2026 — improvement cycle 53: match shelf prefetch scale to displayed artwork

### Finding

The shared `PosterRowImagePrefetchEffect` already requested rendered pixel dimensions, but it did not set Coil's scale. Coil's bare `ImageRequest.Builder` default is `Scale.FIT`. The visible Home catalogue cards use `ContentScale.Crop`, and the normal Continue Watching card/wide/poster artwork also uses Crop. Cloud-library artwork is the exception in wide and poster layouts, where the visible composable explicitly uses Fit; the card layout still uses Crop.

For Coil 3.6.3, `AsyncImage` maps `ContentScale.Fit` / `Inside` to `Scale.FIT` and other content scales such as Crop to `Scale.FILL`. The size/scale pair affects the decoded result and whether a prefetched memory-cache entry is suitable for the visible request. A generic prefetch Fit request can therefore produce an image size that does not match the Crop display request.

### Change

- Added `PosterPrefetchScale` to carry display scale with each prefetch target.
- Shelf prefetch now maps Crop targets to Coil `Scale.FILL` and Fit targets to Coil `Scale.FIT`.
- Home catalogue targets retain Crop. Continue Watching target creation selects Crop for card style and all non-cloud artwork, and Fit for cloud-library wide/poster layouts only.
- Preserved the existing fallback URL cache-key extras, rendered pixel sizing, prefetch window, queue-ahead count and skip count.
- Kept the new scale field after the existing optional `sizeDp` property to preserve the data class's previous positional constructor shape.

### Tests and evidence

- Added focused commonTest cases for catalogue Crop, normal Continue Watching Crop, cloud card Crop and cloud wide/poster Fit.
- A standalone `kotlinc` fixture compiled the exact pure scale helper and passed four behavior cases. The Compose commonTest suite itself remains unexecuted.
- Coil 3.6.3 source maps Compose content scale to `Scale.FILL` / `Scale.FIT`; its `Precision.INEXACT` documentation confirms that a sufficiently large cached image can be reused by a smaller AsyncImage request. We did not force `Precision.INEXACT` on prefetch requests; the change addresses the proven scale mismatch without changing precision policy.

References:
- https://github.com/coil-kt/coil/blob/3.6.3/coil-compose-core/src/commonMain/kotlin/coil3/compose/internal/utils.kt
- https://github.com/coil-kt/coil/blob/3.6.3/coil-core/src/commonMain/kotlin/coil3/request/ImageRequest.kt
- https://coil-kt.github.io/coil/api/coil-core/coil3.size/-precision/-i-n-e-x-a-c-t/index.html
- https://github.com/coil-kt/coil/issues/2766

### Verification boundary

- Remote source/test files were re-fetched. Four local helper assertions passed.
- The repository's commonTest suite was not run. No Gradle task, APK build, CI, emulator or device test was started.
- No cache hit-rate, decode-time, memory or scroll-jank measurement is available yet. The likely benefit is better prefetch/display decode parity and less avoidable reloading, but it requires Coil/Perfetto traces to measure.
- No app visible rendering or content scale was changed; only the prefetch request matches the existing visible scale.


## 18 November 2026 — improvement cycle 54: extend Baseline Profile coverage to Home browsing

### Finding

The branch's `BaselineProfileGenerator` only collected the launcher startup journey. Android's Baseline Profile guidance recommends covering important in-app journeys as well, including scrolling lists. The app already exposes `testTagsAsResourceId` and a Home-ready marker, so it can use Compose test tags as stable UI Automator selectors without adding debug-only code paths.

### Change

- Added `nuvio_benchmark_home_scroll` to the Home vertical `NuvioScreen` LazyColumn and `nuvio_benchmark_catalog_row` to Home catalogue shelf LazyRows.
- Added a separate `homeBrowseJourneys` Baseline Profile collection pass. It launches the signed-in benchmark app, waits for the existing Home + fully-drawn markers, scrolls the Home feed until a catalogue shelf is found, scrolls that shelf in both horizontal directions, then returns the Home feed upward.
- Set the new collection to `includeInStartupProfile=false`. The existing `startup` pass remains the only Startup Profile input; `home_browse` contributes only Baseline Profile rules. Existing `mergeIntoMain=false`, `saveInSrc=true`, flavor-specific generation and manual profile workflow settings are unchanged.
- Added bounded, condition-based `StartupReadiness.scrollUntilMarker` and fail-fast `scrollRequired` helpers. The pass performs a required downward Home scroll first, checks the catalogue row has non-empty visible screen bounds before attempting horizontal scrolling, scrolls the shelf both ways, and returns Home upward. Missing, off-screen or non-scrollable targets fail with diagnostics rather than silently generating incomplete coverage. UI Automator's `scroll(Direction, percent)` returns false when a gesture reaches that direction's boundary; the helper treats this documented boundary result as normal rather than a failed gesture, while still surfacing runtime exceptions.
- Updated the phone runner to require a non-empty `home_browse-baseline-prof` file as well as the existing Startup Profile output. Its mocked fixture now rejects missing, empty and whitespace-only Home browse profile output, and confirms both named profile outputs are retained. The desktop and LADB instructions now state the populated, horizontally scrollable catalogue prerequisite.
- Updated the startup-readiness regression contract to require both Compose selectors, the browse profile test, the non-Startup-Profile flag, the bounded/visible scrolling helpers and both runner prerequisites.

### Research and API evidence

- Android's guidance recommends Baseline Profiles for important journeys in addition to startup, and its debug guide calls out covering important user journeys: https://developer.android.com/topic/performance/baselineprofiles/debug-baseline-profiles
- `BaselineProfileRule.collect` documents `outputFilePrefix` per critical journey and `includeInStartupProfile` to restrict Startup Profile inclusion to startup flows: https://developer.android.com/reference/androidx/benchmark/macro/junit4/BaselineProfileRule
- Repository pins UI Automator 2.4.1. The official release notes confirm that version and the 2.4 API series: https://developer.android.com/jetpack/androidx/releases/test-uiautomator
- The Home browse profile requires a signed-in benchmark account and at least one populated, horizontally scrollable catalogue. This is deliberately explicit in the generator documentation; a blank account must not produce a false-success profile.

### Verification boundary

- Remote Home, catalogue, profile generator, readiness helper and regression script were re-fetched after the changes. Source-level assertions confirm both markers and the Baseline Profile-only collection wiring.
- The pure scale helper's four local cases passed; the repo's Android instrumentation/Compose test suites were not run.
- No Gradle task, Baseline Profile generation, APK build, CI, device interaction or Macrobenchmark was started. The new browse journey still needs a supported physical device and a seeded signed-in benchmark catalogue before the generated profile can be validated.
- This adds code paths to the profile collection source; it does not itself change a user's installed Baseline Profile until the profile is generated, reviewed and packaged. No runtime performance advantage is claimed yet.

## 19 November 2026 — improvement cycle 55: measure ART work in both cold-start arms

### Finding

The existing cold-start comparison measured TTID and TTFD and enabled Startup Insights, but it did not collect Android Runtime compilation/verification metrics. That meant the comparison could show a startup-time difference without showing whether the packaged Baseline Profile reduced runtime JIT work or class verification during the measured launch.

The repository pins AndroidX Benchmark/Macrobenchmark 1.5.0. AndroidX 1.5.0 provides androidx.benchmark.macro.ArtMetric; its always-emitted measurements are artJitCount, artJitSumMs, artVerifyClassCount and artVerifyClassSumMs. Class-load measurements are conditional: artClassLoadCount and artClassLoadSumMs are omitted when the device does not expose the required ART tracepoints (API 35+, or API 31+ with ART Mainline version at least 341511000, with AndroidX's documented unknown-version handling).

### Change

- Added ArtMetric to the no-compilation and required-Baseline-Profile StartupBenchmark measurement arms.
- Both arms continue to share the same ten cold iterations, StartupTimingMetric, Startup Insights configuration, pressHome setup and Home/fully-drawn readiness.
- Kept compilation modes unchanged: the baseline remains CompilationMode.None; the profile arm remains CompilationMode.Partial(BaselineProfileMode.Require).
- Extended the static startup metric contract to require exactly two ArtMetric instances, one per comparison arm.

### Evidence

- AndroidX Benchmark 1.5.0 release notes: https://developer.android.com/jetpack/androidx/releases/benchmark
- AndroidX ArtMetric API reference: https://developer.android.com/reference/androidx/benchmark/macro/ArtMetric
- AndroidX 1.5.0 ArtMetric implementation and MetricResult behavior were checked through Context7 against the AndroidX repository. MetricResult uses sample standard deviation (n - 1) for coefficient of variation and reports CV as zero when the mean is zero.

### Verification boundary

- Remote benchmark source and contract were re-fetched after the edits and confirm both arms instantiate ArtMetric.
- No Gradle compilation, Macrobenchmark execution, physical-device test, profile generation, APK build or CI workflow was run. The source-level contract script has not been executed.
- No reduction in JIT count, verification work, TTID or TTFD is claimed. The added metric is diagnostic; actual ART measurements are required before drawing a performance conclusion.


## 19 November 2026 — improvement cycle 56: validate and report ART startup diagnostics

### Finding

Collecting ArtMetric alone would be insufficient if the phone runner ignored its output or treated missing optional class-load tracepoints as zero work. The reporting path must validate the ART samples against AndroidX's statistics and distinguish "not emitted" from a measured zero.

### Change

- Extended phone-runner JSON validation to require both startup result records and exactly ten samples for each always-emitted ART metric in each arm: JIT count/time and runtime class-verification count/time.
- ART measurements are validated as non-negative values. The runner cross-checks sample extrema, the interpolated median and AndroidX coefficient of variation against the raw per-iteration samples.
- Correctly handles all-zero metrics: when the mean is zero, AndroidX reports coefficient of variation as zero; the validator now mirrors that rule rather than dividing by zero.
- Class-load count and duration are treated as one optional pair. The pair must be present and valid in both arms or absent in both; a half-present pair is rejected.
- Added an ART section to benchmark-summary.txt showing the median JIT methods/time and runtime verification classes/time for each arm. When class-load tracing is unavailable, the report explicitly says that the metrics were not emitted instead of presenting fabricated zero values.
- Brought the desktop ADB runner's output contract into line with the phone path: it now requires all four always-emitted ART metric names in every flavor's Macrobenchmark log, while optional class-load metrics remain non-mandatory. The shared static metric contract checks both runners.
- Extended the mocked phone-runner fixtures with representative ART values, all-zero metrics, missing required ART data, negative sample values, inconsistent CV values, an unpaired optional class-load metric, and a valid result with both class-load metrics omitted. The no-class-load and unpaired fixtures preserve valid JSON structure.

### Research and API evidence

- AndroidX 1.5.0 ArtMetric emits JIT and runtime verification measurements for each capture; class-load measurements are conditionally omitted according to device API level and ART Mainline support: https://developer.android.com/reference/androidx/benchmark/macro/ArtMetric
- AndroidX MetricResult calculates median from sorted raw measurements, coefficient of variation from sample standard deviation divided by the mean, and zero CV when the mean is zero. This behavior was checked against AndroidX source via Context7.
- The runner deliberately does not infer that class loading is zero when fields are absent. Unsupported tracepoints and a measured zero are different states.

### Verification boundary

- The modified phone runner, benchmark fixture and static contract were re-fetched from main-build-testing. The new source fragments and mocked fixture branches were reviewed, including the JSON-removal transforms.
- The shell regression suite has not been executed in this environment; all new fixtures remain pending a future authorized test run. No build, CI, Gradle task, instrumentation run, device measurement, profile generation or APK operation was started.
- The values in the mocked JSON are test fixtures only and are not Nuvio measurements. The summary is descriptive and does not claim statistical significance or an Enhanced-vs-official speedup.
- The next useful measurement step is to run the shell regression suite, then collect the paired startup results on a supported physical phone and inspect each referenced Perfetto trace. Separately, the Home browse CUJ should gain a FrameTimingMetric run once its seeded-device journey can be measured deterministically; do not add its results to the startup comparison or Startup Profile.


## 19 November 2026 — improvement cycle 57: make Home content, not a timeout, own appReady

### Screenshot claim review

The screenshots correctly identified a product-path bug, not merely a test-harness problem. In the previous MainAppContent implementation, the five-second launch timeout set initialHomeReady = true even if Home catalog data had not arrived or any Home item had been laid out. That state fed rootContentReady and the MainActivity ReportDrawnWhen predicate, so a timeout could report the Activity fully drawn without the Home content being ready.

A second issue was that HomeScreen's onFirstCatalogRendered callback was triggered by non-empty repository sections. That proved data had been published, not that the LazyColumn had produced a visible frame. Empty/error Home states also had no data-based callback and therefore depended on the timeout.

### Changes

- Removed the five-second promotion of initialHomeReady. The timer now changes a separate initialHomeFallbackElapsed state used only to dismiss the launch overlay. It cannot promote rootContentReady, trigger onRootContentReady(true), or release ReportDrawnWhen.
- Home's loading predicate now remains active until the initial ServerRepository source snapshot is loaded, even when there are no configured server connections. ServerRepository.ensureLoaded() loads the active profile and increments its revision for both populated and empty connection lists.
- Preserved the fast path for real cached Home rows: already renderable rows can draw while add-on manifests/catalog requests continue in the background.
- Home readiness now waits for a Compose frame after the loading-state change and then observes LazyListState.layoutInfo through snapshotFlow. It requires a visible laid-out non-hero item (catalogue, collection, Continue Watching or intentional empty/error content), or a visible hero when actual hero items exist. A skeleton/reserved home_hero slot alone is not sufficient.
- Stabilized the Home callback using rememberUpdatedState so a newly allocated callback lambda does not cancel/restart the readiness wait.
- Stabilized MainAppContent's onRootContentReady callback in the same way. The LaunchedEffect no longer uses the callback lambda identity as a key.
- Kept the launch overlay's own exit transition in the final TTFD condition. This is intentionally limited to the overlay that can still cover the Home screen; unrelated animations are not used as readiness gates. A fully-drawn report while the launch overlay remains visible would measure a screen that the user cannot yet see.

### Validation evidence

- MainActivity still reports fully drawn exclusively through ReportDrawnWhen { appReady.value }. AppGate's normal MainAppContent route delivers the callback directly to this state; there is no evidence that the normal route's callback is a no-op.
- ServerRepository.ensureLoaded() calls load(activeProfileId) if the profile has not been loaded; load() increments ServersUiState.revision even when the active profile has zero server connections. The new source-loaded guard therefore does not require a server to be configured.
- The Activity lifecycle restoration incident in the screenshots is historical, not an outstanding branch defect. Current MainActivity is byte-for-byte identical to the complete restoration commit 6c17ef5f7e90dcccc2cf501d243e84b6904b6326. Its onNewIntent, onUserLeaveHint, onPictureInPictureModeChanged and onDestroy handlers remain present. No new MainActivity rewrite was made.
- Focused commonTest cases were added for overlay fallback vs app readiness and for cached, loading, source-unloaded, empty and error Home states.

### Verification boundary

- Remote source files and added tests were re-fetched. The tests were not executed; no Gradle test, compile, build, emulator, physical-device run, Macrobenchmark or CI workflow was started.
- The 5-second overlay escape hatch remains a UI fallback only. If product Home readiness never becomes true, the harness must now fail rather than claim a successful fully-drawn startup.
- No TTFD improvement is measured. A supported physical-device run is required to establish the real Home readiness and startup timings.


## 19 November 2026 — improvement cycle 58: make UI Automator readiness target-owned and measurement-pure

### Screenshot claim review

The prior packageRes(marker) method returned By.res(marker), which is the correct selector for Compose testTagsAsResourceId. Its defect was not the bare selector; it was that markerVisible() searched the global device hierarchy and separately checked whether the target package appeared anywhere. That did not prove that the matched marker belonged to the benchmark app, nor that the target was the active foreground window. A package-qualified By.res(targetPackage, marker) would also be wrong for Compose tags because Compose exposes the bare tag name.

The prior readiness helper also ran monkey during marker waits when it detected a known terminal/shell package. Re-launching the benchmark app in the middle of a measured cold start changes Activity/process lifecycle state and contaminates the measurement. The same class also owned profile-journey scroll helpers, making readiness policy and browse actions harder to review separately.

### Changes

- Renamed packageRes() to composeTagSelector() and kept the selector as By.res(marker). The official Compose interoperability guidance confirms testTagsAsResourceId exposes the bare Modifier.testTag as the AccessibilityNodeInfo viewIdResourceName; the package-qualified By.res(resourcePackage, resourceId) form formats package:id/name and does not match this Compose tag.
- Added targetMarker(), which requires the active UiWindow to belong to com.nuvio.media.benchmark, queries the marker within that active window, and independently confirms the resulting UiObject2.getApplicationPackage() is the benchmark package.
- Package presence elsewhere in the hierarchy is retained only as diagnostic information; it cannot make a marker check pass.
- Removed automatic monkey relaunch/re-foreground from startup waits. If LADB/Termux/another application owns the active window, the helper waits only for the short active-window budget and then fails with diagnostics. It never restarts the app during a Macrobenchmark iteration.
- Split Home browse gesture actions into HomeBrowseReadiness.java. StartupReadiness now owns target/active-window marker discovery and the Home/fully-drawn wait; HomeBrowseReadiness owns bounded marker discovery, scrollability checks, visible bounds and scroll gestures.
- Kept a 60-second total budget for the target app to become active and expose Home, then added a separate 15-second fully-drawn deadline after Home is visible. A post-Home failure is explicitly diagnosed as the product fully-drawn/appReady path, not as a generic 60-second startup timeout.
- The static contract now guards the target-owned selectors, no relaunch during measurement, separate Home browse helper, product readiness/overlay contract, stable callbacks, MainActivity lifecycle methods and both ART metrics. It also removes the stale assertion that previously banned ArtMetric even after cycle 55 added it.

### Research and API evidence

- The repository pins AndroidX Test UI Automator 2.4.1. The official Compose interoperability guide explicitly says to use By.res(resourceName) for testTagsAsResourceId and warns that By.res(resourcePackage, resourceId) formats package:id/name, which differs from Modifier.testTag. Package ownership is instead enforced by querying within the active target UiWindow and checking UiObject2.getApplicationPackage(). UI Automator exposes the active-window, UiWindow.findObject()/getPackageName(), UiObject2.getApplicationPackage() and getVisibleBounds() APIs: https://developer.android.com/develop/ui/compose/testing/interoperability and https://developer.android.com/reference/androidx/test/uiautomator/By
- AndroidX Activity Compose 1.12.2 ReportDrawnWhen is a predicate condition that releases the FullyDrawnReporter lock when true, allowing Activity.reportFullyDrawn() to be sent. TTFD should therefore reflect actual user-visible Home content rather than elapsed timeout: https://developer.android.com/reference/kotlin/androidx/activity/compose/ReportDrawnWhen
- Compose LazyListState.layoutInfo reflects the last completed layout pass and is intended for side-effect observation through snapshotFlow. withFrameNanos waits for a new Compose frame before this code inspects the list: https://developer.android.com/reference/kotlin/androidx/compose/foundation/lazy/LazyListState and https://developer.android.com/reference/kotlin/androidx/compose/runtime/MonotonicFrameClock
- BaselineProfileRule.collect documents filterPredicate defaulting to { true }, meaning no lines are filtered. This is not evidence of a bug by itself: the rule applies to application profile capture, and the Home browse pass remains includeInStartupProfile=false. Android recommends profile filtering in particular for library profiles; a Nuvio-specific package filter should be considered only after inspecting generated rule origins, obfuscation/mapping behavior and profile size: https://developer.android.com/reference/kotlin/androidx/benchmark/macro/junit4/BaselineProfileRule and https://developer.android.com/topic/performance/baselineprofiles/configure-baselineprofiles

### Verification boundary

- Current MainActivity was re-fetched and matched the complete historical restoration commit. The four lifecycle/intent handlers are also now part of the startup-readiness static contract.
- The modified StartupReadiness, new HomeBrowseReadiness, generator and static regression contract were re-fetched from main-build-testing. The new commonTest files were also re-fetched.
- No shell regression script, Gradle test/task, Java/Kotlin compile, build, instrumentation, Baseline Profile generation, APK, CI, LADB or device operation was run.
- No cold-start measurement is published from this harness change. The intended effect is to prevent false-success readiness and re-launch contamination, not to claim a faster device launch.
- The phone/desktop benchmark still uses its explicit install/launch steps before instrumentation. The removed behavior is only the automatic re-launch from inside a measured readiness wait.


## Grok screenshot findings — disposition

- **Accepted and fixed:** Home readiness was promoted by the timeout; Home callback used data publication rather than visible layout; marker lookup was not package scoped; target package presence was conflated with active foreground; monkey re-launch could perturb measured cold starts; the single 60-second wait masked a distinct post-Home appReady failure; readiness and browse gestures were mixed; the static test contradicted the new ART benchmark.
- **Historical/already restored:** MainActivity's earlier truncation. The current file matches the full restoration commit and its lifecycle/intent handlers are retained.
- **Not established as a defect:** The Baseline Profile generator's rule -> true predicate. This is AndroidX's documented no-filter default. No generated profile evidence currently justifies narrowing it; leave profile scope open for a measured rule-size/coverage review.
- **Not adopted literally:** Removing the launch overlay transition from TTFD. The overlay is the one transition that can still obscure Home. The app now waits only for this explicit launch overlay to leave; it does not wait for unrelated animation state.
- **Architecture split:** StartupReadiness remains responsible for startup/package/active-window conditions; HomeBrowseReadiness owns the scrolling journey. This is a maintainability improvement, not a runtime speed optimization.

## Follow-up optimization — overlap independent Home storage reads (19 November 2026)

The Android critical preload previously restored four Home-required stores sequentially after profile restoration: watched history, watch progress, Continue Watching preferences and the Home snapshot.

The first two repositories both initialize the shared tracking-provider registry/settings and remain ordered. Continue Watching preferences use their own `nuvio_continue_watching_preferences` SharedPreferences file. The Home snapshot is read from the separate `nuvio_file_cache/home/...` file through `AppFileCache`.

Changes:
- Added `runStartupPreloadWork`, a small structured-concurrency helper with an injected dispatcher.
- Continue Watching preference restoration and Home snapshot read/decode now start as independent `Dispatchers.IO` children while watched history and watch progress run in their original order on IO.
- The helper waits for all independent work before the critical phase completes; all four Home-required values remain available before `setContent`.
- Existing `step()` logging/failure isolation, profile restoration ordering, parallel downloader scheduler construction, and post-frame warm-up are unchanged.
- Added a deterministic `StandardTestDispatcher` contract proving the two independent reads start while the ordered sequence is still suspended.

The broader alternative—running all four reads concurrently—was rejected because WatchedRepository and WatchProgressRepository both initialize shared tracking-provider state. Android startup guidance also warns that excessive parallel prewarming can contend for shared disk/CPU resources. This change overlaps only the two separate storage reads and does not create new feature warm-up work.

Expected benefit: overlap some of the independent local storage latency with the existing ordered watched/progress reads. This is an architectural reduction in serial work, not a measured TTID/TTFD gain. Test source was statically reviewed but not executed. No Gradle task, test, build, device benchmark or CI was run.

Research:
- [Android — Improve app performance with Kotlin coroutines](https://developer.android.com/kotlin/coroutines/coroutines-adv)
- [Kotlinx Coroutines 1.10.1 — composing suspending functions](https://github.com/Kotlin/kotlinx.coroutines/blob/1.10.1/docs/topics/composing-suspending-functions.md)
- [Kotlinx Coroutines 1.10.1 — coroutines and channels](https://github.com/Kotlin/kotlinx.coroutines/blob/1.10.1/docs/topics/coroutines-and-channels.md)
- [Android Developers — Don't prewarm app features](https://medium.com/androiddevelopers/dont-prewarm-app-features-118e0a2d4bb1)

Context7 resolved Kotlinx Coroutines but did not list the repository's exact 1.10.2 patch; its nearest listed API version was 1.10.1. The implementation uses existing coroutine APIs already present in the project and adds no dependency.


## 20 November 2026 — review of the Grok startup video (P0–P3)

The video was checked against the current `main-build-testing` sources and the Android/AndroidX documentation. Its claims are treated as review hypotheses, not accepted as facts.

### P0 — Home, MainAppContent and Activity fully-drawn signals

- Home visibility, MainAppContent readiness and Activity TTFD are distinct signals. The source chain remains connected: Home's laid-out-content callback updates `initialHomeReady`; MainAppContent combines that with profile-switch completion and launch-overlay exit; AppGate requires the Main gate and no profile-selection loading; MainActivity exposes the final state through `ReportDrawnWhen`.
- AndroidX defines `ReportDrawnWhen` as a predicate condition for `Activity.reportFullyDrawn()`. Macrobenchmark TTFD ends only after the frame containing/following that report. A Home marker alone is therefore not evidence that TTFD should have fired.
- Grok's observation that AppGate effects can restart when callback lambda identity changes was a valid lifecycle-efficiency concern, but not evidence that the readiness chain loses a callback. AppGate now uses `rememberUpdatedState(onAppReady)`; effects key on gate/readiness state and callback availability rather than callback identity. Both reporting paths invoke the latest callback.
- The startup regression guard now protects the stable-callback contract.
- **Still not proven:** the video's reported device-only marker mismatch. No device trace was supplied, and no runtime readiness state was altered to force an earlier fully-drawn report.

### P1 — pre-first-frame initialization

- MainActivity performs **78 `.initialize(...)` calls plus `SentryInitializer.start(application)`** before `setContent` in the current branch: 79 setup calls total. The count is not itself a performance measurement.
- Source inspection of representative high-risk initializers found several are context/handle assignments only: P2P engine, P2P settings, episode notification platform, download live-status platform, subtitle cache and external-player platform. The external-player localized string uses `runBlocking` only when `availablePlayers()` is queried, not in its `initialize()` call.
- Downloads notification-channel creation is already lazy and synchronized; the channel lookup/resource reads are no longer paid during Activity initialization. Download scheduler construction and transfer-store reads are split into the critical and post-frame preload phases. The critical preload overlaps only independent local reads while preserving the shared tracking-provider initialization order.
- Sentry startup is genuinely eager and performs SDK initialization, but moving it after the first frame would create an unobserved crash-reporting window. No trace demonstrates that this trade is worthwhile. It remains unchanged.
- **Disposition:** the video correctly points to a substantial list of initializer calls, but does not establish that the remaining calls are expensive or safe to defer. No speculative bulk-defer/refactor was made. A Perfetto/startup trace is required before changing more production initialization order.

### P2 — Baseline Profile size and rule filtering

- The approximately 1.4 MB figure in the existing audit is the checked-in human-readable `baseline-prof.txt` source text, not the compiled `assets/dexopt/baseline.prof` installed by ART.
- The source audit previously counted 11,375 unique rules and found no duplicate or malformed rules. The generator deliberately includes startup rules in the Startup Profile and Home-browse rules only in the Baseline Profile.
- The `rule -> true` predicate is an unfiltered collection predicate; its presence alone does not prove that the profile is oversized or incorrect. Removing rules without generated coverage evidence would risk dropping useful hot paths.
- The workflow independently inspects the compiled profile inside the optimized benchmark APK, requires it to be non-empty, and rejects a packaged profile at or above 1.5 MiB. The source text size cannot substitute for that compiled-artifact check.
- **Disposition:** no filter change. Packaged size, profile installation and ART compilation remain artifact/device evidence, not conclusions from the text file.

### P3 — capture APK, benchmark APK and delivery/install path

- The capture/run distinction is intentional: `nonMinifiedRelease` produces readable candidate profile rules; `benchmarkRelease` explicitly enables R8 minification and resource shrinking.
- Both use the isolated `.benchmark` application ID and matching temporary signing key so the profile-capture and optimized benchmark APKs can upgrade the same test installation without touching the production package.
- The benchmark workflow validates the APK application IDs, non-debuggable/profileable manifest, R8 mapping, native ABI and packaged compiled profile. It publishes both non-minified capture APK pairs and optimized benchmark APK pairs.
- The phone runner has separate `install-profile` and `install` steps, verifies source APK hashes against installed package APKs where readable, and runs the profile-required arm against the profile already packaged in the optimized benchmark APK. A newly collected text profile is not silently treated as installed in an already-built APK.
- **Valid warning:** installing only an arbitrary GitHub APK without following the matching profile-capture/install workflow can understate or invalidate the Baseline Profile comparison. The existing bundle instructions and runner already make the required delivery steps explicit.
- The active-window refusal is intentional: if the shell/terminal owns the foreground window, the benchmark fails rather than relaunching Nuvio and contaminating a measured cold start. That is a test-environment failure, not a production app defect.

### Verification boundary

- Current remote branch at review start: `main-build-testing`, commit `a7902ca5a6534b705f900d4e27631313b7639c98`.
- P0 callback-stability implementation and its regression guard were committed separately; the latest commit IDs are recorded in the session result.
- Android Developers documentation confirms the TTID/TTFD distinction, Compose `ReportDrawnWhen` semantics and Baseline Profile capture requirements. Context7 source inspection confirms the reporter uses a `DisposableEffect` keyed by the predicate, while Compose's `rememberUpdatedState` is the documented pattern for keeping the latest callback without restarting long-lived effects.
- No Gradle task, build, CI, instrumentation, Baseline Profile generation, APK packaging, physical-device benchmark or Perfetto capture was run.


### Cycle 89 — protect compiled Baseline Profile delivery and capture/run separation

- [x] Extend `test-android-baseline-profile.sh` to check the dedicated `nonMinifiedRelease` capture variant and the optimized `benchmarkRelease` R8/resource-shrinking configuration.
- [x] Guard the AndroidX ProfileInstaller dependency used by the app.
- [x] Guard the workflow's inspection of the compiled `assets/dexopt/baseline.prof`, requiring a non-empty artifact below 1.5 MiB rather than confusing the checked-in text source with the compiled ART profile.
- [x] Guard the phone runner's separate `install-profile` capture step and optimized benchmark APK selection, plus the explicit instruction that newly collected text rules are not inserted into an already-built APK.
- [x] Re-fetch the updated test from GitHub and confirm all assertions match the current Android build, workflow and runner source.
- The full shell regression was not executed because a complete local checkout is not available through this GitHub integration. No Gradle task, build, CI, APK packaging, profile collection or device measurement was run.



## 20 November 2026 — review of the second Grok startup video

This review corrects the previous P0 assessment where necessary. The video was inspected frame by frame and its seven claims were compared with the current `main-build-testing` source at each implementation step.

### Priority 0 — controller-backed readiness contract (confirmed and fixed)

**Root cause confirmed:** `App()` always calls `AppGate(renderMainContent = true)`. On that normal Main composition path, `AppGate`'s readiness effect intentionally returns early for the externally rendered main content. The `MainAppContent.onRootContentReady` bridge previously forwarded the readiness boolean only to `onAppReady` (the Activity callback); it did not update `AppGateController._appReady`.

This differs from the Activity signal. `MainActivity` does not pass an `AppGateController`, so the video does not establish an Android Activity fully-drawn failure. However, `App()` publicly accepts a non-null controller, and `MainAppContent`'s Party deep-link path awaits `appGateController?.appReady?.first { it }`. A host supplying a controller could therefore wait indefinitely after Main content becomes ready.

**Fix:** the normal Main bridge now calls the existing `reportAppReady(...)` helper rather than invoking only the Activity callback. That helper updates both `AppGateController.reportAppReady` and the latest Activity callback, preserving the same gate/profile-selection conditions. The bypass/externally hosted path already used the controller callback and remains unchanged.

**Regression guard:** `test-android-startup-readiness.sh` now requires the normal Main bridge to call `reportAppReady` and protects the Party deep-link controller wait. The source/test files were re-fetched from GitHub after the changes. The shell script was not run, so this is source-level verification, not a passing test result.

Correction to the previous video review: it was too broad to say the normal Main path had no controller-readiness asymmetry. The Activity callback path was connected, but the separate controller flow was not.

### Priority 1 — synchronous startup setup and critical preload

- The current `MainActivity.onCreate` source contains 78 `.initialize(...)` calls and one `SentryInitializer.start(application)` call before `setContent`: 79 setup calls total. This reconciles the video's count with the earlier count that included only `.initialize` calls.
- The critical pre-frame preload is not a single tiny operation: it restores profile cache, watched history, watch progress, Continue Watching preferences, Home snapshot and download platform scheduler state. The two tracking-provider repositories remain ordered because they share provider initialization; independent local reads are overlapped.
- The 5-second Home fallback only removes the visual overlay. It does not set `initialHomeReady`, report Main content ready, or promote Activity fully-drawn. This is intentional and protected by existing source-level regression assertions. If Home never reports a meaningful laid-out item, TTFD remains pending rather than recording a false successful launch.
- The 79-call count and multi-repository preload are real startup surface area, but neither proves all calls are expensive or safely deferrable. No initializer order was changed without per-operation timing and dependency evidence.

### Priority 2 — generated resource rules and filtering

- Current GitHub tree metadata reports `androidApp/src/main/baseline-prof.txt` at **1,409,345 bytes**. The prior audit records 11,375 unique rules. The video's further figures (3,063 lines containing `generated/`, about 27%) are reported by Grok but were not independently recomputed in this review because GitHub's file-content endpoint does not return this 1.4 MB blob.
- Both generator journeys still pass `rule -> true`, which is the documented no-filter default. The official Android guidance says package/class filtering is particularly useful for library profiles and recommends the Gradle plugin's package filters over per-collection predicates. It does not say that generated resource accessors in an application profile are inherently invalid or should be excluded.
- **Concrete diagnostic improvement:** the existing profile-integrity shell audit now reports the number and percentage of rules whose descriptors contain `/generated/`. It does not delete or exclude them. This turns the video's resource-share hypothesis into a repeatable measurement before any curation decision.
- No filter was added: generated Compose resource accessors may be exercised by the captured journeys, and excluding them without a filtered-vs-unfiltered physical-device comparison could reduce profile coverage or regress performance. A future profile change requires exact rule-origin inspection plus the same Macrobenchmark comparison arms.

### Priority 3 — benchmark signing and production representativeness

- Confirmed: both `benchmarkRelease` and `nonMinifiedRelease` use the `.benchmark` application ID suffix and the debug signing configuration. The source explicitly documents that the variants use a temporary debug signing key and are isolated from production `com.nuvio.media`.
- This is an intentional safety boundary for phone testing and allows the two benchmark variants to upgrade the same isolated install without touching the production app.
- These APKs are optimized benchmark artifacts, not production-signed release APKs. The signature itself is not a substitute for a performance comparison; however, the package ID, install state and production signing/release delivery are not identical. Results must be labelled benchmark-variant results, not claimed as measurements of the exact production-signed package.
- No signing configuration was changed. Using the production signing key for a test-only package would not solve the representativeness distinction and would weaken the isolation boundary.

### Research and verification boundary

- Android documentation: [Configure Baseline Profile generation](https://developer.android.com/topic/performance/baselineprofiles/configure-baselineprofiles), [BaselineProfileRule API](https://developer.android.com/reference/androidx/benchmark/macro/junit4/BaselineProfileRule), [Baseline Profiles overview](https://developer.android.com/topic/performance/baselineprofiles/overview), and [Compose Multiplatform resources](https://kotlinlang.org/docs/multiplatform/compose-multiplatform-resources-usage.html).
- Context7 resolved Compose Multiplatform but did not expose the repository's exact pinned `1.13.0-beta01` version; its available version list did not include that beta. The P0 change uses the already-present local helper and does not add or alter Compose APIs/dependencies.
- No Gradle test, compile, build, CI, APK generation, profile collection, emulator/device run or Perfetto capture was run.


## 20 November 2026 — follow-up implementation cycles from the 24-second Grok review

The uploaded 23.856-second video was reopened and sampled at two frames per second. Its central controller-readiness claim matches the source history already corrected in the preceding checkpoint. The video itself is not runtime evidence: it shows source inspection, not an Android device trace.

### Priority disposition

- **P0 — completed in the preceding checkpoint:** the normal Main composition readiness bridge now calls the shared `reportAppReady(...)` helper, publishing to both `AppGateController` and the Activity callback. The Party deep-link wait is therefore satisfied for hosts that provide a controller. The Android Activity path still does not demonstrate an Activity TTFD defect because it passes no controller.
- **P1 — audited; no production initializer reordered:** the 79 pre-`setContent` setup-call count is confirmed (78 `.initialize(...)` calls plus one Sentry start). Existing startup work already separates Home-critical reads from post-frame feature warm-up. Without a per-initializer trace and dependency evidence, moving more work would be speculative and could delay crash reporting or break feature availability. The 5-second overlay fallback remains visual-only; it does not set Home readiness or the Activity fully-drawn state.
- **P2 — completed diagnostic hardening:** the Baseline Profile audit reports generated-path rule count and percentage without excluding rules. The video’s 3,063 / approximately 27% figure is still not independently verified against the complete profile blob. Android's filtering guidance describes filters as particularly useful for library profiles; it does not justify excluding generated Compose resource accessors from this app's profile without coverage and benchmark evidence.
- **P3 — completed regression hardening:** benchmark tests now explicitly protect the `.benchmark` application ID suffix and local debug signing on both capture and optimized benchmark variants. This preserves the intentional separation from production `com.nuvio.media` and ensures capture and measurement variants remain install-compatible.

### Cycle 90 — validate benchmark provenance at the actual instrumentation boundary

The startup readiness regression script previously checked `write_run_provenance` twice with identical global file-presence assertions. The second assertion claimed to protect integration into `run_instrumentation`, but did not inspect that function.

Changed:
- Removed the duplicate weak assertion.
- Extracted the actual `run_instrumentation()` function body in the static guard.
- Required both `write_run_provenance` and the `am instrument -w -r` invocation inside that function.
- Compared their source line positions so provenance must be written before instrumentation begins.

This protects the real benchmark-run contract rather than merely requiring a helper with the right name to exist somewhere in the runner.

### Cycle 91 — preserve benchmark variant isolation and signing contract

The Baseline Profile regression script already protected R8/resource shrinking on `benchmarkRelease`, but did not protect the package/signing isolation described in the build file and benchmark documentation.

Changed:
- Require `benchmarkRelease` to retain `applicationIdSuffix = ".benchmark"`, optimized R8/resource shrinking, and the local debug signing config.
- Require `nonMinifiedRelease` profile capture to retain the same isolated package suffix and local debug signing config.
- No production signing key or release signing configuration was changed.

This matches Android's Macrobenchmark setup guidance: benchmark a non-debuggable, release-like optimized build; local debug signing is an accepted way to sign the benchmark variant. The benchmark remains a benchmark variant, not an exact production-signed release installation.

### Research and limits

- Android Developers, [Configure Baseline Profile generation](https://developer.android.com/topic/performance/baselineprofiles/configure-baselineprofiles): filtering is supported; Gradle plugin filters are recommended over per-collection predicates, with library-profile use highlighted.
- Android Developers, [Write a Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview): benchmark targets should be profileable, non-debuggable and as close to release as possible; a release-derived benchmark build may be locally debug-signed.
- Android Developers, [Debug Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/debug-baseline-profiles): packaged profile presence and on-device installation/compilation are distinct checks.
- No Kotlin/Compose API or dependency changed in these two follow-up cycles; Context7 was therefore not required for the shell-test-only edits. No new Context7 API claim is made.
- Exa research was used to check the official Android guidance above. It did not support filtering the generated rules blindly.
- No shell regression script, Gradle task, build, CI, profile collection, APK packaging, device benchmark or Perfetto capture was run. Remote source was re-fetched for review; this is static verification only.


## 20 November 2026 — grouped MainActivity startup tracing (Cycles 92–93)

### Cycle 92 — add coarse Perfetto trace sections without changing startup work

The 79 pre-setContent setup calls remain in their original synchronous order. No initializer was moved, deferred, parallelized, or removed. Added five named android.os.Trace sections around the existing MainActivity onCreate initializer groups:

1. Nuvio.Startup.preSuper — theme, app icon and Sentry setup before super.onCreate.
2. Nuvio.Startup.identityNetwork — biometric/autosync identity, add-on HTTP/storage, auth and server configuration.
3. Nuvio.Startup.coreStorage — library/live-TV/cache/watched/meta/Home/player/P2P/external-player setup.
4. Nuvio.Startup.profileMetadata — profile, discovery, presentation, ratings, debrid and metadata/tracking storage.
5. Nuvio.Startup.integrationsDownloads — sync providers, feature preferences, notifications, stream caches, plugins, collections, downloads and updater setup.

All five sections execute synchronously on the Activity's main thread. A single private inline helper pairs Trace.beginSection with Trace.endSection in finally, so an initializer exception does not leave an unmatched section. The labels are short constant strings, well below Android's 127-Unicode-code-unit limit. The app minimum SDK is 24; android.os.Trace predates that API level.

This exposes group-level costs in a Perfetto system trace. It does not expose per-initializer timings, prove any one initializer is slow, or itself reduce launch time. Only groups shown to dominate an authorized trace should be split further or considered for a behavior-preserving lazy/deferred path. Sentry remains in the pre-super group and was not delayed.

### Cycle 93 — protect trace pairing and group order

Added scripts/tests/test-android-startup-trace-sections.sh and wired it into the existing test-android-startup-initialization.sh entry point. The source guard checks the Android Trace import, the centralized begin/try/finally/end helper, exactly five expected section labels, their order within onCreate, that the pre-super group stays before super.onCreate, and that every onCreate .initialize call is inside a named group; it also enforces the section-name length bound.

The source transformation was statically checked against the fetched pre-change file: all 78 .initialize(...) call lines remain present in the same order. super.onCreate, splash handling, the critical-preload gate and showContent remain outside the added trace wrappers. No UI/readiness behavior or startup dependency ordering changed.

### Research and verification boundary

- Android Developers [Trace API reference](https://developer.android.com/reference/android/os/Trace) documents that synchronous sections require a matching endSection() on the same thread, are nested, and have a 127 Unicode code unit label limit.
- Android Developers [Define custom events](https://developer.android.com/topic/performance/tracing/custom-events) documents adding app trace labels to correlate app execution with system activity in Perfetto.
- Context7 did not return an Android SDK API-reference library for android.os.Trace; its closest result was a platform-samples repository, not a versioned API reference. The official Android Developers API reference was used instead. No Android API or dependency version changed.
- The branch source, regression guard and wiring were re-fetched from GitHub after writing. The guard's shell syntax and positive/negative logic were exercised in a temporary fixture: a valid five-group source was accepted, while a deliberate initializer outside the groups was rejected. This was not a run against a full repository checkout or the real MainActivity file. The parent test script was not run; Kotlin compilation, Gradle tests, builds, CI, instrumentation, Macrobenchmark and Perfetto capture were not run.
- No startup performance improvement is claimed. The next justified optimization depends on measured group durations from a representative, authorized trace.


## 7 December 2026 — consolidate and bound Home hero metadata loading

### Finding

The Home hero had overlapping detail-loading paths for the same carousel entries. The root HomeHeroMetaLoadEffect scheduled work for the whole carousel (up to eight entries), while HeroContentBlock also fetched details for rendered pages. MetaDetailsRepository.fetch(type, id) reuses completed cache entries but does not coalesce in-flight requests. The per-block fetch also did not have a shared Home-owned result for ratings, synopsis and release fallbacks.

### Change

- HomeHeroMetaRepository is the single owner of Home carousel detail/rating results.
- Move the load effect into HomeHeroSection and drive it from the exact previous/current/next pages rendered by the pager. Fetch only unique item identities in that window; two-page carousels do not fetch a duplicated neighbour twice.
- Retain metadata entries for all current carousel items while fetching only the visible window, so a resolved item can be reused when it becomes visible later.
- Check MetaDetailsRepository.peek(type, id) before fetching. This preserves reuse of details loaded by the details screen or other app surfaces rather than starting another provider lookup.
- Key the load effect by visible and retained type:id identity plus rating settings, and use updated item values inside the effect. Title/rating/synopsis hydration therefore does not restart unchanged metadata work.
- Remove the per-HeroContentBlock detail request. The block now renders the enriched MetaPreview from the shared repository.
- Keep the non-empty catalogue synopsis preferred, fill missing synopsis/release information from full metadata, and keep title-language preference as a presentation mapping over cached details.
- Leave optional trailer resolution intact; it still loads trailer details only when in-app hero trailer playback is enabled.

### Regression coverage

Added common tests for the rendered page window (previous/current/next), first-page clamping, single-item and empty carousels, global metadata-cache reuse, synopsis precedence, metadata synopsis/release fallback, and original-title presentation. The startup-readiness aggregator runs the Home metadata and prefetch lifecycle source-contract scripts.

### Expected impact and validation boundary

The loader schedules work for at most three unique visible items instead of all eight carousel entries, avoids repeating completed app-wide metadata lookups, and preserves results for off-window entries. This reduces unnecessary background provider work by design; it is not evidence of faster Home rendering or lower frame time on a device.

The Android Startup Benchmark Contract and Android host regression CI checks passed on 7 December 2026 for this PR. No physical-device startup/browse benchmark, Perfetto request trace or numerical latency/memory improvement is claimed.

## 7 December 2026 — bound Home hero neighbour artwork prefetch lifetime

### Finding

The Home hero prefetch effect was keyed by `pagerState.settledPage`, and its Coil 3.6.3 `ImageLoader.enqueue` return values were discarded. Every settled-page change therefore created another effect execution, but the previous enqueued requests were not owned by that Compose effect and were not cancelled when their targets were no longer adjacent. This could leave outdated artwork fetch/decode work competing with current-page rendering and other Home activity during fast carousel movement.

The existing poster-row image prefetcher already keeps a bounded ahead-window map of Coil `Disposable` requests and disposes targets outside the window. The hero path had measured-size requests, but lacked equivalent request-lifetime management.

### Change

- Precompute the existing sized artwork/logo targets for each hero item, and use the exact target list as the effect key. Metadata-only changes no longer restart the image work when URL, size and scale are unchanged.
- Keep one effect alive and collect settled-page updates with `snapshotFlow`.
- Maintain one active request per target identity (URL, pixel dimensions and scale). Retain requests for the current page plus its previous/next neighbours; cancel requests that fall outside that window. Only enqueue new requests for the previous/next pages.
- Dispose all remaining Coil requests when the effect is cancelled or the hero is removed.
- Keep the previous/next lookahead, measured image sizes, crop/fit scale, card/full-bleed artwork rules, visible image rendering, trailer flow and Home metadata ownership unchanged.

### Regression coverage

Added pure tests for adjacent-page wrapping, one-item behavior, duplicate artwork identities, retained requests, stale request disposal and empty-window cleanup. Added a source-contract guard and wired it into the existing Android startup-readiness regression script, which the phone-benchmark test aggregator already invokes.

### Expected impact and validation boundary

The change bounds outstanding hero prefetch work to the image targets used by the adjacent pages and prevents metadata-only hero updates from cancelling and re-enqueueing unchanged requests. This is a resource/contention improvement hypothesis; it is not evidence of faster page transitions or lower memory on a device.

No Gradle test, compile, build, CI, APK generation, physical-device trace or benchmark was run. Acceptance still requires the authorized Home browse frame-timing / Perfetto run on the same device, comparing fast carousel paging with request counts and frame-time distributions.


## Post-ready warmup attribution — 14 December 2026

The existing first-frame strategy intentionally starts Library, Live TV, Player, P2P, Server, Meta Screen and Downloads restoration after the first Compose frame. The pre-existing aggregate log measured total warmup duration but did not expose per-operation trace spans, making it difficult to determine whether first-interaction contention correlates with a particular initializer.

Added system trace sections named `Nuvio.Warmup.<operation>` around the eight existing post-frame operations: downloads transfer store, downloads repository, Live TV, Player settings, P2P settings, Servers, Meta Screen and Library. Each span also records the elapsed operation duration through the existing in-app logger. The trace helper uses a `finally` block so the trace stack remains balanced on exceptions and cancellation.

This change is instrumentation-only: it does not change dispatchers, concurrency, ordering, readiness, error isolation, storage, network requests or UI behavior. The new source-contract test checks the complete stable label inventory and that every operation remains inside its existing `step()` wrapper. Common tests additionally pin the label inventory and trace-label length.

No startup or first-interaction performance improvement is claimed. The next physical-device experiment should compare the immediate-first-interaction and post-warmup-drained journeys and inspect these spans alongside frame timing, CPU scheduling, IO and memory. No build, Gradle test, CI, or device run was performed for this source update.


## 27 December 2026 — restore complete bounded Home hero metadata hydration

Inspection against luqmanfadlli/NuvioMobile-Enhanced enhanced a69544a06b9faf283939e5abbb1e4a5395b98d82 identified that our pager-keyed three-card metadata window cancels shared work on page transitions, whereas Enhanced owns one stable carousel load. Retain the single shared repository and its completed-cache/revision guards, but move its effect back to the visible Home route and explicitly cap at eight unique cards with four existing detail permits. The initial carousel item is first in the request plan; the existing 400ms debounce stays asynchronous and does not gate first frame. Page or presentation changes no longer restart the work. Metadata and ratings still publish independently. Forward configured rating order to the hero. The optional trailer resolver remains independent and opt-in. The previous window optimization is superseded for detail hydration, not artwork prefetch. Actual Android tests and phone visual validation remain required; no latency claim.
