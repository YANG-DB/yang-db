#!/usr/bin/env python3
"""Load the IMDb non-commercial datasets into YANG-DB as a graph (showcase S3).

The repository ships no IMDb data: its licence allows personal and non-commercial use only and no redistribution
(https://developer.imdb.com/non-commercial-datasets/). This loader downloads the files itself, after you accept that
licence with --accept-licence, or reads copies you already have (--dir), or reads the generated stand-in
(--fixture, made by imdb_fixture.py: the same files, made-up data).

    Person  (name.basics)    id = nconst, e.g. nm0000093; name, birthYear, deathYear
    Title   (title.basics)   id = tconst, e.g. tt0133093; title, titleType, year, runtime, rating, votes
    Genre                    id = the genre name
    (Person)-[ActedIn {character, ordering}]->(Title)      title.principals: actor and actress
    (Person)-[Directed|Wrote|Produced]->(Title)            title.principals: director, writer, producer
    (Title)-[HasGenre]->(Genre)                            title.basics
    (Title)-[EpisodeOf {season, number}]->(Title)          title.episode: the episode, then its series
    (Person)-[CoStar {titles}]->(Person)                   computed: one per pair of actors, titles they share
    (Person)-[WorkedWith {titles}]->(Person)               computed: a director and an actor, titles they share

CoStar and WorkedWith are not in the IMDb files: the loader computes them, as the flights loader computes Route. A
chain of ActedIn goes person, title, person, so it can't repeat; CoStar can, and that is what shortestPath() and
[:CoStar*2..3] walk (the engine follows a variable-length relationship only from a type to itself).

By default it loads a subset: the titles with more than --min-votes votes (default 5000), at most --max-titles of them
(default 50000, the most voted first), and the people who appear in their principal credits. How many titles pass the
vote threshold on the current files is not measured: the cap makes the size dependable. --full loads everything the
files hold (about 10 million titles and 15 million people, and tens of millions of credits): an opt-in stress test, not
run for this example; it needs a lot of memory here and a cluster sized for it. --episodes also loads the episodes of
the loaded series, whatever their votes.

Usage:  python3 load_imdb.py --fixture [--reset]
        python3 load_imdb.py --download --accept-licence [--dir DIR] [--reset]
        python3 load_imdb.py --dir DIR [--min-votes 5000] [--max-titles 50000] [--full] [--episodes] [--reset]
        python3 load_imdb.py --dir DIR --dry-run                 (read and count, load nothing)
Needs YANG-DB 0.19 for shortestPath() and [:T*n..m] over CoStar. Python 3 standard library only; it reuses the HTTP and
CSV helpers of ../flights/load_flights.py, so run it from a clone of the repository.
"""
import argparse, collections, gzip, csv, json, os, shutil, sys, tempfile, urllib.error, urllib.parse, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "flights"))
import load_flights  # noqa: E402  http, csv_chunks, outcomes: the Flights example's loader helpers

ONTOLOGY = os.path.join(HERE, "Imdb.json")
PROVIDER = os.path.join(HERE, "Imdb-indexProvider.json")
BASE_URL = "https://datasets.imdbws.com/"
FILES = ["name.basics", "title.basics", "title.ratings", "title.principals", "title.episode"]
NULL = "\\N"
CATEGORY = {"actor": "ActedIn", "actress": "ActedIn", "director": "Directed", "writer": "Wrote", "producer": "Produced"}
EDGE = ["id", "entityA.id", "entityA.type", "entityB.id", "entityB.type"]
LICENCE = ("IMDb's non-commercial datasets are for personal and non-commercial use only and may not be redistributed. "
           "See https://developer.imdb.com/non-commercial-datasets/")
DEFAULT_CACHE = os.path.join(os.path.expanduser("~"), ".cache", "yang-db-imdb")


# ---------------------------------------------------------------- read the files

def tsv(directory, name):
    """The rows of name.tsv.gz (or name.tsv) without the header line. IMDb's files hold stray quote characters, so no
    quoting is applied."""
    for suffix, opener in ((".tsv.gz", gzip.open), (".tsv", open)):
        path = os.path.join(directory, name + suffix)
        if os.path.exists(path):
            with opener(path, "rt", encoding="utf-8", newline="") as f:
                reader = csv.reader(f, delimiter="\t", quoting=csv.QUOTE_NONE)
                next(reader)
                yield from reader
            return
    raise FileNotFoundError(f"{name}.tsv.gz not found in {directory}: use --download, or --fixture")


