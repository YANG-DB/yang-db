#!/usr/bin/env python3
"""Tests for diff_coverage.py with fixture JaCoCo XML and diffs. No git, no network.

    python3 -m unittest discover -s .github/scripts -p 'test_diff_coverage.py'
"""
import os, pathlib, sys, tempfile, unittest

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import diff_coverage as dc  # noqa: E402

XML = """<?xml version="1.0"?><report name="x">
<package name="com/y"><sourcefile name="Foo.java">
<line nr="10" mi="0" ci="3"/><line nr="11" mi="2" ci="0"/><line nr="12" mi="1" ci="2" mb="1" cb="1"/>
<line nr="13" mi="0" ci="1"/></sourcefile></package>
<counter type="LINE" missed="25" covered="75"/></report>"""

P = "m/src/main/java/com/y/Foo.java"


def diff(path, hunk, old=None):
    return f"diff --git a/{old or path} b/{path}\n--- a/{old or path}\n+++ b/{path}\n{hunk}\n+x\n"


class DiffCoverageTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.xml = os.path.join(self.tmp.name, "c.xml")
        open(self.xml, "w").write(XML)

    def tearDown(self):
        self.tmp.cleanup()

    def run_(self, d, baseline=None, **kw):
        return dc.run(d, self.xml, baseline, **kw)

    def test_parse_diff_counts_added_lines(self):
        self.assertEqual(dc.parse_diff(diff(P, "@@ -5,0 +10,3 @@")), {"com/y/Foo.java": {10, 11, 12}})
        self.assertEqual(dc.parse_diff(diff(P, "@@ -5 +10 @@")), {"com/y/Foo.java": {10}})

    def test_all_covered_passes(self):
        ok, md = self.run_(diff(P, "@@ -1,0 +10,1 @@"))
        self.assertTrue(ok)
        self.assertIn("100.0% (1 of 1", md)

    def test_uncovered_line_fails_and_is_listed(self):
        ok, md = self.run_(diff(P, "@@ -1,0 +11,1 @@"))
        self.assertFalse(ok)
        self.assertIn("`com/y/Foo.java`: 11", md)

    def test_partial_branch_line_counts_as_covered(self):
        ok, _ = self.run_(diff(P, "@@ -1,0 +12,1 @@"))
        self.assertTrue(ok)

    def test_non_executable_lines_are_ignored(self):
        ok, md = self.run_(diff(P, "@@ -1,0 +1,5 @@"))      # lines 1-5 have no <line> entry
        self.assertTrue(ok)
        self.assertIn("no executable Java lines", md)

    def test_threshold_boundary(self):
        d = diff(P, "@@ -1,0 +10,4 @@")                     # 10,12,13 covered; 11 not: 75%
        self.assertFalse(self.run_(d)[0])
        self.assertTrue(self.run_(d, threshold=75)[0])

    def test_renamed_file_uses_new_path(self):
        d = diff(P, "@@ -1,0 +11,1 @@", old="m/src/main/java/com/y/Old.java")
        self.assertEqual(list(dc.parse_diff(d)), ["com/y/Foo.java"])
        self.assertFalse(self.run_(d)[0])

    def test_deleted_only_and_deleted_file_pass(self):
        self.assertTrue(self.run_("--- a/%s\n+++ b/%s\n@@ -11,2 +10,0 @@\n-a\n-b\n" % (P, P))[0])
        self.assertTrue(self.run_("--- a/%s\n+++ /dev/null\n@@ -1,3 +0,0 @@\n-a\n" % P)[0])

    def test_non_java_and_test_sources_are_ignored(self):
        self.assertEqual(dc.parse_diff(diff("docs/a.md", "@@ -1,0 +1,2 @@")), {})
        self.assertEqual(dc.parse_diff(diff("m/src/test/java/com/y/FooTest.java", "@@ -1,0 +1,2 @@")), {})
        self.assertEqual(dc.parse_diff(diff("m/src/main/resources/a.json", "@@ -1,0 +1,2 @@")), {})

    def test_new_file_missing_from_report_is_skipped(self):
        self.assertTrue(self.run_(diff("m/src/main/java/com/y/Other.java", "@@ -0,0 +1,3 @@"))[0])

    def test_total_coverage_below_baseline_fails_within_noise_passes(self):
        self.assertFalse(self.run_("", baseline=75.2)[0])
        self.assertTrue(self.run_("", baseline=75.1)[0])
        self.assertTrue(self.run_("", baseline=None)[0])

    def test_badge_percent(self):
        self.assertEqual(dc.badge_percent('{"message": "52.3%"}'), 52.3)


if __name__ == "__main__":
    unittest.main()
