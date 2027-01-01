"""Offline tests of the partial-answer check of the scripts that ask OpenSearch directly (KNOWN_ISSUES Q116)."""
import importlib.util, json, os, sys, unittest, urllib.request
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
sys.path.insert(0, HERE)
import load_tutorial  # noqa: E402


def load(name, rel):
    spec = importlib.util.spec_from_file_location(name, os.path.join(ROOT, rel))
    m = importlib.util.module_from_spec(spec)
    sys.modules.setdefault(name, m)
    spec.loader.exec_module(m)
    return m


class Reply:
    def __init__(self, body):
        self.raw = json.dumps(body).encode()

    def read(self):
        return self.raw

    def __enter__(self):
        return self

    def __exit__(self, *a):
        return False


def shards(total, ok, **more):
    return {"took": 1, "timed_out": False, "_shards": {"total": total, "successful": ok, "failed": total - ok}, "hits": {"hits": []}, **more}


class WholeAnswer(unittest.TestCase):
    def callers(self):
        """(name, function(url, body) that sends one GET through the helper with the body faked as the answer)"""
        flights = load("load_flights_q116", "examples/flights/load_flights.py")
        evidence = load("run_evidence_q116", "examples/openalex/evidence/run_evidence.py")
        samples = load("load_samples_q116", "examples/mapping/load_samples.py")
        split = lambda url: ("http://x", url[len("http://x"):])
        return [("load_tutorial", lambda url: load_tutorial.http("GET", url)),
                ("load_flights", lambda url: flights.http("GET", url)),
                ("run_evidence", lambda url: evidence.http("GET", url)),
                ("load_samples", lambda url: samples.http(*split(url)[:1], "GET", split(url)[1]))]

    def ask(self, call, url, body):
        with mock.patch.object(urllib.request, "urlopen", lambda *a, **k: Reply(body)):
            return call(url)

    def test_a_search_or_count_that_lost_a_shard_is_refused(self):
        for name, call in self.callers():
            for url in ("http://x/idx/_search?size=1", "http://x/idx/_count", "http://x/_search/scroll"):
                with self.assertRaisesRegex(RuntimeError, "1 shards failed", msg=f"{name} {url}"):
                    self.ask(call, url, shards(5, 4))

    def test_a_search_that_timed_out_is_refused(self):
        for name, call in self.callers():
            with self.assertRaisesRegex(RuntimeError, "timed out", msg=name):
                self.ask(call, "http://x/idx/_search", shards(1, 1, timed_out=True))

    def test_a_whole_answer_is_returned_unchanged(self):
        for name, call in self.callers():
            body = shards(5, 5, count=7)
            self.assertEqual(body, self.ask(call, "http://x/idx/_count", body), name)

    def test_other_calls_are_not_looked_at(self):
        for name, call in self.callers():
            body = shards(2, 1)   # an answer of another route that happens to carry _shards (a refresh, a settings call)
            self.assertEqual(body, self.ask(call, "http://x/idx/_refresh", body), name)
            self.assertEqual([1], self.ask(call, "http://x/idx/_search", [1]), name)   # not an object: nothing to check


class HandoverRetry(unittest.TestCase):
    def test_a_search_with_a_shard_away_for_a_moment_is_asked_again_and_a_lasting_one_fails(self):
        ch = load("cursor_handover_q116", "docker/e2e/cursor_handover.py")
        answers = [RuntimeError("incomplete"), RuntimeError("incomplete"), {"hits": {"hits": [1, 2]}}]

        def fake(*a):
            r = answers.pop(0)
            if isinstance(r, Exception):
                raise r
            return r
        with mock.patch.object(ch, "http", fake), mock.patch.object(ch.time, "sleep", lambda s: None):
            self.assertEqual([1, 2], ch.whole_search_again("http://x", {}))
            self.assertEqual([], answers)

            def never(*a):
                raise RuntimeError("incomplete")
            with mock.patch.object(ch, "http", never), self.assertRaises(RuntimeError):
                ch.whole_search_again("http://x", {}, tries=3)


if __name__ == "__main__":
    unittest.main()
