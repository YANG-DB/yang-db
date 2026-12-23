"""Offline tests of the fraud showcase (S5): the generator, the planted shapes, the oracle, the loader's requests and
the page data. No engine needed.   python3 -m unittest discover -s examples/fraud -p 'test_fraud.py'"""
import json, os, re, unittest
from collections import Counter

import fraud_data as fd
import fraud_queries as fq
import load_fraud
import load_flights
import page_data

P = fd.PLANTED


class GeneratorTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = fd.generate()
        cls.g = fq.Graph(cls.data)

    def test_same_seed_gives_the_same_rows_and_another_seed_other_rows(self):
        self.assertEqual(fd.generate(), self.data)
        self.assertNotEqual(fd.generate(seed=fd.SEED + 1)["Transfer"], self.data["Transfer"])

    def test_ids_are_unique_and_every_relationship_joins_stored_entities_of_its_declared_types(self):
        ids = Counter(r[0] for _, _, rows in self.data.values() for r in rows)
        self.assertEqual([i for i, n in ids.items() if n > 1], [])
        vertices = {label: {r[0] for r in rows} for label, (kind, _, rows) in self.data.items() if kind == "vertex"}
        onto = json.load(open(load_fraud.ONTOLOGY))
        pairs = {r["rType"]: {(p["eTypeA"], p["eTypeB"]) for p in r["ePairs"]} for r in onto["relationshipTypes"]}
        for label, (kind, _, rows) in self.data.items():
            if kind != "edge":
                continue
            for r in rows:
                self.assertIn(r[1], vertices[r[2]], f"{label} {r[0]}: entityA")
                self.assertIn(r[3], vertices[r[4]], f"{label} {r[0]}: entityB")
                self.assertIn((r[2], r[4]), pairs[label], f"{label} {r[0]}: pair")

    def test_the_ontology_types_every_generated_column(self):
        onto = json.load(open(load_fraud.ONTOLOGY))
        typed = {p["pType"]: p["type"] for p in onto["properties"]}
        declared = {t["eType"]: t["properties"] for t in onto["entityTypes"]}
        declared.update({t["rType"]: t["properties"] for t in onto["relationshipTypes"]})
        for label, (_, header, _) in self.data.items():
            columns = [h for h in header if "." not in h and h != "id"]
            self.assertEqual(declared[label], columns, label)
            for c in columns:
                self.assertIn(typed[c], {"string", "text", "int", "float", "date"}, c)
        # numbers the queries compare are numeric in the mapping; values filtered by equality are keywords
        self.assertEqual((typed["amount"], typed["day"], typed["id"]), ("float", "string", "string"))

    def test_rings_close_as_planted(self):
        r3 = self.g.walks(P["ring3"][0], 2, 5, end=P["ring3"][0])
        self.assertEqual(sorted(len(w) for w in r3), [2, 3])     # the shortcut, and once round the ring
        r4 = fq.ring4_one_day(self.g)
        self.assertEqual([len(w[0]) for w in r4], [4])
        self.assertEqual(self.g.walks(P["ring4"][0], 2, 5, keep=lambda t: t["day"] == "2026-03-15", end=P["ring4"][0]), [])
        r5 = fq.ring5(self.g)
        self.assertEqual([len(w[0]) for w in r5], [5])
        self.assertEqual(len({self.g.transfers[t]["day"] for t in next(iter(r5))[0]}), 5)

    def test_layering_and_mule_chains_reach_the_cash_out(self):
        layering = fq.layering(self.g)
        self.assertEqual(sorted(len(w[1]) for w in layering), [3, 4])
        self.assertEqual({w[0] for w in layering}, {"DT-" + P["loan"]})
        mules = fq.mule_chain(self.g)
        self.assertEqual(sum(mules.values()), 12)
        self.assertEqual({len(w[1]) for w in mules}, {2})

    def test_fixed_patterns_count_the_planted_fan_in_fan_out_device_and_address(self):
        answers = fq.expected(self.g)
        self.assertEqual(answers["F2"], {"ents": {"Account": 13}, "rels": 12})
        self.assertEqual(answers["F3"], {"ents": {"Account": 16}, "rels": 15})
        # the mule's own sign-in is not reused as s2: eleven other accounts, eleven holders
        self.assertEqual(answers["F4"], {"ents": {"Account": 12, "Device": 1, "Customer": 11}, "rels": 23})
        self.assertEqual(answers["F5"], {"ents": {"Customer": 5, "Address": 1, "Account": 4}, "rels": 9})

    def test_budget_cases_sit_where_the_e2e_expects(self):
        levels = self.g.level_sizes(P["hub"], 2)
        self.assertTrue(levels[0] <= fq.LOW_PATHS < levels[1], levels)
        self.assertEqual(sum(levels), sum(fq.hub_reach(self.g).values()))
        deep = fq.undirected_level_sizes(self.g, P["hub"], 3)
        self.assertGreater(deep[-1], fq.MAX_PATHS)
        self.assertLess(max(deep[:-1]), fq.MAX_PATHS)
        self.assertIn(f"*1..{fq.MAX_HOPS + 1}]", fq.TOO_DEEP)

    def test_every_variable_length_query_is_anchored_bounded_and_within_the_maximum(self):
        for qid, _, _, cypher, kind, _ in fq.QUERIES:
            m = re.search(r"\*(\d+)\.\.(\d+)", cypher)
            self.assertEqual(bool(m), kind == "walks", qid)
            if m:
                self.assertTrue(1 <= int(m.group(1)) <= int(m.group(2)) <= fq.MAX_HOPS, qid)
                self.assertRegex(cypher, r"\(\w+:\w+ \{id: '", qid)


