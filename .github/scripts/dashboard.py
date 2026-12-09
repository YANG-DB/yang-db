#!/usr/bin/env python3
"""A local, live dashboard of the Claude agents working on this repository.

    python3 .github/scripts/dashboard.py [--port 8765] [--dir <transcripts folder>]
    open http://127.0.0.1:8765/

Serves docs/dashboard/index.html at / and a JSON snapshot at /api/data, on 127.0.0.1 only. Trace files are read on
every request (the page polls every 10 s); everything else is rebuilt at most every 30 s. Sources:
  - the agents' own reports in <main checkout>/.claude/traces/*.json (written by .github/scripts/trace.py);
  - docs/revival/ROADMAP.md, KNOWN_ISSUES.md and agents/EFFICIENCY.md;
  - git tags and merge commits, and `gh` (releases, open PRs and their CI) when it is installed and logged in;
  - the local Claude Code transcripts, priced with agent_cost.py, for completed releases and for sessions that
    wrote no trace. Only numbers, timestamps, branch names and a task title (<=100 chars) are kept from them, in
    memory: no transcript text is written to disk or served.
Costs are API-equivalent list prices, not a bill. Python 3 standard library only.
"""
import argparse, bisect, collections, datetime, glob, http.server, json, os, pathlib, re, subprocess, sys, threading, time

import importlib.util

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import agent_cost  # noqa: E402  (PRICES, transcript discovery, pricing)


def _load(name, file):
    spec = importlib.util.spec_from_file_location(name, pathlib.Path(__file__).resolve().parent / file)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


trace = _load("yangdb_trace", "trace.py")  # by path: the standard library also has a module named trace

HERE = pathlib.Path(__file__).resolve().parent
CACHE_S = 30
STALE_MIN = 10        # a 'working' agent with no report for longer is shown as stale
DONE_COLLAPSE_MIN = 60
GAP_S = 600           # gaps under 10 min count as active time
ID = r"(?:[FQRSAL]\d+(?:\.\d+)?[a-z]?|\d+\.\d+[a-z]?)"
SIZE_RE = re.compile(r"\*\((small[–-]medium|medium[–-]large|small|medium|large)\b[^)]*\)\*")


def utc(ts):
    """epoch seconds for an ISO time (with Z or an offset), or None."""
    if not ts:
        return None
    try:
        return datetime.datetime.fromisoformat(str(ts).replace("Z", "+00:00")).timestamp()
    except ValueError:
        return None


def iso(t):
    return datetime.datetime.fromtimestamp(t, datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ") if t else None


def run(cmd, cwd=None, timeout=15):
    try:
        p = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True, timeout=timeout)
        return p.stdout if p.returncode == 0 else None
    except (OSError, subprocess.SubprocessError):
        return None


def plain(s, n=None):
    """Markdown to one line of plain text."""
    s = re.sub(r"\[([^\]]+)\]\([^)]*\)", r"\1", s)
    s = re.sub(r"[*`]", "", s)
    s = " ".join(s.split())
    return s if n is None or len(s) <= n else s[:n - 1] + "…"


def active_seconds(stamps):
    """Sum of the gaps under GAP_S between sorted timestamps."""
    return sum(b - a for a, b in zip(stamps, stamps[1:]) if b - a < GAP_S)


# ---------------------------------------------------------------- trace files (panels a, b, c)

def view_status(report, now):
    """(status, note) shown for a trace report: a 'working' report older than STALE_MIN is 'stale'."""
    status = report.get("status") or "unknown"
    t = utc(report.get("reported_at"))
    if t is None:
        return status, "no reported_at"
    age = (now - t) / 60
    if status == "working" and age > STALE_MIN:
        return "stale", f"stale (no report for {int(age)} min)"
    return status, ""


def trace_dirs(main):
    """The main checkout's traces folder, then those of worktrees whose sandbox kept them from writing to it."""
    main = pathlib.Path(main)
    return [main] + sorted(pathlib.Path(p) for p in glob.glob(str(main.parent / "worktrees" / "*" / ".claude" / "traces")))


