# Screen-off reception · RC2

Install this build over RC1b on each phone. It keeps the RC1b application ID, signing certificate and pairing preferences. Open Devices and tap **Allow screen-off reception** if Android has not already exempted the app. Confirm the system prompt to allow local file transfers during deep sleep. Android may use more battery. Background reception requires an enabled receiver, Bluetooth, Wi-Fi and the Nearby devices permission. The receiver stays discoverable with its screen off. A direct Wi-Fi session is created only when a transfer is requested. The sender may need to approve Android's Wi-Fi dialog.

On Honor, search Settings for **App launch**. Select DirectLink, choose manual management and enable Auto-launch, Secondary launch and Run in background. If Android lists DirectLink as restricted, allow background usage. Avoid force-stop. After restarting, unlock once for access to stored credentials. A powered-off device cannot receive files.

## Implementation

The connected-device service outlives the activity. A single filtered Bluetooth scan tracks previously verified devices while the picker is hidden. The display going dark does not stop the advertisement or scanner. The picker performs fresh challenge checks and every transfer reauthenticates the full recipient ID. Radio advertising uses legacy-compatible advertising sets with stop and failure callbacks. Scanner retries do not tear down the GATT server. An authenticated inbound request acquires a bounded CPU lock before enqueueing work. No permanent CPU or Wi-Fi lock is held while idle. No cloud or Internet wake service is required.

Settings and exported diagnostics report the battery exemption, receiver state, idle transitions and whether the display was interactive at the time of an authenticated offer. Background limits may delay or prevent callbacks. An operating system force-stop must be cleared by launching the app again.

## Verification scope

The debug-only Android 15 test puts the app in the background and turns the display off. A shell-permission-protected synthetic test then runs the receiver job over an encrypted loopback socket, checks the final acknowledgement while the display remains off, and verifies the saved 1 MB file hash from ADB. The forced-idle test checks service presence only. The release manifest excludes the synthetic test. No emulator test establishes that a physical phone can wake via BLE or create a Wi-Fi Direct group in Doze.

For a field check, press Home on the receiver, lock it and leave it untouched for at least 15 minutes. Send a small synthetic file, then a large one from the second phone. Verify both appeared under Download/DirectLink and check for an authenticated offer with interactive=false in Diagnostics. Repeat in reverse and after reboot and first unlock. Do not open the receiver UI until the sender has a result. See docs/TESTS.md for additional checks, using the RC2 filename and package com.directlink.personal.rc.
