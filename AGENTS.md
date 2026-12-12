# AGENTS.md

Guidance for coding agents working in this repository: Viewport, a private launcher, theme and helper apps for
one TV, a TCL 55QM6K (G08, Google TV 14 / SDK 34). The work happens on the real TV over ADB. Start with
[README.md](README.md) for the commands. The owner's decisions are in `private/REQUIREMENTS.md`, when the private
repository is checked out.

## Rules that are not negotiable

### Privacy and the network

- **The launcher has no internet access, and never will.** No `INTERNET` permission, no network library, no
  analytics, no telemetry. The screensaver and gallery live inside the launcher and follow the same rule.
- **A feature that needs data from the internet gets its own hidden helper app**, like `apps/weather`:
  - it has only the `INTERNET` permission;
  - it talks to one named HTTPS host;
  - it sends nothing that identifies the TV, the owner or the network;
  - it hands its data over through a provider protected by a signature-level permission.

  Name the host in the helper's README, and ask the owner before adding a host.
- **No identifiers in commits, notes or screenshots:** no Wi-Fi names, account emails, serial numbers, MAC
  addresses, Android IDs or ADB keys. In docs, write `<tv ip>`.
  - Never take a screenshot of TV Settings that shows an account, an email or a network name. If you take one by
    accident, delete it at once.
  - **`private/` is the owner's own git repository**, git-ignored here. It holds the backups, the personal theme
    (the city, input labels, personal photos) and the decisions.
    - Never copy anything from it into the public files: no names, places, coordinates, addresses or emails, and
      none of its pictures in `docs/screenshots/`.
    - Commit there with `git -C private`, and never stage `private/` in the public repository.
  - **Public code, docs and tests use neutral examples:** Greenwich, London, Paris, `<tv ip>`, never the owner's
    own place.

### The TV's safety

- **Disable, never uninstall.** Use `pm disable-user --user 0`. No `pm uninstall`, no root, nothing flashed.
  Every change must be undone by `tools/restore.sh debloat.txt com.google.android.apps.tv.launcherx`.
- **Never disable Android's core packages:** SystemUI, the shell, settings, providers, the permission controller.
  Never start a factory or test package, not even to look. `tools/disable.sh` enforces both.
- **Everything installed on this TV is a release build signed with the Viewport release key** (README, The signing
  key). A debug-signed APK is refused as an update, and the weather helper won't serve a launcher signed
  differently. Never put the keystore or its password in either repository, in `scratch/`, or in a log.
- **Every launcher install uses `HOME_KEY_SERVICE=1 launcher/build-and-install.sh`.**
  - Without it, the remote's accessibility helper is switched off, and the remapped buttons stop working:
    tv+ → Spotify, TV → Inputs, Netflix, Prime Video, Apple TV.
  - After each install, re-grant the notification listener (see README) and confirm:
    - Home is the launcher: `dumpsys activity activities | grep mFocusedApp`;
    - `settings get secure enabled_accessibility_services` lists `com.viewport.tv/.HomeKeyService`.
- **One thing at a time on the TV.** Never install the launcher while a theme or gallery push is running, and
  never run two pushes at once.
- **Leave alone what the owner has decided:**
  - the Disney+ app;
  - the Disney+ button, which opens the Blu-ray player on HDMI 1;
  - the stock volume panel (`notes/volume-panel.md` explains why).
- **Gallery pictures go to the TV only after the owner has approved them.**
- **Ask before anything outward-facing:** pushing to GitHub, deleting or renaming a repository, or anything that
  changes how the TV reaches the network. Commit locally unless the owner says to push.

## Scratch: every working file stays in this repo

Put every working file in `scratch/` at the repo root. It is git-ignored, so nothing in it is ever committed,
and the owner can review everything in one place. This covers:
- one-off scripts;
- screenshots and screen recordings;
- logs and logcat dumps;
- bench results and traces;
- downloaded or pulled files (APKs, dex dumps);
- notes in progress.

**Never use `/tmp`, the OS temp folder or a tool's own temp directory.**

- Create it when you need it: `mkdir -p scratch/<yyyy-mm-dd>-<topic>/`, e.g. `scratch/2026-12-06-dock-spill/`.
- Point tools at it, for example:
  - `tools/tv.py --screenshot scratch/2026-12-06-dock-spill/left.png`;
  - `tools/bench.py --out-dir scratch/2026-12-06-bench/`;
  - `adb exec-out screencap -p > scratch/.../home.png`.
- Screenshots never go anywhere else. `*.png` is ignored outside the apps' `res/` folders as a backstop. The only
  tracked pictures of the TV are the README's, in `docs/screenshots/`. Update them only when the owner asks, and
  check each one for the privacy rules above first.
- When a result matters beyond the task, write the conclusion into `notes/` or `private/REQUIREMENTS.md`, with the
  numbers. The raw files stay in `scratch/`.