def read_traces(directories, now):
    """Reports from the folder(s), the newest per agent, blocked first, then stale, working, done."""
    if isinstance(directories, (str, pathlib.Path)):
        directories = [directories]
    files = [f for d in directories for f in sorted(glob.glob(str(pathlib.Path(d) / "*.json")))]
    latest = {}
    for f in files:
        try:
            r = json.loads(pathlib.Path(f).read_text())
        except (OSError, ValueError):
            continue
        if not isinstance(r, dict):
            continue
        r = {k: r.get(k) for k in ("agent", "task", "model", "status", "blocker", "step", "next", "branch", "pr",
                                   "est_cost_usd", "cost_so_far_usd", "started_at", "reported_at")}
        r["view"], r["note"] = view_status(r, now)
        t = utc(r["reported_at"])
        r["age_min"] = round((now - t) / 60, 1) if t else None
        r["collapsed"] = r["view"] == "done" and (r["age_min"] or 0) > DONE_COLLAPSE_MIN
        prev = latest.get(r["agent"])
        if prev is None or (utc(r["reported_at"]) or 0) > (utc(prev["reported_at"]) or 0):
            latest[r["agent"]] = r
    out = list(latest.values())
    order = {"blocked": 0, "stale": 1, "working": 2, "done": 3}
    out.sort(key=lambda r: (order.get(r["view"], 4), r["age_min"] if r["age_min"] is not None else 1e9))
    return out


def read_history(directories):
    rows = []
    for d in directories:
        try:
            for line in open(pathlib.Path(d) / "history.jsonl", errors="ignore"):
                try:
                    rows.append(json.loads(line))
                except ValueError:
                    pass
        except OSError:
            pass
    rows.sort(key=lambda h: h.get("reported_at") or "")
    return rows


# ---------------------------------------------------------------- transcripts (panel e, and the no-trace fallback)

def first_text(m):
    c = m.get("content")
    if isinstance(c, str):
        return c
    if isinstance(c, list):
        for b in c:
            if isinstance(b, dict) and b.get("type") == "text":
                return b.get("text", "")
    return ""


def scan_transcripts(base):
    """{'calls': [(t, model, usd, session, branch)] sorted by t, 'stamps': sorted record times,
        'sessions': {session: summary}}; a call's last item is its (input, output, cache read, cache write) tokens;
        nothing but numbers, branch names and a <=100-char title is kept."""
    seen, calls, stamps, sessions = set(), [], [], {}
    for f, sub in agent_cost.transcript_files(base):
        key = pathlib.Path(f).stem if not sub else pathlib.Path(f).parent.parent.name + "/" + pathlib.Path(f).stem
        s = {"session": key, "kind": "subagent" if sub else "main", "title": None, "ai_title": None, "models":
             collections.Counter(), "cost": 0.0, "first": None, "last": None, "branch": None, "prs": set(),
             "worktree": False, "stamps": []}
        meta = pathlib.Path(f[:-len(".jsonl")] + ".meta.json")
        if meta.exists():
            try:
                mj = json.loads(meta.read_text())
                s["ai_title"] = plain(mj.get("description") or "", 100) or None
                s["worktree"] = bool(mj.get("worktreePath"))
            except (OSError, ValueError):
                pass
        if "--claude-worktrees-" in f:
            s["worktree"] = True
        for line in open(f, errors="ignore"):
            try:
                o = json.loads(line)
            except ValueError:
                continue
            t = utc(o.get("timestamp"))
            if t:
                s["stamps"].append(t)
            if o.get("gitBranch"):
                s["branch"] = o["gitBranch"]
            typ = o.get("type")
            if typ == "ai-title" and o.get("aiTitle"):
                s["ai_title"] = plain(o["aiTitle"], 100)
            elif typ == "pr-link" and o.get("prNumber"):
                s["prs"].add(str(o["prNumber"]))
            m = o.get("message")
            if not isinstance(m, dict):
                continue
            if typ == "user" and s["title"] is None:
                txt = first_text(m).strip()
                if txt and not txt.startswith("<"):
                    s["title"] = plain(txt, 100)
            if not m.get("usage"):
                continue
            k = (m.get("id"), o.get("requestId"))
            if k in seen:
                continue
            seen.add(k)
            try:
                cost = agent_cost.call_cost(m)
            except KeyError:
                continue
            if not cost or not t:
                continue
            calls.append((t, m["model"], cost[0], key, o.get("gitBranch") or "", cost[1:]))
            s["models"][m["model"]] += cost[0]
            s["cost"] += cost[0]
        st = sorted(s["stamps"])
        if not st:
            continue
        s["first"], s["last"], s["active_s"] = st[0], st[-1], active_seconds(st)
        stamps.extend(st)
        del s["stamps"]
        sessions[key] = s
    calls.sort()
    stamps.sort()
    return {"calls": calls, "stamps": stamps, "sessions": sessions}


