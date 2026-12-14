"""Unit tests for the S7 evidence scoring and answer rules: no YANG-DB, no OpenSearch, no model.

    python3 -m unittest discover -s examples/openalex/evidence -p 'test_evidence.py'
"""
import gzip, io, json, os, unittest, urllib.error

import evidence as ev
import run_evidence as rv

HERE = os.path.dirname(os.path.abspath(__file__))

# P1 by A1, A2 (A1 at I1, A2 at I2 and I3); P2 by A1; P3 by A3 cites P1; P1 cites P4; P1 has topics T1, T2
TOY = ev.Dataset(
    papers={"P1": "One", "P2": "Two", "P3": "Three", "P4": "Four"},
    authored=[("A1", "P1"), ("A2", "P1"), ("A1", "P2"), ("A3", "P3"), ("A4", "P4")],
    affiliated=[("A1", "I1"), ("A2", "I2"), ("A2", "I3"), ("A3", "I4")],
    has_topic=[("P1", "T1"), ("P1", "T2"), ("P3", "T3")],
    cites=[("P3", "P1"), ("P1", "P4")],
    docs={"P1": {"authors": ["A1", "A2"], "institutions": ["I1", "I2"], "topics": ["T1", "T2"]},
          "P2": {"authors": ["A1"], "institutions": [], "topics": []},
          "P3": {"authors": ["A3"], "institutions": ["I4"], "topics": ["T3"]}})


def node(t, i, *tags):
    return {"id": i, "type": t, "tags": list(tags)}


class TruthTest(unittest.TestCase):
    def test_truth_follows_the_dataset_edges_for_every_relation(self):
        want = {"paper": {"P1"}, "authors": {"A1", "A2"}, "topics": {"T1", "T2"},
                "author_institutions": {"I1", "I2", "I3"}, "coauthor_papers": {"P2"}, "citing_papers": {"P3"},
                "cited_papers": {"P4"}, "citing_authors": {"A3"}}
        self.assertEqual(set(want), set(ev.RELATIONS))
        for rel, gold in want.items():
            self.assertEqual(ev.truth(TOY, rel, "P1"), gold, rel)

    def test_truth_refuses_an_unknown_anchor_or_relation(self):
        with self.assertRaises(KeyError):
            ev.truth(TOY, "authors", "P9")
        with self.assertRaises(ValueError):
            ev.truth(TOY, "editors", "P1")

    def test_cypher_starts_the_pattern_with_knn_on_p_and_returns_everything(self):
        self.assertEqual(ev.cypher("citing_papers", 5),
                         "MATCH (x:Paper)-[:cites]->(p:Paper) WHERE knn(p.embedding, $v, 5) RETURN *")


class AnswerTest(unittest.TestCase):
    def test_vector_answer_is_every_entity_of_the_asked_type_the_documents_mention(self):
        self.assertEqual(ev.vector_answer("authors", ["P1", "P3"], TOY.docs), {"A1", "A2", "A3"})
        self.assertEqual(ev.vector_answer("author_institutions", ["P1"], TOY.docs), {"I1", "I2"})
        self.assertEqual(ev.vector_answer("topics", ["P3", "P9"], TOY.docs), {"T3"})

    def test_vector_answer_for_other_papers_drops_the_nearest_and_control_keeps_all(self):
        self.assertEqual(ev.vector_answer("citing_papers", ["P1", "P3", "P2"], TOY.docs), {"P3", "P2"})
        self.assertEqual(ev.vector_answer("paper", ["P1", "P3"], TOY.docs), {"P1", "P3"})

    def test_graph_answer_keeps_nodes_of_the_asked_type_bound_to_the_answer_variable(self):
        nodes = [node("Paper", "P1", "p"), node("Author", "A1", "x"), node("Author", "A2", "a"),
                 node("Institution", "I1", "x")]
        self.assertEqual(ev.graph_answer("authors", nodes), {"A1"})
        self.assertEqual(ev.graph_answer("author_institutions", nodes), {"I1"})
        self.assertEqual(ev.graph_answer("paper", nodes), {"P1"})

    def test_graph_answer_for_other_papers_leaves_out_start_papers(self):
        nodes = [node("Paper", "P1", "p", "x"), node("Paper", "P2", "x"), node("Author", "A1", "a")]
        self.assertEqual(ev.graph_answer("coauthor_papers", nodes), {"P2"})

    def test_subgraph_nodes_collects_every_page_of_every_cursor(self):
        resp = {"data": {"cursorResourceInfos": [{"pageResourceInfos": [
            {"data": {"resultType": "subgraph", "nodes": [node("Paper", "P1", "p")]}},
            {"data": {"nodes": [node("Author", "A1", "x")]}}]}]}}
        self.assertEqual([n["id"] for n in ev.subgraph_nodes(resp)], ["P1", "A1"])
        self.assertEqual(ev.subgraph_nodes({}), [])


