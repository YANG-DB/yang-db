#!/usr/bin/env python3
"""The fraud showcase's queries (S5) and their right answers, computed from the generated rows (fraud_data.py).

Each query has an oracle that reads the same rows the loader stores:
  - "distinct" queries (fixed-length patterns) are answered as the number of distinct entity ids per type and of
    distinct relationship ids, as docker/e2e/doc_queries.py compares every documented query;
  - "walks" queries (a variable-length relationship [:Transfer*n..m]) are answered one row per path: every walk of n
    to m transfers that uses no transfer twice (Cypher's relationship uniqueness; an account may repeat), as the
    relationship ids in walk order, with the fixed relationships of the pattern in front.

Run it to print each query and its answer:  python3 examples/fraud/fraud_queries.py
Python 3 standard library only.
"""
import re
from collections import Counter, defaultdict

import fraud_data as fd

P = fd.PLANTED
MAX_HOPS = 5          # the engine's query.variableLength.maxHops default
MAX_PATHS = 100000    # the engine's fuse.traversal.budget.maxPaths default


class Graph:
    """the generated rows as adjacency lists"""

    def __init__(self, data):
        self.data = data
        self.out = defaultdict(list)   # account -> [(transfer id, to, row)]
        self.ends = {}                 # transfer id -> (from, to)
        self.transfers = {}            # transfer id -> row
        for t in fd.as_dicts(data, "Transfer"):
            self.out[t["entityA.id"]].append((t["id"], t["entityB.id"], t))
            self.ends[t["id"]] = (t["entityA.id"], t["entityB.id"])
            self.transfers[t["id"]] = t
        self.edges = {label: fd.as_dicts(data, label) for label in ("Holds", "SignIn", "LivesAt", "DepositTo")}

    def walks(self, start, n, m, keep=lambda t: True, end=None):
        """every walk from start of n..m transfers that pass keep, no transfer twice, ending at end when given: a list
        of transfer-id tuples in walk order"""
        found, stack = [], [(start, ())]
        while stack:
            node, used = stack.pop()
            if n <= len(used) and (end is None or node == end):
                found.append(used)
            if len(used) < m:
                stack.extend((to, used + (tid,)) for tid, to, row in self.out.get(node, ())
                             if tid not in used and keep(row))
        return found

    def level_sizes(self, start, m):
        """the number of walks of exactly k transfers from start, k = 1..m: what maxPaths counts at each level"""
        sizes = Counter(len(w) for w in self.walks(start, 1, m))
        return [sizes[k] for k in range(1, m + 1)]

    def canonical(self, walk, start=None, end=None):
        """a walk read from a row, in walk order from start to end (each when known): a plan that starts at the far
        end lists the levels from there. Both orders of a cycle are chains, so the known ends decide"""
        def fits(w):
            return (all(self.ends[a][1] == self.ends[b][0] for a, b in zip(w, w[1:]))
                    and start in (None, self.ends[w[0]][0]) and end in (None, self.ends[w[-1]][1]))
        walk = tuple(walk)
        return walk if fits(walk) or not fits(walk[::-1]) else walk[::-1]


def _distinct(ents, rels):
    return {"ents": {k: len(v) for k, v in ents.items() if v}, "rels": len(rels)}


def fan_in(g):
    rows = [t for t in fd.as_dicts(g.data, "Transfer")
            if t["entityB.id"] == P["collector"] and 9000 <= t["amount"] < 10000]
    return _distinct({"Account": {t["entityA.id"] for t in rows} | ({P["collector"]} if rows else set())},
                     {t["id"] for t in rows})


def fan_out(g):
    rows = [row for _, _, row in g.out[P["distributor"]] if row["day"] == fd.FANOUT_DAY]
    return _distinct({"Account": {t["entityB.id"] for t in rows} | ({P["distributor"]} if rows else set())},
                     {t["id"] for t in rows})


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


def shared_device(g):
    """(a:Account {id: mule 1})<-[s1:SignIn]-(d:Device)-[s2:SignIn]->(b:Account)<-[h:Holds]-(c:Customer)"""
    sign, holds, first = g.edges["SignIn"], g.edges["Holds"], P["mules"][0]
    rows = [(("Account", first), ("rel", s1["id"]), ("Device", s1["entityA.id"]), ("rel", s2["id"]),
             ("Account", s2["entityB.id"]), ("rel", h["id"]), ("Customer", h["entityA.id"]))
            for s1 in sign if s1["entityB.id"] == first
            for s2 in sign if s2["entityA.id"] == s1["entityA.id"]
            for h in holds if h["entityB.id"] == s2["entityB.id"] and h["entityA.type"] == "Customer"]
    return _rows_distinct(rows, ("Account", "Device", "Customer"))