## Environment

- JDK 17: `export JAVA_HOME=~/.local/share/mise/installs/java/temurin-17.0.21.1+2`. The mise shim has no default
  version.
- Android SDK at `~/Android/Sdk`. The real adb binary is `~/Android/Sdk/platform-tools/adb`. Connect with
  `adb -s $TV_HOST:5555`.
- Python tools run from `tools/venv` (see README). `tools/tv.py` is cleanyourtv's ADB client, and the scripts
  call it.
- `TV_HOST` is the TV's address. ADB is open only while the owner works on the TV; when the TV doesn't answer,
  say so and stop, and don't retry in a loop.

## Where things are

| Path | What it is |
|---|---|
| `launcher/` | The launcher, `com.viewport.tv`: plain Java, AndroidX RecyclerView and DynamicAnimation, `minSdk` 26. Defaults live in `app/src/main/res/values/config.xml`; `theme/config.json` overlays them on this TV. |
| `apps/weather/` | The weather helper (Open-Meteo only). Its README documents the provider contract. |
| `theme/` | `config.json`; `gallery/<collection>/`, one folder per collection with an optional `captions.json`; `wallpapers/`; `CREDITS.md`. |
| `private/theme/` | The owner's overrides and extra collections, merged in by `scripts/build_theme.py`. |
| `build/theme/` | The merged, flattened theme the TV gets: `gallery/<collection>--<name>.avif` and one `gallery.json`. Never edit it by hand. |
| `tools/` | cleanyourtv's tools, kept as they are: `tv.py`, `b64push.py`, `theme.sh`, `disable.sh`, `restore.sh`, `recovery.py`, `check.py`, `adb-closed.py`, `bench.py`, `trace.py`. |
| `scripts/` | Viewport's own scripts: `build_theme.py`, `push_theme.sh`, `sync_dir.sh`, `backup.sh`. Push themes with `push_theme.sh`, not `tools/theme.sh`, which re-sends every wallpaper as base64 on each push. |
| `notes/` | Findings about this TV: keycodes, the now-playing card, the volume panel. |
| `private/REQUIREMENTS.md` | Decisions with dates. Update it when the owner decides something. |
| `theme/CREDITS.md`, `private/theme/CREDITS.md` | Credit and licence for every picture. A picture added to a collection gets its row in the same commit. |

## Facts about this TV that code depends on

- **Android draws at 1080p and the TV scales it to 4K; it has one display mode, 60 Hz.** The 144 Hz panel is
  used only for HDMI inputs, so there's no frame-rate headroom above 60 fps to optimise for.
- **The AVIF decoder rejects images with an odd width or height.** Gallery pictures are 1920×1080 cover crops
  with even sides, and take about 250–320 ms to decode.
- **TCL's TclAppBoot blocks providers of apps it hasn't allowed to start.** The weather helper needs
  `appops set com.viewport.weather AUTO_START allow`.
- **Volume keys never reach an accessibility service**: the firmware handles them first. A held volume key
  doesn't repeat while the key helper filters keys.

## Verification

- **Launcher:** `./gradlew --no-daemon testReleaseUnitTest lintRelease assembleRelease` in `launcher/`. Lint
  stays at zero errors.
- **Weather helper:** `./gradlew --no-daemon testDebugUnitTest lintDebug assembleRelease` in `apps/weather/`; install
  `app/build/outputs/apk/release/app-release.apk`.
- **On the TV,** after every install: Home is focused, the helper is bound, the listener is granted. A visual
  change gets a screenshot in `scratch/` that you look at, zoomed in where the change is, before saying it works.
- **Smoothness:** `adb shell dumpsys gfxinfo com.viewport.tv` (reset it first) for janky frames, or
  `tools/bench.py` for a before/after. A claim of "faster" needs numbers.
- **The real remote:** a button handled by the accessibility helper needs the owner to press the real button,
  because an injected key goes around the helper. Ask, and say what to look for.
- **Waiting:** keep every wait under about 60 seconds, and poll in short steps. Never block on a long
  foreground command.

## Code documentation style

Apply this to all code you create (Java, Python, shell), and to existing code you edit once you understand it.
Don't go hunting for old code to fix when a request needs no edits.

Names, types and signatures already say what the parameters and return values are. Javadoc and docstrings that
repeat them add length without information. Documentation should carry the context the code can't express.

- **Every file starts with its purpose.**
  - A Java class gets a concise Javadoc.
  - A Python module gets a docstring.
  - A shell script gets its purpose and a `Usage:` line in its first lines, as in `scripts/sync_dir.sh`.
- **Every class, method and function gets a concise doc comment.** Prefer one useful sentence, and write more
  only when the contract needs it.
- **Exception:** skip it when the name and a short body already say everything, e.g. a getter, an override that
  only implements a documented interface method, or a test named after the behaviour it checks. Once an edit
  makes such code non-trivial, add the comment in the same edit.
