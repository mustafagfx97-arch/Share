# Verification record and device runbook

## What ran

| Environment | Coverage | Outcome |
|---|---|---|
| Linux JVM, Java 21 | Password derivation and case sensitivity, key mismatch, path sanitization, encrypted 83.6 MB loopback and final acknowledgement | Passed |
| JVM transaction test | Six ordered pairs among three distinct IDs with identical names, recipient substitution, stale challenge, wrong key, tag tamper | Passed |
| JVM TCP loopback | Zero, 1,000,000, 100,000,000 and 1,000,000,000 bytes, incremental SHA-256 compared independently, interrupted stream cleanup and bad digest refusal | Passed |
| Actions JDK 17 | JVM suite, non-debuggable release assembly, package ID, version and alignment | Passed |
| Physical Android phones | BLE discovery, P2P and network request interoperability, screen-off and reboot delivery, package installer, speed | Unverified |
| Windows | No client built | Design only |

The JVM tests use synthetic data and a digest sink. No storage or Wi-Fi measurement is inferred. Neither a build nor a virtual radio proves hardware behavior. The procedure below defines the release gates. Never describe RC1 as stable until they pass on the intended phones.

## Prepare three phones

Use Android Platform Tools, Python 3 and USB debugging. Authorize your computer. Run these commands from the source root. Replace PIXEL, HONOR and THIRD everywhere with the serials from the first command. On Windows use python in place of python3 if needed. Do not use real documents.

```sh
adb devices -l
adb -s PIXEL install -r DirectLink-v1.0-rc1b.apk
adb -s HONOR install -r DirectLink-v1.0-rc1b.apk
adb -s THIRD install -r DirectLink-v1.0-rc1b.apk
adb -s PIXEL shell am start -W -n com.directlink.personal.rc/com.directlink.MainActivity
adb -s HONOR shell am start -W -n com.directlink.personal.rc/com.directlink.MainActivity
adb -s THIRD shell am start -W -n com.directlink.personal.rc/com.directlink.MainActivity
```

Stop the old receiver. Set the same temporary unique password on all three, allow Nearby devices and notifications, confirm the service notification. Start with Wi-Fi and Bluetooth on, Wi-Fi disconnected from routers, no active hotspot, no existing P2P group. Leave mobile data off for the first test. Make sure each device has at least 3 GB free. Move any previous DL10 test files away from Download and Download/DirectLink. The script refuses to overwrite existing source samples.

```sh
python3 tests/devices.py status HONOR
python3 tests/devices.py seed PIXEL
python3 tests/devices.py hash
adb -s HONOR shell input keyevent KEYCODE_HOME
adb -s THIRD shell input keyevent KEYCODE_HOME
```

## Required physical checks

