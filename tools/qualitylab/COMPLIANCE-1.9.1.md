# StackFactory 1.9.5 — compliance, stability and integrations

Base main: 68c91e5. The candidate on fix/compliance-v1.9.1 has version 1.9.5 / code 15; verify the highest used Play code before creating the bundle. No signed AAB created by these scripts.

## Implemented
- Privacy and account deletion accessible before login and in the account menu; email registration, login, password recovery, Google login, mandatory authenticated account and UID-scoped deletion safeguards.
- Industrial identity and technique guide preserved for actual intended audience adolescents and adults.
- Neutral, local age band; optional remote ads/statistics only for adult declaration, same behavior for every user/reviewer. No exact DOB saved or sent. Authenticated gameplay remains available without optional ads/statistics. First-run adults are offered explicit statistics consent; the SDK remains off until accepted.
- Release ads configured to use real AdMob units after UMP permission, non-personalized, G max content, no publisher first-party ID or advertising ID permissions.
- Analytics hard deactivation removed; defaults denied and fresh v3 opt-in for adults. Firebase Analytics records gameplay/operational events, Crashlytics available in consented release. No new UID-linked Firestore analytics copies. Legacy deletion queue preserved.
- Debug demo ads and explicit DebugView integration mode; isolated simulated purchase lab. Genuine billing store remains gated pending backend and license testing.

## Evidence still required
- Google Play target audience and store presentation must match real content. Store assets and publicity, classification and Data Safety must be reviewed across active versions. See AUDIENCE-ACCEPTANCE.md.
- Verify login, actual Firebase configuration, UMP, data handling, upgrade paths, deletion requests and backend authorization. The published privacy notice must accurately describe the version; see separate privacy policy.
- Verify all affected data categories, SDK startup behavior, retention and distribution. The neutral age prompt does not establish that the app is not directed to children. Review age-specific obligations.
- Use existing upload key and exact corresponding mapping; check version code and bundle structure, internal track and real device. No approval from code inspection alone.

## Execute
See INTEGRATION-TESTING.md for offline full local runner and online Firebase DebugView/test ad runner; COMMERCE-ACCEPTANCE.md for genuine checkout acceptance. Keep evidence for this exact commit and signed bundle.

## 1.9.2 gameplay and build identification
- Installed versionName, versionCode and DEBUG/RELEASE appear in the main menu and authentication screen.
- The HUD Menu action, paused menu, skill-choice menu and Android Back open the same confirm/cancel dialog while a game is active. Cancellation restores the prior state; confirmation completes the session once and returns to the main menu.
- Run `INSTALAR-DEBUG.ps1` for a forced debug rebuild, installation and installed-package verification. See `INTEGRATION-TESTING.md`.

## 1.9.3 account UX and diagnostics
- One email entry point; form switches between sign-in, registration and recovery. Errors remain visible alongside the entered email; password state is transient only. Authentication failure logs contain operation and sanitized SDK error code, not credentials.
- Confirm the real Firebase Email/Password provider and policy before release. Static or emulator tests cannot validate production configuration.

## 1.9.4: direct authentication form
- Email/password was enabled in the live StackFactory Firebase Authentication console with owner authorization. Google and Anonymous providers were left unchanged. Email-link login remains disabled. A real device sign-up/sign-in and recovery test is still required.
- Login form is displayed immediately, with explicit registration and password recovery. Debug diagnostics show only stable codes; release users see localized guidance.
- Missing Firebase configuration now fails the build rather than producing an unusable APK.

## 1.9.5: audience and resubmission preparation
- Wait for the first age declaration before the login/game UI in normal release and explicitly enabled Firebase debug. A declined age remains unknown; necessary account access and deletion are preserved. This does not independently establish compliance for a child account.
- Optional Play Games and install-referrer/Firestore referral operations now check adult classification at entry and before asynchronous use; the menu hides those options otherwise, without hiding the account or deletion action. Referral work is bound to its queued UID; prior work without a UID exits. Network calls already in flight and SDK-internal behavior must be verified on-device; this is not a guarantee of zero data transfer.
- Version code 15 is provisional until the actual highest uploaded code is checked across all tracks. Capture real screenshots, including the avatar and reward surfaces for internal audience review, via the new local script. Do not submit older screenshots or conceptual art as gameplay.
