# FFmpeg 9.1 decoder upgrade — engineering review

Date: 2026-12-15
Target: Nuvio Android phones/tablets, including Samsung Galaxy S25+
Media3: custom stable 1.11.1 source, unchanged

## Version and ABI decision

The existing Media3 AAR pipeline pinned FFmpeg 6.1.7 at `64f08760e20e4b48b5278f1cc1f8829f3c198f5c`. The proposed migration pins FFmpeg `release/9.1` at immutable commit `6a99270c64693cc15df80e2fc8ce6b1628a954b5`; the source `RELEASE` file identifies 9.1.

FFmpeg 9.1 changes the library major versions to libavcodec 63, libavutil 61 and libswresample 7. Those are ABI-major changes from the previous 6.1 line, not a drop-in static-library replacement. All native archives and the custom JNI/AAR integration must be rebuilt together. The original source commit used to produce the old shipped FFmpeg AAR is not recorded, so the new pin is reproducible candidate provenance rather than a recovered binary source identity.

Media3 stays on the existing custom source commit `7286492527b8db7116f56abe836cba62002e3029` and stable version 1.11.1. All seven existing custom AARs remain a single coordinated family.

## Decoder fixes

- TrueHD end trim: upstream commit `1183e23bb98cf8e89a4bad8804e8179a3edf3221` prevents the stream-end shortening value and packet discard padding from removing the same samples twice. The upstream change includes a Matroska/FATE regression target and reference.
- Delayed frame channel count: upstream commit `ee30cfa7f73c03cfa822107f678e65182948093f` uses `frame->ch_layout.nb_channels` when trimming samples from a delayed output frame, rather than a decoder context that may describe a later layout. There is no dedicated test in that upstream commit; a changing-layout delayed-frame sample is still required.
- DCA/XLL: the pinned 9.1 source already checks Rice-coded residual bounds and rejects truncated input. No duplicate fix was added.
- Excluded: the experimental MLP/TrueHD rewrite and DTS:X height-channel/7.1.4 work. The latter requires an output channel-layout redesign not included in Nuvio's current PCM contract.

## JNI and PCM review

The existing JNI path already resolves the actual frame channel layout and uses `frame->format` and `frame->sample_rate` when configuring the resampler. Its configured resampling rate is identical on input and output, so this path does not intentionally upsample.

One additional JNI correctness change caches the sample format and sample rate of the frame used to configure the current resampler. The reconfiguration decision now compares the next returned AVFrame against that cached per-frame state rather than `AVCodecContext` fields that may already describe a later packet. The cache is reset when the resampler is cleared. This avoids unnecessary or mistimed reconfiguration on delayed frames while leaving output encoding choice, downmix policy and optional mix/normalisation controls unchanged.

The Java decoder currently sets the decoder output channel count/sample rate once on its first non-empty output. Therefore a stream that genuinely changes channel count still needs explicit renderer/AudioSink validation; this source inspection does not prove seamless dynamic output-format changes.

## Build and verification state

The working branch updates the FFmpeg 9.1 pin, source backports, patch applier, native builder, Media3 provenance and static contracts, AAR workflow inputs and PR validation classification. The builder retains the existing four ABIs, decoder list, static libraries, pinned NDK and seven-AAR orchestration.

No FATE, native Android compilation, JNI compile, Gradle task, seven-AAR build, CI workflow or real-device playback test has been run for this migration. FFmpeg 9.1 compatibility is not proven until those checks pass. The current AAR family must remain untouched until all gates pass.
## DTS-HD / DCA regression coverage review

The FFmpeg 9.1 `tests/fate/dca.mak` suite already exercises the DCA/DTS-HD decoder with lossless 16-bit and 24-bit XLL streams, 5.1 and 7.1 layouts, 96 kHz variants, XCH/XXCH samples, coded channel order, and stereo/5.1 downmix cases. Keep this existing suite in the release gate rather than adding a duplicate test that covers the same paths. The current XLL decoder's `get_rice_array()` checks remaining bitstream bits before every read and returns `AVERROR_INVALIDDATA` for incomplete arrays.

