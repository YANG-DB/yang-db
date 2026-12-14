#!/usr/bin/env python3
"""Fill in the ground truth of questions.json from the dataset, and embed the questions (ROADMAP S7 evidence).

Each question in questions.json names its anchor paper (id), the relation asked and the question text. This script
adds `anchor_title` and `truth` (sorted ids, from the dataset's edges alone: evidence.truth) and, with --embed, writes
question-vectors.ndjson.gz with the same model as the papers (all-MiniLM-L6-v2, 384 dims, normalised), so the runner
needs no model. --show prints every question with its truth by name, for checking by hand.

Usage:  python3 build_questions.py [--data data] [--questions questions.json] [--embed] [--show]
"""
import argparse, csv, gzip, json, os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import evidence as ev  # noqa: E402

MODEL = "sentence-transformers/all-MiniLM-L6-v2"


def fill(questions, ds):
    """Set anchor_title and truth on every question; refuse an empty truth or an unknown anchor."""
    for q in questions:
        gold = ev.truth(ds, q["relation"], q["anchor"])
        if not gold:
            raise ValueError(f"{q['id']}: empty ground truth")
        q["anchor_title"] = ds.papers[q["anchor"]]
        q["truth"] = sorted(gold)
    return questions


def names(data):
    out = {}
    for label, col in (("Paper", "title"), ("Author", "name"), ("Institution", "name"), ("Topic", "name")):
        with gzip.open(os.path.join(data, label + ".csv.gz"), "rt", encoding="utf-8") as f:
            out.update({r["id"]: r[col] for r in csv.DictReader(f)})
    return out


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--data", default=os.path.join(HERE, "data"))
    p.add_argument("--questions", default=os.path.join(HERE, "questions.json"))
    p.add_argument("--embed", action="store_true", help="write question-vectors.ndjson.gz (needs sentence-transformers)")
    p.add_argument("--show", action="store_true", help="print each question's truth by name")
    a = p.parse_args(argv)
    questions = json.load(open(a.questions, encoding="utf-8"))
    fill(questions, ev.Dataset.load(a.data))
    with open(a.questions, "w", encoding="utf-8") as f:
        json.dump(questions, f, indent=1, ensure_ascii=False)
        f.write("\n")
    if a.show:
        n = names(a.data)
        for q in questions:
            print(f"\n{q['id']}: {q['question']}\n  anchor {q['anchor']}: {q['anchor_title']}\n  truth ({len(q['truth'])}):")
            for x in q["truth"]:
                print(f"    {x}  {n.get(x, '?')[:90]}")
    if a.embed:
        from sentence_transformers import SentenceTransformer  # optional dependency
        vecs = SentenceTransformer(MODEL).encode([q["question"] for q in questions], normalize_embeddings=True)
        out = os.path.join(os.path.dirname(a.questions), "question-vectors.ndjson.gz")
        with gzip.open(out, "wt", encoding="utf-8", compresslevel=9) as f:
            for q, v in zip(questions, vecs):
                f.write(json.dumps({"id": q["id"], "embedding": [round(float(x), 5) for x in v]}) + "\n")
    print(f"{len(questions)} questions", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