def window(scan, t0, t1):
    """Cost by model, calls and active hours of every session with records in (t0, t1]."""
    calls = scan["calls"]
    i, j = bisect.bisect_right(calls, (t0, "￿")), bisect.bisect_right(calls, (t1, "￿"))
    by, tok = collections.Counter(), [0, 0, 0, 0]
    for c in calls[i:j]:
        by[c[1]] += c[2]
        tok = [x + y for x, y in zip(tok, c[5])]
    st = scan["stamps"]
    a, b = bisect.bisect_right(st, t0), bisect.bisect_right(st, t1)
    return {"cost": round(sum(by.values()), 2), "by_model": {k: round(v, 2) for k, v in by.most_common()},
            "calls": j - i, "active_h": round(active_seconds(st[a:b]) / 3600, 1),
            "tokens": dict(zip(("input", "output", "cache_read", "cache_write"), tok))}


def trends(cards, since="0.8.0", coverage=None):
    """Per-release series for the Trends panel, oldest first: releases from `since` on whose window has API calls.
    cost per PR counts the PRs merged in the window (None when there are none), cost per active hour likewise.
    coverage is docs/coverage-history.json's "releases" (F37.3): each entry gets that release's line coverage or None."""
    out, coverage = [], coverage or {}
    for c in sorted(cards, key=lambda c: vkey(c["version"])):
        w = c["window"]
        if vkey(c["version"]) < vkey(since) or not w["calls"]:
            continue
        prs = len(c["tasks"])
        out.append({"version": c["version"], "date": c["date"], "cost": w["cost"], "by_model": w["by_model"],
                    "tokens": w["tokens"], "calls": w["calls"], "prs": prs, "active_h": w["active_h"],
                    "cost_per_pr": round(w["cost"] / prs, 2) if prs else None,
                    "cost_per_h": round(w["cost"] / w["active_h"], 2) if w["active_h"] else None,
                    "coverage": (coverage.get(c["version"]) or {}).get("line")})
    return out


def calls_summary(calls):
    if not calls:
        return None
    by = collections.Counter()
    for c in calls:
        by[c[1]] += c[2]
    return {"cost": round(sum(by.values()), 2), "by_model": {k: round(v, 2) for k, v in by.most_common()},
            "active_min": round(active_seconds(sorted(c[0] for c in calls)) / 60)}


# ---------------------------------------------------------------- docs parsers

def parse_units(efficiency):
    """({size: units}, $/unit on known code, $/unit for new territory) from EFFICIENCY.md, with its defaults."""
    units = {"small": 1, "small–medium": 2, "medium": 3, "medium–large": 5, "large": 8}
    for name, n in re.findall(r"(small[–-]medium|medium[–-]large|small|medium|large) = (\d+)", efficiency):
        units[name.replace("-", "–")] = int(n)
    known, new = 5.5, 10.0
    m = re.search(r"\$(\d+(?:\.\d+)?)[–-](\d+(?:\.\d+)?) per unit\*?\*? for work on code", efficiency)
    if m:
        known = (float(m.group(1)) + float(m.group(2))) / 2
    m = re.search(r"\$(\d+(?:\.\d+)?) per unit\*?\*? for new", efficiency)
    if m:
        new = float(m.group(1))
    return units, known, new


ITEM_RE = re.compile(r"^(\s*)- \[([ xX])\] (.*)$")


