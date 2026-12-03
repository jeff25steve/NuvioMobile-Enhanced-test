# Library Reliability Pass Implementation Plan

> **For agentic workers:** Use the existing GitHub branch and preserve its current history. This plan is executed directly by the current implementation session.

**Goal:** Repair the Library's correctness, recovery, scaling and maintainability issues without changing its visual experience.

**Architecture:** Keep local Library state and pending mutations as the source of truth. Normalize downloaded content identity by media type and ID, add in-process bounded retry with load/auth/connectivity replay triggers, restrict metadata requests to visible lazy content, and move Cloud and release-calendar responsibilities into focused commonMain files.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, kotlinx.coroutines 1.10.2, Kotlin serialization; commonMain/commonTest.

**Spec:** `docs/superpowers/specs/2026-12-03-library-reliability-pass-design.md`

## Global Constraints

- Target branch: `work/library-studio-correction-20261202`.
- Starting commit: `223fef8b8553739ba31d9d7afa365888315a4188`.
- Do not change dependencies or platform-specific code.
- Do not run builds, tests, or CI without explicit authorization.
- Preserve the existing UI and all profile-generation / conflict-reconciliation guards.

## Review Focus

- Same content ID across movie and series → keep each type independent in completed sections, active download cards and pause/retry actions.
- Persisted pending mutations after process restart → replay when the active profile loads and authenticated identity becomes available.
- Connectivity loss during sync → keep pending keys, retry without swallowing cancellation, and retry immediately after a later Online transition.
- Large collections and fast scrolling → only hydrate currently visible posters and bound parallel metadata requests.
- Provider edge cases and large byte values → avoid empty-list crashes, unbounded fan-out and numeric overflow.

---

### Task 1: Type-aware downloaded identity

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDownloadedContent.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryDownloadedContentTest.kt`

- [ ] Add regression coverage for colliding movie/series IDs across downloaded sections and active action lookup.
- [ ] Normalize TV-series aliases and build stable downloaded keys from media type plus content ID.
- [ ] Carry content type on active download entries and use it for pause/retry selection.
- [ ] Preserve saved-section placement and existing fallback metadata behavior.

### Task 2: Pending sync recovery

**Files:**
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryPushRetryPolicy.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryRepository.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryPushRetryPolicyTest.kt`

- [ ] Add capped exponential retry-delay coverage.
- [ ] Replay persisted pending mutations after profile load, authenticated-state recovery and NetworkCondition.Online.
- [ ] Schedule retry after transient push failures and stale-snapshot rejection; preserve CancellationException propagation.
- [ ] Cancel stale retry jobs on profile/account reset and on a newer user mutation.

### Task 3: Visible-only metadata hydration

**Files:**
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryMetadataHydration.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryMetadataHydrationTest.kt`

- [ ] Test section, grid-row and list-row visible-key projection.
- [ ] Read LazyListState visibility via snapshotFlow, resolve visible poster candidates, and keep metadata requests capped at four concurrent fetches.
- [ ] Retain successful hydrated metadata for the active profile; clear it when profile identity changes.

### Task 4: Cloud formatting, bounded server loading and defensive list management

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryServerContent.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryListManagementController.kt`
- Test: `LibraryCloudFormattingTest.kt`, `LibraryServerConcurrencyTest.kt`, `LibraryListManagementControllerTest.kt`

- [ ] Cover large Cloud sizes, negative/zero inputs and fractional GB values.
- [ ] Bound concurrent server-library fetches while preserving shelf order and independent failure states.
- [ ] Use a safe privacy default when the provider exposes no privacy options.

### Task 5: Release-calendar cache fingerprint

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/library/LibraryCalendarCacheStateTest.kt`

- [ ] Replace full-library concatenation with deterministic incremental fingerprinting over sorted month keys, item IDs, types and release metadata.
- [ ] Test stable output and invalidation on content/month changes.

### Task 6: Separate Library responsibilities

**Files:**
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryCloudContent.kt`
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryReleaseCalendar.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryScreen.kt`

- [ ] Move Cloud rendering, toolbar, result rows, file picker and size-formatting helpers into the Cloud file.
- [ ] Move release-calendar UI, cache, date, and persistence code into its dedicated file.
- [ ] Preserve only the minimal internal entry points used by LibraryScreen and other features.
- [ ] Verify extracted declarations have no accidental file-private cross-file dependencies by inspecting all references.

### Task 7: Final review and commit

- [ ] Review the final diff against the design and ensure only Library files/tests/docs changed.
- [ ] Record test/build status accurately; execution is deferred pending authorization.
- [ ] Commit as two coherent commits: regression tests/design, then implementation/refactor.
