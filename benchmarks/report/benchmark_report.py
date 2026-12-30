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
FORBIDDEN = [r"\b\d{12}\b", r"arn:", r"amazonaws", r"@", r"search-", r"yangdb-smoke-", r"\b\d{1,3}(?:\.\d{1,3}){3}\b", r"\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b"]
# The probes of the latency rows, in the order shown; any other probe in a file is shown after them.
LATENCY_PROBES = ["count of Dragon", "one hop MemberOf", "first page of 10 Persons"]
LATENCY_BULK_PROBES = LATENCY_PROBES + ["count of Horse (bulk rows)", "first page of 10 Horses"]
NOT_MEASURED = None
# Runs at a smaller row count than the scale's own run, kept beside it (the file large-1m-standing.json has "scale": "large-1m"): their page titles.
EXTRA_TITLES = {"large-1m": "Large, 1,000,000 rows",
                "large-10m-2": "Large, 10,000,000 rows, second run, 2026-12-26, partial (failed)",
                "large-10m-3": "Large, 10,000,000 rows, third run, 2026-12-26, passed",
                # the dedicated projection smoke (aws-projection-smoke.yml) runs on the standing domain: projection-standing.json, "scale": "projection"
                "projection": "Projections (dedicated run)",
                # the engine-on-EC2 smoke (aws-engine-ec2-smoke.yml), also on the standing domain: ec2-standing.json, "scale": "ec2"
                "ec2": "Engine on AWS (EC2), 100,000,000 rows, partial projection, 2026-12-27",
                "ec2-1m": "Engine on AWS (EC2), 1,000,000 rows, first run, 2026-12-27",
                # the shard-count slicing run and the 20,000,000-row calibration, both engine-on-EC2 on a standing domain, 2026-12-28
                "ec2-shards": "Engine on AWS (EC2), 5,000,000 rows, slicing with 1 to 8 primary shards, 2026-12-28",
                "ec2-20m": "Engine on AWS (EC2), 20,000,000 rows, size calibration, 2026-12-28",
                # the 40,000,000-row load sweep (1, 2, 4, 8 streams, 6 shards) and the 100 GB load (1,400,000,000 rows), 2026-12-29
                "ec2-sweep-40m": "Engine on AWS (EC2), 40,000,000 rows, load sweep with 1 to 8 streams, 6 primary shards, 2026-12-29",
                "agg-1m": "Engine on AWS (EC2), aggregation benchmark, 1,000,000 rows, 2026-12-29",
                "ec2-100gb": "Engine on AWS (EC2), 1,400,000,000 rows (100 GB), 8 load streams, 6 primary shards, 2026-12-29"}
# Runs of EXTRA_TITLES that are built but have no numbers yet: the page names each as not run until its file is committed.
PLANNED = ["ec2-standing"]
# A run with several engine tasks behind a balancer is committed next to its scale: small-multi-task.json (its "scale" is "small").
MULTI_SUFFIX = "-multi-task"
# A run against a standing domain (made by hand, its own size) is committed next to its scale: small-standing.json (its "scale" is "small",
# its "standing_domain" is true). Only these files may say standing_domain true, and they must.
STANDING_SUFFIX = "-standing"


def base_scale(name):
    """The scale a run file belongs to: its name without the -multi-task and -standing suffixes."""
    return name.removesuffix(MULTI_SUFFIX).removesuffix(STANDING_SUFFIX)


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
    """{run name: parsed JSON} of every docs/benchmarks/aws/*.json (the name is the scale, <scale>-multi-task or <scale>-standing); raises ValueError for a file that is not what it should be."""
    out = {}
    for path in sorted(glob.glob(os.path.join(data_dir or DATA, "*.json"))):
        name = os.path.basename(path)[:-5]
        with open(path) as f:
            d = json.load(f)
        if d.get("scale") != base_scale(name):
            raise ValueError(f"{os.path.basename(path)}: its scale is {d.get('scale')!r}, the file name says {name!r}")
        if bool(d.get("standing_domain")) != name.removesuffix(MULTI_SUFFIX).endswith(STANDING_SUFFIX):
            raise ValueError(f"{os.path.basename(path)}: a run on a standing domain is committed as <scale>{STANDING_SUFFIX}.json, and only such a run (standing_domain is {d.get('standing_domain')!r}, the file name says {name!r})")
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


def slice_test_rows(t):
    """One row per case of the slice test (a script that copies one index to another, no engine): rows per second, and where a page's time went."""
    if not isinstance(t, dict) or not t.get("runs"):
        return []
    r = [("Slice test: rows copied, rows per page", f"{num(t.get('rows')) or 'n/a'}, {num(t.get('page_rows')) or 'n/a'}")]
    for e in t["runs"]:
        label = (f"Slice test, {e.get('case')}, {num(e.get('shards'))} primary shard(s), {num(e.get('workers'))} worker(s), "
                 f"{num(e.get('bulks_in_flight'))} bulk(s) in flight each")
        r.append((label, None if e.get("rows_per_second") is None else
                  f"{num(e['rows_per_second'])} rows/s; bulk {num(e.get('bulk_ms')) or 'n/a'} ms; read {num(e.get('read_ms_per_page')) or 'n/a'} ms and write wait "
                  f"{num(e.get('write_wait_ms_per_page')) or 'n/a'} ms per page; {num(e.get('bulk_rejections')) or 'n/a'} bulks rejected"))
    r += [("Slice test: domain CPU and write queue", None)]   # the harness could not read them (null in the file)
    return r