def parse_roadmap(text):
    """{'items': {id: item}, 'plan': [release rows], 'released': [{version, date, items}]}."""
    lines = text.splitlines()
    entries = []  # checkbox lines: indent, checked, text (with continuation lines), id
    for n, line in enumerate(lines):
        m = ITEM_RE.match(line)
        if m:
            body = m.group(3)
            idm = re.match(r"(?:\*\*)?(" + ID + r")\b", body)
            entries.append({"indent": len(m.group(1)), "checked": m.group(2) != " ", "text": body,
                            "id": idm.group(1) if idm else None, "line": n + 1})
        elif entries and line.startswith(" ") and line.strip() and not line.strip().startswith(("- ", "|", "#")):
            if n > 0 and (ITEM_RE.match(lines[n - 1]) or lines[n - 1].startswith(" ")):
                entries[-1]["text"] += " " + line.strip()
    items = {}
    for i, e in enumerate(entries):
        kids = []
        for f in entries[i + 1:]:
            if f["indent"] <= e["indent"]:
                break
            kids.append(f)
        if not e["id"] or e["id"] in items:
            continue
        size = SIZE_RE.search(e["text"])
        title = re.match(r"(?:\*\*)?" + re.escape(e["id"]) + r"\*?\*?\s*(.*)", e["text"]).group(1)
        bold = re.match(r"\s*\*\*(.+?)\*\*", title)
        title = bold.group(1) if bold else title
        items[e["id"]] = {"id": e["id"], "checked": e["checked"], "title": plain(title, 140),
                          "text": plain(e["text"], 600), "size": size.group(1).replace("-", "–") if size else None,
                          "line": e["line"], "kids_done": sum(k["checked"] for k in kids), "kids": len(kids),
                          "pending": [plain(k["text"], 140) for k in kids if not k["checked"]][:12]}
    plan, released = [], []
    sec = re.search(r"^## Release plan.*?$(.*?)^## ", text, re.M | re.S)
    if sec:
        for row in sec.group(1).splitlines():
            cells = [c.strip() for c in row.strip().strip("|").split("|")]
            if len(cells) >= 3:
                v = re.search(r"(\d+\.\d+\.\d+|later)", cells[0])
                if v:
                    plan.append({"version": v.group(1), "theme": plain(cells[1]), "items_text": plain(cells[2]),
                                 "ids": expand_ids(cells[2])})
    for m in re.finditer(r"^## Release (\d+\.\d+\.\d+) ✅([^\n]*)$(.*?)(?=^## |\Z)", text, re.M | re.S):
        d = re.search(r"\d{4}-\d{2}-\d{2}", m.group(2))
        its = [plain(x.group(3), 400) for x in (ITEM_RE.match(l) for l in join_items(m.group(3))) if x]
        released.append({"version": m.group(1), "date": d.group(0) if d else None, "items": its})
    return {"items": items, "plan": plan, "released": released}


def join_items(block):
    """The block's checkbox items, each with its continuation lines joined."""
    out = []
    for line in block.splitlines():
        if ITEM_RE.match(line):
            out.append(line)
        elif out and line.startswith(" ") and line.strip():
            out[-1] += " " + line.strip()
    return out


def expand_ids(cell):
    """Item ids named in a release-plan cell, ranges such as F35.1–F35.4 expanded."""
    ids = []
    for m in re.finditer(r"\b([FQRS])(\d+)(?:\.(\d+))?(?:[–-]\1?(\d+)\.(\d+))?|\b(\d+\.\d+)\b(?!\.)", cell):
        if m.group(6):
            if not re.match(r"\d+\.\d+\.\d+", cell[m.start():]):
                ids.append(m.group(6))
            continue
        p, major, minor, _, end = m.group(1), m.group(2), m.group(3), m.group(4), m.group(5)
        if minor and end:
            ids += [f"{p}{major}.{k}" for k in range(int(minor), int(end) + 1)]
        else:
            ids.append(f"{p}{major}" + (f".{minor}" if minor else ""))
    return list(dict.fromkeys(ids))


def parse_known_issues(text):
    out = []
    for m in re.finditer(r"^### (\w+) — (.*?) · \**([^*\n]*)\**(.*)$", text, re.M):
        if re.match(r"\s*open", m.group(3), re.I):
            out.append({"id": m.group(1), "title": plain(m.group(2), 120)})
    return out


