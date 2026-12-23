#!/usr/bin/env python3
"""Write docs/examples/imdb/data.js: the IMDb example page's schema, counts, sample documents and queries (showcase S3).

Everything comes from the generated stand-in data (imdb_fixture.py), through the loader's own reshaping (load_imdb.py)
and the queries and answers in imdb_expected.py, which the Docker e2e check runs against the engine. The page therefore
states only what the example data gives. `--check` compares the committed file with a fresh one (the unit tests do).

Usage:  python3 examples/imdb/make_page_data.py [--check]
Python 3 standard library only.
"""
import json, os, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import imdb_expected, load_imdb, imdb_fixture  # noqa: E402

TARGET = os.path.join(HERE, "..", "..", "docs", "examples", "imdb", "data.js")
HEADER = """/* The IMDb example page's data: ontology, index layout, counts, sample documents and queries.
   Everything is computed from the generated stand-in data (examples/imdb/imdb_fixture.py), not from IMDb's files:
   examples/imdb/make_page_data.py writes this file, docker/e2e/doc_queries.py (imdb_check) runs every query against
   a live engine and compares the answer with the one examples/imdb/imdb_expected.py computes. Read by ../assets/example.js. */
"""

ABOUT = {
    "Person": "Everyone credited as an actor, actress, director, writer or producer. The id is IMDb's nconst.",
    "Title": "Movies, series and episodes, with the year, runtime, rating and votes. The id is IMDb's tconst; titleType says which kind.",
    "Genre": "One per genre name; a title has up to three.",
    "ActedIn": "An actor or actress in a title, with the character and the billing order from title.principals.",
    "Directed": "A director of a title (title.principals, category director).",
    "Wrote": "A writer of a title (title.principals, category writer).",
    "Produced": "A producer of a title (title.principals, category producer).",
    "HasGenre": "A title and each of its genres (the comma-separated genres column of title.basics).",
    "EpisodeOf": "An episode and its series, with the season and episode number (title.episode).",
    "CoStar": "Two actors who share at least one title, with how many. Not in the IMDb files: the loader computes one per pair. "
              "shortestPath() and [:CoStar*2..3] walk it, because they follow a relationship from a type back to itself.",
    "WorkedWith": "A director and an actor who share titles, with how many. Computed by the loader, one per pair: it answers 'who keeps working together' without an aggregate.",
}
POSITIONS = {"Person": (230, 330, "c1", "name"), "Title": (610, 330, "c2", "title"), "Genre": (860, 140, "c3", "name")}


def types(ontology):
    return {p["name"]: p["type"] for p in ontology["properties"]}


def sample(header, row, kind, label):
    """the stored document, as the page's other examples show it: values as strings; a relationship's .out copy"""
    doc = {"id": row[0], "type": label}
    if kind == "vertex":
        doc.update({h: v for h, v in zip(header[1:], row[1:]) if v != ""})
        return doc
    doc["direction"] = "out"
    doc.update({h: v for h, v in zip(header[5:], row[5:]) if v != ""})
    doc.update({"entityA": {"id": row[1], "type": row[2]}, "entityB": {"id": row[3], "type": row[4]}})
    return doc


def answer(kind, rest):
    """the sentence that states what a case's expected answer is"""
    if kind == "ids":
        return f"The example data answers with {len(rest[-1])} {'people' if rest[0] == 'Person' else 'titles'}."
    if kind == "path":
        return f"The example data answers with one path of {rest[-1]} relationships."
    return f"The example data answers with {rest[-1]} {'relationships' if kind == 'rels' else 'rows'}."


def build():
    with open(load_imdb.ONTOLOGY) as f:
        ontology = json.load(f)
    ptype = types(ontology)
    with tempfile.TemporaryDirectory(prefix="imdb-page-") as directory:
        imdb_fixture.write(directory)
        data = load_imdb.reshape(load_imdb.read_subset(directory, min_votes=0, max_titles=0, episodes=True))
        queries = imdb_expected.cases(imdb_expected.Graph(directory))
    entities, relations = [], []
    for label, (kind, header, rows) in data.items():
        if kind == "vertex":
            x, y, color, shown = POSITIONS[label]
            entities.append({"type": label, "color": color, "x": x, "y": y, "label": shown,
                             "props": [[p, ptype[p]] for p in header[1:]], "index": [load_imdb.index_of(label)],
                             "partition": "static", "nested": [], "docs": len(rows),
                             "sample": sample(header, rows[0], kind, label),
                             "about": ABOUT[label]})
            continue
        pair = next(r["ePairs"][0] for r in ontology["relationshipTypes"] if r["name"] == label)
        relations.append({"type": label, "pairs": [[pair["eTypeA"], pair["eTypeB"]]],
                          "props": [[p, ptype[p]] for p in header[5:]], "index": [load_imdb.index_of(label)],
                          "partition": "static", "symmetric": False, "redundant": [], "time": None,
                          "docs": 2 * len(rows), "count": len(rows), "sample": sample(header, rows[0], kind, label),
                          "about": ABOUT[label]})
    out = []
    for c in queries:
        c = dict(c)
        kind, *rest = c.pop("check")
        want = rest[-1]
        c["about"] += " " + answer(kind, rest)
        out.append(c)
    return {"id": "imdb", "ontology": "Imdb", "viewBox": "0 0 1000 600", "loopAngle": {"Person": -90, "Title": 90},
            "start": "Person",
            "countNote": "These are the counts of the generated example data. A relationship is counted once, though it is stored twice.",
            "entities": entities, "relations": relations, "queries": out}


def render():
    return HEADER + "window.EXAMPLE = " + json.dumps(build(), indent=1, ensure_ascii=False) + ";\n"


def main(argv=None):
    text = render()
    if "--check" in (argv if argv is not None else sys.argv[1:]):
        ok = False
        if os.path.exists(TARGET):
            with open(TARGET) as f:
                ok = f.read() == text
        print("data.js is up to date" if ok else "data.js is stale: run python3 examples/imdb/make_page_data.py")
        return 0 if ok else 1
    os.makedirs(os.path.dirname(TARGET), exist_ok=True)
    with open(TARGET, "w") as f:
        f.write(text)
    print(f"wrote {os.path.relpath(TARGET, os.getcwd())} ({len(text) // 1024} KB)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
