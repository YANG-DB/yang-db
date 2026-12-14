"""GraphRAG evidence on OpenAlex (ROADMAP S7): ground truth, the two answer rules and the scoring, with no engine.

Everything here is pure: it reads the dataset files of fetch_openalex.py and works on sets of ids, so the unit tests
(test_evidence.py) need neither YANG-DB nor OpenSearch. run_evidence.py does the HTTP part.

A question asks for a set of entities of one type (Author, Institution, Paper or Topic) related to one paper of the
dataset, the anchor, described in words but not named. The ground truth is computed from the dataset's edges
(`truth`), never from either retrieval method. Both methods start from the same k-NN search of the question's vector:

- vector: the k nearest papers as documents (title, abstract and what the paper lists itself: authors, the
  institutions given on it, topics; paper-docs.ndjson.gz). The answer is every entity of the asked type those
  documents mention (`vector_answer`): the most an LLM reading only those documents could name.
- graph: knn picks the same k papers as the start of a pattern, the pattern follows the relation, and the subgraph
  cursor (F27) returns the nodes; the answer is the nodes bound to the pattern's answer variable (`graph_answer`).
"""
import csv, gzip, json, os, random

# relation -> (answer type, Cypher pattern with p the knn-chosen paper and x the answer variable, what it asks)
RELATIONS = {
    "paper": ("Paper", "MATCH (p:Paper)", "the paper itself (control)"),
    "authors": ("Author", "MATCH (x:Author)-[:authored]->(p:Paper)", "its authors"),
    "topics": ("Topic", "MATCH (p:Paper)-[:has_topic]->(x:Topic)", "its topics"),
    "author_institutions": ("Institution", "MATCH (x:Institution)<-[:affiliated_with]-(a:Author)-[:authored]->(p:Paper)",
                            "every institution its authors are affiliated with in the dataset"),
    "coauthor_papers": ("Paper", "MATCH (x:Paper)<-[:authored]-(a:Author)-[:authored]->(p:Paper)",
                        "the other papers of its authors"),
    "citing_papers": ("Paper", "MATCH (x:Paper)-[:cites]->(p:Paper)", "the papers of the dataset that cite it"),
    "cited_papers": ("Paper", "MATCH (p:Paper)-[:cites]->(x:Paper)", "the papers of the dataset it cites"),
    "citing_authors": ("Author", "MATCH (x:Author)-[:authored]->(c:Paper)-[:cites]->(p:Paper)",
                       "the authors of the papers that cite it"),
}
# relations whose answer is other papers than the one asked about: each method drops the paper it takes for the anchor
OTHER_PAPERS = {"coauthor_papers", "citing_papers", "cited_papers"}


def cypher(relation, k):
    """The graph method's query: knn chooses the start papers, the pattern expands, every variable is returned."""
    return f"{RELATIONS[relation][1]} WHERE knn(p.embedding, $v, {int(k)}) RETURN *"


# ---------------------------------------------------------------- dataset

def _csv(data, label):
    with gzip.open(os.path.join(data, label + ".csv.gz"), "rt", encoding="utf-8") as f:
        return list(csv.DictReader(f))


def _ndjson(path):
    with gzip.open(path, "rt", encoding="utf-8") as f:
        return [json.loads(line) for line in f if line.strip()]


class Dataset:
    """The edges of a fetch_openalex.py output directory, as id sets, plus each paper's own document fields."""

    def __init__(self, papers, authored, affiliated, has_topic, cites, docs=None):
        self.papers = papers                      # {paper id: title}
        self.authored = set(authored)             # (author, paper)
        self.affiliated = set(affiliated)         # (author, institution)
        self.has_topic = set(has_topic)           # (paper, topic)
        self.cites = set(cites)                   # (citing paper, cited paper)
        self.docs = docs or {}                    # {paper id: {"authors": [...], "institutions": [...], "topics": [...]}}

    @classmethod
    def load(cls, data):
        pairs = lambda label: [(r["entityA.id"], r["entityB.id"]) for r in _csv(data, label)]
        docs_path = os.path.join(data, "paper-docs.ndjson.gz")
        docs = {d["id"]: d for d in _ndjson(docs_path)} if os.path.exists(docs_path) else {}
        return cls({r["id"]: r["title"] for r in _csv(data, "Paper")}, pairs("authored"), pairs("affiliated_with"),
                   pairs("has_topic"), pairs("cites"), docs)

    def authors_of(self, paper):
        return {a for a, p in self.authored if p == paper}