def download(directory):
    os.makedirs(directory, exist_ok=True)
    for name in FILES:
        path = os.path.join(directory, name + ".tsv.gz")
        if os.path.exists(path):
            print(f"  ok    {name}.tsv.gz is already in {directory}")
            continue
        print(f"  get   {BASE_URL}{name}.tsv.gz")
        with urllib.request.urlopen(BASE_URL + name + ".tsv.gz", timeout=600) as r, open(path + ".part", "wb") as f:
            shutil.copyfileobj(r, f)
        os.replace(path + ".part", path)


def read_subset(directory, min_votes=5000, max_titles=50000, full=False, episodes=False):
    """{titles, persons, principals, episodes} for the chosen titles. A title is chosen when it has more than min_votes
    votes, the most voted max_titles of those (0: no cap); full chooses every title. `episodes` adds the episodes of the
    chosen series. Principals are the credits of the five categories in CATEGORY, one per (person, title, category)."""
    ratings = {r[0]: (r[1], r[2]) for r in tsv(directory, "title.ratings")}
    if full:
        chosen = None
    else:
        voted = sorted(((-int(v), t) for t, (_, v) in ratings.items() if v != NULL and int(v) > min_votes))   # most voted first, ties by id
        chosen = {t for _, t in (voted[:max_titles] if max_titles else voted)}
    episode_rows = [r for r in tsv(directory, "title.episode")]
    if chosen is not None and episodes:
        chosen |= {r[0] for r in episode_rows if r[1] in chosen}
    titles = {}
    for r in tsv(directory, "title.basics"):
        if chosen is None or r[0] in chosen:
            rating, votes = ratings.get(r[0], (NULL, NULL))
            titles[r[0]] = {"titleType": r[1], "title": r[2], "year": r[5], "runtime": r[7], "genres": r[8],
                            "rating": rating, "votes": votes}
    principals, seen = [], set()
    for r in tsv(directory, "title.principals"):
        if r[0] in titles and r[3] in CATEGORY and (r[0], r[2], r[3]) not in seen:
            seen.add((r[0], r[2], r[3]))
            principals.append({"title": r[0], "ordering": r[1], "person": r[2], "category": r[3], "characters": r[5]})
    wanted = {p["person"] for p in principals}
    persons = {r[0]: {"name": r[1], "birthYear": r[2], "deathYear": r[3]} for r in tsv(directory, "name.basics") if r[0] in wanted}
    return {"titles": titles, "persons": persons, "principals": [p for p in principals if p["person"] in persons],
            "episodes": [r for r in episode_rows if r[0] in titles and r[1] in titles]}


# ---------------------------------------------------------------- reshape into entities and relationships

def blank(value):
    return "" if value == NULL else value


def characters(value):
    """['Neo', 'Mr. Anderson'] as written in title.principals -> "Neo, Mr. Anderson" (empty for \\N)"""
    if value == NULL:
        return ""
    try:
        return ", ".join(json.loads(value))
    except ValueError:
        return value


