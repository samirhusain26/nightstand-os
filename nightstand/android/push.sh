#!/usr/bin/env bash
# Install dist/NightstandOS.apk on the Echo over Wi-Fi adb and reopen it. Build first with build.sh.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-$ROOT/dist/NightstandOS.apk}"
# The Echo's LAN address stays out of the repo: set ECHO_HOST or keep it in this local file.
HOST="${ECHO_HOST:-$(cat "$HOME/.local/share/nightstand/echo-host" 2>/dev/null || true)}"

fail() { printf 'push: %s\n' "$*" >&2; exit 1; }
[[ -n "$HOST" ]] || fail "set ECHO_HOST or write the Echo's IP to ~/.local/share/nightstand/echo-host"
[[ -s "$APK" ]] || fail "no APK at $APK; run android/build.sh first"
[[ "$HOST" == *:* ]] || HOST="$HOST:5555"

adb connect "$HOST" | grep -q '^\(already \)\?connected' || fail "can't reach $HOST; is the Echo on Wi-Fi with ADB over network on?"
adb -s "$HOST" install -r "$APK"
adb -s "$HOST" shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n os.nightstand.app/.MainActivity >/dev/null
printf 'push: installed %s on %s\n' "$(basename "$APK")" "$HOST"
