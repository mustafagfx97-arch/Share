#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
javac -d "$tmp" app/src/main/java/com/directlink/Wire.java app/src/main/java/com/directlink/PairPassword.java tests/WireTest.java tests/PairPasswordTest.java
java -cp "$tmp" com.directlink.WireTest


java -cp "$tmp" com.directlink.PairPasswordTest
