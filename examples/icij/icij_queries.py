#!/usr/bin/env python3
"""The Offshore Leaks showcase's queries (S6) and their right answers, computed from the generated rows (icij_data.py).

Each query has an oracle that reads the same rows the loader stores, independently of the engine:
  - "distinct" queries (fixed-length patterns, and the fuzzy start) are answered as the number of distinct entity ids
    per type and of distinct relationship ids, as docker/e2e/doc_queries.py compares every documented query;
  - "walks" queries (a variable-length relationship [:SameCompanyAs*n..m]) are answered one row per path: every walk
    of n to m links that uses no link twice (Cypher's relationship uniqueness; a node may repeat), as the relationship
    ids in walk order, with the fixed relationships of the pattern in front.

The fuzzy oracle does not call OpenSearch: it applies the rule of OpenSearch's fuzzy query (Fuzziness AUTO: no edit
for a term of one or two letters, one for three to five, two from six; an edit is an insert, a delete, a change or a
swap of two neighbours) to every lower-cased word of the analysed name field.

Run it to print each query and its answer:  python3 examples/icij/icij_queries.py
Python 3 standard library only.
"""
import re
from collections import Counter, defaultdict

import icij_data as d

P = d.PLANTED
MAX_HOPS = 5          # the engine's query.variableLength.maxHops default
MAX_PATHS = 100000    # the engine's fuse.traversal.budget.maxPaths default


def edit_distance(a, b):
    """optimal-string-alignment distance: insert, delete, change, swap of two neighbours (Lucene's FuzzyQuery with
    transpositions, which OpenSearch's fuzzy query uses by default)"""
    prev2, prev = None, list(range(len(b) + 1))
    for i in range(1, len(a) + 1):
        cur = [i] + [0] * len(b)
        for j in range(1, len(b) + 1):
            cur[j] = min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (a[i - 1] != b[j - 1]))
            if i > 1 and j > 1 and a[i - 1] == b[j - 2] and a[i - 2] == b[j - 1]:
                cur[j] = min(cur[j], prev2[j - 2] + 1)
        prev2, prev = prev, cur
    return prev[-1]


def auto_fuzziness(term):
    return 0 if len(term) <= 2 else 1 if len(term) <= 5 else 2


def words(text):
    """the analysed words of a text field: the standard analyzer lower-cases and splits on what is not a letter or digit"""
    return [w for w in re.split(r"[^0-9a-z]+", text.lower()) if w]


def fuzzy_match(text, term):
    return any(edit_distance(w, term) <= auto_fuzziness(term) for w in words(text))


class Graph:
    """the generated rows as lists of edges per relationship type"""

    def __init__(self, data):
        self.data = data
        self.rows = {label: d.as_dicts(data, label) for label in data}
        self.edges = {label: self.rows[label] for label, (kind, _, _) in data.items() if kind == "edge"}
        self.ends = {r["id"]: (r["entityA.id"], r["entityB.id"]) for rows in self.edges.values() for r in rows}
        self._adj = {}

    def adjacency(self, rel, directed):
        """node -> [(relationship id, other end, row)]; an undirected walk follows a link from either end"""
        key = (rel, directed)
        if key not in self._adj:
            adj = defaultdict(list)
            for r in self.edges[rel]:
                a, b = r["entityA.id"], r["entityB.id"]
                adj[a].append((r["id"], b, r))
                if not directed and a != b:
                    adj[b].append((r["id"], a, r))
            self._adj[key] = adj
        return self._adj[key]

    def walks(self, start, rel, n, m, directed=False, keep=lambda r: True):
        """every walk from start of n..m links of one relationship type that pass keep, no link twice: a list of
        relationship-id tuples in walk order"""
        adj, found, stack = self.adjacency(rel, directed), [], [(start, ())]
        while stack:
            node, used = stack.pop()
            if n <= len(used):
                found.append(used)
            if len(used) < m:
                stack.extend((to, used + (rid,)) for rid, to, row in adj.get(node, ())
                             if rid not in used and keep(row))
        return found

    def level_sizes(self, start, rel, m, directed=False):
        """the number of walks of exactly k links from start, k = 1..m: what maxPaths counts at each level. Stops
        after the first level past MAX_PATHS (the engine refuses there)"""
        adj, sizes, level = self.adjacency(rel, directed), [], [(start, frozenset())]
        for _ in range(m):
            level = [(to, used | {rid}) for node, used in level for rid, to, _ in adj.get(node, ()) if rid not in used]
            sizes.append(len(level))
            if len(level) > MAX_PATHS:
                break
        return sizes


