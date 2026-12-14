#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR"

FASTBOOT=""
for cand in \
    "${FASTBOOT_BIN:-}" \
    "$(command -v fastboot 2>/dev/null || true)" \
    "/opt/homebrew/bin/fastboot" \
    "/usr/local/bin/fastboot" \
    "/opt/homebrew/share/android-commandlinetools/platform-tools/fastboot" \
    "$HOME/Library/Android/sdk/platform-tools/fastboot"
do
    if [ -n "$cand" ] && [ -x "$cand" ]; then
        FASTBOOT="$cand"
        break
    fi
done

if [ -z "$FASTBOOT" ]; then
    echo "Error: fastboot binary not found. Install Android Platform-Tools (e.g. 'brew install --cask android-platform-tools') or set FASTBOOT_BIN." >&2
    exit 1
fi

echo "Using fastboot: $FASTBOOT"
echo "Checking unlocked fastboot device..."
"$FASTBOOT" getvar product
"$FASTBOOT" getvar unlock_status

UNLOCK_STATUS=$("$FASTBOOT" getvar unlock_status 2>&1 | grep -i "unlock_status:" | awk '{print tolower($2)}' | tr -d '\r' | head -n1)
if [ "$UNLOCK_STATUS" != "true" ]; then
    echo "Error: unlock_status is '$UNLOCK_STATUS' (expected 'true'). Aborting." >&2
    exit 1
fi

"$FASTBOOT" flash recovery bin/twrp.img
"$FASTBOOT" flash swdl bin/twrp.img
"$FASTBOOT" reboot recovery

echo ""
echo "Done! Your Echo Show 8 is rebooting into TWRP 3.7.0_9-0."