def measure_rows(d):
    """[(label, value text or None)] for one scale's result: every row of the table, None = not measured."""
    partial = ["Results", "partial: the run was cut off, only what was measured before is here"]
    r = [("Bulk load, seconds", num(get(d, "bulk_load", "seconds"), "s")),
         ("Bulk load, rows per second", num(get(d, "bulk_load", "rows_per_second"), "rows/s"))]
    bl = get(d, "bulk_load") or {}
    if bl.get("workers") is not None:   # only a run that recorded its load streams; older files render as before
        r.append(("Bulk load, requests in flight at once (streams)", num(bl.get("workers"))))
        if bl.get("shards") is not None:
            r.append(("Primary shards of the data index (latency is not comparable with a run on another count)", num(bl.get("shards"))))
        if bl.get("request_seconds_p50") is not None or bl.get("request_seconds_p95") is not None:
            r.append(("Bulk load, seconds per request, p50 / p95", f"{num(bl.get('request_seconds_p50')) or 'n/a'} / {num(bl.get('request_seconds_p95')) or 'n/a'} s"))
        for cp in bl.get("checkpoints") or []:
            r.append((f"Bulk load checkpoint after {num(cp.get('requests_answered'))} requests: domain count against rows stored",
                      f"{num(cp.get('rows_stored')) or 'n/a'} against {num(cp.get('rows_answered')) or 'n/a'}, " + ("matched" if cp.get("reconciled") else "DIFFERED")))
    sweep = get(d, "load_sweep")
    if isinstance(sweep, dict):   # only the load sweep run
        r.append(("Load sweep: rows per step, primary shards", f"{num(sweep.get('rows_per_step')) or 'n/a'}, {num(sweep.get('shards')) or 'not recorded'}"))
        for st in sweep.get("steps") or []:
            t = f"Load sweep, {num(st.get('streams'))} stream(s): "
            r += [(t + "rows per second", num(st.get("rows_per_second"), "rows/s")),
                  (t + "seconds, failed rows", None if st.get("seconds") is None else f"{num(st['seconds'])} s, {num(st.get('failed_rows')) or 'n/a'} failed"),
                  (t + "domain count against rows stored", None if st.get("count_reconciled") is None else
                   f"{num(st.get('rows_stored')) or 'n/a'}, " + ("matched" if st["count_reconciled"] else "DIFFERED")),
                  (t + "seconds per request, p50 / p95", None if st.get("request_seconds_p50") is None else
                   f"{num(st['request_seconds_p50'])} / {num(st.get('request_seconds_p95')) or 'n/a'} s"),
                  (t + "domain write rejections, CPU / heap after (highest node)", None if st.get("domain_write_rejected_during") is None and st.get("domain_cpu_percent_after") is None else
                   f"{num(st.get('domain_write_rejected_during')) or 'n/a'}; {num(st.get('domain_cpu_percent_after')) or 'n/a'} % / {num(st.get('domain_heap_percent_after')) or 'n/a'} %"),
                  (t + "engine CPU and heap", None)]   # the harness does not sample them: always "not measured"
        if sweep.get("go") is not None:
            r.append((f"Load sweep go / no-go ({num(sweep.get('go_rows_per_second'))} rows/s at 4 or 8 streams, 0 failed rows)", "go" if sweep["go"] else "no-go"))
    proj = get(d, "projection") or []
    if d.get("partial"):
        r.insert(0, tuple(partial))
    if not proj and not isinstance(sweep, dict):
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
    pool = get(d, "projection_pool")
    if pool:   # only the dedicated projection run has it; readings at the two ends of the run, not a peak
        r += [("Thread pool during the run: write rejections", num(pool.get("write_rejected_during"))),
              ("Thread pool during the run: search rejections", num(pool.get("search_rejected_during"))),
              ("CPU, highest node, before / after (one reading each)", None if pool.get("cpu_percent_before_max") is None and pool.get("cpu_percent_after_max") is None else
               f"{num(pool.get('cpu_percent_before_max')) or 'n/a'} / {num(pool.get('cpu_percent_after_max')) or 'n/a'} %"),
              ("Heap, highest node, before / after (one reading each)", None if pool.get("heap_percent_before_max") is None and pool.get("heap_percent_after_max") is None else
               f"{num(pool.get('heap_percent_before_max')) or 'n/a'} / {num(pool.get('heap_percent_after_max')) or 'n/a'} %")]
    r += slice_test_rows(get(d, "slice_test"))
    st = get(d, "storage")
    if isinstance(st, dict) and ("stages" in st or "bytes_per_row_total" in st):   # only a run that recorded the size at each stage; older files render as before
        r += [("Data index on disk after the load, primary / total", None if st.get("primary_store_bytes") is None else
               f"{num(st['primary_store_bytes'])} / {num(st.get('total_store_bytes')) or 'n/a'} bytes"),
              ("Bytes per row after the load, primary / total", None if st.get("bytes_per_row_primary") is None else
               f"{num(st['bytes_per_row_primary'])} / {num(st.get('bytes_per_row_total')) or 'n/a'}"),
              ("Replicas of the data index", num(st.get("replicas")))]
        for e in st.get("stages") or []:
            if e.get("stage") != "after_projection":
                if e.get("disk_used_percent_max") is not None:
                    r.append(("Disk used after the load, highest node", num(e["disk_used_percent_max"], "%")))
                continue
            t = f"After the projection of about {num(e.get('target_rows'))} rows: "
            h, p = (e.get("indices") or {}).get("horse") or {}, (e.get("indices") or {}).get("projection_dragons") or {}
            r += [(t + "data index on disk, primary / total", None if h.get("primary_store_bytes") is None else
                   f"{num(h['primary_store_bytes'])} / {num(h.get('total_store_bytes')) or 'n/a'} bytes"),
                  (t + "saved-results index on disk, primary / total", None if p.get("primary_store_bytes") is None else
                   f"{num(p['primary_store_bytes'])} / {num(p.get('total_store_bytes')) or 'n/a'} bytes"),
                  (t + "disk used, highest node", num(e.get("disk_used_percent_max"), "%"))]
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
    r += agg_bench_rows(get(d, "agg_bench"))
    r.append(("AWS cost of the run", None))   # never measured: the run does not read the bill
    return r


