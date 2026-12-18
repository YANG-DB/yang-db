#!/usr/bin/env python3
"""Tests for docs_only.py (the allow-list of the CI docs-only skip). No network.

    python3 -m unittest discover -s .github/scripts -p 'test_docs_only.py'
"""
import pathlib, subprocess, sys, unittest

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import docs_only as do  # noqa: E402

# docs files that a test, the Maven build or the e2e reads (found by reading them out of the code, see ci.yml)
READ_BY_CI = [
    "docs/spec/v1/query.schema.json", "docs/spec/v1/rules.md", "docs/spec/v1/README.md", "docs/spec/profile.schema.json",
    "docs/spec/cypher-coverage.yml",
    "docs/tutorial/sample/dragons/cypher-return.md", "docs/tutorial/architecture/query-lifecycle.md",
    "docs/tutorial/sample/dragons/csv/Fire.csv",
    "docs/examples/search/data.js", "docs/examples/otel/data.js", "docs/examples/search-tutorial/index.html",
    "docs/info/components/query_language.md", "docs/coverage-badge.json",
    "docs/deploy/aws/smoke/smoke_checks.py", "docs/deploy/aws/smoke/balancer.sh", "docs/deploy/aws/fgac-role.json",
]


class DocsOnlyTest(unittest.TestCase):
    def test_every_file_a_ci_step_reads_is_not_skippable(self):
        tracked = set(subprocess.run(["git", "ls-files", "docs"], capture_output=True, text=True, check=True,
                                     cwd=HERE.parent.parent).stdout.split("\n"))
        for p in READ_BY_CI:
            self.assertIn(p, tracked, p + " moved: update this list and docs_only.py")
            self.assertFalse(do.skippable(p), p)

    def test_plain_docs_are_skippable(self):
        for p in ["docs/index.html", "docs/revival/ROADMAP.md", "docs/revival/KNOWN_ISSUES.md", "docs/info/python-client.md",
                  "docs/dashboard/data.json", "docs/releases/v0.18.0.md", "docs/coverage-history.json"]:
            self.assertTrue(do.skippable(p), p)

    def test_docs_only_pr(self):
        self.assertTrue(do.docs_only(["docs/index.html", "docs/revival/STATUS.md"]))

    def test_one_code_file_runs_everything(self):
        self.assertFalse(do.docs_only(["docs/index.html", "fuse-model/src/main/java/A.java"]))

    def test_one_read_docs_file_runs_everything(self):
        self.assertFalse(do.docs_only(["docs/index.html", "docs/tutorial/sample/dragons/csv/Fire.csv"]))

    def test_benchmarks_dir_runs_everything(self):
        self.assertFalse(do.docs_only(["docs/index.html", "benchmarks/engine/baseline.json"]))
        self.assertFalse(do.docs_only(["benchmarks/report/benchmark_report.py"]))

    def test_no_changed_files_runs_everything(self):
        self.assertFalse(do.docs_only([]))

    def test_non_docs_markdown_is_not_skippable(self):
        for p in ["README.MD", "CLAUDE.md", "docker/README.md", "clients/python/README.md", ".github/workflows/ci.yml",
                  "docsx/a.md"]:
            self.assertFalse(do.skippable(p), p)

    def test_other_events_print_false(self):
        for event in ["push", "workflow_dispatch"]:
            out = subprocess.run([sys.executable, str(HERE / "docs_only.py"), "--event", event],
                                 capture_output=True, text=True, check=True).stdout
            self.assertEqual(out.strip(), "docs_only=false")

    def test_git_error_fails_closed(self):
        out = subprocess.run([sys.executable, str(HERE / "docs_only.py"), "--event", "pull_request", "--base", "no-such-branch"],
                             capture_output=True, text=True, check=True).stdout
        self.assertEqual(out.strip(), "docs_only=false")


if __name__ == "__main__":
    unittest.main()
