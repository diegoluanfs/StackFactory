"""Audit configured advertising and Analytics, never certify live services or policy acceptance."""
import argparse
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

ANDROID = "{http://schemas.android.com/apk/res/android}"
TOOLS = "{http://schemas.android.com/tools}"
ADS_APP = "ca-app-pub-9294489692358309~6827038818"
DEMO_APP = "ca-app-pub-3940256099942544~3347511713"
LAB = "com.diegoluan.stackfactory.integration.PurchaseLabActivity"
GAMEPLAY_LAB = "com.diegoluan.stackfactory.GameplayLabActivity"
MILESTONE_LAB = "com.diegoluan.stackfactory.MilestoneLabActivity"
AD_ID = "com.google.android.gms.permission.AD_ID"
TRACKING_PERMISSIONS = (
    "android.permission.ACCESS_ADSERVICES_AD_ID",
    "android.permission.ACCESS_ADSERVICES_ATTRIBUTION",
    "android.permission.ACCESS_ADSERVICES_TOPICS",
    "android.permission.ACCESS_ADSERVICES_CUSTOM_AUDIENCE",
)
LOCATION = {"android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION"}
DEFAULTS = (
    "firebase_crashlytics_collection_enabled",
    "firebase_analytics_collection_enabled",
    "google_analytics_adid_collection_enabled",
    "google_analytics_default_allow_analytics_storage",
    "google_analytics_default_allow_ad_storage",
    "google_analytics_default_allow_ad_user_data",
    "google_analytics_default_allow_ad_personalization_signals",
)
TOKEN_CHECKS = {
    "stackfactory/integration/DebugIntegrationMode.kt": ("FLAG_DEBUGGABLE", "debuggable && requested", "selection == null", "firebase && !telemetry"),
    "stackfactory/privacy/AudiencePolicy.kt": ("Period.between", "age < 13", "age < 18", "band == AudienceBand.ADULT"),
    "stackfactory/privacy/AudienceStore.kt": ('putString("band", band.name)', "stackfactory_test_audience", "permitsOptionalRemote"),
    "stackfactory/ads/AdReleasePolicy.kt": ("if (debuggable)", "Mode.DEMO", "releaseApproved && adult", "AudienceStore.permitsOptionalRemote", "advertisingIdAllowed",
        "mode == Mode.PRODUCTION", "canLoad(adult, consentConfirmed, sdkAllowsAds)"),
    "stackfactory/ads/AdConfig.kt": ("Mode.DEMO", "ca-app-pub-3940256099942544/9214589741",
        "ca-app-pub-3940256099942544/1033173712", "ca-app-pub-3940256099942544/5224354917",
        "ca-app-pub-9294489692358309/1370783722", "ca-app-pub-9294489692358309/6431538717",
        "ca-app-pub-9294489692358309/6331035166"),
    "stackfactory/MainActivity.kt": ("AdReleasePolicy.approved", "PrivacyCenterButton(accountUid = referralUid?.takeUnless { guestAccount })", "AudienceDialog",
        "onIdentityAvailable", "StackTechniqueButton()", "canRequestAds()", "MAX_AD_CONTENT_RATING_G",
        "PublisherPrivacyPersonalizationState.DISABLED", "putPublisherFirstPartyIdEnabled(false)",
        "AdReleasePolicy.advertisingIdAllowed", "AgeRestrictedTreatment.CHILD",
        "if (!demo && !allowAdvertisingId) { disableAds(); return }", "generation != adPrivacyGeneration",
        "else StackAuthGate(stackAuthController, content = gameContent)", "FLAG_DEBUGGABLE", "StatisticsConsentDialog", "AppVersionLabel(", "audienceBand != AudienceBand.UNSET", "referralAllowed = optionalRemoteAllowed", "if (referralOpen && referralAllowed && referralUid != null)", "optionalRemoteAllowed && playGamesController.configured"),
    "stackfactory/playgames/PlayGamesController.kt": ("AudienceStore.permitsOptionalRemote", "if (!allowed() || !configured", "if (!allowed() || !authenticated", "resetLocalAuthentication"),
    "stackfactory/referral/ReferralAttribution.kt": ("AudienceStore.permitsOptionalRemote", 'workDataOf("owner_uid" to uid)', "return@thread"),
    "stackfactory/referral/ReferralAttributionWorker.kt": ("AudienceStore.permitsOptionalRemote", 'inputData.getString("owner_uid") != uid', "FirebaseAuth.getInstance().currentUser?.uid == uid", "if (!allowed()) return Result.success()"),
    "stackfactory/StackFactoryApplication.kt": ("StackTelemetry.applyStartupPrivacy(this)",),
    "stackfactory/auth/StackAuthScreen.kt": ("PrivacyCenterButton()", "!controller.hasAccount -> StackLoginScreen(controller)", "onRegister", "onReset", "R.drawable.sf_google_g", "AppVersionLabel(", "sf_email_input", "sf_password_input", "sf_email_submit", "sf_email_switch_register", "sf_email_switch_login", "sf_email_reset", "AuthFeedback(error, notice)", "mutableStateOf(if (startInRegistration) EmailMode.REGISTER else EmailMode.LOGIN)", "sf_auth_diagnostic"),
    "stackfactory/AppVersionLabel.kt": ("PackageInfoCompat.getLongVersionCode(info)", "info.versionName", "FLAG_DEBUGGABLE", "sf_app_version"),
    "stackfactory/game/GameScreen.kt": ("GameUiTags.HUD_MENU", "GameUiTags.PAUSE_MENU", "onClick = { requestExitConfirmation() }",
        "exitConfirmation.restorePaused", "GameExitConfirmationDialog", "onDismissRequest = onCancel", "confirmExitToMenu()"),
    "stackfactory/auth/StackAuthController.kt": ("user?.isAnonymous == false", "createUserWithEmailAndPassword", "signInWithEmailAndPassword", "linkWithCredential", "sendPasswordResetEmail", "publishUser(null)", "reportAuthFailure", "prepareIdentityChange", "FLAG_DEBUGGABLE", "diagnosticCode", "ERROR_FIREBASE_NOT_CONFIGURED"),
    "stackfactory/auth/AuthFailurePolicy.kt": ("ERROR_OPERATION_NOT_ALLOWED", "ERROR_NETWORK_REQUEST_FAILED", "ERROR_WEAK_PASSWORD", "safeCode", "ERROR_TOO_MANY_REQUESTS"),
    "stackfactory/telemetry/StatisticsConsentDialog.kt": ("onChoice(true)", "onChoice(false)"),
    "stackfactory/account/PrivacyCenter.kt": ("https://github.com/diegoluanfs/Politicas-de-Privacidade/", "https://forms.gle/V2kZ2H2GVbAQAjdr6", "sf_privacy_delete_account", "sf_privacy_delete_web"),
    "stackfactory/account/AccountDeletionDialog.kt": ("deletionConfirmed(confirmation)", "sf_delete_confirmation", "sf_delete_submit", "auth.currentUser", "account_deletion_requests"),
    "stackfactory/telemetry/StackTelemetry.kt": ("sf_telemetry_compliance_approved", "TelemetryReleasePolicy.canCollect",
        "enabled && !isCollectionApproved(app)", "AudienceStore.permitsOptionalRemote(context)",
        "telemetry_opt_in_v3", "shouldOfferConsent", "recordConsentChoice", "KEY_PREVIOUS_ENABLED", "StackTelemetryTest", "DebugIntegrationMode.firebase(context)",
        "ANALYTICS_STORAGE", "AD_STORAGE to FirebaseAnalytics.ConsentStatus.DENIED", "AD_USER_DATA to FirebaseAnalytics.ConsentStatus.DENIED",
        "AD_PERSONALIZATION to FirebaseAnalytics.ConsentStatus.DENIED", "setAnalyticsCollectionEnabled(true)",
        'logEvent("sf_ad_status"', "logEvent(type, params)", "FirebaseCrashlytics"),
    "stackfactory/telemetry/TelemetryUploadWorker.kt": ("override fun doWork(): Result = Result.success()",),
    "stackfactory/telemetry/TelemetryDeleteWorker.kt": ('inputData.getString("owner_uid")', "auth.currentUser?.uid != uid"),
    "lumis/LumisBilling.kt": ("BillingReleasePolicy.approved", "PurchasePolicy.restorable", "operationLock.tryLock()"),
}


