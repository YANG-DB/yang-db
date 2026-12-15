#!/usr/bin/env python3
"""Q54: the diagnostics line names every measure that tells a 429's cause apart."""
import os, sys, unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import os_diagnostics as d  # noqa: E402

STATS = {"nodes": {"n1": {
    "indices": {"search": {"scroll_current": 7, "open_contexts": 9, "scroll_total": 40}},
    "jvm": {"mem": {"heap_used_percent": 91}},
    "breakers": {"parent": {"tripped": 2}, "request": {"tripped": 0}, "in_flight_requests": {"tripped": 1}},
    "thread_pool": {"search": {"rejected": 3, "queue": 4, "active": 2}}}}}


class SummarizeTest(unittest.TestCase):
    def testSummaryCarriesScrollContextsHeapBreakersAndSearchRejections(self):
        s = d.summarize(STATS, {"defaults": {"search": {"max_open_scroll_context": "500"}}})
        self.assertEqual(7, s["scroll_current"])
        self.assertEqual(9, s["open_contexts"])
        self.assertEqual(91, s["heap_used_percent"])
        self.assertEqual("parent:2,request:0,in_flight_requests:1,fielddata:0", s["breakers_tripped"])
        self.assertEqual(3, s["search_rejected"])
        self.assertEqual("500 (default)", s["max_open_scroll_context"])

    def testASetScrollLimitIsShownWithoutDefault(self):
        s = d.summarize(STATS, {"persistent": {"search": {"max_open_scroll_context": "1"}}})
        self.assertEqual("1", s["max_open_scroll_context"])

    def testMissingPartsReadAsNotRead(self):
        s = d.summarize({"nodes": {"n1": {}}}, None)
        self.assertEqual(0, s["scroll_current"])
        self.assertEqual("not read", s["heap_used_percent"])
        self.assertEqual("not read", s["max_open_scroll_context"])

    def testLineIsOneLineWithTheLabel(self):
        text = d.line("after F1a", d.summarize(STATS))
        self.assertTrue(text.startswith("OS_DIAG after F1a: scroll_current=7 "))
        self.assertNotIn("\n", text)

    def testUnreachableOpenSearchDoesNotFail(self):
        self.assertEqual(0, d.main(["--opensearch", "http://127.0.0.1:9", "--log-lines", "0", "--error-lines", "0"]))

    def testErrorTailKeepsOnlyLinesNamingAnErrorAndCutsThem(self):
        log = ["INFO a", "ERROR b " + "x" * 400, "INFO c", "io.netty Exception d", "INFO e"]
        got = d.tail(log, 5, errors_only=True)
        self.assertEqual(2, len(got))
        self.assertEqual(300, len(got[0]))
        self.assertEqual(["INFO e"], d.tail(log, 1))
        self.assertEqual([], d.tail(log, 0))


if __name__ == "__main__":
    unittest.main()
