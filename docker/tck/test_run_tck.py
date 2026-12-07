#!/usr/bin/env python3
"""Tests for run_tck.py (F36.2): Gherkin parsing, the read-only filter, the TCK ontology, and the classification of
accepted / refused / error from sample route responses.

    python3 -m unittest discover -s docker/tck -p 'test_run_tck.py'
"""
import pathlib, sys, unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import run_tck as t  # noqa: E402

FEATURE = '''Feature: Match1 - Match nodes

  Background:
    Given any graph

  Scenario: [1] Match non-existent nodes returns empty
    Given an empty graph
    When executing query:
      """
      MATCH (n)
      RETURN n
      """
    Then the result should be, in any order:
      | n |
    And no side effects

  Scenario: [2] Setup is ignored
    Given an empty graph
    And having executed:
      """
      CREATE (:A)
      """
    When executing query:
      """
      MATCH (a:A)-[:T]->(b)
      RETURN a
      """
    Then the result should be, in any order:
      | a    |
      | (:A) |

  Scenario Outline: [3] Outline rows
    When executing query:
      """
      RETURN <x> AS v
      """
    Then the result should be, in any order:
      | v |
      | 1 |
    Examples:
      | x |
      | 1 |
      | 'a\\|b' |

  Scenario: [4] Expects an error
    When executing query:
      """
      MATCH (n) RETURN
      """
    Then a SyntaxError should be raised at compile time: InvalidArgumentType

  Scenario: [5] No query step
    Given an empty graph
    Then the result should be empty
'''


def row(**kw):
    r = {"id": "x", "row": None, "group": "g", "query": "q", "expects_error": False, "outcome": "accepted"}
    r.update(kw)
    return r


class ParseTest(unittest.TestCase):
    def setUp(self):
        self.sc = t.parse_feature(FEATURE, "clauses/match/Match1.feature")

    def test_scenariosWithoutAQueryAreSkipped(self):
        self.assertEqual([s["id"] for s in self.sc if s["row"] is None],
                         ["clauses/match/Match1.feature:[1]", "clauses/match/Match1.feature:[2]",
                          "clauses/match/Match1.feature:[4]"])

    def test_queryIsTheWhenStepNotTheSetup(self):
        self.assertEqual(self.sc[1]["query"], "MATCH (a:A)-[:T]->(b)\nRETURN a")

    def test_outlineExpandsOneScenarioPerExamplesRow(self):
        rows = [s for s in self.sc if s["id"].endswith(":[3]")]
        self.assertEqual([(s["row"], s["query"]) for s in rows], [(1, "RETURN 1 AS v"), (2, "RETURN 'a|b' AS v")])

    def test_errorExpectationIsDetected(self):
        self.assertEqual([s["expects_error"] for s in self.sc], [False, False, False, False, True])

    def test_groupIsTheFeatureDirectory(self):
        self.assertEqual({s["group"] for s in self.sc}, {"clauses/match"})
        self.assertEqual(t.feature_group("useCases/countingSubgraphMatches/Counting.feature"), "useCases")
        self.assertEqual(t.feature_group("useCases/triadicSelection/Triadic.feature"), "useCases")


class ReadOnlyTest(unittest.TestCase):
    def test_writeKeywordsAreWholeWordAndCaseInsensitive(self):
        for q in ("CREATE (n)", "match (n) set n.x = 1", "MATCH (n) DETACH DELETE n", "MERGE (n)", "MATCH (n) REMOVE n.x"):
            self.assertFalse(t.is_read_only(q), q)

    def test_readQueriesAndLookalikesPass(self):
        for q in ("MATCH (n) RETURN n", "MATCH (n) RETURN n.set, n.`create`", "RETURN 'CREATE' AS s",
                  'RETURN "DELETE me" AS s', "MATCH (settings) RETURN settings", "RETURN 'it\\'s a SET' AS s"):
            self.assertTrue(t.is_read_only(q), q)


