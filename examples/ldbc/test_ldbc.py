import csv, io, json, os, sys, tempfile, unittest, urllib.error

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "..", "..", "docker", "e2e"))
import gen_fixture, ldbc_data, ldbc_queries, load_ldbc  # noqa: E402
import ldbc_check  # noqa: E402

FIXTURE = os.path.join(HERE, "fixture")


class OntologyTest(unittest.TestCase):
    def test_committed_ontology_is_built_from_the_mapping(self):
        self.assertEqual(json.load(open(os.path.join(HERE, "LdbcSnb.json"))), ldbc_data.ontology())

    def test_every_loaded_property_and_pair_is_declared(self):
        ont = ldbc_data.ontology()
        declared = {p["pType"] for p in ont["properties"]}
        for e in ont["entityTypes"]:
            self.assertTrue(set(e["properties"]) <= declared, e["eType"])
        types = {e["eType"] for e in ont["entityTypes"]}
        for r in ont["relationshipTypes"]:
            self.assertTrue(set(r["properties"]) <= declared, r["rType"])
            for pair in r["ePairs"]:
                self.assertIn(pair["eTypeA"], types)
                self.assertIn(pair["eTypeB"], types)

    def test_relationships_with_several_endpoints_declare_each_pair_once(self):
        rels = {r["rType"]: r["ePairs"] for r in ldbc_data.ontology()["relationshipTypes"]}
        self.assertEqual(len(rels["IS_LOCATED_IN"]), 5)
        self.assertEqual(len(rels["HAS_TAG"]), 3)
        for pairs in rels.values():
            self.assertEqual(len(pairs), len({(p["eTypeA"], p["eTypeB"]) for p in pairs}))


class FixtureTest(unittest.TestCase):
    def test_generator_is_deterministic_and_matches_the_committed_files(self):
        with tempfile.TemporaryDirectory() as out:
            gen_fixture.generate(out)
            for sub in ("static", "dynamic"):
                for name in sorted(os.listdir(os.path.join(out, sub))):
                    self.assertEqual(open(os.path.join(out, sub, name)).read(),
                                     open(os.path.join(FIXTURE, sub, name)).read(), name)

    def test_every_relationship_ends_at_a_loaded_entity(self):
        entities, edges = ldbc_data.load_all(FIXTURE)
        for label, rows in edges.items():
            for at, a, bt, b, _ in rows:
                self.assertIn(a, entities[at], label)
                self.assertIn(b, entities[bt], label)

    def test_known_counts(self):
        entities, edges = ldbc_data.load_all(FIXTURE)
        self.assertEqual({t: len(v) for t, v in entities.items() if t in ("Person", "Post", "Comment", "City", "Country")},
                         {"Person": 60, "Post": 160, "Comment": 240, "City": 6, "Country": 4})
        self.assertEqual(len(edges["KNOWS"]), 150)
        located = {(at, bt) for at, _, bt, _, _ in edges["IS_LOCATED_IN"]}
        self.assertEqual(located, {("Person", "City"), ("Post", "Country"), ("Comment", "Country"),
                                   ("Company", "Country"), ("University", "City")})

    def test_repeated_header_names_are_kept_apart(self):
        rows = list(ldbc_data.iter_table(FIXTURE, "dynamic/person_knows_person_0_0.csv"))
        self.assertEqual(set(rows[0]), {"Person.id", "Person.id#2", "creationDate"})

    def test_find_root_accepts_the_archive_folder_and_rejects_others(self):
        with tempfile.TemporaryDirectory() as d:
            os.makedirs(os.path.join(d, "social_network-sf0.1", "static"))
            os.makedirs(os.path.join(d, "social_network-sf0.1", "dynamic"))
            self.assertTrue(ldbc_data.find_root(d).endswith("social_network-sf0.1"))
        with tempfile.TemporaryDirectory() as d, self.assertRaises(FileNotFoundError):
            ldbc_data.find_root(d)

    def test_gzipped_files_are_read_too(self):
        import gzip, shutil
        with tempfile.TemporaryDirectory() as d:
            os.makedirs(os.path.join(d, "static"))
            src = os.path.join(FIXTURE, "static", "tag_0_0.csv")
            with open(src, "rb") as f, gzip.open(os.path.join(d, "static", "tag_0_0.csv.gz"), "wb") as g:
                shutil.copyfileobj(f, g)
            self.assertEqual(len(list(ldbc_data.iter_table(d, "static/tag_0_0.csv"))), 12)


