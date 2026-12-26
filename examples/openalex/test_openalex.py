import gzip, json, os, unittest, csv
import fetch_openalex as fo
import load_openalex as lo

HERE = os.path.dirname(os.path.abspath(__file__))
SAMPLE = os.path.join(HERE, "sample")
ONT = json.load(open(os.path.join(HERE, "ontology", "OpenAlex.json")))


class LoadCheckTest(unittest.TestCase):
    def test_failed_rows_in_a_200_answer_raise_so_the_loader_exits_non_zero(self):
        lo.check_loaded({"responses": [{"successes": ["a"], "failures": []}]})
        with self.assertRaises(RuntimeError):
            lo.check_loaded({"responses": [{"successes": [], "failures": [{"error": "oom"}]}]})
        with self.assertRaises(RuntimeError):
            lo.check_loaded({"error": {"message": "stopped"}})

    def test_load_counts_a_failed_csv_answer_as_a_problem(self):
        real, lo.http = lo.http, lambda m, u, b=None, timeout=0, ndjson=False: (
            {"responses": [{"failures": [{"e": 1}]}]} if "csv/load" in u else {})
        try:
            self.assertGreater(lo.load("http://f/fuse", "http://os", SAMPLE, False), 0)
        finally:
            lo.http = real


class FetchTest(unittest.TestCase):
    def test_abstract_rebuilt_from_inverted_index(self):
        self.assertEqual(fo.abstract_text({"graphs": [1], "Neural": [0], "rock": [2, 3]}), "Neural graphs rock rock")
        self.assertEqual(fo.abstract_text(None), "")

    def test_build_links_authors_institutions_topics_and_keeps_only_internal_citations(self):
        w = lambda i, refs: {"id": "https://openalex.org/" + i, "title": "T" + i, "abstract_inverted_index": {"a": [0]},
                             "publication_year": 2020, "cited_by_count": 1, "doi": None, "referenced_works":
                                 ["https://openalex.org/" + r for r in refs],
                             "authorships": [{"author": {"id": "https://openalex.org/A1", "display_name": "Ann"},
                                              "institutions": [{"id": "https://openalex.org/I1", "display_name": "MIT", "country_code": "US"}]}],
                             "primary_topic": {"id": "https://openalex.org/T1", "display_name": "GNN", "field": {"display_name": "CS"}},
                             "topics": [{"id": "https://openalex.org/T1", "display_name": "GNN"}]}
        data, texts = fo.build([w("W1", ["W2", "W9"]), w("W2", [])])
        self.assertEqual(data["cites"][2], [["W1_W2", "W1", "Paper", "W2", "Paper"]])
        self.assertEqual(len(data["authored"][2]), 2)
        self.assertEqual(data["affiliated_with"][2], [["A1_I1", "A1", "Author", "I1", "Institution"]])
        self.assertEqual(len(data["has_topic"][2]), 2)
        self.assertEqual(data["Topic"][2], [["T1", "GNN", "CS"]])
        self.assertEqual(texts["W1"], "TW1. a")

    def test_paper_docs_list_each_papers_own_byline_institutions_and_topics_once(self):
        w = {"id": "https://openalex.org/W1",
             "authorships": [{"author": {"id": "https://openalex.org/A1"}, "institutions": [{"id": "https://openalex.org/I1"}]},
                             {"author": {"id": "https://openalex.org/A2"}, "institutions": [{"id": "https://openalex.org/I1"},
                                                                                           {"id": "https://openalex.org/I2"}]},
                             {"author": {}, "institutions": []}],
             "primary_topic": {"id": "https://openalex.org/T1"},
             "topics": [{"id": "https://openalex.org/T1"}, {"id": "https://openalex.org/T2"}]}
        self.assertEqual(fo.paper_docs([w]), {"W1": {"authors": ["A1", "A2"], "institutions": ["I1", "I2"],
                                                      "topics": ["T1", "T2"]}})


