# StackFactory — Compliance & Stability 1.9.1 (work in progress)

Base: 68c91e5. Production remains on main. Do not release until every blocker is verified.
No AAB generated and no version code changed by this patch.

## Implemented in source
- Permanent privacy/deletion links in login and menu, independent of UMP and authentication.
- Direct in-app account deletion entry, without requiring sign-out; existing authenticated Firestore request preserved.
- Existing-account email/password sign-in through Firebase (no public email registration, embedded credentials, reviewer bypass, automatic account merge or credential persistence).
- Instrumented UI regression cases for login and privacy.
- Temporary uniform advertising hold (`sf_ads_compliance_approved=false`) in this candidate: no explicit UMP initialization, banner, interstitial or rewarded requests. Not a guarantee of zero SDK startup traffic; verify merged manifest and actual network behavior. No production release or monetization configuration changed.
- Per-UID pending telemetry deletion queue, safe legacy migration without guessing an owner, owner checks and batched Firestore deletes. Unit tests added. This is not full account deletion; in-flight network writes and Firestore security rules require integration validation.
- Billing remains read-only/unavailable in the candidate; a uniform release hold prevents new buy/restore operations. Local purchase validation checks account, SKU, state, quantity, catalog and duplicate token callbacks. Client sends an expected UID through verification calls; backend must independently enforce ownership, idempotency and acknowledgement. See COMMERCE-ACCEPTANCE.md.

- Owner confirmed intended teen/adult audience. Candidate adds industrial launcher/opening and store artwork, actual technique guide, and a uniform optional telemetry hold; old consent cannot activate new collection, and may be explicitly revoked. AD_ID removal and hard Analytics deactivation are provisional source controls. SDKs, existing distributions and actual network behavior still require verification. Store copy/graphics are drafts and real screenshots are still required. See AUDIENCE-ACCEPTANCE.md and tools/qualitylab/store/README.md.

## Release blockers and owner actions
1. Actual audience: obtain rejection details and inspect real APK screenshots/video (splash, menu, gameplay, avatar, wallet, ads, store default and custom listings in every language). Compare real design and marketing to declared age ranges. If genuinely child-directed or mixed, declare children and comply with Families; do not use visual changes or age gate to conceal actual targeting. Keep release blocked until documented.
2. Firebase Authentication: enable Email/Password provider if retaining the new login. Create a dedicated non-admin account through Firebase console, ensure no MFA/OTP dependency, verify Lumis Core membership and all real features with this account. Use only authorized test data and legitimate entitlements, never a reviewer-only bypass. Enable email enumeration protection; verify generic errors and no credential logging. Enter credentials only in Play Console; never commit them. If provider cannot be enabled or account cannot access all features, do not claim complete access.
3. Deletion: check public form in incognito without sign-in and verify support notifications. Use a dedicated disposable account; confirm account_deletion_requests/{uid} is written and only accessible to owner/authorized admin. Validate manual administrative procedure or deployed backend for full Firebase Auth deletion, recursive Firestore data removal (players/{uid}, games, telemetry, backups, referral links/attributions, related data), Lumis Core scope and account associations, legal/financial retention, Play Games/Analytics where applicable, and confirmation to user. Do not execute deletion on unrelated users or invent collection names; inspect real backend inventory. Reconcile shared-account deletion with other games; unlink alone is not full deletion. Test partial telemetry deletion separately. A request document is not completed deletion.
4. Ads: verify UMP configuration and SDKs, consent regions, age protections and ad formats on actual release. If child/mixed audience, implement appropriate age-neutral screening, child/unknown-age data restrictions and Families self-certified SDKs before ads or other restricted collection. Verify actual behavior, do not simply assume UMP covers age. Review Brazilian rules for minors and applicable regional regulations. Keep the advertising hold enabled (false approval) until those checks pass; do not ship this candidate merely to bypass review. If release is intentionally ad-free, remove unused ad SDKs and reconcile all active versions/declarations; if ads resume, document eligibility and complete applicable protections before changing the resource. The hold is not a neutral age screen or a complete Families implementation.
5. Commerce: MainActivity mounts read-only CoreProfileCard; UniversalAvatar contains billing but reachability and server products must be checked. Inspect actual distributed versions; verify purchase/restore and tokens/entitlements if accessible. Data safety and IARC must describe real availability, not just dependency presence. Do not purchase real items during automated tests.
6. Data safety: check all distributed versions; verify name/email/user IDs, device IDs, approximate location, crash/diagnostics, interactions, progress, referrals, purchase history if applicable, all purposes and optionality. Telemetry opt-in is independent of AdMob. Optional telemetry is now held uniformly; verify persisted Crashlytics consent on upgrades (runtime opt-out may not apply before SDK startup), Analytics hard deactivation and merged AD_ID removal. Do not claim zero collection or automatically reactivate older consent. Verify all data transmitted over secure connections and actual retention. Update privacy document and Play Console to reflect email sign-in if enabled, and actual retention/controller/contact.
7. Test release with device and backend before changing versionCode; use highest unused Play versionCode, not assumed 11. Keep existing upload key, generate AAB manually in Android Studio, preserve exact mapping/hash and run existing QualityLab acceptance checks.

## Local validation (PowerShell)

From StackFactory root, with a clean working tree on fix/compliance-v1.9.1:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\HOMOLOGAR-COMPLIANCE.ps1
```
The runner checks source diff and provisional policy, runs Python audit tests, Debug/Release JVM tests, Debug/Release Lint, Release APK and AndroidTest APK compilation, and records dependency output and artifact hashes. It stops on the first failure. No AAB generated or uploaded, no signing keys changed, no checkout/reset, no Firebase deployment. The configured Crashlytics Gradle plugin may upload Release mapping files during assembly; offline emulator mode does not restrict host network access. Reports under ignored .qualitylab/compliance-*/summary.json; logs may contain local paths or diagnostics, review before sharing.

For selected device regression, use only a disposable emulator with no personal accounts and no Internet, manually enable airplane mode, turn Wi-Fi off, and keep the display awake and unlocked throughout the run:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\HOMOLOGAR-COMPLIANCE.ps1 -DeviceTests -DedicatedOfflineEmulator -Serial emulator-5554
```
The device preflight checks connectivity, Firebase account, blocked new telemetry opt-in, and whether the emulator is awake and unlocked before selected UI/lifecycle/economy tests. The account UI suite uses a dedicated non-exported Debug-only activity with an explicit mounted Compose root, a host smoke test, and real login/privacy/sign-out callback assertions. A missing hierarchy remains a test failure, never a skip. Do not use physical devices or production accounts for this runner. Firebase emulator integration, endurance, performance, signed release, merged manifest, billing, backend and audience review remain separate acceptance gates. Static string checks are not proof of runtime behavior or compliance. Even an automated PASS reports BLOCKED_PENDING_MANUAL_ACCEPTANCE. Use existing QualityLab dedicated lab for further endurance/real device testing after source checks. Do not run legacy patch installers on this branch; they may overwrite current files.

Official references:
- https://support.google.com/googleplay/android-developer/answer/10144311
- https://support.google.com/googleplay/android-developer/answer/13327111
- https://support.google.com/googleplay/android-developer/answer/15748846
- https://support.google.com/googleplay/android-developer/answer/9893335
- https://firebase.google.com/docs/auth/android/password-auth
