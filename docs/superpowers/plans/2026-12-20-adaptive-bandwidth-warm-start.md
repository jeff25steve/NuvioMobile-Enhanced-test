# Adaptive playback bandwidth warm start

## Goal
Use only measured, sufficiently confident playback bandwidth estimates to seed the next ExoPlayer adaptive session. Preserve Media3's existing default estimate whenever history is missing, stale, weak, or belongs to a different network type.

## Design
- Keep a bounded, process-memory-only history per Media3 network type.
- Learn only from Media3 bandwidth estimates backed by meaningful transfer size and load duration.
- Do not treat the meter's initial/default estimate as measured: each player instance first waits until Media3's estimator has accumulated its own 512 KiB or 2-second evidence window; reset the gate on transport changes.
- Use a lower-confidence percentile of the recent window, with a two-sample fast-downshift guard and slow recovery as high estimates accumulate.
- Expire samples after ten minutes; never persist URLs, hosts, content identifiers, or bandwidth history to disk.
- Supply the result through Media3 1.11.0+'s InitialBitrateSupplier. Return C.TIME_UNSET when confidence is insufficient so Media3 retains its own network-specific defaults.
- Do not change buffer durations, track-selection policy, current playback, progressive source logic, or network/provider requests.

## Test-first cases
- Insufficient or malformed samples do not produce a learned estimate.
- Three meaningful samples produce a conservative, reproducible estimate.
- Repeated low estimates downshift quickly; a single low sample cannot collapse the estimate.
- One high sample cannot immediately erase a low-confidence history.
- Network types remain isolated.
- Stale and out-of-order observations are rejected/reset.
- Startup/default meter callbacks and network-reset callbacks cannot seed history.
- The history remains bounded.

## Verification
- Run Android host regression and Media3 checks through the PR workflows.
- Run the full Android debug build for the exact PR head.
- Do not merge until required checks are green and review confirms the supplier only seeds startup estimates.