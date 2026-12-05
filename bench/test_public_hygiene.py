import pathlib
import re
import subprocess
import unittest


ROOT = pathlib.Path(__file__).resolve().parents[1]
SKIPPED_DIRECTORIES = {
    ".git",
    ".gradle",
    ".idea",
    ".vscode",
    "__pycache__",
    "build",
}
SKIPPED_SUFFIXES = {
    ".aab",
    ".apk",
    ".caf",
    ".class",
    ".gif",
    ".h264",
    ".ico",
    ".jar",
    ".jks",
    ".jpeg",
    ".jpg",
    ".keystore",
    ".otf",
    ".p12",
    ".png",
    ".pyc",
    ".so",
    ".ttf",
    ".wav",
    ".webp",
    ".zip",
}


def public_text_files():
    listed = subprocess.run(
        ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"],
        cwd=ROOT,
        check=True,
        stdout=subprocess.PIPE,
    ).stdout
    for name in listed.split(b"\0"):
        if not name:
            continue
        relative = pathlib.Path(name.decode("utf-8"))
        path = ROOT / relative
        if not path.is_file():
            continue
        if any(part in SKIPPED_DIRECTORIES for part in relative.parts):
            continue
        if relative.parts[:2] == ("core", "equations"):
            continue
        if (
            relative.parts[:7]
            == ("core", "src", "main", "java", "tv", "mooncast", "receiver")
            and len(relative.parts) > 7
            and relative.parts[7] == "protocol"
            and path.name.startswith("OpenPhairPlay")
        ):
            continue
        if path.suffix.lower() in SKIPPED_SUFFIXES:
            continue
        try:
            yield relative, path.read_text(encoding="utf-8")
        except UnicodeDecodeError:
            continue


class PublicSourceHygieneTest(unittest.TestCase):
    def test_public_tree_has_no_private_provenance(self):
        forbidden = (
            "Moon" + "Shell",
            "Pingu" + "TV",
            "tv." + "moon" + "shell",
            "Clau" + "de",
            "Co" + "dex",
            "Gem" + "ini",
            "Chat" + "GPT",
            "AI-" + "generated",
            "Signed-" + "off-by",
            "Co-" + "Authored-By",
            "/home/" + "pingu",
            "pingudel" + "fuego",
            "Igloo" + "PC",
            "notes" + "/",
            "propositions" + ".html",
            "MESURES" + ".md",
            "design " + "record",
            "review " + "of",
            "reviews " + "of",
            "review" + ",",
            "notes of the " + "review",
            "merge of the " + "cards",
            "first " + "merge",
            "owner" + "'s choice",
            "owner" + "'s rule",
            "rule of the " + "owner",
            "study, " + "step",
            "study, " + "section",
            "proto" + "type",
            "black" + " box",
            "piece " + "ecrans",
            "accueil-" + "clip",
            "carte-" + "telecommande",
            "ecran-" + "accessibilite",
            "porte-" + "reglage",
            "scene" + " tard",
            "scenes" + " tard",
            "tard-" + "sansperm",
        )
        case_sensitive = (
            "/" + "Users" + "/",
        )
        forbidden_patterns = (
            re.compile(r"\bchoice [a-z]?\d+\b"),
            re.compile(r"\bplan, [a-z]\d+(?:\.\d+)?\b"),
        )

        failures = []
        for relative, text in public_text_files():
            normalized = text.lower()
            for marker in forbidden:
                if marker.lower() in normalized:
                    failures.append(f"{relative}: {marker}")
            for marker in case_sensitive:
                if marker in text:
                    failures.append(f"{relative}: {marker}")
            for pattern in forbidden_patterns:
                if pattern.search(normalized):
                    failures.append(f"{relative}: {pattern.pattern}")

        self.assertEqual([], failures, "\n".join(failures))

    def test_public_tree_makes_no_claim_on_the_origin_of_the_code(self):
        claims = (
            "original " + "implementation",
            "implementation is " + "original",
            "developed " + "independently",
            "written from " + "scratch",
            "wrote it from " + "scratch",
            "third-party airplay " + "code",
            "is copied or " + "included",
        )
        failures = [f"{relative}: {claim}"
                    for relative, text in public_text_files()
                    for claim in claims if claim in text.lower()]
        self.assertEqual([], failures, "\n".join(failures))


if __name__ == "__main__":
    unittest.main()
