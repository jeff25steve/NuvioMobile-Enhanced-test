# Library Responsive Layout Pass — 2026-12-03

**Goal:** Make the Library's poster browsing and Saved filter controls respond to the space people actually have, while preserving legibility with larger system text.

**Scope:** Library vertical poster grid and Saved filter controls only. Do not change data loading, provider ordering, playback, download behavior, persisted settings, navigation destinations or Liquid Glass rendering.

## Research basis

- Apple Human Interface Guidelines — [Layout](https://developer.apple.com/design/human-interface-guidelines/layout): establish a consistent hierarchy that adapts across display sizes, orientations and multitasking configurations.
- Android Developers — [Adaptive layouts in Compose](https://developer.android.com/develop/ui/compose/layouts/adaptive): choose layout from the app window's available width rather than physical device type; size classes can change during rotation, split-screen and fold/unfold.
- Compose Multiplatform 1.13.0-rc01 (the repository's pinned version): use common stable layout primitives such as BoxWithConstraints/available constraints instead of adding Android-only window-size dependencies.
- Material 3 — [Filter chips](https://m3.material.io/components/chips/guidelines): compact windows need whole-chip actions with adequate targets; avoid relying on tiny trailing controls.

## Concrete changes

1. **Responsive poster density**
   - Move the Library's grid breakpoints earlier so medium windows gain a fourth column and expanded windows gain five to seven columns.
   - Derive the number of columns from the actual content width; do not infer a tablet from device identity.
   - Reduce column count at larger font scales so poster labels and surrounding content retain usable width.
   - Preserve a minimum of two columns and a maximum of seven.

2. **Bounded large-screen composition**
   - Cap the vertical poster grid at 1440dp and center it on wider displays instead of stretching poster tiles across the entire tablet/desktop window.
   - Apply the same width cap and alignment to loading skeleton rows to prevent layout jumps between loading and loaded states.

3. **Filter control fit**
   - Include the current system font scale in the primary Saved filter-row fit calculation.
   - Prefer the existing horizontal-scroll fallback when scaled chip targets no longer fit, rather than squeezing labels into unreadable controls.

4. **Regression coverage**
   - Extend the poster-grid column-count tests across compact, medium, expanded and large widths.
   - Cover text scales 1.0, 1.3 and 1.6.
   - Static source review only in this pass; do not run Gradle, builds, benchmarks or CI.

## Verification status

- [x] Source-level changes prepared on `work/library-studio-correction-20261202`.
- [x] Regression test cases added/updated.
- [ ] Gradle tests not run (owner-gated).
- [ ] Android/iOS builds not run (owner-gated).
- [ ] Device screenshots and accessibility checks remain required before release.

## Constraints

No new dependency, no persisted setting, no data/provider change, no merge to `main-build-testing`.
