"""Offline tests of the Offshore Leaks showcase (S6): the generator, the planted structures, the oracle (including the
fuzzy rule), the reader of ICIJ's real CSV format, the loader's requests and the page data. No engine needed.
python3 -m unittest discover -s examples/icij -p 'test_icij.py'"""
import csv, io, json, os, re, tempfile, unittest, zipfile
from collections import Counter

import icij_data as d
import icij_queries as iq
import load_icij
import load_flights
import page_data

P = d.PLANTED


class GeneratorTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = d.generate()
        cls.g = iq.Graph(cls.data)

    def test_same_seed_gives_the_same_rows_and_another_seed_other_rows(self):
        self.assertEqual(d.generate(), self.data)
        self.assertNotEqual(d.generate(seed=d.SEED + 1)["OfficerOf"], self.data["OfficerOf"])

    def test_ids_are_unique_and_every_link_joins_stored_records_of_its_declared_types(self):
        ids = Counter(r[0] for _, _, rows in self.data.values() for r in rows)
        self.assertEqual([i for i, n in ids.items() if n > 1], [])
        vertices = {label: {r[0] for r in rows} for label, (kind, _, rows) in self.data.items() if kind == "vertex"}
        onto = json.load(open(load_icij.ONTOLOGY, encoding="utf-8"))
        pairs = {r["rType"]: {(p["eTypeA"], p["eTypeB"]) for p in r["ePairs"]} for r in onto["relationshipTypes"]}
        for label, (kind, _, rows) in self.data.items():
            if kind != "edge":
                continue
            for r in rows:
                self.assertIn(r[1], vertices[r[2]], f"{label} {r[0]}: entityA")
                self.assertIn(r[3], vertices[r[4]], f"{label} {r[0]}: entityB")
                self.assertIn((r[2], r[4]), pairs[label], f"{label} {r[0]}: pair")

    def test_the_ontology_types_every_generated_column(self):
        onto = json.load(open(load_icij.ONTOLOGY, encoding="utf-8"))
        typed = {p["pType"]: p["type"] for p in onto["properties"]}
        declared = {t["eType"]: t["properties"] for t in onto["entityTypes"]}
        declared.update({t["rType"]: t["properties"] for t in onto["relationshipTypes"]})
        for label, (_, header, _) in self.data.items():
            columns = [h for h in header if "." not in h and h != "id"]
            self.assertEqual(declared[label], columns, label)
        self.assertEqual((typed["name"], typed["incorporationDate"], typed["jurisdiction"]), ("text", "date", "string"))

    def test_the_stand_in_is_labelled_and_names_no_real_source(self):
        sources = {r[-1] for label in ("Officer", "Entity", "Address") for r in self.data[label][2]}
        self.assertEqual(sources, set(d.SOURCES))
        self.assertTrue(all(s.startswith("Generated") for s in sources))

    def test_some_incorporation_dates_are_blank_like_the_real_files(self):
        dates = [r[6] for r in self.data["Entity"][2]]
        self.assertTrue(any(x == "" for x in dates) and any(x for x in dates))

    def test_the_planted_person_has_companies_in_three_jurisdictions(self):
        juris = {e["id"]: e["jurisdiction"] for e in self.g.rows["Entity"]}
        mine = {r["entityB.id"] for r in self.g.edges["OfficerOf"] if r["entityA.id"] == P["officer"]}
        self.assertEqual({juris[e] for e in mine}, {"BVI", "PAN", "SAM"})

    def test_orion_copies_form_a_chain_a_branch_and_a_triangle(self):
        walks = self.g.walks(P["orion"], "SameCompanyAs", 1, 3)
        self.assertEqual(Counter(len(w) for w in walks), Counter({1: 2, 2: 3, 3: 5}))   # 10 paths: S8's answer

    def test_the_mass_address_holds_thirty_companies(self):
        rows = [r for r in self.g.edges["RegisteredAddress"] if r["entityB.id"] == P["mass_address"]]
        self.assertEqual(len(rows), 30)
        self.assertIn(P["orion"], {r["entityA.id"] for r in rows})

    def test_budget_cases_sit_where_the_e2e_expects(self):
        levels = self.g.level_sizes(P["hub"], "SameCompanyAs", 2)
        self.assertTrue(levels[0] <= iq.LOW_PATHS < levels[1], levels)
        self.assertEqual(sum(levels), sum(iq.hub_reach(self.g).values()))
        deep = self.g.level_sizes(P["hub"], "SameCompanyAs", iq.HUB_DEEP_HOPS)
        self.assertGreater(deep[-1], iq.MAX_PATHS)
        self.assertLess(max(deep[:-1]), iq.MAX_PATHS)
        self.assertIn(f"*1..{iq.MAX_HOPS + 1}]", iq.TOO_DEEP)

    def test_every_variable_length_query_is_anchored_bounded_and_within_the_maximum(self):
        for qid, _, _, cypher, kind, _ in iq.QUERIES:
            m = re.search(r"\*(\d+)\.\.(\d+)", cypher)
            self.assertEqual(bool(m), kind == "walks", qid)
            if m:
                self.assertTrue(1 <= int(m.group(1)) <= int(m.group(2)) <= iq.MAX_HOPS, qid)
                self.assertRegex(cypher, r"\(\w+:\w+ \{id: '", qid)

    def test_the_query_count_is_ten_to_thirteen_with_variable_length_cases(self):
        self.assertTrue(10 <= len(iq.QUERIES) <= 13)
        self.assertGreaterEqual(sum(q[4] == "walks" for q in iq.QUERIES), 4)


