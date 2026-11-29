# HANDOFF — Android GSM Gateway
2026-11-29 | 0.1.1-probe | latest verified application baseline 23f489bdbacc8fd3d5af3a4f7c08ff7232a9c74b
Repo: https://github.com/Rasoul-Ketabi/android-gsm-gateway (main, public)
Read FULL-CONTEXT.md, README.md, CHANGELOG.md and current source first. If opened in a new chat, use repo tools to read latest HEAD, release assets, CI runs and docs, rather than trusting stale chat memory. BUILD-INFO.txt identifies exact released commit.

## دستور ادامه در چت جدید
«ادامه پروژه Android GSM Gateway از آخرین نسخه منتشرشده در ریپوی بالا. FULL-CONTEXT.md و HANDOFF.md را بخوان، آخرین Commit/Release/Actions را چک کن و از مرحله بعد مشخص‌شده ادامه بده. هر مرحله APK + SOURCE ZIP + FULL-CONTEXT.md + HANDOFF.md + CHANGELOG.md + SHA256SUMS.txt تحویل بده. مشکلات بیلد را از روی لاگ ریشه‌یابی کن، نتایج واقعی را گزارش کن و پروژه‌های Tether و iTell را تغییر نده.»

## Where we stopped
User installed 0.1.0; device showed 192.168.2.104:8443, extension 1001. Start WSS Probe returned IllegalArgumentException. 0.1.1 removes redundant network-interface check, logs stage and bind failures, and builds successfully (run 46289412883; artifact 15321770350). Not yet retested on device. Do not claim fix verified. Latest release workflow/docs may be in a subsequent packaging-only commit; verify its status before linking release assets.

## Next action: test 0.1.1
1. Download verified APK from Releases (or Actions artifact fallback). If update rejected because of debug signature mismatch, uninstall ONLY old GSM Gateway Lab test app, then install. Reenter test data.
2. Connect Android + iPhone to same isolated Wi-Fi; check current Android private IPv4. Generate new certificate on trusted PC with tools/create-test-cert.sh if prior one expired/IP changed/keys exposed. Select server.p12 on Android, enter its file password separately from account password (12+ chars). Keep app open, tap START WSS PROBE.
3. Expected: TLS identity loaded successfully; Binding private IPv4 ...; WSS listener ready. If error, send exact stage and class, not passwords or certificate keys. If bind failure verify IP and try unused port; if certificate failure check file/password and Android PKCS12 compatibility. Do not remove private bind or TLS validation.
4. Only after listener ready, configure unmodified Brekeke with IP/port and extension/password; install only locally generated test CA on iPhone and enable full trust temporarily. Expected current result: WSS connected, credentials verified OR explicit nonce-not-implemented; full PAL login still fails. Record iOS version and sanitized Android/iOS logs. Remove trust afterward.
5. Next code phase: source-backed PAL JSON-RPC compatibility (proper ID correlation, challenge if needed, authenticated server-status notification and config shape). Test with host client fixtures and real iPhone; implement LPC only after PAL. No fabricated product/license response. Need genuine independent local service.
6. LPC acceptance: same SSID, Internet and cellular data disabled on iPhone; locked >30 minutes; receive test call and message, reboot/reconnect. If it requires commercial or ongoing Internet, reassess client.
7. Only then proceed SIP/WebRTC, UC/SMS and cellular audio integration as detailed in FULL-CONTEXT.

## Delivery rules
- For every stage update both MDs and CHANGELOG; note tested vs untested and exact predecessor. Increment app version on changed APK.
- Release pipeline packages APK and source ZIP plus docs, checksum and BUILD-INFO. Verify release exists before claiming published. If CI not completed, use prior valid version and report status. Preserve existing releases.
- No secrets, real SMS contents, phone numbers, private CA/server keys, or passwords in public repo/logs. Debug signing is not stable unless separately configured with protected signing secret.
- Constraints: no required Internet after initial setup, no paid vendor licenses, no Bluetooth, no required VPS, no custom iOS distribution; Android settings not web admin; Android 11 ARM32/64. Do not treat these as already achieved.


## 0.2.0 LPC lab
See docs/LPC-LAB.md for implemented scope, limitations and real-device test procedure. New JVM framing tests are run in CI; results must be verified for this commit. Prior 0.1.x test results are historical, and old Python tests expect deliberately unsupported RPC behavior.


## Current test gate (0.3.0)
See docs/SIP-LAB.md. User confirmed 0.2.0 offline Local Push. New SIP registration and signaling need physical test; no real calls/audio/SMS. Use prior IP/cert first, DNS hostname only after router setup.


## 0.4.0 foreground audio lab
See docs/AUDIO-LAB.md. Native WebRTC foreground audio, one experimental SIP dialog, manual microphone permission, increased separate WSS limits; device validation pending. No GSM/SMS or locked incoming audio integration.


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
