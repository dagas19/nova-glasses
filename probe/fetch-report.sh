#!/bin/bash
# Finds the glasses on the local network and saves their test report.
# Use: fetch-report.sh <file to save to>
# The app must be open on the glasses, and both must be in the same Wi-Fi.
set -euo pipefail

if [ $# -ne 1 ]; then
  echo "Use: $0 <file to save to>" >&2
  exit 2
fi
target=$1
if [ -e "$target" ]; then
  echo "$target is there already. Nothing was changed, choose another name." >&2
  exit 2
fi
found=$(mktemp)
download=$(mktemp)

# dns-sd never ends by itself, so it gets 6 seconds.
dns-sd -Z _glassestest._tcp local > "$found" 2>&1 &
search=$!
sleep 6
kill "$search" 2>/dev/null || true
wait "$search" 2>/dev/null || true

# A line looks like: Glasses\032Test._glassestest._tcp SRV 0 0 8765 Android.local. ; ...
places=$(awk '{ for (i = 1; i < NF; i++) if ($i == "SRV") { sub(/\.$/, "", $(i + 4)); print $(i + 4) ":" $(i + 3) } }' "$found" | sort -u)
if [ -z "$places" ]; then
  echo "Glasses not found. Is Glasses Test open on them, in the same Wi-Fi?" >&2
  echo "Or use the address from the result page: curl http://<address>/report -o $target" >&2
  exit 1
fi

for place in $places; do
  if curl --silent --show-error --fail --max-time 20 "http://$place/report" -o "$download" && [ -s "$download" ]; then
    cp "$download" "$target"
    echo "Saved $(wc -l < "$target" | tr -d ' ') lines from $place to $target"
    exit 0
  fi
done
echo "Found $places, but got no report." >&2
exit 1
