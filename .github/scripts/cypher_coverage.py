#!/usr/bin/env python3
"""Check docs/spec/cypher-coverage.yml (F36.1): row shape, and that every evidence link exists.

Evidence: test:<Class>[#method] (a *.java file with that class, and the method name in it),
e2e:<id> (an example key of /query/cypher/run in the playground openapi.json),
issue:<Qn> (an entry in KNOWN_ISSUES.md), or none (not allowed for `supported`).
  --check    verify and exit 1 on problems (default)
  --summary  print counts by status and exit 0
  --tck      also print, per row with a `tck:` list of TCK groups, accepted / measured from docker/tck/results.json
             (F36.2, translate-only: `accepted` means the query translates, not that it returns the TCK's rows)
Stdlib only; the yml is read with a tiny parser for this flat list format."""
import json, os, re, subprocess, sys
from collections import Counter

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
YML = os.path.join(ROOT, "docs/spec/cypher-coverage.yml")
STATUSES = {"supported", "partial", "refused", "wrong"}
REQUIRED = ("id", "feature", "group", "status", "evidence")
TCK_RESULTS = os.path.join(ROOT, "docker/tck/results.json")
OPENAPI ="examples/dragons/ext/src/main/resources/dragons/playground/openapi.json"


def parse(text):
    rows = []
    for ln in text.splitlines():
        if not ln.strip() or ln.lstrip().startswith("#") or ln.strip() == "rows:":
            continue
        m = re.match(r"^\s*(- )?(\w+):\s*(.*)$", ln)
        if not m:
            raise ValueError("bad line: " + ln)
        if m.group(1):
            rows.append({})
        v = m.group(3).strip()
        if len(v) >= 2 and v[0] == v[-1] == '"':
            v = v[1:-1]
        rows[-1][m.group(2)] = v
    return rows


def java_files(root):
    out = subprocess.run(["git", "ls-files", "*.java"], cwd=root, capture_output=True, text=True).stdout
    return out.split()


def check(rows, root=ROOT, files=None):
    errs = []
    files = files if files is not None else java_files(root)
    seen = set()
    for r in rows:
        rid = r.get("id", "?")
        errs += [f"{rid}: missing {f}" for f in REQUIRED if not r.get(f)]
        if rid in seen:
            errs.append(f"{rid}: duplicate id")
        seen.add(rid)
        if r.get("status") not in STATUSES:
            errs.append(f"{rid}: bad status {r.get('status')}")
        errs += check_evidence(rid, r.get("status"), r.get("evidence", ""), root, files)
    return errs


def check_evidence(rid, status, ev, root, files):
    if ev == "none":
        return [f"{rid}: supported needs evidence"] if status == "supported" else []
    kind, _, ref = ev.partition(":")
    if kind == "test":
        cls, _, meth = ref.partition("#")
        hits = [f for f in files if f.endswith("/" + cls + ".java")]
        if not hits:
            return [f"{rid}: test class {cls} not found"]
        pat = re.compile(r"\b" + re.escape(meth) + r"\s*\(")
        if meth and not any(pat.search(open(os.path.join(root, h), errors="ignore").read()) for h in hits):
            return [f"{rid}: method {meth} not in {cls}"]
    elif kind == "e2e":
        keys = json.load(open(os.path.join(root, OPENAPI)))["paths"]["/query/cypher/run"]["get"]["parameters"][0]["examples"]
        if ref not in keys:
            return [f"{rid}: e2e case {ref} not in the playground examples"]
    elif kind == "issue":
        text = open(os.path.join(root, "docs/revival/KNOWN_ISSUES.md")).read()
        if not re.search(r"\b" + re.escape(ref) + r"\b", text):
            return [f"{rid}: issue {ref} not in KNOWN_ISSUES.md"]
    else:
        return [f"{rid}: unknown evidence '{ev}'"]
    return []


def tck_counts(row, results):
    """(accepted, refused, error, measured) summed over the row's `tck:` groups in a results.json dict, or None."""
    names = [g.strip() for g in row.get("tck", "").split(",") if g.strip()]
    groups = results.get("groups", {})
    if not names or not all(n in groups for n in names):
        return None
    return tuple(sum(groups[n][k] for n in names) for k in ("accepted", "refused", "error", "measured"))


def tck_report(rows, results):
    out = []
    for r in rows:
        c = tck_counts(r, results)
        if c:
            out.append(f"{r['id']:18} {r['status']:10} TCK ({r['tck']}): {c[0]} accepted, {c[1]} refused, {c[2]} error of {c[3]}")
    return out


def main():
    rows = parse(open(YML).read())
    errs = check(rows)
    c = Counter(r.get("status") for r in rows)
    print(f"{len(rows)} rows: " + ", ".join(f"{k} {c.get(k, 0)}" for k in sorted(STATUSES)))
    for e in errs:
        print("FAIL " + e)
    if "--tck" in sys.argv:
        if os.path.exists(TCK_RESULTS):
            print("\n".join(tck_report(rows, json.load(open(TCK_RESULTS)))))
        else:
            print("no docker/tck/results.json yet")
    if "--summary" in sys.argv:
        return 0
    return 1 if errs else 0


if __name__ == "__main__":
    sys.exit(main())
