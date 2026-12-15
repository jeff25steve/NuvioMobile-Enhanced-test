# FFmpeg 9.1 Movie/TV Playback Qualification and Playback Info Data Integrity

## Intent
Upgrade Nuvio's Android movie and TV audio decoding path from its verified FFmpeg 6.1.7 baseline to the pinned FFmpeg 9.1 maintained release-branch snapshot, while preserving the existing seven-AAR Media3 1.11.1 integration and the existing Playback Info UI exactly as it is.

## Goals
- Keep the existing Playback Info modal, icon, interaction, Liquid Glass styling, layout, labels, ordering and scrolling unchanged.
- Improve audio decoder correctness for TrueHD/MLP, DTS/DTS-HD, AC-3/E-AC-3, AAC, Opus, FLAC, ALAC, MP3, Vorbis, PCM and AMR using stable upstream fixes and targeted tested backports.
- Preserve source sample rate, channel layout and precision where the Android AudioSink supports them; retain native Android decoding for formats it supports and FFmpeg for extension/unsupported paths.
- Report source track metadata separately from active decoder output metadata; never present source channels/rate as decoded output when the latter differs.
- Report actual active decoder names, including FFmpeg library version and codec, and preserve the existing video hardware/software decoder and HDR telemetry.
- Keep existing video rendering counters and audio/video information fields compatible with the modal's current JSON contract.
- Add regression coverage for codec edge cases, dynamic output format, decoder reset/seek, gapless trim and playback-info data semantics.

## Non-goals
- No Playback Info UI redesign, new sections, visual changes, or interaction changes.
- No forced upsampling, loudness normalization, EQ, or other new audio effects.
- No default channel downmix or PCM format policy change.
- No DTS:X 7.1.4 output redesign or experimental MLP/TrueHD rewrite.
- No Media3 version upgrade beyond 1.11.1.
- No replacement of Nuvio's custom FFmpeg JNI, downmix, or seven-AAR architecture with stock artifacts.

## Approaches
1. Replace the UI and rebuild telemetry around a new modal: rejected because the current modal is already complete and the user explicitly requires it to remain unchanged.
2. Upgrade FFmpeg and add targeted telemetry at the existing decoder/renderer boundary while retaining the current modal JSON schema: selected because it fixes decoder internals and data accuracy without changing the user-facing interface.
3. Replace the custom FFmpeg integration with a stock decoder artifact: rejected because it would remove Nuvio's custom decoder integration and risk breaking its seven-AAR build contract.

## Architecture and implementation decisions
- FFmpeg source: pinned immutable commit `6a99270c64693cc15df80e2fc8ce6b1628a954b5` from maintained `release/9.1`; do not follow a moving master branch.
- FFmpeg library majors: libavcodec 63, libavutil 61, libswresample 7. Rebuild all native libraries and all seven AARs together for the configured Android ABIs.
- Media3: retain 1.11.1 and the existing custom source patches and native build pipeline.
- Preserve the existing TrueHD tail-trimming and delayed-frame channel-count patches. Review coordinated Opus EOS/resampler and frame-rate-aware skip/discard backports against the pinned source and FATE coverage before inclusion.
- Add actual decoded output metadata at the custom FFmpeg renderer/decoder boundary. Keep input/source metadata from Media3 track Format separately. Do not infer decoded output from source metadata.
- Decoder telemetry must be reset or invalidated on decoder disable/reinitialization, track changes and player rebuilds.
- Keep PlaybackInfoModal.kt unchanged unless a strictly necessary parser-compatibility issue is found; any such issue requires a test and must not alter rendered UI.

## Constraints
- Android phones/tablets only; primary real-device qualification target includes Samsung Galaxy S25+.
- No build or CI run unless explicitly authorized; this task approval covers planned qualification after implementation.
- No changes to unrelated playback engines or player features.
- Never claim successful compilation, FATE, AAR validation or physical playback without actual results.
