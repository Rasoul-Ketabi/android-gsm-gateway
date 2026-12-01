# Android GSM Gateway — 0.4.4 log export

See [log export instructions](docs/LOG-EXPORT.md).

# Android GSM Gateway — 0.4.3 audio negotiation lab

See [test instructions](docs/AUDIO-NEGOTIATION.md).

# Android GSM Gateway — 0.4.1 recovery lab

See [recovery test](docs/RECOVERY-LAB.md).

# Android GSM Gateway — 0.4.0 foreground audio lab

See [audio lab instructions](docs/AUDIO-LAB.md). No GSM or SMS yet.

# Android GSM Gateway — 0.3.0 SIP registration lab

[New SIP and stable hostname test instructions](docs/SIP-LAB.md). Existing LPC protocol: [LPC laboratory](docs/LPC-LAB.md). No GSM/audio/SMS yet. Releases: https://github.com/Rasoul-Ketabi/android-gsm-gateway/releases

## Historical README
# Android GSM Gateway — 0.2.0 LPC lab

See [LPC laboratory instructions](docs/LPC-LAB.md). Android 11+, local-only PAL subset and LPC TLS framing. No real calls/SMS yet.

## Prior transport probe documentation
# Android GSM Gateway — 0.1.1 PAL transport probe

Independent offline-first lab project. The intended production server runs inside Android; the App Store Brekeke Phone remains unmodified. This is NOT a SIP registrar, compatible PBX, or working call/SMS gateway. No commercial server or vendor license bypass.

## Build
GitHub Actions builds a debug APK; download the artifact from Actions after a successful run. Local build: JDK 17, Android SDK 35, Gradle 8.9, then gradle :app:assembleDebug. Runtime has no Internet dependency. Android 11+; Java-only at this stage.

## Test with iPhone
1. On a trusted isolated Wi-Fi network find the private Android IPv4. On a PC with Bash, Python 3 and OpenSSL run bash tools/create-test-cert.sh 192.168.1.20 lab-certs (replace IP). Choose a unique PKCS#12 password. Never commit generated keys.
2. Transfer server.p12 privately to Android and only lab-ca.cer to iPhone. Install this locally generated test CA and enable full trust in Settings > General > About > Certificate Trust Settings. Remove it after testing. Never disable TLS verification or install a CA from an untrusted party.
3. Start GSM Gateway Lab on the Android IP, port 8443, test extension 1001 and random displayed password. Select the PKCS#12 identity and password; wait for WSS listener ready. Keep the Activity open.
4. In Brekeke create a new account with local test credentials, Android IP and port 8443, TURN/UC/Push off initially if available. A complete login is EXPECTED to fail. The probe tests TLS and /pbx/ws reachability and distinguishes URL credentials from missing password. No actual PAL login notifications or nonce challenge yet.
5. Record sanitized Android diagnostics, iOS version and error. Repeat on Wi-Fi with Internet disabled. Stop the probe and remove temporary certificates afterward.

## Tests
python tests/test_probe.py with JDK, OpenSSL, Python websocket-client and a local Java-WebSocket jar (set WEBSOCKET_JAR if needed). Six tests passed on host JVM before migration, not necessarily with the pinned Android dependency. No Android/iOS device test yet.

## Phase gates
- Verify real App Store TLS and authentication format; implement documented PAL login with genuine local authentication.
- Verify LPC registration and offline locked-screen incoming call. Reassess if commercial license or external service is required.
- Standard embedded SIP registrar, WebRTC bridge, UC/SMS adapter, GSM audio backends. Preserve ordinary SIP support.
- No Bluetooth, required VPS, runtime cloud, or embedded web admin panel.

References:
- https://docs.brekeke.com/pbx/brekeke-pal-websocket-usage
- https://docs.brekeke.com/pbx/connecting-with-brekeke-pal-websocket
- https://github.com/brekekesoftware/brekekephone

Diagnostic only. Not hardened for public networks. Never expose the port to the Internet or reuse production passwords.

