#!/usr/bin/env python3
"""Generate a small fictional data set in the shape of the IMDb non-commercial datasets (showcase S3).

The repository ships no IMDb data (its licence allows personal and non-commercial use and no redistribution). The e2e
suite and the example page use this generated stand-in instead: the same five files, the same columns, the same `\\N`
for a missing value, so the loader (load_imdb.py) reads it exactly as it reads the real files. Every name, title and
character is made up from word lists; any likeness to a real person or film is by chance.

    name.basics.tsv.gz       nconst, primaryName, birthYear, deathYear, primaryProfession, knownForTitles
    title.basics.tsv.gz      tconst, titleType, primaryTitle, originalTitle, isAdult, startYear, endYear, runtimeMinutes, genres
    title.ratings.tsv.gz     tconst, averageRating, numVotes
    title.principals.tsv.gz  tconst, ordering, nconst, category, job, characters
    title.episode.tsv.gz     tconst, parentTconst, seasonNumber, episodeNumber

The data is the same on every run and every Python version (own random generator, no `random` module), so the numbers
the example page states stay true. Planted on purpose: a hub actor who acted with most of the cast, recurring
director and actor pairs, a title that mentions a word many titles share, and an island of ten actors who never
worked with anyone outside it (so a shortest path to them has no answer).

Usage:  python3 imdb_fixture.py [DIR]        (default: ./imdb-fixture)
Python 3 standard library only.
"""
import gzip, json, os, sys

NULL = "\\N"
FILES = ["name.basics", "title.basics", "title.ratings", "title.principals", "title.episode"]
HEADERS = {
    "name.basics": ["nconst", "primaryName", "birthYear", "deathYear", "primaryProfession", "knownForTitles"],
    "title.basics": ["tconst", "titleType", "primaryTitle", "originalTitle", "isAdult", "startYear", "endYear",
                     "runtimeMinutes", "genres"],
    "title.ratings": ["tconst", "averageRating", "numVotes"],
    "title.principals": ["tconst", "ordering", "nconst", "category", "job", "characters"],
    "title.episode": ["tconst", "parentTconst", "seasonNumber", "episodeNumber"],
}

FIRST = ["Mira", "Orson", "Tessa", "Jonas", "Lena", "Caleb", "Ines", "Felix", "Nora", "Silas", "Alma", "Dario", "Petra",
         "Luca", "Greta", "Emil", "Sofia", "Hugo", "Clara", "Anton", "Vera", "Oskar", "Dana", "Marek", "Elsa", "Tobias",
         "Iris", "Konrad", "Ada", "Leopold", "Rosa", "Viktor"]
LAST = ["Calder", "Hale", "Marsh", "Voss", "Quill", "Ashby", "Brandt", "Corwin", "Dunmore", "Ellery", "Fairchild", "Garrow",
        "Holloway", "Ingram", "Jessop", "Kestrel", "Lindqvist", "Maddox", "Northcott", "Oakley", "Pemberton", "Radcliffe",
        "Sterling", "Thorne", "Underhill", "Vance", "Whitlock", "Yardley", "Zeller", "Abernathy", "Blackwood", "Cromwell"]
ADJECTIVES = ["Silent", "Crimson", "Hidden", "Golden", "Broken", "Midnight", "Distant", "Iron", "Paper", "Wandering",
              "Burning", "Frozen", "Hollow", "Last", "Secret", "Electric", "Quiet", "Lost", "Scarlet", "Winter",
              "Savage", "Gentle", "Velvet", "Restless"]
NOUNS = ["Harbor", "Orchard", "Garden", "Mirror", "Bridge", "Lantern", "Compass", "Archive", "River", "Station", "Citadel",
         "Meadow", "Carnival", "Window", "Anthem", "Voyage", "Letter", "Fortress", "Island", "Circus", "Cathedral",
         "Harvest", "Horizon", "Symphony"]
