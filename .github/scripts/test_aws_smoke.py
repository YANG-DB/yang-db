#!/usr/bin/env python3
"""Tests for the AWS smoke test (.github/workflows/aws-smoke.yml, docs/deploy/aws/smoke/). None needs AWS.

The workflow creates an Amazon OpenSearch Service domain, which costs money, so the first group pins that it can only
be started by hand, needs the approved environment, and always deletes the domain. The rest run the scripts against a
fake `aws` command and a local stub server.

    python3 -m unittest discover -s .github/scripts -p 'test_aws_smoke.py'
"""
import http.server, os, re, urllib.error, shutil, stat, subprocess, sys, tempfile, threading, unittest

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
WORKFLOW = os.path.join(ROOT, ".github", "workflows", "aws-smoke.yml")
SMOKE = os.path.join(ROOT, "docs", "deploy", "aws", "smoke")
SMOKE_SH = os.path.join(SMOKE, "smoke.sh")
SCRIPTS = [os.path.join(SMOKE, "smoke.sh"), os.path.join(SMOKE, "teardown.sh")]


def workflow_text():
    with open(WORKFLOW) as f:
        return f.read()


def top_level_block(text, key):
    """The lines under a top-level `key:` (indented), without needing a YAML parser."""
    lines, out, inside = text.splitlines(), [], False
    for line in lines:
        if re.match(rf"^{re.escape(key)}:", line):
            inside = True
            continue
        if inside:
            if line and not line.startswith((" ", "#")):
                break
            out.append(line)
    return out


class WorkflowCannotSpendMoneyByAccident(unittest.TestCase):
    def test_workflow_dispatch_is_the_only_trigger(self):
        triggers = [l.strip().rstrip(":") for l in top_level_block(workflow_text(), "on") if re.match(r"^  \S", l)]
        self.assertEqual(["workflow_dispatch"], triggers)

    def test_no_pull_request_or_push_or_schedule_anywhere(self):
        text = workflow_text()
        for word in ("pull_request", "push:", "schedule", "workflow_run", "pull_request_target"):
            code = "\n".join(l for l in text.splitlines() if not l.lstrip().startswith("#"))
            self.assertNotIn(word, code, word)

    def test_version_input_defaults_to_2_19(self):
        text = workflow_text()
        self.assertIn("opensearch_version:", text)
        self.assertRegex(text, r'default: "2\.19"')

    def test_job_needs_the_approved_environment_and_has_a_timeout(self):
        text = workflow_text()
        self.assertRegex(text, r"(?m)^    environment: aws-smoke$")
        self.assertRegex(text, r"(?m)^    timeout-minutes: 120$")

    def test_permissions_are_oidc_and_read_only(self):
        block = [l.strip() for l in top_level_block(workflow_text(), "permissions") if l.strip()]
        self.assertEqual(["id-token: write", "contents: read"], block)

    def test_role_comes_from_the_secret_and_the_action_is_pinned_to_a_commit(self):
        text = workflow_text()
        self.assertIn("role-to-assume: ${{ secrets.AWS_SMOKE_ROLE_ARN }}", text)
        self.assertNotIn("vars.AWS_SMOKE_ROLE_ARN", text)  # a variable is printed in the public log; a secret is masked
        self.assertIn("MVN: mvn", text)  # mvn_retry.sh needs it
        for use in re.findall(r"uses: (aws-actions/\S+)", text):
            self.assertRegex(use, r"@[0-9a-f]{40}$", use)

    def test_last_step_always_deletes_the_domain(self):
        steps = re.split(r"(?m)^      - ", workflow_text())
        last = steps[-1]
        self.assertIn("if: always()", last)
        self.assertIn("teardown.sh", last)

    def test_the_domain_is_deleted_with_fresh_credentials(self):
        text = workflow_text()
        self.assertLess(text.rindex("configure-aws-credentials"), text.index("teardown.sh"))

    def test_no_secret_value_is_written_in_the_workflow(self):
        text = workflow_text()
        self.assertNotRegex(text, r"AKIA[0-9A-Z]{16}")
        self.assertEqual(set(), set(re.findall(r"secrets\.(\w+)", text)) - {"AWS_SMOKE_ROLE_ARN"})  # only the role ARN