- **Document what the signature and implementation don't say:**
  - contracts and threading (main thread or not);
  - lifecycle and ownership (who registers and unregisters);
  - TV and firmware quirks, privacy limits, performance limits;
  - what happens when the TV or a helper is missing.
- **Don't paraphrase** the name, the parameters or the visible code.
- **Comment only where a local decision would otherwise be easy to misread or break**, and explain why, not what
  the next line does.
- **Keep documentation next to the behaviour it governs**, and update it when that behaviour changes.

```java
// Bad
/** Shows the gallery. */
void open() { ... }

// Good
/** Fades Home into the current picture; the next two pictures are already decoding, so Right never waits on the decoder. */
void open() { ... }


// Bad
/** Weather helper class. */
final class Weather { ... }

// Good
/** Reads the weather helper's cached reading for the chosen city and never fetches it itself; the line hides when the helper is missing or the reading is stale. */
final class Weather { ... }


// Bad
int w = (width / 2) * 2;  // round the width

// Good: explain the decision, not the arithmetic
int w = (width / 2) * 2;  // the TV's AVIF decoder fails on odd sizes
```

```sh
# Bad
adb -s "$HOST" push --sync "$SRC/." "$DST/"   # push the files

# Good
adb -s "$HOST" push --sync "$SRC/." "$DST/"   # only changed files: --sync compares size and timestamp
```

### Committed documentation stands on its own

Working names, round numbers and progress notes are fine while prototyping. Before committing, rewrite every
comment, doc comment, message and current-state doc (README, AGENTS, notes) so that it describes the code as it
is, in technical terms, readable without knowing how it was built. The history belongs in commit messages and in
the dated entries of `private/REQUIREMENTS.md`.

- **No working or experiment names:** write `liquid_glass`, not "the B-pass glass"; write "the close glide", not
  "fix 2".
- **No change narrative:** "previously", "used to", "now", "as before", "the clock it replaces", "renamed from",
  "kept for the old build".
- **No pointers to conversations or agent rounds** ("as discussed", "round 3", "the agent's report"). State the
  reason itself. Cite a stable source (Android documentation, a firmware log tag, an upstream issue number) only
  for what the comment can't hold.
- **No one-off measurements as decoration** ("2.9 % jank on Sunday's run"). Keep a number only when it
  justifies a constant or a limit, and give the condition it depends on.
- **When a reason depends on a past state, make it self-contained:** name the alternative and why it fails, so
  the comment is true without the history.

```java
// Bad: needs the project's past to make sense
// Optimisation pass fix: the old glide dropped its first frame, so now we wait a vsync.
// Good: the reason, standalone
// The glide starts on the next vsync: the first frame after the gallery closes carries a full layout pass, and
// an animation step taken in it would visibly jump.


// Bad
// Uses Settings instead of ValueAnimator like before, because the old way crashed.
// Good
// The animator duration scale is read from Settings.Global: ValueAnimator.getDurationScale() needs API 33,
// and minSdk is 26.


// Bad
/** Clock4K, the new 4K clock that replaced the TextView one. */
// Good
/** Draws the clock in a 4K surface, because Android draws the UI at 1080p and the TV scales it, which softens large text. */
```

## Commits

- **Titles** are `area: what changed`, in plain words. The area is the folder: `launcher`, `weather`, `theme`,
  `tools`, `scripts`, `notes`, `docs`. For example: `launcher: the dock shine stays inside the dock's outline`.
- **The body** is one or two sentences on what changed and how it was checked on the TV.
- **Stage only the files you changed.** Never stage `scratch/`. Local commits only, unless the owner says to push.

## Branches, pull requests and releases

Every change goes through a pull request, so the history between two releases is a list of PRs. GitHub writes a
release's notes from the PRs merged since the previous tag, and `CHANGELOG.md` is built from the same list.

- **Work on a branch off `main`**, named `<kind>/<topic>`, e.g. `feature/gallery-collections`, `fix/dock-spill`,
  `ci/github-actions`. Never commit to `main` directly.
- **Each PR adds its line to `CHANGELOG.md`** under `## Unreleased`, in the section that fits (Added, Changed,
  Fixed), in the same plain words as the commit titles.
- **Ask before pushing a branch or opening a PR.** The owner reviews and merges; agents don't merge.
- **CI** (`.github/workflows/ci.yml`) runs the launcher and weather checks, ruff and shellcheck on every PR, and
  must be green before a merge. It can't replace the checks on the TV.
- **A release is a tag `v<versionName>`** on `main`, e.g. `v1.1` for `versionName '1.1'` in
  `launcher/app/build.gradle`, so the GitHub release and the version in the settings inlay always agree. Raise
  `versionName` and `versionCode` in the PR that prepares the release, and move the `Unreleased` lines under the
  new version's heading with the date.
