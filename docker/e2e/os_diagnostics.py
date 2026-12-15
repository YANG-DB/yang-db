#!/usr/bin/env python3
"""One line of OpenSearch state that tells a refused request's cause apart, and the tail of the engine log (Q54).

    python3 docker/e2e/os_diagnostics.py --label "after F1a"                     # localhost:9200, dragons-graph
    python3 docker/e2e/os_diagnostics.py --label failure --log-lines 40

A 429 from OpenSearch is one of: too many scroll contexts (scroll_current against search.max_open_scroll_context), a
circuit breaker (breakers tripped, heap), or a full search queue (search thread pool rejected). The line carries all
of them. Reads only local endpoints; never fails the step (prints what it could not read). Python 3 standard library
only.
"""
import argparse, json, subprocess, sys, urllib.request

DEFAULT_MAX_SCROLL = "500 (default)"
BREAKERS = ("parent", "request", "in_flight_requests", "fielddata")


def get(url, timeout=10):
    with urllib.request.urlopen(urllib.request.Request(url, headers={"Accept": "application/json"}),
                                timeout=timeout) as r:
        return json.loads(r.read() or b"{}")


def summarize(node_stats, cluster_settings=None):
    """`key=value` pairs, one per measure, summed over the nodes of `_nodes/stats/indices/search,jvm,breaker,
    thread_pool` and with search.max_open_scroll_context from `_cluster/settings?include_defaults=true`."""
    totals = {"scroll_current": 0, "open_contexts": 0, "scroll_total": 0, "search_rejected": 0, "search_queue": 0,
              "search_active": 0}
    heap = []
    tripped = {b: 0 for b in BREAKERS}
    for node in (node_stats.get("nodes") or {}).values():
        search = ((node.get("indices") or {}).get("search")) or {}
        for k in ("scroll_current", "open_contexts", "scroll_total"):
            totals[k] += int(search.get(k) or 0)
        pool = ((node.get("thread_pool") or {}).get("search")) or {}
        totals["search_rejected"] += int(pool.get("rejected") or 0)
        totals["search_queue"] += int(pool.get("queue") or 0)
        totals["search_active"] += int(pool.get("active") or 0)
        mem = ((node.get("jvm") or {}).get("mem")) or {}
        if "heap_used_percent" in mem:
            heap.append(int(mem["heap_used_percent"]))
        for b in BREAKERS:
            tripped[b] += int((((node.get("breakers") or {}).get(b)) or {}).get("tripped") or 0)
    out = dict(totals)
    out["heap_used_percent"] = max(heap) if heap else "not read"
    out["breakers_tripped"] = ",".join(f"{b}:{n}" for b, n in tripped.items())
    out["max_open_scroll_context"] = max_scroll(cluster_settings)
    return out


def max_scroll(cluster_settings):
    if not cluster_settings:
        return "not read"
    for scope in ("transient", "persistent", "defaults"):
        value = ((cluster_settings.get(scope) or {}).get("search") or {}).get("max_open_scroll_context")
        if value is not None:
            return str(value) if scope != "defaults" else f"{value} (default)"
    return DEFAULT_MAX_SCROLL


def line(label, values):
    return f"OS_DIAG {label}: " + " ".join(f"{k}={v}" for k, v in values.items())


ERROR_WORDS = ("ERROR", "Exception", "OutOfMemory", "closed")


def engine_log(container):
    try:
        r = subprocess.run(["docker", "logs", container], capture_output=True, text=True, timeout=60)
    except (OSError, subprocess.SubprocessError) as e:
        return [f"(engine log not read: {e})"]
    return (r.stdout + r.stderr).splitlines()


def tail(log, lines, errors_only=False):
    """The last `lines` lines of a log (with errors_only, of those naming an error), each cut to 300 characters."""
    picked = [l for l in log if any(w in l for w in ERROR_WORDS)] if errors_only else log
    return [l[:300] for l in picked[-lines:]] if lines > 0 else []


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    p.add_argument("--opensearch", default="http://localhost:9200")
    p.add_argument("--label", default="now")
    p.add_argument("--engine-container", default="dragons-graph")
    p.add_argument("--log-lines", type=int, default=20, help="engine log lines to print; 0 for none")
    p.add_argument("--error-lines", type=int, default=10,
                   help="of the whole engine log, the last lines that name an error; 0 for none")
    a = p.parse_args(argv)
    try:
        stats = get(f"{a.opensearch}/_nodes/stats/indices,jvm,breaker,thread_pool"
                    "?filter_path=nodes.*.indices.search,nodes.*.jvm.mem.heap_used_percent,nodes.*.breakers,"
                    "nodes.*.thread_pool.search")
        try:
            settings = get(f"{a.opensearch}/_cluster/settings?include_defaults=true"
                           "&filter_path=*.search.max_open_scroll_context")
        except (OSError, ValueError):
            settings = None
        print(line(a.label, summarize(stats, settings)))
    except (OSError, ValueError) as e:
        print(f"OS_DIAG {a.label}: OpenSearch stats not read ({e})")
    if a.log_lines > 0 or a.error_lines > 0:
        log = engine_log(a.engine_container)
        if a.error_lines > 0:
            print(f"--- engine log, last {a.error_lines} lines naming an error ({a.engine_container})")
            print("\n".join(tail(log, a.error_lines, errors_only=True)))
        if a.log_lines > 0:
            print(f"--- engine log, last {a.log_lines} lines ({a.engine_container})")
            print("\n".join(tail(log, a.log_lines)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
