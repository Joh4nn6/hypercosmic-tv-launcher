"""The translation recipe must not impose an undocumented APK byte ceiling."""
from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]
PAGE = ROOT / "docs/workflows/translation.md"
CI = ROOT / ".github/workflows/ci.yml"


class TranslationRecipeTest(unittest.TestCase):
    def test_release_ci_builds_without_a_fixed_apk_byte_limit(self):
        ci = CI.read_text(encoding="utf-8")
        self.assertIn("assembleRelease", ci)
        self.assertNotIn("589824", ci)
        self.assertNotIn("576 KB", ci)

    def test_translation_guidance_checks_build_and_memory_instead(self):
        page = PAGE.read_text(encoding="utf-8").lower()
        self.assertIn("no fixed apk byte ceiling", page)
        self.assertIn("runtime memory", page)
        self.assertNotIn("589,824 b", page)


if __name__ == "__main__":
    unittest.main()