## 0.1.1 diagnostic fix
Removed the redundant Android network-interface lookup before binding to the exact private IPv4; the kernel still validates address ownership. Added stage-specific sanitized startup errors. Keep the same test certificates if still valid and the LAN IP is unchanged. Android runtime retest pending.

## Downloads and handoff
Versioned diagnostic APK and full source ZIP: https://github.com/Rasoul-Ketabi/android-gsm-gateway/releases . The publish job runs after a successful main build. Check the actual release before downloading. Read [FULL-CONTEXT.md](FULL-CONTEXT.md), [HANDOFF.md](HANDOFF.md), [CHANGELOG.md](CHANGELOG.md). Each release carries these files and checksums. Debug signing may change between CI jobs; uninstall the old diagnostic app if Android rejects the update.


# 0.4.2 audio diagnostics
User reported on 0.4.1: settings and landscape work, iPhone-to-Android call connected but silent both directions, Android-to-iPhone connected with iPhone audio audible on Android only, online and offline. Screenshots show ICE connected and SIP ACK, recurrent WSS 1008, and a separate outgoing 487. Root cause of audio failure is unconfirmed. This patch explicitly negotiates SEND_RECV audio transceiver, enables recording/playout, selects MIC as compatibility default (VOICE_COMMUNICATION and VOICE_RECOGNITION optional), adds record/playback callbacks and five-second RTP/capture statistics. No PCM/audio recordings stored or transmitted outside existing call; only aggregate peak/sample counters. SIP grant expiry extended to 5 minutes for reconnect tolerance with bounded grants and preserved auth; sanitized rejection reasons identify 1008. Not proof of fixing all audio issues. Test both directions for 15 seconds, alternating speech and silence. Copy log. If mic samples/peak zero try each alternate source after stopping/restarting gateway. No GSM calls/SMS yet.


## 0.4.5
# 0.4.5 adaptive audio input
V0.4.4 device log confirms sendrecv, RX but zero TX, AudioRecord INIT ERROR. Standard no-root backend remains default and supported on future devices. On explicit answer/dial probe mono PCM16 source/rate at 16k, 8k, 48k, 44.1k, 32k. Prefer 16k as used by Tether. Release preflight record before WebRTC creates its own device. Override input rate only. Log aggregate counts and sanitized detailed errors, no PCM stored. Fail call setup if no profile is usable. Not proof of fixing hardware. Future backend selection: standard Android API, ADB/shell where supported, optional Magisk Root, explicitly user chosen, verify actual UID; no silent privilege escalation or fallback; do not require root globally. Separate PCM device adapter required for cellular audio; stock Java ADM cannot substitute external PCM merely by granting root. Tether uses app_process with authenticated loopback and Android 11 voice_downlink/voice_call and telephony_tx; real device verification required. No GSM integration yet. Preserve SIP/LPC and log export.


## 0.4.6
# 0.4.6 quality-first standard audio
Auto probes rates in descending order across supported sources: 48k, 44.1k, 32k, 16k, 8k; no BLE bandwidth constraint or forced narrowband codec. Explicit fixed capture rate for diagnosis if the preflight succeeds but WebRTC init fails. Output sample rate and negotiated Opus unchanged. Device audio HAL and cellular source impose real limits; upsampling is not quality improvement. Standard path stays default; future ADB and Magisk backends must be explicit independent choices. No Root helper/PCM bridge implemented yet. Do not equate root with guaranteed telephony injection. Preserve all prior settings and exports.


## 0.4.7
# 0.4.7 call recovery and optional Magisk diagnostics
Evidence: all 15 standard input profiles failed on Android 11 ARM32; v0.4.6 aborted lab calls before SDP. Standard input probe is now advisory. When no profile succeeds, continue using chosen source and forced rate or platform default (auto). No false claim of working TX. SDP negotiation stays bidirectional; this remains a foreground lab, not a real GSM bridge.
Two explicit optional one-shot Magisk diagnostics: stop gateway first; TEST MAGISK ROOT MICROPHONE outside cellular calls; TEST MAGISK ROOT CELLULAR CAPTURE during an ordinary SIM call with a consenting participant. Grant su in Magisk. Actual UID 0 required. Test aggregate sample count/peak and declared telephony routes; no raw audio stored/transmitted, no injection, no SELinux change, no persistent root listener, no automatic root fallback. Root helper context initialization adapted from Tether at 5ac1e2d2028f67d354b4196f5a604f553b1d7f31 under MIT. Root/Shell PCM device integration with WebRTC and GSM control are still pending. No BLE bitrate or codec restriction; highest compatible input rate, explicit lower rate only for compatibility. Fix stale version in diagnostic filename and session log. Real phone test required.