class Scripts(unittest.TestCase):
    def test_access_policy_is_one_line(self):
        # CreateDomain checks accessPolicies against the pattern ".*", which does not match a line break (the first
        # real run failed on a multi-line policy): the script must compact the file it passes with file://
        text = open(SMOKE_SH).read()
        m = re.search(r"python3 -c '([^']+)' \"\$policy\"\)", text)
        self.assertIn('--access-policies "$policy_json"', text)  # a string, so $(...) strips a trailing newline
        self.assertIsNotNone(m, "smoke.sh no longer compacts the access policy")
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False) as f:
            f.write('{\n  "Version": "2012-10-17",\n  "Statement": [\n    {"Effect": "Allow"}\n  ]\n}\n')
        try:
            r = subprocess.run(["python3", "-c", m.group(1), f.name], capture_output=True, text=True)
        finally:
            os.unlink(f.name)
        self.assertEqual(0, r.returncode, r.stderr)
        # exactly this text: no line break anywhere, the last one included (the second real run failed on it)
        self.assertEqual('{"Version":"2012-10-17","Statement":[{"Effect":"Allow"}]}', r.stdout)

    def test_bash_syntax(self):
        for s in SCRIPTS:
            r = subprocess.run(["bash", "-n", s], capture_output=True, text=True)
            self.assertEqual(0, r.returncode, r.stderr)

    @unittest.skipUnless(shutil.which("shellcheck"), "shellcheck is not installed")
    def test_shellcheck(self):
        r = subprocess.run(["shellcheck"] + SCRIPTS, capture_output=True, text=True)
        self.assertEqual(0, r.returncode, r.stdout)

    def test_no_tabs_and_scripts_are_executable(self):
        for s in SCRIPTS + [os.path.join(SMOKE, "smoke_checks.py"), os.path.join(SMOKE, "sigv4_call.py")]:
            with open(s) as f:
                self.assertNotIn("\t", f.read(), s)
        for s in SCRIPTS:
            self.assertTrue(os.stat(s).st_mode & stat.S_IXUSR, s)


class HopExpectations(unittest.TestCase):
    """The first full run (2026-12-10) failed both one-hop checks: the domain stores every CSV edge, the engine answers only
    edges whose two vertices exist (83 and 96), and the check compared the engine with the stored count."""
    def load(self):
        # smoke_checks must import without botocore: the CI rehearsal runs it on a plain OpenSearch
        sys.path[:0] = [SMOKE, os.path.join(ROOT, "docker", "e2e")]
        try:
            import smoke_checks
        finally:
            del sys.path[:2]
        return smoke_checks

    def test_expected_counts_are_the_edges_with_both_vertices(self):
        sc = self.load()
        got = {h[0]: sc.edges_with_both_ends(*h[5:]) for h in sc.HOPS}
        self.assertEqual({"MemberOf, Person to Guild": 83, "Own, Person to Dragon": 96}, got)

    def test_the_tutorial_csv_does_hold_dangling_edges(self):
        sc = self.load()
        edge_rows = {"MembersOfGuilds.csv": 551, "OwnsDragon.csv": 963}
        for h in sc.HOPS:
            self.assertLess(sc.edges_with_both_ends(*h[5:]), edge_rows[h[5]], h[0])


class Rehearsal(unittest.TestCase):
    """smoke_checks.py --local-opensearch: the same checks on a plain OpenSearch (the Docker e2e job), no signing."""
    def start(self):
        class H(http.server.BaseHTTPRequestHandler):
            def _send(self, code, body):
                self.send_response(code); self.end_headers(); self.wfile.write(body.encode())

            def do_POST(self):
                n = int(self.headers.get("Content-Length") or 0)
                self.rfile.read(n)
                self._send(200 if self.path == "/person/_count" else 404, '{"count": 7}' if self.path == "/person/_count" else "no")

            def do_GET(self):
                self._send(404, "missing")

            def log_message(self, *a):
                pass
        srv = http.server.HTTPServer(("127.0.0.1", 0), H)
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        self.addCleanup(srv.shutdown)
        return f"http://127.0.0.1:{srv.server_address[1]}"

    def sc(self):
        return HopExpectations().load()

    def test_local_domain_counts_without_signing_and_reports_an_error_status(self):
        sc = self.sc()
        d = sc.Domain(None, None, self.start())
        self.assertTrue(d.local)
        self.assertEqual(7, d.count("person"))
        self.assertEqual("HTTP 404", d.count("dragon"))
        self.assertEqual((404, "missing"), d.call("GET", "/x"))

    def test_exactly_one_of_endpoint_and_local_opensearch(self):
        sc = self.sc()
        for argv in ([], ["--endpoint", "e.example", "--local-opensearch", "http://localhost:9200"]):
            with self.assertRaises(SystemExit) as c:
                sc.main(argv)
            self.assertEqual(2, c.exception.code, argv)

    def test_ci_runs_the_rehearsal_in_the_docker_job(self):
        ci = open(os.path.join(ROOT, ".github", "workflows", "ci.yml")).read()
        self.assertIn("smoke_checks.py --local-opensearch http://localhost:9200", ci)
        self.assertLess(ci.index("doc_queries.py --load --reset"), ci.index("smoke_checks.py --local-opensearch"))
        self.assertLess(ci.index("smoke_checks.py --local-opensearch"), ci.index("auth_e2e.py"))  # before the auth-on restart


