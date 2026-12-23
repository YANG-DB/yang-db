#!/usr/bin/env python3
"""The LDBC Social Network Benchmark data layout and its mapping onto the LdbcSnb ontology (showcase S4).

Reads the CSV files of LDBC's SNB Interactive v1 data sets in the layout `CsvCompositeMergeForeign` with
`LongDateFormatter` (what the official pre-generated SF0.1 and SF1 archives hold; see README.md):

    <root>/static/{place,organisation,tag,tagclass}_0_0.csv
    <root>/dynamic/{person,forum,post,comment}_0_0.csv and the relationship files person_knows_person_0_0.csv, ...

Files are `|`-separated with a header row; foreign keys that are a single value (a post's creator, a comment's reply
target) are columns of the entity file ("merged foreign keys"); multi-valued attributes of a person (languages, emails)
are one cell joined with `;`; dates are epoch milliseconds. One file per entity or relationship kind is read
(`_0_0` is the one partition datagen writes at these scale factors).

ENTITIES and EDGES below are the single description of the mapping: the loader (load_ldbc.py) writes them to YANG-DB's
CSV format, the e2e check and the example page compute their expected answers from the same rows, and
`ontology()` builds LdbcSnb.json from them (test_ldbc.py checks the committed file is equal).

Python 3 standard library only.
"""
import csv, glob, gzip, os

ONTOLOGY_NAME = "LdbcSnb"

# ontology property -> type. creationDate, birthday and joinDate stay epoch milliseconds in a `long`: LDBC's own queries
# compare them as numbers, and a long needs no date format.
PROP_TYPES = {
    "firstName": "string", "lastName": "string", "gender": "string", "birthday": "long", "creationDate": "long",
    "locationIP": "string", "browserUsed": "string", "speaks": "string", "emails": "string",
    "title": "text", "imageFile": "string", "language": "string", "content": "text", "length": "int",
    "name": "string", "joinDate": "long", "classYear": "int", "workFrom": "int",
}

# type -> (file, row filter, {ontology property: column})
ENTITIES = {
    "Person": ("dynamic/person_0_0.csv", None,
               {"firstName": "firstName", "lastName": "lastName", "gender": "gender", "birthday": "birthday",
                "creationDate": "creationDate", "locationIP": "locationIP", "browserUsed": "browserUsed",
                "speaks": "language", "emails": "email"}),
    "Forum": ("dynamic/forum_0_0.csv", None, {"title": "title", "creationDate": "creationDate"}),
    "Post": ("dynamic/post_0_0.csv", None,
             {"imageFile": "imageFile", "creationDate": "creationDate", "locationIP": "locationIP",
              "browserUsed": "browserUsed", "language": "language", "content": "content", "length": "length"}),
    "Comment": ("dynamic/comment_0_0.csv", None,
                {"creationDate": "creationDate", "locationIP": "locationIP", "browserUsed": "browserUsed",
                 "content": "content", "length": "length"}),
    "Tag": ("static/tag_0_0.csv", None, {"name": "name"}),
    "TagClass": ("static/tagclass_0_0.csv", None, {"name": "name"}),
    "City": ("static/place_0_0.csv", ("type", "city"), {"name": "name"}),
    "Country": ("static/place_0_0.csv", ("type", "country"), {"name": "name"}),
    "Continent": ("static/place_0_0.csv", ("type", "continent"), {"name": "name"}),
    "Company": ("static/organisation_0_0.csv", ("type", "company"), {"name": "name"}),
    "University": ("static/organisation_0_0.csv", ("type", "university"), {"name": "name"}),
}

# (label, file, row filter, type of A, column of A, type of B, column of B, {property: column}); B is skipped when empty.
# A column that two files repeat ("Person.id" twice in person_knows_person) is named col#2 the second time.
EDGES = [
    ("KNOWS", "dynamic/person_knows_person_0_0.csv", None, "Person", "Person.id", "Person", "Person.id#2",
     {"creationDate": "creationDate"}),
    ("HAS_CREATOR", "dynamic/post_0_0.csv", None, "Post", "id", "Person", "creator", {}),
    ("HAS_CREATOR", "dynamic/comment_0_0.csv", None, "Comment", "id", "Person", "creator", {}),
    ("REPLY_OF", "dynamic/comment_0_0.csv", None, "Comment", "id", "Post", "replyOfPost", {}),
    ("REPLY_OF", "dynamic/comment_0_0.csv", None, "Comment", "id", "Comment", "replyOfComment", {}),
    ("CONTAINER_OF", "dynamic/post_0_0.csv", None, "Forum", "Forum.id", "Post", "id", {}),
    ("HAS_MODERATOR", "dynamic/forum_0_0.csv", None, "Forum", "id", "Person", "moderator", {}),
    ("HAS_MEMBER", "dynamic/forum_hasMember_person_0_0.csv", None, "Forum", "Forum.id", "Person", "Person.id",
     {"joinDate": "joinDate"}),
    ("LIKES", "dynamic/person_likes_post_0_0.csv", None, "Person", "Person.id", "Post", "Post.id",
     {"creationDate": "creationDate"}),
    ("LIKES", "dynamic/person_likes_comment_0_0.csv", None, "Person", "Person.id", "Comment", "Comment.id",
     {"creationDate": "creationDate"}),
    ("HAS_TAG", "dynamic/post_hasTag_tag_0_0.csv", None, "Post", "Post.id", "Tag", "Tag.id", {}),
    ("HAS_TAG", "dynamic/comment_hasTag_tag_0_0.csv", None, "Comment", "Comment.id", "Tag", "Tag.id", {}),
    ("HAS_TAG", "dynamic/forum_hasTag_tag_0_0.csv", None, "Forum", "Forum.id", "Tag", "Tag.id", {}),
    ("HAS_INTEREST", "dynamic/person_hasInterest_tag_0_0.csv", None, "Person", "Person.id", "Tag", "Tag.id", {}),
    ("IS_LOCATED_IN", "dynamic/person_0_0.csv", None, "Person", "id", "City", "place", {}),
    ("IS_LOCATED_IN", "dynamic/post_0_0.csv", None, "Post", "id", "Country", "place", {}),
    ("IS_LOCATED_IN", "dynamic/comment_0_0.csv", None, "Comment", "id", "Country", "place", {}),
    ("IS_LOCATED_IN", "static/organisation_0_0.csv", ("type", "company"), "Company", "id", "Country", "place", {}),
    ("IS_LOCATED_IN", "static/organisation_0_0.csv", ("type", "university"), "University", "id", "City", "place", {}),
    ("STUDY_AT", "dynamic/person_studyAt_organisation_0_0.csv", None, "Person", "Person.id", "University",
     "Organisation.id", {"classYear": "classYear"}),
    ("WORK_AT", "dynamic/person_workAt_organisation_0_0.csv", None, "Person", "Person.id", "Company",
     "Organisation.id", {"workFrom": "workFrom"}),
    ("IS_PART_OF", "static/place_0_0.csv", ("type", "city"), "City", "id", "Country", "isPartOf", {}),
    ("IS_PART_OF", "static/place_0_0.csv", ("type", "country"), "Country", "id", "Continent", "isPartOf", {}),
    ("HAS_TYPE", "static/tag_0_0.csv", None, "Tag", "id", "TagClass", "hasType", {}),
    ("IS_SUBCLASS_OF", "static/tagclass_0_0.csv", None, "TagClass", "id", "TagClass", "isSubclassOf", {}),
]