def meta(application, key):
    return [n.get(ANDROID + "value") for n in application.findall("meta-data") if n.get(ANDROID + "name") == key]


def manifest_checks(manifest, merged=False):
    app = manifest.find("application")
    prefix = "merged: " if merged else ""
    if app is None:
        return [(prefix + "application exists", False)]
    checks = [(prefix + key + " defaults off", meta(app, key) == ["false"]) for key in DEFAULTS]
    checks.append((prefix + "analytics can be activated", meta(app, "firebase_analytics_collection_deactivated") in ([], ["false"])))
    checks.append((prefix + "advertising measurement delayed", meta(app, "com.google.android.gms.ads.DELAY_APP_MEASUREMENT_INIT") == ["true"]))
    checks.append((prefix + "production AdMob app ID", meta(app, "com.google.android.gms.ads.APPLICATION_ID") == [ADS_APP]))
    checks.append((prefix + "startup privacy application", app.get(ANDROID + "name") in
                   (".StackFactoryApplication", "com.diegoluan.stackfactory.StackFactoryApplication")))
    checks.append((prefix + "no purchase lab in release", not any(n.get(ANDROID + "name") == LAB for n in app.findall("activity"))))
    checks.append((prefix + "no gameplay lab in release", not any(n.get(ANDROID + "name") == GAMEPLAY_LAB for n in app.findall("activity"))))
    milestone_names = {MILESTONE_LAB, ".MilestoneLabActivity", "MilestoneLabActivity"}
    checks.append((prefix + "no milestone lab in release", not any(
        n.get(ANDROID + "name") in milestone_names for n in app.findall("activity"))))
    permissions = manifest.findall("uses-permission") + manifest.findall("uses-permission-sdk-23")
    names = {n.get(ANDROID + "name") for n in permissions}
    ad_id = [n for n in permissions if n.get(ANDROID + "name") == AD_ID]
    checks.append((prefix + "Advertising ID permission present for release", len(ad_id) == 1 and
                   ad_id[0].tag == "uses-permission" and ad_id[0].get(TOOLS + "node") not in ("remove", "removeAll") and
                   ad_id[0].get(ANDROID + "maxSdkVersion") is None))
    for key in TRACKING_PERMISSIONS:
        entries = [n for n in permissions if n.get(ANDROID + "name") == key]
        checks.append((prefix + key + " absent" if merged else key + " removed in merge",
                       not entries if merged else len(entries) == 1 and entries[0].get(TOOLS + "node") == "remove"))
    checks.append((prefix + "no precise/coarse GPS permission", not names.intersection(LOCATION)))
    checks.append((prefix + "network permissions for Firebase", {"android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE"}.issubset(names)))
    if merged:
        checks.append(("merged: release not debuggable", app.get(ANDROID + "debuggable") != "true"))
        checks.append(("merged: package and version correct", manifest.get("package") == "com.diegoluan.stackfactory" and
                       manifest.get(ANDROID+"versionCode") == "16" and manifest.get(ANDROID+"versionName") == "1.9.6"))
    return checks