## 0.5.0
# 0.5.0 cellular control pilot (NOT a working GSM audio bridge)
Keep v0.4.7 extension 1000 standard microphone lab unchanged. Opt-in checkbox resets on app launch; role and permissions explicitly granted. Foreground registered SIP client can request an ordinary 7–15 digit SIM call, optionally + prefix. Reject emergency via TelephonyManager, no USSD or short code; require unambiguous default SIM. One call only. Incoming SIM call offered to foreground registered iPhone via SIP; no Local Push integration for actual SIM calls yet. iPhone answer/reject/hangup pilot and Telecom state mapping. SIP uses control-only muted media; no microphone, playout or route change for cellular call; handset audio remains normal. No actual cellular audio or SMS. No guarantee background/lock-screen behavior; test role uses minimal dialer notification and handset answer/reject/end UI; not production daily dialer. Restore original Phone app in Android Settings after test. Stop gateway releases remote control and leaves ordinary handset call alone. No remote commands without explicit arm and authenticated registered SIP. Do not rely on pilot for emergency. Root diagnostics remain independent. Future custom PCM ADM and ADB/Shell/Root paths need device testing; no BLE quality restrictions.


## 0.5.1
# 0.5.1 route and quality diagnostics
Device 0.5.0 log confirms all 28 RTP TX deltas zero, no speaker playback start, RX packets present; no evidence of direct GSM injection or codec-related degradation. Keep the 1000 lab and optional control-only GSM unchanged. Add Root route probes following Tether's Android 11 Builder/VOICE_DOWNLINK/VOICE_CALL/TELEPHONY_RX preferred device path, highest compatible rate. Output route check only with declared TYPE_TELEPHONY, silence only, verifies actual route and playback progress, no real speech injection; no mute or policy changes. 20s watchdog. Test during a consenting normal SIM call with gateway stopped, ask other party to speak. Add observed codec, payload bitrate, jitter, cumulative loss/concealment in RTC logs; no artificial bitrate cap. SIP parser logs only enumerated reasons, tolerates empty/CRLF keepalive, OPTIONS star, CSeq horizontal whitespace, selects most recent live main registration for new outgoing SIP. Malformed requests remain rejected. No raw wire or audio persisted. This is diagnostic work, not a PCM media adapter; actual GSM speech bridge still pending. No claim that root resolves unavailable vendor route.


## 0.5.2
# 0.5.2 experimental Root digital PCM bridge
Preserve 1000 standard VoIP lab and default control-only cellular mode. Explicit optional Magisk Root backend in UI; no forced root. Per-call root subprocess starts on actual Telecom active state, verifies UID 0, no persistent socket or raw audio file. PCM transported via inherited pipes; 10 ms mono PCM16, 48 kHz internal clock; independently probe native downlink and TX at highest supported rates. Prefer VOICE_DOWNLINK then preferred TELEPHONY_RX then mixed VOICE_CALL (may echo). Verify TELEPHONY_TX route and playback using zeros before speech; stop on route loss; no physical speaker/microphone fallback, no HAL/mixer/SELinux edits. If route absent, direction remains silent; control signaling preserved. Bounded queues, pacing, no BLE bitrate limit. Actual decoded RTP routed via patched WebRtcAudioTrack (external marker only, standard path retained) into helper, incoming PCM via existing SDK AudioBufferCallback with AudioRecord disabled. Source for patched playout: livekit/libwebrtc db3ba7af86dd6d48174ed35387d11c0794f1a21b, m125 branch; JNI method signatures compared with APK 0.5.1 DEX. Build strips original track class and nested classes only; native .so unchanged. BSD license and PATENTS included. Device test required; root does not supply missing vendor route. This is first live bridge attempt, not proven GSM audio. ADB/Shell and privileged standard cellular backends pending; standard 1000 retained. Root permissions explicitly granted via Magisk. Test with consenting party only.


