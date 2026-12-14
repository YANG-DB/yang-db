#!/usr/bin/env python3
"""Fetch a topic-sized subset of OpenAlex (CC0) as a graph dataset for YANG-DB GraphRAG (showcase S7).

Pulls papers on one topic from the public OpenAlex API, rebuilds each abstract from `abstract_inverted_index`, and
writes the YANG-DB loader's CSV layout (one file per label, gzip):

    Paper        id, title, abstract, year, citedByCount, doi
    Author       id, name
    Institution  id, name, country
    Topic        id, name, field
    authored (Author->Paper)  affiliated_with (Author->Institution)  has_topic (Paper->Topic)  cites (Paper->Paper)

`cites` keeps only citations between papers of the subset. paper-docs.ndjson.gz keeps what each paper lists itself (its
authors, the institutions given on it, its topics), for the GraphRAG evidence run's plain vector side. With --embed, each paper's title + abstract is embedded
with sentence-transformers all-MiniLM-L6-v2 (384 dims, normalised) into paper-embeddings.ndjson.gz
(`{"id": ..., "embedding": [...]}`), for the `embedding` knn_vector field. Needs `pip install sentence-transformers`;
without --embed the script uses the standard library only.

Usage:  python3 fetch_openalex.py --out DIR [--query "graph neural network"] [--max-papers 3000] [--embed]
Set OPENALEX_API_KEY to use your own free key (the anonymous daily budget is small). Data: https://openalex.org (CC0).
"""
import argparse, csv, gzip, io, json, os, sys, time, urllib.parse, urllib.request

API = "https://api.openalex.org/works"
UA = "yang-db-openalex-dataset/1.0 (+https://github.com/YANG-DB/yang-db)"
SELECT = "id,title,abstract_inverted_index,authorships,primary_topic,topics,referenced_works,publication_year,cited_by_count,doi"
EDGE = ["id", "entityA.id", "entityA.type", "entityB.id", "entityB.type"]
MODEL = "sentence-transformers/all-MiniLM-L6-v2"


def short(oa_id):
    """https://openalex.org/W123 -> W123"""
    return oa_id.rsplit("/", 1)[-1] if oa_id else None


def abstract_text(inv):
    """Rebuild the abstract from OpenAlex's {word: [positions]} index."""
    if not inv:
        return ""
    words = {}
    for word, positions in inv.items():
        for p in positions:
            words[p] = word
    return " ".join(words[i] for i in sorted(words))


def fetch(query, max_papers, from_year, key=None, get=None):
    """Most cited papers matching query that have an abstract, up to max_papers (200 per page)."""
    get = get or _get
    flt = f"title_and_abstract.search:{query},has_abstract:true,type:article,from_publication_date:{from_year}-01-01"
    works, page_no = [], 1
    while len(works) < max_papers and page_no * 200 <= 10000:   # basic paging works without a key, up to 10,000 results
        params = {"filter": flt, "sort": "cited_by_count:desc", "per-page": 200, "page": page_no, "select": SELECT}
        if key:
            params["api_key"] = key
        page = get(API + "?" + urllib.parse.urlencode(params, safe=":,*"))
        works += page["results"]
        page_no += 1
        print(f"  {len(works)} papers", file=sys.stderr)
        if len(page["results"]) < 200:
            break
    return works[:max_papers]


def _get(url, tries=5):
    for i in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": UA}), timeout=60) as r:
                return json.load(r)
        except Exception as e:  # noqa: BLE001 - retry on rate limits and network blips
            if i == tries - 1:
                raise
            time.sleep(2 ** i)
            print(f"  retry ({e})", file=sys.stderr)


