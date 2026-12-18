#!/usr/bin/env python3
"""Generate docs/benchmarks/aws.html, the AWS OpenSearch benchmark report, from docs/benchmarks/aws/<scale>.json.

  --write  (re)write the page
  --check  exit 1 if the committed page differs from what the JSON files generate, or a JSON file holds something that
           identifies a run or an account (CI)

One table per scale (small, medium, large; huge later: one entry in SCALES), one row per measure, "not measured" where a
number was not produced. The JSON files are what smoke_checks.py --results-json writes (schema in its docstring); a person
downloads the run's `aws-smoke-results` artifact, checks it, and commits it as docs/benchmarks/aws/<scale>.json.
There is no data until a real run is committed: the page then says so. Stdlib only."""
import datetime, glob, html, json, os, re, sys

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
DATA = os.path.join(ROOT, "docs", "benchmarks", "aws")
OUT = os.path.join(ROOT, "docs", "benchmarks", "aws.html")
GH = "https://github.com/YANG-DB/yang-db/blob/main/"
# The scales of the report, in order: (name in the JSON file and its file name, title). huge later: add ("huge", "Huge") here.
SCALES = [("small", "Small"), ("medium", "Medium"), ("large", "Large")]
# Same patterns as RESULTS_FORBIDDEN in docs/deploy/aws/smoke/smoke_checks.py (a test keeps them equal).
FORBIDDEN = [r"\b\d{12}\b", r"arn:", r"amazonaws", r"@", r"search-", r"yangdb-smoke-", r"\b\d{1,3}(?:\.\d{1,3}){3}\b"]
# The probes of the latency rows, in the order shown; any other probe in a file is shown after them.
LATENCY_PROBES = ["count of Dragon", "one hop MemberOf", "first page of 10 Persons"]
LATENCY_BULK_PROBES = LATENCY_PROBES + ["count of Horse (bulk rows)", "first page of 10 Horses"]
NOT_MEASURED = None


def problems_in(o, where=""):
    """Every string in the structure (keys too) that matches a forbidden pattern, with where it is."""
    bad = []
    if isinstance(o, str):
        bad += [f"{where}: {o[:40]!r} matches {p}" for p in FORBIDDEN if re.search(p, o)]
    elif isinstance(o, dict):
        for k, v in o.items():
            bad += problems_in(k, where + "/key") + problems_in(v, f"{where}/{k}")
    elif isinstance(o, list):
        for i, v in enumerate(o):
            bad += problems_in(v, f"{where}[{i}]")
    return bad


def load(data_dir=None):
    """{scale name: parsed JSON} of every docs/benchmarks/aws/*.json; raises ValueError for a file that is not what it should be."""
    out = {}
    for path in sorted(glob.glob(os.path.join(data_dir or DATA, "*.json"))):
        name = os.path.basename(path)[:-5]
        with open(path) as f:
            d = json.load(f)
        if d.get("scale") != name:
            raise ValueError(f"{os.path.basename(path)}: its scale is {d.get('scale')!r}, the file name says {name!r}")
        bad = problems_in(d)
        if bad:
            raise ValueError(f"{os.path.basename(path)} holds something that looks like an identifier: " + "; ".join(bad[:3]))
        out[name] = d
    return out


def num(v, unit=""):
    if v is None:
        return None
    s = f"{v:,}" if isinstance(v, int) else f"{v:,.1f}"
    return s + (" " + unit if unit else "")


def lat(d):
    if not d:
        return None
    return " / ".join(num(d.get(k)) or "n/a" for k in ("p50", "p95", "max")) + " ms"


def get(d, *path):
    for p in path:
        if not isinstance(d, dict) or p not in d:
            return None
        d = d[p]
    return d


