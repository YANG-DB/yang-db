#!/usr/bin/env python3
"""Tests for release_coverage.py (coverage ratchet, F37.3). No network.

    python3 -m unittest discover -s .github/scripts -p 'test_release_coverage.py'
"""
import json, pathlib, sys, tempfile, unittest

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import release_coverage as rc  # noqa: E402

H = {"releases": {"0.14.0": {"line": 55.0, "source": "x"}, "0.15.0": {"line": 57.7, "source": "y"}}}


class RatchetTest(unittest.TestCase):
    def test_baseline_is_the_highest(self):
        self.assertEqual(rc.baseline(H), 57.7)
        self.assertIsNone(rc.baseline({"releases": {}}))
        self.assertIsNone(rc.baseline({"releases": {"0.1.0": {"line": None, "source": "n"}}}))

    def test_record_raises_and_keeps_old(self):
        out = rc.record(H, "0.16.0", 58.2, "run 1")
        self.assertEqual(out["releases"]["0.16.0"]["line"], 58.2)
        self.assertEqual(out["releases"]["0.15.0"]["line"], 57.7)
        self.assertNotIn("0.16.0", H["releases"])  # input untouched

    def test_record_lower_refused_but_noise_allowed(self):
        with self.assertRaises(ValueError):
            rc.record(H, "0.16.0", 57.5, "run")
        rc.record(H, "0.16.0", 57.65, "run")  # within the 0.1 noise the PR gate allows

    def test_record_not_measured_never_lowers(self):
        out = rc.record(H, "0.16.0", None, "not measured")
        self.assertEqual(rc.baseline(out), 57.7)

    def test_record_bad_version(self):
        with self.assertRaises(ValueError):
            rc.record(H, "v0.16", 60, "run")

    def test_problems(self):
        self.assertEqual(rc.problems(H), [])
        low = {"releases": {"0.1.0": {"line": 60.0, "source": "a"}, "0.2.0": {"line": 50.0, "source": "b"}}}
        self.assertIn("never lowered", rc.problems(low)[0])
        self.assertTrue(rc.problems({"releases": {"0.1.0": {"line": None}}}))      # not measured without a source
        self.assertTrue(rc.problems({"releases": {"0.1.0": {"line": 120, "source": "a"}}}))
        self.assertTrue(rc.problems({"releases": {"x": {"line": 1, "source": "a"}}}))

    def test_problems_orders_versions_numerically(self):
        h = {"releases": {"0.9.0": {"line": 40.0, "source": "a"}, "0.10.0": {"line": 41.0, "source": "b"}}}
        self.assertEqual(rc.problems(h), [])

    def test_note_with_and_without_previous(self):
        self.assertEqual(rc.note(H, "0.15.0"),
                         "- Coverage: 57.7% of lines, measured by JaCoCo in CI on the release commit "
                         "(+2.7 points against 0.14.0's 55.0%).")
        self.assertNotIn("points", rc.note(H, "0.14.0"))
        self.assertEqual(rc.note(rc.record(H, "0.16.0", None, "n"), "0.16.0"),
                         "- Coverage: not measured for this release.")
        with self.assertRaises(ValueError):
            rc.note(H, "0.99.0")

    def test_committed_history_is_valid(self):
        self.assertEqual(rc.problems(rc.load()), [])


class CliTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.hist = str(pathlib.Path(self.tmp.name) / "h.json")
        self.cov = str(pathlib.Path(self.tmp.name) / "coverage.json")
        json.dump(H, open(self.hist, "w"))

    def tearDown(self):
        self.tmp.cleanup()

    def test_record_from_coverage_json_writes_file(self):
        json.dump({"line": 59.0}, open(self.cov, "w"))
        self.assertEqual(rc.main(["record", "0.16.0", "--coverage", self.cov, "--history", self.hist]), 0)
        self.assertEqual(json.load(open(self.hist))["releases"]["0.16.0"]["line"], 59.0)
        self.assertEqual(rc.main(["--check", "--history", self.hist]), 0)

    def test_record_lower_fails_and_leaves_file(self):
        json.dump({"line": 50.0}, open(self.cov, "w"))
        self.assertEqual(rc.main(["record", "0.16.0", "--coverage", self.cov, "--history", self.hist]), 1)
        self.assertNotIn("0.16.0", json.load(open(self.hist))["releases"])

    def test_not_measured_and_note(self):
        self.assertEqual(rc.main(["record", "0.16.0", "--not-measured", "--history", self.hist]), 0)
        self.assertIsNone(json.load(open(self.hist))["releases"]["0.16.0"]["line"])
        self.assertEqual(rc.main(["note", "0.16.0", "--history", self.hist]), 0)

    def test_check_fails_on_a_lowered_history(self):
        json.dump({"releases": {"0.1.0": {"line": 60.0, "source": "a"}, "0.2.0": {"line": 40.0, "source": "b"}}},
                  open(self.hist, "w"))
        self.assertEqual(rc.main(["--check", "--history", self.hist]), 1)


class FindCoverageJsonTest(unittest.TestCase):
    def _put(self, root, *parts):
        f = pathlib.Path(root, *parts)
        f.parent.mkdir(parents=True, exist_ok=True)
        f.write_text('{"line": 64.6}')
        return f

    def test_flat_layout_of_download_by_name(self):
        with tempfile.TemporaryDirectory() as d:
            f = self._put(d, "coverage.json")
            self.assertEqual(rc.find_coverage_json(d), f)

    def test_nested_layout_when_a_pattern_is_given(self):
        with tempfile.TemporaryDirectory() as d:
            f = self._put(d, "coverage", "coverage.json")
            self._put(d, "coverage", "html", "coverage.json")  # a nested report file is not the one
            self.assertEqual(rc.find_coverage_json(d), f)

    def test_missing_file_is_a_clear_error(self):
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaises(FileNotFoundError):
                rc.find_coverage_json(d)


if __name__ == "__main__":
    unittest.main()
