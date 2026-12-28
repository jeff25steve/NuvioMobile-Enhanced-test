# Isolated official ExoPlayer minified qualification

This is research only, not a production dependency change, release, or replacement
for the existing Android validation workflows.

The exact official Media3 1.11.1 progressive seek-retry correction was qualified in
run 52221380922 (PR #765, exact head c78486b284b1601bb57f981fb5ca1a719b131782):
two expected unpatched regression failures, then 10,098 patched host cases with
zero failures, and actual Full/Play Store debug runtime dependency verification,
strict Android host regression, signing and 16 KiB alignment. Use the already
qualified official-exoplayer-qualified-maven artifact 18019469578 from that run,
not a new build or arbitrary source repository. The exact artifact, source run,
repository, head, archive SHA and AAR/POM/module/manifest SHA values are pinned.

This workflow independently runs fresh Android host regression and both actual
optimized benchmark APKs against that exact artifact. It verifies runtime classpath
AAR, R8 mapping, non-debuggable/profileable manifest, baseline profile size,
signature, Sentry environment, native ABI and 16 KiB alignment. These are isolated
benchmark application builds with synthetic configuration, NOT production release
APKs. Source, ordinary Maven settings, credential handling, native decoder family,
R8 rules and normal app builds remain unchanged.

The source and actual debug-app research already succeeded. Reusing the exact
immutable artifact avoids repeating the 10k-test official source suite purely
because another app variant is being qualified. Evidence and APK files are uploaded
separately so raw host XML and mapping/APK hashes can be inspected without
downloading both large APKs together.

No shipping dependency substitution until the minified research and normal
production integration/security/provenance checks are explicitly qualified.
No physical-device playback or performance result is implied.
