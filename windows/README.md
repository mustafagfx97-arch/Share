# DirectLink for Windows · 1.0 RC3 and Android RC5

Run DirectLink-Windows-x64-RC3.exe on Windows 10 or 11 x64 with the built-in .NET Framework 4.8 or newer. Keep the EXE in a permanent location if you choose automatic login startup. There is no installer or administrative service. This preview has no publisher certificate. Check the digest in the release notes before use.

## Find phones · no internet or router required

1. Exit the previous Windows build using the tray menu. Start the new EXE and update the phone over RC4. Keep the same strong pairing password. Save settings again on Windows if startup at sign-in should use the new path.
2. On the phone verify that the receiver is enabled and that Nearby devices permission is granted. Leave Wi-Fi and Bluetooth on for both devices. Stop any older manual session.
3. In Windows choose **Find phones**. Verify the name and the six-character ID, click the phone and choose **Connect**. Windows may request Bluetooth or location access for Wi-Fi. Connecting temporarily switches the first Windows Wi-Fi adapter to the selected phone. No Wi-Fi password entry or IP is needed.
4. Wait for the authenticated device to appear under WI-FI DIRECT. Send files normally or use Android Share → DirectLink → computer. Closing the Windows window keeps the receiver in the tray. Disconnect releases the temporary association. Rejoin your original Wi-Fi if Windows does not restore it. The next automatic connection starts from the computer.
5. To require a tap on the phone first, turn on Settings → Require manual start for computer Wi-Fi Direct. A phone already hosting a group can report Busy. Stop it from Devices or wait for the automatic group to expire after about 65 seconds without a PC or transfer.

### Automatic connection design and limitations

Windows filters Bluetooth LE advertisements for the DirectLink GATT service. A nonce-based DL10 probe authenticates each name. The second exchange targets the selected ID and requests a temporary Wi-Fi group. The password holder can initiate the connection while the phone receiver is running, even with a locked screen if the OS permits. The phone sends an authenticated reply after binding its TCP listener. Both participants derive the one-session network credentials. Windows uses an in-memory temporary WPA2 profile, verifies association and requires an on-link address from that specific Wi-Fi interface. Both peers check the expected ID again at the encrypted TCP handshake. Bluetooth carries negotiation only.

Automatic setup needs a working Bluetooth LE adapter, Windows GATT support, sufficient ATT packet capacity, Android Wi-Fi Direct group support and a compatible Wi-Fi band. Screen-off discovery depends on the device and its battery settings. If a GATT operation times out or the wireless driver blocks a temporary connection, use the manual option below. In Windows 11, check Privacy & security → Location if access is denied. If the phone cannot host, try Settings → Let Android choose the band.

CI passes synthetic protocol messages between the Java and Windows implementations, validates the generated temporary Wi-Fi profile against independently derived credentials, and checks rejection of tampered messages or an unexpected target. No test runner establishes a real Bluetooth or Wi-Fi Direct radio connection. To check on actual hardware, repeat the field check below with the screen locked before pressing Find phones. With two matching phone names, compare their ID suffixes. Verify the other phone never receives the file. Repeat with a wrong password and check that the phone does not appear. Use synthetic test files only.

## Manual option without a router

1. Quit the old Windows app using Exit in the system tray. Launch the new executable from its permanent location. If you want login startup, save Settings again to update the executable path. Install the signed RC5 Android update over RC4 and enable the receiver. The same long, private pairing password must be saved on both devices.
2. Enable Wi-Fi on both devices. On one phone open Devices and tap **Manual PC connection**. The phone creates a temporary Wi-Fi Direct group. Stop any other hotspot first. If creation fails, enable Location and try Settings → Let Android choose the band.
3. Join the exact DIRECT-DL network displayed on the phone using Windows Wi-Fi. Use the temporary Wi-Fi password displayed there only for joining the network. Remain connected even if Windows reports no internet. Avoid sharing screenshots of that password.
4. Click **Manual link** in the Windows application. Wait for WI-FI DIRECT and the device name. Select it by its ID, choose files and send. For the reverse direction use Share → DirectLink on Android and select the PC. Leave the group running between transfers. Choose **Stop offline network** on the phone to release Wi-Fi Direct and resume regular phone discovery.
5. For a different phone repeat the process on that phone. A single Wi-Fi adapter usually joins one such network at a time. Multiple phones can use the existing shared LAN mode together.

### Manual connection details

The phone creates a nonpersistent Wi-Fi Direct group with fresh credentials, verifies the group name, role and local IPv4 address, then binds TCP 45977 only to that interface. Windows acts as an ordinary Wi-Fi client. After the user requests an offline connection the app considers only the on-link DHCP server or gateway of an active Wi-Fi adapter, binds the source address and opens the connection outbound. Windows needs no special inbound firewall rule for this path. No manual IP or cloud lookup is involved. If the adapter reports neither a local gateway nor a DHCP server the connection fails. Wi-Fi Direct support on Android and a compatible Wi-Fi adapter and band are required.

