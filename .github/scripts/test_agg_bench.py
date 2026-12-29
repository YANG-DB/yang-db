#!/usr/bin/env python3
"""Tests of docs/deploy/aws/smoke/agg_bench.py: the case table, the generated keys, percentiles, the check of each answer against an OpenSearch
aggregation, a refused syntax as a skip, and the results file. A small in-memory stand-in for OpenSearch and for the engine; nothing is started."""
import collections, contextlib, io, json, os, sys, tempfile, unittest
from unittest import mock

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
sys.path.insert(0, os.path.join(ROOT, "docs", "deploy", "aws", "smoke"))
import agg_bench as ab  # noqa: E402

N = 3000


def docs_of(n=N, bare=0):
    """n generated rows as OpenSearch documents (the key properties), and `bare` rows without them (the smoke's own Horse rows)."""
    out = [{"id": str(ab.FIRST_ID + i), **ab.key_values(i)} for i in range(n)]
    return out + [{"id": str(i)} for i in range(bare)]


def matches(doc, q):
    if "match_all" in q:
        return True
    if "bool" in q:
        return all(matches(doc, f) for f in q["bool"]["filter"])
    if "range" in q:
        (field, bounds), = q["range"].items()
        v = doc.get(field)
        return v is not None and all({"gte": v >= b, "lt": v < b}[op] for op, b in bounds.items())
    if "exists" in q:
        return q["exists"]["field"] in doc
    raise AssertionError(q)


class FakeDomain:
    """Answers _count and _search of an index of documents: composite (terms sources with missing_bucket, sum/avg/min/max sub-aggregations), cardinality, terms."""
    def __init__(self, docs, text_fields=()):
        self.docs, self.calls, self.text, self.mapped = docs, [], set(text_fields), {}

    def count(self, index, query=None):
        return len([d for d in self.docs if matches(d, (query or {"query": {"match_all": {}}})["query"])])

    def call(self, method, path, body=None):
        self.calls.append((method, path))
        hits = [d for d in self.docs if matches(d, (body or {}).get("query", {"match_all": {}}))]
        if path.endswith("/_count"):
            return 200, json.dumps({"count": len(hits)})
        if path.endswith("/_refresh"):
            return 200, "{}"
        if path.endswith("/_mapping"):
            taken = self.text & set(body["properties"])
            if taken:
                return 400, json.dumps({"error": {"reason": f"mapper [{min(taken)}] cannot be changed from type [text] to [integer]"}})
            self.mapped.update({k: v["type"] for k, v in body["properties"].items()})
            return 200, '{"acknowledged":true}'
        aggs, out = body["aggs"], {}
        fields = {a["field"] for spec in aggs.values() for a in spec.values() if "field" in a}
        if fields & self.text:   # what OpenSearch 2.19.7 answered for a key the load had mapped by itself
            return 400, json.dumps({"error": {"reason": f"Text fields are not optimised for operations that require per-document field data: set fielddata=true on [{min(fields & self.text)}]"}})
        for name, spec in aggs.items():
            if "composite" in spec:
                out[name] = self.composite(hits, spec)
            elif "cardinality" in spec:
                out[name] = {"value": len({d.get(spec["cardinality"]["field"]) for d in hits if spec["cardinality"]["field"] in d})}
            elif "terms" in spec:
                f = spec["terms"]["field"]
                c = collections.Counter(d[f] for d in hits if f in d).most_common(spec["terms"]["size"])
                out[name] = {"buckets": [{"key": k, "doc_count": v} for k, v in c]}
            else:
                out[name] = self.metric(hits, spec)
        return 200, json.dumps({"took": 3, "aggregations": out})

    @staticmethod
    def metric(hits, spec):
        (fn, args), = spec.items()
        vals = [d[args["field"]] for d in hits if args["field"] in d]
        return {"value": {"sum": sum(vals), "avg": sum(vals) / len(vals) if vals else None, "min": min(vals, default=None), "max": max(vals, default=None)}[fn]}

    def composite(self, hits, spec):
        comp = spec["composite"]
        fields = [next(iter(s.values()))["terms"]["field"] for s in comp["sources"]]
        names = [next(iter(s)) for s in comp["sources"]]
        groups = collections.defaultdict(list)
        for d in hits:
            groups[tuple(d.get(f) for f in fields)].append(d)
        order = sorted(groups, key=lambda k: tuple((x is not None, x) for x in k))
        after = comp.get("after")
        if after:
            cut = tuple(after[n] for n in names)
            order = [k for k in order if tuple((x is not None, x) for x in k) > tuple((x is not None, x) for x in cut)]
        page = order[:comp["size"]]
        buckets = [{"key": dict(zip(names, k)), "doc_count": len(groups[k]), **{n: self.metric(groups[k], s) for n, s in spec.get("aggs", {}).items()}} for k in page]
        return {"buckets": buckets, **({"after_key": buckets[-1]["key"]} if len(order) > len(page) else {})}


def table_page(columns, rows):
    return {"data": {"resultType": "table", "columns": columns, "rows": rows}}


