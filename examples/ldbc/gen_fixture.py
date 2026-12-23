#!/usr/bin/env python3
"""Generate the small fixture in examples/ldbc/fixture: made-up data with the shape of LDBC's SNB Interactive v1
CsvCompositeMergeForeign output (same files, headers, `|` separators, epoch-millisecond dates), for the e2e suite and
offline tests. It is NOT LDBC data and not LDBC's generator: names, tags and places are invented, the sizes are tiny, and
no query result on it says anything about LDBC's. It is seeded, so the same command always writes the same files.

    python3 examples/ldbc/gen_fixture.py [--out examples/ldbc/fixture]

Python 3 standard library only.
"""
import argparse, csv, os, random

HERE = os.path.dirname(os.path.abspath(__file__))
SEED = 20261222
FIRST = ["Ada", "Bo", "Chen", "Dara", "Eli", "Fay", "Gus", "Hana", "Ivo", "Jun", "Kai", "Lea"]
LAST = ["Stone", "Reyes", "Okafor", "Novak", "Lind", "Mori", "Haddad", "Quinn"]
BROWSERS = ["Firefox", "Chrome", "Safari"]
GENDERS = ["female", "male"]
MS_2010 = 1262304000000
DAY = 86400000

PLACES = [  # id, name, type, isPartOf
    (0, "Atlantis", "continent", ""), (1, "Boreal", "continent", ""),
    (10, "Avalon", "country", 0), (11, "Brigadoon", "country", 0), (12, "Camelot", "country", 1), (13, "Dorne", "country", 1),
    (100, "Avalon City", "city", 10), (101, "Port Avalon", "city", 10), (102, "Brig Town", "city", 11),
    (103, "Camel Hill", "city", 12), (104, "Camel Bay", "city", 12), (105, "Dorne Keep", "city", 13),
]
TAGCLASSES = [  # id, name, isSubclassOf
    (200, "Thing", ""), (201, "Person", 200), (202, "Artist", 201), (203, "MusicalArtist", 202), (204, "Writer", 202),
    (205, "Place", 200), (206, "Work", 200),
]
TAGS = [(i, n, c) for i, (n, c) in enumerate([
    ("Aria_Moon", 203), ("Boris_Vale", 203), ("Cleo_Fenn", 204), ("Dov_Lark", 204), ("Edda_Rook", 202),
    ("Fjord_Fields", 205), ("Glass_Harbour", 205), ("Hollow_Song", 206), ("Iron_Tale", 206), ("Jade_Road", 206),
    ("Kestrel_Hill", 205), ("Lumen_Suite", 206)])]
COMPANIES = [(300, "Aero_Lines", 10), (301, "Brig_Works", 11), (302, "Camel_Co", 12), (303, "Dorne_Mills", 13)]
UNIVERSITIES = [(400, "Avalon_University", 100), (401, "Camel_College", 103), (402, "Brig_Institute", 102)]


def write(out, rel, header, rows):
    path = os.path.join(out, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f, delimiter="|", lineterminator="\n")
        w.writerow(header)
        w.writerows(rows)


