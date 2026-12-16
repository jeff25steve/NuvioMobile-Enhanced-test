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
- Opus narrowband SILK resampling: upstream FFmpeg master commit `d5327166cf26da2dc46bf06cd3718cf7af654709` uses an 8-tap resampler filter only for narrowband SILK. The 16-tap filter can hold back 24 samples per frame at 8 kHz because its lookahead exceeds the decoder's priming; medium and wideband keep 16 taps. The patch adjusts the existing `fate-opus-testvector02` and `fate-opus-silk-lbrr-mono` tolerances. It is an explicit backport onto the pinned 9.1 snapshot, not a change already present in 9.1.
- Deferred Opus end-padding drain: upstream commit `c02ac4a9e071d5cfbea82318fa8d9f6cb55b353e` addresses held-back samples appearing after Matroska discard-padding trim. The newer fix expects an `opus_drain_subpacket()` decode structure that is absent from the pinned 9.1 decoder; it is not copied verbatim or represented as included here. A safe 9.1 adaptation needs a focused Matroska end-padding fixture and timestamp/frame-length validation.
- Deferred HE-AAC SBR flush reset: upstream commit `111393a78b3af7b66c717288bed0ac047bec07bb` resets retained SBR synthesis state on decoder flush, which is relevant to seeking HE-AAC. It is not included in this PR because that upstream change lacks a targeted regression test in its commit; a repeatable flush/seek HE-AAC fixture must be added before claiming the behavior is protected.
- Deferred AAC SBR delay compensation: upstream commit `d0a1b6abb51d3cad81ffff21fc0ec11f5c2ddacb` is a much larger packet-buffering/timestamp/EOF-drain change across approximately 30 files. It is not included in this bounded migration; it needs the complete dependency series and its full AAC FATE coverage.
- DCA/XLL: the pinned 9.1 source already checks Rice-coded residual bounds and rejects truncated input. No duplicate fix was added.
- Excluded: the experimental MLP/TrueHD rewrite and DTS:X height-channel/7.1.4 work. The latter requires an output channel-layout redesign not included in Nuvio's current PCM contract.

## JNI and PCM review

The JNI resolves the actual input channel layout, sample format and sample rate from each returned `AVFrame`. It reconfigures the resampler input when those frame properties change, rather than relying on `AVCodecContext` fields that may already describe a later packet.

The output side is now deliberately fixed for the lifetime of a decoder instance. Media3's `DecoderAudioRenderer` configures its `AudioSink` from the first dequeued decoder output `Format`; it does not renegotiate arbitrary per-frame channel-count or sample-rate changes. The first configured decoded frame therefore selects the PCM output channel layout and rate. Later AVFrame changes are resampled/rematrixed into that already-selected output format. Stable-format streams keep their original sample rate and channel layout (apart from an explicitly requested downmix); conversion to the pinned rate/layout occurs only if the decoded input actually changes format midstream.

The fixed target survives seek/flush because the AudioSink remains configured. Normal decoder flush clears only the resampler/input cache; the TrueHD path, which recreates its native codec context, explicitly carries the chosen output layout and rate into the new context. Java retains the same output metadata across flush. The new `ffmpeg_output_format.h` helper and host regression cases cover downmix selection, source-format passthrough, later channel/rate changes, a new decoder instance and invalid input metadata. These host cases are authored and await CI execution; real TrueHD/DTS/Opus/AAC playback remains a release gate.

## Build and verification state

The candidate pins FFmpeg 9.1 and three narrowly scoped decoder backports, keeps the custom stable Media3 1.11.1 source, and preserves the existing JNI/downmix behavior. The native builder uses the pinned NDK and the upstream Media3 build script to compile the configured decoder set for all four Android ABIs. The seven-AAR builder validates ABI coverage, decoder symbols, required JNI APIs, licenses/notices, source and archive provenance, and 16 KiB ELF load alignment before it marks a build result as complete.

### Pre-merge CI qualification

