# HDR10+ and native Dolby Vision Profile 8 coexistence

## Problem

Some HEVC Dolby Vision Profile 8 streams carry HDR10+ dynamic metadata in addition to Dolby Vision RPU metadata. On a device that actually selects a native Dolby Vision Profile 8 decoder, passing both metadata systems to the same decode path can produce decoder-specific playback failures or incorrect processing.

The fallback case is different: when a device does not select a native Dolby Vision decoder and instead decodes the HEVC base layer, HDR10+ metadata may be the best available dynamic-HDR presentation path and must be preserved.

## Policy

The Media3 1.11.1 custom ExoPlayer source patch sets one codec-scoped suppression flag only when both conditions are true:

1. The input format is Dolby Vision Profile 8.
2. The selected codec MIME type is native Dolby Vision, not HEVC.

While that codec is active:

- In-band HDR10+ messages are removed from HEVC prefix/suffix SEI NAL units.
- HDR10+ out-of-band supplemental metadata is not forwarded through MediaCodec's HDR10+ parameter path.
- Other SEI messages and non-HDR10+ T.35 payloads are preserved.
- Encrypted or read-only input buffers are not modified.

When the selected decoder is HEVC fallback, the suppression flag is false and both in-band and out-of-band HDR10+ metadata remain available to the fallback decoder. The flag is reset when the codec is released.

## Parser constraints

The in-band filter is deliberately conservative:

- It recognizes the HDR10+ T.35 signature (country code 0xB5, provider code 0x003C, oriented code 0x0001, application identifier 4).
- It strips only supported application versions 0 and 1; unknown future versions are preserved.
- It handles 3-byte and 4-byte Annex-B start codes, prefix and suffix SEI, multiple messages per NAL, and emulation-prevention bytes.
- It uses bounded thread-local scratch storage and absolute ByteBuffer access; malformed input is left untouched.

## Tests

The source patch includes tests for mixed HDR10+/non-HDR10+ SEI, multiple messages, prefix/suffix SEI, start-code lengths, emulation-prevention preservation (including literal 0x03 data), malformed data, read-only/direct buffers, unknown application versions, Profile 8 native Dolby Vision gating, HEVC fallback preservation, and out-of-band metadata forwarding.

## Validation boundary

These are source-level and host-test guarantees. They do not prove a specific OEM decoder or television's final HDR output. The native Dolby Vision path still requires device playback validation on hardware with a native Profile 8 decoder. A device without Dolby Vision support should exercise the HEVC fallback and verify HDR10+ metadata is preserved.