def truth(ds, relation, anchor):
    """The answer set from the dataset's edges alone."""
    if anchor not in ds.papers:
        raise KeyError(f"anchor {anchor} is not in the dataset")
    authors = ds.authors_of(anchor)
    if relation == "paper":
        return {anchor}
    if relation == "authors":
        return authors
    if relation == "topics":
        return {t for p, t in ds.has_topic if p == anchor}
    if relation == "author_institutions":
        return {i for a, i in ds.affiliated if a in authors}
    if relation == "coauthor_papers":
        return {p for a, p in ds.authored if a in authors and p != anchor}
    if relation == "citing_papers":
        return {a for a, b in ds.cites if b == anchor}
    if relation == "cited_papers":
        return {b for a, b in ds.cites if a == anchor}
    if relation == "citing_authors":
        citing = {a for a, b in ds.cites if b == anchor}
        return {a for a, p in ds.authored if p in citing}
    raise ValueError(f"unknown relation {relation}")


# ---------------------------------------------------------------- the two answer rules

def vector_answer(relation, ranked, docs):
    """What the k nearest documents (ranked, nearest first) mention of the asked type. For other-papers questions
    the nearest document is taken as the paper asked about and the rest are the answer."""
    target = RELATIONS[relation][0]
    if target == "Paper":
        return set(ranked[1:]) if relation in OTHER_PAPERS else set(ranked)
    field = {"Author": "authors", "Institution": "institutions", "Topic": "topics"}[target]
    return {x for pid in ranked for x in (docs.get(pid) or {}).get(field, [])}


def subgraph_nodes(response):
    """The nodes of every subgraph page in a POST /query/cypher response (F27 format)."""
    nodes = []
    for cursor in (response.get("data") or {}).get("cursorResourceInfos") or []:
        for page in cursor.get("pageResourceInfos") or []:
            nodes += (page.get("data") or {}).get("nodes") or []
    return nodes


def graph_answer(relation, nodes):
    """The subgraph nodes of the asked type bound to the answer variable x (p for the control). For other-papers
    questions a node also bound to p, the start, is the paper asked about (or one like it) and is left out."""
    target = RELATIONS[relation][0]
    var = "p" if relation == "paper" else "x"
    out = set()
    for n in nodes:
        tags = set(n.get("tags") or [])
        if n.get("type") != target or var not in tags:
            continue
        if relation in OTHER_PAPERS and "p" in tags:
            continue
        out.add(n["id"])
    return out


# ---------------------------------------------------------------- scoring

def prf(answer, gold):
    """Precision, recall and F1 of an answer set against the ground truth. An empty answer has precision 0 (it
    answered nothing); the ground truth is never empty (questions with an empty one are refused when built)."""
    answer, gold = set(answer), set(gold)
    if not gold:
        raise ValueError("empty ground truth")
    hit = len(answer & gold)
    p = hit / len(answer) if answer else 0.0
    r = hit / len(gold)
    f = 2 * p * r / (p + r) if p + r else 0.0
    return p, r, f


def mean(xs):
    xs = list(xs)
    return sum(xs) / len(xs) if xs else float("nan")


def bootstrap_ci(values, n=10000, alpha=0.05, seed=17):
    """Percentile bootstrap interval of the mean, resampling questions with replacement."""
    values = list(values)
    if not values:
        return float("nan"), float("nan")
    rnd = random.Random(seed)
    m = len(values)
    means = sorted(sum(values[rnd.randrange(m)] for _ in range(m)) / m for _ in range(n))
    lo = means[int((alpha / 2) * n)]
    hi = means[min(n - 1, int((1 - alpha / 2) * n))]
    return lo, hi


def paired_diff(a, b, n=10000, seed=17):
    """Mean of a - b over the same questions, with its bootstrap interval."""
    if len(a) != len(b):
        raise ValueError("paired lists differ in length")
    d = [x - y for x, y in zip(a, b)]
    return (mean(d),) + bootstrap_ci(d, n=n, seed=seed)


def summarize(rows, n=10000):
    """rows: one dict per (question, k) with group, k, and per method its precision, recall, f1, queries, ms.
    Returns {(group, k): {metric: {...}}} with the mean and interval of each method and of graph - vector."""
    out = {}
    for key in sorted({(r["group"], r["k"]) for r in rows}):
        sel = [r for r in rows if (r["group"], r["k"]) == key]
        block = {"questions": len(sel)}
        for metric in ("precision", "recall", "f1"):
            v = [r["vector"][metric] for r in sel]
            g = [r["graph"][metric] for r in sel]
            block[metric] = {"vector": (mean(v),) + bootstrap_ci(v, n=n), "graph": (mean(g),) + bootstrap_ci(g, n=n),
                             "graph_minus_vector": paired_diff(g, v, n=n)}
        for metric in ("queries", "ms"):
            block[metric] = {m: mean(r[m][metric] for r in sel) for m in ("vector", "graph")}
        out[key] = block
    return out
