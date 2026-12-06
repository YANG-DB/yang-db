#!/usr/bin/env python3
"""Soft check of the committed dashboard snapshot (docs/dashboard/data.json): warns, never fails.

Warns when the file is missing, snapshot_at is older than 7 days, or the latest merged PR number (from
`git log --merges`) is not listed in it. Prints GitHub `::warning::` annotations. Always exits 0.

    python3 .github/scripts/check_snapshot.py [--file docs/dashboard/data.json]
"""
import argparse, datetime, json, pathlib, re, subprocess, sys

MAX_AGE_DAYS = 7


def latest_merged_pr(root):
    """The highest PR number in the merge commits' subjects ('Merge pull request #N', or '(#N)' for squashes)."""
    try:
        out = subprocess.run(["git", "log", "--merges", "--format=%s", "-200"], cwd=root, capture_output=True,
                             text=True, timeout=30).stdout
    except (OSError, subprocess.SubprocessError):
        return None
    nums = [int(n) for n in re.findall(r"#(\d+)", out)]
    return max(nums) if nums else None


def listed_prs(data):
    return {str(p) for p in data.get("merged_prs", [])} | {str(t["pr"]) for c in data.get("releases", []) for t in c.get("tasks", []) if t.get("pr")}


def check(path, now, latest_pr):
    """A list of warning messages (empty when the snapshot is fine)."""
    path = pathlib.Path(path)
    if not path.is_file():
        return [f"{path} is missing: run `python3 .github/scripts/dashboard.py --snapshot` and commit it"]
    try:
        data = json.loads(path.read_text())
        at = datetime.datetime.strptime(data["snapshot_at"], "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=datetime.timezone.utc)
    except (OSError, ValueError, KeyError, TypeError):
        return [f"{path} is unreadable or has no valid snapshot_at: regenerate it with dashboard.py --snapshot"]
    out = []
    age = now - at
    if age > datetime.timedelta(days=MAX_AGE_DAYS):
        out.append(f"dashboard snapshot is {age.days} days old (limit {MAX_AGE_DAYS}): run dashboard.py --snapshot")
    if latest_pr is not None and str(latest_pr) not in listed_prs(data):
        out.append(f"dashboard snapshot does not list the latest merged PR #{latest_pr}: run dashboard.py --snapshot")
    return out


def main():
    root = pathlib.Path(__file__).resolve().parents[2]
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--file", default=str(root / "docs" / "dashboard" / "data.json"))
    a = ap.parse_args()
    warnings = check(a.file, datetime.datetime.now(datetime.timezone.utc), latest_merged_pr(root))
    for w in warnings:
        print(f"::warning title=Dashboard snapshot::{w}")
    if not warnings:
        print("dashboard snapshot ok")
    return 0


if __name__ == "__main__":
    sys.exit(main())