def rule_model(text):
    """The model CLAUDE.md's rules assign to a task, from its text, with the reason."""
    t = text.lower()
    named = re.search(r"\b(opus|sonnet|haiku)\b", t)
    if named:
        return named.group(1), "named in the item"
    if re.search(r"design|debug|root cause|planner|translat|executor|cursor|path|query answer|correct|new territory", t):
        return "opus", "design / planner / executors"
    if re.search(r"\bdocs?\b|tutorial|release|notes|example page|e2e|tests? to|bump|site|guide|page", t):
        return "sonnet", "docs / release / e2e / tests to spec"
    if re.search(r"inventory|census|grep|watch|log scrap|link check", t):
        return "haiku", "search / inventory"
    return "opus", "default"


def estimate(item, units, known, new):
    if not item or not item.get("size"):
        return None
    u = units.get(item["size"], 0)
    rate = new if re.search(r"new territory|new subsystem", item.get("text", ""), re.I) else known
    return {"units": u, "usd": round(u * rate, 2), "rate": rate, "size": item["size"]}


def item_progress(item):
    if not item:
        return 0, 0
    if item["kids"]:
        return item["kids_done"], item["kids"]
    return (1 if item["checked"] else 0), 1


# ---------------------------------------------------------------- git / gh

def vkey(v):
    return tuple(int(x) for x in v.split("."))


def releases(root):
    """[(version, epoch)] of vX.Y.Z releases: from gh when it works, else git tags (date of the tagged commit)."""
    out = {}
    gh = run(["gh", "release", "list", "--limit", "100", "--json", "tagName,publishedAt"], cwd=root, timeout=10)
    if gh:
        try:
            for r in json.loads(gh):
                m = re.fullmatch(r"v(\d+\.\d+\.\d+)", r.get("tagName") or "")
                if m and utc(r.get("publishedAt")) and utc(r["publishedAt"]) > 0:
                    out[m.group(1)] = utc(r["publishedAt"])
        except ValueError:
            pass
    tags = run(["git", "for-each-ref", "refs/tags", "--format=%(refname:short) %(*committerdate:iso-strict) "
                "%(committerdate:iso-strict)"], cwd=root) or ""
    for line in tags.splitlines():
        parts = line.split()
        m = re.fullmatch(r"v(\d+\.\d+\.\d+)", parts[0]) if parts else None
        if m and m.group(1) not in out and len(parts) > 1:
            out[m.group(1)] = utc(parts[1])
    return sorted(((v, t) for v, t in out.items() if t), key=lambda x: x[1])


def merges(root):
    """[{pr, branch, title, t}] merge commits of pull requests on main."""
    ref = "origin/main" if run(["git", "rev-parse", "--verify", "-q", "origin/main"], cwd=root) else "HEAD"
    log = run(["git", "log", ref, "--merges", "--format=%cI%x1f%s%x1f%b%x1e"], cwd=root, timeout=30) or ""
    out = []
    for rec in log.split("\x1e"):
        f = rec.strip("\n").split("\x1f")
        if len(f) < 3:
            continue
        m = re.match(r"Merge pull request #(\d+) from [^/\s]+/(\S+)", f[1])
        if m:
            out.append({"pr": m.group(1), "branch": m.group(2), "title": plain(f[2].strip().split("\n")[0] or f[1], 120),
                        "t": utc(f[0])})
    return out


def open_prs(root):
    """Open PRs with their CI verdict, or None when gh isn't available."""
    out = run(["gh", "pr", "list", "--state", "open", "--json", "number,title,headRefName,url,statusCheckRollup"],
              cwd=root, timeout=10)
    if out is None:
        return None
    try:
        prs = json.loads(out)
    except ValueError:
        return None
    res = []
    for p in prs:
        checks = p.get("statusCheckRollup") or []
        bad = [c.get("name") or c.get("context") for c in checks
               if (c.get("conclusion") or c.get("state") or "").upper() in ("FAILURE", "ERROR", "TIMED_OUT", "CANCELLED",
                                                                              "ACTION_REQUIRED")]
        res.append({"number": p.get("number"), "title": plain(p.get("title") or "", 100), "branch": p.get("headRefName"),
                    "url": p.get("url"), "failing": bad})
    return res


