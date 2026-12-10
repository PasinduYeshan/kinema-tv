#!/usr/bin/env bash
# Prints the app's name from brand/app.json, without spaces or symbols, for file names.
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
node -e 'process.stdout.write(require(process.argv[1]).name.replace(/[^A-Za-z0-9]/g, ""))' "$here/brand/app.json"
