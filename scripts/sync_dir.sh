#!/usr/bin/env bash
# Mirrors a local folder into a folder of the launcher's files/ on the TV with the real adb binary: sends only
# changed files (adb push --sync compares size and timestamp), deletes files the local folder no longer has, then
# checks every file by md5. Used by scripts/push_theme.sh for gallery/ and wallpapers/.
# Works on this TV because the adb shell user is in ext_data_rw, the group of the launcher's Android/data folder,
# and the launcher can read the files the shell writes there. tools/theme.sh instead sends each file as base64
# through the shell and re-sends every wallpaper on every push, which takes minutes for a few dozen pictures.
#
# Usage: TV_HOST=<tv ip> scripts/sync_dir.sh <local dir> <gallery|wallpapers>
set -euo pipefail
HOST="${TV_HOST:?set TV_HOST to the TV IP address}"
case "$HOST" in *:*) ;; *) HOST="$HOST:5555" ;; esac
ADB="${ADB:-$HOME/Android/Sdk/platform-tools/adb}"
SRC="$(cd "${1:?local dir}" && pwd)"
NAME="${2:?remote folder name}"
case "$NAME" in gallery | wallpapers) ;; *)
  echo "remote folder must be gallery or wallpapers" >&2; exit 2
  ;;
esac
DST="/sdcard/Android/data/com.viewport.tv/files/$NAME"

"$ADB" connect "$HOST" >/dev/null
"$ADB" -s "$HOST" shell "mkdir -p $DST"
"$ADB" -s "$HOST" push --sync "$SRC/." "$DST/" | tail -1

REMOTE="$("$ADB" -s "$HOST" shell "ls $DST" | tr -d '\r')"
STALE=()
while IFS= read -r f; do
  [ -n "$f" ] && [ ! -e "$SRC/$f" ] && STALE+=("$DST/$f")
done <<<"$REMOTE"
if [ ${#STALE[@]} -gt 0 ]; then
  "$ADB" -s "$HOST" shell rm -f "${STALE[@]}"
fi

LOCAL="$(cd "$SRC" && md5sum -- * | sort)"
TV="$("$ADB" -s "$HOST" shell "cd $DST && md5sum *" | tr -d '\r' | sort)"
if [ "$LOCAL" = "$TV" ]; then
  echo "$NAME: $(echo "$LOCAL" | wc -l) files on the TV, all match; ${#STALE[@]} removed"
else
  echo "$NAME: MISMATCH between local and TV" >&2
  diff <(echo "$LOCAL") <(echo "$TV") | head -20 >&2
  exit 1
fi