def agg_bench_rows(a):
    """The rows of the aggregation benchmark (agg_bench.py, key agg_bench of results.json); none for a run without it, so old files render as before."""
    if not isinstance(a, dict) or not a.get("cases"):
        return []
    r = [("Aggregation benchmark: generated rows / rows in the Horse index", None if a.get("rows") is None else f"{num(a['rows'])} / {num(a.get('index_rows')) or 'n/a'}"),
         ("Aggregation benchmark: runs per case", f"{num(a.get('cold_runs')) or 'n/a'} cold, {num(a.get('warm_runs')) or 'n/a'} warm"),
         ("Aggregation benchmark: max groups", num(a.get("max_groups"))),
         ("Aggregation benchmark: engine heap peak, GC, bytes OpenSearch read", None)]   # the script does not read them
    if a.get("partial"):
        r.insert(0, ("Aggregation benchmark: INCOMPLETE", f"the run was cut off after {len(a['cases'])} cases; the others did not run"))
    for c in a["cases"]:
        w, label = c.get("wall_ms") or {}, f"Aggregation: {c.get('title') or c.get('id')}"
        if c.get("status") == "ok":
            v = f"p50 {num(w.get('p50'))} ms, p95 {num(w.get('p95'))} ms, cold {num(w.get('cold'))} ms; {num(c.get('groups_returned')) or 0} groups; answer equals OpenSearch's"
            if c.get("partial_flag"):
                v += f"; flagged partial ({c['partial_flag']})"
            r.append((label, v))
        elif c.get("status") == "skipped":
            r.append((label, "skipped: " + str(c.get("message") or "not supported by this engine version")))
        else:
            r.append((label, "FAILED: " + str(c.get("message") or "no message")))
    return r


# The groups of the aggregation table, in page order: (title, test on the case id). The first group that matches wins.
AGG_GROUPS = [("Counts", lambda i: i.startswith("count/") and "hop" not in i), ("Pushdown to OpenSearch", lambda i: i.startswith("pushdown/")),
              ("Sum, average, minimum, maximum", lambda i: i.split("/")[0] in ("sum", "avg", "min", "max")),
              ("Distinct count", lambda i: i.startswith("distinct/")), ("Fold in the engine", lambda i: i.startswith("fold/")),
              ("Hops", lambda i: i.startswith("count/hop")), ("Compared with saving the rows (paths, projections)", lambda i: i.startswith("compare/"))]


