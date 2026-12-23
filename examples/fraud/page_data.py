#!/usr/bin/env python3
"""Writes the fraud example page's data (docs/examples/fraud/data.js) from the generator and the queries, so every
count, sample and answer on the page comes from the generated rows (fraud_data.py) and the oracle (fraud_queries.py).

    python3 examples/fraud/page_data.py           # rewrite data.js
    python3 examples/fraud/page_data.py --check   # fail when data.js is not what this script writes (CI's unit test)

Python 3 standard library only.
"""
import argparse, json, os, sys

import fraud_data as fd
import fraud_queries as fq

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "..", "docs", "examples", "fraud", "data.js")
ONTOLOGY = os.path.join(HERE, "ontology", "Fraud.json")

LAYOUT = {  # type: (color, x, y, label property, about)
    "Account": ("c1", 520, 330, "id", "A bank account, keyed by its id. Ordinary accounts are <code>A0001</code>…; the "
                "planted ones say what they are: <code>A-R4-1</code> (a ring), <code>A-MULE-01</code>, "
                "<code>A-COLLECT</code>, <code>A-CASHOUT</code>, <code>A-HUB</code>."),
    "Customer": ("c2", 230, 150, "name", "A person who holds accounts. Names are made up from short lists."),
    "Company": ("c3", 230, 480, "name", "A company that holds accounts; <code>CO-HUB</code> is a payment processor."),
    "Device": ("c4", 820, 150, "kind", "A phone, laptop or tablet that signs in to accounts. <code>D-FARM</code> signs "
               "in to twelve accounts held by twelve different people."),
    "Address": ("c5", 520, 70, "city", "An address customers give. <code>AD-DROP</code> is given by five of them."),
    "Loan": ("c6", 820, 480, "purpose", "A loan, paid into one account. <code>L-LAYER</code> is moved on the same day."),
}
REL_ABOUT = {
    "Transfer": "Money sent from one account to another: amount (EUR), time (<code>ts</code>), <code>day</code> "
                "(for a filter that holds on every hop of a path) and channel.",
    "Holds": "A customer or a company holds an account, since a date.",
    "SignIn": "A device signed in to an account: when it was last seen and how many times.",
    "LivesAt": "A customer's address.",
    "DepositTo": "A loan paid out into an account, with the amount and the day.",
}
QUERY_NOTES = {
    "F1": "One hop from a fixed account: the planted collector is held by its own customer.",
    "F2": "The relationship filter runs in the <code>transfer</code> index search; the three ordinary payments to the "
          "collector (12,500, 450 and exactly 10,000) are outside the band.",
    "F3": "An inline property on a fixed hop is an equality filter on the relationship.",
    "F4": "Two hops through a device, then the holder. A row never uses one relationship twice, so the mule's own "
          "sign-in does not come back as <code>s2</code>.",
    "F5": "The drop address, the other customers who give it, and their accounts.",
    "F6": "Both ends are the same account, so each row is a cycle. The 3-ring has a shortcut, so two cycles start "
          "here: three transfers round the ring, and two through the shortcut.",
    "F7": "The inline <code>{day: …}</code> holds on every hop, so the path is a ring inside one day.",
    "F8": "Five transfers on five days: <code>*1..5</code> is the engine's maximum length "
          "(<code>query.variableLength.maxHops</code>, default 5).",
    "F9": "A fixed hop, then a variable-length one in the middle of the chain, filtered by day on every hop; the split "
          "halfway gives two paths.",
    "F10": "Twelve mules, each two transfers from the cash-out (mule, collector, cash-out).",
    "F11": "A high-degree start: the traversal budgets are made for this. See the budget section below for the same "
           "hub with a lower <code>maxPaths</code>.",
}
# the samples shown: planted elements, so a sample is part of a query's answer
SAMPLES = {fd.PLANTED["ring4"][0], fd.PLANTED["ring4"][1], "C-R4-1", fd.PLANTED["farm"], fd.PLANTED["drop"],
           fd.PLANTED["loan"], fd.PLANTED["layer"][0], fd.PLANTED["mules"][0], fd.PLANTED["mule_owners"][0], "CO-HUB", fd.PLANTED["hub"]}
PHYSICAL = ("The variable-length step runs level by level: one search of the <code>transfer</code> index per level and "
            "bulk of accounts reached, each path keeping a transfer once. The paths a level holds count toward "
            "<code>maxPaths</code>.")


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
    return {"id": "fraud", "ontology": "Fraud", "viewBox": "0 0 1000 600", "loopAngle": {"Account": 90},
            "start": "Account",
            "countNote": "A relationship is counted once (it is stored as two documents, one per direction).",
            "entities": entities, "relations": relations, "queries": queries}


HEADER = """/* The fraud example page's data (showcase S5): ontology, index layout, documents, queries. Written by
   examples/fraud/page_data.py from the generator (fraud_data.py, fixed seed) and the queries' oracle
   (fraud_queries.py): every count and answer below is computed from the generated rows. The samples are generated
   rows in the loader's document layout, not read back from an engine. The Docker e2e (doc_queries.py fraud_check)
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
        print("data.js is up to date" if same else "data.js differs: run python3 examples/fraud/page_data.py")
        return 0 if same else 1
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        f.write(text)
    print(f"wrote {os.path.relpath(OUT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
