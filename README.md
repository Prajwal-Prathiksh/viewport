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
  <a href="#what-is-on-the-tv">What is on the TV</a> ·
  <a href="#install-from-a-release">Install</a> ·
  <a href="#setup">Setup</a> ·
  <a href="#everyday-commands">Commands</a> ·
  <a href="#undo">Undo</a>
</p>

A calm, private Home screen for one TV: a TCL 55QM6K (G08) on Google TV 14. Home is a slow art gallery: one picture
at a time under a clock tinted by it, with a smoked-glass dock of app logos a press away, live weather one level up,
a full-screen Now playing scene one level down, and Day, Night and Auto looks.
The launcher itself has no internet access.

**[Try it in your browser](https://prajwal-prathiksh.github.io/viewport/):** the website has the walkthrough, the
install steps, and an interactive demo of Home, the gallery and the Now playing scene.

Viewport is built on [cleanyourtv](https://github.com/Gathin23/cleanyourtv) (MIT, by Gathin23): its launcher, its
debloat method and the tools that drive the TV over ADB. This repository keeps only what this TV needs.

## Screenshots

<p align="center">
  <img src="docs/screenshots/now-playing-waveform.webp" alt="The Now playing scene: the equalizer mesh moving with the song" width="100%">
</p>

<p align="center">
  <a href="docs/screenshots/walkthrough.mp4"><img src="docs/screenshots/walkthrough-poster.jpg" alt="A 30-second walkthrough: Home, the gallery and Now playing, by day and by night" width="100%"></a><br>
  <sub><a href="docs/screenshots/walkthrough.mp4">▶ Watch the 30-second walkthrough</a>: Home, the gallery and Now playing, by day and by night</sub>
</p>

| | |
|---|---|
| ![Home, Day](docs/screenshots/home-day.jpg) | ![Home, Night](docs/screenshots/home-night.jpg) |
| **Home, Day:** the glass dock and Now playing card, lit by the picture behind them; live weather | **Home, Night:** the warm Ember palette after sunset |
| ![Gallery, Day](docs/screenshots/gallery-day.jpg) | ![Gallery, Night](docs/screenshots/gallery-night.jpg) |
| **Gallery and screensaver:** Up from the dock, or after 5 minutes idle; glass digits tinted from the picture, the song beside the caption, and now and then a slow band of light | **Gallery at night:** the warm palette; the night filter prefers dark pictures |
| ![Settings panel](docs/screenshots/settings-panel.jpg) | ![Inputs](docs/screenshots/inputs.jpg) |
| **Settings panel:** Appearance (Auto, Day or Night), clock, units, city, and the version under a breathing Leo | **Inputs:** connected HDMI ports with their devices, AirPlay, more inputs |
| ![Now playing](docs/screenshots/now-playing.jpg) | ![Now playing, paused](docs/screenshots/now-playing-paused.jpg) |
| **Now playing:** OK on the card; the scene grows out of the card's glass, the cover flies in, and the mesh follows the song's bass, mids and treble | **Paused:** OK again; the scene turns grey, the mesh freezes, and a glint crosses it |

## What is on the TV

| Part | What it is | Network |
|---|---|---|
| Launcher (`launcher/`, package `com.viewport.tv`) | Home (the picture, clock, dock, music pill and gallery carousel), the weather level, the full-screen Now playing scene with its equalizer, the Inputs list, the settings panel, the remote's button remaps (through its accessibility helper) | none: no `INTERNET` permission. It holds `RECORD_AUDIO` only for the equalizer's Visualizer on the output mix; no code in it opens a microphone, and CI checks that |
| Weather helper (`apps/weather/`, `com.viewport.weather`) | A hidden app (no launcher entry) that fetches the weather for the chosen city and hands it to the launcher through a signature-protected provider | `api.open-meteo.com` only |
| Theme (`theme/`) | `config.json` (every launcher setting for this TV), the gallery in collection folders, and Home's wallpapers. The default is five public-domain paintings | n/a |
| Debloat list (`debloat.txt`) | The 25 packages disabled on this TV (disabled, never uninstalled) | n/a |

## Install from a release

The quickest way onto a Google TV or Android TV (Android 8 or later): the signed APKs from the
[latest release](https://github.com/Prajwal-Prathiksh/viewport/releases/latest), installed over ADB. Nothing needs
building. It is made for the TCL 55QM6K; on other TVs it runs, but some remote buttons and the TCL-only steps
don't apply.

1. On the TV, turn on Settings → System → Developer options → Network debugging (or USB debugging), and note the
   TV's address.
2. Download the APKs and check them:
   ```sh
   gh release download --repo Prajwal-Prathiksh/viewport --pattern '*.apk' --pattern SHA256SUMS
   sha256sum -c SHA256SUMS
   adb connect <tv ip>:5555          # accept the prompt on the TV
   ```
3. Install the weather helper first, then the launcher. Android grants the launcher its weather permission only
   if the helper is already installed. The helper is optional; without it Home has no weather line.
   ```sh
   adb -s <tv ip>:5555 install -r viewport-weather-*.apk
   adb -s <tv ip>:5555 shell 'appops set com.viewport.weather AUTO_START allow; appops write-settings'   # TCL only
   adb -s <tv ip>:5555 install -r viewport-[0-9]*.apk
   ```
4. Make Viewport the Home screen and turn on its helpers. Google TV has no setting to choose a launcher, so its own
   Home (`com.google.android.apps.tv.launcherx`; `com.google.android.tvlauncher` on Android TV) is disabled, never
   uninstalled:
   ```sh
   adb -s <tv ip>:5555 shell cmd package set-home-activity --user 0 com.viewport.tv/.MainActivity
   adb -s <tv ip>:5555 shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
   # The music pill and the Now playing scene read media sessions through a notification listener
   adb -s <tv ip>:5555 shell cmd notification allow_listener com.viewport.tv/com.viewport.tv.MediaListenerService
   # The remote's remapped buttons (replaces the list of enabled accessibility services)
   adb -s <tv ip>:5555 shell 'settings put secure enabled_accessibility_services com.viewport.tv/.HomeKeyService; settings put secure accessibility_enabled 1'
   # The Now playing scene's equalizer reads the output mix (a Visualizer, filed under RECORD_AUDIO); the app-op set
   # to ignore after the grant keeps any microphone unreadable, and the Visualizer working
   adb -s <tv ip>:5555 shell 'pm grant com.viewport.tv android.permission.RECORD_AUDIO; appops set com.viewport.tv RECORD_AUDIO ignore'
   ```
   With this repository checked out and `tools/venv` set up (see Setup), `launcher/build-and-install.sh` does step 4
   with checks and a rollback: put `viewport-1.5.apk` at `launcher/app/build/outputs/apk/release/app-release.apk`,
   then run `TV_HOST=<tv ip> HOME_KEY_SERVICE=1 SKIP_BUILD=1 launcher/build-and-install.sh`.
5. Add pictures. The APKs carry none, so Home starts on a plain background and the gallery is empty until a theme
   is pushed: `TV_HOST=<tv ip> scripts/push_theme.sh` sends `theme/` (the public paintings and settings; it needs
   ImageMagick 7 with AVIF). See [Your own pictures](#your-own-pictures).

Later releases install over these with `adb install -r`, as long as both APKs come from releases: an APK signed with
another key (your own build) is refused as an update. To go back to the TV's own Home:
`adb -s <tv ip>:5555 shell pm enable com.google.android.apps.tv.launcherx`, or `tools/restore.sh` (see Undo).

## Setup

- JDK 17 and the Android SDK (platform 34, build-tools 34.0.0) at `~/Android/Sdk`.
- Python tools:
  `python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt`.
- ADB debugging on the TV: Settings, System, Developer options, Network debugging. Then
  `export TV_HOST=<tv ip>`.

```sh
export JAVA_HOME=$(mise where java@temurin-17) ANDROID_HOME=$HOME/Android/Sdk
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

**Building on your own laptop:** you don't need this key. Without these properties both release builds are signed
with your laptop's debug key (`~/.android/debug.keystore`), which works the same way as long as both apps on your
TV come from the same laptop. A build signed with a different key than the installed apps is refused as an update;
then uninstall both apps once and install them again (their settings reset; `scripts/push_theme.sh` restores the
theme). That is also what losing the release key costs.

### Releases

Pushing a tag `v<versionName>` (e.g. `v1.1`) runs `.github/workflows/release.yml`. It checks that the tag
matches `versionName` in both apps, builds and signs both release APKs, and publishes a GitHub release with them,
their SHA-256 sums, and notes written from the pull requests merged since the previous tag. `CHANGELOG.md` keeps the
same history in the repository.

## Everyday commands

```sh
# Launcher: check, build and install. HOME_KEY_SERVICE=1 keeps the remote's button helper on.
(cd launcher && ./gradlew --no-daemon testReleaseUnitTest lintRelease assembleRelease)
(cd launcher && HOME_KEY_SERVICE=1 ./build-and-install.sh)
adb -s $TV_HOST:5555 shell cmd notification allow_listener com.viewport.tv/com.viewport.tv.MediaListenerService

# Theme: build theme/ (plus private/theme/ when present) into build/theme/, sync what changed by adb, restart Home
scripts/push_theme.sh
# Back up the TV's state into private/backup/, commit it there, and push the private repo
scripts/backup.sh

# Weather helper: check, build and install (before the launcher; see apps/weather/README.md)
(cd apps/weather && ./gradlew --no-daemon testDebugUnitTest lintDebug assembleRelease)
adb -s $TV_HOST:5555 install -r apps/weather/app/build/outputs/apk/release/app-release.apk
```

## Undo

- **Apps:** `tools/restore.sh debloat.txt com.google.android.apps.tv.launcherx` re-enables every package on the
  list and brings back Google's Home. Run it from the repo root.
- **Look:** `tools/theme.sh --reset` removes the theme.
- **Backups:** `scripts/backup.sh` saves the TV's packages, settings and getprop into `private/backup/`.

## Closing ADB

1. Switch off Wireless debugging and Network debugging on the TV, and revoke the USB debugging authorisations.
2. Restart the TV.
3. `tools/adb-closed.py <tv ip>` must report port 5555 closed.

## Layout

| Path | Contents |
|---|---|
| `launcher/` | The launcher (plain Java, `minSdk` 26) and `build-and-install.sh` |
| `apps/weather/` | The weather helper |
| `theme/` | `config.json`, `gallery/` (AVIF and `gallery.json`), `wallpapers/`, and `CREDITS.md` |
| `tools/` | cleanyourtv's ADB client and scripts: install, theme push, disable and restore, bench and trace |
| `scripts/` | Viewport's own scripts |
| `notes/` | What we learned about this TV: remote keycodes, Now playing, the volume panel |
| `debloat.txt` | The list of packages disabled on this TV |
| `private/` | Git-ignored: the owner's own repository (backups, personal theme, full gallery). See below |
| `build/` | Git-ignored: build output, including `build/theme/`, the merged theme sent to the TV |
| `docs/banner.png`, `docs/screenshots/` | The banner and the pictures in this README |
| `scratch/` | Git-ignored working files: screenshots, logs, one-off scripts |

## Home, gallery and weather

Home shows one gallery picture at a time and changes it by itself; a picture's caption shows for a few seconds
after it changes, and the music pill does the same when the track changes.

| Key on Home | What it does |
|---|---|
| OK | Raises the dock: the apps, then Inputs, Settings and the App library |
| Hold OK | Pins the date, weather, music pill and caption in their corners until held again; the choice is saved |
| Left, Right | The previous or next picture |
| Info, Menu | The gallery, a carousel of every picture; OK sets the one in front |
| Up | The weather level; Down returns |
| Down | The Now playing scene; Up returns |
| Channel Up, Down | The next or previous track, with only the music pill showing |

In the Now playing scene, Down switches between its three designs (Orbit, Tide and Prism), Left and Right seek
through the track, OK plays or pauses, and holding OK opens the visual-sync control. Long titles scroll there and
in the music pill.

Left and Right also restart the count between automatic weather visits. A manual visit stays open until you
leave.

The sky follows the helper's current conditions. The hours and sunrise and sunset times follow the launcher's
clock format, and temperatures its units. Night appearance dims the whole level. The gallery skips the weather
when the helper has no forecast, when the forecast is three hours old or more, or when the TV lacks OpenGL ES 3.
The launcher itself has no network access.

Set these keys in `theme/config.json`. Values outside the ranges use the defaults.

| Key | Default | Effect |
|---|---|---|
| `gallery_seconds` | 50 | Picture dwell in seconds (30–600), with slight variation |
| `gallery_weather` | true | Enable manual and automatic weather visits |
| `gallery_weather_every` | 5 | Automatic picture changes between visits (2–50) |
| `gallery_weather_pictures` | 1 | Automatic visit length in multiples of `gallery_seconds` (1–10) |
| `gallery_calm_motion` | false | Use fades without depth moves or picture drift |

The [sky texture generators](scripts/weather-textures/README.md) produce the bundled WebP assets.
Forecast data by [Open-Meteo](https://open-meteo.com/), licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

## Your own pictures

The gallery is made of collections, one folder each, under `theme/gallery/`. Add a collection by adding a folder:
- put pictures in it as AVIF, JPEG, PNG or WebP, at any size;
- optionally add a `captions.json` with a display label and each picture's title and line, like
  `theme/gallery/landscape-masters/captions.json`. A picture without a caption is titled from its file name;
- add each picture's credit and licence to the theme's `CREDITS.md`.

`scripts/build_theme.py` does the rest: it crops each picture to 1920×1080 with even sides, as AVIF, and measures
its brightness for the night filter. It also lists every collection in `gallery.json`, so the launcher can show
them by name. Home's wallpapers are the pictures in `theme/wallpapers/`, titled in `captions.txt`.

## A private theme next to the public one

`private/` is git-ignored here, and is meant for a separate, private git repository: clone it there. It holds:
- `private/theme/config.json`: keys that replace the public ones, such as `weather_city` and `input_labels`;
- `private/theme/gallery/<collection>/`: collections added to the public ones; a file with the same name wins;
- `private/theme/wallpapers/`: when it has any pictures, they replace the public wallpapers;
- `private/backup/`: what `scripts/backup.sh` writes.

`scripts/push_theme.sh` merges the two themes on every push. Without `private/`, the TV gets the public theme.

## Licence and credits

MIT, the same as cleanyourtv: see `LICENSE`.
- **Fonts and icons:** licensed as stated in `launcher/FONT-LICENSE-OFL.txt` and
  `launcher/ICONS-LICENSE-FLUENT-EMOJI.txt`.
- **Pictures:** every gallery picture and wallpaper is credited, with its licence, in `theme/CREDITS.md`.
