import os, sys, unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import record_example_pages as rec  # noqa: E402


def page(queries):
    return {"ontology": "Demo", "entities": [], "relations": [], "queries": queries}


class UnrecordedQueryTest(unittest.TestCase):
    def record(self, queries):
        written = {}
        row = {"entities": [{"eType": "A", "id": "1", "eTag": ["a"]}]}
        with mock.patch.object(rec, "page_data", return_value=page(queries)), \
                mock.patch.object(rec, "run", return_value=("id", {"assignments": [row]})) as run, \
                mock.patch.object(rec, "write_recorded", side_effect=lambda pg, lay, out: written.update(out) or 0):
            failed = rec.record("demo", "http://x/fuse", "", 30, "label")
        return failed, written, run

    def test_a_query_with_an_unrecorded_reason_is_skipped_without_failing(self):
        failed, out, run = self.record([
            {"id": "Q1", "title": "ok", "cypher": "MATCH (a:A) RETURN *"},
            {"id": "Q2", "title": "too big", "cypher": "MATCH (a:A) RETURN *", "unrecorded": "traversal budget"}])
        self.assertEqual(failed, 0)
        self.assertEqual(list(out["runs"]), ["Q1"])
        self.assertEqual(run.call_count, 1)

    def test_a_query_without_a_reason_that_returns_nothing_still_fails(self):
        with mock.patch.object(rec, "page_data", return_value=page([{"id": "Q1", "title": "t", "cypher": "MATCH (a:A) RETURN *"}])), \
                mock.patch.object(rec, "run", return_value=("id", {"assignments": []})), \
                mock.patch.object(rec, "write_recorded", return_value=0):
            self.assertEqual(rec.record("demo", "http://x/fuse", "", 30, "label"), 1)


if __name__ == "__main__":
    unittest.main()
