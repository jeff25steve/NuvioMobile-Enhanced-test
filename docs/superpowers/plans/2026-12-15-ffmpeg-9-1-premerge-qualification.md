# FFmpeg 9.1 pre-merge native and app integration — implementation plan

**Goal:** Make PR #353 prove that FFmpeg 9.1 builds for every configured Android ABI, all seven coordinated Media3 AARs are verified, and the actual Full/Play Store app APKs compile against the freshly rebuilt decoder AARs before merge.

**Architecture:** Extend the existing pinned Media3 AAR workflow to run on pull requests targeting `main-build-testing`. The build job remains read-only, compiles all seven AARs, overlays only the three `lib-decoder-*.aar` binaries into `composeApp/libs` in the CI workspace, and builds both app variants. A separate push-only publish job commits those exact verified artifacts to the integration branch after the same workflow succeeds.

**Tech Stack:** GitHub Actions, Gradle 9.6.1 / AGP 9.1.1, Android NDK 29.0.14206865, pinned custom Media3 1.11.1, pinned FFmpeg 9.1.

**Spec:** `docs/engineering/ffmpeg-9.1-decoder-upgrade.md`

## Global Constraints
- Keep the immutable FFmpeg 9.1 commit and all three reviewed backports.
- Keep Media3 1.11.1 and the seven-AAR source build.
- Verify all four ABIs, decoder symbols, JNI API, license assets, hashes and 16 KiB ELF load alignment.
- The app consumes only the three `lib-decoder-*.aar` files from `composeApp/libs`; do not copy common/extractor/exoplayer/ui AARs into that folder because app Media3 dependencies are Maven-based.
- Do not change PCM, resampling, downmix, loudness, native Android decoder preference, or Playback Info UI behavior.
- Do not claim physical-device qualification from host/emulator builds.

## Review Focus
- Missing decoded-output telemetry methods in rebuilt FFmpeg AAR — inspect all four getters with `javap`.
- Accidentally compiling against the previously checked-in AARs — assert replacement files are the candidate AARs and build both app variants afterwards.
- Duplicate Media3 classes — overlay only the three decoder AARs, not the other four modules.
- PR token permissions — build job read-only; only push-only artifact publication receives contents write.
- Stale or partially published binaries — copy from a verified build artifact and publish AARs with their build-result and SHA256 provenance together.

---

### Task 1: Enforce the pre-merge integration contract

**Files:**
- Modify: `scripts/tests/test-media3-build-pipeline-contract.sh`

- [ ] Add failing assertions that the FFmpeg AAR builder checks `getActiveDecoderName`, `getActiveOutputChannelCount`, `getActiveOutputSampleRate`, and `getActiveOutputEncoding`.
- [ ] Add failing assertions that the custom-AAR workflow runs on PRs to `main-build-testing`, copies the three rebuilt decoder AARs into `composeApp/libs`, compiles Full Debug and Play Store Debug, uploads APK/AAR artifacts, and isolates write permission to push publication.
- [ ] Verify the new assertions fail against the current workflow/builder before implementation.

### Task 2: Rebuild/verify AARs and compile the actual app against them

**Files:**
- Modify: `.github/workflows/build-media3-custom-aars.yml`
- Modify: `tools/media3/build-aar-family.sh`

- [ ] Add `javap` checks for the four Playback Info telemetry APIs.
- [ ] Add the pull-request trigger/path filters and retain the existing push/dispatch path.
- [ ] After all seven AARs pass native/provenance checks, replace only the three decoder AARs in the runner's `composeApp/libs`.
- [ ] Build `:androidApp:assembleFullDebug` and `:androidApp:assemblePlaystoreDebug` against those exact files; upload both APKs and the full verified AAR family.
- [ ] Run the preflight shell/static contract suite before the native build.

### Task 3: Publish only the already-qualified app binaries

**Files:**
- Modify: `.github/workflows/build-media3-custom-aars.yml`

- [ ] Add a separate push-only publication job with `contents: write`; keep PR build permissions read-only.
- [ ] Publish all seven AARs and provenance under `tools/media3/generated-aars`.
- [ ] Copy only the three decoder AARs into `composeApp/libs` and commit them with the same build result and SHA256 manifest.
- [ ] Never force-push; fail safely if the integration branch moves during publication.

### Task 4: Document the merge/release boundary

**Files:**
- Modify: `docs/engineering/ffmpeg-9.1-decoder-upgrade.md`

- [ ] Record the new PR merge gate and the exact application binaries it compiles.
- [ ] Keep S25+ hardware playback, including delayed-layout and seek/flush tests, as a separate pre-release qualification gate.
- [ ] State clearly that the version upgrade/backports are correctness/compatibility maintenance, not an audio-quality or lossless-bit-depth enhancement claim.
