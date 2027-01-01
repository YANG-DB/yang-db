#!/usr/bin/env python3
"""Does graph retrieval answer relationship questions better than plain vector retrieval? (ROADMAP S7 evidence)

Runs every question of questions.json both ways against a running YANG-DB and OpenSearch, scores the answer sets
against the hand-checked ground truth, and writes per-question rows and a summary with bootstrap intervals:

- vector: OpenSearch k-NN search on paper.embedding (k nearest), answer = the entities of the asked type that those
  k documents mention (title, abstract, and the paper's own authors, institutions and topics: paper-docs.ndjson.gz);
- graph: one POST /query/cypher with `WHERE knn(p.embedding, $v, k)` starting the relation's pattern and the
  subgraph cursor (F27); answer = the nodes bound to the pattern's answer variable.

Both use the same question vector (question-vectors.ndjson.gz, all-MiniLM-L6-v2) and the same k, so they start from
the same papers; what differs is what is read after. No LLM is involved: each answer is every entity of the asked
type in the retrieved context, the most a reader of that context could name. See evidence.py for the rules.

Usage:  python3 run_evidence.py [--load] [--ks 1,5] [--fuse URL] [--opensearch URL] [--out results.json]
                                [--summary summary.md]
--load first loads evidence/data (2,000 papers with embeddings) through ../load_openalex.py, replacing the OpenAlex
indices. Exit status 1 when the ground truth no longer matches the data, the load fails or a request fails.
"""
import argparse, gzip, json, os, re, statistics, sys, time, urllib.error, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.dirname(HERE))
import evidence as ev  # noqa: E402


def whole_answer(url, resp):
    """Raises when a _search or _count answered 200 without all its shards or timed out: its numbers would be too low, and a test or
    example that used them as the expected value would be wrong (KNOWN_ISSUES Q116; the same as in docker/e2e/load_tutorial.py)."""
    if not isinstance(resp, dict) or not re.search(r"/_(search|count)\b", url):
        return resp
    shards = resp.get("_shards") or {}
    missing = (shards.get("total") or 0) - (shards.get("successful") or 0)
    if missing > 0 or resp.get("timed_out"):
        why = "; ".join(f"{f.get('index')}: {(f.get('reason') or {}).get('type')}" for f in (shards.get("failures") or [])[:3])
        raise RuntimeError(f"incomplete answer from {url.split('?')[0]}: {'timed out, ' if resp.get('timed_out') else ''}{max(missing, 0)} shards failed or are unavailable" + (f" ({why})" if why else ""))
    return resp


def http(method, url, body=None, timeout=300):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Content-Type": "application/json", "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        raw = r.read()
    return whole_answer(url, json.loads(raw)) if raw else None


def timed(fn):
    t = time.perf_counter()
    out = fn()
    return out, (time.perf_counter() - t) * 1000.0


def vector_ranked(os_url, v, k):
    hits = http("POST", f"{os_url}/paper/_search", {"size": k, "_source": ["id"],
                                                    "query": {"knn": {"embedding": {"vector": v, "k": k}}}})
    return [h["_source"]["id"] for h in hits["hits"]["hits"]]


def graph_nodes(fuse, relation, v, k, qid):
    body = {"id": qid, "name": qid, "query": ev.cypher(relation, k), "ontology": "OpenAlex", "parameters": {"v": v},
            "createCursorRequest": {"cursorType": "subgraph", "createPageRequest": {"pageSize": 100000}}}
    return ev.subgraph_nodes(http("POST", f"{fuse}/query/cypher", body))


def verify(questions, ds):
    """Names of questions whose stored truth no longer equals the truth computed from the data."""
    return [q["id"] for q in questions if sorted(ev.truth(ds, q["relation"], q["anchor"])) != q["truth"]]


def run(questions, vectors, docs, ks, ask_vector, ask_graph):
    """One row per (question, k). ask_vector(v, k) -> ranked ids; ask_graph(relation, v, k, qid) -> subgraph nodes."""
    rows = []
    for k in ks:
        for q in questions:
            v, gold = vectors[q["id"]], set(q["truth"])
            ranked, vms = timed(lambda: ask_vector(v, k))
            err = None
            try:
                nodes, gms = timed(lambda: ask_graph(q["relation"], v, k, f"ev-{q['id']}-{k}"))
            except urllib.error.HTTPError as e:
                nodes, gms, err = [], float("nan"), f"HTTP {e.code}: {e.read()[:300].decode(errors='replace')}"
            va, ga = ev.vector_answer(q["relation"], ranked, docs), ev.graph_answer(q["relation"], nodes)
            row = {"id": q["id"], "group": q["group"], "relation": q["relation"], "k": k,
                   "anchor_rank": ranked.index(q["anchor"]) + 1 if q["anchor"] in ranked else None,
                   "truth": len(gold), "graph_error": err}
            for name, ans, ms in (("vector", va, vms), ("graph", ga, gms)):
                p, r, f = ev.prf(ans, gold)
                row[name] = {"precision": p, "recall": r, "f1": f, "answer": len(ans), "hits": len(ans & gold),
                             "queries": 1, "ms": ms}
            rows.append(row)
    return rows