class ProductionChecks(unittest.TestCase):
    """The production rows: latency, concurrency, restart, settings, the service probe, credential renewal."""
    def sc(self):
        sc = HopExpectations().load()
        sc.rows.clear(); sc.forbidden.clear()
        return sc

    class FakeDomain:
        def __init__(self, handler=None, counts=None):
            self.handler, self.counts = handler or (lambda m, p, b: (200, "{}")), counts or {}
            self.calls = []

        def call(self, method, path, body=None):
            self.calls.append((method, path))
            return self.handler(method, path, body)

        def count(self, index, query=None):
            return self.counts.get(index, 3)

    def verdicts(self, sc):
        return {r[0]: r[3] for r in sc.rows}

    def test_percentile_is_nearest_rank(self):
        sc = self.sc()
        self.assertEqual(50, sc.percentile(list(range(1, 101)), 50))
        self.assertEqual(95, sc.percentile(list(range(1, 101)), 95))
        self.assertEqual(7, sc.percentile([7], 95))
        self.assertEqual(3, sc.percentile([3, 1, 2], 95))

    def test_latency_adds_three_info_rows_and_runs_each_query_n_times(self):
        sc = self.sc()
        seen = []
        sc.engine_run = lambda fuse, cypher, **k: seen.append(cypher) or ({}, 0, {})
        sc.check_latency("f", None, runs=4)
        self.assertEqual(12, len(seen))
        self.assertEqual(["info"] * 3, [r[3] for r in sc.rows])
        self.assertTrue(all("p50" in r[2] and "p95" in r[2] for r in sc.rows))

    def test_concurrency_passes_when_every_answer_is_right_and_fails_when_one_is_not(self):
        sc = self.sc()
        want = sc.edges_with_both_ends(*sc.HOPS[0][5:])
        sc.engine_run = lambda *a, **k: ({}, want, {})
        sc.engine_http = lambda m, u, b=None, t=0: {"data": {"cursorResourceInfos": [{"resourceId": "1"}]}}
        sc.check_concurrency("f", None, workers=3, per_worker=2)
        self.assertEqual(["pass", "pass"], [r[3] for r in sc.rows])
        sc.rows.clear()
        answers = iter([want] * 5 + [want - 1])
        sc.engine_run = lambda *a, **k: ({}, next(answers), {})
        sc.check_concurrency("f", None, workers=3, per_worker=2)
        self.assertEqual("FAIL", sc.rows[0][3])
        self.assertIn("5 of 6 right", sc.rows[0][2])

    def test_an_answer_holding_an_error_is_an_error_not_zero_rows(self):
        # Q48: the engine sent a failed run as 2xx with the error inside and no rows; the row counted it as 0
        sc = self.sc()
        failed = {"data": {"error": {"errorCode": "Query",
                                     "errorDescription": "failed building the cursor request forwardPaths: zip file closed"}}}
        sc.engine_http = lambda m, u, b=None, t=0: failed
        with self.assertRaises(sc.EngineError) as raised:
            sc.engine_run("f", "MATCH (a:Person) RETURN *")
        self.assertIn("zip file closed", str(raised.exception))
        sc.engine_http = lambda m, u, b=None, t=0: {"data": {"error": None, "rType": "MemberOf", "rID": "r1"}}
        self.assertEqual(1, sc.engine_run("f", "MATCH (a:Person) RETURN *")[1])
        sc.engine_http = lambda m, u, b=None, t=0: failed
        sc.check_concurrency("f", None, workers=2, per_worker=1)
        self.assertEqual("FAIL", sc.rows[0][3])
        self.assertIn("EngineError", sc.rows[0][2])
        self.assertNotIn("{0:", sc.rows[0][2])

    def test_restart_waits_for_health_checks_what_survived_and_does_not_judge_the_old_cursor(self):
        sc = self.sc()
        sc.engine_healthy = lambda fuse, timeout=300: 12
        sc.engine_run = lambda *a, **k: ({"Dragon": 3}, 0, {})

        def http(m, u, b=None, t=0):
            if "nextPageData" in u:
                raise sc.urllib.error.HTTPError(u, 404, "no cursor", {}, None)
            return {"data": {"cursorResourceInfos": [{"resourceId": "1"}]}}
        sc.engine_http = http
        sc.check_restart("f", self.FakeDomain(), "true")
        v = self.verdicts(sc)
        self.assertEqual("pass", v["restart the engine: it is healthy again after"])
        self.assertEqual("pass", v["count of Dragon after the restart"])
        self.assertEqual("pass", v["a new query with a cursor after the restart"])
        old = [r for r in sc.rows if r[0].startswith("the cursor made before the restart")][0]
        self.assertEqual(("info", "HTTP 404"), (old[3], old[2]))

    def test_restart_that_never_comes_back_fails_and_stops(self):
        sc = self.sc()
        sc.engine_healthy = lambda fuse, timeout=300: None
        sc.check_restart("f", self.FakeDomain(), "true", timeout=1)
        self.assertEqual(["FAIL"], [r[3] for r in sc.rows])

    def test_service_probe_reports_a_refused_codec_without_failing_and_deletes_every_probe_index(self):
        sc = self.sc()

        def handler(m, p, b):
            if m == "PUT" and "zstd_no_dict" not in p and "zstd" in p:
                return 400, '{"error": {"reason": "unknown codec zstd"}}'
            if m == "PUT":
                return 200, "{}"
            if m == "GET" and p.endswith("/_settings"):
                return 200, '{"i": {"settings": {"index": {"codec": "x", "number_of_shards": "2", "number_of_replicas": "0"}}}}'
            if m == "GET" and "_nodes/stats" in p:
                return 200, '{"nodes": {"n1": {"thread_pool": {"write": {"rejected": 3}, "search": {"rejected": 0}}}, "n2": {"thread_pool": {"write": {"rejected": 4}, "search": {"rejected": 1}}}}}'
            return 200, ""
        d = self.FakeDomain(handler)
        sc.probe_service(d)
        self.assertEqual(7, [r for r in sc.rows if r[0].startswith("write thread pool")][0][2])
        self.assertEqual(1, [r for r in sc.rows if r[0].startswith("search thread pool")][0][2])
        self.assertFalse([r for r in sc.rows if r[3] == "FAIL"])
        self.assertTrue(any("refused, HTTP 400: unknown codec zstd" in r[2] for r in sc.rows))
        deleted = {p for m, p in d.calls if m == "DELETE"}
        self.assertEqual({f"/smoke_probe_{c}" for c in sc.CODECS}, deleted)

    def test_probe_calls_carry_no_filter_path_and_count_leftover_indices_by_name(self):
        sc = self.sc()

        def run(cat_answer):
            def handler(m, p, b):
                if m == "GET" and "_cat/indices" in p:
                    return 200, cat_answer
                if m == "GET" and p.endswith("/_settings"):
                    return 200, '{"i": {"settings": {"index": {"codec": "x", "number_of_shards": "2", "number_of_replicas": "0"}}}}'
                if m == "GET" and "_nodes/stats" in p:
                    return 200, '{"nodes": {}}'
                return 200, "{}"
            d = self.FakeDomain(handler)
            sc.rows.clear()
            sc.probe_service(d)
            return d, [r for r in sc.rows if r[0].startswith("throw-away")][0][2]
        d, left = run("[]")  # the JSON an empty answer comes as; counting words used to read it as one index
        self.assertEqual("none", left)
        self.assertFalse([p for m, p in d.calls if "filter_path" in p or "*" in p])
        self.assertEqual("smoke_probe_zstd", run('[{"index": "smoke_probe_zstd"}, {"index": "dragon"}]')[1])

    def test_credential_renewal_renews_once_and_fails_when_a_query_stops_answering(self):
        sc = self.sc()
        marks = []
        sc.engine_run = lambda *a, **k: ({"Kingdom": 8}, 0, {})
        sc.check_credential_renewal("f", None, 0.0005, 0, "echo renewed", step_seconds=0.01)
        self.assertEqual("pass", sc.rows[-1][3])
        sc.rows.clear()
        def broken(*a, **k):
            raise RuntimeError("HTTP 403 expired token")
        sc.engine_run = broken
        sc.check_credential_renewal("f", None, 0.0005, 0, "true", step_seconds=0.01)
        self.assertEqual("FAIL", sc.rows[-1][3])
        self.assertIn("first failure", sc.rows[-1][2])

    def test_phase_refresh_needs_a_renew_command(self):
        sc = self.sc()
        with self.assertRaises(SystemExit) as c:
            sc.main(["--endpoint", "e.example", "--region", "us-east-2", "--phase", "refresh"])
        self.assertEqual(2, c.exception.code)

    def test_workflow_runs_the_production_checks_in_the_right_order(self):
        w = workflow_text()
        self.assertIn('--restart-cmd "docker restart yangdb-smoke"', w)
        order = [w.index(x) for x in ("smoke_checks.py --endpoint", "--phase probe", "--phase refresh", "teardown.sh")]
        self.assertEqual(sorted(order), order)
        self.assertIn("credential_renewal:", w)
        self.assertRegex(w, r"credential_renewal:\n\s+description:.*\n\s+required: false\n\s+type: boolean\n\s+default: true")
        # the refresh step logs in again first: the first credentials are about to age out
        self.assertLess(w.index("about to age out"), w.index("--phase refresh"))

    def test_ci_rehearsal_includes_the_restart_and_the_probe(self):
        ci = open(os.path.join(ROOT, ".github", "workflows", "ci.yml")).read()
        self.assertIn('--restart-cmd "docker restart dragons-graph"', ci)
        self.assertIn("--phase probe", ci)

    def test_versions_2_19_3_9_and_3_10_are_valid_versions(self):
        script = open(SCRIPTS[0]).read()
        pattern = re.search(r'\[\[ "\$VERSION" =~ (\^.*\$) \]\]', script).group(1)
        for ok in ("2.19", "3.9", "3.10"):
            self.assertRegex(ok, pattern)


