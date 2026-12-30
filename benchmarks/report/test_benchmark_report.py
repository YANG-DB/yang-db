#!/usr/bin/env python3
"""Tests for benchmark_report.py (docs/benchmarks/aws.html from docs/benchmarks/aws/*.json). None needs AWS.

    python3 -m unittest discover -s benchmarks/report -p 'test_benchmark_report.py'
"""
import glob, html.parser, importlib, json, os, pathlib, re, shutil, subprocess, sys, tempfile, unittest

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import benchmark_report as br  # noqa: E402

ICON_TAG = re.compile(r'<link rel="(?:icon|apple-touch-icon)" href="[^"]*"[^>]*>')

SMOKE = HERE.parent.parent / "docs" / "deploy" / "aws" / "smoke"

FAKE = {
    "schema_version": 1, "scale": "medium", "instance_type": "m6g.large.search", "volume_gb": 50, "bulk_rows": 250000,
    "opensearch_version": "2.19", "date": "2026-01-02",
    "bulk_load": {"seconds": 12.5, "rows_per_second": 20000},
    "projection": [{"target_rows": 100000, "saved_rows": 99999, "normal_run_ms": 1200, "write_ms": 3400, "read_back_ms": 800,
                    "read_back_pages": 100, "aggregate_p50_ms": 40, "rerun_first_page_p50_ms": 90, "read_first_page_p50_ms": 7}],
    "latency_ms": {"count of Dragon": {"p50": 11, "p95": 20, "max": 33, "runs": 20}},
    "latency_ms_with_bulk_rows": {},
    "concurrency": {"workers": 10, "queries": 50, "right": 49, "queries_per_second": 12.5, "cursors_created": 10},
    "concurrency_with_bulk_rows": None,
    "restart_healthy_seconds": None,
    "probe": {"write_rejected": 0, "search_rejected": None, "projection_index_bytes": None},
    "checks": {"passed": 70, "failed": 1, "info": 30, "failed_names": ["some check"]},
}


def body_text(page):
    """The page without its CSS, JS and data blob: what a reader sees before any script runs."""
    return re.sub(r"<(style|script)\b.*?</\1>", "", page, flags=re.S)