def agg_table(a):
    """The aggregation benchmark as one table of cases in groups (counts, pushdown, sum/avg/min/max, distinct, fold, hops, compare), or "" for a run without it.
    Per case: p50, p95 and cold wall time of the engine, the time OpenSearch took for the reference query, groups, and whether the answer equals the reference."""
    if not isinstance(a, dict) or not a.get("cases"):
        return ""
    groups, other = [[t, []] for t, _ in AGG_GROUPS], []
    for c in a["cases"]:
        i = str(c.get("id"))
        k = next((n for n, (_, test) in enumerate(AGG_GROUPS) if test(i)), None)
        (groups[k][1] if k is not None else other).append(c)
    if other:
        groups.append(["Other", other])
    body = ""
    for title, cases in groups:
        if not cases:
            continue
        body += f'<tr class="grp"><th scope="rowgroup" colspan="7">{html.escape(title)}</th></tr>\n'
        for c in cases:
            w = c.get("wall_ms") or {}
            ok = c.get("status") == "ok"
            correct = "yes" if ok and c.get("correct") else ("no" if ok else html.escape(str(c.get("status") or "n/a")))
            flag = c.get("partial_flag")
            note = f' <span class="muted">cut at the {num(a.get("max_groups"))}-group limit, by design</span>' if flag and "maxGroups" in str(flag) else (
                f' <span class="muted">{html.escape(str(flag).split(":")[0])}</span>' if flag else "")
            body += ("<tr><th scope=\"row\">" + html.escape(str(c.get("title") or c.get("id"))) + note + "</th>"
                     + "".join(f"<td>{cell(num(v, 'ms') if ok else None)}</td>" for v in (w.get("p50"), w.get("p95"), w.get("cold"), c.get("reference_took_ms")))
                     + f"<td>{cell(num(c.get('groups_returned')))}</td><td>{correct}</td></tr>\n")
    return ('<h4>Aggregation benchmark, case by case</h4>\n<p class="muted">Time is the median (p50) and the 95th percentile (p95) of '
            f'{num(a.get("warm_runs")) or "n/a"} warm runs, and the first (cold) run, in milliseconds. "OpenSearch took" is the time OpenSearch reported for the '
            'reference query that the answer is compared with. Correct means the engine\'s answer equals the reference.</p>\n<div class="tbl"><table>\n'
            '<thead><tr><th>Case</th><th>p50</th><th>p95</th><th>Cold</th><th>OpenSearch took</th><th>Groups</th><th>Correct</th></tr></thead>\n'
            f'<tbody>\n{body}</tbody></table></div>')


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
    if d.get("engine_heap"):
        facts.insert(3, ("Engine heap", heap_text(d["engine_heap"]) or d["engine_heap"]))
    if d.get("engine_host"):
        facts.insert(3, ("Engine on", f"EC2 {d['engine_host']}"))
    facts_html = "".join(f"<span>{html.escape(k)} <b>{cell(v)}</b></span>" for k, v in facts)
    body = "".join(f'<tr><th scope="row">{html.escape(l)}</th><td>{cell(v)}</td></tr>\n' for l, v in measure_rows(d))
    return (f'<h3 id="{name}">{html.escape(title)}</h3>\n<div class="fact">{facts_html}</div>\n<div class="tbl"><table>\n'
            '<thead><tr><th>Measure</th><th>Value</th></tr></thead>\n'
            f'<tbody>\n{body}</tbody></table></div>' + ("\n" + multi_task_table(d.get("multi_task")) if d.get("multi_task") else "")
            + ("\n" + agg_table(d.get("agg_bench")) if agg_table(d.get("agg_bench")) else ""))


def heap_text(h):
    """'2g' -> '2 GB', '512m' -> '512 MB'; None when the run did not record an engine heap."""
    m = re.fullmatch(r"(\d+)([gGmM])", h) if isinstance(h, str) else None
    return f"{m.group(1)} {m.group(2).upper()}B" if m else None


def run_order(results):
    """[(run name, label)] in page order: the scales, then each <scale>-multi-task run, then any other file."""
    known = [n for n, _ in SCALES]
    titles = {**dict(SCALES), **EXTRA_TITLES}
    names = [n for n in known if n in results]
    names += [n + MULTI_SUFFIX for n in known if n + MULTI_SUFFIX in results]
    names += sorted(n for n in results if n not in names)
    out = []
    for n in names:
        base = base_scale(n)
        label = titles.get(base, base.capitalize())
        if n.removesuffix(MULTI_SUFFIX).endswith(STANDING_SUFFIX):
            it = results[n].get("instance_type")
            label += ", standing domain" + (f", {it.removesuffix('.search')}" if isinstance(it, str) and it else "")
            hp = heap_text(results[n].get("engine_heap"))
            if hp:
                label += f", {hp} engine heap"
            nodes = get(results[n], "cluster", "data_nodes")
            if isinstance(nodes, int) and nodes > 1:
                label += f", {nodes} data nodes"
        if n.endswith(MULTI_SUFFIX):
            k = get(results[n], "multi_task", "engine_tasks")
            label += f", {k} engines" if isinstance(k, int) else ", several engines"
        out.append((n, label))
    return out

