"""The public client and its scope stay independent of the receiver APK."""
import pathlib
import re
import unittest
import xml.etree.ElementTree as ET


ROOT = pathlib.Path(__file__).resolve().parents[1]
BENCH = ROOT / "bench/bubble-placement"
JAVA = BENCH / "src/main/java/tv/mooncast/bench/bubble"
ANDROID = "{http://schemas.android.com/apk/res/android}"


class BubblePlacementContractTest(unittest.TestCase):
    def test_client_uses_the_exact_fixed_field_wire_contract(self):
        client = (JAVA / "PlacementClient.java").read_text()
        wire = (ROOT / "app/src/main/java/tv/mooncast/receiver/bubble/"
                "BubblePlacementWire.java").read_text()
        for name in ("DESCRIPTOR", "VERSION", "VERSION_WITH_SHAPE", "SHAPE_CARD",
                     "REQUEST", "CLEAR"):
            expression = rf"\b{name}\s*=\s*([^;]+);"
            wire_value = re.search(expression, wire)
            client_value = re.search(expression, client)
            self.assertIsNotNone(wire_value, name)
            self.assertIsNotNone(client_value, name)
            self.assertEqual(wire_value.group(1), client_value.group(1), name)
        fields = ("writeInterfaceToken(DESCRIPTOR)", "writeInt(card ? VERSION_WITH_SHAPE : VERSION)",
                  "writeString(packageName)", "writeStrongBinder(activityLifetime)",
                  "for (int edge : region) data.writeInt(edge)",
                  "if (card) data.writeInt(SHAPE_CARD)", "service.transact(",
                  "reply.readException()", "reply.readInt() == 1")
        positions = [client.index(field) for field in fields]
        self.assertEqual(sorted(positions), positions)
        self.assertIn("region == null ? CLEAR : REQUEST, data, reply, 0", client)
        self.assertIn("reply.recycle();", client)
        self.assertIn("data.recycle();", client)

    def test_fixture_is_a_separate_home_app_without_a_release_variant(self):
        manifest = ET.parse(BENCH / "src/main/AndroidManifest.xml").getroot()
        self.assertEqual([], manifest.findall("uses-permission"))
        application = manifest.find("application")
        self.assertEqual([], application.findall("service"))
        activity = application.find("activity")
        self.assertEqual("true", activity.attrib[ANDROID + "exported"])
        categories = {item.attrib[ANDROID + "name"]
                      for item in activity.findall("intent-filter/category")}
        self.assertIn("android.intent.category.HOME", categories)
        self.assertIn("android.intent.category.LEANBACK_LAUNCHER", categories)
        build = (BENCH / "build.gradle").read_text()
        self.assertIn("withBuildType('release')", build)
        self.assertIn("variant.enable = false", build)
        self.assertIn("applicationId 'tv.mooncast.bench.bubble'", build)
        receiver = (ROOT / "app/build.gradle").read_text()
        self.assertNotIn("bubble-placement-bench", receiver)
        receiver_manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text()
        self.assertNotIn("tv.mooncast.bench.bubble", receiver_manifest)

    def test_lifecycle_withdraws_with_the_same_token_and_connection_is_guarded(self):
        activity = (JAVA / "PlacementActivity.java").read_text()
        self.assertEqual(1, activity.count("new Binder()"))
        self.assertIn('if (resumed) send("Resume", PREFERRED);', activity)
        pause = activity[activity.index("onPause()"):activity.index("onDestroy()")]
        self.assertIn('send("Pause: withdraw", null)', pause)
        self.assertLess(pause.index('send("Pause: withdraw", null)'),
                        pause.index("super.onPause()"))
        destroy = activity[activity.index("onDestroy()"):activity.index("private void send")]
        self.assertIn('send("Destroy: withdraw", null)', destroy)
        self.assertLess(destroy.index('send("Destroy: withdraw", null)'),
                        destroy.index("unbindService(connection)"))
        self.assertIn("activityLifetime, region", activity)
        self.assertIn("newSingleThreadExecutor()", activity)
        self.assertIn("volatile boolean resumed", activity)
        self.assertIn("region != null && !resumed && !deliberateBackground", activity)
        self.assertIn('send("Card", CARD_REGION, false, true)', activity)

    def test_documentation_does_not_promise_hostile_foreground_verification(self):
        contract = (ROOT / "docs/bubble-placement.md").read_text()
        for phrase in ("version 1", "cooperative contract", "caller's UID",
                       "does not prove visibility", "does not claim to prevent that misuse",
                       "not used to authorize callers", "activity destruction alone",
                       "No Bundle", "1024 bytes", "250 ms", "10000", "onPause",
                       "new Binder()", "same token", "never restored automatically",
                       "last", "client unbinds", "temporary System UI panels"):
            self.assertIn(phrase, contract)
        readme = (ROOT / "README.md").read_text()
        self.assertIn("docs/bubble-placement.md", readme)
        guide = (BENCH / "README.md").read_text()
        self.assertIn("Restore the exact HOME component", guide)
        self.assertIn("not a foreground security boundary", guide)
        self.assertNotIn("adb shell", guide)
        settings = (ROOT / "settings.gradle").read_text()
        module = re.search(r"project\(':([^']+)'\)\.projectDir = "
                           r"file\('bench/bubble-placement'\)", settings).group(1)
        self.assertIn(f"{module}-debug.apk", guide)

    def test_the_launcher_frame_depends_on_the_applied_area_during_playback(self):
        contract = (ROOT / "docs/bubble-placement.md").read_text()
        lifetime = contract.split("## Frame lifetime for streamed AirPlay music", 1)[1]
        lifetime = " ".join(lifetime.split("## Binder interface", 1)[0].split())
        for condition in (
            "V3 area with frame owner `1` is confirmed applied",
            "Keep the frame hidden while the request is queued",
            "withdrawn, revoked, or rounds to an empty rectangle",
            "even while the media session is active",
            "use MoonCast's frame",
        ):
            self.assertIn(condition, lifetime)


if __name__ == "__main__":
    unittest.main()
