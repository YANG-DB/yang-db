#!/usr/bin/env python3
"""Tests for pr_labels.py (the rules of the pr-labeler workflow). No network.

    python3 -m unittest discover -s .github/scripts -p 'test_pr_labels.py'
"""
import os, pathlib, sys, unittest

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import pr_labels as pl  # noqa: E402

JAVA = "fuse-core/src/main/java/org/yangdb/A.java"
JTEST = "fuse-core/src/test/java/org/yangdb/ATest.java"


def L(title, paths, existing=(), added=(), branch=""):
    return set(pl.labels_for(title, paths, existing, added, branch))


class RuleTest(unittest.TestCase):
    def test_docs_when_every_path_is_docs_or_markdown(self):
        self.assertEqual(L("Docs batch", ["docs/index.html", "docs/revival/ROADMAP.md", "CLAUDE.md"]), {"docs"})

    def test_one_code_path_is_not_docs(self):
        self.assertNotIn("docs", L("Notes", ["docs/a.md", ".github/workflows/ci.yml"]))

    def test_engine_for_production_java_only(self):
        self.assertIn("engine", L("X", [JAVA]))
        self.assertNotIn("engine", L("X", [JTEST]))

    def test_tests_label(self):
        for p in [JTEST, "docker/e2e/run.sh", ".github/scripts/test_style_guard.py"]:
            self.assertIn("tests", L("X", [p]), p)
        self.assertNotIn("tests", L("X", ["docs/a.md"]))
        self.assertNotIn("tests", L("X", [JAVA, JTEST]))

    def test_ci_for_workflow_or_script_change(self):
        for p in [".github/workflows/x.yml", ".github/scripts/y.py", "scripts/z.sh"]:
            self.assertIn("ci", L("X", [p]), p)

    def test_test_file_alone_is_not_ci(self):
        self.assertNotIn("ci", L("X", [".github/scripts/test_docs_only.py"]))

    def test_ci_skipped_for_side_edit_of_ci_yml_beside_java(self):
        self.assertNotIn("ci", L("Q9 x", [JAVA, ".github/workflows/ci.yml"]))
        self.assertIn("ci", L("Q9 x", [JAVA, ".github/workflows/new.yml"], added=[".github/workflows/new.yml"]))

    def test_aws_needs_harness_workflow_or_benchmark_path(self):
        for p in ["docs/deploy/aws/smoke/smoke.sh", ".github/workflows/aws-smoke.yml", "docs/benchmarks/aws/run.json"]:
            self.assertIn("aws", L("X", [p]), p)
        self.assertNotIn("aws", L("X", ["docs/deploy/aws.md"]))
        self.assertNotIn("aws", L("X", [JAVA, "docs/deploy/aws.md"]))

    def test_benchmark_by_path_or_title(self):
        self.assertIn("benchmark", L("X", ["benchmarks/engine/a.json"]))
        self.assertIn("benchmark", L("X", ["docs/benchmarks/a.html"]))
        self.assertIn("benchmark", L("Slice shards", [JAVA]) | L("Add slicing run", [JAVA]))
        self.assertIn("benchmark", L("A measurement script", ["a.py"]))
        self.assertNotIn("benchmark", L("Add parser", [JAVA]))

    def test_release_by_title(self):
        for t in ["Release prep 0.21.0", "Post-release: tidy", "Fix the release date"]:
            self.assertIn("release", L(t, ["docs/a.md"]), t)
        self.assertNotIn("release", L("Add release notes page", ["docs/a.md"]))

    def test_research_by_title(self):
        for t in ["Research note on graphs", "Design note: caches", "Spike: new planner"]:
            self.assertIn("research", L(t, ["docs/a.md"]), t)

    def test_fixing_by_title_and_branch_needs_code(self):
        for t in ["Fix scroll clear", "Q51: scroll", "Refused clear no longer fails", "Query fails loudly"]:
            self.assertIn("fixing", L(t, [JAVA]), t)
        self.assertIn("fixing", L("Scroll clear", [JAVA], branch="fix/scroll-clear"))
        self.assertNotIn("fixing", L("Fix typos", ["docs/a.md"]))

    def test_features_by_title_needs_code_and_not_fixing(self):
        for t in ["F12: python client", "Add labeler", "feat: x"]:
            self.assertIn("features", L(t, [JAVA]), t)
        self.assertNotIn("features", L("Add page", ["docs/a.md"]))
        self.assertNotIn("features", L("Scroll fix", [JAVA]))


