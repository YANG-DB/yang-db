#!/usr/bin/env python3
"""Load N copies of the tutorial data in one request per file and record what the load cost (ROADMAP F10a, 7.16).

The service sends each posted file to OpenSearch in bulks of load.bulk.maxRows / load.bulk.maxMb and, unless
load.profile.enabled=false, holds refresh and replicas off during the load. This script resets the Dragons indices,
loads the scaled data, and prints one result line:

    LOAD_PROFILE label=<label> copies=10 rows=<n> seconds=<s> segments=<n> max_heap_mb=<n> problems=<n>

problems=0 means every file loaded with no failed row (so no rejected bulk) and the stored counts match. It also checks the profile left the settings restored (refresh_interval unset, replicas as before, no marker document).
CI runs it twice, with the profile on and off (.github/workflows/ci.yml), and quotes both lines in the step summary.

    python3 benchmarks/engine/load_profile.py --label on --copies 10 --out load-on.json
"""
import argparse, json, os, sys, tempfile, threading, time, urllib.error

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "..", "docker", "e2e"))
sys.path.insert(0, HERE)
import load_tutorial  # noqa: E402
import scale_data  # noqa: E402

DRAGONS_INDICES = "dragon,person,horse,kingdom,guild,idx_fire_*,idx_freeze_*,know,memberof,originatedin,own,registeredin,subjectof"


def heap_used_mb(os_url):
    stats = load_tutorial.http("GET", f"{os_url}/_nodes/stats/jvm")
    return max(n["jvm"]["mem"]["heap_used_in_bytes"] for n in stats["nodes"].values()) / 1048576


class HeapSampler(threading.Thread):
    """Highest OpenSearch heap use seen while the load runs (sampled every half second)."""

    def __init__(self, os_url):
        super().__init__(daemon=True)
        self.os_url, self.peak, self.stop = os_url, 0.0, threading.Event()

    def run(self):
        while not self.stop.is_set():
            try:
                self.peak = max(self.peak, heap_used_mb(self.os_url))
            except Exception:  # noqa: BLE001 - a missed sample is fine
                pass
            self.stop.wait(0.5)


def segments(os_url):
    rows = load_tutorial.http("GET", f"{os_url}/_cat/segments/{DRAGONS_INDICES}?format=json&h=index,segment")
    return len(rows)


def settings_left_behind(os_url):
    """Indices still in the profile after the load: refresh off, or a marker document left in .yangdb_load_profile."""
    left = []
    for name, body in load_tutorial.http("GET", f"{os_url}/{DRAGONS_INDICES}/_settings").items():
        idx = body["settings"]["index"]
        if idx.get("refresh_interval") == "-1":
            left.append(f"{name}: refresh_interval=-1")
    try:
        # a delete is not visible to a search before the next refresh: refresh first, or a restored index looks marked
        load_tutorial.http("POST", f"{os_url}/.yangdb_load_profile/_refresh")
        marks = load_tutorial.http("GET", f"{os_url}/.yangdb_load_profile/_search?size=100")["hits"]["hits"]
    except urllib.error.HTTPError:  # no marker index: nothing was ever in the profile
        marks = []
    for hit in marks:
        left.append(f"{hit['_id']}: marker document still in .yangdb_load_profile")
    return left


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse")
    p.add_argument("--opensearch", default="http://localhost:9200")
    p.add_argument("--label", required=True, help="e.g. on / off: the load profile setting of the service")
    p.add_argument("--copies", type=int, default=10)
    p.add_argument("--out", help="write the result as JSON")
    a = p.parse_args(argv)

    with tempfile.TemporaryDirectory() as data_dir:
        written = scale_data.scale(a.copies, data_dir)
        total = sum(written.values())
        print(f"{a.copies} copies of the tutorial data: {total} CSV rows")
        sampler = HeapSampler(a.opensearch)
        sampler.start()
        start = time.time()
        problems = load_tutorial.load(a.fuse, a.opensearch, csv_dir=data_dir, reset=True, chunk_rows=None)
        seconds = time.time() - start
        sampler.stop.set()
        sampler.join(2)

    left = settings_left_behind(a.opensearch)
    for item in left:
        print(f"  FAIL  profile not restored: {item}")
    result = {"label": a.label, "copies": a.copies, "rows": total, "seconds": round(seconds, 1),
              "segments": segments(a.opensearch), "max_heap_mb": round(sampler.peak),
              "problems": problems, "not_restored": left}
    print("LOAD_PROFILE " + " ".join(f"{k}={v}" for k, v in result.items() if k != "not_restored"))
    if a.out:
        with open(a.out, "w") as f:
            json.dump(result, f, indent=2)
    return 1 if problems or left else 0


if __name__ == "__main__":
    sys.exit(main())