# The run table: (id, header, kind, shown at first, hint). kind: "text" sorts as text, "num" sorts by the data-v number. Every
# value is read from the run's own file (run_cells); a run that lacks a field shows a dash and sorts last.
RUN_COLUMNS = [("run", "Run", "text", True, "The run, as named in the run list"), ("date", "Date (UTC)", "text", True, "date"),
               ("kind", "Kind", "text", True, "What the file holds beyond the smoke checks"),
               ("rows", "Rows", "num", True, "bulk_rows"), ("rps", "Load rows/s", "num", True, "bulk_load.rows_per_second"),
               ("secs", "Load seconds", "num", False, "bulk_load.seconds"), ("workers", "Load streams", "num", False, "bulk_load.workers"),
               ("bpr", "Bytes/row", "num", True, "storage.bytes_per_row_primary"), ("shards", "Shards", "num", True, "storage.shards"),
               ("nodes", "Data nodes", "num", False, "cluster.data_nodes"), ("os", "OpenSearch", "text", True, "opensearch_version"),
               ("instance", "Instance", "text", True, "instance_type"), ("volume", "Volume GB", "num", False, "volume_gb"),
               ("heap", "Engine heap", "num", False, "engine_heap"), ("image", "Engine version", "text", False, "engine_image tag"),
               ("host", "Engine host", "text", False, "engine_host"), ("passed", "Checks passed", "num", True, "checks.passed"),
               ("failed", "Checks failed", "num", True, "checks.failed"), ("agg", "Aggregation cases ok", "num", False, "agg_bench.cases"),
               ("result", "Result", "text", True, "Passed when no check failed")]
FILTER_COLUMNS = ["kind", "os", "result"]
DASH = "\u2013"


def run_kind(d):
    """What the file holds beyond the plain smoke checks, from the sections it carries."""
    for key, name in (("multi_task", "Several engines"), ("load_sweep", "Load sweep"), ("agg_bench", "Aggregation"), ("slice_test", "Shard slicing")):
        if d.get(key):
            return name
    return "Smoke"


def run_cells(key, label, d):
    """{column id: (shown text, sort value)} of one run; (None, None) where the file lacks the field. Nothing is computed beyond a count or a unit change."""
    def n(*path):
        v = get(d, *path)
        return (num(v), v) if isinstance(v, (int, float)) and not isinstance(v, bool) else (None, None)

    def t(*path):
        v = get(d, *path)
        return (str(v), str(v)) if isinstance(v, (str, int, float)) and not isinstance(v, bool) and str(v) != "" else (None, None)
    heap = d.get("engine_heap")
    hm = re.fullmatch(r"(\d+)([gGmM])", heap) if isinstance(heap, str) else None
    img = d.get("engine_image")
    cases = get(d, "agg_bench", "cases")
    failed = get(d, "checks", "failed")
    shards = next((x for x in (get(d, "storage", "shards"), get(d, "bulk_load", "shards"), get(d, "load_sweep", "shards")) if isinstance(x, int)), None)
    cells = {"run": (label, label), "date": t("date"), "kind": (run_kind(d),) * 2, "rows": n("bulk_rows"), "rps": n("bulk_load", "rows_per_second"),
             "secs": n("bulk_load", "seconds"), "workers": n("bulk_load", "workers"), "bpr": n("storage", "bytes_per_row_primary"),
             "shards": (num(shards), shards), "nodes": n("cluster", "data_nodes"), "os": t("opensearch_version"), "instance": t("instance_type"),
             "volume": n("volume_gb"), "heap": (heap_text(heap), int(hm.group(1)) * (1024 if hm.group(2) in "gG" else 1)) if hm else (None, None),
             "image": (img.rsplit(":", 1)[-1], img.rsplit(":", 1)[-1]) if isinstance(img, str) and img else (None, None), "host": t("engine_host"),
             "passed": n("checks", "passed"), "failed": n("checks", "failed"),
             "agg": (f"{sum(1 for c in cases if c.get('status') == 'ok')} of {len(cases)}", sum(1 for c in cases if c.get("status") == "ok")) if isinstance(cases, list) and cases else (None, None),
             "result": (("Passed" if failed == 0 else "Failed"),) * 2 if isinstance(failed, int) else (None, None)}
    return cells


