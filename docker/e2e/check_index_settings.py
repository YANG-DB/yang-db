#!/usr/bin/env python3
"""Check the settings of the indices a load created (ROADMAP 7.15, 7.20): the codec exists in the pinned OpenSearch
image (the indices were created and the tutorial data loaded into them), each graph index has the configured
codec, shards and replicas, and the graph indices are green on a single node. Defaults checked are the quickstart config's:
index.codec zstd_no_dict, 1 shard, 0 replicas. Python 3 standard library only.

    python3 docker/e2e/check_index_settings.py [--opensearch http://localhost:9200] [--codec zstd_no_dict] [--shards 1] [--replicas 0]
"""
import argparse, sys, urllib.request, json

GRAPH = ("dragon", "person", "horse", "kingdom", "guild", "know", "memberof", "originatedin", "own", "registeredin",
         "subjectof", "idx_fire_*", "idx_freeze_*")


def get(url):
    with urllib.request.urlopen(url, timeout=60) as r:
        return json.loads(r.read())


def problems(settings_by_index, codec, shards, replicas):
    """The mismatches in a `GET /<indices>/_settings` answer."""
    bad = []
    if not settings_by_index:
        return ["no graph index found"]
    for name, body in sorted(settings_by_index.items()):
        s = body["settings"]["index"]
        for key, want, got in (("codec", codec, s.get("codec")), ("number_of_shards", str(shards), s.get("number_of_shards")),
                               ("number_of_replicas", str(replicas), s.get("number_of_replicas"))):
            if got != want:
                bad.append(f"{name}: index.{key} is {got!r}, expected {want!r}")
    return bad


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--opensearch", default="http://localhost:9200")
    p.add_argument("--codec", default="zstd_no_dict")
    p.add_argument("--shards", type=int, default=1)
    p.add_argument("--replicas", type=int, default=0)
    a = p.parse_args(argv)
    found = get(f"{a.opensearch}/{','.join(GRAPH)}/_settings?expand_wildcards=open&ignore_unavailable=true")
    bad = problems(found, a.codec, a.shards, a.replicas)
    # health of the graph indices the engine creates from the ontology; other indices (the engine's own system indices,
    # the example pages' data) are listed, not failed: they are created elsewhere without these settings
    status = get(f"{a.opensearch}/_cluster/health/{','.join(found)}")["status"] if found else "unknown"
    if status != "green":
        bad.append(f"graph indices health is {status}, expected green")
    others = [f"{r['index']} ({r['health']})" for r in get(f"{a.opensearch}/_cat/indices?format=json&h=index,health")
              if r["health"] != "green" and r["index"] not in found]
    if others:
        print("NOTE not green, not graph indices: " + ", ".join(others))
    for line in bad:
        print("FAIL " + line)
    print(f"{len(found)} graph indices checked: codec {a.codec}, {a.shards} shard(s), {a.replicas} replica(s), graph indices {status}")
    print("INDEX SETTINGS OK" if not bad else f"INDEX SETTINGS: {len(bad)} problem(s)")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