def shared_address(g):
    """(c:Customer {id: mule owner 1})-[l1:LivesAt]->(ad:Address)<-[l2:LivesAt]-(o:Customer)-[h:Holds]->(b:Account)"""
    lives, holds, first = g.edges["LivesAt"], g.edges["Holds"], P["mule_owners"][0]
    rows = [(("Customer", first), ("rel", l1["id"]), ("Address", l1["entityB.id"]), ("rel", l2["id"]),
             ("Customer", l2["entityA.id"]), ("rel", h["id"]), ("Account", h["entityB.id"]))
            for l1 in lives if l1["entityA.id"] == first
            for l2 in lives if l2["entityB.id"] == l1["entityB.id"]
            for h in holds if h["entityA.id"] == l2["entityA.id"]]
    return _rows_distinct(rows, ("Customer", "Address", "Account"))


def _walks(fixed=()):
    """the oracle's rows: Counter of (fixed relationship ids..., walk)"""
    def make(walks):
        return Counter(tuple(fixed) + (w,) for w in walks)
    return make


def ring3(g):
    return _walks()(g.walks(P["ring3"][0], 2, 5, end=P["ring3"][0]))


def ring4_one_day(g):
    return _walks()(g.walks(P["ring4"][0], 2, 5, keep=lambda t: t["day"] == fd.RING_DAY, end=P["ring4"][0]))


def ring5(g):
    return _walks()(g.walks(P["ring5"][0], 1, 5, end=P["ring5"][0]))


def layering(g):
    deposits = [x for x in g.edges["DepositTo"] if x["entityA.id"] == P["loan"]]
    rows = Counter()
    for dep in deposits:
        rows += _walks([dep["id"]])(g.walks(dep["entityB.id"], 1, 4, keep=lambda t: t["day"] == fd.LAYER_DAY,
                                            end=P["cashout"]))
    return rows


def mule_chain(g):
    rows = Counter()
    for s in g.edges["SignIn"]:
        if s["entityA.id"] == P["farm"]:
            rows += _walks([s["id"]])(g.walks(s["entityB.id"], 1, 3, end=P["cashout"]))
    return rows


def hub_reach(g):
    return _walks()(g.walks(P["hub"], 1, 2))


