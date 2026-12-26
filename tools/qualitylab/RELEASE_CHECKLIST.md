# StackFactory 1.9.6 — release acceptance record

This is a candidate checklist, not an assertion of completion. Do not set production to ready until every applicable gate has evidence for this exact version/source/AAB. Prior reports from 1.9.5 cannot approve 1.9.6. No remote changes are performed by the kit.

| Gate | Acceptance and evidence | Initial status |
|---|---|---|
| Source | 356-path two-stage gate, review diff, Git status, no secrets | Pending Windows |
| Build | Debug and Release unit tests, Lint without errors, R8 shrink, AndroidTest all pass; triage remaining warnings | Pending |
| Functional | Pause by touch/accessibility, resume, restart, skills, mission persistence, overlays, visual comparison on both backends, rotation/lifecycle, navigation | Pending |
| Endurance | 120s, 600s and 1800s instrumented regression, plus manual release sessions on physical device; no observed crashes/ANRs; review logs and Play report | Pending |
| Graphics | Automated same APK ABBA comparison to 9.5; target >=30 FPS and P95 <=34ms on modest physical device; ideally >=60 FPS and <=17ms; no degraded control precision. Official jank <=10% where valid; absent denominator is unknown | Pending |
| Compatibility | At least two physical device performance classes (API 24/25 software if supported, newer API hardware), no model-specific configuration; accessibility, safe areas, gestures | Pending |
| Memory/thermal | Measure before/after extended sessions, investigate rising memory or thermal throttling; no repeated allocations or ANRs | Pending |
| Backend | Existing backend lock and security tests, Firebase rules, authorization, App Check, account migration, no cross-user leakage; no deploy from this kit | Pending |
| Commerce | Internal-track test account, purchase and restore, no duplicate grants, cancellations, entitlement across apps, wallet, real billing sandbox, ad consent and test ads; no purchases by test script | Pending |
| Privacy/Play | Data safety, advertising ID purposes and active artifacts, privacy/account deletion, age/consent restrictions including pre-age and refusal behavior on signed release, content rating, target API, SDK requirements, developer verification and app metadata reviewed against current Play Console requirements | Pending |
| Signing | Confirm highest used versionCode <16; use existing upload key, verify AAB using bundletool and certificate matches Play Console upload certificate. Retain mapping per exact artifact | Pending |
| Play internal | Upload signed candidate only to internal track, test delivered release splits, review pre-launch report, Android Vitals, crashes/ANRs, warnings | Pending |
| Closed/production | Explicit approval, staged rollout per console availability; monitor vitals, pause on regression. Corrective releases must increase versionCode | Pending |

## Signing and upload

For the step-by-step Windows/Android Studio workflow and signed-file verifier, see [PREPARAR-AAB.md](PREPARAR-AAB.md). Keep the version unchanged unless the real highest Play code requires an increment. An unavailable developer account must not be interpreted as having no used codes.

1. Verify app id `com.diegoluan.stackfactory`, version 1.9.6 / code 16 and the highest code in Play Console (including rejected/draft artifacts). If not sufficient, update the code with a reviewed patch and rerun applicable checks. Keep existing key, do not generate a replacement or share passwords/keystore.
2. In Android Studio choose Build > Generate Signed Bundle / APK > Android App Bundle > release, use the existing upload key. The console may change labels. Do not upload a Debug or unverified unsigned AAB. Verify `bundletool validate --bundle=<signed.aab>` with trusted local bundletool; use `jarsigner -verify -verbose -certs <signed.aab>` and confirm signer certificate against Play Console upload key. Store signed artifact SHA256, mapping and build evidence together; a different source/build invalidates prior evidence as appropriate. Do not send keystore or passwords.
3. Use Play Console > Testing > Internal testing, create release, upload candidate, review validation and pre-launch report. Install through test link on dedicated physical device. Run MEDIR-RELEASE.ps1 and functional/commercial checklist. Verify actual signed release; Debug measurements are not equivalent.
4. Proceed to closed testing / gradual production rollout only after approval. Monitor crash/ANR rates, performance and user feedback. Halt rollout if regressions occur. No guaranteed Play acceptance.

Official references: https://developer.android.com/studio/publish/app-signing ; https://developer.android.com/studio/publish/upload-bundle ; https://developer.android.com/guide/app-bundle/test ; https://developer.android.com/reference/android/view/SurfaceHolder