# ---------------------------------------------------------------- snapshot

class Dashboard:
    def __init__(self, root, transcripts, traces):
        self.root, self.transcripts, self.traces = pathlib.Path(root), transcripts, pathlib.Path(traces)
        self.lock, self.cached, self.cached_at = threading.Lock(), None, 0

    def read(self, rel):
        try:
            return (self.root / rel).read_text()
        except OSError:
            return ""

    def data(self):
        """The snapshot: repository and transcript data rebuilt at most every CACHE_S, trace files read every call."""
        with self.lock:
            if self.cached is None or time.time() - self.cached_at > CACHE_S:
                self.cached, self.cached_at = self.build(time.time()), time.time()
            return with_traces(self.cached, read_traces(trace_dirs(self.traces), time.time()))

    def build(self, now):
        rm = parse_roadmap(self.read("docs/revival/ROADMAP.md"))
        units, known, new = parse_units(self.read("docs/revival/agents/EFFICIENCY.md"))
        issues = parse_known_issues(self.read("docs/revival/KNOWN_ISSUES.md"))
        history = read_history(trace_dirs(self.traces))
        scan = scan_transcripts(self.transcripts) if self.transcripts.exists() else \
            {"calls": [], "stamps": [], "sessions": {}}
        rel = releases(self.root)
        try:
            cov = json.loads(self.read("docs/coverage-history.json") or "{}").get("releases", {})
        except ValueError:
            cov = {}
        prs = open_prs(self.root)
        items = rm["items"]

        # a. transcript sessions of the last 24 h (shown when no trace covers their branch)
        fallback = []
        for s in scan["sessions"].values():
            if now - s["last"] > 86400:
                continue
            fallback.append({"session": s["session"], "kind": "worktree" if s["worktree"] else s["kind"],
                             "task": s["ai_title"] or s["title"] or "—",
                             "model": s["models"].most_common(1)[0][0] if s["models"] else "—",
                             "cost": round(s["cost"], 2), "active_min": round(s["active_s"] / 60),
                             "first": iso(s["first"]), "last": iso(s["last"]),
                             "last_write_min": round((now - s["last"]) / 60, 1), "branch": s["branch"],
                             "writing": now - s["last"] < 600})
        fallback.sort(key=lambda s: s["last_write_min"])

        # d. next release: lowest planned version not yet released
        done_versions = {v for v, _ in rel}
        nxt = next((p for p in rm["plan"] if p["version"] != "later" and p["version"] not in done_versions), None)
        next_release = None
        if nxt:
            rows, d_sum, t_sum = [], 0, 0
            for i in nxt["ids"]:
                it = items.get(i)
                d, t = item_progress(it)
                d_sum, t_sum = d_sum + d, t_sum + t
                model, why = rule_model(it["text"] if it else i)
                rows.append({"id": i, "found": bool(it), "title": it["title"] if it else "not found in ROADMAP",
                             "done": d, "total": t, "pending": it["pending"] if it else [],
                             "model": model, "model_why": why, "estimate": estimate(it, units, known, new)})
            next_release = dict(nxt, items=rows, done=d_sum, total=t_sum)

        # c. current large-scope work: unchecked items with some sub-items checked, next-release items first
        plan_ids = set(nxt["ids"]) if nxt else set()
        inprog = []
        for it in items.values():
            if not it["checked"] and it["kids"] and 0 < it["kids_done"] < it["kids"] and "." not in it["id"]:
                tok = re.sub(r"\W", "", it["id"].lower())
                mine = [c for c in scan["calls"] if tok and re.search(r"(?<![a-z0-9])" + tok + r"(?![0-9])",
                                                                     re.sub(r"[.]", "", c[4].lower()))]
                model, why = rule_model(it["text"])
                inprog.append({"id": it["id"], "title": it["title"], "done": it["kids_done"], "total": it["kids"],
                               "pending": it["pending"], "in_next_release": it["id"] in plan_ids,
                               "model": model, "model_why": why, "estimate": estimate(it, units, known, new),
                               "actual": calls_summary(mine)})
        inprog.sort(key=lambda x: (not x["in_next_release"], x["id"]))
        blockers = {"known_issues": issues,
                    "failing_prs": None if prs is None else [p for p in prs if p["failing"]]}

        # e. completed releases with transcript data, newest first
        sections = {r["version"]: r for r in rm["released"]}
        first_t = scan["stamps"][0] if scan["stamps"] else None
        ms = merges(self.root)
        by_branch, pr_sessions, sess_prs = collections.defaultdict(list), collections.defaultdict(set), {}
        for c in scan["calls"]:
            by_branch[c[4]].append(c)
        for k, s in scan["sessions"].items():
            sess_prs[k] = s["prs"]
            for p in s["prs"]:
                pr_sessions[p].add(k)
        by_session = collections.defaultdict(list)
        for c in scan["calls"]:
            by_session[c[3]].append(c)
        hist_pr = {}
        for h in history:
            m = re.search(r"/pull/(\d+)", h.get("pr") or "")
            if m:
                hist_pr[m.group(1)] = h
        cards, prev = [], 0
        for v, t in rel:
            if first_t is None or t < first_t:
                prev = t
                continue
            tasks = []
            for mg in ms:
                if not (mg["t"] and prev < mg["t"] <= t):
                    continue
                src, summ = None, calls_summary(by_branch.get(mg["branch"], []))
                if summ:
                    src = "calls on branch " + mg["branch"]
                else:
                    only = [k for k in pr_sessions.get(mg["pr"], ()) if sess_prs[k] == {mg["pr"]}]
                    summ = calls_summary([c for k in only for c in by_session[k]])
                    src = "session linked to this PR only" if summ else None
                h = hist_pr.get(mg["pr"])
                tasks.append({"pr": mg["pr"], "title": mg["title"], "branch": mg["branch"], "actual": summ,
                              "source": src, "trace": {"model": h.get("model"), "est_cost_usd": h.get("est_cost_usd")}
                              if h else None})
            sec = sections.get(v)
            cards.append({"version": v, "date": iso(t), "from": iso(prev) if prev else None,
                          "items": sec["items"] if sec else None, "window": window(scan, prev, t), "tasks": tasks})
            prev = t
        cards.reverse()

        return {"generated_at": iso(now), "cache_s": CACHE_S, "stale_min": STALE_MIN,
                "sources": {"traces": str(self.traces), "transcripts_found": bool(scan["sessions"]),
                            "gh": prs is not None, "rate_known": known, "rate_new": new},
                "no_trace_all": fallback,
                "current": {"items": inprog, "blockers": blockers},
                "next_release": next_release, "releases": cards, "trends": trends(cards, coverage=cov),
                "units": units}


