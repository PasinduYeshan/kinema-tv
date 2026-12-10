#!/usr/bin/env bash
# Lists kinema-core changes upstream that the Kotlin port in
# android/app/src/main/java/com/yeshandev/kinematv/core/ hasn't taken yet.
#
#   scripts/upstream-check.sh          # commits since the ported one, for the ported files
#   scripts/upstream-check.sh --diff   # the same, with the full diff
#
# The ported commit and the list of files are in docs/upstream.md. After porting
# a change, update the commit there. Exits 1 when there is something to port.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
doc="$root/docs/upstream.md"
cache="${XDG_CACHE_HOME:-$HOME/.cache}/kinema-tv/kinema"

ported="$(sed -n 's/^Ported commit: `\([0-9a-f]\{40\}\)`.*/\1/p' "$doc")"
[[ -n "$ported" ]] || { echo "upstream-check.sh: no 'Ported commit:' line in docs/upstream.md" >&2; exit 2; }
# Ported files: the table rows of docs/upstream.md that name an upstream path.
files=()
while read -r f; do files+=("$f"); done < <(sed -n 's/^| `\(crates\/kinema-core\/[^`]*\)`.*/\1/p' "$doc")
[[ ${#files[@]} -gt 0 ]] || { echo "upstream-check.sh: no ported files listed in docs/upstream.md" >&2; exit 2; }

if [[ -d "$cache/.git" ]]; then
  git -C "$cache" fetch -q origin
else
  mkdir -p "$(dirname "$cache")"
  git clone -q --filter=blob:none https://github.com/ThilinaTLM/kinema "$cache"
fi

range="$ported..origin/HEAD"
commits="$(git -C "$cache" log --format='%h %ad %s' --date=short "$range" -- "${files[@]}")"
if [[ -z "$commits" ]]; then
  echo "Up to date: no change to the ported kinema-core files since ${ported:0:7}."
  exit 0
fi

echo "kinema-core changes since ${ported:0:7} in the ported files:"
echo "$commits"
echo
git -C "$cache" diff --stat "$ported" origin/HEAD -- "${files[@]}"
if [[ "${1:-}" == "--diff" ]]; then
  git -C "$cache" diff "$ported" origin/HEAD -- "${files[@]}"
fi
exit 1
