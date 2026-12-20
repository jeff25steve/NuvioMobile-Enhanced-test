# Poster Prefetch Cache Identity Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make shelf poster prefetch warm the exact Coil cache entries and decoder policy requested by visible poster cards, with fallback requests safely owned and cancelled.

**Architecture:** Add one common expect extension on `ImageRequest.Builder` with Android and iOS actuals. Android's actual applies the visible poster's explicit memory/disk keys and static decoder; iOS leaves Coil's generated keying unchanged. Common prefetch uses that policy for primary and fallback requests and owns both through an idempotent, race-safe request group.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, Coil 3.6.3, Kotlin Test, Android host tests.

**Spec:** `docs/superpowers/specs/2026-12-20-poster-prefetch-cache-identity-design.md`

## Global Constraints

- Coil remains pinned to **3.6.3**; add no dependencies.
- Keep the existing prefetch window at six items ahead after the two-item skip.
- Keep current LazyRow cache window, image dimensions, scale, shape, artwork selection and card appearance.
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

### Task 1: Add race-safe request-group tests

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/PosterImagePrefetch.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/core/ui/PosterImagePrefetchTest.kt`

**Interfaces:**
- Produces: `PosterPrefetchRequestGroup<T>(disposeRequest: (T) -> Unit)`, with `add(request: T)`, `isDisposed: Boolean`, and idempotent `dispose()`.

- [ ] **Step 1: Write failing tests**
  - `disposingARequestGroupDisposesEveryChildExactlyOnce`: add two distinct children; dispose; assert both are disposed and the group reports disposed.
  - `disposingARequestGroupTwiceDoesNotDisposeChildrenTwice`: call dispose twice; assert each child is disposed once.
  - `addingAChildAfterDisposalDisposesItImmediately`: dispose the group, add a late child, and assert it is disposed synchronously.
  - `lateFallbackRequestCannotBeRetainedAfterTheWindowLeaves`: add primary, dispose the group, then add fallback; assert both are disposed and group remains disposed.

- [ ] **Step 2: Run the tests and confirm they fail for the missing group**
  - Use the repository Android/KMP host regression workflow on a test-only PR head; expected failure is unresolved `PosterPrefetchRequestGroup`, not a test setup error.

- [ ] **Step 3: Implement the generic request group**
  - Guard the disposed flag and child list with one monitor.
  - Detach the current child list under the monitor, then dispose children after leaving the lock.
  - If `add` races after disposal, dispose the new child outside the monitor immediately.

- [ ] **Step 4: Re-run the focused common tests**
  - Expected: all request-group and existing prefetch-range/disposal tests pass.

- [ ] **Step 5: Commit**
  - `test(ui): cover poster prefetch request ownership`, followed by the implementation commit when the group is green.

### Task 2: Lock down Android request-policy parity

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/PlatformImageLoader.kt`
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/core/ui/PlatformImageLoader.android.kt`
- Modify: `composeApp/src/iosMain/kotlin/com/nuvio/app/core/ui/PlatformImageLoader.ios.kt`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/core/ui/NuvioAsyncImageDecoderPolicyTest.kt`

**Interfaces:**
- Produces: `ImageRequest.Builder.configurePlatformPosterImageRequest(imageUrl: String, animateIfPossible: Boolean): ImageRequest.Builder`.

- [ ] **Step 1: Write failing Android host tests**
  - `posterRequestBuilderUsesTheVisibleMemoryAndDiskKeys`: build two Android poster requests through the new helper and assert both expose `imageMemoryCacheKey(url, false)` and `diskCacheKey == url`.
  - `staticGifAndWebpPosterRequestsUseTheFirstFrameDecoder`: assert the policy selects the same static decoder path for GIF/WebP with animation disabled.
  - `animatedPosterRequestsKeepTheirDistinctKeyAndDefaultDecoder`: assert animated mode uses the animated key and does not install the static decoder.
  - `ordinaryStaticFormatsKeepTheDefaultDecoderPipeline`: retain/extend JPG and SVG coverage.

- [ ] **Step 2: Run the focused host tests and confirm the missing helper failure**
  - Expected failure: unresolved platform request-policy helper; no Robolectric or test-runtime setup error.