def build(works):
    """{label: (kind, header, rows)} in load order, plus {paper id: 'title. abstract'} for embedding."""
    ids = {short(w["id"]) for w in works}
    papers, authors, insts, topics = [], {}, {}, {}
    authored, affiliated, has_topic, cites = set(), set(), set(), set()
    texts = {}
    for w in works:
        pid = short(w["id"])
        abstract = abstract_text(w.get("abstract_inverted_index"))
        title = w.get("title") or ""
        papers.append([pid, title, abstract, w.get("publication_year"), w.get("cited_by_count"),
                       w.get("doi") or ""])
        texts[pid] = (title + ". " + abstract).strip()
        for a in w.get("authorships") or []:
            au = a.get("author") or {}
            if not au.get("id"):
                continue
            aid = short(au["id"])
            authors[aid] = au.get("display_name") or ""
            authored.add((aid, pid))
            for i in a.get("institutions") or []:
                if i.get("id"):
                    iid = short(i["id"])
                    insts[iid] = (i.get("display_name") or "", i.get("country_code") or "")
                    affiliated.add((aid, iid))
        for t in ([w["primary_topic"]] if w.get("primary_topic") else []) + (w.get("topics") or []):
            if t.get("id"):
                tid = short(t["id"])
                field = (t.get("field") or {}).get("display_name") or ""
                topics[tid] = (t.get("display_name") or "", field or topics.get(tid, ("", ""))[1])
                has_topic.add((pid, tid))
        for ref in w.get("referenced_works") or []:
            if short(ref) in ids and short(ref) != pid:
                cites.add((pid, short(ref)))

    def edges(pairs, ta, tb):
        return [[f"{a}_{b}", a, ta, b, tb] for a, b in sorted(pairs)]

    data = {
        "Paper": ("vertex", ["id", "title", "abstract", "year", "citedByCount", "doi"], papers),
        "Author": ("vertex", ["id", "name"], sorted([k, v] for k, v in authors.items())),
        "Institution": ("vertex", ["id", "name", "country"], sorted([k, *v] for k, v in insts.items())),
        "Topic": ("vertex", ["id", "name", "field"], sorted([k, *v] for k, v in topics.items())),
        "authored": ("edge", EDGE, edges(authored, "Author", "Paper")),
        "affiliated_with": ("edge", EDGE, edges(affiliated, "Author", "Institution")),
        "has_topic": ("edge", EDGE, edges(has_topic, "Paper", "Topic")),
        "cites": ("edge", EDGE, edges(cites, "Paper", "Paper")),
    }
    return data, texts


def paper_docs(works):
    """{paper id: {authors, institutions, topics}}: what the paper itself lists (its byline with the institutions given on
    it, and its topics), as a document store would keep next to the text. Written to paper-docs.ndjson.gz; the
    evidence runner (evidence/run_evidence.py) uses it for plain vector retrieval, which reads documents, not the graph."""
    docs = {}
    for w in works:
        authors, insts, topics = [], [], []
        for a in w.get("authorships") or []:
            aid = short((a.get("author") or {}).get("id"))
            if aid and aid not in authors:
                authors.append(aid)
            for i in a.get("institutions") or []:
                iid = short(i.get("id"))
                if iid and iid not in insts:
                    insts.append(iid)
        for t in ([w["primary_topic"]] if w.get("primary_topic") else []) + (w.get("topics") or []):
            tid = short(t.get("id"))
            if tid and tid not in topics:
                topics.append(tid)
        docs[short(w["id"])] = {"authors": authors, "institutions": insts, "topics": topics}
    return docs


def write_docs(docs, out):
    with gzip.open(os.path.join(out, "paper-docs.ndjson.gz"), "wt", encoding="utf-8", compresslevel=9) as f:
        for pid, d in docs.items():
            f.write(json.dumps({"id": pid, **d}) + "\n")


def write(data, out):
    os.makedirs(out, exist_ok=True)
    for label, (_, header, rows) in data.items():
        buf = io.StringIO()
        w = csv.writer(buf, quoting=csv.QUOTE_ALL, lineterminator="\n")
        w.writerow(header)
        w.writerows(rows)
        with gzip.open(os.path.join(out, label + ".csv.gz"), "wt", encoding="utf-8", compresslevel=9) as f:
            f.write(buf.getvalue())


def embed(texts, out, batch=64):
    from sentence_transformers import SentenceTransformer  # optional dependency
    model = SentenceTransformer(MODEL)
    ids = list(texts)
    with gzip.open(os.path.join(out, "paper-embeddings.ndjson.gz"), "wt", encoding="utf-8", compresslevel=9) as f:
        for i in range(0, len(ids), batch):
            chunk = ids[i:i + batch]
            vecs = model.encode([texts[x] for x in chunk], normalize_embeddings=True)
            for pid, v in zip(chunk, vecs):
                f.write(json.dumps({"id": pid, "embedding": [round(float(x), 5) for x in v]}) + "\n")
            print(f"  embedded {min(i + batch, len(ids))}/{len(ids)}", file=sys.stderr)


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--out", required=True, help="output directory")
    p.add_argument("--query", default="graph neural network", help="OpenAlex title/abstract search")
    p.add_argument("--max-papers", type=int, default=3000)
    p.add_argument("--from-year", type=int, default=2018)
    p.add_argument("--embed", action="store_true", help="also write paper-embeddings.ndjson.gz (needs sentence-transformers)")
    a = p.parse_args(argv)
    works = fetch(a.query, a.max_papers, a.from_year, os.environ.get("OPENALEX_API_KEY"))
    data, texts = build(works)
    write(data, a.out)
    write_docs(paper_docs(works), a.out)
    for label, (_, _, rows) in data.items():
        print(f"{label:16} {len(rows)}")
    if a.embed:
        embed(texts, a.out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
