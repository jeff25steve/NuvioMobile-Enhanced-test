# Attribution and modification notice

The reproducibly built local Maven publication contains AndroidX Media3 ExoPlayer
1.11.1 from the official AndroidX Media source commit
`8c6678b657ede1e7883fc164ef73ed483c7796c3`, distributed under the Apache
License, Version 2.0. See the accompanying exact upstream [Apache License](media3-exoplayer.txt)
and the copyright/license headers in the included source JAR.

Nuvio's publication modifies the official progressive retry-position
implementation and tests using the documented upstream correction
[9cd61d99](https://github.com/androidx/media/commit/9cd61d9914c16657bde0396a60b285b16e0ca67f)
adapted to the pinned 1.11.1 source. The canonical production patches
`0031-exoplayer-progressive-retry-position.patch` and
`0032-exoplayer-modification-notices.patch` were copied byte-for-byte from
the independently qualified `tools/media3/official-exoplayer-attribution-research/`
record; the preparation script verifies their hashes and reproduces the publication. This is not a new official AndroidX release,
and the AndroidX project is not represented as a sponsor or endorser.
