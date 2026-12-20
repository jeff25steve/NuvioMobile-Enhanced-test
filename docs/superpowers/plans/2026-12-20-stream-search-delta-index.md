# Incremental Stream Search Index Implementation Plan

> **For agentic workers:** Follow the repository's Superpowers workflow and implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Avoid rebuilding and refiltering unchanged provider groups when progressive stream-search snapshots arrive.

**Architecture:** Reconcile indexed groups by add-on ID plus occurrence ordinal. Reuse an indexed stream-text list only when the group's source stream-list instance is identical. When the search terms are unchanged, reuse the previous filtered stream list for each unchanged indexed group and filter only new/replaced groups.

**Tech Stack:** Kotlin 2.5.0, Kotlin Multiplatform common collections and referential identity, Compose Multiplatform 1.13.0.

**Spec:** `docs/superpowers/specs/2026-12-20-stream-search-delta-index.md`

## Global Constraints

- Target `main-build-testing`; keep the implementation in common Kotlin so Android and iOS semantics remain identical.
- Preserve the exact existing searchable fields, term normalization and ordering.
- Reuse only on exact source-list identity; structural equality must not cause stale index reuse.
- Cache only the groups in the current snapshot.
- Add no dependencies, persistence, settings or public APIs.

## Review Focus

- Duplicate add-on IDs must use occurrence ordinals and never cross-wire two different stream lists.
- A provider replacement with a new stream-list instance must refresh matches for that provider only.
- An updated loading/error state with the same stream-list instance must appear in the result while preserving its filtered stream list.
- Reordered groups must produce the new order while reusing valid group-local results.
- Query change or blank-query reset must not return results filtered with stale terms.

---

### Task 1: Per-group indexed stream reconciliation

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/streams/StreamSearchIndex.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/streams/StreamSearchIndexTest.kt`

**Interfaces:**
- `StreamSearchGroupKey(addonId: String, occurrence: Int)`.
- `IndexedStreamGroup(key, source, indexedStreams)`.
- `reconcileIndexedStreamGroups(groups, previous): List<IndexedStreamGroup>`.

- [x] **Step 1: Add common tests for append, group replacement, metadata-only copies, duplicate IDs and order.**
- [ ] **Step 2: Run the focused common tests and confirm the new reuse assertions fail against the current full rebuild.**
- [x] **Step 3: Implement stable group keys and source-list-identity reconciliation.**
- [ ] **Step 4: Run the focused test and Android host regression suite.**

### Task 2: Reuse filtered groups across progressive snapshots

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/streams/StreamSearchIndex.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/streams/StreamSearchIndexTest.kt`

**Interface:**
- `StreamSearchIndexCache.filter(groups, terms)` remains the only cache entry point.

- [x] **Step 1: Test same-query append/replacement preserving unchanged filtered stream-list references.**
- [x] **Step 2: Reuse unchanged filtered groups and rebuild only new/changed groups.**
- [x] **Step 3: Verify query-change, blank-query and same-snapshot identity contracts remain unchanged.**
- [ ] **Step 4: Run focused tests and exact-head Android host CI.**

### Task 3: Final review and evidence

- [x] **Step 1: Review the final diff against all search semantic and cache-retention invariants.**
- [ ] **Step 2: Verify exact-head CI and record any device-profiling gap.**
- [ ] **Step 3: Open a focused PR; do not merge until required checks and independent review pass.**

**Execution note:** The session environment has no repository checkout, so no local Gradle execution or true red run can be claimed. JetBrains' official Kotlin language reference confirms that `===` checks object identity while `==` checks structural equality, and that data-class `copy()` creates a new object; this implementation uses those semantics to avoid stale content and to refresh group metadata.


**Execution note:** The session runtime has no working repository checkout, so no local Gradle execution or true red run could be performed. Context7 returned its monthly quota limit and Exa reported no API credits. JetBrains' official Kotlin language reference and the current repository implementation were used to validate the common-code identity/copy semantics. Exact-head Android host CI and platform checks remain required.
