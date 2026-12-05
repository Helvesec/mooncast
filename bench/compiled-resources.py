#!/usr/bin/env python3
"""Reject aapt2's replacement for a string it could not compile.

Usage: bench/compiled-resources.py APK

aapt2 may finish successfully after replacing an oversized value with
STRING_TOO_LARGE. A vector with that path then fails when Android inflates it.
The app's source tests cannot see this compiled replacement.

Read the resource table, manifest and every compiled resource XML from the APK,
including shortened resource names. ZIP entries are decompressed before checking
both Android string-pool encodings, UTF-8 and UTF-16LE. Assets and DEX code are not
resource pools. No SDK tool or device is needed.

The Gradle task :app:checkDebugCompiledResources checks the debug APK before
:app:testDebugUnitTest. The same command checks a release or trial APK.
Exit status: 0 when absent, 1 when present, 2 when the check could not be made.
"""
import sys
import zipfile


MARKER = "STRING_TOO_LARGE"
ENCODINGS = ("utf-8", "utf-16le")


def check_apk(path):
    """Return (resource count, [(entry name, encoding), ...])."""
    found = []
    checked = 0
    with zipfile.ZipFile(path) as apk:
        names = set(apk.namelist())
        for required in ("AndroidManifest.xml", "resources.arsc"):
            if required not in names:
                raise ValueError(f"APK has no {required}")
        for entry in apk.infolist():
            name = entry.filename
            if name not in ("AndroidManifest.xml", "resources.arsc") and not (
                    name.startswith("res/") and name.endswith(".xml")):
                continue
            data = apk.read(entry)
            checked += 1
            for encoding in ENCODINGS:
                if MARKER.encode(encoding) in data:
                    found.append((name, encoding))
    return checked, found


def main(arguments):
    if len(arguments) != 1:
        print("Usage: bench/compiled-resources.py APK", file=sys.stderr)
        return 2
    try:
        checked, found = check_apk(arguments[0])
    except (OSError, ValueError, RuntimeError, zipfile.BadZipFile) as error:
        print(f"Could not check compiled resources: {error}", file=sys.stderr)
        return 2
    for name, encoding in found:
        print(f"{name}: {MARKER} ({encoding})")
    print(f"Checked {checked} compiled resource entries; {len(found)} replacements.")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
