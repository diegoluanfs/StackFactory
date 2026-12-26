import tempfile
import unittest
from pathlib import Path
from compliance_audit import audit, manifest_checks, debug_ad_manifest_checks, AD_ID, DEFAULTS, TRACKING_PERMISSIONS, TOKEN_CHECKS, ADS_APP, DEMO_APP, LAB, GAMEPLAY_LAB, MILESTONE_LAB, ANDROID
import xml.etree.ElementTree as ET

NS = 'xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools"'
REMOVALS = ''.join(f'<uses-permission android:name="{key}" tools:node="remove"/>' for key in TRACKING_PERMISSIONS)
META = ''.join(f'<meta-data android:name="{key}" android:value="false"/>' for key in DEFAULTS)
AD_ID_DECLARATION = f'<uses-permission android:name="{AD_ID}"/>'
AD_ID_REMOVAL = f'<uses-permission android:name="{AD_ID}" tools:node="remove"/>'
MANIFEST = f'<manifest {NS}>{AD_ID_DECLARATION}{REMOVALS}<uses-permission android:name="android.permission.INTERNET"/><uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/><application android:name=".StackFactoryApplication">{META}<meta-data android:name="com.google.android.gms.ads.APPLICATION_ID" android:value="{ADS_APP}"/><meta-data android:name="com.google.android.gms.ads.DELAY_APP_MEASUREMENT_INIT" android:value="true"/></application></manifest>'
DEBUG = f'<manifest {NS}>{AD_ID_REMOVAL}<application><meta-data android:name="com.google.android.gms.ads.APPLICATION_ID" android:value="{DEMO_APP}" tools:replace="android:value"/><activity android:name="{LAB}"/><activity android:name="{GAMEPLAY_LAB}" android:exported="false"/><activity android:name="{MILESTONE_LAB}" android:exported="false"/></application></manifest>'
VALUES = '<resources><bool name="sf_ads_compliance_approved">true</bool><bool name="sf_billing_compliance_approved">false</bool><bool name="sf_telemetry_compliance_approved">true</bool></resources>'
GRADLE = 'versionCode = 16\nversionName = "1.9.6"\nisMinifyEnabled = true\nisShrinkResources = true\ncheck(file("google-services.json").isFile)\napply(plugin = "com.google.gms.google-services")\n'


# Representative source fragment used to exercise the ordering audit, independent
# of the current implementation. Never use this fixture as device-test evidence.
ADS_STARTUP_FIXTURE = """
private fun updateAdsAvailability() {
    val allowAdvertisingId = AdReleasePolicy.advertisingIdAllowed(mode, adult, consent, sdk)
    if (!demo && !allowAdvertisingId) { disableAds(); return }
    if (!adsInitialized) {
        MobileAds.setRequestConfiguration(config)
        MobileAds.initialize(applicationContext) {
            adsInitialized = true
            updateAdsAvailability()
        }
        return
    }
    if (!MobileAds.putPublisherFirstPartyIdEnabled(false)) {
        failAdStartup("publisher_privacy", "choice_not_persisted")
        return
    }
    publisherIdDisabled = true
    adManager.loadInterstitial()
    rewardedAdManager.load()
}
"""
MAIN_ACTIVITY_PATH = "app/src/main/java/com/diegoluan/stackfactory/MainActivity.kt"


class ComplianceAuditTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.write("app/src/main/res/values/compliance.xml", VALUES)
        self.write("app/src/main/AndroidManifest.xml", MANIFEST)
        self.write("app/src/debug/AndroidManifest.xml", DEBUG)
        self.write("app/build.gradle.kts", GRADLE)
        for path, tokens in TOKEN_CHECKS.items():
            content = " ".join(tokens)
            if path == "stackfactory/MainActivity.kt":
                # The token list includes the privacy API name for the legacy
                # check; avoid duplicating it in the representative function.
                content = content.replace("putPublisherFirstPartyIdEnabled(false)", "")
                content += "\n" + ADS_STARTUP_FIXTURE
            self.write("app/src/main/java/com/diegoluan/" + path, content)

    def write(self, path, content):
        p = self.root / path
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(content, encoding="utf-8")

    def test_candidate_checks(self):
        self.assertTrue(all(ok for _, ok in audit(self.root)))

    def test_ad_sdk_privacy_call_before_initialization_rejected(self):
        p = self.root / MAIN_ACTIVITY_PATH
        source = p.read_text(encoding="utf-8")
        self.write(MAIN_ACTIVITY_PATH, source.replace(
            "MobileAds.initialize(applicationContext)",
            "MobileAds.putPublisherFirstPartyIdEnabled(false)\n        MobileAds.initialize(applicationContext)"))
        self.assertFalse(dict(audit(self.root))["AdMob initializes SDK before publisher privacy and ad requests"])

    def test_ad_sdk_privacy_before_initialization_without_duplicate_rejected(self):
        p = self.root / MAIN_ACTIVITY_PATH
        source = p.read_text(encoding="utf-8")
        guard = 'if (!MobileAds.putPublisherFirstPartyIdEnabled(false))'
        self.write(MAIN_ACTIVITY_PATH, source.replace(guard, "if (false)").replace(
            "MobileAds.initialize(applicationContext)", guard + " { return }\n        MobileAds.initialize(applicationContext)"))
        self.assertFalse(dict(audit(self.root))["AdMob initializes SDK before publisher privacy and ad requests"])

    def test_ad_sdk_failed_privacy_persistence_requires_return(self):
        p = self.root / MAIN_ACTIVITY_PATH
        source = p.read_text(encoding="utf-8")
        self.write(MAIN_ACTIVITY_PATH, source.replace(
            'failAdStartup("publisher_privacy", "choice_not_persisted")\n        return',
            'failAdStartup("publisher_privacy", "choice_not_persisted")'))
        self.assertFalse(dict(audit(self.root))["AdMob fails closed when publisher privacy cannot be persisted"])

    def test_milestone_lab_export_rejected(self):
        self.write("app/src/debug/AndroidManifest.xml", DEBUG.replace(
            f'android:name="{MILESTONE_LAB}" android:exported="false"',
            f'android:name="{MILESTONE_LAB}" android:exported="true"'))
        self.assertFalse(dict(audit(self.root))["milestone lab debug only and non-exported"])

    def test_milestone_lab_missing_rejected(self):
        self.write("app/src/debug/AndroidManifest.xml", DEBUG.replace(
            f'<activity android:name="{MILESTONE_LAB}" android:exported="false"/>', ''))
        self.assertFalse(dict(audit(self.root))["milestone lab debug only and non-exported"])

    def test_milestone_lab_in_release_rejected(self):
        for name in (MILESTONE_LAB, ".MilestoneLabActivity", "MilestoneLabActivity"):
            with self.subTest(name=name):
                self.write("app/src/main/AndroidManifest.xml", MANIFEST.replace(
                    "</application>", f'<activity android:name="{name}"/></application>'))
                self.assertFalse(dict(audit(self.root))["no milestone lab in release"])

    def test_ads_inactive_detected(self):
        self.write("app/src/main/res/values/compliance.xml", VALUES.replace("true", "false", 1))
        self.assertFalse(dict(audit(self.root))["sf_ads_compliance_approved configured true"])

    def test_analytics_inactive_detected(self):
        self.write("app/src/main/res/values/compliance.xml", VALUES.replace('sf_telemetry_compliance_approved">true', 'sf_telemetry_compliance_approved">false'))
        self.assertFalse(dict(audit(self.root))["sf_telemetry_compliance_approved configured true"])

    def test_duplicate_billing_flag_detected(self):
        self.write("app/src/main/res/values/compliance.xml", VALUES.replace("</resources>", '<bool name="sf_billing_compliance_approved">false</bool></resources>'))
        self.assertFalse(dict(audit(self.root))["sf_billing_compliance_approved configured false"])

    def test_location_permission_detected(self):
        self.write("app/src/main/AndroidManifest.xml", MANIFEST.replace("<application", '<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION"/><application'))
        self.assertFalse(dict(audit(self.root))["no precise/coarse GPS permission"])

    def test_default_collection_on_detected(self):
        self.write("app/src/main/AndroidManifest.xml", MANIFEST.replace('firebase_analytics_collection_enabled" android:value="false"', 'firebase_analytics_collection_enabled" android:value="true"'))
        self.assertFalse(dict(audit(self.root))["firebase_analytics_collection_enabled defaults off"])

    def test_hard_disable_detected(self):
        self.write("app/src/main/AndroidManifest.xml", MANIFEST.replace("</application>", '<meta-data android:name="firebase_analytics_collection_deactivated" android:value="true"/></application>'))
        self.assertFalse(dict(audit(self.root))["analytics can be activated"])

    def test_missing_permission_removal(self):
        self.write("app/src/main/AndroidManifest.xml", MANIFEST.replace(' tools:node="remove"', ''))
        self.assertFalse(dict(audit(self.root))["android.permission.ACCESS_ADSERVICES_AD_ID removed in merge"])

    def test_wrong_debug_app_id(self):
        self.write("app/src/debug/AndroidManifest.xml", DEBUG.replace(DEMO_APP, ADS_APP))
        self.assertFalse(dict(audit(self.root))["debug manifest uses official demo AdMob app ID"])

    def test_lab_in_release(self):
        self.write("app/src/main/AndroidManifest.xml", MANIFEST.replace("</application>", '<activity android:name="' + LAB + '"/></application>'))
        self.assertFalse(dict(audit(self.root))["no purchase lab in release"])

    def test_wrong_version(self):
        self.write("app/build.gradle.kts", GRADLE.replace("16", "15"))
        self.assertFalse(dict(audit(self.root))["version 1.9.6 code 16"])

    def test_missing_audience_guard(self):
        self.write("app/src/main/java/com/diegoluan/stackfactory/ads/AdReleasePolicy.kt", "Mode.DEMO")
        self.assertFalse(dict(audit(self.root))["stackfactory/ads/AdReleasePolicy.kt"])

    def test_optional_remote_sdk_guards(self):
        for path in ("stackfactory/playgames/PlayGamesController.kt", "stackfactory/referral/ReferralAttribution.kt", "stackfactory/referral/ReferralAttributionWorker.kt"):
            with self.subTest(path=path):
                self.write("app/src/main/java/com/diegoluan/" + path,
                           " ".join(TOKEN_CHECKS[path]).replace("AudienceStore.permitsOptionalRemote", "true"))
                self.assertFalse(dict(audit(self.root))[path])

    def test_missing_analytics_guard(self):
        self.write("app/src/main/java/com/diegoluan/stackfactory/telemetry/StackTelemetry.kt", "")
        self.assertFalse(dict(audit(self.root))["stackfactory/telemetry/StackTelemetry.kt"])

    def test_deletion_owner_guard(self):
        self.write("app/src/main/java/com/diegoluan/stackfactory/telemetry/TelemetryDeleteWorker.kt", "")
        self.assertFalse(dict(audit(self.root))["stackfactory/telemetry/TelemetryDeleteWorker.kt"])

    def test_missing_installed_version_label_detected(self):
        self.write('app/src/main/java/com/diegoluan/stackfactory/AppVersionLabel.kt', 'hardcoded label')
        self.assertFalse(dict(audit(self.root))['stackfactory/AppVersionLabel.kt'])

    def test_missing_exit_confirmation_detected(self):
        self.write('app/src/main/java/com/diegoluan/stackfactory/game/GameScreen.kt', 'onClick = { leaveActiveGame() }')
        self.assertFalse(dict(audit(self.root))['stackfactory/game/GameScreen.kt'])

    def test_duplicate_email_entry_detected(self):
        path = "app/src/main/java/com/diegoluan/stackfactory/auth/StackAuthScreen.kt"
        self.write(path, " ".join(TOKEN_CHECKS["stackfactory/auth/StackAuthScreen.kt"]) + " sf_login_register")
        self.assertFalse(dict(audit(self.root))["direct login form with explicit account creation"])

    def test_duplicate_deletion_entries_detected(self):
        activity = (self.root / MAIN_ACTIVITY_PATH).read_text()
        self.write(MAIN_ACTIVITY_PATH, activity + "\nPrivacyCenterButton()")
        self.assertFalse(dict(audit(self.root))["one account privacy entry and no destructive logout shortcut"])

    def test_deletion_shortcut_on_logout_detected(self):
        path = "app/src/main/java/com/diegoluan/stackfactory/auth/StackAuthScreen.kt"
        self.write(path, " ".join(TOKEN_CHECKS["stackfactory/auth/StackAuthScreen.kt"]) + " sf_logout_delete")
        self.assertFalse(dict(audit(self.root))["one account privacy entry and no destructive logout shortcut"])

    def test_hidden_email_form_detected(self):
        path = "app/src/main/java/com/diegoluan/stackfactory/auth/StackAuthScreen.kt"
        self.write(path, " ".join(TOKEN_CHECKS["stackfactory/auth/StackAuthScreen.kt"]) + " sf_login_email")
        self.assertFalse(dict(audit(self.root))["direct login form with explicit account creation"])

    def test_missing_firebase_plugin_detected(self):
        self.write("app/build.gradle.kts", GRADLE.replace('apply(plugin = "com.google.gms.google-services")', ''))
        self.assertFalse(dict(audit(self.root))['apply(plugin = "com.google.gms.google-services")'])

    def test_missing_network_permission_detected(self):
        self.write("app/src/main/AndroidManifest.xml", MANIFEST.replace('<uses-permission android:name="android.permission.INTERNET"/>', ''))
        self.assertFalse(dict(audit(self.root))["network permissions for Firebase"])

    def test_guest_bypass_detected(self):
        path = 'stackfactory/auth/StackAuthScreen.kt'
        self.write('app/src/main/java/com/diegoluan/' + path, ' '.join(TOKEN_CHECKS[path]) + ' sf_login_offline')
        self.assertFalse(dict(audit(self.root))['no guest or offline authentication bypass'])

    def test_gameplay_lab_export_rejected(self):
        self.write('app/src/debug/AndroidManifest.xml', DEBUG.replace('exported="false"', 'exported="true"'))
        self.assertFalse(dict(audit(self.root))['gameplay lab debug only and non-exported'])

    def test_gameplay_lab_in_release_rejected(self):
        self.write('app/src/main/AndroidManifest.xml', MANIFEST.replace('</application>', '<activity android:name="' + GAMEPLAY_LAB + '"/></application>'))
        self.assertFalse(dict(audit(self.root))['no gameplay lab in release'])

    def test_missing_release_ad_id_rejected(self):
        self.write("app/src/main/AndroidManifest.xml", MANIFEST.replace(AD_ID_DECLARATION, ""))
        self.assertFalse(dict(audit(self.root))["Advertising ID permission present for release"])

    def test_release_ad_id_removal_or_max_sdk_rejected(self):
        for replacement in (AD_ID_REMOVAL, AD_ID_DECLARATION.replace("/>", ' android:maxSdkVersion="32"/>'),
                            AD_ID_DECLARATION + AD_ID_DECLARATION):
            with self.subTest(replacement=replacement):
                self.write("app/src/main/AndroidManifest.xml", MANIFEST.replace(AD_ID_DECLARATION, replacement))
                self.assertFalse(dict(audit(self.root))["Advertising ID permission present for release"])

    def test_debug_ad_id_removal_required(self):
        self.write("app/src/debug/AndroidManifest.xml", DEBUG.replace(AD_ID_REMOVAL, ""))
        self.assertFalse(dict(audit(self.root))["debug manifest explicitly removes Advertising ID"])

    def test_merged_debug_rejects_ad_id_and_tracking(self):
        debug = DEBUG.replace(AD_ID_REMOVAL, "")
        self.assertTrue(all(ok for _, ok in debug_ad_manifest_checks(ET.fromstring(debug), merged=True)))
        for key in (AD_ID, TRACKING_PERMISSIONS[0]):
            with self.subTest(permission=key):
                merged = ET.fromstring(debug)
                ET.SubElement(merged, "uses-permission-sdk-23", {ANDROID+"name": key})
                self.assertFalse(all(ok for _, ok in debug_ad_manifest_checks(merged, merged=True)))

    def test_ad_identifier_guard_before_initialization_required(self):
        path = self.root / MAIN_ACTIVITY_PATH
        source = path.read_text(encoding="utf-8")
        guard = "if (!demo && !allowAdvertisingId) { disableAds(); return }"
        self.write(MAIN_ACTIVITY_PATH, source.replace(guard + "\n    if (!adsInitialized)", "if (!adsInitialized)"))
        self.assertFalse(dict(audit(self.root))["Advertising ID eligibility checked before SDK startup"])

    def test_ad_identifier_guard_required(self):
        path = "app/src/main/java/com/diegoluan/stackfactory/ads/AdReleasePolicy.kt"
        tokens = " ".join(TOKEN_CHECKS["stackfactory/ads/AdReleasePolicy.kt"])
        self.write(path, tokens.replace("mode == Mode.PRODUCTION", "true"))
        self.assertFalse(dict(audit(self.root))["stackfactory/ads/AdReleasePolicy.kt"])

    def test_merged_permission_detected(self):
        merged = MANIFEST.replace(REMOVALS, '').replace('<manifest ', '<manifest package="com.diegoluan.stackfactory" android:versionCode="16" android:versionName="1.9.6" ')
        parsed = ET.fromstring(merged)
        self.assertTrue(all(ok for _, ok in manifest_checks(parsed, merged=True)))
        ET.SubElement(parsed, "uses-permission", {ANDROID+"name": TRACKING_PERMISSIONS[0]})
        self.assertFalse(dict(manifest_checks(parsed, True))["merged: " + TRACKING_PERMISSIONS[0] + " absent"])


if __name__ == "__main__":
    unittest.main()