def measure_rows(d):
    """[(label, value text or None)] for one scale's result: every row of the table, None = not measured."""
    r = [("Bulk load, seconds", num(get(d, "bulk_load", "seconds"), "s")),
         ("Bulk load, rows per second", num(get(d, "bulk_load", "rows_per_second"), "rows/s"))]
    proj = get(d, "projection") or []
    if not proj:
        r.append(("Projection: write, read-back and aggregate", None))
    for e in sorted(proj, key=lambda e: e.get("target_rows") or 0):
        t = f"Projection of about {num(e.get('target_rows'))} rows: "
        r += [(t + "rows saved", num(e.get("saved_rows"))), (t + "normal run", num(e.get("normal_run_ms"), "ms")),
              (t + "write (run with the projection cursor)", num(e.get("write_ms"), "ms")),
              (t + "read back, all pages", None if e.get("read_back_ms") is None else
               f"{num(e['read_back_ms'])} ms in {num(e.get('read_back_pages')) or 'n/a'} pages"),
              (t + "aggregate, p50", num(e.get("aggregate_p50_ms"), "ms")),
              (t + "first page of 100, re-run p50 / read p50", None if e.get("rerun_first_page_p50_ms") is None else
               f"{num(e['rerun_first_page_p50_ms'])} / {num(e.get('read_first_page_p50_ms')) or 'n/a'} ms")]
    for key, probes, title in (("latency_ms", LATENCY_PROBES, "Latency"), ("latency_ms_with_bulk_rows", LATENCY_BULK_PROBES, "Latency with the bulk rows loaded")):
        have = get(d, key) or {}
        if not have and key.endswith("rows"):
            r.append((title + " (p50 / p95 / max)", None))
            continue
        for probe in probes + sorted(set(have) - set(probes)):
            r.append((f"{title}, {probe} (p50 / p95 / max)", lat(have.get(probe))))
    for key, title in (("concurrency", "Concurrency"), ("concurrency_with_bulk_rows", "Concurrency with the bulk rows loaded")):
        c = get(d, key)
        if not c:
            r.append((title, None))
            continue
        r += [(f"{title}, one-hop queries answered right", None if c.get("right") is None else f"{num(c['right'])} of {num(c.get('queries')) or 'n/a'} ({num(c.get('workers')) or 'n/a'} workers)"),
              (f"{title}, queries per second", num(c.get("queries_per_second"))),
              (f"{title}, cursors created at once", num(c.get("cursors_created")))]
    r += [("Engine restart: healthy again after", num(get(d, "restart_healthy_seconds"), "s")),
          ("Domain write thread pool: requests rejected", num(get(d, "probe", "write_rejected"))),
          ("Domain search thread pool: requests rejected", num(get(d, "probe", "search_rejected"))),
          ("Saved-results index on disk", num(get(d, "probe", "projection_index_bytes"), "bytes"))]
    c = get(d, "checks")
    r.append(("Checks passed / failed / info", None if not c else f"{num(c.get('passed')) or 'n/a'} / {num(c.get('failed')) or 'n/a'} / {num(c.get('info')) or 'n/a'}"))
    if c and c.get("failed_names"):
        r.append(("Failed checks", "; ".join(c["failed_names"])))
    r.append(("AWS cost of the run", None))   # never measured: the run does not read the bill
    return r


