#!/usr/bin/env python3
"""Tests for trace.py and the dashboard's stale logic. No network, no real transcripts or traces.

    python3 -m unittest discover -s .github/scripts -p 'test_dashboard.py'
"""
import argparse, datetime, json, os, pathlib, sys, tempfile, unittest
from unittest import mock

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import dashboard  # noqa: E402
import check_snapshot  # noqa: E402

trace = dashboard.trace  # loaded by path: the standard library also has a module named trace


def args(**kw):
    base = dict(agent="f2-paths", task="F2 paths", model="opus", status="working", step="step", next="",
                blocker="", pr="", est=None, branch="feat/f2")
    base.update(kw)
    return argparse.Namespace(**base)


class TraceTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = pathlib.Path(self.tmp.name)

    def tearDown(self):
        self.tmp.cleanup()

    def report(self, now, **kw):
        r = trace.build(args(**kw), trace.read(self.dir, kw.get("agent", "f2-paths")), now, cost=1.5)
        trace.write(self.dir, r)
        return r

    def test_write_fields_and_history(self):
        r = self.report("2026-12-06T10:00:00Z", next="write the test", est=12.0)
        on_disk = json.loads((self.dir / "f2-paths.json").read_text())
        self.assertEqual(on_disk, r)
        self.assertEqual(set(r), {"agent", "task", "model", "status", "blocker", "step", "next", "branch", "pr",
                                  "est_cost_usd", "cost_so_far_usd", "started_at", "reported_at"})
        self.assertEqual((r["started_at"], r["reported_at"], r["est_cost_usd"], r["blocker"]),
                         ("2026-12-06T10:00:00Z", "2026-12-06T10:00:00Z", 12.0, ""))
        self.assertEqual(len((self.dir / "history.jsonl").read_text().splitlines()), 1)

    def test_overwrite_keeps_started_at(self):
        self.report("2026-12-06T10:00:00Z")
        r = self.report("2026-12-06T10:07:00Z", status="blocked", blocker="needs a decision")
        self.assertEqual(r["started_at"], "2026-12-06T10:00:00Z")
        self.assertEqual(r["reported_at"], "2026-12-06T10:07:00Z")
        self.assertEqual(json.loads((self.dir / "f2-paths.json").read_text())["status"], "blocked")
        self.assertEqual(len((self.dir / "history.jsonl").read_text().splitlines()), 2)

    def test_new_task_restarts_clock(self):
        self.report("2026-12-06T10:00:00Z")
        r = self.report("2026-12-06T11:00:00Z", task="F3 profiling")
        self.assertEqual(r["started_at"], "2026-12-06T11:00:00Z")

    def test_lengths_capped_and_blocker_only_when_blocked(self):
        r = self.report("2026-12-06T10:00:00Z", task="x" * 300, step="y\n" * 80, blocker="ignored")
        self.assertLessEqual(len(r["task"]), 100)
        self.assertLessEqual(len(r["step"]), 100)
        self.assertNotIn("\n", r["step"])
        self.assertEqual(r["blocker"], "")

    def test_blocked_needs_blocker(self):
        with self.assertRaises(SystemExit), mock.patch("sys.stderr"):
            trace.parse(["--agent", "a", "--task", "t", "--model", "opus", "--status", "blocked"])

    def test_atomic_write_leaves_old_file_on_failure(self):
        self.report("2026-12-06T10:00:00Z")
        before = (self.dir / "f2-paths.json").read_text()
        with mock.patch.object(trace.os, "replace", side_effect=OSError("disk full")):
            with self.assertRaises(OSError):
                trace.write(self.dir, dict(json.loads(before), status="done"))
        self.assertEqual((self.dir / "f2-paths.json").read_text(), before)
        self.assertEqual([p.name for p in self.dir.iterdir() if p.name.startswith(".tmp-")], [])

    def test_agent_name_is_a_safe_file_name(self):
        trace.write(self.dir, dict(self.report("2026-12-06T10:00:00Z"), agent="../evil agent"))
        self.assertTrue((self.dir / "evil-agent.json").exists())


