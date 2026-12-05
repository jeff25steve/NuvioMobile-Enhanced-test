This module is based on the AndroidX Media3 `decoder_ffmpeg` extension,
originally licensed under Apache-2.0. The upstream AndroidX copyright and
Apache-2.0 license headers are retained in the modified Java and native files.

Additional downmix behavior was adapted from Kodi (`xbmc/xbmc`), including the
FFmpeg/AudioEngine handling of center-mix defaults and metadata offsets,
explicit output channel layout selection, and downmix normalization.

- Kodi reference file:
  `xbmc/cores/AudioEngine/Engines/ActiveAE/ActiveAEResampleFFMPEG.cpp`
- Kodi reference snapshot:
  https://github.com/xbmc/xbmc/blob/9746df6d7de2503047417099e2dcd8ec5276db40/xbmc/cores/AudioEngine/Engines/ActiveAE/ActiveAEResampleFFMPEG.cpp
- Kodi code is licensed GPL-2.0-or-later and is compatible with GPL-3.0.
- The modified Nuvio decoder module is distributed under GPL-3.0-only.

The FFmpeg static libraries are built from FFmpeg commit
`64f08760e20e4b48b5278f1cc1f8829f3c198f5c` (the pinned `n6.1.7` release tag
snapshot) with GPL and nonfree components disabled. FFmpeg's LGPL license
notice is copied into the resulting AAR assets by the pinned build script.

The project-level GPL-3.0 license text is included in the AAR assets as
`LICENSE-GPL-3.0.txt`. The FFmpeg LGPL-2.1-or-later notice is included as
`LICENSE-LGPL-2.1.txt`.
