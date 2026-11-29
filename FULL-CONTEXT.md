# Android GSM Gateway — FULL CONTEXT
Snapshot: 2026-11-29 | app 0.1.1-probe (versionCode 2)
Repository: https://github.com/Rasoul-Ketabi/android-gsm-gateway
Branch: main | visibility: public
Verified application baseline: 23f489bdbacc8fd3d5af3a4f7c08ff7232a9c74b
Verified APK CI: https://github.com/Rasoul-Ketabi/android-gsm-gateway/actions/runs/46289412883
Artifact ID 15321770350; ZIP digest sha256:078d571be45cc2dfa85dbc4d380002d80e1c5824c152ea0da59edd2bf4ff35a9
Release commit and APK checksum: use BUILD-INFO.txt and SHA256SUMS.txt attached to the release. Do not equate baseline commit with later documentation/packaging commits.

## 1. هدف و الزامات ثابت
- پروژه مستقل از Tether و iTell. هیچ تغییری در ریپوهای قبلی نده.
- سرور SIP داخل Android، تماس ورودی/خروجی و SMS دوطرفه سیم‌کارت کاربر روی iPhone.
- Offline-first روی Wi-Fi یا hotspot؛ بدون Bluetooth، بدون VPS الزامی، بدون سرویس ابری زمان اجرا یا اشتراک تجاری. اینترنت برای نصب/فعال‌سازی اولیه قابل قبول است. ارتباط راه دور فقط اختیاری و فاز بعد.
- کلاینت هدف: Brekeke Phone موجود در App Store، بدون تغییر یا سایدلود، بدون Apple Developer شخصی. امکان عملی هنوز اثبات نشده؛ نباید دور زدن لایسنس یا تقلید مجوز تجاری انجام شود.
- Android settings UI for all local accounts, security and diagnostics; no embedded web admin panel.
- Android 11 (API 30) به بالا؛ هدف ARM32/ARM64. گوشی تست گزارش‌شده Samsung Galaxy J7 Core, Exynos 7870, custom ROM, Magisk root. این اطلاعات محیط تست است، نه اثبات سازگاری صوت.
- امنیت از ابتدا: TLS، حساب محلی، محدودیت دسترسی، عدم ذخیره رمز/توکن/کلید در لاگ یا گیت، bind به IP خصوصی مشخص؛ آزمایش فقط شبکه ایزوله. هیچ کلید خصوصی یا گواهی CA آزمایشی در ریپو/Release منتشر نشود.

## 2. دلیل انتخاب Brekeke
- Client repo: https://github.com/brekekesoftware/brekekephone ; MIT client license, reviewed source baseline 196e1788d2aac41b6e4ea1eaf95103d5e2cffbde. Mapping to installed App Store binary unverified.
- App Store: https://apps.apple.com/app/brekeke-phone/id1233825750
- Local Push Connectivity (NEAppPushProvider) exists in source; unlike APNs/RFC8599, potentially works offline on matching Wi-Fi SSID. Vendor PBX push licensing is separate; independent compatible implementation is a feasibility study, not verified support or license exemption.
- Standard SIP fallback candidates SipPulse/Linphone: foreground call and messaging potential; offline locked-screen incoming call not verified. GROSC messaging and independent server unconfirmed. Keep standard SIP core independent of Brekeke.
- Important source paths: src/api/pbx.ts, src/brekekejs/pal.js, src/brekekejs/jsonrpc.js, src/stores/AuthSIP.ts, src/api/syncPnToken.ts, src/api/sip.ts, src/api/uc.ts; ios/BrekekeLPCExtension/BrekekeLPCExtension.swift; ios/BrekekePhone/BrekekeLPCManager.swift; ios/BrekekeLPC/Networking/{BaseChannel,LengthPrefixedFramer,ConnectionOptions}.swift; ios/BrekekeLPC/Models/{KeyCoder,User,TextMessage}.swift.
- PAL WSS /pbx/ws JSON-RPC 2.0. Client source supports URL credentials over TLS and a nonce challenge; pal.js computes MD5(username:nonce:MD5(password)) for legacy compatibility; do not adopt MD5 for storage or general authentication. Client sends string RPC IDs; getConfig uses getProductInfo; createSIPAccessToken calls createAuthHeader. notify_serverstatus(active) is important for state. Need verify sequence, implement only genuine local auth and supported methods, correlate request IDs; don't fake successful product/license status.
- SIP side: WSS /phone + WebRTC; plain PJSIP registrar alone insufficient for this client. UC chat is proprietary protocol, not direct SIP MESSAGE; mapping to SMS requires adapter and test.
- LPC: TCP/TLS with certificate SPKI SHA-256 pin; length prefix UInt32 native endian (little endian on iPhone); message types 0 Invite, 1 User, 2 CallAction, 3 TextMessage, 4 Heartbeat, 5 Directory. SSID matching and token registration depend on PAL config. Call notification contains x_pn-id and callkeepUuid; message local notification uses body. Exact framing/registration and offline behavior must be validated. APNs/VoIP token may be needed on initial registration or later; offline restart unverified.