def reshape(subset):
    """{label: (kind, header, rows)} in load order, from read_subset's result."""
    titles, persons = subset["titles"], subset["persons"]
    by_label = collections.defaultdict(dict)       # label -> {relationship id: row}, the first credit of a pair wins
    cast, directors = collections.defaultdict(set), collections.defaultdict(set)
    for p in subset["principals"]:
        label, nm, tt = CATEGORY[p["category"]], p["person"], p["title"]
        row = [f"{nm}_{tt}", nm, "Person", tt, "Title"]
        if label == "ActedIn":
            row += [characters(p["characters"]), p["ordering"]]
            cast[tt].add(nm)
        elif label == "Directed":
            directors[tt].add(nm)
        by_label[label].setdefault(row[0], row)
    co_star, worked = collections.Counter(), collections.Counter()
    for tt, actors in cast.items():
        actors = sorted(actors)
        co_star.update((a, b) for i, a in enumerate(actors) for b in actors[i + 1:])
        worked.update((d, a) for d in directors.get(tt, ()) for a in actors if a != d)
    pair = lambda counter: [[f"{a}_{b}", a, "Person", b, "Person", n] for (a, b), n in sorted(counter.items())]
    genres = sorted({g for t in titles.values() for g in t["genres"].split(",") if g and g != NULL})
    return {
        "Person": ("vertex", ["id", "name", "birthYear", "deathYear"],
                   [[nm, p["name"], blank(p["birthYear"]), blank(p["deathYear"])] for nm, p in sorted(persons.items())]),
        "Title": ("vertex", ["id", "title", "titleType", "year", "runtime", "rating", "votes"],
                  [[tt, t["title"], t["titleType"], blank(t["year"]), blank(t["runtime"]), blank(t["rating"]), blank(t["votes"])]
                   for tt, t in sorted(titles.items())]),
        "Genre": ("vertex", ["id", "name"], [[g, g] for g in genres]),
        "ActedIn": ("edge", EDGE + ["character", "ordering"], sorted(by_label["ActedIn"].values())),
        "Directed": ("edge", EDGE, sorted(by_label["Directed"].values())),
        "Wrote": ("edge", EDGE, sorted(by_label["Wrote"].values())),
        "Produced": ("edge", EDGE, sorted(by_label["Produced"].values())),
        "HasGenre": ("edge", EDGE, [[f"{tt}_{g}", tt, "Title", g, "Genre"] for tt, t in sorted(titles.items())
                                    for g in dict.fromkeys(t["genres"].split(",")) if g and g != NULL]),
        "EpisodeOf": ("edge", EDGE + ["season", "number"], [[f"{r[0]}_{r[1]}", r[0], "Title", r[1], "Title", blank(r[2]), blank(r[3])]
                                                            for r in sorted(subset["episodes"])]),
        "CoStar": ("edge", EDGE + ["titles"], pair(co_star)),
        "WorkedWith": ("edge", EDGE + ["titles"], pair(worked)),
    }


# ---------------------------------------------------------------- load

def index_of(label):
    return "imdb_" + label.lower()      # the names in Imdb-indexProvider.json


