# Viewport

Private launcher, theme and helpers for one TCL 55QM6K (G08, Google TV 14, SDK 34). Read [README.md](README.md)
for commands and `private/REQUIREMENTS.md` for owner decisions when the private checkout is present.

## Privacy and network

- The launcher, including Home, gallery and screensaver, stays offline forever. No `INTERNET` permission,
  network libraries, analytics or telemetry.
- Internet data belongs in a separate hidden app with only `INTERNET`. Ask the owner before adding a host.
  Use one named HTTPS host per helper and document it in its README. Send nothing identifying the TV, owner
  or network. Expose data only through a provider guarded by a signature-level permission.
- No identifiers in commits, notes or captures, including Wi-Fi names, account emails, serial numbers,
  MAC addresses, Android IDs and ADB keys. Never capture TV Settings showing an account, email or network
  name. Delete accidental captures immediately. Use `<tv ip>` in docs and neutral examples such as Greenwich
  in public code, docs and tests.
- `private/` is a separate, ignored repository. Never copy its data or pictures into public files, including
  names, places, coordinates, addresses, emails or photos in `docs/screenshots/`. Use `git -C private` for its
  commits. Never stage it in the public repository.
- Ask before any outward-facing action, including GitHub pushes, repository deletion or renaming, and changes
  to how the TV reaches the network. `scripts/backup.sh` pushes when the private repository has a remote.

## Working files and environment

- Put **all** working files in a dated folder under the ignored repository-root `scratch/`, for example
  `mkdir -p scratch/2026-12-12-dock/`. Direct each tool there, including for one-off scripts, downloads,
  pulled APKs, dex dumps, logs, notes, traces, benchmarks, screenshots and recordings. Never use `/tmp`,
  OS temp folders or tool temp directories. Never stage scratch files.
- Only the README’s reviewed TV media belongs in `docs/screenshots/`. Update it only at the owner's request
  after checking every image for privacy. PNGs are ignored outside app resources as a backstop.
- Record durable findings with numbers in `notes/` or `private/REQUIREMENTS.md`. Keep raw data in scratch.
  Add dated owner decisions to `private/REQUIREMENTS.md`.
- JDK 17 uses `export JAVA_HOME=~/.local/share/mise/installs/java/temurin-17.0.21.1+2`. The mise shim has
  no default. Android SDK is at `~/Android/Sdk`. Use `~/Android/Sdk/platform-tools/adb -s "$TV_HOST:5555"`.
  Python tools use `tools/venv` and the scripts call cleanyourtv’s ADB client, `tools/tv.py`.
- ADB is open only during owner sessions. If the TV does not answer, report it and stop. Never retry in a loop.
  Keep waits under about 60 seconds, polling long jobs in short steps instead of blocking.

## TV safety

- One operation at a time. Never overlap pushes or install during a theme or gallery push. Get owner approval
  for every gallery picture before sending it to the TV.
- Disable only with `pm disable-user --user 0`. Never uninstall, root or flash. Keep changes reversible with
  `tools/restore.sh debloat.txt com.google.android.apps.tv.launcherx`.
- Never disable Android core packages, including SystemUI, shell, settings, providers and the permission
  controller. Never start factory or test packages, even to inspect them. Use the guards in `tools/disable.sh`.
- Leave Disney+, the Disney+ key (Blu-ray on HDMI 1) and the stock volume panel alone. Volume keys never
  reach accessibility services, and holding volume loses repeat while the helper filters keys.
- Install only release builds signed with the Viewport release key. Debug signatures break upgrades and
  mismatched signatures block weather. Keep the keystore and password out of both repos, scratch and logs.
- Every launcher install uses `HOME_KEY_SERVICE=1 launcher/build-and-install.sh` to preserve remote mappings
  (tv+ → Spotify, TV → Inputs, Netflix, Prime Video and Apple TV). After each install run the listener grant
  and checks below. Confirm MainActivity is focused, HomeKeyService is enabled **and bound**, and the listener
  is granted. Expect `com.viewport.tv/.MainActivity`, `com.viewport.tv/.HomeKeyService` and
  `com.viewport.tv/com.viewport.tv.MediaListenerService` respectively.

```sh
adb -s "$TV_HOST:5555" shell cmd notification allow_listener com.viewport.tv/com.viewport.tv.MediaListenerService
adb -s "$TV_HOST:5555" shell 'dumpsys activity activities | grep mFocusedApp'
adb -s "$TV_HOST:5555" shell settings get secure enabled_accessibility_services
adb -s "$TV_HOST:5555" shell dumpsys accessibility
adb -s "$TV_HOST:5555" shell settings get secure enabled_notification_listeners
```

