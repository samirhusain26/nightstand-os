#!/usr/bin/env bash
# Lint NewApi: fails on any call newer than the Echo's Android 11 (API 30) that has no guard.
# The host tests run at SDK 35 and cannot catch these. Needs JAVA_HOME (JDK 17) and ANDROID_HOME.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}}"
PY311="$(uv python find 3.11)"
JOB_ROOT="$(mktemp -d "${TMPDIR:-/tmp}/subwayguide-lint.XXXXXX")"
trap 'rm -rf "$JOB_ROOT"' EXIT

cd "$ROOT/android"
if ! CHAQUOPY_BUILD_PYTHON="$PY311" ./gradlew --no-daemon -q --project-cache-dir "$JOB_ROOT/gradle-project-cache" \
  -PsubwayboardBuildDir="$JOB_ROOT/app" \
  -Pandroid.aapt2FromMavenOverride="$SDK/build-tools/36.0.0/aapt2" lintRelease; then
  cat "$JOB_ROOT"/app/reports/lint-results-release.txt 2>/dev/null || true
  exit 1
fi
printf 'Lint NewApi passed.\n'