## 0.5.4
# 0.5.4 — device-specific Exynos AP backend
Evidence: 0.5.2 log proves actual UID 0, WebRTC sendrecv and both RTP directions but all standard RX paths fail and no telephony TX declared. Prior successful two-way Tether test reported after installing Exynos Live Audio Bridge V2 at b011c75522f6381f2d1a18839d6221e07360e591. Exact audio config of that call not independently logged here, so native backend remains experimental. Reuse its original C AP bridge (JNI symbol rename only) under MIT. Native PCM0 capture, PCM7 playback / PCM0 alternate; 48 kHz stereo S16LE hardware, 48 kHz mono internal, no forced narrowband codec. Original half-scale injection amplitude safety retained (not bandwidth restriction). Root-only j7velte SDK30–32, explicit selection, active cellular mode, original mixer baseline validated before writes. Do not open modem PCM2, no changes to SELinux/vendor/system partitions. Temporary mixer changes snapshot and restore on stop/error; native route monitored. Forced kill/kernel fault may prevent restoration; end test and reboot if normal handset audio is affected. Only test with consenting party and low volume. No acoustic fallback. Standard 1000 and framework Root remain. Unreleased 0.5.3 ADB prototype preserved in git history but omitted from this build to isolate the proven candidate; its CI failed AndroidX metadata, not a device result. No pairing required. No claim of working voice until physical tests.


## 0.6.0
# 0.6.0 persistent LAN and background service
Known-good V0.5.4 Exynos native C, RootPcmBridge, ExynosPcmWorker, RtcLab and WebRtcAudioTrack unchanged. Android Activity is configuration/status only; independent foreground service owns SIP/PAL/LPC, cellular controller, native call lifetime. Back/home/screen off/task dismissal no longer call stop; persistent notification has Stop; explicit start only (START_NOT_STICKY, no boot restart). Partial wake lock while active increases battery consumption. Force stop, OEM task killer and network outage can still interrupt. Background iPhone real GSM ringing still not implemented in this phase.
Automatic LAN uses Wi-Fi LinkProperties then local AP interface enumeration; private IPv4 only, no wildcard bind or mobile/VPN, ambiguous addresses wait. Poll every 4 seconds; close old listeners and bind new IP; network change mid-call is not seamless and leaves ordinary handset call alone. JmDNS advertises a stable randomized .local name on the selected interface; multicast permission/lock. iOS stock Brekeke resolves hostname via normal DNS; no custom iOS app. Router/hotspot multicast filtering, client isolation, name collision, Android interface filtering can prevent discovery. Manual IP / configured home.arpa remains fallback. One-time create identity: randomized hostname, local CA and server RSA keys, SAN, TLS 365 days; CA signing key not retained; encrypted server PKCS12 stored privately, password encrypted in AndroidKeyStore. Export public CA only, install and enable full trust in iOS Settings, configure Brekeke host once. No external CA or internet. Existing imported identity supported; hostname SAN exact match required. No renewal yet; after expiry or app data loss reconfigure trust. User must enter all known iPhone SSIDs once (comma or newline; source syncPnToken splits comma into remoteSsids, iOS matchSSIDs supports array). Add current Wi-Fi appends not overwrites. Hotspot name manually enter if Android SSID unavailable. Credentials, selected audio backend and enable SIM setting persisted; default stays conservative; explicitly re-enable J7 on first migration. UI direction: operational single status card with Start/Stop, secondary collapsible Connection & setup, Cellular & audio, Diagnostics. Rejected dense lab buttons and full multi-screen wizard; reduced button clutter, 48dp controls and high contrast. No actual device screenshots or background/hotspot validation yet. Existing test functions retained under diagnostics.


