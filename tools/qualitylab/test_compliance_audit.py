import tempfile
import unittest
from pathlib import Path
from compliance_audit import audit

MANIFEST = '''<manifest xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools">
<uses-permission android:name="com.google.android.gms.permission.AD_ID" tools:node="remove"/>
<application>
<meta-data android:name="firebase_crashlytics_collection_enabled" android:value="false"/>
<meta-data android:name="firebase_analytics_collection_enabled" android:value="false"/>
<meta-data android:name="firebase_analytics_collection_deactivated" android:value="true"/>
<meta-data android:name="google_analytics_adid_collection_enabled" android:value="false"/>
</application></manifest>'''
DEBUG_MANIFEST = '''<manifest xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools">
<application><meta-data android:name="com.google.android.gms.ads.APPLICATION_ID" android:value="ca-app-pub-3940256099942544~3347511713" tools:replace="android:value"/>
<activity android:name="com.diegoluan.stackfactory.integration.PurchaseLabActivity"/></application></manifest>'''
VALUES = '''<resources><bool name="sf_ads_compliance_approved">false</bool>
<bool name="sf_billing_compliance_approved">false</bool>
<bool name="sf_telemetry_compliance_approved">false</bool></resources>'''


class ComplianceAuditTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.write("app/src/main/res/values/compliance.xml", VALUES)
        self.write("app/src/main/AndroidManifest.xml", MANIFEST)
        self.write("app/src/debug/AndroidManifest.xml", DEBUG_MANIFEST)
        prefix = "app/src/main/java/com/diegoluan/"
        for name, text in {
            "stackfactory/integration/DebugIntegrationMode.kt": "FLAG_DEBUGGABLE debuggable && requested selection == null",
            "stackfactory/ads/AdReleasePolicy.kt": "if (debuggable) Mode.DEMO Mode.OFF",
            "stackfactory/ads/AdConfig.kt": "Mode.DEMO ca-app-pub-3940256099942544/9214589741 ca-app-pub-3940256099942544/1033173712 ca-app-pub-3940256099942544/5224354917",
            "stackfactory/MainActivity.kt": "AdReleasePolicy.approved PrivacyCenterButton() onIdentityAvailable StackTechniqueButton() telemetryCollectionApproved",
            "stackfactory/auth/StackAuthScreen.kt": "PrivacyCenterButton() onEmail",
            "stackfactory/account/PrivacyCenter.kt": "https://github.com/diegoluanfs/Politicas-de-Privacidade/ https://forms.gle/V2kZ2H2GVbAQAjdr6",
            "stackfactory/telemetry/StackTelemetry.kt": "sf_telemetry_compliance_approved TelemetryReleasePolicy.canCollect enabled && !isCollectionApproved(app) telemetry_opt_in_v2 KEY_LEGACY_ENABLED StackTelemetryTest DebugIntegrationMode.telemetry(app) || !isEnabled(app)",
            "stackfactory/telemetry/TelemetryDeleteWorker.kt": 'inputData.getString("owner_uid") auth.currentUser?.uid != uid',
            "lumis/LumisBilling.kt": "BillingReleasePolicy.approved PurchasePolicy.restorable operationLock.tryLock()",
        }.items():
            self.write(prefix + name, text)

    def write(self, relative, content):
        p = self.root / relative
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(content, encoding="utf-8")

    def test_candidate_checks(self):
        result = audit(self.root)
        self.assertEqual(20, len(result))
        self.assertTrue(all(ok for _, ok in result))

    def test_ads_activation_is_rejected(self):
        self.write("app/src/main/res/values/compliance.xml", VALUES.replace("false", "true", 1))
        self.assertFalse(dict(audit(self.root))["sf_ads_compliance_approved held"])

    def test_duplicate_billing_flag_is_rejected(self):
        self.write("app/src/main/res/values/compliance.xml", VALUES.replace("</resources>", '<bool name="sf_billing_compliance_approved">false</bool></resources>'))
        self.assertFalse(dict(audit(self.root))["sf_billing_compliance_approved held"])

    def test_location_permission_detected(self):
        self.write("app/src/main/AndroidManifest.xml", MANIFEST.replace("<application>", '<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION"/><application>'))
        self.assertFalse(dict(audit(self.root))["no precise/coarse GPS permission in source manifest"])

    def test_missing_owner_guard_detected(self):
        self.write("app/src/main/java/com/diegoluan/stackfactory/telemetry/TelemetryDeleteWorker.kt", "")
        self.assertFalse(dict(audit(self.root))["stackfactory/telemetry/TelemetryDeleteWorker.kt"])

    def test_analytics_default_change_detected(self):
        self.write("app/src/main/AndroidManifest.xml", MANIFEST.replace('name="firebase_analytics_collection_enabled" android:value="false"', 'name="firebase_analytics_collection_enabled" android:value="true"'))
        self.assertFalse(dict(audit(self.root))["firebase_analytics_collection_enabled defaults off"])

    def test_telemetry_activation_is_rejected(self):
        self.write("app/src/main/res/values/compliance.xml", VALUES.replace('name="sf_telemetry_compliance_approved">false', 'name="sf_telemetry_compliance_approved">true'))
        self.assertFalse(dict(audit(self.root))["sf_telemetry_compliance_approved held"])

    def test_adid_merge_removal_is_required(self):
        self.write("app/src/main/AndroidManifest.xml", MANIFEST.replace(' tools:node="remove"', ''))
        self.assertFalse(dict(audit(self.root))["advertising ID permission removed in merge"])

    def test_analytics_hard_deactivation_is_required(self):
        self.write("app/src/main/AndroidManifest.xml", MANIFEST.replace('name="firebase_analytics_collection_deactivated" android:value="true"', 'name="firebase_analytics_collection_deactivated" android:value="false"'))
        self.assertFalse(dict(audit(self.root))["firebase analytics hard deactivation"])

    def test_missing_telemetry_release_gate_is_detected(self):
        self.write("app/src/main/java/com/diegoluan/stackfactory/telemetry/StackTelemetry.kt", "")
        self.assertFalse(dict(audit(self.root))["stackfactory/telemetry/StackTelemetry.kt"])

    def test_debug_manifest_rejects_non_demo_ad_id(self):
        self.write("app/src/debug/AndroidManifest.xml", DEBUG_MANIFEST.replace("3940256099942544", "1111111111111111"))
        self.assertFalse(dict(audit(self.root))["debug manifest uses official demo AdMob app ID"])

    def test_purchase_lab_in_release_manifest_is_detected(self):
        self.write("app/src/main/AndroidManifest.xml", MANIFEST.replace("</application>", '<activity android:name="com.diegoluan.stackfactory.integration.PurchaseLabActivity"/></application>'))
        self.assertFalse(dict(audit(self.root))["purchase simulation activity debug only"])