class BulkAndMinimalRole(unittest.TestCase):
    def sc(self):
        sc = HopExpectations().load()
        sc.rows.clear(); sc.forbidden.clear()
        return sc

    def test_bulk_csv_has_the_tutorial_layout_unique_ids_and_the_asked_rows(self):
        import csv as _csv, io as _io
        sc = self.sc()
        rows = list(_csv.reader(_io.StringIO(sc.bulk_csv(50).decode())))
        self.assertEqual(51, len(rows))
        real = open(os.path.join(ROOT, "docs", "tutorial", "sample", "dragons", "csv", "horses.csv")).readline().strip()
        self.assertEqual(real, ",".join(f'"{c}"' for c in rows[0]))
        ids = [r[0] for r in rows[1:]]
        self.assertEqual(50, len(set(ids)))
        real_ids = sc.csv_ids("horses.csv")
        self.assertFalse(real_ids & set(ids), "bulk ids must not collide with the tutorial's horses")

    def test_bulk_load_passes_when_every_row_is_stored_and_fails_when_some_are_not(self):
        sc = self.sc()
        stored = {"horse": 500}

        class D(ProductionChecks.FakeDomain):
            def count(self, index, query=None):
                return stored["horse"]
        sc.engine_http = lambda m, u, b=None, t=0: {"responses": [{"successes": [1] * 20, "failures": []}]}
        stored["horse"] = 500
        d = D()
        d.call = lambda m, p, b=None: (stored.__setitem__("horse", 520) or (200, "{}"))
        sc.check_bulk_load("f", d, 20)
        self.assertEqual(["pass", "info"], [r[3] for r in sc.rows])
        sc.rows.clear()
        stored["horse"] = 500
        d.call = lambda m, p, b=None: (stored.__setitem__("horse", 515) or (200, "{}"))
        sc.check_bulk_load("f", d, 20)
        self.assertEqual("FAIL", sc.rows[0][3])
        sc.rows.clear()
        sc.engine_http = lambda m, u, b=None, t=0: {"responses": [{"successes": [1] * 15, "failures": [{"id": "x", "reason": "429"}] * 5}]}
        d.call = lambda m, p, b=None: (stored.__setitem__("horse", 520) or (200, "{}"))
        sc.check_bulk_load("f", d, 20)
        self.assertEqual("FAIL", sc.rows[0][3])
        self.assertIn("5 failed", sc.rows[0][2])

    def test_break_even_is_the_write_overhead_over_the_saving_per_reuse(self):
        sc = self.sc()
        self.assertEqual(2.0, sc.break_even(1000, 1400, 800))    # write costs 400 more, each reuse saves 200
        self.assertEqual(0.0, sc.break_even(1000, 900, 500))     # a write cheaper than a run costs nothing extra
        self.assertIsNone(sc.break_even(1000, 1200, 1000))       # reading no faster than re-running: never pays
        self.assertIsNone(sc.break_even(1000, 1200, 1500))

    def test_projection_filter_picks_about_the_target_share_of_the_generated_rows(self):
        sc = self.sc()
        self.assertEqual("h.distance < 50", sc.projection_where(1000, 20000))
        self.assertEqual("h.distance < 100", sc.projection_where(10000, 100000))
        self.assertEqual("h.distance < 1000", sc.projection_where(100000, 100000))
        self.assertEqual("h.distance < 1000", sc.projection_where(500000, 100000))   # never past the generated rows
        self.assertEqual("h.distance < 1", sc.projection_where(1, 100000))

    def _projection_fake(self, sc, stored, rows=40):
        """engine_http that answers a normal run, a projection run and a read-back in pages of 10."""
        def http(method, url, body=None, timeout=0):
            if "/projection/aggregate" in url:
                return {"data": {"groups": []}}
            if "/projection" in url:
                after = int(url.split("after=")[1].split("&")[0]) if "after=" in url else 0
                page = [{"x": i} for i in range(after, min(after + 10, rows))]
                nxt = after + 10 if after + 10 < rows else None
                return {"data": {"results": {"assignments": page}, "next": nxt}}
            cursor = "projection" in url
            ents = [{"eType": "Horse", "id": str(i)} for i in range(rows)]
            return {"data": {"resourceId": "q1", "results": ents}} if cursor else {"data": ents}
        sc.engine_http = http

    def test_projection_scale_passes_when_saved_rows_equal_the_run_and_reads_back_every_row(self):
        sc = self.sc()
        self._projection_fake(sc, 40)
        d = ProductionChecks.FakeDomain(counts={"projection_dragons": 40})
        sc.check_projection_scale("f", d, 20000, [1000], page_size=10)
        v = {r[0]: r[3] for r in sc.rows}
        self.assertFalse([k for k, x in v.items() if x == "FAIL"], v)
        self.assertTrue(any("read back in pages of 10" in r[0] and "40 rows in 4 pages" in str(r[2]) for r in sc.rows))
        self.assertTrue(any("the write pays off" in str(r[2]) or "not faster" in str(r[2]) for r in sc.rows))
        self.assertTrue(any("aggregate over the saved rows" in r[0] for r in sc.rows))

    def test_projection_scale_fails_when_fewer_rows_were_saved_than_the_run_returned(self):
        sc = self.sc()
        self._projection_fake(sc, 40)
        d = ProductionChecks.FakeDomain(counts={"projection_dragons": 35})
        sc.check_projection_scale("f", d, 20000, [1000], page_size=10)
        self.assertEqual("FAIL", [r for r in sc.rows if "rows saved against" in r[0]][0][3])

    def test_projection_scale_reports_an_engine_error_as_a_fail_and_goes_on_to_the_next_size(self):
        sc = self.sc()
        calls = []

        def http(m, u, b=None, t=0):
            calls.append(u)
            raise urllib.error.HTTPError(u, 500, "boom", {}, None)
        sc.engine_http = http
        sc.check_projection_scale("f", ProductionChecks.FakeDomain(), 20000, [1000, 10000], page_size=10)
        self.assertEqual(["FAIL", "FAIL"], [r[3] for r in sc.rows])
        self.assertEqual(2, len(calls))

    def test_probe_reads_the_size_of_the_saved_results_index(self):
        sc = self.sc()

        def handler(m, p, b):
            if "_stats/store,docs" in p:
                return 200, '{"_all": {"primaries": {"store": {"size_in_bytes": 123456}, "docs": {"count": 900}}}}'
            if m == "GET" and p.endswith("/_settings"):
                return 200, '{"i": {"settings": {"index": {"codec": "x", "number_of_shards": "2", "number_of_replicas": "0"}}}}'
            if m == "GET" and "_nodes/stats" in p:
                return 200, '{"nodes": {}}'
            if "_cat/indices" in p:
                return 200, "[]"
            return 200, "{}"
        sc.probe_service(ProductionChecks.FakeDomain(handler))
        self.assertTrue(any("projection_dragons" in r[0] and "123456 bytes, 900 documents" in str(r[2]) for r in sc.rows))

    def test_the_role_body_is_what_smoke_sh_builds(self):
        sc = self.sc()
        role = sc.role_body(os.path.join(ROOT, "docs", "deploy", "aws", "fgac-role.json"), __import__("json").loads(sc.DEFAULT_LOAD_ACTIONS))
        self.assertEqual(sc.PATTERNS, role["index_permissions"][0]["index_patterns"])
        self.assertEqual(sc.PATTERNS, role["index_permissions"][-1]["index_patterns"])
        sh = open(SCRIPTS[0]).read()
        shell_actions = re.search(r"LOAD_ACTIONS='(\[.*?\])'", sh).group(1)
        self.assertEqual(__import__("json").loads(shell_actions), __import__("json").loads(sc.DEFAULT_LOAD_ACTIONS))

    def test_without_action_removes_it_everywhere_and_drops_empty_blocks(self):
        sc = self.sc()
        role = sc.role_body(os.path.join(ROOT, "docs", "deploy", "aws", "fgac-role.json"), __import__("json").loads(sc.DEFAULT_LOAD_ACTIONS))
        r = sc.without_action(role, "indices:admin/mappings/get")
        self.assertNotIn("indices:admin/mappings/get", [a for b in r["index_permissions"] for a in b["allowed_actions"]])
        self.assertIn("indices:admin/mappings/get", [a for b in role["index_permissions"] for a in b["allowed_actions"]], "original untouched")
        self.assertNotIn("cluster:monitor/state", sc.without_action(role, "cluster:monitor/state")["cluster_permissions"])
        only = {"cluster_permissions": [], "index_permissions": [{"index_patterns": ["a"], "allowed_actions": ["x"]}]}
        self.assertEqual([], sc.without_action(only, "x")["index_permissions"])
        names = sc.permission_names(role)
        self.assertEqual(len(names), len(set(names)))

    def test_minimal_role_reports_needed_and_not_shown_and_always_restores_the_role(self):
        sc = self.sc()
        role = {"cluster_permissions": ["c1"], "index_permissions": [{"index_patterns": ["a"], "allowed_actions": ["read", "write"]}]}
        puts = []

        class D(ProductionChecks.FakeDomain):
            pass
        d = D(lambda m, p, b: (puts.append(b) or (200, "{}")))
        state = {"role": role}

        def suite(fuse):
            acts = [a for b in puts[-1]["index_permissions"] for a in b["allowed_actions"]] if puts else ["read", "write"]
            return None if "read" in acts else "a query"
        sc.small_suite = suite
        sc.check_minimal_role("f", d, role, settle=0)
        verdict = {r[0]: r[2] for r in sc.rows}
        self.assertEqual("the suite breaks at a query", verdict["role without read"])
        self.assertEqual("the suite still passes", verdict["role without write"])
        self.assertIn("read", [r[2] for r in sc.rows if r[0] == "needed by the suite"][0])
        self.assertEqual(role, puts[-1], "the original role is put back last")
        self.assertFalse([r for r in sc.rows if r[3] == "FAIL"])

    def test_minimal_role_restores_the_role_even_when_the_suite_raises(self):
        sc = self.sc()
        role = {"cluster_permissions": ["c1"], "index_permissions": []}
        puts = []
        d = ProductionChecks.FakeDomain(lambda m, p, b: (puts.append(b) or (200, "{}")))
        calls = {"n": 0}

        def suite(fuse):
            calls["n"] += 1
            if calls["n"] == 2:
                raise RuntimeError("boom")
        sc.small_suite = suite
        with self.assertRaises(RuntimeError):
            sc.check_minimal_role("f", d, role, settle=0)
        self.assertEqual(role, puts[-1])

    def test_minimize_phase_refuses_a_local_opensearch(self):
        sc = self.sc()
        with self.assertRaises(SystemExit) as c:
            sc.main(["--local-opensearch", "http://localhost:9200", "--phase", "minimize"])
        self.assertEqual(2, c.exception.code)

    def test_workflow_bulk_and_minimize_are_wired_and_minimize_is_off_by_default(self):
        w = workflow_text()
        self.assertIn("--bulk-rows 100000", w)
        self.assertRegex(w, r"minimize_permissions:\n\s+description:.*\n\s+required: false\n\s+type: boolean\n\s+default: false")
        self.assertLess(w.index("--phase probe"), w.index("--phase minimize"))
        self.assertLess(w.index("--phase minimize"), w.index("--phase refresh"))
        ci = open(os.path.join(ROOT, ".github", "workflows", "ci.yml")).read()
        self.assertIn("--bulk-rows 20000 --projection-sizes 1000,10000 --restore-after-bulk", ci)