## 0.7.0
# 0.7.0 SMS bridge — first end-to-end pilot
Checkpoint branch checkpoint/v0.6.0-known-good and release v0.6.0-persistent-lan at 1632e1f7f05a98b809edd0b3ddc79ad42408e7bc retained. Audio native C, RtcLab, ExynosPcmWorker, RootPcmBridge, WebRtcAudioTrack and call controller unchanged. Same applicationId, versionCode 19, existing preferences, certificate, account, Keystore alias and SAF permissions preserved; independent new SMS database and key. CI verifies signer digest against published checkpoint before release. If mismatch, do not uninstall; original signing key required. Use same TLS and hostname. Opt in under Messaging, consent to receive (sensitive SMS including codes), optionally enable chargeable send, grant Android SMS permissions and restart gateway. No root/READ_SMS/default SMS role required. SMS_RECEIVED protected by BROADCAST_SMS, non-exported carrier status receiver. Only new inbound SMS while opt-in is enabled; no existing inbox import or MMS/RCS. Store encrypted text with AndroidKeyStore AES-GCM; private SQLite metadata, bounded 2000 rows (recent pending rows may temporarily remain), owner bound to first authenticated UC or authorized LPC tenant/user/password; reset via explicit clear after changing account. Diagnostic logs never contain SMS contents or destination. Default LPC preview off; optional text preview. When gateway unavailable, messages retained and read through UC on reconnect; no guarantee of retroactive push. No automatic retry of carrier send, duplicate same number+text within 60s coalesced, 10s spacing, max 6/min and 6 segments, short/USSD/emergency numbers rejected. Requires a valid default SMS subscription. Single conversation SIM SMS: new incoming shows real sender in body; outgoing explicit number: message (or number newline message), no arbitrary buddy mapping yet. Carrier receipts aggregate multipart sent/failed and 3GPP success report only; no receipt means delivery unknown. UC uses same WSS port and TLS, /uc/wssep or /uc/ws, single account MD5 nonce challenge as implemented by client, allowlisted JSON-RPC GetProperties/GetAllUsers/SubscribeStatus/ChangeStatus/GetUnreadText/ReadText/SearchTexts/SendText/Logout/keepalive. No full commercial UC implementation, group/file/video unsupported. Brekeke UC must be enabled in account (default false). Welcome message exposes SIM SMS chat. Unread/history bounded batches; history remains accessible, large unread backlog may require reconnect. LPC actual notification codingKey 3 with body/senderUserId, no x_pn-id; iOS notification compatibility must be device-tested. Duplicate notification possible while UC active; no APNs/internet. Carrier SMS and UC on stock iPhone not yet tested. No custom iOS app.


## 0.7.1
# 0.7.1 LPC background recovery
V0.6.0 checkpoint and exact signer gate retained. CI 0.7.0 compiled and tested successfully but signer mismatch (checkpoint 69ca885d98cc9a43cca09d65daf5577cc59d119e95f4c90b2146f63cf6683a1d; candidate fd41790dcd376922bcec33e1daecd31e3f111e6c9b587d810dfbe04623a13df7). Prior workflow did not persist debug keystore: Gradle cache paths were ~/.gradle only. Original private key cannot be recovered from APK or certificate. Optional repository Actions secret GATEWAY_ORIGINAL_DEBUG_KEYSTORE_B64 restores original Android debug keystore if available; gate remains fail-closed. No key uploaded publicly, no new signing identity masquerading as old, no signature bypass. Do not uninstall. If original key unavailable, separate consented migration needed (not performed).
LPC heartbeat every 10 seconds, delayed ACK tolerated up to 40 seconds, track last valid ACK and multiple outstanding IDs, TCP keepalive, accept repeat authenticated registration on same socket, diagnostic heartbeat acknowledgement once per minute. Store previous authenticated device tuple in existing encrypted vault, bound to account/password/TLS public-key digest; revoke clears it, restore after listener change and service restart; old V0.6.0 registration requires one authenticated login. Show SIP vs LPC separately. Real incoming SIM call LPC wake uses matching x_pn-id and SIP X-PN-ID, fresh phone-scoped SIP grant and host/port, pending wake 30 seconds; resume on authenticated matching phone registration or use existing authenticated socket. No fake calls or recurring user-visible notification. Call state 2/3 clears pending wake; actual locked-screen behavior still needs device test, cancellation/reconnect on an apparently-open stale SIP socket remains a possible issue. Audio engine unchanged. No promise of unrestricted iOS process execution; LPC extension is intended path. SMS remains opt-in.


