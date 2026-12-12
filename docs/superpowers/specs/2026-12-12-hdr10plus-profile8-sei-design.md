# HDR10+ / Dolby Vision Profile 8 SEI compatibility — design

**Target:** Android phones/tablets, Nuvio Mobile Enhanced  
**Baseline:** custom Media3 1.11.1 source commit `7286492527b8db7116f56abe836cba62002e3029` and the existing seven-AAR build pipeline.

## Problem

Some hardware decoders fail when a Dolby Vision Profile 8 HEVC stream carries both Dolby Vision RPU and HDR10+ (SMPTE ST 2094-40 / ITU-T T.35) SEI metadata. Reports include freezes, black output and purple output. The failure is specific to the native Dolby Vision decode path on affected chipsets; it is not a reason to remove HDR10+ metadata from ordinary HEVC playback.

## Proposed behavior

Apply the workaround only when all conditions are true:
1. The input format is Dolby Vision Profile 8.
2. Media3 selected a native Dolby Vision codec (codec MIME is `video/dolby-vision`), not the HEVC compatibility decoder.
3. The sample is clear, writable and contains Annex-B HEVC data.

For that exact path, remove only HDR10+ ST 2094-40 SEI messages from HEVC prefix/suffix SEI NAL units before queueing the sample. Preserve unrelated SEI messages in the same NAL, including other registered/unregistered user data and caption metadata. Preserve NAL headers, VCL data, timing, buffer position and all non-target metadata.

Never strip HDR10+ from:
- HEVC fallback for Profile 8, including HDR10+-only displays;
- non-Dolby-Vision HEVC/HDR10+;
- other Dolby Vision profiles;
- non-native decoder paths;
- encrypted or read-only buffers;
- malformed/oversized NALs where parsing is uncertain.

If parsing is invalid or uncertain, fail open and submit the original sample unchanged. Existing container-HAGC stripping behavior remains independent and must not be weakened.

## Parsing requirements

- Handle 3-byte and 4-byte Annex-B start codes.
- Inspect HEVC PREFIX_SEI (39) and SUFFIX_SEI (40) NAL units.
- Remove emulation-prevention bytes before parsing RBSP; restore them when rebuilding.
- Parse extended SEI payloadType/payloadSize values with strict bounds.
- Identify HDR10+ only by the complete T.35 signature: country `0xB5`, provider `0x003C`, oriented code `0x0001`, application identifier `4`, supported application version `0` or `1`.
- Support multiple SEI messages in one NAL and preserve every non-HDR10+ message.
- Retain rbsp_trailing_bits and keep NAL length/Annex-B framing valid.
- Bound scratch memory and fail open for invalid/truncated data.

## Compatibility and performance

- No Media3 version bump.
- Rebuild all seven custom AARs atomically from the pinned source/NDK/toolchain.
- Only the ExoPlayer AAR should have a functional change; the remaining six AARs must remain ABI/fingerprint-compatible unless the build pipeline proves otherwise.
- Reuse bounded scratch storage where practical; no per-frame unbounded allocations.
- Preserve custom Dolby Vision renderer, Profile 7 mapping, software renderer order, FFmpeg downmix APIs, subtitle UI and custom PlayerView APIs.
- Do not enable forced HDR, tone mapping, sharpening, upscaling or frame interpolation.

## Validation

### Unit tests
- Single HDR10+ message removed.
- Mixed NAL: HDR10+ removed, unrelated SEI messages preserved.
- Multiple HDR10+ messages removed while all other messages remain.
- Non-HDR10+ T.35 and unregistered SEI preserved.
- Prefix and suffix SEI, 3-/4-byte start codes and emulation prevention.
- Malformed/truncated/oversized input is unchanged.
- Buffer position and unrelated NALs/VCL bytes are preserved.

### Renderer gate tests
- Profile 8 + native DV MIME enables filtering.
- Profile 8 + HEVC fallback does not.
- Profile 5/7/other profiles do not.
- Ordinary HEVC/HDR10+ does not.
- Encrypted/read-only buffers do not mutate.

### Build and device validation
- Run the exact pinned Media3 source patch preflight and all `:lib-exoplayer:test` tests.
- Rebuild and ABI-check all seven AARs using the existing workflow.
- Run Nuvio Full Debug, Play Store Debug and Android host regression CI.
- Device matrix: affected native-DV hardware, HDR10+-only device using HEVC fallback (including Samsung Galaxy class devices), native-DV device, SDR display, HDR10 display, HDR10+ display, secure/DRM playback where applicable.
- Compare first frame, dropped frames, decoder errors, color output, subtitle/caption preservation and seek/rebuffer behavior against unmodified baseline.

## Rollout boundary

This is an isolated draft qualification. It must not be merged or promoted until source patch preflight, ExoPlayer unit tests, seven-AAR rebuild, app CI and real-device validation all pass. If any test cannot prove preservation of non-HDR10+ metadata, do not enable the workaround.
