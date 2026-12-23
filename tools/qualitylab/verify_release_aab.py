"""Verify the exact signed release AAB generated in Android Studio, without signing or uploading it."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile
from datetime import datetime, timezone

from compliance_audit import manifest_checks

ANDROID = "{http://schemas.android.com/apk/res/android}"
PACKAGE = "com.diegoluan.stackfactory"
MAP_ENTRY = "BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map"
ROOT = Path(__file__).resolve().parents[2]


def require(condition, message):
    if not condition:
        raise ValueError(message)


def file_hash(path):
    with Path(path).open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def fingerprint(value):
    value = re.sub(r"[:\s]", "", value).lower()
    require(re.fullmatch(r"[a-f0-9]{64}", value), "Expected SHA-256 certificate fingerprint: 64 hex characters.")
    return value


def version_from_source(root):
    source = (Path(root) / "app/build.gradle.kts").read_text(encoding="utf-8")
    names = re.findall(r'(?m)^\s*versionName\s*=\s*"([^"]+)"\s*$', source)
    codes = re.findall(r"(?m)^\s*versionCode\s*=\s*(\d+)\s*$", source)
    require(len(names) == len(codes) == 1, "Cannot determine a unique source version.")
    return names[0], int(codes[0])


def run(*args):
    proc = subprocess.run([str(x) for x in args], capture_output=True, text=True,
                          encoding="utf-8", errors="replace", check=False)
    if proc.returncode:
        # Called tools only read the AAB or source. No signing password is supplied.
        detail = (proc.stderr or proc.stdout).strip()[-1200:]
        raise ValueError(f"{Path(str(args[0])).name} failed ({proc.returncode}): {detail}")
    return proc.stdout, proc.stderr


def jdk_tool(name):
    suffix = ".exe" if os.name == "nt" else ""
    home = os.environ.get("JAVA_HOME")
    if home:
        candidate = Path(home) / "bin" / (name + suffix)
        if candidate.is_file():
            return candidate
    path = shutil.which(name)
    require(path, f"{name} not found. Configure the Android Studio JDK.")
    return path


def check_signature_output(stdout, stderr):
    output = stdout + "\n" + stderr
    require(re.search(r"(?mi)^\s*jar verified\.\s*$", output),
            "JAR signature is missing, invalid, or cannot be verified.")
    require(not re.search(r"(?i)unsigned entries|treated as unsigned", output),
            "JAR contains unsigned or unverified entries.")


def signer_sha256(output):
    # keytool prints signer leaf certificates first. Reject multiple Signer headers.
    signers = re.findall(r"(?mi)^\s*Signer\s+#\d+\s*:?\s*$", output)
    require(len(signers) <= 1, "More than one JAR signer; manual certificate review required.")
    match = re.search(r"(?mi)^\s*SHA-?256:\s*([A-Fa-f0-9:]+)\s*$", output)
    require(match, "Cannot read signer SHA-256 from keytool.")
    return fingerprint(match.group(1))


def verify_manifest(manifest, version, code):
    root = ET.fromstring(manifest)
    require(root.tag == "manifest", "bundletool did not return a manifest.")
    require(root.get("package") == PACKAGE, "Wrong application ID in the AAB.")
    require(root.get(ANDROID + "versionName") == version, "Wrong versionName in the AAB.")
    require(root.get(ANDROID + "versionCode") == str(code), "Wrong versionCode in the AAB.")
    uses_sdk = root.find("uses-sdk")
    require(uses_sdk is not None, "SDK metadata missing from the AAB.")
    require(uses_sdk.get(ANDROID + "minSdkVersion") == "24", "Unexpected minimum SDK.")
    require(uses_sdk.get(ANDROID + "targetSdkVersion") == "37", "Unexpected target SDK.")
    app = root.find("application")
    require(app is not None and app.get(ANDROID + "debuggable") not in ("true", "1"),
            "Debuggable build cannot be uploaded as release.")
    require(app.get(ANDROID + "testOnly") not in ("true", "1"), "Test-only application.")
    failed = [label for label, ok in manifest_checks(root, merged=True) if not ok]
    require(not failed, "Release manifest audit failed: " + "; ".join(failed))
    return len(manifest_checks(root, merged=True))


def verify_archive(bundle, mapping_path=None):
    with zipfile.ZipFile(bundle) as z:
        infos = z.infolist()
        names = [i.filename for i in infos]
        require(len(names) == len(set(names)), "Duplicate entries in the AAB.")
        for required in ("BundleConfig.pb", "base/manifest/AndroidManifest.xml", "base/dex/classes.dex", MAP_ENTRY):
            require(required in names, f"AAB missing required entry: {required}")
        require(z.testzip() is None, "AAB ZIP integrity verification failed.")
        info = z.getinfo(MAP_ENTRY)
        require(info.file_size > 0, "Embedded R8 mapping is empty.")
        with z.open(info) as stream:
            mapping_sha = hashlib.file_digest(stream, "sha256").hexdigest()
        if mapping_path:
            require(file_hash(mapping_path) == mapping_sha,
                    "Local mapping.txt does not match the mapping embedded in the AAB. Do not upload mismatched files.")
    return mapping_sha


def verify(args):
    bundle = args.aab.resolve(strict=True)
    require(bundle.is_file() and bundle.suffix.lower() == ".aab", "Select one .aab file.")
    version, code = version_from_source(ROOT)
    require(0 <= args.highest_used_code < code, "AAB versionCode must exceed every versionCode already used in Play Console.")
    original_sha = file_hash(bundle)
    mapping_hash = verify_archive(bundle, args.mapping)
    print("PASS bundle structure, ZIP integrity and embedded mapping")
    # JAR signatures are verified locally; the expected upload certificate establishes identity.
    flags = ("-J-Duser.language=en", "-J-Duser.country=US")
    stdout, stderr = run(jdk_tool("jarsigner"), *flags, "-verify", str(bundle))
    check_signature_output(stdout, stderr)
    stdout, _ = run(jdk_tool("keytool"), *flags, "-printcert", "-jarfile", str(bundle))
    actual_cert = signer_sha256(stdout)
    expected_cert = fingerprint(args.upload_sha256)
    require(actual_cert == expected_cert, "Signing certificate differs from the Play Console UPLOAD certificate.")
    print("PASS JAR signature and upload certificate SHA-256")
    tool = args.bundletool.resolve(strict=True)
    require(tool.is_file() and tool.suffix.lower() == ".jar", "Select the official bundletool-all JAR.")
    run(jdk_tool("java"), "-jar", str(tool), "validate", f"--bundle={bundle}")
    manifest, _ = run(jdk_tool("java"), "-jar", str(tool), "dump", "manifest",
                      f"--bundle={bundle}", "--module=base")
    count = verify_manifest(manifest, version, code)
    print(f"PASS bundletool validation, version, package, SDKs and {count} release manifest checks")
    require(original_sha == file_hash(bundle), "AAB changed during verification.")
    head, _ = run("git", "-C", str(ROOT), "rev-parse", "HEAD")
    dirty, _ = run("git", "-C", str(ROOT), "status", "--porcelain")
    require(not dirty.strip(), "Working tree is not clean. Review local changes before recording evidence.")
    timestamp = datetime.now(timezone.utc).strftime("%Y%m%d-%H%M%S")
    report_dir = ROOT / ".qualitylab" / f"aab-{version}-{code}-{timestamp}-{original_sha[:12]}"
    report_dir.mkdir(parents=True, exist_ok=False)
    # Preserve the exact mapping from the verified AAB, not a possibly stale output path.
    with zipfile.ZipFile(bundle) as z, z.open(MAP_ENTRY) as stream, (report_dir / "mapping.txt").open("xb") as target:
        shutil.copyfileobj(stream, target)
    require(file_hash(report_dir / "mapping.txt") == mapping_hash, "Extracted mapping hash mismatch.")
    (report_dir / "base-manifest.xml").write_text(manifest, encoding="utf-8")
    report = {
        "result": "SIGNED_ARTIFACT_CHECKS_PASSED",
        "source_commit_at_verification": head.strip(),
        "application_id": PACKAGE,
        "version_name": version,
        "version_code": code,
        "highest_used_code_reported_by_owner": args.highest_used_code,
        "aab_filename": bundle.name,
        "aab_bytes": bundle.stat().st_size,
        "aab_sha256": original_sha,
        "mapping_sha256": mapping_hash,
        "upload_certificate_sha256": actual_cert,
        "manifest_checks": count,
        "verified_utc": datetime.now(timezone.utc).isoformat(),
        "limitations": "Artifact validation only. Does not prove source provenance, live login, device stability, Play acceptance, or publication."
    }
    (report_dir / "summary.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(f"PASS {version} / code {code}; SHA256: {original_sha}")
    print(f"Report and matching mapping: {report_dir}")
    print("No upload or signing changes performed. Complete live device / Play review before production.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--aab", type=Path, required=True)
    parser.add_argument("--bundletool", type=Path, required=True, help="Official local bundletool-all JAR")
    parser.add_argument("--upload-sha256", required=True, help="Upload key certificate SHA-256 from Play Console (public fingerprint)")
    parser.add_argument("--highest-used-code", type=int, required=True)
    parser.add_argument("--mapping", type=Path, help="Optional local mapping.txt to compare; exact embedded mapping is saved automatically")
    args = parser.parse_args()
    try:
        verify(args)
    except (ValueError, OSError, ET.ParseError, zipfile.BadZipFile) as error:
        print(f"FAIL: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