class OracleTest(unittest.TestCase):
    def tiny(self):
        rows = [["T1", "x", "Account", "y", "Account", 1, "", "d", "EUR", "web"],
                ["T2", "y", "Account", "x", "Account", 1, "", "d", "EUR", "web"],
                ["T3", "x", "Account", "z", "Account", 1, "", "e", "EUR", "web"]]
        data = {label: (kind, header, []) for label, (kind, header) in fd.COLUMNS.items()}
        data["Transfer"] = ("edge", fd.COLUMNS["Transfer"][1], rows)
        return fq.Graph(data)

    def test_walks_use_a_transfer_once_but_may_revisit_an_account(self):
        g = self.tiny()
        self.assertEqual(sorted(g.walks("x", 1, 5)), sorted([("T1",), ("T3",), ("T1", "T2"), ("T1", "T2", "T3")]))
        self.assertEqual(g.walks("x", 1, 5, end="x"), [("T1", "T2")])
        self.assertEqual(g.walks("x", 1, 5, keep=lambda t: t["day"] == "d", end="z"), [])

    def test_a_walk_listed_from_the_far_end_reads_in_walk_order(self):
        g = self.tiny()
        self.assertEqual(g.canonical(("T3", "T2", "T1")), ("T1", "T2", "T3"))
        # a cycle is a chain both ways round: the known start decides
        self.assertEqual(g.canonical(("T2", "T1")), ("T2", "T1"))
        self.assertEqual(g.canonical(("T2", "T1"), start="x", end="x"), ("T1", "T2"))
        self.assertEqual(g.canonical(("T1", "T2"), start="x", end="x"), ("T1", "T2"))

    def test_every_variable_length_query_says_where_its_walks_start_or_end(self):
        self.assertEqual(sorted(fq.WALK_ENDS), sorted(q[0] for q in fq.QUERIES if q[4] == "walks"))

    def test_a_row_becomes_its_fixed_relationships_and_its_levels_in_order(self):
        row = {"entities": [{"eTag": ["a"], "id": "x"}],
               "relationships": [{"rTag": "a-->b_r2", "rID": "Transfer:T2"}, {"rTag": "s", "rID": "S1"},
                                 {"rTag": "a-->b_r1", "rID": "T1"}]}
        self.assertEqual(fq.walk_of_row(row), ("S1", ("T1", "T2")))

    def test_rows_that_reuse_a_relationship_are_dropped(self):
        rows = [(("Account", "a"), ("rel", "s"), ("Device", "d"), ("rel", "s"), ("Account", "a")),
                (("Account", "a"), ("rel", "s"), ("Device", "d"), ("rel", "t"), ("Account", "b"))]
        self.assertEqual(fq._rows_distinct(rows, ("Account", "Device")),
                         {"ents": {"Account": 2, "Device": 1}, "rels": 2})


