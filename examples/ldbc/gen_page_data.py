#!/usr/bin/env python3
"""Write docs/examples/ldbc/data.js, the data of the LDBC example page, from an unpacked SF0.1 data set.

    python3 examples/ldbc/gen_page_data.py --data DIR [--out docs/examples/ldbc/data.js]

Counts and the expected answers in each query's text come from the data files (counted, not an engine run). The sample
document of each type comes from the generated fixture, so the page quotes no LDBC rows. Python 3 standard library only.
"""
import argparse, json, os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import ldbc_data as data, ldbc_queries  # noqa: E402

POS = {"Person": (320, 300, "c1"), "Forum": (150, 150, "c2"), "Post": (440, 120, "c3"), "Comment": (700, 190, "c4"),
       "Tag": (580, 340, "c5"), "TagClass": (860, 340, "c6"), "City": (150, 440, "c7"), "Country": (340, 530, "c7"),
       "Continent": (540, 570, "c7"), "Company": (720, 500, "c2"), "University": (90, 300, "c2")}
LABEL = {"Person": "firstName", "Forum": "title", "Post": "id", "Comment": "id", "Tag": "name", "TagClass": "name",
         "City": "name", "Country": "name", "Continent": "name", "Company": "name", "University": "name"}
ABOUT = {
    "Person": "A member of the network, with the city they live in, the languages they speak and their friends.",
    "Forum": "A wall or a group: a moderator, members and the posts it contains.",
    "Post": "A message that starts a thread: a text or an image, in one forum, by one person.",
    "Comment": "A reply to a post or to another comment.",
    "Tag": "A topic, an entity of DBpedia, that posts, comments, forums and people's interests point to.",
    "TagClass": "A class of topics. Classes form a tree through IS_SUBCLASS_OF.",
    "City": "A place a person or a university is in. LDBC keeps cities, countries and continents in one place file; "
            "the loader splits it by type.",
    "Country": "A country: its cities, and where posts, comments and companies are located.",
    "Continent": "A continent, the top of the place tree.",
    "Company": "An organisation people work at. LDBC keeps companies and universities in one file; the loader splits it.",
    "University": "An organisation people study at.",
}
REL_ABOUT = {
    "KNOWS": "Friendship, stored once per pair; query it undirected.", "HAS_CREATOR": "Who wrote a post or a comment.",
    "REPLY_OF": "A comment answers a post or another comment.", "CONTAINER_OF": "A forum holds a post.",
    "HAS_MODERATOR": "Who runs a forum.", "HAS_MEMBER": "A person belongs to a forum, since joinDate.",
    "LIKES": "A person likes a post or a comment.", "HAS_TAG": "A post, comment or forum is about a tag.",
    "HAS_INTEREST": "A person is interested in a tag.", "IS_LOCATED_IN": "Where a person, post, comment, company or "
    "university is.", "STUDY_AT": "A person studied at a university, in classYear.", "WORK_AT": "A person works at a "
    "company, from workFrom.", "IS_PART_OF": "A city is in a country, a country in a continent.",
    "HAS_TYPE": "The class of a tag.", "IS_SUBCLASS_OF": "A tag class and its parent class.",
}


# queries the engine refuses on SF0.1 with its default traversal budget: not recorded, the page says so (recorder skips them)
UNRECORDED = {"L10": "on SF0.1 the engine stops this query on its default traversal budget (maxPaths 100000 at the hop from f back to p), "
                     "so there is no answer to show; the same pattern stopped at the Company hop does answer"}


def build(root, fixture):
    ont = data.ontology()
    entities, edges = data.load_all(root)
    f_entities, f_edges = data.load_all(fixture)
    ptype = {p["pType"]: p["type"] for p in ont["properties"]}
    ents = []
    for e in ont["entityTypes"]:
        t = e["eType"]
        x, y, color = POS[t]
        fid, fprops = next(iter(f_entities[t].items()))
        ents.append({"type": t, "color": color, "x": x, "y": y, "label": LABEL[t],
                     "props": [[p, ptype[p]] for p in e["properties"]], "index": [t.lower()], "partition": "static",
                     "nested": [], "docs": len(entities[t]), "sample": dict({"id": fid, "type": t}, **fprops),
                     "about": ABOUT[t] + f" {len(entities[t]):,} in SF0.1."})
    rels = []
    for r in ont["relationshipTypes"]:
        label = r["rType"]
        rows = edges[label]
        at, a, bt, b, props = next(row for row in f_edges[label])
        rels.append({"type": label, "pairs": [[p["eTypeA"], p["eTypeB"]] for p in r["ePairs"]],
                     "props": [[p, ptype[p]] for p in r["properties"]], "index": [label.lower()], "partition": "static",
                     "symmetric": False, "redundant": [], "time": None, "docs": 2 * len(rows), "count": len(rows),
                     "sample": dict({"id": f"{at}{a}_{bt}{b}", "type": label, "direction": "out",
                                     "entityA": {"id": a, "type": at}, "entityB": {"id": b, "type": bt}}, **props),
                     "about": REL_ABOUT[label] + f" {len(rows):,} in SF0.1."})
    queries = []
    for q in ldbc_queries.build(entities, edges):
        want = ", ".join(f"{len(ids)} {tag}" for tag, ids in q["expect"]["tags"].items())
        rows_note = f" and {q['expect']['rows']} rows (one per walk)" if q["expect"]["rows"] is not None else ""
        queries.append({"id": q["id"], "group": "Short reads" if q["modelled_on"].startswith("IS") else "Complex reads",
                        "title": f"{q['title']} (modelled on LDBC {q['modelled_on']})", "cypher": q["cypher"],
                        "about": f"{q['about']} Modelled on LDBC {q['modelled_on']}, not the published query. "
                                 f"Counted from the SF0.1 files: {want} distinct{rows_note}."
                                 + (f" Not recorded: {UNRECORDED[q['id']]}." if q["id"] in UNRECORDED else "")})
        if q["id"] in UNRECORDED:
            queries[-1]["unrecorded"] = UNRECORDED[q["id"]]
    return {"id": "ldbc", "ontology": data.ONTOLOGY_NAME, "viewBox": "0 0 1000 600",
            "loopAngle": {"Person": -90, "Comment": 0, "TagClass": 0}, "start": "Person", "entities": ents,
            "relations": rels, "queries": queries}


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--data", required=True, help="an unpacked SF0.1 archive (holds static/ and dynamic/)")
    p.add_argument("--out", default=os.path.join(HERE, "..", "..", "docs", "examples", "ldbc", "data.js"))
    a = p.parse_args(argv)
    d = build(data.find_root(a.data), os.path.join(HERE, "fixture"))
    head = ("/* The LDBC SNB example page's data: the LdbcSnb ontology (examples/ldbc/LdbcSnb.json), counts of LDBC's SF0.1 data\n"
            "   set, sample documents from the generated fixture, and the queries of examples/ldbc/ldbc_queries.py with the\n"
            "   parameters it picks from SF0.1. Written by examples/ldbc/gen_page_data.py. The expected answers in the texts are\n"
            "   counted from the data files; the answers recorded from an engine are in recorded.js. Read by ../assets/example.js. */\n")
    os.makedirs(os.path.dirname(a.out), exist_ok=True)
    with open(a.out, "w") as f:
        f.write(head + "window.EXAMPLE = " + json.dumps(d, indent=1) + ";\n")
    print(f"wrote {a.out}")


if __name__ == "__main__":
    main()
