#!/usr/bin/env python3
"""An agent reports its status in one command; the local dashboard (dashboard.py) reads the reports.

    python3 .github/scripts/trace.py --agent f2-paths --task "F2 variable-length paths" --model opus \\
        --status working --step "writing the planner test" [--next ...] [--blocker ...] [--pr URL] [--est 30]

Writes <main checkout>/.claude/traces/<agent>.json (overwritten on each report, atomically) and appends the same
report as one line to .claude/traces/history.jsonl. The main checkout's .claude/ is used also when the agent runs in
a worktree (if its sandbox refuses that, the worktree's own .claude/traces/, which the dashboard reads too). Fills in reported_at, started_at (kept from the agent's earlier report while the task is the same), the
branch, and cost_so_far_usd: agent_cost.py's total for all sessions since the start day, API-equivalent, not a bill.
Python 3 standard library only.
"""
import argparse, datetime, json, os, pathlib, re, subprocess, sys, tempfile

STATUSES = ("working", "done", "blocked")
LIMITS = {"task": 100, "step": 100, "next": 100, "blocker": 120}


def git(*args):
    try:
        return subprocess.run(["git", *args], capture_output=True, text=True, timeout=10).stdout.strip()
    except (OSError, subprocess.SubprocessError):
        return ""


def traces_dir():
    common = git("rev-parse", "--path-format=absolute", "--git-common-dir")
    root = pathlib.Path(common).parent if common else pathlib.Path.cwd()
    return root / ".claude" / "traces"


def safe_name(agent):
    return re.sub(r"[^A-Za-z0-9._-]", "-", agent).strip(".-") or "agent"


def now_iso():
    return datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def one_line(s, n):
    s = " ".join((s or "").split())
    return s if len(s) <= n else s[:n - 1] + "…"


def cost_since(day):
    """agent_cost.py's total since day, or '' when it can't be computed."""
    try:
        sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
        import agent_cost
        days, _ = agent_cost.collect(agent_cost.transcripts_dir(), since=day)
        return round(sum(c["usd"] for c in days.values()), 2)
    except Exception:  # no transcripts, not a git checkout: the field stays empty, never invented
        return ""


def build(args, previous, now, cost=None):
    """The report dict for args, given the agent's previous report (or None)."""
    task = one_line(args.task, LIMITS["task"])
    started = now
    if previous and previous.get("task") == task and previous.get("started_at"):
        started = previous["started_at"]
    if cost is None:
        cost = cost_since(started[:10])
    return {
        "agent": args.agent,
        "task": task,
        "model": args.model,
        "status": args.status,
        "blocker": one_line(args.blocker, LIMITS["blocker"]) if args.status == "blocked" else "",
        "step": one_line(args.step, LIMITS["step"]),
        "next": one_line(args.next, LIMITS["next"]),
        "branch": args.branch if args.branch is not None else git("rev-parse", "--abbrev-ref", "HEAD"),
        "pr": args.pr or "",
        "est_cost_usd": args.est if args.est is not None else "",
        "cost_so_far_usd": cost,
        "started_at": started,
        "reported_at": now,
    }


def write(directory, report):
    """Atomically replace <directory>/<agent>.json and append the report to history.jsonl."""
    directory = pathlib.Path(directory)
    directory.mkdir(parents=True, exist_ok=True)
    target = directory / (safe_name(report["agent"]) + ".json")
    fd, tmp = tempfile.mkstemp(dir=directory, prefix=".tmp-", suffix=".json")
    try:
        with os.fdopen(fd, "w") as f:
            json.dump(report, f, indent=1)
            f.write("\n")
        os.replace(tmp, target)
    except BaseException:
        if os.path.exists(tmp):
            os.unlink(tmp)
        raise
    with open(directory / "history.jsonl", "a") as h:
        h.write(json.dumps(report, separators=(",", ":")) + "\n")
    return target


def read(directory, agent):
    try:
        return json.loads((pathlib.Path(directory) / (safe_name(agent) + ".json")).read_text())
    except (OSError, ValueError):
        return None


def parse(argv):
    ap = argparse.ArgumentParser(description="Report an agent's status to the local dashboard.")
    ap.add_argument("--agent", required=True, help="agent name, also the file name")
    ap.add_argument("--task", required=True, help="the task, <=100 chars")
    ap.add_argument("--model", required=True, help="opus | sonnet | haiku | fable")
    ap.add_argument("--status", required=True, choices=STATUSES)
    ap.add_argument("--step", default="", help="what it is doing now, <=100 chars")
    ap.add_argument("--next", default="", help="the next step, <=100 chars")
    ap.add_argument("--blocker", default="", help="why it is blocked, <=120 chars (only with --status blocked)")
    ap.add_argument("--pr", default="", help="PR URL")
    ap.add_argument("--est", type=float, help="estimated cost of the task, USD")
    ap.add_argument("--branch", help="default: the current git branch")
    ap.add_argument("--dir", help="traces folder (default: <main checkout>/.claude/traces)")
    a = ap.parse_args(argv)
    if a.status == "blocked" and not a.blocker.strip():
        ap.error("--status blocked needs --blocker")
    return a


def main(argv=None):
    a = parse(argv)
    d = pathlib.Path(a.dir) if a.dir else traces_dir()
    report = build(a, read(d, a.agent), now_iso())
    try:
        write(d, report)
    except OSError:
        # a worktree agent's sandbox may refuse the main checkout: use the worktree's own .claude/traces/, which the
        # dashboard also reads (<main checkout>/.claude/worktrees/*/.claude/traces/)
        top = git("rev-parse", "--show-toplevel")
        if a.dir or not top or pathlib.Path(top) / ".claude" / "traces" == d:
            raise
        d = pathlib.Path(top) / ".claude" / "traces"
        write(d, build(a, read(d, a.agent), report["reported_at"], report["cost_so_far_usd"]))
    print(f"trace: {report['agent']} {report['status']}")


if __name__ == "__main__":
    main()
