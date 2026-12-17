# Changelog

Changes to Viewport by release. Each version matches a `v<version>` tag on GitHub and the version shown in the
settings panel. Every pull request adds its line under **Unreleased**; a release moves those lines under its own
heading.

## Unreleased

### Fixed
- The website no longer shows a broken layout from cached files after a deploy.

### Changed
- Updated the website for Viewport 2.0 with a screenshot carousel, walkthrough and interactive remote for Home, weather, Atlas, Drift and all three visualizers.

## 2.0 (2026-12-13)

### Added
- The screensaver climbs to a live weather sky every few pictures; Up and Down move between Home, the gallery and the weather.
- The weather helper also serves the hourly and 7-day forecast, at `/forecast`.
- A Blu-ray tile after Apple TV that switches straight to the player on HDMI 1, with its own 4K Ultra HD
  artwork; the dock has six columns, so its tiles are a little smaller.
- The remote's Disney+ button switches straight to the Blu-ray player on HDMI 1.
- Two new screensavers, Atlas (the places you've travelled, on a night globe) and Drift (a starship among a
  ringed planet's imagined moons, lit by your music). The remote's 123 button opens a carousel to choose between
  them and the gallery, each card showing the scene as you last left it.
- `make format` and `make lint` format and check the Java, shaders, shell scripts and Python, and CI checks the same.

### Fixed
- The website no longer shows a broken layout from cached files after a deploy.

### Changed
- The README walkthrough and screenshots show the 2.0 screensavers, music visualizers and forecast.
- The equalizer in Orbit, Tide and Prism, and Drift's hull lights, follow the music's punch: quiet build-ups stay
  low, loud parts overtake them and every kick lifts the bass.
- The README shows the ambient Home, remote controls and a walkthrough recorded on the TV. AGENTS.md groups the TV and development rules by task.
- Home is one gallery picture with a glass clock tinted by it. OK raises a glass dock of app logos with Inputs, Settings
  and More apps; Info opens the gallery as a carousel; Up rises to the weather and Down opens Now playing. Home draws
  nothing while it is still.
- In Now playing, Up returns to Home, Left and Right seek in the track, and holding OK opens the visual-sync control.
- The slimmer dock uses the same smoked glass as the music pill. Logos are sized by their visible ink.
- Focus glides across fixed dock icons. The name and last-opened time fade in on the left when focus settles.
- Skipping a track with Channel Up or Down on Home raises the music pill alone for a few seconds, as a picture
  change raises its caption.
- Holding OK on Home pins the date, weather, music pill and caption until it is held again; the choice is saved.
- The weather pill is as wide as the music pill, with its icon and chevron in line with the pill's art and chevron.
- A long title or artist in the music pill fades at its edge instead of being cut, and scrolls once per showing,
  title first, then artist. The pill's art has rounder corners.
- The Now playing scene scrolls a title or artist too long for its design's text box, with soft edges, while the
  track plays.
- The Now playing scene has three new spectrum designs, Orbit, Tide and Prism, switched with Down; the
  cover takes its colours across the whole scene, and the scene runs at a steady 60 fps.
- The Now playing scene takes its accent the way Android takes one from the wallpaper (Material You's colour
  scorer): the colour that covers the cover wins over a small bright logo, and a muted cover gives a soft accent.
- The screensaver opens behind a reflected edge sweeping over Home, pictures change with a depth dissolve, and the
  glass clock reflects the picture's colour and light.
- The weather visits the slideshow for as long as one picture, not two.

### Fixed
- Night shows only the gallery's dark pictures again, on Home, the screensaver and the gallery, and switches to them
  the moment Night starts.

### Removed
- The old Home and everything only it used: the top bar and app grid, cards, race and game-day lines, festival
  skins, lunar and Shamsi dates, greetings, stats, the VPN and network pills, the clock screensaver, the Launcher
  settings screen and quick settings panel, Open on start, and the theme keys, settings and translations they read.

## 1.5 (2026-12-06)

### Added
- Glass that reads the picture (`liquid_glass`, Android 13+): the dock and the Now playing card bend Home's picture
  through their edges, frosted by a softer copy of it, and light their rims from the picture's own key light, in its
  highlights' colour; an edge beside a bright part of the picture glows more. The card carries the album's colours
  through its glass, and a soft glow of the album's colour when focused.
- A focused tile or Now playing card catches a band of light that sweeps across it once, and a rim lit from above.
- The full-screen Now playing scene opens inside a pane of glass that grows out of Home's card, with a lit edge, and
  shrinks back into the card on Back.
- The gallery opens and closes behind a soft glass edge that sweeps up (or down) the screen and bends the picture
  slightly as it passes (Android 13+; a plain fade elsewhere).
- Now and then a soft, warm band of light drifts across the gallery's picture (`gallery_light_pass`, on in this TV's
  theme).
