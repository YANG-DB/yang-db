import csv, gzip, io, json, os, shutil, tempfile, unittest
from unittest import mock

import imdb_expected
import load_imdb
import imdb_fixture
import make_page_data

HERE = os.path.dirname(os.path.abspath(__file__))


def read_bytes(path):
    with open(path, "rb") as f:
        return f.read()


def read_json(path):
    with open(path) as f:
        return json.load(f)


class FixtureCase(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.dir = tempfile.mkdtemp(prefix="imdb-test-")
        imdb_fixture.write(cls.dir)
        cls.graph = imdb_expected.Graph(cls.dir)

    @classmethod
    def tearDownClass(cls):
        shutil.rmtree(cls.dir)


class FixtureTest(FixtureCase):
    def test_generator_is_deterministic_to_the_byte(self):
        other = tempfile.mkdtemp(prefix="imdb-test-")
        try:
            imdb_fixture.write(other)
            for name in imdb_fixture.FILES:
                self.assertEqual(read_bytes(os.path.join(self.dir, name + ".tsv.gz")),
                                 read_bytes(os.path.join(other, name + ".tsv.gz")), name)
        finally:
            shutil.rmtree(other)

    def test_files_have_the_imdb_columns_and_null_marker(self):
        for name, header in imdb_fixture.HEADERS.items():
            with gzip.open(os.path.join(self.dir, name + ".tsv.gz"), "rt") as f:
                lines = f.read().splitlines()
            self.assertEqual(lines[0].split("\t"), header)
            self.assertTrue(all(len(line.split("\t")) == len(header) for line in lines[1:]), name)
        principals = list(load_imdb.tsv(self.dir, "title.principals"))
        self.assertIn("\\N", {r[5] for r in principals})
        self.assertTrue(any(r[5].startswith('["') for r in principals))

    def test_the_planted_structure_is_there(self):
        g = self.graph
        hub = g.person(imdb_expected.HUB_NAME)
        self.assertGreater(len(g.credits[hub]), 10)
        dist = g.distances(hub, 10)
        self.assertEqual(max(h for h in dist.values()), 5)                                 # paths of every length up to the limit
        self.assertTrue(any(d == imdb_expected.HOP_LIMIT for d in dist.values()))
        unreachable = [p for p in g.actors if p not in dist]
        self.assertEqual(len(unreachable), 10)                                             # the island: no path to it
        self.assertTrue(any(n >= 2 for n in g.worked.values()))                            # director and actor pairs recur
        self.assertEqual(len(g.by_name), len(g.name))                                      # names are unique: queries anchor on them

    def test_episodes_have_few_votes_and_series_have_more(self):
        votes = {r[0]: int(r[2]) for r in load_imdb.tsv(self.dir, "title.ratings")}
        episodes = [v for t, v in votes.items() if self.graph.type[t] == "tvEpisode"]
        self.assertTrue(episodes and max(episodes) < 100)
        self.assertGreater(len([v for t, v in votes.items() if self.graph.type[t] == "movie" and v > 100]), 50)


class SubsetTest(FixtureCase):
    def test_vote_threshold_cap_and_episodes(self):
        votes = {r[0]: int(r[2]) for r in load_imdb.tsv(self.dir, "title.ratings")}
        everything = load_imdb.read_subset(self.dir, min_votes=0, max_titles=0)
        self.assertEqual(set(everything["titles"]), set(votes))
        above = {t for t, v in votes.items() if v > 1000}
        sub = load_imdb.read_subset(self.dir, min_votes=1000, max_titles=0)
        self.assertEqual(set(sub["titles"]), above)
        self.assertTrue(all(p["title"] in above for p in sub["principals"]))
        self.assertTrue(all(e[0] in above and e[1] in above for e in sub["episodes"]))
        capped = load_imdb.read_subset(self.dir, min_votes=0, max_titles=7)
        self.assertEqual(set(capped["titles"]), set(sorted(votes, key=lambda t: (-votes[t], t))[:7]))
        withep = load_imdb.read_subset(self.dir, min_votes=1000, max_titles=0, episodes=True)
        series = {t for t in above if self.graph.type[t] == "tvSeries"}
        want = {e for e, s in self.graph.episodes.items() if s in series}
        self.assertTrue(want)
        self.assertEqual(set(withep["titles"]) - above, want)

    def test_full_takes_titles_without_ratings(self):
        directory = tempfile.mkdtemp(prefix="imdb-test-")
        try:
            tables = imdb_fixture.generate()
            dropped = tables["title.ratings"].pop(0)[0]
            imdb_fixture.write(directory, tables)
            self.assertNotIn(dropped, load_imdb.read_subset(directory, 0, 0)["titles"])
            full = load_imdb.read_subset(directory, full=True)
            self.assertEqual(full["titles"][dropped]["votes"], "\\N")
            self.assertEqual(len(full["titles"]), len(tables["title.basics"]))
        finally:
            shutil.rmtree(directory)

    def test_plain_tsv_is_read_like_gzip(self):
        directory = tempfile.mkdtemp(prefix="imdb-test-")
        try:
            with open(os.path.join(directory, "title.episode.tsv"), "w") as f:
                f.write("tconst\tparentTconst\tseasonNumber\tepisodeNumber\ntt2\ttt1\t1\t2\n")
            self.assertEqual(list(load_imdb.tsv(directory, "title.episode")), [["tt2", "tt1", "1", "2"]])
            with self.assertRaises(FileNotFoundError):
                list(load_imdb.tsv(directory, "name.basics"))
        finally:
            shutil.rmtree(directory)


class ReshapeTest(FixtureCase):
    @classmethod
    def setUpClass(cls):
        super().setUpClass()
        cls.data = load_imdb.reshape(load_imdb.read_subset(cls.dir, min_votes=0, max_titles=0, episodes=True))

    def test_counts_match_the_oracle_computed_from_the_raw_files(self):
        g, d = self.graph, self.data
        self.assertEqual(len(d["ActedIn"][2]), sum(len(p) for p in g.cast.values()))
        self.assertEqual(len(d["CoStar"][2]), len(g.edges))
        self.assertEqual({tuple(r[1:2] + r[3:4]) for r in d["CoStar"][2]}, set(g.edges))
        self.assertEqual({(r[1], r[3]): r[5] for r in d["WorkedWith"][2]}, {k: v for k, v in g.worked.items()})
        self.assertEqual(len(d["Directed"][2]), sum(len(p) for p in g.directors.values()))
        self.assertEqual(len(d["EpisodeOf"][2]), len(g.episodes))
        self.assertEqual(len(d["HasGenre"][2]), sum(len(x) for x in g.genres.values()))
        self.assertEqual(len(d["Title"][2]), len(g.title))

    def test_rows_fit_their_headers_ids_are_unique_and_ends_exist(self):
        ids = {label: {r[0] for r in rows} for label, (_, _, rows) in self.data.items()}
        for label, (kind, header, rows) in self.data.items():
            self.assertTrue(all(len(r) == len(header) for r in rows), label)
            self.assertEqual(len(ids[label]), len(rows), label + " ids are unique")
            if kind == "edge":
                self.assertEqual(header[:5], load_imdb.EDGE)
                for r in rows:
                    self.assertIn(r[1], ids[r[2]], f"{label} {r[0]}")
                    self.assertIn(r[3], ids[r[4]], f"{label} {r[0]}")

    def test_characters_become_text_and_missing_values_blank(self):
        self.assertEqual(load_imdb.characters('["Captain Marlow","Doctor Fenwick"]'), "Captain Marlow, Doctor Fenwick")
        self.assertEqual(load_imdb.characters("\\N"), "")
        self.assertEqual(load_imdb.characters("Neo"), "Neo")
        acted = self.data["ActedIn"][2]
        self.assertTrue(any(r[5] == "" for r in acted) and any(", " in r[5] for r in acted))
        persons = self.data["Person"][2]
        self.assertTrue(any(r[2] == "" for r in persons))      # a missing birth year is an empty cell: the loader drops it

    def test_duplicate_credits_keep_the_first_and_other_categories_are_ignored(self):
        tables = {"name.basics": [["nm1", "A", "\\N", "\\N", "actor", "\\N"], ["nm2", "B", "\\N", "\\N", "actor", "\\N"]],
                  "title.basics": [["tt1", "movie", "T", "T", "0", "2000", "\\N", "90", "Drama"]],
                  "title.ratings": [["tt1", "7.0", "10"]],
                  "title.principals": [["tt1", "1", "nm1", "actor", "\\N", '["X"]'], ["tt1", "2", "nm1", "actor", "\\N", '["Y"]'],
                                       ["tt1", "3", "nm2", "cinematographer", "\\N", "\\N"]],
                  "title.episode": []}
        directory = tempfile.mkdtemp(prefix="imdb-test-")
        try:
            imdb_fixture.write(directory, tables)
            data = load_imdb.reshape(load_imdb.read_subset(directory, 0, 0))
        finally:
            shutil.rmtree(directory)
        self.assertEqual(data["ActedIn"][2], [["nm1_tt1", "nm1", "Person", "tt1", "Title", "X", "1"]])
        self.assertEqual([r[0] for r in data["Person"][2]], ["nm1"])
        self.assertEqual(data["CoStar"][2], [])

    def test_csv_chunks_round_trip_every_row(self):
        kind, header, rows = self.data["ActedIn"]
        chunks = list(load_imdb.load_flights.csv_chunks(header, rows, 300))
        back = [r for c in chunks for r in list(csv.reader(io.StringIO(c.decode())))[1:]]
        self.assertEqual(back, rows)
        self.assertGreater(len(chunks), 1)


class OntologyTest(FixtureCase):
    def test_ontology_provider_and_loader_agree(self):
        ontology = read_json(load_imdb.ONTOLOGY)
        provider = read_json(load_imdb.PROVIDER)
        data = load_imdb.reshape(load_imdb.read_subset(self.dir, 0, 0, episodes=True))
        types = {p["name"]: p["type"] for p in ontology["properties"]}
        entities = {e["eType"]: e for e in ontology["entityTypes"]}
        relations = {r["rType"]: r for r in ontology["relationshipTypes"]}
        self.assertEqual(set(data), set(entities) | set(relations))
        for label, (kind, header, rows) in data.items():
            if kind == "vertex":
                self.assertEqual(header[1:], entities[label]["properties"], label)
            else:
                self.assertEqual(header[5:], relations[label]["properties"], label)
                pairs = {(p["eTypeA"], p["eTypeB"]) for p in relations[label]["ePairs"]}
                self.assertTrue(all((r[2], r[4]) in pairs for r in rows), label)
            self.assertTrue(all(p in types for p in header[1:] if "." not in p), label)
        indexed = {x["type"]: x["props"]["values"] for x in provider["entities"] + provider["relations"]}
        self.assertEqual(indexed, {label: [load_imdb.index_of(label)] for label in data})
        self.assertTrue(all(i.startswith("imdb_") for v in indexed.values() for i in v))     # never the Dragons indices
        self.assertEqual(provider["ontology"], ontology["ont"])

    def test_text_properties_are_the_ones_search_runs_on(self):
        types = {p["name"]: p["type"] for p in read_json(load_imdb.ONTOLOGY)["properties"]}
        self.assertEqual({types[p] for p in ("title", "character", "name")}, {"text"})


class QueriesTest(FixtureCase):
    def test_cases_are_unique_and_anchor_on_names_the_data_has(self):
        cases = imdb_expected.cases(self.graph)
        self.assertEqual(len({c["id"] for c in cases}), len(cases))
        self.assertEqual(len({c["cypher"] for c in cases}), len(cases))
        for c in cases:
            self.assertIn(c["check"][0], ("ids", "rels", "rows", "path"))
        co = {c["id"]: c for c in cases}
        self.assertEqual(co["I2"]["check"][2], co["I3"]["check"][2])     # the pattern and the derived relationship agree
        self.assertTrue(all(c["check"][-1] for c in cases if c["check"][0] != "path"))     # nothing expects an empty answer

    def test_shortest_path_cases_are_within_the_engine_maximum(self):
        hub, by_hops, unreachable = imdb_expected.path_targets(self.graph)
        self.assertEqual(sorted(by_hops), list(range(1, imdb_expected.HOP_LIMIT + 1)))
        for hops, target in by_hops.items():
            self.assertEqual(self.graph.distances(hub, 8)[target], hops)
        self.assertNotIn(unreachable, self.graph.distances(hub, 12))

    def test_walks_use_no_edge_twice(self):
        g = self.graph
        some = next(p for p in g.actors if 2 <= len(g.adjacent[p]) <= 5)
        two = g.walks(some, 2, 2)
        self.assertEqual(len(two), sum(len(g.adjacent[b]) - 1 for _, b in g.adjacent[some]))
        self.assertTrue(all(w[0] == some and w[2] != some for w in two))
        self.assertEqual(len(g.walks(some, 1, 3)), len(g.walks(some, 1, 1)) + len(g.walks(some, 2, 2)) + len(g.walks(some, 3, 3)))

    def test_text_oracles_tokenize_like_the_standard_analyzer(self):
        self.assertEqual(imdb_expected.tokens("The Silent-Harbor, 2"), ["the", "silent", "harbor", "2"])
        g = self.graph
        phrase = next(c for c in imdb_expected.cases(g) if c["id"] == "I12")["check"][2]
        self.assertTrue(phrase and phrase <= g.titles_with("harbor"))

    def test_page_data_is_current_and_the_hero_numbers_are_the_counts(self):
        self.assertEqual(make_page_data.main(["--check"]), 0)
        with open(os.path.join(HERE, "..", "..", "docs", "examples", "imdb", "index.html")) as f:
            page = f.read()
        built = make_page_data.build()
        counts = {e["type"]: e["docs"] for e in built["entities"]} | {r["type"]: r["count"] for r in built["relations"]}
        for number in (counts["Person"], counts["Title"], counts["ActedIn"], counts["CoStar"]):
            self.assertIn(f"<b>{number:,}</b>", page)
        self.assertIn(f"the {counts['CoStar']:,} co-star pairs are {2 * counts['CoStar']:,} documents", page)


class ReadmeTest(FixtureCase):
    def test_readme_states_the_answers_the_oracle_computes(self):
        with open(os.path.join(HERE, "README.md")) as f:
            text = f.read()
        built = make_page_data.build()
        self.assertIn(f"{built['entities'][0]['docs']} people, {built['entities'][1]['docs']} titles", text)
        for c in imdb_expected.cases(self.graph):
            kind, *rest = c["check"]
            n = rest[-1] if kind != "ids" else len(rest[-1])
            unit = {"ids": "people" if rest[0] == "Person" else "titles", "rels": "relationships", "rows": "rows",
                    "path": "relationships"}[kind]
            self.assertIn(f"{n} {unit.rstrip('s') if n == 1 else unit}", text, c["id"])


class LoadTest(FixtureCase):
    """the loader's API calls against a stand-in for the engine: order, bodies, chunking, the stored-count check"""

    def run_load(self, reset, chunk_rows=400, stored=None):
        data = load_imdb.reshape(load_imdb.read_subset(self.dir, 0, 0, episodes=True))
        calls = []

        def http(method, url, body=None, timeout=600):
            calls.append((method, url, body))
            if "/csv/load" in url:
                n = len(list(csv.reader(io.StringIO(body.decode())))) - 1
                return {"data": {"successes": ["ok"] * n, "failures": []}}
            if url.endswith("/_count"):
                label = url.rsplit("/", 2)[1][len("imdb_"):]
                kind, _, rows = next(v for k, v in data.items() if k.lower() == label)
                return {"count": (stored or {}).get(label, len(rows) * (2 if kind == "edge" else 1))}
            return {}

        with mock.patch.object(load_imdb.load_flights, "http", http), mock.patch("builtins.print"):
            problems = load_imdb.load("http://fuse/fuse", "http://os:9200", data, reset, chunk_rows)
        return problems, calls, data

    def test_registers_ontology_then_provider_then_initialises_then_loads_vertices_before_edges(self):
        problems, calls, data = self.run_load(reset=False)
        self.assertEqual(problems, 0)
        urls = [u.replace("http://fuse/fuse", "") for _, u, _ in calls]
        order = [urls.index(x) for x in ("/catalog/ontology", "/catalog/indexProvider", "/load/ontology/Imdb/init")]
        self.assertEqual(order, sorted(order))
        self.assertNotIn("/load/ontology/Imdb/drop", urls)
        labels = [u.split("label=")[1] for u in urls if "csv/load" in u]
        self.assertEqual(list(dict.fromkeys(labels)), list(data))
        vertices = {k for k, (kind, _, _) in data.items() if kind == "vertex"}
        self.assertEqual({l for l in labels[:labels.index("ActedIn")]}, vertices)      # every vertex label before the first edge
        self.assertGreater(labels.count("ActedIn"), 1)             # chunked

    def test_reset_drops_after_registering(self):
        _, calls, _ = self.run_load(reset=True)
        urls = [u for _, u, _ in calls]
        self.assertGreater(urls.index("http://fuse/fuse/load/ontology/Imdb/drop"), urls.index("http://fuse/fuse/catalog/indexProvider"))

    def test_a_wrong_stored_count_is_a_problem(self):
        problems, _, _ = self.run_load(reset=False, stored={"costar": 1})
        self.assertEqual(problems, 1)


class MainTest(unittest.TestCase):
    def test_download_needs_the_licence_to_be_accepted(self):
        with mock.patch.object(load_imdb, "download") as dl, mock.patch("builtins.print"):
            self.assertEqual(load_imdb.main(["--download", "--dir", "/nonexistent-imdb-dir"]), 2)
            dl.assert_not_called()

    def test_dry_run_on_the_fixture_loads_nothing(self):
        with mock.patch.object(load_imdb, "load") as load, mock.patch("builtins.print"):
            self.assertEqual(load_imdb.main(["--fixture", "--dry-run"]), 0)
            load.assert_not_called()


if __name__ == "__main__":
    unittest.main()
