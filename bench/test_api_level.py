#!/usr/bin/env python3
"""Tests of api-level.py: python3 bench/test_api_level.py

Each test gives the check a few lines as dexdump prints them and a table as the SDK's
api-versions.xml gives it, and looks at what the check says an Android 11 lacks. No SDK
and no APK are needed.
"""
import importlib.util
import os
import shutil
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("api_level", os.path.join(HERE, "api-level.py"))
api_level = importlib.util.module_from_spec(spec)
spec.loader.exec_module(api_level)

# class: (since, {(kind, name): since}, parents), as read_table gives it.
TABLE = {
    "java/lang/Object": (1, {("method", "toString()Ljava/lang/String;"): 1}, []),
    "java/io/InputStream": (1, {("method", "read()I"): 1,
                                ("method", "readNBytes(I)[B"): 33,
                                ("method", "readAllBytes()[B"): 33}, ["java/lang/Object"]),
    "java/io/FilterInputStream": (1, {}, ["java/io/InputStream"]),
    "java/io/BufferedInputStream": (1, {("field", "buf"): 1}, ["java/io/FilterInputStream"]),
    "java/io/ByteArrayOutputStream": (
        1, {("method", "toString(Ljava/nio/charset/Charset;)Ljava/lang/String;"): 33},
        ["java/lang/Object"]),
    "java/lang/Record": (34, {}, ["java/lang/Object"]),
    "java/lang/Runnable": (1, {("method", "run()V"): 1}, []),
    "java/util/HexFormat": (34, {("method", "of()Ljava/util/HexFormat;"): 34}, ["java/lang/Object"]),
    "java/io/UncheckedIOException": (24, {}, ["java/lang/Object"]),
    "java/lang/invoke/VarHandle": (33, {}, ["java/lang/Object"]),
}


def packed(name, superclass="java/lang/Object", interfaces=(), methods=(), code=()):
    """The lines dexdump prints for one class: its header, the methods it defines (each
    "name(signature)"), and `code`, the instructions of one method named "work"."""
    lines = ["Class #0            -",
             "  Class descriptor  : 'L%s;'" % name,
             "  Access flags      : 0x0011 (PUBLIC FINAL)",
             "  Superclass        : 'L%s;'" % superclass,
             "  Interfaces        -"]
    lines += ["    #%d              : 'L%s;'" % pair for pair in enumerate(interfaces)]
    lines += ["  Static fields     -", "  Instance fields   -", "  Direct methods    -",
              "  Virtual methods   -"]
    for number, method in enumerate(list(methods) + ["work()V"]):
        called, _, signature = method.partition("(")
        lines += ["    #%d              : (in L%s;)" % (number, name),
                  "      name          : '%s'" % called,
                  "      type          : '(%s'" % signature,
                  "      access        : 0x0001 (PUBLIC)",
                  "      code          -"]
    lines.append("0a8f84:                                        |[0a8f84] %s.work:()V"
                 % name.replace("/", "."))
    lines += ["0a8f94: 6e20 0100 1000                         |0000: " + line for line in code]
    return lines


def lacking(*classes, minimum=30, everything=False):
    lines = [line for one in classes for line in one]
    packed_classes, references = api_level.read_dump(lines)
    missing = api_level.missing_references(TABLE, packed_classes, references, minimum, everything)
    return sorted("%s.%s [%s] in %s" % (owner, name, why, ", ".join(sorted(places)))
                  for (owner, name, why), places in missing.items())