The custom AAR workflow is now intended to be a required pre-merge gate for relevant pull requests targeting `main-build-testing`. It runs the pinned native build, rebuilds/verifies all seven AARs together, then copies only the three decoder AARs (`lib-decoder-av1`, `lib-decoder-ffmpeg`, `lib-decoder-mpegh`) into `composeApp/libs` in the disposable CI workspace. This is deliberate: the app consumes the decoder AARs from that directory while its common/extractor/exoplayer/UI Media3 artifacts remain Maven dependencies. The Full Debug and Play Store Debug APKs are compiled against those freshly generated decoder binaries, then inspected for 16 KiB ZIP/ELF alignment. The complete seven-AAR family, build-result manifest, hashes and both APKs are retained as workflow artifacts.

The pinned Media3 1.11.1 `build_ffmpeg.sh` still passes `--disable-postproc`, an option removed with FFmpeg's `libpostproc` library before the 9.1 release. Nuvio's FFmpeg 9.1 wrapper therefore uses a small fail-closed adapter: it requires exactly one standalone obsolete option and exactly one `--disable-everything` guard, removes only the obsolete line from a temporary copy, and verifies the guard and other helper contents remain unchanged. The pinned Media3 checkout is never edited. The native report records the pristine upstream helper hash, effective temporary helper hash, adapter hash and explicit removal marker; the seven-AAR orchestrator verifies those hashes before marking the family built. The existing decoder list and all other configure options remain unchanged.

The PR build job has read-only repository permission. A separate push-only job is the only stage with `contents: write`; after the same native/AAR/APK workflow succeeds on a push to `main-build-testing`, it verifies and commits the exact built seven-AAR family under `tools/media3/generated-aars` and integrates the three decoder AARs into `composeApp/libs`. It refuses publication if the integration branch has advanced during the build. PR validation itself never modifies the shared branch or checked-in AARs.

This workflow change is authored but its first exact-head execution is still required. Until the resulting run proves the four-ABI FFmpeg build, JNI compile/link, all seven AAR validations and both app APK builds, no native compatibility or merge readiness is claimed. Existing green app builds that used the previously checked-in AARs are not substitutes for this gate.

### Device qualification remains a release gate

CI compilation is not proof of actual decoder playback. Before distributing the rebuilt AAR family, test on the Galaxy S25+ with real TrueHD, DTS core, DTS-HD MA/XLL, E-AC-3, AAC, Opus and FLAC media. Include seek/flush, initial-unknown TrueHD format discovery, delayed-frame channel-layout changes and midstream rate/layout changes. Record the active decoder identity, source format, actual PCM output format/encoding, sink support and playback continuity. Do not describe CI APK compilation as a physical-device result.

The FFmpeg 9.1 move and included backports are decoder correctness/compatibility maintenance, not a claim of higher-fidelity output or a new lossless PCM24/PCM32 path. The current JNI contract remains PCM float or PCM16 and preserves the existing downmix, normalization, sink-selection and native Android decoder preference.
## DTS-HD / DCA regression coverage review

The FFmpeg 9.1 `tests/fate/dca.mak` suite already exercises the DCA/DTS-HD decoder with lossless 16-bit and 24-bit XLL streams, 5.1 and 7.1 layouts, 96 kHz variants, XCH/XXCH samples, coded channel order, and stereo/5.1 downmix cases. Keep this existing suite in the release gate rather than adding a duplicate test that covers the same paths. The current XLL decoder's `get_rice_array()` checks remaining bitstream bits before every read and returns `AVERROR_INVALIDDATA` for incomplete arrays.

A review of the FFmpeg 9.1 release window's `dca_xll.c`, `dca_core.c`, `dca_lbr.c` and `dca.c` histories found no post-release DCA decoder commits to cherry-pick from those files. The experimental DTS:X height-channel proposal remains the only identified route to 7.1.4 output, and it would require a separate PCM/output-layout redesign; it is deliberately not mixed into this maintenance patch set.


## Second-pass completeness audit (2026-12-15 02:08 UTC)

### Defects found and corrected

