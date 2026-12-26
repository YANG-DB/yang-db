"""Tests for multi_engine_disjoint.py that need no engine. Run by CI's "Build & test" job:
    python3 -m unittest discover -s docker/e2e -p 'test_multi_engine_disjoint.py'
"""
import json, operator, os, sys, unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import multi_engine_disjoint as m  # noqa: E402

OPERATORS = {">=": operator.ge, "<": operator.lt}


def holds(condition, value):
    """evaluates a slice's condition, such as `h.x >= 3 AND h.x < 7`"""
    return all(OPERATORS[op](value, int(bound)) for _, op, bound in (c.split() for c in condition.split(" AND ")))


def entity(tag, kind, id, **values):
    return {"eTag": [tag], "eType": kind, "id": id, "properties": [{"pType": k, "value": v} for k, v in values.items()]}


class MultiEngineDisjointTest(unittest.TestCase):
    def test_every_value_is_in_exactly_one_slice_also_outside_the_range(self):
        for parts in (2, 3, 7):
            conditions = m.slice_conditions("h.x", m.split_range(0, 100, parts))
            self.assertEqual(parts, len(conditions))
            for value in range(-5, 110):
                self.assertEqual(1, sum(holds(c, value) for c in conditions), f"{value} in {conditions}")

    def test_ranges_are_near_equal_and_one_part_has_no_inner_bound(self):
        self.assertEqual([33, 66], m.split_range(0, 100, 3))
        self.assertEqual([], m.split_range(0, 100, 1))
        self.assertEqual([], m.slice_conditions("h.x", []))

    def test_a_range_too_small_to_cut_is_refused(self):
        for low, high, parts in ((0, 2, 3), (0, 10, 0)):
            with self.assertRaises(ValueError):
                m.split_range(low, high, parts)

    def test_parts_that_add_up_are_exact_in_any_order(self):
        self.assertTrue(m.is_exact(m.compare(["a", "b", "c"], [["c"], ["b", "a"]])))

    def test_each_kind_of_difference_is_counted(self):
        self.assertEqual({"missing": 1, "unexpected": 1, "repeated": 1, "shared": 1},
                         m.compare(["a", "b", "c"], [["a", "a", "b"], ["b", "x"]]))

    def test_a_gap_hidden_by_a_repeat_is_not_exact(self):
        # three rows for three: a row count alone would pass
        self.assertFalse(m.is_exact(m.compare(["a", "b", "c"], [["a", "b"], ["b"]])))

    def test_nothing_to_compare_with_is_refused(self):
        with self.assertRaises(ValueError):
            m.compare([], [[]])

    def test_rows_of_reads_the_first_page_and_the_next_ones(self):
        page = {"assignments": [{"entities": [entity("n", "Dragon", "1")]}]}
        first = {"data": {"cursorResourceInfos": [{"pageResourceInfos": [{"data": page}]}]}}
        last = {"data": {"queryId": "q"}}
        self.assertEqual(2, len(m.rows_of([json.dumps(p) for p in (first, {"data": page}, last)])))

    def test_merge_keeps_a_shared_row_once(self):
        self.assertEqual(["a", "b", "c"], m.merge([["a", "b"], ["b", "c"]]))

    def test_a_saved_row_and_its_source_have_the_same_key_and_a_changed_value_another(self):
        source = {"id": 1, "name": "n", "weight": 2, "maxSpeed": 3, "distance": 4, "type": "Horse"}
        saved = {"id": "1", "tag": "h", "name": "n", "weight": "2", "maxSpeed": "3", "distance": "4"}
        self.assertEqual(m.horse_key(source), m.horse_key(saved))
        self.assertNotEqual(m.horse_key(source), m.horse_key({**saved, "weight": "5"}))

    def test_an_answer_key_ignores_order_and_its_identity_ignores_the_values(self):
        a, b = entity("a", "Dragon", "1", power="5", name="x"), entity("b", "Dragon", "2")
        relation = {"rTag": "f", "rID": "9"}
        key = m.answer_key({"entities": [a, b], "relationships": [relation]})
        self.assertEqual(key, m.answer_key({"entities": [b, a], "relationships": [relation]}))
        fewer = m.answer_key({"entities": [entity("a", "Dragon", "1", power="5"), b], "relationships": [relation]})
        self.assertNotEqual(key, fewer)
        self.assertEqual(m.identity(key), m.identity(fewer))

    def test_two_types_with_the_same_id_are_different_rows(self):
        self.assertNotEqual(m.identity(m.answer_key({"entities": [entity("n", "Dragon", "1")]})),
                            m.identity(m.answer_key({"entities": [entity("n", "Person", "1")]})))

    def test_cases_send_disjoint_queries_and_never_more_than_two_to_one_engine(self):
        cases = m.project_cases(["e1", "e2", "e3"], 600)
        self.assertEqual((["e1"], ["MATCH (h:Horse) RETURN *"]), cases["1 projection"])
        self.assertEqual(["e1", "e2", "e3"], cases["3 slices interleaved, 3 engines"][0])
        for engines, queries in cases.values():
            self.assertEqual(len(engines), len(queries))
            self.assertLessEqual(max(engines.count(e) for e in engines), 2)

    def test_the_or_query_joins_the_branches_sent_alone(self):
        cases = m.or_cases(["e1", "e2"])
        self.assertIn("h.distance < 100 OR (h.distance >= 400 AND h.distance < 500)", cases["2 branches, one OR query"][1][0])
        self.assertIn("WHERE h.distance >= 400 AND h.distance < 500 RETURN", cases["2 branches, 2 queries, 2 engines"][1][1])
        self.assertNotIn("3 branches, 3 queries, 3 engines", cases)  # two engines are not enough

    def test_summary_has_the_medians_and_the_worst_queue(self):
        runs = [{"seconds": s, "rows": 100, "cpu": {"os": s / 2}, "queue": q, "rejected": 1} for s, q in ((4, 0), (2, 7), (10, 1))]
        self.assertEqual({"seconds": 4, "min": 2, "max": 10, "rows": 100, "rows_per_second": 25, "cpu": {"os": 2.0},
                          "queue": 7, "rejected": 3}, m.summary(runs))


if __name__ == "__main__":
    unittest.main()