GENRES = ["Drama", "Comedy", "Thriller", "Romance", "Adventure", "Mystery", "Sci-Fi", "Crime", "Fantasy", "Documentary"]
RANKS = ["Captain", "Doctor", "Professor", "Sergeant", "Inspector", "Lady", "Lord", "Detective"]
SURNAMES = ["Marlow", "Finch", "Ravenscroft", "Gable", "Penhallow", "Strand", "Winslow", "Trevane", "Ashgrove", "Lockhart",
            "Merrick", "Dalton", "Sutcliffe", "Harker", "Beaumont", "Fenwick", "Garland", "Hollis", "Kingsley", "Lyle"]

N_PEOPLE = 560
ACTORS = (0, 440)        # indexes into the shuffled people; the last ten actors are the island
ISLAND = (430, 440)
DIRECTORS = (420, 484)
WRITERS = (470, 530)
PRODUCERS = (520, 560)
N_MOVIES, N_ISLAND_MOVIES, N_SERIES = 150, 6, 12
HUB = 0                  # the actor most titles share


class Rng:
    """xorshift64*: the same stream on every machine and every Python version."""

    def __init__(self, seed):
        self.s = (seed * 0x9E3779B97F4A7C15 + 0x1234567) & 0xFFFFFFFFFFFFFFFF or 1

    def next(self):
        x = self.s
        x ^= x >> 12
        x ^= (x << 25) & 0xFFFFFFFFFFFFFFFF
        x ^= x >> 27
        self.s = x
        return (x * 0x2545F4914F6CDD1D) & 0xFFFFFFFFFFFFFFFF

    def random(self):
        return (self.next() >> 11) / float(1 << 53)

    def below(self, n):
        return int(self.random() * n)

    def pick(self, seq):
        return seq[self.below(len(seq))]

    def biased(self, lo, hi):
        """an index in [lo, hi), the low ones more often: a few popular names, a long tail"""
        return lo + int((hi - lo) * self.random() ** 1.5)

    def shuffle(self, seq):
        seq = list(seq)
        for i in range(len(seq) - 1, 0, -1):
            j = self.below(i + 1)
            seq[i], seq[j] = seq[j], seq[i]
        return seq


