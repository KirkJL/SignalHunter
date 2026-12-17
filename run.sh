#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
javac -d "$OUT" app/src/main/java/com/signalhunt/locator/SignalMath.java tests/SignalMathTest.java
java -cp "$OUT" SignalMathTest