def runs_table(results):
    """The 'All runs' table: one row per run, sortable and filterable by the page script (it works as a plain table without it)."""
    runs = run_order(results)
    if not runs:
        return ""
    rows = [(k, run_cells(k, l, results[k])) for k, l in runs]
    opts = {c: sorted({r[1][c][0] for r in rows if r[1][c][0] is not None}) for c in FILTER_COLUMNS}
    head = {c: h for c, h, *_ in RUN_COLUMNS}
    ths = "".join(f'<th scope="col" data-col="{c}" data-type="{k}" aria-sort="none"><button type="button" class="sortbtn" title="{html.escape(hint if hint[0].isupper() else "File field " + hint)}">{html.escape(h)}'
                  '<span class="arrow" aria-hidden="true"></span></button></th>' for c, h, k, _, hint in RUN_COLUMNS)
    trs = []
    for i, (key, cells) in enumerate(rows):
        tds = []
        for c, _, k, _, _ in RUN_COLUMNS:
            text, v = cells[c]
            inner = html.escape(text) if text is not None else f'<span class="notm" title="no single value in the file">{DASH}</span>'
            if c == "run":
                inner = f'<a href="#run={html.escape(key)}" data-run="{html.escape(key)}">{inner}</a>'
            attr = f' data-v="{html.escape(str(v))}"' if v is not None else ""
            tag = "th" if c == "run" else "td"
            scope = ' scope="row"' if c == "run" else ""
            cls = ' class="n"' if k == "num" else ""
            tds.append(f'<{tag}{scope} data-col="{c}"{attr}{cls}>{inner}</{tag}>')
        trs.append(f'<tr data-key="{html.escape(key)}" data-i="{i}">' + "".join(tds) + "</tr>")
    filters = "".join(f'<label class="flt">{html.escape(head[c])} <select data-filter="{c}"><option value="">All</option>'
                      + "".join(f'<option>{html.escape(o)}</option>' for o in opts[c]) + "</select></label>" for c in FILTER_COLUMNS)
    colbox = "".join(f'<label><input type="checkbox" data-showcol="{c}"{" checked" if on else ""}> {html.escape(h)}</label>' for c, h, _, on, _ in RUN_COLUMNS if c != "run")
    return (f'<section id="runs"><div class="wrap"><div class="eyebrow">Runs</div><h2>All runs</h2>\n'
            '<p class="muted" style="margin:0">One row per run file. Click a column header to sort (again to reverse), filter by text or by column, '
            'choose the columns, and click a run to see its charts below. A dash means the file has no single value for that field.</p>\n'
            '<div class="rtools"><label class="flt grow">Filter <input type="search" id="runq" placeholder="text in a shown column" autocomplete="off"></label>'
            f'{filters}<details class="colmenu"><summary>Columns</summary><div class="colbox">{colbox}</div></details>'
            '<button type="button" id="runreset" class="pill">Reset</button>'
            f'<span class="small" id="runcount" role="status" aria-live="polite">{len(rows)} of {len(rows)} runs</span></div>\n'
            '<div class="tbl" tabindex="0" role="region" aria-label="All runs, scrolls sideways on a narrow screen"><table id="runs-table">'
            f'<caption class="sr">All benchmark runs</caption><thead><tr>{ths}</tr></thead><tbody>\n' + "\n".join(trs) + "\n</tbody></table></div>\n"
            '</div></section>')


def blob(results):
    """The data the charts read: the loaded JSON files, unchanged, and the run order. Safe inside <script>."""
    o = {"runs": [{"key": n, "label": l} for n, l in run_order(results)], "data": results, "gh": GH,
         "probes": LATENCY_BULK_PROBES}
    return json.dumps(o, sort_keys=True, separators=(",", ":"), ensure_ascii=True).replace("</", "<\\/")


def read(name):
    with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), name)) as f:
        return f.read().rstrip("\n")


def render(results):
    known = {n for n, _ in SCALES}
    scales = SCALES + [(n, l) for n, l in run_order(results) if n not in known]
    scales += [(n, f"{EXTRA_TITLES[base_scale(n)]}: not run") for n in PLANNED if n not in results]
    sections = "\n".join(section(n, t, results.get(n)) for n, t in scales)
    banner = "" if results else ('<p class="muted"><b>No run recorded yet.</b> The charts and tables appear here after a person commits '
                                 'the numbers of a real run.</p>')
    return (PAGE.replace("@@STYLE@@", "<style>\n" + read("page.css") + "\n</style>").replace("@@TABLES@@", sections)
            .replace("@@RUNS@@", runs_table(results)).replace("@@BANNER@@", banner).replace("@@GH@@", GH).replace("@@DATA@@", blob(results))
            .replace("@@SCRIPT@@", read("page.js")))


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




