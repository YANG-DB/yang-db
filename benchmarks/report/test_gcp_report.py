"""Tests of gcp_report.py, the Google Cloud benchmark page."""
import copy, json, os, sys, tempfile, unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gcp_report as g


class GcpReport(unittest.TestCase):
    def setUp(self):
        self.runs = g.load()
        self.run_ = self.runs["gke-1m"]
        self.page = g.render(self.runs)

    def load_one(self, name, d):
        with tempfile.TemporaryDirectory() as t:
            with open(os.path.join(t, name + ".json"), "w") as f:
                json.dump(d, f)
            return g.load(t)

    def test_the_committed_page_is_current(self):
        self.assertEqual(0, g.main(["--check"]))

    def test_every_latency_of_the_run_is_on_the_page(self):
        for name, v in self.run_["latency_ms_with_bulk_rows"].items():
            self.assertIn(name, self.page)
            self.assertIn(f"{v['p50']:,} ms", self.page)
            self.assertIn(f"{v['p95']:,}", self.page)

    def test_the_10m_run_is_on_the_page_with_its_numbers(self):
        d = self.runs["gke-10m"]
        self.assertEqual((10000000, 0, 22870, 40), (d["bulk_load"]["rows_stored"], d["bulk_load"]["failed_rows"], d["bulk_load"]["rows_per_second"], d["bulk_load"]["requests"]))
        self.assertEqual((0, 59), (d["checks"]["failed"], d["checks"]["passed"]))
        for want in ("GKE, 10,000,000 rows", "22,870", "484,800 ms", "130 ms", "6,152 ms", "n2-standard-4"):
            self.assertIn(want, self.page)
        self.assertIn("3 runs so far", self.page)

    def test_the_100m_run_is_on_the_page_with_its_numbers(self):
        d = self.runs["gke-100m"]
        self.assertEqual((100000000, 0, 25714, 400), (d["bulk_load"]["rows_stored"], d["bulk_load"]["failed_rows"], d["bulk_load"]["rows_per_second"], d["bulk_load"]["requests"]))
        self.assertEqual((0, 60), (d["checks"]["failed"], d["checks"]["passed"]))
        for want in ("GKE, 100,000,000 rows", "25,714", "54,668 ms", "fraud phase: pass"):
            self.assertIn(want, self.page)
        self.assertNotIn("79 of 79", self.page)

    def test_the_headline_counts_both_suites(self):
        self.assertIn("78 of 78", self.page)
        d = copy.deepcopy(self.run_)
        d["fraud"]["failed"] = 2
        self.assertIn("76 of 78", g.render({"gke-1m": d}))

    def test_a_zero_restart_time_is_not_measured(self):
        self.assertIsNone(dict(g.table_rows(self.run_))["Engine restart: healthy again after"])
        self.assertEqual("12 s", dict(g.table_rows(dict(self.run_, restart_healthy_seconds=12)))["Engine restart: healthy again after"])

    def test_the_table_does_not_speak_of_aws(self):
        self.assertFalse([l for l, _ in g.table_rows(self.run_) if "AWS" in l or "Domain" in l])

    def test_the_longest_bar_has_the_largest_value(self):
        b = g.bars([("a", "", [10]), ("b", "", [40]), ("c", "", [None])], [("ms", "--s1")])
        self.assertIn("width:65.0%", b)
        self.assertIn("width:16.2%", b)
        self.assertIn("not measured", b)

    def test_a_file_that_should_not_be_published_is_refused(self):
        for name, change in (("gke-1m", {"cloud": {"provider": "aws"}}), ("gke-9", {}), ("gke-1m", {"zone": "10.0.0.1"})):
            with self.assertRaises(ValueError):
                self.load_one(name, {**self.run_, **change})

    def test_no_run_is_said_plainly(self):
        self.assertIn("No run recorded yet", g.render({}))


if __name__ == "__main__":
    unittest.main()
