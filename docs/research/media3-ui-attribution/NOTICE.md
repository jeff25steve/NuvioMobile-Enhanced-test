# Media3 UI 1.11.1 attribution-only qualification

This is an isolated research record, not a change to the application's Media3
dependency graph or a binary distribution release.

## AndroidX Media3 UI

Copyright The Android Open Source Project contributors (retained per source file).
Licensed under the Apache License, Version 2.0; the complete upstream license is
included as `LICENSE-AndroidX.txt`, exact Git blob
`d645695673349e3947e8e5ae42332d0ac3164cd7`.

Source: https://github.com/moneytoo/media/tree/7286492527b8db7116f56abe836cba62002e3029
(the pinned public Media3 1.11.1 source). No separate upstream UI NOTICE file
was found in this exact tree.

Nuvio backports the upstream RTL subtitle punctuation and span-preservation fix
from https://github.com/androidx/media/commit/72f611a96427a54dbd06961d31e984f2c3d6a42a
through `tools/media3/patches/1.11.1/0030-media3-bidi-utils-rtl-locale-span-preservation.patch`
within the existing ordered source patch series. The two modified files are
`libraries/ui/src/main/java/androidx/media3/ui/BidiUtils.java` and
`libraries/ui/src/test/java/androidx/media3/ui/BidiUtilsTest.java`. Their original
copyright and license headers are retained. The isolated qualification inserts
a prominent modification notice into their existing blank third header line,
without changing line count or functional code. It verifies the original exact
patch postimage and the two exact notice-only postimages. The rest of the
production patch series is unchanged.

## Bundled Roboto font

The UI AAR includes `res/font/roboto_medium_numbers.ttf` from the exact pinned
source (Git blob `b61ac79ddf1fb7fe0b90370806f6da05ac2ef8b3`, SHA-256
`acbf6c59d8c5765ffa9af2a839249e2800e0b107aad4045cf5c070765fa29322`).
Its embedded font metadata identifies Roboto Medium, version 2.137 (2017),
Copyright 2011 Google Inc. All Rights Reserved. No claim is made that this
numeric font file is an unmodified complete font family.

Historical Roboto 2 Apache License, Version 2.0:
https://github.com/googlefonts/roboto-2/blob/38062f4b4a0be4346d07a928408da21602545e9e/LICENSE
(exact Git blob `261eeb9e9f8b2b4b0d119366dda99c6fd7d35c64`), included in
`LICENSE-Roboto-2.txt`. Google's historical tester identifies release 2.137:
https://github.com/googlefonts/robototester/blob/7c4152a2fea8fe850b513cfd1a4fee3052d578e4/README.md
Do not substitute a later Roboto generation's license.

## Qualification limits

The independent earlier qualified artifact is run 52233601142,
job 161526772824, artifact 18026195489 from exact application head
`cdc9e2d15751b3fe61d938beb92faee4953b6636`.
The raw ZIP, artifact metadata, AAR SHA-256 and Git blob are verified before
cold compilation. The candidate must pass all 294 unique UI source cases with no skipped/failed cases (same exact identities as the prior qualified
source-test ZIP, run 51993670236, job 160757615485, artifact 17930442408,
head `6b46567fe0e43880b047d965db1070037b6fdc8c`) and all 15 focused BidiUtils tests
 with exactly matching identities, and the complete
AAR must remain byte-identical to the independently qualified baseline.

The qualified artifact keeps the original AAR bytes (which do not contain a
LICENSE/NOTICE payload). Any later application distribution must package these
exact license texts and readable UI notice in the APK and verify those exact
entries in the APK, in addition to the existing host, Full APK, manifest,
signing, provenance, baseline-profile and applicable native alignment gates.
The separate tracked artifact proposal does not yet change the source recipe,
dependency selection, app license assets, pipeline or app release.
