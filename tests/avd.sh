#!/usr/bin/env bash
set -euo pipefail
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
test -c /dev/kvm
sudo chown "$(whoami)" /dev/kvm
IMAGE='system-images;android-35;google_apis;x86_64'
sdkmanager --install 'emulator' "$IMAGE" > "$RUNNER_TEMP/sdk-install.log"
echo no | avdmanager create avd --force --name dltest --package "$IMAGE" --device pixel_6
emulator @dltest -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot -no-metrics > "$RUNNER_TEMP/avd.log" 2>&1 &
PID=$!
trap 'kill "$PID" || true' EXIT
timeout 180 adb wait-for-device
for step in {1..100}; do
  if [[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]]; then break; fi
  sleep 2
done
adb shell input keyevent 82
adb shell settings put secure show_ime_with_hard_keyboard 0
python3 -u tests/emulator.py || { adb logcat -b crash -d; exit 1; }