def load(fuse, os_url, data, reset, chunk_rows=5000):
    """Register the ontology and its index provider, create the indices and load every label through the CSV loader.
    Returns the number of problems."""
    problems = 0

    def step(name, fn, tolerate=None):
        nonlocal problems
        try:
            r = fn()
            err = r.get("error") if isinstance(r, dict) else None
            print(f"  {'FAIL' if err else 'ok  '}  {name}" + (f": {str(err)[:200]}" if err else ""))
            problems += bool(err)
        except urllib.error.HTTPError as e:
            body = e.read()[:300].decode(errors="replace")
            if tolerate and tolerate in body:
                print(f"  ok    {name}: {tolerate}")
                return
            print(f"  FAIL  {name}: HTTP {e.code} {body[:200]}")
            problems += 1

    http = load_flights.http
    print(f"Init sequence against {fuse}")
    step("GET idgen/init", lambda: http("GET", f"{fuse}/idgen/init?names=Entity,Relation,Evalue,Rvalue,workerId"),
         tolerate="already exists")
    with open(ONTOLOGY) as f:
        step("POST catalog/ontology (Imdb)", lambda: http("POST", f"{fuse}/catalog/ontology", json.load(f)))
    with open(PROVIDER) as f:
        step("POST catalog/indexProvider (Imdb)", lambda: http("POST", f"{fuse}/catalog/indexProvider", json.load(f)))
    if reset:  # after registering: drop needs the ontology and the provider to know which indices are its
        step("GET load/ontology/Imdb/drop (reset)", lambda: http("GET", f"{fuse}/load/ontology/Imdb/drop"))
    step("GET load/ontology/Imdb/init", lambda: http("GET", f"{fuse}/load/ontology/Imdb/init"))

    print("\nCSV load (directive=INSERT)")
    for label, (kind, header, rows) in data.items():
        qs = urllib.parse.urlencode({"directive": "INSERT", "type": kind, "label": label})
        ok, bad, first = 0, 0, None
        try:
            for body in load_flights.csv_chunks(header, rows, chunk_rows):
                resp = http("POST", f"{fuse}/load/ontology/Imdb/csv/load?{qs}", body)
                c_ok, c_bad, c_first = load_flights.outcomes(resp)
                if isinstance(resp, dict) and resp.get("error"):
                    c_bad, c_first = max(c_bad, 1), c_first or resp["error"]
                ok, bad, first = ok + c_ok, bad + c_bad, first or c_first
        except Exception as e:  # noqa: BLE001 - report and continue with the next label
            bad, first = bad + 1, f"{type(e).__name__}: {e}"
        print(f"  {'ok  ' if not bad else 'FAIL'}  {label:10} rows={len(rows):7}  successes={ok}  failures={bad}"
              + (f"  first: {json.dumps(first, default=str)[:300]}" if first else ""))
        problems += bad > 0

    print("\nStored documents (relationships are stored twice, as .in and .out)")
    http("POST", f"{os_url}/_refresh")
    for label, (kind, _, rows) in data.items():
        want = len(rows) * (2 if kind == "edge" else 1)
        try:
            got = http("GET", f"{os_url}/{index_of(label)}/_count")["count"]
        except urllib.error.HTTPError as e:
            got = f"HTTP {e.code}"
        except RuntimeError as e:   # a partial answer (Q116): a FAIL row, not a traceback
            got = f"incomplete: {e}"
        problems += got != want
        print(f"  {'ok  ' if got == want else 'FAIL'}  {index_of(label):18} stored={got}  expected={want}")
    return problems


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse", help="YANG-DB base URL")
    p.add_argument("--opensearch", default="http://localhost:9200", help="OpenSearch URL behind YANG-DB (counts)")
    p.add_argument("--dir", help=f"directory of the IMDb .tsv.gz files (default {DEFAULT_CACHE}; --fixture: a temporary one)")
    p.add_argument("--download", action="store_true", help="download the five files into --dir first (needs --accept-licence)")
    p.add_argument("--accept-licence", action="store_true", help="you accept IMDb's non-commercial licence for the download")
    p.add_argument("--fixture", action="store_true", help="load the generated stand-in (imdb_fixture.py) instead of IMDb data")
    p.add_argument("--min-votes", type=int, default=5000, help="a title needs more votes than this (default 5000)")
    p.add_argument("--max-titles", type=int, default=50000, help="keep this many titles, the most voted (default 50000; 0: no cap)")
    p.add_argument("--full", action="store_true", help="every title, whatever its votes: a stress test, memory hungry")
    p.add_argument("--episodes", action="store_true", help="also load the episodes of the loaded series")
    p.add_argument("--reset", action="store_true", help="drop the Imdb indices first (INSERT rejects existing ids)")
    p.add_argument("--chunk-rows", type=int, default=5000, help="rows per load request (bulk size limit, L5)")
    p.add_argument("--csv-dir", help="also write the reshaped CSV files here")
    p.add_argument("--dry-run", action="store_true", help="read and count, load nothing")
    a = p.parse_args(argv)

    directory = a.dir
    min_votes, max_titles, episodes = a.min_votes, a.max_titles, a.episodes
    if a.fixture:
        import imdb_fixture
        directory = imdb_fixture.write(directory or tempfile.mkdtemp(prefix="imdb-fixture-"))
        min_votes, max_titles, episodes = 0, 0, True        # every generated title, episodes too
        print(f"generated stand-in data in {directory} (made-up names, not IMDb data)")
    else:
        directory = directory or DEFAULT_CACHE
        if a.download:
            if not a.accept_licence:
                print(LICENCE + "\nRun again with --accept-licence to download.")
                return 2
            print(LICENCE)
            download(directory)
    subset = read_subset(directory, min_votes, max_titles, a.full, episodes)
    data = reshape(subset)
    print("Read " + ", ".join(f"{label} {len(rows)}" for label, (_, _, rows) in data.items()))
    if a.csv_dir:
        os.makedirs(a.csv_dir, exist_ok=True)
        for label, (_, header, rows) in data.items():
            with open(os.path.join(a.csv_dir, f"{label}.csv"), "wb") as f:
                for part in load_flights.csv_chunks(header, rows, len(rows) or 1):
                    f.write(part)
    if a.dry_run:
        return 0
    problems = load(a.fuse, a.opensearch, data, a.reset, a.chunk_rows)
    print(f"\n{'LOAD OK' if not problems else f'LOAD FAILED: {problems} problem(s)'}")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
