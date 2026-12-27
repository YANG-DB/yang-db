#!/usr/bin/env python3
"""Adds labels to a pull request from its title and changed files. Adds only: never removes a label, never touches one a
human already set, never adds breaking-change or needs-decision (humans set those).

    python3 .github/scripts/pr_labels.py --repo OWNER/NAME --pr 123 [--dry-run]     # needs `gh` and GH_TOKEN
    PR_NUMBER=123 GITHUB_REPOSITORY=OWNER/NAME python3 .github/scripts/pr_labels.py   # what pr-labeler.yml does
    python3 .github/scripts/pr_labels.py --repo OWNER/NAME --backfill --from 300 --to 600 [--state merged] [--apply]

--backfill is housekeeping for old PRs, run by the maintainer with their own gh login: a dry run unless --apply, skips
PRs that already carry one of the new labels, waits out rate limits, prints the last PR done so a run can resume.

The rules are the RULES table in labels_for, derived from how PRs #561 to #601 were labelled by hand. Lessons from that:
- aws needs a path of the AWS smoke harness, workflows or benchmarks, not the one-clause docs/deploy/aws.md update that
  a feature PR makes (docs/deploy/aws.md is a file, the aws prefix below is the directory docs/deploy/aws/).
- ci needs a workflow or .github/scripts change that is the point of the PR. When the PR also changes production Java,
  an edit to an existing workflow or script (for example one more e2e step in ci.yml) is a side effect: ci is skipped
  unless the PR adds a new workflow or script file.
"""
import argparse, os, re, subprocess, sys, time

FORBIDDEN = {"breaking-change", "needs-decision"}
API_FILE_CAP = 3000   # the pull request files API stops here

PROD_JAVA = re.compile(r"(^|/)src/main/.*\.java$")
TESTS = re.compile(r"(^|/)src/test/|^docker/e2e/|^\.github/scripts/test_")
CI = re.compile(r"^(\.github/workflows/|\.github/scripts/|scripts/|\.gitignore$)")
AWS = re.compile(r"^(docs/deploy/aws/|\.github/workflows/aws-|docs/benchmarks/aws|\.github/scripts/test_aws_)")
BENCH = re.compile(r"^(docs/benchmarks/|benchmarks/)")
T_BENCH = re.compile(r"benchmark|measurement|slicing", re.I)
T_RELEASE = re.compile(r"^(release prep|post-release)|release date", re.I)
T_RESEARCH = re.compile(r"research|design note|spike|^design\b", re.I)
T_SITE = re.compile(r"^site\b", re.I)
T_DOCS = re.compile(r"^docs?\b", re.I)
T_FIX = re.compile(r"^(fix\b|fix\(|q\d+)|no longer|fails loudly", re.I)
T_FIX_ANY = re.compile(r"\bfix(es|ed)?\b", re.I)   # mid-title, but not in a feature title ("F10a ... (fixes L5)")
T_FEATURE = re.compile(r"^(f\d+|add|feat)", re.I)


def is_docs(p):
    return p.startswith("docs/") or p.lower().endswith(".md")


def labels_for(title, paths, existing=(), added=(), branch=""):
    """Labels to ADD. paths: all changed files; added: those among them that the PR creates; existing: labels now set."""
    code = [p for p in paths if not is_docs(p)]
    prod_java = any(PROD_JAVA.search(p) for p in paths)
    ci_paths = [p for p in paths if CI.search(p) and not p.startswith(".github/scripts/test_")]
    other_code = [p for p in code if not CI.search(p)]   # code that is not workflow/script/tooling
    site = bool(T_SITE.search(title))                      # "Site: ..." is docs only, whatever else it touches
    docs_title = bool(T_DOCS.search(title))                # "Docs: ..." is docs plus the aws/benchmark its paths say
    release = bool(T_RELEASE.search(title))                # poms and versions move in a release prep: it is not engine work
    quiet = site or release or docs_title
    research = bool(T_RESEARCH.search(title)) or bool(re.search(r"(^|/)(spike|research)", branch))
    fixing = bool(code) and not quiet and bool(T_FIX.search(title) or (T_FIX_ANY.search(title) and not T_FEATURE.search(title)) or re.search(r"(^|/)fix", branch))
    aws_paths = [p for p in paths if AWS.search(p)]
    if prod_java:   # a feature PR touches deploy docs on the side: only workflows and harness code count
        aws_paths = [p for p in aws_paths if not is_docs(p) or p.startswith(".github/")]
        aws_paths = [p for p in aws_paths if not p.startswith("docs/deploy/aws/") or p.endswith((".py", ".sh"))]
    rules = [   # (label, applies)
        ("docs", (bool(paths) and not code) or quiet),
        ("engine", prod_java and not release),
        # tests = test-only: when tests ride along with code the hand labels (#561 to #601) never add it
        ("tests", bool(code) and not quiet and all(TESTS.search(p) for p in code)),
        # ci = a workflow or script change that is the point of the PR; one edited ci.yml step beside other code is a
        # side effect, so it counts only if the PR has no other code or adds a new workflow or script file
        ("ci", bool(ci_paths) and not quiet and not research and (not other_code or any(p in added for p in ci_paths))),
        ("aws", bool(aws_paths) and not release and not site),
        ("benchmark", (any(BENCH.search(p) or "slice_test" in p for p in paths) or bool(T_BENCH.search(title + " " + branch)))
         and not release and not site),
        ("release", release),
        ("research", research),
        ("fixing", fixing),
        ("features", bool(code) and not quiet and not fixing and not research and bool(T_FEATURE.search(title))),
    ]
    return [label for label, applies in rules if applies and label not in existing and label not in FORBIDDEN]


