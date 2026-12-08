#!/usr/bin/env bash
set -euo pipefail

TV_IP="${1:-${TV_HOST:-}}"
if [[ -z "$TV_IP" ]]; then
  echo "Usage: $0 <tv-ip:port>   (or set TV_HOST)" >&2
  exit 1
fi

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WALL_DIR="$ROOT_DIR/wallpapers/earth_24h"

if ! ls "$WALL_DIR"/tierra_*.jpg >/dev/null 2>&1; then
  echo "Missing tierra_*.jpg files in $WALL_DIR" >&2
  exit 1
fi

adb connect "$TV_IP" >/dev/null
adb -s "$TV_IP" shell "mkdir -p /sdcard/Android/data/com.gathin.tvhome/files"
for f in "$WALL_DIR"/tierra_*.jpg; do
  name="$(basename "$f")"
  echo "Pushing $name..."
  adb -s "$TV_IP" push "$f" "/sdcard/Android/data/com.gathin.tvhome/files/$name" >/dev/null
done
echo "Done: 24-hour Earth wallpapers installed on $TV_IP."