## Persistent signing migration
# Persistent APK signing — approved one-time migration
The user approved a single clean install from 0.6.0 because the original ephemeral debug signing private key is unavailable. The 0.6.0 release and checkpoint remain intact. This is a new signing lineage, not Android proof-of-rotation. All future CI APKs must use the same persistent PKCS12 RSA private key. The public certificate SHA-256 is pinned in signing/certificate.sha256; no private key/password is committed. A private signing bundle JSON containing keystore_b64 and password was generated for the repository owner separately. Set Settings > Secrets and variables > Actions > New repository secret, name GATEWAY_SIGNING_BUNDLE, value entire private JSON. Keep a secure offline backup. Never commit the bundle, paste it into issues, or upload it as a build artifact. CI validates the original key against the public pin before building, verifies APK signature before upload, and removes temporary keystore. Missing or wrong secret blocks publication, deliberately. The existing app cannot be upgraded in-place from 0.6.0; once the correctly signed 0.7.1 is published, uninstall 0.6.0 only after recording network/account/audio settings and keeping any exported diagnostic logs; app-private TLS identity and Android Keystore secrets will be lost on uninstall, requiring one-time fresh local CA and Brekeke trust setup. Subsequent versions must maintain the same package name, increasing versionCode, pinned certificate and app data compatibility. No new audio, SMS or LPC code change in this signing-only commit.


## 0.7.2
# 0.7.2 SMS threads / UC repair
Incremental update from 0.7.1, same applicationId and pinned signing identity; no existing TLS/account/audio/LPC preferences change. SQLite version 2 migration preserves encrypted legacy messages and IDs, classifies known incoming/outgoing addresses into per-contact threads, leaves unclassifiable legacy items in setup conversation. Address directory encrypted using existing SMS AES-GCM key; lookup keys HMAC. No read/import of system inbox. Incoming RecvText/unread and LPC use thread-specific sender IDs. Existing contact: send plain text; new contact: add number in Android Messaging or type a number alone in New SMS (setup), then reconnect UC if the stock client does not refresh its contact list. Setup cannot send real SMS. Directory advertises up to 200 most recently created contacts; older history remains in local database and can be queried by known thread ID. Numeric normalization supports Unicode digits, separators and 00 international prefix, but national/international aliases remain separate unless explicitly matched; alphanumeric sender IDs are receive-only. No contact book import. UC nonce verification accepts multiple outstanding challenges while consuming valid proof once, safe diagnostics distinguish missing/expired/invalid proof, owner mismatch, store initialization. Handle pre-auth Logout. Change SQLite secure_delete PRAGMA to rawQuery. Existing failure log shows UC 1008 but not exact cause; repair targets plausible issues, device verification still required. Test new thread routing and handshake using JVM mock WebSocket. iOS stock client directory refresh may require reconnection. LPC chat payload now includes per-thread routing/account host/port. No change to native audio or keepalive implementation.


## 0.7.3-uc-diagnostics
- Added stage-specific, privacy-safe PAL/PBX login diagnostics.
- Added safe UC RPC denial reasons for SendText/SearchTexts while keeping client-visible error codes unchanged.
- Added tests for valid per-recipient SendText routing and rejection before SubscribeStatus.
- No changes to SIP, LPC, TLS, SMS carrier submission policy, or native audio.
- Device verification pending; see docs/UC-DIAGNOSTICS.md.


# 0.7.4 — SoftAP ICE, network changes, clean SMS, private phonebook

Predecessor: 0.7.3-uc-diagnostics, commit 316a927594c69d3838144b403c942f725e0a4874. Device log 2026-12-01 confirms PAL, SIP, UC, LPC registration and carrier SMS submission; screenshot shows delivery report and extraneous service messages. No actual private phone number, SMS body, credential or device log committed.

