# Provider Percent-Based Resume Correction

**Goal:** Resume MDBList and Simkl progress rows using the saved percentage against the selected stream's actual duration, without changing unrelated progress sources or labels.

**Files:**
- Add `composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/PlayerPercentResume.kt`.
- Add `composeApp/src/commonTest/kotlin/com/nuvio/app/features/player/PlayerPercentResumeTest.kt`.
- Update `PlayerScreenRuntimeState.kt` to resolve the saved provider row before the first player seek.
- Update `PlayerScreenRuntimeSourceActions.kt` so episode/download switches do not pass provider-runtime positions as absolute stream positions.

**Verification:**
- Test MDBList and Simkl percentage conversion.
- Test Trakt/local absolute-position preservation.
- Test mismatched launch positions, zero progress and missing percentages.
- Use the existing first-seek path to apply the fraction only after the actual stream duration is known.
- Run Android host regression and full Debug APK CI through the PR; inspect actual logs before considering merge.