class ScoringTest(unittest.TestCase):
    def test_prf_scores_overlap_and_gives_an_empty_answer_precision_zero(self):
        self.assertEqual(ev.prf({"a", "b"}, {"b", "c", "d", "e"}), (0.5, 0.25, 2 * 0.5 * 0.25 / 0.75))
        self.assertEqual(ev.prf(set(), {"a"}), (0.0, 0.0, 0.0))
        self.assertEqual(ev.prf({"a"}, {"a"}), (1.0, 1.0, 1.0))
        with self.assertRaises(ValueError):
            ev.prf({"a"}, set())

    def test_bootstrap_interval_contains_the_mean_and_is_reproducible(self):
        xs = [0.0, 0.2, 0.4, 0.6, 0.8, 1.0, 1.0, 0.0]
        lo, hi = ev.bootstrap_ci(xs, n=2000)
        self.assertLessEqual(lo, ev.mean(xs))
        self.assertGreaterEqual(hi, ev.mean(xs))
        self.assertEqual((lo, hi), ev.bootstrap_ci(xs, n=2000))
        self.assertEqual(ev.bootstrap_ci([0.5] * 5, n=100), (0.5, 0.5))

    def test_paired_diff_is_the_mean_difference_with_an_interval(self):
        d, lo, hi = ev.paired_diff([1.0, 1.0, 0.5], [0.0, 1.0, 0.5], n=500)
        self.assertAlmostEqual(d, 1 / 3)
        self.assertTrue(0.0 <= lo <= d <= hi <= 1.0)
        with self.assertRaises(ValueError):
            ev.paired_diff([1.0], [1.0, 0.0])

    def test_summarize_groups_by_question_group_and_k(self):
        def row(group, k, vf, gf):
            m = lambda f: {"precision": f, "recall": f, "f1": f, "queries": 1, "ms": 10.0}
            return {"group": group, "k": k, "vector": m(vf), "graph": m(gf)}
        s = ev.summarize([row("relationship", 1, 0.0, 1.0), row("relationship", 1, 0.5, 0.5),
                          row("control", 1, 1.0, 1.0)], n=200)
        self.assertEqual(set(s), {("relationship", 1), ("control", 1)})
        rel = s[("relationship", 1)]
        self.assertEqual(rel["questions"], 2)
        self.assertEqual(rel["f1"]["vector"][0], 0.25)
        self.assertEqual(rel["f1"]["graph"][0], 0.75)
        self.assertEqual(rel["f1"]["graph_minus_vector"][0], 0.5)
        self.assertEqual(rel["ms"], {"vector": 10.0, "graph": 10.0})


