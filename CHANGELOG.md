# Changelog

Changes to Viewport by release. Each version matches a `v<version>` tag on GitHub and the version shown in the
settings panel. Every pull request adds its line under **Unreleased**; a release moves those lines under its own
heading.

## Unreleased

### Added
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

### Changed
- The Inputs and settings pop-ups rise above the dock with a gap, clear of the dock and the now-playing card.
