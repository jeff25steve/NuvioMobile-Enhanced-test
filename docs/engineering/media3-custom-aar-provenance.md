# Media3 custom AAR provenance and 1.11.1 source map

## Latest verified FFmpeg 9.1 qualification — 2026-12-16

The FFmpeg 9.1 candidate has now completed its CI qualification on PR head
[`eb34e5da2b2203ca8328158b6a61c57188e0f47c`](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/commit/eb34e5da2b2203ca8328158b6a61c57188e0f47c).
Recovery merged the candidate PR on 2026-12-16 after the exact-head checks below passed.

- **Source pins:** Media3 1.11.1 custom source commit
  `7286492527b8db7116f56abe836cba62002e3029`; FFmpeg 9.1 commit
  `6a99270c64693cc15df80e2fc8ce6b1628a954b5`.
- **Native build:** all four Android ABIs completed; the builder found, staged and
  verified all seven AARs, their API/ABI inventory, provenance and hashes.
- **Media3 tests:** 18,613 JUnit cases recorded, zero failures/errors and 328
  skipped in the retained native qualification reports.
- **CI app validation (not a committed runtime replacement):** the native
  workflow copied the three freshly generated decoder AARs into the ephemeral
  runner's `composeApp/libs`, verified their SHA-256 values against
  `build-result.json`, then built Full Debug and Play Store Debug. Both APKs
  passed ZIP alignment and the 64-bit ELF 16 KiB alignment checks; the verifier
  also checks ELF machine and load-segment structure for all packaged ABIs.
- **Production dependency adoption remains outstanding:** the merged PR did
  not change the checked-in `composeApp/libs/lib-decoder-*.aar` files. Their
  Git blob IDs are identical before and after the FFmpeg candidate merge:
  FFmpeg `75ec0a868a99b87d3ee3e1ccd4d191c3a49560e4`, AV1
  `4caa18a79339cf5b0e7560b2c8068cffda478f01`, and MPEG-H
  `e2b019207b80c838a4dbb73976d8120ff101d18f`. The app's normal
  `fileTree("libs")` dependency therefore still resolves those existing
  checked-in artifacts. The CI copy is temporary and does not update the
  branch. Do not describe FFmpeg 9.1 as the runtime decoder in the merged
  app until Engineering integrates the verified decoder AARs (or a pinned,
  deterministic build-time retrieval) and validates the ordinary app build.
- **Native AAR artifact:** [workflow run 49702955720](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/actions/runs/49702955720) uploaded
  `media3-1.11.1-custom-aar-family`, SHA-256
  `5039c3684ce54502f63a522e2487e59fd6b697e48fba0499905b209de25fe9a8`.
- **APK validation artifact:** the same run uploaded
  `media3-1.11.1-upgrade-apk-validation`, SHA-256
  `dfdd7c4f9c154de69e27d913f9175896243bb577068510a9d2a537bfb9e94220`.
- **Host regression:** 5,067 tests executed; 5,048 passed, 11 pre-existing
  baseline failures remained visible, and 8 were skipped. The baseline gate
  passed with zero new regressions. The underlying Gradle test task still
  reported its 11 known failures; they were not suppressed or removed.
- **Benchmark contract:** [run 49702955917](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/actions/runs/49702955917)
  passed. This validates benchmark tooling/contracts, not a physical-device
  performance measurement.
