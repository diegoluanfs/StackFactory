"""Static checks for the current held candidate, never a release approval."""
import argparse
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

ANDROID = "{http://schemas.android.com/apk/res/android}"
TOOLS = "{http://schemas.android.com/tools}"


def audit(root):
    root = Path(root)
    values = ET.parse(root / "app/src/main/res/values/compliance.xml").getroot()
    manifest = ET.parse(root / "app/src/main/AndroidManifest.xml").getroot()
    checks = []
    for key in ("sf_ads_compliance_approved", "sf_billing_compliance_approved", "sf_telemetry_compliance_approved"):
        matches = [n for n in values.findall("bool") if n.get("name") == key]
        checks.append((key + " held", len(matches) == 1 and (matches[0].text or "").strip() == "false"))
    application = manifest.find("application")
    for key in ("firebase_crashlytics_collection_enabled",
                "firebase_analytics_collection_enabled",
                "google_analytics_adid_collection_enabled"):
        matches = [n for n in application.findall("meta-data") if n.get(ANDROID + "name") == key] if application is not None else []
        checks.append((key + " defaults off", len(matches) == 1 and matches[0].get(ANDROID + "value") == "false"))
    hard_analytics = [n for n in application.findall("meta-data") if
                      n.get(ANDROID + "name") == "firebase_analytics_collection_deactivated"] if application is not None else []
    checks.append(("firebase analytics hard deactivation", len(hard_analytics) == 1 and
                   hard_analytics[0].get(ANDROID + "value") == "true"))
    adid = [n for n in manifest.findall("uses-permission") if
            n.get(ANDROID + "name") == "com.google.android.gms.permission.AD_ID"]
    checks.append(("advertising ID permission removed in merge", len(adid) == 1 and
                   adid[0].get(TOOLS + "node") == "remove"))
    # This is only the source manifest; merged release manifest requires manual review.
    permissions = {n.get(ANDROID + "name") for n in manifest.findall("uses-permission")}
    checks.append(("no precise/coarse GPS permission in source manifest",
                   not permissions.intersection({"android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION", "android.permission.ACCESS_BACKGROUND_LOCATION"})))
    debug_manifest = root / "app/src/debug/AndroidManifest.xml"
    debug_application = ET.parse(debug_manifest).getroot().find("application") if debug_manifest.is_file() else None
    demo_id = [n for n in debug_application.findall("meta-data")
               if n.get(ANDROID + "name") == "com.google.android.gms.ads.APPLICATION_ID"] if debug_application is not None else []
    checks.append(("debug manifest uses official demo AdMob app ID", len(demo_id) == 1 and
                   demo_id[0].get(ANDROID + "value") == "ca-app-pub-3940256099942544~3347511713" and
                   demo_id[0].get(TOOLS + "replace") == "android:value"))
    lab_activity = "com.diegoluan.stackfactory.integration.PurchaseLabActivity"
    checks.append(("purchase simulation activity debug only", debug_application is not None and
                   any(n.get(ANDROID + "name") == lab_activity for n in debug_application.findall("activity")) and
                   not any(n.get(ANDROID + "name") == lab_activity for n in application.findall("activity"))))
    base = root / "app/src/main/java/com/diegoluan"
    for relative, tokens in {
        "stackfactory/integration/DebugIntegrationMode.kt": ("FLAG_DEBUGGABLE", "debuggable && requested", "selection == null"),
        "stackfactory/ads/AdReleasePolicy.kt": ("if (debuggable)", "Mode.DEMO", "Mode.OFF"),
        "stackfactory/ads/AdConfig.kt": ("Mode.DEMO", "ca-app-pub-3940256099942544/9214589741", "ca-app-pub-3940256099942544/1033173712", "ca-app-pub-3940256099942544/5224354917"),
        "stackfactory/MainActivity.kt": ("AdReleasePolicy.approved", "PrivacyCenterButton()", "onIdentityAvailable", "StackTechniqueButton()", "telemetryCollectionApproved"),
        "stackfactory/auth/StackAuthScreen.kt": ("PrivacyCenterButton()", "onEmail"),
        "stackfactory/account/PrivacyCenter.kt": ("https://github.com/diegoluanfs/Politicas-de-Privacidade/", "https://forms.gle/V2kZ2H2GVbAQAjdr6"),
        "stackfactory/telemetry/StackTelemetry.kt": ("sf_telemetry_compliance_approved", "TelemetryReleasePolicy.canCollect", "enabled && !isCollectionApproved(app)", "telemetry_opt_in_v2", "KEY_LEGACY_ENABLED", "StackTelemetryTest", "DebugIntegrationMode.telemetry(app) || !isEnabled(app)"),
        "stackfactory/telemetry/TelemetryDeleteWorker.kt": ('inputData.getString("owner_uid")', "auth.currentUser?.uid != uid"),
        "lumis/LumisBilling.kt": ("BillingReleasePolicy.approved", "PurchasePolicy.restorable", "operationLock.tryLock()"),
    }.items():
        path = base / relative
        text = path.read_text(encoding="utf-8") if path.is_file() else ""
        checks.append((relative, all(token in text for token in tokens)))
    return checks


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    args = parser.parse_args()
    try:
        checks = audit(args.root)
    except (OSError, ET.ParseError) as exc:
        print("FAILED: " + str(exc), file=sys.stderr)
        return 1
    for label, ok in checks:
        print(("PASS " if ok else "FAIL ") + label)
    print(f"{sum(ok for _, ok in checks)}/{len(checks)} static checks passed")
    print("Static checks only. Release remains blocked.")
    return 0 if all(ok for _, ok in checks) else 1


if __name__ == "__main__":
    sys.exit(main())
