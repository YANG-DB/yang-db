#!/usr/bin/env python3
"""The example queries of showcase S4, each with its expected answer computed from the loaded rows.

Each query is *modelled on* a read of LDBC's SNB Interactive workload (IS1-IS7 short reads, IC1-IC14 complex reads;
see README.md): the same traversal, written for what the engine runs today. None is LDBC's query as published:
no ORDER BY, LIMIT or aggregation, the LDBC substitution parameters are replaced by values picked from the data, and
`Message` is split into `Post` and `Comment`. So no result here is an LDBC benchmark result.

`build(entities, edges)` takes `ldbc_data.load_all` output (the fixture, or SF0.1) and returns the queries as dicts:
    id          IS1 ... as in the LDBC specification, with a letter when one read has several queries
    modelled_on "IS 1" ...
    title, cypher, about
    expect      {"tags": {pattern variable: sorted ids}, "rows": number of rows or None}
The e2e check (docker/e2e/ldbc_check.py) runs each cypher and compares what the engine returns with `expect`.

Python 3 standard library only.
"""
import collections

MAX_WALKS = 2000  # a variable-length example should answer in a moment: pick a start with at most this many walks


def _adjacency(rels, undirected):
    adj = collections.defaultdict(list)
    for rid, a, b in rels:
        adj[a].append((rid, b))
        if undirected and a != b:
            adj[b].append((rid, a))
    return adj


def walks(adj, source, n, m, cap=None):
    """Every walk of n..m relationships from source that uses no relationship twice (nodes may repeat), as
    (nodes, relationship ids); None when more than cap. The same semantics as the engine's variable-length paths."""
    found, stack = [], [((source,), ())]
    while stack:
        nodes, used = stack.pop()
        if n <= len(used):
            found.append((nodes, used))
            if cap is not None and len(found) > cap:
                return None
        if len(used) < m:
            stack.extend((nodes + (to,), used + (r,)) for r, to in adj.get(nodes[-1], ()) if r not in used)
    return found


def _q(text):
    """a value inside a single-quoted Cypher string"""
    return text.replace("\\", "\\\\").replace("'", "\\'")


def _tags(**by_tag):
    return {t: sorted(set(ids)) for t, ids in by_tag.items() if ids}


