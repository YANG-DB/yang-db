#!/usr/bin/env python3
"""Synthetic bank transfers with planted fraud (showcase S5): the data generator.

The data is generated, not downloaded: a seeded random background (customers, companies, their accounts, devices,
addresses, loans and ordinary transfers) plus a few planted fraud shapes whose ids are fixed, so a query's right
answer can be computed exactly from the generated rows (fraud_queries.py). The same seed gives the same rows on every
machine and Python 3 version (random.Random with an integer seed, no hash-ordered sets in the output).

    Customer, Company       (Customer|Company)-[Holds]->(Account)
    Account                 (Account)-[Transfer {amount, ts, day, currency, channel}]->(Account)
    Device                  (Device)-[SignIn {lastSeen, logins}]->(Account)
    Address                 (Customer)-[LivesAt]->(Address)
    Loan                    (Loan)-[DepositTo {amount, day}]->(Account)

The planted shapes (PLANTED below says where each one is):
  - three rings: money that goes round and comes back to the account that sent it (3, 4 and 5 accounts; the 3-ring
    has a shortcut, so two cycles start at its first account; the 4-ring is on one day, the 5-ring spans five days);
  - a layering chain: a loan paid out, then moved through four accounts on the same day to a cash-out account,
    with a split halfway (two chains);
  - smurfing: twelve mule accounts each send just under 10,000 to one collector, which passes it to the cash-out;
  - a device farm: one phone signs in to all twelve mule accounts, held by twelve different customers, five of whom
    give the same drop address;
  - a fan-out: one account pays fifteen others on one day;
  - a payment hub: a company account with hundreds of transfers, the high-degree node the traversal budgets are for.

Python 3 standard library only.
"""
import random

SEED = 20261222
DAYS = [f"2026-03-{d:02d}" for d in range(1, 31)]
RING_DAY, LAYER_DAY, FANIN_DAY, FANOUT_DAY = "2026-03-14", "2026-03-09", "2026-03-18", "2026-03-11"

# the planted shapes' fixed ids (the queries and the page name them)
PLANTED = {
    "ring3": ["A-R3-1", "A-R3-2", "A-R3-3"],
    "ring4": ["A-R4-1", "A-R4-2", "A-R4-3", "A-R4-4"],
    "ring5": ["A-R5-1", "A-R5-2", "A-R5-3", "A-R5-4", "A-R5-5"],
    "layer": ["A-LAY-0", "A-LAY-1", "A-LAY-2", "A-LAY-3", "A-LAY-2B"],
    "loan": "L-LAYER",
    "cashout": "A-CASHOUT",
    "collector": "A-COLLECT",
    "mules": [f"A-MULE-{i:02d}" for i in range(1, 13)],
    "mule_owners": [f"C-MULE-{i:02d}" for i in range(1, 13)],
    "farm": "D-FARM",
    "drop": "AD-DROP",
    "distributor": "A-DIST",
    "hub": "A-HUB",
}

FIRST = ["Ada", "Ben", "Chen", "Dana", "Eli", "Fatima", "Gil", "Hana", "Ivan", "Jade", "Kofi", "Lena", "Mira",
         "Noam", "Omar", "Pia", "Quinn", "Rosa", "Sami", "Tal", "Uma", "Vera", "Wes", "Yara", "Zoe"]
LAST = ["Abara", "Berg", "Costa", "Dahan", "Evans", "Fischer", "Garcia", "Haddad", "Ito", "Jensen", "Kowalski",
        "Levi", "Moreau", "Novak", "Okafor", "Petrov", "Rossi", "Silva", "Tanaka", "Weber"]
CITIES = [("Lisbon", "PT"), ("Porto", "PT"), ("Madrid", "ES"), ("Lyon", "FR"), ("Milan", "IT"), ("Berlin", "DE")]
SECTORS = ["retail", "logistics", "software", "food", "construction", "consulting"]

# the columns of each label, in load order: (kind, header); an edge's first five columns are the loader's own
EDGE = ["id", "entityA.id", "entityA.type", "entityB.id", "entityB.type"]
COLUMNS = {
    "Customer": ("vertex", ["id", "name", "birthYear", "country"]),
    "Company": ("vertex", ["id", "name", "sector", "country"]),
    "Account": ("vertex", ["id", "accountType", "currency", "country", "opened", "status"]),
    "Device": ("vertex", ["id", "kind", "os"]),
    "Address": ("vertex", ["id", "street", "city", "country"]),
    "Loan": ("vertex", ["id", "amount", "purpose", "issued"]),
    "Holds": ("edge", EDGE + ["since"]),
    "Transfer": ("edge", EDGE + ["amount", "ts", "day", "currency", "channel"]),
    "SignIn": ("edge", EDGE + ["lastSeen", "logins"]),
    "LivesAt": ("edge", EDGE),
    "DepositTo": ("edge", EDGE + ["amount", "day"]),
}


