<p align="center">
  <img src="docs/banner.png" alt="Viewport: a calm, private Home for Google TV" width="100%">
</p>

<p align="center">
  <img alt="Google TV 14" src="https://img.shields.io/badge/Google%20TV-14-1E1A6E?style=flat-square">
  <img alt="minSdk 26" src="https://img.shields.io/badge/minSdk-26-1E1A6E?style=flat-square">
  <img alt="Launcher: no internet permission" src="https://img.shields.io/badge/launcher-no%20INTERNET-FFD9A8?style=flat-square&labelColor=1E1A6E">
  <img alt="MIT licence" src="https://img.shields.io/badge/licence-MIT-1E1A6E?style=flat-square">
</p>

<p align="center">
  <a href="https://prajwal-prathiksh.github.io/viewport/"><b>Website and live demo</b></a> ·
  <a href="#screenshots">Screenshots</a> ·
  <a href="#remote-controls">Remote</a> ·
  <a href="#what-is-on-the-tv">What is on the TV</a> ·
  <a href="#install-from-a-release">Install</a> ·
  <a href="#setup">Setup</a> ·
  <a href="#everyday-commands">Commands</a> ·
  <a href="#undo">Undo</a>
</p>

Viewport is a private launcher for a TCL 55QM6K running Google TV 14. Home shows a picture and a clock that takes
its colour from the artwork. Press **OK** for apps, **Up** for the forecast or **Down** for the current song.
The launcher has no internet permission. An optional [weather helper](apps/weather/README.md) fetches forecasts.

## Screenshots

<p align="center">
  <a href="docs/screenshots/walkthrough.mp4"><img src="docs/screenshots/walkthrough-poster.jpg" alt="Watch the Viewport walkthrough. Home at night with the app dock open." width="100%"></a><br>
  <sub><a href="docs/screenshots/walkthrough.mp4">▶ Watch the 45-second walkthrough</a> · Day and Night, the dock, Gallery, Atlas, Drift, three music visualizers and weather</sub>
</p>

| Day | Night |
|---|---|
| ![Day appearance with the date, clock, weather and music pill over Central Park in New York](docs/screenshots/home-day.webp) | ![Night appearance with the glass clock over a galaxy cluster](docs/screenshots/home-night.webp) |

Home changes pictures on its own. A caption appears when the picture changes. When a song starts, the music pill
shows its cover, title and artist. Long titles and artist names scroll in turn. **Hold OK** to keep the date,
weather, caption and music pill visible. Hold it again to unpin them. The choice survives a restart.

### Dock and panels

![Prime Video selected in the dock with its last-opened time on the left](docs/screenshots/dock.webp)

**Left** and **Right** move one outline across the fixed logos. When you stop, the name and last-opened time
fade in on the left. **OK** opens the selection immediately. **Back** closes the dock, or leave it idle for
6.5 seconds. The three icons on the right open Inputs, Settings and the app library.

| Inputs | Settings |
|---|---|
| ![Inputs panel with a connected HDMI receiver, AirPlay and More inputs](docs/screenshots/inputs.webp) | ![Viewport Settings with Auto appearance, clock format, temperature units and city](docs/screenshots/settings-panel.webp) |

Inputs lists sources and their connection status. **More inputs** reveals the remaining sources. In Settings,
choose Day, Night or Auto, a 12- or 24-hour clock, Celsius or Fahrenheit, and a city. Auto follows local sunrise
and sunset. City search works offline. The panel also shows the installed version and a shortcut to TV settings.

### Screensavers

| Gallery screensaver | Screensavers on **123** |
|---|---|
| ![Glass clock over the changing gallery](docs/screenshots/screensaver.webp) | ![Atlas selected between Gallery and Drift](docs/screenshots/scenes.webp) |

The gallery turns Home into a screensaver, cycling through pictures behind the clock. Night uses only dark
pictures, both on Home and in the gallery carousel. Press **123**, move **Left** or **Right** and press **OK**
to choose a screensaver. Each card remembers the last view of its scene.