class FakeEngine:
    """POST /query/cypher answers `solver(cypher)` = (rows, flag) or (status, message), paged by the page size; GET nextPageData gives the next page."""
    def __init__(self, solver):
        self.solver, self.queue, self.queries = solver, [], []

    def call(self, method, path, body=None, timeout=0):
        if method == "POST" and path == "/query/cypher":
            self.queries.append(body["query"])
            answer = self.solver(body["query"])
            if isinstance(answer[0], int):
                return answer[0], {"error": {"errorDescription": answer[1]}}
            rows, flag = answer
            size = body["createCursorRequest"]["createPageRequest"]["pageSize"]
            self.queue = [rows[i:i + size] for i in range(0, len(rows), size)] + [[]]
            self.flag, self.size = flag, size
            return 200, {"data": {"resourceId": "q", "cursorResourceInfos": [{"resourceId": "c", "pageResourceInfos": [{"data": self.page()["data"]}]}]}}
        return 200, self.page()

    def page(self):
        rows = self.queue.pop(0) if self.queue else []
        out = {"resultType": "table", "columns": ["k", "n"], "rows": rows}
        if self.flag:
            out["truncated"] = self.flag
        return {"data": out}


def solve(case, docs, scope="bench"):
    """The engine's answer of a case, computed from the documents by plain Python (independent of the reference code)."""
    rows = [d for d in docs if (scope != "bench" or d.get("k10", -1) >= 0) and (case["id"] not in ("count/filter", "count/filter-k10") or d.get("k1k", 99) < 10)]
    if case["kind"] == "total":
        return [[len(rows)]]
    key = case["keys"][0]
    fn = case["measures"][0]
    by = collections.defaultdict(list)
    for d in rows:
        by[d.get(key)].append(d)
    if fn.startswith("sum"):
        return [[k, sum(x["v"] for x in v)] for k, v in by.items()]
    return [[k, len(v)] for k, v in by.items()]


def ctx_for(docs, solver, **kw):
    return {"engine": FakeEngine(solver), "domain": FakeDomain(docs), "scope": "bench", "edges": True, "max_groups": 10, "reference": {}, **kw}


def case(cid):
    return next(c for c in ab.CASES if c["id"] == cid)


class CaseTable(unittest.TestCase):
    def test_ids_are_unique_and_every_case_is_complete(self):
        ids = [c["id"] for c in ab.CASES]
        self.assertEqual(len(ids), len(set(ids)))
        for c in ab.CASES:
            for key in ("id", "title", "slice", "kind", "cypher", "keys", "measures", "where"):
                self.assertIn(key, c, c["id"])
            self.assertIn(c["slice"], (1, 2, 3), c["id"])
            self.assertIn(c["kind"], ("total", "grouped", "topn", "paged", "maxgroups", "paths", "projection"), c["id"])
            self.assertIn("{where}", c["cypher"], c["id"])
            self.assertTrue(set(c["keys"]) <= set(ab.KEYS), c["id"])
            if c["kind"] in ("paths", "projection"):
                self.assertIn(c["compare"], ids)

    def test_keys_cover_the_required_cardinalities_with_one_uniform_and_one_skewed_key(self):
        self.assertEqual({10, 1000, 10000, 1000000}, {d for d, shape in ab.KEYS.values() if shape == "uniform"})
        self.assertEqual(["kskew"], [k for k, (d, shape) in ab.KEYS.items() if shape == "skewed"])
        grouped = {c["keys"][0] for c in ab.CASES if c["kind"] == "grouped" and len(c["keys"]) == 1 and c["id"].startswith("count/k")}
        self.assertEqual({"k10", "k1k", "k10k", "kskew"}, grouped)

    def test_the_million_group_case_must_hit_the_limit_and_the_slices_switch_cases_on(self):
        self.assertEqual("maxgroups", case("count/k1m-limit")["kind"])
        self.assertEqual({1}, {c["slice"] for c in ab.select(ab.CASES, {1})})
        self.assertTrue({c["id"] for c in ab.select(ab.CASES, {1})} < {c["id"] for c in ab.select(ab.CASES, {1, 2, 3})})
        self.assertTrue(all(c["id"].split("/")[0] in ("pushdown", "fold") for c in ab.select(ab.CASES, {2})))
        self.assertEqual({"sum", "avg", "min", "max", "distinct"}, {c["id"].split("/")[0] for c in ab.select(ab.CASES, {3})})

    def test_the_covered_cases_name_hops_pages_and_orderings(self):
        kinds = {c["kind"] for c in ab.CASES}
        self.assertTrue({"topn", "paged", "paths", "projection"} <= kinds)
        self.assertEqual({1, 2}, {c["hops"] for c in ab.CASES if c.get("hops")})
        self.assertTrue(all("ORDER BY n DESC LIMIT 10" in c["cypher"] for c in ab.CASES if c["kind"] == "topn"))

    def test_the_scope_adds_one_filter_to_the_cypher_and_to_the_reference(self):
        c = case("count/filter")
        self.assertIn("WHERE h.k1k < 10 AND h.k10 >= 0 RETURN", ab.cypher_of(c, "bench"))
        self.assertIn("WHERE h.k1k < 10 RETURN", ab.cypher_of(c, "all"))
        self.assertNotIn("WHERE", ab.cypher_of(case("count/all"), "all"))


