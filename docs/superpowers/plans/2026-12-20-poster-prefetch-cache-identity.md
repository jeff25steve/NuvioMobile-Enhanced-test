# Poster Prefetch Cache Identity Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make shelf poster prefetch warm the exact Coil cache entries and decoder policy requested by visible poster cards, with fallback requests safely owned and cancelled.

**Architecture:** Add one common expect extension on `ImageRequest.Builder` with Android and iOS actuals. Android's actual applies the visible poster's explicit memory/disk keys and static decoder; iOS leaves Coil's generated keying unchanged. Common prefetch uses that policy for primary and fallback requests and owns both through an idempotent, race-safe request group.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, Coil 3.6.3, Kotlin Test, Android host tests.

**Spec:** `docs/superpowers/specs/2026-12-20-poster-prefetch-cache-identity-design.md`

## Global Constraints

- Coil remains pinned to **3.6.3**; add no dependencies.
- Keep the existing prefetch window at six items ahead after the two-item skip.
- Keep the current LazyRow cache window, image dimensions, scale, shape, artwork selection and card appearance.
- Android displayed and prefetched static poster requests use `imageMemoryCacheKey(url, false)` and `diskCacheKey(url)`.
- iOS keeps Coil's generated memory/disk cache keys for both displayed static images and prefetch.
- Home shelf poster animation remains disabled, matching `NuvioPosterCard`.
- Do not edit `HomeCatalogSection.kt`, which is currently owned by PR #394.
- Do not change global ImageLoader configuration, cache sizes, network concurrency, request retries, persisted settings, schema, player code, or unrelated artwork components.

## Review Focus

- **Primary custom URL succeeds:** prefetch and display must select the same memory and disk keys.
- **Primary custom URL fails:** fallback is a separate URL request; it must use the visible fallback's key and be cancellable.
- **Fallback callback races with range disposal:** a fallback disposable added after group disposal must be disposed immediately.
- **GIF/WebP with animation disabled:** prefetch and display must both use the static first-frame decoder and static key.
- **JPG/SVG or an explicitly animated-policy request:** do not force the static decoder; the animation mode must remain isolated in the memory key.

---

### Task 1: Write the regression tests first

**Files:**
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/core/ui/PosterImagePrefetchTest.kt`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/core/ui/NuvioAsyncImageDecoderPolicyTest.kt`

**Interfaces under test:**
- `PosterPrefetchRequestGroup<T>(disposeRequest: (T) -> Unit)` with `add(request: T)`, `isDisposed: Boolean`, and idempotent `dispose()`.
- `resolvePosterPrefetchFallbackUrl(imageUrl: String, fallbackImageUrl: String?): String?`.
- `ImageRequest.Builder.configurePlatformPosterImageRequest(imageUrl: String, animateIfPossible: Boolean): ImageRequest.Builder`.

- [ ] **Step 1: Add common request-group tests**
  - `disposingARequestGroupDisposesEveryChildExactlyOnce`.
  - `disposingARequestGroupTwiceDoesNotDisposeChildrenTwice`.
  - `addingAChildAfterDisposalDisposesItImmediately`.
  - `lateFallbackRequestCannotBeRetainedAfterTheWindowLeaves`.

- [ ] **Step 2: Add fallback-selection tests**
  - A distinct, nonblank fallback is retained.
  - Null, blank and primary-equal fallback URLs return null.

- [ ] **Step 3: Add Android request-policy tests**
  - Primary/display and prefetch requests built with the platform helper expose the same explicit memory key and disk key.
  - Static GIF and WebP requests use the same first-frame decoder policy as the visible poster.
  - An explicitly animated GIF/WebP request has a different memory key and does not receive the static decoder.
  - JPG and SVG keep the default decoder pipeline.

- [ ] **Step 4: Verify RED on a test-only PR head**
  - Open a ready-for-review test-only head so the trusted PR planner runs Android host regression.
  - Expected failure: unresolved `PosterPrefetchRequestGroup`, `resolvePosterPrefetchFallbackUrl`, and platform request-policy helper; there must be no Robolectric or test-runtime setup error.
  - Read the exact job log and confirm the failure is caused by the not-yet-implemented APIs.

- [ ] **Step 5: Commit the tests**
  - `test(ui): cover poster prefetch cache identity and cancellation`.

### Task 2: Implement the request group and platform request policy

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/PosterImagePrefetch.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/PlatformImageLoader.kt`
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/core/ui/PlatformImageLoader.android.kt`
- Modify: `composeApp/src/iosMain/kotlin/com/nuvio/app/core/ui/PlatformImageLoader.ios.kt`

