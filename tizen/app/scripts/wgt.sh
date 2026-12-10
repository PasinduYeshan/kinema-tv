#!/usr/bin/env bash
# Packages dist/app (with the config.xml the build wrote) as an unsigned
# dist/<name>.wgt, the name from brand/app.json. Apps2Samsung signs it on install.
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
[[ -f "$here/dist/app/config.xml" ]] || { echo "wgt.sh: dist/app/config.xml is missing; run vite build first" >&2; exit 1; }
wgt="$here/dist/$("$here/scripts/app-name.sh").wgt"
rm -f "$here"/dist/*.wgt
(cd "$here/dist/app" && zip -q -r -X "$wgt" . -x '.*')
echo "$wgt"
