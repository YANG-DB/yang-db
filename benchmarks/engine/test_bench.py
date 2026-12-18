"""Unit tests for bench.py's measurement and reporting, without a running stack (Q21: OpenSearch time per query).

    python3 -m unittest discover -s benchmarks/engine -p 'test_bench.py'
"""
import io, json, os, sys, tempfile, unittest, urllib.error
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


class CodecCompareTest(unittest.TestCase):
    """Q54: PUT <index>__cmp got 400 on every CI run: the copy left out index.knn, which a knn_vector mapping needs."""

    def testCopySettingsKeepKnnAnalysisAndLimitsAndSetTheDefaultCodec(self):
        src = {"number_of_shards": "2", "knn": "true", "analysis": {"analyzer": {}}, "mapping": {"total_fields": {"limit": "2000"}},
               "uuid": "x", "creation_date": "1", "provided_name": "p", "version": {"created": "1"}, "codec": "zstd_no_dict",
               "number_of_replicas": "1"}
        got = bench.copy_settings(src)
        self.assertEqual({"number_of_shards": "2", "knn": "true", "analysis": {"analyzer": {}},
                          "mapping": {"total_fields": {"limit": "2000"}}, "number_of_replicas": "0", "codec": "default"}, got)

    def fake_os(self, refuse_put=None):
        calls = []
        sizes = {"dragon": 70, "knn_papers": 50}

        def http(method, url, body=None):
            path = url.replace("http://os", "")
            calls.append((method, path))
            if path.startswith("/_cat/indices"):
                rows = [{"index": n, "pri.store.size": str(b)} for n, b in sizes.items()]
                rows += [{"index": f"{n}__cmp", "pri.store.size": "100"} for n in sizes if ("PUT", f"/{n}__cmp") in calls]
                return rows
            if method == "GET":
                name = path.strip("/")
                return {name: {"settings": {"index": {"number_of_shards": "1"}}, "mappings": {}}}
            if method == "PUT" and path == f"/{refuse_put}__cmp":
                raise urllib.error.HTTPError(url, 400, "Bad Request", {}, io.BytesIO(b'{"error":"mapper_parsing_exception"}'))
            if method == "DELETE" and ("PUT", path) not in calls:
                raise urllib.error.HTTPError(url, 404, "Not Found", {}, io.BytesIO(b"{}"))
            return {}
        return http, calls

    def testEveryIndexIsComparedAndEveryCopyDeleted(self):
        http, calls = self.fake_os()
        with mock.patch.object(bench, "http", http):
            mine, other = bench.codec_compare("http://os", out=io.StringIO())
        self.assertEqual({"dragon": 70, "knn_papers": 50}, mine)
        self.assertEqual({"dragon": 100, "knn_papers": 100}, other)
        self.assertIn(("DELETE", "/dragon__cmp"), calls)
        self.assertIn(("DELETE", "/knn_papers__cmp"), calls)

    def testAnIndexThatCantBeCopiedIsNamedAndTheOthersAreStillCompared(self):
        http, calls = self.fake_os(refuse_put="knn_papers")
        out = io.StringIO()
        with mock.patch.object(bench, "http", http):
            mine, other = bench.codec_compare("http://os", out=out)
        self.assertEqual({"dragon": 70}, mine)
        self.assertEqual({"dragon": 100}, other)
        self.assertIn("knn_papers: not compared, HTTP 400", out.getvalue())
        self.assertIn("mapper_parsing_exception", out.getvalue())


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
