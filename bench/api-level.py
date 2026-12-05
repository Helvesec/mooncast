#!/usr/bin/env python3
"""Says which methods, fields and classes of Android the app refers to that an Android of
a given version does not have.

Usage: bench/api-level.py APK [API_LEVEL] [--all]

The core of the app is plain Java compiled against the JDK, and the libraries it brings
were not written for Android: a call can be to something the Android of a television does
not have, and the app then dies the first time the call is reached. This reads what the
APK really calls, after the build replaced what it knows how to replace (dexdump of the
SDK's build tools), and looks each reference up in the SDK's table of when it came to
Android (api-versions.xml). API_LEVEL defaults to 30, Android 11, the app's lowest.

What is looked up, for every class of the app's own code (tv.mooncast., which is the core and
the app alike):

  - every method it calls and every field it reads or writes. One named through a class
    packed in the APK that does not define it is followed to the class of Android that
    class extends or implements: a stream of the app's own inherits the methods of
    InputStream, and a call to one Android 11 lacks dies the same way;
  - every class it makes, casts to, tests for, names or catches;
  - the classes it extends and the interfaces it implements.

By default only the app's own code is read; --all reads the libraries packed with it as
well (Bouncy Castle names directory classes Android never had, in code the app does not
reach).

The Gradle build runs this on the debug APK: task :app:checkDebugApiLevel, which
:app:testDebugUnitTest depends on. It names the table of the platform the app is compiled
against and the dexdump of the build tools it uses, in $API_LEVEL_TABLE and
$API_LEVEL_DEXDUMP. Run by hand without them, it takes those of the newest platform and
build tools of the SDK in $ANDROID_SDK_ROOT.

Not seen: anything reached by reflection, and the types that only appear in the signature
of a method or of a field.

A direct reference guarded locally by a proven SDK_INT comparison is checked against
that lower bound. Every method and exception handler starts unguarded; class names,
annotations and callers grant no exemption. Unknown control flow grants no exemption.

Exit status: 0 when nothing is missing, 1 when something is, 2 when the check could not
be made.
"""
import collections
import glob
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from api_guards import INSTRUCTION, guarded_levels

OWN = "tv.mooncast."
PLATFORM = re.compile(r"^(java|javax|android|dalvik|libcore|org/(xml|json|w3c|xmlpull))/")
# Their shared parent, where most of their methods are declared, is not in the table.
BUILDERS = ("java/lang/StringBuilder", "java/lang/StringBuffer")

CLASS = re.compile(r"^  Class descriptor  : 'L([\w/$-]+);'")
SUPERCLASS = re.compile(r"^  Superclass        : 'L([\w/$-]+);'")
SECTION = re.compile(r"^  (Interfaces|Static fields|Instance fields|Direct methods|Virtual methods) +-")
INTERFACE = re.compile(r"^    #\d+ +: 'L([\w/$-]+);'")
NAME = re.compile(r"^      name          : '(.*)'")
TYPE = re.compile(r"^      type          : '(.*)'")
CODE = re.compile(r"^[0-9a-f]+:\s+\|\[[0-9a-f]+\] (.*)$")
METHOD = re.compile(r"L([\w/$-]+);\.([\w$<>-]+):(\([^ ]*\)[^ ]+) // method@")
FIELD = re.compile(r"L([\w/$-]+);\.([\w$-]+):[^ ]+ // field@")
NAMED = re.compile(r"L([\w/$-]+); // type@")
CAUGHT = re.compile(r"^ +L([\w/$-]+); -> 0x[0-9a-f]+$")


class Packed:
    """One class packed in the APK: what it extends and what it defines itself."""

    def __init__(self, name):
        self.name = name
        self.parents = []
        self.members = set()

    def place(self):
        return self.name.replace("/", ".")


def cannot_check(why):
    """Ends with the status of a check that could not be made."""
    print(why, file=sys.stderr)
    sys.exit(2)


def newest(pattern):
    found = sorted(glob.glob(pattern), key=lambda path: [int(n) for n in re.findall(r"\d+", path)])
    if not found:
        cannot_check(f"Nothing matches {pattern}")
    return found[-1]


def level(value):
    """An API level as a table writes it, 30, or 36.1 for a minor release of 36. What came
    with a minor release is not in the Android of its major level: against a whole level,
    the lowest that has it is the next one."""
    parts = [int(part) for part in value.strip().split(".")]
    return parts[0] + (1 if any(parts[1:]) else 0)


def tools(sdk, environment, windows):
    """The table and the dexdump to use: those the build names, or the SDK's newest."""
    table = environment.get("API_LEVEL_TABLE") or newest(
        os.path.join(sdk, "platforms", "android-*", "data", "api-versions.xml"))
    dexdump = environment.get("API_LEVEL_DEXDUMP") or newest(
        os.path.join(sdk, "build-tools", "*", "dexdump.exe" if windows else "dexdump"))
    for path in (table, dexdump):
        if not os.path.isfile(path):
            cannot_check(f"No file at {path}")
    return table, dexdump


def read_table(path):
    table = {}
    for entry in ET.parse(path).getroot().iter("class"):
        since = level(entry.get("since", "1"))
        members = {(member.tag, member.get("name")): level(member.get("since", str(since)))
                   for member in entry if member.tag in ("method", "field")}
        parents = [parent.get("name") for parent in entry if parent.tag in ("extends", "implements")]
        table[entry.get("name")] = (since, members, parents)
    return table


