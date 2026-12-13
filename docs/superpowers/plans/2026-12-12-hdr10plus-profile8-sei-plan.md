# Implementation plan — HDR10+ Profile 8 compatibility

> Execute in the isolated branch `experiment/hdr10plus-profile8-sei-20261212`. Keep production `main-build-testing` unchanged until every gate passes.

## Task 1 — Source/API baseline
- [ ] Verify exact custom Media3 source commit and existing `HevcSeiUtil` / `MediaCodecVideoRenderer` code.
- [ ] Resolve the exact Media3 1.11.1 source API with Context7 and inspect Kodi's merged SEI parser implementation.
- [ ] Record the source patch, custom AAR manifest and patch-set state-version changes.

## Task 2 — Red tests first
- [ ] Add HEVC SEI fixtures for single/multiple HDR10+ messages, mixed unrelated messages, prefix/suffix NALs, EPB, 3-/4-byte start codes and malformed input.
- [ ] Add renderer-gate tests for native DV Profile 8 only; prove HEVC fallback and all other profiles preserve metadata.
- [ ] Add assertions for buffer position/limit, NAL framing, VCL bytes and unrelated SEI preservation.

## Task 3 — Implement the bounded parser
- [ ] Add a bounded Annex-B/RBSP parser to the existing Media3 `HevcSeiUtil`.
- [ ] Remove only the HDR10+ message(s), preserving all other SEI messages and trailing bits.
- [ ] Reinsert emulation-prevention bytes and compact the input buffer in place.
- [ ] Fail open on encrypted/read-only, malformed, truncated or oversized data.
- [ ] Reuse bounded scratch storage; avoid unbounded/per-frame allocation.

## Task 4 — Gate at the actual selected decoder
- [ ] Set the workaround from the actual codec configuration only for Dolby Vision Profile 8 + native Dolby Vision MIME.
- [ ] Apply it immediately before queueing clear writable input buffers.
- [ ] Preserve the existing HAGC T.35 stripping path and custom renderer behavior.
- [ ] Ensure HEVC fallback retains HDR10+ metadata.

## Task 5 — Integrate into reproducible custom AAR pipeline
- [ ] Add patch 0024 to the ordered source patch series and pinned manifest.
- [ ] Bump the patch-set state marker and static pipeline contract checks.
- [ ] Copy/add the ExoPlayer regression test through `apply-patches.sh`.
- [ ] Verify patch preflight is atomic and exact-source-only.

## Task 6 — Verify
- [ ] Run patch preflight and `:lib-exoplayer:test`.
- [ ] Run the complete seven-AAR rebuild, ABI inventory, symbol checks and SHA-256 manifest.
- [ ] Run Full Debug, Play Store Debug and Android host regression CI.
- [ ] Review exact-head diffs and confirm all six unaffected AARs remain unchanged/compatible.
- [ ] Complete physical-device HDR10+/Dolby Vision/HEVC-fallback matrix before promotion.

## Stop conditions
- Any loss of non-HDR10+ SEI/captions.
- Any stripping on HEVC fallback or non-Profile-8 content.
- Any buffer mutation for encrypted/read-only input.
- Any custom AAR ABI/API regression.
- Any build/test failure not explained and repaired with evidence.