def multi_task_table(m):
    """The "Several engine tasks on one runner" table of a run with engine_tasks 2 or 3 (results.json multi_task), or "".
    Two columns side by side: the same load on task 1 alone and through the balancer. Measured only: no scaling claim."""
    if not m:
        return ""
    n = m.get("engine_tasks")
    one, bal = get(m, "throughput", "one_task") or {}, get(m, "throughput", "balanced") or {}

    def right(r):
        return None if r.get("right") is None else f"{num(r['right'])} of {num(r.get('queries')) or 'n/a'} ({num(r.get('workers')) or 'n/a'} workers)"
    rows = [("One-hop queries answered right", right(one), right(bal)),
            ("Queries per second", num(one.get("queries_per_second")), num(bal.get("queries_per_second"))),
            ("Query time p50", num(one.get("p50_ms"), "ms"), num(bal.get("p50_ms"), "ms")),
            ("Query time p95", num(one.get("p95_ms"), "ms"), num(bal.get("p95_ms"), "ms"))]
    spread = m.get("balancer_spread")
    rows.append(("Requests each engine answered (balancer header)", None, " / ".join(num(x) for x in spread) if spread else None))
    for t in m.get("per_task") or []:
        share = t.get("share")
        rows.append((f"Task {t.get('task')}: queries of the balanced load", None,
                     None if t.get("queries") is None else num(t["queries"]) + ("" if share is None else f" ({share:.0%})")))
    nxt = m.get("next_page_other_task") or {}
    lb = m.get("next_pages_through_balancer")
    rows += [("Saved page made on task 1, read on task 2", None, m.get("saved_page_other_task")),
             ("Next page of task 1's cursor, asked on task 2", None, None if nxt.get("next_page") is None else f"HTTP {nxt['next_page']}"),
             ("Next pages through the balancer (no stickiness)", None, None if not lb else
              f"{num(lb.get('answered'))} answered, {num(lb.get('refused_409'))} refused with 409, {num(lb.get('other'))} other, of {num(lb.get('asked'))}")]
    body = "".join(f'<tr><th scope="row">{html.escape(l)}</th><td>{cell(a)}</td><td>{cell(b)}</td></tr>\n' for l, a, b in rows)
    return (f'<h4>Several engine tasks on one runner</h4>\n<p class="small">{num(n) or "n/a"} engine containers on one GitHub runner, sharing '
            'its CPU, behind nginx <code>least_conn</code> (the closest local match to the AWS load balancer\'s least outstanding '
            'requests). It shows balancing and load behaviour, not scale-out.</p>\n<div class="tbl"><table>\n'
            f'<thead><tr><th>Measure</th><th>Task 1 alone</th><th>Through the balancer, {num(n) or "n/a"} tasks</th></tr></thead>\n'
            f'<tbody>\n{body}</tbody></table></div>')


def cell(v):
    return '<span class="notm">not measured</span>' if v is None else html.escape(v)


def section(name, title, d):
    if d is None:
        return (f'<h3 id="{name}">{html.escape(title)}</h3>\n<p class="muted">No run recorded yet.</p>')
    facts = [("Instance type", d.get("instance_type")), ("Volume", None if d.get("volume_gb") is None else f"{d['volume_gb']} GB"),
             ("Bulk-loaded rows", num(d.get("bulk_rows"))), ("OpenSearch", d.get("opensearch_version")), ("Run date (UTC)", d.get("date"))]
    facts_html = "".join(f"<span>{html.escape(k)} <b>{cell(v)}</b></span>" for k, v in facts)
    body = "".join(f'<tr><th scope="row">{html.escape(l)}</th><td>{cell(v)}</td></tr>\n' for l, v in measure_rows(d))
    return (f'<h3 id="{name}">{html.escape(title)}</h3>\n<div class="fact">{facts_html}</div>\n<div class="tbl"><table>\n'
            '<thead><tr><th>Measure</th><th>Value</th></tr></thead>\n'
            f'<tbody>\n{body}</tbody></table></div>' + ("\n" + multi_task_table(d.get("multi_task")) if d.get("multi_task") else ""))


def render(results):
    known = {n for n, _ in SCALES}
    scales = SCALES + [(n, n.capitalize()) for n in sorted(results) if n not in known]
    sections = "\n".join(section(n, t, results.get(n)) for n, t in scales)
    if not results:
        banner = '<p class="muted"><b>No run recorded yet.</b> The tables appear here after a person commits the numbers of a real run.</p>'
    else:
        banner = ""
    nav = "".join(f'<a class="opt" href="#{n}">{html.escape(t)}</a>\n      ' for n, t in scales)
    return (PAGE.replace("@@STYLE@@", STYLE).replace("@@TABLES@@", sections).replace("@@BANNER@@", banner)
            .replace("@@NAV@@", nav).replace("@@GH@@", GH))


