#!/usr/bin/env python3
"""Build business entities from the sample flights with OpenSearch index transforms, and query them as a graph (F51.3).

Each entity file (Carrier.json, Shift.json, Route.json) holds what OpenSearch needs to keep one entity as an index:
an ingest pipeline (it writes the entity's id), the index (its field types) and the transform (which fields make one
entity, and what is computed for it). FlightSummaries.json and FlightSummaries-indexProvider.json map the resulting
indices, next to the flights themselves, with the Event, Field and Derived kinds the engine already has. This script
runs the transforms; the engine can do it instead, from the "materialized" blocks of the index provider. Design: docs/revival/F51_3_MATERIALIZED_ENTITIES.md.

Usage:  python3 materialize.py [--opensearch http://localhost:9200] [--fuse http://localhost:8888/fuse] [build|refresh|drop|register]
    build     create the pipelines, indices and transforms, wait for the first run, register the graph. Refuses an
              index that already exists: drop it first
    refresh   run the transforms again: entities are added and updated in place, but never deleted
    register  only register the graph, for an engine that builds the entities itself
    drop      delete the transforms, indices and pipelines (the flights stay)
The sample index must exist ("Add sample data", or load_flights.py --in-place). Python 3 standard library only.
"""
import argparse, json, os, sys, time, urllib.error

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, ".."))
from load_flights import SAMPLE_INDEX, exists, http  # noqa: E402

ENTITIES = ["Carrier", "Shift", "Route"]
ONTOLOGY = "FlightSummaries"
TRANSFORM = "_plugins/_transform"


def read(name, source=SAMPLE_INDEX):
    """one of the files here, with another index in the place of the sample's"""
    with open(os.path.join(HERE, name + ".json")) as f:
        return json.loads(f.read().replace(SAMPLE_INDEX, source))


def indices():
    """the index of each entity; its transform and its pipeline have the same name"""
    return [read(name)["transform"]["target_index"] for name in ENTITIES]


def runs(os_url):
    """the last run of each entity's transform: status, last_updated_at, failure_reason"""
    states = http("GET", f"{os_url}/{TRANSFORM}/{','.join(indices())}/_explain")
    return {index: (states.get(index) or {}).get("transform_metadata") or {} for index in indices()}


def wait(os_url, before=None, timeout=240):
    """until every transform has finished a run later than {index: last_updated_at}: _explain can lag behind _start, so
    its status may still be the previous run's. A run starts at the next minute of the transform's schedule"""
    end = time.time() + timeout
    while True:
        found = runs(os_url)
        new = {index: m for index, m in found.items() if m.get("last_updated_at") != (before or {}).get(index)}
        failed = {index: m.get("failure_reason") for index, m in new.items() if m.get("status") == "failed"}
        if failed:
            raise RuntimeError(f"transform failed: {failed}")
        if len(new) == len(found) and all(m.get("status") == "finished" for m in new.values()):
            http("POST", f"{os_url}/{','.join(indices())}/_refresh")
            return
        if time.time() > end:
            raise RuntimeError(f"transforms not finished after {timeout} s: {found}")
        time.sleep(2)


def build(os_url, source=SAMPLE_INDEX):
    present = [index for index in indices() if exists(f"{os_url}/{index}")]
    if present:
        raise RuntimeError(f"{present} exist already: run drop first")
    for name in ENTITIES:
        entity = read(name, source)
        index = entity["transform"]["target_index"]
        http("PUT", f"{os_url}/_ingest/pipeline/{index}", entity["pipeline"])
        http("PUT", f"{os_url}/{index}", entity["index"])
        # one run per call: the schedule only says when it starts, some seconds from now
        entity["transform"]["schedule"] = {"interval": {"start_time": int((time.time() - 55) * 1000), "period": 1, "unit": "Minutes"}}
        http("PUT", f"{os_url}/{TRANSFORM}/{index}", {"transform": entity["transform"]})
    wait(os_url)


def refresh(os_url):
    before = {index: m.get("last_updated_at") for index, m in runs(os_url).items()}
    for index in indices():
        http("POST", f"{os_url}/{TRANSFORM}/{index}/_start")
    wait(os_url, before)


def drop(os_url):
    for index in indices():
        for url in (f"{TRANSFORM}/{index}?force=true", index, f"_ingest/pipeline/{index}"):
            try:
                http("DELETE", f"{os_url}/{url}")
            except urllib.error.HTTPError as e:
                # 400: no transform was ever created on this cluster
                if e.code != 404 and b"missing system index" not in e.read():
                    raise


def register(fuse, source=SAMPLE_INDEX):
    http("POST", f"{fuse}/catalog/ontology", read(ONTOLOGY, source))
    http("POST", f"{fuse}/catalog/indexProvider", read(ONTOLOGY + "-indexProvider", source))


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("action", nargs="?", default="build", choices=["build", "refresh", "drop", "register"])
    p.add_argument("--fuse", default="http://localhost:8888/fuse", help="YANG-DB base URL")
    p.add_argument("--opensearch", default="http://localhost:9200", help="OpenSearch URL")
    a = p.parse_args(argv)
    if a.action == "drop":
        drop(a.opensearch)
    elif a.action == "refresh":
        refresh(a.opensearch)
    elif a.action == "register":
        register(a.fuse)
    else:
        build(a.opensearch)
        register(a.fuse)
    print(f"{a.action}: done ({', '.join(indices())})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
