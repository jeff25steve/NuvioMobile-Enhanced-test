# Attribution-only official ExoPlayer qualification

Prior #765/#813 independently qualified and reproduced the functional
correction; this research adds one prominent per-file notice on the
existing blank header line of each of the three changed source/test files.
No production dependency configuration changes. Fresh pinned official
source publication must have identical AAR/POM, exactly two notice
replacements in source JAR content with unchanged inventory, order and
archive metadata, and module metadata differing only in recomputed source
size and fingerprints. Each functional postimage is independently checked
byte-for-byte after reversing its one notice line. The four newly built
candidate files are retained alongside the exact upstream license and
modification notice. Fresh official full source tests, app host regression,
both APKs/provenance, optimized APK and physical-device qualification
remain required before release. The prior qualified artifact is a read-only
comparison oracle, not a build input.
