"""Tests for max_paths_cost.py that need no engine. Run by CI's "Build & test" job:
    python3 -m unittest discover -s docker/e2e -p 'test_max_paths_cost.py'
"""
import os, sys, unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import doc_queries  # noqa: E402
import max_paths_cost as m  # noqa: E402

LEVELS = [2, 150]  # 152 paths, 150 of them on the second level


def answer(rows, truncated=None):
    page = {"assignments": rows}
    if truncated:
        page["truncated"] = {"budget": truncated}
    return {"data": {"cursorResourceInfos": [{"pageResourceInfos": [{"data": page}]}]}}


class MaxPathsCostTest(unittest.TestCase):
    def test_level_sizes_count_each_level_and_drop_a_reused_relationship(self):
        # a -> b -> a is a cycle: its third step would use the first relationship again
        adjacency = doc_queries._adjacency([("r1", "a", "b"), ("r2", "b", "a"), ("r3", "b", "c")])
        self.assertEqual([1, 2, 0], m.level_sizes(doc_queries._paths(adjacency, "a", 1, 3), 3))

    def test_off_sends_no_budget_and_the_others_send_theirs(self):
        self.assertNotIn("budget", m.request_body("q", "paths", m.SETTINGS["off"])["createCursorRequest"])
        self.assertEqual({"maxPaths": 100_000, "onBreach": "fail"},
                         m.request_body("q", "paths", m.SETTINGS["default"])["createCursorRequest"]["budget"])

    def test_rows_of_the_count_cursor_are_half_the_dragons_counted(self):
        self.assertEqual(3, m.rows_in({"assignments": [{"id": "x", "Dragon": 6, "Fire": 3}]}, "count"))
        self.assertEqual(2, m.rows_in({"assignments": [{}, {}]}, "paths"))

    def test_a_full_answer_is_right_and_a_short_or_flagged_one_is_not(self):
        self.assertIsNone(m.problem(201, answer([{}] * 152), "paths", LEVELS, 150))
        self.assertIn("got 151", m.problem(201, answer([{}] * 151), "paths", LEVELS, None))
        self.assertIn("maxPaths", m.problem(201, answer([{}] * 152, "maxPaths"), "paths", LEVELS, None))

    def test_a_breach_must_be_a_422_naming_the_budget(self):
        self.assertIsNone(m.problem(422, {"error": "exceeded: maxPaths=149 at hop"}, "paths", LEVELS, 149))
        self.assertIn("expected a 422", m.problem(422, {"error": "maxNodes=149"}, "paths", LEVELS, 149))
        self.assertIn("expected a 422", m.problem(201, answer([{}] * 152), "paths", LEVELS, 149))

    def test_a_truncated_breach_must_be_a_flagged_part(self):
        self.assertIsNone(m.problem(201, answer([{}] * 100, "maxPaths"), "paths", LEVELS, 149, "truncate"))
        self.assertIn("flagged", m.problem(201, answer([{}] * 100), "paths", LEVELS, 149, "truncate"))

    def test_an_unexpected_status_is_reported(self):
        self.assertIn("HTTP 500", m.problem(500, {"errorDescription": "boom"}, "paths", LEVELS, None))

    def test_summary_is_the_median_and_the_range_in_ms(self):
        self.assertEqual({"median_ms": 200.0, "min_ms": 100.0, "max_ms": 900.0}, m.summary([0.9, 0.1, 0.2]))


if __name__ == "__main__":
    unittest.main()