PAGE = """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<link rel="icon" href="../favicon.ico" sizes="any"><link rel="icon" href="../favicon.svg" type="image/svg+xml"><link rel="apple-touch-icon" href="../apple-touch-icon.png">
<title>YANG-DB on Amazon OpenSearch Service: benchmark report</title>
<meta name="description" content="Measured numbers of the YANG-DB AWS smoke test: bulk load, saved results, latency, concurrency and several engines behind a balancer. Only what was measured is shown.">
<meta property="og:title" content="YANG-DB on Amazon OpenSearch Service: benchmark report">
<meta property="og:description" content="Charts per run, side by side, 'not measured' where a number was not produced.">
<meta property="og:type" content="website">
<meta property="og:url" content="https://yang-db.github.io/yang-db/benchmarks/aws.html">
@@STYLE@@
</head>
<body>
<header>
  <div class="wrap">
    <a class="brand" href="../">YANG-DB</a>
    <nav class="hnav" aria-label="Page">
      <a class="opt" href="#runs">Runs</a>
      <a class="opt" href="#p-latency">Latency</a>
      <a class="opt" href="#p-bulk">Bulk load</a>
      <a class="opt" href="#p-multi">Several engines</a>
      <a class="opt" href="#p-compare">Compare</a>
      <a class="opt" href="#notmeasured">Not measured</a>
      <a class="opt" href="#how">How to read</a>
      <a class="opt" href="../releases.html">Releases</a>
      <button class="icon-btn" id="themeBtn" aria-label="Toggle light or dark theme" title="Toggle theme">&#9680;</button>
    </nav>
  </div>
</header>
<main>
<section>
  <div class="wrap">
    <div class="eyebrow">Benchmarks</div>
    <h1>YANG-DB on Amazon OpenSearch Service.</h1>
    <p class="lead">What the AWS smoke test measured. Each number comes from one real run against a live domain; a measure the run did not produce
      says "not measured" and is never filled in with an estimate.</p>
    @@BANNER@@
    <noscript><p class="muted"><b>The charts need JavaScript.</b> Every number is also in the tables at the bottom of this page.</p></noscript>
  </div>
</section>

<div id="app">
@@RUNS@@
<div class="switch"><div class="wrap"><span class="lbl">Showing</span><b id="cur-run"></b><a class="small" href="#runs">All runs</a></div></div>

<section id="detail">
  <div class="wrap">
    <div class="eyebrow">Headline</div>
    <p class="muted" id="p-herosub" style="margin:8px 0 0"></p>
    <div class="tiles" id="p-hero"></div>
  </div>
</section>
<section>
  <div class="wrap">
    <div class="eyebrow">Latency</div>
    <div id="p-latency"></div>
  </div>
</section>
<section>
  <div class="wrap">
    <div class="eyebrow">Loading and saved results</div>
    <div id="p-bulk"></div>
    <div id="p-proj"></div>
  </div>
</section>
<section>
  <div class="wrap">
    <div class="eyebrow">Concurrency</div>
    <div id="p-conc"></div>
  </div>
</section>
<section>
  <div class="wrap">
    <div class="eyebrow">Several engines</div>
    <div id="p-multi"></div>
    <div id="p-cluster"></div>
  </div>
</section>
<section>
  <div class="wrap">
    <div class="eyebrow">Compare</div>
    <div id="p-compare"></div>
  </div>
</section>
<section id="notmeasured">
  <div class="wrap"><div class="nmbox" id="p-notmeasured"></div></div>
</section>
</div>

<section id="learned">
  <div class="wrap">
    <h2>What we learned</h2>
    <p class="muted">The large run on a standing domain loaded 750,000 rows. The first attempts sent them in one bulk request and that request failed
      twice; after the engine's load was changed to chunk the rows, the same load stored all 750,000 rows in 3 requests of 250,000. With a 1 GB engine
      heap, the checks after the load then failed (10 checks failed, and 0 of 50 concurrent queries were answered right). The run recorded here used a
      2 GB engine heap and all 62 checks passed. The engine heap is named as the cause because the same checks passed when only the heap changed; no
      heap measurement was taken, so this is an inference, not a measurement.</p>
    <p class="muted">The table and charts show the rerun of 2026-12-19: 2,000,000 rows, a 2 GB engine heap, on the build that fixes Q61 (each search kept
      every hit it had read, so a 2,000,000-row result filled the heap). The same run before the fix failed 6 of 63 checks: the 2,000,000-row projection
      answered 500 with Java heap space and concurrent queries fell to 5 of 50 right. After the fix, 62 checks passed and 0 failed; the 2,000,000-row
      projection saved 2,000,500 rows, and 50 of 50 concurrent queries were right. This was a single run. Counting the Horse rows in pages of 10,000
      takes about 125 seconds, which was not changed by the fix. The 750,000-row run described above is replaced by this one in the table.</p>
    <p class="muted">The Large run shown now is the run of 2026-12-23 on three data nodes (r8g.large, a 2 GB engine heap, no standing index template):
      10,000,000 rows stored in 407.3 seconds (24,550 rows per second), 69.7 bytes per row on the primary, the Horse index on 1 shard with 0 replicas, the
      cluster green, and 50 of 50 concurrent queries right, with and without the bulk rows. The engine ran with a node budget of 20,000,000, a default search
      size of 20,000,000 and a timeout of 3,400 seconds. 64 checks passed and 1 failed. The earlier runs loaded at 21,997 and 13,820 rows per second; the
      cause of the variance between the three runs is not known. Counting the Horse rows in pages of 10,000 now passes: the silent cap of 10,000,000 on
      counts is fixed by PR #511, and the smoke raises the scan size (PR #512). That count took about 416 seconds (median of 2 runs).</p>
    <p class="muted">One check still fails: the projection of about 10,000,000 rows. The smoke ran it as an asynchronous projection, and the failed run now
      records the engine's error. The projection went to the failed state after 4,230,000 rows (423 pages), at about 310 seconds (the smoke recorded
      315.3 seconds until it saw the failure), with an OpenSearch exception whose type is cut off in the recorded text. The cause is therefore not
      confirmed; an investigation is next. The 100,000-row projection passed in this run. The Medium standing run of 2026-12-22 (100,000 rows, three data
      nodes, after the template fix) passed 65 checks and failed 1, the shards-per-node check, whose request-signing fault was fixed afterwards. The
      2,000,000-row run of 2026-12-19 on one r8g.medium node described above is replaced by the 10,000,000-row run in this page (it remains in the
      repository history). AWS cost was not measured.</p>
  </div>
</section>

<section id="failed">
  <div class="wrap">
    <h2>Failed runs and why</h2>
    <p class="muted">Runs 1 and 2 (2026-12-22, one with 10,000,000 rows and one with 100,000 rows, both on three data nodes) failed 29 of their checks each.
      The cause was a stale index template on the standing domain that hid the engine's own mappings; it was found afterwards and the smoke scripts were
      fixed. Run 3, the first 10,000,000-row run with the template fixed, passed 62 checks and failed 3: two answered HTTP 422 because the engine's cap of
      5,000,000 nodes (counted across a whole cursor) was crossed by the scan of 10,000,500 rows, which the smoke now avoids by raising the cap for a bulk
      load, and one was the shards-per-node request-signing fault (query-string commas are now percent-encoded).</p>
    <p class="muted">Run 4, the rerun after those fixes (loaded at 13,820 rows per second), passed 63 checks and failed 2. The count of the Horse rows
      gave 10,000,000 against 10,000,500 stored, because the scan stopped silently at the default search size of 10,000,000; this is fixed (PR #511 and
      PR #512) and passed in the run shown above. The projection of about 10,000,000 rows answered HTTP 500 after 583.9 seconds; it still fails in the run
      shown above, with a different symptom that is now visible (the asynchronous projection failed after 4,230,000 rows). The numbers of the failed runs
      are kept as files under <a href="@@GH@@docs/benchmarks/aws/failed">docs/benchmarks/aws/failed</a>, not as results.</p>
    <p class="muted">The Large 10,000,000-row run of 2026-12-26 (second 10,000,000-row run, same standing domain, run the same day as the 1,000,000-row run) is a
      partial run and it failed: 47 checks passed and 17 failed. The bulk load, the 100,000-row projection and the 10,000,000-row projection were measured
      (10,000,000 rows stored in 440.9 seconds, 22,683 rows per second, 0 failed rows). Every failed check ran after the session credentials had expired
      (the run had lasted about an hour): the domain answered HTTP 403 (the security token included in the request is expired) to the script's own signed calls
      and the engine answered HTTP 500 once its own credentials had expired. These are not measured at 10,000,000 rows: reads, concurrency, the node budget and
      the restart with the bulk rows loaded, thread-pool rejections, the shard spread, the cluster status and the bytes per row. Read the rows of the table
      with that in mind: the restart row and the concurrency-with-bulk-rows row hold values the script recorded although their checks failed (that concurrency
      run answered 0 of 50 queries right, each with HTTP 500, so its queries per second is the rate of the errors). The cause was the harness credentials, which
      lasted one hour; the fix is in a separate pull request (#581, in review when this page was written). The run's file is kept as it was written, the
      failure messages included.</p>
  </div>
</section>

<section id="how">
  <div class="wrap">
    <div class="eyebrow">Reading the charts</div>
    <h2>What these numbers are</h2>
    <p class="muted">Each run is one pass of the <a href="@@GH@@docs/deploy/aws/smoke/README.md">AWS smoke test</a>: a bulk load of generated rows through the
      engine, saving query results (projections) of several sizes and reading them back, query latency and concurrent queries, an engine restart, and the
      domain's write and search rejections. A run with a cluster section says how many nodes it used; one without it is a single data node. One run is one
      sample on one day: treat the figures as an order of magnitude, not a promise. Bars start at zero; the Log button compresses long bars so small ones stay
      visible. Hover or focus (Tab) a row to see its exact values. Different runs used different hardware, so compare them with that in mind. The sizing advice
      that goes with these numbers is in the <a href="@@GH@@docs/deploy/aws.md">AWS guide</a>.</p>
    <div class="links"><span class="muted">Raw files:</span><span id="links-json" class="links" style="margin:0"></span>
      <a href="@@GH@@docs/deploy/aws/smoke/README.md">Runbook</a><a href="@@GH@@docs/benchmarks/aws">All result files</a></div>
  </div>
</section>

<section>
  <div class="wrap">
    <details class="all" id="all" open>
      <summary>Every number as a table</summary>
@@TABLES@@
    </details>
  </div>
</section>
</main>

<footer>
  <div class="wrap">
    <span>YANG-DB &middot; Apache 2.0</span>
    <nav aria-label="Footer"><a href="../">Home</a><a href="https://github.com/YANG-DB/yang-db">GitHub</a><a href="../releases.html">Releases</a></nav>
  </div>
</footer>
<div id="tip" role="tooltip"></div>
<script type="application/json" id="bench-data">@@DATA@@</script>
<script>
@@SCRIPT@@
</script>
</body>
</html>
"""


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