def _distinct(ents, rels):
    return {"ents": {k: len(v) for k, v in ents.items() if v}, "rels": len(rels)}


def _rows_distinct(rows, types):
    """distinct ids per type and distinct relationships of a fixed pattern's rows. rows: tuples of (kind, id) where
    kind is an entity type or "rel"; a row that uses one relationship twice is dropped (Cypher's relationship
    uniqueness, which every cursor applies, KNOWN_ISSUES Q24 and Q36)"""
    ents, rels = {t: set() for t in types}, set()
    for row in rows:
        used = [i for kind, i in row if kind == "rel"]
        if len(used) != len(set(used)):
            continue
        for kind, i in row:
            (rels if kind == "rel" else ents[kind]).add(i)
    return _distinct(ents, rels)


def officer_companies(g):
    rows = [(("Officer", P["officer"]), ("rel", r["id"]), ("Entity", r["entityB.id"]))
            for r in g.edges["OfficerOf"] if r["entityA.id"] == P["officer"] and r["entityB.type"] == "Entity"]
    return _rows_distinct(rows, ("Officer", "Entity"))


def agent_clients_in_panama(g):
    pan = {e["id"] for e in g.rows["Entity"] if e["jurisdiction"] == "PAN"}
    rows = [(("Intermediary", P["intermediary"]), ("rel", r["id"]), ("Entity", r["entityB.id"]))
            for r in g.edges["IntermediaryOf"] if r["entityA.id"] == P["intermediary"] and r["entityB.id"] in pan]
    return _rows_distinct(rows, ("Intermediary", "Entity"))


def shared_address(g):
    regs = [r for r in g.edges["RegisteredAddress"] if r["entityA.type"] == "Entity" and r["entityB.type"] == "Address"]
    rows = [(("Entity", P["orion"]), ("rel", a["id"]), ("Address", a["entityB.id"]), ("rel", b["id"]),
             ("Entity", b["entityA.id"]))
            for a in regs if a["entityA.id"] == P["orion"]
            for b in regs if b["entityB.id"] == a["entityB.id"]]
    return _rows_distinct(rows, ("Entity", "Address"))


def co_officers(g):
    oo = [r for r in g.edges["OfficerOf"] if r["entityA.type"] == "Officer" and r["entityB.type"] == "Entity"]
    rows = [(("Officer", P["officer"]), ("rel", a["id"]), ("Entity", a["entityB.id"]), ("rel", b["id"]),
             ("Officer", b["entityA.id"]))
            for a in oo if a["entityA.id"] == P["officer"]
            for b in oo if b["entityB.id"] == a["entityB.id"]]
    return _rows_distinct(rows, ("Officer", "Entity"))


def officer_and_agent(g):
    oo = [r for r in g.edges["OfficerOf"] if r["entityA.type"] == "Officer" and r["entityB.type"] == "Entity"]
    rows = [(("Officer", P["officer"]), ("rel", a["id"]), ("Entity", a["entityB.id"]), ("rel", b["id"]),
             ("Intermediary", b["entityA.id"]))
            for a in oo if a["entityA.id"] == P["officer"]
            for b in g.edges["IntermediaryOf"] if b["entityB.id"] == a["entityB.id"]]
    return _rows_distinct(rows, ("Officer", "Entity", "Intermediary"))