class OracleTest(unittest.TestCase):
    def test_edit_distance_counts_inserts_deletes_changes_and_swaps(self):
        self.assertEqual([iq.edit_distance("voss", x) for x in ("voss", "vos", "vosse", "boss", "fosse", "vossen", "ovss")],
                         [0, 1, 1, 1, 2, 2, 1])
        self.assertEqual(iq.edit_distance("", "ab"), 2)

    def test_fuzziness_auto_grows_with_the_term_length(self):
        self.assertEqual([iq.auto_fuzziness(t) for t in ("ab", "abc", "abcde", "abcdef")], [0, 1, 1, 2])

    def test_a_name_matches_when_any_of_its_words_is_close_to_the_term(self):
        self.assertTrue(iq.fuzzy_match("Alda Vos", "voss"))
        self.assertTrue(iq.fuzzy_match("Karl Boss", "voss"))
        self.assertFalse(iq.fuzzy_match("Anna Fosse", "voss"))
        self.assertFalse(iq.fuzzy_match("Jan Vossen", "voss"))
        self.assertTrue(iq.fuzzy_match("A. Voss", "voss"))

    def graph(self, edges, directed_label="SameCompanyAs"):
        data = {label: (kind, header, []) for label, (kind, header) in d.COLUMNS.items()}
        data[directed_label] = ("edge", d.COLUMNS[directed_label][1],
                                [[i, a, "Entity", b, "Entity", "same company as", "Generated A"] for i, a, b in edges])
        return iq.Graph(data)

    def test_undirected_walks_follow_a_link_from_either_end_and_use_it_once(self):
        g = self.graph([("L1", "x", "y"), ("L2", "z", "y"), ("L3", "x", "z")])
        self.assertEqual(sorted(g.walks("x", "SameCompanyAs", 1, 3)),
                         sorted([("L1",), ("L3",), ("L1", "L2"), ("L3", "L2"), ("L1", "L2", "L3"), ("L3", "L2", "L1")]))

    def test_directed_walks_follow_the_arrow_and_the_filter_on_every_link(self):
        g = self.graph([("L1", "x", "y"), ("L2", "z", "y"), ("L3", "y", "z")])
        self.assertEqual(sorted(g.walks("x", "SameCompanyAs", 1, 3, directed=True)),
                         [("L1",), ("L1", "L3"), ("L1", "L3", "L2")])
        self.assertEqual(g.walks("x", "SameCompanyAs", 1, 3, directed=True, keep=lambda r: r["id"] != "L3"), [("L1",)])

    def test_level_sizes_count_walks_of_exactly_k_links_and_stop_past_the_cap(self):
        g = self.graph([("L1", "x", "y"), ("L2", "y", "z")])
        self.assertEqual(g.level_sizes("x", "SameCompanyAs", 3), [1, 1, 0])

    def test_rows_that_reuse_a_relationship_are_dropped(self):
        rows = [(("Entity", "a"), ("rel", "s"), ("Address", "d"), ("rel", "s"), ("Entity", "a")),
                (("Entity", "a"), ("rel", "s"), ("Address", "d"), ("rel", "t"), ("Entity", "b"))]
        self.assertEqual(iq._rows_distinct(rows, ("Entity", "Address")), {"ents": {"Entity": 2, "Address": 1}, "rels": 2})

    def test_a_row_becomes_its_fixed_relationships_and_its_levels_in_order(self):
        row = {"entities": [{"eTag": ["a"], "id": "x"}],
               "relationships": [{"rTag": "a-->b_r2", "rID": "SameCompanyAs:L2"}, {"rTag": "s", "rID": "S1"},
                                 {"rTag": "a-->b_r1", "rID": "L1"}]}
        self.assertEqual(iq.walk_of_row(row), ("S1", ("L1", "L2")))

    def test_the_answers_on_the_generated_data(self):
        answers = iq.expected()
        self.assertEqual(answers["S1"], {"ents": {"Officer": 1, "Entity": 3}, "rels": 3})
        self.assertEqual(answers["S2"]["rels"], 8)
        self.assertEqual(answers["S3"], {"ents": {"Entity": 30, "Address": 1}, "rels": 30})
        self.assertEqual(answers["S4"]["ents"]["Officer"], 3)
        self.assertEqual(answers["S5"], {"ents": {"Officer": 1, "Entity": 2, "Intermediary": 1}, "rels": 4})
        self.assertEqual(answers["S7"]["ents"]["Officer"], 4)   # Alda Vos, Mira Vosse, Karl Boss, Alder Voss
        self.assertEqual([sum(answers[q].values()) for q in ("S8", "S9", "S10", "S11", "S12")], [10, 7, 4, 5, 1050])