The phone challenges the PC with a fresh nonce, verifies the response, then establishes an encrypted DLPC1 session targeted to that computer. DUPLEX allows either side to request a transfer on this socket. The computer offers a download or checks for an upload request. A sender must wait for READY. Each transfer ends the session and Windows initiates another while the same adapter and peer route remain available. Interrupted files require manual retry. One active transfer per device. The service hosts the temporary group until stopped or disconnected. The network needs recreating after a reboot or process loss.

### Field check

Use a synthetic file first. Disable mobile data, disconnect Ethernet and leave your usual router out of the test. In PowerShell run `$p = Join-Path $env:TEMP 'dl-10mb.bin'`, then `[IO.File]::WriteAllBytes($p, (New-Object byte[] 10000000))` and `Get-FileHash $p`. Send the file to the selected phone and verify with `adb shell sha256sum /sdcard/Download/DirectLink/dl-10mb.bin`. Send it back and compare `Get-FileHash "$env:USERPROFILE\Downloads\DirectLink\dl-10mb.bin"`. Use the actual saved names if a file already existed. Repeat after locking the phone. The Windows CI test verifies both directions with 10 MB on loopback across two separate sessions. It cannot exercise a physical adapter, a phone's DHCP service or wireless throughput.

## Shared network mode

1. Update every phone to DirectLink 1.0 RC5. It installs over RC4 with the same certificate and settings. Enable the receiver on each phone. RC2 alone has no desktop discovery code.
2. Connect the phones and PC to one trusted IPv4 subnet. The computer may use Ethernet or Wi-Fi. A Windows mobile hotspot can also provide this network if clients can reach the host. File data is transferred locally. Windows and other apps can still use an Internet connection if one is present.
3. On the PC, enter a friendly name and the exact same strong passphrase as on the phones. Allow DirectLink in Windows Firewall for private networks only. Permit TCP and UDP 45976 for this app on that network. No port forwarding, public server or IP entry is required.
4. To send from a phone select files in Android, Share, DirectLink, then the PC label. To send from Windows choose a device by name and six-character ID suffix, select or drop one or more files and click Send files. Keep both ends awake during the first trial.
5. Windows saves to the user profile under Downloads/DirectLink. Use Open received folder. Android saves in Download/DirectLink. The app never executes received content. Windows adds the downloaded-file security marker where supported. Completed files are never overwritten.
6. Close hides the window. Double-click the notification-area icon to restore. Exit ends reception. Login startup is optional. Windows sleep, shutdown or signing out stops connectivity. The app does not wake a sleeping PC.

## Connection and trust

The desktop path supplements the existing radio path between phones. Phone clients use a Wi-Fi-bound socket and subnet checks. The computer accepts only on-link IPv4 clients on active Ethernet or Wi-Fi adapters. Desktop discovery uses a fresh 16-byte nonce and HMAC-SHA256 over DLPC1? and nonce. The computer replies with DLPC1!, nonce, binary computer ID and a MAC over that complete response. Only after an encrypted session and ID check does either side show a name. The Windows implementation uses the same PBKDF2 password derivation, directional AES-GCM framing, SHA-256 and per-file receipts as the Android client. It uses Windows CNG and protects the stored derived key with DPAPI scoped to this Windows user. Local history contains the last 60 transfer labels in %LOCALAPPDATA%/DirectLink/history.txt. Do not share that file.

The TCP key is HMAC-SHA256 of the UTF-8 label DLPC1/session and binary target computer ID, using the group key. The Java client and C# host exchange an encrypted command, target ID, sender ID and display name. The PC returns HERE, ID and name. PUSH opens a new transfer to the computer. LISTEN keeps one phone-originated encrypted TCP session per computer for a future OFFER addressed to the phone ID. The recipient replies READY or BUSY. Idle sessions use PING/PONG and the phone rediscovers after disconnect. INFO allows another computer to authenticate a peer before PUSH. Only one transaction per device runs at once.

All participants trust anyone with the password to deliver files. A participant could impersonate another group member. Captured challenge messages allow offline password guesses, so use a long unique password. Reserve this preview for personal test files. Unconfirmed files need manual retry. Check the destination first if a final confirmation was lost.

## If a device does not appear

Check the PC is awake, the tray icon is present, matching passwords, receiver notification, phone Wi-Fi and private firewall permission. Some guest networks, VPNs and hospital networks block broadcast or peer traffic. Do not disable the firewall. Use a trusted home network or a private hotspot with host reachability. Wait one discovery interval and tap Refresh discovery on Android. For the offline path the phone hosts the Wi-Fi Direct group.

## Engineering checks

Run windows/build.ps1 from the repository root in a clean, isolated Windows CI runner with Roslyn and JDK 17. The build pipeline uses synthetic data. Interop.cs and Interop.java exercise the actual Windows server and Android protocol classes over local loopback. A separate check opens the WinForms executable, verifies pairing-key storage and tray behavior. Those tests do not establish driver compatibility, real-world speed, or locked-screen reception over a wireless LAN. For physical testing send a synthetic file from each phone, verify file hashes using Get-FileHash and adb shell sha256sum, and return a different file to one selected phone. Confirm the other phones receive nothing. Repeat after locking the phone, cycling Wi-Fi, closing to tray, and reconnecting Windows.
