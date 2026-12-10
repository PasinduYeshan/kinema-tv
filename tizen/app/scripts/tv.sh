#!/usr/bin/env bash
# Build the app and install it on the Samsung TV in Developer Mode, keeping its data.
#
#   scripts/tv.sh [tv-address] [--no-launch]
#
# The address can also come from TIZEN_TV. Apps2Samsung signs with the
# Samsung certificate it made on first use, so each install updates in place.
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
cli="${APPS2SAMSUNG_CLI:-$HOME/Tools/apps2samsung/apps2samsung-cli}"
address="${TIZEN_TV:-}"
launch=(--launch)
for arg in "$@"; do
  case "$arg" in
    --no-launch) launch=() ;;
    -h|--help) sed -n '2,7p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    -*) echo "tv.sh: unknown option $arg" >&2; exit 2 ;;
    *) address="$arg" ;;
  esac
done
[[ -n "$address" ]] || { echo "tv.sh: pass the TV's address, e.g. npm run tv -- 192.168.0.20" >&2; exit 2; }
[[ -x "$cli" ]] || { echo "tv.sh: apps2samsung-cli not found at $cli" >&2; exit 1; }

# Find the TV before the build, so a wrong address fails fast (sdb port 26101).
if ! nc -z -G 3 "$address" 26101 2>/dev/null; then
  echo "tv.sh: can't reach $address:26101. Is the TV on, in Developer Mode, with this Mac as host?" >&2
  exit 1
fi

(cd "$here" && npm run -s typecheck && npm test --silent && npm run -s build >/dev/null)
"$cli" install "$here/dist/$("$here/scripts/app-name.sh").wgt" --tv "$address" ${launch[@]+"${launch[@]}"}