def fmt(t):
    return f"{t[0]:.2f} [{t[1]:.2f}, {t[2]:.2f}]"


def markdown(rows, summary, setup):
    out = ["## GraphRAG evidence on OpenAlex (S7): graph retrieval against plain vector retrieval", "",
           "Measured by `examples/openalex/evidence/run_evidence.py`. " + setup, "",
           "Mean over questions, with a 95% bootstrap interval over questions (10,000 resamples). Each method makes one "
           "request per question.", ""]
    for (group, k), b in summary.items():
        hit = sum(1 for r in rows if r["group"] == group and r["k"] == k and r["anchor_rank"] == 1)
        out += [f"### {group} questions, k = {k} ({b['questions']} questions; the paper asked about ranked first by "
                f"k-NN in {hit})", "",
                "| | precision | recall | F1 | median ms |", "|---|---|---|---|---|"]
        for m in ("vector", "graph"):
            ms = statistics.median(r[m]["ms"] for r in rows if r["group"] == group and r["k"] == k)
            out.append(f"| {m} | {fmt(b['precision'][m])} | {fmt(b['recall'][m])} | {fmt(b['f1'][m])} | {ms:.0f} |")
        out.append(f"| graph − vector | {fmt(b['precision']['graph_minus_vector'])} | "
                   f"{fmt(b['recall']['graph_minus_vector'])} | {fmt(b['f1']['graph_minus_vector'])} | |")
        out.append("")
    out += ["### Per question", "", "| question | k | truth | anchor rank | vector P / R | graph P / R | graph error |",
            "|---|---|---|---|---|---|---|"]
    for r in rows:
        out.append(f"| {r['id']} | {r['k']} | {r['truth']} | {r['anchor_rank'] or '-'} | "
                   f"{r['vector']['precision']:.2f} / {r['vector']['recall']:.2f} | "
                   f"{r['graph']['precision']:.2f} / {r['graph']['recall']:.2f} | {r['graph_error'] or ''} |")
    return "\n".join(out) + "\n"


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse")
    p.add_argument("--opensearch", default="http://localhost:9200")
    p.add_argument("--data", default=os.path.join(HERE, "data"))
    p.add_argument("--questions", default=os.path.join(HERE, "questions.json"))
    p.add_argument("--ks", default="1,5", help="comma-separated k values, the same for both methods")
    p.add_argument("--load", action="store_true", help="load --data first (replaces the OpenAlex indices)")
    p.add_argument("--out", default="evidence-results.json")
    p.add_argument("--summary", help="append the markdown summary to this file (e.g. $GITHUB_STEP_SUMMARY)")
    a = p.parse_args(argv)

    questions = json.load(open(a.questions, encoding="utf-8"))
    ds = ev.Dataset.load(a.data)
    stale = verify(questions, ds)
    if stale:
        print(f"ground truth does not match the data for {stale}: run build_questions.py", file=sys.stderr)
        return 1
    with gzip.open(os.path.join(os.path.dirname(a.questions), "question-vectors.ndjson.gz"), "rt") as f:
        vectors = {d["id"]: d["embedding"] for d in map(json.loads, f)}
    if a.load:
        import load_openalex
        if load_openalex.load(a.fuse, a.opensearch, a.data, reset=True):
            print("load failed", file=sys.stderr)
            return 1
    ks = [int(x) for x in a.ks.split(",")]
    ask_vector = lambda v, k: vector_ranked(a.opensearch, v, k)
    ask_graph = lambda rel, v, k, qid: graph_nodes(a.fuse, rel, v, k, qid)
    # one warm-up of each, not counted: the first request after a start pays for class loading and caches
    first = questions[0]
    ask_vector(vectors[first["id"]], ks[0])
    try:
        ask_graph(first["relation"], vectors[first["id"]], ks[0], "ev-warmup")
    except urllib.error.HTTPError:
        pass
    rows = run(questions, vectors, ds.docs, ks, ask_vector, ask_graph)
    summary = ev.summarize(rows)
    setup = (f"{len(ds.papers)} papers (examples/openalex/evidence/data), {len(questions)} questions, k in {ks}, "
             f"YANG-DB at {a.fuse}, OpenSearch at {a.opensearch}; one run, one dataset.")
    with open(a.out, "w", encoding="utf-8") as f:
        json.dump({"setup": setup, "rows": rows,
                   "summary": {f"{g} k={k}": b for (g, k), b in summary.items()}}, f, indent=1)
    md = markdown(rows, summary, setup)
    print(md)
    if a.summary:
        with open(a.summary, "a", encoding="utf-8") as f:
            f.write(md)
    errors = [r["id"] for r in rows if r["graph_error"]]
    if errors:
        print(f"graph requests failed for {len(errors)} rows: {errors[:5]}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