1. **Discovery and target selection.** Within one minute the Pixel picker should show the other two phones. Temporarily use the same name on Honor and Third. Match the six-character suffix. Choose all three DL10 files in Downloads on Pixel → Share → DirectLink 1.0 → Honor. Allow Wi-Fi approval on Pixel if prompted. Honor should receive without opening its app. Run the commands below before sending anything to Third. Verify the exact byte hashes and absence on Third.
2. **Reverse and third phone.** In Honor → Received share the 1 MB sample back to Pixel. Verify it under Pixel's DirectLink folder. Repeat Honor → Third and Third → Pixel. Before each trial move old destinations out of the test folder to avoid duplicate suffixes. Run verify with the destination serial and --size 1000000. Verify both peers reappear after group cleanup.
3. **Wrong password.** Change only Third's password. Refresh discovery and wait past the 18-second peer expiry. It must disappear or fail reauthentication. No pending or published file should appear there. Restore the password and confirm discovery.
4. **Contention.** Begin Pixel → Honor 1 GB. While active request Third → Honor. The second sender must get busy or unavailable. No mixing of files, delivery to Third or second simultaneous write is allowed. Retry the second request when idle.
5. **Cancel and recover.** Cancel a 1 GB transfer first on sender and then in a separate trial from the receiving notification. Verify no partial file in Received, then retry 1 MB. Repeat with the receiving device out of range before joining. The listener can wait up to 85 seconds before returning to idle.
6. **Screen off and Doze.** Use the commands below with Honor, then Pixel. Wait at least 15 minutes after locking for a normal screen-off trial. Repeat with forced idle. Record acquisition time, receipt without opening the app and any difference after waking. Always restore idle and battery state. Test once before changing battery settings and again only if needed. Document any OEM-specific failure.
7. **Network interruption.** Disable Wi-Fi during the large transfer and re-enable it. Confirm interruption or a bounded timeout, cleanup, rediscovery and a successful fresh send. Toggle Bluetooth while idle and verify discovery returns. If the shell blocks radio commands, use Android Quick Settings. Test the shared Wi-Fi option separately on a non-isolated access point. Check that changing modes changes the displayed transport and that no bytes flow over mobile data.
8. **Reboot.** Reboot Honor, unlock it once, wait for the foreground notification and run status before launching DirectLink. Send 1 MB from Pixel. Repeat on Pixel. Android force-stop is a separate condition requiring a manual launch.
9. **File operations.** Receive a test PDF, ZIP, image, video and the signed DirectLink APK. Open appropriate samples. Share one, check Show folder, delete the copy and verify History. For APK, choose Install, verify Android requests approval, decline first, then approve a known test build. Disable Allow from this source afterward. Never install an unknown executable.
10. **Settings and upgrade.** Record receiver name, suffix, service state, a history entry and a test file. Run the reinstall command below. Check all persist and authentication works without password entry. Repeat with a higher versionCode using the same pinned signer before the next release. A same-version reinstall does not verify migration from a different package. v0.8 remains separately installed.

```sh
python3 tests/devices.py verify HONOR
python3 tests/devices.py absent THIRD
python3 tests/devices.py verify PIXEL --size 1000000
```

Run each block only at the indicated point in the trial.

```sh
adb -s HONOR shell input keyevent KEYCODE_SLEEP
adb -s HONOR shell dumpsys battery unplug
adb -s HONOR shell dumpsys deviceidle force-idle
adb -s HONOR shell dumpsys deviceidle get deep
# Send the synthetic file now. Restore even when a transfer fails.
adb -s HONOR shell dumpsys deviceidle unforce
adb -s HONOR shell dumpsys battery reset
adb -s HONOR shell input keyevent KEYCODE_WAKEUP
```

```sh
adb -s HONOR shell svc wifi disable
adb -s HONOR shell svc wifi enable
adb -s HONOR shell cmd bluetooth_manager disable
adb -s HONOR shell cmd bluetooth_manager enable
python3 tests/devices.py status HONOR
```

```sh
adb -s HONOR reboot
adb -s HONOR wait-for-device
# Unlock once and wait for Android to finish starting.
python3 tests/devices.py status HONOR
adb -s HONOR install -r DirectLink-v1.0-rc1b.apk
python3 tests/devices.py status HONOR
```

## Diagnostics and throughput

On both phones open Settings → Diagnostics → Export. Compare matching timestamps, host creation, join, approval, route, authenticated setup, bytes and exception class. Check system status with the helper. Do not post raw system dumps, passwords, keys or private files. The bounded in-app event log contains stages and counts. History contains file names and is separate.

For every pair record OS version, screen state, mode, sender/receiver, trial count, setup ms, file bytes, transfer ms, decimal MB/s, SHA-256 and final outcome. Use three 1 GB trials per direction. Compare median and lowest speeds, and count failed attempts separately. Setup ends after socket authentication. File time on the sender runs from metadata submission through the verified save receipt. MB/s = bytes / elapsed milliseconds / 1000. ETA uses the current file average and is withheld for unknown sizes. No observed phone speed is available yet. The 10–30 MB/s target remains unverified.