## 3. Current implementation
- Java-only Android application org.persisca.gsmgateway; minSdk30 target/compile35; Gradle 8.9, AGP 8.7.3, JDK17, Java-WebSocket 1.5.7, slf4j-nop 2.0.16.
- MainActivity.java: manual private LAN IPv4, port, account, random password, PKCS#12 picker; starts/stops WSS probe while app remains open. No foreground service yet. No phone/SMS permissions.
- PalProbe.java: TLS WSS /pbx/ws; URL credential verification, minimum password length 12, 64 KiB draft frame limit, simple connection limits, diagnostic-only RPC error. Missing password reports nonce not implemented. NOT a working SIP server or full PAL implementation. No calls, SMS, LPC or WebRTC.
- 0.1.1 removes redundant NetworkInterface.getByInetAddress check (Android may filter enumeration); binds to exact private address, kernel validates it. Stage-specific sanitized errors for IP/port/account/certificate/WSS initialization. BindException hint. This is a plausible fix, not proven root cause.
- Certificate script tools/create-test-cert.sh; generate own short-lived CA and IP SAN server certificate on trusted PC. Android gets server.p12, iOS gets only lab-ca.cer. Enable trust only for lab then remove. No keys in repository. Prior test identity was generated outside phone for 192.168.2.104; do not reuse disclosed credentials or distributed keys for production. Generate afresh if IP changes or expires. Prefer on-device generation later.

## 4. Evidence / test history
- 0.1.0 host JVM 6/6 as recorded in TEST-RESULTS.txt (correct credentials diagnostic only, duplicate/missing/wrong password, untrusted certificate, wrong route). These are not iOS or Android runtime tests. Prior tests do not establish that 0.1.1 passed host tests.
- CI setup failed twice initially due obsolete SDK tools package then sdkmanager PATH; fixed with existing runner SDK/directory discovery.
- 0.1.0 Android build success run 46288281008. User installed and opened app on device; screenshot confirmed private IPv4 192.168.2.104, port 8443, extension 1001. Start WSS Probe raised IllegalArgumentException. Exact stage was not logged in 0.1.0.
- 0.1.1 commit 23f489bdbacc8fd3d5af3a4f7c08ff7232a9c74b: Android build success run 46289412883; Artifact 15321770350. Runtime retest pending. No successful PAL connection or offline notification yet. No hardware audio tests in this independent project.
- Debug APK signatures can differ across CI runner jobs. If update fails due signature mismatch, uninstall old diagnostic app and install new (test settings may be lost); do not apply this to unrelated apps. Production signing needs stable private keystore in secrets, not public repo.
- Previous Tether project separate: user reported two-way audio with BLE instability. Prior review identified Android helper CallAudio.kt, HelperBridge.kt (authenticated localhost TCP) and separate BLE transport; Exynos legacy paths uncertain. Do not claim reuse works until Bluetooth-off cellular call test.

