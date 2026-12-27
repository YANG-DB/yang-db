#!/usr/bin/env python3
"""Tests for docs_only.py (the allow-list of the CI docs-only skip). No network.

    python3 -m unittest discover -s .github/scripts -p 'test_docs_only.py'
"""
import pathlib, re, subprocess, sys, unittest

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
            self.assertEqual(out.split(), ["docs_only=false", "scripts_only=false"])

    def test_git_error_fails_closed(self):
        out = subprocess.run([sys.executable, str(HERE / "docs_only.py"), "--event", "pull_request", "--base", "no-such-branch"],
                             capture_output=True, text=True, check=True).stdout
        self.assertEqual(out.split(), ["docs_only=false", "scripts_only=false"])


# Scripts-only class. Evidence (read out of ci.yml and the code, see the ci.yml comment block):
#   NOT skippable, read by a rehearsal/e2e step: smoke_checks.py (ci.yml "AWS smoke checks, rehearsal" and "two-engine
#     rehearsal" run it), log_tail.py (smoke_checks.py:86 imports it), sigv4_call.py (smoke_checks.py:124 imports it),
#     balancer.sh (ci.yml two-engine rehearsal), fgac-role.json (smoke_checks.py role_body, test_aws_smoke.py).
#   Skippable: test_aws_smoke.py (run only by the Python step of "Build & test"), aws-smoke.yml (read only by
#     test_aws_smoke.py; workflow_dispatch only), smoke.sh and teardown.sh (test_aws_smoke.py; no ci.yml step runs
#     them), README.md (no reader), benchmarks/report/* and docs/benchmarks/** (benchmark_report.py --check and its
#     test; no Maven test or e2e step reads them).
SCRIPTS_ONLY_PATHS = [
    ".github/scripts/test_aws_smoke.py", ".github/workflows/aws-smoke.yml",
    "docs/deploy/aws/smoke/README.md", "docs/deploy/aws/smoke/smoke.sh", "docs/deploy/aws/smoke/teardown.sh",
    "benchmarks/report/benchmark_report.py", "benchmarks/report/page.css", "benchmarks/report/page.js",
    "benchmarks/report/test_benchmark_report.py", "benchmarks/report/gcp_report.py", "benchmarks/report/test_gcp_report.py",
    "docs/benchmarks/aws.html", "docs/benchmarks/gcp.html", "docs/benchmarks/aws/small.json", "docs/benchmarks/SIZING_1TB.md",
]
NOT_SCRIPTS_ONLY = [
    "docs/deploy/aws/smoke/smoke_checks.py", "docs/deploy/aws/smoke/log_tail.py", "docs/deploy/aws/smoke/sigv4_call.py",
    "docs/deploy/aws/smoke/balancer.sh", "docs/deploy/aws/fgac-role.json", "docs/deploy/aws.md",
    ".github/workflows/ci.yml", ".github/workflows/release.yml", ".github/scripts/docs_only.py",
    ".github/scripts/test_docs_only.py", ".github/scripts/coverage.sh",
    "fuse-service/src/main/java/A.java", "fuse-service/pom.xml", "pom.xml", "docker/e2e/doc_queries.py",
    "docker/Dockerfile", "benchmarks/engine/bench.py", "benchmarks/engine/baseline.json", "docs/spec/v1/rules.md",
    "clients/python/pyproject.toml",
]