class StaleTest(unittest.TestCase):
    NOW = dashboard.utc("2026-12-06T12:00:00Z")

    def view(self, status, reported):
        return dashboard.view_status({"status": status, "reported_at": reported}, self.NOW)

    def test_working_recent(self):
        self.assertEqual(self.view("working", "2026-12-06T11:55:00Z"), ("working", ""))

    def test_working_old_is_stale(self):
        self.assertEqual(self.view("working", "2026-12-06T11:35:00Z"), ("stale", "stale (no report for 25 min)"))

    def test_done_and_blocked_never_stale(self):
        self.assertEqual(self.view("done", "2026-12-05T11:00:00Z")[0], "done")
        self.assertEqual(self.view("blocked", "2026-12-05T11:00:00Z")[0], "blocked")

    def test_read_traces_order_and_collapse(self):
        with tempfile.TemporaryDirectory() as d:
            for name, status, t in [("a", "done", "2026-12-06T09:00:00Z"), ("b", "working", "2026-12-06T11:59:00Z"),
                                    ("c", "blocked", "2026-12-06T11:00:00Z"), ("d", "working", "2026-12-06T10:00:00Z")]:
                pathlib.Path(d, name + ".json").write_text(json.dumps({"agent": name, "status": status,
                                                                       "reported_at": t}))
            pathlib.Path(d, "broken.json").write_text("{")
            rows = dashboard.read_traces(d, self.NOW)
        self.assertEqual([(r["agent"], r["view"]) for r in rows],
                         [("c", "blocked"), ("d", "stale"), ("b", "working"), ("a", "done")])
        self.assertEqual([r["collapsed"] for r in rows], [False, False, False, True])


class TrendsTest(unittest.TestCase):
    def scan(self):
        # (t, model, usd, session, branch, (input, output, cache read, cache write))
        calls = [(100, "opus", 2.0, "s", "b", (10, 20, 300, 40)), (150, "sonnet", 1.0, "s", "b", (1, 2, 3, 4)),
                 (250, "opus", 4.0, "s", "b", (5, 5, 5, 5))]
        return {"calls": calls, "stamps": [100, 150, 250]}

    def test_window_tokens_and_models(self):
        w = dashboard.window(self.scan(), 50, 200)
        self.assertEqual(w["tokens"], {"input": 11, "output": 22, "cache_read": 303, "cache_write": 44})
        self.assertEqual((w["cost"], w["by_model"], w["calls"]), (3.0, {"opus": 2.0, "sonnet": 1.0}, 2))
        self.assertEqual(dashboard.window(self.scan(), 200, 300)["tokens"]["cache_read"], 5)

    def test_window_empty(self):
        w = dashboard.window(self.scan(), 1000, 2000)
        self.assertEqual((w["cost"], w["calls"], sum(w["tokens"].values())), (0, 0, 0))

    def card(self, v, cost, calls, prs, hours):
        return {"version": v, "date": "2026-12-01T00:00:00Z", "tasks": [{}] * prs,
                "window": {"cost": cost, "by_model": {"opus": cost}, "calls": calls, "active_h": hours,
                           "tokens": {"input": 1, "output": 2, "cache_read": 3, "cache_write": 4}}}

    def test_trends_order_filter_and_ratios(self):
        cards = [self.card("0.10.0", 10.0, 5, 4, 2.0), self.card("0.7.0", 9.0, 5, 1, 1.0),
                 self.card("0.9.0", 6.0, 3, 0, 0.0), self.card("0.8.0", 3.0, 0, 2, 1.0)]
        out = dashboard.trends(cards)
        self.assertEqual([r["version"] for r in out], ["0.9.0", "0.10.0"])  # numeric order; 0.7 and no-call 0.8 out
        self.assertEqual((out[0]["cost_per_pr"], out[0]["cost_per_h"]), (None, None))
        self.assertEqual((out[1]["cost_per_pr"], out[1]["cost_per_h"], out[1]["prs"]), (2.5, 5.0, 4))
        self.assertEqual(out[1]["tokens"]["cache_read"], 3)

    def test_trends_coverage_from_history(self):
        cards = [self.card("0.9.0", 6.0, 3, 1, 1.0), self.card("0.10.0", 10.0, 5, 4, 2.0)]
        out = dashboard.trends(cards, coverage={"0.10.0": {"line": 57.7}, "0.8.0": {"line": 1.0}})
        self.assertEqual([r["coverage"] for r in out], [None, 57.7])  # not measured stays None, never invented
        self.assertEqual({r["coverage"] for r in dashboard.trends(cards)}, {None})
        self.assertIsNone(dashboard.trends(cards, coverage={"0.9.0": {"line": None}})[0]["coverage"])

    def test_trends_empty(self):
        self.assertEqual(dashboard.trends([]), [])