class OntologyTest(unittest.TestCase):
    def setUp(self):
        self.o = t.build_ontology(["MATCH (a:A)-[r:KNOWS]->(b:B) WHERE a.num > 3 AND b.name = 'x' RETURN a.num, b.name",
                                   "MATCH (a) WHERE a:C RETURN a.id, date.truncate('year', a.when)"])

    def test_labelsRelationshipsAndPropertiesAreCollected(self):
        self.assertEqual([e["eType"] for e in self.o["entityTypes"]], ["A", "B", "C"])
        self.assertEqual([r["rType"] for r in self.o["relationshipTypes"]], ["KNOWS"])
        self.assertEqual(self.o["ont"], "TCK")

    def test_numericComparisonMakesAnIntProperty(self):
        types = {p["name"]: p["type"] for p in self.o["properties"]}
        self.assertEqual(types["num"], "int")
        self.assertEqual(types["name"], "string")
        self.assertEqual(types["when"], "string")
        self.assertNotIn("truncate", types)

    def test_stringLiteralsAreNotSchema(self):
        o = t.build_ontology(["RETURN 'MATCH (a:Fake)-[:NOPE]->()' AS s"])
        self.assertEqual([e["eType"] for e in o["entityTypes"]], ["Node"])
        self.assertEqual(o["relationshipTypes"], [])

    def test_relationshipPairsFollowThePattern(self):
        pairs = {(p["eTypeA"], p["eTypeB"]) for p in self.o["relationshipTypes"][0]["ePairs"]}
        self.assertIn(("A", "B"), pairs)
        self.assertIn(("B", "A"), pairs)


def resp(code=None, desc=None, status=201, **extra):
    err = None if code is None and desc is None else dict({"errorCode": code, "errorDescription": desc}, **extra)
    return status, {"data": {"resourceId": "tck-1", "error": err}}


class ClassifyTest(unittest.TestCase):
    def test_noErrorIs_accepted(self):
        self.assertEqual(t.classify(*resp())[0], "accepted")

    def test_unsupportedCypherIs_refused(self):
        s, b = resp("Unsupported Cypher clause", "The UNWIND clause is not supported: x")
        self.assertEqual(t.classify(s, b)[0], "refused")

    def test_notSupportedDescriptionIs_refused(self):
        s, b = resp("Validation", "Cyclic patterns are not supported: r ends on (a)")
        self.assertEqual(t.classify(s, b)[0], "refused")

    def test_cycleValidatorMessageIs_refused(self):
        s, b = resp("Validation", "Relation with No entity Attached")
        self.assertEqual(t.classify(s, b)[0], "refused")

    def test_parserExceptionIs_error_parse(self):
        s, b = resp("Syntax", "mismatched input 'x' expecting {<EOF>}")
        self.assertEqual(t.classify(s, b)[:2], ("error", "parse"))

    def test_parserInvalidInputIs_error_parse(self):
        s, b = resp("Syntax", "Invalid input '(': expected whitespace, comment (line 2, column 9)")
        self.assertEqual(t.classify(s, b)[:2], ("error", "parse"))

    def test_fuseErrorExceptionWrapperIsNotACrash(self):
        s, b = resp("Validation", "FuseErrorException{error=FuseError{errorCode='No Ontology Relation for value '}}")
        self.assertEqual(t.classify(s, b)[:2], ("error", "validation"))

    def test_npeMessageWithoutClassNameIsACrash(self):
        s, b = resp("Server error", 'Cannot invoke "Expression.asCanonicalStringVal()" because x is null')
        self.assertEqual(t.classify(s, b)[:2], ("error", "crash"))

    def test_unlistedValidatorMessageIs_error_validation(self):
        s, b = resp("Validation", "Entity type 'Q' is not in the ontology")
        self.assertEqual(t.classify(s, b)[:2], ("error", "validation"))

    def test_crashIsNeverRefused(self):
        for desc in ("java.lang.ClassCastException: EUntyped cannot be cast to ETyped",
                     "NullPointerException",
                     "UnsupportedOperationException: this is not supported"):
            s, b = resp("Server error", desc)
            self.assertEqual(t.classify(s, b)[:2], ("error", "crash"), desc)

    def test_stackTraceMeansCrash(self):
        s, b = resp("Boom", "not supported", stackTrace=[{"className": "X"}])
        self.assertEqual(t.classify(s, b)[:2], ("error", "crash"))

    def test_errorBodyOfAnHttp500Route(self):
        s, b = 500, {"data": {"errorCode": "Unsupported Cypher RETURN", "errorDescription": "RETURN item x"}}
        self.assertEqual(t.classify(s, b)[0], "refused")
        self.assertEqual(t.classify(500, {"data": {"errorDescription": "EUntyped cannot be cast"}})[:2], ("error", "crash"))

    def test_http5xxWithoutBodyIs_error_http(self):
        self.assertEqual(t.classify(500, None)[:2], ("error", "http"))
        self.assertEqual(t.classify(502, "Bad Gateway")[:2], ("error", "http"))

    def test_timeoutIs_error_crash(self):
        self.assertEqual(t.classify(0, None, exc=TimeoutError("timed out"))[:2], ("error", "crash"))

    def test_reasonIsAtMost200Characters(self):
        s, b = resp("Validation", "x" * 500)
        self.assertEqual(len(t.classify(s, b)[2]), 200)


