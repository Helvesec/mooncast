"""Compiled-resource checks with ZIP fixtures, without an Android SDK or device."""
import importlib.util
import pathlib
import subprocess
import sys
import tempfile
import unittest
import zipfile


ROOT = pathlib.Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "bench" / "compiled-resources.py"
SPEC = importlib.util.spec_from_file_location("compiled_resources", SCRIPT)
CHECK = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(CHECK)


class CompiledResourcesTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.apk = pathlib.Path(temporary.name) / "app.apk"

    def pack(self, entries=None, compression=zipfile.ZIP_STORED):
        data = {"AndroidManifest.xml": b"manifest", "resources.arsc": b"table",
                "res/a.xml": b"vector"}
        data.update(entries or {})
        with zipfile.ZipFile(self.apk, "w", compression=compression) as apk:
            for name, value in data.items():
                apk.writestr(name, value)

    def run_cli(self, *arguments):
        return subprocess.run([sys.executable, str(SCRIPT), *map(str, arguments)],
                              capture_output=True, text=True, check=False)

    def test_clean_resources_pass_even_when_other_files_name_the_marker(self):
        self.pack({"assets/help.txt": b"STRING_TOO_LARGE", "classes.dex": b"STRING_TOO_LARGE"})
        self.assertEqual((3, []), CHECK.check_apk(self.apk))
        result = self.run_cli(self.apk)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("3 compiled resource entries; 0 replacements", result.stdout)

    def test_both_string_pool_encodings_fail_in_every_resource_kind(self):
        for name in ("resources.arsc", "AndroidManifest.xml", "res/eo.xml",
                     "res/drawable/logo.xml"):
            for encoding in ("utf-8", "utf-16le"):
                for compression in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED):
                    with self.subTest(name=name, encoding=encoding, compression=compression):
                        self.pack({name: b"\x01\x00" + "STRING_TOO_LARGE".encode(encoding)
                                   + b"\0\0"}, compression)
                        _, found = CHECK.check_apk(self.apk)
                        self.assertIn((name, encoding), found)
                        result = self.run_cli(self.apk)
                        self.assertEqual(1, result.returncode, result.stderr)
                        self.assertIn(name + ": STRING_TOO_LARGE", result.stdout)

    def test_all_entries_are_checked_after_a_clean_one(self):
        self.pack({"res/z.xml": b"STRING_TOO_LARGE", "resources.arsc": b"STRING_TOO_LARGE"})
        self.assertEqual((4, [("resources.arsc", "utf-8"), ("res/z.xml", "utf-8")]),
                         CHECK.check_apk(self.apk))

    def test_missing_apk_is_not_a_pass(self):
        self.assertEqual(2, self.run_cli(self.apk).returncode)

    def test_invalid_zip_is_not_a_pass(self):
        self.apk.write_bytes(b"not an APK")
        self.assertEqual(2, self.run_cli(self.apk).returncode)

    def test_missing_resource_table_or_manifest_is_not_a_pass(self):
        for missing in ("resources.arsc", "AndroidManifest.xml"):
            with self.subTest(missing=missing):
                with zipfile.ZipFile(self.apk, "w") as apk:
                    for name in ("resources.arsc", "AndroidManifest.xml"):
                        if name != missing:
                            apk.writestr(name, b"resource")
                self.assertEqual(2, self.run_cli(self.apk).returncode)

    def test_usage_error_is_not_a_pass(self):
        self.assertEqual(2, self.run_cli().returncode)

    def test_the_app_unit_tests_require_the_check_of_the_built_apk(self):
        build = (ROOT / "app" / "build.gradle").read_text(encoding="utf-8")
        start = build.index("tasks.register('checkDebugCompiledResources', Exec)")
        end = build.index("tasks.matching", start)
        task = build[start:end]
        for line in ("dependsOn 'assembleDebug'", "rootProject.file('bench/compiled-resources.py')",
                     "outputs/apk/debug/app-debug.apk", "inputs.files(script, apk)",
                     "commandLine 'python3', script.absolutePath, apk.absolutePath",
                     "executionResult.get().exitValue != 0", "throw new GradleException"):
            self.assertIn(line, task)
        self.assertIn("it.name == 'testDebugUnitTest'", build[end:])
        self.assertIn("dependsOn checkDebugCompiledResources", build[end:])


if __name__ == "__main__":
    unittest.main()
