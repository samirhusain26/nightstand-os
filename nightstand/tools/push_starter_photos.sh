#!/usr/bin/env bash
# Push a folder of photos to the Echo's import inbox over adb, then open the board so it
# imports them. The photos go straight from that folder to the device: nothing is copied into
# this repo, and the app deletes each inbox file once it has imported (or skipped) it.
#
#   tools/push_starter_photos.sh ../starter-photos
#
# ADB overrides the adb binary; INBOX overrides the device folder (Task 0 Step 8 fallback:
# INBOX=/sdcard/Pictures/EchoStarter if the shell can't write to the app's own folder).
set -euo pipefail

fail() { printf 'push_starter_photos: %s\n' "$*" >&2; exit 1; }

[[ $# -eq 1 ]] || fail "usage: $0 <photo-folder>"
src="$1"
[[ -d "$src" ]] || fail "not a folder: $src"

adb="${ADB:-}"
if [[ -z "$adb" ]]; then
  if command -v adb >/dev/null 2>&1; then adb="adb"
  elif [[ -x /Volumes/DevScratch/android/sdk/platform-tools/adb ]]; then adb=/Volumes/DevScratch/android/sdk/platform-tools/adb
  else fail "adb not found; set ADB or mount the SDK volume"; fi
fi
inbox="${INBOX:-/sdcard/Android/data/os.nightstand.app/files/inbox}"

[[ "$("$adb" get-state 2>/dev/null)" == device ]] || fail "no device; connect the Echo (adb connect <ip>:5555) first"

photos=()
while IFS= read -r -d '' f; do photos+=("$f"); done < <(
  find "$src" -maxdepth 1 -type f \( -iname '*.jpg' -o -iname '*.jpeg' -o -iname '*.png' \
    -o -iname '*.heic' -o -iname '*.heif' -o -iname '*.webp' \) -print0 | sort -z)
[[ ${#photos[@]} -gt 0 ]] || fail "no photos in $src"

"$adb" shell mkdir -p "$inbox"
pushed=0
for f in "${photos[@]}"; do
  "$adb" push -q "$f" "$inbox/" >/dev/null || fail "push failed: $(basename "$f")"
  pushed=$((pushed + 1))
  printf '\rpushed %d/%d' "$pushed" "${#photos[@]}"
done
printf '\n'

# Opening the board runs a rescan; import continues in the background.
"$adb" shell am start -n os.nightstand.app/.MainActivity >/dev/null
printf 'Pushed %d photos to %s. Settings → Display → Photos shows the count once imported.\n' "$pushed" "$inbox"
