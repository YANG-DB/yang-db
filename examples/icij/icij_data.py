#!/usr/bin/env python3
"""Generated stand-in for the ICIJ Offshore Leaks database (showcase S6): the data generator.

THIS IS NOT ICIJ DATA. The repository does not carry the Offshore Leaks database: it names real people and
companies, and its licence (ODbL for the database, CC BY-SA for its contents) asks for attribution and share-alike
(see README.md). This file generates a small, clearly fictional graph in the same shape (same node and relationship
kinds as the ICIJ bulk CSV files), with planted structures whose ids say what they are, so every query's right
answer can be computed exactly from the generated rows (icij_queries.py). The same seed gives the same rows on
every machine and Python 3 version. load_icij.py --from-icij DIR loads the real downloaded files in the same shape.

    Officer, Intermediary, Other   (Officer|Intermediary)-[OfficerOf]->(Entity|Other)
    Entity                         (Intermediary)-[IntermediaryOf]->(Entity)
    Address                        (Officer|Entity|Intermediary|Other)-[RegisteredAddress]->(Address)
                                   (Other|Officer|Intermediary)-[ConnectedTo]->(Entity)
                                   (Officer)-[SameNameAs]->(Officer),  (Entity)-[SameCompanyAs]->(Entity)

The planted structures (PLANTED says where each one is):
  - a person behind companies in three jurisdictions (O-ALDER), one of them (E-ORION) with copies of itself
    elsewhere (a chain of SameCompanyAs links of four, with a branch and a triangle), and an intermediary
    (I-HARBOUR) that serves several of her companies;
  - four officers whose names are spelled like hers: some within one edit of "voss", some two away, for the fuzzy
    name start;
  - a chain of officer records that look like one person (SameNameAs, three links);
  - a registered-agent address (AD-MASS) that thirty companies share;
  - six officers who each sit behind a company in the British Virgin Islands and one in Panama;
  - a nominee company (E-HUB) with 150 same-company links, the high-degree start the traversal budgets are for.

Python 3 standard library only.
"""
import random

SEED = 20261223
JURISDICTIONS = [("BVI", "British Virgin Islands"), ("PAN", "Panama"), ("SAM", "Samoa"), ("BAH", "Bahamas"),
                 ("CYM", "Cayman Islands")]
SOURCES = ["Generated A", "Generated B"]   # stand-ins for the leak a record comes from (the ICIJ sourceID column)

PLANTED = {
    "officer": "O-ALDER",
    "orion": "E-ORION",
    "orion_chain": ["E-ORION", "E-ORION-2", "E-ORION-3", "E-ORION-4"],
    "orion_branch": "E-ORION-3B",
    "orion_tri": ["E-ORION-2", "E-ORION-2B"],
    "intermediary": "I-HARBOUR",
    "same_name": ["O-ALDER", "O-ALDER-2", "O-ALDER-3", "O-ALDER-4"],
    "same_name_branch": "O-ALDER-2B",
    "mass_address": "AD-MASS",
    "fuzzy_term": "voss",
    "cross": [f"O-CROSS-{i}" for i in range(1, 7)],
    "hub": "E-HUB",
}

FIRST = ["Aino", "Bruno", "Celia", "Dario", "Edda", "Falk", "Greta", "Hugo", "Ines", "Joris", "Kaya", "Lucan", "Maren",
         "Nilo", "Olwen", "Piet", "Runa", "Soren", "Talia", "Ulf", "Vesna", "Wilde", "Xenia", "Yorick", "Zora"]
LAST = ["Aldous", "Brandt", "Castell", "Dunmore", "Ekberg", "Farrow", "Gundry", "Halloran", "Imhof", "Jarvis",
        "Kestrel", "Lindqvist", "Marlowe", "Nakamura", "Ostrander", "Pelham", "Quist", "Rasmussen", "Sandoval",
        "Thackeray", "Underhill", "Valmont", "Whitlock", "Yarrow", "Zeller"]
ADJ = ["Amber", "Blue", "Cedar", "Delta", "Eastern", "Fjord", "Golden", "Harbour", "Iron", "Juniper", "Kestrel",
       "Lunar", "Mistral", "Northern", "Opal", "Pacific", "Quartz", "River", "Sterling", "Tidal"]
