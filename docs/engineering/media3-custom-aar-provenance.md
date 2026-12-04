# Media3 custom AAR provenance and 1.11.1 source map

**Updated:** 2026-12-04  
**Target:** AndroidX Media3 1.11.1 stable  
**Implementation branch:** `upgrade/media3-1.11.1-rebuild`

This record separates three things that must not be conflated: the exact binary currently in Nuvio, the source tree associated with that binary, and a 1.11.1 reference source/artifact. A matching version label or similar AAR is not sufficient proof of an identical build.

## Current seven-AAR set

Git blob SHA-1 values below are the compatibility-gate fingerprints from the verified 1.8.0 baseline.

| AAR | Current Git blob SHA-1 | Source provenance | 1.11.1 direction |
|---|---|---|---|
| `lib-decoder-av1-release.aar` | `4caa18a79339cf5b0e7560b2c8068cffda478f01` | Exact binary is present in `moneytoo/Player` commit `c94f828f543733b5e8b14081ffa8b2e7fb0fbe89` and the NuvioTV 1.8.0 AAR set. Module source is `moneytoo/media` `libraries/decoder_av1`. | Build from `moneytoo/media` tag `1.11.1`; pin dav1d and cpu_features commits and the NDK. |
| `lib-decoder-ffmpeg-release.aar` | `75ec0a868a99b87d3ee3e1ccd4d191c3a49560e4` | Exact binary and the patched Java/JNI source are in NuvioTV commit `2da07543d93e8f2f27c72c5c980bd1613d41b6ca`. Source module: `ffmpeg-decoder-downmix`. | Port the custom downmix renderer/decoder/JNI onto the 1.11.1 `decoder_ffmpeg` module. Do not substitute the stock FFmpeg AAR. |
| `lib-decoder-mpegh-release.aar` | `e2b019207b80c838a4dbb73976d8120ff101d18f` | Exact binary is present in `moneytoo/Player` commit `c94f828f543733b5e8b14081ffa8b2e7fb0fbe89`. Module source is `moneytoo/media` `libraries/decoder_mpegh`. | Build from `moneytoo/media` tag `1.11.1`; retain Fraunhofer `mpeghdec` r3.0.2. |
| `lib-exoplayer-release.aar` | `f55ad58cae1242d51036cf980a2332c50f620b50` | Exact binary is present in `moneytoo/Player` commit `c94f828f543733b5e8b14081ffa8b2e7fb0fbe89`. The corresponding `moneytoo/media` 1.8.0 source contains `DefaultRenderersFactory.setMapDV7ToHevc` and Dolby Vision Profile 7-to-HEVC mapping. | Build from `moneytoo/media` tag `1.11.1`; that source still contains `setMapDV7ToHevc`. |
| `lib-ui-release.aar` | `073f9b6be8e8cc2f95a6934dfff5c232f61451af` | Exact binary is present in `moneytoo/Player` commit `c94f828f543733b5e8b14081ffa8b2e7fb0fbe89`. The corresponding source `PlayerView` contains `hideControllerImmediately()` and `showProgress()`. | Build from `moneytoo/media` tag `1.11.1`; both custom UI methods remain present. |
| `lib-common-release.aar` | `698c8940b9487ead519d0b4391b457514b1f4e14` | Exact binary was added by NuvioMobile PR [#2747](https://github.com/NuvioMedia/NuvioMobile/pull/2747), built from `halibiram/media` branch `nuvio-mobile-exo-engine` at `87a95a878a2105c66f536f4ee5b78a594d0d3e5b`. | Port required Nuvio common changes onto `moneytoo/media` 1.11.1; do not copy the whole evolving fork. |
| `lib-extractor-release.aar` | `77f6cc09f13b291caf52b23ed3eb52dd111e93c8` | Exact binary was added by NuvioMobile PR [#2747](https://github.com/NuvioMedia/NuvioMobile/pull/2747), built from the same `halibiram/media` branch/commit. | Port required Nuvio extractor changes onto `moneytoo/media` 1.11.1, with regression tests. |

## 1.11.1 reference artifacts

The Just Player repository contains a 1.11.1 reference AAR set at commit `aa85148f6ccbfdf931fe207bb75ec77c478d8eb0`. These hashes are reference evidence, not replacements to copy blindly:

| Module | 1.11.1 reference Git blob SHA-1 | Decision |
|---|---|---|
| AV1 | `2663366d91bb30f949de210dd155cd6afe3de033` | Reference build for the upstream AV1 module |
| MPEG-H | `f35fd098b324bb27af3a47de26f2111968770d52` | Reference build for the upstream MPEG-H module |
| ExoPlayer | `47f1f4c754b666c1facec5da458381e9fb14bb6a` | Reference build for the custom Dolby Vision-aware ExoPlayer |
| UI | `57e77a783fffaf3e1b4ee91bc5f4513b92e51be5` | Reference build for the custom PlayerView APIs |
| FFmpeg | `1dc7a67e84e38876fa358b2786b1a7641886bc1f` | Stock/reference only; it does not prove Nuvio downmix APIs are present |

The source base for these modules is the `moneytoo/media` tag `1.11.1`. Source inspection confirms:
- `DefaultRenderersFactory.setMapDV7ToHevc(boolean)` remains available.
- `PlayerView.hideControllerImmediately()` and `PlayerView.showProgress()` remain available.
- The AV1 module requires dav1d and Google cpu_features; its README says NDK r27 was tested but the external source clones are not commit-pinned.
- The MPEG-H module requires Fraunhofer `mpeghdec` tag `r3.0.2`.
- The upstream FFmpeg module recommends FFmpeg `release/6.0`.
- The source tag uses Gradle 9.1.0, AGP 9.0.1, Kotlin 2.2.0, compileSdk 36 and minSdk 23. This is an isolated AAR-source build toolchain; it does not justify changing or downgrading the app's Gradle wrapper.
- The source build project names are `:lib-common`, `:lib-extractor`, `:lib-exoplayer`, `:lib-ui`, `:lib-decoder-av1`, `:lib-decoder-ffmpeg` and `:lib-decoder-mpegh`.

All seven replacement AARs must come from the same 1.11.1 source checkout.

## Nuvio common/extractor changes to audit and port

The following changes are in the Nuvio fork at `87a95a878a2105c66f536f4ee5b78a594d0d3e5b`, or in its ancestry, and are included in the common/extractor source tree used for PR #2747. Compare each against 1.11.1 before porting.

| Commit | Change | Porting note |
|---|---|---|
| `359711b60ff6` | MP4 moov-at-end: prefetch clustered out-of-band text, avoid range requests for empty tx3g cues, and bound catch-up reloads | Not present in Media3 1.11.1 `Mp4Extractor`. This is an active extractor behavior and must be ported with the sparse-file and mux-layout regression coverage. |
| `4a9018387011` | Reset EBML reader state after skipping unknown elements | Preserve parser-state recovery and regression test. |
| `dd06860ad12d` | Support zlib-compressed Matroska samples | Preserve decompressor bounds/error handling and tests. |
| `183a7716fab1` | Treat truncated/zero-padded Matroska tails as clean EOF | Merge with the later Cues-tail recovery patch; avoid duplicate logic. |
| `17048fca9713` | Follow nested Matroska SeekHead elements to locate Cues | Preserve bounded traversal and seek restoration. |
| `7511d1768269` | Read Matroska Tracks placed after Clusters | Media3 1.11.1 already contains `tracksContentPosition` logic and its release notes describe a Tracks-after-Clusters fix. Verify semantic equivalence; do not duplicate if tests prove it. |
| `361b06852b0a` | Ignore stale Matroska Dolby Vision config when color metadata is SDR | Preserve the SDR guard and profile/color regression cases if still absent upstream. |
| `ae4b8a838ee6` | Detect HLG from HEVC alternative-transfer SEI in Matroska | Preserve bounded SEI parsing and the sample-window limit. |
| `6b0e73a18320` | Detect DTS-HD MA and DTS:X in Matroska without blocking track startup | Preserve fallback MIME identification and malformed-input handling. |
| `1e456af938ad` | Support Blu-ray HDMV TrueHD and PGS elementary streams in MPEG-TS | Preserve TS payload reader behavior and end-of-input flushing. |
| `7fa921a80a37` | Support Blu-ray BDAV 192-byte M2TS streams and M2TS/MTS file types | Audit against Nuvio's app-side BDAV data source, which strips the four-byte packet prefix on its custom path; do not duplicate packet stripping. |
| `bdc085e0bc8a` | Recover seekable playback when Matroska Cues tail is truncated/zero-padded | Combine with the earlier truncated-tail patch and keep the tests distinct. |
| `87a95a878a21` | Guard DTS reader against malformed ExSS/UHD header frame sizes | Preserve size bounds and resynchronization behavior. |

### Optional NuvioEngine changes intentionally excluded

The same fork ancestry contains:
- `53088a249d02`: `ByteBufferDataReader` and zero-copy plumbing across common/data source/extractor paths.
- `4624a20283aa`: a larger extractor scratch buffer.
- `7bd5d185eb3e`: `NuvioEngineConfig`, which gates native allocation, zero-copy reads and scratch-buffer sizing.

The config defaults to stock heap allocation, stock byte-array reads and a 4 KB scratch buffer. Repository search found no app call sites for `NuvioEngineConfig`, `ByteBufferDataReader` or the NuvioEngine toggles. The later NuvioEngine native allocator/zero-copy path is not part of this app's current ExoPlayer AAR and requires additional app-side configuration. Do not import these optional changes as part of this migration. The 1.11.1 stock path preserves the app's active behavior.

The Nuvio fork's release notes remain at Media3 1.8.0 and it does not contain the later `Flags` or `StuckPlayerException` APIs. It must not be used wholesale as the 1.11.1 source base. The selected source base is `moneytoo/media` tag `1.11.1`; port only required behavior from the commits above.

## FFmpeg downmix source and required app contract

The current FFmpeg AAR's exact binary fingerprint is in NuvioTV commit `2da07543d93e8f2f27c72c5c980bd1613d41b6ca`, alongside the source module `ffmpeg-decoder-downmix`. Its source includes:
- `FfmpegAudioDecoder.java`
- `FfmpegAudioRenderer.java`
- `ffmpeg_jni.cc`
- `NOTICE.md`, preserving AndroidX Media3 Apache-2.0 attribution and Kodi GPL-2.0-or-later downmix provenance.

The Nuvio app calls these custom renderer methods:
- `setAudioOutputChannels(layoutName, channelCount)`
- `setDownmixNormalizationEnabled(enabled)`
- `setCenterMixLevelDb(db)`
- `isCenterMixActive()`

The app also supplies the renderer to its custom renderers factory and updates center-mix settings during playback. These methods are a required compatibility contract.

The source module's CMake build consumes prebuilt FFmpeg static libraries through `FFMPEG_SOURCE_DIR` and `FFMPEG_BUILD_DIR`. The exact FFmpeg source commit used to create the existing AAR is not recorded in the source commit or local build configuration. The 1.11.1 upstream Media3 README recommends FFmpeg 6.0; use a pinned 6.0 source revision as the initial reproducible candidate, but treat it as a new explicit build choice and validate codec coverage and downmix behavior before replacing the current AAR.

The current Nuvio enabled decoder set is:
`vorbis opus flac alac pcm_mulaw pcm_alaw mp3 amrnb amrwb aac ac3 eac3 dca mlp truehd`.

## Remaining reproducibility work

Source locations are identified for all seven modules. Remaining work:
1. Pin exact dav1d and cpu_features revisions, NDK, Meson, Ninja and NASM for AV1.
2. Keep MPEG-H on `mpeghdec` r3.0.2 and pin the NDK/CMake toolchain.
3. Pin FFmpeg source revision, enabled decoder list, NDK and CMake toolchain; port Nuvio's custom downmix Java/JNI code to the 1.11.1 FFmpeg module.
4. Port the active MP4 moov-at-end and still-missing Matroska/TS extractor changes; omit optional NuvioEngine features that the app does not enable.
5. Build all seven AARs in one isolated source checkout and generate a manifest containing source commits, patch commits, toolchain versions, native dependency revisions, Maven metadata, ABIs and SHA-256/Git blob hashes.

Do not replace any AAR or update the app's Media3 catalog until all seven artifacts have been produced and the compatibility contract passes.