## 5. Roadmap / acceptance gates
00 foundation and CI: implemented. 01 PAL transport: probe implemented; device startup fix pending. 02 full PAL compatibility: verify real connection, implement auth/notifications/config stepwise. 03 LPC: verify registration, SSID, pin and locked screen with Internet off. Test 30+ minutes idle, restart, network switch; no APNs dependence during test. 04 embedded standard SIP registrar and WebRTC bridge. 05 bidirectional lab voice. 06 UC/SMS mapping and offline messaging. 07 audio backend abstraction and Tether legacy reuse subject to license review. 08 Audio Compatibility Engine: capture and injection independently validated per ROM/vendor fingerprint; candidate Android interception, Qualcomm, Tensor, Exynos, MediaTek; no unsafe mixer writes; loopback not evidence of real call. 09 GSM call control and SMS actual SIM; root only if needed. 10 native Android settings/UI. 11 lifecycle, reliability, security, ARM32/64 real device tests. 12 release.
Stop/reassess Brekeke if unmodified App Store client cannot connect offline without commercial service; preserve standard SIP architecture. No success claims without actual test.

## 6. Mandatory delivery policy (user requirement)
At every development stage update FULL-CONTEXT.md and HANDOFF.md plus CHANGELOG.md. Build and verify actual APK, publish versioned GitHub prerelease/release with APK, source ZIP, both MDs, changelog, build commit/run metadata and checksums. Keep previous versions; no overwriting tags or silently deleting releases. Provide direct download URLs after verifying availability; if release fails provide verified Actions artifact and report blocker. Increment versionName and versionCode for new app builds; avoid embedding secrets. Keep docs accurate even if tests fail; distinguish compile, JVM tests and device tests. Do not repeatedly rerun failed builds without investigating logs. Release automation itself pending first execution at time this snapshot is authored.


## 0.2.0 LPC lab
See docs/LPC-LAB.md for implemented scope, limitations and real-device test procedure. New JVM framing tests are run in CI; results must be verified for this commit. Prior 0.1.x test results are historical, and old Python tests expect deliberately unsupported RPC behavior.


## 0.3.0 delta
# 0.3.0 SIP registration lab

## Scope
User confirmed 0.2.0 delivered local test message and call notifications over shared Wi-Fi with Internet unavailable. No independent long lock/reboot validation or actual voice/SMS yet. Preserve that known working path.

New: authenticated SIP-over-WSS /phone on the PAL port, negotiated sip subprotocol, short-lived locally issued random access grant scoped to own phone and its video registration, REGISTER/refresh/unregister, OPTIONS, INVITE receives 100 then 488 (no media). No external call, SMS, incoming SIP INVITE or audio is implemented. This is a limited compatibility registrar, not a complete RFC 3261 server. SIP/TLS and UDP for generic clients are future work.

## First device test (retain existing IP and certificate)
1. Keep both phones on the same trusted Wi-Fi. Use the existing valid PKCS#12 and installed CA if address has not changed. Stop old app before upgrading. Debug signing may differ; uninstall if Android refuses update.
2. Leave optional hostname blank. Enter correct private IPv4, WSS 8443, LPC 3000, SSID, extension 1001 and matching password (12+ chars). Tap Detect connected Wi-Fi name if desired; Android 11 requires location permission and location services to read SSID. Manual entry remains available and may be needed on hotspot.
3. Start PAL+LPC. In Brekeke retain prior account; Push enabled, TURN and UC disabled. If random password changed, update iPhone account. Expected diagnostics: PAL local account authenticated, SIP access grant issued, SIP WSS transport authenticated, SIP REGISTER acknowledged. Video registration may also occur. Actual client interop remains unverified.
4. Dial only lab test number 1000 to test signaling. Expect SIP INVITE received and call rejection 488 because media is not implemented. No SIM calls possible. Repeat previous offline notification tests; report logs with tokens/passwords omitted.