class _Builder:
    def __init__(self, seed):
        self.rnd = random.Random(seed)
        self.rows = {label: [] for label in COLUMNS}
        self.n = 0  # transfer counter

    def name(self):
        return f"{self.rnd.choice(FIRST)} {self.rnd.choice(LAST)}"

    def ts(self, day):
        return f"{day}T{self.rnd.randrange(7, 22):02d}:{self.rnd.randrange(60):02d}:{self.rnd.randrange(60):02d}"

    def customer(self, cid):
        city, country = self.rnd.choice(CITIES)
        self.rows["Customer"].append([cid, self.name(), self.rnd.randrange(1950, 2004), country])
        return country

    def account(self, aid, holder, holder_type, kind="personal", country="PT", status="active"):
        opened = f"20{self.rnd.randrange(10, 26):02d}-{self.rnd.randrange(1, 13):02d}-{self.rnd.randrange(1, 29):02d}"
        self.rows["Account"].append([aid, kind, "EUR", country, opened, status])
        self.rows["Holds"].append([f"H-{aid}", holder, holder_type, aid, "Account", opened])

    def device(self, did, kind=None):
        kind = kind or self.rnd.choice(["phone", "phone", "laptop", "tablet"])
        os_name = {"phone": self.rnd.choice(["android", "ios"]), "laptop": self.rnd.choice(["windows", "macos", "linux"]),
                   "tablet": self.rnd.choice(["android", "ios"])}[kind]
        self.rows["Device"].append([did, kind, os_name])

    def sign_in(self, did, aid):
        day = self.rnd.choice(DAYS)
        self.rows["SignIn"].append([f"S-{did}-{aid}", did, "Device", aid, "Account", self.ts(day), self.rnd.randrange(1, 60)])

    def address(self, adid):
        city, country = self.rnd.choice(CITIES)
        self.rows["Address"].append([adid, f"{self.rnd.randrange(1, 200)} {self.rnd.choice(LAST)} Street", city, country])

    def lives_at(self, cid, adid):
        self.rows["LivesAt"].append([f"LA-{cid}", cid, "Customer", adid, "Address"])

    def transfer(self, src, dst, amount, day, channel=None):
        self.n += 1
        channel = channel or self.rnd.choice(["online", "mobile", "branch"])
        self.rows["Transfer"].append([f"T{self.n:05d}", src, "Account", dst, "Account", round(amount, 2), self.ts(day),
                                      day, "EUR", channel])

    def loan(self, lid, aid, amount, day, purpose):
        self.rows["Loan"].append([lid, round(amount, 2), purpose, day])
        self.rows["DepositTo"].append([f"DT-{lid}", lid, "Loan", aid, "Account", round(amount, 2), day])


