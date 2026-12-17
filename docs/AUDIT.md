# DirectLink engineering audit

Reviewed the full patches of all eleven commits through 9adec273. Reconstructed each revision by replaying the patches in order. The two device captures were inspected privately. The repository contains no screenshots, pairing material or user file names.

| Revision | Implementation and failure boundary |
|---|---|
| 6858f8a | Initial README. |
| bb5184c · 0.1 | LAN UDP discovery, manual IP, PSK challenge and TCP encrypted records. An IP alone establishes neither a route nor peer identity. Broadcast scope, network isolation and stale addresses are plausible causes. No original packet trace is available. |
| b4a51a9 | First CI workflow. The socket test used a local JVM. |
| 6f2a2f2 | Runner SDK setup fixed. No networking behavior change. |
| b28266a · 0.2 | Explicit P2P creation and join, file library and debug signing cache. User role selection and independent timing on two phones. |
| cb272e6 · 0.3 | Automatic owner election from peer IDs, retries, fast mode by default. A remembered ID or LAN discovery cannot establish current P2P reachability. Peer choice could diverge across three devices. |
| 99cca78 · 0.4 | Native peer/service discovery, connect to system peers and verify TCP. Android discovery and approval were still prerequisites to identifying a usable peer. Scan failure callbacks could be discarded. |
| 0ec7cb0 · 0.5 | Nearby point-to-point discovery and transport, endpoint HMAC over the Nearby token, one peer at a time. The underlying bearer remained SDK-selected. |
| a7228e2 · 0.6 | PBKDF2 password entry and tests. The derived key in preferences was sufficient for impersonation. A fixed service identifier let observers test guesses. |
| 716c91c · 0.7 | Nearby cluster and exact endpoint selection improved multi-device discovery, with lower bandwidth priority. The transfer screenshot shows 0.1 MB/s to Pixel 8. That is measured application progress. It cannot identify Bluetooth, Wi-Fi, storage speed or a failed upgrade as the cause. |
| 9adec27 · 0.8 | Nearby cluster setup, separate P2P group, encrypted TCP. A 5.81 GHz sender waiting for DNY-NX9 confirms the sender saw a local group and interface. The label was set before bind. No receiver-side join result, DHCP result, socket acceptance or identity proof is established by that image. |

## What broke in 0.8

FastLink sent fast_ack before the receiver began joining. The receiver slept for 1.8 seconds. Both sides stopped all endpoints and slept a further 0.9 seconds without an Android radio-release acknowledgement. The sender spent the same 45-second deadline acquiring an address and accepting a peer. The receiver retried connect without using its action result. Socket failures were swallowed. Suspending Nearby cleared the only path for reporting a receiver-side error and emptied the peer list. P2P channel loss canceled a job without rebuilding the channel. The notification claimed an active link even when initialization failed. There was no explicit Bluetooth state recovery or receiver-side persistent failure record.

Nearby may itself use Wi-Fi, and stopping its endpoints does not provide an ownership handoff to WifiP2pManager. Radio contention is plausible. No synchronized traces from both phones prove it. Version 1 removes the Nearby dependency and changes which phone hosts. The requesting sender stays in the foreground for Android Wi-Fi approval. The receiver reports its endpoint only after group, interface, address and listening socket checks. A second authenticated TCP exchange is required before file metadata or content is sent.

## Signing incident

The original [v0.8 run](https://github.com/mustafagfx97-arch/Share/actions/runs/50015253371) logged a cache miss and a post-job path validation warning. No keystore was saved at the configured path. The supplied v0.8 APK certificate SHA-256 was d8f6f357c96b240557f7b4ca9d71d82aa868e3de0bfce6a45118d65130af58d3. The first reconstruction build [blocked the mismatched signer](https://github.com/mustafagfx97-arch/Share/actions/runs/50065551095). The original private key cannot be reconstructed from a signed APK. No old-package build was distributed.

The new release identity is pinned by tools/sign.sh. Its SHA-256 is 5e9799d729111a51c2c7d1cb296a484e4c662940a568148f334b1fff6a8b940a. It lives outside Actions, Git and their caches. Loss of the private backup prevents future in-place upgrades.

## Operational limits

A connectedDevice foreground service, sticky restart and boot/package replacement receiver improve availability. The OS still controls process lifetime, Doze, App Standby, network access, scan scheduling and post-boot execution. Automatic start may be deferred. No permanent CPU lock, blanket exemption or hidden permission is requested. CPU and Wi-Fi locks are scoped to a job, with a one-hour CPU timeout. A terminated process loses an active transfer. Discovery is asymmetric at idle by design. The service advertises while the picker initiates scanning. An advertising failure or disabled radio must be corrected before discovery can work.

## References

[Nearby strategies](https://developers.google.com/nearby/connections/strategies) · [Android BLE background](https://developer.android.com/develop/connectivity/bluetooth/ble/background) · [Wi-Fi Direct](https://developer.android.com/develop/connectivity/wifi/wifi-direct) · [Wi-Fi network request](https://developer.android.com/develop/connectivity/wifi/wifi-bootstrap) · [Wi-Fi Aware](https://developer.android.com/develop/connectivity/wifi/wifi-aware) · [Foreground service restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) · [Doze](https://developer.android.com/training/monitoring-device-state/doze-standby) · [Honor App launch](https://www.honor.com/global/support/content/en-us00406923/) · [Android signing](https://developer.android.com/studio/publish/app-signing) · [Actions cache](https://docs.github.com/en/actions/reference/workflows-and-actions/dependency-caching).