- Hotspot outgoing call failed at ICE gathering: no local candidate, then media teardown. SoftAP interfaces can be absent from ConnectivityManager. For a selected Wi-Fi-like LAN interface lacking a Wi-Fi Network, enable WebRTC native interface discovery with Android network monitor disabled; exclude known cellular/VPN/loopback adapters and advertise only existing host ICE candidates matching the selected private LAN address. No synthesized ICE, STUN/TURN, or disabling encryption. Ordinary Wi-Fi uses previous factory defaults. Device verification essential; this is a candidate fix, not proof.
- LAN reconciliation now detects Wi-Fi Network identity changes even when IPv4 is unchanged. Retry mDNS advertisement independently of working listeners. Log only network mode and number of configured SSIDs. SSID normalization preserves every comma/newline separated name. Reference Brekeke syncPnToken.ts splits comma and trims; iOS manager assigns all remoteSsids to matchSSIDs. Installed App Store binary may differ; exact cause of last-SSID-only behavior remains unconfirmed. Re-sync push configuration after changing the list by toggling push off/on or signing out/in once. No new CA for the same stable hostname.
- SMS: carrier status stays in existing sent/fail/reports/delivered/state columns and diagnostic log, no new status text messages. Existing kind=3 synthetic notices excluded from unread and history (not deleted). Numeric ordinary peer IDs exposed as phone numbers, old sms-num-* IDs accepted for history/send and mapped to same encrypted thread. LPC uses numeric wire identity. Cached iOS history may still show old synthetic entries or duplicate old/new conversation IDs; server cannot erase client cache. Existing phone numbers are not reclassified or re-sent. No full control over iOS chat bubbles, author label or delivery UI. No automatic carrier retry.
- Private phonebook supports actual PAL getPhonebooks/getContactList/getContact/setContact/deleteContact from reference Brekeke src/api/pbx.ts at commit 196e1788d2aac41b6e4ea1eaf95103d5e2cffbde. Encrypted in existing local SettingsVault; account/password/TLS public-key/tenant scoped with HMAC. No shared books, Android address book import or cloud. Bounded 200 contacts and 512 KB encoded data; validates string fields and rejects dangerous property names. New/edit contact adds ordinary numbers to existing SMS directory only if opted in and owner matches; deletion does not erase existing SMS. Stock iOS contact cache may require refresh/reconnect.
- App versionCode 23; same package/signing pin/settings/database version; no uninstall or CA regeneration. UI and export version label now accurate.
- Tests: host-only candidate filtering, SSID normalization both orders/spaces, phonebook CRUD/tenant isolation/storage reload, numeric/legacy UC peer compatibility. CI and device results must be reported separately. Native Exynos PCM and cellular controller unchanged.

## Physical verification
1. Install as update. On the existing Wi-Fi, confirm PAL, SIP, LPC and UC. Test SMS in both directions. No status messages in freshly loaded history; check carrier status via diagnostics.
2. Open iPhone Phonebook; choose Personal or enter a private book name, add a consenting test contact, search, edit, restart/reconnect and delete. Verify SMS directory if enabled.
3. Save two SSIDs, stop/start Gateway, re-sync Brekeke Push once. Verify both networks with app open and screen locked. Swap list order and test same-IP router scenario. No CA changes.
4. Test Android hotspot (iPhone joins it), internet off, outgoing and incoming calls. Expect SoftAP mode, native interface discovery, SDP ready, ICE connected and bidirectional PCM. Also regress normal Wi-Fi. Export logs on failure. If SoftAP still fails, inspect selected interface/gathering/ROM without changing audio backend.


# 0.7.5 — Iranian contact identity and multi-network diagnostics

Predecessor: 0.7.4-lan-phonebook, 21f705b9c4ebaea64a9f48684f9733935a366b79.
Physical test of predecessor: user confirms SoftAP call disconnect fixed; log shows selected SoftAP native ICE, connected and RTP both directions. SMS send/receive, clean message contents and private Phonebook creation work. Two configured Wi-Fi names still reportedly behave as last-only. Log shows both SSIDs sent to the client (count=2); on the two final standard-Wi-Fi restarts there is no PAL arrival in the recorded window. Thus the exact client/network issue is not established, and LPC is distinct from foreground PAL.

