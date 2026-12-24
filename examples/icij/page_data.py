#!/usr/bin/env python3
"""Writes the Offshore Leaks example page's data (docs/examples/icij/data.js) from the generator and the queries, so every
count, sample and answer on the page comes from the generated rows (icij_data.py) and the oracle (icij_queries.py).

    python3 examples/icij/page_data.py           # rewrite data.js
    python3 examples/icij/page_data.py --check   # fail when data.js is not what this script writes (CI's unit test)

Python 3 standard library only.
"""
import argparse, json, os, sys

import icij_data as fd
import icij_queries as fq
from load_icij import ONTOLOGY

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "..", "docs", "examples", "icij", "data.js")

LAYOUT = {  # type: (color, x, y, label property, about)
    "Entity": ("c1", 520, 330, "name", "An offshore company or similar record, with its jurisdiction, status and "
               "incorporation date (blank when unknown, as in the real files). Planted ones have readable ids: "
               "<code>E-ORION</code> and its copies <code>E-ORION-2</code>…, the nominee company <code>E-HUB</code>."),
    "Officer": ("c2", 230, 150, "name", "A person or company that appears as a director, shareholder or the like. "
                "<code>O-ALDER</code> (Alder Voss) is the planted person; all names are made up from short lists."),
    "Intermediary": ("c3", 230, 480, "name", "A firm that set companies up: <code>I-HARBOUR</code> serves several of "
                     "the planted person's companies."),
    "Address": ("c4", 820, 150, "address", "A registered address. <code>AD-MASS</code> is shared by thirty companies."),
    "Other": ("c5", 820, 480, "name", "A record of some other kind (here a family trust)."),
}
REL_ABOUT = {
    "OfficerOf": "An officer (or intermediary) of a company: the kind of role in <code>link</code>, status, start and "
                 "end date, and the record's source.",
    "IntermediaryOf": "An intermediary that set up a company.",
    "RegisteredAddress": "The address a company, officer, intermediary or other record is registered at.",
    "ConnectedTo": "A record connected to a company in some other way.",
    "SameNameAs": "Two officer records ICIJ's matching judged to have the same name.",
    "SameCompanyAs": "Two company records judged to be the same company. Chains of these links are the paths of S8 to S12.",
}
QUERY_NOTES = {
    "S1": "One hop from a fixed officer, the planted person with companies in three jurisdictions.",
    "S2": "A filter on the company's own property after the hop: the agent serves companies in every jurisdiction, "
          "eight of them in Panama.",
    "S3": "Two hops through an address: <code>E-ORION</code> is one of thirty companies at the registered-agent address; "
          "a row never uses one relationship twice, so the company is not its own neighbour.",
    "S4": "Two hops through a company to its other officers: the two planted co-officers, and the person herself as the "
          "start.",
    "S5": "Two hops through a company to the intermediary behind it: two of her companies have the same agent.",
    "S6": "Two hops through an officer: companies filtered by jurisdiction at both ends. The background data has some "
          "officers like this too, so the answer is larger than the six planted ones.",
    "S7": "<code>search.fuzzy</code> picks the officers whose name has a word within one edit of <em>voss</em> "
          "(<em>vos</em>, <em>vosse</em>, <em>boss</em>); <em>fosse</em> and <em>vossen</em> are two edits away and "
          "stay out. The matched officers are the start of the hop.",
    "S8": "Undirected: each link is followed from either end, to a depth of three. Orion's copies form a chain, a "
          "branch and a triangle, so some companies are reached by more than one path.",
    "S9": "Directed, with an inline filter that holds on every link of the path: the one link from the other source "
          "cuts the chain.",
    "S10": "The same variable-length step on officers: the chain of three same-name links and a branch.",
    "S11": "A fixed hop to the person's companies, then a variable-length one from each: only Orion has copies.",
    "S12": "A high-degree start: the traversal budgets are made for this. See the budget section below for the same "
           "company with a lower <code>maxPaths</code>.",
}
# the samples shown: planted elements, so a sample is part of a query's answer
SAMPLES = {fd.PLANTED["officer"], fd.PLANTED["orion"], fd.PLANTED["intermediary"], fd.PLANTED["mass_address"],
           fd.PLANTED["hub"], "O-VOS-1", "OT001"}