class GeneratedKeys(unittest.TestCase):
    def test_the_uniform_keys_have_their_distinct_values_and_the_skewed_one_is_skewed(self):
        values = [ab.key_values(i) for i in range(20000)]
        for key, (distinct, shape) in ab.KEYS.items():
            got = {v[key] for v in values}
            self.assertLessEqual(len(got), distinct)
            if shape == "uniform":
                self.assertEqual(min(distinct, 20000), len(got), key)
        share = collections.Counter(v["kskew"] for v in values).most_common(1)[0][1] / 20000
        self.assertGreater(share, 0.05)
        self.assertEqual(ab.key_values(77), ab.key_values(77))

    def test_a_million_rows_give_a_million_groups_of_the_widest_key(self):
        self.assertEqual(1000000, len({ab.key_values(i)["k1m"] for i in range(1000000)}))

    def test_the_csv_has_a_header_a_row_each_and_ids_far_from_the_tutorial(self):
        lines = ab.rows_csv(5, 3).decode().splitlines()
        self.assertEqual('"id","name","k10","k1k","k10k","k1m","kskew","v"', lines[0])
        self.assertEqual(4, len(lines))
        self.assertTrue(lines[1].startswith(f'"{ab.FIRST_ID + 5}"'))
        self.assertEqual(4, len(ab.own_csv(0, 3).decode().splitlines()))
        self.assertIn('"Kingdom"', ab.origin_csv(0, 1).decode())

    def test_the_ontology_variant_adds_the_properties_and_keeps_the_input(self):
        dragons = {"ont": "Dragons", "entityTypes": [{"eType": "Horse", "properties": ["name"]}], "properties": [{"pType": "name", "name": "name", "type": "text"}]}
        o = ab.bench_ontology(dragons)
        self.assertEqual("DragonsAggBench", o["ont"])
        self.assertEqual(["name", "k10", "k1k", "k10k", "k1m", "kskew", "v"], o["entityTypes"][0]["properties"])
        self.assertEqual(["name"], dragons["entityTypes"][0]["properties"])


class Percentiles(unittest.TestCase):
    def test_p50_and_p95_are_nearest_rank_of_the_warm_runs(self):
        self.assertEqual({"p50": 20, "p95": 30}, ab.summarize([30, 10, 20]))
        self.assertEqual({"p50": 7, "p95": 7}, ab.summarize([7]))