class SnapshotTest(unittest.TestCase):
    def data(self, root):
        return {"generated_at": "2026-12-06T10:00:00Z", "releases": [],
                "sources": {"traces": f"{root}/.claude/traces", "transcripts_found": True},
                "agents": {"traces": [{"agent": "a", "reported_at": "2026-12-06T09:00:00Z", "view": "working",
                                       "task": f"edit {root}/docs/x.md for /Users/jdoe/proj by jdoe@example.com"}],
                           "no_trace": []}}

    def test_snapshot_flags_and_scrubs(self):
        now = 1796551200
        out = dashboard.snapshot(self.data("/Volumes/X/yang"), now, "/Volumes/X/yang", home="/Users/jdoe", user="jdoe",
                                 merged=["292", "290"])
        self.assertIs(out["snapshot"], True)
        self.assertEqual(out["snapshot_at"], dashboard.iso(now))
        self.assertEqual(out["merged_prs"], [290, 292])
        self.assertEqual(out["agents"]["traces"][0]["as_of"], "2026-12-06T09:00:00Z")
        self.assertEqual(out["sources"]["traces"], ".claude/traces")
        text = json.dumps(out)
        for bad in ("/Volumes", "/Users", "jdoe", "example.com"):
            self.assertNotIn(bad, text)
        self.assertIn("edit docs/x.md", text)

    def test_write_snapshot_file(self):
        with tempfile.TemporaryDirectory() as d:
            dash = mock.Mock(root=pathlib.Path(d))
            dash.data.return_value = self.data(d)
            out = pathlib.Path(d) / "docs" / "dashboard" / "data.json"
            with mock.patch.object(dashboard, "merges", return_value=[{"pr": "5"}]):
                dashboard.write_snapshot(dash, out, now=1796551200)
            got = json.loads(out.read_text())
            self.assertTrue(got["snapshot"])
            self.assertEqual(got["merged_prs"], [5])
            self.assertNotIn(d, out.read_text())


class CheckSnapshotTest(unittest.TestCase):
    NOW = datetime.datetime(2026, 12, 6, 12, 0, tzinfo=datetime.timezone.utc)

    def write(self, d, at, prs=("292",), merged=()):
        p = pathlib.Path(d) / "data.json"
        p.write_text(json.dumps({"snapshot_at": at, "merged_prs": list(merged),
                                 "releases": [{"tasks": [{"pr": x} for x in prs]}]}))
        return p

    def test_missing(self):
        with tempfile.TemporaryDirectory() as d:
            self.assertEqual(len(check_snapshot.check(pathlib.Path(d) / "none.json", self.NOW, 292)), 1)

    def test_ok(self):
        with tempfile.TemporaryDirectory() as d:
            self.assertEqual(check_snapshot.check(self.write(d, "2026-12-06T11:00:00Z"), self.NOW, 292), [])

    def test_merged_prs_field_counts(self):
        with tempfile.TemporaryDirectory() as d:
            self.assertEqual(check_snapshot.check(self.write(d, "2026-12-06T11:00:00Z", (), [291, 292]), self.NOW, 292), [])

    def test_old(self):
        with tempfile.TemporaryDirectory() as d:
            w = check_snapshot.check(self.write(d, "2026-11-20T11:00:00Z"), self.NOW, 292)
            self.assertEqual(len(w), 1)
            self.assertIn("days old", w[0])

    def test_latest_pr_not_listed(self):
        with tempfile.TemporaryDirectory() as d:
            w = check_snapshot.check(self.write(d, "2026-12-06T11:00:00Z"), self.NOW, 293)
            self.assertIn("#293", w[0])

    def test_corrupt(self):
        with tempfile.TemporaryDirectory() as d:
            p = pathlib.Path(d) / "data.json"
            p.write_text("{nope")
            self.assertEqual(len(check_snapshot.check(p, self.NOW, None)), 1)


if __name__ == "__main__":
    unittest.main()