- The first FFmpeg 9.1 patch-applier file had duplicated/truncated blocks after its initial implementation. It has been replaced with a single implementation. The source contract now checks exactly one verification function, one patch-application block, one success report and all three FFmpeg ABI-major guards.
- The native builder's output marker previously recorded the source pin before native compilation and did not distinguish an interrupted build from a completed set of four ABI archives. An in-progress marker is now created before the upstream build and removed only after archive presence/symbol checks and the native report are written.
- The AAR builder previously trusted the existence of the native report before setting the generated build result to `built`. It now checks the pinned FFmpeg commit/version, library majors, four ABI names, per-ABI static archive hashes, decoder-symbol result, patch applier hash and all three backport hashes before completing the seven-AAR result manifest.
- The manifest now pins SHA-256 values for the patch applier and all three native FFmpeg patches.

### Confirmed upstream build contract

The exact custom Media3 source branch `moneytoo/media` ref `1.11.1` resolves to commit `7286492527b8db7116f56abe836cba62002e3029`. Its upstream `build_ffmpeg.sh` takes argument 4 as the Android API level, then builds armeabi-v7a, arm64-v8a, x86 and x86_64 in sequence. The Nuvio wrapper passes API 24 correctly. The upstream script is maintained as part of the pinned Media3 source checkout; it must not be replaced with a speculative custom ABI loop.

### Remaining coverage limitations

- The FFmpeg native patcher validates the exact source pin and ABI majors at runtime. Patch syntax checks alone do not prove that the patch hunks apply; the PR source workflow applies them to the exact clean FFmpeg checkout.
- The PR source workflow does not execute FATE and does not compile the FFmpeg native decoder/JNI. Those are explicit release gates, not silently counted as passed.
- The upstream delayed-frame channel-count correction has no dedicated FATE test. A real sample whose decoder changes channel count while an earlier frame is delayed is still needed.
- Media3 `FfmpegAudioDecoder` exposes one output `Format` per decoder instance. The JNI now pins that PCM layout/rate and reconfigures only the resampler input when later AVFrames change, including across seek/flush. The new host regression tests cover format selection, but they must pass in CI and be supplemented by TrueHD initial-unknown layout discovery, delayed-frame and midstream layout/rate-change playback on the Galaxy S25+ before release.
- The decoder currently selects only PCM float or PCM16. Android defines packed PCM24 and PCM32, but the current JNI/output-buffer/Java format contract does not implement them. PCM float is the correct current high-precision output choice when the sink supports it directly; do not claim bit-exact 24/32-bit integer output from this branch.
- The NDK builder still needs an actual build to prove that FFmpeg 9.1's configure options, upstream Media3 build script, all four ABI compilers, JNI include/link compatibility and 16 KiB ELF alignment work together.

### Release checklist

1. Source: apply all three backports to the immutable FFmpeg 9.1 commit and verify the exact six changed source/test paths and source hashes.
2. Host: run `tools/media3/tests/test-downmix-math.sh`, including the fixed-output-format cases; require the source-patch and full Android debug workflows to pass.
3. FATE: run `fate-truehd-matroska-tail`, `fate-opus-testvector02`, `fate-opus-silk-lbrr-mono`, the existing TrueHD/MLP tests, and the full DCA/DTS-HD tests. Add a dedicated delayed-layout regression fixture.
4. Native: run the Android NDK build for all four configured ABIs; inspect each archive's decoder symbols and ABI identity.
5. JNI/Media3: compile the 9.1 headers/static archives with Nuvio's JNI and the pinned Media3 fork; run Media3 tests and the Android API contract test.
6. Packaging: generate all seven AARs together, compare against the existing AAR ABI inventory, verify JNI ELF LOAD alignment, license/NOTICE assets and all source/archive hashes.
7. Device: on the Galaxy S25+ verify TrueHD, DTS core, DTS-HD MA/XLL, E-AC-3, AAC, Opus and FLAC using real media; include seek/flush and midstream layout/rate changes. Record source rate/layout, pinned PCM output rate/layout, PCM encoding, AudioSink support and playback continuity.
8. Only then change the AAR integration on `main-build-testing`. Keep the old AAR family untouched if any gate fails.
