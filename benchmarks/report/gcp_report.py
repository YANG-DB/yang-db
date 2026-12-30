#!/usr/bin/env python3
"""Generate docs/benchmarks/gcp.html, the Google Cloud benchmark report, from docs/benchmarks/gcp/*.json.

  --write  (re)write the page
  --check  exit 1 if the committed page differs from what the JSON files generate, or a JSON file holds something that
           identifies a run or an account (CI)

A static page: the bars are plain HTML, so it needs no JavaScript except for the theme button. It shares the style sheet,
the table rows and the identifier check with benchmark_report.py (the AWS page). Stdlib only."""
import glob, html, json, os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import benchmark_report as base

DATA = os.path.join(base.ROOT, "docs", "benchmarks", "gcp")
OUT = os.path.join(base.ROOT, "docs", "benchmarks", "gcp.html")
# What a run's file does not hold: its title, and how many checks the fraud showcase has (counted in the run's checks.log).
RUNS = {"gke-1m": {"title": "GKE, 1,000,000 rows", "fraud_checks": 19},
        "gke-10m": {"title": "GKE, 10,000,000 rows", "fraud_checks": 19},
        "gke-100m": {"title": "GKE, 100,000,000 rows", "fraud_checks": None},  # no checks.log count for this run: not invented
        # the aggregation benchmark: smoke and fraud passed, the benchmark lost the engine after 12 of 37 cases (a failed run, kept on purpose)
        "agg-1m-failed": {"title": "GKE, 1,000,000 rows, aggregation benchmark: FAILED, 12 of 37 cases", "fraud_checks": None,
                          "note": ("This run FAILED. The aggregation benchmark finished 12 of its 37 cases. From case compare/hop2-projection (about 48 minutes in) the engine "
                                   "did not answer (Connection refused), so the other 25 cases are not measured. The cause is not established: the engine log has no "
                                   "out-of-memory text but ends with a fresh start, so the engine pod probably restarted, and the pod's state was not saved (the harness gap "
                                   "KNOWN_ISSUES Q117). The engine pod had a 4 GiB limit and a 2g heap; the AWS run of the same data used an 8g heap and passed 37 of 37. "
                                   "Total time and cost: not measured. The rerun with an 8g heap in an 11 GiB pod passed all 37 cases (the agg-1m run below); that does not establish the cause of this failure.")},
        # the rerun with the engine at an 8g heap in an 11 GiB pod: all 37 cases ran and were right
        "agg-1m": {"title": "GKE, 1,000,000 rows, aggregation benchmark, 8g engine heap", "fraud_checks": None,
                   "note": ("The rerun of the failed run above with the engine at an 8g heap in an 11 GiB pod (the AWS setting). All 37 cases ran and were right; the smoke and "
                            "the fraud showcase passed. That the larger heap passed does not establish why the 2g run failed: that cause remains not established. "
                            "Total time and cost: not measured.")}}
# The rows of the AWS table that need another name here.
LABELS = {"AWS cost of the run": "Cost of the run",
          "Domain write thread pool: requests rejected": "OpenSearch write thread pool: requests rejected",
          "Domain search thread pool: requests rejected": "OpenSearch search thread pool: requests rejected"}
# The scan of every loaded row: hundreds of times slower than the rest, so it is told in words and not drawn as a bar.
SCAN = "count of Horse"
esc = html.escape


def load(data_dir=None):
    """{run name: parsed JSON}; raises ValueError for a file that names an account, is not a GCP run or is not in RUNS."""
    out = {}
    for path in sorted(glob.glob(os.path.join(data_dir or DATA, "*.json"))):
        name = os.path.basename(path)[:-5]
        with open(path) as f:
            d = json.load(f)
        if base.get(d, "cloud", "provider") != "gcp":
            raise ValueError(f"{name}.json: not a Google Cloud run (cloud.provider)")
        if name not in RUNS:
            raise ValueError(f"{name}.json: add its title to RUNS in gcp_report.py")
        bad = base.problems_in(d)
        if bad:
            raise ValueError(f"{name}.json holds something that looks like an identifier: " + "; ".join(bad[:3]))
        out[name] = d
    return out


def tile(k, v, unit):
    return f'<div class="tile"><div class="k">{esc(k)}</div><div class="v">{base.cell(v)}<span class="u">{esc(unit)}</span></div></div>'