class RoleFileAndStepGuards(unittest.TestCase):
    """Run 8: the role lacked the scroll permissions and fuse_node_info, and one failing check skipped the later steps."""

    ROLE = os.path.join(ROOT, "docs", "deploy", "aws", "fgac-role.json")

    def role(self):
        import json
        with open(self.ROLE) as f:
            return json.load(f)

    def test_role_file_grants_scroll_and_scroll_clear_to_the_cluster(self):
        cluster = self.role()["cluster_permissions"]
        self.assertIn("indices:data/read/scroll", cluster)
        self.assertIn("indices:data/read/scroll/clear", cluster)

    def test_role_file_gives_the_engine_its_node_info_index(self):
        own = [b for b in self.role()["index_permissions"] if b["allowed_actions"] == ["indices_all"]][0]
        self.assertIn("fuse_node_info*", own["index_patterns"])

    def test_role_file_still_has_what_it_had(self):
        role = self.role()
        for p in ("cluster_composite_ops", "cluster:monitor/state", "indices:admin/template/put"):
            self.assertIn(p, role["cluster_permissions"])
        own = [b for b in role["index_permissions"] if b["allowed_actions"] == ["indices_all"]][0]
        for p in (".idgenerator", ".yangdb_load_profile", "fuse_system*", "projection*"):
            self.assertIn(p, own["index_patterns"])

    def test_role_body_built_for_the_smoke_keeps_the_new_grants(self):
        sc = HopExpectations().load()
        role = sc.role_body(self.ROLE, __import__("json").loads(sc.DEFAULT_LOAD_ACTIONS))
        self.assertIn("indices:data/read/scroll/clear", sc.permission_names(role))

    def step(self, name_part):
        steps = workflow_text().split("\n      - name: ")
        match = [x for x in steps if x.startswith(name_part)]
        self.assertEqual(len(match), 1, name_part)
        return match[0]

    def test_probe_minimize_and_renewal_steps_run_after_a_failed_checks_step(self):
        for name in ("Service probe", "Minimal role", "Credential renewal"):
            cond = re.search(r"\n        if: (.*)", self.step(name)).group(1)
            self.assertIn("!cancelled()", cond, name)
            self.assertNotIn("success()", cond, name)
            self.assertNotEqual(cond.strip(), "always()", name)

    def test_the_optional_steps_stay_optional(self):
        self.assertIn("minimize_permissions == 'true'", self.step("Minimal role"))
        self.assertIn("credential_renewal == 'true'", self.step("Credential renewal"))
        self.assertIn("credential_renewal == 'true'", self.step("Assume the deployer role again (the first"))

    def test_the_steps_need_a_domain_and_teardown_stays_always(self):
        self.assertIn("env.SMOKE_ENDPOINT != ''", self.step("Service probe"))
        self.assertIn("if: always()", self.step("Delete the domain and verify"))