class RealFormatTest(unittest.TestCase):
    """the reader of ICIJ's bulk CSV files, on a tiny fixture written in their column layout (no ICIJ data)"""

    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        t = cls.tmp.name
        files = {
            "nodes-entities.csv": ("node_id,name,original_name,former_name,jurisdiction,jurisdiction_description,company_type,"
                                   "address,internal_id,incorporation_date,inactivation_date,struck_off_date,dorm_date,status,"
                                   "service_provider,ibcRUC,country_codes,countries,sourceID,valid_until,note",
                                   ["1,Acme Ltd,,,SAM,Samoa,,,,23-MAR-2006,,,,Active,,,WSM,Samoa,Test,,",
                                    "2,Acme Two Ltd,,,SAM,Samoa,,,,,,,,Active,,,WSM,Samoa,Test,,",
                                    "3,Far Ltd,,,BVI,British Virgin Islands,,,,01-JAN-2000,,,,Active,,,VGB,BVI,Test,,"]),
            "nodes-officers.csv": ("node_id,name,countries,country_codes,sourceID,valid_until,note",
                                   ['10,"Doe, Jane",Samoa,WSM,Test,,', "11,Roe John,Samoa,WSM,Test,,"]),
            "nodes-intermediaries.csv": ("node_id,name,status,internal_id,address,countries,country_codes,sourceID,valid_until,note",
                                         ["20,Agent One,ACTIVE,1,,Samoa,WSM,Test,,"]),
            "nodes-addresses.csv": ("node_id,address,name,countries,country_codes,sourceID,valid_until,note",
                                    ['30,"1 Test Road, Apia",,Samoa,WSM,Test,,', "31,Elsewhere,,Samoa,WSM,Test,,"]),
            "nodes-others.csv": ("node_id,name,type,incorporation_date,struck_off_date,closed_date,jurisdiction,"
                                 "jurisdiction_description,countries,country_codes,sourceID,valid_until,note",
                                 ["40,A Trust,TRUST,,,,SAM,Samoa,,,Test,,"]),
            "relationships.csv": ("node_id_start,node_id_end,rel_type,link,status,start_date,end_date,sourceID",
                                  ["10,1,officer_of,director of,Active,01-FEB-2007,,Test",
                                   "20,1,intermediary_of,intermediary of,Active,,,Test",
                                   "1,30,registered_address,registered address,,,,Test",
                                   "1,2,same_company_as,same company as,,,,Test",
                                   "11,10,same_name_as,same name as,,,,Test",
                                   "10,11,similar,similar,,,,Test",
                                   "3,31,registered_address,registered address,,,,Test",
                                   "11,3,officer_of,director of,Active,,,Test"]),
        }
        for name, (header, rows) in files.items():
            with open(os.path.join(t, name), "w", encoding="utf-8") as f:
                f.write(header + "\n" + "\n".join(rows) + "\n")
        cls.dir = t

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def test_dates_become_iso_and_blank_or_unreadable_stay_blank(self):
        self.assertEqual([load_icij.iso_date(x) for x in ("23-MAR-2006", "01-jan-2000", "2006-03-23", "", "n/a")],
                         ["2006-03-23", "2000-01-01", "2006-03-23", "", ""])

    def test_the_whole_fixture_maps_to_the_ontology_and_skips_links_it_has_no_type_for(self):
        data, report = load_icij.read_icij(self.dir)
        self.assertEqual({k: len(v[2]) for k, v in data.items() if v[0] == "vertex"},
                         {"Officer": 2, "Entity": 3, "Intermediary": 1, "Address": 2, "Other": 1})
        self.assertEqual({k: len(v[2]) for k, v in data.items() if v[0] == "edge"},
                         {"OfficerOf": 2, "IntermediaryOf": 1, "RegisteredAddress": 2, "ConnectedTo": 0,
                          "SameNameAs": 1, "SameCompanyAs": 1})
        self.assertEqual(report["skipped"], {("similar", "Officer", "Officer"): 1})
        entity = data["Entity"][2][0]
        self.assertEqual(dict(zip(data["Entity"][1], entity))["incorporationDate"], "2006-03-23")
        self.assertEqual(dict(zip(data["Entity"][1], data["Entity"][2][1]))["incorporationDate"], "")
        edge = dict(zip(data["OfficerOf"][1], data["OfficerOf"][2][0]))
        self.assertEqual((edge["entityA.type"], edge["entityB.type"], edge["startDate"]), ("Officer", "Entity", "2007-02-01"))

    def test_the_columns_match_the_generators_so_one_ontology_loads_both(self):
        data, _ = load_icij.read_icij(self.dir)
        generated = d.generate()
        for label, (kind, header, _) in generated.items():
            self.assertEqual((data[label][0], data[label][1]), (kind, header), label)

    def test_a_slice_keeps_the_seed_companies_their_neighbours_and_the_links_among_them(self):
        data, _ = load_icij.read_icij(self.dir, jurisdiction="SAM", limit=1)
        self.assertEqual({r[0] for r in data["Entity"][2]}, {"1", "2"})      # company 1, and 2 through same_company_as
        self.assertEqual({r[0] for r in data["Officer"][2]}, {"10"})   # 11 is two links from company 1: not kept
        self.assertEqual({r[0] for r in data["Address"][2]}, {"30"})
        self.assertNotIn("3", {r[0] for r in data["Entity"][2]})
        self.assertEqual(len(data["SameCompanyAs"][2]), 1)
        self.assertEqual(len(data["SameNameAs"][2]), 0)

    def test_a_slice_with_a_limit_of_zero_companies_is_empty(self):
        data, _ = load_icij.read_icij(self.dir, jurisdiction="SAM", limit=0)
        self.assertEqual(sum(len(v[2]) for v in data.values()), 0)

    def test_unzip_extracts_flat_csv_files_only(self):
        with tempfile.TemporaryDirectory() as src, tempfile.TemporaryDirectory() as out:
            path = os.path.join(src, "x.zip")
            with zipfile.ZipFile(path, "w") as z:
                z.writestr("nodes-officers.csv", "node_id\n1\n")
                z.writestr("sub/evil.csv", "x")
                z.writestr("notes.txt", "x")
            load_icij.unzip(path, out)
            self.assertEqual(os.listdir(out), ["nodes-officers.csv"])

    def test_the_attribution_names_icij_and_both_licences(self):
        self.assertIn("ICIJ", load_icij.ATTRIBUTION)
        self.assertIn("ODbL", load_icij.ATTRIBUTION)
        self.assertIn("CC BY-SA", load_icij.ATTRIBUTION)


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

    def test_load_registers_the_offshore_ontology_and_loads_every_type_through_its_routes(self):
        data = d.generate()
        calls, http = self.fake(data)
        saved, load_flights.http = load_flights.http, http
        try:
            problems = load_icij.load("http://f/fuse", "http://os", data, reset=True)
        finally:
            load_flights.http = saved
        self.assertEqual(problems, 0)
        urls = [u for _, u in calls]
        self.assertIn("http://f/fuse/load/ontology/Offshore/drop", urls)
        self.assertIn("http://f/fuse/load/ontology/Offshore/init", urls)
        loaded = {re.search(r"label=(\w+)", u).group(1) for u in urls if "/Offshore/csv/load" in u}
        self.assertEqual(loaded, set(data))
        self.assertFalse(any("Flights" in u for u in urls))

    def test_write_csv_writes_one_quoted_file_per_type(self):
        data = {"Officer": ("vertex", ["id", "name"], [["o1", 'Doe, "Jay"']])}
        with tempfile.TemporaryDirectory() as out:
            load_icij.write_csv(data, out)
            rows = list(csv.reader(open(os.path.join(out, "Officer.csv"), encoding="utf-8")))
        self.assertEqual(rows, [["id", "name"], ["o1", 'Doe, "Jay"']])

    def test_main_without_a_source_generates_the_stand_in_and_says_so(self):
        out = io.StringIO()
        import contextlib
        with contextlib.redirect_stdout(out):
            code = load_icij.main(["--no-load"])
        self.assertEqual(code, 0)
        self.assertIn("STAND-IN", out.getvalue())