## Changing IP without replacing certificate
The stock iOS client uses the account hostname for both PAL and LPC and requires matching Wi-Fi SSID plus TLS public-key pin. There is no way to disable those requirements in this Android server.
- Easiest: reserve Android's IPv4 in router DHCP (use current per-network MAC); existing IP certificate stays valid until expiry.
- Alternative: configure local DNS (router/local resolver) with a stable hostname e.g. gsm-gateway.home.arpa pointing to current Android IP, updating the A record on DHCP change. Confirm resolution from iPhone on offline Wi-Fi; Android does NOT provide automatic DNS/mDNS in this version.
- Generate a DNS SAN certificate once using `bash tools/create-test-cert.sh gsm-gateway.home.arpa lab-certs`. Import server.p12 in Android and trust only lab-ca.cer on iPhone. Put the same DNS name in Android optional hostname and Brekeke HOSTNAME; Android listener still binds its current private IP. Keep the same identity/key across IP changes and restart listener on new IP; DNS must resolve to that IP. Certificate validity 365 days, not a permanent certificate. No automatic generation or enrollment in app yet.
- Keep private keys off GitHub and only use on isolated trusted LAN. Remove unused lab CA from iPhone. If changing the key, reconfigure Local Push so the new pin is learned.

## Next gate
Verify real REGISTER and INVITE signaling and LPC non-regression. Add real WebRTC ICE/DTLS-SRTP and PCM media bridge only after signaling confirmed. No claims of voice/SMS functionality.


## 0.4.0 foreground audio lab
# 0.4.0 foreground audio laboratory

User confirmed 0.3.0 SIP REGISTER and outgoing INVITE on Android 11, and local notification tests. 0.2.0 notification delivery was tested without Internet. This update implements foreground SIP audio dialogs with native WebRTC, host ICE only (no configured external STUN/TURN), DTLS-SRTP, explicit microphone permission and manual Android answer/dial/end. It is not a complete SIP server. No GSM audio, SMS, or incoming locked-screen SIP call integration. Existing notification-only buttons remain unchanged.

Test:
1. Keep the prior trusted LAN identity, IP and SSID. Start server and sign in with Brekeke, TURN off, UC off. Verify SIP REGISTER acknowledged. Keep Android and iPhone foreground, Wi-Fi only.
2. Dial 1000 on iPhone. Android should log Incoming SIP lab call. Tap ANSWER AUDIO CALL; grant mic permission if asked then tap again. Expect WebRTC SDP ready, SIP 200 OK, ACK, ICE CONNECTED/COMPLETED, then speak in both directions. Hang up either device.
3. From Android tap CALL REGISTERED IPHONE (audio); answer in Brekeke. Expect outgoing INVITE, 180/200, ACK and ICE connected. This path is experimental and not joined to LPC wake.
4. Test END / REJECT AUDIO CALL and reconnect. Repeat prior LPC message/ring-only tests while offline. Keep Android foreground; leaving Activity terminates audio.
5. Report sanitized logs; do not share keys or tokens. No real SIM calls allowed (only test extension 1000). Do not expose to Internet.

CI checks unit tests and ARM32/64 native libraries in APK. It does not test audio, native load, SIP interoperability, routing or battery behavior on devices. Legacy lab supports one active audio dialog. No trickle ICE, video, re-INVITE, full SIP transaction layer, full remote ICE policy, or remote cloud features. Existing TLS/SSID remain required. The WebRTC dependency is pinned to 125.6422.07 for compatibility exploration; security/current version review is required before production.