class ScriptsOnlyTest(unittest.TestCase):
    def test_every_allow_listed_pattern_matches_existing_files(self):
        tracked = subprocess.run(["git", "ls-files"], capture_output=True, text=True, check=True,
                                 cwd=HERE.parent.parent).stdout.split("\n")
        for f in do.SCRIPTS_ONLY_FILES:
            self.assertIn(f, tracked, f + " moved: update docs_only.py and this test")
        for pre in do.SCRIPTS_ONLY_PREFIXES:
            self.assertTrue(any(t.startswith(pre) for t in tracked), pre + " matches no file")
        for p in SCRIPTS_ONLY_PATHS:
            self.assertIn(p, tracked, p)

    def test_listed_paths_are_scripts_only_when_alone(self):
        for p in SCRIPTS_ONLY_PATHS:
            self.assertTrue(do.scripts_only([p]), p)

    def test_unsafe_paths_are_not_scripts_only(self):
        for p in NOT_SCRIPTS_ONLY:
            self.assertFalse(do.scripts_only([p]), p)
            self.assertFalse(do.scripts_only(["docs/index.html", p]), p)
            self.assertFalse(do.scripts_only([".github/scripts/test_aws_smoke.py", p]), p)

    def test_rehearsal_files_are_in_neither_class(self):
        for p in ["docs/deploy/aws/smoke/smoke_checks.py", "docs/deploy/aws/smoke/balancer.sh", "docs/deploy/aws/fgac-role.json"]:
            self.assertFalse(do.skippable(p) or do.scripts_skippable(p), p)

    def test_docs_mixed_with_scripts_is_scripts_only(self):
        self.assertTrue(do.scripts_only(["docs/index.html", "benchmarks/report/page.css"]))

    def test_docs_only_pr_is_not_scripts_only(self):
        self.assertFalse(do.scripts_only(["docs/index.html"]))
        self.assertTrue(do.docs_only(["docs/index.html"]))

    def test_one_unlisted_file_runs_everything(self):
        self.assertFalse(do.scripts_only(["benchmarks/report/page.css", "docs/deploy/aws/smoke/smoke_checks.py"]))
        self.assertFalse(do.scripts_only([]))

    def test_the_two_classes_never_overlap(self):
        for paths in (["docs/index.html"], ["benchmarks/report/page.js"], ["docs/index.html", "docs/benchmarks/aws.html"]):
            self.assertFalse(do.docs_only(paths) and do.scripts_only(paths), paths)


class RoadmapCardsTest(unittest.TestCase):
    """The site's "Where the project is heading" section: one compact card per item, details behind it."""

    def test_every_roadmap_card_has_title_summary_and_details(self):
        import re
        html = (HERE.parent.parent / "docs" / "index.html").read_text()
        road = html[html.index('<div class="road">'):html.index("Full plan: ")]
        cards = re.findall(r'<li class="rcard">(.*?)</li>', road, re.S)
        self.assertEqual(len(re.findall(r"<li\b", road)), len(cards), "every item must be an rcard")
        self.assertGreaterEqual(len(cards), 40, "the section lost items")
        ids = []
        for c in cards:
            title = re.search(r'<span class="rt">(.+?)</span>', c, re.S)
            summ = re.search(r'<span class="rs">(.+?)</span>', c, re.S)
            more = re.search(r'<div class="rmore" id="([^"]+)">(.+)</div>', c, re.S)
            self.assertTrue(title and title.group(1).strip(), c[:80])
            self.assertTrue(summ and 0 < len(summ.group(1)) <= 110, "one short line: " + c[:80])
            self.assertTrue(more and len(more.group(2).strip()) > 10, "details missing: " + c[:80])
            self.assertIn('aria-controls="%s"' % more.group(1), c)
            ids.append(more.group(1))
        self.assertEqual(len(ids), len(set(ids)), "duplicate card ids")
        for group in ("done", "next", "idea"):
            self.assertIn('<div class="%s">' % group, road)


class SiteIconLinksTest(unittest.TestCase):
    """docs/ is a project site (host/yang-db/), so an icon href must be relative and name a file that exists."""

    def test_icon_hrefs_are_relative_and_exist(self):
        docs = HERE.parent.parent / "docs"
        tag = re.compile(r'<link\b[^>]*\brel="(?:icon|apple-touch-icon)"[^>]*>')
        seen = 0
        for page in docs.rglob("*.html"):
            for t in tag.findall(page.read_text(encoding="utf-8", errors="replace")):
                href = re.search(r'href="([^"]*)"', t).group(1)
                seen += 1
                self.assertFalse(href.startswith("/"), "%s: root-absolute icon href %s" % (page, href))
                if not re.match(r"[a-z]+:|data:", href):
                    self.assertTrue((page.parent / href).is_file(), "%s: icon %s does not exist" % (page, href))
        self.assertGreater(seen, 0)


if __name__ == "__main__":
    unittest.main()