def bars(rows, series):
    """rows: [(name, note, [value in ms per series])]. Every bar starts at zero and shares one scale."""
    top = max((v for _, _, vs in rows for v in vs if v is not None), default=0) or 1
    out = []
    for name, note, vs in rows:
        b = ""
        for (label, color), v in zip(series, vs):
            tag = f'<span class="t">{esc(label)}</span>'
            if v is None:
                b += f'<div class="b nm">{tag}<span class="val">not measured</span></div>'
            else:
                b += (f'<div class="b">{tag}<div class="track"><span class="bar" style="--c:var({color});width:{v / top * 65:.1f}%"></span>'
                      f'<span class="val">{base.num(v, "ms")}</span></div></div>')
        out.append(f'<div class="row"><div class="name">{esc(name)}<small>{esc(note)}</small></div><div>{b}</div></div>')
    return "\n".join(out)


def card(title, sub, body):
    return f'<div class="card"><h3>{esc(title)}</h3><p class="sub">{esc(sub)}</p>\n{body}\n</div>'


def table_rows(d):
    """The rows of the AWS table under names that fit here. A restart of 0 s is an artefact of the script's clock: not measured."""
    d = dict(d, restart_healthy_seconds=d.get("restart_healthy_seconds") or None)
    rows = [(LABELS.get(l, l), v) for l, v in base.measure_rows(d)]
    return rows + [("Fraud showcase: checks failed", base.num(base.get(d, "fraud", "failed"))),
                   ("Fraud showcase: whole run", base.num(base.get(d, "fraud", "seconds"), "s"))]


def agg_section(a):
    """(tile, card) of the aggregation benchmark (key agg_bench, run_agg.py), or two empty strings for a run without it. The table has every case."""
    if not a or not (a["cases"] or a.get("partial")):
        return "", ""
    cases = a["cases"]
    of = {s: [c for c in cases if c["status"] == s] for s in ("ok", "skipped", "failed")}
    ran = len(of["ok"]) + len(of["failed"])
    rows = base.num(a.get("rows"))
    cut = "INCOMPLETE: the run was cut off, the later cases did not run. " if a.get("partial") else ""
    body = bars([(c["title"], f"{base.num(c['groups_returned'])} groups or rows", [c["wall_ms"]["p50"], c["wall_ms"]["p95"]]) for c in of["ok"]], [("p50", "--s1"), ("p95", "--s2")])
    # cases that failed for the same reason (a lost engine fails all the later ones alike) are told once, with their count
    by_message = {}
    for c in of["failed"]:
        by_message.setdefault(c["message"] or "", []).append(c)
    for message, group in by_message.items():
        if len(group) == 1:
            body += f'<p class="callout"><b>Failed: {esc(group[0]["title"])}.</b> {esc(message)}</p>'
        else:
            body += (f'<p class="callout"><b>Failed: {len(group)} cases, from {esc(group[0]["id"])}.</b> {esc(message)} '
                     f'Not measured: {esc(", ".join(c["id"] for c in group))}.</p>')
    if of["skipped"]:
        body += f'<p class="callout"><b>Skipped, not measured:</b> {esc("; ".join(c["title"] for c in of["skipped"]))}. The table says why.</p>'
    return (tile("Aggregation cases right", f"{len(of['ok'])} of {ran}", f"{cut}{len(of['skipped'])} skipped; {rows} rows of its own"),
            card("Aggregation in Cypher", f"{cut}Over {rows} generated rows of its own, {base.num(a.get('warm_runs'))} warm runs a case. Every case drawn here passed its check against OpenSearch; the plan says what each check compares.", body))