class PageTest(unittest.TestCase):
    def test_the_committed_page_data_is_what_the_generator_writes(self):
        self.assertEqual(open(page_data.OUT, encoding="utf-8").read(), page_data.render(),
                         "run python3 examples/icij/page_data.py")

    def test_the_page_text_quotes_the_generated_numbers(self):
        data, g = d.generate(), iq.Graph(d.generate())
        html = open(os.path.join(os.path.dirname(page_data.OUT), "index.html"), encoding="utf-8").read()
        levels = g.level_sizes(P["hub"], "SameCompanyAs", 2)
        deep = g.level_sizes(P["hub"], "SameCompanyAs", iq.HUB_DEEP_HOPS)
        links = sum(len(rows) for kind, _, rows in data.values() if kind == "edge")
        for number in (len(data["Entity"][2]), len(data["Officer"][2]), len(data["Intermediary"][2]), links, sum(levels),
                       levels[0], levels[1], deep[-1], iq.LOW_PATHS):
            self.assertIn(f"{number:,}", html)

    def test_the_page_says_the_data_is_generated_and_credits_icij_with_both_licences(self):
        html = open(os.path.join(os.path.dirname(page_data.OUT), "index.html"), encoding="utf-8").read()
        for text in ("generated", "stand-in", "International Consortium of Investigative Journalists", "ODbL", "CC BY-SA",
                     "offshoreleaks.icij.org"):
            self.assertIn(text, html)

    def test_the_page_lists_every_query_with_its_answer(self):
        page = page_data.build()
        self.assertEqual([q["id"] for q in page["queries"]], [q[0] for q in iq.QUERIES])
        answers = iq.expected()
        for q in page["queries"]:
            self.assertIn(iq.shown(answers[q["id"]]), q["about"])

    def test_the_recorded_results_cover_every_query_and_say_which_engine_made_them(self):
        t = open(os.path.join(os.path.dirname(page_data.OUT), "recorded.js"), encoding="utf-8").read()
        rec = json.loads(t[t.index("window.RECORDED = ") + 18:t.rindex(";")])
        self.assertTrue(rec["recordedWith"] and rec["recordedAt"])
        self.assertEqual(sorted(rec["runs"], key=lambda k: int(k[1:])), [q[0] for q in iq.QUERIES])
        for qid, run in rec["runs"].items():
            self.assertGreater(len(run["assignments"]), 0, qid)


if __name__ == "__main__":
    unittest.main()
