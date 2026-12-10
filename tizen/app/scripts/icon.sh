#!/usr/bin/env bash
# Renders brand/icon.svg to public/icon.png at 512 × 512 with headless Chrome.
# Run it after changing the icon, and commit both files.
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
chrome="${CHROME:-/Applications/Google Chrome.app/Contents/MacOS/Google Chrome}"
[[ -x "$chrome" ]] || { echo "icon.sh: Chrome not found at $chrome; set CHROME to its binary" >&2; exit 1; }
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
{ printf '<!doctype html><html><body style="margin:0;background:#000">'; cat "$here/brand/icon.svg"; printf '</body></html>'; } > "$work/icon.html"
"$chrome" --headless=new --disable-gpu --hide-scrollbars --force-device-scale-factor=1 \
  --window-size=512,512 --screenshot="$work/icon.png" "file://$work/icon.html" >/dev/null 2>&1
mv "$work/icon.png" "$here/public/icon.png"
echo "$here/public/icon.png"
