import subprocess
import tempfile
import unittest
from pathlib import Path

from check_dco import check_range, valid_signoffs


class SignoffParsingTest(unittest.TestCase):
    def test_matching_author_signoff_is_valid(self):
        message = "Fix test\n\nSigned-off-by: A Contributor <Contributor@Example.com>\n"
        self.assertEqual(valid_signoffs(message, "contributor@example.com"), ["Contributor@Example.com"])

    def test_signoff_must_match_commit_author(self):
        message = "Fix test\n\nSigned-off-by: Someone Else <other@example.com>\n"
        self.assertEqual(valid_signoffs(message, "contributor@example.com"), [])

    def test_malformed_and_missing_signoffs_are_rejected(self):
        for message in ("Fix test\n", "Fix test\n\nSigned-off-by: no-email\n"):
            with self.subTest(message=message):
                self.assertEqual(valid_signoffs(message, "contributor@example.com"), [])

    def test_signoff_quoted_in_body_is_not_a_trailer(self):
        message = (
            "Fix test\n\n"
            "Example quoted from an earlier message:\n"
            "Signed-off-by: A Contributor <contributor@example.com>\n\n"
            "This text follows the quoted example and is not a trailer block.\n"
        )
        self.assertEqual(valid_signoffs(message, "contributor@example.com"), [])

    def test_lowercase_trailer_is_accepted(self):
        message = "Fix test\n\nsigned-off-by: A Contributor <a@example.com>\n"
        self.assertEqual(valid_signoffs(message, "a@example.com"), ["a@example.com"])


class RangeCheckTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.repo = self.temp.name
        self.git("init", "-q")
        self.git("config", "user.name", "Test Contributor")
        self.git("config", "user.email", "contributor@example.com")
        self.git("commit", "--allow-empty", "-m", "base")
        self.base = self.git("rev-parse", "HEAD").stdout.strip()

    def tearDown(self):
        self.temp.cleanup()

    def git(self, *args):
        return subprocess.run(
            ["git", *args], cwd=self.repo, check=True, text=True, capture_output=True
        )

    def test_unsigned_commit_fails(self):
        self.git("commit", "--allow-empty", "-m", "unsigned change")
        checked, failures = check_range(f"{self.base}..HEAD", cwd=self.repo)
        self.assertEqual(checked, 1)
        self.assertEqual(len(failures), 1)
        self.assertEqual(failures[0][1], "unsigned change")

    def test_signed_commit_passes(self):
        self.git("commit", "--allow-empty", "-s", "-m", "signed change")
        checked, failures = check_range(f"{self.base}..HEAD", cwd=self.repo)
        self.assertEqual(checked, 1)
        self.assertEqual(failures, [])

    def test_range_with_no_non_merge_commits_passes(self):
        checked, failures = check_range(f"{self.base}..HEAD", cwd=self.repo)
        self.assertEqual(checked, 0)
        self.assertEqual(failures, [])


if __name__ == "__main__":
    unittest.main()