## 0.4.1 recovery lab
# 0.4.1 recovery lab
Device report: incoming SIP INVITE received, app exits on Answer, rotation stops app, settings reset. Rotation and missing persistence confirmed in 0.4.0 source. Audio crash root cause not confirmed without device logcat/tombstone. Added ACCESS_NETWORK_STATE for native WebRTC network monitoring, disabled hardware AEC/NS in favor of software processing for old ROM compatibility, added fixed native-stage markers persisted before risky operations, guarded SDP calls and removed unnecessary direct remote-track mutation in native callback. These are candidate crash fixes, not proof. App reports previous process exit reason/status and last RTC stage on next launch.
Rotation uses manifest configChanges and retains current Activity, gateway and fields. This is not a background service; process death still stops server. Settings are persisted locally on Save/Start/Stop lifecycle; passwords encrypted using AndroidKeyStore AES-GCM, no plaintext fallback. Certificate selection uses persistent SAF read permission where supported. App data clearing/uninstall erases preferences and key; debug signing may force reinstall. First setup required once.
Test: install, enter existing account/password/P12, save, reopen, confirm restored, start, rotate both directions and check listener, tap Grant microphone permission BEFORE call. Dial 1000 from iPhone, answer Android, inspect RTC step logs. If app exits reopen immediately and copy diagnostics. Optional adb logcat -b crash -d for native/Java crash; share sanitized stack only. Verify Local Push again. Keep app visible. No GSM/SMS yet.


# 0.4.2 audio diagnostics
User reported on 0.4.1: settings and landscape work, iPhone-to-Android call connected but silent both directions, Android-to-iPhone connected with iPhone audio audible on Android only, online and offline. Screenshots show ICE connected and SIP ACK, recurrent WSS 1008, and a separate outgoing 487. Root cause of audio failure is unconfirmed. This patch explicitly negotiates SEND_RECV audio transceiver, enables recording/playout, selects MIC as compatibility default (VOICE_COMMUNICATION and VOICE_RECOGNITION optional), adds record/playback callbacks and five-second RTP/capture statistics. No PCM/audio recordings stored or transmitted outside existing call; only aggregate peak/sample counters. SIP grant expiry extended to 5 minutes for reconnect tolerance with bounded grants and preserved auth; sanitized rejection reasons identify 1008. Not proof of fixing all audio issues. Test both directions for 15 seconds, alternating speech and silence. Copy log. If mic samples/peak zero try each alternate source after stopping/restarting gateway. No GSM calls/SMS yet.


## 0.4.3
# 0.4.3 audio negotiation lab
User evidence: remote offer sendrecv, local answer recvonly, TX=0 RX>0, mic samples=0; all mic inputs tested. Both directions reported audible only iPhone -> Android. Incoming answerer now applies remote SDP before attaching track to the offered audio transceiver (sets sender track and SEND_RECV, no textual SDP manipulation). Offerer retains explicit transceiver. Reject non-bidirectional local SDP or remote answer in this lab; outgoing failure needs separate logs. SIP grants now HMAC signed with encrypted persistent random secret, scoped by account credentials and TLS SPKI, 15 minute TTL, no accepting unknown tokens. Existing older opaque tokens cannot be migrated: sign out/in once after upgrade. Stop/start with same credentials and TLS identity preserves new token validity until expiry. LPC registration is still transient; if SecurityException occurs toggle push or sign in again to reauthorize. No GSM call audio yet. Future PCM backend must capture cellular downlink and inject cellular uplink on rooted device, not use Android mic/speaker; hardware-specific validation necessary. Test both directions, SDP sendrecv, mic samples and RTP TX/RX. Keep apps foreground, TURN off. CI tests parser, signed grant validity, expiry, scope and tamper; device test required.


## 0.4.4
# 0.4.4 diagnostic export
No changes to SIP, LPC, WebRTC or GSM integration. Fix stale 0.4.2 title. Export Diagnostic Log (.TXT) opens Android Storage Access Framework CREATE_DOCUMENT picker; choose Downloads or another folder. Export contains the retained app-private log across launches, UTC timestamps, version/SDK/ABI and previous crash markers. Two rotating 512 KiB files (up to 1 MiB); old history discarded. No broad storage permission, cloud upload, raw audio, credentials or raw SIP/SDP logging. Defense-in-depth redaction of token/password fields, URLs and IPv4. Copy remains latest 240 visible lines; clear history requires confirmation and does not delete exported files. Export after ending audio call: opening a document picker may trigger existing foreground-only hangup behavior. Existing pre-0.4.4 logs cannot be recovered. Device testing of picker and retention required. Four new JVM journal tests.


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
