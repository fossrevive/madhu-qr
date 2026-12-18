#!/usr/bin/env python3
"""Static quality, beta-blocker, signing, privacy, and Fastlane gates for madhu-qr."""

from __future__ import annotations

import pathlib
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
MAX_LINES = 400
SOURCE_EXTENSIONS = {".kt", ".aidl", ".py", ".kts", ".xml", ".md", ".yml", ".yaml"}
IGNORED_DIRS = {".git", ".shared", ".gradle", "build", "__pycache__", ".pytest_cache", ".idea", "libs"}

FORBIDDEN_SDK_PREFIXES = (
    "com.google.android." + "gms",
    "com.google." + "firebase",
    "com.huawei." + "hms",
    "com.amazon." + "device",
    "com.facebook." + "ads",
    "com." + "appsflyer",
    "com.adjust." + "sdk",
    "com.android." + "billingclient",
)
RE_LEGACY_BRAND = re.compile("Good" + "Bot|Good" + "Echo|Echo" + " AI|com\\." + "echo")
RE_RUN_BLOCKING = re.compile(r"\brun" + r"Blocking\b")
RE_FALLBACK_MIGRATION = re.compile("fallbackToDestructive" + "Migration")
RE_POWERSHELL_OR_CURL = re.compile(r"\b(power" + r"shell|pwsh|cu" + r"rl)\b", re.IGNORECASE)

FORBIDDEN_QR_PERMISSIONS = (
    "android.permission.CAMERA",
    "android.permission.READ_EXTERNAL_STORAGE",
    "android.permission.WRITE_EXTERNAL_STORAGE",
    "android.permission.READ_MEDIA_IMAGES",
    "android.permission.INTERNET",
    "android.permission.QUERY_ALL_PACKAGES",
)


def parse_version_properties(path: pathlib.Path) -> dict[str, str]:
    props: dict[str, str] = {}
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        props[key.strip()] = value.strip()
    return props


def check_beta_blocker(props: dict[str, str]) -> list[str]:
    errors: list[str] = []
    major = props.get("MAJOR")
    minor = props.get("MINOR")
    stage = props.get("STAGE")
    beta_unlocked = props.get("BETA_UNLOCKED", "").lower()
    if major != "0":
        errors.append(f"Beta blocker: MAJOR must be 0, got {major!r}")
    if beta_unlocked != "true" and (minor != "1" or stage != "dev"):
        errors.append(
            "Beta blocker: 0.1.x-dev lock active (BETA_UNLOCKED != true); "
            f"requires MINOR='1' and STAGE='dev', got MINOR={minor!r}, STAGE={stage!r}"
        )
    return errors


def _iter_source_files(root: pathlib.Path) -> list[pathlib.Path]:
    files: list[pathlib.Path] = []
    for path in sorted(root.rglob("*")):
        if not path.is_file():
            continue
        if any(part in IGNORED_DIRS for part in path.relative_to(root).parts):
            continue
        if path.suffix in SOURCE_EXTENSIONS:
            files.append(path)
    return files


