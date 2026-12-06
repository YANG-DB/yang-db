#!/usr/bin/env python3
"""Tests for trace.py and the dashboard's stale logic. No network, no real transcripts or traces.

    python3 -m unittest discover -s .github/scripts -p 'test_dashboard.py'
"""
import argparse, json, os, pathlib, sys, tempfile, unittest
from unittest import mock

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import dashboard  # noqa: E402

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


if __name__ == "__main__":
    unittest.main()
