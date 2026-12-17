import tempfile
import unittest
from pathlib import Path
from compliance_audit import audit

MANIFEST = '''<manifest xmlns:android="http://schemas.android.com/apk/res/android">
<application>
<meta-data android:name="firebase_crashlytics_collection_enabled" android:value="false"/>
<meta-data android:name="firebase_analytics_collection_enabled" android:value="false"/>
<meta-data android:name="google_analytics_adid_collection_enabled" android:value="false"/>
</application></manifest>'''
VALUES = '''<resources><bool name="sf_ads_compliance_approved">false</bool>
<bool name="sf_billing_compliance_approved">false</bool></resources>'''


class ComplianceAuditTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.write("app/src/main/res/values/compliance.xml", VALUES)
        self.write("app/src/main/AndroidManifest.xml", MANIFEST)
        prefix = "app/src/main/java/com/diegoluan/"
        for name, text in {
            "stackfactory/MainActivity.kt": "AdReleasePolicy.approved PrivacyCenterButton() onIdentityAvailable",
            "stackfactory/auth/StackAuthScreen.kt": "PrivacyCenterButton() onEmail",
            "stackfactory/account/PrivacyCenter.kt": "https://github.com/diegoluanfs/Politicas-de-Privacidade/ https://forms.gle/V2kZ2H2GVbAQAjdr6",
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
        self.assertEqual(11, len(result))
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
