#!/usr/bin/env python3
"""The expected answers of the IMDb example queries, computed from the raw IMDb files (showcase S3).

The Docker e2e check (docker/e2e/doc_queries.py imdb_check), the example page's data (make_page_data.py) and the unit
tests all take their queries and their expected answers from `cases()`, so a number the page states is a number the
check compared with the engine's answer. Everything here is plain Python over the five tab-separated files, with
no knowledge of the loader's reshaping: a loader bug cannot hide in an answer computed with it.

Python 3 standard library only.
"""
import collections, itertools, json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import load_imdb  # noqa: E402  the file reader only (tsv)

HUB_NAME = "Orson Hale"
HOP_LIMIT = 4                       # the engine's default shortestPath() maximum (query.shortestPath.maxHops)


def tokens(text):
    """the words OpenSearch's standard analyzer indexes for a text: lower case, letters and digits"""
    return re.findall(r"[a-z0-9]+", text.lower())


class Graph:
    """What the files say, indexed for the questions. `directory` holds the five files; every title in them counts."""

    def __init__(self, directory):
        read = lambda name: list(load_imdb.tsv(directory, name))
        self.name = {r[0]: r[1] for r in read("name.basics")}
        self.title = {}
        self.type = {}
        self.genres = {}
        for r in read("title.basics"):
            self.title[r[0]], self.type[r[0]], self.genres[r[0]] = r[2], r[1], [g for g in r[8].split(",") if g != "\\N"]
        self.episodes = {r[0]: r[1] for r in read("title.episode")}
        self.cast, self.directors = collections.defaultdict(set), collections.defaultdict(set)
        self.character = {}                                          # (person, title) -> "Captain Marlow, Doctor Fenwick"
        for tt, _, nm, category, _, chars in read("title.principals"):
            if category in ("actor", "actress"):
                self.cast[tt].add(nm)
                self.character.setdefault((nm, tt), "" if chars == "\\N" else ", ".join(json.loads(chars)))
            elif category == "director":
                self.directors[tt].add(nm)
        self.credits = collections.defaultdict(set)                  # person -> titles they acted in
        for tt, people in self.cast.items():
            for nm in people:
                self.credits[nm].add(tt)
        # the edges a co-star pair makes: one per pair of actors who share a title, as the loader derives them
        self.together = collections.Counter(p for people in self.cast.values() for p in itertools.combinations(sorted(people), 2))
        self.edges = sorted(self.together)                           # edge i is (a, b), a < b
        self.adjacent = collections.defaultdict(list)                # person -> [(edge index, the other end)]
        for i, (a, b) in enumerate(self.edges):
            self.adjacent[a].append((i, b))
            self.adjacent[b].append((i, a))
        self.worked = collections.Counter((d, a) for tt, ds in self.directors.items() for d in ds
                                          for a in self.cast.get(tt, ()) if a != d)
        self.by_name = {n: nm for nm, n in self.name.items()}
        self.actors = sorted(self.credits)

    def person(self, name):
        return self.by_name[name]

    def costars(self, nm):
        return {b for _, b in self.adjacent[nm]}

    def distances(self, source, limit=HOP_LIMIT):
        """{person: hops over co-star edges} for everyone within `limit` hops of source"""
        dist, frontier = {source: 0}, [source]
        for hops in range(1, limit + 1):
            frontier = [b for a in frontier for _, b in self.adjacent[a] if b not in dist and not dist.setdefault(b, hops) is None]
        return dist

    def walks(self, source, low, high):
        """every walk of low..high co-star edges from source that uses no edge twice (a person may repeat), as the
        tuple of people; two orders over the same edges are two walks"""
        found, stack = [], [((source,), ())]
        while stack:
            nodes, used = stack.pop()
            if len(used) >= low:
                found.append(nodes)
            if len(used) < high:
                stack.extend((nodes + (b,), used + (i,)) for i, b in self.adjacent[nodes[-1]] if i not in used)
        return found

    def titles_with(self, word):
        return {tt for tt, t in self.title.items() if word.lower() in tokens(t)}

    def titles_with_phrase(self, phrase):
        want = tokens(phrase)
        n = len(want)
        return {tt for tt, t in self.title.items() if any(tokens(t)[i:i + n] == want for i in range(len(tokens(t)) - n + 1))}


