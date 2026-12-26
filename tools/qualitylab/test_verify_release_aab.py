"""Offline regression tests: synthetic archives/manifests and tool output, never production AABs."""
from pathlib import Path
import tempfile
import unittest
import zipfile

from test_compliance_audit import MANIFEST, REMOVALS, AD_ID_DECLARATION
from verify_release_aab import (
    MAP_ENTRY, check_signature_output, fingerprint, signer_sha256,
    verify_archive, verify_manifest, version_from_source,
)

CERT = "AB:" * 31 + "AB"
MANIFEST_RELEASE = MANIFEST.replace(REMOVALS, "").replace(
    "<manifest ", '<manifest package="com.diegoluan.stackfactory" android:versionCode="16" android:versionName="1.9.6" '
).replace("<application ", '<uses-sdk android:minSdkVersion="24" android:targetSdkVersion="37"/><application ')


class ReleaseAabVerifyTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)

    def archive(self, mapping=b"original mapping\n"):
        target = self.root / "app.aab"
        with zipfile.ZipFile(target, "w") as z:
            z.writestr("BundleConfig.pb", b"synthetic")
            z.writestr("base/manifest/AndroidManifest.xml", b"synthetic")
            z.writestr("base/dex/classes.dex", b"synthetic")
            if mapping is not None:
                z.writestr(MAP_ENTRY, mapping)
        return target

    def test_manifest_passes(self):
        self.assertGreater(verify_manifest(MANIFEST_RELEASE, "1.9.6", 16), 10)

    def test_old_version_rejected(self):
        with self.assertRaisesRegex(ValueError, "versionCode"):
            verify_manifest(MANIFEST_RELEASE.replace('versionCode="16"', 'versionCode="15"'), "1.9.6", 16)

    def test_wrong_package_rejected(self):
        with self.assertRaisesRegex(ValueError, "application ID"):
            verify_manifest(MANIFEST_RELEASE.replace("com.diegoluan.stackfactory", "com.example.other"), "1.9.6", 16)

    def test_debuggable_rejected(self):
        with self.assertRaisesRegex(ValueError, "Debuggable"):
            verify_manifest(MANIFEST_RELEASE.replace("<application ", '<application android:debuggable="true" '), "1.9.6", 16)

    def test_test_only_rejected(self):
        with self.assertRaisesRegex(ValueError, "Test-only"):
            verify_manifest(MANIFEST_RELEASE.replace("<application ", '<application android:testOnly="true" '), "1.9.6", 16)

    def test_target_sdk_rejected(self):
        with self.assertRaisesRegex(ValueError, "target SDK"):
            verify_manifest(MANIFEST_RELEASE.replace('targetSdkVersion="37"', 'targetSdkVersion="36"'), "1.9.6", 16)

    def test_manifest_compliance_rejected(self):
        with self.assertRaisesRegex(ValueError, "manifest audit failed"):
            verify_manifest(MANIFEST_RELEASE.replace('firebase_analytics_collection_enabled" android:value="false"', 'firebase_analytics_collection_enabled" android:value="true"'), "1.9.6", 16)

    def test_missing_release_ad_id_rejected(self):
        with self.assertRaisesRegex(ValueError, "Advertising ID permission"):
            verify_manifest(MANIFEST_RELEASE.replace(AD_ID_DECLARATION, ""), "1.9.6", 16)

    def test_archive_mapping_match(self):
        mapping = self.root / "mapping.txt"
        mapping.write_bytes(b"original mapping\n")
        self.assertEqual(len(verify_archive(self.archive(), mapping)), 64)

    def test_missing_mapping_rejected(self):
        with self.assertRaisesRegex(ValueError, "missing required entry"):
            verify_archive(self.archive(None))

    def test_empty_mapping_rejected(self):
        with self.assertRaisesRegex(ValueError, "mapping is empty"):
            verify_archive(self.archive(b""))

    def test_mismatched_mapping_rejected(self):
        mapping = self.root / "mapping.txt"
        mapping.write_bytes(b"stale mapping")
        with self.assertRaisesRegex(ValueError, "does not match"):
            verify_archive(self.archive(), mapping)

    def test_verified_signature_with_self_signed_warning(self):
        check_signature_output("jar verified.\nWarning:\nThis jar contains entries whose signer certificate is self-signed.", "")

    def test_unsigned_signature_rejected(self):
        with self.assertRaisesRegex(ValueError, "signature"):
            check_signature_output("jar is unsigned.", "")

    def test_partial_signature_rejected(self):
        with self.assertRaisesRegex(ValueError, "unsigned"):
            check_signature_output("jar verified.\nThis jar contains unsigned entries.", "")

    def test_fingerprint_normalization(self):
        self.assertEqual(fingerprint(CERT), "ab" * 32)
        self.assertEqual(signer_sha256("Signer #1:\nCertificate #1:\nSHA256: " + CERT), "ab" * 32)

    def test_multiple_signers_rejected(self):
        with self.assertRaisesRegex(ValueError, "More than one"):
            signer_sha256("Signer #1:\nSHA256: " + CERT + "\nSigner #2:\nSHA256: " + CERT)

    def test_bad_fingerprint_rejected(self):
        with self.assertRaises(ValueError):
            fingerprint("AB")

    def test_source_version(self):
        source = self.root / "app/build.gradle.kts"
        source.parent.mkdir()
        source.write_text('versionCode = 16\nversionName = "1.9.6"\n', encoding="utf-8")
        self.assertEqual(version_from_source(self.root), ("1.9.6", 16))


if __name__ == "__main__":
    unittest.main()