def _check_contract_wiring(root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    gitmodules = root / ".gitmodules"
    if not gitmodules.is_file() or "libs/madhu-contract" not in gitmodules.read_text(encoding="utf-8"):
        errors.append(".gitmodules must declare submodule libs/madhu-contract")
    settings_path = root / "settings.gradle.kts"
    if not settings_path.is_file() or 'includeBuild("libs/madhu-contract")' not in settings_path.read_text(encoding="utf-8"):
        errors.append('settings.gradle.kts must includeBuild("libs/madhu-contract")')
    # Safe fallback: if submodule is initialized, verify contract-api exists; if not initialized yet, warn only.
    sub_settings = root / "libs" / "madhu-contract" / "settings.gradle.kts"
    if (root / "libs" / "madhu-contract").is_dir() and any((root / "libs" / "madhu-contract").iterdir()):
        if not sub_settings.is_file():
            errors.append("Initialized libs/madhu-contract submodule is missing settings.gradle.kts")
    return errors


def _check_manifest_and_permissions(root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    manifest_path = root / "app" / "src" / "main" / "AndroidManifest.xml"
    if not manifest_path.is_file():
        return ["Missing app/src/main/AndroidManifest.xml"]
    text = manifest_path.read_text(encoding="utf-8")
    for perm in FORBIDDEN_QR_PERMISSIONS:
        if perm in text:
            errors.append(f"Forbidden permission/service in madhu-qr manifest: {perm}")
    if "android.intent.action.SENDTO" not in text or 'android:scheme="mailto"' not in text:
        errors.append("AndroidManifest.xml must declare <queries> for mailto: SENDTO")
    android_ns = "{http://schemas.android.com/apk/res/android}"
    tree = ET.fromstring(text)
    for uses_perm in tree.findall(".//uses-permission"):
        perm_name = uses_perm.attrib.get(f"{android_ns}name", "")
        if perm_name == "android.permission.BIND_ACCESSIBILITY_SERVICE":
            errors.append("Manifest must not request BIND_ACCESSIBILITY_SERVICE via <uses-permission>")
    for svc in tree.findall(".//service"):
        svc_perm = svc.attrib.get(f"{android_ns}permission", "")
        svc_name = svc.attrib.get(f"{android_ns}name", "")
        if svc_perm == "android.permission.BIND_ACCESSIBILITY_SERVICE" and svc_name != ".QrScreenshotAccessibilityService":
            errors.append(f"Unexpected service using BIND_ACCESSIBILITY_SERVICE: {svc_name!r}")
    a11y_xml = root / "app" / "src" / "main" / "res" / "xml" / "qr_screenshot_accessibility_service.xml"
    if not a11y_xml.is_file():
        errors.append("Missing res/xml/qr_screenshot_accessibility_service.xml")
    else:
        a11y_text = a11y_xml.read_text(encoding="utf-8")
        if 'android:canTakeScreenshot="true"' not in a11y_text:
            errors.append("Accessibility config must declare android:canTakeScreenshot=\"true\"")
        if 'android:canRetrieveWindowContent="false"' not in a11y_text:
            errors.append("Accessibility config must explicitly set android:canRetrieveWindowContent=\"false\"")
        for invasive in ('canRetrieveWindowContent="true"', "flagRetrieveInteractiveWindows", "flagReportViewIds"):
            if invasive in a11y_text:
                errors.append(f"Invasive accessibility capability forbidden: {invasive}")
    for provider in tree.findall(".//provider"):
        auth = provider.attrib.get(f"{android_ns}authorities", "")
        if "${applicationId}" not in auth:
            errors.append(f"Provider authorities must use ${{applicationId}}: {auth!r}")
    return errors


def _check_signing_and_email(root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    app_gradle = root / "app" / "build.gradle.kts"
    if not app_gradle.is_file():
        return ["Missing app/build.gradle.kts"]
    gradle_text = app_gradle.read_text(encoding="utf-8")
    for required in (
        "REQUIRE_BETA_SIGNING",
        "BETA_KEYSTORE_PATH",
        "throw GradleException(",
        "if (hasReleaseSigning && !hasBetaSigning)",
        "else if (!hasBetaSigning)",
        'includeInApk = false',
        'includeInBundle = false',
        'buildConfigField("String", "FEEDBACK_EMAIL"',
        'resValue("string", "feedback_email"',
        'applicationId = "io.github.fossrevive.qr"',
    ):
        if required not in gradle_text:
            errors.append(f"app/build.gradle.kts missing required rule: {required}")

    beta_wf = root / ".github" / "workflows" / "beta_release.yml"
    if not beta_wf.is_file():
        errors.append("Missing .github/workflows/beta_release.yml")
    else:
        wf_text = beta_wf.read_text(encoding="utf-8")
        for required in ("apksigner", "Android Debug", "PKCS12", "REQUIRE_BETA_SIGNING=true"):
            if required not in wf_text:
                errors.append(f"beta_release.yml missing signing gate: {required}")
    return errors


def _check_fastlane_and_license(root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    license_path = root / "LICENSE"
    if not license_path.is_file() or "GNU GENERAL PUBLIC LICENSE" not in license_path.read_text(encoding="utf-8", errors="replace"):
        errors.append("LICENSE must be GNU General Public License v3 (GPL-3.0-or-later)")

    meta_dir = root / "fastlane" / "metadata" / "android" / "en-US"
    limits = [("title.txt", 30), ("short_description.txt", 80), ("full_description.txt", 4000), ("changelogs/101.txt", 500)]
    for rel, max_len in limits:
        path = meta_dir / rel
        if not path.is_file():
            errors.append(f"Missing Fastlane metadata: {rel}")
        else:
            val = path.read_text(encoding="utf-8").strip()
            if not val or len(val) > max_len:
                errors.append(f"Fastlane {rel} must be 1..{max_len} chars (got {len(val)})")
    if not (root / "fdroid" / "io.github.fossrevive.qr.yml").is_file():
        errors.append("Missing fdroid/io.github.fossrevive.qr.yml")
    return errors


def _check_secrets_and_banned_files(root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    if (root / ".git").exists():
        proc = subprocess.run(["git", "ls-files", "-z"], cwd=str(root), capture_output=True, check=False)
        tracked = [p.decode("utf-8", errors="replace") for p in proc.stdout.split(b"\x00") if p]
        for rel in tracked:
            if rel.startswith(".shared/") or rel.endswith((".jks", ".keystore", ".p12")) or rel == ".env":
                errors.append(f"Forbidden tracked secret/artifact: {rel}")
    return errors


def run_all_gates(root: pathlib.Path = ROOT) -> list[str]:
    errors: list[str] = []
    version_path = root / "version.properties"
    if not version_path.is_file():
        errors.append("Missing version.properties")
    else:
        errors.extend(check_beta_blocker(parse_version_properties(version_path)))

    errors.extend(_check_contract_wiring(root))
    errors.extend(_check_manifest_and_permissions(root))
    errors.extend(_check_signing_and_email(root))
    errors.extend(_check_fastlane_and_license(root))
    errors.extend(_check_secrets_and_banned_files(root))

    for path in _iter_source_files(root):
        rel = path.relative_to(root).as_posix()
        text = path.read_text(encoding="utf-8", errors="replace")
        lines = text.splitlines()
        if len(lines) > MAX_LINES:
            errors.append(f"File exceeds {MAX_LINES} lines ({len(lines)}): {rel}")
        for forbidden in FORBIDDEN_SDK_PREFIXES:
            if forbidden in text:
                errors.append(f"Proprietary SDK {forbidden!r} in {rel}")
        if RE_LEGACY_BRAND.search(text):
            errors.append(f"Legacy brand literal in {rel}")
        if path.suffix == ".kt" and "src/main" in rel and RE_RUN_BLOCKING.search(text):
            errors.append(f"runBlocking forbidden in src/main: {rel}")
        if path.suffix == ".kt" and RE_FALLBACK_MIGRATION.search(text):
            errors.append(f"fallbackToDestructiveMigration forbidden: {rel}")
        if path.suffix == ".kt" and "src/main" in rel and "feedback@" + "example.com" in text:
            errors.append(f"Hardcoded feedback email in {rel}; use BuildConfig.FEEDBACK_EMAIL")
        if rel not in ("tools/check_static_gates.py", "tools/test_static_gates.py") and RE_POWERSHELL_OR_CURL.search(text):
            errors.append(f"Forbidden powershell/curl reference in {rel}")
    return errors


def main() -> int:
    errors = run_all_gates(ROOT)
    if errors:
        for err in errors:
            print(f"FAIL: {err}", file=sys.stderr)
        return 1
    print("OK: All madhu-qr static gates passed.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
