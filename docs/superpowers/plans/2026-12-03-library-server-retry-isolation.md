# Library Server Shelf Retry Isolation — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax.

**Goal:** Retrying one failed Server library refreshes only that library, keeps healthy shelves visible and stable, and exposes loading only on the shelf being retried.

**Architecture:** Keep `ServerCatalog` and `ServerRepository` unchanged. Extract a single-shelf loader from the current concurrent initial loader, represent retrying on `LibraryServerShelf`, and replace one shelf by the existing connection/library identity. The Library screen owns one cancellable job per shelf; screen destination or server-configuration changes cancel pending retries. The shelf keeps one stable LazyColumn key across loading, empty, error and content states.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, kotlinx-coroutines 1.10.2, existing Nuvio server providers and Library components. No new dependencies.

**Spec:** `docs/superpowers/specs/2026-12-01-library-experience-redesign-design.md`

## Global Constraints

- Work only on `work/library-studio-correction-20261202`; do not merge or push to `main-build-testing`.
- Preserve the four Library destinations and the existing per-library loading, empty, failure and retry presentation.
- Preserve Server provider APIs, connection/library identity, authentication/session behavior, metadata resolution, ordering, playback, persistence and profile boundaries.
- No new dependencies or version changes.
- Keep visible strings localised; this change adds no strings and reuses the existing Retry label and skeleton presentation.
- No Gradle tests, builds, benchmarks, CI, APK/AAB or device runs until explicitly authorised.

## Approaches considered

### A. Keep reloading all shelves from each retry button
This is the current behavior. It is the smallest change, but wastes successful requests and can flash/re-compose healthy remote shelves when a single library failed.

### B. Target one shelf and merge its result (chosen)
Use the existing `ServerLibraryRef` identity to fetch one library, show a skeleton only in that row, and replace only that entry. This respects the current domain/API structure and is the smallest change that makes the per-shelf Retry label truthful.

### C. Move loading into ServerRepository or add a new cache layer
This would centralise request state, but it changes data-layer ownership, cancellation and potentially persistence for a presentation-level gap. The current `ServerCatalog.librarySection(ref, limit)` already supplies the needed one-library boundary, so this is disproportionate.

## Review Focus

- A failed shelf is retried while other shelves have successful data: healthy data, order and item identity remain unchanged.
- Two different failed shelves are retried concurrently: each request owns its own loading state and can finish independently.
- The same shelf is tapped repeatedly while retrying: only one in-flight request is started.
- The user switches away from Servers or the server configuration/profile changes during a retry: obsolete work is cancelled and cannot overwrite the refreshed shelf list.
- A retry fails or is cancelled: errors remain visible, and cancellation is not misreported as a server failure.

---