def bvi_and_panama(g):
    juris = {e["id"]: e["jurisdiction"] for e in g.rows["Entity"]}
    oo = [r for r in g.edges["OfficerOf"] if r["entityA.type"] == "Officer" and r["entityB.type"] == "Entity"]
    rows = [(("Entity", a["entityB.id"]), ("rel", a["id"]), ("Officer", a["entityA.id"]), ("rel", b["id"]),
             ("Entity", b["entityB.id"]))
            for a in oo if juris[a["entityB.id"]] == "BVI"
            for b in oo if b["entityA.id"] == a["entityA.id"] and juris[b["entityB.id"]] == "PAN"]
    return _rows_distinct(rows, ("Entity", "Officer"))


def fuzzy_start(g):
    names = {o["id"]: o["name"] for o in g.rows["Officer"] if fuzzy_match(o["name"], P["fuzzy_term"])}
    oo = [r for r in g.edges["OfficerOf"] if r["entityA.id"] in names and r["entityB.type"] == "Entity"]
    rows = [(("Officer", r["entityA.id"]), ("rel", r["id"]), ("Entity", r["entityB.id"])) for r in oo]
    return _rows_distinct(rows, ("Officer", "Entity"))


def _rows(walks, fixed=()):
    """the oracle's rows: Counter of (fixed relationship ids..., walk)"""
    return Counter(tuple(fixed) + (w,) for w in walks)


def related_companies(g):
    return _rows(g.walks(P["orion"], "SameCompanyAs", 1, 3))


def one_leak_chain(g):
    return _rows(g.walks(P["orion"], "SameCompanyAs", 1, 4, directed=True, keep=lambda r: r["sourceId"] == "Generated A"))


def same_name_records(g):
    return _rows(g.walks(P["officer"], "SameNameAs", 1, 3))


def companies_then_copies(g):
    rows = Counter()
    for r in g.edges["OfficerOf"]:
        if r["entityA.id"] == P["officer"] and r["entityB.type"] == "Entity":
            rows += _rows(g.walks(r["entityB.id"], "SameCompanyAs", 1, 2), [r["id"]])
    return rows


def hub_reach(g):
    return _rows(g.walks(P["hub"], "SameCompanyAs", 1, 2))


# The queries: (id, group, title, cypher, kind, oracle). The page (docs/examples/icij/data.js) and the e2e
# (doc_queries.py icij_check) both read this list.
QUERIES = [
    ("S1", "Start here", "The companies one person stands behind",
     f"MATCH (o:Officer {{id: '{P['officer']}'}})-[r:OfficerOf]->(e:Entity) RETURN *", "distinct", officer_companies),
    ("S2", "Start here", "An agent's clients in one jurisdiction",
     f"MATCH (i:Intermediary {{id: '{P['intermediary']}'}})-[r:IntermediaryOf]->(e:Entity {{jurisdiction: 'PAN'}}) RETURN *",
     "distinct", agent_clients_in_panama),
    ("S3", "Shared records", "Companies registered at the same address",
     f"MATCH (e:Entity {{id: '{P['orion']}'}})-[a:RegisteredAddress]->(ad:Address)<-[b:RegisteredAddress]-(o:Entity) RETURN *",
     "distinct", shared_address),
    ("S4", "Shared records", "Who else is an officer of her companies",
     f"MATCH (o:Officer {{id: '{P['officer']}'}})-[a:OfficerOf]->(e:Entity)<-[b:OfficerOf]-(p:Officer) RETURN *",
     "distinct", co_officers),
    ("S5", "Shared records", "The agent behind a person's companies",
     f"MATCH (o:Officer {{id: '{P['officer']}'}})-[a:OfficerOf]->(e:Entity)<-[b:IntermediaryOf]-(i:Intermediary) RETURN *",
     "distinct", officer_and_agent),
    ("S6", "Across jurisdictions", "Officers behind a company in the BVI and one in Panama",
     "MATCH (e1:Entity {jurisdiction: 'BVI'})<-[a:OfficerOf]-(o:Officer)-[b:OfficerOf]->(e2:Entity {jurisdiction: 'PAN'}) RETURN *",
     "distinct", bvi_and_panama),
    ("S7", "Fuzzy names", "Start from a misspelled name, then follow the officer to the companies",
     f"MATCH (o:Officer)-[r:OfficerOf]->(e:Entity) WHERE search.fuzzy(o.name, '{P['fuzzy_term']}') RETURN *",
     "distinct", fuzzy_start),
    ("S8", "Paths", "Companies related to Orion within three links",
     f"MATCH (e:Entity {{id: '{P['orion']}'}})-[:SameCompanyAs*1..3]-(f:Entity) RETURN *", "walks", related_companies),
    ("S9", "Paths", "A chain of same-company links from one leak only, in one direction",
     f"MATCH (e:Entity {{id: '{P['orion']}'}})-[:SameCompanyAs*1..4 {{sourceId: 'Generated A'}}]->(f:Entity) RETURN *",
     "walks", one_leak_chain),
    ("S10", "Paths", "Officer records that may be one person, up to three links away",
     f"MATCH (o:Officer {{id: '{P['officer']}'}})-[:SameNameAs*1..3]-(p:Officer) RETURN *", "walks", same_name_records),
    ("S11", "Paths", "From a person's companies to the copies of those companies",
     f"MATCH (o:Officer {{id: '{P['officer']}'}})-[r:OfficerOf]->(e:Entity)-[:SameCompanyAs*1..2]-(f:Entity) RETURN *",
     "walks", companies_then_copies),
    ("S12", "Budgets", "Everything two links from the nominee company",
     f"MATCH (h:Entity {{id: '{P['hub']}'}})-[:SameCompanyAs*1..2]-(x:Entity) RETURN *", "walks", hub_reach),
]

