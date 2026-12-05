import pathlib
import re
import unittest
import xml.etree.ElementTree as ET
from html.parser import HTMLParser
from urllib.parse import unquote, urlsplit


ROOT = pathlib.Path(__file__).resolve().parents[1]
FENCED_BLOCK = re.compile(r"^(`{3,}|~{3,})([^\n]*)\n(.*?)^\1[ \t]*$",
                         re.MULTILINE | re.DOTALL)
BRAND_IMAGES = {
    "docs/img/mooncast-wordmark.svg": r"\bmooncast\b",
}
MUSIC_SCREEN = "docs/img/musique-en-1920.webp"
MUSIC_PHOTO = ("https://commons.wikimedia.org/wiki/"
               "File:Milky_Way_over_Spatter_Cones_(36257762063).jpg")


class ReadmeLinks(HTMLParser):
    def __init__(self, text):
        super().__init__()
        self.targets = []
        self.anchors = []
        self.images = []
        self.feed(text)
        for image, label, target in re.findall(r"(!?)\[([^\]]*)\]\(([^\s)]+)\)", text):
            self.targets.append(target)
            if image:
                self.images.append({"src": target, "alt": label})

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if "id" in attrs:
            self.anchors.append(attrs["id"])
        if tag == "a" and "href" in attrs:
            self.targets.append(attrs["href"])
        if tag == "img":
            self.images.append(attrs)
            self.targets.append(attrs.get("src", ""))


def document_anchors(text):
    content = FENCED_BLOCK.sub("", text)
    anchors = set(ReadmeLinks(content).anchors)
    headings = set()
    for heading in re.findall(r"^#{1,6}[ \t]+(.+)$", content, re.MULTILINE):
        slug = re.sub(r"[^\w -]", "", heading.lower()).strip().replace(" ", "-")
        anchor = slug
        suffix = 1
        while anchor in headings:
            anchor = f"{slug}-{suffix}"
            suffix += 1
        headings.add(anchor)
    return anchors | headings