class LoaderTest(unittest.TestCase):
    def test_vertex_csv_has_the_ontology_columns(self):
        body = next(load_ldbc.vertex_batches(FIXTURE, "Person", 1000)).decode()
        rows = list(csv.reader(io.StringIO(body)))
        self.assertEqual(rows[0], ["id"] + list(ldbc_data.ENTITIES["Person"][2]))
        self.assertEqual(len(rows) - 1, 60)

    def test_edge_csv_names_both_ends_with_their_types_and_carries_the_properties(self):
        spec = next(s for s in ldbc_data.EDGES if s[0] == "WORK_AT")
        rows = list(csv.reader(io.StringIO(next(load_ldbc.edge_batches(FIXTURE, spec, 1000)).decode())))
        self.assertEqual(rows[0], ["id", "entityA.id", "entityA.type", "entityB.id", "entityB.type", "workFrom"])
        self.assertEqual(rows[1][2], "Person")
        self.assertEqual(rows[1][4], "Company")
        self.assertEqual(rows[1][0], f"Person{rows[1][1]}_Company{rows[1][3]}")

    def test_batches_are_cut_at_the_chunk_size(self):
        sizes = [len(list(csv.reader(io.StringIO(b.decode())))) - 1 for b in load_ldbc.vertex_batches(FIXTURE, "Comment", 100)]
        self.assertEqual(sizes, [100, 100, 40])

    def test_a_place_file_is_split_by_type_and_an_empty_end_is_skipped(self):
        entities, edges = ldbc_data.load_all(FIXTURE)
        self.assertEqual(sorted(entities["Continent"]), ["0", "1"])
        parts = [(a, b) for at, a, bt, b, _ in edges["IS_PART_OF"] if bt == "Continent"]
        self.assertEqual(len(parts), 4)  # continents have no parent: no row for them

    def test_every_label_loaded_exists_in_the_ontology(self):
        labels = {r["rType"] for r in ldbc_data.ontology()["relationshipTypes"]}
        self.assertEqual({s[0] for s in ldbc_data.EDGES}, labels)

    def test_a_200_answer_that_reports_failed_rows_fails_the_load(self):
        problems, _ = self._run_with_fake_engine(answer={"responses": [{"successes": [], "failures": [{"error": "oom"}]}]})
        self.assertEqual(problems, len(ldbc_data.ENTITIES) + len(ldbc_data.EDGES))
        problems, _ = self._run_with_fake_engine(answer={"error": {"message": "stopped"}})
        self.assertGreater(problems, 0)

    def test_an_answer_with_only_successes_passes(self):
        problems, _ = self._run_with_fake_engine(answer={"responses": [{"successes": ["a"], "failures": []}]})
        self.assertEqual(problems, 0)

    def _run_with_fake_engine(self, fail_label=None, answer=None):
        calls = []

        def fake(method, url, body=None, timeout=0):
            calls.append((method, url))
            if fail_label and f"label={fail_label}&" in url + "&":
                raise urllib.error.HTTPError(url, 500, "boom", None, io.BytesIO(b"bad rows"))
            return {} if answer is None or "csv/load" not in url else answer
        real, load_ldbc.http = load_ldbc.http, fake
        try:
            problems = load_ldbc.load("http://engine/fuse", "http://os", FIXTURE, reset=True)
        finally:
            load_ldbc.http = real
        return problems, calls

    def test_load_registers_then_initialises_then_sends_vertices_before_edges(self):
        problems, calls = self._run_with_fake_engine()
        self.assertEqual(problems, 0)
        urls = [u for _, u in calls]
        self.assertTrue(urls[1].endswith("/catalog/ontology"))
        self.assertTrue(urls[2].endswith("/drop") and urls[3].endswith("/init"))
        kinds = [u.split("type=")[1].split("&")[0] for u in urls if "csv/load" in u]
        self.assertEqual(kinds, ["vertex"] * len(ldbc_data.ENTITIES) + ["edge"] * len(ldbc_data.EDGES))
        self.assertTrue(urls[-1].endswith("/_refresh"))

    def test_a_failed_label_is_counted_and_the_rest_still_load(self):
        problems, calls = self._run_with_fake_engine(fail_label="LIKES")
        self.assertEqual(problems, 2)  # LIKES has two files
        self.assertEqual(sum("csv/load" in u for _, u in calls), len(ldbc_data.ENTITIES) + len(ldbc_data.EDGES))


class DownloadTest(unittest.TestCase):
    def test_download_sends_a_user_agent_the_dataset_server_accepts(self):
        # the server answers 403 to urllib's default User-Agent
        import unittest.mock as mock
        seen = []

        def fake_urlopen(req, *a, **k):
            seen.append(req)
            return io.BytesIO(b"archive")
        with tempfile.TemporaryDirectory() as cache, mock.patch.object(load_ldbc.urllib.request, "urlopen", fake_urlopen), \
                mock.patch.object(load_ldbc.subprocess, "Popen", side_effect=RuntimeError("stop after the download")):
            with self.assertRaises(RuntimeError):
                load_ldbc.download("0.1", cache)
            self.assertEqual(open(os.path.join(cache, load_ldbc.ARCHIVE.format(sf="0.1")), "rb").read(), b"archive")
        self.assertEqual(len(seen), 1)
        self.assertNotIn("python-urllib", seen[0].get_header("User-agent").lower())


class QueriesTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.entities, cls.edges = ldbc_data.load_all(FIXTURE)
        cls.queries = ldbc_queries.build(cls.entities, cls.edges)

    def test_every_query_is_modelled_on_an_ldbc_read_and_has_an_answer(self):
        self.assertGreaterEqual(len(self.queries), 5)
        for q in self.queries:
            self.assertRegex(q["modelled_on"], r"^I[SC] \d+$")
            self.assertTrue(q["expect"]["tags"], q["id"])
            for ids in q["expect"]["tags"].values():
                self.assertTrue(ids, q["id"])

    def test_variable_length_queries_expect_a_row_per_walk(self):
        var = [q for q in self.queries if "*1.." in q["cypher"]]
        self.assertEqual(len(var), 3)
        for q in var:
            self.assertGreater(q["expect"]["rows"], 0)

    def test_walks_use_no_relationship_twice_but_may_revisit_nodes(self):
        triangle = ldbc_queries._adjacency([("ab", "a", "b"), ("bc", "b", "c"), ("ca", "c", "a")], True)
        found = ldbc_queries.walks(triangle, "a", 3, 3)
        self.assertEqual(len(found), 2)  # round the triangle either way: back at a, every relationship once
        self.assertTrue(all(nodes[0] == nodes[-1] == "a" for nodes, _ in found))
        self.assertEqual(len(ldbc_queries.walks(triangle, "a", 1, 3)), 2 + 2 + 2)

    def test_walks_cap_gives_up(self):
        triangle = ldbc_queries._adjacency([("ab", "a", "b"), ("bc", "b", "c"), ("ca", "c", "a")], True)
        self.assertIsNone(ldbc_queries.walks(triangle, "a", 1, 3, cap=2))

    def test_the_friends_query_matches_a_hand_count(self):
        q = next(q for q in self.queries if q["modelled_on"] == "IS 3")
        start = q["expect"]["tags"]["n"][0]
        friends = {b for _, a, _, b, _ in self.edges["KNOWS"] if a == start} | {a for _, a, _, b, _ in self.edges["KNOWS"] if b == start}
        self.assertEqual(q["expect"]["tags"]["f"], sorted(friends))

    def test_dates_are_compared_as_epoch_milliseconds(self):
        q = next(q for q in self.queries if q["modelled_on"] == "IC 2")
        cutoff = int(q["cypher"].split("<=")[1].split()[0])
        for m in q["expect"]["tags"]["m"]:
            self.assertLessEqual(int(self.entities["Post"][m]["creationDate"]), cutoff)

    def test_a_dataset_without_jobs_is_refused_with_a_reason(self):
        edges = dict(self.edges, WORK_AT=[])
        with self.assertRaisesRegex(ValueError, "no jobs"):
            ldbc_queries.build(self.entities, edges)


class QuotingTest(unittest.TestCase):
    def test_a_quote_in_content_does_not_swallow_rows(self):
        with tempfile.TemporaryDirectory() as d:
            os.makedirs(os.path.join(d, "static"))
            open(os.path.join(d, "static", "tag_0_0.csv"), "w").write('id|name|url|hasType\n1|"Quoted|u|2\n3|Plain|u|2\n')
            self.assertEqual([r["name"] for r in ldbc_data.iter_table(d, "static/tag_0_0.csv")], ['"Quoted', "Plain"])

    def test_cypher_values_are_escaped(self):
        self.assertEqual(ldbc_queries._q("O'Hara"), "O\\'Hara")


class CheckHelpersTest(unittest.TestCase):
    ROWS = [{"entities": [{"id": "1", "eTag": ["p"]}, {"id": "2", "eTag": ["f"]}]},
            {"entities": [{"id": "1", "eTag": ["p"]}, {"id": "3", "eTag": ["f"]}]}]

    def test_tagged_groups_ids_by_pattern_variable(self):
        self.assertEqual(ldbc_check.tagged(self.ROWS), {"p": {"1"}, "f": {"2", "3"}})

    def test_compare_accepts_equal_and_names_the_difference(self):
        self.assertEqual(ldbc_check.compare({"tags": {"p": ["1"], "f": ["2", "3"]}, "rows": 2}, self.ROWS), "")
        diff = ldbc_check.compare({"tags": {"f": ["2", "4"]}, "rows": 3}, self.ROWS)
        self.assertIn("missing ['4']", diff)
        self.assertIn("extra ['3']", diff)
        self.assertIn("expected 3 rows, got 2", diff)


if __name__ == "__main__":
    unittest.main()
