#!/usr/bin/env python3
"""The aggregation benchmark of the GCP smoke test, run in the client pod by gke.sh (AGG_BENCH=1) after the checks passed: the AWS
smoke's agg_bench.py, the same code, against an OpenSearch that asks for a user and a password (run_checks.sign_in).

    python3 run_agg.py --rows 1000000 --load-rows 1000000 --results-json results.json

Every other argument goes to agg_bench.py as it is. Environment: OPENSEARCH_PASSWORD. The results are the key agg_bench of the file.

When a case fails because the engine cannot be reached (a pod that restarted, for one), the file ENGINE_UNREACHABLE_FILE (engine-unreachable,
in the working folder) records the case, so that gke.sh saves the pods' state at once. The later cases are tried only when the engine answers
its health check again; a case that is not tried is a failed case that says "engine unreachable since case X; see pods.txt"."""
import argparse, os, re, sys, urllib.error, urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import run_checks  # noqa: E402  (puts the AWS smoke's and docker/e2e's scripts on the path)
import agg_bench  # noqa: E402

ENGINE_UNREACHABLE_FILE = "engine-unreachable"
# what a failed case's message looks like when the engine did not answer at all (agg_bench.run_case: "<exception type>: <text>")
# (an HTTP answer, "run N: HTTP 500: ...", is an answer and never matches; a transport error is confirmed with a health check before it counts)
UNREACHABLE = re.compile(r"^(URLError|ConnectionRefusedError|ConnectionResetError|RemoteDisconnected|TimeoutError|timeout|socket\.timeout|OSError|BrokenPipeError)\b.*"
                         r"(Connection refused|Connection reset|RemoteDisconnected|Remote end closed|Name or service not known|timed out|No route to host)", re.S)
RECOVERY_SECONDS = int(os.environ.get("ENGINE_RECOVERY_SECONDS", "300"))


def engine_answers(fuse):
    """True when the engine answers its health check, with any status; False when it cannot be reached."""
    try:
        urllib.request.urlopen(fuse.rstrip("/") + "/health", timeout=5).close()
    except urllib.error.HTTPError:
        return True
    except Exception:  # noqa: BLE001 - any transport error: not reachable
        return False
    return True


def wait_for_engine(fuse, seconds, sleep=None):
    """True when the engine answers within the given seconds (polled every 10 s; once when 0)."""
    import time
    sleep = sleep or time.sleep
    for _ in range(max(1, seconds // 10 + 1)):
        if engine_answers(fuse):
            return True
        if seconds > 0:
            sleep(10)
    return False


def watch_engine(fuse, run_case=None, marker=ENGINE_UNREACHABLE_FILE, recovery=None):
    """A replacement for agg_bench.run_case: the same, until a case fails for want of an answer; then each later case is tried only when the
    engine answers again. One line is printed, once, when the engine is first lost. Results keep the same keys: a case not tried is a plain failed case."""
    run_case = run_case or agg_bench.run_case
    lost = {"since": None, "waited": False}
    recovery = RECOVERY_SECONDS if recovery is None else recovery

    def run(case, ctx):
        if lost["since"] is not None and not lost["waited"]:
            lost["waited"] = True   # the first case after a loss waits for a restart; the others only look once
            if wait_for_engine(fuse, recovery):
                lost["since"], lost["waited"] = None, False
        if lost["since"] is not None and not engine_answers(fuse):
            entry = {k: None for k in ("wall_ms", "reference_took_ms", "rows_matched", "groups_returned", "partial_flag", "comparator_rows",
                                      "os_bytes_read", "engine_heap_peak", "engine_gc")}
            entry.update(id=case["id"], title=case["title"], slice=case["slice"], status="failed", correct=False,
                         cypher=agg_bench.cypher_of(case, ctx["scope"]), message=f"engine unreachable since case {lost['since']}; see pods.txt")
            return entry
        entry = run_case(case, ctx)
        if entry.get("status") == "failed" and UNREACHABLE.search(entry.get("message") or "") and not engine_answers(fuse):
            if lost["since"] is None:
                lost["since"] = case["id"]
                print(f"engine unreachable since case {case['id']}: later cases are tried only when it answers again (pods.txt has the pods' state)", flush=True)
                try:
                    with open(marker, "w") as f:
                        f.write(case["id"] + "\n")
                except OSError:
                    pass
        elif lost["since"] is not None:
            lost["since"] = None   # it answered again: a later loss is a new one
            lost["waited"] = False
        return entry
    return run


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://yangdb:8888/fuse")
    p.add_argument("--opensearch", default="http://opensearch:9200")
    p.add_argument("--user", default="admin")
    a, rest = p.parse_known_args(argv)
    run_checks.sign_in(a.opensearch, a.user, os.environ["OPENSEARCH_PASSWORD"])
    original, agg_bench.run_case = agg_bench.run_case, watch_engine(a.fuse)
    try:
        return agg_bench.main(["--local-opensearch", a.opensearch, "--fuse", a.fuse, *rest])
    finally:
        agg_bench.run_case = original


if __name__ == "__main__":
    sys.exit(main())