class PublicReadmeTest(unittest.TestCase):
    def test_brand_uses_an_accessible_local_svg(self):
        links = ReadmeLinks((ROOT / "README.md").read_text(encoding="utf-8"))
        for source, alt_pattern in BRAND_IMAGES.items():
            with self.subTest(source=source):
                images = [image for image in links.images if image.get("src") == source]
                self.assertEqual(1, len(images), "Show each local logo once")
                self.assertRegex((images[0].get("alt") or "").lower(), alt_pattern)
                path = ROOT / source
                self.assertTrue(path.is_file(), f"Missing logo: {source}")
                svg = ET.parse(path).getroot()
                self.assertEqual("{http://www.w3.org/2000/svg}svg", svg.tag)
                _, _, view_width, view_height = map(float, svg.attrib["viewBox"].split())
                self.assertGreater(view_width, 0)
                self.assertGreater(view_height, 0)
                if "width" in svg.attrib or "height" in svg.attrib:
                    ratio = float(svg.attrib["width"]) / float(svg.attrib["height"])
                    self.assertAlmostEqual(view_width / view_height, ratio, places=2)
                self.assertEqual("xMidYMid meet", svg.get("preserveAspectRatio", "xMidYMid meet"))

    def test_readme_shows_one_music_capture_with_the_photo_credit(self):
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        links = ReadmeLinks(readme)
        local_images = {}
        for image in links.images:
            source = image.get("src") or ""
            parsed = urlsplit(source)
            if not (parsed.scheme or parsed.netloc):
                local_images.setdefault(source, []).append(image)
        self.assertCountEqual(local_images, [*BRAND_IMAGES, MUSIC_SCREEN])
        self.assertEqual(1, len(local_images[MUSIC_SCREEN]))
        alt = local_images[MUSIC_SCREEN][0].get("alt") or ""
        self.assertRegex(alt.lower(), r"\bfull.screen\b.*\bmusic\b")
        self.assertIn(MUSIC_PHOTO, links.targets)
        self.assertIn("by NPS / Jacob W. Frank (public domain).", readme)

    def test_menu_anchors_and_local_links_resolve(self):
        readme_path = ROOT / "README.md"
        readme = readme_path.read_text(encoding="utf-8")
        links = ReadmeLinks(readme)
        for section in ("features", "get-started", "privacy", "build",
                        "verification", "modules", "documentation", "license"):
            self.assertIn(f"#{section}", links.targets)
        self.assertEqual(len(links.anchors), len(set(links.anchors)), "Duplicate HTML anchors")
        for target in links.targets:
            with self.subTest(target=target):
                self.assertTrue(target, "Empty link or image source")
                parsed = urlsplit(target)
                if parsed.scheme or parsed.netloc:
                    continue
                path = ROOT / unquote(parsed.path) if parsed.path else readme_path
                self.assertTrue(path.exists(), f"Missing local target: {target}")
                if parsed.fragment:
                    self.assertTrue(path.is_file(), f"Missing document for anchor: {target}")
                    anchors = (links.anchors if path == readme_path
                               else document_anchors(path.read_text(encoding="utf-8")))
                    self.assertIn(unquote(parsed.fragment), anchors, f"Missing anchor: {target}")

    def test_build_and_license_contract_is_complete(self):
        readme = (ROOT / "README.md").read_text(encoding="utf-8")

        for required in (
            "JDK 17 through 24",
            "Gradle 8.14.3 does not support running on JDK 25 or later",
            "Python 3",
            "Android SDK Platform 35",
            ":app:lintDebug :app:lintRelease",
            "Copyright (C) 2026 Sidney Sissaoui",
            "either version 3 of the License, or (at your option) any later version",
            "GPL-3.0-or-later",
            "[LICENSE](LICENSE)",
            "THIRD_PARTY_NOTICES",
            "app/src/main/assets/licenses/",
        ):
            self.assertIn(required, readme)

        self.assertNotIn("JDK 17 or newer", readme)

        # MoonCast is offered under one licence only.
        for other_licence in ("LICENSE-APACHE", "LICENSE-MIT", "MIT License"):
            self.assertNotIn(other_licence, readme)

        commands = [line.strip()
                    for _, language, block in FENCED_BLOCK.findall(readme)
                    if language.strip() == "sh"
                    for line in block.splitlines()]
        for command in (
            "python3 -m unittest discover -s bench -p 'test_*.py' -v",
            "./gradlew :core:test :harness:test :app:assembleDebug :app:testDebugUnitTest",
            "./gradlew :app:lintDebug :app:lintRelease :app:assembleRelease :app:bundleRelease",
        ):
            self.assertIn(command, commands)

    def test_readme_counts_the_photos_under_the_unsplash_license(self):
        credits = ROOT / "app/src/main/assets/licenses"
        unsplash_photos = []
        for credit in sorted(credits.glob("*-CREDIT*.txt")):
            text = credit.read_text(encoding="utf-8")
            if re.search(r"^Licence: Unsplash License\b", text, re.MULTILINE):
                unsplash_photos.extend(re.findall(
                    r"^assets/landscapes/[^\s]+$", text, re.MULTILINE))
        self.assertEqual(len(unsplash_photos), len(set(unsplash_photos)))
        words = ("Zero", "One", "Two", "Three", "Four")
        self.assertLess(len(unsplash_photos), len(words))
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        self.assertIn(f"{words[len(unsplash_photos)]} of the landscape photos are under "
                      "the Unsplash License", readme)

    def test_public_claims_are_bounded(self):
        readme = (ROOT / "README.md").read_text(encoding="utf-8")

        self.assertIn("TV may contact the media server", readme)
        self.assertNotIn("sends nothing to us", readme)
        # The README makes no claim on the origin of the code.
        for unverified in (
            "without any third-party AirPlay " + "code",
            "developed " + "independently",
            "is copied or " + "included",
        ):
            self.assertNotIn(unverified, readme)

    def test_media_limits_match_permissions_and_drm(self):
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        music = re.search(r"^\| 🎵 Music \| (.+) \|$", readme, re.MULTILINE)
        self.assertIsNotNone(music, "The features table describes the music view")
        self.assertIn("optional", music[1])
        self.assertIn("Display over other apps", music[1])
        self.assertIn("DRM-protected video is unsupported.", readme)


class PublicAgentGuideTest(unittest.TestCase):
    def test_guide_contains_only_durable_public_rules(self):
        guide = (ROOT / "AGENTS.md").read_text(encoding="utf-8")

        self.assertIn("JDK 17 through 24", guide)
        self.assertNotIn("JDK 17 or newer", guide)

        for required in (
            "Android SDK Platform 35",
            ":app:lintDebug :app:lintRelease",
            "dependency locks and verification metadata",
            "must not write to real televisions",
        ):
            self.assertIn(required, guide)

        for private_context in (
            "owner" + "'s choice",
            "proprietor",
            "proto" + "type",
            "notes" + "/",
            "black" + " box",
            "15 November 2026",
        ):
            self.assertNotIn(private_context, guide)


if __name__ == "__main__":
    unittest.main()
