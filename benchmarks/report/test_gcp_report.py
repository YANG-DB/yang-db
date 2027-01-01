"""Tests of gcp_report.py, the Google Cloud benchmark page."""
import copy, json, os, re, sys, tempfile, unittest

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
        self.assertIn("5 runs so far", self.page)

    def test_the_100m_run_is_on_the_page_with_its_numbers(self):
        d = self.runs["gke-100m"]
        self.assertEqual((100000000, 0, 25714, 400), (d["bulk_load"]["rows_stored"], d["bulk_load"]["failed_rows"], d["bulk_load"]["rows_per_second"], d["bulk_load"]["requests"]))
        self.assertEqual((0, 60), (d["checks"]["failed"], d["checks"]["passed"]))
        for want in ("GKE, 100,000,000 rows", "25,714", "54,668 ms", "fraud phase: pass"):
            self.assertIn(want, self.page)
        self.assertNotIn("79 of 79", self.page)

    def test_the_100m_full_count_is_not_measured_in_its_own_part_of_the_page(self):
        # Q118: the run skipped the full read-back; other runs have the same text, so look only between this run's header and the next
        start = self.page.index("GKE, 100,000,000 rows")
        ends = [m.start() for m in re.finditer(r"GKE, [0-9,]+ rows", self.page) if m.start() > start]
        part = self.page[start:min(ends) if ends else len(self.page)]
        row = re.search(r"count of Horse \(bulk rows\) \(p50 / p95 / max\)</th><td>(.*?)</td>", part)
        self.assertIsNotNone(row, "the row is in the 100M part")
        self.assertIn("not measured", row.group(1))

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

    AGG = {"rows": 1000000, "index_rows": 2000100, "max_groups": 10000, "cold_runs": 1, "warm_runs": 3, "cases": [
        {"id": "count/k10", "title": "count grouped by k10", "status": "ok", "message": None, "groups_returned": 10, "partial_flag": None,
         "wall_ms": {"cold": 900, "warm": [700, 710, 720], "p50": 710, "p95": 720}},
        {"id": "sum/k10", "title": "sum grouped by <k10>", "status": "skipped", "message": "not supported by this engine version: x", "wall_ms": None},
        {"id": "count/k1k", "title": "count grouped by k1k", "status": "failed", "message": "group (1,) & more missing", "wall_ms": None}]}

    def test_a_run_with_the_aggregation_benchmark_shows_a_tile_a_card_and_its_table_rows(self):
        page = g.render({"gke-1m": dict(self.run_, agg_bench=self.AGG)})
        self.assertIn('Aggregation cases right</div><div class="v">1 of 2', page)
        self.assertIn("1 skipped; 1,000,000 rows of its own", page)
        for want in ("710 ms", "720 ms", "10 groups or rows", "Failed: count grouped by k1k.", "group (1,) &amp; more missing",
                     "Skipped, not measured:</b> sum grouped by &lt;k10&gt;", "2,000,100"):
            self.assertIn(want, page)
        self.assertNotIn("INCOMPLETE", page)

    def test_an_aggregation_benchmark_that_was_cut_off_says_so(self):
        tile, card = g.agg_section(dict(self.AGG, partial=True))
        self.assertIn("INCOMPLETE", tile)
        self.assertIn("INCOMPLETE", card)
        self.assertIn("INCOMPLETE", g.agg_section(dict(self.AGG, partial=True, cases=[]))[0])   # cut off in its first case

    def test_a_benchmark_whose_data_did_not_load_shows_the_failure_and_no_bar(self):
        tile, card = g.agg_section(dict(self.AGG, cases=[{"id": "dataset", "title": "the benchmark's rows", "slice": 0, "status": "failed",
                                                         "message": "load of Horse: HTTP 500", "correct": False}]))
        self.assertIn("0 of 1", tile)
        self.assertIn("load of Horse: HTTP 500", card)
        self.assertNotIn('class="bar"', card)

    def test_a_run_without_the_aggregation_benchmark_renders_as_before(self):
        want = g.render({"gke-1m": self.run_})
        self.assertNotIn("Aggregation", want)
        for agg in (None, {"cases": []}):
            self.assertEqual(want, g.render({"gke-1m": dict(self.run_, agg_bench=agg)}))

    def test_the_failed_1m_aggregation_run_is_on_the_page_as_failed_with_its_12_cases(self):
        d = self.runs["agg-1m-failed"]
        cases = d["agg_bench"]["cases"]
        self.assertEqual((12, 25, 37), (sum(c["status"] == "ok" for c in cases), sum(c["status"] == "failed" for c in cases), len(cases)))
        for want in ("FAILED, 12 of 37 cases", "Failed run.", "cause is not established", "not saved", "Aggregation cases right</div><div class=\"v\">12 of 37",
                     "Failed: 25 cases, from compare/hop2-projection.", "Connection refused", "Not measured: compare/hop2-projection, compare/hop2-paths"):
            self.assertIn(want, self.page)
        self.assertIn("Total time and cost: not measured", self.page)
        self.assertEqual(1, self.page.count("Failed: 25 cases"))   # told once, not 25 times

    def test_the_8g_rerun_of_the_1m_aggregation_run_is_on_the_page_with_all_37_cases_right(self):
        d = self.runs["agg-1m"]
        cases = d["agg_bench"]["cases"]
        self.assertEqual((37, 37, 37), (len(cases), sum(c["status"] == "ok" for c in cases), sum(bool(c["correct"]) for c in cases)))
        self.assertEqual("8g", d["engine_heap"])
        for want in ("8g engine heap", "that cause remains not established", "Aggregation cases right</div><div class=\"v\">37 of 37"):
            self.assertIn(want, self.page)

    def test_failures_for_the_same_reason_are_told_once_and_a_single_failure_as_before(self):
        cases = [{"id": f"c{i}", "title": f"t{i}", "status": "failed", "message": "engine unreachable since case c0; see pods.txt", "groups_returned": None, "wall_ms": None}
                 for i in range(3)] + [{"id": "x", "title": "single", "status": "failed", "message": "other", "groups_returned": None, "wall_ms": None}]
        _, card = g.agg_section(dict(self.AGG, cases=cases))
        self.assertEqual(1, card.count("Failed: 3 cases, from c0."))
        self.assertIn("Not measured: c0, c1, c2.", card)
        self.assertIn("<b>Failed: single.</b> other", card)

    def test_no_run_is_said_plainly(self):
        self.assertIn("No run recorded yet", g.render({}))


if __name__ == "__main__":
    unittest.main()