def with_traces(snap, traces):
    """The snapshot with the trace-dependent parts (panels a, b and the blocked agents of c) filled in."""
    out = dict(snap)
    traced = {t["branch"] for t in traces if t.get("branch") and t["branch"] not in ("main", "HEAD")}
    out["agents"] = {"traces": traces, "no_trace": [s for s in snap["no_trace_all"] if s["branch"] not in traced]}
    del out["no_trace_all"]
    reported = " ".join((t.get("task") or "") + " " + (t.get("branch") or "") for t in traces).lower()
    out["next"] = {"agents": [{k: t[k] for k in ("agent", "next", "model", "est_cost_usd", "view")}
                              for t in traces if t.get("next") and t["view"] != "done"],
                   "unassigned": [r for r in (snap["next_release"] or {}).get("items", [])
                                  if r["done"] < r["total"] and r["id"].lower() not in reported]}
    cur = dict(snap["current"])
    cur["blockers"] = dict(cur["blockers"], agents=[{"agent": t["agent"], "blocker": t["blocker"],
                                                     "since": t["reported_at"]} for t in traces if t["view"] == "blocked"])
    out["current"] = cur
    return out


# ---------------------------------------------------------------- snapshot

EMAIL = re.compile(r"[\w.+-]+@[\w-]+(?:\.[\w-]+)+")
ABS_PATH = re.compile(r"(?<![\w.])/(?:Users|home|Volumes|private|tmp|var)/[^\s\"',;)\]]*")


