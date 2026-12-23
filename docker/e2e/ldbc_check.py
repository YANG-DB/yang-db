#!/usr/bin/env python3
"""ROADMAP S4: the LDBC Social Network Benchmark example (examples/ldbc) on the generated fixture.

Loads examples/ldbc/fixture (made-up data in LDBC's CsvCompositeMergeForeign layout, not LDBC data) through
examples/ldbc/load_ldbc.py, checks the loaded counts, then runs each query of examples/ldbc/ldbc_queries.py and compares
the engine's rows with the answer computed from the fixture's files. Called by doc_queries.py; `python3 ldbc_check.py`
runs it alone. Returns the number of failed checks.
"""
import json, os, sys, urllib.error

LDBC_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "examples", "ldbc")


def tagged(assignments):
    """{pattern variable: set of entity ids} of the rows of a page"""
    out = {}
    for row in assignments:
        for e in row.get("entities") or []:
            for t in e.get("eTag") or [e.get("tag")]:
                out.setdefault(t, set()).add(e.get("id"))
    return out


def compare(expect, assignments):
    """'' when the rows hold exactly the expected ids under each expected tag (and the expected number of rows, when
    one is given), else what differs"""
    got, problems = tagged(assignments), []
    for tag, ids in expect["tags"].items():
        have = got.get(tag, set())
        if have != set(ids):
            problems.append(f"{tag}: expected {len(ids)} ids, got {len(have)}; missing {sorted(set(ids) - have)[:3]} "
                            f"extra {sorted(have - set(ids))[:3]}")
    if expect["rows"] is not None and len(assignments) != expect["rows"]:
        problems.append(f"expected {expect['rows']} rows, got {len(assignments)}")
    return "; ".join(problems)


def ldbc_check(fuse, os_url):
    sys.path.insert(0, LDBC_DIR)
    import ldbc_data, ldbc_queries, load_ldbc
    from load_tutorial import http
    print("\nLDBC SNB example: the generated fixture loaded, then queries modelled on Interactive reads (S4)")
    failed = load_ldbc.load(fuse, os_url, load_ldbc.FIXTURE, reset=True, chunk_rows=2000)
    if failed:
        print(f"  FAIL  the loader reported {failed} problem(s)")
        return failed
    entities, edges = ldbc_data.load_all(load_ldbc.FIXTURE)

    def page(query, ontology="LdbcSnb"):
        body = {"id": "ldbc-check", "name": "ldbc", "type": "cypher", "ontology": ontology, "query": query,
                "createCursorRequest": {"cursorType": "forwardPaths", "createPageRequest": {"pageSize": 100000}}}
        try:
            d = http("POST", f"{fuse}/query/cypher", body)
            return d["data"]["cursorResourceInfos"][0]["pageResourceInfos"][0]["data"].get("assignments") or [], ""
        except urllib.error.HTTPError as e:
            return None, f"HTTP {e.code}: {e.read().decode(errors='replace')[:300]}"
        except Exception as e:  # noqa: BLE001
            return None, f"{type(e).__name__}: {str(e)[:300]}"

    def check(label, ok, shown):
        nonlocal failed
        failed += not ok
        print(f"  {'PASS' if ok else 'FAIL':5} {label}\n        {shown}")

    # every entity type arrived whole
    for etype, rows in entities.items():
        got, err = page(f"MATCH (x:{etype}) RETURN *")
        ids = tagged(got or []).get("x", set())
        check(f"{etype}: {len(rows)} loaded", got is not None and ids == set(rows),
              err or f"got {len(ids)} ids, expected {len(rows)}")
    for q in ldbc_queries.build(entities, edges):
        got, err = page(q["cypher"])
        diff = err or compare(q["expect"], got)
        check(f"{q['id']} (modelled on LDBC {q['modelled_on']}): {q['title']}", not diff,
              f"{q['cypher']}\n        {diff or 'rows equal the answer computed from the fixture'}")
    return failed


if __name__ == "__main__":
    import argparse
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--fuse", default="http://localhost:8888/fuse")
    p.add_argument("--opensearch", default="http://localhost:9200")
    a = p.parse_args()
    n = ldbc_check(a.fuse, a.opensearch)
    print(f"\n{'ALL PASS' if not n else f'{n} check(s) not passing'}")
    sys.exit(1 if n else 0)
