# DirectLink 1.0 · Android and future Windows clients

## Transport decision

| Option | Role and trade-off |
|---|---|
| BLE advertising and GATT | Discovery and small authenticated messages only. Does not need a router. Requires simultaneous BLE peripheral and central support, connectable advertising and negotiated ATT MTU of at least 132. |
| Native Wi-Fi Direct | Default. Receiver is temporary owner, sender is client. No automatic owner election across three phones. Prefer 5 GHz where supported, allow automatic band on explicit failure. Channel and concurrent Wi-Fi support are vendor decisions. |
| Existing Wi-Fi TCP | Explicit sender option. Both endpoints must have non-VPN Wi-Fi and share a reachable IPv4 prefix. No arbitrary destination, manual IP or cellular fallback. Multiple interfaces and client isolation can prevent routing. |
| Android Wi-Fi network request | Recovery for native client join failure while sender UI remains visible. The sender joins the same owner as a Wi-Fi station, possibly with a system dialog. The user can choose this first. The socket is bound to the returned Network and local address. |
| Local-only hotspot | Could replace owner creation on a device lacking P2P. Tethering conflicts, varying gateway discovery and user approval still apply. No hotspot implementation in RC1. |
| Wi-Fi Aware | Attractive router-free data path, but availability varies with hardware and active radios. No assumption that all three devices support it. |
| Google Nearby Connections | Can handle discovery and choose a bearer dynamically. The app cannot require a particular high-bandwidth bearer or ensure a clean handoff. Dropped from both planes. |

## State and ownership

An enabled service owns one BLE server and one active transaction. The UI never owns the network sockets. Each phone can be selected in either direction. No fixed roles. A visible picker starts a filtered scan. Phone entries require a fresh authenticated probe. The picker sorts names plus ID suffix and expires unseen advertisements after 18 seconds. A label is never used to route a file. Selection starts a second challenge pinned to the full 128-bit receiver ID. A peer can reject a concurrent job with BUSY. Crossed simultaneous sends may both be rejected. Retry one at a time.

1. Advertise the service and scan for its UUID. Read the challenge, write the authenticated probe or request, then read the authenticated response. Each GATT operation waits on the relevant callback. A response to a transfer request remains pending until the listener exists or hosting fails.
2. The receiver creates a nonpersistent group, listens for connection broadcasts and reconciles actual group information while DHCP is pending. It requires the expected group name, owner role and live IPv4 interface. It binds a TCP listener to that address on an ephemeral port before returning the route. A LAN request binds the listener only on Wi-Fi.
3. The sender joins using the advertised frequency or requests Android Wi-Fi approval. Validate either the current P2P group and interface or the requested Wi-Fi Network and LinkProperties. Reject unexpected subnets, address mismatches, loopback and multicast endpoints. Authenticate before entering the file loop.
4. Stream sequential files. Require a receiver acceptance, matching SHA-256 and a save acknowledgement per file, then a batch acknowledgement. The receiver writes pending MediaStore rows into Download/DirectLink, closes before publish, and deletes a pending item on failure. On service start it removes only its own pending rows in that directory. A lost acknowledgement after publish creates uncertainty. Check Received before resending.
5. Close sockets, release network requests, remove the matching temporary group, release job locks and resume probing. A failed remote connection may keep the receiver busy until its accept timeout. Idle BLE advertisements continue.

Control connect timeout is 7 seconds, ATT setup steps 4–5 seconds, reply up to 24 seconds. A sender can retry setup once. Group readiness has a 17-second host and 25-second native client limit. The approval request allows 45 seconds. The receiver listens for 85 seconds. TCP connect permits 3 attempts of 4 seconds. Data reads have a 75-second limit and the service checks for stalled progress after 90 seconds. A cancellation closes sockets and interrupts the worker. No automatic replay of unconfirmed files.

## Interoperable bytes

All numeric fields are big endian. Strings are UTF-8. Hex is lowercase. Concatenations use the exact fields given without separators. UUIDs use the canonical textual representation in Control.java.

- Password derivation preserves v0.6. Use PBKDF2-HMAC-SHA256 with salt `DirectLink-v6-pairing-password`, 600000 iterations, 16-byte output K. Match the password exactly without Unicode normalization. Android stores it wrapped by an Android Keystore AES-GCM key. Windows should use a user-scoped OS credential store.
- GATT service 4e9fb663-3c1a-483a-8800-cd2e626d1001, readable and writable characteristic 4e9fb663-3c1a-483a-8800-cd2e626d1002. Negotiate MTU 185 or higher. The first read returns H = receiver ID (16 bytes) followed by a fresh 16-byte random. Client generates N (16 random bytes). Root R = HMAC-SHA256(K, "DL10/control" || H || N). Derive each subkey D(label) = HMAC-SHA256(R, label).
- Write with response N || AES-256-GCM(D("request"), zero nonce, request). Read AES-256-GCM(D("reply"), zero nonce, response). Each label is used exactly once per root. Nonces are 12 bytes, appended tags 16 bytes, no AAD. The message contains mode u8, author ID 16 bytes, IPv4 4 bytes, port u16, frequency MHz u16, name up to 72 bytes. Unused fields are zero. Mode values 0 probe, 1 direct, 2 shared Wi-Fi, 3 busy, 4 setup error, 5 Wi-Fi off. Replies must match the challenged device. Connection close discards state.
- Owner SSID is `DIRECT-DL-` plus the first 12 hex digits of D("group"). WPA2 passphrase is the first 32 hex digits of D("wifi"). Neither is broadcast in diagnostics. A future Windows sender can join as a station or use shared Wi-Fi. The shared Wi-Fi path is the simplest first interoperability test.
- TCP key T = HMAC-SHA256(D("tcp"), sender ID bytes). Server sends u32 0x444c1001 and fresh random A (32 bytes). Client sends fresh B (32 bytes). Client write key = HMAC-SHA256(T, "DL10/client" || A || B). Server write key uses "DL10/server". Frame = u32 ciphertext length including tag followed by AES-256-GCM ciphertext and 16-byte tag. Per-direction nonce = four zero bytes then u64 frame counter starting at zero. Plaintext limit 262144 bytes. Text values each occupy a separate record.
- Client sends `hello`, server sends `ready`, client sends hex sender ID and server sends hex receiver ID. Client sends `FILE`, sanitized basename, decimal size or -1 if unknown. Server replies `ACCEPT`. Data frames end with a zero-plaintext frame followed by a 32-byte SHA-256 record. Server replies `SAVED` then a 32-byte digest after publish. Repeat or send `DONE` and expect `DONE`. File cap 25 GiB. On protocol error discard the connection.

## Threat model and deferred work

This is a shared trust group. A participant with K can impersonate another member. The ID checks prevent accidental misdelivery among honest participants. Stable device IDs can be observed by an active BLE reader. Captured challenge transcripts allow offline password guessing. Use a unique high-entropy passphrase. There is no forward secrecy or independent security audit. Revocation requires changing the password everywhere. A future version should evaluate a reviewed PAKE and per-device signing identities before use with sensitive data.

No byte-range resume is advertised. Safely resuming needs durable URI access after the sender closes, stable content IDs, authenticated offset agreement and verified prefix hashes. Current behavior removes incomplete items, preserves previously published files and asks for a new send. The service never opens a received executable. Windows implementation, SHA-256 readback from physical storage, OEM radio compatibility and real throughput remain separate validation work.