def since(table, owner, kind, name, seen=None):
    """The API level from which OWNER has the member, itself or by a parent; None if never."""
    seen = set() if seen is None else seen
    if owner in seen or owner not in table:
        return None
    seen.add(owner)
    level, members, parents = table[owner]
    if (kind, name) in members:
        return max(level, members[(kind, name)])
    levels = [since(table, parent, kind, name, seen) for parent in parents]
    levels = [found for found in levels if found is not None]
    return max(level, min(levels)) if levels else None


def read_dump(lines):
    """What dexdump -d printed, as (classes, references): the classes packed in the APK by
    name, and every reference made, as (place, kind, owner, name, guarded_minimum). The place is the
    method that makes it ("package.Class.method:(signature)"), or the class itself for
    what it extends; the kind is "method", "field" or "class"."""
    lines = list(lines)
    guards = guarded_levels(lines)
    classes = {}
    references = []
    current = None
    section = ""
    name = None
    place = ""
    for line in lines:
        head = CODE.match(line)
        if head:
            place = head.group(1)
            continue
        if line.startswith("  "):
            found = CLASS.match(line)
            if found:
                current = classes.setdefault(found.group(1), Packed(found.group(1)))
                section = ""
                continue
            found = SUPERCLASS.match(line)
            if found and current:
                current.parents.append(found.group(1))
                references.append((current.place(), "class", found.group(1), None, 0))
                continue
            found = SECTION.match(line)
            if found:
                section = found.group(1)
                continue
            if current and section == "Interfaces":
                found = INTERFACE.match(line)
                if found:
                    current.parents.append(found.group(1))
                    references.append((current.place(), "class", found.group(1), None, 0))
                    continue
            found = NAME.match(line)
            if found:
                name = found.group(1)
                continue
            found = TYPE.match(line)
            if found and current and name is not None:
                if section.endswith("methods"):
                    current.members.add(("method", name + found.group(1)))
                elif section.endswith("fields"):
                    current.members.add(("field", name))
                name = None
                continue
            found = CAUGHT.match(line)
            if found:
                references.append((place, "class", found.group(1), None, 0))
                continue
        if "// " not in line:
            continue
        instruction = INSTRUCTION.match(line)
        bound = guards.get((place, int(instruction.group(1), 16)), 0) if instruction else 0
        for owner, called, descriptor in METHOD.findall(line):
            references.append((place, "method", owner, called + descriptor, bound))
        for owner, field in FIELD.findall(line):
            references.append((place, "field", owner, field, bound))
        for owner in NAMED.findall(line):
            references.append((place, "class", owner, None, bound))
    return classes, references


OWN_CODE = object()


def level_of(table, classes, owner, kind, name, seen=None):
    """From which API level Android has the member that a reference through OWNER reaches:
    a number; None when Android never had it or it cannot be told; OWN_CODE when the
    member is defined by a class packed in the APK."""
    seen = set() if seen is None else seen
    if owner in seen:
        return None
    seen.add(owner)
    packed = classes.get(owner)
    if packed is None:
        return since(table, owner, kind, name) if PLATFORM.match(owner) else None
    if (kind, name) in packed.members:
        return OWN_CODE
    for parent in packed.parents:
        found = level_of(table, classes, parent, kind, name, seen)
        if found is not None:
            return found
    return None


def missing_references(table, classes, references, minimum, everything=False):
    """{(owner, name, why): {places}} for what an Android of API `minimum` does not have."""
    missing = collections.defaultdict(set)
    for place, kind, owner, name, guarded_minimum in references:
        if not everything and not place.startswith(OWN):
            continue
        of_android = PLATFORM.match(owner) is not None
        if kind == "class":
            if not of_android or owner in classes:
                continue
            level = table[owner][0] if owner in table else None
        else:
            level = level_of(table, classes, owner, kind, name)
            if level is OWN_CODE:
                continue
            # What a class of the app or of a library leaves undefined and Android does
            # not know either is not Android's: nothing to say of it.
            if level is None and (not of_android or owner in BUILDERS or owner in classes):
                continue
        if level is None:
            missing[(owner, name or "(the class)", "never in Android")].add(place)
        elif level > max(minimum, guarded_minimum):
            missing[(owner, name or "(the class)", f"from API {level}")].add(place)
    return missing


def main():
    arguments = [word for word in sys.argv[1:] if word != "--all"]
    everything = "--all" in sys.argv[1:]
    if not arguments:
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    apk = arguments[0]
    minimum = int(arguments[1]) if len(arguments) > 1 else 30
    sdk = os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        print("Set ANDROID_SDK_ROOT", file=sys.stderr)
        sys.exit(2)
    if not os.path.isfile(apk):
        print(f"No APK at {apk}", file=sys.stderr)
        sys.exit(2)
    table_path, dexdump = tools(sdk, os.environ, os.name == "nt")
    table = read_table(table_path)
    dump = subprocess.run([dexdump, "-d", apk], capture_output=True, text=True, errors="replace")
    if dump.returncode != 0:
        print(f"dexdump could not read {apk}: {dump.stderr.strip()}", file=sys.stderr)
        sys.exit(2)
    classes, references = read_dump(dump.stdout.splitlines())
    own = [name for name in classes if name.replace("/", ".").startswith(OWN)]
    if not own:
        # An APK without the app's code would pass with nothing looked up.
        print(f"No class of {OWN} in {apk}: nothing was checked", file=sys.stderr)
        sys.exit(2)
    missing = missing_references(table, classes, references, minimum, everything)

    for (owner, name, why), places in sorted(missing.items()):
        print(f"{owner}.{name}  [{why}]")
        for where in sorted(places):
            print(f"    in {where}")
    print(f"{len(missing)} references that an Android of API {minimum} does not have"
          f" ({len(own)} classes of {OWN} read, {len(classes)} classes in the APK)")
    sys.exit(1 if missing else 0)


if __name__ == "__main__":
    main()