NOUN = ["Holdings", "Ventures", "Trading", "Capital", "Resources", "Partners", "Estates", "Logistics", "Shipping"]
SUFFIX = ["Ltd.", "Inc.", "S.A.", "Corp."]
TYPES = ["Standard International Company", "Business Company", "Limited Company", "Foundation"]
STATUSES = ["Active", "Active", "Active", "Struck off", "Defaulted"]
LINKS = ["director of", "shareholder of", "beneficiary of", "secretary of", "nominee director of"]
STREETS = ["Harbour Row", "Palm Walk", "Customs Quay", "Trade Wind Road", "Frigate Street", "Coral Lane"]

EDGE = ["id", "entityA.id", "entityA.type", "entityB.id", "entityB.type"]
COLUMNS = {
    "Officer": ("vertex", ["id", "name", "countries", "countryCodes", "sourceId"]),
    "Entity": ("vertex", ["id", "name", "jurisdiction", "jurisdictionDescription", "companyType", "status",
                          "incorporationDate", "countryCodes", "sourceId"]),
    "Intermediary": ("vertex", ["id", "name", "status", "countryCodes", "sourceId"]),
    "Address": ("vertex", ["id", "address", "countryCodes", "sourceId"]),
    "Other": ("vertex", ["id", "name", "otherType", "jurisdiction", "countryCodes", "sourceId"]),
    "OfficerOf": ("edge", EDGE + ["link", "status", "startDate", "endDate", "sourceId"]),
    "IntermediaryOf": ("edge", EDGE + ["link", "status", "sourceId"]),
    "RegisteredAddress": ("edge", EDGE + ["link", "sourceId"]),
    "ConnectedTo": ("edge", EDGE + ["link", "sourceId"]),
    "SameNameAs": ("edge", EDGE + ["link", "sourceId"]),
    "SameCompanyAs": ("edge", EDGE + ["link", "sourceId"]),
}
ROW_ID = {"OfficerOf": "OO", "IntermediaryOf": "IO", "RegisteredAddress": "RA", "ConnectedTo": "CT",
          "SameNameAs": "SN", "SameCompanyAs": "SC"}
CODES = {"BVI": ("VGB", "British Virgin Islands"), "PAN": ("PAN", "Panama"), "SAM": ("WSM", "Samoa"),
         "BAH": ("BHS", "Bahamas"), "CYM": ("CYM", "Cayman Islands")}


class _Builder:
    def __init__(self, seed):
        self.rnd = random.Random(seed)
        self.rows = {label: [] for label in COLUMNS}
        self.seq = {label: 0 for label in ROW_ID}

    def date(self):
        return f"{self.rnd.randrange(1995, 2016)}-{self.rnd.randrange(1, 13):02d}-{self.rnd.randrange(1, 29):02d}"

    def source(self):
        return self.rnd.choice(SOURCES)

    def person_name(self):
        return f"{self.rnd.choice(FIRST)} {self.rnd.choice(LAST)}"

    def officer(self, oid, name=None, jurisdiction=None):
        j = jurisdiction or self.rnd.choice(JURISDICTIONS)[0]
        self.rows["Officer"].append([oid, name or self.person_name(), CODES[j][1], CODES[j][0], self.source()])

    def entity(self, eid, name=None, jurisdiction=None, source=None):
        j = jurisdiction or self.rnd.choice(JURISDICTIONS)[0]
        name = name or f"{self.rnd.choice(ADJ)} {self.rnd.choice(NOUN)} {self.rnd.choice(SUFFIX)}"
        # a tenth of the incorporation dates are unknown, as in the real files
        incorporated = "" if self.rnd.random() < 0.1 else self.date()
        self.rows["Entity"].append([eid, name, j, dict(JURISDICTIONS)[j], self.rnd.choice(TYPES),
                                    self.rnd.choice(STATUSES), incorporated, CODES[j][0], source or self.source()])

    def intermediary(self, iid, name=None):
        j = self.rnd.choice(JURISDICTIONS)[0]
        self.rows["Intermediary"].append([iid, name or f"{self.rnd.choice(LAST)} & {self.rnd.choice(LAST)} Trustees",
                                          "Active", CODES[j][0], self.source()])

    def address(self, aid, text=None):
        j = self.rnd.choice(JURISDICTIONS)[0]
        text = text or f"{self.rnd.randrange(1, 400)} {self.rnd.choice(STREETS)}, {CODES[j][1]}"
        self.rows["Address"].append([aid, text, CODES[j][0], self.source()])

    def other(self, oid):
        j = self.rnd.choice(JURISDICTIONS)[0]
        self.rows["Other"].append([oid, f"{self.rnd.choice(ADJ)} Family Trust", "Trust", j, CODES[j][0], self.source()])

    def edge(self, label, a, atype, b, btype, link=None, source=None):
        self.seq[label] += 1
        rid = f"{ROW_ID[label]}{self.seq[label]:05d}"
        head = [rid, a, atype, b, btype]
        src = source or self.source()
        if label == "OfficerOf":
            start = self.date()
            end = "" if self.rnd.random() < 0.7 else self.date()
            tail = [link or self.rnd.choice(LINKS), "Active" if not end else "Ended", start, end, src]
        elif label == "IntermediaryOf":
            tail = [link or "intermediary of", "Active", src]
        elif label == "SameNameAs":
            tail = [link or "same name as", src]
        elif label == "SameCompanyAs":
            tail = [link or "same company as", src]
        elif label == "RegisteredAddress":
            tail = [link or "registered address", src]
        else:
            tail = [link or "connected to", src]
        self.rows[label].append(head + tail)