def generate(seed=7):
    """{file: rows} in the IMDb layout (every value a string, `\\N` for none)."""
    rng = Rng(seed)
    combos = rng.shuffle([f"{f} {l}" for l in LAST for f in FIRST])[:N_PEOPLE]
    nconst = ["nm%07d" % (i + 1) for i in rng.shuffle(range(N_PEOPLE))]
    hub_name = "Orson Hale"                             # the hub has a name worth typing
    if hub_name in combos:
        j = combos.index(hub_name)
        combos[HUB], combos[j] = combos[j], combos[HUB]
    else:
        combos[HUB] = hub_name
    people = list(zip(nconst, combos))

    titles, ratings, principals, episodes = [], [], [], []
    used = set()
    n_title = [0]

    def new_title_id():
        n_title[0] += 1
        return "tt%07d" % (n_title[0] * 3 + 100)

    def new_name():
        while True:
            name = f"{rng.pick(ADJECTIVES)} {rng.pick(NOUNS)}"
            if name not in used:
                used.add(name)
                return name

    def credits(tid, actors, directors, writers, producers, composers):
        rows = [(a, "actress" if a % 2 else "actor", character(rng)) for a in actors]
        rows += [(d, "director", NULL) for d in directors]
        rows += [(w, "writer", NULL) for w in writers]
        rows += [(p, "producer", NULL) for p in producers]
        rows += [(c, "composer", NULL) for c in composers]
        for order, (p, cat, ch) in enumerate(rng.shuffle(rows), 1):
            job = "screenplay" if cat == "writer" else NULL
            principals.append([tid, str(order), people[p][0], cat, job, ch])

    def distinct(k, lo, hi, first=None):
        out = [] if first is None else [first]
        while len(out) < k:
            p = rng.biased(lo, hi)
            if p not in out:
                out.append(p)
        return out

    def title_row(tid, kind, name, year, runtime, genres):
        titles.append([tid, kind, name, name, "0", str(year), NULL, runtime, ",".join(genres)])

    def rate(tid, low, high):
        ratings.append([tid, "%.1f" % (3 + rng.random() * 6), str(int(10 ** (low + rng.random() * (high - low))))])

    movie_ids = []
    for i in range(N_MOVIES + N_ISLAND_MOVIES):
        island = i >= N_MOVIES
        tid = new_title_id()
        movie_ids.append(tid)
        genres = rng.shuffle(GENRES)[:1 + rng.below(3)]
        title_row(tid, "movie", "The " + new_name(), 1980 + rng.below(44), str(80 + rng.below(100)), genres)
        rate(tid, 1.7, 6.3)
        k = 2 + rng.below(4)
        if island:
            actors = distinct(k, ISLAND[0], ISLAND[1])
        else:
            # about one title in fourteen has the hub in it, the rest draw from everyone but the island
            actors = distinct(k, ACTORS[0], ISLAND[0], first=HUB if rng.below(14) == 0 else None)
        directors = distinct(1 + (rng.below(7) == 0), DIRECTORS[0], DIRECTORS[1])
        credits(tid, actors, directors, distinct(1 + rng.below(2), WRITERS[0], WRITERS[1]),
                distinct(1 + rng.below(2), PRODUCERS[0], PRODUCERS[1]), distinct(1, WRITERS[0], WRITERS[1]))

    for s in range(N_SERIES):
        sid = new_title_id()
        genres = rng.shuffle(GENRES)[:1 + rng.below(2)]
        title_row(sid, "tvSeries", new_name() + " Chronicles", 1990 + rng.below(30), NULL, genres)
        rate(sid, 3.0, 6.3)
        cast = distinct(4, ACTORS[0], ISLAND[0])
        director = distinct(1, DIRECTORS[0], DIRECTORS[1])
        credits(sid, cast, director, distinct(1, WRITERS[0], WRITERS[1]), distinct(1, PRODUCERS[0], PRODUCERS[1]), [])
        for season in (1, 2):
            for number in range(1, 2 + rng.below(3)):
                eid = new_title_id()
                title_row(eid, "tvEpisode", new_name(), 1990 + rng.below(30), str(22 + rng.below(40)), genres)
                rate(eid, 0.7, 1.9)           # 5 to 80 votes: under any reasonable vote threshold
                episodes.append([eid, sid, str(season), str(number)])
                credits(eid, cast[:2 + rng.below(3)] + distinct(1, ACTORS[0], ISLAND[0]), director, [], [], [])

    known = {}
    for row in principals:
        known.setdefault(row[2], []).append(row[0])
    professions = {}
    for row in principals:
        professions.setdefault(row[2], set()).add(row[3])
    persons = []
    for i, (nm, name) in enumerate(people):
        born = NULL if rng.below(12) == 0 else str(1925 + rng.below(70))
        died = str(int(born) + 55 + rng.below(30)) if born != NULL and rng.below(6) == 0 else NULL
        persons.append([nm, name, born, died, ",".join(sorted(professions.get(nm, {"actor"}))) or NULL,
                        ",".join(sorted(set(known.get(nm, [])))[:4]) or NULL])
    return {"name.basics": persons, "title.basics": titles, "title.ratings": ratings, "title.principals": principals,
            "title.episode": episodes}


def character(rng):
    if rng.below(10) == 0:
        return NULL
    one = f"{rng.pick(RANKS)} {rng.pick(SURNAMES)}"
    return json.dumps([one] if rng.below(8) else [one, f"{rng.pick(RANKS)} {rng.pick(SURNAMES)}"], separators=(",", ":"))


def write(directory, tables=None, seed=7):
    """Write the five files (gzip, tab separated, with the IMDb header line). Returns the directory."""
    tables = tables or generate(seed)
    os.makedirs(directory, exist_ok=True)
    for name in FILES:
        with gzip.GzipFile(os.path.join(directory, name + ".tsv.gz"), "wb", mtime=0) as f:
            f.write(("\t".join(HEADERS[name]) + "\n" + "".join("\t".join(r) + "\n" for r in tables[name])).encode("utf-8"))
    return directory


def main(argv=None):
    directory = (argv or sys.argv[1:] or ["imdb-fixture"])[0]
    tables = generate()
    write(directory, tables)
    print(f"wrote {len(FILES)} files to {directory}: " + ", ".join(f"{n} {len(tables[n])}" for n in FILES))
    return 0


if __name__ == "__main__":
    sys.exit(main())