- Full-length domestic Iranian numbers (0 followed by ten digits beginning 1–9) normalize to +98 plus ten digits. Persian/Arabic digits, formatted numbers and existing international 00 prefix handling are supported. +1, +44 and other international country codes are unchanged by Iran-specific identity mapping. Short and alphanumeric sender IDs are not merged. This is format-based normalization, not verification of allocated subscriber numbers. No suffix-only matching or guessing foreign national numbers.
- SMS DB schema 3: transactionally rekey existing Iranian aliases into one HMAC-keyed thread; preserve every message row, ID, encrypted content, timestamp, unread state, carrier status and existing fingerprint. No automatic resend. The outgoing retry fingerprint also checks the previous domestic alias. Existing encrypted keys unchanged. Legacy sms-num-* and domestic numeric RPC IDs remain accepted. Canonical new UC/LPC identity for ordinary Iranian peers is +98. Old client requests can still load history. No server API to delete the stock iOS recent-chat cache; preexisting duplicate/empty rows can remain until client-side account cache is cleared. Do not delete the Android database.
- UC directory and StatusNotified resolve the private Phonebook's display name by canonical address; fallback to phone/address, including encoded non-numeric sender IDs. PAL getExtensionProperties(name) resolves names for old/new peer IDs in the authenticated tenant; Phonebook search recognizes either Iranian format. Contact create/update/delete refreshes UC names. Multiple contacts sharing a number resolve to the first saved name. Original saved Phonebook fields remain intact. UC profile label is You; account identity unchanged. The stock iOS ChatMessageList.tsx uses a shared row layout; alternating sides/bubbles requires an iOS client change and signing/distribution, not server payload changes.
- Wi-Fi: prefer active eligible Wi-Fi Network, otherwise sole Wi-Fi address, never silently select an ambiguous Wi-Fi link or cellular/VPN. No changes to working SoftAP ICE/audio, TLS, LPC heartbeat, SSID CSV encoding. Log the connected configured Wi-Fi index where Android exposes SSID (otherwise unknown), configured count, LPC registration requests and a one-time 20-second PAL/SIP/LPC/UC snapshot. No actual SSID/password/token/message/phone logged. This is selection hardening and diagnostic isolation, not a confirmed last-only fix.
- Apple NEAppPushManager.matchSSIDs supports 1–10 SSIDs; source baseline Brekeke syncPnToken.ts splits comma and trims; iOS manager assigns remoteSsids array. App Store binary may differ. Test foreground and locked state separately. On failed Wi-Fi, record Android displayed IP and Wi-Fi name; connect both phones to the same SSID, disable VPN for the controlled test, open Brekeke foreground and retry for at least 30 seconds; toggle push off/on once while connected to a working network. Repeat with SSID order reversed. Test direct local network reachability and router client isolation/mDNS if PAL never arrives. Brekeke Settings > Debug exposes logs and version; logs may contain credentials, tokens, phone numbers and message content; share only redacted relevant lines (not full raw debug logs). No need to regenerate CA. Do not assume push registration failure causes a foreground failure.
- VersionCode 24, same app ID and pinned signer. Android device migration, client cache handling, name refresh and both network tests remain physical acceptance gates. Existing audio source/backend unaffected.

## Acceptance checks
1. Upgrade in place from 0.7.4 without uninstall. Verify UC and existing SMS history.
2. Save test Iranian mobile as 09..., receive from +98..., send to same contact. Repeat with inverse spelling; both should use a single server-side history, correct display name and You. Test 021.../+9821... lookup, +1 and +44 isolation, alphanumeric sender and short service code. Edit/delete test contact; name should update/fall back after UC refresh. Check old messages retained, no automatic resend.
3. Distinguish stale iPhone recent cache from server duplicate. Do not clear account until existing messages are confirmed on Android and user explicitly elects to reset local cache.
4. Test normal Wi-Fi and hotspot voice again; no intentional audio changes. Reverse Wi-Fi SSID order and compare foreground vs locked LPC, export Android diagnostic log after at least 30 seconds per test.
