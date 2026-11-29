# 0.4.0 foreground audio laboratory

User confirmed 0.3.0 SIP REGISTER and outgoing INVITE on Android 11, and local notification tests. 0.2.0 notification delivery was tested without Internet. This update implements foreground SIP audio dialogs with native WebRTC, host ICE only (no configured external STUN/TURN), DTLS-SRTP, explicit microphone permission and manual Android answer/dial/end. It is not a complete SIP server. No GSM audio, SMS, or incoming locked-screen SIP call integration. Existing notification-only buttons remain unchanged.

Test:
1. Keep the prior trusted LAN identity, IP and SSID. Start server and sign in with Brekeke, TURN off, UC off. Verify SIP REGISTER acknowledged. Keep Android and iPhone foreground, Wi-Fi only.
2. Dial 1000 on iPhone. Android should log Incoming SIP lab call. Tap ANSWER AUDIO CALL; grant mic permission if asked then tap again. Expect WebRTC SDP ready, SIP 200 OK, ACK, ICE CONNECTED/COMPLETED, then speak in both directions. Hang up either device.
3. From Android tap CALL REGISTERED IPHONE (audio); answer in Brekeke. Expect outgoing INVITE, 180/200, ACK and ICE connected. This path is experimental and not joined to LPC wake.
4. Test END / REJECT AUDIO CALL and reconnect. Repeat prior LPC message/ring-only tests while offline. Keep Android foreground; leaving Activity terminates audio.
5. Report sanitized logs; do not share keys or tokens. No real SIM calls allowed (only test extension 1000). Do not expose to Internet.

CI checks unit tests and ARM32/64 native libraries in APK. It does not test audio, native load, SIP interoperability, routing or battery behavior on devices. Legacy lab supports one active audio dialog. No trickle ICE, video, re-INVITE, full SIP transaction layer, full remote ICE policy, or remote cloud features. Existing TLS/SSID remain required. The WebRTC dependency is pinned to 125.6422.07 for compatibility exploration; security/current version review is required before production.