# The budget cases on the nominee company (e2e only: a page runs a query without a budget). HUB_DEEP follows links
# either way from the hub to HUB_DEEP_HOPS, so its last level passes the engine's default maxPaths; LOW_PATHS is
# over the walks S12 holds at its first level and under those at its second, so the budget runs out at the second.
HUB_DEEP_HOPS = 4
HUB_DEEP = f"MATCH (h:Entity {{id: '{P['hub']}'}})-[:SameCompanyAs*1..{HUB_DEEP_HOPS}]-(x:Entity) RETURN *"
TOO_DEEP = f"MATCH (h:Entity {{id: '{P['hub']}'}})-[:SameCompanyAs*1..{MAX_HOPS + 1}]-(x:Entity) RETURN *"
LOW_PATHS = 400


def expected(g=None):
    """{query id: the oracle's answer}"""
    g = g or Graph(d.generate())
    return {qid: oracle(g) for qid, _, _, _, _, oracle in QUERIES}


def shown(answer):
    """an answer in a few words: rows for walks, counts for distinct"""
    def n(count, word):
        return f"{count} {word}" + ("" if count == 1 else "s")
    if isinstance(answer, Counter):
        return n(sum(answer.values()), "path")
    return ", ".join(f"{c} {t}" for t, c in sorted(answer["ents"].items())) + ", " + n(answer["rels"], "relationship")


def walk_of_row(row):
    """a variable-length row as the oracle writes it: (fixed relationship ids..., walk), where the walk's levels are
    the relationships tagged <relTag>_r<i> and the fixed ones are the pattern's other relationships, in pattern order
    of their tags"""
    levels, fixed = {}, []
    for r in row.get("relationships") or []:
        rid = r.get("rID", "").split(":", 1)[-1]
        level = re.search(r"_r(\d+)$", r.get("rTag") or "")
        if level:
            levels[int(level.group(1))] = rid
        else:
            fixed.append(rid)
    return tuple(sorted(fixed)) + (tuple(levels[k] for k in sorted(levels)),)


def main():
    g = Graph(d.generate())
    answers = expected(g)
    for qid, _, title, cypher, _, _ in QUERIES:
        print(f"{qid:4} {title}: {shown(answers[qid])}\n     {cypher}")
    print(f"hub, either direction, walks per level 1..{HUB_DEEP_HOPS}: "
          f"{g.level_sizes(P['hub'], 'SameCompanyAs', HUB_DEEP_HOPS)} (the engine's maxPaths default is {MAX_PATHS})")


if __name__ == "__main__":
    main()
