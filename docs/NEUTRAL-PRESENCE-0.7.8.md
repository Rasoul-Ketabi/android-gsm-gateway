# 0.7.8 — SMS-only presence indicator correction

Predecessor: 0.7.7-local-avatars (faf664b4ef185c72dce2996c37e20378e490daed). User confirms avatars look good and requests removing the misleading green online badge for remote SMS contacts.

Reference Brekeke source at 196e1788d2aac41b6e4ea1eaf95103d5e2cffbde:
- src/components/Avatar.tsx renders the status dot whenever UC is enabled and status is a string.
- src/api/uc.ts getUserStatusFromCode converts 0/1/2/3 to offline/online/idle/busy; unknown or omitted codes fall back to offline. There is no unknown/no-indicator status. Contact loading also initializes offline.
- src/components/ChatMessageList.tsx derives both contact identity and status from the UC contact store. Removing the UC contact is not a valid solution because it would remove name/avatar resolution.
- Therefore exact removal of the status dot requires changing and distributing the iOS app. The Android-only compatibility fallback removes the misleading green dot by sending code 0 (stock client dark-grey offline color) with explicit display text "SMS - presence unknown". This is NOT a measurement of offline presence. The label may appear in contact lists depending on client UI. It is an approximation, not a fully hidden badge.

Both initial buddylist and subsequent StatusNotified messages use the fallback consistently for remote SMS peers, including service senders/setup chat. Own account status remains unchanged. Avatar URL, encryption, SMS permissions, history, contacts, SIP, TLS, LPC, audio and SSID handling unchanged. VersionCode 27, same signing identity. No new permission. Regression test extends UC avatar compatibility test to verify remote non-green status and own status unchanged, alongside unique avatar URLs and unread history.

Physical acceptance: update Android in place, reconnect UC, reopen chat, check that remote avatars remain visible and no longer have green dots. Grey/dark dot is expected with stock iOS; do not claim complete badge removal. If the user requires no dot at all, modify the iOS chat Avatar invocation to omit status for Gateway SMS chats, then build/sign/distribute the iOS client. No iOS change in this release.