class ApiLevelTest(unittest.TestCase):
    def test_a_method_android_11_lacks_is_found(self):
        self.assertEqual(
            ["java/io/InputStream.readNBytes(I)[B [from API 33] in tv.mooncast.a.Reader.work:()V"],
            lacking(packed("tv/mooncast/a/Reader", code=[
                "invoke-virtual {v0, v1}, Ljava/io/InputStream;.readNBytes:(I)[B // method@0001"])))

    def test_a_method_android_11_has_is_not(self):
        self.assertEqual([], lacking(packed("tv/mooncast/a/Reader", code=[
            "invoke-virtual {v0}, Ljava/io/InputStream;.read:()I // method@0001"])))

    def test_a_method_named_through_a_class_of_android_that_inherits_it_is_found(self):
        self.assertEqual(
            ["java/io/BufferedInputStream.readNBytes(I)[B [from API 33]"
             " in tv.mooncast.a.Reader.work:()V"],
            lacking(packed("tv/mooncast/a/Reader", code=[
                "invoke-virtual {v0, v1}, Ljava/io/BufferedInputStream;.readNBytes:(I)[B"
                " // method@0001"])))

    def test_a_method_named_through_a_class_of_the_app_that_inherits_it_is_found(self):
        # The stream is the app's own and does not define readNBytes: the call lands on
        # InputStream's, which Android 11 does not have. The owner written in the call is
        # the app's class, and nothing of Android was looked up for it.
        stream = packed("tv/mooncast/a/CountingStream", superclass="java/io/FilterInputStream",
                        methods=["read()I"])
        caller = packed("tv/mooncast/a/Reader", code=[
            "invoke-virtual {v0, v1}, Ltv/mooncast/a/CountingStream;.readNBytes:(I)[B // method@0001",
            "invoke-virtual {v0}, Ltv/mooncast/a/CountingStream;.read:()I // method@0002"])
        self.assertEqual(
            ["tv/mooncast/a/CountingStream.readNBytes(I)[B [from API 33]"
             " in tv.mooncast.a.Reader.work:()V"],
            lacking(stream, caller))

    def test_a_method_the_app_defines_itself_is_its_own(self):
        stream = packed("tv/mooncast/a/OwnStream", superclass="java/io/InputStream",
                        methods=["readNBytes(I)[B"])
        caller = packed("tv/mooncast/a/Reader", code=[
            "invoke-virtual {v0, v1}, Ltv/mooncast/a/OwnStream;.readNBytes:(I)[B // method@0001"])
        self.assertEqual([], lacking(stream, caller))

    def test_a_method_inherited_through_two_classes_of_the_app_is_followed(self):
        base = packed("tv/mooncast/a/Base", superclass="java/io/InputStream", methods=["read()I"])
        middle = packed("tv/mooncast/a/Middle", superclass="tv/mooncast/a/Base")
        caller = packed("tv/mooncast/a/Reader", code=[
            "invoke-virtual {v0}, Ltv/mooncast/a/Middle;.readAllBytes:()[B // method@0001"])
        self.assertEqual(
            ["tv/mooncast/a/Middle.readAllBytes()[B [from API 33] in tv.mooncast.a.Reader.work:()V"],
            lacking(base, middle, caller))

    def test_a_class_android_11_lacks_is_found_where_it_is_extended(self):
        self.assertEqual(
            ["java/lang/Record.(the class) [from API 34] in tv.mooncast.a.Point"],
            lacking(packed("tv/mooncast/a/Point", superclass="java/lang/Record")))

    def test_an_interface_android_never_had_is_found(self):
        self.assertEqual(
            ["java/lang/Runnable2.(the class) [never in Android] in tv.mooncast.a.Task"],
            lacking(packed("tv/mooncast/a/Task", interfaces=["java/lang/Runnable",
                                                         "java/lang/Runnable2"])))

    def test_a_class_made_named_or_caught_is_found(self):
        code = ["new-instance v0, Ljava/util/HexFormat; // type@0001",
                "const-class v0, Ljava/lang/invoke/VarHandle; // type@0002",
                "new-array v0, v1, [Ljava/lang/Record; // type@0003"]
        lines = packed("tv/mooncast/a/Reader", code=code)
        lines += ["      catches       : 1",
                  "        0x0002 - 0x0016",
                  "          Ljava/io/UncheckedIOException; -> 0x0016"]
        self.assertEqual(
            ["java/lang/Record.(the class) [from API 34] in tv.mooncast.a.Reader.work:()V",
             "java/lang/invoke/VarHandle.(the class) [from API 33] in tv.mooncast.a.Reader.work:()V",
             "java/util/HexFormat.(the class) [from API 34] in tv.mooncast.a.Reader.work:()V"],
            lacking(lines))
        self.assertEqual(
            ["java/io/UncheckedIOException.(the class) [from API 24] in tv.mooncast.a.Reader.work:()V"],
            [line for line in lacking(lines, minimum=23) if "Unchecked" in line])

    def test_a_library_is_read_only_when_asked(self):
        library = packed("org/library/Reader", code=[
            "invoke-virtual {v0, v1}, Ljava/io/InputStream;.readNBytes:(I)[B // method@0001"])
        own = packed("tv/mooncast/a/Reader")
        self.assertEqual([], lacking(library, own))
        self.assertEqual(
            ["java/io/InputStream.readNBytes(I)[B [from API 33] in org.library.Reader.work:()V"],
            lacking(library, own, everything=True))

    def test_what_the_app_calls_of_a_library_is_not_androids(self):
        library = packed("org/library/Tool", methods=["help()V"])
        caller = packed("tv/mooncast/a/Reader", code=[
            "invoke-virtual {v0}, Lorg/library/Tool;.help:()V // method@0001",
            "invoke-virtual {v0}, Lorg/library/Tool;.gone:()V // method@0002"])
        self.assertEqual([], lacking(library, caller))