class RenewalCredentials(unittest.TestCase):
    """smoke.sh renew writes the JSON the SDK's credential_process expects, atomically, and masks the values."""
    def test_renew_writes_credential_process_json_and_masks(self):
        fa = FakeAws("test_create_refuses_a_second_domain")
        fa.setUp()
        self.addCleanup(fa.tearDown)
        creds = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, creds)
        r = subprocess.run(["bash", SCRIPTS[0], "renew"], env=dict(fa.env, SMOKE_CREDS_DIR=creds), capture_output=True, text=True)
        self.assertEqual(0, r.returncode, r.stderr)
        import json
        c = json.load(open(os.path.join(creds, "current.json")))
        self.assertEqual({"Version": 1, "AccessKeyId": "AK", "SecretAccessKey": "SK", "SessionToken": "TK",
                          "Expiration": "2026-12-10T17:00:00Z"}, c)
        for v in ("AK", "SK", "TK"):
            self.assertIn(f"::add-mask::{v}", r.stdout)
        self.assertIn("--duration-seconds 900", fa.calls())
        self.assertNotIn("SK", r.stdout.replace("::add-mask::SK", ""))
        self.assertFalse(os.path.exists(os.path.join(creds, "current.json.tmp")))


class FakeAws(unittest.TestCase):
    """smoke.sh and teardown.sh against a fake `aws` that records its calls."""

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.log = os.path.join(self.tmp, "calls.log")
        self.state = os.path.join(self.tmp, "domains")
        fake = os.path.join(self.tmp, "aws")
        with open(fake, "w") as f:
            f.write(f"""#!/usr/bin/env bash
echo "$*" >> "{self.log}"
case "$1 $2" in
  "opensearch list-domain-names") cat "{self.state}" ;;
  "opensearch delete-domain") : > "{self.state}" ;;
  "sts get-caller-identity") echo 123456789012 ;;
  "sts assume-role") echo '{{"AccessKeyId":"AK","SecretAccessKey":"SK","SessionToken":"TK","Expiration":"2026-12-10T17:00:00+00:00"}}' ;;
esac
""")
        os.chmod(fake, 0o755)
        self.env = dict(os.environ, PATH=self.tmp + os.pathsep + os.environ["PATH"], AWS_REGION="us-east-2",
                        DEPLOYER_ROLE_ARN="arn:aws:iam::123456789012:role/deployer")

    def tearDown(self):
        shutil.rmtree(self.tmp)

    def calls(self):
        with open(self.log) as f:
            return f.read()

    def set_domains(self, text):
        with open(self.state, "w") as f:
            f.write(text)

    def test_create_refuses_a_second_domain(self):
        self.set_domains("yangdb-smoke-2-19\n")
        r = subprocess.run(["bash", SCRIPTS[0], "create"], env=self.env, capture_output=True, text=True)
        self.assertEqual(1, r.returncode)
        self.assertIn("Refusing to create another", r.stderr)
        self.assertNotIn("create-domain", self.calls())

    def test_create_rejects_a_version_that_is_not_digits_and_a_dot(self):
        self.set_domains("")
        env = dict(self.env, OPENSEARCH_VERSION="2.19; echo x")
        r = subprocess.run(["bash", SCRIPTS[0], "create"], env=env, capture_output=True, text=True)
        self.assertEqual(2, r.returncode)
        self.assertFalse(os.path.exists(self.log))

    def test_teardown_with_nothing_to_delete(self):
        self.set_domains("")
        r = subprocess.run(["bash", SCRIPTS[1]], env=self.env, capture_output=True, text=True)
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertNotIn("delete-domain", self.calls())

    def test_teardown_deletes_then_verifies(self):
        self.set_domains("yangdb-smoke-2-19\n")
        r = subprocess.run(["bash", SCRIPTS[1]], env=self.env, capture_output=True, text=True)
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("delete-domain --region us-east-2 --domain-name yangdb-smoke-2-19", self.calls())
        self.assertIn("Verified: no yangdb-smoke-", r.stdout)

    def test_teardown_never_deletes_a_domain_it_does_not_own_by_name(self):
        self.set_domains("")
        r = subprocess.run(["bash", SCRIPTS[1], "production-search"], env=self.env, capture_output=True, text=True)
        self.assertEqual(2, r.returncode)
        self.assertFalse(os.path.exists(self.log), "no aws call at all")


