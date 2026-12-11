# Installed Add-on Drag Reordering Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace add-on move-up/move-down controls with stable-key drag reordering while preserving existing add-on actions and persistence.

**Architecture:** Reuse the pinned Reorderable 3.0.0 Compose library inside the existing scrollable add-on settings content. Extract the existing list move operation into a pure helper so invalid indices and ordering semantics are covered by common tests; continue persisting through AddonRepository.

**Tech Stack:** Kotlin, Compose Multiplatform, kotlinx-coroutines, sh.calvin.reorderable 3.0.0, kotlin.test.

**Spec:** `docs/superpowers/specs/2026-12-11-installed-addon-drag-reordering.md`

## Global Constraints

- Android phones/tablets only.
- Keep `sh.calvin.reorderable:reorderable:3.0.0`; no dependency upgrades.
- Preserve AddonRepository profile-operation gating, local persistence, and server sync.
- Do not add a nested scroll container or modify the Usenet integration.
- Keep stable row identity based on `manifestUrl`.

## Review Focus

- Invalid and identical move indices leave the add-on list unchanged.
- Moving an item down or up preserves every other item's relative order.
- A drag uses the same repository path as existing manual reorder controls.
- Dragging must not intercept enable, refresh, configure, or delete controls.
- Empty and single-item add-on lists remain valid and show no broken drag affordance.

---

### Task 1: Testable add-on list move semantics

**Files:**
- Create: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/addons/AddonReorderRules.kt`
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/addons/AddonRepository.kt`
- Test: `composeApp/src/commonTest/kotlin/com/nuvio/app/features/addons/AddonReorderRulesTest.kt`

**Interfaces:**
- Produces: `moveListItem(items: List<T>, fromIndex: Int, toIndex: Int): List<T>?`
- Invalid or same indices return null; valid indices return a copied list with one item moved.

- [ ] **Step 1: Write tests** for moving forward, moving backward, preserving other-item order, and rejecting invalid/same indices.
- [ ] **Step 2: Verify the tests fail** because the helper is not yet available.
- [ ] **Step 3: Implement the pure helper** and route AddonRepository.moveAddon through it without changing profile gating, logging, persistence, or sync.
- [ ] **Step 4: Run common tests** for the new helper and existing add-on tests.
- [ ] **Step 5: Commit** the helper, repository refactor, and tests together.

### Task 2: Drag-reorder UI

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/addons/AddonsScreen.kt`

**Interfaces:**
- Consumes: `moveListItem` through the existing AddonRepository.moveAddon method.
- Uses the pinned Reorderable 3.0.0 `ReorderableColumn`, `ReorderableItem`, and `Modifier.draggableHandle` APIs.

- [ ] **Step 1: Replace the up/down button callsites** with a ReorderableColumn over the current add-on list.
- [ ] **Step 2: Add a dedicated drag handle** with the existing localized `settings_homescreen_reorder` label.
- [ ] **Step 3: Preserve the existing card actions** and apply a restrained elevation change while dragging.
- [ ] **Step 4: Review the final diff** to confirm no profile, persistence, or add-on action logic changed.

### Task 3: Verification and PR

**Files:**
- No additional source files.

- [ ] **Step 1: Run Android host regression tests** and the common add-on tests.
- [ ] **Step 2: Run fullDebug and Play Store debug builds** through the PR workflows.
- [ ] **Step 3: Run PR template validation** and update the PR description with exact-head results.
- [ ] **Step 4: Request review**; do not merge in this catch-up pass.
