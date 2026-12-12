# materialcolor

The parts of Google's [Material Color Utilities](https://github.com/material-foundation/material-color-utilities)
(Java, commit `e7dd2e6`) that pick a theme colour from an image: the HCT colour space (`hct/`), the Celebi
quantizer (`quantize/`), the colour scorer (`score/`) and their helpers (`utils/`). It is the algorithm Android uses
to take an accent from the wallpaper. `NowPlayingTrack.palette()` uses it to take the scene's accent from the cover.

The files are unchanged except for their package names, under the Apache License 2.0 in `LICENSE`. Material
Components for Android ships the same code, but marks it internal to that library.