def generate(seed=SEED, entities=380, officers=330, intermediaries=24, addresses=110, others=12):
    """{label: (kind, header, rows)} in load order: vertices first, then edges (the loader needs both ends stored)."""
    b = _Builder(seed)
    rnd = b.rnd
    ent_ids = [f"E{i:04d}" for i in range(1, entities + 1)]
    off_ids = [f"O{i:04d}" for i in range(1, officers + 1)]
    int_ids = [f"I{i:03d}" for i in range(1, intermediaries + 1)]
    adr_ids = [f"AD{i:04d}" for i in range(1, addresses + 1)]
    oth_ids = [f"OT{i:03d}" for i in range(1, others + 1)]

    # --- the background: companies, people, agents, addresses; each company has an officer, an address, often an agent
    for e in ent_ids:
        b.entity(e)
    for o in off_ids:
        b.officer(o)
    for i in int_ids:
        b.intermediary(i)
    for a in adr_ids:
        b.address(a)
    for o in oth_ids:
        b.other(o)
    for e in ent_ids:
        for o in rnd.sample(off_ids, 1 + (rnd.random() < 0.35)):
            b.edge("OfficerOf", o, "Officer", e, "Entity")
        b.edge("RegisteredAddress", e, "Entity", rnd.choice(adr_ids), "Address")
        if rnd.random() < 0.7:
            b.edge("IntermediaryOf", rnd.choice(int_ids), "Intermediary", e, "Entity")
    for o in off_ids[:60]:
        b.edge("RegisteredAddress", o, "Officer", rnd.choice(adr_ids), "Address")
    for o in oth_ids:
        b.edge("ConnectedTo", o, "Other", rnd.choice(ent_ids), "Entity")
        b.edge("OfficerOf", rnd.choice(off_ids), "Officer", o, "Other")
    for i in rnd.sample(int_ids, 8):
        b.edge("RegisteredAddress", i, "Intermediary", rnd.choice(adr_ids), "Address")
    for _ in range(14):  # background same-name and same-company links, in pairs only (no long chains)
        x, y = rnd.sample(off_ids, 2)
        b.edge("SameNameAs", x, "Officer", y, "Officer")
    pool = rnd.sample(ent_ids, 28)
    for x, y in zip(pool[::2], pool[1::2]):
        b.edge("SameCompanyAs", x, "Entity", y, "Entity")

    # --- one person behind companies in three jurisdictions, and the copies of one of them
    b.officer(PLANTED["officer"], "Alder Voss", "BVI")
    for eid, j in [("E-ORION", "BVI"), ("E-NIMBUS", "PAN"), ("E-TERN", "SAM")]:
        b.entity(eid, {"E-ORION": "Orion Maritime Holdings Ltd.", "E-NIMBUS": "Nimbus Trading S.A.",
                       "E-TERN": "Tern Capital Inc."}[eid], j)
        b.edge("OfficerOf", PLANTED["officer"], "Officer", eid, "Entity", "director of")
    b.intermediary(PLANTED["intermediary"], "Harbour Lane Trustees")
    for eid in ["E-ORION", "E-NIMBUS"] + rnd.sample(ent_ids, 22):
        b.edge("IntermediaryOf", PLANTED["intermediary"], "Intermediary", eid, "Entity")
    # a co-officer for two of her companies, and a second one for one of them
    b.officer("O-CO-1", "Brisa Castell", "PAN")
    b.officer("O-CO-2", "Dario Lindqvist", "SAM")
    for eid in ["E-ORION", "E-NIMBUS"]:
        b.edge("OfficerOf", "O-CO-1", "Officer", eid, "Entity", "shareholder of")
    b.edge("OfficerOf", "O-CO-2", "Officer", "E-TERN", "Entity", "secretary of")
    # copies of Orion elsewhere: a chain of four (PAN, SAM, BAH), a branch off the third, a triangle at the second
    for eid, name, j in [("E-ORION-2", "Orion Maritime Holdings S.A.", "PAN"), ("E-ORION-3", "Orion Maritime Ltd.", "SAM"),
                         ("E-ORION-4", "Orion Maritime Capital Inc.", "BAH"), ("E-ORION-3B", "Orion Shipping Ltd.", "CYM"),
                         ("E-ORION-2B", "Orion Maritime S.A. (2)", "PAN")]:
        b.entity(eid, name, j)
    for x, y, src in [("E-ORION", "E-ORION-2", "Generated A"), ("E-ORION-2", "E-ORION-3", "Generated A"),
                      ("E-ORION-3", "E-ORION-4", "Generated B"), ("E-ORION-3", "E-ORION-3B", "Generated A"),
                      ("E-ORION-2B", "E-ORION-2", "Generated A"), ("E-ORION", "E-ORION-2B", "Generated A")]:
        b.edge("SameCompanyAs", x, "Entity", y, "Entity", source=src)

    # --- names spelled like hers: for search.fuzzy(name, 'voss'), within one edit of a name part (AUTO fuzziness for a
    # four-letter term) or two away
    for oid, name in [("O-VOS-1", "Alda Vos"), ("O-VOS-2", "Mira Vosse"), ("O-BOSS-1", "Karl Boss"),
                      ("O-FOSSE-1", "Anna Fosse"), ("O-VOSSEN-1", "Jan Vossen")]:
        b.officer(oid, name)
        for eid in rnd.sample(ent_ids, 2):
            b.edge("OfficerOf", oid, "Officer", eid, "Entity")

    # --- officer records that may be one person: a chain of three SameNameAs links and a branch off the second
    for oid in PLANTED["same_name"][1:] + [PLANTED["same_name_branch"]]:
        b.officer(oid, "Alder Voss" if oid != "O-ALDER-3" else "A. Voss")
    chain = PLANTED["same_name"]
    for x, y in zip(chain, chain[1:]):
        b.edge("SameNameAs", x, "Officer", y, "Officer")
    b.edge("SameNameAs", "O-ALDER-2", "Officer", PLANTED["same_name_branch"], "Officer")

    # --- a registered-agent address shared by thirty companies (E-ORION among them)
    b.address(PLANTED["mass_address"], "1 Registry Square, British Virgin Islands")
    for eid in ["E-ORION"] + rnd.sample([e for e in ent_ids if e != "E-ORION"], 29):
        b.edge("RegisteredAddress", eid, "Entity", PLANTED["mass_address"], "Address")

    # --- officers who sit behind a company in the BVI and one in Panama
    bvi = [r[0] for r in b.rows["Entity"] if r[2] == "BVI"]
    pan = [r[0] for r in b.rows["Entity"] if r[2] == "PAN"]
    for oid in PLANTED["cross"]:
        b.officer(oid, jurisdiction="BVI")
        b.edge("OfficerOf", oid, "Officer", rnd.choice(bvi), "Entity")
        b.edge("OfficerOf", oid, "Officer", rnd.choice(pan), "Entity")

    # --- a nominee company with 150 same-company links, each neighbour linked to three others of the cluster
    b.entity(PLANTED["hub"], "Nominee Holdings Ltd.", "BVI")
    cluster = [f"E-HUB-{i:03d}" for i in range(1, 151)]
    for eid in cluster:
        b.entity(eid, jurisdiction=rnd.choice(JURISDICTIONS)[0])
        b.edge("SameCompanyAs", PLANTED["hub"], "Entity", eid, "Entity")
    for eid in cluster:
        for other in rnd.sample([c for c in cluster if c != eid], 3):
            b.edge("SameCompanyAs", eid, "Entity", other, "Entity")

    return {label: (kind, header, b.rows[label]) for label, (kind, header) in COLUMNS.items()}


def as_dicts(data, label):
    """the rows of one label as {column: value}"""
    _, header, rows = data[label]
    return [dict(zip(header, r)) for r in rows]