try:
    import botocore  # noqa: F401
    HAVE_BOTOCORE = True
except ImportError:
    HAVE_BOTOCORE = False


@unittest.skipUnless(HAVE_BOTOCORE, "botocore is not installed (pip install botocore==1.44.22)")
class SignedCall(unittest.TestCase):
    """sigv4_call.call() against a local stub that keeps the request it got."""

    def test_request_is_signed_for_service_es_with_the_session_token(self):
        seen = {}

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_PUT(self):
                seen["headers"] = dict(self.headers)
                seen["body"] = self.rfile.read(int(self.headers.get("Content-Length", 0)))
                self.send_response(403)
                self.end_headers()
                self.wfile.write(b'{"error":"no"}')

            def log_message(self, *a):
                pass

        server = http.server.HTTPServer(("127.0.0.1", 0), Handler)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        sys.path.insert(0, os.path.join(SMOKE))
        try:
            import sigv4_call
            env = {"AWS_ACCESS_KEY_ID": "AKIDEXAMPLE", "AWS_SECRET_ACCESS_KEY": "secret-example", "AWS_SESSION_TOKEN": "tok"}
            old = {k: os.environ.get(k) for k in env}
            os.environ.update(env)
            try:
                status, text = sigv4_call.call("PUT", f"http://127.0.0.1:{server.server_port}/_plugins/_security/api/roles/r",
                                               {"cluster_permissions": []}, "us-east-2")
            finally:
                for k, v in old.items():
                    if v is None:
                        os.environ.pop(k, None)
                    else:
                        os.environ[k] = v
        finally:
            server.shutdown()
            server.server_close()
            sys.path.remove(SMOKE)
        self.assertEqual(403, status)
        self.assertEqual('{"error":"no"}', text)
        auth = seen["headers"]["Authorization"]
        self.assertRegex(auth, r"^AWS4-HMAC-SHA256 Credential=AKIDEXAMPLE/\d{8}/us-east-2/es/aws4_request, SignedHeaders=.*host.*, Signature=[0-9a-f]{64}$")
        self.assertEqual("tok", seen["headers"]["X-Amz-Security-Token"])
        self.assertEqual(b'{"cluster_permissions": []}', seen["body"])
        self.assertNotIn("secret-example", str(seen["headers"]))


if __name__ == "__main__":
    unittest.main()