class Reference(unittest.TestCase):
    def test_the_reference_groups_equal_a_plain_count_including_the_null_group(self):
        docs = docs_of(bare=5)
        groups, took, matched = ab.reference(FakeDomain(docs), case("count/k10"), "all")
        self.assertEqual(N + 5, matched)
        self.assertEqual(3, took // 1)
        self.assertEqual(N // 10, groups[(3,)][0])
        self.assertEqual(5, groups[(None,)][0])

    def test_the_composite_is_paged_and_the_scope_drops_the_other_rows(self):
        with mock.patch.object(ab, "COMPOSITE_PAGE", 7):
            groups, _, matched = ab.reference(FakeDomain(docs_of(bare=5)), case("count/k1k"), "bench")
        self.assertEqual(1000, len(groups))
        self.assertEqual(N, matched)
        self.assertNotIn((None,), groups)

    def test_sum_and_distinct_measures(self):
        docs = docs_of()
        groups, _, _ = ab.reference(FakeDomain(docs), case("sum/k10"), "bench")
        self.assertEqual(sum(d["v"] for d in docs if d["k10"] == 4), groups[(4,)][0])
        distinct, _, _ = ab.reference(FakeDomain(docs), case("distinct/k1k-by-k10"), "bench")
        self.assertEqual(len({d["k1k"] for d in docs if d["k10"] == 4}), distinct[(4,)][0])
        total, _, _ = ab.reference(FakeDomain(docs), case("sum/all"), "bench")
        self.assertEqual([sum(d["v"] for d in docs), sum(d["v"] for d in docs) / N, min(d["v"] for d in docs), max(d["v"] for d in docs)], total[()])


class Correctness(unittest.TestCase):
    def run_one(self, cid, solver=None, docs=None, **kw):
        docs = docs or docs_of(bare=4)
        c = case(cid)
        return ab.run_case(c, ctx_for(docs, solver or (lambda q: (solve(c, docs), None)), **kw))

    def test_a_right_answer_is_ok_with_cold_and_three_warm_runs_and_a_p50_and_p95(self):
        e = self.run_one("count/k10")
        self.assertEqual(("ok", True), (e["status"], e["correct"]))
        self.assertEqual(3, len(e["wall_ms"]["warm"]))
        self.assertTrue({"cold", "p50", "p95"} <= set(e["wall_ms"]))
        self.assertEqual((10, N), (e["groups_returned"], e["rows_matched"]))
        self.assertIsNone(e["engine_heap_peak"])
        self.assertIsNone(e["os_bytes_read"])

    def test_a_wrong_count_fails_the_case_loudly(self):
        c, docs = case("count/k10"), docs_of()
        rows = solve(c, docs)
        rows[3][1] += 1
        wrong = rows[3][0]
        e = self.run_one("count/k10", lambda q: (rows, None), docs)
        self.assertEqual(("failed", False), (e["status"], e["correct"]))
        self.assertIn("differs from OpenSearch", e["message"])
        self.assertIn(f"group ({wrong},)", e["message"])

    def test_a_missing_or_extra_group_fails(self):
        c, docs = case("count/k10"), docs_of()
        rows = solve(c, docs)
        for bad in (rows[1:], rows + [[99, 1]], rows + [rows[0]]):
            self.assertEqual("failed", self.run_one("count/k10", lambda q, b=bad: (b, None), docs)["status"])

    def test_the_total_and_filtered_and_sum_cases_are_checked(self):
        for cid in ("count/all", "count/filter", "count/filter-k10", "sum/k10"):
            self.assertEqual("ok", self.run_one(cid)["status"], cid)
        self.assertEqual("failed", self.run_one("count/all", lambda q: ([[N + 1]], None))["status"])

    def test_a_wrong_answer_in_a_warm_run_fails_too(self):
        c, docs, calls = case("count/k10"), docs_of(), []

        def solver(q):
            calls.append(1)
            rows = solve(c, docs)
            if len(calls) == 3:
                rows[0][1] -= 1
            return rows, None
        e = self.run_one("count/k10", solver, docs)
        self.assertEqual("failed", e["status"])

    def test_the_top_ten_is_checked_by_counts_and_each_rows_group(self):
        docs = docs_of()
        c = case("count/topn-kskew")
        full = sorted(solve(case("count/kskew") if False else {**c, "kind": "grouped"}, docs), key=lambda r: -r[1])
        self.assertEqual("ok", self.run_one("count/topn-kskew", lambda q: (full[:10], None), docs)["status"])
        self.assertEqual("failed", self.run_one("count/topn-kskew", lambda q: (full[1:11], None), docs)["status"])
        self.assertEqual("failed", self.run_one("count/topn-kskew", lambda q: ([[r[0] + 1, r[1]] for r in full[:10]], None), docs)["status"])

    def test_ties_may_pick_any_groups(self):
        docs = docs_of(2000)
        c = case("count/topn-k1k")
        rows = [[k, 2] for k in (7, 8, 9, 10, 11, 12, 13, 14, 15, 16)]   # every k1k group holds 2 of 2000 rows
        self.assertEqual("ok", self.run_one("count/topn-k1k", lambda q: (rows, None), docs)["status"])

    def test_the_paged_table_is_read_in_pages_and_equals_the_reference(self):
        docs, c = docs_of(2000), case("count/paged-k10k")
        e = self.run_one("count/paged-k10k", docs=docs)
        self.assertEqual(("ok", 2000), (e["status"], e["groups_returned"]))
        ctx = ctx_for(docs, lambda q: (solve(c, docs), None))
        ab.run_case(c, ctx)
        self.assertEqual(4 * 1, len(ctx["engine"].queries))
        self.assertEqual(2, ab.run_pages(ctx["engine"], "q", 1000)["pages"] - 1)

    def test_the_million_group_case_passes_with_a_flagged_partial_result_of_real_groups(self):
        docs = docs_of(2000)
        full = solve({**case("count/k1m-limit"), "kind": "grouped"}, docs)
        e = self.run_one("count/k1m-limit", lambda q: (full[:10], "maxGroups 10 reached: groups after the 10th are not returned"), docs)
        self.assertEqual("ok", e["status"])
        self.assertIn("maxGroups 10 reached", e["partial_flag"])
        self.assertTrue(e["partial_counts_exact"])

    def test_the_million_group_case_fails_when_not_flagged_or_when_it_returns_too_many_or_invented_groups(self):
        docs = docs_of(2000)
        full = solve({**case("count/k1m-limit"), "kind": "grouped"}, docs)
        self.assertEqual(2000, len(full))
        silent = self.run_one("count/k1m-limit", lambda q: (full[:10], None), docs)
        self.assertEqual("failed", silent["status"])
        self.assertIn("not flagged as partial", silent["message"])
        self.assertEqual("failed", self.run_one("count/k1m-limit", lambda q: (full[:11], "cut"), docs)["status"])
        self.assertEqual("failed", self.run_one("count/k1m-limit", lambda q: ([[-5, 1]], "cut"), docs)["status"])
        self.assertEqual("failed", self.run_one("count/k1m-limit", lambda q: ([[full[0][0], full[0][1] + 1]], "cut"), docs)["status"])

    def test_a_flag_on_a_case_that_fits_the_limit_fails(self):
        docs = docs_of()
        c = case("count/k10")
        self.assertEqual("failed", self.run_one("count/k10", lambda q: (solve(c, docs), "cut"), docs)["status"])

    def test_a_partial_result_with_inexact_counts_is_ok_but_says_so(self):
        docs = docs_of(2000)
        full = solve({**case("count/k1m-limit"), "kind": "grouped"}, docs)
        e = self.run_one("count/k1m-limit", lambda q: ([[full[0][0], full[0][1] - 1]], "cut"), docs)
        self.assertEqual(("ok", False), (e["status"], e["partial_counts_exact"]))


class Skipped(unittest.TestCase):
    def test_a_refused_syntax_is_skipped_with_the_engines_message_never_failed(self):
        for status in (400, 501):
            e = ab.run_case(case("count/k10"), ctx_for(docs_of(), lambda q, s=status: (s, "aggregate functions are not supported")))
            self.assertEqual("skipped", e["status"])
            self.assertEqual("not supported by this engine version: aggregate functions are not supported".split(":")[0], e["message"].split(":")[0])
            self.assertIn("aggregate functions are not supported", e["message"])
            self.assertIsNone(e["wall_ms"])

    def test_a_server_error_or_a_budget_refusal_is_a_failure(self):
        for status, text in ((500, "boom"), (422, "traversal budget maxGroups")):
            e = ab.run_case(case("count/k10"), ctx_for(docs_of(), lambda q, s=status, t=text: (s, t)))
            self.assertEqual("failed", e["status"], status)

    def test_a_refusal_with_a_success_status_is_recognised_by_its_words(self):
        engine = mock.Mock()
        engine.call.return_value = (200, {"error": {"errorCode": "SYNTAX", "errorDescription": "mismatched input 'count'"}})
        e = ab.run_case(case("count/k10"), {**ctx_for(docs_of(), None), "engine": engine})
        self.assertEqual("skipped", e["status"])
        engine.call.return_value = (200, {"error": {"errorCode": "X", "errorDescription": "index_not_found_exception"}})
        self.assertEqual("failed", ab.run_case(case("count/k10"), {**ctx_for(docs_of(), None), "engine": engine})["status"])

    def test_hop_cases_are_skipped_when_no_edges_were_loaded(self):
        e = ab.run_case(case("count/hop1"), ctx_for(docs_of(), None, edges=False))
        self.assertEqual("skipped", e["status"])
        self.assertIn("not measured", e["message"])


class LoadingDomain(FakeDomain):
    """An OpenSearch the engine loads into: a key that was not mapped before its first row becomes text, as the CSV load sends strings."""
    def __init__(self, persons=0):
        super().__init__([])
        self.persons, self.loaded = persons, []

    def call(self, method, path, body=None):
        if path in ("/person/_count", "/kingdom/_count"):
            return 200, json.dumps({"count": self.persons})
        return super().call(method, path, body)

    def load(self, engine, label, kind, make, n):
        self.loaded.append((label, n))
        if label == "Horse":
            self.docs = docs_of(n)
            self.text |= {k for k in [*ab.KEYS, "v"] if k not in self.mapped}


class LoadToCalibration(unittest.TestCase):
    """The path from the load to the calibration, with OpenSearch's own refusal of an aggregation on a text field (the 10,000,000-row AWS run)."""
    def dataset(self, domain, n=N, edges=False):
        with mock.patch.object(ab, "register"), mock.patch.object(ab, "load_chunks", side_effect=domain.load), contextlib.redirect_stdout(io.StringIO()):
            return ab.ensure_dataset(None, domain, n, edges)

    def test_the_keys_are_mapped_as_integers_before_the_load_so_the_calibration_reads_them(self):
        domain = LoadingDomain()
        out, problems = self.dataset(domain)
        self.assertEqual([], problems)
        self.assertEqual({k: "integer" for k in [*ab.KEYS, "v"]}, domain.mapped)
        self.assertEqual([10, 1000, N, N], [k["distinct_read"] for k in out["keys"]][:4])
        self.assertTrue(all(k["largest_group_share"] for k in out["keys"]))

    def test_a_refused_read_is_reported_with_its_status_and_reason_never_as_none_values_read(self):
        keys, problems = ab.calibrate(FakeDomain(docs_of(), text_fields=["k10"]), N)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("k10: ", problems[0])
        self.assertIn("HTTP 400", problems[0])
        self.assertIn("fielddata", problems[0])
        self.assertNotIn("None", problems[0])
        self.assertIsNone(keys[0]["distinct_read"])
        self.assertEqual(1000, keys[1]["distinct_read"], "the other keys are still read")

    def test_a_refused_row_count_raises_instead_of_loading_the_rows_again(self):
        domain = LoadingDomain()
        with mock.patch.object(domain, "call", side_effect=lambda method, path, body=None: (200, "{}") if method == "PUT" else (403, "no permissions for [indices:data/read/search]")):
            with self.assertRaisesRegex(RuntimeError, "HTTP 403: no permissions"):
                self.dataset(domain)
        self.assertEqual([], domain.loaded)

    def test_an_index_whose_keys_are_already_text_ends_the_run_before_the_load(self):
        domain = LoadingDomain()
        domain.text = {"k10"}
        with self.assertRaisesRegex(RuntimeError, "_mapping: HTTP 400: .*cannot be changed from type"):
            self.dataset(domain)
        self.assertEqual([], domain.loaded)

    def test_an_aggregation_the_role_may_not_run_ends_the_run_before_the_load(self):
        domain = LoadingDomain()
        real = domain.call
        with mock.patch.object(domain, "call", side_effect=lambda method, path, body=None: (403, "denied") if path.endswith("/_search") else real(method, path, body)):
            _, problems = self.dataset(domain)
        self.assertEqual(len(ab.KEYS), len(problems))
        self.assertTrue(all(p.startswith("before the load: ") and "HTTP 403: denied" in p for p in problems), problems)
        self.assertEqual([], domain.loaded)

    def test_the_ends_of_the_edges_are_loaded_only_when_the_run_has_none(self):
        empty, tutorial = LoadingDomain(), LoadingDomain(persons=8)
        out, _ = self.dataset(empty, edges=True)
        self.dataset(tutorial, edges=True)
        self.assertEqual([("Person", 100), ("Kingdom", 8), ("Horse", N), ("Own", N), ("OriginatedIn", N)], empty.loaded)
        self.assertEqual([("Horse", N), ("Own", N), ("OriginatedIn", N)], tutorial.loaded)
        self.assertEqual('"id","name"\n"0","Agg end 0"\n"1","Agg end 1"\n', ab.ends_csv(0, 2).decode())
        self.assertEqual([("Horse", N), ("Own", 2 * N), ("OriginatedIn", 2 * N)], [(p["label"], p["documents"]) for p in out["load_parts"]])

    def test_a_rerun_whose_edges_are_missing_or_cut_short_says_so_and_a_complete_one_goes_on(self):
        for own, origin, bad in ((2 * N, 2 * N, None), (0, 2 * N, "own holds 0"), (2 * N, N, f"originatedin holds {N}")):
            domain = FakeDomain(docs_of())
            real, counts = domain.call, {"/own/_count": own, "/originatedin/_count": origin}
            with mock.patch.object(domain, "call", side_effect=lambda m, p, b=None: (200, json.dumps({"count": counts[p]})) if p in counts else real(m, p, b)), \
                    mock.patch.object(ab, "register"):
                out, problems = ab.ensure_dataset(None, domain, N, True)
            self.assertEqual(bad is None, out["edges_loaded"])
            self.assertEqual([], problems) if bad is None else self.assertIn(bad, problems[0])

    def test_a_load_that_fails_in_its_edges_keeps_the_seconds_of_the_rows(self):
        domain = LoadingDomain(persons=8)
        load = domain.load

        def stop_at_own(engine, label, kind, make, n):
            if label == "Own":
                raise RuntimeError("load of Own: HTTP 500")
            load(engine, label, kind, make, n)
        domain.load = stop_at_own
        out, problems = self.dataset(domain, edges=True)
        self.assertEqual(["RuntimeError: load of Own: HTTP 500"], problems)
        self.assertEqual(["Horse"], [p["label"] for p in out["load_parts"]])

    def test_the_names_and_limits_the_smoke_scripts_repeat_are_the_benchmarks(self):
        self.assertTrue(ab.sc.smoke_owned_index(ab.PROJECTION_INDEX))
        with open(os.path.join(ROOT, "docs", "deploy", "aws", "smoke", "smoke.sh")) as f:
            self.assertIn(f'"$AGG_ROWS" -le {ab.HOP_MAX_ROWS} ]', f.read())

    def test_the_load_speed_is_the_horse_rows_alone_and_the_edges_have_their_own_seconds(self):
        clock = iter([0, 10, 10, 60, 60, 90])   # Horse 10 s, Own 50 s, OriginatedIn 30 s
        with mock.patch.object(ab.time, "time", lambda: next(clock)):
            out, _ = self.dataset(LoadingDomain(persons=8), edges=True)
        self.assertEqual((90, N // 10), (out["load_seconds"], out["load_rows_per_second"]))
        self.assertEqual([10, 50, 30], [p["seconds"] for p in out["load_parts"]])

    def test_main_reports_the_refusal_and_the_rows_in_the_index(self):
        d = tempfile.mkdtemp()
        out = os.path.join(d, "results.json")
        for text, rows in (((), N + 3), (["k10"], None)):
            domain = FakeDomain(docs_of(bare=3), text_fields=text)
            with mock.patch.object(ab, "register"), contextlib.redirect_stdout(io.StringIO()):
                code = ab.main(["--local-opensearch", "http://x", "--rows", str(N), "--cases", "count/k10", "--results-json", out],
                               engine=FakeEngine(lambda q: (400, "not supported")), domain=domain)
            with open(out) as f:
                bench = json.load(f)["agg_bench"]
            self.assertEqual((1 if text else 0, rows), (code, bench["index_rows"]))
        self.assertIn("HTTP 400", bench["cases"][0]["message"])


class Projection(unittest.TestCase):
    """The projection cases count the saved rows in the index the engine writes for this ontology."""
    class Engine:
        def call(self, method, path, body=None, timeout=0):
            return 200, {"data": {"resourceId": "q1", "state": "done"}}

    class Domain(FakeDomain):
        def __init__(self, docs, saved):
            super().__init__(docs)
            self.saved = saved

        def call(self, method, path, body=None):
            if path.startswith("/projection_"):
                if not path.startswith("/projection_dragonsaggbench/"):
                    return 404, "index_not_found_exception"
                return 200, json.dumps({"count": self.saved})
            return super().call(method, path, body)

    def test_a_projection_that_saved_every_row_is_ok_and_one_that_did_not_fails(self):
        docs = docs_of()
        for saved, status in ((N, "ok"), (N - 1, "failed")):
            e = ab.run_case(case("compare/hop1-projection"), {**ctx_for(docs, None), "engine": self.Engine(), "domain": self.Domain(docs, saved)})
            self.assertEqual((status, saved), (e["status"], e["comparator_rows"]), e["message"])
        self.assertIn(f"rows saved {N - 1}", e["message"])


class Main(unittest.TestCase):
    def go(self, solver, extra=()):
        docs = docs_of(bare=3)
        d = tempfile.mkdtemp()
        out = os.path.join(d, "results.json")
        with open(out, "w") as f:
            json.dump({"checks": {"passed": 3}}, f)
        with mock.patch.object(ab, "ensure_dataset", return_value=({"load_seconds": 1.0, "edges_loaded": True, "keys": []}, [])):
            with contextlib.redirect_stdout(io.StringIO()) as printed:
                code = ab.main(["--local-opensearch", "http://x", "--rows", str(N), "--slices", "1", "--cases", "count/all,count/k10", "--results-json", out,
                                "--summary", os.path.join(d, "summary.md"), *extra], engine=FakeEngine(solver), domain=FakeDomain(docs))
        with open(out) as f, open(os.path.join(d, "summary.md")) as g:
            return code, json.load(f), printed.getvalue(), g.read()

    def test_results_are_added_under_agg_bench_and_the_exit_code_is_zero(self):
        docs = docs_of(bare=3)
        code, results, printed, summary = self.go(lambda q: (solve(case("count/all" if "count(*) AS n" in q and "h.k10 AS" not in q else "count/k10"), docs), None))
        self.assertEqual(0, code)
        self.assertEqual({"passed": 3}, results["checks"])
        bench = results["agg_bench"]
        self.assertEqual(["count/all", "count/k10"], [c["id"] for c in bench["cases"]])
        self.assertEqual(N + 3, bench["index_rows"])
        self.assertIn("engine heap peak", bench["not_measured"])
        self.assertIn("| count/k10 | 1 | ok |", summary)

    def test_the_results_file_holds_the_cases_so_far_while_the_run_goes_on(self):
        seen, real = [], ab.write_results

        def spy(path, result, partial=False):
            real(path, result, partial)
            with open(path) as f:
                out = json.load(f)
            seen.append((out["agg_bench"].get("partial"), [c["id"] for c in out["agg_bench"]["cases"]], out["checks"]))
        with mock.patch.object(ab, "write_results", spy):
            self.go(lambda q: (400, "not supported"))
        both, kept = ["count/all", "count/k10"], {"passed": 3}
        self.assertEqual([(True, [], kept), (True, both[:1], kept), (True, both, kept), (None, both, kept)], seen)

    def test_a_mismatch_exits_one_and_a_refusal_exits_zero(self):
        code, results, _, _ = self.go(lambda q: ([[0]], None))
        self.assertEqual(1, code)
        self.assertEqual("failed", results["agg_bench"]["cases"][0]["status"])
        code, results, _, summary = self.go(lambda q: (400, "not supported"))
        self.assertEqual(0, code)
        self.assertEqual({"skipped"}, {c["status"] for c in results["agg_bench"]["cases"]})
        self.assertIn("not supported by this engine version", summary)

    def test_a_failed_dataset_is_one_failed_entry_and_no_case_runs(self):
        with mock.patch.object(ab, "ensure_dataset", return_value=({}, ["k1m: 5 distinct values read, 1000000 expected"])):
            with contextlib.redirect_stdout(io.StringIO()):
                engine = FakeEngine(lambda q: ([], None))
                code = ab.main(["--local-opensearch", "http://x", "--rows", "10"], engine=engine, domain=FakeDomain(docs_of()))
        self.assertEqual(1, code)
        self.assertEqual([], engine.queries)

    def test_the_list_and_bad_arguments(self):
        with contextlib.redirect_stdout(io.StringIO()) as out:
            self.assertEqual(0, ab.main(["--list"]))
        self.assertIn("count/k1m-limit", out.getvalue())
        for bad in (["--local-opensearch", "http://x"], ["--local-opensearch", "http://x", "--rows", "5", "--cases", "nope"], ["--rows", "5"]):
            with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                ab.main(bad)


class IdsAboveTheLoad(unittest.TestCase):
    """The benchmark's ids never meet the ids of the normal load before it (10,000,000 .. 10,000,000 + rows - 1)."""

    def test_the_first_id_is_the_next_billion_above_the_last_id_of_the_load_and_never_below_the_old_one(self):
        self.assertEqual(1_000_000_000, ab.first_id_above(0))
        self.assertEqual(1_000_000_000, ab.first_id_above(1_000_000), "every earlier run keeps its ids")
        self.assertEqual(1_000_000_000, ab.first_id_above(100_000_000))
        self.assertEqual(1_000_000_000, ab.first_id_above(990_000_000), "the load's last id is 999,999,999")
        self.assertEqual(2_000_000_000, ab.first_id_above(990_000_001), "its last id is 1,000,000,000")
        self.assertEqual(2_000_000_000, ab.first_id_above(1_400_000_000), "the 100 GB load ends at 1,409,999,999")
        self.assertEqual(3_000_000_000, ab.first_id_above(2_000_000_000))
        with self.assertRaises(ValueError):
            ab.first_id_above(-1)

    def test_no_id_of_any_load_size_is_inside_the_benchmarks_range(self):
        for rows in (1, 999_999, 990_000_000, 990_000_001, 1_400_000_000, 5_600_000_000):
            load_last = ab.LOAD_FIRST_ID + rows - 1
            self.assertGreater(ab.first_id_above(rows), load_last, rows)

    def test_the_generated_rows_and_edges_use_the_base_they_are_given(self):
        base = 2_000_000_000
        lines = ab.rows_csv(5, 3, base).decode().splitlines()
        self.assertTrue(lines[1].startswith(f'"{base + 5}",'))
        self.assertIn(f'"{base + 0}","Horse"', ab.own_csv(0, 1, base).decode())
        self.assertIn(f'"{base + 0}","Horse"', ab.origin_csv(0, 1, base).decode())
        self.assertTrue(ab.rows_csv(5, 3).decode().splitlines()[1].startswith(f'"{ab.FIRST_ID + 5}",'), "no base: the old ids")

    def test_ensure_dataset_loads_every_kind_with_the_base_and_main_passes_it_on(self):
        sent = []
        with mock.patch.object(ab, "register"), mock.patch.object(ab, "calibrate", return_value=([], [])), \
                mock.patch.object(ab, "load_chunks", side_effect=lambda engine, label, kind, make, n: sent.append((label, make(0, 1).decode()))), \
                contextlib.redirect_stdout(io.StringIO()):
            ab.ensure_dataset(None, LoadingDomain(persons=8), 1, True, 4_000_000_000)
        self.assertEqual(["Horse", "Own", "OriginatedIn"], [l for l, _ in sent])
        self.assertTrue(all('"4000000000"' in text for _, text in sent), sent)
        seen = []
        with mock.patch.object(ab, "ensure_dataset", side_effect=lambda engine, domain, n, edges, base=None: (seen.append(base), ({"keys": []}, []))[1]):
            with contextlib.redirect_stdout(io.StringIO()):
                ab.main(["--local-opensearch", "http://x", "--rows", "10", "--slices", "1", "--cases", "count/all", "--load-rows", "1400000000"],
                        engine=FakeEngine(lambda q: ([[0]], None)), domain=FakeDomain(docs_of()))
                ab.main(["--local-opensearch", "http://x", "--rows", "10", "--slices", "1", "--cases", "count/all"],
                        engine=FakeEngine(lambda q: ([[0]], None)), domain=FakeDomain(docs_of()))
        self.assertEqual([2_000_000_000, 1_000_000_000], seen)

    def test_a_first_id_inside_the_loads_range_is_refused_and_the_results_record_the_first_id(self):
        for bad in (["--load-rows", "1400000000", "--first-id", "1000000000"], ["--load-rows", "-1"]):
            with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                ab.main(["--local-opensearch", "http://x", "--rows", "10", *bad])
        d = tempfile.mkdtemp()
        out = os.path.join(d, "results.json")
        with open(out, "w") as f:
            json.dump({"checks": {"passed": 1}}, f)
        with mock.patch.object(ab, "ensure_dataset", return_value=({"keys": []}, [])), contextlib.redirect_stdout(io.StringIO()):
            ab.main(["--local-opensearch", "http://x", "--rows", "10", "--slices", "1", "--cases", "count/all", "--load-rows", "1400000000", "--results-json", out],
                    engine=FakeEngine(lambda q: ([[0]], None)), domain=FakeDomain(docs_of()))
        with open(out) as f:
            self.assertEqual(2_000_000_000, json.load(f)["agg_bench"]["first_id"])


class Calibration(unittest.TestCase):
    def test_a_key_with_too_few_distinct_values_or_a_wrong_row_count_is_a_problem(self):
        keys, problems = ab.calibrate(FakeDomain(docs_of()), N)
        self.assertEqual([], problems)
        self.assertEqual(5, len(keys))
        self.assertGreater(keys[-1]["largest_group_share"], 0.05)
        docs = docs_of()
        for d in docs:
            d["k1k"] = d["k1k"] % 5
        _, problems = ab.calibrate(FakeDomain(docs), N)
        self.assertTrue(any(p.startswith("k1k") for p in problems))
        _, problems = ab.calibrate(FakeDomain(docs_of()), N + 1)
        self.assertTrue(any("rows with k10" in p for p in problems))


if __name__ == "__main__":
    unittest.main()