def find_root(path):
    """The directory holding static/ and dynamic/: path itself, or the one folder below it (the archive's)."""
    for candidate in [path] + sorted(glob.glob(os.path.join(path, "*"))):
        if os.path.isdir(os.path.join(candidate, "dynamic")) and os.path.isdir(os.path.join(candidate, "static")):
            return candidate
    raise FileNotFoundError(f"no static/ and dynamic/ folders in {path} (the folder of an LDBC SNB CSV data set)")


def _open(path):
    if os.path.exists(path):
        return open(path, newline="", encoding="utf-8")
    return gzip.open(path + ".gz", "rt", newline="", encoding="utf-8")


def iter_table(root, rel):
    """Rows of one LDBC CSV file as dicts by header name (a repeated name gets #2, #3 ...)."""
    with _open(os.path.join(root, rel)) as f:
        reader = csv.reader(f, delimiter="|", quoting=csv.QUOTE_NONE)
        header, seen = next(reader), {}
        names = []
        for h in header:
            seen[h] = seen.get(h, 0) + 1
            names.append(h if seen[h] == 1 else f"{h}#{seen[h]}")
        for row in reader:
            if row:
                yield dict(zip(names, row))


def iter_entities(root, etype):
    """(id, {property: value}) of every entity of a type."""
    rel, flt, props = ENTITIES[etype]
    for row in iter_table(root, rel):
        if flt and row.get(flt[0]) != flt[1]:
            continue
        yield row["id"], {p: row[c] for p, c in props.items()}


def iter_edges(root, spec):
    """(id, a id, b id, {property: value}) of every relationship of one EDGES entry; the id names both ends and
    their types, so two entity types that share an id number can't collide."""
    label, rel, flt, a_type, a_col, b_type, b_col, props = spec
    for row in iter_table(root, rel):
        if flt and row.get(flt[0]) != flt[1]:
            continue
        a, b = row[a_col], row[b_col]
        if a == "" or b == "":
            continue
        yield f"{a_type}{a}_{b_type}{b}", a, b, {p: row[c] for p, c in props.items()}


def load_all(root):
    """Everything in memory, for the fixture and for SF0.1 (about a million rows): ({type: {id: props}},
    {label: [(a type, a, b type, b, props)]})."""
    entities = {t: dict(iter_entities(root, t)) for t in ENTITIES}
    edges = {}
    for spec in EDGES:
        edges.setdefault(spec[0], []).extend((spec[3], a, spec[5], b, p) for _, a, b, p in iter_edges(root, spec))
    return entities, edges


def ontology():
    """The LdbcSnb ontology, built from ENTITIES and EDGES (the committed LdbcSnb.json is this)."""
    pairs, props = {}, {}
    for label, _, _, a_type, _, b_type, _, eprops in EDGES:
        pairs.setdefault(label, [])
        if {"eTypeA": a_type, "eTypeB": b_type} not in pairs[label]:
            pairs[label].append({"eTypeA": a_type, "eTypeB": b_type})
        for p in eprops:
            props.setdefault(label, [])
            if p not in props[label]:
                props[label].append(p)
    pool = [{"pType": "id", "name": "id", "type": "string"}, {"pType": "type", "name": "type", "type": "string"}]
    pool += [{"pType": p, "name": p, "type": t} for p, t in PROP_TYPES.items()]
    return {
        "ont": ONTOLOGY_NAME,
        "entityTypes": [{"eType": t, "name": t, "metadata": ["id", "type"], "properties": list(spec[2])}
                        for t, spec in ENTITIES.items()],
        "relationshipTypes": [{"rType": label, "name": label, "directional": True, "ePairs": ps,
                               "metadata": ["id", "type"], "properties": props.get(label, [])}
                              for label, ps in pairs.items()],
        "properties": pool,
    }
