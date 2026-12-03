# DirectLink v0.2 — experimental Android build
Android 10+. Set the same random pairing key on both devices and enable the receiver service.
- Home: send files, received files, install APK, share, Wi-Fi Direct.
- LAN remains available when no direct group is connected.
- Direct: receiver creates a 5 GHz group (automatic-band fallback); sender connects using the same derived group credentials. Allow nearby-device permissions and accept Android prompts. Both devices must be updated. Direct IP discovery and sockets use the P2P interface. Disconnect direct mode when finished if battery or internet connectivity suffers.
- Received files live in Download/DirectLink. Use library or system document picker for older files; APK install requires Android consent and permission.
- Existing encrypted protocol and tests retained. Single APK export only; split APKs, resumable transfers and Windows client not yet supported. Direct mode and screen-off reliability require real-device testing.
- Debug builds from different runners may have different signing keys. Cache added for future debug builds; not a production signing strategy. Back up pairing key and files before uninstall/reinstall if required. Do not use experimental builds for confidential data until independently reviewed.
