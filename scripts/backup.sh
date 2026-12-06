#!/usr/bin/env bash
# Saves the TV's state into the owner's private repository, private/backup/<yyyymmdd-hhmmss>/:
# - package lists (all, system, third-party, disabled) and `dumpsys package`;
# - getprop and the global, secure and system settings;
# - the Home activity and its candidates, and the screen size;
# - a copy of the undo records tools/disable.sh keeps for this TV in ~/.cleanyourtv/.
# Then it commits in private/, and pushes when private/ has a remote. These dumps hold the TV's name, serial number
# and network details, which is why they live only in private/, never in this public repository.
#
# Usage: TV_HOST=<tv ip> scripts/backup.sh ["commit message"]
set -euo pipefail
cd "$(dirname "$0")/.."
HOST="${TV_HOST:?set TV_HOST to the TV IP address}"
case "$HOST" in *:*) ;; *) HOST="$HOST:5555" ;; esac
ADB="${ADB:-$HOME/Android/Sdk/platform-tools/adb}"
[ -d private/.git ] || { echo "private/ is not a git repository; clone the private repo there first" >&2; exit 2; }

OUT="private/backup/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$OUT"
"$ADB" connect "$HOST" >/dev/null
sh() { "$ADB" -s "$HOST" shell "$@" | tr -d '\r'; }

sh pm list packages -f            > "$OUT/packages-all.txt"
sh pm list packages -s            > "$OUT/packages-system.txt"
sh pm list packages -3            > "$OUT/packages-thirdparty.txt"
sh pm list packages -d            > "$OUT/packages-disabled.txt"
sh dumpsys package                > "$OUT/dumpsys-package.txt"
sh getprop                        > "$OUT/getprop.txt"
for ns in global secure system; do sh settings list "$ns" > "$OUT/settings-$ns.txt"; done
sh cmd package resolve-activity -c android.intent.category.HOME -a android.intent.action.MAIN > "$OUT/home-activity.txt"
sh cmd package query-activities -c android.intent.category.HOME -a android.intent.action.MAIN > "$OUT/home-candidates.txt"
{ sh wm size; sh wm density; }    > "$OUT/wm.txt"

# The undo record names the TV by its address; keep every one for this address.
IP="${HOST%%:*}"
for f in "$HOME"/.cleanyourtv/recovery-"$IP"*-*.json; do
  [ -e "$f" ] && cp -p "$f" private/backup/
done

[ -s "$OUT/packages-all.txt" ] || { echo "backup: the TV returned no package list; nothing committed" >&2; exit 1; }
git -C private add backup
git -C private commit -q -m "${1:-backup: TV state $(basename "$OUT")}"
echo "backup: $OUT ($(du -sh "$OUT" | cut -f1)), committed in private/"
if [ -n "$(git -C private remote)" ]; then
  git -C private push -q && echo "backup: pushed"
else
  echo "backup: private/ has no remote yet, so nothing was pushed"
fi