def main(argv):
    try:
        page = render(load())
    except ValueError as e:
        print(f"docs/benchmarks/aws: {e}")
        return 1
    if "--check" in argv:
        cur = open(OUT).read() if os.path.exists(OUT) else ""
        if cur != page:
            print("docs/benchmarks/aws.html is stale: run python3 benchmarks/report/benchmark_report.py --write")
            return 1
        return 0
    if "--write" in argv:
        os.makedirs(os.path.dirname(OUT), exist_ok=True)
        open(OUT, "w").write(page)
        return 0
    print(__doc__)
    return 2


STYLE = '''<style>
:root{--bg:#0b0f17;--surface:#131a26;--surface-2:#182131;--border:#253042;--text:#e6edf3;--text-2:#9aa7b8;--text-3:#6b788b;--accent:#58a6ff;--good:#3fb950;--warn:#e3b341;--bad:#f85149;color-scheme:dark}
@media (prefers-color-scheme: light){:root:not([data-theme="dark"]){--bg:#f7f9fc;--surface:#fff;--surface-2:#f3f6fa;--border:#d8dee8;--text:#111827;--text-2:#4b5565;--text-3:#7a8597;--accent:#0969da;--good:#1a7f37;--warn:#9a6700;--bad:#cf222e;color-scheme:light}}
:root[data-theme="light"]{--bg:#f7f9fc;--surface:#fff;--surface-2:#f3f6fa;--border:#d8dee8;--text:#111827;--text-2:#4b5565;--text-3:#7a8597;--accent:#0969da;--good:#1a7f37;--warn:#9a6700;--bad:#cf222e;color-scheme:light}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--text);font:16px/1.6 Inter,system-ui,-apple-system,Segoe UI,sans-serif}
a{color:var(--accent);text-decoration:none}a:hover{text-decoration:underline}
code{font-family:ui-monospace,Menlo,monospace;font-size:.86em;background:var(--surface-2);border:1px solid var(--border);border-radius:6px;padding:1px 6px}
.wrap{max-width:1180px;margin:0 auto;padding:0 24px}
header{position:sticky;top:0;z-index:10;background:var(--bg);border-bottom:1px solid var(--border)}
header .wrap{display:flex;align-items:center;justify-content:space-between;height:60px;gap:16px}
.brand{font-weight:800;color:var(--text)}
.hnav{display:flex;align-items:center;gap:18px;font-size:14px}.hnav a{color:var(--text-2)}
.icon-btn{background:none;border:1px solid var(--border);border-radius:10px;width:36px;height:36px;color:var(--text-2);cursor:pointer}
@media (max-width:640px){.hnav .opt{display:none}}
section{padding:48px 0 8px}
.eyebrow{font:600 12px/1 ui-monospace,monospace;letter-spacing:.12em;text-transform:uppercase;color:var(--accent)}
h1{font-size:clamp(32px,5vw,48px);line-height:1.1;margin:14px 0 12px;letter-spacing:-.02em}
h2{font-size:clamp(22px,3vw,30px);margin:10px 0 8px}h3{margin:28px 0 0}
.lead{color:var(--text-2);font-size:18px;max-width:780px;margin:0}
.muted{color:var(--text-2)}.small{font-size:13px;color:var(--text-3)}
.tbl{margin-top:14px;overflow-x:auto;border:1px solid var(--border);border-radius:16px;background:var(--surface)}
table{border-collapse:collapse;width:100%;font-size:14px}
th,td{padding:10px 14px;text-align:left;border-bottom:1px solid var(--border);vertical-align:top}
td.wrapcell{min-width:220px}
thead th{font:600 12px/1.3 ui-monospace,monospace;color:var(--text-3);background:var(--surface-2)}
tbody tr:last-child th,tbody tr:last-child td{border-bottom:0}
.st{display:inline-block;font:600 11px/1 ui-monospace,monospace;border-radius:999px;padding:4px 8px;border:1px solid currentColor}
.notm{color:var(--text-3);font-style:italic}
.fact{display:flex;flex-wrap:wrap;gap:8px 28px;margin:12px 0 0;font-size:14px;color:var(--text-2)}.fact b{color:var(--text)}
.st.supported{color:var(--good)}.st.partial{color:var(--warn)}.st.refused{color:var(--text-2)}.st.wrong{color:var(--bad)}
.cards{display:grid;grid-template-columns:repeat(2,1fr);gap:16px;margin-top:20px}
@media (max-width:860px){.cards{grid-template-columns:1fr}}
.cards div{background:var(--surface);border:1px solid var(--border);border-radius:14px;padding:18px}
.cards h3{margin:0 0 6px;font-size:16px}.cards p{margin:0;font-size:14px;color:var(--text-2)}
footer{margin-top:64px;border-top:1px solid var(--border);padding:28px 0;font-size:13px;color:var(--text-3)}
footer .wrap{display:flex;justify-content:space-between;flex-wrap:wrap;gap:12px}footer nav{display:flex;gap:16px}
</style>'''