NEW_LABELS = {"docs", "benchmark", "fixing", "features", "research", "release", "aws", "ci", "engine", "tests"}
SLEEP = [time.sleep]   # replaced by the tests


def gh(*args):
    """Runs gh; on a rate limit waits (until the reset time, at most 15 min) and retries, up to 5 times."""
    for attempt in range(6):
        r = subprocess.run(["gh", *args], capture_output=True, text=True)
        if r.returncode == 0:
            return r.stdout
        err = r.stderr + r.stdout
        if attempt < 5 and re.search(r"rate limit|HTTP 429", err, re.I):
            wait = min(900, 60 * (attempt + 1))
            try:
                reset = int(subprocess.run(["gh", "api", "rate_limit", "--jq", ".resources.core.reset"], capture_output=True,
                                           text=True).stdout.strip())
                wait = min(900, max(1, reset - int(time.time()) + 2))
            except ValueError:
                pass
            print(f"rate limited, waiting {wait}s", file=sys.stderr)
            SLEEP[0](wait)
            continue
        raise subprocess.CalledProcessError(r.returncode, args, r.stdout, r.stderr)


def fetch(repo, pr):
    """(title, branch, labels, paths, added, state) with state merged, closed or open; None if the number is no PR."""
    try:
        meta = gh("api", f"repos/{repo}/pulls/{pr}", "--jq",
                  '[.title, .head.ref, ([.labels[].name]|join(",")), (if .merged_at then "merged" else .state end)]|@tsv')
    except subprocess.CalledProcessError as e:
        if "404" in e.stderr or "Not Found" in e.stderr:
            return None
        raise
    title, branch, labels, state = (meta.rstrip("\n").split("\t") + ["", "", ""])[:4]
    rows = gh("api", "--paginate", f"repos/{repo}/pulls/{pr}/files", "--jq", '.[]|[.status,.filename]|@tsv').splitlines()
    files = [r.split("\t", 1) for r in rows if "\t" in r]
    paths = [f for _, f in files]
    if len(paths) >= API_FILE_CAP:
        print(f"note: PR #{pr}: the API lists at most {API_FILE_CAP} files; labelling from those {len(paths)} only")
    return title, branch, [l for l in labels.split(",") if l], paths, [f for s, f in files if s == "added"], state


def add_labels(repo, pr, labels):
    gh("api", "-X", "POST", f"repos/{repo}/issues/{pr}/labels", *[x for l in labels for x in ("-f", f"labels[]={l}")])


def backfill(repo, lo, hi, state="all", apply=False):
    """Housekeeping over old PRs lo..hi: dry run by default; skips PRs that already carry a new label.
    Always prints the last PR done (also after an error), so a run resumes with --from <last + 1>."""
    counts, last = {}, lo - 1
    try:
        for n in range(lo, hi + 1):
            got = fetch(repo, n)
            if got is not None and got[5] != "open" and (state == "all" or got[5] == state):
                title, branch, existing, paths, added, _ = got
                todo = [] if NEW_LABELS & set(existing) else labels_for(title, paths, existing, added, branch)
                if todo:
                    print(f"PR {n}: {title} -> {', '.join(todo)}", flush=True)
                    for l in todo:
                        counts[l] = counts.get(l, 0) + 1
                    if apply:
                        add_labels(repo, n, todo)
            last = n
    finally:
        print(("applied" if apply else "dry run, nothing written") + f"; last PR done: {last}; per label: {counts or 'none'}")
    return counts


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY"))
    ap.add_argument("--pr", default=os.environ.get("PR_NUMBER"))
    ap.add_argument("--dry-run", action="store_true", help="print the labels, do not add them")
    ap.add_argument("--backfill", action="store_true", help="housekeeping over old PRs (--from/--to); dry run unless --apply")
    ap.add_argument("--from", dest="lo", type=int)
    ap.add_argument("--to", dest="hi", type=int)
    ap.add_argument("--state", choices=["all", "merged", "closed"], default="all")
    ap.add_argument("--apply", action="store_true", help="with --backfill: really add the labels")
    a = ap.parse_args(argv)
    if a.backfill:
        if not a.repo or a.lo is None or a.hi is None:
            ap.error("--backfill needs --repo (or GITHUB_REPOSITORY), --from and --to")
        backfill(a.repo, a.lo, a.hi, a.state, a.apply)
        return 0
    if not a.repo or not a.pr:
        ap.error("need --repo and --pr (or GITHUB_REPOSITORY and PR_NUMBER)")
    got = fetch(a.repo, a.pr)
    if got is None:
        ap.error(f"#{a.pr} is not a pull request")
    title, branch, existing, paths, added, _ = got
    todo = labels_for(title, paths, existing, added, branch)
    print(f"PR #{a.pr}: {len(paths)} files, existing {existing or 'none'}, adding {todo or 'nothing'}")
    if todo and not a.dry_run:
        add_labels(a.repo, a.pr, todo)
    return 0


if __name__ == "__main__":
    sys.exit(main())
