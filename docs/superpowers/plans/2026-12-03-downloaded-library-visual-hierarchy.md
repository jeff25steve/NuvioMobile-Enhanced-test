# Downloaded Library visual hierarchy — implementation plan

**Goal:** Make the Downloaded destination's offline summary immediately scannable while preserving Nuvio's existing download projection, artwork, queue actions and storage presentation.

**Architecture:** Refine the existing `LibraryDownloadedSummary` production component rather than introducing a parallel dashboard. The Liquid Glass Studio already reuses this component, so the improvement automatically stays aligned between production and preview.

**Tech Stack:** Kotlin 2.4.21, Compose Multiplatform 1.13.0-rc01, Material 3 1.13.0-rc01; no new dependencies.

**Spec:** `docs/superpowers/specs/2026-12-01-library-experience-redesign-design.md`

## Global Constraints
- Keep the work within the Library presentation layer.
- Preserve the existing download data projection and repository actions.
- Do not add Liquid Glass to progress cards or content surfaces.
- Preserve localisation and readable large-text behaviour.
- Do not run builds, tests, benchmarks or CI without owner authorisation.

## Review Focus
- Very narrow widths and large font scale: both metric labels must remain understandable.
- Zero counts: the summary must still communicate a valid empty state.
- Custom folder versus default device storage: location text must remain accurate.
- Studio preview: production component reuse must keep the same visual result.

### Task 1: Refine the Downloaded summary component

**Files:**
- Modify: `composeApp/src/commonMain/kotlin/com/nuvio/app/features/library/LibraryDownloadedContent.kt`
- Modify: `composeApp/src/commonMain/composeResources/values/strings.xml`
- Modify: `composeApp/src/commonMain/composeResources/values-fr/strings.xml`
- Test: `composeApp/src/androidHostTest/kotlin/com/nuvio/app/features/library/LibraryDownloadedContentTest.kt`

- [ ] Add host assertions for separate ready/unfinished metrics and labels.
- [ ] Implement a compact title/location header with two equal metric surfaces.
- [ ] Add English and French labels; other locales fall back to the default resource.
- [ ] Re-read the full diff and verify only presentation, resource and test files changed.

**Verification gate:** Static review only until tests/builds are explicitly authorised.