def q(text):
    return text.replace("'", "\\'")


def cases(g):
    """The example's queries with what each must return, as dicts: id, group, title, about, cypher, and `check`:
    ("ids", type, {ids}) the entities of one type in the answer; ("rels", n) distinct relationships; ("rows", n) rows;
    ("path", n or None) one row of n relationships, or no row. Chosen by rule from the data, so the same on every run."""
    hub = g.person(HUB_NAME)
    name = lambda nm: q(g.name[nm])
    dist = g.distances(hub)
    by_hops = {h: sorted(p for p, d in dist.items() if d == h) for h in range(1, HOP_LIMIT + 1)}
    # a person three hops out (the farthest the engine's default shortestPath reaches, if there is one)
    far = max((h for h in by_hops if by_hops[h]), default=1)
    target = by_hops[far][0]
    # a modest actor for the co-star walks: close to eight co-stars, so a few dozen walks
    degree = {p: len(g.adjacent[p]) for p in g.actors}
    modest = min((p for p in g.actors if p != hub), key=lambda p: (abs(degree[p] - 8), p))
    ends = collections.Counter(w[-1] for w in g.walks(modest, 2, 3) if w[-1] != modest)
    between = min((p for p in ends if ends[p] <= 40), key=lambda p: (-ends[p], p))     # the most walks, but a page's worth
    walks_between = ends[between]
    # the director with the most recurring (director, actor) pairs, who never acts in a title they direct (so no
    # pattern has to bind one person at both ends)
    directed = collections.defaultdict(set)
    for tt, ds in g.directors.items():
        for d in ds:
            directed[d].add(tt)
    recurring = collections.Counter(d for (d, a), n in g.worked.items() if n >= 2 and not directed[d] & g.credits[d])
    director = min(recurring, key=lambda d: (-recurring[d], d))
    pairs_of_director = {a for (d, a), n in g.worked.items() if d == director and n >= 2}
    with_director = {a for (d, a) in g.worked if d == director}
    tv_titles = {tt for tt in g.credits[hub] if g.type[tt] != "movie"}
    word = "harbor"
    with_word = g.titles_with(word)
    phrase = next(" ".join(tokens(g.title[tt])[-2:]) for tt in sorted(with_word))
    with_phrase = g.titles_with_phrase(phrase)
    captain = sum(1 for c in g.character.values() if "captain" in tokens(c))
    all_pairs = {(d, a) for (d, a), n in g.worked.items() if n >= 2}

    def case(id, group, title, about, cypher, check):
        return {"id": id, "group": group, "title": title, "about": about, "cypher": cypher, "check": check}

    return [
        case("I1", "Start here", "A person's filmography",
             f"Every title {g.name[hub]} acted in, with the character and the billing order on the relationship.",
             f"MATCH (p:Person)-[a:ActedIn]->(t:Title) WHERE p.name = '{name(hub)}' RETURN *",
             ("rels", len(g.credits[hub]))),
        case("I2", "Co-stars", "Co-stars through their titles",
             f"Everyone who shared a title with {g.name[hub]}: person, title, person. Only the second person is returned.",
             f"MATCH (a:Person)-[:ActedIn]->(t:Title)<-[:ActedIn]-(b:Person) WHERE a.name = '{name(hub)}' RETURN b",
             ("ids", "Person", g.costars(hub))),
        case("I3", "Co-stars", "The same answer from the CoStar relationship",
             "CoStar joins two actors who shared a title, so one hop answers what I2 needed two for. The loader computes it.",
             f"MATCH (a:Person)-[:CoStar]-(b:Person) WHERE a.name = '{name(hub)}' RETURN b",
             ("ids", "Person", g.costars(hub))),
        case("I4", "Paths", f"Degrees of separation: {g.name[hub]} to {g.name[target]}",
             f"The shortest chain of co-stars between two actors, one path with {far} relationships "
             f"(shortestPath() needs both ends named and a bound; the engine's default maximum is {HOP_LIMIT}).",
             f"MATCH p = shortestPath((a:Person)-[:CoStar*..{HOP_LIMIT}]-(b:Person)) "
             f"WHERE a.name = '{name(hub)}' AND b.name = '{name(target)}' RETURN p",
             ("path", far)),
        case("I5", "Paths", "Co-stars of co-stars",
             f"Every walk of exactly two CoStar relationships from {g.name[modest]}: one row per walk, a walk never "
             "uses the same relationship twice, so the person it started from is not its own co-star's co-star.",
             f"MATCH (a:Person)-[:CoStar*2]-(b:Person) WHERE a.name = '{name(modest)}' RETURN b",
             ("rows", len(g.walks(modest, 2, 2)))),
        case("I6", "Paths", f"Every way from {g.name[modest]} to {g.name[between]} in two or three hops",
             "Variable-length paths between two named actors: each row is one walk, not the shortest.",
             f"MATCH p = (a:Person)-[:CoStar*2..3]-(b:Person) WHERE a.name = '{name(modest)}' AND b.name = '{name(between)}' RETURN p",
             ("rows", walks_between)),
        case("I7", "Pairs", f"Actors who worked with {g.name[director]} more than once",
             "WorkedWith joins a director to an actor and counts the titles they share; the loader computes it.",
             f"MATCH (d:Person)-[w:WorkedWith]->(a:Person) WHERE d.name = '{name(director)}' AND w.titles >= 2 RETURN *",
             ("rels", len(pairs_of_director))),
        case("I8", "Pairs", "Every director and actor pair that recurs",
             "The same condition with no director named: all the pairs in the data.",
             "MATCH (d:Person)-[w:WorkedWith]->(a:Person) WHERE w.titles >= 2 RETURN *",
             ("rels", len(all_pairs))),
        case("I9", "Pairs", f"Everyone who worked with {g.name[director]}",
             f"Actors of the titles {g.name[director]} directed. Those of the {len(g.actors)} actors in the data who are not in "
             "this answer never worked with the director (a pattern predicate, planned as F42, will say it in one query).",
             f"MATCH (d:Person)-[:Directed]->(t:Title)<-[:ActedIn]-(a:Person) WHERE d.name = '{name(director)}' RETURN a",
             ("ids", "Person", with_director)),
        case("I10", "Not", f"{g.name[hub]}'s credits that are not films",
             "NOT negates the condition on the title: series and episodes.",
             f"MATCH (p:Person)-[a:ActedIn]->(t:Title) WHERE p.name = '{name(hub)}' AND NOT t.titleType = 'movie' RETURN t",
             ("ids", "Title", tv_titles)),
        case("I11", "Text", f"Who acted in a title with '{word}' in its name",
             "search.match is a full-text match on the analysed title, inside a pattern.",
             f"MATCH (p:Person)-[a:ActedIn]->(t:Title) WHERE search.match(t.title, '{word}') RETURN *",
             ("rels", sum(len(g.cast[tt]) for tt in with_word))),
        case("I12", "Text", f"Titles named '{phrase}'",
             "search.match_phrase wants the words next to each other, in order.",
             f"MATCH (t:Title) WHERE search.match_phrase(t.title, '{phrase}') RETURN t",
             ("ids", "Title", with_phrase)),
        case("I13", "Text", "Credits for a character called Captain",
             "The character is a property of the ActedIn relationship; search.match works on it too.",
             "MATCH (p:Person)-[a:ActedIn]->(t:Title) WHERE search.match(a.character, 'captain') RETURN *",
             ("rels", captain)),
    ]


def path_targets(g):
    """(hub, {hops: a person that far from the hub}, a person with no path to the hub): the e2e's extra shortestPath cases"""
    hub = g.person(HUB_NAME)
    dist = g.distances(hub)
    by = {h: min(p for p, d in dist.items() if d == h) for h in range(1, HOP_LIMIT + 1) if any(d == h for d in dist.values())}
    unreachable = min(p for p in g.actors if p not in g.distances(hub, 8))
    return hub, by, unreachable
