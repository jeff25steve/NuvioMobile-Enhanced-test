# FFmpeg 9.1 decoder maintenance plan

Date: 2026-12-15
Repository: `jeff25steve/NuvioMobile-Enhanced-test`
Integration target: `main-build-testing`
Working branch: `upgrade/ffmpeg-9.1-decoder-maintenance-20261215`

## Scope

Upgrade only the FFmpeg native decoder dependency used by Nuvio's existing custom Media3 1.11.1 FFmpeg extension. Preserve the seven-AAR source build, the existing Media3 API contract, pinned Android toolchain, four Android ABIs, license assets and atomic artifact replacement safeguards.

Pin FFmpeg to the immutable `release/9.1` snapshot `6a99270c64693cc15df80e2fc8ce6b1628a954b5`, whose `RELEASE` file identifies version 9.1. Media3 remains on stable 1.11.1; no 1.12 prerelease is introduced.

## Included decoder corrections

1. Backport [FFmpeg commit 1183e23bb98cf8e89a4bad8804e8179a3edf3221](https://github.com/FFmpeg/FFmpeg/commit/1183e23bb98cf8e89a4bad8804e8179a3edf3221). It prevents TrueHD stream-end shortening and packet discard padding from trimming the same final samples twice. Include its upstream `fate-truehd-matroska-tail` reference.
2. Backport [FFmpeg commit ee30cfa7f73c03cfa822107f678e65182948093f](https://github.com/FFmpeg/FFmpeg/commit/ee30cfa7f73c03cfa822107f678e65182948093f). It uses the returned delayed frame's channel count while trimming samples. The upstream commit did not include a dedicated FATE test; changing-layout sample coverage remains an explicit validation item.
3. Retain the DCA/XLL malformed Rice-code bounds check already present in the pinned 9.1 source. Do not duplicate it.
4. Exclude the experimental MLP/TrueHD rewrite and experimental DTS:X height-channel/7.1.4 work.

## PCM and playback invariants

- Use each decoded frame's sample rate as both resampler input and output rate; do not artificially upsample.
- Use frame-level sample format, sample rate and channel layout when configuring the software conversion path.
- Preserve the existing optional centre-mix and downmix-normalisation controls only when the configured output layout is actually smaller than the source layout.
- Do not add loudness normalisation, EQ, spatial processing or other audio effects.
- Do not change renderer selection: retain native Android decoding where it supports the format and use FFmpeg on the existing software-decoder path.
- Keep the existing decoder APIs and all seven custom AAR outputs.

## Required release gates

- Apply both patches to a clean checkout of the exact FFmpeg 9.1 commit and verify the resulting source diff and patch provenance.
- Run the TrueHD FATE regression and the wider TrueHD/DCA FATE coverage. Add a reproducible delayed changing-layout regression fixture before claiming that case is fully covered.
- Build FFmpeg's `avcodec`, `avutil` and `swresample` for `armeabi-v7a`, `arm64-v8a`, `x86` and `x86_64` with the pinned Android NDK.
- Compile the JNI bridge and custom Media3 1.11.1 decoder extension against those FFmpeg 9.1 headers and libraries.
- Rebuild and verify all seven AARs as one family. Check decoder symbols, license assets, ABI identity, 16 KiB ELF load alignment, provenance and atomic staging.
- Verify TrueHD, DTS-HD MA and DTS base playback on real Android hardware, including the Galaxy S25+, with source-rate, channel-layout and output-format checks. Test DTS:X only to the extent already supported by the existing output path; do not imply 7.1.4 height-channel output.

## Verification boundary

The source changes, manifests, scripts and CI validation steps are authored in the working branch. No FFmpeg FATE suite, Android NDK build, JNI/Gradle compile, seven-AAR build, CI workflow or device playback test has been executed in this session. FFmpeg 9.1 compatibility with the current Media3 fork/JNI is therefore not yet proven. Do not replace the currently shipped AAR family or merge this migration until the release gates pass.

Do not trigger the build or CI workflows without separate authorization.