#!/usr/bin/env python3
"""Decides whether a pull request changes only documentation that the heavy CI jobs never read.

    python3 .github/scripts/docs_only.py --event pull_request --base main     # prints docs_only=true|false
    python3 .github/scripts/docs_only.py ... >> "$GITHUB_OUTPUT"

The "changes" job of ci.yml runs this; "Build & test" and "Docker e2e" are skipped when it says true (a skipped job
counts as passing for the required checks). It fails closed: anything unexpected (not a pull request, no changed files,
a git error) prints false, so the full run happens.

A path may be skipped only if it is under docs/ and no test, build step or e2e step reads it. The evidence for each
exclusion is in the comment block of ci.yml and in test_docs_only.py (which checks the excluded files still exist).
"""
import argparse, subprocess, sys

DOCS = "docs/"
# Read by Maven tests, the Maven build (resources), the e2e or the smoke rehearsal: a change here runs everything.
READ_BY_CI_PREFIXES = (
    "docs/spec/",         # V1QuerySchemaTest, V1TextPrinterTest, V1RulesTest, ProfileScopeTest, fuse-model/pom.xml (resources), doc_queries.py, cypher_coverage.py
    "docs/tutorial/",     # load_tutorial.py (csv), doc_queries.py (cypher-return.md), OpenApiSchemasTest (social ontology), examples/dragons/ext/pom.xml (csv), V1QuerySchemaTest (query-lifecycle.md)
    "docs/examples/",     # doc_queries.py (search/otel data.js, search-tutorial/index.html), record_example_pages.py
    "docs/map/",          # record_example_pages.py (recorded.js)
    "docs/deploy/",       # smoke_checks.py, balancer.sh (the ci.yml rehearsal steps), test_aws_smoke.py, test_benchmark_report.py, fgac-role.json
    "docs/benchmarks/",   # benchmark_report.py --check (docs/benchmarks/aws)
)
READ_BY_CI_FILES = (
    "docs/info/components/query_language.md",   # V1QuerySchemaTest (its V1 examples)
    "docs/coverage-badge.json",                  # diff_coverage.py baseline, written by pages.yml
)


def skippable(path):
    return path.startswith(DOCS) and not path.startswith(READ_BY_CI_PREFIXES) and path not in READ_BY_CI_FILES


def docs_only(paths):
    """True when there is at least one changed path and every one is skippable."""
    return bool(paths) and all(skippable(p) for p in paths)


def changed_paths(base):
    # --no-renames: a file moved out of docs/ lists its old path too, so a rename can't hide a code change
    out = subprocess.run(["git", "diff", "--name-only", "--no-renames", f"origin/{base}...HEAD"],
                         capture_output=True, text=True, check=True).stdout
    return [p for p in out.split("\n") if p]


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--event", required=True)
    ap.add_argument("--base", default="main")
    a = ap.parse_args(argv)
    result = False
    if a.event == "pull_request":
        try:
            paths = changed_paths(a.base)
            result = docs_only(paths)
            print(f"{len(paths)} changed files, docs only: {result}", file=sys.stderr)
            for p in paths:
                if not skippable(p):
                    print(f"  runs the full CI: {p}", file=sys.stderr)
                    break
        except Exception as e:  # fail closed
            print(f"cannot tell, running everything: {e}", file=sys.stderr)
    print(f"docs_only={'true' if result else 'false'}")


if __name__ == "__main__":
    main(sys.argv[1:])
