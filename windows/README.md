# DirectLink for Windows · 1.0 RC

Run DirectLink-Windows-x64.exe on Windows 10 or 11 x64 with the built-in .NET Framework 4.8 or newer. Keep the EXE in a permanent location if you choose automatic login startup. There is no installer or administrative service. This preview has no publisher certificate. Check the digest in the release notes before use.

## First connection

1. Update every phone to DirectLink 1.0 RC3. It installs over RC2 with the same certificate and settings. Enable the receiver on each phone. RC2 alone has no desktop discovery code.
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

Check the PC is awake, the tray icon is present, matching passwords, receiver notification, phone Wi-Fi and private firewall permission. Some guest networks, VPNs and hospital networks block broadcast or peer traffic. Do not disable the firewall. Use a trusted home network or a private hotspot with host reachability. Wait one discovery interval and tap Refresh discovery on Android. Windows does not implement autonomous Wi-Fi Direct group creation.

## Engineering checks

Run windows/build.ps1 from the repository root in a clean, isolated Windows CI runner with Roslyn and JDK 17. The build pipeline uses synthetic data. Interop.cs and Interop.java exercise the actual Windows server and Android protocol classes over local loopback. A separate check opens the WinForms executable, verifies pairing-key storage and tray behavior. Those tests do not establish driver compatibility, real-world speed, or locked-screen reception over a wireless LAN. For physical testing send a synthetic file from each phone, verify file hashes using Get-FileHash and adb shell sha256sum, and return a different file to one selected phone. Confirm the other phones receive nothing. Repeat after locking the phone, cycling Wi-Fi, closing to tray, and reconnecting Windows.