**Interfaces:**
- `PosterPrefetchRequestGroup<T>(disposeRequest: (T) -> Unit)`.
- `resolvePosterPrefetchFallbackUrl(imageUrl: String, fallbackImageUrl: String?): String?`.
- `ImageRequest.Builder.configurePlatformPosterImageRequest(imageUrl: String, animateIfPossible: Boolean): ImageRequest.Builder`.

- [ ] **Step 1: Implement the common request group**
  - Guard the disposed flag and child list with one monitor.
  - Detach child requests under the monitor and call disposers outside it.
  - A request added after disposal is immediately disposed outside the monitor.

- [ ] **Step 2: Implement fallback URL selection**
  - Return a fallback only if it is nonblank and different from the primary URL.

- [ ] **Step 3: Implement platform request-policy actuals**
  - Common declares the extension on `ImageRequest.Builder`.
  - Android sets the existing explicit memory key, disk URL key and existing static GIF/WebP BitmapFactory decoder rule.
  - iOS actual returns the builder unchanged so Coil-generated keys remain the visible and prefetched policy.

- [ ] **Step 4: Run the focused tests**
  - Expected: request-group, fallback-selection and Android request-policy tests all pass.

- [ ] **Step 5: Commit**
  - `fix(ui): define shared poster request policy`.

### Task 3: Route displayed Android posters through the shared policy

**Files:**
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/core/ui/NuvioAsyncImage.android.kt`

**Interfaces:**
- Consumes: `ImageRequest.Builder.configurePlatformPosterImageRequest(imageUrl, animateIfPossible)`.

- [ ] **Step 1: Replace duplicated Android policy calls**
  - Build the visible request with `ImageRequest.Builder(context).data(activeUrl).configurePlatformPosterImageRequest(activeUrl, animateIfPossible)`.
  - Keep `remember(context, imageRequestPolicyKey(...))`, fallback switching, AsyncImage sizing and UI state unchanged.

- [ ] **Step 2: Re-run Android host policy tests**
  - Expected: static/animated decoder tests and explicit cache identity tests pass.

- [ ] **Step 3: Commit**
  - `refactor(ui): share visible poster request policy`.

### Task 4: Make shelf prefetch use matching primary and fallback requests

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/PosterImagePrefetch.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/core/ui/PosterImagePrefetchTest.kt`

**Interfaces:**
- Consumes: `PosterPrefetchRequestGroup<Disposable>`, `resolvePosterPrefetchFallbackUrl`, and the platform request policy from Task 2.

- [ ] **Step 1: Replace fallback-extra model construction**
  - Remove the prefetch-only `CustomPosterFallbackInterceptor.FALLBACK_URL_KEY` memory extra.
  - Build primary `ImageRequest` with the platform policy, existing size and existing scale.
  - Attach an error listener that queues one separate fallback request using the fallback URL and the same platform request policy.
  - Store both `Disposable` children in the item's request group.
  - Check `group.isDisposed` before starting fallback and rely on `group.add` to dispose a fallback if disposal races with enqueue.
  - Dispose the request group when the item leaves the prefetch window or the effect is cancelled.

- [ ] **Step 2: Run common prefetch tests**
  - Expected: fallback selection, group lifetime, range arithmetic and stale request disposal all pass.

- [ ] **Step 3: Commit**
  - `fix(ui): align poster prefetch with displayed image cache`.

### Task 5: Final review and repository validation

**Files:**
- Review all changed files; do not broaden scope.

- [ ] **Step 1: Verify exact changed-file scope**
  - Confirm no change to `HomeCatalogSection.kt`, `MetaDetailsRepository.kt`, `CatalogDetailPrefetchPolicy.kt`, player code, global Coil configuration, dependencies, storage/schema or UI.

- [ ] **Step 2: Run the complete available test suite**
  - Android host tests must include `PosterImagePrefetchTest` and `NuvioAsyncImageDecoderPolicyTest`.
  - Common tests must preserve the existing `PosterImagePrefetchTest` range and disposal cases.
  - Record any tests skipped by the trusted PR planner as skipped, not passed.

- [ ] **Step 3: Open the PR against the latest `main-build-testing` SHA**
  - Use the repository's required PR template and maintainer-approval exception because GitHub Issues are disabled.
  - Allow normal PR-triggered Android host and Full Debug checks; do not manually dispatch workflows.

- [ ] **Step 4: Freeze the exact validated head**
  - Do not merge until required exact-head checks and review are green.
  - Report runtime performance as unmeasured unless a device benchmark provides evidence.