| Atlas | Atlas photos |
|---|---|
| ![Sydney on the night globe beside the Opera House at sunset](docs/screenshots/atlas.webp) | ![Sydney Harbour in the open photo strip](docs/screenshots/album.webp) |

Atlas tours the places you've visited when the theme includes `places.json`. Use the arrows to travel,
**OK** to browse a place's photos and **Back** to return to the globe.

![Drift starship flying among the moons of a ringed planet](docs/screenshots/drift.webp)

In Drift, the lights on the ship's hull follow the music. **Back** returns from either scene to Home.

### Gallery and weather

| Gallery | Weather |
|---|---|
| ![Night gallery with Earthset selected between two dark pictures](docs/screenshots/gallery-night.webp) | ![Current conditions, hourly temperatures, daylight and the seven-day forecast](docs/screenshots/weather.webp) |

Press **Info** or **Menu** to browse the shuffled gallery. **OK** sets the centre picture. **Back** restores
the picture you started from. Press **Up** on Home to see the forecast and **Down** to return. A manual visit
stays open until you leave. Automatic visits last one picture interval by default.

### Now playing

| Orbit | Tide |
|---|---|
| ![Orbit wraps a ring of light around the album cover](docs/screenshots/orbit.webp) | ![Tide draws a wave of gold threads beside the cover](docs/screenshots/tide.webp) |

| Prism | Prism paused |
|---|---|
| ![Prism raises glass bars on both sides of the cover](docs/screenshots/prism.webp) | ![The bars dim when playback pauses](docs/screenshots/now-playing-paused.webp) |

Press **Down** with a track available and the cover moves from the pill into the full-screen player.
The cover supplies the colours and the audio output drives the spectrum. **Down** cycles through Orbit,
Tide and Prism. **Up** returns to Home. Viewport remembers the design and visual sync delay.

## Remote controls

| Where | Key | Action |
|---|---|---|
| Home | OK / hold OK | Open the dock / pin or unpin the four corners |
| Home | Left / Right | Previous / next picture |
| Home, Atlas or Drift | 123 | Choose a screensaver |
| Screensavers | Left / Right, then OK | Select and open a scene |
| Atlas | Arrows / OK | Travel between places / open the photo strip |
| Atlas photos | Left / Right / Back | Browse photos or return to the globe |
| Atlas or Drift | Back | Return to Home |
| Home or dock | Info or Menu | Open the gallery |
| Home or dock | Up / Down | Weather / Now playing. Down opens the gallery if there is no track |
| Dock | Left / Right, then OK | Move focus, then open the selected app or tool |
| Gallery | Left / Right or Up / Down | Move one picture or skip five |
| Gallery | OK / Back | Set the picture / cancel |
| Weather | Down or Back | Return to Home |
| Home or Now playing | Channel Up / Down | Next / previous track |
| Now playing | OK | Play or pause |
| Now playing | Left / Right | Seek 10 seconds when supported. Hold for repeated steps, increasing to 30 seconds after 1.8 seconds |
| Now playing | Down / Up | Next visualizer / return Home |
| Now playing | Hold OK, Info or Menu | Open visual sync |
| Visual sync | Left / Right | Adjust the delay by 20 ms within 0–600 ms |
| Visual sync | OK or Back | Save and close. Five seconds of inactivity also saves |
| Panels or Now playing | Back | Close the current panel or scene |

## What is on the TV

- **Launcher** (`com.viewport.tv`). Home, the gallery and the player run locally. A notification listener reads
  media sessions. Android’s Visualizer requires `RECORD_AUDIO` for the output mix. The launcher never opens a
  microphone, and CI checks for microphone APIs. The accessibility helper handles remote shortcuts.
- **Weather** (`com.viewport.weather`). A hidden helper sends the selected city’s coordinates rounded to two
  decimals to `api.open-meteo.com` over HTTPS. Only apps signed with the same key can read its provider.
