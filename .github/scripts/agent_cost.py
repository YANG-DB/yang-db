#!/usr/bin/env python3
"""What the Claude Code sessions on this repository cost, from their local transcripts.

    python3 .github/scripts/agent_cost.py                          # per day, all sessions
    python3 .github/scripts/agent_cost.py --since 2026-12-03       # one task or release window
    python3 .github/scripts/agent_cost.py --since 2026-12-03 --until 2026-12-05 --total

Reads ~/.claude/projects/<this checkout's path>/**/*.jsonl (main sessions and subagents), counts each API response
once, and prices it at Anthropic's list prices (USD per million tokens). These are API-equivalent costs: on a Claude
subscription the bill differs, so read them as relative effort. Used to calibrate docs/revival/agents/EFFICIENCY.md.
Python 3 standard library only.
"""
import argparse, collections, datetime, glob, json, os, pathlib, re, subprocess

# model: (input, output, cache read, cache write 5m, cache write 1h)
PRICES = {
    "claude-fable-5-2":  (8.00, 40.00, 0.20, 10.00, 16.00),
    "claude-opus-5-6":   (4.00, 20.00, 0.20, 5.00, 8.00),
    "claude-opus-5-5":   (4.00, 20.00, 0.20, 5.00, 8.00),
    "claude-opus-5":     (5.00, 25.00, 0.50, 6.25, 10.00),
    "claude-sonnet-5-6": (2.00, 10.00, 0.10, 2.50, 4.00),
    "claude-sonnet-5-5": (2.00, 10.00, 0.10, 2.50, 4.00),
    "claude-sonnet-5":   (2.00, 10.00, 0.20, 2.50, 4.00),
    "claude-haiku-5-5":  (0.10, 0.50, 0.01, 0.125, 0.20),
}


def transcripts_dir():
    common = subprocess.run(["git", "rev-parse", "--path-format=absolute", "--git-common-dir"],
                            capture_output=True, text=True, check=True).stdout.strip()
    root = str(pathlib.Path(common).parent)  # the main checkout, also when run from a worktree
    return pathlib.Path.home() / ".claude" / "projects" / re.sub(r"[^A-Za-z0-9]", "-", root)


def transcript_files(base):
    """Every transcript under base (main sessions and subagents), plus those of sessions started inside a worktree of
    this checkout (Claude Code files them under a sibling folder named after the worktree path)."""
    base = pathlib.Path(base)
    roots = [base] + sorted(pathlib.Path(p) for p in glob.glob(str(base) + "--claude-worktrees-*"))
    for root in roots:
        for f in glob.glob(str(root / "**" / "*.jsonl"), recursive=True):
            yield f, os.path.dirname(f) != str(root)


def call_cost(m):
    """(usd, input, output, cache read, cache write) for one API response's message, or None when the model isn't in
    PRICES. Raises KeyError for the '<synthetic>' placeholder Claude Code writes, which is not an API call."""
    if m.get("model") == "<synthetic>":
        raise KeyError(m.get("model"))
    p = PRICES.get(m.get("model"))
    if not p:
        return None
    u = m["usage"]
    cc = u.get("cache_creation") or {}
    w5, w1 = cc.get("ephemeral_5m_input_tokens"), cc.get("ephemeral_1h_input_tokens")
    if w5 is None and w1 is None:
        w5, w1 = 0, u.get("cache_creation_input_tokens") or 0
    w5, w1 = w5 or 0, w1 or 0
    i, out, cr = u.get("input_tokens") or 0, u.get("output_tokens") or 0, u.get("cache_read_input_tokens") or 0
    usd = (i * p[0] + out * p[1] + cr * p[2] + w5 * p[3] + w1 * p[4]) / 1e6
    return usd, i, out, cr, w5 + w1


def collect(base, since=None, until=None):
    """({day: Counter of usd, out, read, write, calls, read_usd, sub_usd, usd:<model>}, Counter of unpriced models)
    for the transcripts under base, each API response counted once; since/until are inclusive UTC days."""
    seen, days, unknown = set(), collections.defaultdict(collections.Counter), collections.Counter()
    for f, sub in transcript_files(base):
        for line in open(f, errors="ignore"):
            try:
                o = json.loads(line)
            except ValueError:
                continue
            m = o.get("message")
            if not isinstance(m, dict) or not m.get("usage"):
                continue
            key = (m.get("id"), o.get("requestId"))
            if key in seen:
                continue
            seen.add(key)
            day = o.get("timestamp", "")[:10]
            if (since and day < since) or (until and day > until):
                continue
            try:
                cost = call_cost(m)
            except KeyError:
                continue
            if not cost:
                unknown[m.get("model")] += 1
                continue
            usd, i, out, cr, w = cost
            c = days[day]
            c["usd"] += usd; c["out"] += out; c["read"] += cr; c["write"] += w; c["calls"] += 1
            c["read_usd"] += cr * PRICES[m["model"]][2] / 1e6
            c["sub_usd"] += usd if sub else 0
            c["usd:" + m["model"]] += usd
    return days, unknown


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--since", help="first day, YYYY-MM-DD (UTC)")
    ap.add_argument("--until", help="last day, YYYY-MM-DD (UTC)")
    ap.add_argument("--dir", help="transcripts folder (default: derived from this checkout)")
    ap.add_argument("--total", action="store_true", help="print only the total")
    a = ap.parse_args()
    days, unknown = collect(pathlib.Path(a.dir) if a.dir else transcripts_dir(), a.since, a.until)
    total = collections.Counter()
    for d in sorted(days):
        total.update(days[d])
        if not a.total:
            c = days[d]
            print(f"{d}  ${c['usd']:8.2f}  output {c['out']/1e6:5.2f}M  cache read {c['read']/1e6:7.1f}M  "
                  f"cache write {c['write']/1e6:5.2f}M  calls {c['calls']}")
    t = total
    print(f"TOTAL  ${t['usd']:.2f}  output {t['out']/1e6:.2f}M  cache read {t['read']/1e6:.0f}M  "
          f"cache write {t['write']/1e6:.1f}M  calls {t['calls']}")
    if t["usd"]:
        print(f"  cache reads are {t['read_usd']/t['usd']:.0%} of the cost; subagents ${t['sub_usd']:.2f}")
        print("  by model: " + ", ".join(f"{k[4:]} ${v:.2f}" for k, v in sorted(t.items()) if k.startswith("usd:")))
    if unknown:
        print("  not priced (add to PRICES): " + ", ".join(f"{k} x{v}" for k, v in unknown.items()))


if __name__ == "__main__":
    main()