def scrub(obj, root, home, user):
    """A copy of obj with no absolute local paths, user names or e-mail addresses (paths become repo-relative)."""
    if isinstance(obj, dict):
        return {k: scrub(v, root, home, user) for k, v in obj.items()}
    if isinstance(obj, list):
        return [scrub(v, root, home, user) for v in obj]
    if not isinstance(obj, str):
        return obj
    for base in sorted({str(root), str(pathlib.Path(root).resolve())}, key=len, reverse=True):
        obj = obj.replace(base + "/", "").replace(base, ".")
    obj = obj.replace(home + "/", "~/").replace(home, "~")
    obj = EMAIL.sub("<email>", obj)
    obj = ABS_PATH.sub("<path>", obj)
    if user and len(user) > 2:
        obj = re.sub(r"(?<![\w])" + re.escape(user) + r"(?![\w])", "<user>", obj, flags=re.I)
    return obj


def snapshot(data, now, root, home=None, user=None, merged=()):
    """The /api/data payload as a static snapshot: flagged, timestamped, agents marked as_of, local details removed."""
    out = dict(data)
    out["snapshot"] = True
    out["snapshot_at"] = iso(now)
    out["merged_prs"] = sorted({int(p) for p in merged})
    out["sources"] = dict(out["sources"], traces=".claude/traces")
    agents = dict(out["agents"])
    agents["traces"] = [dict(t, as_of=t.get("reported_at")) for t in agents["traces"]]
    out["agents"] = agents
    return scrub(out, root, home or str(pathlib.Path.home()), user or os.environ.get("USER") or
                 pathlib.Path.home().name)


def write_snapshot(dash, out_path, now=None):
    now = time.time() if now is None else now
    snap = snapshot(dash.data(), now, dash.root, merged=[m["pr"] for m in merges(dash.root)])
    out = pathlib.Path(out_path)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(snap, indent=1, sort_keys=False) + "\n")
    return snap


# ---------------------------------------------------------------- server

def make_handler(dash, port):
    page = dash.root / "docs" / "dashboard" / "index.html"
    allowed = {f"127.0.0.1:{port}", f"localhost:{port}"}

    class H(http.server.BaseHTTPRequestHandler):
        def send(self, code, body, ctype):
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self):
            if self.headers.get("Host") not in allowed:  # refuse DNS-rebinding requests
                return self.send(403, b"forbidden", "text/plain")
            path = self.path.split("?")[0]
            if path in ("/", "/index.html"):
                return self.send(200, page.read_bytes(), "text/html; charset=utf-8")
            if path == "/api/data":
                try:
                    body = json.dumps(dash.data()).encode()
                except Exception as e:  # report, don't crash the server
                    return self.send(500, json.dumps({"error": str(e)}).encode(), "application/json")
                return self.send(200, body, "application/json")
            self.send(404, b"not found", "text/plain")

        def log_message(self, *a):
            pass

    return H


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--port", type=int, default=8765)
    ap.add_argument("--dir", help="transcripts folder (default: derived from this checkout)")
    ap.add_argument("--traces", help="traces folder (default: <main checkout>/.claude/traces)")
    ap.add_argument("--snapshot", action="store_true", help="write the /api/data payload to a JSON file and exit")
    ap.add_argument("--out", default=None, help="snapshot file (default: <repo>/docs/dashboard/data.json)")
    a = ap.parse_args()
    os.chdir(HERE)
    root = pathlib.Path(run(["git", "rev-parse", "--show-toplevel"]).strip())
    dash = Dashboard(root, pathlib.Path(a.dir) if a.dir else agent_cost.transcripts_dir(),
                     a.traces or trace.traces_dir())
    if a.snapshot:
        out = a.out or root / "docs" / "dashboard" / "data.json"
        write_snapshot(dash, out)
        print(f"dashboard: snapshot written to {out}")
        return
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", a.port), make_handler(dash, a.port))
    srv.daemon_threads = True
    print(f"dashboard: http://127.0.0.1:{a.port}/  (Ctrl-C to stop)")
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
