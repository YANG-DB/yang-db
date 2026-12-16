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


LOG = [
    "\x1b[32mFR1  \x1b[0m 2026-12-16 06:24:59,900 INFO started",
    "\x1b[32mFR2  \x1b[0m 2026-12-16 06:25:01,336 ERROR netty task-4-5 resetting",
    "java.io.IOException: Connection reset by peer",
    "\tat io.netty.channel.Foo.read(Foo.java:1)",
    "\x1b[32mFR3  \x1b[0m 2026-12-16 06:25:30,000 INFO later",
]


class WindowTest(unittest.TestCase):
    def testStampReadsCommaAndDotMilliseconds(self):
        self.assertEqual(d.stamp("x 2026-12-16 06:25:01,336 y").microsecond, 336000)
        self.assertEqual(d.stamp("CONCURRENCY_WINDOW from=2026-12-16 06:25:01.123456 to=").microsecond, 123456)
        self.assertIsNone(d.stamp("no time here"))

    def testWindowLinesKeepTheStackTraceThatFollowsAStampedLine(self):
        t = d.stamp("2026-12-16 06:25:01,000")
        got = d.in_window(LOG, t, t, pad=2)
        self.assertEqual(4, len(got))
        self.assertIn("Connection reset by peer", got[1] + got[2])
        self.assertNotIn("\x1b", got[0])
        self.assertFalse(any("later" in l for l in got))

    def testWindowLinesAreCappedAndEmptyOutsideTheWindow(self):
        t = d.stamp("2026-12-16 06:25:01,000")
        self.assertEqual(1, len(d.in_window(LOG, t, t, pad=2, limit=1)))
        far = d.stamp("2026-12-16 07:00:00,000")
        self.assertEqual([], d.in_window(LOG, far, far))

    def testWindowIsReadFromTheLastWindowLineOfASmokeLog(self):
        import tempfile
        with tempfile.NamedTemporaryFile("w", suffix=".log", delete=False) as f:
            f.write("ok\nCONCURRENCY_WINDOW from=2026-12-16 06:25:01.100000 to=2026-12-16 06:25:01.900000 "
                    "started=2026-12-16 06:25:00.000000 failures=1\n")
        w = d.window_from_log(f.name)
        self.assertEqual((d.stamp("2026-12-16 06:25:01,100"), d.stamp("2026-12-16 06:25:01,900")), w)
        os.unlink(f.name)

    def testNoWindowLineOrNoFileMeansNoWindow(self):
        import tempfile
        with tempfile.NamedTemporaryFile("w", suffix=".log", delete=False) as f:
            f.write("all checks passed\n")
        self.assertIsNone(d.window_from_log(f.name))
        os.unlink(f.name)
        self.assertIsNone(d.window_from_log("/nonexistent/smoke.log"))


if __name__ == "__main__":
    unittest.main()