### Task 1: Add focused loader and merge regression sources

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryServerContent.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryServerContentTest.kt`
- Test support: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/servers/FakeServerProvider.kt`
- Host test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibraryServerContentHostTest.kt`

**Interfaces:**
- Add `LibraryServerShelf.isLoading: Boolean = false`.
- Add `loadServerShelf(ref: ServerLibraryRef): LibraryServerShelf`.
- Add pure helpers `markServerShelfLoading(shelves, ref)` and `replaceServerShelf(shelves, updated)`.
- Fake provider records library IDs passed to `libraryPage` so tests can prove only the requested library was fetched.

- [ ] Write a common test where the first initial load has one healthy and one failed library; retry the failed ref; assert the fake provider records only that library ID, the successful shelf is byte-for-byte unchanged, and the replacement remains in the same list position.
- [ ] Add pure assertions that marking a shelf loading changes only the matching connection/library identity and that an unknown ref does not alter the list.
- [ ] Add a host test that a failed shelf's Retry callback receives that shelf's `ServerLibraryRef`, while a neighboring successful empty shelf remains rendered.
- [ ] Do not run these tests while owner verification remains disabled. Record them as source-only regression coverage.
- [ ] Implement the minimal loader/state helpers in `LibraryServerContent.kt`; rethrow `CancellationException` and map ordinary failures with the existing `serverFailure()` conversion.
- [ ] Keep initial loading concurrent by having `loadServerShelves()` call the new single-shelf loader for each current library inside its existing `coroutineScope/async/awaitAll` structure.
- [ ] Commit the test and loader contract together.

**Expected result:** The single-shelf loader can be called for one `ServerLibraryRef`, the initial loader still returns every library in the existing order, and a retried shelf can replace only its matching entry.

### Task 2: Wire true per-library retry into the Library screen

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryServerContent.kt`
- Modify: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibraryServerContentHostTest.kt`

**Interfaces:**
- Change `serverLibraryContent(onRetry)` to `onRetry: (ServerLibraryRef) -> Unit`.
- Use the same `libraryServerShelfKey(ref, "content")` for every state of one shelf; content type may distinguish loading, empty, failed and successful content.
- Keep one active `Job` per stable shelf key, owned by the Library composable's existing `rememberCoroutineScope`.

- [ ] Update `serverLibraryContent` to invoke Retry with `shelf.ref`, and show `HomeSkeletonRow` only for `shelf.isLoading`.
- [ ] Write host coverage for the targeted retry callback and the unaffected neighboring shelf.
- [ ] Add a remembered map of per-shelf retry jobs in `LibraryScreen`; ignore a repeated retry while the same job remains active, but allow different shelves to retry concurrently.
- [ ] Mark only the targeted shelf loading, launch `loadServerShelf(ref)`, and merge the result via `replaceServerShelf`.
- [ ] Cancel in-flight retry jobs when the destination or `serversUiState.revision` changes. Before applying a result, confirm the repository revision still matches the revision captured at request start.
- [ ] Always remove a completed job from the in-flight map in `finally`; let `CancellationException` propagate through the loader.
- [ ] Keep initial full-list load behavior and the global revision refresh unchanged.
- [ ] Commit the per-shelf UI and lifecycle wiring.

**Expected result:** Pressing Retry on one failed shelf performs exactly one library request, shows loading only for that shelf, preserves healthy shelves and returns to a working per-shelf error/empty/content state.

### Task 3: Static review and handoff

- [ ] Re-read the full changed-file set and all retry call sites.
- [ ] Check that per-shelf keys remain constant across error/loading/success transitions.
- [ ] Check same-shelf duplicate suppression, concurrent different-shelf retries, cancellation and stale-revision protection.
- [ ] Confirm no provider/repository contracts, credentials, server metadata, playback, profile or persisted state changed.
- [ ] Record that tests are authored but unexecuted, as owner verification is disabled.
- [ ] Commit the final static-review notes; do not merge, push or start builds.

## Evidence and implementation decisions

- The current `LibraryScreen.kt` calls `loadServerShelves()` on Retry; `loadServerShelves()` calls `ServerCatalog.libraries()` and fetches each shelf again.
- `ServerCatalog.librarySection(ref, limit)` already loads the requested single library through the current `ServerRepository.call` and provider API. No new repository method is required.
- The current fake server exposes `failingLibraries`, so the failure-to-success retry can be deterministic. A request-history field will prove which library was called.
- Kotlin's coroutine exception guidance says uncaught child failures in a regular structured scope can cancel the parent and sibling work. The single-shelf loader will catch/map ordinary failures but must rethrow `CancellationException`; no detached/global scope or custom retry policy is required.
- Compose guidance uses stable, unique lazy item keys so item identity is preserved across list updates. The current Server renderer uses different keys for error, empty and successful states; this plan makes the shelf's key independent of its presentation state.

**Verification status:** static source review only. No test, build, CI, benchmark or device command is authorised or run.


## Implementation progress — 3 December 2026

### Task 1 — Targeted loader and regression sources

- Added `FakeServerProvider.libraryRequests` so common tests can assert which remote library was requested.
- Added common regression sources proving a retry calls only the failed library ID, preserves a healthy sibling shelf exactly, retains shelf ordering, marks only the target shelf loading, and ignores an unknown shelf identity.
- Added a host source test proving the rendered Retry callback receives the failed `ServerLibraryRef` and does not remove a neighboring successful empty shelf.
- Extracted `loadServerShelf(ref)`. It uses the existing `ServerCatalog.librarySection(ref, 18)`; ordinary failures are mapped with the existing `serverFailure()` and `CancellationException` is rethrown. Initial `loadServerShelves()` still fans out concurrently with the same ordering.
- Added `isLoading` to `LibraryServerShelf`, plus `markServerShelfLoading` and `replaceServerShelf` helpers. Replacement uses connection ID + library ID and retains the original list position.

### Task 2 — Per-shelf UI and lifecycle

- Changed the retry callback to carry the exact `ServerLibraryRef`.
- The Library screen owns one retry Job per shelf key. A repeat press while the same row is loading is ignored; different shelves can run concurrently.
- A retry changes only the target shelf into a skeleton row and replaces only that shelf on completion. Healthy shelves, their rendered content and order are retained.
- One stable lazy key is used for each server/library shelf across loading, populated, empty and failed presentations.
- Retry jobs are cancelled when the Library leaves Servers or the server configuration revision changes. A completion is applied only if the captured ServerRepository revision is still current.
- Retry registration uses lazy coroutine start, and a finishing job removes only its own map entry. This avoids an older completion clearing a newer retry job for the same shelf.

### Verification status and constraints

- Regression test sources were committed before the production loader/UI changes, but **no tests were executed**. The previously stated owner constraint against Gradle test/build/CI execution remains in force.
- No Gradle compilation, Android/iOS builds, CI, benchmark, APK/AAB or device run was started.
- Context7 confirmed the structured-concurrency and stable-key principles used here. The Context7 resolver returned unversioned library IDs rather than a version-specific ID for the repository's pinned kotlinx-coroutines 1.10.2 and Compose Multiplatform 1.13.0-rc01; the source APIs were checked against the project call patterns, but version-specific Context7 confirmation was not available.
- Exa research was used to compare coroutine cancellation/supervision guidance and lazy-list identity guidance. The implementation uses the narrower existing one-shelf data boundary rather than adding a new repository/cache layer.

### Static review checklist

- [x] Initial all-shelf load remains concurrent and preserves server/catalog ordering.
- [x] Single-shelf loader preserves cancellation and maps ordinary request errors through the existing failure mapper.
- [x] A retry targets one connection/library pair; no other library request is issued by the retry helper.
- [x] A sibling shelf's state is retained while another shelf retries.
- [x] Stable lazy key is independent of loading/success/empty/error state.
- [x] Duplicate same-shelf request guard and independent different-shelf request keys are present.
- [x] Jobs are cancelled on destination/revision changes; stale revision results are not merged.
- [x] Old job completion cannot remove a newer job's map entry.
- [ ] Runtime verification, host/common tests, accessibility and device layout checks — pending owner authorization.

Final review: self-review (no subagent tool).


## Final static review — 3 December 2026

**Reviewed implementation range:** `9fa1f75373a832bd88f14122c2a1b1385c3ae4b4` → `77426d35d02f4e661378fd76e6a5c09a5980f929`

**Changed scope:** `LibraryServerContent.kt`, `LibraryScreen.kt`, `LibraryServerContentTest.kt`, `LibraryServerContentHostTest.kt`, `FakeServerProvider.kt`, this plan, and a five-line update to the prior Library Studio plan.

### Static checks performed

- Confirmed the old global `serverShelvesRequest` counter is removed.
- Confirmed the Library screen has one `serverLibraryContent` call site and the callback carries the exact `ServerLibraryRef`.
- Confirmed initial load still fetches every selected library concurrently through the extracted `loadServerShelf` helper.
- Confirmed per-shelf retry calls `loadServerShelf(retryRef)`, does not call `loadServerShelves()`, and merges only by connection ID + library ID.
- Confirmed loading state is applied only to the matching shelf; successful sibling shelves and their order remain unchanged.
- Confirmed one stable lazy key is used for the same shelf in loading, populated, empty and failed states.
- Confirmed request jobs are registered before starting, duplicate same-shelf requests are guarded, different shelf keys are independent, and only the finishing job can remove its own map entry.
- Confirmed disposal cancels and clears per-shelf jobs when the destination or server configuration revision changes. Results are applied only for the revision captured at request start.
- Confirmed ordinary failures use the existing server failure mapper and cancellation is rethrown.
- Re-read the updated common test, fake provider request history and host tests. Confirmed no ServerRepository/provider API, credential, playback or persistence contract changed.

### Assessment and remaining verification

- The source structure matches the plan and the inspected ServerCatalog single-library API; no critical static issue was found in the reviewed paths.
- Regression sources cover targeted request identity, sibling preservation, shelf order, loading-state projection, targeted Retry callback and loading-state presentation.
- **No tests were run.** There is no claim of compilation or runtime success. Gradle host/common tests, Android/iOS builds, accessibility checks and device behavior remain pending owner authorization.
- Review was self-performed; no independent reviewer/subagent result is claimed.

**Assessment:** source implementation committed on the existing work branch; not build-verified and not merged.


### Additional retry-state clarity

- Extended `HomeSkeletonRow` additively with an optional `title` parameter; when supplied, it replaces the generic title shimmer with real text while retaining the existing poster shimmer row. All existing callers retain their old appearance through the default `null`.
- The Server retry loading row now supplies `shelf.ref.title` and explicit Library horizontal padding, so the user can still identify the exact server/library during the retry.
- Extended the host regression source to assert the target title remains visible, the healthy neighboring shelf remains visible, and the Retry action is absent while that shelf is loading.

### Final static review update

**Reviewed implementation range after loading-title improvement:** `9fa1f75373a832bd88f14122c2a1b1385c3ae4b4` → `9ed432df9de68e42913335774e27ee6a90d9a9e9`

- Rechecked that the optional `HomeSkeletonRow(title = null)` default preserves all existing callers; only the targeted Server retry passes a real title.
- Rechecked the final host regression source includes the retrying shelf's visible title assertion.
- Review remains source-only: no compile, test or device execution.


### Initial-loading alignment correction

- The initial `shelves == null` Server branch now uses `Modifier.padding(horizontal = 16.dp)` for its skeleton rows. The previous call passed `horizontalPadding = 16.dp` to `HomeSkeletonRow`, but that parameter is not consumed by the component. This aligns initial Server skeletons with the actual Server shelf cards without changing unrelated Home skeleton callers.

### Reviewed code range update

**Reviewed implementation range after title and initial-skeleton alignment:** `9fa1f75373a832bd88f14122c2a1b1385c3ae4b4` → `2d2925826fa1b51fa9759897a7550ba289f95b42`

The reviewed source files now include the shared optional-title skeleton API (`HomeSkeletonLoading.kt`) and the Server initial-skeleton inset correction (`LibraryServerContent.kt`). Existing `HomeSkeletonRow` callers retain their old rendering because the new title parameter defaults to `null`.
