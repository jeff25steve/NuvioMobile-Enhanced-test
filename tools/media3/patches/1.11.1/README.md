# Media3 1.11.1 source patches

These patches are applied only to the pinned custom source checkout:

- Repository: `https://github.com/moneytoo/media.git`
- Custom branch: `1.11.1`
- Exact commit: `7286492527b8db7116f56abe836cba62002e3029`

The branch and official tag share the name `1.11.1`. The official tag does not contain the Just Player DV7/UI modifications required by Nuvio. Never use the ambiguous tag/branch name; use the exact commit SHA.

## 0001 — MP4 out-of-band text prefetch

Source origin: Nuvio fork commit `359711b60ff628b0d6c1076c070ee2087ecb2329`.

The patch ports the bounded moov-at-end tx3g prefetch behavior to the Media3 1.11.1 extractor while preserving the target branch's:
- ITUT-T35 metadata-before-video ordering
- SEF parsing and seek reset behavior
- chapter-track state resets
- current Media3 read-ahead and sample-table behavior

The prefetch policy is bounded by per-sample, total-byte, sample-slot and run-count limits. It refuses to allocate a per-sample cache row for text tracks exceeding 4,096 samples; this avoids a large reference-array allocation even when actual cue payload bytes are small. It caches text samples before playback, avoids seeking away from interleaved audio/video while cached text is emitted, and clears partial cache state when an interrupted prefetch is abandoned.

Regression coverage is in `Mp4MuxLayoutTest.java` (21 tests). It covers 32-bit and 64-bit mdat/moov layouts, interleaved and non-interleaved tracks, chunk offsets, multiple mdat atoms, QuickTime/compatible brands, edit lists, clustered out-of-band tx3g samples, the 32-run boundary, oversized subtitle sample tables, empty tx3g samples and bounded reload behavior.

Two tests from the newer source snapshot were deliberately not carried over: the two-argument HEIC Sniffer API and compressed-moov test. The pinned 1.11.1 Sniffer has a one-argument API and the target extractor does not implement the newer compressed-moov path. The HEIC test was adapted to assert that the 1.11.1 MP4 sniffer does not claim HEIC.

## Applying

Run:

```sh
tools/media3/apply-patches.sh /path/to/clean/moneytoo-media-checkout
```

The script verifies the exact source commit and Media3 version, preflights all 30 ordered source/build patches, including the test-only PreCacheHelper completion synchronization patch, installs the extractor/decoder regression fixtures and the FFmpeg downmix source files without overwriting divergent files, and runs `git diff --check`. It does not invoke Gradle, clone FFmpeg, or start a native build.

After the source patches are installed, run the separately authorized seven-AAR qualification build against the same pinned checkout. The orchestrator uses the pinned FFmpeg 9.1 native builder, rebuilds all seven AARs together, verifies their provenance and retains the output outside the application source tree:

```sh
sh tools/media3/build-aar-family.sh /path/to/patched/moneytoo-media-checkout
```

The orchestrator pins FFmpeg 9.1 to immutable `release/9.1` commit `6a99270c64693cc15df80e2fc8ce6b1628a954b5`, NDK `29.0.14206865`, minSdk 24 and the four Android ABIs. It builds the native decoder and all seven Media3 AARs from the same reviewed source set, then verifies AAR provenance and ELF alignment before retaining the artifacts.

## 0002 — EBML unknown-element state reset

Source origin: Nuvio fork commit `4a9018387011df21504fafa384a0a9218038f6e4`.

When an unknown EBML element is skipped, the reader now resets both `elementContentSize` and `elementId` before reading the next element. This prevents stale state from leaking into the next EBML element. The patch deliberately excludes an unrelated `Assertions.checkStateNotNull` API change from the newer fork snapshot so it remains compatible with the pinned Media3 1.11.1 source.

Two focused `DefaultEbmlReaderTest` cases cover an unknown top-level element followed by a valid element and an unknown child inside a master element followed by a valid child.

## 0003 — Matroska zlib content compression

Source origin: Nuvio fork commit `dd06860ad12deeabbe097884d4ab01e00c27d126`.

The extractor patch supports Matroska `ContentCompAlgo=0` zlib samples, including the Matroska default when a `ContentCompression` element is present without an explicit algorithm. Existing header stripping (`ContentCompAlgo=3`) remains supported. The extractor rejects a track that combines encryption with zlib compression and routes decompressed bytes through the existing subtitle/sample output paths.