PAGE = """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>YANG-DB on Amazon OpenSearch Service: benchmark report</title>
<meta name="description" content="Measured numbers of the YANG-DB AWS smoke test at three scales: bulk load, saved results, latency, concurrency and restart. Only what was measured is shown.">
<meta property="og:title" content="YANG-DB on Amazon OpenSearch Service: benchmark report">
<meta property="og:description" content="One table per domain size, one row per measure, 'not measured' where a number was not produced.">
<meta property="og:type" content="website">
<meta property="og:url" content="https://yang-db.github.io/yang-db/benchmarks/aws.html">
@@STYLE@@
</head>
<body>
<header>
  <div class="wrap">
    <a class="brand" href="../">YANG-DB</a>
    <nav class="hnav" aria-label="Page">
      <a href="#how">How to read</a>
      @@NAV@@<a class="opt" href="../releases.html">Releases</a>
      <button class="icon-btn" id="themeBtn" aria-label="Toggle light or dark theme" title="Toggle theme">&#9680;</button>
    </nav>
  </div>
</header>
<main>
<section>
  <div class="wrap">
    <div class="eyebrow">Benchmarks</div>
    <h1>YANG-DB on Amazon OpenSearch Service.</h1>
    <p class="lead">What the AWS smoke test measured, at three domain sizes: small, medium and large (huge later). Each number comes from one real run
      against a live domain; a measure the run did not produce says "not measured" and is never filled in with an estimate.</p>
    @@BANNER@@
  </div>
</section>

<section id="how">
  <div class="wrap">
    <div class="eyebrow">Reading the tables</div>
    <h2>What these numbers are</h2>
    <p class="muted">Each table is one run of the <a href="@@GH@@docs/deploy/aws/smoke/README.md">AWS smoke test</a> at that scale: a single
      OpenSearch data node, a bulk load of generated rows through the engine, saving query results (projections) of two sizes and reading them back,
      query latency and concurrent queries, an engine restart, and the domain's write and search rejections. One run is one sample on one day:
      treat the figures as an order of magnitude, not a promise. Not measured at any scale: the AWS cost of the run, multi-node or multi-zone
      domains, and sizes beyond large. The sizing advice that goes with these tables is in the
      <a href="@@GH@@docs/deploy/aws.md">AWS guide</a>.</p>
  </div>
</section>

<section>
  <div class="wrap">
    <div class="eyebrow">Results</div>
    <h2>One table per scale</h2>
@@TABLES@@
  </div>
</section>
</main>

<footer>
  <div class="wrap">
    <span>YANG-DB &middot; Apache 2.0</span>
    <nav aria-label="Footer"><a href="../">Home</a><a href="https://github.com/YANG-DB/yang-db">GitHub</a><a href="../releases.html">Releases</a></nav>
  </div>
</footer>
<script>
(function(){
  var root = document.documentElement;
  try { var t = localStorage.getItem("yangdb-theme"); if (t) root.dataset.theme = t; } catch(e){}
  document.getElementById("themeBtn").addEventListener("click", function(){
    var dark = root.dataset.theme ? root.dataset.theme === "dark" : !matchMedia("(prefers-color-scheme: light)").matches;
    root.dataset.theme = dark ? "light" : "dark";
    try { localStorage.setItem("yangdb-theme", root.dataset.theme); } catch(e){}
  });
})();
</script>
</body>
</html>
"""


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