- [ ] **Step 3: Implement the common expect and platform actuals**
  - Common declares the extension on `ImageRequest.Builder`.
  - Android sets the existing explicit memory key, disk URL key and existing static GIF/WebP BitmapFactory decoder rule.
  - iOS actual returns the builder unchanged so both display and prefetch continue using Coil's generated keys.

- [ ] **Step 4: Re-run Android host policy tests**
  - Expected: the visible and prefetched request builders expose identical Android cache identities and decoder selection.

- [ ] **Step 5: Commit**
  - `fix(ui): share Android poster request cache policy`.

### Task 3: Route displayed Android posters through the shared policy

**Files:**
- Modify: `composeApp/src/androidMain/kotlin/com/nuvio/app/core/ui/NuvioAsyncImage.android.kt`
- Verify without UI changes: `composeApp/src/iosMain/kotlin/com/nuvio/app/core/ui/NuvioAsyncImage.ios.kt`

**Interfaces:**
- Consumes: `ImageRequest.Builder.configurePlatformPosterImageRequest(imageUrl, animateIfPossible)` from Task 2.

- [ ] **Step 1: Add/adjust the Android request construction test**
  - Assert the visible Android image request policy helper is the single source for the memory key, disk key and static decoder; retain the existing `imageRequestPolicyKey` and `shouldUseStaticImageDecoder` tests.

- [ ] **Step 2: Replace duplicated Android policy calls**
  - `NuvioAsyncImage.android.kt` builds `ImageRequest.Builder(context).data(activeUrl).configurePlatformPosterImageRequest(activeUrl, animateIfPossible)`.
  - Keep `remember(context, imageRequestPolicyKey(...))`, fallback switching, AsyncImage sizing and UI state unchanged.

- [ ] **Step 3: Re-run Android host policy tests**
  - Expected: existing static/animated policy tests and the request-builder parity tests pass.

- [ ] **Step 4: Commit**
  - `refactor(ui): share visible poster request policy`.

### Task 4: Make shelf prefetch use matching primary and fallback requests

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui/PosterImagePrefetch.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/core/ui/PosterImagePrefetchTest.kt`

**Interfaces:**
- Consumes: `PosterPrefetchRequestGroup<Disposable>` from Task 1 and platform request policy from Task 2.
- Produces: `resolvePosterPrefetchFallbackUrl(imageUrl: String, fallbackImageUrl: String?): String?` and one request group per prefetched item, with a primary request and at most one fallback request.

- [ ] **Step 1: Write failing prefetch fallback tests**
  - Add `resolvePosterPrefetchFallbackUrl` tests confirming blank, duplicate and null fallback URLs are ignored while a distinct fallback is retained.
  - Add request-group coverage proving fallback is disposed if it arrives after the visible window has moved.

- [ ] **Step 2: Run the focused common tests and confirm the expected failure**
  - Expected failure is the unimplemented fallback-selection/request-group integration; existing range tests must continue passing.

- [ ] **Step 3: Implement fallback URL selection**
  - Implement `resolvePosterPrefetchFallbackUrl(imageUrl, fallbackImageUrl)` in `PosterImagePrefetch.kt`; return only a nonblank URL distinct from the primary.

- [ ] **Step 4: Replace fallback-extra model construction**
  - Remove the prefetch-only `CustomPosterFallbackInterceptor.FALLBACK_URL_KEY` memory extra.
  - Build primary `ImageRequest` with the platform policy, existing size and existing scale.
  - Attach an error listener that queues one separate fallback request using the fallback URL and the same platform request policy.
  - Store both `Disposable` children in the item's request group.
  - Check `group.isDisposed` before starting fallback and rely on `group.add` to dispose a fallback if disposal races with enqueue.
  - Keep the existing six-item range, two-item skip, LazyRow cache window, dimensions, scale, target order and cancellation timing.

- [ ] **Step 5: Re-run common prefetch tests**
  - Expected: fallback selection, group lifetime, range arithmetic and stale request disposal all pass.

- [ ] **Step 6: Commit**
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