class SafetyTest(unittest.TestCase):
    def test_never_adds_human_only_labels(self):
        got = L("Breaking: needs decision, fix", [JAVA, JTEST])
        self.assertFalse(got & pl.FORBIDDEN)
        self.assertEqual(pl.FORBIDDEN, {"breaking-change", "needs-decision"})

    def test_no_duplicate_add_and_human_labels_kept(self):
        self.assertEqual(L("Docs", ["docs/a.md"], existing=["docs"]), set())
        self.assertNotIn("engine", L("Fix x", [JAVA], existing=["engine"]))
        out = pl.labels_for("Fix x", [JAVA], ["breaking-change", "bug"])
        self.assertNotIn("breaking-change", out)

    def test_never_removes(self):
        out = pl.labels_for("Docs", ["docs/a.md"], ["fixing", "ci"])
        self.assertEqual(out, ["docs"])   # docs is added; nothing is ever removed

    def test_no_paths_adds_no_code_labels(self):
        self.assertEqual(L("Add x", []), set())

    def test_each_label_once_and_known(self):
        out = pl.labels_for("Fix benchmark slicing", [JAVA, JTEST, "benchmarks/a.json"])
        self.assertEqual(len(out), len(set(out)))


class HandLabelledTest(unittest.TestCase):
    def test_docs_only_batch(self):
        self.assertEqual(L("Docs batch: roadmap and site", ["docs/index.html", "docs/revival/ROADMAP.md", "docs/dashboard/data.json"]), {"docs"})

    def test_java_tests_and_one_aws_clause(self):
        got = L("Q54: keep connections alive", [JAVA, JTEST, "docs/deploy/aws.md", "docs/index.html"], branch="fix/q54")
        self.assertEqual(got, {"engine", "fixing"})   # tests ride along: not labelled, as by hand

    def test_feature_with_ci_yml_step(self):
        got = L("F40: new operator", [JAVA, JTEST, "docker/e2e/run.sh", ".github/workflows/ci.yml"])
        self.assertEqual(got, {"engine", "features"})

    def test_aws_harness_pr(self):
        got = L("Add AWS slicing benchmark run", [".github/workflows/aws-smoke.yml", ".github/scripts/test_aws_smoke.py",
                                                  "docs/deploy/aws/smoke/slice_test.py"])
        self.assertEqual(got, {"aws", "ci", "benchmark", "features"})   # the workflow edit is the point (no other code)


    def test_new_aws_workflow_is_ci_and_aws(self):
        got = L("AWS smoke: new workflow", [".github/workflows/aws-new.yml", "docs/deploy/aws/smoke/new.sh"],
                added=[".github/workflows/aws-new.yml"])
        self.assertEqual(got, {"aws", "ci"})

    def test_site_and_docs_titles_are_docs_only_whatever_else_they_touch(self):
        got = L("Site: relative favicon links", ["docs/index.html", ".github/scripts/x.py", "docs/benchmarks/aws.html"], branch="fix/site")
        self.assertEqual(got, {"docs"})

    def test_release_prep_with_poms_is_not_engine(self):
        got = L("Release prep 0.21.0", ["pom.xml", "fuse-core/src/main/java/A.java", "docs/releases/v1.md"])
        self.assertEqual(got, {"release", "docs"})

    def test_test_only_pr_is_tests(self):
        self.assertEqual(L("Cover x", [JTEST, "docker/e2e/test_x.py"]), {"tests"})

    def test_spike_is_research_not_feature(self):
        self.assertEqual(L("F35.3b slicing spike", ["docs/deploy/aws/smoke/slice_test.py", "docs/deploy/aws/smoke/ec2.sh", ".github/scripts/test_aws_smoke.py",
                            ".github/workflows/aws-engine-ec2-smoke.yml"]), {"research", "benchmark", "aws"})

    def test_deploy_doc_on_the_side_of_java_is_not_aws(self):
        self.assertNotIn("aws", L("F1 x", [JAVA, "docs/deploy/aws/smoke/README.md", "docs/deploy/aws/Dockerfile"]))

    def test_release_prep(self):
        self.assertEqual(L("Release prep 0.21.0", ["docs/releases/v0.21.0.md", "docs/index.html"]), {"release", "docs"})

    def test_workflow_pr(self):
        got = L("CI: label new pull requests", [".github/workflows/pr-labeler.yml", ".github/scripts/pr_labels.py"])
        self.assertEqual(got, {"ci"})


class MainTest(unittest.TestCase):
    def test_main_adds_only_the_missing_labels(self):
        calls = []
        orig = (pl.gh, pl.fetch)
        pl.fetch = lambda repo, pr: ("Fix x", "b", ["docs"], [JAVA], [], "open")
        pl.gh = lambda *a: calls.append(a) or ""
        try:
            pl.main(["--repo", "o/r", "--pr", "7"])
            pl.main(["--repo", "o/r", "--pr", "7", "--dry-run"])
        finally:
            pl.gh, pl.fetch = orig
        self.assertEqual(len(calls), 1)
        self.assertEqual(calls[0][:3], ("api", "-X", "POST"))
        self.assertIn("repos/o/r/issues/7/labels", calls[0])
        self.assertEqual(calls[0][-3:], ("labels[]=engine", "-f", "labels[]=fixing"))


class FakeGh:
    """Stands in for pl.gh and pl.fetch: PRs is {n: (title, labels, paths, state)}; records pr edit calls."""
    def __init__(self, prs):
        self.prs, self.edits = prs, []

    def fetch(self, repo, n):
        if n not in self.prs:
            return None
        title, labels, paths, state = self.prs[n]
        return title, "b", labels, paths, [], state

    def gh(self, *a):
        self.edits.append(a)
        return ""