## Where things are

| Path | Purpose |
|---|---|
| `site/` | Static Pages source. Update the preview in the same PR when a change affects it. Build with `scripts/build_site.mjs` as described in README. Only public media and launcher assets belong in the build. |
| `launcher/` | Plain Java, minSdk 26, AndroidX RecyclerView and DynamicAnimation. `com.viewport.tv` contains AmbientHome, DockFocus, PictureRoll, WeatherLevel, NowPlayingActivity and HomeKeyService. Defaults in `app/src/main/res/values/config.xml` accept theme overrides. |
| `apps/weather/` | `com.viewport.weather`, Open-Meteo only. See its README for the provider contract. TCL’s TclAppBoot requires `appops set com.viewport.weather AUTO_START allow`. |
| `theme/`, `private/theme/` | `config.json`, `gallery/<collection>/` with optional `captions.json`, and `wallpapers/`. Credit and license every picture in its own theme’s `CREDITS.md` in the same commit. |
| `build/theme/` | Generated by `scripts/build_theme.py` from both themes. Never edit `gallery/<collection>--<name>.avif` or `gallery/gallery.json` by hand. |
| `scripts/` | Use `push_theme.sh` and its `sync_dir.sh` for changed files. `tools/theme.sh` resends all wallpapers as base64. Also contains backups, shader checks and weather texture generators. |
| `tools/` | ADB, transfer, disable, restore, recovery, checks, benchmark and trace tools, first taken from cleanyourtv. |
| `notes/`, `private/` | Firmware and remote findings, Now playing and volume notes. Owner decisions, backups and personal theme stay private. |

## Verification

- Run `make format` before committing; `make lint` must pass (Spotless, clang-format, shfmt, shellcheck, ruff).
- In `launcher/` run `./gradlew --no-daemon testReleaseUnitTest lintRelease assembleRelease`. Require zero lint errors.
- In `apps/weather/` run `./gradlew --no-daemon testDebugUnitTest lintDebug assembleRelease`. Install
  `app/build/outputs/apk/release/app-release.apk`.
- Verify on the real TV. Inspect a zoomed scratch capture of every visual change. Ask the owner to test
  accessibility mappings on the physical remote and explain the expected result. Injected keys bypass the helper.
- Back speed claims with numbers. Reset `dumpsys gfxinfo com.viewport.tv` before measuring janky frames or
  compare runs with `tools/bench.py`. Android draws at 1080p and scales to 4K in one 60 Hz mode. Only HDMI
  supports 144 Hz. Gallery AVIFs need even dimensions (1920×1080 cover crops) and take about 250–320 ms to decode.

## Code and documentation

- Apply these rules to new and edited code once understood. Leave unrelated files alone. Start each file with
  its purpose in Java class Javadoc, a Python module docstring or a shell header including `Usage:`.
- Give every class, method and function a concise doc comment unless its name and short body suffice, including
  simple overrides, getters and clearly named tests. Document nontrivial changes in the same edit.
- Explain contracts, threading, lifecycle, ownership, missing helpers, firmware quirks, privacy and performance
  limits. Keep comments beside the behaviour. Explain the reason for a surprising choice without repeating
  the signature or implementation. For example, `// The TV’s AVIF decoder rejects odd dimensions.`
- Before committing, make comments, messages and current docs stand alone. Use technical names and present
  behaviour. Omit experiment names, change narratives, conversations and decorative measurements. Keep
  numbers only with conditions that justify limits. Explain why alternatives fail when relevant. Cite stable
  sources only when the comment alone cannot explain the decision. History belongs in commits and dated decisions.

## Git and releases

- Branch from `main` as `<kind>/<topic>`, for example `fix/dock-focus`. Never commit directly to `main`.
  Stage only your own files. Commit locally with `area: what changed` in plain words (launcher, weather, theme,
  tools, scripts, notes or docs). In one or two sentences explain the change and the TV check.
- Every change goes through a PR. Add a plain line under Unreleased in `CHANGELOG.md` (Added, Changed or Fixed).
  Ask before pushing or opening a PR. Only the owner reviews and merges. CI (`.github/workflows/ci.yml`) must be green for the launcher,
  weather, shaders, ruff and shellcheck as applicable. CI cannot replace TV checks.
- In the release PR raise `versionName` and `versionCode`, match both apps and move Unreleased under a dated
  version heading. Tag `v<versionName>` on main to match `launcher/app/build.gradle` and the Settings inlay.
  GitHub release notes and the changelog use PRs merged since the previous tag.