class ToolsTest(unittest.TestCase):
    """Which table and which dexdump the check reads."""

    def setUp(self):
        self.sdk = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.sdk)

    def make(self, *parts):
        path = os.path.join(self.sdk, *parts)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as out:
            out.write('<api version="3"><class name="java/lang/Object" since="1"/></api>')
        return path

    def test_the_table_and_the_dexdump_the_build_names_are_read(self):
        # A newer platform beside it is not read: its table may say what this one cannot.
        table = self.make("platforms", "android-35", "data", "api-versions.xml")
        self.make("platforms", "android-37.2", "data", "api-versions.xml")
        dexdump = self.make("build-tools", "35.0.0", "dexdump")
        self.make("build-tools", "37.0.0", "dexdump")
        environment = {"API_LEVEL_TABLE": table, "API_LEVEL_DEXDUMP": dexdump}
        self.assertEqual((table, dexdump), api_level.tools(self.sdk, environment, False))

    def test_by_hand_the_newest_of_the_sdk_is_read_with_the_dexdump_of_its_system(self):
        self.make("platforms", "android-35", "data", "api-versions.xml")
        newest = self.make("platforms", "android-36", "data", "api-versions.xml")
        self.make("build-tools", "35.0.0", "dexdump")
        windows = self.make("build-tools", "35.0.0", "dexdump.exe")
        self.assertEqual((newest, windows), api_level.tools(self.sdk, {}, True))

    def test_a_table_with_minor_releases_is_read_from_the_next_level(self):
        path = os.path.join(self.sdk, "api-versions.xml")
        with open(path, "w", encoding="utf-8") as out:
            out.write('<api version="4"><class name="android/app/Thing" since="36.1">'
                      '<method name="go()V" since="37.2"/><method name="stay()V"/>'
                      '</class></api>')
        table = api_level.read_table(path)
        self.assertEqual((37, {("method", "go()V"): 38, ("method", "stay()V"): 37}, []),
                         table["android/app/Thing"])
        self.assertEqual(36, api_level.level("36"))
        self.assertEqual(36, api_level.level("36.0"))
        self.assertEqual(36, api_level.level("36.0.0"))
        self.assertEqual(36, api_level.level(" 36.0 "))
        self.assertEqual(37, api_level.level("36.0.1"))
        self.assertEqual(37, api_level.level("36.10"))

    def test_a_named_file_that_is_missing_means_the_check_could_not_be_made(self):
        environment = {"API_LEVEL_TABLE": os.path.join(self.sdk, "none.xml"),
                       "API_LEVEL_DEXDUMP": os.path.join(self.sdk, "none")}
        with self.assertRaises(SystemExit) as ended:
            api_level.tools(self.sdk, environment, False)
        self.assertEqual(2, ended.exception.code)


if __name__ == "__main__":
    unittest.main()
