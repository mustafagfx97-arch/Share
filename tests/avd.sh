#!/usr/bin/env bash
set -euo pipefail
adb shell input keyevent 82
adb shell settings put secure show_ime_with_hard_keyboard 0
python3 -u tests/emulator.py || { adb logcat -b crash -d; exit 1; }