- **Full Debug workflow:** [run 49702955671](https://github.com/jeff25steve/NuvioMobile-Enhanced-test/actions/runs/49702955671)
  passed its exact-head build checks.

**Qualification boundary:** this proves the pinned native build, seven-AAR
artifact family, CI-only app validation and APK alignment. It does not prove
decoder audio quality, bit-perfect output, TrueHD/Opus/AAC playback behavior,
or performance on a physical phone. Those still require playback and
measurement on a real Android device.

The dated sections below are historical research and implementation notes.
Any earlier statements that the FFmpeg 9.1 build, seven-AAR generation or
APK integration had not been executed are superseded by the verified
qualification above. Earlier FFmpeg 6.1.7 references describe a superseded
candidate, not the current build.


**Updated:** 2026-12-04  
**Target:** AndroidX Media3 1.11.1 stable  
**Implementation branch:** `upgrade/media3-1.11.1-rebuild`

This record separates the exact binary currently in Nuvio, the source tree associated with that binary, and the 1.11.1 reference source/artifacts. A matching version label or similar AAR is not sufficient proof of an identical build.

## Critical source-ref distinction

The `moneytoo/media` repository has both:
- an official annotated **tag** named `1.11.1`, which points to upstream AndroidX Media3 and does **not** contain the Just Player DV7/UI modifications; and
- a custom **branch** also named `1.11.1`, pinned at commit `7286492527b8db7116f56abe836cba62002e3029`, which is nine commits ahead of the official tag and contains the custom source APIs represented by Nuvio's ExoPlayer/UI AARs.

Always use the exact custom branch commit `7286492527b8db7116f56abe836cba62002e3029`. Do not checkout the tag by the same name. The branch/tag name collision makes an unqualified `git checkout 1.11.1` unsafe.

The custom branch's nine commits over the official 1.11.1 tag are:
- `4a30f61123027bbfab6e596995cb789b2c58c7f4`: improve popup window location.
- `a548e47dcd454f1f2b74f23147b98f8ee7018a15`: hide title in minimal mode.
- `c9c6e839d3b8440d47fb1aaa979cd6bfa73e2ca5`: add horizontal padding to subtitle background.
- `92286c91a42460eaa7df3403f6743046e2ac2550`: add 1.75× playback speed.
- `e69080dbd6464094f822e1a7a7338bc23ef829c9`: controller progress bar.
- `af2c3375d2c0be88a905c0798735f286531e722a`: forced subtitle track control.
- `7e62fc90c5279efadec37b8a3eb87bbda737f568`: Dolby Vision Profile 7 to HEVC mapping.
- `aa6aeac030a57cff8d81b96dbd24ee99911ecb6c`: 16 KB alignment.
- `7286492527b8db7116f56abe836cba62002e3029`: generated source snapshot/build commit.

## Current seven-AAR set

Git blob SHA-1 values below are the compatibility-gate fingerprints from the verified 1.8.0 baseline.

| AAR | Current Git blob SHA-1 | Source provenance | 1.11.1 direction |
|---|---|---|---|
| `lib-decoder-av1-release.aar` | `4caa18a79339cf5b0e7560b2c8068cffda478f01` | Exact binary is present in `moneytoo/Player` commit `c94f828f543733b5e8b14081ffa8b2e7fb0fbe89`. Module source is `moneytoo/media` branch `1.8.0`. | Build from custom `moneytoo/media` branch commit `7286492527b8db7116f56abe836cba62002e3029`; pin dav1d and cpu_features commits and the NDK. |
| `lib-decoder-ffmpeg-release.aar` | `75ec0a868a99b87d3ee3e1ccd4d191c3a49560e4` | Exact binary and the patched Java/JNI source are in NuvioTV commit `2da07543d93e8f2f27c72c5c980bd1613d41b6ca`. Source module: `ffmpeg-decoder-downmix`. | Port the custom downmix renderer/decoder/JNI onto the custom 1.11.1 `decoder_ffmpeg` module. Do not substitute the stock FFmpeg AAR. |
| `lib-decoder-mpegh-release.aar` | `e2b019207b80c838a4dbb73976d8120ff101d18f` | Exact binary is present in `moneytoo/Player` commit `c94f828f543733b5e8b14081ffa8b2e7fb0fbe89`. Module source is `moneytoo/media` branch `1.8.0`. | Build from custom `moneytoo/media` branch commit `7286492527b8db7116f56abe836cba62002e3029`; retain Fraunhofer `mpeghdec` r3.0.2 and 16 KB alignment. |
| `lib-exoplayer-release.aar` | `f55ad58cae1242d51036cf980a2332c50f620b50` | Exact binary is present in `moneytoo/Player` commit `c94f828f543733b5e8b14081ffa8b2e7fb0fbe89`. Source lineage is the custom `moneytoo/media` branch `1.8.0`, not the upstream tag. | Build from custom `moneytoo/media` branch commit `7286492527b8db7116f56abe836cba62002e3029`; preserve DV7 mapping and renderer behavior. |
| `lib-ui-release.aar` | `073f9b6be8e8cc2f95a6934dfff5c232f61451af` | Exact binary is present in `moneytoo/Player` commit `c94f828f543733b5e8b14081ffa8b2e7fb0fbe89`. Source lineage is the custom `moneytoo/media` branch `1.8.0`, including minimal-mode/controller/subtitle UI changes. | Build from custom `moneytoo/media` branch commit `7286492527b8db7116f56abe836cba62002e3029`; preserve the custom PlayerView/controller APIs. |
| `lib-common-release.aar` | `698c8940b9487ead519d0b4391b457514b1f4e14` | Exact binary was added by NuvioMobile PR [#2747](https://github.com/NuvioMedia/NuvioMobile/pull/2747), built from `halibiram/media` branch `nuvio-mobile-exo-engine` at `87a95a878a2105c66f536f4ee5b78a594d0d3e5b`. | Port required Nuvio common changes onto the custom 1.11.1 source branch; do not copy the whole evolving fork. |
| `lib-extractor-release.aar` | `77f6cc09f13b291caf52b23ed3eb52dd111e93c8` | Exact binary was added by NuvioMobile PR [#2747](https://github.com/NuvioMedia/NuvioMobile/pull/2747), built from the same `halibiram/media` branch/commit and its ancestry. | Port required Nuvio extractor changes onto the custom 1.11.1 source branch, with regression tests. |

## 1.11.1 reference artifacts

The Just Player repository contains a 1.11.1 reference AAR set at commit `aa85148f6ccbfdf931fe207bb75ec77c478d8eb0`. These hashes are reference evidence, not replacements to copy blindly:

| Module | 1.11.1 reference Git blob SHA-1 | Decision |
|---|---|---|
| AV1 | `2663366d91bb30f949de210dd155cd6afe3de033` | Reference build for the upstream AV1 module |
| MPEG-H | `f35fd098b324bb27af3a47de26f2111968770d52` | Reference build for the upstream MPEG-H module |
| ExoPlayer | `47f1f4c754b666c1facec5da458381e9fb14bb6a` | Reference build for the custom Dolby Vision-aware ExoPlayer |
| UI | `57e77a783fffaf3e1b4ee91bc5f4513b92e51be5` | Reference build for the custom PlayerView/controller APIs |
| FFmpeg | `1dc7a67e84e38876fa358b2786b1a7641886bc1f` | Stock/reference only; it does not prove Nuvio downmix APIs are present |

The custom `moneytoo/media` branch at `7286492527b8db7116f56abe836cba62002e3029` is the source base for these reference artifacts. It contains:
- `DefaultRenderersFactory.setMapDV7ToHevc(boolean)` and the matching MediaCodec decoder-selection changes.
- Custom `PlayerView`/controller behavior and subtitle background rendering.
- Updated decoder CMake configuration for 16 KB alignment.
- AV1 source requiring dav1d and Google cpu_features; the README says NDK r27 was tested but the external source clones are not commit-pinned.
- MPEG-H source requiring Fraunhofer `mpeghdec` tag `r3.0.2`.
- The upstream FFmpeg module recommends FFmpeg `release/6.0`; the Just Player reference FFmpeg AAR is stock and is not the Nuvio downmix build.

The isolated Media3 source build now uses Gradle 9.6.1, AGP 9.1.1 and Kotlin 2.5.0, matching the official AndroidX Media3 1.12.0-rc01 source-tree build configuration, compileSdk 36 and minSdk 23. This is an isolated AAR-source build toolchain; it does not justify changing or downgrading the app's Gradle wrapper. The Just Player app commit uses NDK 29.0.14206865 and Gradle 9.7.1 for its app build.

The source build project names are `:lib-common`, `:lib-extractor`, `:lib-exoplayer`, `:lib-ui`, `:lib-decoder-av1`, `:lib-decoder-ffmpeg` and `:lib-decoder-mpegh`. The current Nuvio set does not include IAMF; do not add it as part of this migration.

## Nuvio common/extractor changes to audit and port

The following changes are in the Nuvio fork at `87a95a878a2105c66f536f4ee5b78a594d0d3e5b`, or in its ancestry, and are included in the common/extractor source tree used for PR #2747. Compare each against the custom 1.11.1 source branch before porting.

| Commit | Change | Porting note |
|---|---|---|
| `359711b60ff6` | MP4 moov-at-end: prefetch clustered out-of-band text, avoid range requests for empty tx3g cues, and bound catch-up reloads | Source patch authored at `tools/media3/patches/1.11.1/0001-mp4-out-of-band-text-prefetch.patch`, with 20 Media3 1.11.1-compatible mux-layout tests in `tools/media3/patches/1.11.1/Mp4MuxLayoutTest.java`. It preserves ITUT-T35 ordering and 1.11.1 seek/SEF/chapter state. It has not yet been applied with Git or compiled; the >2 GiB sparse-file test remains pending. |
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

The config defaults to stock heap allocation, stock byte-array reads and a 4 KB scratch buffer. Repository search found no app call sites for `NuvioEngineConfig`, `ByteBufferDataReader` or the NuvioEngine toggles. The later NuvioEngine native allocator/zero-copy path is not part of this app's current ExoPlayer AAR and requires additional app-side configuration. Do not import these optional changes as part of this migration.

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

The source module's CMake build consumes prebuilt FFmpeg static libraries through `FFMPEG_SOURCE_DIR` and `FFMPEG_BUILD_DIR`. The exact FFmpeg source commit used to create the existing AAR is not recorded in the source commit or local build configuration. The updated candidate build pins FFmpeg release tag `n6.1.7` at commit `64f08760e20e4b48b5278f1cc1f8829f3c198f5c` (6.1.7). This is still a new reproducible candidate choice, not recovered provenance from the old AAR. This is a new explicit reproducible build choice, not recovered provenance. The native builder checks both the exact commit and the release file before compiling; codec coverage and downmix behavior must still be validated before replacing the current AAR.

The current Nuvio enabled decoder set is:
`vorbis opus flac alac pcm_mulaw pcm_alaw mp3 amrnb amrwb aac ac3 eac3 dca mlp truehd`.

The app's required FFmpeg renderer contract includes `setAudioOutputChannels`, `setDownmixNormalizationEnabled`, `setCenterMixLevelDb`, `isCenterMixActive` and `isAudioPathActive`. All five methods are included in the 1.11.1 port and the AAR build script inspects them with `javap` before staging the artifact.

## 1.11.1 extractor patch status

A source-level patch is now authored at `tools/media3/patches/1.11.1/0001-mp4-out-of-band-text-prefetch.patch`. It merges Nuvio's bounded out-of-band tx3g prefetch behavior into the pinned 1.11.1 `Mp4Extractor` while retaining the target branch's ITUT-T35-before-video ordering, SEF reset logic and chapter state. The matching `Mp4MuxLayoutTest.java` contains 20 tests covering 32-bit/64-bit mdat/moov layouts, interleaved tracks, chunk offsets, multiple mdat atoms, QuickTime/compatible brands, edit lists, clustered tx3g runs, the 32-run boundary and empty tx3g cues. The test was adapted to the one-argument 1.11.1 Sniffer API; newer compressed-moov behavior was excluded rather than imported from a later source revision.


A second small port is authored at `tools/media3/patches/1.11.1/0002-ebml-reader-unknown-element-reset.patch`, from Nuvio commit `4a9018387011df21504fafa384a0a9218038f6e4`. It resets `elementContentSize` and `elementId` after skipping an unknown EBML element and adds two regression cases for top-level and nested unknown elements. The patch intentionally excludes an unrelated `Assertions.checkStateNotNull` change present in the newer fork snapshot, keeping the 1.11.1 Guava assertion API intact. Both patches are wired into `tools/media3/apply-patches.sh`; static source-patch checks are authored but not yet run in a real checkout.


A third source port is authored at `tools/media3/patches/1.11.1/0003-matroska-zlib-content-compression.patch`, from Nuvio commit `dd06860ad12deeabbe097884d4ab01e00c27d126`. It adds `ContentCompAlgo=0` zlib support while preserving header stripping and rejecting encryption combined with zlib. The reusable inflater is hardened with 64 MiB compressed and decompressed sample limits, truncated-stream/dictionary/trailing-byte/no-progress rejection, and empty-output support. Ten tests cover direct decompression and extractor integration. These files are authored but have not yet been compiled or run.


A fourth port is authored at `tools/media3/patches/1.11.1/0004-matroska-truncated-tail-recovery.patch`, from Nuvio commit `183a7716fab13ff549534ef8a029c17a845a6284`. It adds EOF-aware EBML resynchronization, resets invalid varint state, and flushes pending sample metadata at a truncated tail. The fork's broad 8 MiB / 2% heuristic was replaced with a conservative 64 KiB zero-padding/EOF check; only the precise zero-varint and lacing-size errors are eligible for recovery. Six regression tests cover the tail and resynchronization cases. These patches are authored but not yet compiled or executed.


A fifth port is authored at `tools/media3/patches/1.11.1/0005-matroska-nested-seekhead.patch`, from Nuvio commit `17048fca9713bb7d70a85c76b0550cad7bc4b337`. It extends the 1.11.1 per-track cue implementation with bounded nested SeekHead traversal (four hops), direct-Cues preference and backward/self-pointer guards. The integration fixture now includes the `CueTrack` element required by the 1.11.1 per-track cue parser. Six regression tests cover pointer choice, hop limits and nested index playback. These source patches remain uncompiled and unexecuted.


A sixth source port is authored at `tools/media3/patches/1.11.1/0006-matroska-stale-dolby-vision-config.patch`, from Nuvio commit `361b06852b0adfa95423fbf5e06c3fb8c40d88fe`. It ignores Dolby Vision private data only when Matroska color metadata is present and explicitly SDR; absent color metadata, PQ and HLG continue to identify valid Dolby Vision tracks. Four regression tests cover the stale-SDR case and the valid PQ/no-color cases. This port is source-reviewed but not yet compiled or run.


A seventh source port is authored at `tools/media3/patches/1.11.1/0007-matroska-hevc-hlg-sei-detection.patch`, from Nuvio commit `ae4b8a838ee6bbaf5fbb5348f5b27082a2b0a29e`. It detects HLG/PQ from HEVC alternative-transfer SEI payload type 147 when container and SPS VUI metadata do not already declare HDR. The detector peeks at no more than eight initial samples, does not consume media bytes, and is skipped for encrypted, zlib-compressed or header-stripped samples. The parser is bounded and malformed SEI data is treated as absent metadata. Ten tests cover parser bounds, metadata precedence and Matroska integration. This is source-authored, not yet compiled or run.


An eighth port is authored at `tools/media3/patches/1.11.1/0008-matroska-tracks-after-clusters.patch`, from Nuvio commit `7511d17682690c3373f824be5fec0247a0d747a2`. It hardens the 1.11.1 Tracks-after-Clusters seek path: only detour when the Tracks index is after the current Cluster, limit the detour to one attempt, and return to the original Cluster if the index points at the wrong element. Six tests include a complete Tracks/Cues-after-Clusters fixture adapted to the 1.11.1 per-track cue format. This remains source-authored, not compiled or run.


A ninth port is authored at `tools/media3/patches/1.11.1/0009-dts-uhd-detection-bounded-header-peek.patch`, adapting Nuvio commit `6b0e73a18320e7139f3591b7234be75f73ad2692` to the 1.11.1 DTS parser. The 1.11.1 baseline already has first-sample DTS-HD refinement, so the port does not copy the older early 8 MiB scan. It adds DTS-UHD Profile 2 (DTS:X) sync-word identification using the canonical `AUDIO_DTS_UHD_P2` MIME type and replaces full-sample allocation with a maximum 4 KiB DTS-HD header peek. Eleven tests include a 2 MiB sample proving the parser peeks only a bounded prefix and a truncated-core-header case proving partial EOF does not abort extraction. This is source-authored, not compiled or run.

A tenth port is authored at `tools/media3/patches/1.11.1/0010-hdmv-pgs-truehd-streams.patch`, adapting Nuvio commit `1e456af938adf27917881328afccda68349aa6db`. It registers Blu-ray HDMV stream types `0x83` (TrueHD) and `0x90` (PGS), reassembles PGS display sets across PES packets, skips interleaved AC-3 core frames, parses TrueHD major-sync channel/rate metadata, rechunks 16 access units, and flushes the final partial chunk using Media3 1.11.1's `endOfInputReached()` callback. The older boolean `packetFinished` API is not copied. Three PGS and three TrueHD tests cover the reader contracts. These sources/tests are authored but not compiled or run.

The BDAV 192-byte M2TS port is now authored in `0011-bdav-m2ts-192-byte-packet-stride.patch`, based on Nuvio commit `7fa921a80a37e72ffb427019ff0632141b461fc0`. It rebases the duration and binary-seeker changes onto the pinned 1.11.1 APIs, carries the 192-byte stride through sync scanning/PCR reads/seek positions, recognizes `.m2ts` and `.mts`, and maps HDMV program registration so `0x86` is DTS-HD MA rather than SCTE-35. Five integration tests cover sniff, no-sniff, partial reads, false sync bytes in arrival headers, duration/seek-map and seek behavior; FileTypes adds one extension test. These source patches/tests are authored but not compiled or run.

`tools/media3/apply-patches.sh` verifies the exact custom source commit, checks the patch before applying it, installs the regression source without overwriting divergent files, and runs `git diff --check`. A JavaScript text-level hunk application against the exact pinned `Mp4Extractor.java` source succeeded and static contract checks passed. This is not a real `git apply --check`, Gradle compile, host-test run or playback validation. Those remain pending and no build was started.

## Native license and ELF requirements

The AV1 AAR must include both pinned native dependency licenses: dav1d's BSD-style COPYING text as `assets/LICENSE-DAV1D.txt`, and Google's cpu_features Apache-2.0 LICENSE as `assets/LICENSE-CPU_FEATURES.txt`. The build script copies these files from the exact pinned source checkouts and verifies that the generated AAR contains both assets.

The MPEG-H decoder source is pinned to Fraunhofer-IIS/mpeghdec commit `335a2587fed4d769f8a21ae8816afd0aaa226b4f` (r3.0.2). Its `LICENSE.txt` must be included in the rebuilt MPEG-H AAR as `assets/LICENSE-FRAUNHOFER-MPEGH.txt`. The licence requires the complete text to accompany binary redistribution and explicitly grants no patent licence. A patent licence for commercial products/services must be obtained from the relevant patent owners or Via LA; the AAR build does not imply patent clearance.

The FFmpeg AAR must include the AndroidX/FFmpeg notice, the Nuvio/Kodi downmix GPL notice, the GPL-3.0 text and the FFmpeg LGPL-2.1 text. The AV1 and FFmpeg JNI targets receive explicit 16 KiB linker alignment; the MPEG-H target already has its corresponding linker option. The build pipeline checks every packaged JNI ELF LOAD segment with the pinned NDK `llvm-readelf` and rejects any alignment below 16384 bytes.


## Stable-line common-layer backports and native retry hardening

The build remains pinned to the custom Media3 1.11.1 source commit. Two common-layer changes from the AndroidX Media3 1.12.0-beta01 release notes are selectively backported as source patches only; no 1.12.0 beta/RC checkout, dependency, AAR or version metadata is used:

- `0014-art-large-object-buffer-segment.patch` changes `C.DEFAULT_BUFFER_SEGMENT_SIZE` from 65,536 to 65,520 bytes. The 16-byte allowance accounts for ART's byte-array header/alignment so the full allocation fits a 64 KiB span, which is an exact multiple of 4 KiB and 16 KiB pages. The accompanying `BufferSegmentSizeTest.java` checks both page-size divisibility conditions.
- `0015-truehd-mlpa-codec-string.patch` maps codec strings beginning with `mlpa` to `MimeTypes.AUDIO_TRUEHD`. This is important for MP4/HLS chunkless track preparation, where the TrueHD MIME type must be identified before samples are parsed. The accompanying `TrueHdCodecMimeTypeTest.java` covers the mapping.

The expanded patch applier is versioned as v23 and preflights all 23 manifest entries, including nine targeted source backports and the isolated toolchain patch, with source guards and regression-test fixtures. The 23-patch inventory is recorded in the manifest. All changes remain authored but have not yet passed a real `git apply --check`, AndroidX module compilation or extractor/player host-test run.

- `0016-id3-sniff-peek-buffer-hardening.patch` ports AndroidX commit `545659dc42c8f58e0885a3bb96010b4315ebce38` for issue [#3502](https://github.com/androidx/media/issues/3502). The exact eight affected source/test files in the custom 1.11.1 commit were verified byte-for-byte identical to the official 1.11.1 tag before the upstream diff was captured. The change makes `DefaultExtractorInput` grow peek storage in bounded increments, validates ID3 version/synchsafe size fields in `Id3Peeker`, skips allocating frame data for `NO_FRAMES_PREDICATE`, and routes ADTS/AC3/AC4 header skipping through that validated helper. The upstream tests for `DefaultExtractorInput`, `DefaultExtractorsFactory` and `Id3Peeker` are carried in the patch. A documented AndroidX reproduction starts from a 176-byte corrupt ID3-like file and requests around 222 MB of peek-buffer memory. Patch is authored but not yet applied or executed.

- `0017-mp4-aac-gapless-padding.patch` ports AndroidX commit `32194bff22f85fa9ec44f4cff0a7aea115a64b99` for issue [#3489](https://github.com/androidx/media/issues/3489), which was explicitly reproduced on Media3 1.11.1. FFmpeg's MP4 muxer writes both an `elst` edit and an abbreviated final AAC `stts` delta; Media3 1.11.1 used the edit duration and shortened table duration to derive padding, resulting in zero padding even though the AAC decoder emits a full 1,024-sample final frame. The fix checks that the preceding AAC sample durations agree, that at least three samples exist, that the final delta is positive and shorter than a full frame, and that the track timescale matches the audio sample rate. It restores the full decoded final-sample duration only for that guarded pattern. When the edit ends at the shortened sample within movie-timescale precision, it uses the sample-exact `stts` difference for padding; when the edit ends earlier, it preserves the additional edit trim. Synthetic tests cover coarse 1 kHz movie timescales, gaps, ambiguous two-sample tracks, longer final samples, non-AAC tracks, and small rounding differences. `BoxParser.java` at the pinned custom source commit was verified byte-for-byte identical to the official 1.11.1 tag before the upstream change was adapted. The dedicated test uses only APIs and synthetic box data, not post-1.11.1 test assets. The patch is authored but not yet applied or run.

The AV1 preparation script also fixes an interrupted-build recovery gap. Media3's pinned upstream `build_dav1d.sh` deletes `jni/nativelib` before rebuilding. Previously, a failed build could leave a partial directory without the wrapper's completion marker, causing every retry to fail as an unowned output. The wrapper now writes an external in-progress marker containing the exact dav1d commit before invoking the upstream script, allows that marker to authorize cleanup of only the matching partial output, rejects symlinked output/marker paths, verifies all four `libdav1d.a` archives, then writes the final marker and removes the in-progress marker. Static contract assertions cover this ordering; the test has not yet been executed.


## Empty fragmented-MP4 track-run fix

Patch `0018-fmp4-empty-trun-guard.patch` ports AndroidX commit `38c92ff6e746669712ef06bbfdb7c5421f2004d0` for issue [#3471](https://github.com/androidx/media/issues/3471). The report reproduces on published Media3 1.11.1 artifacts. A `trun` with zero samples is legal ISO BMFF; the 1.11.1 parser counted only non-empty runs when allocating run tables but parsed every run in the second pass, causing an `ArrayIndexOutOfBoundsException`. The fix shares one sample-count helper between both passes and skips zero-sample runs during parsing. Upstream tests cover empty fragments ahead of later valid samples and an empty run before a non-empty run in the same fragment, validating unchanged output/data offsets. The two touched files at the exact custom source pin were verified byte-for-byte identical to official 1.11.1. The source patch is authored but has not been applied or run.

## Live ADTS mid-frame synchronization

Patch `0019-adts-midframe-synchronization.patch` ports AndroidX commit `dc2632fbb764af22609efad2cf7c3a7f4816e17e` for issue [#3464](https://github.com/androidx/media/issues/3464), reproduced on Media3 1.11.1. A live progressive HE-AAC stream can start mid-frame, where the payload contains a false ADTS sync word. The old extractor could lock the incorrect sample-rate/channel configuration and fail to recover on subsequent reconnects. The upstream fix finds four or more consistent ADTS headers, then skips partial data before the first valid frame on initial read and after seek. The new port is deliberately built against the exact post-#16 ID3-hardened source state: it keeps the shared `Id3Peeker` field, bounded/no-frame decode call, and validation, while adding the upstream synchronization. The new test suite covers false headers before real frames, reconnect/seek, inconsistent header chains and leading ID3. It relies on the existing `sample.adts` test asset and adds no binary fixture. The patch is authored but has not been applied or run.

## Legacy Matroska MuxingApp ID compatibility

Patch `0020-matroska-legacy-muxingapp-id.patch` ports AndroidX commit `006157d4203755e95895128f0011be3b4b458d8e` for issue [#3562](https://github.com/androidx/media/issues/3562). Older libmkv/HandBrake releases incorrectly encode the Matroska `MuxingApp` element using element ID `0x80`, which Media3 1.11.1 normally recognizes as `ChapterDisplay`. The latter is only valid inside `ChapterAtom`; interpreting the legacy ID outside that context causes parsing failure. The patch preserves ChapterDisplay within chapter parsing and skips the stray element elsewhere. The regression test mutates the pinned `sample.mkv` fixture in memory to turn its MuxingApp ID into `0x80` without changing the file size. It does not add a newer test binary.

## Deferred HLS FRAME-RATE fix (not shipped by this AAR set)

AndroidX issue [#3540](https://github.com/androidx/media/issues/3540) fixes playlists with non-positive `FRAME-RATE`. It is intentionally excluded from this branch's applied source patches. The current Android app explicitly consumes the Maven alias `libs.androidx.media3.exoplayer.hls` in `composeApp/build.gradle.kts`, whereas the custom AAR family only produces seven modules and no `lib-exoplayer-hls-release.aar`. Updating the HLS parser in the source checkout alone would therefore not update the HLS implementation the app uses. A future HLS fix must build and validate a custom HLS AAR and update the app's Maven dependency in the same separately reviewed integration.

## Reproducible build pipeline status

The authored `tools/media3/build-aar-family.sh`:
- verifies the exact Media3 source commit and isolated Gradle/AGP/Kotlin/SDK/NDK/CMake/Meson/Ninja/NASM/Python versions;
- inventories the seven current AARs and preserves their baseline ABI sets;
- applies the 23 reviewed source/build patches and pins dav1d, cpu_features and mpeghdec by commit;
- builds the FFmpeg native libraries from the explicit 6.1.7 candidate pin and runs the focused Media3 host-test tasks plus the downmix-math host test;
- builds all seven AARs from one source checkout and verifies custom APIs, decoder ABIs, license assets and 16 KiB ELF alignment;
- writes checksums and a build-result manifest into a temporary staging directory, then promotes that directory atomically only after every check passes. It never writes to `composeApp/libs`.

This pipeline and the provenance negative-fixture tests are authored but have not been executed. No clean Media3 checkout has yet received the patch set, and no native build, Gradle task, CI run or device test has been run.

## Remaining reproducibility work

Source locations and native pins are identified for all seven modules. Remaining work:
1. Execute the provenance/negative-fixture tests and validate the 23-patch inventory.
2. Apply the patches to a clean checkout of the exact custom Media3 source commit; run `git apply --check` and `git diff --check`.
3. Run focused common/extractor/decoder host tests, the downmix math test, and the full native/Gradle AAR build in an authorized environment.
4. Inspect the seven built AARs, verify license assets, ABI preservation, custom API signatures and 16 KiB ELF alignment, then review the generated build-result manifest.
5. Only after that, integrate all seven AARs atomically into the app branch, update the version catalog and compatibility gate, and run app compilation/playback validation.

Do not replace any AAR or update the app's Media3 catalog until all seven artifacts have been produced and the compatibility contract passes.

## December 4, 2026 — current Media3 source audit and maintenance updates

The artifact/source baseline remains the exact custom Media3 1.11.1 commit stated above. Official AndroidX release information still lists 1.11.1 as the stable release and 1.12.0-rc01 as the release candidate. We use the RC source only for narrowly selected fixes and for matching its isolated build toolchain; no 1.12.0 Maven artifact, source checkout or AAR is introduced.

The native pin refresh is dav1d 1.5.5 (`6c7bee685677fd997a431302be4fea8ea4017606`) and FFmpeg 6.1.7 (`n6.1.7`, `64f08760e20e4b48b5278f1cc1f8829f3c198f5c`). FFmpeg remains in the same major ABI line as the previous 6.0.2 candidate (libavcodec 60 and libavutil 58; libswresample major 4), but this still requires a native build, archive-symbol inspection and playback test before replacing any existing AAR. The preparation report records the dav1d version and exact commit. MPEG-H remains pinned at r3.0.2 (`335a2587...`); r4.0.1 is not adopted because the API/ABI changes have not been ported and tested through this JNI implementation.

The current ordered patch inventory is 23 entries, with patcher version v23. The 9 source backports are 0014–0020 plus the ExoPlayer fixes 0022 and 0023; patch 0021 separately aligns only the isolated source-build wrapper/plugin to Gradle 9.6.1 and AGP 9.1.1 (Kotlin is aligned to 2.5.0). The app's root wrapper and app dependencies remain untouched.

Patch 0022 applies AndroidX's terminal-loading-state correction for [issue #3467](https://github.com/androidx/media/issues/3467), clearing continued loading on STATE_IDLE/STATE_ENDED and preventing a late MediaPeriod callback from restoring isLoading=true. Its regression test checks the late callback and a subsequent seek back into content. Patch 0023 applies the [issue #3512](https://github.com/androidx/media/issues/3512) fix: a seek ignored while an ad is playing returns before analytics notification and pending-operation acknowledgement, preventing stale masked PlaybackInfo from freezing getCurrentPosition when another operation is pending.

The custom FFmpeg JNI source was hardened in the same audit: padded extradata now uses zero-initialized AV_INPUT_BUFFER_PADDING_SIZE allocation; JNI copy exceptions are checked; requested output-layout strings are checked for allocation failure; AVChannelLayout cache copies are transactional and partial copies are freed; and error formatting no longer allocates on the failure path. Static source checks were added to the patch applier for these invariants.

Not every newer upstream release-note item is applicable. AndroidX issue [#3546](https://github.com/androidx/media/issues/3546) removes a 1.5-second position-extrapolation cap while sleeping for audio offload, but the exact pinned 1.11.1 PlaybackInfo method has no such cap, so the change is not needed in this baseline. The async MediaCodec-error wake-up change and the encrypted supplemental-data / FLAG_OMIT_SAMPLE_DATA contract update require wider renderer/stream changes and are held for a separate, tested port. HLS issue #3540 remains deferred because the app consumes the Maven HLS artifact and the seven custom AARs do not include an HLS module.

The current source review covered the critical code paths in common, extractors, ExoPlayer, UI, AV1, FFmpeg JNI/downmix and MPEG-H build integration. It is not a literal line-by-line proof of every file in the Media3 repository, and no patch has yet been applied to a fresh checkout. No shell contract test, validator, Gradle task, native build, AAR build, CI workflow or device playback test has been executed in this session. The branch is not merge-ready until those checks are run and the seven AARs are inspected.

## FFmpeg 9.1 decoder maintenance review — 2026-12-15

The FFmpeg 6.1.7 candidate described in the earlier sections is superseded for the next coordinated custom-AAR build by a new immutable FFmpeg `release/9.1` source pin: `6a99270c64693cc15df80e2fc8ce6b1628a954b5`. This is a new candidate source pin, not recovered provenance for the currently shipped FFmpeg AAR.

FFmpeg 9.1 uses libavcodec 63, libavutil 61 and libswresample 7. The ABI-major changes require a complete four-ABI native rebuild and custom Media3 JNI/AAR recompilation before any artifacts can be replaced. Media3 itself remains on the existing stable 1.11.1 custom source commit; the seven-AAR atomic build/replacement policy is unchanged.

The FFmpeg source patch series includes upstream commit `1183e23bb98cf8e89a4bad8804e8179a3edf3221` for TrueHD final-sample double trimming, with its `fate-truehd-matroska-tail` reference, and `ee30cfa7f73c03cfa822107f678e65182948093f` for delayed-frame channel-count correctness. The upstream delayed-frame fix did not include a dedicated FATE test, so changing-layout stream coverage remains an open release requirement. The DCA/XLL Rice-code bounds check is already present in the 9.1 source. Experimental DTS:X height-channel output and the MLP/TrueHD rewrite remain excluded.

The Nuvio JNI overlay continues to take sample format, sample rate and channel layout from the current decoded frame. It now caches the sample format/rate used by the active resampler instead of comparing those frame properties with potentially stale decoder-context fields. It continues to use the same sample rate on both sides of the resampler and retains the existing downmix controls only on an actual downmix path.

The 9.1 source pin, patch applier, Android native builder, manifest validation, source-validation workflow and provenance generation are authored in the maintenance branch. Native FATE, NDK compilation, JNI/Gradle compilation, seven-AAR generation and device playback have not been executed. The 9.1 Media3/JNI integration is therefore not yet proven, and no existing AAR should be replaced until every release gate passes.