class SampleTest(unittest.TestCase):
    def test_sample_loads_with_every_label_nonempty_and_papers_unique(self):
        for label, kind in lo.LABELS:
            header, rows = lo.read_csv(os.path.join(SAMPLE, label + ".csv.gz"))
            self.assertTrue(rows, label)
            self.assertTrue(all(len(r) == len(header) for r in rows), label)
        ids = [r[0] for r in lo.read_csv(os.path.join(SAMPLE, "Paper.csv.gz"))[1]]
        self.assertEqual(len(ids), len(set(ids)))

    def test_sample_edges_reference_loaded_vertices(self):
        ids = {l: {r[0] for r in lo.read_csv(os.path.join(SAMPLE, l + ".csv.gz"))[1]} for l, k in lo.LABELS if k == "vertex"}
        for label, kind in lo.LABELS:
            if kind == "edge":
                for r in lo.read_csv(os.path.join(SAMPLE, label + ".csv.gz"))[1]:
                    self.assertIn(r[1], ids[r[2]], label)
                    self.assertIn(r[3], ids[r[4]], label)

    def test_sample_embeddings_are_384_dim_and_cover_every_paper(self):
        emb = lo.read_embeddings(os.path.join(SAMPLE, "paper-embeddings.ndjson.gz"))
        papers = {r[0] for r in lo.read_csv(os.path.join(SAMPLE, "Paper.csv.gz"))[1]}
        self.assertEqual({e["id"] for e in emb}, papers)
        self.assertTrue(all(len(e["embedding"]) == 384 for e in emb))

    def test_sample_is_small(self):
        self.assertLess(sum(os.path.getsize(os.path.join(SAMPLE, f)) for f in os.listdir(SAMPLE)), 2_000_000)


class OntologyTest(unittest.TestCase):
    def test_ontology_matches_loader_labels_and_csv_columns(self):
        entities = {e["eType"]: e["properties"] for e in ONT["entityTypes"]}
        rels = {r["rType"]: r["ePairs"][0] for r in ONT["relationshipTypes"]}
        self.assertEqual(set(entities) | set(rels), {l for l, _ in lo.LABELS})
        declared = {p["pType"] for p in ONT["properties"]}
        for label, kind in lo.LABELS:
            header = lo.read_csv(os.path.join(SAMPLE, label + ".csv.gz"))[0]
            if kind == "vertex":
                # embedding is not a CSV column: load_openalex.py adds the vectors with a bulk update
                self.assertEqual(header[1:], [x for x in entities[label] if x != "embedding"], label)
                self.assertTrue(set(entities[label]) <= declared)
            else:
                pair = rels[label]
                types = {r[2] for r in lo.read_csv(os.path.join(SAMPLE, label + ".csv.gz"))[1]} | \
                        {r[4] for r in lo.read_csv(os.path.join(SAMPLE, label + ".csv.gz"))[1]}
                self.assertEqual(types, {pair["eTypeA"], pair["eTypeB"]}, label)

    def test_paper_index_mapping_is_the_shared_embedding_contract(self):
        m = json.load(open(os.path.join(HERE, "mappings", "paper-index.json")))
        f = m["mappings"]["properties"]["embedding"]
        self.assertEqual((f["type"], f["dimension"], f["method"]["space_type"], f["method"]["engine"]),
                         ("knn_vector", 384, "cosinesimil", "lucene"))
        self.assertTrue(m["settings"]["index"]["knn"])

    def test_paper_index_types_every_paper_property_as_the_ontology_does(self):
        # the engine does not add mappings to an index that exists, and an untyped field is mapped from a CSV string (text)
        want = {"int": "integer", "string": "keyword", "text": "text"}
        types = {p["pType"]: p["type"] for p in ONT["properties"]}
        paper = next(e for e in ONT["entityTypes"] if e["eType"] == "Paper")
        mapped = lo.paper_index_body()["mappings"]["properties"]
        for name in paper["metadata"] + [x for x in paper["properties"] if x != "embedding"]:
            self.assertEqual(mapped[name]["type"], want[types[name]], name)

    def test_paper_index_body_has_only_keys_opensearch_accepts_on_create(self):
        body = lo.paper_index_body()
        self.assertEqual(set(body), {"settings", "mappings"})
        self.assertEqual(body["mappings"]["properties"]["embedding"]["type"], "knn_vector")

    def test_bulk_update_adds_embedding_to_paper_documents(self):
        lines = lo.bulk_updates([{"id": "W1", "embedding": [0.1]}]).splitlines()
        self.assertEqual(json.loads(lines[0]), {"update": {"_index": "paper", "_id": "W1"}})
        self.assertEqual(json.loads(lines[1]), {"doc": {"embedding": [0.1]}})


if __name__ == "__main__":
    unittest.main()