class BackfillTest(unittest.TestCase):
    PRS = {1: ("Fix a", [], [JAVA], "merged"), 2: ("Docs", ["docs"], ["docs/a.md"], "merged"),
           3: ("Docs b", ["bug"], ["docs/b.md"], "closed"), 4: ("Add c", [], [JAVA], "open")}

    def run_backfill(self, **kw):
        fake = FakeGh(self.PRS)
        orig = (pl.gh, pl.fetch)
        pl.gh, pl.fetch = fake.gh, fake.fetch
        try:
            counts = pl.backfill("o/r", 1, 6, **kw)
        finally:
            pl.gh, pl.fetch = orig
        return fake, counts

    def test_dry_run_writes_nothing(self):
        fake, counts = self.run_backfill()
        self.assertEqual(fake.edits, [])
        self.assertEqual(counts, {"engine": 1, "fixing": 1, "docs": 1})

    def test_apply_edits_and_skips_labelled_open_and_missing(self):
        fake, _ = self.run_backfill(apply=True)
        self.assertEqual([e[3] for e in fake.edits], ["repos/o/r/issues/1/labels", "repos/o/r/issues/3/labels"])   # 2 is labelled, 4 is open, 5-6 are no PRs

    def test_state_filter(self):
        _, counts = self.run_backfill(state="closed")
        self.assertEqual(counts, {"docs": 1})

    def test_main_backfill_flags_default_to_dry_run(self):
        fake = FakeGh(self.PRS)
        orig = (pl.gh, pl.fetch)
        pl.gh, pl.fetch = fake.gh, fake.fetch
        try:
            pl.main(["--repo", "o/r", "--backfill", "--from", "1", "--to", "3"])
            self.assertEqual(fake.edits, [])
            pl.main(["--repo", "o/r", "--backfill", "--from", "1", "--to", "3", "--apply"])
        finally:
            pl.gh, pl.fetch = orig
        self.assertEqual(len(fake.edits), 2)


class RateLimitTest(unittest.TestCase):
    def test_gh_waits_and_retries_on_rate_limit(self):
        import subprocess as sp
        from unittest import mock
        results = [sp.CompletedProcess([], 1, "", "HTTP 403: API rate limit exceeded"),
                   sp.CompletedProcess([], 0, "reset?", ""), sp.CompletedProcess([], 0, "ok", "")]
        sleeps = []
        with mock.patch.object(pl.subprocess, "run", side_effect=results), mock.patch.object(pl, "SLEEP", [sleeps.append]):
            self.assertEqual(pl.gh("api", "x"), "ok")
        self.assertEqual(len(sleeps), 1)

    def test_permission_403_fails_fast(self):
        import subprocess as sp
        from unittest import mock
        sleeps = []
        with mock.patch.object(pl.subprocess, "run", return_value=sp.CompletedProcess([], 1, "", "HTTP 403: Resource not accessible")), \
                mock.patch.object(pl, "SLEEP", [sleeps.append]):
            with self.assertRaises(sp.CalledProcessError):
                pl.gh("api", "x")
        self.assertEqual(sleeps, [])

    def test_last_pr_done_is_printed_after_an_error(self):
        import io, contextlib
        fake = FakeGh({1: ("Fix a", [], [JAVA], "merged")})
        def boom(repo, n):
            if n == 2:
                raise RuntimeError("x")
            return fake.fetch(repo, n)
        orig = (pl.gh, pl.fetch)
        pl.gh, pl.fetch = fake.gh, boom
        out = io.StringIO()
        try:
            with contextlib.redirect_stdout(out), self.assertRaises(RuntimeError):
                pl.backfill("o/r", 1, 5)
        finally:
            pl.gh, pl.fetch = orig
        self.assertIn("last PR done: 1", out.getvalue())

    def test_other_errors_raise_without_waiting(self):
        import subprocess as sp
        from unittest import mock
        sleeps = []
        with mock.patch.object(pl.subprocess, "run", return_value=sp.CompletedProcess([], 1, "", "boom")), \
                mock.patch.object(pl, "SLEEP", [sleeps.append]):
            with self.assertRaises(sp.CalledProcessError):
                pl.gh("api", "x")
        self.assertEqual(sleeps, [])


class WorkflowTriggerTest(unittest.TestCase):
    """This repository's Actions policy refuses pull_request_target: a workflow on it ends in startup_failure."""

    def setUp(self):
        self.text = (HERE.parent / "workflows" / "pr-labeler.yml").read_text()
        self.on = self.text.split("\non:", 1)[1].split("\npermissions:", 1)[0]

    def test_labeler_runs_on_pull_request_not_pull_request_target(self):
        self.assertIn("pull_request:", self.on)
        self.assertNotIn("pull_request_target", self.on)

    def test_labeler_skips_pull_requests_from_forks(self):
        self.assertIn("github.event.pull_request.head.repo.full_name == github.repository", self.text)


if __name__ == "__main__":
    unittest.main()
