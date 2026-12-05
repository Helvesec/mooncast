#!/usr/bin/env python3
"""Check the accessibility service boundary in a built MoonCast APK or AAB."""

import argparse
import re
import zipfile


DEX = re.compile(r"(?:base/dex/)?classes[0-9]*\.dex")
SERVICE = b"Ltv/mooncast/receiver/CardRemoteService;\x00"
MANIFEST_MARKERS = (
    "android.permission.BIND_ACCESSIBILITY_SERVICE",
    "android.accessibilityservice.AccessibilityService",
    "android.settings.ACCESSIBILITY_SETTINGS",
)
SERVICE_RESOURCE = "card_remote_service"


def contains_string(data, string):
    return any(string.encode(encoding) in data for encoding in ("utf-8", "utf-16le"))


def check(artifact, distribution):
    expected = distribution == "github"
    with zipfile.ZipFile(artifact) as package:
        names = package.namelist()
        bundle = artifact.endswith(".aab")
        manifest_name = "base/manifest/AndroidManifest.xml" if bundle else "AndroidManifest.xml"
        resource_name = "base/resources.pb" if bundle else "resources.arsc"
        manifest = package.read(manifest_name)
        resources = package.read(resource_name)
        dex_files = [name for name in names if DEX.fullmatch(name)]
        if not dex_files:
            raise ValueError("no DEX files found")
        observed = {marker: contains_string(manifest, marker) for marker in MANIFEST_MARKERS}
        observed[SERVICE_RESOURCE] = contains_string(resources, SERVICE_RESOURCE)
        observed["CardRemoteService DEX descriptor"] = any(
            SERVICE in package.read(name) for name in dex_files)
    return [marker for marker, found in observed.items() if found != expected]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("artifact")
    parser.add_argument("distribution", choices=("github", "play"))
    args = parser.parse_args()
    try:
        mismatches = check(args.artifact, args.distribution)
    except (OSError, ValueError, KeyError, zipfile.BadZipFile) as error:
        parser.exit(2, f"Could not check the accessibility service: {error}\n")
    if mismatches:
        state = "missing" if args.distribution == "github" else "present"
        parser.exit(1, f"{args.distribution}: unexpectedly {state}: {', '.join(mismatches)}\n")
    print(f"{args.distribution}: accessibility service packaging matches the distribution.")


if __name__ == "__main__":
    main()
