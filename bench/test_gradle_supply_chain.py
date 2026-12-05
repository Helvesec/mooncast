import pathlib
import unittest
import xml.etree.ElementTree as ET


ROOT = pathlib.Path(__file__).resolve().parents[1]


class GradleSupplyChainTest(unittest.TestCase):
    def test_every_project_locks_resolved_dependencies(self):
        build = (ROOT / "build.gradle").read_text(encoding="utf-8")
        self.assertIn("lockAllConfigurations()", build)
        for project in (ROOT / "core", ROOT / "harness", ROOT / "app"):
            lock = project / "gradle.lockfile"
            self.assertTrue(lock.is_file(), f"missing {lock.relative_to(ROOT)}")
            content = lock.read_text(encoding="utf-8")
            self.assertIn("empty=", content)

    def test_downloaded_artifacts_have_sha256_checksums(self):
        metadata = ROOT / "gradle" / "verification-metadata.xml"
        self.assertTrue(metadata.is_file())
        tree = ET.parse(metadata)
        root = tree.getroot()
        namespace = {"v": root.tag.partition("}")[0].lstrip("{")}
        components = root.findall("v:components/v:component", namespace)
        self.assertGreater(len(components), 20)
        artifacts = root.findall(
            "v:components/v:component/v:artifact", namespace)
        self.assertGreater(len(artifacts), 40)
        for artifact in artifacts:
            checksums = artifact.findall("v:sha256", namespace)
            self.assertTrue(checksums, artifact.attrib.get("name"))
            for checksum in checksums:
                value = checksum.attrib.get("value", "")
                self.assertRegex(value, r"^[0-9a-f]{64}$")

    def test_artifacts_built_per_system_have_checksums_for_every_system(self):
        # The Android Gradle Plugin downloads aapt2 for the system that builds: the
        # continuous integration runs on Linux, contributors also on macOS and Windows.
        metadata = ROOT / "gradle" / "verification-metadata.xml"
        root = ET.parse(metadata).getroot()
        namespace = {"v": root.tag.partition("}")[0].lstrip("{")}
        systems = ("linux", "osx", "windows")
        found = 0
        for component in root.findall("v:components/v:component", namespace):
            names = {artifact.attrib["name"]
                     for artifact in component.findall("v:artifact", namespace)}
            stems = {name[: -len(f"-{system}.jar")]
                     for name in names for system in systems
                     if name.endswith(f"-{system}.jar")}
            for stem in stems:
                found += 1
                for system in systems:
                    self.assertIn(f"{stem}-{system}.jar", names,
                                  f"{component.attrib['name']} has no {system} checksum")
        self.assertGreater(found, 0, "aapt2 is no longer listed: update this test")


if __name__ == "__main__":
    unittest.main()