class LoaderTest(unittest.TestCase):
    def fake(self, data):
        calls = []

        def http(method, url, body=None, timeout=600):
            calls.append((method, url))
            m = re.search(r"/(\w+)/_count$", url)
            if m:
                label = next(lbl for lbl in data if lbl.lower() == m.group(1))
                kind, _, rows = data[label]
                return {"count": len(rows) * (2 if kind == "edge" else 1)}
            return {}
        return calls, http

    def test_load_registers_the_fraud_ontology_and_loads_every_type_through_its_routes(self):
        data = fd.generate()
        calls, http = self.fake(data)
        saved, load_flights.http = load_flights.http, http
        try:
            problems = load_fraud.load("http://f/fuse", "http://os", data, reset=True)
        finally:
            load_flights.http = saved
        self.assertEqual(problems, 0)
        urls = [u for _, u in calls]
        self.assertIn("http://f/fuse/load/ontology/Fraud/drop", urls)
        self.assertIn("http://f/fuse/load/ontology/Fraud/init", urls)
        loaded = {re.search(r"label=(\w+)", u).group(1) for u in urls if "/Fraud/csv/load" in u}
        self.assertEqual(loaded, set(data))
        self.assertFalse(any("Flights" in u for u in urls))

    def test_flights_load_keeps_its_own_ontology_by_default(self):
        data = {"Carrier": ("vertex", ["id", "name"], [["c1", "C"]])}
        calls, http = self.fake(data)
        saved, load_flights.http = load_flights.http, http
        try:
            problems = load_flights.load("http://f/fuse", "http://os", data, reset=False, chunk_rows=10)
        finally:
            load_flights.http = saved
        self.assertEqual(problems, 0)
        self.assertIn(("POST", "http://f/fuse/load/ontology/Flights/csv/load?directive=INSERT&type=vertex&label=Carrier"), calls)


class PageTest(unittest.TestCase):
    def test_the_committed_page_data_is_what_the_generator_writes(self):
        self.assertEqual(open(page_data.OUT, encoding="utf-8").read(), page_data.render(),
                         "run python3 examples/fraud/page_data.py")

    def test_the_page_text_quotes_the_generated_numbers(self):
        data, g = fd.generate(), fq.Graph(fd.generate())
        html = open(os.path.join(os.path.dirname(page_data.OUT), "index.html"), encoding="utf-8").read()
        levels, deep = g.level_sizes(P["hub"], 2), fq.undirected_level_sizes(g, P["hub"], 3)
        hub_transfers = sum(1 for t in fd.as_dicts(data, "Transfer") if P["hub"] in (t["entityA.id"], t["entityB.id"]))
        for number in (len(data["Account"][2]), len(data["Transfer"][2]), len(P["mules"]), hub_transfers, sum(levels),
                       levels[0], levels[1], deep[-1], fq.LOW_PATHS):
            self.assertIn(f"{number:,}", html)

    def test_the_page_lists_every_query_with_its_answer(self):
        page = page_data.build()
        self.assertEqual([q["id"] for q in page["queries"]], [q[0] for q in fq.QUERIES])
        answers = fq.expected()
        for q in page["queries"]:
            self.assertIn(fq.shown(answers[q["id"]]), q["about"])


if __name__ == "__main__":
    unittest.main()
