#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
classes="$(mktemp -d "${TMPDIR:-/tmp}/subway-policy.XXXXXX")"
trap 'rm -rf "$classes"' EXIT
# No Android SDK on this classpath: a class a test uses is compiled from the source path, and must be pure Java.
javac -d "$classes" -sourcepath android/src/main/java android/tests/*.java
for suite in android/tests/*Test.java; do
  name="$(basename "$suite" .java)"
  java -ea -cp "$classes" "os.nightstand.app.$name"
done