- **Theme**. The public theme includes five paintings and the remote mappings for this TV. The optional
  [private theme](#a-private-theme-next-to-the-public-one) adds personal pictures and configuration.
- **Disabled packages**. [The debloat list](debloat.txt) records the packages that [Undo](#undo) re-enables.

## Install from a release

For Google TV or Android TV (Android 8 or later), download the signed APKs from the
[latest release](https://github.com/Prajwal-Prathiksh/viewport/releases/latest). Install them over ADB.
The screenshots show the source branch. Check the release notes for the features in each build.
Remote mappings and startup permissions depend on the TV firmware.

1. On the TV, turn on Settings → System → Developer options → Network debugging (or USB debugging), and note the
   TV's address.
2. Download the APKs and check them:
   ```sh
   gh release download --repo Prajwal-Prathiksh/viewport --pattern '*.apk' --pattern SHA256SUMS
   sha256sum -c SHA256SUMS
   export TV_HOST='<tv ip>'          # replace the placeholder with the address shown by the TV
   adb connect "$TV_HOST:5555"       # accept the prompt on the TV
   ```
3. Install the weather helper first, then the launcher. Android grants the launcher its weather permission only
   if the helper is already installed. Skip the first two commands if you do not want live weather.
   ```sh
   adb -s "$TV_HOST:5555" install -r viewport-weather-*.apk
   adb -s "$TV_HOST:5555" shell 'appops set com.viewport.weather AUTO_START allow; appops write-settings'   # TCL only
   adb -s "$TV_HOST:5555" install -r viewport-[0-9]*.apk
   ```
4. Start Viewport and check that Home appears before disabling the stock launcher. The commands below target
   Google TV. Android TV uses `com.google.android.tvlauncher` for its stock Home. If other accessibility services
   are enabled, enable Viewport’s remote helper in Settings to preserve them and skip the accessibility command.
   ```sh
   adb -s "$TV_HOST:5555" shell am start -W -n com.viewport.tv/.MainActivity
   # Continue only after confirming that Viewport opens.
   adb -s "$TV_HOST:5555" shell cmd package set-home-activity --user 0 com.viewport.tv/.MainActivity
   adb -s "$TV_HOST:5555" shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
   # The music pill and the Now playing scene read media sessions through a notification listener
   adb -s "$TV_HOST:5555" shell cmd notification allow_listener com.viewport.tv/com.viewport.tv.MediaListenerService
   # The remote's remapped buttons (replaces the list of enabled accessibility services)
   adb -s "$TV_HOST:5555" shell 'settings put secure enabled_accessibility_services com.viewport.tv/.HomeKeyService; settings put secure accessibility_enabled 1'
   # Android files the output visualizer under RECORD_AUDIO. The firmware can reset the app-op at boot.
   adb -s "$TV_HOST:5555" shell 'pm grant com.viewport.tv android.permission.RECORD_AUDIO; appops set com.viewport.tv RECORD_AUDIO ignore'
   ```
   With this repository checked out and `tools/venv` set up (see Setup), `launcher/build-and-install.sh` does step 4
   with checks and a rollback: put the launcher APK at `launcher/app/build/outputs/apk/release/app-release.apk`,
   then run `HOME_KEY_SERVICE=1 SKIP_BUILD=1 launcher/build-and-install.sh`. Grant the notification listener again after every install.
5. Add pictures. The APKs carry none, so Home starts on a plain background and the gallery is empty until a theme
   is pushed: `scripts/push_theme.sh` sends `theme/` (the public paintings and settings; it needs
   ImageMagick 7 with AVIF). See [Your own pictures](#your-own-pictures).

Later releases install over these with `adb install -r`, as long as both APKs come from releases: an APK signed with
another key (your own build) is refused as an update. To go back to the TV's own Home:
`adb -s "$TV_HOST:5555" shell pm enable com.google.android.apps.tv.launcherx`, or `tools/restore.sh` (see Undo).

## Setup

- JDK 17 and the Android SDK (platform 34, build-tools 34.0.0) at `~/Android/Sdk`.
- Python tools:
  `python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt`.
- ADB debugging on the TV: Settings, System, Developer options, Network debugging. Then
  `export TV_HOST='<tv ip>'`.

```sh
export JAVA_HOME=$HOME/.local/share/mise/installs/java/temurin-17.0.21.1+2
export ANDROID_HOME=$HOME/Android/Sdk
export PATH=$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH
```

### The signing key

Android installs an update only over an app signed with the same key, and the weather helper serves only apps
signed like itself (`READ_WEATHER` is a signature permission), so both apps on a TV must always be signed with one
key. This repository's own TV and its GitHub releases use the Viewport release key, kept outside the repository:

- the keystore at `~/.config/viewport/viewport-release.jks`;
- its settings in `~/.gradle/gradle.properties`:
  ```properties
  viewportKeystore=/home/<you>/.config/viewport/viewport-release.jks
  viewportKeystorePassword=<password>
  viewportKeyAlias=viewport
  ```
- the same keystore and password as the repository secrets `VIEWPORT_KEYSTORE_BASE64` and
  `VIEWPORT_KEYSTORE_PASSWORD`, for the release workflow.

Without the signing properties, Gradle falls back to the laptop’s debug key. Never install those builds on
the Viewport TV. Keep the release key and its password out of both repositories, logs and working directories.

### Releases

Pushing a tag `v<versionName>` (e.g. `v1.1`) runs `.github/workflows/release.yml`. It checks that the tag
matches `versionName` in both apps, builds and signs both release APKs, and publishes a GitHub release with them,
their SHA-256 sums, and notes written from the pull requests merged since the previous tag. `CHANGELOG.md` keeps the
same history in the repository.

## Everyday commands

```sh
# Style: format Java, shaders, shell and Python in place, or check them the way CI does (make dev installs the tools)
make format
make lint

# Launcher: check, build and install. HOME_KEY_SERVICE=1 keeps the remote's button helper on.
(cd launcher && ./gradlew --no-daemon testReleaseUnitTest lintRelease assembleRelease)
(cd launcher && HOME_KEY_SERVICE=1 SKIP_BUILD=1 ./build-and-install.sh)
adb -s "$TV_HOST:5555" shell cmd notification allow_listener com.viewport.tv/com.viewport.tv.MediaListenerService

adb -s "$TV_HOST:5555" shell 'dumpsys activity activities | grep mFocusedApp'
adb -s "$TV_HOST:5555" shell settings get secure enabled_accessibility_services

# Theme: build theme/ (plus private/theme/ when present) into build/theme/, sync what changed by adb, restart Home
scripts/push_theme.sh

# Weather helper: check, build and install (before the launcher; see apps/weather/README.md)
(cd apps/weather && ./gradlew --no-daemon testDebugUnitTest lintDebug assembleRelease)
adb -s "$TV_HOST:5555" install -r apps/weather/app/build/outputs/apk/release/app-release.apk
```

## Undo

- **Apps:** `tools/restore.sh debloat.txt com.google.android.apps.tv.launcherx` re-enables every package on the
  list and brings back Google's Home. Run it from the repo root.
- **Look:** `tools/theme.sh --reset` removes the theme.
- **Backups:** `scripts/backup.sh` commits the TV’s packages, settings and properties in `private/backup/`. It pushes if a remote is configured.

## Closing ADB

1. Switch off Wireless debugging and Network debugging on the TV, and revoke the USB debugging authorisations.
2. Restart the TV.
3. `tools/adb-closed.py <tv ip>` must report port 5555 closed.

## Layout

| Path | Contents |
|---|---|
| `site/` | Static website, remote preview and [music credits](site/CREDITS.md) |
| `launcher/` | The launcher (plain Java, `minSdk` 26) and `build-and-install.sh` |
| `apps/weather/` | The weather helper |
| `theme/` | `config.json`, `gallery/<collection>/` (art and optional `captions.json`), `wallpapers/`, and `CREDITS.md` |
| `tools/` | cleanyourtv's ADB client and scripts: install, theme push, disable and restore, bench and trace |
| `scripts/` | Viewport's own scripts |
| `notes/` | What we learned about this TV: remote keycodes, Now playing, the volume panel |
| `debloat.txt` | The list of packages disabled on this TV |
| `private/` | Git-ignored: the owner's own repository (backups, personal theme, full gallery). See below |
| `build/` | Git-ignored: build output, including `build/theme/`, the merged theme sent to the TV |
| `docs/banner.png`, `docs/screenshots/` | The banner and the pictures in this README |
| `scratch/` | Git-ignored working files: screenshots, logs, one-off scripts |

## Website

Build the same static files as GitHub Pages with Node.js 22 or newer. No package install is needed.
From the repository root run

```sh
out="scratch/$(date -u +%F)-pages/site"
node scripts/build_site.mjs "$out"
python3 -m http.server 8081 --bind 127.0.0.1 --directory "$out"
```

Open [the local preview](http://localhost:8081/). Rebuild after editing the site or its inputs.
The build uses the release version, public theme, README media and launcher assets.
When a change affects the demo, update the page and check the remote in the same PR.

The interactive preview runs in the browser. WebGL 2 renders the launcher's shaders with browser
controls, sample artwork and an illustrative flight path. Home uses the browser clock. The forecast
is sample data. The remote, music cards, radar and dock approximate Android's UI and cannot launch
apps. Browsers without WebGL 2 show the reviewed TV captures for those scenes. Audio selected from
the device stays in the browser.

## Slideshow and forecast

Home skips the weather visit if the forecast is missing or stale. The weather level requires OpenGL ES 3 and a
forecast less than three hours old. Times and temperatures follow the clock and unit choices in Settings.

Set these keys in `theme/config.json`. Values outside the ranges use the defaults.

| Key | Default | Effect |
|---|---|---|
| `gallery_seconds` | 50 | Seconds per picture (30–600) |
| `gallery_weather` | true | Enable manual and automatic weather visits |
| `gallery_weather_every` | 5 | Automatic picture changes between visits (2–50) |
| `gallery_weather_pictures` | 1 | Automatic visit length in multiples of `gallery_seconds` (1–10) |
| `gallery_calm_motion` | false | Disable depth motion during weather transitions |

The [sky texture generators](scripts/weather-textures/README.md) produce the bundled WebP assets.
Forecast data by [Open-Meteo](https://open-meteo.com/), licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

## Your own pictures

Create one folder per collection under `theme/gallery/`.

- Add AVIF, JPEG, PNG or WebP pictures at any size.
- Optionally add a `captions.json` with a display label and each picture's title and line, like
  `theme/gallery/landscape-masters/captions.json`. A picture without a caption is titled from its file name.
- Add each picture's credit and licence to the theme's `CREDITS.md`.

`scripts/build_theme.py` does the rest: it crops each picture to 1920×1080 with even sides, as AVIF, and measures
its brightness. The merged files live in `build/theme/gallery/` alongside `gallery.json`. Home reads this gallery.

## A private theme next to the public one

`private/` is git-ignored here, and is meant for a separate, private git repository: clone it there. It holds:
- `private/theme/config.json`: keys that replace the public ones, such as `weather_city` and `input_labels`;
- `private/theme/gallery/<collection>/`: collections added to the public ones; a file with the same name wins;
- `private/theme/wallpapers/`: when it has any pictures, they replace the public wallpapers;
- `private/backup/`: what `scripts/backup.sh` writes.

`scripts/push_theme.sh` merges the two themes on every push. Without `private/`, the TV gets the public theme.

## Licence and credits

Viewport builds on [cleanyourtv](https://github.com/Gathin23/cleanyourtv) by Gathin23. Both use the [MIT licence](LICENSE).
- **Fonts and icons:** licensed as stated in `launcher/FONT-LICENSE-OFL.txt` and
  `launcher/ICONS-LICENSE-FLUENT-EMOJI.txt`.
- **Pictures:** the [public theme credits](theme/CREDITS.md) list the source and licence for each picture in the public theme, and for the screensavers' Earth textures.
