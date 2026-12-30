#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -d "$tmp" app/src/main/java/com/directlink/{Wire,PairPassword,Control,Transfer,DeskWire}.java tests/*.java
for test in PairPasswordTest WireTest TransactionTest OfflineTest; do
  java -Xmx256m -cp "$tmp" com.directlink."$test"
done
