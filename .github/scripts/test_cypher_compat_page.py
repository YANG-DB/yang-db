#!/usr/bin/env python3
"""Tests for cypher_compat_page.py.

    python3 -m unittest discover -s .github/scripts -p 'test_cypher_compat_page.py'
"""
import pathlib, re, sys, unittest

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import cypher_compat_page as cp  # noqa: E402
import cypher_coverage as cc  # noqa: E402

ROWS = [
    {"id": "a", "feature": "MATCH <x>", "group": "clause", "status": "supported", "evidence": "test:ATest", "note": "Q35 only"},
    {"id": "b", "feature": "UNWIND", "group": "clause", "status": "refused", "evidence": "none", "note": ""},
    {"id": "c", "feature": "abs()", "group": "function", "status": "wrong", "evidence": "issue:Q9", "note": "F2.2"},
]
FILES = ["m/src/ATest.java"]


class CompatPageTest(unittest.TestCase):
    def test_renders_each_row_with_status_and_linked_test(self):
        page = cp.render(ROWS, FILES)
        self.assertIn("MATCH &lt;x&gt;", page)
        self.assertIn('class="st supported"', page)
        self.assertIn('class="st refused"', page)
        self.assertIn('class="st wrong"', page)
        self.assertIn(cp.GH + "m/src/ATest.java", page)
        self.assertIn("none yet", page)

    def test_notes_link_roadmap_and_issue_items(self):
        page = cp.render(ROWS, FILES)
        self.assertIn('ROADMAP.md">F2.2</a>', page)
        self.assertIn('KNOWN_ISSUES.md">Q35</a>', page)

    def test_page_has_no_percentages_or_ratios(self):
        page = cp.render(ROWS, FILES)
        text = re.sub(r"<style>.*?</style>|<[^>]+>", " ", page, flags=re.S)
        self.assertNotRegex(text, r"\d+\s*%|\d+\s*/\s*\d+")

    def test_committed_page_matches_the_yml(self):
        rows = cc.parse(open(cc.YML).read())
        page = cp.render(rows, cc.java_files(cc.ROOT))
        self.assertEqual(open(cp.OUT).read(), page, "run cypher_compat_page.py --write")


if __name__ == "__main__":
    unittest.main()