class BenchmarkReport(unittest.TestCase):
    def data_dir(self, **files):
        d = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, d)
        for name, obj in files.items():
            with open(os.path.join(d, name + ".json"), "w") as f:
                json.dump(obj, f)
        return d

    def test_committed_page_is_what_the_committed_data_generates(self):
        self.assertEqual(0, br.main(["--check"]))

    def test_no_result_recorded_yet_renders_every_scale_as_empty_and_invents_nothing(self):
        page = body_text(br.render({}))
        self.assertIn("No run recorded yet.", page)
        for scale in ("Small", "Medium", "Large"):
            self.assertIn(f">{scale}</h3>", page)
        self.assertNotRegex(page, r"\d+ ms|rows/s")
        self.assertNotIn("<table>", page)

    def test_the_repository_holds_no_results_until_a_real_run_is_committed(self):
        # a real run's file is added by a person after sanitation; if one is there, it must pass the same checks
        for path in glob.glob(str(br.DATA + "/*.json")):
            self.assertEqual(br.base_scale(os.path.basename(path)[:-5]), json.load(open(path))["scale"])

    def test_a_partial_failed_run_with_null_fields_renders_its_failures_and_hides_nothing(self):
        partial = dict(FAKE, scale="large-10m-2", standing_domain=True, storage=None, restart_healthy_seconds=6,
                       cluster={"data_nodes": 3, "dedicated_masters": False, "shards_per_node": None, "status": None, "zone_aware": False},
                       latency_ms_with_bulk_rows={}, concurrency_with_bulk_rows={"queries": 50, "right": 0, "workers": 10, "queries_per_second": 60.5, "cursors_created": None},
                       probe={"write_rejected": None, "search_rejected": None, "projection_index_bytes": None},
                       checks={"passed": 47, "failed": 17, "info": 26, "failed_names": ["shards per node", "check_restart"],
                               "failure_messages": {"shards per node": "domain=-; engine=HTTP 403", "check_restart": "engine=HTTP 500"}})
        d = self.data_dir(**{"large-10m-2-standing": partial})
        results = br.load(d)
        page = br.render(results)
        self.assertIn("47 / 17 / 26", page)
        self.assertIn("shards per node; check_restart", page)
        self.assertIn('Domain write thread pool: requests rejected</th><td><span class="notm">not measured</span>', page)
        self.assertIn("0 of 50 (10 workers)", page)
        label = dict(br.run_order(results))["large-10m-2-standing"]
        self.assertTrue(label.startswith("Large, 10,000,000 rows, second run, 2026-12-26, partial (failed)"), label)

    def test_the_size_rows_show_only_when_the_run_recorded_stages_and_an_old_file_renders_the_same(self):
        old = dict(FAKE, storage={"index": "horse", "primary_store_bytes": 100, "total_store_bytes": 100, "docs": 2, "bytes_per_row_primary": 50.0,
                                  "replicas": 0, "shards": 1})
        self.assertFalse([r for r in br.measure_rows(old) if "on disk after" in r[0] or "Bytes per row" in r[0]])
        new = dict(old, storage=dict(old["storage"], bytes_per_row_total=100.0, replicas=1, disk_used_percent_max=41.5, stages=[
            {"stage": "after_bulk_load", "disk_used_percent_max": 41.5, "indices": {}},
            {"stage": "after_projection", "target_rows": 1000, "disk_used_percent_max": 42.0, "indices": {
                "horse": {"primary_store_bytes": 100, "total_store_bytes": 200},
                "projection_dragons": {"primary_store_bytes": 7, "total_store_bytes": 14}}}]))
        rows = dict(br.measure_rows(new))
        self.assertEqual("50.0 / 100.0", rows["Bytes per row after the load, primary / total"])
        self.assertEqual("100 / 200 bytes", rows["After the projection of about 1,000 rows: data index on disk, primary / total"])
        self.assertEqual("14 / 14 bytes".replace("14 / 14", "7 / 14"), rows["After the projection of about 1,000 rows: saved-results index on disk, primary / total"])
        self.assertEqual("42.0 %", rows["After the projection of about 1,000 rows: disk used, highest node"])
        nulls = dict(br.measure_rows(dict(old, storage=dict(old["storage"], stages=[{"stage": "after_projection", "target_rows": 5, "indices": {}}]))))
        self.assertIsNone(nulls["After the projection of about 5 rows: data index on disk, primary / total"])

    def test_the_aggregation_benchmark_rows_show_only_when_the_run_has_agg_bench_and_an_old_file_renders_the_same(self):
        old = dict(FAKE)
        self.assertFalse([r for r in br.measure_rows(old) if "Aggregation" in r[0]])
        bench = {"rows": 1000000, "index_rows": 2000100, "cold_runs": 1, "warm_runs": 3, "max_groups": 10000, "cases": [
            {"id": "count/k10", "title": "count grouped by k10", "status": "ok", "wall_ms": {"cold": 900, "warm": [700, 710, 720], "p50": 710, "p95": 720}, "groups_returned": 10},
            {"id": "count/k1m-limit", "title": "count grouped by k1m", "status": "ok", "wall_ms": {"cold": 5, "p50": 4, "p95": 6}, "groups_returned": 10000, "partial_flag": "truncated: maxGroups"},
            {"id": "sum/k10", "title": "sum grouped by k10", "status": "skipped", "message": "not supported by this engine version: no viable alternative"},
            {"id": "count/k1k", "title": "count grouped by k1k", "status": "failed", "message": "the engine's answer differs from OpenSearch"}]}
        rows = dict(br.measure_rows(dict(old, agg_bench=bench)))
        self.assertEqual("1,000,000 / 2,000,100", rows["Aggregation benchmark: generated rows / rows in the Horse index"])
        self.assertEqual("p50 710 ms, p95 720 ms, cold 900 ms; 10 groups; answer equals OpenSearch's", rows["Aggregation: count grouped by k10"])
        self.assertIn("flagged partial (truncated: maxGroups)", rows["Aggregation: count grouped by k1m"])
        self.assertTrue(rows["Aggregation: sum grouped by k10"].startswith("skipped: not supported by this engine version"))
        self.assertTrue(rows["Aggregation: count grouped by k1k"].startswith("FAILED: "))
        self.assertIsNone(rows["Aggregation benchmark: engine heap peak, GC, bytes OpenSearch read"])
        self.assertFalse([r for r in rows if "INCOMPLETE" in r])
        cut = dict(br.measure_rows(dict(old, agg_bench=dict(bench, partial=True))))
        self.assertIn("cut off after", cut["Aggregation benchmark: INCOMPLETE"])
        self.assertEqual(dict(br.measure_rows(old)), {k: v for k, v in dict(br.measure_rows(dict(old, agg_bench=None))).items()})
        self.assertFalse([r for r in br.measure_rows(dict(old, agg_bench={"cases": []})) if "Aggregation" in r[0]])
        page = br.render({"small": dict(old, agg_bench=bench)})
        self.assertIn("not supported by this engine version", body_text(page))
        self.assertIn("not measured", body_text(page))

    def test_the_aggregation_table_groups_the_cases_and_shows_p50_p95_cold_reference_time_and_correctness(self):
        w = {"cold": 900, "p50": 710, "p95": 720}
        cases = [{"id": "count/k10", "title": "count by k10", "status": "ok", "correct": True, "wall_ms": w, "reference_took_ms": 7, "groups_returned": 10},
                 {"id": "count/k1m-limit", "title": "count by k1m", "status": "ok", "correct": True, "wall_ms": w, "reference_took_ms": 8, "groups_returned": 10000, "partial_flag": "truncated: {\"budget\": \"maxGroups\"}"},
                 {"id": "count/hop1", "title": "one hop", "status": "ok", "correct": True, "wall_ms": w, "reference_took_ms": 4, "groups_returned": 10},
                 {"id": "pushdown/k10", "title": "pushdown k10", "status": "ok", "correct": True, "wall_ms": w, "reference_took_ms": 2, "groups_returned": 10},
                 {"id": "avg/k10", "title": "avg by k10", "status": "ok", "correct": True, "wall_ms": w, "reference_took_ms": 2, "groups_returned": 10},
                 {"id": "fold/k10", "title": "fold k10", "status": "ok", "correct": True, "wall_ms": w, "reference_took_ms": 2, "groups_returned": 10},
                 {"id": "compare/hop1-paths", "title": "paths", "status": "ok", "correct": True, "wall_ms": w, "reference_took_ms": 2, "groups_returned": 10},
                 {"id": "other/x", "title": "odd", "status": "failed", "message": "boom", "wall_ms": {}}]
        t = br.agg_table({"cases": cases, "warm_runs": 3, "max_groups": 10000})
        order = [t.index(x) for x in ("Counts", "Pushdown to OpenSearch", "Sum, average, minimum, maximum", "Fold in the engine", "Hops", "Compared with saving", "Other")]
        self.assertEqual(sorted(order), order)
        self.assertIn("<th scope=\"row\">count by k10</th><td>710 ms</td><td>720 ms</td><td>900 ms</td><td>7 ms</td><td>10</td><td>yes</td>", t)
        self.assertIn("cut at the 10,000-group limit, by design", t)
        self.assertIn("<th scope=\"row\">odd</th><td><span class=\"notm\">not measured</span></td>", t)
        self.assertEqual("", br.agg_table(None))
        self.assertEqual("", br.agg_table({"cases": []}))
        self.assertIn("Aggregation benchmark, case by case", br.render({"small": dict(FAKE, agg_bench={"cases": cases})}))
        self.assertNotIn("case by case", br.render({"small": FAKE}))

    def test_the_committed_aggregation_run_shows_its_37_cases_and_its_setup(self):
        d = br.load()["agg-1m-standing"]
        self.assertEqual(37, len(d["agg_bench"]["cases"]))
        self.assertTrue(all(c["status"] == "ok" and c["correct"] for c in d["agg_bench"]["cases"]))
        page = open(br.OUT).read()
        self.assertIn("Engine on AWS (EC2), aggregation benchmark, 1,000,000 rows, 2026-12-29, standing domain, r8g.2xlarge, 8 GB engine heap, 3 data nodes", page)
        self.assertEqual(37, page.count("<td>yes</td>"))

    def test_the_committed_second_10m_run_is_a_failed_run_shown_beside_the_first_with_no_storage_figure(self):
        results = br.load(br.DATA)
        d = results["large-10m-2-standing"]
        self.assertEqual((47, 17), (d["checks"]["passed"], d["checks"]["failed"]))
        self.assertIsNone(d["storage"])
        self.assertEqual(22683, d["bulk_load"]["rows_per_second"])
        self.assertEqual(10000000, d["bulk_rows"])
        self.assertIn("large-standing", results)
        page = br.render(results)
        self.assertIn("47 / 17 / 26", page)
        self.assertIn("partial run and it failed", page)

    def test_the_committed_third_10m_run_passed_with_every_measure_taken(self):
        results = br.load(br.DATA)
        d = results["large-10m-3-standing"]
        self.assertEqual((67, 0), (d["checks"]["passed"], d["checks"]["failed"]))
        self.assertEqual(17224, d["bulk_load"]["rows_per_second"])
        self.assertEqual(69.7, d["storage"]["bytes_per_row_primary"])
        label = dict(br.run_order(results))["large-10m-3-standing"]
        self.assertTrue(label.startswith("Large, 10,000,000 rows, third run, 2026-12-26, passed"), label)

    def test_the_first_ec2_run_is_its_own_run_and_the_100m_placeholder_stays(self):
        results = br.load(br.DATA)
        d = results["ec2-1m-standing"]
        self.assertEqual((6, 0), (d["checks"]["passed"], d["checks"]["failed"]))
        self.assertEqual("m7g.2xlarge", d["engine_host"])
        self.assertIsNone(d["storage"])
        label = dict(br.run_order(results))["ec2-1m-standing"]
        self.assertTrue(label.startswith("Engine on AWS (EC2), 1,000,000 rows, first run, 2026-12-27"), label)
        page = br.render(results)
        self.assertNotIn("Engine on AWS (EC2): not run", page)
        self.assertEqual(100000000, results["ec2-standing"]["bulk_rows"])

    def test_a_result_renders_its_numbers_and_says_not_measured_for_the_nulls(self):
        d = self.data_dir(medium=FAKE)
        page = br.render(br.load(d))
        for want in ("m6g.large.search", "50 GB", "250,000", "2.19", "2026-01-02", "20,000 rows/s", "12.5 s",
                     "99,999", "800 ms in 100 pages", "90 / 7 ms", "11 / 20 / 33 ms", "49 of 50 (10 workers)", "70 / 1 / 30", "some check"):
            self.assertIn(want, page)
        self.assertIn('<tr><th scope="row">Engine restart: healthy again after</th><td><span class="notm">not measured</span></td></tr>', page)
        self.assertIn('Domain search thread pool: requests rejected</th><td><span class="notm">not measured</span>', page)
        self.assertIn('Concurrency with the bulk rows loaded</th><td><span class="notm">not measured</span>', page)
        self.assertIn('Latency, one hop MemberOf (p50 / p95 / max)</th><td><span class="notm">not measured</span>', page)
        self.assertIn("AWS cost of the run</th><td><span class=\"notm\">not measured", page)
        # the other scales have no file: their own empty note, one table only
        self.assertEqual(1, page.count("<table>"))
        self.assertEqual(3, body_text(page).count("No run recorded yet."))   # small, large and the planned engine-on-EC2 run

    def test_load_streams_sweep_and_checkpoints_render_only_when_the_run_recorded_them(self):
        old = br.measure_rows(FAKE)
        self.assertFalse([l for l, _ in old if "stream" in l or "shards" in l or "sweep" in l.lower() or "checkpoint" in l])
        d = dict(FAKE, bulk_load={"seconds": 12.5, "rows_per_second": 20000, "workers": 8, "shards": 6, "request_seconds_p50": 7.5, "request_seconds_p95": 9.25,
                                  "checkpoints": [{"requests_answered": 4, "rows_answered": 1000, "rows_stored": 1000, "reconciled": True}]})
        rows = dict(br.measure_rows(d))
        self.assertEqual("8", rows["Bulk load, requests in flight at once (streams)"])
        self.assertEqual("6", rows["Primary shards of the data index (latency is not comparable with a run on another count)"])
        self.assertEqual("7.5 / 9.2 s", rows["Bulk load, seconds per request, p50 / p95"])
        self.assertEqual("1,000 against 1,000, matched", rows["Bulk load checkpoint after 4 requests: domain count against rows stored"])

    def test_the_load_sweep_renders_each_step_and_says_not_measured_for_the_engines_cpu_and_heap(self):
        step = {"streams": 4, "rows": 10000000, "seconds": 80.5, "rows_per_second": 124223, "failed_rows": 0, "rows_stored": 10000000, "count_reconciled": True,
                "request_seconds_p50": 3.5, "request_seconds_p95": 4.5, "domain_write_rejected_during": 0, "domain_cpu_percent_after": 40, "domain_heap_percent_after": 55,
                "engine_cpu_percent": None, "engine_heap_percent": None}
        failed = dict(step, streams=8, seconds=None, rows_per_second=None, count_reconciled=False, request_seconds_p50=None, domain_write_rejected_during=None,
                      domain_cpu_percent_after=None)
        d = dict(FAKE, projection=[], load_sweep={"rows_per_step": 10000000, "shards": 6, "go_rows_per_second": 90000, "go": True, "steps": [step, failed]})
        rows = dict(br.measure_rows(d))
        self.assertEqual("124,223 rows/s", rows["Load sweep, 4 stream(s): rows per second"])
        self.assertEqual("80.5 s, 0 failed", rows["Load sweep, 4 stream(s): seconds, failed rows"])
        self.assertEqual("10,000,000, matched", rows["Load sweep, 4 stream(s): domain count against rows stored"])
        self.assertEqual("0; 40 % / 55 %", rows["Load sweep, 4 stream(s): domain write rejections, CPU / heap after (highest node)"])
        self.assertIsNone(rows["Load sweep, 4 stream(s): engine CPU and heap"], "never sampled: not measured")
        self.assertIsNone(rows["Load sweep, 8 stream(s): rows per second"])
        self.assertEqual("10,000,000, DIFFERED", rows["Load sweep, 8 stream(s): domain count against rows stored"])
        self.assertEqual("go", rows["Load sweep go / no-go (90,000 rows/s at 4 or 8 streams, 0 failed rows)"])
        self.assertNotIn("Projection: write, read-back and aggregate", rows)
        page = br.render(br.load(self.data_dir(medium=d)))
        self.assertIn("124,223 rows/s", page)
        d["load_sweep"]["go"] = None
        self.assertFalse([l for l, _ in br.measure_rows(d) if "go / no-go" in l], "no go or no-go from nothing")

    def test_a_part_way_file_says_it_was_cut_off(self):
        rows = br.measure_rows(dict(FAKE, partial=True))
        self.assertEqual("Results", rows[0][0])
        self.assertIn("cut off", rows[0][1])
        self.assertNotIn("Results", [l for l, _ in br.measure_rows(FAKE)])

    def test_a_result_with_every_measure_missing_is_all_not_measured(self):
        empty = {"scale": "large"}
        page = br.render(br.load(self.data_dir(large=empty)))
        rows = re.findall(r"<tr><th scope=\"row\">[^<]*</th><td>(.*?)</td></tr>", page)
        self.assertGreater(len(rows), 10)
        self.assertTrue(all("not measured" in r for r in rows), rows)

    def test_one_table_per_scale_in_the_fixed_order_and_an_unknown_scale_follows_them(self):
        d = self.data_dir(small=dict(FAKE, scale="small"), large=dict(FAKE, scale="large"), huge=dict(FAKE, scale="huge"))
        page = br.render(br.load(d))
        self.assertEqual(3, page.count("<table>"))
        self.assertLess(page.index('id="small"'), page.index('id="medium"'))
        self.assertLess(page.index('id="medium"'), page.index('id="large"'))
        self.assertLess(page.index('id="large"'), page.index('id="huge"'))
        self.assertEqual(2, body_text(page).count("No run recorded yet."))   # one scale and the planned engine-on-EC2 run

    def test_adding_huge_is_one_entry_in_scales(self):
        d = self.data_dir(huge=dict(FAKE, scale="huge"))
        old = br.SCALES
        br.SCALES = old + [("huge", "Huge")]
        try:
            page = br.render(br.load(d))
        finally:
            br.SCALES = old
        self.assertEqual(1, page.count('id="huge"'))
        self.assertIn(">Huge</h3>", page)

    def test_a_smaller_run_of_a_scale_has_its_own_title(self):
        d = self.data_dir(**{"large-1m-standing": dict(FAKE, scale="large-1m", standing_domain=True)})
        labels = [l for _, l in br.run_order(br.load(d))]
        self.assertTrue(labels[0].startswith("Large, 1,000,000 rows, standing domain"), labels)

    def test_the_dedicated_projection_run_renders_with_fewer_projection_sizes_and_its_pool_rows(self):
        one = dict(FAKE, scale="projection", standing_domain=True, bulk_rows=1000000, latency_ms={}, concurrency=None,
                   projection_pool={"write_rejected_during": 0, "search_rejected_during": 3, "cpu_percent_before_max": 5,
                                    "cpu_percent_after_max": 61, "heap_percent_before_max": 30, "heap_percent_after_max": None})
        page = br.render(br.load(self.data_dir(**{"projection-standing": one})))
        text = body_text(page)
        self.assertEqual("Projections (dedicated run), standing domain, m6g.large", self.blob_of(page)["runs"][0]["label"])
        self.assertIn("Projection of about 100,000 rows: normal run", text)
        self.assertNotIn("Projection of about 10,000,000 rows", text)   # only the sizes the run did
        self.assertIn("Thread pool during the run: search rejections", text)
        self.assertIn("5 / 61 %", text)
        self.assertIn("30 / n/a %", text)
        # no sizes at all (a run that failed before the first one): the row says not measured, nothing is invented
        none = dict(one, projection=[])
        text = body_text(br.render(br.load(self.data_dir(**{"projection-standing": none}))))
        self.assertIn("Projection: write, read-back and aggregate", text)

    def test_the_engine_on_ec2_run_is_named_not_run_until_its_file_is_committed(self):
        page = br.render(br.load(self.data_dir(medium=dict(FAKE))))
        self.assertIn('<h3 id="ec2-standing">' + br.EXTRA_TITLES["ec2"] + ': not run</h3>\n<p class="muted">No run recorded yet.</p>', page)
        self.assertEqual(["medium"], [r["key"] for r in self.blob_of(page)["runs"]])   # no numbers: nothing for the charts to pick
        run = dict(FAKE, scale="ec2", standing_domain=True, engine_host="m7g.2xlarge", engine_heap="8g")
        page = br.render(br.load(self.data_dir(**{"ec2-standing": run})))
        self.assertNotIn(": not run", page)
        self.assertEqual(1, page.count('id="ec2-standing"'))
        self.assertEqual("Engine on AWS (EC2), 100,000,000 rows, partial projection, 2026-12-27, standing domain, m6g.large, 8 GB engine heap", self.blob_of(page)["runs"][0]["label"])
        self.assertIn("Engine on <b>EC2 m7g.2xlarge</b>", page)
        self.assertNotIn("Engine on <b>", br.render(br.load(self.data_dir(medium=dict(FAKE)))))

    def test_a_file_without_the_pool_section_has_no_pool_rows_and_projection_scale_must_match_its_name(self):
        page = br.render(br.load(self.data_dir(medium=dict(FAKE))))
        self.assertNotIn("Thread pool during the run", body_text(page))
        with self.assertRaises(ValueError):
            br.load(self.data_dir(**{"projection-standing": dict(FAKE, scale="medium", standing_domain=True)}))

    def test_a_file_that_looks_like_an_identifier_is_refused(self):
        for bad in ("123456789012", "arn:aws:iam::1:role/x", "search-x.es.amazonaws.com", "a@b.c", "yangdb-smoke-2-19", "10.1.2.3"):
            d = self.data_dir(medium=dict(FAKE, instance_type=bad))
            with self.assertRaises(ValueError, msg=bad):
                br.load(d)
        d = self.data_dir(medium=dict(FAKE, checks={"passed": 1, "failed": 1, "info": 0, "failed_names": ["call to search-abc"]}))
        with self.assertRaises(ValueError):
            br.load(d)

    def test_a_file_whose_scale_disagrees_with_its_name_is_refused(self):
        with self.assertRaises(ValueError):
            br.load(self.data_dir(medium=dict(FAKE, scale="large")))

    def test_check_mode_fails_on_a_stale_page_and_on_a_bad_file(self):
        d = self.data_dir(medium=FAKE)
        out = os.path.join(d, "aws.html")
        old = (br.DATA, br.OUT)
        br.DATA, br.OUT = d, out
        try:
            open(out, "w").write("stale")
            self.assertEqual(1, br.main(["--check"]))
            self.assertEqual(0, br.main(["--write"]))
            self.assertEqual(0, br.main(["--check"]))
            with open(os.path.join(d, "medium.json"), "w") as f:
                json.dump(dict(FAKE, date="a@b.c"), f)
            self.assertEqual(1, br.main(["--check"]))
            os.remove(os.path.join(d, "medium.json"))
            self.assertEqual(2, br.main([]))  # no mode given
        finally:
            br.DATA, br.OUT = old

    def test_forbidden_patterns_are_the_ones_the_smoke_script_scrubs(self):
        sys.path.insert(0, str(SMOKE))
        sys.path.insert(0, str(HERE.parent.parent / "docker" / "e2e"))
        try:
            import smoke_checks
        finally:
            del sys.path[:2]
        self.assertEqual(smoke_checks.RESULTS_FORBIDDEN, br.FORBIDDEN)

    def test_the_page_prints_no_tck_figures_and_links_only_inside_docs_or_to_github(self):
        page = br.render(br.load(self.data_dir(medium=FAKE)))
        self.assertNotIn("TCK", page)
        page = ICON_TAG.sub("", page)   # the favicon links are the site's own files
        for href in re.findall(r'href="([^"#]+)"', body_text(page)):
            self.assertTrue(href.startswith(("https://", "../")), href)

    def test_the_rendered_page_has_no_identifier_either(self):
        page = br.render(br.load(self.data_dir(medium=FAKE)))
        text = re.sub(r"<style>.*?</style>", "", page, flags=re.S)   # the CSS has --warn:
        text = re.sub(r"https://[^\"' <]+", "", text)   # the links to GitHub and the site
        for pat in (r"\b\d{12}\b", r"arn:", r"amazonaws", r"yangdb-smoke-", r"search-"):
            self.assertIsNone(re.search(pat, text), pat)

    MULTI = {"engine_tasks": 2, "balancer": "nginx least_conn", "saved_page_other_task": "answered",
             "next_page_other_task": {"next_page": 409, "new_page": 409},
             "next_pages_through_balancer": {"asked": 6, "answered": 3, "refused_409": 3, "other": 0}, "balancer_spread": [52, 48],
             "throughput": {"one_task": {"workers": 10, "queries": 100, "right": 100, "queries_per_second": 14.2, "p50_ms": 610, "p95_ms": 900},
                            "balanced": {"workers": 10, "queries": 100, "right": 99, "queries_per_second": 15.1, "p50_ms": 580, "p95_ms": 1200}},
             "per_task": [{"task": 1, "queries": 51, "share": 0.51, "cursors_open_before": 3, "cursors_open_after": 3},
                          {"task": 2, "queries": None, "share": None, "cursors_open_before": None, "cursors_open_after": None}]}

    def test_a_run_without_multi_task_numbers_has_no_several_tasks_table(self):
        page = br.render(br.load(self.data_dir(medium=dict(FAKE, multi_task=None))))
        self.assertNotIn("Several engine tasks on one runner", page)
        self.assertEqual(1, page.count("<table>"))

    def test_multi_task_numbers_render_side_by_side_and_say_one_runner_not_scale_out(self):
        page = br.render(br.load(self.data_dir(medium=dict(FAKE, multi_task=self.MULTI))))
        self.assertEqual(2, page.count("<table>"))
        self.assertIn("<h4>Several engine tasks on one runner</h4>", page)
        self.assertIn("not scale-out", page)
        self.assertIn("<th>Through the balancer, 2 tasks</th>", page)
        self.assertIn('Queries per second</th><td>14.2</td><td>15.1</td>', page)
        self.assertIn('Query time p50</th><td>610 ms</td><td>580 ms</td>', page)
        self.assertIn('answered right</th><td>100 of 100 (10 workers)</td><td>99 of 100 (10 workers)</td>', page)
        self.assertIn('Task 1: queries of the balanced load</th><td><span class="notm">not measured</span></td><td>51 (51%)</td>', page)
        self.assertIn('Task 2: queries of the balanced load</th><td><span class="notm">not measured</span></td><td><span class="notm">not measured</span>', page)
        self.assertIn("<td>HTTP 409</td>", page)
        self.assertIn("Requests each engine answered (balancer header)</th><td><span class=\"notm\">not measured</span></td><td>52 / 48</td>", page)
        self.assertIn("3 answered, 3 refused with 409, 0 other, of 6", page)

    def test_multi_task_with_nothing_measured_is_all_not_measured(self):
        page = br.render(br.load(self.data_dir(medium=dict(FAKE, multi_task={"engine_tasks": 3}))))
        table = page[page.index("Several engine tasks"):]
        cells = re.findall(r"<td>(.*?)</td>", table)
        self.assertTrue(cells)
        self.assertTrue(all("not measured" in c for c in cells), cells)

    def test_the_committed_page_has_the_several_tasks_table_of_the_recorded_run(self):
        self.assertIn("Several engine tasks on one runner", open(br.OUT).read())

    # ---- the page: charts, data blob, links, structure ----
    def committed(self):
        return open(br.OUT).read()

    def blob_of(self, page):
        m = re.search(r'<script type="application/json" id="bench-data">(.*?)</script>', page, re.S)
        self.assertIsNotNone(m)
        return json.loads(m.group(1))

    def leaves(self, o):
        if isinstance(o, dict):
            for v in o.values():
                yield from self.leaves(v)
        elif isinstance(o, list):
            for v in o:
                yield from self.leaves(v)
        elif isinstance(o, (int, float)) and not isinstance(o, bool):
            yield o

    def test_the_page_carries_every_figure_of_every_json_file_unchanged(self):
        page, loaded = self.committed(), br.load()
        self.assertGreaterEqual(len(loaded), 3)
        blob = self.blob_of(page)
        self.assertEqual(loaded, blob["data"])
        for name, d in loaded.items():
            for v in self.leaves(d):
                self.assertTrue(isinstance(v, (int, float)))
            if d["bulk_load"]["rows_per_second"] is not None:   # the sweep-only run has no single load
                self.assertIn(br.num(d["bulk_load"]["rows_per_second"]), page, name)   # and as a table cell
            for e in d["projection"]:
                if e["write_ms"] is not None:   # a projection that failed has no numbers
                    self.assertIn(br.num(e["write_ms"], "ms"), page, name)
            for probe, e in d["latency_ms"].items():
                self.assertIn(br.lat(e), page, name)

    def test_the_multi_engine_run_is_a_run_of_the_page_with_its_label_and_its_numbers(self):
        page = self.committed()
        blob = self.blob_of(page)
        self.assertEqual(["small", "medium", "small-multi-task", "agg-1m-standing", "ec2-100gb-standing", "ec2-1m-standing", "ec2-20m-standing", "ec2-shards-standing", "ec2-standing", "ec2-sweep-40m-standing", "large-10m-2-standing", "large-10m-3-standing", "large-1m-standing", "large-standing", "medium-standing", "small-standing"], [r["key"] for r in blob["runs"]])
        self.assertEqual("Large, standing domain, r8g.large, 2 GB engine heap, 3 data nodes", blob["runs"][13]["label"])
        self.assertTrue(blob["runs"][14]["label"].startswith("Medium, standing domain, r8g.large"))
        self.assertEqual("Small, standing domain, r8g.medium", blob["runs"][15]["label"])
        self.assertIs(True, blob["data"]["small-standing"]["standing_domain"])
        self.assertEqual("Small, 3 engines", blob["runs"][2]["label"])
        m = blob["data"]["small-multi-task"]["multi_task"]
        self.assertEqual([36, 32, 31], m["balancer_spread"])
        self.assertEqual({"answered": 2, "asked": 6, "other": 1, "refused_409": 3}, m["next_pages_through_balancer"])
        self.assertIn("2 answered, 3 refused with 409, 1 other, of 6", page)
        self.assertIn("13.9", page)
        self.assertIsNone(m["per_task"][1]["queries"])
        self.assertIn("unexplained", page)   # the page says why the null per-task counts are not guessed
        self.assertIn("What 409 means", page)
        self.assertIn("sticky sessions", page)

    def test_the_shard_slicing_run_shows_every_case_and_says_cpu_and_queue_were_not_measured(self):
        results = br.load()
        t = results["ec2-shards-standing"]["slice_test"]
        self.assertEqual(25, len(t["runs"]))
        rows = dict(br.slice_test_rows(t))
        label = "Slice test, range/shared-shards, 2 primary shard(s), 8 worker(s), 4 bulk(s) in flight each"
        self.assertTrue(rows[label].startswith("303,116 rows/s"))
        self.assertIn("19,948 rows/s", rows["Slice test, slice/own, 1 primary shard(s), 1 worker(s), 1 bulk(s) in flight each"])
        self.assertIsNone(rows["Slice test: domain CPU and write queue"])
        self.assertEqual(1 + 25 + 1, len(rows))
        self.assertEqual([], br.slice_test_rows(None))
        self.assertEqual([], br.slice_test_rows({"runs": []}))
        self.assertIn("303,116 rows/s", self.committed())
        self.assertNotIn("Slice test", dict(br.measure_rows(results["ec2-20m-standing"])).__repr__())

    def test_the_calibration_run_records_bytes_per_row_and_no_failed_row(self):
        d = br.load()["ec2-20m-standing"]
        self.assertEqual((20000000, 0, 30935), (d["bulk_load"]["rows_stored"], d["bulk_load"]["failed_rows"], d["bulk_load"]["rows_per_second"]))
        self.assertEqual((71.6, 1432676465, 1, 0), (d["storage"]["bytes_per_row_primary"], d["storage"]["primary_store_bytes"], d["storage"]["shards"], d["storage"]["replicas"]))
        self.assertIn("1,432,676,465", self.committed())

    def test_the_page_names_what_was_not_measured(self):
        page = self.committed()
        for want in ("AWS cost", "Multi-AZ", "real, separate tasks", "Claude Desktop MCP session", "not measured"):
            self.assertIn(want, page)

    def test_a_cluster_section_is_carried_and_a_file_without_one_has_none(self):
        cl = {"data_nodes": 3, "zone_aware": True, "dedicated_masters": 3, "status": "green", "shards_per_node": 7}
        page = br.render(br.load(self.data_dir(large=dict(FAKE, scale="large", cluster=cl))))
        self.assertEqual(cl, self.blob_of(page)["data"]["large"]["cluster"])
        page2 = br.render(br.load(self.data_dir(large=dict(FAKE, scale="large"))))
        self.assertNotIn("cluster", self.blob_of(page2)["data"]["large"])

    def test_a_multi_task_file_must_name_its_scale_and_a_stray_suffix_is_refused(self):
        d = self.data_dir(**{"small-multi-task": dict(FAKE, scale="small", multi_task=self.MULTI)})
        page = br.render(br.load(d))
        self.assertEqual("Small, 2 engines", self.blob_of(page)["runs"][0]["label"])
        with self.assertRaises(ValueError):
            br.load(self.data_dir(**{"small-multi-task": dict(FAKE, scale="medium")}))

    def test_a_standing_domain_run_is_its_own_run_labelled_with_its_node_type(self):
        st = dict(FAKE, scale="small", standing_domain=True, instance_type="r8g.medium.search")
        page = br.render(br.load(self.data_dir(small=dict(FAKE, scale="small"), **{"small-standing": st})))
        blob = self.blob_of(page)
        self.assertEqual(["small", "small-standing"], [r["key"] for r in blob["runs"]])
        self.assertEqual("Small, standing domain, r8g.medium", blob["runs"][1]["label"])
        self.assertIn('id="small-standing"', page)
        self.assertIn("Small, standing domain, r8g.medium</h3>", page)

    def test_a_standing_run_with_an_engine_heap_says_it_in_its_label_and_facts(self):
        st = dict(FAKE, scale="small", standing_domain=True, instance_type="r8g.medium.search", engine_heap="2g")
        page = br.render(br.load(self.data_dir(**{"small-standing": st})))
        self.assertEqual("Small, standing domain, r8g.medium, 2 GB engine heap", self.blob_of(page)["runs"][0]["label"])
        self.assertIn("Engine heap <b>2 GB</b>", page)

    def test_a_standing_file_needs_its_suffix_its_scale_and_the_flag_and_nothing_else_may_carry_the_flag(self):
        st = dict(FAKE, scale="small", standing_domain=True)
        br.load(self.data_dir(**{"small-standing": st}))
        for files in ({"small-standing": dict(st, scale="medium")},        # base scale differs from the name
                      {"small-standing": dict(FAKE, scale="small")},       # suffix without the flag
                      {"small": st}):                                      # flag without the suffix
            with self.assertRaises(ValueError, msg=files):
                br.load(self.data_dir(**files))

    def test_the_data_blob_cannot_close_its_script_tag(self):
        page = br.render(br.load(self.data_dir(medium=dict(FAKE, multi_task=dict(self.MULTI, balancer="</script><b>")))))
        self.assertEqual(1, page.count('id="bench-data"'))
        self.assertEqual("</script><b>", self.blob_of(page)["data"]["medium"]["multi_task"]["balancer"])

    def test_the_page_has_no_external_resource_and_links_only_to_github_or_the_site(self):
        page = self.committed()
        page = ICON_TAG.sub("", page)   # the favicon links point at the site's own files, not an external resource
        for url in re.findall(r"https?://[^\"' <>)]+", page):
            self.assertTrue(url.startswith(("https://github.com/YANG-DB/yang-db", "https://yang-db.github.io/yang-db/")), url)
        self.assertNotRegex(page, r"(src|href)=\"//")
        self.assertNotRegex(page, r"<(img|link|iframe)\b")
        self.assertNotRegex(page, r"@import|url\(")
        self.assertEqual(1, len(re.findall(r"<script(?![^>]*application/json)[^>]*>", page)))

    def table_of(self, page):
        """{run key: {column id: (text, data-v or None)}} of the All runs table, and the column ids in order."""
        t = re.search(r'<table id="runs-table">.*?</table>', page, re.S).group(0)
        cols = re.findall(r'<th scope="col" data-col="(\w+)"', t)
        out = {}
        for tr in re.findall(r'<tr data-key="([^"]+)" data-i="\d+">(.*?)</tr>', t, re.S):
            cells = {}
            for col, attrs, inner in re.findall(r'<t[hd][^>]*data-col="(\w+)"([^>]*)>(.*?)</t[hd]>', tr[1], re.S):
                v = re.search(r'data-v="([^"]*)"', attrs)
                cells[col] = (html.unescape(re.sub(r"<[^>]+>", "", inner)), v.group(1) if v else None)
            out[tr[0]] = cells
        return cols, out

    def test_the_runs_table_has_a_row_per_run_and_the_columns_in_order(self):
        page = self.committed()
        cols, rows = self.table_of(page)
        self.assertEqual([c[0] for c in br.RUN_COLUMNS], cols)
        self.assertEqual([r["key"] for r in self.blob_of(page)["runs"]], list(rows))
        for hook in ('id="runs"', 'id="runq"', 'data-filter="kind"', 'data-filter="os"', 'data-filter="result"', 'id="runreset"', 'aria-sort="none"', f"{len(rows)} of {len(rows)} runs"):
            self.assertIn(hook, page)
        self.assertEqual(len(rows), len(re.findall(r'<a href="#run=[\w-]+" data-run="', page)))

    def test_the_runs_table_numbers_are_the_run_files_numbers_and_a_missing_field_is_a_dash_without_a_sort_value(self):
        page = self.committed()
        _, rows = self.table_of(page)
        data = self.blob_of(page)["data"]
        for key, d in data.items():
            r = rows[key]
            self.assertEqual(str(d["bulk_rows"]), r["rows"][1], key)
            self.assertEqual(br.num(d["bulk_rows"]), r["rows"][0], key)
            self.assertEqual(d["opensearch_version"], r["os"][0], key)
            self.assertEqual(str(d["checks"]["passed"]), r["passed"][1], key)
            self.assertEqual("Passed" if d["checks"]["failed"] == 0 else "Failed", r["result"][0], key)
            rps = (d.get("bulk_load") or {}).get("rows_per_second")
            if rps is None:
                self.assertEqual((br.DASH, None), r["rps"], key)
            else:
                self.assertEqual((br.num(rps), str(rps)), r["rps"], key)
            bpr = (d.get("storage") or {}).get("bytes_per_row_primary")
            self.assertEqual((br.DASH, None) if bpr is None else (br.num(bpr), str(bpr)), r["bpr"], key)
        self.assertEqual((br.DASH, None), rows["small"]["bpr"])
        self.assertEqual((br.DASH, None), rows["small"]["agg"])
        self.assertEqual(("37 of 37", "37"), rows["agg-1m-standing"]["agg"])
        self.assertEqual("Aggregation", rows["agg-1m-standing"]["kind"][0])
        self.assertEqual("Load sweep", rows["ec2-sweep-40m-standing"]["kind"][0])
        self.assertEqual((br.DASH, None), rows["ec2-sweep-40m-standing"]["rps"])   # the sweep file has no single bulk-load speed
        self.assertEqual(("8 GB", "8192"), rows["agg-1m-standing"]["heap"])
        self.assertEqual("Failed", rows["large-10m-2-standing"]["result"][0])

    def test_a_run_with_almost_nothing_has_dashes_everywhere_and_invents_no_value(self):
        d = self.data_dir(small={"schema_version": 1, "scale": "small"})
        _, rows = self.table_of(br.render(br.load(d)))
        r = rows["small"]
        self.assertEqual("Smoke", r["kind"][0])
        for c in r:
            if c not in ("run", "kind"):
                self.assertEqual((br.DASH, None), r[c], c)

    def test_the_runs_table_filters_list_only_values_the_runs_have(self):
        page = self.committed()
        _, rows = self.table_of(page)
        for col, sel in (("kind", "kind"), ("os", "os"), ("result", "result")):
            m = re.search(rf'<select data-filter="{sel}">(.*?)</select>', page, re.S).group(1)
            self.assertEqual(sorted({r[col][0] for r in rows.values() if r[col][0] != br.DASH}), re.findall(r"<option>([^<]*)</option>", m))
        self.assertEqual(1, len(re.findall(r'<input type="checkbox" data-showcol="rps" checked>', page)))
        self.assertIn('<input type="checkbox" data-showcol="heap">', page)   # off at first, the reader can turn it on

    def test_the_run_name_is_a_link_to_its_hash_and_the_page_script_sorts_dashes_last_and_sets_aria_sort(self):
        page = self.committed()
        self.assertIn('<a href="#run=small" data-run="small">Small</a>', page)
        for hook in ("aria-sort", "ascending", "descending", "history.replaceState", "hashchange", "localeCompare"):
            self.assertIn(hook, page)

    def test_the_page_parses_as_html_with_balanced_tags(self):
        void = {"meta", "br", "hr", "input", "img", "link", "path", "circle", "rect"}

        class P(html.parser.HTMLParser):
            def __init__(self):
                super().__init__()
                self.stack, self.ids, self.errors = [], [], []

            def handle_starttag(self, tag, attrs):
                a = dict(attrs)
                if "id" in a:
                    self.ids.append(a["id"])
                if tag not in void:
                    self.stack.append(tag)

            def handle_endtag(self, tag):
                if tag in void:
                    return
                if not self.stack or self.stack[-1] != tag:
                    self.errors.append((tag, self.stack[-3:]))
                else:
                    self.stack.pop()
        p = P()
        p.feed(self.committed())
        p.close()
        self.assertEqual([], p.errors)
        self.assertEqual([], p.stack)
        self.assertEqual(len(p.ids), len(set(p.ids)), "duplicate ids")

    def test_the_inline_script_passes_node_check_and_the_page_has_its_hooks(self):
        page = self.committed()
        scripts = re.findall(r"<script>\n(.*?)\n</script>", page, re.S)
        self.assertEqual(1, len(scripts))
        for hook in ("themeBtn", "bench-data", "runs-table", "cur-run", "runq", "runreset", "p-latency", "p-bulk", "p-proj", "p-conc", "p-multi", "p-compare", "p-notmeasured", "tip"):
            self.assertIn(f'id="{hook}"', page)
        for pref in ("prefers-color-scheme: light", "prefers-reduced-motion", ":focus-visible"):
            self.assertIn(pref, page)
        if not shutil.which("node"):
            self.skipTest("node is not installed")
        with tempfile.TemporaryDirectory() as d:
            f = os.path.join(d, "page.js")
            open(f, "w").write(scripts[0])
            r = subprocess.run(["node", "--check", f], capture_output=True, text=True)
            self.assertEqual(0, r.returncode, r.stderr)

    def test_the_page_prints_no_identifier_and_no_tck_or_percentage_of_the_runs(self):
        page = self.committed()
        for pat in (r"\b\d{12}\b", r"arn:", r"amazonaws", r"yangdb-smoke-", r"search-"):
            self.assertIsNone(re.search(pat, re.sub(r"https://[^\"' <]+", "", body_text(page))), pat)
        self.assertNotIn("TCK", page)


if __name__ == "__main__":
    unittest.main()
