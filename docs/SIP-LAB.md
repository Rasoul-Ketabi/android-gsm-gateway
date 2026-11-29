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
