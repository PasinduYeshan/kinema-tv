#!/usr/bin/env bash
# Build Kinema and install it on an Android TV over adb, keeping the app's data.
#
#   scripts/tv-install.sh [tv-address[:port]] [--core] [--no-launch]
#
# The TV address can also come from KINEMA_TV_ADDRESS. Without one, the script
# uses the single device adb already knows about.
#   --core       rebuild the Rust core first (it is built anyway when missing)
#   --no-launch  install without opening the app
#
# The APK is the release build type (fast; debug Compose is too slow on TVs),
# signed with this machine's development key (~/.android/debug.keystore), so it
# updates an earlier development install in place. A TV that has an APK signed
# with another key refuses the update; the script then stops and says so.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
package="com.yeshandev.kinematv"
address="${KINEMA_TV_ADDRESS:-}"
build_core=false
launch=true
for arg in "$@"; do
  case "$arg" in
    --core) build_core=true ;;
    --no-launch) launch=false ;;
    -h|--help) sed -n '2,14p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    -*) echo "tv-install.sh: unknown option $arg" >&2; exit 2 ;;
    *) address="$arg" ;;
  esac
done

sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
adb="$(command -v adb || echo "$sdk/platform-tools/adb")"
[[ -x "$adb" ]] || { echo "tv-install.sh: adb not found; install the Android SDK platform-tools" >&2; exit 1; }
if [[ -z "${JAVA_HOME:-}" && -d /opt/homebrew/opt/openjdk@17 ]]; then
  export JAVA_HOME=/opt/homebrew/opt/openjdk@17
fi

# Find the TV before the slow build, so a wrong address fails fast.
if [[ -n "$address" ]]; then
  [[ "$address" == *:* ]] || address="$address:5555"
  "$adb" connect "$address" >/dev/null
  if [[ "$("$adb" -s "$address" get-state 2>/dev/null)" != device ]]; then
    echo "tv-install.sh: can't reach $address. Is the TV on, with network debugging allowed?" >&2
    exit 1
  fi
  serial="$address"
else
  devices=()
  while read -r d; do [[ -n "$d" ]] && devices+=("$d"); done < <("$adb" devices | awk 'NR>1 && $2=="device" {print $1}')
  if [[ ${#devices[@]} -ne 1 ]]; then
    echo "tv-install.sh: ${#devices[@]} devices connected; pass the TV's address, e.g. scripts/tv-install.sh 192.168.1.20" >&2
    exit 1
  fi
  serial="${devices[0]}"
fi
echo "TV: $serial ($("$adb" -s "$serial" shell getprop ro.product.model | tr -d '\r'))"

if $build_core || [[ ! -f "$root/android/app/src/main/jniLibs/armeabi-v7a/libkinema_tv_core.so" ]]; then
  "$root/scripts/build-core.sh"
fi

# Leave the release key out on purpose: this build is for a development install.
unset KINEMA_TV_KEYSTORE KINEMA_TV_KEYSTORE_PASSWORD KINEMA_TV_KEY_ALIAS KINEMA_TV_KEY_PASSWORD
(cd "$root/android" && ./gradlew -q :app:assembleRelease)
apk="$root/android/app/build/outputs/apk/release/app-release.apk"

echo "Installing $(basename "$apk")…"
if ! out="$("$adb" -s "$serial" install -r "$apk" 2>&1)"; then
  echo "$out" >&2
  if [[ "$out" == *INSTALL_FAILED_UPDATE_INCOMPATIBLE* ]]; then
    echo "tv-install.sh: the Kinema on this TV is signed with a different key." >&2
    echo "Uninstalling it first would delete its settings, API keys and library, so the script leaves that to you." >&2
  fi
  exit 1
fi

version="$("$adb" -s "$serial" shell dumpsys package "$package" | sed -n 's/^ *versionName=//p' | head -1 | tr -d '\r')"
# Compile ahead of time now instead of in the background, so the first run is smooth.
"$adb" -s "$serial" shell cmd package compile -m speed -f "$package" >/dev/null
echo "Installed Kinema $version on $serial"
if $launch; then
  "$adb" -s "$serial" shell monkey -p "$package" -c android.intent.category.LEANBACK_LAUNCHER 1 >/dev/null 2>&1
fi