def build(entities, edges):
    person, post, comment = entities["Person"], entities["Post"], entities["Comment"]
    knows = [(f"{a}_{b}", a, b) for _, a, _, b, _ in edges["KNOWS"]]
    friends = _adjacency(knows, True)
    creator_of = {}  # post or comment id -> person id
    for at, a, _, b, _ in edges["HAS_CREATOR"]:
        creator_of[(at, a)] = b
    posts_by = collections.defaultdict(list)
    comments_by = collections.defaultdict(list)
    for (t, m), p in creator_of.items():
        (posts_by if t == "Post" else comments_by)[p].append(m)
    replies_to_post = collections.defaultdict(list)  # post id -> comment ids
    for at, c, bt, parent, _ in edges["REPLY_OF"]:
        if bt == "Post":
            replies_to_post[parent].append(c)
    located = {(at, a): b for at, a, _, b, _ in edges["IS_LOCATED_IN"]}
    container = {b: a for _, a, _, b, _ in edges["CONTAINER_OF"]}
    moderator = {a: b for _, a, _, b, _ in edges["HAS_MODERATOR"]}
    work = collections.defaultdict(list)  # person id -> (company id, workFrom)
    for _, a, _, b, p in edges["WORK_AT"]:
        work[a].append((b, int(p["workFrom"])))
    sub_of = [(f"{a}_{b}", b, a) for _, a, _, b, _ in edges["IS_SUBCLASS_OF"]]  # edge from the parent class down

    def friends_posts(p):
        return [m for f in sorted({f for _, f in friends.get(p, ())}) for m in posts_by.get(f, ())]

    # the start person: the most walks of 1..3 KNOWS under the cap (so three hops fill a page, not a screen), and friends who posted
    by_degree = sorted(friends, key=lambda p: (-len(friends[p]), int(p)))
    sized = [(len(w), p) for p in by_degree if friends_posts(p)
             for w in [walks(friends, p, 1, 3, MAX_WALKS)] if w is not None]
    if not sized:
        raise ValueError("no Person has friends who posted and at most %d walks of 1..3 KNOWS" % MAX_WALKS)
    start = max(sized, key=lambda t: (t[0], -int(t[1])))[1]
    reached3 = walks(friends, start, 1, 3)
    names = collections.Counter(person[w[0][-1]]["firstName"] for w in reached3)
    first_name = sorted(names.items(), key=lambda kv: (-kv[1], kv[0]))[0][0]
    one_hop = sorted({f for _, f in friends[start]})

    out = []

    def add(qid, modelled_on, title, cypher, about, tags, rows=None):
        out.append({"id": qid, "modelled_on": modelled_on, "title": title, "cypher": cypher, "about": about,
                    "expect": {"tags": tags, "rows": rows}})

    # IS1: profile of a person
    add("L1", "IS 1", "Profile of a person: where do they live",
        f"MATCH (n:Person {{id: '{start}'}})-[:IS_LOCATED_IN]->(c:City) RETURN *",
        "One start person and the city they live in.", _tags(n=[start], c=[located[("Person", start)]]))

    # IS2: recent messages of a person (posts only; no ORDER BY / LIMIT)
    author = max(posts_by, key=lambda p: (len(posts_by[p]), -int(p)))
    add("L2", "IS 2", "The posts a person wrote",
        f"MATCH (n:Person {{id: '{author}'}})<-[:HAS_CREATOR]-(m:Post) RETURN *",
        "Every post of the person with the most posts. LDBC's read orders them by date and keeps ten.",
        _tags(n=[author], m=posts_by[author]))

    # IS3: friends of a person
    add("L3", "IS 3", "Friends of a person",
        f"MATCH (n:Person {{id: '{start}'}})-[:KNOWS]-(f:Person) RETURN *",
        "KNOWS is stored once per friendship; the undirected pattern finds each friend whichever way it was written.",
        _tags(n=[start], f=one_hop))

    # IS5: creator of a message
    c0 = min(comment, key=int)
    add("L4", "IS 5", "Who wrote a comment",
        f"MATCH (m:Comment {{id: '{c0}'}})-[:HAS_CREATOR]->(p:Person) RETURN *",
        "A comment and its creator.", _tags(m=[c0], p=[creator_of[("Comment", c0)]]))

    # IS6: forum of a message and its moderator
    p0 = min(post, key=int)
    add("L5", "IS 6", "Forum of a post and its moderator",
        f"MATCH (m:Post {{id: '{p0}'}})<-[:CONTAINER_OF]-(f:Forum)-[:HAS_MODERATOR]->(mod:Person) RETURN *",
        "Two hops from a post: its forum, then the forum's moderator.",
        _tags(m=[p0], f=[container[p0]], mod=[moderator[container[p0]]]))

    # IS7: replies to a message and their authors
    hot = max(replies_to_post, key=lambda p: (len(replies_to_post[p]), -int(p)))
    add("L6", "IS 7", "Replies to a post and who wrote them",
        f"MATCH (m:Post {{id: '{hot}'}})<-[:REPLY_OF]-(c:Comment)-[:HAS_CREATOR]->(a:Person) RETURN *",
        "The post with the most direct replies, the replying comments and their authors.",
        _tags(m=[hot], c=replies_to_post[hot], a=[creator_of[("Comment", c)] for c in replies_to_post[hot]]))

    # IC2: recent posts of friends
    fp = sorted(friends_posts(start), key=lambda m: int(post[m]["creationDate"]))
    cutoff = int(post[fp[len(fp) // 2]]["creationDate"])
    kept = [m for m in fp if int(post[m]["creationDate"]) <= cutoff]
    add("L7", "IC 2", "Posts of friends up to a date",
        f"MATCH (p:Person {{id: '{start}'}})-[:KNOWS]-(f:Person)<-[:HAS_CREATOR]-(m:Post) "
        f"WHERE m.creationDate <= {cutoff} RETURN *",
        "A filter on a property of the last node (epoch milliseconds, as LDBC stores dates). The cutoff is the median "
        "post date. LDBC's read orders by date and keeps twenty.",
        _tags(p=[start], f=[creator_of[("Post", m)] for m in kept], m=kept))

    # IC1: friends within three KNOWS hops with a given first name (variable length)
    hits = [w for w in reached3 if person[w[0][-1]]["firstName"] == first_name]
    add("L8", "IC 1", f"Friends within three hops named {first_name}",
        f"MATCH (p:Person {{id: '{start}'}})-[:KNOWS*1..3]-(f:Person {{firstName: '{_q(first_name)}'}}) RETURN *",
        "A variable-length path, one row per walk (F2.2). LDBC's read keeps each friend once at the shortest "
        "distance (shortestPath); this one lists every walk.",
        _tags(p=[start], f=[w[0][-1] for w in hits]), len(hits))

    # IC8: recent replies to a person's posts
    got = collections.Counter()
    for p, ms in posts_by.items():
        got[p] = sum(len(replies_to_post.get(m, ())) for m in ms)
    target = max(got, key=lambda p: (got[p], -int(p)))
    pairs = [(m, c) for m in posts_by[target] for c in replies_to_post.get(m, ())]
    add("L9", "IC 8", "Comments that replied to a person's posts",
        f"MATCH (p:Person {{id: '{target}'}})<-[:HAS_CREATOR]-(m:Post)<-[:REPLY_OF]-(c:Comment)-[:HAS_CREATOR]->(a:Person) "
        "RETURN *",
        "Four hops, going against and then with the arrows: the person's posts, their replies, the repliers.",
        _tags(p=[target], m=[m for m, _ in pairs], c=[c for _, c in pairs],
              a=[creator_of[("Comment", c)] for _, c in pairs]))

    # IC11: where friends within two hops work (variable length, then fixed hops, a filter on a relationship property)
    two = {w[0][-1] for w in walks(friends, start, 1, 2)}
    jobs = [(f, c, y) for f in two for c, y in work.get(f, ())]
    years = sorted(y for _, _, y in jobs)
    if not jobs:
        raise ValueError("the start person's friends within two hops have no jobs")
    year = years[len(years) // 2] + 1
    best = collections.Counter(located[("Company", c)] for f, c, y in jobs if y < year)
    country = sorted(best.items(), key=lambda kv: (-kv[1], kv[0]))[0][0]
    country_name = entities["Country"][country]["name"]
    sel = [(f, c) for f, c, y in jobs if y < year and located[("Company", c)] == country]
    two_walks = walks(friends, start, 1, 2)
    rows = sum(1 for w in two_walks for c, y in work.get(w[0][-1], ()) if y < year and located[("Company", c)] == country)
    add("L10", "IC 11", f"Friends within two hops who work in {country_name} since before {year}",
        f"MATCH (p:Person {{id: '{start}'}})-[:KNOWS*1..2]-(f:Person)-[w:WORK_AT]->(c:Company)-[:IS_LOCATED_IN]->"
        f"(k:Country {{name: '{_q(country_name)}'}}) WHERE w.workFrom < {year} RETURN *",
        "A variable-length hop followed by fixed hops, a filter on the relationship's own property (workFrom) and a "
        "filter on the end node.",
        _tags(p=[start], f=[f for f, _ in sel], c=[c for _, c in sel], k=[country]), rows)

    # IC12: the tag class tree below a class (variable length over IS_SUBCLASS_OF)
    tclass = entities["TagClass"]
    parents = {a for _, a, _ in sub_of}  # sub_of edges run parent -> child
    children = {b for _, _, b in sub_of}
    root = min(parents - children, key=int)
    down = _adjacency(sub_of, False)
    below = walks(down, root, 1, 3)
    add("L11", "IC 12", f"Tag classes up to three levels below {tclass[root]['name']}",
        f"MATCH (tc:TagClass {{name: '{_q(tclass[root]['name'])}'}})<-[:IS_SUBCLASS_OF*1..3]-(sub:TagClass) RETURN *",
        "A variable-length walk up a class hierarchy, the shape of IC12's tag-class chain.",
        _tags(tc=[root], sub=[w[0][-1] for w in below]), len(below))
    return out