A review of the FFmpeg 9.1 release window's `dca_xll.c`, `dca_core.c`, `dca_lbr.c` and `dca.c` histories found no post-release DCA decoder commits to cherry-pick from those files. The experimental DTS:X height-channel proposal remains the only identified route to 7.1.4 output, and it would require a separate PCM/output-layout redesign; it is deliberately not mixed into this maintenance patch set.


## Second-pass completeness audit (2026-12-15 02:08 UTC)

### Defects found and corrected

- The first FFmpeg 9.1 patch-applier file had duplicated/truncated blocks after its initial implementation. It has been replaced with a single implementation. The source contract now checks exactly one verification function, one patch-application block, one success report and all three FFmpeg ABI-major guards.
- The native builder's output marker previously recorded the source pin before native compilation and did not distinguish an interrupted build from a completed set of four ABI archives. An in-progress marker is now created before the upstream build and removed only after archive presence/symbol checks and the native report are written.
- The AAR builder previously trusted the existence of the native report before setting the generated build result to `built`. It now checks the pinned FFmpeg commit/version, library majors, four ABI names, per-ABI static archive hashes, decoder-symbol result, patch applier hash and both backport hashes before completing the seven-AAR result manifest.
- The manifest now pins SHA-256 values for the patch applier and both native FFmpeg patches.

### Confirmed upstream build contract

The exact custom Media3 source branch `moneytoo/media` ref `1.11.1` resolves to commit `7286492527b8db7116f56abe836cba62002e3029`. Its upstream `build_ffmpeg.sh` takes argument 4 as the Android API level, then builds armeabi-v7a, arm64-v8a, x86 and x86_64 in sequence. The Nuvio wrapper passes API 24 correctly. The upstream script is maintained as part of the pinned Media3 source checkout; it must not be replaced with a speculative custom ABI loop.

### Remaining coverage limitations

- The FFmpeg native patcher validates the exact source pin and ABI majors at runtime. Patch syntax checks alone do not prove that the patch hunks apply; the PR source workflow applies them to the exact clean FFmpeg checkout.
- The PR source workflow does not execute FATE and does not compile the FFmpeg native decoder/JNI. Those are explicit release gates, not silently counted as passed.
- The upstream delayed-frame channel-count correction has no dedicated FATE test. A real sample whose decoder changes channel count while an earlier frame is delayed is still needed.
- Media3 `FfmpegAudioDecoder` records channel count/sample rate from its first non-empty output and exposes a single decoder output `Format`; it does not publish a new output format for later frame layout changes. Test initial-unknown TrueHD layout discovery and any midstream channel/rate change on the AudioSink path before release.
- The decoder currently selects only PCM float or PCM16. Android defines packed PCM24 and PCM32, but the current JNI/output-buffer/Java format contract does not implement them. PCM float is the correct current high-precision output choice when the sink supports it directly; do not claim bit-exact 24/32-bit integer output from this branch.
- The NDK builder still needs an actual build to prove that FFmpeg 9.1's configure options, upstream Media3 build script, all four ABI compilers, JNI include/link compatibility and 16 KiB ELF alignment work together.

### Release checklist

1. Source: apply both backports to the immutable FFmpeg 9.1 commit and verify the exact four changed source/test paths and source hashes.
2. FATE: run `fate-truehd-matroska-tail`, the existing TrueHD/MLP tests, and the full DCA/DTS-HD tests. Add a dedicated delayed-layout regression fixture.
3. Native: run the Android NDK build for all four configured ABIs; inspect each archive's decoder symbols and ABI identity.
4. JNI/Media3: compile the 9.1 headers/static archives with Nuvio's JNI and the pinned Media3 fork; run Media3 tests and the Android API contract test.
5. Packaging: generate all seven AARs together, compare against the existing AAR ABI inventory, verify JNI ELF LOAD alignment, license/NOTICE assets and all source/archive hashes.
6. Device: on the Galaxy S25+ verify TrueHD, DTS core, DTS-HD MA/XLL, E-AC-3 and FLAC using real media; record the source rate, decoded frame channel layout, selected PCM encoding, AudioSink support and playback continuity.
7. Only then change the AAR integration on `main-build-testing`. Keep the old AAR family untouched if any gate fails.