def run_section(name, d):
    info, get, num = RUNS[name], base.get, base.num
    failed = (get(d, "checks", "failed") or 0) + (get(d, "fraud", "failed") or 0)
    fraud_n = info["fraud_checks"]
    total = get(d, "checks", "passed") + get(d, "checks", "failed") + (fraud_n or 0)
    lat = d.get("latency_ms_with_bulk_rows") or {}
    conc = d.get("concurrency_with_bulk_rows") or {}
    load_ = d.get("bulk_load") or {}
    heap = base.heap_text(d.get("engine_heap"))
    agg_tile, agg_card = agg_section(d.get("agg_bench"))
    facts = [("Machines", f"{get(d, 'cloud', 'nodes')} x {get(d, 'cloud', 'machine_type')}"),
             ("Zone", get(d, "cloud", "zone")), ("OpenSearch", f"{d.get('opensearch_version')}, self-managed, one node"),
             ("Engine", (d.get("engine_image") or "").rsplit(":", 1)[-1]), ("Engine heap", heap),
             ("Disk", f"{d.get('volume_gb')} GB")]
    out = [f'<section id="{name}"><div class="wrap"><div class="eyebrow">Run of {esc(d.get("date") or "")}{" (" + esc(d["date_timezone"]) + ")" if d.get("date_timezone") else ""}</div><h2>{esc(info["title"])}</h2>',
           '<div class="fact">' + "".join(f"<span>{esc(k)} <b>{base.cell(v)}</b></span>" for k, v in facts) + "</div>",
           f'<p class="callout"><b>Failed run.</b> {esc(info["note"])}</p>' if info.get("note") else "",
           '<div class="tiles">',
           tile("Checks passed", f"{total - failed} of {total}", "smoke test and fraud showcase") if fraud_n else
           tile("Smoke checks passed", f"{get(d, 'checks', 'passed')}, {get(d, 'checks', 'failed')} failed", "fraud phase: " + ("pass" if not get(d, "fraud", "failed") else "fail") + " (as the harness printed; its checks are not counted here)"),
           tile("Loading", num(load_.get("rows_per_second")), f"rows per second, {num(load_.get('rows_stored'))} rows in {num(load_.get('seconds'), 's')}"),
           tile("One hop", num(get(lat, "one hop MemberOf", "p50"), "ms"), f"median, with {num(d.get('bulk_rows'))} rows loaded"),
           tile("At once", num(conc.get("queries_per_second")), f"queries per second, {conc.get('workers')} workers, {conc.get('right')} of {conc.get('queries')} right"),
           agg_tile + "</div>"]
    quick = [(k, f"{v['runs']} runs", [v.get("p50"), v.get("p95")]) for k, v in lat.items() if not k.startswith(SCAN)]
    slow = "".join(f'<p class="callout"><b>Not drawn: {esc(k)}, {num(v["p50"], "ms")}</b> (median of {v["runs"]} runs). It reads every loaded row '
                   "through the engine, page by page. It is not a typical graph query.</p>" for k, v in lat.items() if k.startswith(SCAN))
    out.append(card("Query time", f"With {num(d.get('bulk_rows'))} rows loaded. p50 is the median; 95 of 100 queries were faster than p95.",
                    bars(quick, [("p50", "--s1"), ("p95", "--s2")]) + slow))
    for p in sorted(d.get("projection") or [], key=lambda p: p["target_rows"], reverse=True)[:1]:
        rows = num(p["saved_rows"])
        out.append('<div class="cols">')
        out.append(card(f"Whole result, {rows} rows", "One run each.", bars([
            ("Normal run", "the query alone", [p.get("normal_run_ms")]), ("Run and save", "the query, also saving its result", [p.get("write_ms")]),
            ("Read back", "every saved row", [p.get("read_back_ms")])], [("ms", "--s1")])))
        out.append(card("First page of the same result", "Median. A saved result pays off for its first pages and for counts.", bars([
            ("Run again", "first page of 100", [p.get("rerun_first_page_p50_ms")]), ("Saved result", "first page of 100", [p.get("read_first_page_p50_ms")]),
            ("Count per group", "over the saved rows", [p.get("aggregate_p50_ms")])], [("ms", "--s3")])))
        out.append("</div>")
    if agg_card:
        out.append(agg_card)
    body = "".join(f'<tr><th scope="row">{esc(l)}</th><td>{base.cell(v)}</td></tr>\n' for l, v in table_rows(d))
    out.append('<details class="all"><summary>Every number as a table</summary><div class="tbl"><table>\n<thead><tr><th>Measure</th><th>Value</th></tr></thead>\n'
               f'<tbody>\n{body}</tbody></table></div></details>')
    out.append(f'<div class="links"><a href="{base.GH}docs/benchmarks/gcp/{name}.json">Raw file of this run</a></div></div></section>')
    return "\n".join(out)


