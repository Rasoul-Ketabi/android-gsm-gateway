# Changelog

## 0.1.1-probe — 2026-11-29
- Fix: remove redundant NetworkInterface lookup before private IP bind; retain private IP validation.
- Add stage-specific sanitized startup errors and bind failure hint.
- Build verified at run 46289412883. Device retest pending; original IllegalArgumentException root cause unconfirmed.
- Packaging-only follow-up: publish versioned APK/source/docs/checksums via Actions on main; preserve old releases; add FULL-CONTEXT and HANDOFF. First publishing run not verified at authoring.

## 0.1.0-probe
- Independent Android Java TLS WSS PAL diagnostic, test credentials, certificate selection, log UI.
- Six historical host JVM checks passed; Android APK built in run 46288281008 and installed/opened by user. WSS startup failed on device.
- Not a SIP server or GSM/SMS/Local Push implementation.


## 0.2.0 LPC lab
See docs/LPC-LAB.md for implemented scope, limitations and real-device test procedure. New JVM framing tests are run in CI; results must be verified for this commit. Prior 0.1.x test results are historical, and old Python tests expect deliberately unsupported RPC behavior.

## 0.3.0 SIP registration lab
- User reported successful offline LPC call and message notifications on 0.2.0.
- Add authenticated SIP WSS /phone, REGISTER, OPTIONS, safe INVITE rejection with 488, no media.
- Optional local DNS hostname; certificate tool supports DNS SAN and 365-day validity; no automatic DNS or certificate enrollment.
- User-triggered SSID detection; separate validation errors; six new SIP unit tests, CI pending at authoring.


## 0.4.0 foreground audio lab
See docs/AUDIO-LAB.md. Native WebRTC foreground audio, one experimental SIP dialog, manual microphone permission, increased separate WSS limits; device validation pending. No GSM/SMS or locked incoming audio integration.
