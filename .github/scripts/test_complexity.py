#!/usr/bin/env python3
"""Tests for complexity.py (F37.6): method lookup, estimate-card listing and the backfill ranking. No git, no network.

    python3 -m unittest discover -s .github/scripts -p 'test_complexity.py'
"""
import os, pathlib, sys, tempfile, unittest

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import complexity as cx  # noqa: E402
from test_diff_coverage import RISK_XML  # noqa: E402


class ComplexityTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        path = os.path.join(self.tmp.name, "c.xml")
        open(path, "w").write(RISK_XML)
        self.m = cx.parse_methods(path)

    def tearDown(self):
        self.tmp.cleanup()

    def test_parse_methods_reads_complexity_and_lines(self):
        self.assertEqual(self.m["com/y/Foo.java"], [(10, "Foo.simple", 2, 1, 1), (30, "Foo.big", 20, 8, 2)])

    def test_method_at_uses_nearest_preceding_start(self):
        self.assertEqual(cx.method_at(self.m, "com/y/Foo.java", 29)[1], "Foo.simple")
        self.assertEqual(cx.method_at(self.m, "com/y/Foo.java", 35)[1], "Foo.big")
        self.assertIsNone(cx.method_at(self.m, "com/y/Foo.java", 5))
        self.assertIsNone(cx.method_at(self.m, "com/y/Other.java", 35))

    def test_touched_by_file_lists_highest_complexity_first_and_flags_complex(self):
        rows = cx.touched(self.m, files=["m/src/main/java/com/y/Foo.java"])
        self.assertEqual([r[2] for r in rows], [20, 2])
        self.assertIn("1 above complexity 15: raise the unit count and plan Opus", cx.touched_markdown(rows))
        self.assertEqual(len(cx.touched(self.m, files=["Foo.java"])), 2)
        self.assertEqual(cx.touched(self.m, files=["Nope.java"]), [])

    def test_touched_by_changed_lines_lists_only_those_methods(self):
        rows = cx.touched(self.m, changed={"com/y/Foo.java": {11}})
        self.assertEqual(rows, [("com/y/Foo.java", "Foo.simple", 2)])
        self.assertNotIn("Opus", cx.touched_markdown(rows))

    def test_rank_multiplies_complexity_changes_and_missing_share(self):
        rows = cx.rank(self.m, {"com/y/Foo.java": 4})
        self.assertEqual([r[2] for r in rows], ["Foo.big", "Foo.simple"])
        self.assertAlmostEqual(rows[0][0], 20 * 4 * 2 / 10)      # complexity 20, 4 commits, 2 of 10 lines missed
        self.assertAlmostEqual(rows[1][0], 2 * 4 * 1 / 2)

    def test_rank_skips_files_git_has_not_seen_change_and_fully_covered_or_trivial_methods(self):
        self.assertEqual(cx.rank(self.m, {}), [])
        self.m["com/y/Foo.java"].append((50, "Foo.getter", 1, 0, 1))        # complexity 1: not worth backfilling
        self.m["com/y/Foo.java"].append((60, "Foo.done", 9, 5, 0))          # fully covered
        self.assertEqual({r[2] for r in cx.rank(self.m, {"com/y/Foo.java": 1})}, {"Foo.big", "Foo.simple"})

    def test_change_counts_counts_commits_per_main_java_file(self):
        log = "@@\nm/src/main/java/com/y/Foo.java\nm/src/test/java/com/y/FooTest.java\n@@\nm/src/main/java/com/y/Foo.java\n"
        self.assertEqual(cx.change_counts("1 year ago", lambda *a: log), {"com/y/Foo.java": 2})


if __name__ == "__main__":
    unittest.main()