def render(results):
    runs = "\n".join(run_section(n, d) for n, d in results.items()) or '<section><div class="wrap"><p class="muted"><b>No run recorded yet.</b></p></div></section>'
    n = len(results)
    return (PAGE.replace("@@STYLE@@", "<style>\n" + base.read("page.css") + "\n</style>").replace("@@RUNS@@", runs)
            .replace("@@COUNT@@", "One run so far." if n == 1 else f"{n} runs so far.").replace("@@GH@@", base.GH))


def main(argv):
    try:
        page = render(load())
    except ValueError as e:
        print(f"docs/benchmarks/gcp: {e}")
        return 1
    if "--check" in argv:
        cur = ""
        if os.path.exists(OUT):
            with open(OUT) as f:
                cur = f.read()
        if cur != page:
            print("docs/benchmarks/gcp.html is stale: run python3 benchmarks/report/gcp_report.py --write")
            return 1
        return 0
    if "--write" in argv:
        with open(OUT, "w") as f:
            f.write(page)
        return 0
    print(__doc__)
    return 2


PAGE = """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<link rel="icon" href="../favicon.ico" sizes="any"><link rel="icon" href="../favicon.svg" type="image/svg+xml"><link rel="apple-touch-icon" href="../apple-touch-icon.png">
<title>YANG-DB on Google Cloud: benchmark report</title>
<meta name="description" content="Measured numbers of YANG-DB next to a self-managed OpenSearch on Google Kubernetes Engine: loading, query time, saved results and concurrency.">
<meta property="og:title" content="YANG-DB on Google Cloud: benchmark report">
<meta property="og:description" content="Loading, query time, saved results and concurrency on Google Kubernetes Engine. Only what was measured is shown.">
<meta property="og:type" content="website">
<meta property="og:url" content="https://yang-db.github.io/yang-db/benchmarks/gcp.html">
@@STYLE@@
</head>
<body>
<header>
  <div class="wrap">
    <a class="brand" href="../">YANG-DB</a>
    <nav class="hnav" aria-label="Page">
      <a class="opt" href="#care">Read with care</a>
      <a class="opt" href="aws.html">AWS report</a>
      <a class="opt" href="../releases.html">Releases</a>
      <button class="icon-btn" id="themeBtn" aria-label="Toggle light or dark theme" title="Toggle theme">&#9680;</button>
    </nav>
  </div>
</header>
<main>
<section>
  <div class="wrap">
    <div class="eyebrow">Benchmarks</div>
    <h1>YANG-DB on Google Cloud.</h1>
    <p class="lead">YANG-DB next to a self-managed OpenSearch on Google Kubernetes Engine (GKE), as a small test setup. @@COUNT@@
      A measure that a run did not produce says "not measured".</p>
  </div>
</section>
@@RUNS@@
<section id="care">
  <div class="wrap">
    <h2>Read these with care</h2>
    <div class="nmbox"><ul>
      <li><b>One run is one sample</b>, on small machines (2 or 4 vCPUs) with one OpenSearch node. Treat the figures as an order of magnitude, not a promise.</li>
      <li><b>This does not rank the clouds.</b> The <a href="aws.html">AWS runs</a> used a managed service and other machines.</li>
      <li><b>Restart time was not measured.</b> The script's clock started too late. That the engine keeps its data over a restart was checked.</li>
      <li><b>Cost is not recorded yet.</b></li>
      <li><b>A production setup on Google Cloud has not been tried.</b></li>
    </ul></div>
    <div class="links"><a href="@@GH@@docs/deploy/gcp/README.md">Google Cloud guide</a><a href="@@GH@@docs/deploy/gcp/architecture.md">Architecture</a>
      <a href="@@GH@@docs/deploy/gcp/smoke/README.md">Run it yourself</a><a href="@@GH@@docs/benchmarks/gcp">All result files</a></div>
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
(function () {
  var root = document.documentElement;
  try { var t = localStorage.getItem("yangdb-theme"); if (t) root.dataset.theme = t; } catch (e) {}
  document.getElementById("themeBtn").addEventListener("click", function () {
    var dark = root.dataset.theme ? root.dataset.theme === "dark" : !matchMedia("(prefers-color-scheme: light)").matches;
    root.dataset.theme = dark ? "light" : "dark";
    try { localStorage.setItem("yangdb-theme", root.dataset.theme); } catch (e) {}
  });
})();
</script>
</body>
</html>
"""


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
