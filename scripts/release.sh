#!/usr/bin/env bash
# Build a signed release APK into dist/.
#
# The release key comes from these environment variables:
#   KINEMA_TV_KEYSTORE           path to the .jks file
#   KINEMA_TV_KEYSTORE_PASSWORD  keystore password
#   KINEMA_TV_KEY_ALIAS          key alias
#   KINEMA_TV_KEY_PASSWORD       key password
# On macOS, a password that is not set is read from the login Keychain
# (generic password, service "kinema-tv-release", account "keystore").
set -euo pipefail
trap 'echo "release.sh: failed at line $LINENO" >&2' ERR

root="$(cd "$(dirname "$0")/.." && pwd)"

: "${KINEMA_TV_KEYSTORE:=$HOME/.android-keystores/kinema-tv-release.jks}"
: "${KINEMA_TV_KEY_ALIAS:=kinema-tv}"
if [[ -z "${KINEMA_TV_KEYSTORE_PASSWORD:-}" ]] && command -v security >/dev/null; then
  KINEMA_TV_KEYSTORE_PASSWORD="$(security find-generic-password -s kinema-tv-release -a keystore -w)"
fi
: "${KINEMA_TV_KEY_PASSWORD:=${KINEMA_TV_KEYSTORE_PASSWORD:-}}"

if [[ ! -f "$KINEMA_TV_KEYSTORE" || -z "${KINEMA_TV_KEYSTORE_PASSWORD:-}" ]]; then
  echo "release.sh: set KINEMA_TV_KEYSTORE and KINEMA_TV_KEYSTORE_PASSWORD" >&2
  exit 1
fi
export KINEMA_TV_KEYSTORE KINEMA_TV_KEYSTORE_PASSWORD KINEMA_TV_KEY_ALIAS KINEMA_TV_KEY_PASSWORD

"$root/scripts/build-core.sh"
(cd "$root/android" && ./gradlew -q clean :app:testDebugUnitTest :app:lintDebug :app:assembleRelease)

version="$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' "$root/android/app/build.gradle.kts")"
apk="$root/android/app/build/outputs/apk/release/app-release.apk"
out="$root/dist/kinema-tv-$version.apk"
mkdir -p "$root/dist"
cp "$apk" "$out"
# A fixed name too, so releases/latest/download/kinema-tv.apk always works.
cp "$apk" "$root/dist/kinema-tv.apk"

sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
apksigner="$(ls -d "$sdk"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1 || true)"
if [[ -n "$apksigner" ]]; then
  if ! certs="$("$apksigner" verify --print-certs "$out" 2>&1)"; then
    echo "$certs" >&2
    exit 1
  fi
  grep -E "Signer #1 certificate (DN|SHA-256)" <<<"$certs" || true
fi
(cd "$root/dist" && shasum -a 256 "$(basename "$out")" > "$(basename "$out").sha256")
echo "$out"