def generate(out):
    rnd = random.Random(SEED)
    n_persons, n_forums = 60, 12
    persons = [1000 + 7 * i for i in range(n_persons)]
    cities = [p[0] for p in PLACES if p[2] == "city"]
    countries = [p[0] for p in PLACES if p[2] == "country"]

    write(out, "static/place_0_0.csv", ["id", "name", "url", "type", "isPartOf"],
          [(i, n, f"http://example.invalid/{n}", t, p) for i, n, t, p in PLACES])
    write(out, "static/tagclass_0_0.csv", ["id", "name", "url", "isSubclassOf"],
          [(i, n, f"http://example.invalid/{n}", p) for i, n, p in TAGCLASSES])
    write(out, "static/tag_0_0.csv", ["id", "name", "url", "hasType"],
          [(i, n, f"http://example.invalid/{n}", c) for i, n, c in TAGS])
    write(out, "static/organisation_0_0.csv", ["id", "type", "name", "url", "place"],
          [(i, "company", n, f"http://example.invalid/{n}", p) for i, n, p in COMPANIES] +
          [(i, "university", n, f"http://example.invalid/{n}", p) for i, n, p in UNIVERSITIES])

    rows = []
    for i, pid in enumerate(persons):
        first, last = FIRST[i % len(FIRST)], rnd.choice(LAST)
        rows.append((pid, first, last, rnd.choice(GENDERS), MS_2010 - rnd.randrange(8000, 20000) * DAY,
                     MS_2010 + rnd.randrange(0, 200) * DAY, f"10.0.{i}.{rnd.randrange(1, 255)}", rnd.choice(BROWSERS),
                     rnd.choice(cities), ";".join(rnd.sample(["en", "he", "fr", "uz"], rnd.randrange(1, 3))),
                     ";".join(f"{first}{pid}@{d}.invalid" for d in rnd.sample(["a", "b", "c"], rnd.randrange(1, 3)))))
    write(out, "dynamic/person_0_0.csv", ["id", "firstName", "lastName", "gender", "birthday", "creationDate",
                                          "locationIP", "browserUsed", "place", "language", "email"], rows)
    created = {r[0]: r[5] for r in rows}

    knows = set()
    while len(knows) < 150:  # each friendship once, as datagen writes it
        a, b = rnd.sample(persons, 2)
        knows.add((a, b) if a < b else (b, a))
    write(out, "dynamic/person_knows_person_0_0.csv", ["Person.id", "Person.id", "creationDate"],
          [(a, b, max(created[a], created[b]) + rnd.randrange(1, 100) * DAY) for a, b in sorted(knows)])

    forums = [2 * i for i in range(n_forums)]
    mods = {f: rnd.choice(persons) for f in forums}
    write(out, "dynamic/forum_0_0.csv", ["id", "title", "creationDate", "moderator"],
          [(f, f"Wall of forum {f}", created[mods[f]] + DAY, mods[f]) for f in forums])
    members = {f: sorted(set(rnd.sample(persons, rnd.randrange(5, 25))) | {mods[f]}) for f in forums}
    write(out, "dynamic/forum_hasMember_person_0_0.csv", ["Forum.id", "Person.id", "joinDate"],
          [(f, p, created[p] + 2 * DAY) for f in forums for p in members[f]])
    write(out, "dynamic/forum_hasTag_tag_0_0.csv", ["Forum.id", "Tag.id"],
          [(f, t) for f in forums for t in rnd.sample([t[0] for t in TAGS], 2)])

    posts, post_rows, post_tags = [], [], []
    for i in range(160):
        pid, forum = 618475290624 + 3 * i, rnd.choice(forums)
        creator = rnd.choice(members[forum])
        when = created[creator] + rnd.randrange(3, 400) * DAY
        image = i % 5 == 0
        content = "" if image else f"About {rnd.choice(TAGS)[1]}, a post made up for the fixture ({i})"
        post_rows.append((pid, f"photo{i}.jpg" if image else "", when, f"10.1.0.{i % 250}", rnd.choice(BROWSERS),
                          "" if image else "en", content, len(content), creator, forum, rnd.choice(countries)))
        posts.append((pid, creator, when))
        post_tags += [(pid, t) for t in rnd.sample([t[0] for t in TAGS], rnd.randrange(0, 3))]
    write(out, "dynamic/post_0_0.csv", ["id", "imageFile", "creationDate", "locationIP", "browserUsed", "language",
                                        "content", "length", "creator", "Forum.id", "place"], post_rows)
    write(out, "dynamic/post_hasTag_tag_0_0.csv", ["Post.id", "Tag.id"], post_tags)

    comments, comment_rows, comment_tags = [], [], []
    for i in range(240):
        cid, creator = 618475290625 + 3 * i + 1000000, rnd.choice(persons)
        if comments and rnd.random() < 0.4:
            parent = rnd.choice(comments)
            reply_post, reply_comment, base = "", parent[0], parent[2]
        else:
            parent = rnd.choice(posts)
            reply_post, reply_comment, base = parent[0], "", parent[2]
        when = base + rnd.randrange(1, 20) * DAY
        content = rnd.choice(["yes", "no", "thanks", "I agree", "fixture reply"])
        comment_rows.append((cid, when, f"10.2.0.{i % 250}", rnd.choice(BROWSERS), content, len(content), creator,
                             rnd.choice(countries), reply_post, reply_comment))
        comments.append((cid, creator, when))
        comment_tags += [(cid, t) for t in rnd.sample([t[0] for t in TAGS], rnd.randrange(0, 2))]
    write(out, "dynamic/comment_0_0.csv", ["id", "creationDate", "locationIP", "browserUsed", "content", "length",
                                           "creator", "place", "replyOfPost", "replyOfComment"], comment_rows)
    write(out, "dynamic/comment_hasTag_tag_0_0.csv", ["Comment.id", "Tag.id"], comment_tags)

    likes_p = {(p, m[0]) for m in rnd.sample(posts, 90) for p in rnd.sample(persons, 2)}
    likes_c = {(p, m[0]) for m in rnd.sample(comments, 80) for p in rnd.sample(persons, 1)}
    write(out, "dynamic/person_likes_post_0_0.csv", ["Person.id", "Post.id", "creationDate"],
          [(p, m, MS_2010 + 500 * DAY) for p, m in sorted(likes_p)])
    write(out, "dynamic/person_likes_comment_0_0.csv", ["Person.id", "Comment.id", "creationDate"],
          [(p, m, MS_2010 + 510 * DAY) for p, m in sorted(likes_c)])
    write(out, "dynamic/person_hasInterest_tag_0_0.csv", ["Person.id", "Tag.id"],
          sorted({(p, t) for p in persons for t in rnd.sample([t[0] for t in TAGS], 2)}))
    write(out, "dynamic/person_studyAt_organisation_0_0.csv", ["Person.id", "Organisation.id", "classYear"],
          [(p, rnd.choice(UNIVERSITIES)[0], rnd.randrange(2000, 2012)) for p in persons if rnd.random() < 0.5])
    write(out, "dynamic/person_workAt_organisation_0_0.csv", ["Person.id", "Organisation.id", "workFrom"],
          [(p, c[0], rnd.randrange(2000, 2014)) for p in persons for c in rnd.sample(COMPANIES, rnd.randrange(0, 3))])


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--out", default=os.path.join(HERE, "fixture"))
    a = p.parse_args(argv)
    generate(a.out)
    print(f"wrote the fixture to {a.out}")


if __name__ == "__main__":
    main()
