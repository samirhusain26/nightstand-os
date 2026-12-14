#!/opt/homebrew/bin/bash

set -e

SCRIPT_DIR=$(cd "$(dirname "$0")" && pwd)
cd "$SCRIPT_DIR"

if [ ! -f "$SCRIPT_DIR/profile.sh" ]; then
    echo "Error: profile.sh not found next to this script."
    exit 1
fi

. "$SCRIPT_DIR/profile.sh"

FASTBOOT="/Volumes/DevScratch/android/sdk/platform-tools/fastboot"
TIMEOUT="/opt/homebrew/bin/gtimeout"

declare -A DEVICE_MAP
DEVICE_MAP["CRONOS"]="Echo Show 5 2nd Generation - 2021"
DEVICE_MAP["CROWN"]="Echo Show 8 1st Generation - 2019"
DEVICE_MAP["CHECKERS"]="Echo Show 5 1st Generation - 2019"

echo "=== amonet-fastbrick (macOS runner) ==="

OUTPUT=$("$FASTBOOT" getvar product 2>&1)
PRODUCT=$(echo "$OUTPUT" | grep "product:" | cut -d' ' -f2 | tr -d '\r')
if [ "$PRODUCT" != "CROWN" ]; then
    echo "Error: Expected product CROWN, got '$PRODUCT'"
    echo "$OUTPUT"
    exit 1
fi
echo "Detected: $PRODUCT - ${DEVICE_MAP[$PRODUCT]}"

OUTPUT=$("$FASTBOOT" getvar unlock_status 2>&1)
UNLOCK_STATUS=$(echo "$OUTPUT" | grep "unlock_status:" | cut -d' ' -f2 | head -n1 | tr '[:upper:]' '[:lower:]' | tr -d '\r')
if [ "$UNLOCK_STATUS" = "true" ]; then
    echo "Bootloader is already unlocked!"
    exit 0
fi

OUTPUT=$("$FASTBOOT" getvar lk_build_desc 2>&1)
LK_BUILD_DESC=$(echo "$OUTPUT" | grep "lk_build_desc:" | cut -d' ' -f2- | head -n1 | tr -d '\r')
echo "LK build: $LK_BUILD_DESC"

BUILD_YEAR=$(echo "$LK_BUILD_DESC" | sed -n 's/.*\(20[0-9][0-9]\)[0-9][0-9][0-9][0-9]_[0-9][0-9][0-9][0-9][0-9][0-9].*/\1/p' | head -n1)
if [ -n "$BUILD_YEAR" ] && [ "$BUILD_YEAR" -ge 2026 ]; then
    echo "Error: Firmware from $BUILD_YEAR is patched."
    exit 1
fi

FULL_IMAGE="$DEFAULT_IMAGE"
if [ -n "$LK_BUILD_DESC" ]; then
    for build in "${!IMAGE_MAP[@]}"; do
        case "$LK_BUILD_DESC" in
            "$build"*)
                FULL_IMAGE="${IMAGE_MAP[$build]}"
                break
                ;;
        esac
    done
fi

echo "Payload: $FULL_IMAGE ($(stat -f%z "$FULL_IMAGE") bytes)"
if [ ! -f "$FULL_IMAGE" ]; then
    echo "Error: Payload file not found: $FULL_IMAGE"
    exit 1
fi

echo "Sending payload with fastboot -S 512M (max 5 attempts)..."
attempt=1
while [ $attempt -le 5 ]; do
    echo "--- Attempt $attempt ---"
    set +e
    OUTPUT=$("$TIMEOUT" 20 "$FASTBOOT" -S 512M flash brick "$FULL_IMAGE" 2>&1)
    EXIT_CODE=$?
    set -e

    echo "$OUTPUT"
    echo "(exit code: $EXIT_CODE)"

    if echo "$OUTPUT" | grep -q "eMMC-RO"; then
        echo "ERROR: eMMC is in permanent read-only mode!"
        exit 1
    fi

    if echo "$OUTPUT" | grep -q "Device mismatch"; then
        echo "ERROR: Device mismatch detected!"
        exit 1
    fi

    if echo "$OUTPUT" | grep -q "unable to resparse"; then
        echo "ERROR: fastboot refused unaligned payload size!"
        exit 1
    fi

    if [ $EXIT_CODE -eq 124 ]; then
        echo "Exploit triggered (timed out waiting for fastboot response)!"
        echo "DO NOT UNPLUG THE DEVICE. Waiting for it to finish flashing and reboot..."
        exit 0
    fi

    sleep 2
    attempt=$((attempt + 1))
done

echo "Reached max attempts without triggering exploit."
exit 1
