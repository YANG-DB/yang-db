"""Unit tests for bench.py's measurement and reporting, without a running stack (Q21: OpenSearch time per query).

    python3 -m unittest discover -s docker/bench -p 'test_bench.py'
"""
import json, os, sys, tempfile, unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bench  # noqa: E402


def stats(query_total, fetch_total, query_ms, fetch_ms, scroll_ms=0, gets=0):
    """A `GET /_stats/search,get` answer with the counters bench reads."""
    return {"_all": {"total": {
        "search": {"query_total": query_total, "fetch_total": fetch_total, "scroll_total": 0,
                   "query_time_in_millis": query_ms, "fetch_time_in_millis": fetch_ms,
                   "scroll_time_in_millis": scroll_ms},
        "get": {"total": gets}}}}


def result(p50, ops_total, os_ms=None):
    r = {"p50_ms": p50, "p95_ms": p50, "ops": {"query": ops_total, "fetch": 0, "scroll": 0, "get": 0},
         "ops_stable": True, "ops_total": ops_total, "rows": {"entities": 1, "relationships": 0}}
    if os_ms is not None:
        r["os_p50_ms"] = os_ms
    return r


class StoreSizeTest(unittest.TestCase):

    def testStoreSizesLeaveSystemIndicesOut(self):
        rows = [{"index": ".kibana_1", "pri.store.size": "9"}, {"index": "dragon", "pri.store.size": "1200"},
                {"index": "know", "pri.store.size": None}]
        with mock.patch.object(bench, "http", return_value=rows):
            self.assertEqual({"dragon": 1200, "know": 0}, bench.store_sizes("http://os"))

    def testStoreTableAddsTheSavingAgainstTheDefaultCodec(self):
        md = bench.store_table({"dragon": 70}, {"dragon": 100})
        self.assertIn("| dragon | 70 | 100 | 30% |", md)
        self.assertIn("| **total** | 70 | 100 | 30% |", md)

    def testStoreTableWithoutAComparison(self):
        md = bench.store_table({"a": 1, "b": 2})
        self.assertIn("| **total** | 3 |", md)
        self.assertNotIn("saved", md)


class OsTimeTest(unittest.TestCase):

    def testOsTimeSumsQueryAndFetchTimeButNotScrollTime(self):
        s = stats(1, 1, query_ms=7, fetch_ms=3, scroll_ms=5000)["_all"]["total"]["search"]
        self.assertEqual(10, bench.os_time(s))

    def testOsTimeIsZeroWhenTheNodeReportsNoTimes(self):
        self.assertEqual(0, bench.os_time({"query_total": 3}))

    def testOsOpsCarriesOpenSearchTimeNextToTheOperationCounters(self):
        with mock.patch.object(bench, "http", return_value=stats(4, 2, 30, 12, gets=1)):
            got = bench.os_ops("http://os")
        self.assertEqual({"query": 4, "fetch": 2, "scroll": 0, "get": 1, "os_ms": 42}, got)


class MeasureTest(unittest.TestCase):

    def testMeasureRecordsOpenSearchTimeP50AndLeavesOpsUnchanged(self):
        # three runs, each 3 query + 3 fetch ops; OpenSearch time per run: 5, 9, 7 ms -> p50 7
        answers = iter([stats(0, 0, 0, 0), stats(3, 3, 4, 1),
                        stats(3, 3, 4, 1), stats(6, 6, 10, 4),
                        stats(6, 6, 10, 4), stats(9, 9, 15, 6)])
        run = {"ents": {"Person": 2}, "rels": 1, "errors": [], "raw": {}}
        with mock.patch.object(bench, "http", side_effect=lambda *a, **k: next(answers)), \
                mock.patch.object(bench.doc_queries, "run", return_value=run):
            r = bench.measure("http://fuse", "http://os", "cypher", "MATCH (p:Person) RETURN p", runs=3, warmup=0)
        self.assertEqual(7, r["os_p50_ms"])
        self.assertEqual({"query": 3, "fetch": 3, "scroll": 0, "get": 0}, r["ops"])
        self.assertTrue(r["ops_stable"])
        self.assertEqual(6, r["ops_total"])


class TableAndReportTest(unittest.TestCase):

    def testTableHasAnOpenSearchMsColumnAndShowsADashForOldResults(self):
        md = bench.table({"R7": result(13.4, 3, os_ms=6), "Q1": result(264.0, 6)}).splitlines()
        self.assertIn("| OpenSearch ms |", md[0])
        self.assertEqual(md[0].count("|"), md[1].count("|"))
        self.assertTrue(md[2].startswith("| R7 | 13.4 | 13.4 | 6 | 3/0/0/0 |"), md[2])
        self.assertTrue(md[3].startswith("| Q1 | 264.0 | 264.0 | – | 6/0/0/0 |"), md[3])
        self.assertEqual(md[0].count("|"), md[-1].count("|"))

    def testReportAddsOpenSearchTimeOnlyForFilesThatHaveIt(self):
        meta = {"scale": 10, "stored_docs": 1, "runs": 5, "date": "d"}
        with tempfile.TemporaryDirectory() as d:
            old, new = os.path.join(d, "old.json"), os.path.join(d, "new.json")
            for path, label, r in ((old, "old", result(6.4, 3)), (new, "new", result(13.4, 3, os_ms=9))):
                with open(path, "w") as f:
                    json.dump({"meta": dict(meta, label=label), "queries": {"R7": r}}, f)
            row = next(l for l in bench.report([old, new]).splitlines() if l.startswith("| R7 "))
        self.assertEqual("| R7 | 6.4 | 3 | 13.4 (OS 9) | 3 |", row)

    def testBaselineGateComparesOpsOnlyNotOpenSearchTime(self):
        problems, lines = bench.compare({"R7": result(13.4, 3, os_ms=50)}, {"queries": {"R7": result(6.4, 3)}})
        self.assertEqual(0, problems)
        self.assertEqual([], lines)


if __name__ == "__main__":
    unittest.main()
