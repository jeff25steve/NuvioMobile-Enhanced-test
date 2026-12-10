# Align Compose Multiplatform Runtime Libraries with 1.13.0

**Goal:** Remove the runtime/plugin version mismatch reported by Compose's dependency compatibility check.

**Implementation:**
- Keep the Compose Multiplatform Gradle plugin at 1.13.0.
- Move the version-catalog Compose runtime libraries from 1.13.0-rc01 to the matching stable 1.13.0 release.
- Preserve all other dependency versions.

**Compatibility review:**
- The project uses Kotlin 2.5.0, compileSdk 37.1 and minSdk 24, meeting the relevant Compose Multiplatform 1.13.0 requirements.
- The official 1.13.0 release lists plugin and runtime/UI/Foundation libraries at 1.13.0; rc01 is a prerelease.

**Verification:**
- Run Android host regression, startup benchmark contract, Full Debug APK, Play Store Debug APK, iOS simulator regression and native iOS build checks.
