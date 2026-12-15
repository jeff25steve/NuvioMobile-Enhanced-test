# FFmpeg 9.1 Movie/TV Playback Qualification Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Upgrade and qualify Nuvio's Android movie/TV FFmpeg decoder path while preserving the existing Playback Info UI and accurately reporting source versus decoded output.

**Architecture:** Keep the pinned FFmpeg 9.1 release-branch snapshot, Media3 1.11.1, custom JNI and seven-AAR pipeline. Add only targeted upstream audio correctness backports and expose actual decoder output telemetry through the existing custom FFmpeg renderer to the existing playback-info JSON producer. The modal remains unchanged.

**Tech Stack:** FFmpeg 9.1 C/C++, Android NDK/JNI, AndroidX Media3 1.11.1 Java/Kotlin, Kotlin Multiplatform, Gradle, FFmpeg FATE.

**Spec:** docs/superpowers/specs/2026-12-15-ffmpeg-9-1-playback-info-design.md

## Global Constraints
- Preserve the existing Playback Info UI and interaction exactly.
- Keep Media3 1.11.1 and all seven custom AARs.
- Preserve source sample rate, channels and precision where the output sink supports them.
- No forced upsampling or new audio effects.
- Keep native Android decoders when supported.
- No stock FFmpeg binary/AAR substitution.
- No builds/CI until explicitly authorized.

## Review Focus
- Confusing selected/source track format with decoder output format.
- Stale decoder telemetry after track switch, seek, reset, disable or player rebuild.
- Reporting an FFmpeg decoder when native Android decoder is active, or vice versa.
- Changing the current downmix, sample-rate, output precision or passthrough policy.
- Applying Opus/skip-discard changes that conflict with TrueHD tail trimming.

## Files and responsibilities
- `tools/media3/ffmpeg-patches/9.1/`: narrowly scoped upstream FFmpeg backports and FATE additions.
- `tools/media3/patches/1.11.1/FfmpegAudioDecoder.java`: active FFmpeg decoder output format/version accessors, if required.
- `tools/media3/patches/1.11.1/FfmpegAudioRenderer.java`: expose immutable active decoder output snapshot without changing audio rendering.
- `composeApp/src/androidMain/.../PlayerEngine.android.kt`: capture renderer telemetry and add it to existing ExoPlayer playback-info JSON.
- `composeApp/src/commonMain/.../PlayerMediaInfo.kt` and corresponding tests: only if a shared model contract is needed.
- `PlaybackInfoModal.kt`: must remain unchanged.
- FFmpeg manifest, source patch applier and CI validation workflow: pin hashes and tests.

## Tasks

**Current state:** implementation changes are on PR #353. Host/source CI is running; no native build, FATE pass or physical-device result is claimed yet.

### 1. Lock the source baseline and test contracts
- [x] Verify branch head, target branch head, native manifest, exact FFmpeg source pin and seven AAR inventory.
- [x] Add tests for source metadata versus decoded output metadata: source 7.1/48 kHz remains distinct from decoded stereo/48 kHz when downmix is active; absent output telemetry remains absent, not fall back to source fields.
- [ ] Add tests that decoder identity is blank when no decoder is active and updates after renderer initialization/disable.
- [x] Verify the existing modal source remains byte-for-byte unchanged.

### 2. Add decoder-output telemetry at the FFmpeg renderer boundary
- [x] Add active renderer accessors for decoder name, decoded output channel count, sample rate and PCM encoding.
- [x] Use the renderer's volatile active-decoder/enabled state and decoder's volatile output fields; return no active values after renderer disable/release.
- [ ] Add full renderer lifecycle tests for active, reset, downmix, unknown-format and disabled states. (API contract and source/output selection tests are added; lifecycle/device coverage remains.)
- [ ] Do not change PCM format selection, resampling, downmix or output buffers.

### 3. Connect the existing Playback Info data pipeline
- [ ] Capture the existing FFmpeg renderer reference already supplied by the custom RenderersFactory.
- [ ] Include actual decoder output channel count/sample rate/PCM encoding as distinct JSON keys while retaining current source-track keys.
- [x] Prefer the active FFmpeg decoder's actual name/version and clear stale AnalyticsListener decoder identity when the audio renderer disables.
- [x] Keep all existing video/HDR/rendering telemetry unchanged.
- [x] Keep `PlaybackInfoModal.kt` untouched; existing rows remain visually unchanged and no new rows are added.

### 4. Review and add targeted FFmpeg 9.1 backports
- [x] Inspect exact upstream diffs for Opus EOS draining, SILK resampler lookahead, Opus sample-rate semantics, frame-rate-aware skip/discard and AAC SBR reset.
- [ ] Check overlap with the existing TrueHD tail-trimming and delayed-frame channel-count patches.
- [ ] Backports are authored and wired into the fail-closed applier; CI patch-application validation and the relevant FFmpeg FATE runs remain pending.
- [ ] Update the manifest with exact commit IDs, patch SHA-256 values and test targets.
- [ ] Preserve all current FFmpeg configure flags and enabled decoder list unless a separate justified compatibility decision is documented.

### 5. Verify the complete build and playback pipeline
- [ ] Run host unit/contract tests and relevant FFmpeg FATE tests.
- [ ] Build FFmpeg static libraries for every configured Android ABI.
- [ ] Compile JNI against FFmpeg 9.1 headers and verify 16 KiB ELF load alignment.
- [ ] Rebuild all seven Media3 1.11.1 AARs atomically and verify hashes, ABI inventory, JNI symbols, licenses and manifest provenance.
- [ ] Validate native Android decoding and FFmpeg fallback for TrueHD, DTS core/HD, E-AC-3, AAC, Opus, FLAC and other enabled codecs.
- [ ] Validate on a Galaxy S25+ with source rate/channel/PCM output checks and track switches/seeks.
- [ ] Do not claim physical playback validation without a real device test.

### 6. Final review and handoff
- [ ] Run all applicable tests and static checks.
- [ ] Review the final diff for unrelated UI/player changes.
- [ ] Confirm PlaybackInfoModal.kt is unchanged.
- [ ] Report exact commits, tests, build status and any remaining device-only checks.