def generate(seed=SEED, customers=200, companies=20, background_transfers=700, hub_transfers=350):
    """{label: (kind, header, rows)} in load order: vertices first, then edges (the loader needs both ends stored)."""
    b = _Builder(seed)
    rnd = b.rnd
    background = []  # ordinary accounts: the only ones the random transfers touch
    last_address = None

    # --- the background: customers with one or two accounts, a device and an address each; some households share
    for i in range(1, customers + 1):
        cid = f"C{i:04d}"
        country = b.customer(cid)
        for k in range(1 + (rnd.random() < 0.2)):
            aid = f"A{i:04d}" + ("" if k == 0 else "B")
            b.account(aid, cid, "Customer", country=country)
            background.append(aid)
        if last_address and rnd.random() < 0.15:  # a household: the previous address, and the previous device
            b.lives_at(cid, last_address)
            b.sign_in(f"D{i - 1:04d}", f"A{i:04d}")
        else:
            last_address = f"AD{i:04d}"
            b.address(last_address)
            b.lives_at(cid, last_address)
        b.device(f"D{i:04d}")
        b.sign_in(f"D{i:04d}", f"A{i:04d}")
    for i in range(1, companies + 1):
        coid = f"CO{i:03d}"
        city, country = rnd.choice(CITIES)
        b.rows["Company"].append([coid, f"{rnd.choice(LAST)} {rnd.choice(['Ltd', 'SA', 'GmbH', 'Srl'])}",
                                  rnd.choice(SECTORS), country])
        b.account(f"A-CO{i:03d}", coid, "Company", kind="business", country=country)
        background.append(f"A-CO{i:03d}")
    for _ in range(background_transfers):
        src, dst = rnd.sample(background, 2)
        b.transfer(src, dst, rnd.lognormvariate(5.5, 1.1), rnd.choice(DAYS))
    for i in range(1, 16):
        b.loan(f"L{i:03d}", rnd.choice(background), rnd.randrange(5, 60) * 1000, rnd.choice(DAYS),
               rnd.choice(["car", "home", "business", "personal"]))

    # --- the payment hub: a processor's account between many customers and merchants
    b.rows["Company"].append(["CO-HUB", "PayFast Processing SA", "payments", "PT"])
    b.account(PLANTED["hub"], "CO-HUB", "Company", kind="merchant")
    for _ in range(hub_transfers):
        other = rnd.choice(background)
        src, dst = (other, PLANTED["hub"]) if rnd.random() < 0.5 else (PLANTED["hub"], other)
        b.transfer(src, dst, rnd.lognormvariate(4.5, 0.9), rnd.choice(DAYS), channel="card")

    # --- planted fraud. Each planted account is held by its own customer (fraud rings use many identities)
    def planted_account(aid, owner=None, kind="personal"):
        owner = owner or "C-" + aid[2:]
        b.customer(owner)
        b.account(aid, owner, "Customer", kind=kind)
        b.address("AD-" + aid[2:])
        b.lives_at(owner, "AD-" + aid[2:])

    # rings
    r3, r4, r5 = PLANTED["ring3"], PLANTED["ring4"], PLANTED["ring5"]
    for aid in r3 + r4 + r5:
        planted_account(aid)
    for k, (src, dst) in enumerate(zip(r3, r3[1:] + r3[:1])):
        b.transfer(src, dst, 7400 - 90 * k, "2026-03-20")
    b.transfer(r3[0], r3[2], 2100, "2026-03-21")          # the shortcut: a second cycle r3-1 -> r3-3 -> r3-1
    for k, (src, dst) in enumerate(zip(r4, r4[1:] + r4[:1])):
        b.transfer(src, dst, 9800 - 95 * k, RING_DAY)
    for k, (src, dst) in enumerate(zip(r5, r5[1:] + r5[:1])):
        b.transfer(src, dst, 15000 - 120 * k, DAYS[3 + 2 * k])  # five different days
    # the rings look ordinary from outside: a little traffic in and out
    b.transfer(background[3], r4[0], 1200, "2026-03-02")
    b.transfer(background[8], r4[0], 860, "2026-03-05")
    b.transfer(r4[2], background[13], 430, "2026-03-22")
    b.transfer(background[21], r5[0], 2300, "2026-03-01")

    # layering: loan -> LAY-0 -> LAY-1 -> LAY-2 -> LAY-3 -> CASHOUT, LAY-1 -> LAY-2B -> CASHOUT, one day
    lay, cash = PLANTED["layer"], PLANTED["cashout"]
    for aid in lay + [cash]:
        planted_account(aid)
    b.loan(PLANTED["loan"], lay[0], 48000, LAYER_DAY, "business")
    for src, dst, amount in [(lay[0], lay[1], 47500), (lay[1], lay[2], 23000), (lay[2], lay[3], 22600),
                             (lay[3], cash, 22100), (lay[1], lay[4], 24000), (lay[4], cash, 23500)]:
        b.transfer(src, dst, amount, LAYER_DAY)
    b.transfer(lay[2], background[34], 350, "2026-03-12")   # another day: not part of the chain
    b.transfer(cash, background[55], 900, "2026-03-25")     # the cash-out spends a little too

    # smurfing: twelve mules -> the collector (just under 10,000 each) -> the cash-out; a device farm and a drop address
    mules, owners, col = PLANTED["mules"], PLANTED["mule_owners"], PLANTED["collector"]
    planted_account(col)
    b.device(PLANTED["farm"], kind="phone")
    b.address(PLANTED["drop"])
    for k, (aid, owner) in enumerate(zip(mules, owners)):
        b.customer(owner)
        b.account(aid, owner, "Customer")
        if k < 5:
            b.lives_at(owner, PLANTED["drop"])
        else:
            b.address("AD-" + owner[2:])
            b.lives_at(owner, "AD-" + owner[2:])
        b.sign_in(PLANTED["farm"], aid)
        b.transfer(background[60 + k], aid, rnd.randrange(9500, 9990), "2026-03-16")  # money in from a victim
        b.transfer(aid, col, rnd.randrange(9000, 9990), FANIN_DAY)
    for k in range(3):  # ordinary payments to the collector, outside the 9,000-9,999 band
        b.transfer(background[90 + k], col, [12500, 450, 10000][k], "2026-03-17")
    b.transfer(col, cash, 112000, "2026-03-19")

    # a fan-out: one account pays fifteen others on one day, and one more on another day
    planted_account(PLANTED["distributor"])
    for k in range(15):
        b.transfer(PLANTED["distributor"], background[100 + 3 * k], rnd.randrange(500, 900), FANOUT_DAY)
    b.transfer(PLANTED["distributor"], background[150], 640, "2026-03-27")
    b.transfer(background[151], PLANTED["distributor"], 11000, "2026-03-10")

    return {label: (kind, header, b.rows[label]) for label, (kind, header) in COLUMNS.items()}


def as_dicts(data, label):
    """the rows of one label as {column: value}"""
    _, header, rows = data[label]
    return [dict(zip(header, r)) for r in rows]