- The gallery's glass clock is drawn as rounded glass digits (an AGSL bevel with a lit lip, a darker far side and a
  soft sheen), nearly opaque and tinted with the picture's most vivid colour: a light frost over dark areas, a deeper
  glass over bright ones.
- OK on Home's Now playing card opens a full-screen Now playing scene (`now_playing_scene`, on in this TV's theme):
  the cover flies out of the card with a 3D turn, an equalizer mesh follows the song's bass, mids and treble and the
  TV's volume, and a glass seek bar seeks like a phone's. OK plays or pauses, Left and Right seek, Up and Down set
  the equalizer's sync delay, Channel Up and Down skip tracks; Back or Home flies the cover back into the card.
- The Now playing scene's GL shaders live as `.vert`, `.frag` and `.glsl` files in the launcher's assets, and a new CI
  job compiles them with glslangValidator when they, their loader or the renderer change.
- Channel Up and Down skip to the next and previous track on Home and in the gallery while Spotify (or any media
  app) has a session open (`channel_keys_skip_tracks`, on in this TV's theme).
- In the gallery, OK shows or hides the picture's caption instead of closing the gallery; hidden captions stay
  hidden for the next pictures until OK again, and every visit starts with captions on.
- In the gallery, holding OK switches to art only: the clock and the Now playing card fade away until OK is held
  again, also on later visits.
- CI on every pull request and push to `main`: the launcher's and the weather helper's unit tests, lint and builds,
  ruff for the Python tools, shellcheck for the shell scripts. Each check runs only when its own files change.
- `CHANGELOG.md`, and the branch, pull request and release workflow in `AGENTS.md`.
- Release builds are signed with a dedicated Viewport release key, and a `v<version>` tag publishes a GitHub
  release with both signed APKs and notes from the merged pull requests.

### Fixed
- The website no longer shows a broken layout from cached files after a deploy.

### Changed
- The weather helper carries the release's version too (1.5), as the release workflow requires.
- The Now playing scene's equalizer reaches full height at volume 10.
- Home's picture is less blurred (`wallpaper_blur` 16 in this TV's theme), so the glass over it reads as frosted.
- The gallery clock is drawn at 1080p only: `gallery_clock_4k` and its 4K surface are gone, since the TV composes a
  separate surface differently from the interface and the clock visibly changed when it handed over.

### Fixed
- The gallery clock's shadow fades in with the corner shade instead of darkening in one step when the caption shows,
  and the clock takes the picture's colour on its first frame when the gallery opens.
- Home over the gallery plays the gallery's exit motion instead of cutting straight to Home.
- The dock's "Now playing" and "Gallery" hint stays in one place when focus moves between the dock and the card.

## 1.0 (2026-12-06)

### Added
- The launcher `com.viewport.tv`: the liquid-glass dock, the art gallery and screensaver, the Spotify now-playing
  card, live weather, Day, Night and Auto looks, the Inputs list and the settings panel. No internet access.
- The weather helper `com.viewport.weather`, which fetches from Open-Meteo only and hands the reading over through
  a signature-protected provider.
- The Cupola icon for both apps, and the TV banner.
- The settings panel ends in a navy inlay with the name and version under Leo and a field of breathing stars.
- The theme (public-domain paintings), the debloat list, and the tools to push, back up and undo over ADB.
- The README banner, badges and screenshots.

### Fixed
- The website no longer shows a broken layout from cached files after a deploy.

### Changed
- The Inputs and settings pop-ups rise above the dock with a gap, clear of the dock and the now-playing card.
