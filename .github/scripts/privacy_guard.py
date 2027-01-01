"""Fails when a change weakens the privacy of the built app.

A dependency update can silently add a permission, a component other apps can reach, or a
tracker. This compares the built debug app with the approved list, privacy_baseline.txt next to
this script. An intended change is approved by editing that list in the same pull request.

Usage, after ./gradlew assembleDebug: python3 -I .github/scripts/privacy_guard.py
Standard library only, no network.
"""
import sys
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BASELINE = Path(__file__).with_name("privacy_baseline.txt")
BUILD = ROOT / "app" / "build"
ANDROID = "{http://schemas.android.com/apk/res/android}"
COMPONENTS = ("activity", "activity-alias", "service", "receiver", "provider")

# packages of advertising, analytics and crash reporting SDKs, and of Google and Huawei services
TRACKERS = (
    "com/google/firebase", "com/google/android/gms", "com/google/android/datatransport",
    "com/google/ads", "com/crashlytics", "com/facebook", "com/appsflyer", "com/adjust/sdk",
    "com/amplitude", "com/mixpanel", "com/segment/analytics", "io/sentry", "com/bugsnag",
    "com/braze", "com/appboy", "com/onesignal", "com/flurry", "com/applovin", "com/unity3d/ads",
    "com/unity3d/services", "com/ironsource", "com/mopub", "com/inmobi", "com/vungle",
    "com/chartboost", "com/bytedance", "com/tapjoy", "com/yandex/metrica", "io/appmetrica",
    "com/huawei/hms", "com/huawei/agconnect", "com/umeng", "com/microsoft/appcenter",
    "com/newrelic", "com/datadog", "com/instabug", "org/matomo", "com/posthog", "com/kochava",
    "io/branch/referral", "com/singular/sdk", "com/clevertap", "com/google/analytics",
)


def manifest_entries(manifest: Path) -> set[str]:
    root = ET.parse(manifest).getroot()
    package = root.attrib["package"]

    def name(node: ET.Element) -> str:
        return node.attrib[ANDROID + "name"].replace(package, "${applicationId}")

    permissions = {
        f"permission {name(node)}" for node in root if node.tag.startswith("uses-permission")
    }
    exported = {
        f"exported {name(node)} guarded by {node.get(ANDROID + 'permission', 'nothing')}"
        for tag in COMPONENTS
        for node in root.iter(tag)
        if node.get(ANDROID + "exported") == "true"
    }
    return permissions | exported


def trackers(apk: Path) -> list[str]:
    with zipfile.ZipFile(apk) as archive:
        code = [archive.read(n) for n in archive.namelist() if n.endswith(".dex")]
    if not code:
        sys.exit(f"No code found in {apk}")
    return [t for t in TRACKERS if any(f"L{t}/".encode() in dex for dex in code)]


def only(pattern: str) -> Path:
    found = list(BUILD.glob(pattern))
    if len(found) != 1:
        sys.exit(f"Expected one {pattern} in {BUILD}, found {len(found)}: build the debug app first")
    return found[0]


def main() -> None:
    approved = {
        line for line in BASELINE.read_text(encoding="utf-8").splitlines()
        if line and not line.startswith("#")
    }
    entries = manifest_entries(only("intermediates/merged_manifests/debug/*/AndroidManifest.xml"))
    problems = [f"not approved: {entry}" for entry in sorted(entries - approved)]
    problems += [f"tracker: {t}" for t in trackers(only("outputs/apk/debug/*.apk"))]
    for problem in problems:
        print(f"::error::{problem}")
    if problems:
        sys.exit(1)
    print(f"Privacy unchanged: {len(entries)} approved entries, no tracker.")


if __name__ == "__main__":
    main()