def debug_ad_manifest_checks(manifest, merged=False):
    permissions = manifest.findall("uses-permission") + manifest.findall("uses-permission-sdk-23")
    ad_id = [n for n in permissions if n.get(ANDROID + "name") == AD_ID]
    if merged:
        names = {n.get(ANDROID + "name") for n in permissions}
        app = manifest.find("application")
        return [
            ("merged debug: no Advertising ID permission", not ad_id),
            ("merged debug: no AdServices tracking permissions", not names.intersection(TRACKING_PERMISSIONS)),
            ("merged debug: demo AdMob app ID", app is not None and
             meta(app, "com.google.android.gms.ads.APPLICATION_ID") == [DEMO_APP]),
        ]
    return [("debug manifest explicitly removes Advertising ID",
             len(ad_id) == 1 and ad_id[0].tag == "uses-permission" and ad_id[0].get(TOOLS + "node") == "remove")]


def audit(root, merged_release_manifest=None, merged_debug_manifest=None):
    root = Path(root)
    values = ET.parse(root / "app/src/main/res/values/compliance.xml").getroot()
    checks = []
    for key, expected in (("sf_ads_compliance_approved", "true"), ("sf_billing_compliance_approved", "false"),
                          ("sf_telemetry_compliance_approved", "true")):
        matches = [n for n in values.findall("bool") if n.get("name") == key]
        checks.append((key + " configured " + expected, len(matches) == 1 and (matches[0].text or "").strip() == expected))
    checks += manifest_checks(ET.parse(root / "app/src/main/AndroidManifest.xml").getroot())
    debug_manifest = ET.parse(root / "app/src/debug/AndroidManifest.xml").getroot()
    checks += debug_ad_manifest_checks(debug_manifest)
    debug_application = debug_manifest.find("application")
    demo_id = [n for n in debug_application.findall("meta-data")
               if n.get(ANDROID + "name") == "com.google.android.gms.ads.APPLICATION_ID"]
    checks.append(("debug manifest uses official demo AdMob app ID", len(demo_id) == 1 and
                   demo_id[0].get(ANDROID + "value") == DEMO_APP and demo_id[0].get(TOOLS + "replace") == "android:value"))
    checks.append(("purchase simulation activity debug only", any(n.get(ANDROID + "name") == LAB for n in debug_application.findall("activity"))))
    checks.append(("gameplay lab debug only and non-exported", any(n.get(ANDROID + "name") == GAMEPLAY_LAB and n.get(ANDROID + "exported") == "false" for n in debug_application.findall("activity"))))
    milestone_lab = [n for n in debug_application.findall("activity")
                     if n.get(ANDROID + "name") == MILESTONE_LAB]
    checks.append(("milestone lab debug only and non-exported", len(milestone_lab) == 1 and
                   milestone_lab[0].get(ANDROID + "exported") == "false"))
    gradle = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
    checks.append(("version 1.9.6 code 16", re.findall(r"(?m)^\s*versionCode\s*=\s*(\d+)\s*$", gradle) == ["16"] and
                   re.findall(r'(?m)^\s*versionName\s*=\s*"([^"]+)"\s*$', gradle) == ["1.9.6"]))
    for key in ("isMinifyEnabled = true", "isShrinkResources = true", 'check(file("google-services.json").isFile)', 'apply(plugin = "com.google.gms.google-services")'):
        checks.append((key, key in gradle))
    base = root / "app/src/main/java/com/diegoluan"
    for relative, tokens in TOKEN_CHECKS.items():
        path = base / relative
        content = path.read_text(encoding="utf-8") if path.is_file() else ""
        checks.append((relative, all(token in content for token in tokens)))
    # Regression guard: Google requires SDK initialization before disabling the
    # publisher first-party ID, and that choice must succeed before ad requests.
    activity = (base / "stackfactory/MainActivity.kt").read_text(encoding="utf-8")
    startup = activity.partition("private fun updateAdsAvailability()")[2]
    startup = startup.partition("\n@Composable")[0]
    ordered_tokens = (
        "MobileAds.setRequestConfiguration(", "MobileAds.initialize(applicationContext)",
        "adsInitialized = true", "if (!MobileAds.putPublisherFirstPartyIdEnabled(false))",
        "publisherIdDisabled = true", "adManager.loadInterstitial()", "rewardedAdManager.load()",
    )
    positions = [startup.find(token) for token in ordered_tokens]
    checks.append(("AdMob initializes SDK before publisher privacy and ad requests",
                   activity.count("MobileAds.putPublisherFirstPartyIdEnabled(false)") == 1 and
                   all(position >= 0 for position in positions) and
                   all(left < right for left, right in zip(positions, positions[1:]))))
    id_tokens = (
        "AdReleasePolicy.advertisingIdAllowed(", "if (!demo && !allowAdvertisingId) { disableAds(); return }",
        "MobileAds.setRequestConfiguration(", "MobileAds.initialize(applicationContext)",
    )
    id_positions = [startup.find(token) for token in id_tokens]
    checks.append(("Advertising ID eligibility checked before SDK startup",
                   all(position >= 0 for position in id_positions) and
                   all(left < right for left, right in zip(id_positions, id_positions[1:]))))
    checks.append(("AdMob fails closed when publisher privacy cannot be persisted",
                   bool(re.search(r'if \(!MobileAds\.putPublisherFirstPartyIdEnabled\(false\)\)\s*\{\s*failAdStartup\("publisher_privacy", "choice_not_persisted"\)\s*return\s*\}', startup))))
    auth_screen = (base / "stackfactory/auth/StackAuthScreen.kt").read_text(encoding="utf-8")
    auth_controller = (base / "stackfactory/auth/StackAuthController.kt").read_text(encoding="utf-8")
    forbidden = ("sf_login_offline", "sf_login_guest", "offlineEnabled", "signInAnonymously(", "continue_offline", "useOfflineMode")
    checks.append(("no guest or offline authentication bypass", not any(token in auth_screen + auth_controller for token in forbidden)))
    checks.append(("direct login form with explicit account creation", "sf_login_email" not in auth_screen and "sf_login_register" not in auth_screen and "sf_login_reset" not in auth_screen and "mutableStateOf(if (startInRegistration) EmailMode.REGISTER else EmailMode.LOGIN)" in auth_screen))
    checks.append(("one account privacy entry and no destructive logout shortcut",
                   activity.count("PrivacyCenterButton(") == 1 and
                   "AccountDeletionDialog(" not in activity and "sf_logout_delete" not in auth_screen))
    if merged_release_manifest:
        checks += manifest_checks(ET.parse(merged_release_manifest).getroot(), merged=True)
    if merged_debug_manifest:
        checks += debug_ad_manifest_checks(ET.parse(merged_debug_manifest).getroot(), merged=True)
    return checks


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--merged-release-manifest", type=Path)
    parser.add_argument("--merged-debug-manifest", type=Path)
    args = parser.parse_args()
    try:
        checks = audit(args.root, args.merged_release_manifest, args.merged_debug_manifest)
    except (OSError, ET.ParseError) as exc:
        print("FAILED: " + str(exc), file=sys.stderr)
        return 1
    for label, ok in checks:
        print(("PASS " if ok else "FAIL ") + label)
    print(f"{sum(ok for _, ok in checks)}/{len(checks)} checks passed")
    print("Configuration checks only. Live AdMob, Analytics DebugView and Play acceptance require device/console evidence.")
    return 0 if all(ok for _, ok in checks) else 1


if __name__ == "__main__":
    sys.exit(main())
