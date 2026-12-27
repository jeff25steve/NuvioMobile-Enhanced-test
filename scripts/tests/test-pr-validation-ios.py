"""Keep IPA builds opt-in while preserving the manual release paths."""
import pathlib
import re
import unittest

WORKFLOWS = pathlib.Path(__file__).resolve().parents[2] / ".github/workflows"


class ManualIosTests(unittest.TestCase):
    def test_ipa_jobs_are_manual(self):
        builders = set()
        for path in WORKFLOWS.glob("*.y*ml"):
            workflow = path.read_text()
            if "build-ios-ipa.sh" not in workflow and "xcodebuild" not in workflow:
                continue
            builders.add(path.name)
            with self.subTest(path=path):
                triggers = re.search(r"(?m)^on:\n((?:[ \t].*\n|\n)+)", workflow)
                self.assertIsNotNone(triggers)
                self.assertEqual(["workflow_dispatch"], re.findall(r"(?m)^  ([\w-]+):", triggers[1]))
        self.assertTrue({"ios-test-build.yml", "mobile-release.yml"} <= builders)


if __name__ == "__main__":
    unittest.main()