PHYSICAL = ("The variable-length step runs level by level: one search of the <code>samecompanyas</code> (or "
            "<code>samenameas</code>) index per level and bulk of records reached, each path keeping a link once. "
            "The paths a level holds count toward <code>maxPaths</code>.")


def build():
    data = fd.generate()
    g = fq.Graph(data)
    onto = json.load(open(ONTOLOGY))
    ptype = {p["pType"]: p["type"] for p in onto["properties"]}
    answers = fq.expected(g)

    def sample(label, row):
        kind, header, _ = data[label]
        doc = {"id": row[0], "type": label}
        if kind == "edge":
            doc["direction"] = "out"
        doc.update({h: str(v) for h, v in zip(header, row) if "." not in h and h != "id"})
        if kind == "edge":
            doc["entityA"], doc["entityB"] = {"id": row[1], "type": row[2]}, {"id": row[3], "type": row[4]}
        return doc

    entities = []
    for e in onto["entityTypes"]:
        color, x, y, label, about = LAYOUT[e["eType"]]
        rows = data[e["eType"]][2]
        pick = next((r for r in rows if r[0] in SAMPLES), rows[0])
        entities.append({"type": e["eType"], "color": color, "x": x, "y": y, "label": label,
                         "props": [[p, ptype[p]] for p in e["properties"]], "index": [e["eType"].lower()],
                         "partition": "static", "nested": [], "docs": len(rows), "sample": sample(e["eType"], pick),
                         "about": about})
    relations = []
    for r in onto["relationshipTypes"]:
        rows = data[r["rType"]][2]
        pick = next((x for x in rows if x[1] in SAMPLES and x[3] in SAMPLES), rows[0])
        relations.append({"type": r["rType"], "pairs": [[p["eTypeA"], p["eTypeB"]] for p in r["ePairs"]],
                          "props": [[p, ptype[p]] for p in r["properties"]], "index": [r["rType"].lower()],
                          "partition": "static", "symmetric": False, "redundant": [], "time": None,
                          "docs": 2 * len(rows), "count": len(rows), "sample": sample(r["rType"], pick),
                          "about": REL_ABOUT[r["rType"]]})
    queries = []
    for qid, group, title, cypher, kind, _ in fq.QUERIES:
        q = {"id": qid, "group": group, "title": title, "cypher": cypher,
             "about": f"{QUERY_NOTES[qid]} Answer on the generated data: {fq.shown(answers[qid])}."}
        if kind == "walks":
            q["physical"] = PHYSICAL
        queries.append(q)
    return {"id": "icij", "ontology": "Offshore", "viewBox": "0 0 1000 600", "loopAngle": {"Entity": 90, "Officer": 90},
            "start": "Entity",
            "countNote": "A relationship is counted once (it is stored as two documents, one per direction).",
            "entities": entities, "relations": relations, "queries": queries}


HEADER = """/* The Offshore Leaks example page's data (showcase S6): ontology, index layout, documents, queries. Written by
   examples/icij/page_data.py from the generator (icij_data.py, fixed seed) and the queries' oracle
   (icij_queries.py): every count and answer below is computed from the generated rows. The samples are generated
   rows in the loader's document layout, not read back from an engine. The Docker e2e (doc_queries.py icij_check)
   runs every query against an engine and compares it with the same oracle; docker/e2e/record_example_pages.py records
   the results into recorded.js. Read by ../assets/example.js. */
window.EXAMPLE = """


def render():
    return HEADER + json.dumps(build(), indent=1, ensure_ascii=False) + ";\n"


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--check", action="store_true", help="compare instead of writing")
    a = p.parse_args(argv)
    text = render()
    if a.check:
        same = os.path.exists(OUT) and open(OUT, encoding="utf-8").read() == text
        print("data.js is up to date" if same else "data.js differs: run python3 examples/icij/page_data.py")
        return 0 if same else 1
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        f.write(text)
    print(f"wrote {os.path.relpath(OUT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
