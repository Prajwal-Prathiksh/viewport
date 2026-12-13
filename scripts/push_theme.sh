#!/usr/bin/env bash
# Builds the theme (theme/ plus the owner's private/theme/, see scripts/build_theme.py) and sends it to the TV:
# - gallery/ and wallpapers/ by adb sync (scripts/sync_dir.sh): only changed files travel;
# - config.json and theme_revision through the launcher's ThemeProvider, so the launcher owns them (a file the
#   shell creates there can't be replaced by the launcher later);
# - then Home restarts and its key helpers are checked (tools/theme_restart.py).
# A new theme_revision makes the launcher drop on-TV layout choices, as tools/theme.sh does on every push.
# Run nothing else on the TV while it runs (no launcher install, no second push).
#
# Usage: TV_HOST=<tv ip> scripts/push_theme.sh [built theme dir, default build/theme, built when omitted]
set -euo pipefail
cd "$(dirname "$0")/.."
HOST="${TV_HOST:?set TV_HOST to the TV IP address}"
case "$HOST" in *:*) ;; *) HOST="$HOST:5555" ;; esac
ADB="${ADB:-$HOME/Android/Sdk/platform-tools/adb}"
THEME="${1:-}"
if [ -z "$THEME" ]; then
  scripts/build_theme.py
  THEME=build/theme
fi

scripts/sync_dir.sh "$THEME/gallery" gallery
scripts/sync_dir.sh "$THEME/wallpapers" wallpapers

URI=content://com.viewport.tv.theme
DIR=/sdcard/Android/data/com.viewport.tv/files
TMP=/data/local/tmp/viewport-theme
REV="$(python3 -c 'import uuid; print(uuid.uuid4().hex)')"
mkdir -p build
printf '%s' "$REV" >build/theme_revision
# Writes $1 (local) as files/$2 through the provider, then checks the size the launcher reads back.
put() {
  "$ADB" -s "$HOST" push "$1" "$TMP" >/dev/null
  local want got
  want="$(wc -c <"$1" | tr -d ' ')"
  got="$("$ADB" -s "$HOST" shell "rm -f $DIR/$2; content write --uri $URI/$2 < $TMP && rm -f $TMP && content read --uri $URI/$2 | wc -c" | tr -d '\r ')"
  [ "$got" = "$want" ] || {
    echo "$2: the launcher read $got bytes, expected $want" >&2; exit 1
  }
  echo "$2: written through the launcher ($want bytes)"
}
put "$THEME/config.json" config.json
if [ -f "$THEME/places.json" ]; then put "$THEME/places.json" places.json; fi
put build/theme_revision theme_revision

(cd tools && TV_HOST="$HOST" venv/bin/python -I theme_restart.py)
echo "theme: $(basename "$THEME") is on the TV"
