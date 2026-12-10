# Include Device Languages in Preferred-Only Subtitle Filtering

**Goal:** When the preferred subtitle language is set to Device, the “show only preferred languages” filter should include the device's preferred languages instead of treating Device as an empty target.

**Implementation:**
- Resolve preferred subtitle targets through the existing `resolvePreferredSubtitleLanguageTargets` helper.
- Supply `DeviceLanguagePreferences.preferredLanguageCodes()` so Android and iOS device locales participate in filtering.
- Include the current device-language list in the Compose remember keys so a locale change refreshes the derived targets.
- Preserve the secondary preferred language and the existing unknown/undetermined language handling.

**Verification:**
- Add a common test for Device language plus a secondary language, ensuring matching tracks remain visible and unrelated languages remain filtered.
- Run common tests, Android host regression, startup benchmark contract, Full Debug APK and Play Store Debug APK CI.