The reusable inflater is copied from `MatroskaZlibSampleDecompressor.java`, with additional defensive limits:
- 64 MiB maximum compressed sample input
- 4 MiB maximum decompressed output per sample
- reject truncated streams, preset dictionaries, trailing bytes and no-progress inflater states
- allow a valid zlib stream that decompresses to an empty sample
- reuse the inflater and buffers between samples

Ten tests cover zlib payload restoration, inflater reuse/growth, malformed data, empty output, output-size limits, truncated streams, trailing bytes, invalid ranges, explicit zlib algorithm selection and the Matroska default algorithm.

The patch is applied by `tools/media3/apply-patches.sh`; the decompressor and test source are copied only when absent or byte-identical. No Gradle task is invoked by the patch applier.

## 0004 — Conservative Matroska truncated-tail recovery

Source origin: Nuvio fork commit `183a7716fab13ff549534ef8a029c17a845a6284`.

This patch adds EOF-aware EBML resynchronization, resets `VarintReader` state after invalid input, and flushes pending Matroska sample metadata when a stream ends after its seek map. It preserves parser failures before the seek map and only classifies the two known tail-related errors (zero-byte invalid varint and EBML lacing size out of range) as recoverable.

The upstream fork's broad 8 MiB / 2% file-tail heuristic was tightened: recovery now requires the remaining tail to be no more than 64 KiB and all remaining bytes to be zero padding or EOF. The invalid-varint diagnostic includes the offending byte (`0x00`) so unrelated malformed values are not swallowed. EOF during the bounded peek scan is handled without advancing the extractor's read position.

Six regression tests cover zero-byte varints with and without end-of-input permission, zero-padding resynchronization, truncated cluster tails, and zero-padded tails after the seek map.

## 0005 — Nested Matroska SeekHead traversal

Source origin: Nuvio fork commit `17048fca9713bb7d70a85c76b0550cad7bc4b337`.

The 1.11.1 extractor already has its newer per-track cue map and direct Cues/Tracks seeking. This port retains that implementation and adds bounded traversal when a SeekHead points to another SeekHead rather than directly to Cues:
- prefer a direct Cues pointer when available
- follow at most four nested SeekHead hops
- ignore backward/self/cyclic pointers and avoid repeating the pending position
- preserve the original cluster read position while traversing indexes
- fall back to an unseekable map if no valid Cues index can be found

The integration fixture was adapted for 1.11.1's per-track cue model by including the required `CueTrack` entry (track 1) alongside `CueClusterPosition`. Six tests cover direct-Cues preference, missing pointers, hop limits, backward-pointer handling and a complete nested-SeekHead-to-Cues playback/seek-map path.

## 0006 — Ignore stale Matroska Dolby Vision metadata on SDR tracks

Source origin: Nuvio fork commit `361b06852b0adfa95423fbf5e06c3fb8c40d88fe`.

Some Matroska tracks carry Dolby Vision codec private data even though their container color metadata explicitly identifies SDR. The extractor now ignores that stale Dolby Vision configuration only when color metadata is present and its transfer characteristic is SDR. It retains Dolby Vision identification when color metadata is absent, PQ/ST 2084 or HLG, preserving valid HDR/DV tracks.

Four tests cover the guard predicate, stale SDR configuration retaining HEVC MIME, valid PQ Dolby Vision configuration, and Dolby Vision configuration without container color metadata.

## 0007 — Detect HLG from HEVC alternative-transfer SEI

Source origin: Nuvio fork commit `ae4b8a838ee6bbaf5fbb5348f5b27082a2b0a29e`.

Some SDR-compatible HLG HEVC encodes signal the preferred transfer through the H.265 `alternative_transfer_characteristics` SEI (payload type 147) rather than reliable Matroska or SPS VUI color metadata. The extractor now checks up to eight initial HEVC samples, only when neither container nor SPS metadata already declares HDR, and only for unencrypted, uncompressed, non-header-stripped samples. It peeks without consuming sample bytes and publishes an updated track format only when the SEI maps to PQ or HLG.

The parser is bounded to 64 KiB SEI NAL units, handles emulation-prevention bytes, rejects malformed/truncated payloads without changing playback position, and safely handles absent initialization data. Ten tests cover SEI parsing, NAL length fields, sample bounds, format precedence and an end-to-end Matroska HLG format update.

## Superseded — Tracks after Clusters (not applied)