# The queries: (id, group, title, cypher, kind, oracle). The page (docs/examples/fraud/data.js) and the e2e
# (doc_queries.py fraud_check) both read this list.
QUERIES = [
    ("F1", "Start here", "Who holds the collector account",
     f"MATCH (c:Customer)-[h:Holds]->(a:Account {{id: '{P['collector']}'}}) RETURN *", "distinct",
     lambda g: _distinct({"Customer": {x["entityA.id"] for x in g.edges["Holds"] if x["entityB.id"] == P["collector"]},
                          "Account": {P["collector"]}},
                         {x["id"] for x in g.edges["Holds"] if x["entityB.id"] == P["collector"]})),
    ("F2", "Fan-in and fan-out", "Smurfing: deposits just under 10,000 into one account",
     f"MATCH (s:Account)-[t:Transfer]->(c:Account {{id: '{P['collector']}'}}) "
     "WHERE t.amount >= 9000 AND t.amount < 10000 RETURN *", "distinct", fan_in),
    ("F3", "Fan-in and fan-out", "Fan-out: one account pays many on one day",
     f"MATCH (d:Account {{id: '{P['distributor']}'}})-[t:Transfer {{day: '{fd.FANOUT_DAY}'}}]->(b:Account) RETURN *",
     "distinct", fan_out),
    ("F4", "Shared identity", "Accounts that share a device with a mule, and who holds them",
     f"MATCH (a:Account {{id: '{P['mules'][0]}'}})<-[s1:SignIn]-(d:Device)-[s2:SignIn]->(b:Account)"
     "<-[h:Holds]-(c:Customer) RETURN *", "distinct", shared_device),
    ("F5", "Shared identity", "Customers at the same address as a mule's owner, and their accounts",
     f"MATCH (c:Customer {{id: '{P['mule_owners'][0]}'}})-[l1:LivesAt]->(ad:Address)<-[l2:LivesAt]-(o:Customer)"
     "-[h:Holds]->(b:Account) RETURN *", "distinct", shared_address),
    ("F6", "Rings and chains", "Money that comes back: cycles of 2 to 5 transfers",
     f"MATCH (a:Account {{id: '{P['ring3'][0]}'}})-[:Transfer*2..5]->(b:Account {{id: '{P['ring3'][0]}'}}) RETURN *",
     "walks", ring3),
    ("F7", "Rings and chains", "A ring inside one day",
     f"MATCH (a:Account {{id: '{P['ring4'][0]}'}})-[:Transfer*2..5 {{day: '{fd.RING_DAY}'}}]->"
     f"(b:Account {{id: '{P['ring4'][0]}'}}) RETURN *", "walks", ring4_one_day),
    ("F8", "Rings and chains", "A five-account ring, at the engine's maximum depth",
     f"MATCH (a:Account {{id: '{P['ring5'][0]}'}})-[:Transfer*1..5]->(b:Account {{id: '{P['ring5'][0]}'}}) RETURN *",
     "walks", ring5),
    ("F9", "Rings and chains", "Layering: a loan moved through accounts on the day it was paid",
     f"MATCH (l:Loan {{id: '{P['loan']}'}})-[d:DepositTo]->(a:Account)-[:Transfer*1..4 {{day: '{fd.LAYER_DAY}'}}]->"
     f"(b:Account {{id: '{P['cashout']}'}}) RETURN *", "walks", layering),
    ("F10", "Rings and chains", "Money-mule chains: from a device farm's accounts to the cash-out",
     f"MATCH (d:Device {{id: '{P['farm']}'}})-[s:SignIn]->(a:Account)-[:Transfer*1..3]->"
     f"(b:Account {{id: '{P['cashout']}'}}) RETURN *", "walks", mule_chain),
    ("F11", "Budgets", "Everything two transfers from the payment hub",
     f"MATCH (h:Account {{id: '{P['hub']}'}})-[:Transfer*1..2]->(b:Account) RETURN *", "walks", hub_reach),
]

# where each variable-length query's walks start and end, when the query fixes them (Graph.canonical)
WALK_ENDS = {"F6": (P["ring3"][0], P["ring3"][0]), "F7": (P["ring4"][0], P["ring4"][0]),
             "F8": (P["ring5"][0], P["ring5"][0]), "F9": (None, P["cashout"]), "F10": (None, P["cashout"]),
             "F11": (P["hub"], None)}

# The budget cases on the hub (e2e only: a page runs a query without a budget). HUB_DEEP follows transfers in either
# direction, so its third level passes the engine's default maxPaths; LOW_PATHS is over the walks F11 holds at its
# first level and under those at its second, so the budget runs out at the second level.
HUB_DEEP = f"MATCH (h:Account {{id: '{P['hub']}'}})-[:Transfer*1..3]-(b:Account) RETURN *"
TOO_DEEP = f"MATCH (h:Account {{id: '{P['hub']}'}})-[:Transfer*1..{MAX_HOPS + 1}]->(b:Account) RETURN *"
LOW_PATHS = 200


def undirected_level_sizes(g, start, m):
    """the walks of exactly k transfers from start, either direction, k = 1..m (HUB_DEEP's levels), level by level.
    Stops after the first level that passes MAX_PATHS (the engine refuses there)."""
    both = defaultdict(list)
    for tid, (a, b) in g.ends.items():
        both[a].append((tid, b))
        if a != b:
            both[b].append((tid, a))
    sizes, level = [], [(start, frozenset())]
    for _ in range(m):
        level = [(to, used | {tid}) for node, used in level for tid, to in both.get(node, ()) if tid not in used]
        sizes.append(len(level))
        if len(level) > MAX_PATHS:
            break
    return sizes


def expected(g=None):
    """{query id: the oracle's answer}"""
    g = g or Graph(fd.generate())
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
    g = Graph(fd.generate())
    for (qid, group, title, cypher, kind, _), answer in zip(QUERIES, expected(g).values()):
        print(f"{qid:4} {title}: {shown(answer)}\n     {cypher}")
    print(f"hub, directed, walks per level 1..4: {g.level_sizes(P['hub'], 4)}")
    print(f"hub, either direction, walks per level 1..3: {undirected_level_sizes(g, P['hub'], 3)} "
          f"(the engine's maxPaths default is {MAX_PATHS})")


if __name__ == "__main__":
    main()