CFG = {"out_of_scope": {"expressions/temporal": "x"},
       "planned_gap": [{"match": "Variable-length", "roadmap": "F2.2"}, {"match": r"\bWITH clause", "roadmap": "Q35"}],
       "default_roadmap": "F36.4"}


class BucketTest(unittest.TestCase):
    def b(self, **kw):
        return t.bucket_of(row(**kw), CFG)

    def test_refusalInAnOutOfScopeGroupIsOutOfScope(self):
        self.assertEqual(self.b(group="expressions/temporal", outcome="refused", reason="anything"), ("out_of_scope", ""))

    def test_refusalElsewhereIsAPlannedGapWithTheFirstMatchingRoadmapId(self):
        self.assertEqual(self.b(outcome="refused", reason="Variable-length relationships are supported only"), ("planned_gap", "F2.2"))
        self.assertEqual(self.b(outcome="refused", reason="The WITH clause is not supported"), ("planned_gap", "Q35"))

    def test_unmatchedRefusalGetsTheDefaultRoadmapId(self):
        self.assertEqual(self.b(outcome="refused", reason="SKIP is not supported"), ("planned_gap", "F36.4"))

    def test_errorsAreBugsEvenInAnOutOfScopeGroup(self):
        self.assertEqual(self.b(outcome="error", reason="x"), ("bug", ""))
        self.assertEqual(self.b(group="expressions/temporal", outcome="error"), ("bug", ""))

    def test_errorExpectingScenarioThatWasAcceptedIsABug(self):
        self.assertEqual(self.b(expects_error=True, outcome="accepted"), ("bug", ""))

    def test_acceptedAndRejectedNegativesNeedNoBucket(self):
        self.assertEqual(self.b(outcome="accepted"), ("", ""))
        self.assertEqual(self.b(expects_error=True, outcome="refused"), ("", ""))
        self.assertEqual(self.b(expects_error=True, outcome="error"), ("", ""))

    def test_resultsCountBucketsTotalAndPerGroup(self):
        scen = [row(id="1", group="expressions/temporal", outcome="refused", reason="r"),
                row(id="2", group="a", outcome="refused", reason="The WITH clause"),
                row(id="3", group="a", outcome="refused", reason="other"),
                row(id="4", group="a", outcome="error"),
                row(id="5", group="a", expects_error=True, outcome="accepted"),
                row(id="6", group="a", outcome="accepted")]
        res = t.build_results(scen, {}, CFG)
        self.assertEqual(res["buckets"], {"out_of_scope": 1, "planned_gap": 2, "bug": 2,
                                          "planned_gap_by_roadmap": {"F36.4": 1, "Q35": 1}})
        self.assertEqual(res["groups"]["a"]["buckets"]["bug"], 2)
        self.assertEqual(res["totals"], {"measured": 5, "accepted": 1, "refused": 3, "error": 1})
        self.assertIn("three buckets", t.summary(res))

    def test_theCommittedConfigIsWellFormed(self):
        cfg = t.load_buckets()
        self.assertIn("expressions/temporal", cfg["out_of_scope"])
        for rule in cfg["planned_gap"]:
            self.assertTrue(rule["roadmap"])
            t.re.compile(rule["match"])


class AggregateTest(unittest.TestCase):
    def test_negativeScenariosAreKeptOutOfTheMeasuredShare(self):
        scen = [row(group="a", outcome="accepted"), row(group="a", outcome="refused"), row(group="a", outcome="error"),
                row(group="a", expects_error=True, outcome="refused"), row(group="b", expects_error=True, outcome="accepted")]
        res = t.build_results(scen, {"version": "v", "commit": "c"})
        self.assertEqual(res["totals"], {"measured": 3, "accepted": 1, "refused": 1, "error": 1})
        self.assertEqual(res["negative"], {"scenarios": 2, "rejected": 1, "accepted": 1})
        self.assertEqual(res["groups"]["a"]["negative"], {"scenarios": 1, "rejected": 1, "accepted": 0})
        self.assertEqual(res["groups"]["b"]["measured"], 0)
        self.assertIn("not a result-correctness claim", res["claim"])

    def test_scenariosAreSortedById(self):
        res = t.build_results([row(id="b"), row(id="a", row=2), row(id="a", row=1)], {})
        self.assertEqual([(s["id"], s["row"]) for s in res["scenarios"]], [("a", 1), ("a", 2), ("b", None)])


if __name__ == "__main__":
    unittest.main()