class RunnerTest(unittest.TestCase):
    QS = [{"id": "q1", "group": "relationship", "relation": "authors", "anchor": "P1", "truth": ["A1", "A2"]},
          {"id": "q2", "group": "control", "relation": "paper", "anchor": "P1", "truth": ["P1"]}]

    def test_run_scores_both_methods_from_the_same_start_and_records_the_anchor_rank(self):
        graph = lambda rel, v, k, qid: [node("Paper", "P1", "p"), node("Author", "A1", "x")]
        rows = rv.run(self.QS, {"q1": [0.1], "q2": [0.2]}, TOY.docs, [2], lambda v, k: ["P3", "P1"], graph)
        self.assertEqual(len(rows), 2)
        r1 = rows[0]
        self.assertEqual((r1["k"], r1["anchor_rank"], r1["graph_error"]), (2, 2, None))
        self.assertEqual(r1["vector"]["hits"], 2)       # A1, A2 from P1's byline, A3 from P3's
        self.assertAlmostEqual(r1["vector"]["precision"], 2 / 3)
        self.assertEqual((r1["graph"]["precision"], r1["graph"]["recall"]), (1.0, 0.5))
        self.assertEqual(rows[1]["graph"]["answer"], 1)

    def test_run_records_a_failed_graph_request_as_an_empty_answer_with_its_error(self):
        def fail(rel, v, k, qid):
            raise urllib.error.HTTPError("u", 500, "x", None, io.BytesIO(b"boom"))
        rows = rv.run(self.QS[:1], {"q1": [0.1]}, TOY.docs, [1], lambda v, k: ["P1"], fail)
        self.assertEqual(rows[0]["graph"]["recall"], 0.0)
        self.assertIn("HTTP 500: boom", rows[0]["graph_error"])

    def test_markdown_has_a_block_per_group_and_k_and_a_row_per_question(self):
        rows = rv.run(self.QS, {"q1": [0.1], "q2": [0.2]}, TOY.docs, [1], lambda v, k: ["P1"],
                      lambda rel, v, k, qid: [node("Paper", "P1", "p")])
        md = rv.markdown(rows, ev.summarize(rows, n=100), "setup line")
        self.assertIn("### relationship questions, k = 1", md)
        self.assertIn("### control questions, k = 1", md)
        self.assertIn("| q1 | 1 | 2 | 1 |", md)

    def test_verify_names_questions_whose_truth_no_longer_matches(self):
        stale = [dict(self.QS[0], truth=["A1"]), self.QS[1]]
        self.assertEqual(rv.verify(stale, TOY), ["q1"])


class QuestionSetTest(unittest.TestCase):
    """The committed question set against the committed data: the truth is still what the data says."""

    @classmethod
    def setUpClass(cls):
        with open(os.path.join(HERE, "questions.json"), encoding="utf-8") as f:
            cls.qs = json.load(f)
        cls.ds = ev.Dataset.load(os.path.join(HERE, "data"))

    def test_truth_matches_the_data_and_is_never_empty(self):
        self.assertEqual(rv.verify(self.qs, self.ds), [])
        self.assertTrue(all(q["truth"] for q in self.qs))

    def test_about_thirty_relationship_questions_and_some_controls(self):
        groups = [q["group"] for q in self.qs]
        self.assertGreaterEqual(groups.count("relationship"), 30)
        self.assertGreaterEqual(groups.count("control"), 5)
        self.assertEqual(len({q["id"] for q in self.qs}), len(self.qs))
        self.assertTrue(all(q["relation"] == "paper" for q in self.qs if q["group"] == "control"))

    def test_every_question_has_a_384_dim_vector(self):
        with gzip.open(os.path.join(HERE, "question-vectors.ndjson.gz"), "rt") as f:
            vecs = {d["id"]: d["embedding"] for d in map(json.loads, f)}
        self.assertEqual(set(vecs), {q["id"] for q in self.qs})
        self.assertTrue(all(len(v) == 384 for v in vecs.values()))

    def test_every_paper_has_a_document_and_an_embedding(self):
        self.assertEqual(set(self.ds.docs), set(self.ds.papers))
        with gzip.open(os.path.join(HERE, "data", "paper-embeddings.ndjson.gz"), "rt") as f:
            self.assertEqual({json.loads(line)["id"] for line in f}, set(self.ds.papers))


if __name__ == "__main__":
    unittest.main()