The pinned Media3 1.11.1 source already contains the upstream fix for [issue #3377](https://github.com/androidx/media/issues/3377), commit [eb2965ce](https://github.com/androidx/media/commit/eb2965ce41951e8f8437fba7a4dfc318585eb08a). The additional Nuvio detour duplicated that behavior and regressed the existing `sample_last_cluster.mkv` seek-map tests, so it has been removed from the ordered patch series. `MatroskaTracksAfterClustersTest` now exercises the pinned upstream behavior directly rather than testing a second detour implementation.

## 0009 — Detect DTS-UHD Profile 2 and bound DTS-HD header peeking

Source origin: Nuvio fork commit `6b0e73a18320e7139f3591b7234be75f73ad2692`, adapted to the newer 1.11.1 DTS parser.

Media3 1.11.1 already refines Matroska DTS tracks from the first sample and recognizes DTS-HD. The remaining gap was DTS-UHD Profile 2 (DTS:X): the 1.8.0 Nuvio branch used its custom `AUDIO_DTS_X` name, while 1.11.1 provides the canonical `AUDIO_DTS_UHD_P2` MIME type. This port recognizes the UHD sync and non-sync words and uses that canonical MIME type.

It also removes the 1.11.1 helper's full-sample `ParsableByteArray(sampleSize)` allocation. DTS-HD parsing now peeks only the core header and bounded extension-substream header (maximum 4 KiB), resets the peek position, and falls back to DTS-HD if optional extension metadata is malformed. Eleven tests cover DTS core, DTS-HD, DTS-UHD sync/non-sync, Matroska integration, bounded peeking on a 2 MiB sample, and a truncated core header that must preserve the provisional DTS format without advancing the read position. The bounded peek helper treats partial EOF as an inconclusive header rather than allowing `EOFException` to abort extractor playback.

## 0010 — Support Blu-ray HDMV PGS and TrueHD elementary streams

Source origin: Nuvio fork commit `1e456af938adf27917881328afccda68349aa6db`.

Media3's MPEG-TS payload factory did not route Blu-ray HDMV stream types `0x83` (Dolby TrueHD) or `0x90` (Presentation Graphics Stream). The port registers dedicated elementary-stream readers for both types.

The PGS reader reassembles segments split across PES packets and emits one sample per complete display set, timestamped from its presentation-composition segment. Orphan segments and incomplete display sets are discarded at end-of-input.

The TrueHD reader skips interleaved AC-3 core packets, waits for a major sync frame before publishing the TrueHD format, derives sample rate/channel count from the major-sync header, and groups access units into Media3's required 16-unit rechunked samples. It flushes a final partial chunk through the 1.11.1 `ElementaryStreamReader.endOfInputReached()` lifecycle. This deliberately uses the current no-argument `packetFinished()` API; it does not carry forward the older fork's `packetFinished(boolean)` signature.

Three PGS tests cover PES-split segment reassembly, presentation timestamps, orphan data, incomplete display sets and EOF cleanup. Three TrueHD tests cover major-sync format parsing, AC-3 interleave skipping, 16-unit rechunking, final partial-chunk flush and seek resynchronization.

## 0011 — Support Blu-ray BDAV 192-byte M2TS packet cadence

Source origin: Nuvio fork commit `7fa921a80a37e72ffb427019ff0632141b461fc0`.

The patch carries 192-byte packet stride (4-byte arrival timestamp plus the 188-byte MPEG-TS packet) through sniffing, no-sniff detection, TS buffer advancement, PCR duration scans, binary seeking and sync-byte validation. It also recognizes `.m2ts` and `.mts` URI extensions and maps HDMV program registration descriptors so stream type `0x86` is interpreted as DTS-HD MA rather than SCTE-35.

The no-sniff path now buffers up to five 192-byte slots before deciding packet stride. This is important for partial network reads: without that buffer threshold, a short first read could leave the extractor using the 188-byte default and mistake a `0x47` byte in the four-byte arrival-timestamp header for the TS sync byte. The regression fixture enables `FakeExtractorInput.setSimulatePartialReads(true)` and verifies full track extraction without calling `sniff()`.

Five integration tests cover 188/192-byte sniffing, false sync bytes in arrival headers, no-sniff extraction, partial reads, PCR duration/seek-map calculation and seeking. The common FileTypes test also covers both extensions. Source patch and tests are authored but not compiled or run.


## 0012 — Port Nuvio FFmpeg downmix to Media3 1.11.1

Source origin: NuvioTV commit `2da07543d93e8f2f27c72c5c980bd1613d41b6ca`, module `ffmpeg-decoder-downmix`.

This port restores the existing app-facing FFmpeg renderer controls while retaining the Media3 1.11.1 renderer constructors and its upstream float-output selection for ordinary (non-downmix) playback. The renderer exposes:

- `setAudioOutputChannels(layoutName, channelCount)`
- `setDownmixNormalizationEnabled(enabled)`
- `setCenterMixLevelDb(db)`
- `isCenterMixActive()`
- `isAudioPathActive()`

The decoder passes the requested channel layout and live center-mix/normalization settings to JNI. TrueHD reset recreates the native decoder context while preserving the requested output layout. The native port retains FFmpeg's `AVDownmixInfo` metadata and uses its linear center-mix scale with the user's dB offset. The pure center-mix math is factored into `downmix_math.h` and covered by a host C++ test; native decoding also rejects invalid direct buffers, checks capacity, bounds output allocations to 64 MiB, checks resampler errors and bounds user offsets.

The CMake patch aligns `ffmpegJNI` for 16 KiB ELF pages. The active seven-AAR qualification pipeline builds FFmpeg 9.1 from the immutable `release/9.1` source commit `6a99270c64693cc15df80e2fc8ce6b1628a954b5` (the pinned `RELEASE` file must read `9.1`) with NDK `29.0.14206865`, minSdk 24, and the decoder set `vorbis opus flac alac pcm_mulaw pcm_alaw mp3 amrnb amrwb aac ac3 eac3 dca mlp truehd` across `armeabi-v7a`, `arm64-v8a`, `x86` and `x86_64`. The current orchestrator is `tools/media3/build-aar-family.sh`; it rebuilds and verifies all seven Media3 AARs together against the FFmpeg 9.1 JNI headers before app integration. The older `build-ffmpeg-6.1.sh` helper is not used by this pipeline. FFmpeg LGPL-2.1 text is packaged in its AAR; the Nuvio downmix fixtures retain the separate GPL-3.0 notice and license assets.

Two Android API-contract tests guard the methods consumed by Nuvio. The separate host C++ test verifies the center-mix linear-scale/dB-offset math. The source fixtures and tests are authored; their compilation, native FATE coverage, seven-AAR integration and physical-device playback are separate qualification gates. Static source checks alone do not establish playback qualification.


## 0013 — Align AV1 JNI for 16 KiB memory pages

The pinned NDK is 29.0.14206865 and the final AAR pipeline verifies every JNI ELF LOAD segment has at least 16 KiB alignment. The MPEG-H CMake target already requests 16 KiB alignment and patch 0012 adds the same linker option to FFmpeg. The upstream AV1 CMake target did not explicitly request it.

This patch adds `-Wl,-z,max-page-size=16384` to `dav1dJNI`. It changes only ELF segment alignment; decoder behavior and ABI are unchanged. The final AAR pipeline checks the resulting shared object with the pinned NDK `llvm-readelf` rather than assuming that a successful link implies 16 KiB compatibility.



## 0014 — Use ART page-efficient buffer segments

Upstream source: the AndroidX Media3 1.12.0-beta01 Common Library release note, selectively backported without changing the target Media3 version or importing any beta dependencies.

The Media3 common buffer segment size changes from 65,536 bytes to 65,520 bytes. The additional 16 bytes account for ART's byte-array object header/alignment allowance, so the complete allocation fits within 64 KiB and does not round up an extra OS page in ART large-object space. The upstream release notes report lower sample-buffer memory use on both 4 KiB and 16 KiB page devices.

`BufferSegmentSizeTest.java` guards the exact value and verifies that the complete array allocation (segment plus 16 bytes) is divisible by both 4,096 and 16,384. This is a source-level performance backport; the app and all generated artifacts remain Media3 1.11.1.

## 0015 — Recognize the TrueHD `mlpa` codec string

Upstream source: the AndroidX Media3 1.12.0-beta01 Common Library release note, selectively backported to the pinned 1.11.1 source.

The common MIME-type parser now maps codec strings beginning with `mlpa` to `MimeTypes.AUDIO_TRUEHD`. Without this mapping, MP4/HLS chunkless track preparation can fail to identify TrueHD from its codec string before sample parsing. That can prevent the TrueHD renderer/decoder path from being selected early enough.

`TrueHdCodecMimeTypeTest.java` covers the `mlpa` mapping. The existing FFmpeg TrueHD decoder and HDMV TrueHD reader changes are unchanged; this patch only fixes common codec-string identification.

These are two narrowly scoped source backports from 1.12.0-beta01 release notes. The migration still checks out the exact custom Media3 1.11.1 source commit, keeps all 1.11.1 version metadata, and does not consume any 1.12.0 beta or RC artifact.



## 0016 — Prevent large upfront allocation while sniffing ID3-prefixed input

Upstream source: AndroidX Media3 commit `545659dc42c8f58e0885a3bb96010b4315ebce38`, which fixes [androidx/media issue #3502](https://github.com/androidx/media/issues/3502). All eight source/test files touched by this upstream fix were checked against both the custom `moneytoo/media` 1.11.1 commit and the official AndroidX 1.11.1 tag; their file blob SHAs matched before the patch was ported.

The defect occurs when a corrupt or non-media file begins with the ten-byte `ID3` signature/header but encodes a huge tag size. The old extractor path could grow `DefaultExtractorInput`'s peek buffer to the full declared size before reading the underlying input. AndroidX's issue reproducer was a 176-byte file that requested about 222 MB of peek-buffer allocation, creating a realistic `OutOfMemoryError` on devices with smaller app heaps.

The source fix is ported as a single reviewed patch and does four things:
- Grows the extractor peek buffer incrementally in scratch-sized chunks as bytes are actually read, instead of allocating the full caller-requested length up front.
- Validates the ID3v2 minor version and rejects synchsafe tag-size bytes with the high bit set.
- Advances over ID3 tags without allocating/decoding a tag byte array when `Id3Decoder.NO_FRAMES_PREDICATE` is used.
- Routes ADTS, AC-3 and AC-4 sniff-time ID3 skipping through the shared validated `Id3Peeker`.

The upstream regression tests are included for `DefaultExtractorInput`, `DefaultExtractorsFactory` and `Id3Peeker`, including a short corrupt-ID3 input case and invalid ID3 header cases. The source patch is authored; it has not yet been applied or compiled in the clean pinned checkout.




## 0017 — Recover AAC encoder padding from shortened final MP4 samples

Upstream source: AndroidX Media3 commit `32194bff22f85fa9ec44f4cff0a7aea115a64b99`, fixing [androidx/media issue #3489](https://github.com/androidx/media/issues/3489). The issue was reported on Media3 1.12.0-alpha01 and explicitly reproduced on 1.11.1 with FFmpeg-generated AAC MP4 files.

FFmpeg writes an `elst` edit list and can shorten the last `stts` entry to exclude encoder padding. The AAC decoder still outputs a complete 1,024-sample frame. Media3 1.11.1 derives gapless padding from the shortened sample-table duration minus the edit end; these values can be equal, producing zero padding and allowing the unused end of the last decoded AAC frame to play at every track/playlist join. FFmpeg's default 1,000 Hz movie timescale also means edit-list duration is quantized in milliseconds, while `stts` remains sample-exact.

This backport updates only `BoxParser.java`. It restores the full decoded duration of the final sample only when the file has a sufficiently long AAC track, matching preceding sample durations, a shortened positive final sample, and a sample-rate timescale. It derives padding from the precise `stts` duration when the edit end matches the shortened end within movie-timescale precision. The existing edit-list trim is still included when the edit deliberately ends earlier. Timestamp gaps, two-sample tracks, longer final samples, non-AAC tracks and small rounding differences are covered as non-false-positive cases.

`Mp4AacGaplessPaddingTest.java` adds eight synthetic regression tests against the pinned 1.11.1 APIs. It does not depend on test media assets introduced after 1.11.1. The source change is independent of the existing MP4 out-of-band text prefetch patch; it touches `BoxParser.java`, while the prefetch patch changes the extractor's sample-prefetch flow.



## 0018 — Skip empty track runs in fragmented MP4

Upstream source: AndroidX Media3 commit `38c92ff6e746669712ef06bbfdb7c5421f2004d0`, fixing [issue #3471](https://github.com/androidx/media/issues/3471), which was reported against unmodified Media3 1.11.1.

The ISO BMFF format permits a `trun` box with `sample_count=0`. In 1.11.1, `parseTruns()` counted only non-empty runs when allocating `TrackFragment` run tables, but the second pass parsed every `trun`. An empty first run therefore attempted to write index 0 into a zero-length run table, throwing `ArrayIndexOutOfBoundsException` and aborting playback before later non-empty fragments.

The fix centralizes `sample_count` reading and applies the same non-empty predicate in both sizing and parsing passes. The upstream tests cover an empty fragment before later valid fragments and an empty run before a non-empty run in the same fragment, including preservation of data offsets. Both affected source/test files in the exact custom Media3 1.11.1 pin were verified byte-for-byte identical to the official AndroidX 1.11.1 tag before porting.



## 0019 — Synchronize live ADTS streams after mid-frame reconnects

Upstream source: AndroidX Media3 commit `dc2632fbb764af22609efad2cf7c3a7f4816e17e`, fixing [issue #3464](https://github.com/androidx/media/issues/3464), reproduced on Media3 1.11.1 with progressive HE-AAC ADTS live streams.

A live connection can start part-way through an ADTS frame. Payload bytes in that partial frame may contain a false sync word whose declared frame length points beyond the current 2 KiB read packet. With no earlier frame to compare, 1.11.1's `AdtsReader` can accept that header as the stream format, latch the wrong sample rate/channel configuration, and never correct it on reconnect. Playback can then remain buffering, throw a malformed-stream error or fail decoder initialization.

The upstream fix adds consistent-frame synchronization using the ADTS fixed-header fields (syncword, ID, layer, profile, sample-rate index and channel configuration). Both sniffing and the first read after initialization/seek find a chain of consistent frames; leading junk/partial-frame bytes are skipped. Inputs beginning with ID3 remain with `AdtsReader` so ID3 metadata is still emitted.

This patch is generated against the source state immediately after patch `0016`, not the original 1.11.1 file. It deliberately retains `Id3Peeker.peekId3Data(NO_FRAMES_PREDICATE, 0)` and the bounded ID3 validation introduced by #3502 while adding the synchronization logic. `AdtsExtractorNonParameterizedTest.java` covers a false header before real frames, same-format false headers after reconnect/seek, inconsistent frame headers and leading ID3 preservation. The test uses the existing `sample.adts` asset; no new binary media files were added.



## 0020 — Accept legacy Matroska MuxingApp element ID 0x80

Upstream source: AndroidX Media3 commit `006157d4203755e95895128f0011be3b4b458d8e`, fixing [issue #3562](https://github.com/androidx/media/issues/3562), reproduced with files written by legacy libmkv/HandBrake versions.

An older Matroska muxer incorrectly encoded the `MuxingApp` element in Segment/Info using the one-byte element ID `0x80`. Media3 1.11.1 also uses `0x80` for `ChapterDisplay`, but only within `ChapterAtom`. Seeing that ID outside chapter parsing caused the extractor to interpret arbitrary application-name bytes as a nested chapter-display structure and fail while parsing an otherwise playable Matroska file.

The backport keeps `ChapterDisplay` semantics inside chapter parsing and skips the stray legacy `0x80` element in other contexts. Its regression test uses the already-pinned `media/mkv/sample.mkv` fixture and rewrites the existing `MuxingApp` element in memory, preserving the file length. It does not import the newer binary fixture added upstream.

## Deferred HLS candidate (not in the 30-patch build)

AndroidX issue [#3540](https://github.com/androidx/media/issues/3540) has a fix for HLS playlists with `FRAME-RATE=0.000`. It is deliberately not applied in this seven-AAR, 30-patch migration: the app consumes `media3-exoplayer-hls` from the Maven version catalog, while the custom AAR family does not build an HLS artifact. Applying the source patch here would not change the HLS code shipped by the app. It requires a separate HLS AAR/dependency integration and its own test/build coverage.

## Native decoder redistribution licenses

The native dependency preparation step copies the exact pinned source license files into the corresponding AAR assets:
- AV1: dav1d BSD-style COPYING and Google cpu_features Apache-2.0 LICENSE.
- FFmpeg: FFmpeg LGPL-2.1 text, the Nuvio/Kodi GPL-3.0 downmix notice and the AndroidX/FFmpeg NOTICE.
- MPEG-H: Fraunhofer-IIS mpeghdec LICENSE.txt.

The MPEG-H license does not grant patent rights. The full license is included in the AAR, and the manifest explicitly records that a separate patent authorization may be required for commercial product/service use. Packaging the license is not patent clearance.

## 0021 — Upgrade the isolated Media3 source-build toolchain

This patch updates only the isolated Media3 source build from Gradle 9.1.0 to 9.6.1, Android Gradle Plugin 9.0.1 to 9.1.1, and Kotlin Gradle/Compose compiler 2.2.0 to 2.5.0. The official Gradle 9.6.1 all-distribution SHA-256 is recorded in `gradle-wrapper.properties`.

The Media3 source/artifact version remains 1.11.1. The Nuvio application Gradle wrapper and dependency catalog are not changed. The upgraded toolchain must pass the isolated source compile and AAR release gates before distribution.

## 0022 — Clear ExoPlayer loading state after terminal playback

This source-only backport applies the 1.12.0-rc01 fix for [issue #3467](https://github.com/androidx/media/issues/3467). If a MediaPeriod continues reporting isLoading() after playback transitions to STATE_ENDED or STATE_IDLE, ExoPlayer now clears shouldContinueLoading and prevents updateIsLoading() from reintroducing a terminal-state loading flag. The accompanying ExoPlayerTest.java regression covers a late loading callback after playback has ended, then seeks back and verifies loading can resume.

## 0023 — Do not acknowledge seeks ignored during ads

This source-only backport applies the 1.12.0-rc01 fix for [issue #3512](https://github.com/androidx/media/issues/3512). The active-ad guard now returns before notifying analytics or incrementing pending-operation acknowledgements. This avoids publishing a synthetic acknowledgement for a seek that ExoPlayer explicitly ignores, which could otherwise let stale masked playback state overwrite newer playback-thread state and freeze getCurrentPosition() when another player operation is pending.

## 0024 — Keep MP4 prefetch reference-track selection in scope

The MP4 out-of-band text-prefetch helper originally reused `firstVideoTrackIndex`, which is local to `processMoovAtom()` and is not visible to the helper method. This follow-up selects the first video track by scanning the already-filtered `Mp4Track[]`, preserving source track order and avoiding cross-method local state.

## 0025 — Use pinned Matroska container color fields for stale Dolby Vision guard

The pinned custom Media3 1.11.1 branch exposes `containerColorTransfer` rather than the newer `hasColorInfo` / `colorTransfer` fields used by the initial backport. The compatibility patch checks the pinned field against `Format.NO_VALUE` and only suppresses stale Dolby Vision configuration when the container explicitly reports SDR transfer characteristics. Missing metadata and PQ/HLG HDR tracks retain Dolby Vision handling.

## 0026 — Finalize provisional DTS format on empty Matroska streams

A DTS track can be discovered from Matroska Track metadata even when the file ends before its first Cluster/sample. Previously, `waitingForDtsAnalysis` then prevented `endTracks()` forever. At end-of-input the extractor now emits the already-known provisional DTS format, clears the deferred-analysis state and completes track finalization. When samples do exist, the normal bounded first-sample analysis still refines DTS-HD and DTS:X formats. The no-Cluster regression is covered by `MatroskaDtsDetectionTest`.

## 0027 — Skip duplicate Tracks when replaying Matroska clusters

When a Matroska file stores `Tracks` after the first `Cluster`, the extractor seeks forward to parse the track definitions and then returns to the saved cluster content position. The EBML reader can subsequently encounter the same trailing `Tracks` master again during forward playback. Rebuilding those Track objects reset the DTS first-sample analysis state and could replace the correctly detected DTS-HD format with provisional DTS at end-of-input.

The patch marks only this already-consumed `Tracks` master for skipping: non-level-one children are treated as unknown and skipped, while level-one boundaries remain visible so even an unknown-size master can close correctly. Normal EBML parsing resumes after the master. The first parsed Track objects and their first-sample-derived formats remain intact. `MatroskaDtsDetectionTest.extractor_dtsTrackPlacedAfterCluster_refinesMimeViaWriteSampleDataFallback` covers the regression and checks both the extracted sample bytes and the final consumer-visible track MIME type.

## 0029 — Disable only the synthetic image-test “not ending” watchdog

The Media3 1.11.1 image playback test already disables the no-progress watchdog, but ParameterizedImagePlaybackTest also trips the separate 60-second STUCK_PLAYING_NOT_ENDING detector under Robolectric's auto-advancing fake clock. The test is supposed to prove that the image playlist reaches STATE_ENDED; this detector fires before that expected transition in the synthetic runner.

The source-only patch sets setStuckPlayingNotEndingTimeoutMs(Integer.MAX_VALUE) for this test player only. It does not change application ExoPlayer defaults, disable other stuck-player checks, skip image combinations, or remove the STATE_ENDED, duration, or output-dump assertions.

## 0030 — Media3 RTL locale and styled-span preservation backport

Backports AndroidX Media3 commit `72f611a96427a54dbd06961d31e984f2c3d6a42a` against the pinned `moneytoo/media` 1.11.1 source. The pinned BidiUtils implementation and test file are byte-identical to the upstream fix's parent (`3ee89a284fa39f3e1bd26c0ce615446444584293`), so the backport is exact rather than a guessed rebase.

The fix forces a stable LTR formatter context independent of system locale, uses `FIRSTSTRONG_LTR` so logical-order RTL paragraphs retain their intended direction, and mutates the spannable from the final line backwards so inserted BiDi controls and CRLF normalization preserve character spans and paragraph spans. The upstream BidiUtils test suite is carried with the patch and run via `:lib-ui:test`; Nuvio's native `PlayerSubtitleRtlFix` session pipeline and its end-to-end host regression are also restored and retained.

## Application dependency integration

Nuvio continues to request the stable `androidx.media3:media3-ui:1.11.1` coordinate from the version catalog. Root `settings.gradle.kts` routes only that exact module through the exclusive local Maven repository at `tools/media3/repository`; all other Media3 modules, including `media3-common` and ExoPlayer, continue resolving from the normal AndroidX repository at the same stable version. The local POM preserves the published 1.11.1 transitive dependency coordinates. The exclusive repository filter prevents Gradle from silently falling back to Google's unpatched UI artifact.

The patched UI AAR is built from pinned source commit `7286492527b8db7116f56abe836cba62002e3029` after applying the ordered 29-patch series, including `0030-media3-bidi-utils-rtl-locale-span-preservation.patch`. The app-facing AAR is verified against SHA-256 `95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab` and Git blob `6ca522abe745785ef62b6a06793ff1af87399c35`. The seven-AAR qualification job installs its already-verified UI output into the local Maven repository before building APKs. Other Android CI lanes use the same source bootstrap so dependency resolution never depends on a stale or absent binary.

For a local Android build, use JDK 21 and Android SDK platform 36/build-tools 36.0.0 to prepare the UI artifact before running the app's Gradle tasks:

```sh
sh tools/media3/prepare-patched-ui-for-app-build.sh
```

The helper checks the pinned source commit, applies the patch series, builds `:lib-ui:bundleReleaseAar`, and verifies the exact artifact fingerprint before installing it beside the local Maven POM. Restore the app's normal JDK 17 toolchain for Nuvio Gradle tasks. Do not remove the exclusive repository or substitute an unpatched Maven artifact. When a newer stable Media3 release becomes available, upgrade the full Media3 version alignment and rebase/retest this patch series together; do not move production to an RC solely to gain a higher version number.

## Further native and source-level hardening

The current FFmpeg 9.1 JNI port retains the reviewed native hardening: it allocates codec extradata with `av_mallocz(size + AV_INPUT_BUFFER_PADDING_SIZE)`, checks JNI copy exceptions and channel-layout copy failures, cleans partially copied channel-layout allocations on failure, checks string-allocation failures, and uses a stack buffer for FFmpeg error formatting. The active native pins are dav1d 1.5.5 (commit `6c7bee685677fd997a431302be4fea8ea4017606`) and FFmpeg 9.1 (commit `6a99270c64693cc15df80e2fc8ce6b1628a954b5`). They are built as part of the seven-AAR qualification pipeline; the rebuilt artifacts must still pass native, AAR, APK and physical-device playback validation before distribution.

The 1.12.0-rc01 offload-position fix for [issue #3546](https://github.com/androidx/media/issues/3546) was reviewed but not ported: the exact pinned 1.11.1 PlaybackInfo.getEstimatedPositionUs() does not contain the 1.5-second extrapolation cap removed by that fix. The async MediaCodec-error wake-up change and encrypted supplemental-data / FLAG_OMIT_SAMPLE_DATA contract change also remain unported because they require broader codec/stream implementation review and regression tests. The HLS #3540 fix remains deferred because the shipped app consumes the Maven HLS module, not an HLS AAR from this family.


## 0031 — Retry progressive seek loads at the requested byte position

Exact upstream functional backport [AndroidX 9cd61d99](https://github.com/androidx/media/commit/9cd61d9914c16657bde0396a60b285b16e0ca67f), [issue #3440](https://github.com/androidx/media/issues/3440). The custom 1.11.1 load attempt previously reused the extractor's previous input offset if opening the new DataSource failed before initialization. Reset the per-attempt initialization guard before each open, and accept the current extractor offset only after its successful initialization. Retry after a read failure continues from the valid current input; extractor-requested repositioning remains unchanged.

The upstream interface documentation is exact. The two upstream tests are adapted to the pinned ProgressiveMediaPeriodTest helper APIs and still assert exact requested byte offsets after a failed open, for a real sample seek and an extractor-requested reopen. No native codec, API, version or quality change. This patch is not present in the previously qualified 29-patch binary family. The normal application resolves ExoPlayer core from the official Maven module; only media3-ui is overridden by the local repository. A successful custom seven-AAR source-family build alone cannot activate this fix in the normal app. Qualify actual source tests, then prove an official-source patched ExoPlayer artifact or coherent upgraded Maven family is selected by both app variants and preserves APK quality before any production integration.
