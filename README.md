# DirectLink · Android RC5 and Windows RC3

[Use Find phones for automatic Wi-Fi Direct, run a field check or use a shared LAN](windows/README.md). Install both new builds. This is a test release.

## Earlier Android release notes

[RC2 screen-off setup and verification](BACKGROUND.md)

> **RC1b download build.** This separately signed installation uses com.directlink.personal.rc. The previous RC1 signing backup could not be recovered. No app logic changed. Use the RC1b signing backup for future updates to this installation. The signing incident report documents the older builds.

# DirectLink 1.0 RC1

Personal Android file sharing for Android 10 and later. This is a release candidate pending a three-phone field test. No cloud, accounts, Nearby SDK or Bluetooth file transport. The receiving service advertises over BLE. The selected phone hosts a temporary Wi-Fi Direct group and receives an encrypted TCP stream. There is an explicit shared Wi-Fi mode for an existing network.

## First use

1. Install the **signed** candidate on all phones. Keep v0.8 installed if desired, and stop its receiver to avoid radio contention. Look for **DirectLink 1.0**. Old and new versions cannot exchange files.
2. On each phone enter a distinct name and the same strong, private 8–128 character pairing password. Choose Save and enable receiver. Grant Nearby devices, allow notifications and leave Bluetooth and Wi-Fi on. Android 10–12 also need location permission for discovery. If scanning or Wi-Fi approval fails, check the system Location switch.
3. Press Home on the receivers. In Files, select one or more files, choose Share → DirectLink 1.0 and tap the recipient. Match the six-character suffix on Devices when names coincide. A Wi-Fi approval prompt may appear on the sender. Approve the temporary network only during your own transfer.
4. Use Received for open, consent-based APK installation, share and delete. Files are in internal storage under Download/DirectLink. Show folder opens the Android picker. History is local. Removing a file leaves its history entry until cleared.

Anyone who knows the password belongs to the trusted group and can send files without another prompt. Use synthetic data for evaluation. Keep private clinical files out of the test.

## If a phone goes missing

Check the receiver notification, permissions and both radios. On Pixel, if a locked receiver repeatedly disappears, check Settings → Apps → DirectLink 1.0 → App battery usage, allow background usage and select Unrestricted if available. On Honor, search Settings for App launch, disable Manage automatically for DirectLink 1.0 and enable Auto-launch, Secondary launch and Run in background. If it still stops, check Battery optimization. Menu wording varies. Extra battery use is possible. After force-stop, reopen the app once. Reboot recovery requires first unlock and an enabled receiver.

Refresh discovery restarts the Bluetooth service. If hosting fails, disconnect other P2P groups and enable automatic band on the receiver. The sender first tries a native join and can then ask Android to connect as a Wi-Fi client. To start with this prompt enable Android Wi-Fi approval. If both devices are already on one Wi-Fi subnet you can select shared Wi-Fi only on the sender. Guest isolation, VPN policies and multicast/radio restrictions vary. There is no downgrade to a Bluetooth stream.

## Build and signing

- Use JDK 17, Gradle 8.9, Android SDK 35, AGP 8.7.3. Run `bash tests/run.sh` and `gradle :app:assembleRelease`. The Actions artifact is intentionally unsigned. Install the signed delivery.
- Sign offline with Android Build Tools on PATH and `DIRECTLINK_KEYS` pointing to the private directory containing directlink.p12 and store.pass. Run `bash tools/sign.sh`. It verifies the pinned public certificate before copying the APK. Future updates must retain application ID com.directlink.personal.rc, use the same key and increase versionCode. Update the workflow version assertion when incrementing it. Keep the signing backup private and separate from this repository.
- The v0.8 private key was never saved by Actions. Its certificate cannot sign an update. The separate package protects the old installation and its data. Android isolates settings and scoped downloads across package IDs. Re-enter the password on each phone. Browse old downloads through Files. The password derivation remains compatible. The legacy preferences reader only applies when an installation already owns those preferences.

## Engineering records

- [History and diagnostic findings](docs/AUDIT.md)
- [Transport design and Windows protocol](PROTOCOL.md)
- [Validation and reproducible ADB checks](docs/TESTS.md)
- [Original v0.8](https://github.com/mustafagfx97-arch/Share/tree/archive/v0.8)
