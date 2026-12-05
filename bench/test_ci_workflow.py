import pathlib
import re
import unittest


ROOT = pathlib.Path(__file__).resolve().parents[1]
WORKFLOW = ROOT / ".github" / "workflows" / "ci.yml"


class CiWorkflowTest(unittest.TestCase):
    def test_ci_uses_only_pinned_hosted_actions(self):
        text = WORKFLOW.read_text(encoding="utf-8")
        self.assertNotIn("self-hosted", text)
        uses = re.findall(r"^\s*uses:\s*([^\s#]+)", text, re.MULTILINE)
        self.assertGreaterEqual(len(uses), 4)
        for action in uses:
            self.assertRegex(action, r"^[^@\s]+@[0-9a-f]{40}$")

    def test_ci_has_read_only_permissions_and_no_credentials(self):
        text = WORKFLOW.read_text(encoding="utf-8")
        self.assertIn("permissions:\n  contents: read", text)
        self.assertIn("persist-credentials: false", text)
        self.assertNotIn("secrets.", text)

    def test_gradle_uses_the_open_source_cache_provider(self):
        text = WORKFLOW.read_text(encoding="utf-8")
        steps = re.split(r"(?m)^      - ", text)
        gradle_steps = [step for step in steps if re.search(
            r"(?m)^        uses: gradle/actions/setup-gradle@", step)]
        self.assertTrue(gradle_steps)
        for step in gradle_steps:
            self.assertRegex(step, r"(?m)^        with:\n")
            self.assertRegex(step, r"(?m)^          cache-provider: basic$")

    def test_ci_runs_the_publication_gate(self):
        text = WORKFLOW.read_text(encoding="utf-8")
        self.assertIn("pull_request:", text)
        self.assertIn("branches: [main]", text)
        for task in (
            ":core:test",
            ":harness:test",
            ":app:assembleDebug",
            ":app:testDebugUnitTest",
            ":app:lintDebug",
            ":app:lintRelease",
            ":app:assembleRelease",
            ":app:bundleRelease",
        ):
            self.assertIn(task, text)
        self.assertNotIn("--write-locks", text)
        self.assertNotIn("--write-verification-metadata", text)


if __name__ == "__main__":
    unittest.main()
