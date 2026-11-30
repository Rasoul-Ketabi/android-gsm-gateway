# 0.7.3 UC / PBX diagnostics

This is a diagnostic-only incremental update from 0.7.2. It does not change PAL authentication rules, SIP grants, UC authentication rules, SMS destination validation, carrier submission, TLS identity, LPC heartbeat, or native audio.

## Added safe diagnostics

- PAL/PBX: records whether the /pbx/ws WebSocket reached the Android server, whether direct-password or nonce authentication was used, and whether account/tenant/password/proof validation failed. No password, nonce, token, phone number, or message body is logged.
- UC: records SendText and SearchTexts RPC arrival and a bounded reason code for Access denied: chat-not-ready, send-target-shape, send-recipient-id, send-tenant, send-content-type, recipient-not-in-directory, or a generic storage authorization failure.
- UC send status: distinguishes a backend-accepted request from disabled/rate-limited/no-default-SIM and invalid destination/text outcomes. Android radio submission and carrier delivery remain separate states.
- PAL RPC authorization failures are logged by method only.

## Reading the exported log

- PAL/PBX WebSocket opened absent after an iPhone connection attempt: the connection did not reach the WebSocket handler; investigate LAN reachability, hostname resolution, port, or TLS before changing account credentials.
- PAL/PBX WebSocket opened followed by PAL login rejected: inspect the corresponding account/tenant/password/proof reason.
- PAL local account authenticated present but no SIP REGISTER acknowledged: the PAL login worked; inspect SIP transport/grant and iPhone registration.
- UC challenge proof verified, UC SMS account authenticated, and UC SMS chat ready present: UC authentication completed. A later UC RPC denied: SendText reason=... identifies the authorization gate that returned Access denied.
- UC SMS SendText accepted by backend followed by SMS submitted to Android radio: the request passed authorization and was handed to Android telephony; delivery is not yet confirmed until a carrier delivery report is received.

## Device test

1. Keep the existing Android account, certificate, iPhone trust, and network configuration. Do not clear app data, regenerate the CA, or uninstall.
2. Start the gateway on Android and note the displayed LAN address.
3. Open Brekeke on iPhone and reproduce the PBX connection attempt once.
4. If UC chat connects, open an existing SMS recipient thread. Only attempt a real test SMS if willing to incur carrier charges.
5. Export Diagnostics & lab tools → Export diagnostic log (.txt) from Android and share the exported file. Do not share passwords, private certificates, or signing material.

This build is not evidence that the iPhone PBX or SMS send issue is fixed. It is intended to identify the failing stage without logging private payloads.
