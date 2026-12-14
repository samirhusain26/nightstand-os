#!/usr/bin/env bash
# Emulator-only build: the same app with 64-bit ARM libraries, for the Android 11 emulator
# (EchoShow8_API30), whose image runs no 32-bit apps. Never install this on an Echo: build.sh
# makes the Echo's APK and is the only script that checks it.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}}"
OUTPUT="${NIGHTSTAND_APK_OUTPUT:-$ROOT/dist/NightstandOS-emulator.apk}"
KEYSTORE="${NIGHTSTAND_KEYSTORE:-$HOME/.local/share/nightstand/debug.keystore}"
: "${NIGHTSTAND_SIGN_STORE_PASSWORD:?Set NIGHTSTAND_SIGN_STORE_PASSWORD from local signing credentials.}"
export NIGHTSTAND_SIGN_KEY_PASSWORD="${NIGHTSTAND_SIGN_KEY_PASSWORD:-$NIGHTSTAND_SIGN_STORE_PASSWORD}"
PY311="$(uv python find 3.11)"

JOB_ROOT="$(mktemp -d "${TMPDIR:-/tmp}/nightstand-emulator.XXXXXX")"
trap 'rm -rf "$JOB_ROOT"' EXIT

cd "$ROOT/android"
CHAQUOPY_BUILD_PYTHON="$PY311" ./gradlew --no-daemon --project-cache-dir "$JOB_ROOT/gradle-project-cache" \
  -PnightstandBuildDir="$JOB_ROOT/app" -PnightstandAbi=arm64-v8a \
  -Pandroid.aapt2FromMavenOverride="$SDK/build-tools/36.0.0/aapt2" assembleRelease
mkdir -p "$(dirname "$OUTPUT")"
"$SDK/build-tools/36.0.0/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "${NIGHTSTAND_KEY_ALIAS:-androiddebugkey}" \
  --ks-pass env:NIGHTSTAND_SIGN_STORE_PASSWORD --key-pass env:NIGHTSTAND_SIGN_KEY_PASSWORD \
  --out "$OUTPUT" "$JOB_ROOT/app/outputs/apk/release/app-release-unsigned.apk"
NATIVE="$("$SDK/build-tools/36.0.0/aapt" dump badging "$OUTPUT" | sed -n '/^native-code:/p')"
[[ "$NATIVE" == *arm64-v8a* ]] || { printf 'emulator build: no arm64-v8a libraries in %s\n' "$OUTPUT" >&2; exit 1; }
printf 'Built %s (emulator only)\n' "$OUTPUT"
