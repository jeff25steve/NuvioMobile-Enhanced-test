# Profile-scoped background image hydration

**Status:** Approved implementation scope, 13 December 2026  
**Target:** Android phone/tablet reliability and responsiveness in main-build-testing

## Problem

ProfileRepository.selectProfile() synchronously fans out to ThemeSettingsRepository.onProfileChanged(). The theme repository's synchronous loadFromDisk() performs two user-selected background-image metadata lookups. Android checks file existence and file length; iOS performs file-manager existence, attributes, and backup-exclusion work. These are local file-system operations on the caller's thread, and the theme reload can run as part of the visible profile transition.

The remaining theme/settings hydration also applies native tab-bar state, app locale, legacy migrations, and Liquid Glass state. Moving that entire loader to a background dispatcher would cross platform/UI side-effect boundaries and is explicitly out of scope.

## Decision

Keep theme, locale, tab-bar, Liquid Glass, migration, and native bridge work on the existing caller path. Move only the two local background-image URI/metadata reads to Dispatchers.IO.

Keep legacy remote-URL removal synchronous on the profile-switch path. Capture the selected profile index at scheduling time and add explicit profile-index storage reads on each platform. Publish only when the corresponding image-load generation is still current and the selected profile still matches. Use independent generations/jobs for the settings background and Library Cloud background so saving or clearing one does not cancel the other's pending read.

Clear previous-profile image URIs immediately during reload so artwork from one profile cannot flash in another. Increment the existing image revisions when clearing and when the asynchronous result is published.

## Acceptance criteria

- loadFromDisk() no longer invokes either file-metadata lookup synchronously.
- Both image reads execute through withContext(Dispatchers.IO).
- Each read addresses the profile captured before it was scheduled; it must not resolve the active profile again on the worker thread.
- A later profile load, account/local-state reset, save, or clear invalidates older reads for the corresponding image.
- A stale result cannot overwrite a newer profile's image URI.
- Only local file: URIs are published.
- Existing theme, app-language, native tab-bar, migration and Liquid Glass behaviour remains on the original synchronous path.
- No dependency versions or UI behavior are changed.

## Validation

Add common tests for generation supersession/invalidation and Android host tests for asynchronous hydration and explicit profile addressing. Run the targeted host tests and normal PR-required checks. A physical-device before/after profile-switch benchmark remains necessary to quantify end-user latency; source-level removal of two synchronous file lookups is not a substitute for that measurement.
