#!/usr/bin/env python3
"""Q54: the e2e scripts' scrolls are always cleared, and a 429 on a page is retried with its reason printed."""
import io, json, os, sys, unittest, urllib.error

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import os_scroll  # noqa: E402


def refused(code=429, body=None):
    raw = json.dumps(body or {"error": {"root_cause": [{"type": "circuit_breaking_exception",
                                                         "reason": "[parent] Data too large"}]}, "status": code})
    return urllib.error.HTTPError("http://os/_search/scroll", code, "Too Many Requests", {}, io.BytesIO(raw.encode()))


class FakeOpenSearch:
    """Pages of hits for one scroll; `fail` maps a call number to the error that call raises."""

    def __init__(self, pages, fail=None):
        self.pages, self.fail, self.calls = list(pages), fail or {}, []

    def __call__(self, method, url, body=None):
        self.calls.append((method, url.replace("http://os", ""), body))
        err = self.fail.get(len(self.calls))
        if err:
            raise err
        if method == "DELETE":
            return {"succeeded": True}
        hits = self.pages.pop(0) if self.pages else []
        return {"_scroll_id": "s1", "hits": {"hits": [{"_id": h, "_source": {"id": h}} for h in hits]}}

    def cleared(self):
        return [c for c in self.calls if c[0] == "DELETE"]


class ScrollHitsTest(unittest.TestCase):
    def read(self, fake, **kw):
        return [h["_id"] for h in os_scroll.scroll_hits(fake, "http://os", "idx_fire_*", sleep=lambda s: None,
                                                        out=io.StringIO(), **kw)]

    def testEveryHitIsReadAndTheScrollIsClearedAtTheEnd(self):
        fake = FakeOpenSearch([["a", "b"], ["c"]])
        self.assertEqual(["a", "b", "c"], self.read(fake))
        self.assertEqual([("DELETE", "/_search/scroll", {"scroll_id": ["s1"]})], fake.cleared())

    def testScrollIsClearedWhenTheCallerStopsEarly(self):
        fake = FakeOpenSearch([["a", "b"], ["c"]])
        it = os_scroll.scroll_hits(fake, "http://os", "know", sleep=lambda s: None, out=io.StringIO())
        next(it)
        it.close()
        self.assertEqual(1, len(fake.cleared()))

    def testScrollIsClearedWhenAPageFails(self):
        fake = FakeOpenSearch([["a"], ["b"]], fail={2: refused(500)})
        with self.assertRaises(urllib.error.HTTPError):
            self.read(fake)
        self.assertEqual(1, len(fake.cleared()))

    def testA429OnAPageIsRetriedAndItsReasonPrinted(self):
        fake = FakeOpenSearch([["a"], ["b"]], fail={2: refused()})
        out = io.StringIO()
        got = [h["_id"] for h in os_scroll.scroll_hits(fake, "http://os", "fire", sleep=lambda s: None, out=out)]
        self.assertEqual(["a", "b"], got)
        self.assertIn("circuit_breaking_exception: [parent] Data too large", out.getvalue())
        self.assertIn("retry 1 of 3", out.getvalue())

    def testA429ThatOutlastsTheRetriesFails(self):
        fake = FakeOpenSearch([["a"]], fail={n: refused() for n in range(2, 10)})
        with self.assertRaises(urllib.error.HTTPError) as e:
            self.read(fake, retries=2)
        self.assertEqual(429, e.exception.code)
        self.assertEqual(1, len(fake.cleared()))

    def testAFailedClearIsIgnored(self):
        fake = FakeOpenSearch([["a"]], fail={3: urllib.error.URLError("closed")})
        self.assertEqual(["a"], self.read(fake))

    def testReasonOfABodyWithoutAnErrorIsEmpty(self):
        e = urllib.error.HTTPError("u", 429, "x", {}, io.BytesIO(b"not json"))
        self.assertEqual("", os_scroll.reason(e))


if __name__ == "__main__":
    unittest.main()
