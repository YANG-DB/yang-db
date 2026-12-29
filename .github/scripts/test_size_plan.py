#!/usr/bin/env python3
"""Tests of docs/deploy/aws/smoke/size_plan.py: measured bytes per row into a row count for a target size, and the 85% watermark."""
import contextlib, io, json, os, sys, tempfile, unittest

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
sys.path.insert(0, os.path.join(ROOT, "docs", "deploy", "aws", "smoke"))
import size_plan as sp  # noqa: E402

GB = 1024 ** 3


class SizePlan(unittest.TestCase):
    def test_rows_are_the_target_bytes_divided_by_the_measured_bytes_per_row(self):
        p = sp.plan(100, 64)
        self.assertEqual(100 * GB // 64, p["rows"])
        self.assertEqual(p["rows"] * 64, p["primary_bytes"])
        self.assertEqual(p["primary_bytes"], p["total_bytes"])
        self.assertIsNone(p["fits"])

    def test_replicas_multiply_the_total_and_a_total_target_divides_by_the_copies(self):
        p = sp.plan(100, 64, replicas=1)
        self.assertEqual(2 * p["primary_bytes"], p["total_bytes"])
        t = sp.plan(100, 64, replicas=1, target_is_total=True)
        self.assertEqual(p["rows"] // 2, t["rows"])
        self.assertLessEqual(t["total_bytes"], 100 * GB)

    def test_primary_plus_replica_must_fit_in_85_percent_of_nodes_times_volume(self):
        ok = sp.plan(100, 70, replicas=1, nodes=3, volume_gb=100)   # 200 GB of 255 GB
        self.assertTrue(ok["fits"])
        self.assertEqual(int(3 * 100 * GB * 0.85), ok["watermark_bytes"])
        self.assertEqual(ok["watermark_bytes"] - ok["total_bytes"], ok["free_after_watermark_bytes"])
        no = sp.plan(100, 70, replicas=1, nodes=2, volume_gb=100)   # 200 GB of 170 GB
        self.assertFalse(no["fits"])
        self.assertLess(no["free_after_watermark_bytes"], 0)

    def test_a_figure_that_was_not_measured_or_cannot_be_planned_from_is_refused(self):
        for args in ((100, None), (100, 0), (100, -1), (0, 64), (100, 64, -1), (100, "70")):
            with self.assertRaises(ValueError, msg=str(args)):
                sp.plan(*args)
        with self.assertRaises(ValueError):
            sp.plan(10, 64, replicas=3, nodes=3, volume_gb=100)

    def results_file(self, storage):
        path = os.path.join(tempfile.mkdtemp(), "results.json")
        self.addCleanup(lambda: os.path.exists(path) and os.remove(path))
        json.dump({"storage": storage}, open(path, "w"))
        return path

    def test_the_bytes_per_row_and_replicas_come_from_a_results_file_and_a_null_storage_is_not_measured(self):
        path = self.results_file({"bytes_per_row_primary": 69.7, "replicas": 1})
        self.assertEqual((69.7, 1), sp.from_results(path))
        for bad in (None, {}, {"bytes_per_row_primary": None}):
            with self.assertRaises(ValueError, msg=str(bad)):
                sp.from_results(self.results_file(bad))

    def run_main(self, *argv):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = sp.main(list(argv))
        return code, out.getvalue(), err.getvalue()

    def test_the_command_prints_rows_and_exits_1_when_the_plan_does_not_fit(self):
        code, out, _ = self.run_main("--target-gb", "100", "--bytes-per-row", "70", "--replicas", "1", "--nodes", "3", "--volume-gb", "100")
        self.assertEqual(0, code)
        self.assertIn("rows to load:", out)
        self.assertIn("fits", out)
        code, out, _ = self.run_main("--target-gb", "100", "--bytes-per-row", "70", "--replicas", "1", "--nodes", "2", "--volume-gb", "100")
        self.assertEqual(1, code)
        self.assertIn("DOES NOT FIT", out)

    def test_the_command_refuses_a_results_file_with_no_measured_storage_with_exit_2(self):
        code, out, err = self.run_main("--target-gb", "100", "--from-results", self.results_file(None))
        self.assertEqual((2, ""), (code, out))
        self.assertIn("not measured", err)

    def test_the_command_json_output_and_the_replicas_of_the_results_file(self):
        path = self.results_file({"bytes_per_row_primary": 64.0, "replicas": 1})
        code, out, _ = self.run_main("--target-gb", "1", "--from-results", path, "--json")
        self.assertEqual(0, code)
        self.assertEqual(1, json.loads(out)["replicas"])
        self.assertEqual(GB // 64, json.loads(out)["rows"])


    def test_a_decimal_target_counts_gigabytes_of_a_billion_bytes_and_the_volumes_stay_in_gib(self):
        p = sp.plan(100, 71.4, unit=sp.DECIMAL_GB)
        self.assertEqual(int(100 * 10 ** 9 // 71.4), p["rows"])
        self.assertAlmostEqual(1.4e9, p["rows"], delta=2e6)
        self.assertEqual(100 * GB // 64, sp.plan(100, 64)["rows"], "the default stays GiB")
        w = sp.plan(100, 71.4, nodes=3, volume_gb=250, unit=sp.DECIMAL_GB)
        self.assertEqual(int(3 * 250 * GB * 0.85), w["watermark_bytes"])
        self.assertTrue(w["fits"])
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            self.assertEqual(0, sp.main(["--target-gb", "100", "--decimal", "--bytes-per-row", "71.4", "--nodes", "3", "--volume-gb", "250"]))
        self.assertIn("rows to load: 1,400,560,224", out.getvalue())
        self.assertIn("primary on disk: 100.0 GB", out.getvalue())


if __name__ == "__main__":
    unittest.main()
