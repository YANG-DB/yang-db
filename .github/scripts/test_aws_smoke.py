#!/usr/bin/env python3
"""Tests for the AWS smoke test (.github/workflows/aws-smoke.yml, docs/deploy/aws/smoke/). None needs AWS.

The workflow creates an Amazon OpenSearch Service domain, which costs money, so the first group pins that it can only
be started by hand, needs the approved environment, and always deletes the domain. The rest run the scripts against a
fake `aws` command and a local stub server.

    python3 -m unittest discover -s .github/scripts -p 'test_aws_smoke.py'
"""
import contextlib, csv, types, http.server, importlib, importlib.util, io, json, os, re, urllib.error, urllib.parse, shutil, stat, subprocess, sys, tempfile, threading, time, unittest, unittest.mock

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
WORKFLOW = os.path.join(ROOT, ".github", "workflows", "aws-smoke.yml")
SMOKE = os.path.join(ROOT, "docs", "deploy", "aws", "smoke")
SMOKE_SH = os.path.join(SMOKE, "smoke.sh")
SCRIPTS = [os.path.join(SMOKE, "smoke.sh"), os.path.join(SMOKE, "teardown.sh"), os.path.join(SMOKE, "balancer.sh"), os.path.join(SMOKE, "standing.sh"),
           os.path.join(SMOKE, "deployer.sh"), os.path.join(SMOKE, "ec2.sh")]
BALANCER_SH = os.path.join(SMOKE, "balancer.sh")
try:
    import botocore  # noqa: F401
    HAVE_BOTOCORE = True
except ImportError:
    HAVE_BOTOCORE = False


def workflow_text():
    with open(WORKFLOW) as f:
        return f.read()


# the delete step: always, and only for a domain this run created (SMOKE_DOMAIN_CREATED=1, set only by smoke.sh create)
DELETE_ALWAYS = r"if: \$\{\{ always\(\) && env\.SMOKE_DOMAIN_CREATED == '1' \}\}"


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
        self.assertRegex(last, r"if: \$\{\{ always\(\) && env\.SMOKE_DOMAIN_CREATED == '1' \}\}")   # always, and only a domain this run created
        self.assertIn("teardown.sh", last)

    def test_the_domain_is_deleted_with_fresh_credentials(self):
        text = workflow_text()
        self.assertLess(text.rindex("configure-aws-credentials"), text.index("teardown.sh"))

    def test_no_secret_value_is_written_in_the_workflow(self):
        text = workflow_text()
        self.assertNotRegex(text, r"AKIA[0-9A-Z]{16}")
        self.assertEqual(set(), set(re.findall(r"secrets\.(\w+)", text)) - {"AWS_SMOKE_ROLE_ARN", "AWS_SMOKE_EXISTING_DOMAIN"})  # the role ARN and the standing domain's name


class Scripts(unittest.TestCase):
    def test_access_policy_is_one_line(self):
        # CreateDomain checks accessPolicies against the pattern ".*", which does not match a line break (the first
        # real run failed on a multi-line policy): the script must compact the file it passes with file://
        text = open(SMOKE_SH).read()
        m = re.search(r"python3 -c '([^']+)' \"\$policy\"", text)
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

    def test_a_search_or_count_without_all_its_shards_is_a_503_not_a_smaller_number(self):
        """Q103. OpenSearch answers these 200; a shard with no active copy is not even counted as failed."""
        sc = self.sc()
        d = sc.Domain(None, None, "http://unused")

        def call(path, successful, timed_out="false"):
            text = ('{"took":1,"timed_out":%s,"_shards":{"total":5,"successful":%d,"skipped":2,"failed":0},'
                    '"hits":{"hits":[{"_source":{"timed_out":true}}]}}' % (timed_out, successful))
            d._plain = lambda *a: (200, text)
            return d.call("POST", path)[0]
        for path in ("/i/_search", "/i/_search?size=1", "/_search", "/_search/scroll", "/i/_count"):
            self.assertEqual((200, 503, 503), (call(path, 5), call(path, 4), call(path, 5, "true")), path)
        self.assertEqual(200, call("/i/_refresh", 4), "a write or refresh counts replicas that are not there yet")
        d._plain = lambda *a: (200, '{"count": 3, "_shards": {"total": 5, "successful": 4, "skipped": 0, "failed": 0}}')
        self.assertEqual("HTTP 503", d.count("i"))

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

    def test_a_failed_concurrency_check_prints_the_window_of_its_failures(self):
        # Q54: the CI reads this line to show the engine log of that moment
        import contextlib, io
        sc = self.sc()
        self.addCleanup(setattr, sc, "engine_run", sc.engine_run)  # the module is shared: leave it as found
        self.addCleanup(setattr, sc, "engine_http", sc.engine_http)
        want = sc.edges_with_both_ends(*sc.HOPS[0][5:])
        sc.engine_http = lambda m, u, b=None, t=0: {"data": {"cursorResourceInfos": [{"resourceId": "1"}]}}
        answers = iter([want, ConnectionResetError("Remote end closed"), want, want])
        def run(*a, **k):
            x = next(answers)
            if isinstance(x, Exception):
                raise x
            return ({}, x, {})
        sc.engine_run = run
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            sc.check_concurrency("f", None, workers=1, per_worker=4)
        self.assertRegex(out.getvalue(), r"CONCURRENCY_WINDOW from=\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{6} to=\S+ \S+ started=.* failures=1")
        sc.rows.clear()
        sc.engine_run = lambda *a, **k: ({}, want, {})
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            sc.check_concurrency("f", None, workers=1, per_worker=2)
        self.assertNotIn("CONCURRENCY_WINDOW", out.getvalue())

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

    def test_fuse_system_next_page_error_status_is_a_fail_row_and_the_counts_still_run(self):
        # Q55: nextPageData answers an error with its HTTP status (it was 200 with the error in the body)
        sc = self.sc()

        def http(m, u, b=None, t=0):
            if "nextPageData" in u:
                raise sc.urllib.error.HTTPError(u, 500, "engine error", {}, None)
            return {"data": {"resourceId": "smoke-persons", "cursorResourceInfos": [{"resourceId": "1"}]}}
        sc.engine_http = http
        sc.check_fuse_system("f", self.FakeDomain())
        v = self.verdicts(sc)
        self.assertEqual("FAIL", v["fetch the next page of the cursor"])
        self.assertIn("HTTP 500", [r for r in sc.rows if r[0] == "fetch the next page of the cursor"][0][2])
        self.assertEqual("pass", v["fuse_system documents of kind page"])

    def _fuse_system_with_page(self, page):
        sc = self.sc()

        def http(m, u, b=None, t=0):
            if "nextPageData" in u:
                return page
            return {"data": {"resourceId": "smoke-persons", "cursorResourceInfos": [{"resourceId": "1"}]}}
        sc.engine_http = http
        sc.check_fuse_system("f", self.FakeDomain())
        row = [r for r in sc.rows if r[0] == "fetch the next page of the cursor"][0]
        return row[3], row[2]

    def test_next_page_with_the_error_under_data_is_a_fail_row(self):
        # the engine puts a page's error at data.error; the check read only the top level and passed it
        error = {"errorCode": "Query", "errorDescription": "cursor gone"}
        verdict, shown = self._fuse_system_with_page({"data": {"error": error}})
        self.assertEqual("FAIL", verdict)
        self.assertEqual(error, shown)

    def test_next_page_with_a_top_level_error_is_still_a_fail_row(self):
        verdict, _ = self._fuse_system_with_page({"error": {"errorDescription": "boom"}, "data": None})
        self.assertEqual("FAIL", verdict)

    def test_next_page_without_an_error_passes_even_when_data_error_is_null(self):
        verdict, shown = self._fuse_system_with_page({"data": {"error": None, "assignments": []}})
        self.assertEqual(("pass", "answered"), (verdict, shown))

    def test_answer_error_finds_the_error_wherever_the_engine_puts_it(self):
        sc = self.sc()
        self.assertIsNone(sc.answer_error(None))
        self.assertIsNone(sc.answer_error({"data": {"error": None}}))
        self.assertEqual("e", sc.answer_error({"error": "e"}))
        self.assertEqual("e", sc.answer_error({"data": {"error": "e"}}))

    def test_restart_old_cursor_answered_with_an_error_under_data_and_status_200_fails(self):
        sc = self.sc()
        sc.engine_healthy = lambda fuse, timeout=300: 12
        sc.engine_run = lambda *a, **k: ({"Dragon": 3}, 0, {})

        def http(m, u, b=None, t=0):
            if "/cursor/1/" in u:
                return {"data": {"error": {"errorDescription": "cursor interrupted"}}}
            return {"data": {"cursorResourceInfos": [{"resourceId": "1"}]}}
        sc.engine_http = http
        sc.check_restart("f", self.FakeDomain(), "true")
        old = [r for r in sc.rows if r[0].startswith("the cursor made before the restart")]
        self.assertEqual(2, len(old))
        for row in old:
            self.assertEqual("FAIL", row[3])
            self.assertIn("cursor interrupted", row[2])

    def test_restart_waits_for_health_checks_what_survived_and_the_old_cursor_is_refused_with_409(self):
        sc = self.sc()
        sc.engine_healthy = lambda fuse, timeout=300: 12
        sc.engine_run = lambda *a, **k: ({"Dragon": 3}, 0, {})
        asked = []

        def http(m, u, b=None, t=0):
            if "/cursor/1/" in u:
                asked.append((m, u.split("/cursor/1/")[1].split("?")[0]))
                raise sc.urllib.error.HTTPError(u, 409, "interrupted", {}, None)
            return {"data": {"cursorResourceInfos": [{"resourceId": "1"}]}}
        sc.engine_http = http
        sc.check_restart("f", self.FakeDomain(), "true")
        v = self.verdicts(sc)
        self.assertEqual("pass", v["restart the engine: it is healthy again after"])
        self.assertEqual("pass", v["count of Dragon after the restart"])
        self.assertEqual("pass", v["a new query with a cursor after the restart"])
        self.assertEqual("pass", v["the cursor made before the restart, next page: refused with 409"])
        self.assertEqual("pass", v["the cursor made before the restart, new page: refused with 409"])
        # the fresh cursor made before the restart, then the tutorial query's (info rows)
        self.assertEqual([("GET", "nextPageData"), ("POST", "page")] * 2, asked)
        self.assertEqual("pass", v["a query with a cursor made just before the restart"])
        self.assertEqual("info", v["the tutorial query's cursor after the restart, next page (info)"])

    def test_restart_old_cursor_answering_500_fails(self):
        sc = self.sc()
        sc.engine_healthy = lambda fuse, timeout=300: 12
        sc.engine_run = lambda *a, **k: ({"Dragon": 3}, 0, {})

        def http(m, u, b=None, t=0):
            if "/cursor/1/" in u:
                raise sc.urllib.error.HTTPError(u, 500, "lost", {}, None)
            return {"data": {"cursorResourceInfos": [{"resourceId": "1"}]}}
        sc.engine_http = http
        sc.check_restart("f", self.FakeDomain(), "true")
        old = [r for r in sc.rows if r[0].startswith("the cursor made before the restart")]
        self.assertEqual(["FAIL"] * 2, [r[3] for r in old])
        self.assertTrue(all(r[2].startswith("HTTP 500") for r in old), old)

    def test_restart_that_never_comes_back_fails_and_stops(self):
        sc = self.sc()
        sc.engine_healthy = lambda fuse, timeout=300: None
        sc.engine_http = lambda m, u, b=None, t=0: {"data": {"cursorResourceInfos": [{"resourceId": "1"}]}}
        sc.check_restart("f", self.FakeDomain(), "true", timeout=1)
        self.assertEqual(["pass", "FAIL"], [r[3] for r in sc.rows])
        self.assertEqual("restart the engine: it is healthy again after", sc.rows[-1][0])

    def _restart_run(self, answer_old_cursor, hits=None):
        """check_restart on fakes: the engine answers the old-cursor routes with answer_old_cursor(method, url); the
        domain's fuse_system search answers `hits`. Returns (sc, domain, printed)."""
        sc = self.sc()
        self.addCleanup(setattr, sc, "engine_http", sc.engine_http)
        sc.engine_healthy = lambda fuse, timeout=300: 6
        sc.engine_run = lambda *a, **k: ({"Dragon": 3}, 0, {})
        made = []

        def http(m, u, b=None, t=0):
            if "/cursor/" in u:
                return answer_old_cursor(m, u)
            made.append(b)
            return {"data": {"resourceId": b["id"], "cursorResourceInfos": [{"resourceId": "1"}]}}
        sc.engine_http = http
        search = json.dumps({"hits": {"hits": hits or []}})
        domain = self.FakeDomain(lambda m, p, b: (200, search if p.endswith("_search") else "{}"))
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            sc.check_restart("f", domain, "true")
        return sc, domain, made, out.getvalue()

    def test_restart_asks_for_a_cursor_made_just_before_it_with_a_long_ttl_and_refreshes_fuse_system_first(self):
        # the AWS 500k run: the tutorial query (_volatile, ttl 5 minutes) had expired by the restart: 404 and 500, not 409
        asked = []
        sc, domain, made, printed = self._restart_run(
            lambda m, u: asked.append(u) or (_ for _ in ()).throw(urllib.error.HTTPError(u, 409, "c", {}, io.BytesIO(b'{"error": "interrupted"}'))))
        fresh = made[0]
        self.assertTrue(fresh["id"].startswith("smoke-restart-"))
        self.assertEqual(sc.RESTART_QUERY_TTL_MS, fresh["ttl"])
        self.assertGreater(fresh["ttl"], 300000)
        self.assertTrue(asked[0].startswith(f"f/query/{fresh['id']}/cursor/1/"), asked)
        self.assertIn(("POST", "/fuse_system/_refresh"), domain.calls)
        self.assertRegex(printed, r"RESTART_AT=\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ")
        old = [r for r in sc.rows if r[0].startswith("the cursor made before the restart")]
        self.assertEqual(["pass", "pass"], [r[3] for r in old])
        self.assertTrue(all("interrupted" in r[2] for r in old), old)

    def test_restart_row_shows_the_engine_answer_and_what_fuse_system_holds(self):
        now = int(__import__("time").time() * 1000)
        hits = [{"_source": {"kind": "query", "storageType": "_volatile", "ttl": 300000, "creationTime": now - 1200000}},
                {"_source": {"kind": "cursor", "state": "open", "heartbeat": now - 1100000}}]
        body = b'{"data": {"error": {"errorCode": "NotFound", "errorDescription": "Query with id[x] not found in store"}}}'
        sc, _, _, _ = self._restart_run(lambda m, u: (_ for _ in ()).throw(urllib.error.HTTPError(u, 404, "Not Found", {}, io.BytesIO(body))), hits)
        row = [r for r in sc.rows if r[0] == "the cursor made before the restart, next page: refused with 409"][0]
        self.assertEqual("FAIL", row[3])
        self.assertIn("HTTP 404", row[2])
        self.assertIn("not found in store", row[2])
        self.assertIn("query: _volatile, 1200 s old, ttl 300 s, expired", row[2])
        self.assertIn("cursor: state open, last heartbeat 1100 s ago", row[2])

    def test_stored_view_says_when_neither_document_is_there_and_when_the_search_is_refused(self):
        sc = self.sc()
        empty = self.FakeDomain(lambda m, p, b: (200, '{"hits": {"hits": []}}'))
        self.assertEqual("neither the query nor the cursor document is there", sc.stored_view(empty, "q", "1"))
        self.assertEqual("fuse_system search: HTTP 403", sc.stored_view(self.FakeDomain(lambda m, p, b: (403, "")), "q", "1"))
        stored = self.FakeDomain(lambda m, p, b: (200, json.dumps({"hits": {"hits": [{"_source": {
            "kind": "query", "storageType": "_stored", "ttl": 1, "creationTime": 0}}]}})))
        self.assertNotIn("expired", sc.stored_view(stored, "q", "1", now_ms=10 ** 9))

    def test_error_text_shows_the_status_and_the_start_of_the_body_without_identifying_words(self):
        sc = self.sc()
        e = urllib.error.HTTPError("u", 500, "Internal Server Error", {}, io.BytesIO(
            b'{"error": "failed on search-abc.us-east-2.es.amazonaws.com for 123456789012"}' + b"x" * 1000))
        text = sc.error_text(e)
        self.assertTrue(text.startswith('HTTP 500: {"error": "failed on [removed] for [removed]'), text)
        self.assertLessEqual(len(text), len("HTTP 500: ") + 300)
        self.assertEqual("HTTP 409", sc.error_text(urllib.error.HTTPError("u", 409, "c", {}, None)))
        self.assertEqual("EngineError: cut", sc.error_text(sc.EngineError("cut")))

    def test_a_422_keeps_the_budget_limit_and_hop_and_drops_every_identifier(self):
        sc = self.sc()
        for body in ('{"data": {"error": {"errorCode": "traversal budget", "errorDescription": "traversal budget exceeded", '
                     '"budget": "maxNodes", "limit": 5000000, "hop": "A", "requestId": "req-123-abc", "url": "https://search-x.us-east-2.es.amazonaws.com/q"}}}',
                     '{"error": {"message": "text", "budget": "maxNodes", "limit": 5000000, "hop": "A"}, "requestId": "req-123-abc"}'):
            text = sc.error_text(urllib.error.HTTPError("u", 422, "Unprocessable", {}, io.BytesIO(body.encode())))
            self.assertEqual("HTTP 422: budget=maxNodes limit=5000000 hop=A", text)
        self.assertEqual("HTTP 422", sc.error_text(urllib.error.HTTPError("u", 422, "u", {}, io.BytesIO(b'{"requestId": "req-123-abc"}'))))
        self.assertEqual("HTTP 422", sc.error_text(urllib.error.HTTPError("u", 422, "u", {}, io.BytesIO(b"not json req-123-abc"))))
        self.assertEqual("HTTP 422", sc.error_text(urllib.error.HTTPError("u", 422, "u", {}, None)))

    def test_scale_reads_count_in_pages_never_one_page_of_every_row(self):
        # the AWS 500k run: GET /query/cypher/run with pageSize 100000 over 500,500 Horses answered HTTP 500
        sc = self.sc()
        for n in ("engine_run", "engine_run_paged", "check_latency", "check_concurrency", "check_budgets"):
            self.addCleanup(setattr, sc, n, getattr(sc, n))
        sizes, paged = [], []
        sc.engine_run = lambda fuse, q, page_size=100000, **k: (sizes.append(page_size), ({}, 0, {}))[1]
        sc.engine_run_paged = lambda fuse, q, page_size=sc.RUN_PAGE_SIZE, **k: (paged.append(page_size), ({"Horse": 7}, 1))[1]
        for n in ("check_latency", "check_concurrency", "check_budgets"):
            setattr(sc, n, lambda *a, **k: None)
        sc.check_scale_reads("f", self.FakeDomain(counts={"horse": 7}), runs=3)
        self.assertEqual([sc.RUN_PAGE_SIZE] * sc.SCALE_COUNT_RUNS, paged)
        self.assertEqual(2, sc.SCALE_COUNT_RUNS)
        self.assertTrue(sizes and max(sizes) <= 10, sizes)
        self.assertEqual("pass", self.verdicts(sc)["count of Horse (bulk rows), in pages of 10000"])

    def test_scale_reads_skip_the_full_count_above_the_cap_and_say_so_and_still_run_the_other_reads(self):
        sc = self.sc()
        for n in ("engine_run", "engine_run_paged", "check_latency", "check_concurrency", "check_budgets"):
            self.addCleanup(setattr, sc, n, getattr(sc, n))
        paged = []
        sc.engine_run = lambda *a, **k: ({}, 0, {})
        sc.engine_run_paged = lambda *a, **k: (paged.append(1), ({"Horse": 7}, 1))[1]
        for n in ("check_latency", "check_concurrency", "check_budgets"):
            setattr(sc, n, lambda *a, **k: None)
        self.assertEqual(10_000_000, sc.READ_BACK_CAP)
        sc.check_scale_reads("f", self.FakeDomain(counts={"horse": 7}), runs=1, cap=6)
        self.assertEqual([], paged, "no page of the full count was read")
        row = [r for r in sc.rows if r[0] == "count of Horse (bulk rows), in pages of 10000"][0]
        self.assertEqual("info", row[3])
        self.assertIn("not measured: skipped above 6 rows", row[2])
        self.assertIn("first page of 10 Horses", " ".join(r[0] for r in sc.rows))
        sc.rows.clear()
        sc.check_scale_reads("f", self.FakeDomain(counts={"horse": 9}), runs=1, cap=7, bulk_rows=7)   # the index holds more than the rows loaded: at the cap, counted
        self.assertEqual("FAIL", self.verdicts(sc)["count of Horse (bulk rows), in pages of 10000"])   # (the fake answers 7 of 9)
        sc.rows.clear()
        paged.clear()
        sc.check_scale_reads("f", self.FakeDomain(counts={"horse": 7}), runs=1, cap=7)   # at the cap: counted
        self.assertEqual(sc.SCALE_COUNT_RUNS, len(paged))
        self.assertEqual("pass", self.verdicts(sc)["count of Horse (bulk rows), in pages of 10000"])

    def test_every_check_writes_the_results_so_far_and_a_kill_leaves_them(self):
        sc = self.sc()
        d = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, d)
        path = os.path.join(d, "results.json")
        sc.partial["path"] = path
        self.addCleanup(sc.partial.update, path=None, written=False)
        sc.add("first", "-", "x", True)
        with open(path) as f:
            one = json.load(f)
        sc.add("second", "-", "y", False)
        with open(path) as f:
            two = json.load(f)
        self.assertEqual((True, 1, 0), (one["partial"], one["checks"]["passed"], one["checks"]["failed"]))
        self.assertEqual((1, 1, ["second"]), (two["checks"]["passed"], two["checks"]["failed"], two["checks"]["failed_names"]))
        self.assertFalse(os.path.exists(path + ".part"))

    def test_the_second_phase_never_replaces_the_first_phases_results(self):
        sc = self.sc()
        d = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, d)
        path = os.path.join(d, "results.json")
        self.addCleanup(sc.partial.update, path=None, written=False)
        sc.partial.update(path=path, written=True)   # the checks phase wrote part-way
        sc.add("checks one", "-", "x", True)
        sc.finish_results(types.SimpleNamespace(results_json=path))
        sc.rows.clear()
        sc.partial.update(path=path, written=False)   # what main does at the start of the probe phase
        sc.add("probe one", "-", "y", True)
        with open(path) as f:
            r = json.load(f)
        self.assertNotIn("partial", r)
        self.assertEqual(1, r["checks"]["passed"], "the checks phase's file, untouched by the probe's first check")

    def test_a_part_way_write_that_cannot_be_made_does_not_fail_the_check(self):
        sc = self.sc()
        self.addCleanup(sc.partial.update, path=None, written=False)
        sc.partial["path"] = "/nonexistent-dir/results.json"
        sc.add("a check", "-", "x", True)
        self.assertEqual("pass", self.verdicts(sc)["a check"])

    def test_scale_reads_count_that_differs_or_fails_is_a_fail_row_with_the_engine_answer(self):
        sc = self.sc()
        for n in ("engine_run", "engine_run_paged", "check_latency", "check_concurrency", "check_budgets"):
            self.addCleanup(setattr, sc, n, getattr(sc, n))
        sc.engine_run = lambda *a, **k: ({}, 0, {})
        for n in ("check_latency", "check_concurrency", "check_budgets"):
            setattr(sc, n, lambda *a, **k: None)
        sc.engine_run_paged = lambda *a, **k: ({"Horse": 6}, 1)
        sc.check_scale_reads("f", self.FakeDomain(counts={"horse": 7}), runs=1)
        self.assertEqual("FAIL", self.verdicts(sc)["count of Horse (bulk rows), in pages of 10000"])
        sc.rows.clear()

        def broken(*a, **k):
            raise urllib.error.HTTPError("u", 500, "Internal Server Error", {}, io.BytesIO(b'{"error": "heap"}'))
        sc.engine_run_paged = broken
        sc.check_scale_reads("f", self.FakeDomain(counts={"horse": 7}), runs=1)
        row = [r for r in sc.rows if r[0] == "count of Horse (bulk rows), in pages of 10000"][0]
        self.assertEqual(("FAIL", 'HTTP 500: {"error": "heap"}'), (row[3], row[2]))
        self.assertIn("first page of 10 Horses", " ".join(r[0] for r in sc.rows))   # the other reads still ran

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
        # the restart command comes from smoke.sh restart-cmd: with one task it is `docker restart yangdb-smoke`, as
        # always (MultiTask.test_one_task_prints_no_task_arguments_and_the_usual_restart pins it)
        self.assertIn('RESTART_CMD="$(bash docs/deploy/aws/smoke/smoke.sh restart-cmd)"', w)
        self.assertIn('--restart-cmd "$RESTART_CMD"', w)
        order = [w.index(x) for x in ("smoke_checks.py --endpoint", "--phase probe", "--phase refresh", "teardown.sh")]
        self.assertEqual(sorted(order), order)
        self.assertIn("credential_renewal:", w)
        self.assertRegex(w, r"credential_renewal:\n\s+description:.*\n\s+required: false\n\s+type: boolean\n\s+default: true")
        # the steps that sign as the master user log in again first: the checks can outlast the deployer's hour
        self.assertLess(w.index("--restart-cmd"), w.index("the checks can outlast its hour"))
        self.assertLess(w.index("the checks can outlast its hour"), w.index("--phase probe"))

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
        self.assertEqual(["pass", "info"], [r[3] for r in sc.rows if not r[0].startswith("size on disk")])
        self.assertEqual(1, len([r for r in sc.rows if r[0] == "size on disk, after_bulk_load"]))   # a "not measured" info row, never a FAIL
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

    def test_bulk_requests_split_the_rows_and_zero_means_one_request(self):
        sc = self.sc()
        self.assertEqual([(0, 10)], sc.bulk_requests(10, 0))
        self.assertEqual([(0, 4), (4, 4), (8, 2)], sc.bulk_requests(10, 4))
        self.assertEqual([(0, 10)], sc.bulk_requests(10, 50))

    def test_bulk_load_in_requests_sends_every_row_once_with_unique_ids_and_records_the_speed(self):
        import csv as _csv, io as _io
        sc = self.sc()
        sc.results.clear(); sc.new_results()
        stored = {"horse": 500}
        sent = []

        class D(ProductionChecks.FakeDomain):
            def count(self, index, query=None):
                return stored["horse"]

            def call(self, m, p, b=None):
                return 200, "{}"

        def engine(m, u, b=None, t=0):
            rows = list(_csv.reader(_io.StringIO(b.decode())))[1:]
            sent.extend(r[0] for r in rows)
            stored["horse"] += len(rows)
            return {"responses": [{"successes": [1] * len(rows), "failures": []}]}
        sc.engine_http = engine
        sc.check_bulk_load("f", D(), 25, request_rows=10)
        self.assertEqual(25, len(sent))
        self.assertEqual(25, len(set(sent)), "each request continues the ids of the one before")
        self.assertEqual("pass", sc.rows[0][3])
        self.assertIn("in 3 requests of at most 10 rows", sc.rows[0][0])
        b = sc.results["bulk_load"]
        self.assertEqual((3, 10, 3, 25, 0, None), (b["requests"], b["request_rows"], b["requests_answered"], b["rows_stored"],
                                                   b["failed_rows"], b["error"]))
        self.assertIsNotNone(b["seconds"])
        self.assertIsNotNone(b["rows_per_second"])

    def test_a_failed_bulk_request_stops_the_load_and_results_say_why_and_how_far(self):
        import urllib.error as _ue
        sc = self.sc()
        sc.results.clear(); sc.new_results()
        stored = {"horse": 500}
        calls = []

        class D(ProductionChecks.FakeDomain):
            def count(self, index, query=None):
                return stored["horse"]

            def call(self, m, p, b=None):
                return 200, "{}"

        def engine(m, u, b=None, t=0):
            calls.append(u)
            if len(calls) == 2:
                raise _ue.HTTPError(u, 500, "Server Error", {}, io.BytesIO(b"java.lang.OutOfMemoryError: Java heap space"))
            stored["horse"] += 10
            return {"responses": [{"successes": [1] * 10, "failures": []}]}
        sc.engine_http = engine
        sc.check_bulk_load("f", D(), 30, request_rows=10)
        self.assertEqual(2, len(calls), "no request after the one that failed")
        self.assertEqual(["FAIL"], [r[3] for r in sc.rows], "no speed row for a load that stopped")
        self.assertIn("stopped at request 2 of 3", sc.rows[0][2])
        b = sc.results["bulk_load"]
        self.assertEqual((None, None, 1, 10), (b["seconds"], b["rows_per_second"], b["requests_answered"], b["rows_stored"]))
        self.assertIn("HTTP 500: java.lang.OutOfMemoryError: Java heap space", b["error"])
        self.assertTrue(b["error"].startswith("request 2 of 3 (10 rows, after "))

    def test_a_bulk_request_that_times_out_is_recorded_not_raised(self):
        import socket as _socket
        sc = self.sc()
        sc.results.clear(); sc.new_results()

        class D(ProductionChecks.FakeDomain):
            def count(self, index, query=None):
                return 500

            def call(self, m, p, b=None):
                return 200, "{}"

        def engine(m, u, b=None, t=0):
            raise _socket.timeout("timed out")
        sc.engine_http = engine
        sc.check_bulk_load("f", D(), 20)
        b = sc.results["bulk_load"]
        self.assertEqual((1, 0, 0), (b["requests"], b["requests_answered"], b["rows_stored"]))
        self.assertIn("timed out", b["error"])
        self.assertEqual("FAIL", sc.rows[0][3])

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
            if method == "POST":   # a normal run, paged: the first page comes with the answer, 10 rows a page
                return {"data": {"resourceId": "q1", "cursorResourceInfos": [{"resourceId": "c1", "pageResourceInfos": [
                    {"data": {"assignments": horses(0)}}]}]}}
            if "/nextPageData" in url:
                self_calls[0] += 1
                return {"data": {"assignments": horses(self_calls[0] * 10)}}
            ents = [{"eType": "Horse", "id": str(i)} for i in range(rows)]
            return {"data": {"resourceId": "q1", "results": ents}}   # the projection run (one page, as before)

        def horses(start):
            return [{"h": {"eType": "Horse", "id": str(i)}} for i in range(start, min(start + 10, rows))]
        self_calls = [0]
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

    def _server(self, handler):
        srv = http.server.HTTPServer(("127.0.0.1", 0), handler)
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        self.addCleanup(srv.shutdown)
        return f"http://127.0.0.1:{srv.server_address[1]}"

    def test_failed_projection_write_keeps_the_engine_body_and_the_elapsed_milliseconds(self):
        sc = self.sc()

        class H(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                if "cursorType=projection" in self.path:
                    self.send_response(500); self.end_headers()
                    self.wfile.write(b'{"error": "bulk write rejected: es_rejected_execution_exception", '
                                     b'"requestId": "123e4567-e89b-12d3-a456-426614174000"}')
                else:
                    self.send_response(404); self.end_headers()

            def do_POST(self):
                self.rfile.read(int(self.headers.get("Content-Length") or 0))
                self.send_response(404); self.end_headers()

            def log_message(self, *a):
                pass
        fuse = self._server(H)
        self.addCleanup(setattr, sc, "engine_http", sc.engine_http)
        self.addCleanup(setattr, sc, "engine_run_paged", sc.engine_run_paged)
        sc.engine_run_paged = lambda *a, **k: ({"Horse": 40}, 1)
        sc.engine_http = sc.load_tutorial.http
        sc.check_projection_scale(fuse, ProductionChecks.FakeDomain(), 20000, [1000], page_size=10)
        entry = sc.results["projection"][-1]
        self.assertIn("HTTP 500", entry["write_error"])
        self.assertIn("es_rejected_execution_exception", entry["write_error"])
        self.assertNotIn("123e4567", entry["write_error"])
        self.assertIsInstance(entry["write_failed_after_ms"], int)
        fail = [r for r in sc.rows if r[3] == "FAIL"]
        self.assertEqual(1, len(fail), sc.rows)
        self.assertIn("es_rejected_execution_exception", fail[0][2])
        self.assertRegex(fail[0][2], r" after \d+ ms$")
        self.assertIsNone(entry["write_ms"])

    def test_projection_write_is_one_blocking_call_below_the_async_threshold_and_polled_from_it(self):
        sc = self.sc()
        self.assertEqual(1000000, sc.ASYNC_PROJECTION_ROWS)
        calls, states = [], iter(["running", "running", "done"])
        self.addCleanup(setattr, sc, "engine_http", sc.engine_http)

        def http(method, url, body=None, timeout=0):
            calls.append((method, url.split("?")[0].split("/fuse")[-1], body))
            if method == "POST":
                return {"data": {"resourceId": "q9"}}
            if url.endswith("/projection/progress"):
                return {"data": {"state": next(states), "rows": 5}}
            return {"data": {"resourceId": "q1", "results": []}}   # the blocking run
        sc.engine_http = http
        self.addCleanup(setattr, sc.time, "sleep", sc.time.sleep)
        sc.time.sleep = lambda s: None
        self.assertEqual("q1", sc.projection_write("f", "MATCH (h:Horse) RETURN *", 999999))
        self.assertEqual(1, len(calls))
        self.assertNotIn("async", str(calls))
        calls.clear()
        self.assertEqual("q9", sc.projection_write("f", "MATCH (h:Horse) RETURN *", 1000000))
        self.assertEqual(["POST", "GET", "GET", "GET"], [c[0] for c in calls])
        self.assertTrue(calls[0][1].endswith("/query/cypher"))
        self.assertEqual({"cursorType": "projection", "async": True}, {k: calls[0][2]["createCursorRequest"][k] for k in ("cursorType", "async")})
        self.assertTrue(all(c[1].endswith("/query/q9/projection/progress") for c in calls[1:]))

    def test_async_projection_that_fails_is_an_engine_error_with_its_progress(self):
        sc = self.sc()
        self.addCleanup(setattr, sc, "engine_http", sc.engine_http)
        sc.engine_http = lambda m, u, b=None, t=0: ({"data": {"resourceId": "q9"}} if m == "POST"
                                                    else {"data": {"state": "failed", "rows": 7, "errors": 2}})
        with self.assertRaises(sc.EngineError) as e:
            sc.projection_write("f", "MATCH (h:Horse) RETURN *", 5000000)
        self.assertIn("did not finish cleanly", str(e.exception))
        self.assertIn('"errors": 2', str(e.exception))
        sc.engine_http = lambda m, u, b=None, t=0: ({"data": {"resourceId": "q9"}} if m == "POST" else {"data": {}})
        with self.assertRaises(sc.EngineError):   # an answer without a state is no progress: no two-hour wait
            sc.projection_write("f", "MATCH (h:Horse) RETURN *", 5000000)

    def test_failed_async_projection_keeps_up_to_2000_characters_of_its_error_masked(self):
        sc = self.sc()
        self._projection_fake(sc, 40)
        inner = sc.engine_http
        cause = ("OpenSearch exception [type=search_phase_execution_exception, reason=all shards failed]; caused by: "
                 "OpenSearch exception [type=search_context_missing_exception, reason=No search context found for id [42]] "
                 "request 123e4567-e89b-12d3-a456-426614174000 on node-a.example.amazonaws.com ")
        long_error = cause + "x" * 3000

        def http(m, u, b=None, t=0):
            if m == "POST" and u.endswith("/query/cypher"):
                return {"data": {"resourceId": "q9"}}
            if u.endswith("/projection/progress"):
                return {"data": {"state": "failed", "rows": 4230000, "pages": 423, "errors": 0, "error": long_error}}
            return inner(m, u, b, t)
        sc.engine_http = http
        sc.check_projection_scale("f", ProductionChecks.FakeDomain(), 20000000, [10000000], page_size=10)
        entry = sc.results["projection"][-1]
        err = entry["write_error"]
        self.assertIn("search_context_missing_exception", err)   # past the 300 characters an ordinary error keeps
        self.assertIn('"pages": 423', err)
        self.assertNotIn("123e4567", err)
        self.assertNotIn("amazonaws", err)
        self.assertGreater(len(err), 2000)
        self.assertLess(len(err), 2000 + 300)   # the error is cut at 2,000, plus the record and the class name
        self.assertTrue(err.startswith("ProjectionFailed: the projection did not finish cleanly"), err[:80])
        self.assertIsInstance(entry["write_failed_after_ms"], int)
        # the results file keeps it: nothing in it matches what scrubbing removes
        self.assertEqual(err, sc.scrubbed(err))
        # any other error still keeps 300 characters
        self.assertEqual(len("EngineError: ") + 300, len(sc.error_text(sc.EngineError("y" * 1000))))

    def test_normal_run_is_counted_over_several_pages_and_ends_on_a_page_without_rows(self):
        sc = self.sc()
        self._projection_fake(sc, 25, rows=25)
        ents, pages = sc.engine_run_paged("f", "MATCH (h:Horse) RETURN *", page_size=10)
        self.assertEqual({"Horse": 25}, ents)
        self.assertEqual(4, pages)   # 10 + 10 + 5 rows, then a page without rows

    def test_normal_run_that_is_truncated_without_rows_is_an_error_not_a_count(self):
        sc = self.sc()
        cut = {"budget": "maxNodes", "limit": 3, "hop": "A"}
        sc.engine_http = lambda *a, **k: {"data": {"resourceId": "q", "cursorResourceInfos": [
            {"resourceId": "c", "pageResourceInfos": [{"data": {"truncated": cut}}]}]}}
        with self.assertRaises(sc.EngineError) as e:
            sc.engine_run_paged("f", "MATCH (h:Horse) RETURN *")
        self.assertIn("maxNodes", str(e.exception))

    def test_read_back_stops_on_a_last_page_without_assignments(self):
        sc = self.sc()
        pages = iter([{"data": {"results": {"assignments": [{}, {}]}, "next": 2}}, {"data": {"results": {}}}])
        sc.engine_http = lambda *a, **k: next(pages)
        self.assertEqual((2, 2), sc.read_back_all("f", "q", 2))

    def test_read_back_of_a_page_that_is_no_page_is_a_fail_row_naming_its_keys_not_a_key_error(self):
        sc = self.sc()
        self._projection_fake(sc, 40)
        inner = sc.engine_http
        sc.engine_http = lambda m, u, b=None, t=0: ({"data": {"truncated": {"budget": "maxNodes"}, "other": 1}}
                                                    if "/projection?" in u else inner(m, u, b, t))
        sc.check_projection_scale("f", ProductionChecks.FakeDomain(counts={"projection_dragons": 40}), 20000, [1000], page_size=10)
        fail = [r for r in sc.rows if r[3] == "FAIL"]
        self.assertEqual(1, len(fail), sc.rows)
        self.assertNotIn("KeyError", str(fail[0][2]))
        self.assertIn("truncated", str(fail[0][2]))
        self.assertIn("EngineError", str(fail[0][2]))

    def test_projection_write_asks_for_pages_of_the_run_page_size_never_one_page_of_everything(self):
        sc = self.sc()
        self._projection_fake(sc, 40)
        seen = []
        http = sc.engine_http
        sc.engine_http = lambda m, u, b=None, t=0: (seen.append(u), http(m, u, b, t))[1]
        sc.check_projection_scale("f", ProductionChecks.FakeDomain(counts={"projection_dragons": 40}), 1000000, [100000], page_size=10)
        writes = [u for u in seen if "cursorType=projection" in u]
        self.assertEqual(1, len(writes))
        self.assertIn(f"pageSize={sc.RUN_PAGE_SIZE}", writes[0])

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

    def storage_handler(self, stats, settings='{"horse": {"settings": {"index": {"number_of_shards": "1", "number_of_replicas": "1"}}}}'):
        def handler(m, p, b):
            if "_stats/store,docs" in p:
                return stats if isinstance(stats, tuple) else (200, stats)
            if m == "GET" and p.endswith("/_settings"):
                return 200, settings
            return 200, "{}"
        return handler

    def test_storage_records_primary_total_docs_and_bytes_per_row_of_the_bulk_index(self):
        sc = self.sc()
        d = ProductionChecks.FakeDomain(self.storage_handler(
            '{"_all": {"primaries": {"store": {"size_in_bytes": 1000}, "docs": {"count": 8}}, "total": {"store": {"size_in_bytes": 2000}}}}'))
        sc.measure_storage(d)
        self.assertEqual({"index": "horse", "primary_store_bytes": 1000, "total_store_bytes": 2000, "docs": 8, "bytes_per_row_primary": 125.0,
                          "replicas": 1, "shards": 1}, sc.results["storage"])
        self.assertEqual(("POST", "/horse/_refresh"), d.calls[0])
        self.assertEqual(["info", "pass"], [r[3] for r in sc.rows])
        self.assertIn("125.0 bytes per row", sc.rows[0][2])

    def test_a_horse_index_with_five_shards_fails_a_named_row_because_the_legacy_template_was_hidden(self):
        sc = self.sc()
        five = '{"horse": {"settings": {"index": {"number_of_shards": "5", "number_of_replicas": "1"}}}}'
        sc.measure_storage(ProductionChecks.FakeDomain(self.storage_handler(
            '{"_all": {"primaries": {"store": {"size_in_bytes": 1000}, "docs": {"count": 8}}, "total": {"store": {"size_in_bytes": 2000}}}}', five)))
        row = [r for r in sc.rows if "primary shard" in r[0]][0]
        self.assertEqual("FAIL", row[3])
        self.assertEqual("5 shards", row[2])

    def test_storage_with_no_docs_has_a_null_bytes_per_row(self):
        sc = self.sc()
        sc.measure_storage(ProductionChecks.FakeDomain(self.storage_handler(
            '{"_all": {"primaries": {"store": {"size_in_bytes": 208}, "docs": {"count": 0}}, "total": {"store": {"size_in_bytes": 416}}}}')))
        self.assertEqual(0, sc.results["storage"]["docs"])
        self.assertIsNone(sc.results["storage"]["bytes_per_row_primary"])
        self.assertEqual(["info", "pass"], [r[3] for r in sc.rows])

    def test_a_failing_storage_read_is_an_info_row_not_measured_and_never_a_fail(self):
        for stats in ((404, "{}"), (200, "not json"), (200, '{"_all": {}}'), (403, "{}")):
            sc = self.sc()
            sc.measure_storage(ProductionChecks.FakeDomain(self.storage_handler(stats)))
            self.assertIsNone(sc.results["storage"], stats)
            self.assertEqual(["info"], [r[3] for r in sc.rows], stats)
            self.assertIn("not measured", sc.rows[0][2])

    def test_storage_raising_call_is_not_measured_and_the_result_file_keeps_it_and_holds_no_identifier(self):
        sc = self.sc()
        def boom(m, p, b):
            raise OSError("search-abc.us-east-2.es.amazonaws.com 123456789012")
        sc.measure_storage(ProductionChecks.FakeDomain(boom))
        self.assertEqual(["info"], [r[3] for r in sc.rows])
        self.assertNotIn("amazonaws", sc.rows[0][2])
        sc.new_results()
        sc.measure_storage(ProductionChecks.FakeDomain(self.storage_handler(
            '{"_all": {"primaries": {"store": {"size_in_bytes": 10}, "docs": {"count": 2}}, "total": {"store": {"size_in_bytes": 20}}}, "indices": {"horse": {"uuid": "abc"}}}')))
        path = os.path.join(tempfile.mkdtemp(), "r.json")
        self.addCleanup(shutil.rmtree, os.path.dirname(path))
        sc.write_results(path)
        text = open(path).read()
        self.assertEqual(["bytes_per_row_primary", "docs", "index", "primary_store_bytes", "replicas", "shards", "total_store_bytes"],
                         sorted(json.load(open(path))["storage"]))
        for pattern in sc.RESULTS_FORBIDDEN:
            self.assertIsNone(re.search(pattern, text), pattern)
        self.assertNotIn("uuid", text)

    def test_the_probe_phase_storage_is_merged_into_the_checks_file(self):
        sc = self.sc()
        path = os.path.join(tempfile.mkdtemp(), "results.json")
        self.addCleanup(shutil.rmtree, os.path.dirname(path))
        sc.write_results(path)
        sc.new_results(None, None, None, None, "2.19")
        sc.results["storage"] = {"index": "horse", "primary_store_bytes": 5, "total_store_bytes": 10, "docs": 1,
                                 "bytes_per_row_primary": 5.0, "replicas": 1, "shards": 5}
        sc.write_results(path)
        self.assertEqual(5, json.load(open(path))["storage"]["primary_store_bytes"])
        sc.new_results(None, None, None, None, "2.19")   # a probe whose storage read failed keeps what is there
        sc.write_results(path)
        self.assertEqual(5, json.load(open(path))["storage"]["primary_store_bytes"])

    def stage_handler(self, horse=(1000, 2000, 10), proj=(300, 600, 30), alloc='[{"disk.percent": "40", "disk.used": "400", "disk.total": "1000"}, {"disk.percent": "55.5", "disk.used": "555", "disk.total": "1000"}, {"disk.percent": null}]'):
        def stats(v):
            return json.dumps({"_all": {"primaries": {"store": {"size_in_bytes": v[0]}, "docs": {"count": v[2]}}, "total": {"store": {"size_in_bytes": v[1]}}}})
        def handler(m, p, b):
            if "_cat/allocation" in p:
                return alloc if isinstance(alloc, tuple) else (200, alloc)
            for name, v in (("horse", horse), ("projection_dragons", proj)):
                if p.startswith(f"/{name}/_stats"):
                    return v if isinstance(v, tuple) and len(v) == 2 else (200, stats(v))
                if p == f"/{name}/_settings":
                    return 200, json.dumps({name: {"settings": {"index": {"number_of_shards": "1", "number_of_replicas": "1"}}}})
            return 200, "{}"
        return handler

    def test_a_stage_records_both_indices_bytes_per_row_replicas_and_every_nodes_disk_percent(self):
        sc = self.sc()
        sc.new_results()
        sc.record_storage(ProductionChecks.FakeDomain(self.stage_handler()), "after_bulk_load", rows_loaded=8)
        st = sc.results["storage"]
        h = st["stages"][0]["indices"]["horse"]
        self.assertEqual((1000, 2000, 125.0, 250.0, 1), (h["primary_store_bytes"], h["total_store_bytes"], h["bytes_per_row_primary"], h["bytes_per_row_total"], h["replicas"]))
        self.assertEqual(10.0, st["stages"][0]["indices"]["projection_dragons"]["bytes_per_row_primary"])   # its own docs, not the rows loaded
        self.assertEqual([40.0, 55.5], [n["disk_used_percent"] for n in st["stages"][0]["node_disk"]])   # the UNASSIGNED row is left out
        self.assertEqual((55.5, 125.0, 250.0, 1), (st["disk_used_percent_max"], st["bytes_per_row_primary"], st["bytes_per_row_total"], st["replicas"]))
        self.assertEqual(["info"], [r[3] for r in sc.rows])

    def test_each_projection_appends_a_stage_and_the_flat_figures_stay_those_of_the_load(self):
        sc = self.sc()
        sc.new_results()
        d = ProductionChecks.FakeDomain(self.stage_handler())
        sc.record_storage(d, "after_bulk_load", rows_loaded=8)
        sc.record_storage(ProductionChecks.FakeDomain(self.stage_handler(horse=(5000, 10000, 80))), "after_projection", target_rows=1000)
        st = sc.results["storage"]
        self.assertEqual(["after_bulk_load", "after_projection"], [e["stage"] for e in st["stages"]])
        self.assertEqual(1000, st["primary_store_bytes"])
        self.assertEqual(1000, st["stages"][1]["target_rows"])
        self.assertEqual(62.5, st["stages"][1]["indices"]["horse"]["bytes_per_row_primary"])

    def test_a_stats_read_the_role_may_not_make_is_not_measured_with_no_403_recorded_and_no_failure(self):
        sc = self.sc()
        sc.new_results()
        sc.forbidden[:] = []
        class Denied:
            def call(self, m, p, b=None):
                sc.forbidden.append((p, "no"))
                return 403, "forbidden"
            call_quiet = sc.Domain.call_quiet
        sc.record_storage(Denied(), "after_bulk_load", rows_loaded=8)
        self.assertEqual([], sc.forbidden)
        st = sc.results["storage"]
        self.assertIsNone(st["primary_store_bytes"])
        self.assertEqual(["info"], [r[3] for r in sc.rows])
        self.assertIn("not measured", sc.rows[0][2])
        self.assertEqual(3, len(st["stages"][0]["not_measured"]))

    def test_a_raising_domain_never_fails_the_run_and_the_file_holds_no_identifier(self):
        sc = self.sc()
        sc.new_results()
        def boom(m, p, b):
            raise OSError("search-abc.us-east-2.es.amazonaws.com 123456789012")
        sc.record_storage(ProductionChecks.FakeDomain(boom), "after_bulk_load", rows_loaded=8)
        self.assertEqual(["info"], [r[3] for r in sc.rows])
        path = os.path.join(tempfile.mkdtemp(), "r.json")
        self.addCleanup(shutil.rmtree, os.path.dirname(path))
        sc.write_results(path)
        text = open(path).read()
        for pattern in sc.RESULTS_FORBIDDEN:
            self.assertIsNone(re.search(pattern, text), pattern)
        self.assertNotIn("amazonaws", text)

    def test_the_bulk_load_and_each_projection_record_a_stage_in_the_projection_phase(self):
        import inspect
        src = inspect.getsource(self.sc().check_bulk_load) + inspect.getsource(self.sc().check_projection_scale)
        self.assertIn('record_storage(domain, "after_bulk_load", rows_loaded=entry["rows_stored"])', src)
        self.assertIn('record_storage(domain, "after_projection", target_rows=target)', src)

    def test_the_engine_role_gets_the_stats_rights_the_stage_reads_need(self):
        sc = self.sc()
        self.assertIn("indices:monitor/stats", json.loads(sc.DEFAULT_LOAD_ACTIONS))
        self.assertIn("indices:monitor/stats", open(os.path.join(SMOKE, "smoke.sh")).read())
        role = json.load(open(os.path.join(ROOT, "docs", "deploy", "aws", "fgac-role.json")))
        self.assertIn("cluster:monitor/nodes/stats", role["cluster_permissions"])

    def test_the_role_body_is_what_smoke_sh_builds(self):
        sc = self.sc()
        role = sc.role_body(os.path.join(ROOT, "docs", "deploy", "aws", "fgac-role.json"), __import__("json").loads(sc.DEFAULT_LOAD_ACTIONS))
        self.assertEqual(sc.ROLE_PATTERNS, role["index_permissions"][0]["index_patterns"])
        self.assertEqual(sc.ROLE_PATTERNS, role["index_permissions"][-1]["index_patterns"])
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
        self.assertIn("smoke.sh scale-args", w)  # the load arguments come from smoke.sh (ScaleInput pins them)
        self.assertRegex(w, r"minimize_permissions:\n\s+description:.*\n\s+required: false\n\s+type: boolean\n\s+default: false")
        self.assertLess(w.index("--phase probe"), w.index("--phase minimize"))
        self.assertLess(w.index("--phase minimize"), w.index("--phase refresh"))
        ci = open(os.path.join(ROOT, ".github", "workflows", "ci.yml")).read()
        self.assertIn("--bulk-rows 20000 --bulk-request-rows 5000 --load-streams 2 --projection-sizes 10,1000,10000 --restore-after-bulk", ci)


class FeatureChecks(unittest.TestCase):
    """--feature-checks (the 0.17.0 features): knn, budgets, subgraph and the routes fuse-mcp calls. A FakeEngine answers like a
    working engine; `broken` names the features it gets wrong, and each check must turn to FAIL for its own feature."""
    class FakeEngine:
        def __init__(self, sc, broken=()):
            self.sc, self.broken, self.docs = sc, set(broken), sc.knn_docs()
            self.dragons = [{"eType": "Dragon", "id": f"d{i}"} for i in range(12)]
            self.own = [{"rType": "Own", "rID": f"o{i}", "entityA": {"eType": "Person", "eID": f"p{i % 5}"},
                         "entityB": {"eType": "Dragon", "eID": f"d{i}"}} for i in range(sc.edges_with_both_ends(*sc.HOPS[1][5:]))]
            self.persons = {f"p{i % 5}" for i in range(len(self.own))}
            self.saved = False

        def refuse(self, url, code, text):
            raise urllib.error.HTTPError(url, code, text, {}, __import__("io").BytesIO(text.encode()))

        def __call__(self, method, url, body=None, timeout=0):
            sc, path = self.sc, url.split("/fuse", 1)[-1]
            if "/catalog/ontology" in path and method == "POST" or "indexProvider" in path or path.endswith("/init"):
                return {}
            if path.startswith("/query/cypher") and method == "POST" and "parameters" in body:   # knn, with the vector in parameters
                v = body["parameters"]["v"]
                k = int(re.search(r"knn\(p.embedding, \$v, (\d+)\)", body["query"]).group(1))
                ids = sc.nearest_ids(self.docs, v, k)
                if "knn" in self.broken:
                    ids = ids[::-1]
                return {"data": [{"eType": "Paper", "eID": i} for i in ids]}
            refused = "traversal budget exceeded: maxNodes=3 at hop 'A'. Narrow the pattern"
            # Q53: "budget-500" answers the refusal's text with a 500, as the engine did before the fix
            refusal_status = 500 if "budget-500" in self.broken else 422
            if path == "/query" and method == "POST" and "createCursorRequest" not in body:   # budgets, page route
                return {"data": {"resourceId": body["id"]}}
            if re.fullmatch(r"/query/[^/]+/cursor", path) and method == "POST":
                return {"data": {"resourceId": "1"}}
            if re.fullmatch(r"/query/[^/]+/cursor/1/page", path) and method == "POST":
                if "budgets" in self.broken:
                    return {"data": {"resourceId": "1"}}
                self.refuse(url, refusal_status, refused)
            if path == "/query" and method == "POST":   # budgets
                budget = body["createCursorRequest"].get("budget")
                if "budgets" in self.broken or not budget:
                    return {"data": self.own[:10]}
                if budget.get("onBreach") == "truncate":
                    return {"data": {"truncated": {"budget": "maxNodes", "limit": 3, "hop": "A"}, "rows": self.own[:3]}}
                self.refuse(url, refusal_status, refused)
            if "cursorType=subgraph" in path:
                return self.subgraph()
            if path.startswith("/query/cypher/run"):
                if "cursorType=projection" in path:
                    self.saved = True
                    return {"data": {"resourceId": "saved1"}}
                return {"data": self.own + self.dragons[:12] + [{"eType": "Person", "id": i} for i in self.persons]}
            if path == "/catalog/ontology":
                return {"data": [{"ont": "Dragons", "entityTypes": [{}, {}], "relationshipTypes": [{}]}]}
            if path == "/catalog/ontology/Dragons":
                ai = {} if "mcp" in self.broken else {"aiContext": {"description": "a dragon"}}
                return {"data": {"entityTypes": [dict(eType="Dragon", **ai)], "relationshipTypes": [dict(rType="Fire", **ai)]}}
            if path.endswith("/plan/print"):
                return {"data": "" if "mcp" in self.broken else "plan: A -> B"}
            if path.startswith("/query/smoke-mcp-explain") or path.startswith("/query/cypher"):
                return {}
            if path.startswith("/projection?"):
                return {"data": {"results": [] if "mcp" in self.broken else [{"queryId": "saved1"}]}}
            if path.startswith("/query/saved1/projection/aggregate"):
                return {"data": {"groups": [{"tag": "d"}]}}
            if path.startswith("/query/saved1/projection"):
                return {"data": {"total": 12, "results": {"assignments": [{}] * 5}}}
            raise AssertionError(f"unexpected call {method} {url}")

        def subgraph(self):
            sc = self.sc
            nodes = [{"id": i, "type": "Person", "hop": 0} for i in sorted(self.persons)] + \
                    [{"id": f"d{i}", "type": "Dragon", "hop": 1} for i in range(len(self.own))]
            edges = [{"id": f"o{i}", "type": "Own", "hop": 1, "source": {"type": "Person", "id": "x"}, "target": {"type": "Dragon", "id": "y"}}
                     for i in range(len(self.own))]
            if "subgraph" in self.broken:
                edges = edges[:-1]                 # one edge missing
            if "subgraph-twice" in self.broken:
                edges = edges[:-1] + [edges[0]]    # one edge twice, one missing: the count is right
            page = {"resultType": "subgraph", "rows": len(edges), "nodes": nodes, "edges": edges}
            return {"data": {"cursorResourceInfos": [{"pageResourceInfos": [{"data": page}]}]}}

    def setUp(self):
        self.sc = HopExpectations().load()
        self.sc.rows.clear(); self.sc.forbidden.clear()
        self.original = self.sc.engine_http
        self.addCleanup(setattr, self.sc, "engine_http", self.original)

    def domain(self, bulk_errors=False, stored=200):
        def handler(method, path, body):
            if path.startswith("/_bulk"):
                return 200, '{"errors": %s}' % ("true" if bulk_errors else "false")
            return 200, "{}"
        return ProductionChecks.FakeDomain(handler, counts={"smoke_knn": stored})

    def run_check(self, check, broken=()):
        self.sc.rows.clear()
        self.sc.engine_http = self.FakeEngine(self.sc, broken)
        check("http://f/fuse", self.domain())
        return {r[0]: r[3] for r in self.sc.rows}

    def test_the_generated_vectors_are_deterministic_and_the_nearest_are_far_apart_enough_to_order(self):
        sc = self.sc
        self.assertEqual(sc.knn_docs(), sc.knn_docs())
        self.assertEqual(200, len(sc.knn_docs()))
        self.assertEqual({16}, {len(d["embedding"]) for d in sc.knn_docs()})
        for label, v in sc.knn_queries():
            sims = sorted((sc.cosine(d["embedding"], v) for d in sc.knn_docs()), reverse=True)
            self.assertTrue(all(a - b > 1e-3 for a, b in zip(sims, sims[1:6])), label)   # float32 cannot swap them
        self.assertEqual("p5", sc.nearest_ids(sc.knn_docs(), sc.knn_vector(5), 1)[0])

    def test_knn_passes_when_the_engine_returns_the_k_nearest_in_order(self):
        v = self.run_check(self.sc.check_knn)
        self.assertEqual(4, len(v), v)   # the load and three query vectors
        self.assertEqual({"pass"}, set(v.values()), v)

    def test_knn_fails_when_the_order_is_wrong(self):
        v = self.run_check(self.sc.check_knn, broken=("knn",))
        self.assertEqual(3, sum(x == "FAIL" for x in v.values()), v)

    def test_knn_fails_when_the_load_stored_fewer_documents(self):
        self.sc.engine_http = self.FakeEngine(self.sc)
        self.sc.check_knn("http://f/fuse", self.domain(stored=150))
        self.assertEqual("FAIL", self.sc.rows[0][3])
        self.sc.rows.clear()
        self.sc.check_knn("http://f/fuse", self.domain(bulk_errors=True))
        self.assertEqual("FAIL", self.sc.rows[0][3])

    def test_knn_fails_when_the_index_cannot_be_created_and_does_not_query(self):
        self.sc.engine_http = self.FakeEngine(self.sc)
        self.sc.check_knn("http://f/fuse", ProductionChecks.FakeDomain(lambda m, p, b: (400, '{"error": "no knn plugin"}')))
        self.assertEqual(["FAIL"], [r[3] for r in self.sc.rows])

    def test_knn_goes_on_when_the_index_already_exists(self):
        self.sc.engine_http = self.FakeEngine(self.sc)
        d = ProductionChecks.FakeDomain(lambda m, p, b: (400, "resource_already_exists_exception") if m == "PUT" else
                                        (200, '{"errors": false}'), counts={"smoke_knn": 200})
        self.sc.check_knn("http://f/fuse", d)
        self.assertEqual({"pass"}, {r[3] for r in self.sc.rows})
        self.assertNotIn("DELETE", [c[0] for c in d.calls])   # a delete of a missing index is a 403 for the engine role

    def test_budgets_pass_when_fail_is_refused_with_the_hop_and_truncate_is_flagged(self):
        v = self.run_check(self.sc.check_budgets)
        self.assertEqual(4, len(v))
        self.assertEqual({"pass"}, set(v.values()), v)
        self.assertEqual(2, sum("HTTP 422" in str(r[2]) for r in self.sc.rows))

    def test_budgets_fail_when_the_budget_is_ignored(self):
        v = self.run_check(self.sc.check_budgets, broken=("budgets",))
        self.assertEqual(3, sum(x == "FAIL" for x in v.values()), v)

    def test_budgets_fail_when_the_refusal_is_a_500_with_the_right_text(self):
        # Q53: the text alone no longer passes; the status must be 422 on POST /query and on the page route
        v = self.run_check(self.sc.check_budgets, broken=("budget-500",))
        self.assertEqual(2, sum(x == "FAIL" for x in v.values()), v)

    def test_subgraph_passes_and_its_edge_count_is_the_csv_count(self):
        v = self.run_check(self.sc.check_subgraph)
        self.assertEqual(5, len(v))
        self.assertEqual({"pass"}, set(v.values()), v)
        self.assertTrue(any("CSV 96" in r[1] for r in self.sc.rows))

    def test_subgraph_fails_when_an_edge_is_missing(self):
        v = self.run_check(self.sc.check_subgraph, broken=("subgraph",))
        self.assertEqual(["subgraph: distinct Own edges = the CSV edges whose two vertices exist"], [k for k, x in v.items() if x == "FAIL"])

    def test_subgraph_fails_when_an_edge_comes_twice(self):
        v = self.run_check(self.sc.check_subgraph, broken=("subgraph-twice",))
        self.assertEqual(["subgraph: no node or edge twice"], [k for k, x in v.items() if x == "FAIL"])

    def test_mcp_routes_pass_when_the_engine_answers_what_fuse_mcp_reads(self):
        v = self.run_check(self.sc.check_mcp_routes)
        self.assertEqual(7, len(v))
        self.assertEqual({"pass"}, set(v.values()), v)

    def test_mcp_routes_fail_without_aicontext_plan_and_listing(self):
        v = self.run_check(self.sc.check_mcp_routes, broken=("mcp",))
        failed = [k for k, x in v.items() if x == "FAIL"]
        self.assertEqual(3, len(failed), v)   # aiContext, plan, projection listing

    def test_mcp_explain_deletes_its_throwaway_query_even_when_the_plan_fails(self):
        seen = []
        engine = self.FakeEngine(self.sc)

        def http(m, u, b=None, t=0):
            seen.append((m, u.split("/fuse", 1)[-1]))
            if u.endswith("/plan/print"):
                raise urllib.error.HTTPError(u, 500, "boom", {}, None)
            return engine(m, u, b, t)
        self.sc.engine_http = http
        with self.assertRaises(urllib.error.HTTPError):
            self.sc.check_mcp_routes("http://f/fuse", self.domain())
        self.assertIn(("DELETE", "/query/smoke-mcp-explain"), seen)

    def test_an_error_in_one_feature_is_a_fail_row_and_the_next_feature_still_runs(self):
        sc, ran = self.sc, []
        for name in ("check_load", "check_counts", "check_hops", "check_fuse_system", "check_index_settings", "check_latency",
                     "check_concurrency", "check_projection_and_delete"):
            self.addCleanup(setattr, sc, name, getattr(sc, name))
            setattr(sc, name, lambda *a, **k: None)
        self.addCleanup(setattr, sc, "FEATURE_CHECKS", sc.FEATURE_CHECKS)
        self.addCleanup(setattr, sc.load_tutorial, "http", sc.load_tutorial.http)

        def boom(fuse, domain):
            raise RuntimeError("engine down")
        boom.__name__ = "check_boom"
        sc.FEATURE_CHECKS = (boom, lambda fuse, domain: ran.append("next"))
        with contextlib.redirect_stdout(io.StringIO()):
            code = sc.main(["--local-opensearch", "http://127.0.0.1:9", "--feature-checks"])
        self.assertEqual(["next"], ran)
        self.assertEqual(1, code)
        self.assertIn(("check_boom", "FAIL"), [(r[0], r[3]) for r in sc.rows])
        self.assertIn("RuntimeError", [r for r in sc.rows if r[0] == "check_boom"][0][2])

    def test_the_flag_runs_all_four_features_and_both_workflows_pass_it(self):
        self.assertEqual(["check_knn", "check_budgets", "check_subgraph", "check_mcp_routes"], [f.__name__ for f in self.sc.FEATURE_CHECKS])
        ci = open(os.path.join(ROOT, ".github", "workflows", "ci.yml")).read()
        self.assertRegex(ci, r"smoke_checks\.py --local-opensearch http://localhost:9200 --reset \\\n\s+--feature-checks")
        self.assertRegex(workflow_text(), r"smoke_checks\.py --endpoint .* \\\n\s+--feature-checks")

    def test_the_engine_role_may_use_the_knn_index(self):
        self.assertIn("smoke_knn", self.sc.ROLE_PATTERNS)
        self.assertNotIn("smoke_knn", self.sc.PATTERNS)   # the loader's one refresh call names PATTERNS; a missing index there is a 404 (CI, first try)
        shell = re.search(r"DRAGONS_PATTERNS='(\[.*?\])'", open(SCRIPTS[0]).read()).group(1)
        self.assertEqual(self.sc.ROLE_PATTERNS, __import__("json").loads(shell))
        self.assertIn('"smoke_knn"', open(SCRIPTS[0]).read())


FAKE_MCP = r"""
import json, os, sys, time
mode = sys.argv[1]
TOOLS = ["list_ontologies", "get_ontology", "run_cypher", "explain_cypher", "list_projections", "read_projection", "aggregate_projection"]
if mode == "missing":
    TOOLS.remove("run_cypher")
if mode == "extra":
    TOOLS += ["search_by_text"]
if mode == "exit":
    sys.stderr.write("boom: cannot reach arn:aws:es:us-east-2:123456789012:domain/x\n"); sys.exit(3)
if mode == "nonjson":
    print("Server starting on stdout, which breaks the protocol"); sys.stdout.flush(); time.sleep(30)
def out(o):
    print(json.dumps(o)); sys.stdout.flush()
def text(t, err=False):
    return {"content": [{"type": "text", "text": t}], "isError": err}
for line in sys.stdin:
    m = json.loads(line)
    if "id" not in m:
        continue
    if mode == "hang" and m["method"] == "tools/list":
        time.sleep(30)
    if m["method"] == "initialize":
        out({"jsonrpc": "2.0", "method": "notifications/message", "params": {"data": "hello"}})   # a notification before the answer
        r = {"protocolVersion": "2024-11-05", "capabilities": {"tools": {}}, "serverInfo": {"name": "yang-db", "version": "x"}}
    elif m["method"] == "tools/list":
        r = {"tools": [{"name": t, "inputSchema": {"type": "object"}} for t in TOOLS]}
    elif m["params"]["name"] == "list_ontologies":
        r = text(json.dumps([{"ontology": "Dragons", "entityTypes": 5}]))
    else:
        rows = [] if mode == "norows" else [{"eType": "Dragon", "id": "d1"}]
        r = text(json.dumps({"data": {"entities": rows}}), err=(mode == "toolerror"))
    out({"jsonrpc": "2.0", "id": m["id"], "result": r})
"""


class McpProcessCheck(unittest.TestCase):
    """--mcp-cmd: the fuse-mcp process driven over stdio. A fake stdio MCP server (a Python script) stands in for the Java process."""
    def setUp(self):
        sys.path[:0] = [SMOKE, os.path.join(ROOT, "docker", "e2e")]
        try:
            import smoke_checks
        finally:
            del sys.path[:2]
        self.sc = smoke_checks
        self.sc.rows.clear()
        d = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, d, True)
        self.script = os.path.join(d, "fake_mcp.py")
        open(self.script, "w").write(FAKE_MCP)

    def run_mode(self, mode, timeout=20):
        self.sc.rows.clear()
        self.sc.check_mcp_process("http://localhost:8888/fuse", [sys.executable, self.script, mode], timeout=timeout)
        return {r[0]: (r[3], r[2]) for r in self.sc.rows}

    def failed(self, v):
        return [k for k, x in v.items() if x[0] == "FAIL"]

    def test_happy_path_initializes_lists_the_tools_and_calls_two_of_them(self):
        v = self.run_mode("happy")
        self.assertEqual([], self.failed(v), v)
        self.assertEqual({"pass", "info"}, {x[0] for x in v.values()})
        self.assertEqual(5, len(v), v)   # initialize, tools/list, other tools (info), list_ontologies, run_cypher
        self.assertEqual("none", v["mcp process: other tools found (not required)"][1])

    def test_a_tool_that_main_may_not_have_yet_is_info_and_not_required(self):
        v = self.run_mode("extra")
        self.assertEqual([], self.failed(v), v)
        self.assertEqual(("info", "search_by_text"), v["mcp process: other tools found (not required)"])

    def test_a_missing_required_tool_fails_and_names_it(self):
        v = self.run_mode("missing")
        self.assertEqual(["mcp process: tools/list holds the required tools"], self.failed(v), v)
        self.assertIn("run_cypher", v["mcp process: tools/list holds the required tools"][1])

    def test_a_process_that_exits_early_fails_cleanly_with_its_exit_code_and_a_scrubbed_stderr(self):
        v = self.run_mode("exit")
        self.assertEqual(["mcp process: drive over stdio"], self.failed(v), v)
        text = v["mcp process: drive over stdio"][1]
        self.assertIn("exit code 3", text)
        self.assertNotIn("123456789012", text)
        self.assertNotIn("arn:", text)

    def test_stdout_that_is_not_json_rpc_fails_cleanly(self):
        v = self.run_mode("nonjson")
        self.assertEqual(["mcp process: drive over stdio"], self.failed(v), v)
        self.assertIn("not JSON-RPC", v["mcp process: drive over stdio"][1])

    def test_a_process_that_does_not_answer_times_out_and_is_killed(self):
        t0 = __import__("time").time()
        v = self.run_mode("hang", timeout=2)
        self.assertEqual(["mcp process: drive over stdio"], self.failed(v), v)
        self.assertIn("no answer in 2 s", v["mcp process: drive over stdio"][1])
        self.assertLess(__import__("time").time() - t0, 15)

    def test_a_run_cypher_without_rows_and_a_tool_error_both_fail(self):
        for mode in ("norows", "toolerror"):
            v = self.run_mode(mode)
            self.assertEqual(["mcp process: tools/call run_cypher returns rows"], self.failed(v), (mode, v))

    def test_a_command_that_cannot_start_fails_cleanly(self):
        self.sc.rows.clear()
        self.sc.check_mcp_process("http://localhost:8888/fuse", ["/no/such/java", "-jar", "x.jar"], timeout=2)
        self.assertEqual(["FAIL"], [r[3] for r in self.sc.rows])

    def test_the_process_gets_the_engine_url_without_fuse_and_no_credentials(self):
        saved = dict(os.environ)
        self.addCleanup(lambda: (os.environ.clear(), os.environ.update(saved)))
        os.environ.update({"AWS_SECRET_ACCESS_KEY": "s", "AWS_SESSION_TOKEN": "t", "YANGDB_API_KEY": "k", "ENGINE_AWS_SECRET_ACCESS_KEY": "e"})
        env = self.sc.mcp_env("http://localhost:8888/fuse")
        self.assertEqual("http://localhost:8888", env["YANGDB_URL"])
        self.assertEqual([], [k for k in env if k.startswith(("AWS", "ENGINE", "YANGDB_API"))])

    def test_the_cli_runs_it_only_with_mcp_cmd_and_both_workflows_pass_the_jar(self):
        self.assertIn('p.add_argument("--mcp-cmd"', open(os.path.join(SMOKE, "smoke_checks.py")).read())
        for wf in ("aws-smoke.yml", "ci.yml"):
            text = open(os.path.join(ROOT, ".github", "workflows", wf)).read()
            self.assertIn('--mcp-cmd "java -jar $MCP_JAR"' if wf == "ci.yml" else 'MCP_CMD="java -jar $MCP_JAR"', text, wf)
            self.assertIn("jar-with-dependencies.jar", text, wf)


class PublishedEngineImage(unittest.TestCase):
    """engine_image: a published image instead of the build (offline pre-flight, workflow gates, results.json, the mcp row)."""
    GOOD = "ghcr.io/yang-db/yang.db:0.18.0"

    def sh(self, *args, **env):
        e = {k: v for k, v in os.environ.items() if not k.startswith(("SMOKE_", "GITHUB_", "ENGINE_"))}
        e.update(AWS_REGION="us-east-2", **env)
        return subprocess.run(["bash", SMOKE_SH, *args], env=e, capture_output=True, text=True)

    def test_a_release_tag_of_the_project_registry_passes_and_empty_means_build(self):
        for tag in (self.GOOD, "ghcr.io/yang-db/yang.db:1.20.13", ""):
            r = self.sh("preflight", SMOKE_ENGINE_IMAGE=tag)
            self.assertEqual(0, r.returncode, (tag, r.stderr))

    def test_everything_else_is_refused_before_any_aws_call(self):
        for tag in ("yangdb/yang.db:0.18.0", "docker.io/yang-db/yang.db:0.18.0", "ghcr.io/other/yang.db:0.18.0",
                    "ghcr.io/yang-db/other:0.18.0", "ghcr.io/yang-db/yang.db:latest", "ghcr.io/yang-db/yang.db:v0.18.0",
                    "ghcr.io/yang-db/yang.db:0.18", "ghcr.io/yang-db/yang.db:0.18.0-SNAPSHOT", "ghcr.io/yang-db/yang.db",
                    "ghcr.io/yang-db/yang.db:0.18.0@sha256:abc", "ghcr.io/yang-db/yang.db:0.18.0 --privileged",
                    "yangdb/yang.db:Dragons"):
            r = self.sh("preflight", SMOKE_ENGINE_IMAGE=tag)
            self.assertEqual(2, r.returncode, tag)
            self.assertIn("engine_image", r.stderr, tag)
            self.assertIn("ghcr.io/yang-db/yang.db:0.18.0", r.stderr)

    def test_image_args_and_the_engine_use_the_published_tag_only_when_set(self):
        self.assertEqual(f"--engine-image {self.GOOD}", self.sh("image-args", SMOKE_ENGINE_IMAGE=self.GOOD).stdout.strip())
        self.assertEqual("", self.sh("image-args").stdout.strip())
        text = open(SMOKE_SH).read()
        self.assertIn('ENGINE_IMAGE="${PUBLISHED_IMAGE:-${ENGINE_IMAGE:-yangdb/yang.db:Dragons}}"', text)

    def sc(self):
        sc = HopExpectations().load()
        importlib.reload(sc)
        return sc

    def test_results_json_records_the_image_or_null(self):
        sc = self.sc()
        sc.new_results("off", "t3.small.search", 10, None, "2.19", "2026-12-18", engine_image=self.GOOD)
        self.assertEqual(self.GOOD, sc.results["engine_image"])
        path = os.path.join(tempfile.mkdtemp(), "results.json")
        self.addCleanup(shutil.rmtree, os.path.dirname(path))
        sc.write_results(path)
        self.assertEqual(self.GOOD, json.load(open(path))["engine_image"])
        sc.new_results("off", "t3.small.search", 10, None, "2.19", "2026-12-18")
        self.assertIsNone(sc.results["engine_image"])

    def test_the_mcp_row_is_info_without_the_build_and_the_cli_takes_the_flag(self):
        sc = self.sc()
        sc.rows.clear()
        sc.mcp_step("http://x", None, self.GOOD)
        self.assertEqual([("mcp process", "-", "not run: needs the build (the fuse-mcp jar; this run uses a published engine image)", "info")], sc.rows)
        sc.rows.clear()
        sc.mcp_step("http://x", None, None)   # the usual run without --mcp-cmd (CI never does this): no row, as before
        self.assertEqual([], sc.rows)
        self.assertIn('p.add_argument("--engine-image"', open(os.path.join(SMOKE, "smoke_checks.py")).read())

    def test_workflow_gates_the_build_on_the_input_and_keeps_the_default_build(self):
        w = workflow_text()
        self.assertRegex(w, r'(?s)      engine_image:\n.*?default: ""')
        self.assertIn("SMOKE_ENGINE_IMAGE: ${{ github.event.inputs.engine_image }}", w)
        gate = "if: ${{ github.event.inputs.engine_image == '' }}"
        for step in ("- uses: actions/setup-java@v4", "- name: Build the distribution", "- name: Build the YANG-DB image"):
            self.assertIn(gate, re.search(rf"(?s){re.escape(step)}.*?(?=\n      - |\Z)", w).group(0), step)
        pull = re.search(r"(?s)- name: Pull the published engine image.*?(?=\n      - |\Z)", w).group(0)
        self.assertIn("if: ${{ github.event.inputs.engine_image != '' }}", pull)
        self.assertIn("docker pull", pull)
        self.assertIn("GITHUB_STEP_SUMMARY", pull)
        self.assertLess(w.index("smoke.sh preflight"), w.index("Pull the published engine image"))
        self.assertLess(w.index("smoke.sh preflight"), w.index("smoke.sh create"))
        self.assertIn("smoke.sh image-args", w)
        self.assertIn('${MCP_CMD:+--mcp-cmd "$MCP_CMD"}', w)
        self.assertRegex(re.split(r"(?m)^      - ", w)[-1], DELETE_ALWAYS)
        self.assertNotIn("github.event.inputs.engine_image", workflow_text().split("workflow_dispatch")[0])


class EngineHeapInput(unittest.TestCase):
    """engine_heap: the workflow input behind SMOKE_ENGINE_HEAP (pre-flight, workflow text, results.json)."""

    def sh(self, *args, **env):
        e = {k: v for k, v in os.environ.items() if not k.startswith(("SMOKE_", "GITHUB_", "ENGINE_"))}
        e.update(AWS_REGION="us-east-2", **env)
        return subprocess.run(["bash", SMOKE_SH, *args], env=e, capture_output=True, text=True)

    def test_workflow_input_exists_defaults_empty_and_is_passed(self):
        w = workflow_text()
        self.assertRegex(w, r'(?s)      engine_heap:\n.*?type: string\n        default: ""')
        self.assertIn("SMOKE_ENGINE_HEAP: ${{ github.event.inputs.engine_heap }}", w)
        self.assertNotIn("github.event.inputs.engine_heap", w.split("workflow_dispatch")[0])
        self.assertLess(w.index("smoke.sh preflight"), w.index("smoke.sh create"))

    def test_a_bad_value_stops_the_workflow_preflight_and_empty_passes(self):
        for v in ("2g", "1536m", "512M", ""):
            self.assertEqual(0, self.sh("preflight", SMOKE_ENGINE_HEAP=v).returncode, v)
        for v in ("lots", "0g", "2", "2gb", "-1g", "2g --privileged", "1.5g"):
            r = self.sh("preflight", SMOKE_ENGINE_HEAP=v)
            self.assertEqual(2, r.returncode, v)
            self.assertIn("SMOKE_ENGINE_HEAP", r.stderr, v)

    def test_image_args_carry_the_heap_only_when_set(self):
        self.assertEqual("--engine-heap 2g", self.sh("image-args", SMOKE_ENGINE_HEAP="2g").stdout.strip())
        both = self.sh("image-args", SMOKE_ENGINE_HEAP="2g", SMOKE_ENGINE_IMAGE="ghcr.io/yang-db/yang.db:0.18.0").stdout.strip()
        self.assertEqual("--engine-image ghcr.io/yang-db/yang.db:0.18.0 --engine-heap 2g", both)
        self.assertEqual("", self.sh("image-args").stdout.strip())

    def test_results_json_records_the_heap_or_null(self):
        sc = HopExpectations().load()
        importlib.reload(sc)
        sc.new_results("off", "t3.small.search", 10, None, "2.19", "2026-12-18", engine_heap="2g")
        self.assertEqual("2g", sc.results["engine_heap"])
        path = os.path.join(tempfile.mkdtemp(), "results.json")
        self.addCleanup(shutil.rmtree, os.path.dirname(path))
        sc.write_results(path)
        self.assertEqual("2g", json.load(open(path))["engine_heap"])
        sc.new_results("off", "t3.small.search", 10, None, "2.19", "2026-12-18")
        self.assertIsNone(sc.results["engine_heap"])
        self.assertIn('p.add_argument("--engine-heap"', open(os.path.join(SMOKE, "smoke_checks.py")).read())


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

    def test_the_steps_need_a_domain_and_teardown_stays_always(self):
        for name in ("Assume the deployer role again (the checks can outlast", "Service probe"):
            self.assertIn("if: ${{ !cancelled() && env.SMOKE_ENDPOINT != '' }}", self.step(name), name)
        self.assertRegex(self.step("Delete the domain and verify"), DELETE_ALWAYS)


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
            self.assertIn(f"::add-mask::{v}", r.stderr)
            self.assertNotIn(v, r.stdout)   # tee writes stdout to refresh.log, which is uploaded
        self.assertIn("--duration-seconds 900", fa.calls())
        self.assertNotIn("SK", r.stderr.replace("::add-mask::SK", ""))
        self.assertFalse(os.path.exists(os.path.join(creds, "current.json.tmp")))


class RunLongerThanTheSession(unittest.TestCase):
    """The deployer's and the engine role's sessions last an hour; the 10,000,000-row run outlasted them (2026-12-26). A fake GitHub
    OIDC endpoint (curl), a fake aws that refuses the job's first, expired credentials and issues a new engine set per call, and
    a stub domain that accepts only the set it is told is valid."""

    AWS = """#!/usr/bin/env bash
echo "$*" >> "$FAKE/aws.log"
if [ -n "${AWS_ACCESS_KEY_ID:-}" ] || [ "$(cat "$AWS_WEB_IDENTITY_TOKEN_FILE")" != OIDC-VALUE ] || [ "$AWS_ROLE_ARN" != "$DEPLOYER_ROLE_ARN" ] || [ -f "$FAKE/refuse" ]; then
    echo "An error occurred (ExpiredToken) when calling the AssumeRole operation: arn:aws:sts::123456789012:assumed-role/private-name/x" >&2; exit 254
fi
case "$1 $2" in
  "sts get-caller-identity") echo 123456789012 ;;
  "sts assume-role") echo x >> "$FAKE/sets"; n=$(($(wc -l < "$FAKE/sets")))
     echo "{\\"AccessKeyId\\":\\"KEYVALUE$n\\",\\"SecretAccessKey\\":\\"SECRETVALUE$n\\",\\"SessionToken\\":\\"TOKENVALUE$n\\",\\"Expiration\\":\\"2030-01-01T0$n:00:00+00:00\\"}" ;;
esac
"""
    CURL = """#!/usr/bin/env bash
echo "$*" >> "$FAKE/curl.log"
for a in "$@"; do case "$a" in @*) grep -qx 'Authorization: bearer REQUEST-VALUE' "${a#@}" || exit 22 ;; esac; done
echo '{"value":"OIDC-VALUE"}'
"""

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp)
        for name, body in (("aws", self.AWS), ("curl", self.CURL)):
            with open(os.path.join(self.tmp, name), "w") as f:
                f.write(body)
            os.chmod(os.path.join(self.tmp, name), 0o755)
        self.creds = os.path.join(self.tmp, "creds")
        self.file = os.path.join(self.creds, "current.json")
        base = {k: v for k, v in os.environ.items() if not k.startswith(("SMOKE_", "GITHUB_", "AWS_"))}
        self.env = dict(base, PATH=self.tmp + os.pathsep + os.environ["PATH"], FAKE=self.tmp, AWS_REGION="us-east-2", SMOKE_ENGINE_CREDS_DIR=self.creds,
                        DEPLOYER_ROLE_ARN="arn:aws:iam::123456789012:role/private-name", AWS_ACCESS_KEY_ID="OLDKEY", AWS_SECRET_ACCESS_KEY="OLDSECRET",
                        AWS_SESSION_TOKEN="OLDTOKEN", ACTIONS_ID_TOKEN_REQUEST_URL="https://oidc.example/token?v=1", ACTIONS_ID_TOKEN_REQUEST_TOKEN="REQUEST-VALUE")

    def assume(self):
        return subprocess.run(["bash", SMOKE_SH, "assume"], env=self.env, capture_output=True, text=True)

    def read(self, name):
        with open(os.path.join(self.tmp, name)) as f:
            return f.read()

    def test_assume_signs_in_again_with_a_new_oidc_token_and_prints_no_value(self):
        r = self.assume()
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("&audience=sts.amazonaws.com", self.read("curl.log"))
        self.assertIn("--duration-seconds 3600", self.read("aws.log"))
        arguments = self.read("curl.log") + self.read("aws.log")
        for v in ("KEYVALUE1", "SECRETVALUE1", "TOKENVALUE1"):
            self.assertIn(f"::add-mask::{v}", r.stderr)
            self.assertNotIn(v, r.stdout + r.stderr.replace(f"::add-mask::{v}", "") + arguments)
        for v in ("OIDC-VALUE", "REQUEST-VALUE", "OLDSECRET", "123456789012", "private-name"):
            self.assertNotIn(v, r.stdout + r.stderr)
        for v in ("OIDC-VALUE", "REQUEST-VALUE", "OLDSECRET"):
            self.assertNotIn(v, arguments)

    def test_a_refused_renewal_keeps_the_credentials_there_are_and_names_no_account_or_role(self):
        self.assertEqual(0, self.assume().returncode)
        before = open(self.file).read()
        open(os.path.join(self.tmp, "refuse"), "w").close()
        r = self.assume()
        self.assertEqual(1, r.returncode)
        self.assertIn("(ExpiredToken) when calling the AssumeRole operation", r.stderr)
        self.assertNotRegex(r.stdout + r.stderr, "123456789012|private-name")
        self.assertEqual(before, open(self.file).read())

    @unittest.skipUnless(HAVE_BOTOCORE, "botocore is not installed (pip install botocore==1.44.22)")
    def test_a_call_after_the_expiry_succeeds_through_the_renewal_for_the_script_and_the_engine(self):
        valid = {"key": "KEYVALUE1"}

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_POST(self):
                self.rfile.read(int(self.headers.get("Content-Length", 0)))
                ok = f"Credential={valid['key']}/" in self.headers["Authorization"]
                self.send_response(200 if ok else 403)
                self.end_headers()
                self.wfile.write(b'{"count": 7}' if ok else b'{"message":"The security token included in the request is expired"}')

            def log_message(self, *a):
                pass

        server = http.server.HTTPServer(("127.0.0.1", 0), Handler)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        sc = HopExpectations().load()
        sc.forbidden.clear()
        sc.rows.clear()
        self.assertEqual(0, self.assume().returncode)
        domain = sc.Domain("unused", "us-east-2")
        domain.base = f"http://127.0.0.1:{server.server_port}"
        out = os.path.join(self.tmp, "renewals.out")
        # the environment holds the deployer's credentials, as in the workflow: a call must never sign with those
        with unittest.mock.patch.dict(os.environ, dict(self.env, SMOKE_CREDS_FILE=self.file)), contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(7, domain.count("fuse_system"))
            valid["key"] = "KEYVALUE2"   # the hour is over: the first set is refused
            self.assertEqual("HTTP 403", domain.count("fuse_system"))
            finish = sc.start_renewals(f'bash "{SMOKE_SH}" assume > "{out}" 2>/dev/null', 0.02)
            deadline = time.time() + 60
            while "KEYVALUE1" in open(self.file).read() and time.time() < deadline:
                time.sleep(0.05)
            valid["key"] = json.load(open(self.file))["AccessKeyId"]
            self.assertNotEqual("KEYVALUE1", valid["key"])
            self.assertEqual(7, domain.count("fuse_system"))
            finish()
            # the engine's side: its profile's credential_process, with the container's mount point replaced by the folder
            process = re.search("credential_process = (.*)", open(os.path.join(self.creds, "config")).read()).group(1)
            answer = json.loads(subprocess.check_output(process.replace("/creds/", self.creds + "/"), shell=True))
            self.assertEqual(1, answer["Version"])
            self.assertNotEqual("KEYVALUE1", answer["AccessKeyId"])
            os.remove(self.file)
            with self.assertRaises(FileNotFoundError):   # never the deployer's (the master user's) instead
                domain.count("fuse_system")
        self.assertNotRegex(open(out).read(), "KEYVALUE|SECRETVALUE|TOKENVALUE")
        self.assertRegex(sc.rows[-1][2], r"^\d+ of \d+ renewals written$")

    def test_the_renewal_row_fails_when_the_last_renewal_failed_and_is_info_when_none_was_due(self):
        sc = HopExpectations().load()
        for command, minutes, wait, want in (("exit 1", 0.001, 0.5, "FAIL"), ("exit 0", 0.001, 0.5, "pass"), ("exit 1", 60, 0, "info")):
            sc.rows.clear()
            with contextlib.redirect_stdout(io.StringIO()):
                finish = sc.start_renewals(command, minutes)
                time.sleep(wait)
                finish()
            self.assertEqual(want, sc.rows[-1][3].lower() if want == "info" else sc.rows[-1][3], command)

    def test_a_failed_renewal_is_counted_and_the_next_one_still_runs(self):
        sc = HopExpectations().load()
        sc.rows.clear()
        mark = os.path.join(self.tmp, "mark")
        with contextlib.redirect_stdout(io.StringIO()):
            finish = sc.start_renewals(f'test -f "{mark}.2" && exit 0; test -f "{mark}" && touch "{mark}.2" && exit 0; touch "{mark}"; exit 1', 0.001)
            deadline = time.time() + 30
            while not os.path.exists(mark + ".2") and time.time() < deadline:
                time.sleep(0.02)
            time.sleep(0.2)
            finish()
        done, asked = map(int, re.match(r"(\d+) of (\d+)", sc.rows[-1][2]).groups())
        self.assertEqual(asked - 1, done)
        self.assertGreaterEqual(done, 1)

    def test_the_checks_step_renews_and_signs_with_the_file_smoke_sh_writes(self):
        step = [s for s in steps_of(workflow_text()) if "--feature-checks" in s][0]
        self.assertIn('--renew-every 15 --renew-cmd "bash docs/deploy/aws/smoke/smoke.sh assume"', step)
        path = re.search(r"SMOKE_CREDS_FILE: (\S+)/current\.json", step).group(1)
        with open(SMOKE_SH) as f:
            self.assertIn(f"${{SMOKE_ENGINE_CREDS_DIR:-{path}}}", f.read())
        # the other phases sign as the master user
        self.assertEqual(1, workflow_text().count("SMOKE_CREDS_FILE:"))
        self.assertNotIn("ENGINE_AWS_", workflow_text())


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
        base = {k: v for k, v in os.environ.items() if k != "GITHUB_ACTIONS" and not k.startswith("SMOKE_")}  # CI sets GITHUB_ACTIONS=true; the scripts behave differently in a workflow
        self.env = dict(base, PATH=self.tmp + os.pathsep + os.environ["PATH"], AWS_REGION="us-east-2",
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


def steps_of(text):
    return re.split(r"(?m)^      - ", text)[1:]


class StandingDomain(unittest.TestCase):
    """use_existing_domain: a domain made by hand is attached, cleaned of the smoke's own indices, and never deleted."""
    NAME = "example-domain"

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.log = os.path.join(self.tmp, "calls.log")
        self.state = os.path.join(self.tmp, "domains")
        self.addCleanup(shutil.rmtree, self.tmp)
        fake = os.path.join(self.tmp, "aws")
        with open(fake, "w") as f:
            f.write(f"""#!/usr/bin/env bash
echo "$*" >> "{self.log}"
case "$*" in
  *list-domain-names*) cat "{self.state}" ;;
  *"delete-domain"*) : > "{self.state}" ;;
  *DomainStatus.Processing*) echo "${{FAKE_PROCESSING:-False}}" ;;
  *DomainStatus.DomainProcessingStatus*) echo "${{FAKE_STATUS:-Active}}" ;;
  *DomainStatus.Deleted*) echo False ;;
  *DomainStatus.Endpoint*) echo "${{FAKE_ENDPOINT-search-x.us-east-2.es.amazonaws.com}}" ;;
  *DomainStatus.EngineVersion*) echo "${{FAKE_VERSION-OpenSearch_2.19}}" ;;
  *ClusterConfig.InstanceType*) echo "${{FAKE_ITYPE-t3.small.search}}" ;;
  *EBSOptions.VolumeSize*) echo "${{FAKE_VOLUME-10}}" ;;
  *ClusterConfig.InstanceCount*) echo "${{FAKE_COUNT-1}}" ;;
  *ClusterConfig.ZoneAwarenessEnabled*) echo "${{FAKE_ZONE-False}}" ;;
  *ClusterConfig.DedicatedMasterEnabled*) echo "${{FAKE_MASTERS-False}}" ;;
  *"describe-domain"*) exit 254 ;;
  *"sts get-caller-identity"*) echo 123456789012 ;;
  *create-domain*) echo yangdb-smoke-2-19 ;;
esac
""")
        os.chmod(fake, 0o755)
        with open(self.state, "w") as f:
            f.write(self.NAME + "\n")
        self.gh_env = os.path.join(self.tmp, "github_env")
        self.env = {k: v for k, v in os.environ.items() if not k.startswith(("SMOKE_", "GITHUB_"))}
        self.env.update(PATH=self.tmp + os.pathsep + os.environ["PATH"], AWS_REGION="us-east-2", GITHUB_ENV=self.gh_env,
                        DEPLOYER_ROLE_ARN="arn:aws:iam::123456789012:role/deployer",
                        SMOKE_USE_EXISTING_DOMAIN="true", SMOKE_EXISTING_DOMAIN=self.NAME)

    def run_script(self, script, sub=None, **env):
        e = dict(self.env, **env)
        e = {k: v for k, v in e.items() if v is not None}
        return subprocess.run(["bash", script] + ([sub] if sub else []), env=e, capture_output=True, text=True)

    def calls(self):
        return open(self.log).read() if os.path.exists(self.log) else ""

    def github_env(self):
        return open(self.gh_env).read() if os.path.exists(self.gh_env) else ""

    # the safety invariant
    def test_attach_makes_no_create_or_delete_call_and_never_marks_the_domain_as_created(self):
        r = self.run_script(SMOKE_SH, "attach")
        self.assertEqual(0, r.returncode, r.stderr)
        calls = self.calls()
        self.assertIn("describe-domain", calls)
        for forbidden in ("delete-domain", "create-domain", "update-domain-config"):
            self.assertNotIn(forbidden, calls)
        self.assertIn("SMOKE_ENDPOINT=search-x.us-east-2.es.amazonaws.com", self.github_env())
        self.assertNotIn("SMOKE_DOMAIN_CREATED", self.github_env())
        self.assertIn("SMOKE_INSTANCE_TYPE=t3.small.search", self.github_env())

    def test_teardown_with_use_existing_domain_never_calls_aws_even_by_name_or_with_the_prefix(self):
        for args in ([], [self.NAME], ["yangdb-smoke-2-19"]):
            self.set_domains("yangdb-smoke-2-19\n")
            r = subprocess.run(["bash", SCRIPTS[1]] + args, env=dict(self.env), capture_output=True, text=True)
            self.assertEqual(0, r.returncode, r.stderr)
            self.assertIn("Nothing deleted", r.stdout)
        self.assertFalse(os.path.exists(self.log), "no aws call at all, so no delete-domain")

    def set_domains(self, text):
        with open(self.state, "w") as f:
            f.write(text)

    def test_teardown_in_the_workflow_deletes_nothing_unless_this_run_created_the_domain(self):
        self.set_domains("yangdb-smoke-2-19\n")
        env = dict(self.env, SMOKE_USE_EXISTING_DOMAIN="false", GITHUB_ACTIONS="true")
        r = subprocess.run(["bash", SCRIPTS[1]], env=env, capture_output=True, text=True)
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertFalse(os.path.exists(self.log))
        r = subprocess.run(["bash", SCRIPTS[1]], env=dict(env, SMOKE_DOMAIN_CREATED="1"), capture_output=True, text=True)
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("delete-domain --region us-east-2 --domain-name yangdb-smoke-2-19", self.calls())

    def test_create_refuses_with_use_existing_domain_before_any_aws_call(self):
        r = self.run_script(SMOKE_SH, "create")
        self.assertEqual(2, r.returncode)
        self.assertFalse(os.path.exists(self.log))

    def test_the_old_create_path_is_unchanged_and_is_the_one_that_marks_ownership(self):
        self.set_domains("")
        r = self.run_script(SMOKE_SH, "create", SMOKE_USE_EXISTING_DOMAIN="false", SMOKE_EXISTING_DOMAIN=None)
        self.assertEqual(0, r.returncode, r.stderr)
        calls = self.calls()
        self.assertIn("create-domain --region us-east-2 --domain-name yangdb-smoke-2-19", calls)
        env = self.github_env()
        self.assertIn("SMOKE_DOMAIN_CREATED=1", env)
        self.assertLess(env.index("SMOKE_DOMAIN_CREATED=1"), env.index("SMOKE_DOMAIN=yangdb-smoke-2-19"))
        self.assertNotIn("SMOKE_DOMAIN=" + self.NAME, env)

    def test_the_old_delete_path_is_unchanged(self):
        self.set_domains("yangdb-smoke-2-19\n")
        r = subprocess.run(["bash", SCRIPTS[1]], env=dict(self.env, SMOKE_USE_EXISTING_DOMAIN="false"), capture_output=True, text=True)
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("delete-domain --region us-east-2 --domain-name yangdb-smoke-2-19", self.calls())
        self.assertIn("Verified: no yangdb-smoke-", r.stdout)

    # not ready
    def test_attach_refuses_a_domain_that_is_processing_or_not_active_or_has_no_endpoint(self):
        for env in ({"FAKE_PROCESSING": "True"}, {"FAKE_STATUS": "Modifying"}, {"FAKE_ENDPOINT": "None"}):
            r = self.run_script(SMOKE_SH, "attach", **env)
            self.assertEqual(1, r.returncode, env)
            self.assertRegex(r.stderr, r"not ready|no endpoint")
        self.assertNotIn("SMOKE_ENDPOINT", self.github_env())

    def test_attach_says_clearly_when_the_domain_cannot_be_described(self):
        r = self.run_script(SMOKE_SH, "attach", FAKE_ENDPOINT=None)   # the fake answers the endpoint query; make describe fail instead
        os.remove(self.log)
        fake = os.path.join(self.tmp, "aws")
        with open(fake, "w") as f:
            f.write("#!/usr/bin/env bash\nexit 254\n")
        r = self.run_script(SMOKE_SH, "attach")
        self.assertEqual(1, r.returncode)
        self.assertIn("Cannot describe the standing domain", r.stderr)

    # preflight: refused offline, with the reason
    def preflight(self, **env):
        r = self.run_script(SMOKE_SH, "preflight", **env)
        self.assertFalse(os.path.exists(self.log), "preflight makes no AWS call")
        return r

    def test_preflight_refuses_a_shape_the_standing_domain_cannot_change(self):
        r = self.preflight(SMOKE_ZONE_AWARE="true")   # one node cannot be zone aware, standing or not
        self.assertEqual(2, r.returncode)
        self.assertIn("zone_aware", r.stderr)
        for env in ({"SMOKE_DATA_NODES": "3"}, {"SMOKE_DATA_NODES": "3", "SMOKE_ZONE_AWARE": "true", "SMOKE_DEDICATED_MASTERS": "true"},
                    {"SMOKE_SCALE": "large", "SMOKE_DATA_NODES": "2"}):
            self.assertEqual(0, self.preflight(**env).returncode, env)   # a declaration of the domain's shape, not a request

    def test_attach_accepts_a_three_node_domain_that_matches_the_declared_shape(self):
        r = self.run_script(SMOKE_SH, "attach", SMOKE_DATA_NODES="3", SMOKE_ZONE_AWARE="true", SMOKE_DEDICATED_MASTERS="true",
                            FAKE_COUNT="3", FAKE_ZONE="True", FAKE_MASTERS="True")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("SMOKE_ENDPOINT", self.github_env())
        self.assertEqual("--data-nodes 3 --zone-aware --dedicated-masters",
                         self.run_script(SMOKE_SH, "cluster-args", SMOKE_DATA_NODES="3", SMOKE_ZONE_AWARE="true", SMOKE_DEDICATED_MASTERS="true").stdout.strip())
        self.assertNotRegex(self.calls(), r"delete-domain|create-domain|update-domain")

    def test_attach_refuses_a_shape_that_differs_from_the_declared_one_before_any_workload(self):
        cases = [({"SMOKE_DATA_NODES": "3"}, {"FAKE_COUNT": "1"}, "3 data_nodes|data_nodes 3"),
                 ({}, {"FAKE_COUNT": "3"}, "3 data nodes"),
                 ({"SMOKE_DATA_NODES": "3", "SMOKE_ZONE_AWARE": "true"}, {"FAKE_COUNT": "3", "FAKE_ZONE": "False"}, "zone awareness False"),
                 ({"SMOKE_DATA_NODES": "3"}, {"FAKE_COUNT": "3", "FAKE_ZONE": "True"}, "zone awareness True"),
                 ({"SMOKE_DATA_NODES": "3", "SMOKE_DEDICATED_MASTERS": "true"}, {"FAKE_COUNT": "3", "FAKE_MASTERS": "False"}, "dedicated masters False"),
                 ({"SMOKE_DATA_NODES": "3"}, {"FAKE_COUNT": "3", "FAKE_MASTERS": "True"}, "dedicated masters True")]
        for declared, actual, word in cases:
            if os.path.exists(self.gh_env):
                os.remove(self.gh_env)
            r = self.run_script(SMOKE_SH, "attach", **declared, **actual)
            self.assertEqual(1, r.returncode, (declared, actual))
            self.assertRegex(r.stderr, word)
            self.assertIn("never changes the domain", r.stderr)
            self.assertNotIn("SMOKE_ENDPOINT", self.github_env())   # nothing downstream gets an endpoint, so no workload runs
            self.assertNotRegex(self.calls(), r"delete-domain|create-domain|update-domain")

    def test_attach_on_a_one_node_domain_with_the_default_inputs_still_passes(self):
        r = self.run_script(SMOKE_SH, "attach")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertEqual("", self.run_script(SMOKE_SH, "cluster-args").stdout.strip())
        self.assertNotIn("delete-domain", self.calls())

    def test_preflight_accepts_scale_medium_and_large_as_a_workload_size(self):
        for scale in ("medium", "large"):
            self.assertEqual(0, self.preflight(SMOKE_SCALE=scale).returncode, scale)
        self.assertEqual(0, self.preflight(SMOKE_SCALE="medium", SMOKE_BULK_ROWS="600000").returncode)
        self.assertEqual(2, self.preflight(SMOKE_SCALE="medium", SMOKE_ENGINE_HEAP="lots").returncode)
        self.assertEqual(0, self.preflight(SMOKE_SCALE="medium", SMOKE_ENGINE_HEAP="2g").returncode)

    def test_scale_medium_on_a_standing_domain_sends_the_workload_but_creates_and_resizes_nothing(self):
        r = self.run_script(SMOKE_SH, "scale-args", SMOKE_SCALE="medium", SMOKE_BULK_ROWS="600000")
        self.assertEqual("--bulk-rows 600000 --projection-sizes 100000 --bulk-request-rows 250000 --rerun-after-bulk", r.stdout.strip())
        r = self.run_script(SMOKE_SH, "attach", SMOKE_SCALE="large", FAKE_ITYPE="r8g.medium.search", FAKE_VOLUME="30")
        self.assertEqual(0, r.returncode, r.stderr)
        for forbidden in ("delete-domain", "create-domain", "update-domain-config"):
            self.assertNotIn(forbidden, self.calls())
        self.assertNotIn("SMOKE_DOMAIN_CREATED", self.github_env())
        env = dict(l.split("=", 1) for l in self.github_env().splitlines())
        r = self.run_script(SMOKE_SH, "scale-meta", SMOKE_SCALE="large", SMOKE_INSTANCE_TYPE=env["SMOKE_INSTANCE_TYPE"], SMOKE_VOLUME_GB=env["SMOKE_VOLUME_GB"])
        self.assertEqual("--scale large --instance-type r8g.medium.search --volume-gb 30", r.stdout.strip())
        self.assertEqual("--standing-domain", self.run_script(SMOKE_SH, "standing-args", SMOKE_SCALE="large").stdout.strip())

    def test_scale_meta_on_a_standing_domain_never_falls_back_to_the_scales_table(self):
        r = self.run_script(SMOKE_SH, "scale-meta", SMOKE_SCALE="medium")
        self.assertEqual(1, r.returncode)
        self.assertNotIn("m6g.large", r.stdout)

    def test_the_results_of_a_standing_scale_run_record_the_domains_size_rows_and_standing_flag(self):
        sc = HopExpectations().load()
        importlib.reload(sc)
        sc.new_results("medium", "r8g.medium.search", 30, 600000, "3.9", "2026-12-18", standing=True)
        self.assertEqual(("medium", "r8g.medium.search", 30, 600000, True),
                         tuple(sc.results[k] for k in ("scale", "instance_type", "volume_gb", "bulk_rows", "standing_domain")))

    def test_attach_refuses_a_domain_of_another_engine_version_and_makes_no_further_call(self):
        for version in ("OpenSearch_3.9", "Elasticsearch_7.10", ""):
            if os.path.exists(self.log):
                os.remove(self.log)
            r = self.run_script(SMOKE_SH, "attach", FAKE_VERSION=version)
            self.assertEqual(1, r.returncode, version)
            self.assertIn("OPENSEARCH_VERSION", r.stderr)
            self.assertIn("2.19", r.stderr)
            self.assertNotIn("DomainStatus.Processing", self.calls())
            self.assertNotIn("sts", self.calls())
        self.assertNotIn("SMOKE_ENDPOINT", self.github_env())
        r = self.run_script(SMOKE_SH, "attach", FAKE_VERSION="OpenSearch_3.9", OPENSEARCH_VERSION="3.9")
        self.assertEqual(0, r.returncode, r.stderr)

    def test_attach_refuses_a_domain_whose_size_cannot_be_read(self):
        r = self.run_script(SMOKE_SH, "attach", FAKE_ITYPE="None")
        self.assertEqual(1, r.returncode)
        self.assertIn("instance type and volume", r.stderr)

    def test_preflight_refuses_a_missing_or_malformed_name_and_accepts_the_usual_settings(self):
        self.assertEqual(2, self.preflight(SMOKE_EXISTING_DOMAIN="").returncode)
        r = self.preflight(SMOKE_EXISTING_DOMAIN="search-x.us-east-2.es.amazonaws.com")
        self.assertEqual(2, r.returncode)
        self.assertIn("suffix", r.stderr)
        # the secret holds only the suffix: the old full name is refused, and so is a suffix that would be the per-run domain's name
        r = self.preflight(SMOKE_EXISTING_DOMAIN="yangdb-smoke-standing")
        self.assertEqual(2, r.returncode)
        self.assertIn("only the suffix", r.stderr)
        self.assertEqual(2, self.preflight(SMOKE_EXISTING_DOMAIN="2-19").returncode)
        self.assertEqual(2, self.preflight(SMOKE_EXISTING_DOMAIN="a" * 16).returncode)
        self.assertEqual(0, self.preflight(SMOKE_EXISTING_DOMAIN="standing").returncode)
        self.assertEqual(0, self.preflight().returncode)

    def test_scale_meta_reports_the_standing_domains_own_size_and_standing_args_marks_the_run(self):
        r = self.run_script(SMOKE_SH, "scale-meta", SMOKE_INSTANCE_TYPE="m6g.large.search", SMOKE_VOLUME_GB="40")
        self.assertEqual("--scale small --instance-type m6g.large.search --volume-gb 40", r.stdout.strip())
        self.assertEqual("--standing-domain", self.run_script(SMOKE_SH, "standing-args").stdout.strip())
        self.assertEqual("", self.run_script(SMOKE_SH, "standing-args", SMOKE_USE_EXISTING_DOMAIN="false").stdout.strip())

    def test_standing_args_carry_what_the_template_step_found(self):
        for state in ("present_deleted", "absent"):
            self.assertEqual(f"--standing-domain --standing-template {state}",
                             self.run_script(SMOKE_SH, "standing-args", SMOKE_STANDING_TEMPLATE=state).stdout.strip())
        self.assertEqual("", self.run_script(SMOKE_SH, "standing-args", SMOKE_USE_EXISTING_DOMAIN="false", SMOKE_STANDING_TEMPLATE="absent").stdout.strip())

    def test_the_standing_smoke_removes_the_stale_template_after_attach_and_before_the_engine_loads_anything(self):
        steps = steps_of(workflow_text())
        names = [next((l for l in st.splitlines() if "name:" in l), "") for st in steps]
        idx = {k: next(i for i, st in enumerate(steps) if k in st) for k in ("smoke.sh attach", "smoke.sh domain-template", "smoke.sh fgac", "--cleanup-stage start", "smoke.sh engine")}
        self.assertLess(idx["smoke.sh attach"], idx["smoke.sh domain-template"])
        for later in ("smoke.sh fgac", "--cleanup-stage start", "smoke.sh engine"):
            self.assertLess(idx["smoke.sh domain-template"], idx[later], later)
        self.assertIn("use_existing_domain == 'true'", steps[idx["smoke.sh domain-template"]], names)

    # the workflow
    def test_workflow_input_secret_and_step_gates(self):
        text = workflow_text()
        self.assertRegex(text, r"(?m)^      use_existing_domain:\n(?:        .*\n)*?        default: false")
        self.assertIn("SMOKE_EXISTING_DOMAIN: ${{ secrets.AWS_SMOKE_EXISTING_DOMAIN }}", text)
        steps = steps_of(text)
        create = [x for x in steps if "smoke.sh create" in x][0]
        attach = [x for x in steps if "smoke.sh attach" in x][0]
        self.assertIn("use_existing_domain != 'true'", create)
        self.assertIn("use_existing_domain == 'true'", attach)
        # the delete is the last step and, with the credentials step before it, depends on ownership only
        for x in steps:
            if "teardown.sh" in x or "fresh credentials for the delete" in x:
                self.assertIn("env.SMOKE_DOMAIN_CREATED == '1'", x)
        self.assertIn("teardown.sh", steps[-1])
        # only create may set the ownership flag: no step but create writes it
        code = "\n".join(l for l in text.splitlines() if not l.lstrip().startswith("#"))
        self.assertNotIn("SMOKE_DOMAIN_CREATED", code.replace("env.SMOKE_DOMAIN_CREATED == '1'", ""))
        self.assertEqual(1, sum("SMOKE_DOMAIN_CREATED=1" in l and not l.lstrip().startswith("#") for l in open(SMOKE_SH)))

    def test_the_cleanup_steps_run_only_on_a_standing_domain(self):
        for x in steps_of(workflow_text()):
            if "--phase cleanup" in x:
                self.assertIn("use_existing_domain == 'true'", x)
                self.assertIn("--standing-domain", x)


UP_WORKFLOW = os.path.join(ROOT, ".github", "workflows", "aws-domain-up.yml")
DOWN_WORKFLOW = os.path.join(ROOT, ".github", "workflows", "aws-domain-down.yml")
TEARDOWN_SH = os.path.join(SMOKE, "teardown.sh")


class StandingDomainLifecycle(unittest.TestCase):
    """Spin up and tear down of the standing domain (smoke.sh domain-up, domain-template, domain-down; the two workflows), the tag
    that keeps it out of every yangdb-smoke-* sweep, and the invariant that the smoke itself never deletes it. Placeholders only."""
    SUFFIX = "example-domain"
    NAME = "yangdb-smoke-example-domain"
    ACCOUNT = "123456789012"
    ROLE = "arn:aws:iam::123456789012:role/example-deployer"

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp)
        self.log = os.path.join(self.tmp, "calls.log")
        self.state = os.path.join(self.tmp, "domains")      # one domain name per line
        self.tagged = os.path.join(self.tmp, "tagged")      # names that carry yangdb-standing=true
        self.pending = os.path.join(self.tmp, "pending")    # a delete that has not finished: "<name> <list calls still showing it>"
        self.sig = os.path.join(self.tmp, "sigv4.log")
        for f in (self.state, self.tagged):
            open(f, "w").close()
        fake = os.path.join(self.tmp, "aws")
        with open(fake, "w") as f:
            f.write(f"""#!/usr/bin/env bash
echo "$*" >> "{self.log}"
case "$*" in
  *list-domain-names*)
    [ -z "${{FAKE_LIST_FAIL:-}}" ] || exit 255
    if [ -f "{self.pending}" ]; then
      read -r name left < "{self.pending}"
      if [ "$left" -gt 0 ]; then echo "$name $((left - 1))" > "{self.pending}"
      else grep -vxF "$name" "{self.state}" > "{self.state}.new" || true; mv "{self.state}.new" "{self.state}"; rm -f "{self.pending}"; fi
    fi
    cat "{self.state}" ;;
  *delete-domain*) name="$(echo "$*" | sed -n 's/.*--domain-name \\([^ ]*\\).*/\\1/p')"; echo "$name ${{FAKE_DELETE_LAG:-1}}" > "{self.pending}" ;;
  *list-tags*) [ -z "${{FAKE_TAGS_FAIL:-}}" ] || exit 255
               name="$(echo "$*" | sed -n 's/.*--arn [^ ]*domain\\/\\([^ ]*\\).*/\\1/p')"
               if grep -qxF "$name" "{self.tagged}"; then echo true; fi ;;
  *DomainStatus.Processing*) echo False ;;
  *DomainStatus.Endpoint*) echo search-x.us-east-2.es.amazonaws.com ;;
  *"sts get-caller-identity"*) echo {self.ACCOUNT} ;;
  *create-domain*) echo created ;;
esac
""")
        with open(os.path.join(self.tmp, "sleep"), "w") as f:
            f.write("#!/bin/sh\nexit 0\n")
        # the signed call: record it and the body, no network
        with open(os.path.join(self.tmp, "python3"), "w") as f:
            f.write(f"""#!/usr/bin/env bash
case "$1" in
  *sigv4_call.py) echo "$*" >> "{self.sig}"; prev=""; for a in "$@"; do [ "$prev" != --data ] || cat "$a" >> "{self.sig}"; prev="$a"; done; [ -z "${{FAKE_SIGV4_ERR:-}}" ] || echo "$FAKE_SIGV4_ERR" >&2; exit "${{FAKE_SIGV4_RC:-0}}" ;;
  *) exec "{sys.executable}" "$@" ;;
esac
""")
        for n in ("aws", "sleep", "python3"):
            os.chmod(os.path.join(self.tmp, n), 0o755)
        self.gh_env = os.path.join(self.tmp, "github_env")
        self.summary = os.path.join(self.tmp, "summary")
        self.env = {k: v for k, v in os.environ.items() if not k.startswith(("SMOKE_", "GITHUB_", "DOMAIN_"))}
        self.env.update(PATH=self.tmp + os.pathsep + os.environ["PATH"], AWS_REGION="us-east-2", GITHUB_ENV=self.gh_env,
                        GITHUB_STEP_SUMMARY=self.summary, DEPLOYER_ROLE_ARN=self.ROLE, OPENSEARCH_VERSION="3.9",
                        SMOKE_EXISTING_DOMAIN=self.SUFFIX)

    def domains(self, *names, tagged=()):
        with open(self.state, "w") as f:
            f.write("".join(n + "\n" for n in names))
        with open(self.tagged, "w") as f:
            f.write("".join(n + "\n" for n in tagged))

    def run_sh(self, script, *args, **env):
        e = {k: v for k, v in dict(self.env, **env).items() if v is not None}
        return subprocess.run(["bash", script, *args], env=e, capture_output=True, text=True)

    def calls(self):
        return open(self.log).read() if os.path.exists(self.log) else ""

    def visible(self, r):
        """Everything a run prints or writes to the job summary, without the ::add-mask:: lines (those carry the values by design)."""
        out = r.stdout + r.stderr + (open(self.summary).read() if os.path.exists(self.summary) else "")
        return "\n".join(l for l in out.splitlines() if not l.startswith("::add-mask::"))

    def assert_no_identifier(self, r):
        text = self.visible(r)
        for ident in (self.NAME, self.SUFFIX, self.ACCOUNT, self.ROLE, "example-deployer", "search-x.us-east-2"):
            self.assertNotIn(ident, text)

    # ---- spin up ----
    def test_up_refuses_when_the_domain_exists_before_creating_anything(self):
        self.domains(self.NAME)
        r = self.run_sh(SMOKE_SH, "domain-up")
        self.assertEqual(1, r.returncode, r.stderr)
        self.assertIn("already exists", r.stderr)
        self.assertNotIn("create-domain", self.calls())
        self.assert_no_identifier(r)

    def test_up_creates_the_specified_shape_tags_it_and_prints_no_identifier(self):
        self.domains("yangdb-smoke-2-19")   # a per-run domain is not the standing one
        r = self.run_sh(SMOKE_SH, "domain-up", SMOKE_DATA_NODES="3")
        self.assertEqual(0, r.returncode, r.stderr)
        create = [l for l in self.calls().splitlines() if "create-domain" in l]
        self.assertEqual(1, len(create))
        c = create[0]
        self.assertIn(f"--domain-name {self.NAME}", c)
        for part in ("--engine-version OpenSearch_3.9", "InstanceType=r8g.large.search,InstanceCount=3,DedicatedMasterEnabled=false,ZoneAwarenessEnabled=false",
                     "VolumeType=gp3,VolumeSize=100", "Enabled=true", "EnforceHTTPS=true,TLSSecurityPolicy=Policy-Min-TLS-1-2-2019-07",
                     "InternalUserDatabaseEnabled=false", f"MasterUserARN={self.ROLE}", "Key=yangdb-standing,Value=true",
                     "--node-to-node-encryption-options Enabled=true", "--encryption-at-rest-options Enabled=true", "es:ESHttp*"):
            self.assertIn(part, c)
        self.assertNotIn("VPCOptions", c)
        self.assertNotIn("delete-domain", self.calls())
        env = open(self.gh_env).read() if os.path.exists(self.gh_env) else ""
        self.assertNotIn("SMOKE_DOMAIN_CREATED", env)   # nothing may mark the standing domain as a per-run one
        self.assertIn("::add-mask::" + self.NAME, r.stdout)
        self.assertIn("::add-mask::" + self.SUFFIX, r.stdout)
        self.assert_no_identifier(r)
        self.assertIn("3 x r8g.large.search", open(self.summary).read())

    def test_up_refuses_a_bad_name_or_shape_before_any_aws_call(self):
        for env in ({"SMOKE_EXISTING_DOMAIN": ""}, {"SMOKE_EXISTING_DOMAIN": self.NAME}, {"SMOKE_EXISTING_DOMAIN": "3-9"},
                    {"SMOKE_ZONE_AWARE": "true", "SMOKE_DATA_NODES": "1"}, {"DOMAIN_INSTANCE_TYPE": "x; rm"}, {"DOMAIN_INSTANCE_TYPE": "r8g.16xlarge.search"}, {"DOMAIN_INSTANCE_TYPE": "t3.small.search"}, {"DOMAIN_VOLUME_GB": "0"}):
            r = self.run_sh(SMOKE_SH, "domain-up", **dict({"SMOKE_DATA_NODES": "3"}, **env))
            self.assertEqual(2, r.returncode, (env, r.stderr))
            self.assertFalse(os.path.exists(self.log), env)

    def test_up_accepts_each_instance_type_of_the_short_list(self):
        for itype in ("r8g.medium.search", "r8g.large.search", "r8g.xlarge.search", "r8g.2xlarge.search"):
            self.domains()
            if os.path.exists(self.log):
                os.remove(self.log)
            r = self.run_sh(SMOKE_SH, "domain-up", SMOKE_DATA_NODES="3", DOMAIN_INSTANCE_TYPE=itype)
            self.assertEqual(0, r.returncode, (itype, r.stderr))
            self.assertIn(f"InstanceType={itype},", self.calls())

    def test_the_workflow_choice_is_the_same_list_as_the_script(self):
        text = open(UP_WORKFLOW).read()
        block = re.search(r"instance_type:\n(?:        .*\n)*?        options:\n((?:          - .*\n)+)", text).group(1)
        options = re.findall(r'"(.+?)"', block)
        script = re.search(r'STANDING_INSTANCE_TYPES="([^"]+)"', open(SMOKE_SH).read()).group(1).split()
        self.assertEqual(script, options)
        self.assertRegex(text, r'instance_type:\n(?:        .*\n)*?        type: choice')

    def test_the_template_step_deletes_the_stale_composable_template_and_puts_none(self):
        self.domains(self.NAME)
        r = self.run_sh(SMOKE_SH, "domain-template")
        self.assertEqual(0, r.returncode, r.stderr)
        sig = open(self.sig).read()
        self.assertIn("DELETE https://search-x.us-east-2.es.amazonaws.com/_index_template/yangdb-standing-no-replicas", sig)
        self.assertNotIn("PUT", sig, "a composable template over the engine's indices hides its legacy-template mappings")
        self.assert_no_identifier(r)

    def test_the_template_step_accepts_404_as_already_absent_and_fails_on_other_errors(self):
        self.domains(self.NAME)
        r = self.run_sh(SMOKE_SH, "domain-template", FAKE_SIGV4_RC="1", FAKE_SIGV4_ERR="HTTP 404")
        self.assertEqual(0, r.returncode, r.stderr)
        r = self.run_sh(SMOKE_SH, "domain-template", FAKE_SIGV4_RC="1", FAKE_SIGV4_ERR="HTTP 403")
        self.assertEqual(1, r.returncode)
        self.assertIn("could not be removed", r.stderr)

    def test_the_template_step_records_whether_it_deleted_one_for_the_results(self):
        self.domains(self.NAME)
        env = os.path.join(self.tmp, "github_env")
        r = self.run_sh(SMOKE_SH, "domain-template", GITHUB_ENV=env)
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertEqual("SMOKE_STANDING_TEMPLATE=present_deleted\n", open(env).read())
        os.remove(env)
        r = self.run_sh(SMOKE_SH, "domain-template", GITHUB_ENV=env, FAKE_SIGV4_RC="1", FAKE_SIGV4_ERR="HTTP 404")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertEqual("SMOKE_STANDING_TEMPLATE=absent\n", open(env).read())
        self.assert_no_identifier(r)

    # ---- tear down ----
    def test_down_refuses_without_the_exact_word_delete_before_any_aws_call(self):
        self.domains(self.NAME)
        for confirm in (None, "", "Delete", "yes", "delete ", "deleted"):
            r = self.run_sh(SMOKE_SH, "domain-down", DOMAIN_DOWN_CONFIRM=confirm)
            self.assertEqual(2, r.returncode, confirm)
            self.assertIn("exactly 'delete'", r.stderr)
        self.assertFalse(os.path.exists(self.log), "no aws call at all")

    def test_down_refuses_a_secret_that_holds_the_full_name_or_the_per_run_name(self):
        for suffix in (self.NAME, "2-19", ""):
            r = self.run_sh(SMOKE_SH, "domain-down", DOMAIN_DOWN_CONFIRM="delete", SMOKE_EXISTING_DOMAIN=suffix)
            self.assertEqual(2, r.returncode, suffix)
        self.assertFalse(os.path.exists(self.log))

    def test_down_deletes_only_the_standing_domain_and_waits_until_it_is_gone(self):
        self.domains(self.NAME, "yangdb-smoke-2-19", "other-domain", tagged=[self.NAME])
        r = self.run_sh(SMOKE_SH, "domain-down", DOMAIN_DOWN_CONFIRM="delete", FAKE_DELETE_LAG="2")
        self.assertEqual(0, r.returncode, r.stderr)
        deletes = [l for l in self.calls().splitlines() if "delete-domain" in l]
        self.assertEqual(1, len(deletes))
        self.assertIn(f"--domain-name {self.NAME} ", deletes[0] + " ")
        self.assertEqual(["yangdb-smoke-2-19", "other-domain"], open(self.state).read().split())
        self.assertGreaterEqual(r.stdout.count("waiting for deletion"), 2)
        self.assertIn("Deleted after", r.stdout)
        self.assert_no_identifier(r)

    def test_a_failed_listing_is_never_read_as_absent(self):
        self.domains(self.NAME)
        r = self.run_sh(SMOKE_SH, "domain-down", DOMAIN_DOWN_CONFIRM="delete", FAKE_LIST_FAIL="1")
        self.assertEqual(1, r.returncode)
        self.assertNotIn("delete-domain", self.calls())
        self.assertNotIn("nothing to delete", r.stdout)
        r = self.run_sh(SMOKE_SH, "domain-up", SMOKE_DATA_NODES="3", FAKE_LIST_FAIL="1")
        self.assertEqual(1, r.returncode)
        self.assertNotIn("create-domain", self.calls())

    def test_a_suffix_made_of_account_digits_does_not_defeat_the_masking(self):
        self.domains()
        r = self.run_sh(SMOKE_SH, "domain-up", SMOKE_DATA_NODES="3", SMOKE_EXISTING_DOMAIN="234")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertNotIn("123456789012", self.visible(r))
        self.assertNotIn("1<redacted>", self.visible(r))   # the account was replaced whole, not cut by the shorter value

    def test_down_with_no_such_domain_deletes_nothing_and_succeeds(self):
        self.domains("yangdb-smoke-2-19")
        r = self.run_sh(SMOKE_SH, "domain-down", DOMAIN_DOWN_CONFIRM="delete")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertNotIn("delete-domain", self.calls())
        self.assert_no_identifier(r)

    # ---- the tag keeps the standing domain out of every sweep ----
    def test_the_sweep_skips_a_tagged_domain_and_deletes_an_untagged_one(self):
        self.domains(self.NAME, "yangdb-smoke-2-19", tagged=[self.NAME])
        r = self.run_sh(TEARDOWN_SH)
        self.assertEqual(0, r.returncode, r.stderr)
        deletes = [l for l in self.calls().splitlines() if "delete-domain" in l]
        self.assertEqual(1, len(deletes))
        self.assertIn("--domain-name yangdb-smoke-2-19 ", deletes[0] + " ")
        self.assertIn("Skipping", r.stdout)
        self.assertEqual([self.NAME], open(self.state).read().split())

    def test_naming_a_tagged_domain_does_not_delete_it_and_only_a_tagged_domain_is_left_alone(self):
        self.domains(self.NAME, tagged=[self.NAME])
        r = self.run_sh(TEARDOWN_SH, self.NAME)
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertNotIn("delete-domain", self.calls())
        self.assertIn("Nothing was deleted", r.stdout)

    def test_an_unreadable_tag_fails_safe_the_sweep_skips_and_only_a_named_domain_is_deleted(self):
        self.domains(self.NAME, "yangdb-smoke-2-19")
        r = self.run_sh(TEARDOWN_SH, FAKE_TAGS_FAIL="1")
        self.assertEqual(1, r.returncode)
        self.assertNotIn("delete-domain", self.calls())
        self.assertIn("cannot be read", r.stderr)
        r = self.run_sh(TEARDOWN_SH, "yangdb-smoke-2-19", FAKE_TAGS_FAIL="1")
        self.assertEqual(0, r.returncode, r.stderr)
        deletes = [l for l in self.calls().splitlines() if "delete-domain" in l]
        self.assertEqual(1, len(deletes))
        self.assertIn("yangdb-smoke-2-19", deletes[0])
        self.assertEqual([self.NAME], open(self.state).read().split())

    def test_the_second_domain_check_of_create_ignores_a_tagged_domain_and_still_refuses_an_untagged_one(self):
        self.domains(self.NAME, tagged=[self.NAME])
        r = self.run_sh(SMOKE_SH, "create", OPENSEARCH_VERSION="2.19")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("create-domain", self.calls())
        os.remove(self.log)
        self.domains(self.NAME, "yangdb-smoke-2-19", tagged=[self.NAME])
        r = self.run_sh(SMOKE_SH, "create", OPENSEARCH_VERSION="2.19")
        self.assertEqual(1, r.returncode)
        self.assertIn("Refusing to create another", r.stderr)
        self.assertNotIn("create-domain", self.calls())

    def test_create_refuses_when_the_tags_cannot_be_read(self):
        self.domains(self.NAME)
        r = self.run_sh(SMOKE_SH, "create", OPENSEARCH_VERSION="2.19", FAKE_TAGS_FAIL="1")
        self.assertEqual(1, r.returncode)
        self.assertNotIn("create-domain", self.calls())

    def test_create_names_the_domain_it_owns_so_the_workflow_deletes_that_name_only(self):
        self.domains()
        r = self.run_sh(SMOKE_SH, "create", OPENSEARCH_VERSION="2.19")
        self.assertEqual(0, r.returncode, r.stderr)
        env = open(self.gh_env).read().splitlines()
        self.assertIn("SMOKE_DOMAIN_CREATED=1", env)
        self.assertIn("SMOKE_DOMAIN=yangdb-smoke-2-19", env)
        create = [l for l in self.calls().splitlines() if "create-domain" in l][0]
        self.assertNotIn("yangdb-standing", create)   # a per-run domain is never tagged as the standing one

    def test_attach_to_a_name_with_the_prefix_works_and_never_deletes(self):
        self.domains(self.NAME)
        fake = os.path.join(self.tmp, "aws")
        text = open(fake).read().replace("  *DomainStatus.Processing*) echo False ;;", """  *DomainStatus.Processing*) echo False ;;
  *DomainStatus.DomainProcessingStatus*) echo Active ;;
  *DomainStatus.Deleted*) echo False ;;
  *DomainStatus.EngineVersion*) echo OpenSearch_3.9 ;;
  *ClusterConfig.InstanceType*) echo r8g.large.search ;;
  *EBSOptions.VolumeSize*) echo 100 ;;
  *ClusterConfig.InstanceCount*) echo 3 ;;
  *ClusterConfig.ZoneAwarenessEnabled*) echo False ;;
  *ClusterConfig.DedicatedMasterEnabled*) echo False ;;""")
        open(fake, "w").write(text)
        r = self.run_sh(SMOKE_SH, "attach", SMOKE_USE_EXISTING_DOMAIN="true", SMOKE_DATA_NODES="3")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn(f"--domain-name {self.NAME}", self.calls())
        for forbidden in ("delete-domain", "create-domain", "update-domain-config"):
            self.assertNotIn(forbidden, self.calls())
        self.assertNotIn("SMOKE_DOMAIN_CREATED", open(self.gh_env).read())
        self.assert_no_identifier(r)

    # ---- the workflows ----
    def test_neither_new_workflow_can_start_by_accident_and_both_share_the_environment_role_and_group(self):
        for path in (UP_WORKFLOW, DOWN_WORKFLOW):
            text = open(path).read()
            code = "\n".join(l for l in text.splitlines() if not l.lstrip().startswith("#"))
            self.assertEqual(["workflow_dispatch"], [l.strip().rstrip(":") for l in top_level_block(text, "on") if re.match(r"^  \S", l)])
            for word in ("pull_request", "push:", "schedule", "workflow_run"):
                self.assertNotIn(word, code)
            self.assertRegex(text, r"(?m)^    environment: aws-smoke$")
            self.assertRegex(text, r"(?m)^  group: " + ("aws-smoke" if path == UP_WORKFLOW else "aws-domain-down") + "$")
            self.assertIn("role-to-assume: ${{ secrets.AWS_SMOKE_ROLE_ARN }}", text)
            self.assertNotIn("upload-artifact", text)   # nothing is uploaded: the job summary is the only output
            self.assertNotIn("vars.", text)
            for use in re.findall(r"uses: (aws-actions/\S+)", text):
                self.assertRegex(use, r"@[0-9a-f]{40}$")
            self.assertEqual(set(), set(re.findall(r"secrets\.(\w+)", text)) - {"AWS_SMOKE_ROLE_ARN", "AWS_SMOKE_EXISTING_DOMAIN"})
            self.assertNotRegex(text, r"\d{12}")   # no account id
            self.assertNotIn("${{ github.event.inputs", "\n".join(l for l in code.splitlines() if l.strip().startswith(("echo", "gh ", "bash"))))

    def test_up_workflow_defaults_are_the_specified_shape_and_it_can_dispatch_the_smoke(self):
        text = open(UP_WORKFLOW).read()
        self.assertRegex(text, r'opensearch_version:\n(?:        .*\n)*?        default: "3\.9"')
        self.assertRegex(text, r'data_nodes:\n(?:        .*\n)*?        default: "3"')
        self.assertRegex(text, r'instance_type:\n(?:        .*\n)*?        default: "r8g\.large\.search"')
        self.assertRegex(text, r'volume_gb:\n(?:        .*\n)*?        default: "100"')
        self.assertRegex(text, r"dedicated_masters:\n(?:        .*\n)*?        default: false")
        self.assertRegex(text, r"zone_aware:\n(?:        .*\n)*?        default: false")
        self.assertRegex(text, r"then_smoke:\n(?:        .*\n)*?        default: false")
        self.assertRegex(text, r'scale_rows:\n(?:        .*\n)*?        default: "2000000"')
        self.assertRegex(text, r'engine_heap:\n(?:        .*\n)*?        default: "2g"')
        self.assertEqual(["id-token: write", "contents: read", "actions: write"], [l.strip() for l in top_level_block(text, "permissions") if l.strip() and not l.strip().startswith("#")])
        steps = steps_of(text)
        dispatch = [x for x in steps if "gh workflow run aws-smoke.yml" in x][0]
        self.assertIn("then_smoke == 'true'", dispatch)
        for arg in ("use_existing_domain=true", 'data_nodes="$SMOKE_DATA_NODES"', 'dedicated_masters="$SMOKE_DEDICATED_MASTERS"', 'zone_aware="$SMOKE_ZONE_AWARE"',
                    "credential_renewal=false", "minimize_permissions=false", "engine_tasks=1", 'scale_rows="$SMOKE_ROWS_INPUT"'):
            self.assertIn(arg, dispatch)
        self.assertIn("own reviewer approval", dispatch)
        self.assertIn("dispatch", steps[-1].lower())   # last: the domain is Active and templated first
        # order: checks without AWS, then the credentials, the create, fresh credentials, the template
        order = [text.index(k) for k in ("run: bash docs/deploy/aws/smoke/smoke.sh preflight", "Assume the deployer role (OIDC)", "run: bash docs/deploy/aws/smoke/smoke.sh domain-up", "fresh credentials for the template", "run: bash docs/deploy/aws/smoke/smoke.sh domain-template")]
        self.assertEqual(sorted(order), order)

    def test_down_workflow_checks_the_confirmation_before_anything_else(self):
        text = open(DOWN_WORKFLOW).read()
        steps = steps_of(text)
        self.assertIn('"$DOMAIN_DOWN_CONFIRM" != delete', steps[0])
        self.assertLess(text.index("DOMAIN_DOWN_CONFIRM\" != delete"), text.index("configure-aws-credentials@"))
        self.assertLess(text.index("DOMAIN_DOWN_CONFIRM\" != delete"), text.index("actions/checkout"))
        self.assertIn("smoke.sh domain-down", steps[-1])
        self.assertNotIn("teardown.sh", text)   # one exact name, never a sweep

    def test_down_workflow_delay_is_validated_first_and_only_through_env(self):
        text = open(DOWN_WORKFLOW).read()
        self.assertRegex(text, r'delay_minutes:\n(?:        .*\n)*?        default: "0"')
        steps = steps_of(text)
        self.assertIn("DOMAIN_DOWN_DELAY", steps[0])
        self.assertIn("270", steps[0])
        self.assertIn("0 to 270", steps[0])
        self.assertEqual(1, text.count("github.event.inputs.delay_minutes"))
        self.assertRegex(text, r"(?m)^      DOMAIN_DOWN_DELAY: \$\{\{ github\.event\.inputs\.delay_minutes \}\}$")
        code = "\n".join(l for l in text.splitlines() if not l.lstrip().startswith("#"))
        for l in code.splitlines():
            for m in re.finditer(r"\$DOMAIN_DOWN_DELAY", l):
                self.assertEqual(1, l[:m.start()].count('"') % 2, l)   # always inside double quotes

    def test_down_workflow_sleeps_and_waits_before_any_aws_step(self):
        text = open(DOWN_WORKFLOW).read()
        steps = steps_of(text)
        at = lambda s: next(i for i, st in enumerate(steps) if s in st)
        i_wait, i_idle, i_oidc = at("Wait for the delay"), at("Wait until no other AWS workflow"), at("configure-aws-credentials@")
        self.assertLess(i_wait, i_idle)
        self.assertLess(i_idle, i_oidc)
        self.assertLess(i_oidc, at("smoke.sh domain-down"))
        for wf in ("aws-smoke", "aws-projection-smoke", "aws-engine-ec2-smoke", "aws-domain-up"):
            self.assertIn(wf, steps[i_idle])
        for st in ("in_progress", "queued", "waiting", "pending"):
            self.assertIn(st, steps[i_idle])
        self.assertIn("exit 1", steps[i_idle])   # the budget runs out: stop, delete nothing
        # no AWS CLI call and no deletion before the OIDC step
        before = text[:text.index("configure-aws-credentials@")]
        code = "\n".join(l for l in before.splitlines() if not l.lstrip().startswith("#"))
        self.assertNotRegex(code, r"(?m)^\s*(aws|bash .*domain-down)\b")
        self.assertNotIn("delete-domain", code)
        self.assertNotIn("smoke.sh domain-down", code)

    def test_down_workflow_has_its_own_group_least_permissions_and_the_long_timeout(self):
        text = open(DOWN_WORKFLOW).read()
        perms = [l.strip() for l in top_level_block(text, "permissions") if l.strip()]
        self.assertEqual(["id-token: write", "contents: read", "actions: read"], perms)
        self.assertRegex(text, r"(?m)^  group: aws-domain-down\n  cancel-in-progress: false$")
        self.assertNotRegex(text, r"(?m)^  group: aws-smoke$")
        self.assertRegex(text, r"(?m)^    timeout-minutes: 360$")
        self.assertRegex(text, r"(?m)^    environment: aws-smoke$")

    def test_the_smoke_workflow_still_never_deletes_the_standing_domain(self):
        text = workflow_text()
        for word in ("domain-down", "domain-up", "aws-domain", "delete-domain"):
            self.assertNotIn(word, text)
        # the delete step names the one domain this run created and runs only for it
        steps = steps_of(text)
        self.assertIn('teardown.sh "$SMOKE_DOMAIN"', steps[-1])
        self.assertIn("env.SMOKE_DOMAIN_CREATED == '1'", steps[-1])
        # and neither new workflow ever sets the ownership flag
        for path in (UP_WORKFLOW, DOWN_WORKFLOW):
            self.assertNotIn("SMOKE_DOMAIN_CREATED", open(path).read())
        # attach and the standing commands never write it
        code = "\n".join(l for l in open(SMOKE_SH) if not l.lstrip().startswith("#"))
        self.assertEqual(1, code.count("SMOKE_DOMAIN_CREATED=1"))

    @unittest.skipUnless(importlib.util.find_spec("yaml"), "PyYAML is not installed")
    def test_the_new_workflows_parse(self):
        import yaml
        for path in (UP_WORKFLOW, DOWN_WORKFLOW):
            doc = yaml.safe_load(open(path))
            self.assertIn("workflow_dispatch", doc[True])

    @unittest.skipUnless(shutil.which("actionlint"), "actionlint is not installed")
    def test_actionlint(self):
        r = subprocess.run(["actionlint", UP_WORKFLOW, DOWN_WORKFLOW], capture_output=True, text=True)
        self.assertEqual(0, r.returncode, r.stdout)


class StandingDomainCleanup(unittest.TestCase):
    """cleanup_standing on a fake domain: only the smoke's own indices are deleted, a failure is a warning."""

    def sc(self):
        sc = HopExpectations().load()
        importlib.reload(sc)
        sc.new_results("small", "t3.small.search", 10, None, "2.19", "2026-12-17", standing=True)
        return sc

    class FakeDomain:
        def __init__(self, indices, fail=()):
            self.indices, self.fail, self.deleted, self.calls = list(indices), set(fail), [], []

        def call(self, method, path, body=None):
            self.calls.append((method, path))
            if method == "GET":
                return 200, json.dumps([{"index": i} for i in self.indices])
            name = path[1:]
            if name in self.fail:
                return 403, "forbidden"
            self.deleted.append(name)
            return 200, "{}"

    SMOKE = ["dragon", "person", "horse", "kingdom", "guild", "know", "memberof", "own", "originatedin", "registeredin", "subjectof",
             "idx_fire_2024", "idx_freeze_x", "smoke_knn", "smoke_probe_zstd", "projection_slicetest_0", "smoke_scratch_replicas", "projection_dragons", "projection_dragonsaggbench", "fuse_system"]
    OTHERS = ["orders", "dragons_backup", "horse2", "idx_fire_", "smoke", "idx_other", ".kibana_1", ".opendistro_security", ".opensearch-observability",
              "Dragon", "dragon-copy", "customers-2024"]

    def test_only_the_smokes_indices_are_deleted_and_unknown_ones_are_left_alone(self):
        sc = self.sc()
        d = self.FakeDomain(self.SMOKE + self.OTHERS)
        entry = sc.cleanup_standing(d, "start")
        self.assertEqual(sorted(self.SMOKE), sorted(d.deleted))
        for other in self.OTHERS:
            self.assertNotIn(other, d.deleted)
        self.assertEqual({"stage": "start", "deleted": len(self.SMOKE), "left_alone": len(self.OTHERS), "warnings": []}, entry)

    def test_no_wildcard_and_no_dot_index_is_ever_in_a_delete_call(self):
        sc = self.sc()
        d = self.FakeDomain(self.SMOKE + self.OTHERS)
        sc.cleanup_standing(d, "end")
        for method, path in d.calls:
            if method == "DELETE":
                self.assertNotRegex(path, r"[*,?]|_all|^/\.")
                self.assertEqual(1, path.count("/"))

    def test_a_failed_delete_is_a_warning_in_the_result_and_the_row_not_a_hidden_pass(self):
        sc = self.sc()
        d = self.FakeDomain(["dragon", "person", "orders"], fail={"dragon"})
        entry = sc.cleanup_standing(d, "end")
        self.assertEqual(1, entry["deleted"])
        self.assertEqual(["deleting a smoke index: HTTP 403"], entry["warnings"])
        self.assertIn("WARNING", sc.rows[-1][2])
        self.assertNotIn("dragon", json.dumps(entry))   # no index name

    def test_a_failed_listing_is_a_warning_and_deletes_nothing(self):
        sc = self.sc()
        d = self.FakeDomain([])
        d.call = lambda method, path, body=None: (500, "boom")
        entry = sc.cleanup_standing(d, "start")
        self.assertEqual(0, entry["deleted"])
        self.assertEqual(["listing the indices: HTTP 500"], entry["warnings"])

    def test_results_json_records_standing_domain_and_no_name(self):
        sc = self.sc()
        d = self.FakeDomain(self.SMOKE)
        sc.results["cleanup"] = {"start": None, "end": sc.cleanup_standing(d, "end")}
        sc.tally_checks()
        path = os.path.join(tempfile.mkdtemp(), "results.json")
        self.addCleanup(shutil.rmtree, os.path.dirname(path))
        sc.write_results(path)
        text = open(path).read()
        r = json.loads(text)
        self.assertIs(True, r["standing_domain"])
        self.assertEqual(len(self.SMOKE), r["cleanup"]["end"]["deleted"])
        for pat in ResultsJson.PATTERNS + [r"example-domain"]:
            self.assertIsNone(re.search(pat, text), pat)
        sc2 = self.sc()
        sc2.new_results("small", "t3.small.search", 10, None, "2.19", "2026-12-17")
        self.assertIs(False, sc2.results["standing_domain"])
        self.assertIsNone(sc2.results["standing_template"])
        sc2.new_results("small", "t3.small.search", 10, None, "2.19", "2026-12-17", standing=True, standing_template="present_deleted")
        self.assertEqual("present_deleted", sc2.results["standing_template"])

    def test_the_cleanup_phase_refuses_to_run_without_standing_domain(self):
        sc = self.sc()
        with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            sc.main(["--phase", "cleanup", "--endpoint", "x", "--region", "us-east-2"])

    def cleanup_main(self, stage, path, state):
        sc = self.sc()
        d = self.FakeDomain(self.SMOKE)
        sc.Domain = lambda *a, **k: d
        with contextlib.redirect_stdout(io.StringIO()):
            try:
                sc.main(["--phase", "cleanup", "--cleanup-stage", stage, "--standing-domain", "--endpoint", "x", "--region", "us-east-2",
                         "--results-json", path, "--cleanup-state", state])
            except SystemExit:
                pass
        return sc

    def test_the_cleanup_start_stage_leaves_no_part_way_results_file(self):
        # Q117: the start stage writes no results; its own row had saved the file with "partial": true
        d = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, d)
        path, state = os.path.join(d, "results.json"), os.path.join(d, "start.json")
        self.cleanup_main("start", path, state)
        self.assertFalse(os.path.exists(path))
        self.assertFalse(os.path.exists(path + ".part"))
        with open(state) as f:
            self.assertEqual("start", json.load(f)["stage"])

    def test_the_cleanup_end_stage_writes_the_results_with_both_stages(self):
        d = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, d)
        path, state = os.path.join(d, "results.json"), os.path.join(d, "start.json")
        self.cleanup_main("start", path, state)
        self.cleanup_main("end", path, state)
        with open(path) as f:
            r = json.load(f)
        self.assertEqual(["start", "end"], [r["cleanup"]["start"]["stage"], r["cleanup"]["end"]["stage"]])
        self.assertNotIn("partial", r)


class ScaleInput(unittest.TestCase):
    """The `scale` input: off must stay exactly what the smoke test always did; large is a bigger domain and load."""

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.log = os.path.join(self.tmp, "calls.log")
        fake = os.path.join(self.tmp, "aws")
        with open(fake, "w") as f:
            f.write(f"""#!/usr/bin/env bash
echo "$*" >> "{self.log}"
case "$*" in
  *list-domain-names*) ;;
  *DomainStatus.Processing*) echo False ;;
  *DomainStatus.Endpoint*) echo search-x.us-east-2.es.amazonaws.com ;;
  *"sts get-caller-identity"*) echo 123456789012 ;;
  *create-domain*) echo yangdb-smoke-2-19 ;;
esac
""")
        os.chmod(fake, 0o755)
        self.env = {k: v for k, v in os.environ.items() if not k.startswith("SMOKE_")}
        self.env.update(PATH=self.tmp + os.pathsep + os.environ["PATH"], AWS_REGION="us-east-2",
                        DEPLOYER_ROLE_ARN="arn:aws:iam::123456789012:role/deployer")

    def tearDown(self):
        shutil.rmtree(self.tmp)

    def sh(self, sub, **env):
        e = dict(self.env, **env)
        return subprocess.run(["bash", SMOKE_SH, sub], env=e, capture_output=True, text=True)

    def create_call(self, **env):
        r = self.sh("create", **env)
        self.assertEqual(0, r.returncode, r.stderr)
        with open(self.log) as f:
            return [l for l in f.read().splitlines() if l.startswith("opensearch create-domain")][0]

    def test_off_is_the_default_and_the_cluster_config_is_unchanged(self):
        want = ("--cluster-config InstanceType=t3.small.search,InstanceCount=1,DedicatedMasterEnabled=false,"
                "ZoneAwarenessEnabled=false --ebs-options EBSEnabled=true,VolumeType=gp3,VolumeSize=10 ")
        self.assertIn(want, self.create_call())
        os.remove(self.log)
        self.assertIn(want, self.create_call(SMOKE_SCALE="off"))
        os.remove(self.log)
        self.assertIn(want, self.create_call(SMOKE_SCALE=""))  # an unset workflow input

    def test_off_check_arguments_are_the_ones_the_workflow_always_passed(self):
        for env in ({}, {"SMOKE_SCALE": "off"}, {"SMOKE_SCALE": "off", "SMOKE_BULK_ROWS": "5000000"}):
            r = self.sh("scale-args", **env)
            self.assertEqual("--bulk-rows 100000 --projection-sizes 1000,10000,100000\n", r.stdout, env)

    def test_large_is_one_m6g_large_node_with_100_gb_gp3(self):
        c = self.create_call(SMOKE_SCALE="large")
        self.assertIn("InstanceType=m6g.large.search,InstanceCount=1,DedicatedMasterEnabled=false,ZoneAwarenessEnabled=false", c)
        self.assertIn("EBSEnabled=true,VolumeType=gp3,VolumeSize=100 ", c)
        self.assertEqual(1, c.count("create-domain"))

    def test_large_check_arguments_and_the_rows_override(self):
        r = self.sh("scale-args", SMOKE_SCALE="large")
        self.assertEqual("--bulk-rows 1000000 --projection-sizes 100000 --bulk-request-rows 250000 --rerun-after-bulk\n", r.stdout)
        r = self.sh("scale-args", SMOKE_SCALE="large", SMOKE_BULK_ROWS="250000")
        self.assertEqual("--bulk-rows 250000 --projection-sizes 100000 --bulk-request-rows 250000 --rerun-after-bulk\n", r.stdout)
        r = self.sh("scale-args", SMOKE_SCALE="large", SMOKE_BULK_ROWS="")
        self.assertIn("--bulk-rows 1000000", r.stdout)

    def test_medium_is_one_m6g_large_node_with_50_gb_gp3_and_250000_rows(self):
        c = self.create_call(SMOKE_SCALE="medium")
        self.assertIn("InstanceType=m6g.large.search,InstanceCount=1,DedicatedMasterEnabled=false,ZoneAwarenessEnabled=false", c)
        self.assertIn("EBSEnabled=true,VolumeType=gp3,VolumeSize=50 ", c)
        r = self.sh("scale-args", SMOKE_SCALE="medium")
        self.assertEqual("--bulk-rows 250000 --projection-sizes 100000 --bulk-request-rows 250000 --rerun-after-bulk\n", r.stdout)
        r = self.sh("scale-args", SMOKE_SCALE="medium", SMOKE_BULK_ROWS="400000")
        self.assertIn("--bulk-rows 400000 --projection-sizes 100000", r.stdout)

    def test_scale_meta_names_the_run_for_the_report_and_off_is_small(self):
        want = {"off": "--scale small --instance-type t3.small.search --volume-gb 10\n",
                "medium": "--scale medium --instance-type m6g.large.search --volume-gb 50\n",
                "large": "--scale large --instance-type m6g.large.search --volume-gb 100\n"}
        for scale, line in want.items():
            self.assertEqual(line, self.sh("scale-meta", SMOKE_SCALE=scale).stdout, scale)

    def test_bad_scale_or_rows_are_refused_before_any_aws_call(self):
        for env in ({"SMOKE_SCALE": "huge"}, {"SMOKE_SCALE": "large", "SMOKE_BULK_ROWS": "abc"},
                    {"SMOKE_SCALE": "large", "SMOKE_BULK_ROWS": "99999"}, {"SMOKE_SCALE": "large", "SMOKE_BULK_ROWS": "1; echo x"},
                    {"SMOKE_SCALE": "medium", "SMOKE_BULK_ROWS": "99999"}, {"SMOKE_SCALE": "Medium"}, {"SMOKE_SCALE": "small"}):
            r = self.sh("create", **env)
            self.assertEqual(2, r.returncode, env)
            self.assertFalse(os.path.exists(self.log), env)

    def test_workflow_scale_input_is_a_choice_defaulting_to_off_and_the_checks_use_it(self):
        w = workflow_text()
        self.assertRegex(w, r'(?m)^      scale:\n(        .*\n)*?        type: choice\n        options:\n          - "off"\n          - medium\n          - large\n        default: "off"')
        self.assertIn("SMOKE_SCALE: ${{ github.event.inputs.scale || 'off' }}", w)
        self.assertIn("SMOKE_BULK_ROWS: ${{ github.event.inputs.scale_rows }}", w)
        self.assertIn("--results-json results.json", w)
        self.assertIn("smoke.sh scale-meta", w)
        self.assertNotIn("--bulk-rows 100000", w)  # one place for the numbers: smoke.sh
        self.assertRegex(w, r"(?m)^    timeout-minutes: 120$")  # not raised: see the smoke README, 'The large run'

    def test_teardown_still_always_deletes_and_does_not_depend_on_the_size(self):
        t = open(SCRIPTS[1]).read()
        self.assertNotIn("t3.small", t)
        self.assertNotIn("m6g", t)
        self.assertNotIn("SMOKE_SCALE", t)  # it deletes every yangdb-smoke-* domain, whatever its size
        self.assertRegex(workflow_text().split("\n      - ")[-1], DELETE_ALWAYS)

    def run_main(self, argv, extra=()):
        sc = HopExpectations().load()
        calls = []
        names = ("check_load", "check_counts", "check_hops", "check_fuse_system", "check_index_settings", "check_latency",
                 "check_concurrency", "check_projection_and_delete", "check_bulk_load", "check_projection_scale",
                 "check_scale_reads", "check_restart", "restore_tutorial", "write_summary") + tuple(extra)
        orig = {n: getattr(sc, n) for n in names}
        for n in names:
            setattr(sc, n, (lambda n: lambda *a, **k: calls.append(n))(n))
        sc.FEATURE_CHECKS, feature = (), sc.FEATURE_CHECKS
        try:
            sc.main(["--local-opensearch", "http://127.0.0.1:1"] + argv)
        finally:
            for n, f in orig.items():
                setattr(sc, n, f)
            sc.FEATURE_CHECKS = feature
        return calls

    def test_rerun_after_bulk_runs_after_the_projection_and_only_on_request(self):
        calls = self.run_main(["--bulk-rows", "10", "--projection-sizes", "5"])
        self.assertNotIn("check_scale_reads", calls)
        calls = self.run_main(["--bulk-rows", "10", "--projection-sizes", "5", "--rerun-after-bulk"])
        self.assertLess(calls.index("check_bulk_load"), calls.index("check_projection_scale"))
        self.assertLess(calls.index("check_projection_scale"), calls.index("check_scale_reads"))
        self.assertNotIn("check_scale_reads", self.run_main(["--rerun-after-bulk"]))  # nothing was loaded

    def test_scale_reads_time_the_bulk_rows_and_rerun_latency_concurrency_and_budgets(self):
        sc = HopExpectations().load()
        ran = []
        names = ("check_latency", "check_concurrency", "check_budgets")
        orig = {n: getattr(sc, n) for n in names + ("engine_run", "engine_run_paged")}
        sc.engine_run = lambda fuse, q, **k: ran.append(q)
        sc.engine_run_paged = lambda fuse, q, **k: (ran.append(q), ({"Horse": 1000000}, 100))[1]
        for n in names:
            setattr(sc, n, (lambda n: lambda *a, **k: ran.append(n))(n))

        class D:
            def count(self, index, query=None):
                return 1000000
        sc.rows.clear()
        try:
            sc.check_scale_reads("f", D(), runs=2)
        finally:
            for n, f in orig.items():
                setattr(sc, n, f)
        self.assertEqual(4, len([q for q in ran if q.startswith("MATCH (a:Horse)")]))  # 2 paged counts, 2 first pages
        self.assertEqual(["check_latency", "check_concurrency", "check_budgets"], ran[-3:])
        self.assertTrue(any("count of Horse" in r[0] for r in sc.rows))
        self.assertTrue(any("1000000" in r[2] for r in sc.rows))
        sc.rows.clear()


class EngineLogAfterTheRestart(unittest.TestCase):
    """The run page shows the engine log from the restart on (the 500k run's excerpt stopped before any reason for its
    404 and 500), with nothing that names the domain or the account."""
    def load(self):
        sys.path.insert(0, SMOKE)
        try:
            import log_tail
        finally:
            sys.path.remove(SMOKE)
        return log_tail

    def test_log_tail_lists_errors_then_the_last_lines_masked_and_cut(self):
        lt = self.load()
        log = ["INFO started", "", "ERROR failed on search-abc.us-east-2.es.amazonaws.com for 123456789012",
               "java.lang.IllegalStateException: boom", "INFO from 10.0.0.1 by a@b.c " + "x" * 400, "INFO done"]
        problems, last = lt.tail(log, last=3, errors=5, width=120, extra=("my-domain-host",))
        self.assertEqual(["ERROR failed on [removed] for [removed]", "java.lang.IllegalStateException: boom"], problems)
        self.assertEqual(3, len(last))
        self.assertTrue(last[1].startswith("INFO from [removed] by [removed] xxx"))
        self.assertTrue(all(len(l) <= 120 for l in last))
        self.assertEqual("at [removed] now", lt.masked("at https://my-domain-host/x now", extra=("my-domain-host", None)))

    def test_log_tail_masks_at_least_what_the_results_file_must_never_hold(self):
        lt, sc = self.load(), HopExpectations().load()
        self.assertLessEqual(set(sc.RESULTS_FORBIDDEN), set(lt.FORBIDDEN))

    def test_log_tail_reads_stdin_and_masks_the_endpoint_of_the_run(self):
        env = dict(os.environ, SMOKE_ENDPOINT="vpc-thing.example")
        out = subprocess.run([sys.executable, os.path.join(SMOKE, "log_tail.py"), "--last", "2"], input="WARN to vpc-thing.example\nINFO ok\n",
                             capture_output=True, text=True, env=env, check=True).stdout
        self.assertNotIn("vpc-thing.example", out)
        self.assertIn("WARN to [removed]", out)
        self.assertIn("-- the last 2 lines --", out)

    def test_the_workflow_prints_the_engine_log_since_the_restart_through_log_tail(self):
        wf = open(WORKFLOW).read()
        step = wf[wf.index("- name: Engine log after the restart"):wf.index("- name: Collect the engine log")]
        self.assertIn("if: always()", step)
        self.assertIn("RESTART_AT=", step)
        self.assertIn('docker logs --since "$since" yangdb-smoke 2>&1 | python3 docs/deploy/aws/smoke/log_tail.py', step)
        self.assertIn('>> "$GITHUB_STEP_SUMMARY"', step)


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


    def test_a_comma_in_the_path_or_query_is_sent_encoded_and_signed_as_the_service_canonicalizes_the_sent_request(self):
        """Offline: botocore's canonical URI is the percent-encoding of the WIRE path and its canonical query is the wire query as it is,
        while the SigV4 rule has the service encode every query character but A-Z a-z 0-9 - _ . ~: a raw comma (?h=index,node) is
        signed as "," and checked as %2C (the _cat/shards 403). Whether the service accepts the signature only a real run shows."""
        seen = {}

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                seen["path"] = self.path
                seen["auth"] = self.headers["Authorization"]
                seen["date"] = self.headers["X-Amz-Date"]
                self.send_response(200)
                self.end_headers()
                self.wfile.write(b"[]")

            def log_message(self, *a):
                pass

        server = http.server.HTTPServer(("127.0.0.1", 0), Handler)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        sys.path.insert(0, os.path.join(SMOKE))
        try:
            import sigv4_call
            from botocore.auth import SigV4Auth
            from botocore.awsrequest import AWSRequest
            from botocore.credentials import Credentials
            env = {"AWS_ACCESS_KEY_ID": "AKIDEXAMPLE", "AWS_SECRET_ACCESS_KEY": "secret-example"}
            old = {k: os.environ.get(k) for k in env}
            os.environ.update(env)
            try:
                base = f"http://127.0.0.1:{server.server_port}"
                status, _ = sigv4_call.call("GET", base + "/_cat/shards/dragon,person,idx_*?format=json&h=index,shard", region="us-east-2")
            finally:
                for k, v in old.items():
                    if v is None:
                        os.environ.pop(k, None)
                    else:
                        os.environ[k] = v
            self.assertEqual(200, status)
            self.assertEqual("/_cat/shards/dragon%2Cperson%2Cidx_%2A?format=json&h=index%2Cshard", seen["path"])
            self.assertEqual(base + "/_cat/shards/a%2Cb/_x?q=1%2C2&flag", sigv4_call.wire_url(base + "/_cat/shards/a,b/_x?q=1,2&flag"))
            self.assertEqual(base + "/_cat/shards/a%2Cb?h=a%2Cb", sigv4_call.wire_url(base + "/_cat/shards/a%2Cb?h=a%2Cb"), "already encoded: not encoded twice")
            self.assertEqual(base + "/a%2Fb/%25", sigv4_call.wire_url(base + "/a%2Fb/%25"), "an encoded slash or percent stays as it was")
            self.assertEqual(base + "/_cluster/health?wait_for_status=green", sigv4_call.wire_url(base + "/_cluster/health?wait_for_status=green"))
            # the signed canonical URI is the encoding of the sent path (the SigV4 rule for every service but S3)
            req = AWSRequest(method="GET", url=base + seen["path"], headers={})
            canonical = SigV4Auth(Credentials("A", "B"), "es", "us-east-2").canonical_request(req)
            self.assertEqual("/_cat/shards/dragon%252Cperson%252Cidx_%252A", canonical.split("\n")[1])
            # the signed canonical query is the one the service builds from the sent query: decode, then encode all but A-Z a-z 0-9 - _ . ~
            service = "&".join(sorted(urllib.parse.quote(urllib.parse.unquote(k), safe="-_.~") + "=" + urllib.parse.quote(urllib.parse.unquote(v), safe="-_.~")
                                      for k, _, v in (q.partition("=") for q in seen["path"].split("?", 1)[1].split("&"))))
            self.assertEqual("format=json&h=index%2Cshard", service)
            self.assertEqual(service, canonical.split("\n")[2])
            # what botocore signed for the old raw-comma wire path: one encoding, where the sent-path rule above gives two (whether the service
            # wants one or two for this path is the part only a real run confirms)
            raw = AWSRequest(method="GET", url=base + "/_cat/shards/dragon,person", headers={})
            self.assertEqual("/_cat/shards/dragon%2Cperson", SigV4Auth(Credentials("A", "B"), "es", "us-east-2").canonical_request(raw).split("\n")[1])
        finally:
            server.shutdown()
            server.server_close()
            sys.path.remove(SMOKE)


PROM = """# HELP fuse_cursors_open Cursors currently open in the resource store
# TYPE fuse_cursors_open gauge
fuse_cursors_open {cursors}.0
# HELP fuse_query_latency_seconds Query request latency per language
# TYPE fuse_query_latency_seconds histogram
fuse_query_latency_seconds_bucket{{language="cypher",le="0.001",}} 0.0
fuse_query_latency_seconds_count{{language="cypher",}} {cypher}.0
fuse_query_latency_seconds_sum{{language="cypher",}} 12.5
fuse_query_latency_seconds_count{{language="v1",}} {v1}.0
fuse_planner_cache_size 4.0
"""


class MultiTask(unittest.TestCase):
    """engine_tasks 2 or 3: several engines behind balancer.sh, the multi-task rows (--tasks, --balancer), the shell side,
    and that one task (the default) is unchanged."""
    TASKS = ["http://t1/fuse", "http://t2/fuse"]
    LB = "http://lb/fuse"

    def sc(self):
        sc = HopExpectations().load()
        importlib.reload(sc)   # other tests replace functions on the shared module
        self.addCleanup(importlib.reload, sc)   # and the tests after these find it as it was
        sc.rows.clear(); sc.forbidden.clear()
        sc.new_results()
        return sc

    def verdicts(self, sc):
        return {r[0]: (r[3], r[2]) for r in sc.rows}

    def fake(self, sc, next_on_t2=409, page_on_t2=None, lb_pages=(None, 409, None, 409, None, 409), scrape=None):
        """task 1 makes the query; task 2 serves the saved page and answers next_on_t2 for the next and new page; the
        balancer's next pages answer lb_pages in turn (None = a page). The one-hop load answers right. Each task's
        /metrics counts the queries the fake sent to it through the balancer (alternating)."""
        want = sc.edges_with_both_ends(*sc.HOPS[0][5:])
        served = {"http://t1/fuse": 0, "http://t2/fuse": 0}
        lb = iter(lb_pages)
        turn = [0]

        def run(fuse, cypher, **k):
            assert fuse != self.LB, "the balanced load goes through engine_run_seen"
            return {}, want, {}

        def run_seen(fuse, cypher):
            task = self.TASKS[turn[0] % 2]
            served[task] += 1
            turn[0] += 1
            return want, "10.0.0.%d:8888" % (turn[0] % 2 + 1)

        def http(m, u, b=None, t=0):
            if m == "POST" and u.endswith("/query"):
                return {"data": {"resourceId": b["id"], "cursorResourceInfos": [{"resourceId": "1", "pageResourceInfos": [{"resourceId": "1"}]}]}}
            if u.startswith("http://t2/") and u.endswith("/page/1/data"):
                if page_on_t2:
                    raise sc.urllib.error.HTTPError(u, page_on_t2, "x", {}, io.BytesIO(b'{"error": "no page"}'))
                return {"data": {"assignments": [{"entities": []}]}}
            if u.startswith("http://t2/"):
                if next_on_t2 == 200:
                    return {"data": {"assignments": []}}
                raise sc.urllib.error.HTTPError(u, next_on_t2, "x", {}, io.BytesIO(b'{"errorDescription": "the iterator is on another task"}'))
            if u.startswith(self.LB) and "nextPageData" in u:
                code = next(lb)
                if code:
                    raise sc.urllib.error.HTTPError(u, code, "x", {}, io.BytesIO(b"{}"))
                return {"data": {"assignments": []}}
            raise AssertionError(f"unexpected call {m} {u}")

        def fetch(url, timeout=30):
            if scrape:
                return scrape(url)
            base = url[:-len("/metrics")]
            return PROM.format(cursors=2, cypher=100 + served[base], v1=5)
        sc.engine_run, sc.engine_run_seen, sc.engine_http, sc.fetch_text = run, run_seen, http, fetch
        return ProductionChecks.FakeDomain()

    def test_parse_metrics_sums_every_language_and_reads_the_open_cursors(self):
        sc = self.sc()
        self.assertEqual({"queries": 47, "cursors_open": 3}, sc.parse_metrics(PROM.format(cursors=3, cypher=40, v1=7)))
        self.assertEqual({"queries": None, "cursors_open": None}, sc.parse_metrics("# nothing yet\nother_metric 1.0\n"))

    def test_saved_page_and_next_page_across_tasks_balancer_tally_throughput_and_shares(self):
        sc = self.sc()
        domain = self.fake(sc)
        sc.check_multi_task(self.LB, domain, self.TASKS, workers=2, queries=10, next_pages=6)
        v = self.verdicts(sc)
        self.assertEqual("pass", v["multi-task: a query, a cursor and its first page made on task 1"][0])
        self.assertEqual("pass", v["multi-task: the saved first page read on task 2"][0])
        self.assertEqual("pass", v["multi-task: the cursor made on task 1, next page asked on task 2: refused with 409 (F35.3a)"][0])
        self.assertEqual("pass", v["multi-task: the cursor made on task 1, new page asked on task 2: refused with 409 (F35.3a)"][0])
        self.assertEqual(("info", "3 answered, 3 refused with 409, 0 other"),
                         v["multi-task: 6 next pages of one cursor through the balancer (no stickiness)"])
        self.assertEqual("info", v["multi-task: 10 one-hop queries from 2 workers, task 1 directly"][0])
        self.assertEqual("info", v["multi-task: 10 one-hop queries from 2 workers, the balancer, 2 tasks"][0])
        self.assertIn("10 of 10 right", v["multi-task: 10 one-hop queries from 2 workers, the balancer, 2 tasks"][1])
        self.assertIn("5 queries (50% of 10), open cursors 2 before, 2 after", v["multi-task: task 1's share of the balanced load (its /fuse/metrics)"][1])
        self.assertIn(("POST", "/fuse_system/_refresh"), domain.calls)   # before another task searches for the documents
        m = sc.results["multi_task"]
        self.assertEqual(2, m["engine_tasks"])
        self.assertEqual("nginx least_conn", m["balancer"])
        self.assertEqual("answered", m["saved_page_other_task"])
        self.assertEqual({"next_page": 409, "new_page": 409}, m["next_page_other_task"])
        self.assertEqual({"asked": 6, "answered": 3, "refused_409": 3, "other": 0}, m["next_pages_through_balancer"])
        self.assertEqual([5, 5], m["balancer_spread"])
        self.assertEqual(("info", "5 / 5 of 10"), v["multi-task: requests each engine answered through the balancer (its X-Upstream-Addr header)"])
        self.assertEqual({"workers", "queries", "right", "not_right", "asked_again", "queries_per_second", "p50_ms", "p95_ms"}, set(m["throughput"]["one_task"]))
        self.assertEqual([], m["throughput"]["one_task"]["not_right"])
        self.assertEqual(10, m["throughput"]["balanced"]["right"])
        self.assertEqual([{"task": 1, "queries": 5, "share": 0.5, "cursors_open_before": 2, "cursors_open_after": 2},
                          {"task": 2, "queries": 5, "share": 0.5, "cursors_open_before": 2, "cursors_open_after": 2}], m["per_task"])
        self.assertFalse([r for r in sc.rows if r[3] == "FAIL"])

    def test_a_next_page_on_another_task_that_is_not_a_409_fails_with_the_status_and_body(self):
        sc = self.sc()
        sc.check_multi_task(self.LB, self.fake(sc, next_on_t2=500), self.TASKS, workers=1, queries=2)
        verdict, said = self.verdicts(sc)["multi-task: the cursor made on task 1, next page asked on task 2: refused with 409 (F35.3a)"]
        self.assertEqual("FAIL", verdict)
        self.assertIn("HTTP 500: ", said)
        self.assertIn("the iterator is on another task", said)
        self.assertEqual(500, sc.results["multi_task"]["next_page_other_task"]["next_page"])

    def test_a_next_page_on_another_task_that_answers_is_recorded_as_200_and_fails(self):
        # the docs (aws.md, F35.3a) say 409: a page from the wrong task would be news, so it is a FAIL row, not hidden
        sc = self.sc()
        sc.check_multi_task(self.LB, self.fake(sc, next_on_t2=200), self.TASKS, workers=1, queries=2)
        self.assertEqual("FAIL", self.verdicts(sc)["multi-task: the cursor made on task 1, next page asked on task 2: refused with 409 (F35.3a)"][0])
        self.assertEqual(200, sc.results["multi_task"]["next_page_other_task"]["next_page"])

    def test_a_saved_page_that_another_task_cannot_read_is_a_fail_row_with_the_status(self):
        sc = self.sc()
        sc.check_multi_task(self.LB, self.fake(sc, page_on_t2=404), self.TASKS, workers=1, queries=2)
        verdict, said = self.verdicts(sc)["multi-task: the saved first page read on task 2"]
        self.assertEqual("FAIL", verdict)
        self.assertIn("HTTP 404", said)
        self.assertEqual("HTTP 404", sc.results["multi_task"]["saved_page_other_task"])

    def test_a_failed_metrics_scrape_is_an_info_row_with_the_error_and_null_numbers(self):
        sc = self.sc()

        def scrape(url):
            raise sc.urllib.error.HTTPError(url, 401, "x", {}, io.BytesIO(b"unauthorized"))
        sc.check_multi_task(self.LB, self.fake(sc, scrape=scrape), self.TASKS, workers=1, queries=2)
        verdict, said = self.verdicts(sc)["multi-task: task 2's share of the balanced load (its /fuse/metrics)"]
        self.assertEqual(("info", "HTTP 401: unauthorized"), (verdict, said))
        self.assertEqual({"task": 2, "queries": None, "share": None, "cursors_open_before": None, "cursors_open_after": None},
                         sc.results["multi_task"]["per_task"][1])

    def test_wrong_answers_under_load_are_a_fail_row(self):
        sc = self.sc()
        self.fake(sc)
        sc.engine_run = lambda *a, **k: ({}, 0, {})
        r = sc.load_run("http://t1/fuse", workers=2, queries=4)
        self.assertEqual(0, r["right"])
        sc.check_multi_task(self.LB, self.fake(sc), self.TASKS, workers=1, queries=2)
        sc.rows.clear()
        sc.engine_run = sc.engine_run_seen = lambda *a, **k: (_ for _ in ()).throw(sc.EngineError("boom"))
        sc.check_multi_task(self.LB, ProductionChecks.FakeDomain(), self.TASKS, workers=1, queries=2)
        self.assertEqual("FAIL", self.verdicts(sc)["multi-task: 2 one-hop queries from 1 workers, task 1 directly"][0])

    def test_a_load_answer_that_is_not_right_says_what_it_was(self):
        # CI 2026-12-17 (runs [run id removed], [run id removed], [run id removed]): "99 of 100 right" and nothing else; the row now
        # says what the wrong answer was: the status and body, the relationship count, or the exception
        sc = self.sc()
        self.fake(sc)
        want = sc.edges_with_both_ends(*sc.HOPS[0][5:])
        answers = iter([sc.urllib.error.HTTPError("u", 502, "x", {}, io.BytesIO(b"<html>502 Bad Gateway</html>")),
                        ({}, want - 1, {}), sc.EngineError("Query: boom"),
                        ConnectionResetError(104, "Connection reset by peer"), ConnectionResetError(104, "Connection reset by peer")]
                       + [({}, want, {})] * 6)

        def run(fuse, cypher, **k):
            a = next(answers)
            if isinstance(a, Exception):
                raise a
            return a
        sc.engine_run = run
        r = sc.load_run("http://t1/fuse", workers=1, queries=10)
        self.assertEqual(6, r["right"])
        self.assertEqual(["HTTP 502: <html>502 Bad Gateway</html>", f"{want - 1} relationships, not {want}",
                          "EngineError: Query: boom", "ConnectionResetError: [Errno 104] Connection reset by peer"], r["not_right"])
        # the row: the first two shown, the count of the rest
        domain = self.fake(sc)
        answers = iter([sc.urllib.error.HTTPError("u", 500, "x", {}, io.BytesIO(b"engine said no")) for _ in range(3)])
        sc.engine_run = run
        sc.check_multi_task(self.LB, domain, self.TASKS, workers=1, queries=3)
        verdict, said = self.verdicts(sc)["multi-task: 3 one-hop queries from 1 workers, task 1 directly"]
        self.assertEqual("FAIL", verdict)
        self.assertIn("0 of 3 right", said)
        self.assertIn("not right: HTTP 500: engine said no; HTTP 500: engine said no; and 1 more", said)

    def test_only_bad_gateway_answers_count_as_a_warning_not_a_failure(self):
        # a 502 from the rehearsal's nginx (Q59) is a warning; any other wrong answer, or a cut list, stays a FAIL
        sc = self.sc()
        r = {"queries": 100, "right": 99, "not_right": ["HTTP 502: <html> Bad Gateway"]}
        self.assertTrue(sc.only_bad_gateway(r))
        self.assertFalse(sc.only_bad_gateway({"queries": 100, "right": 100, "not_right": []}))
        self.assertFalse(sc.only_bad_gateway({"queries": 100, "right": 99, "not_right": ["HTTP 500: engine said no"]}))
        self.assertFalse(sc.only_bad_gateway({"queries": 100, "right": 99, "not_right": ["HTTP 502: x", "HTTP 500: y"]}))
        self.assertFalse(sc.only_bad_gateway({"queries": 100, "right": 90, "not_right": ["HTTP 502: x", "HTTP 502: x"]}))

    def test_a_connection_closed_with_no_answer_is_asked_again_once_and_said(self):
        # Q59: CI runs [run id removed] and [run id removed] (attempt 2): one request of a burst got RemoteDisconnected, and the
        # engine log has no line for it (99 runs logged for 100 asked; 9 creates for 10). It never reached the engine.
        sc = self.sc()
        self.fake(sc)
        want = sc.edges_with_both_ends(*sc.HOPS[0][5:])
        answers = iter([sc.http.client.RemoteDisconnected("Remote end closed connection without response")]
                       + [({}, want, {})] * 4)

        def run(fuse, cypher, **k):
            a = next(answers)
            if isinstance(a, Exception):
                raise a
            return a
        sc.engine_run = run
        r = sc.load_run("http://t1/fuse", workers=1, queries=4)
        self.assertEqual((4, [], ["RemoteDisconnected: Remote end closed connection without response"]),
                         (r["right"], r["not_right"], r["asked_again"]))
        self.assertIn("4 of 4 right", sc.load_row(r))
        self.assertIn("1 asked again after the connection closed with no answer (Q59): RemoteDisconnected", sc.load_row(r))
        # dropped twice: not right, and said
        answers = iter([sc.urllib.error.URLError(ConnectionResetError(104, "Connection reset by peer"))] * 2 + [({}, want, {})])
        r = sc.load_run("http://t1/fuse", workers=1, queries=2)
        self.assertEqual(1, r["right"])
        self.assertIn("Connection reset by peer", r["not_right"][0])

    def test_only_a_connection_with_no_answer_is_asked_again(self):
        sc = self.sc()
        calls = []

        def call(e):
            def f():
                calls.append(1)
                raise e
            return f
        for e in (sc.urllib.error.HTTPError("u", 502, "x", {}, io.BytesIO(b"")), sc.EngineError("x"), ValueError("x"),
                  sc.urllib.error.URLError("timed out")):
            calls.clear()
            with self.assertRaises(type(e)):
                sc.once_more(call(e), [])
            self.assertEqual(1, len(calls), type(e).__name__)
        for e in (sc.http.client.RemoteDisconnected("x"), ConnectionResetError(), ConnectionRefusedError(), BrokenPipeError(),
                  sc.urllib.error.URLError(ConnectionRefusedError(111, "refused"))):
            calls.clear()
            again = []
            with self.assertRaises(type(e)):
                sc.once_more(call(e), again)
            self.assertEqual((2, 1), (len(calls), len(again)), type(e).__name__)

    def test_concurrency_check_asks_a_dropped_connection_again_and_says_so(self):
        # CI run [run id removed] attempt 2: the 10 concurrent POST /query raised RemoteDisconnected out of check_concurrency
        sc = self.sc()
        want = sc.edges_with_both_ends(*sc.HOPS[0][5:])
        sc.engine_run = lambda *a, **k: ({}, want, {})
        dropped = [sc.http.client.RemoteDisconnected("Remote end closed connection without response")]

        def http(m, u, b=None, t=0):
            if dropped:
                raise dropped.pop()
            return {"data": {"cursorResourceInfos": [{"resourceId": "1"}]}}
        sc.engine_http = http
        sc.check_concurrency("http://t1/fuse", ProductionChecks.FakeDomain(), workers=2, per_worker=1)
        verdict, said = self.verdicts(sc)["2 queries with a cursor created at once"]
        self.assertEqual("pass", verdict)
        self.assertIn("2 of 2 created; 1 asked again after the connection closed with no answer (Q59)", said)
        self.assertEqual(1, sc.results["concurrency"]["asked_again"])

    def test_a_balanced_load_answer_that_is_not_right_says_what_it_was(self):
        sc = self.sc()
        domain = self.fake(sc)
        want = sc.edges_with_both_ends(*sc.HOPS[0][5:])
        seen = iter([(want, "10.0.0.1:8888"), (want - 2, "10.0.0.2:8888")])
        sc.engine_run_seen = lambda fuse, cypher: next(seen)
        sc.check_multi_task(self.LB, domain, self.TASKS, workers=1, queries=2)
        verdict, said = self.verdicts(sc)["multi-task: 2 one-hop queries from 1 workers, the balancer, 2 tasks"]
        self.assertEqual("FAIL", verdict)
        self.assertIn(f"not right: {want - 2} relationships, not {want}", said)
        self.assertEqual([f"{want - 2} relationships, not {want}"], sc.results["multi_task"]["throughput"]["balanced"]["not_right"])

    def test_other_answers_through_the_balancer_are_shown_with_their_status_and_body(self):
        sc = self.sc()
        domain = self.fake(sc, lb_pages=(None, 500, None, None, None, None))
        http = sc.engine_http

        def with_500_body(m, u, b=None, t=0):
            if u.startswith(self.LB) and "nextPageData" in u:
                try:
                    return http(m, u, b, t)
                except sc.urllib.error.HTTPError as e:
                    raise sc.urllib.error.HTTPError(u, e.code, "x", {}, io.BytesIO(b"cursor iterator lost"))
            return http(m, u, b, t)
        sc.engine_http = with_500_body
        sc.check_multi_task(self.LB, domain, self.TASKS, workers=1, queries=2)
        said = self.verdicts(sc)["multi-task: 6 next pages of one cursor through the balancer (no stickiness)"][1]
        self.assertEqual("5 answered, 0 refused with 409, 1 other (HTTP 500: cursor iterator lost)", said)

    def test_no_upstream_header_is_said_and_the_spread_stays_null(self):
        sc = self.sc()
        domain = self.fake(sc)
        sc.engine_run_seen = lambda fuse, cypher: (sc.edges_with_both_ends(*sc.HOPS[0][5:]), None)
        sc.check_multi_task(self.LB, domain, self.TASKS, workers=1, queries=2)
        self.assertEqual(("info", "no X-Upstream-Addr header seen"),
                         self.verdicts(sc)["multi-task: requests each engine answered through the balancer (its X-Upstream-Addr header)"])
        self.assertIsNone(sc.results["multi_task"]["balancer_spread"])

    def test_metrics_without_the_query_timer_name_the_known_issue(self):
        sc = self.sc()
        domain = self.fake(sc, scrape=lambda url: "fuse_cursors_open 1.0\n")
        sc.check_multi_task(self.LB, domain, self.TASKS, workers=1, queries=2)
        said = self.verdicts(sc)["multi-task: task 1's share of the balanced load (its /fuse/metrics)"][1]
        self.assertIn("does not time GET /query/cypher/run (Q58)", said)

    def test_engine_run_seen_reads_the_answer_and_the_upstream_header(self):
        sc = self.sc()

        class H(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                body = b'{"data": {"rType": "MemberOf", "rID": "r1"}}'
                self.send_response(200)
                self.send_header("X-Upstream-Addr", "172.18.0.3:8888")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, *a):
                pass
        srv = http.server.HTTPServer(("127.0.0.1", 0), H)
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        self.addCleanup(srv.server_close)
        self.addCleanup(srv.shutdown)
        self.assertEqual((1, "172.18.0.3:8888"), sc.engine_run_seen(f"http://127.0.0.1:{srv.server_address[1]}/fuse", "MATCH (a) RETURN *"))

    def test_restart_with_tasks_waits_until_every_task_answers(self):
        sc = self.sc()
        waited = []
        sc.engine_healthy = lambda fuse, timeout=300: waited.append(fuse) or 1
        sc.engine_run = lambda *a, **k: ({"Dragon": 3}, 0, {})
        sc.engine_http = lambda m, u, b=None, t=0: {"data": {"cursorResourceInfos": [{"resourceId": "1"}]}}
        sc.old_cursor_requests = lambda fuse, q, c: []
        sc.check_restart("http://t1/fuse", ProductionChecks.FakeDomain(), "true", tasks=self.TASKS)
        self.assertEqual(self.TASKS, waited)
        self.assertEqual("pass", self.verdicts(sc)["restart the engine: it is healthy again after"][0])
        waited.clear()
        sc.check_restart("http://t1/fuse", ProductionChecks.FakeDomain(), "true")
        self.assertEqual(["http://t1/fuse"], waited)   # one task: as always

    def test_main_runs_the_multi_task_rows_only_with_tasks_and_a_balancer(self):
        calls = ScaleInput().run_main([], extra=("check_multi_task",))
        self.assertNotIn("check_multi_task", calls)
        calls = ScaleInput().run_main(["--tasks", ",".join(self.TASKS), "--balancer", self.LB], extra=("check_multi_task",))
        self.assertLess(calls.index("check_projection_and_delete"), calls.index("check_multi_task"))
        sc = HopExpectations().load()
        for argv in (["--tasks", "http://t1/fuse"], ["--tasks", ",".join(self.TASKS)], ["--balancer", self.LB]):
            with self.assertRaises(SystemExit) as c, contextlib.redirect_stderr(io.StringIO()):
                sc.main(["--local-opensearch", "http://127.0.0.1:1"] + argv)
            self.assertEqual(2, c.exception.code, argv)

    def test_new_results_has_no_multi_task_numbers_until_measured(self):
        self.assertIsNone(self.sc().results["multi_task"])

    def test_multi_task_numbers_in_results_json_carry_no_identifier(self):
        sc = self.sc()
        sc.check_multi_task(self.LB, self.fake(sc, next_on_t2=500), self.TASKS, workers=1, queries=2)
        sc.results["multi_task"]["saved_page_other_task"] = "search-abc.us-east-2.es.amazonaws.com"
        sc.tally_checks()
        path = os.path.join(tempfile.mkdtemp(), "results.json")
        self.addCleanup(shutil.rmtree, os.path.dirname(path))
        sc.write_results(path)
        r = json.load(open(path))
        self.assertEqual("[removed]", r["multi_task"]["saved_page_other_task"])
        self.assertEqual(2, r["multi_task"]["engine_tasks"])

    # the shell side

    def sh(self, sub, **env):
        e = {k: v for k, v in os.environ.items() if not k.startswith("SMOKE_")}
        e.update(AWS_REGION="us-east-2", **env)
        return subprocess.run(["bash", SMOKE_SH, sub], env=e, capture_output=True, text=True)

    def test_one_task_prints_no_task_arguments_and_the_usual_restart(self):
        for env in ({}, {"SMOKE_ENGINE_TASKS": "1"}):
            self.assertEqual("", self.sh("task-args", **env).stdout, env)
            self.assertEqual("docker restart yangdb-smoke\n", self.sh("restart-cmd", **env).stdout, env)
            self.assertEqual("yangdb-smoke\n", self.sh("task-names", **env).stdout, env)

    def test_two_and_three_tasks_name_each_task_its_port_and_the_balancer(self):
        self.assertEqual("--balancer http://localhost:8880/fuse --tasks http://localhost:8888/fuse,http://localhost:8890/fuse\n",
                         self.sh("task-args", SMOKE_ENGINE_TASKS="2").stdout)
        self.assertEqual("--balancer http://localhost:8880/fuse --tasks http://localhost:8888/fuse,http://localhost:8890/fuse,"
                         "http://localhost:8891/fuse\n", self.sh("task-args", SMOKE_ENGINE_TASKS="3").stdout)
        self.assertEqual("docker restart yangdb-smoke yangdb-smoke-task2 yangdb-smoke-task3 && docker restart yangdb-smoke-lb\n",
                         self.sh("restart-cmd", SMOKE_ENGINE_TASKS="3").stdout)
        for bad in ("0", "4", "two", "1 2"):
            r = self.sh("task-args", SMOKE_ENGINE_TASKS=bad)
            self.assertEqual(2, r.returncode, bad)
            self.assertIn("SMOKE_ENGINE_TASKS must be 1, 2 or 3", r.stderr)

    def fake_tools(self):
        """A fake aws (the endpoint), docker (records its calls) and curl (every engine is healthy) on PATH."""
        tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, tmp)
        log = os.path.join(tmp, "docker.log")
        for name, body in (("aws", 'case "$*" in *DomainStatus.Endpoint*) echo search-x.us-east-2.es.amazonaws.com ;; esac'),
                           ("docker", f'echo "$*" >> "{log}"; if [ "$1 $2" = "run -d" ]; then for a in "$@"; do case "$a" in *:/etc/nginx/conf.d/default.conf:ro) cp "${{a%%:*}}" "{tmp}/nginx.conf" ;; esac; done; fi'),
                           ("curl", "exit 0")):
            with open(os.path.join(tmp, name), "w") as f:
                f.write("#!/usr/bin/env bash\n" + body + "\n")
            os.chmod(os.path.join(tmp, name), 0o755)
        with open(os.path.join(tmp, "current.json"), "w") as f:   # what smoke.sh assume leaves
            f.write('{"SecretAccessKey": "SKFAKE-SECRET-VALUE"}')
        env = dict(PATH=tmp + os.pathsep + os.environ["PATH"], SMOKE_ENGINE_CREDS_DIR=tmp)
        return tmp, log, env

    def test_engine_with_one_task_starts_exactly_the_usual_container_and_no_balancer(self):
        tmp, log, env = self.fake_tools()
        r = self.sh("engine", **env)
        self.assertEqual(0, r.returncode, r.stderr)
        runs = [l for l in open(log).read().splitlines() if l.startswith("run ")]
        self.assertEqual(1, len(runs), runs)
        self.assertTrue(runs[0].startswith("run -d --name yangdb-smoke -p 8888:8888 -e AWS_CONFIG_FILE=/creds/config "
                                           "-e AWS_SHARED_CREDENTIALS_FILE=/creds/none -e AWS_EC2_METADATA_DISABLED=true "
                                           f"-e AWS_REGION=us-east-2 -v {tmp}:/creds:ro -v "), runs[0])   # the folder, not the file: a renewal replaces the file
        self.assertNotIn("network", open(log).read())
        self.assertNotIn("SKFAKE-SECRET-VALUE", open(log).read() + r.stdout + r.stderr)

    def test_engine_without_credentials_says_to_run_assume_first(self):
        tmp, log, env = self.fake_tools()
        os.remove(os.path.join(tmp, "current.json"))
        r = self.sh("engine", **env)
        self.assertEqual(1, r.returncode)
        self.assertIn("run assume first", r.stderr)
        self.assertFalse(os.path.exists(log), "no container")

    def test_engine_heap_is_passed_to_the_start_script_only_when_asked_for(self):
        tmp, log, env = self.fake_tools()
        self.assertEqual(0, self.sh("engine", **env).returncode)
        run = [l for l in open(log).read().splitlines() if l.startswith("run ")][0]
        self.assertNotIn("heapSize", run)   # the default stays the image's 1g
        self.assertTrue(run.endswith('start-fuse-service.sh "$@" bash'), run)
        os.remove(log)
        self.assertEqual(0, self.sh("engine", SMOKE_ENGINE_HEAP="2g", **env).returncode)
        run = [l for l in open(log).read().splitlines() if l.startswith("run ")][0]
        self.assertTrue(run.endswith(" bash --heapSize 2g"), run)

    def test_engine_with_two_tasks_starts_both_on_one_network_and_nginx_least_conn_in_front(self):
        tmp, log, env = self.fake_tools()
        r = self.sh("engine", SMOKE_ENGINE_TASKS="2", **env)
        self.assertEqual(0, r.returncode, r.stderr)
        calls = open(log).read().splitlines()
        self.assertIn("network create yangdb-smoke-net", calls)
        runs = [l for l in calls if l.startswith("run ")]
        self.assertTrue(runs[0].startswith("run -d --name yangdb-smoke -p 8888:8888 --network yangdb-smoke-net "), runs[0])
        self.assertTrue(runs[1].startswith("run -d --name yangdb-smoke-task2 -p 8890:8888 --network yangdb-smoke-net "), runs[1])
        self.assertTrue(runs[2].startswith("run -d --name yangdb-smoke-lb --network yangdb-smoke-net -p 8880:80 "), runs[2])
        conf = open(os.path.join(tmp, "nginx.conf")).read()
        self.assertIn("least_conn;", conf)
        self.assertIn("server yangdb-smoke:8888 max_fails=0;", conf)
        self.assertIn("server yangdb-smoke-task2:8888 max_fails=0;", conf)

    def test_the_balancer_has_no_stickiness_and_no_retry(self):
        r = subprocess.run(["bash", BALANCER_SH, "conf", "a", "b", "c"], capture_output=True, text=True)
        self.assertEqual(0, r.returncode, r.stderr)
        for sticky in ("ip_hash", "hash ", "sticky", "cookie"):
            self.assertNotIn(sticky, r.stdout)
        self.assertIn("proxy_next_upstream off;", r.stdout)
        self.assertIn("add_header X-Upstream-Addr $upstream_addr always;", r.stdout)
        self.assertEqual(3, r.stdout.count("max_fails=0"))
        r = subprocess.run(["bash", BALANCER_SH, "up", "net", "only-one"], capture_output=True, text=True)
        self.assertEqual(2, r.returncode)   # one engine needs no balancer

    def test_workflow_input_is_a_choice_defaulting_to_1_and_the_checks_use_it(self):
        w = workflow_text()
        self.assertRegex(w, r'(?m)^      engine_tasks:\n(        .*\n)*?        type: choice\n        options:\n          - "1"\n          - "2"\n          - "3"\n        default: "1"')
        self.assertIn("SMOKE_ENGINE_TASKS: ${{ github.event.inputs.engine_tasks || '1' }}", w)
        self.assertIn('TASK_ARGS="$(bash docs/deploy/aws/smoke/smoke.sh task-args)"', w)
        self.assertIn("$SCALE_ARGS $SCALE_META $TASK_ARGS", w)
        description = w.split("      engine_tasks:\n")[1].split("\n")[0]
        self.assertIn("this one runner", description)
        self.assertIn("share the runner's CPU", description)
        self.assertIn("not scale-out", description)
        self.assertIn("no stickiness", description)

    def test_ci_rehearses_two_engines_behind_the_balancer_and_removes_them_before_the_auth_restart(self):
        ci = open(os.path.join(ROOT, ".github", "workflows", "ci.yml")).read()
        self.assertIn("balancer.sh up opensearch-graphdb-dragons-demo dragons-graph dragons-graph-2", ci)
        self.assertIn("--balancer http://localhost:8880/fuse --tasks http://localhost:8888/fuse,http://localhost:8890/fuse", ci)
        start, cleanup = ci.index("two-engine rehearsal"), ci.index("Remove the second engine and the balancer")
        self.assertLess(ci.index("smoke_checks.py --local-opensearch"), start)
        self.assertLess(start, cleanup)
        self.assertLess(cleanup, ci.index("auth_e2e.py"))
        self.assertIn("if: always()", ci[cleanup:cleanup + 200])


if __name__ == "__main__":
    unittest.main()


class ResultsJson(unittest.TestCase):
    """--results-json: the measured numbers of a run, and nothing that identifies it."""
    PATTERNS = [r"\b\d{12}\b", "arn:", "amazonaws", "@", "search-", "yangdb-smoke-"]

    def sc(self):
        sc = HopExpectations().load()
        importlib.reload(sc)   # earlier tests replace engine_http and engine_run on the shared module
        sc.new_results("medium", "m6g.large.search", 50, 250000, "2.19", "2026-12-17")
        return sc

    def fake_run(self, sc):
        """A run whose engine answers, domain name, ARN, account and mail address are all in the texts the checks see."""
        sc.add("check_load", "-", "arn:aws:iam::123456789012:role/x search-abc.us-east-2.es.amazonaws.com a@b.c", False)
        sc.add("count of Dragon", 3, 3, True)
        sc.add("latency probe", "-", "x", None)
        sc.latency_row("count of Dragon", [10, 20, 30, 40])
        sc.results["bulk_load"] = {"seconds": 12.5, "rows_per_second": 20000}
        sc.results["restart_healthy_seconds"] = 14
        sc.rec("concurrency", {"workers": 10, "queries": 50, "right": 50, "queries_per_second": 12.5, "cursors_created": 10}, ctx=True)
        sc.results["probe"]["write_rejected"] = 0
        sc.tally_checks()

    def test_a_fake_run_writes_every_measure_and_no_identifier(self):
        sc = self.sc()
        self.fake_run(sc)
        path = os.path.join(tempfile.mkdtemp(), "results.json")
        self.addCleanup(shutil.rmtree, os.path.dirname(path))
        sc.write_results(path)
        text = open(path).read()
        for pat in self.PATTERNS:
            self.assertIsNone(re.search(pat, text), pat)
        r = json.loads(text)
        self.assertEqual(("medium", "m6g.large.search", 50, 250000, "2.19", "2026-12-17"),
                         tuple(r[k] for k in ("scale", "instance_type", "volume_gb", "bulk_rows", "opensearch_version", "date")))
        self.assertEqual({"p50": 20, "p95": 40, "max": 40, "runs": 4}, r["latency_ms"]["count of Dragon"])
        self.assertEqual(20000, r["bulk_load"]["rows_per_second"])
        self.assertEqual(14, r["restart_healthy_seconds"])
        self.assertEqual({"passed": 1, "failed": 1, "info": 2, "failed_names": ["check_load"],
                          "failure_messages": {"check_load": "domain=-; engine=[removed] [removed] [removed]"}}, r["checks"])
        self.assertEqual([], r["projection"])
        self.assertIsNone(r["concurrency_with_bulk_rows"])

    def test_the_writer_removes_a_string_that_looks_like_an_identifier_even_in_a_failed_check_name(self):
        sc = self.sc()
        sc.add("call to search-abc.us-east-2.es.amazonaws.com for 123456789012 from 10.0.0.1 by a@b.c yangdb-smoke-2-19 arn:x", "-", "-", False)
        sc.tally_checks()
        path = os.path.join(tempfile.mkdtemp(), "r.json")
        self.addCleanup(shutil.rmtree, os.path.dirname(path))
        sc.write_results(path)
        self.assertEqual(["[removed]"], json.load(open(path))["checks"]["failed_names"])

    def test_a_failed_check_keeps_its_error_type_and_no_identifier_in_results_json(self):
        sc = self.sc()
        sc.mask_extra[:] = ["my-endpoint.example", "9876543210"]
        sc.add("count of Horse", "HTTP 500: OutOfMemoryError search-abc.us-east-2.es.amazonaws.com",
               "EngineError: arn:aws:iam::123456789012:role/smoke-role 10.0.0.1 a@b.c yangdb-smoke-2-19 "
               "request 3f2b8c1e-1a2b-4c3d-8e9f-0123456789ab run 9876543210 host my-endpoint.example", False)
        sc.add("long", "-", "x" * 1000, False)
        sc.add("fine", 1, 1, True)
        sc.tally_checks()
        path = os.path.join(tempfile.mkdtemp(), "r.json")
        self.addCleanup(shutil.rmtree, os.path.dirname(path))
        sc.write_results(path)
        text = open(path).read()
        for pat in self.PATTERNS + sc.RESULTS_FORBIDDEN + ["my-endpoint", "9876543210", "smoke-role", "3f2b8c1e"]:
            self.assertIsNone(re.search(pat, text), pat)
        msgs = json.loads(text)["checks"]["failure_messages"]
        self.assertEqual({"count of Horse", "long"}, set(msgs))
        self.assertIn("HTTP 500: OutOfMemoryError", msgs["count of Horse"])
        self.assertIn("EngineError:", msgs["count of Horse"])
        self.assertLessEqual(len(msgs["long"]), 300)

    def test_failure_messages_of_the_probe_phase_are_merged_into_the_checks_file(self):
        sc = self.sc()
        sc.add("first", "-", "HTTP 500", False)
        sc.tally_checks()
        path = os.path.join(tempfile.mkdtemp(), "r.json")
        self.addCleanup(shutil.rmtree, os.path.dirname(path))
        sc.write_results(path)
        sc.new_results(None, None, None, None, "2.19")
        sc.rows.clear()
        sc.add("second", "-", "HTTP 503", False)
        sc.tally_checks()
        sc.write_results(path)
        c = json.load(open(path))["checks"]
        self.assertEqual(["first", "second"], c["failed_names"])
        self.assertEqual({"first": "domain=-; engine=HTTP 500", "second": "domain=-; engine=HTTP 503"}, c["failure_messages"])

    def test_nothing_measured_is_null_or_empty_not_zero(self):
        sc = self.sc()
        r = sc.results
        self.assertIsNone(r["restart_healthy_seconds"])
        self.assertEqual({"seconds": None, "rows_per_second": None, "requests": None, "request_rows": None, "requests_answered": None,
                          "rows_stored": None, "failed_rows": None, "error": None}, r["bulk_load"])
        self.assertEqual({"write_rejected": None, "search_rejected": None, "projection_index_bytes": None}, r["probe"])
        self.assertIsNone(r["storage"])
        self.assertEqual({}, r["latency_ms"])
        sc.new_results()
        self.assertIsNone(sc.results["scale"])
        self.assertIsNone(sc.results["bulk_rows"])

    def test_the_date_is_a_utc_day_and_nothing_else(self):
        sc = self.sc()
        sc.new_results()
        self.assertRegex(sc.results["date"], r"^\d{4}-\d{2}-\d{2}$")

    def test_projection_numbers_are_recorded_per_target_and_stay_null_when_the_step_fails(self):
        sc = self.sc()
        calls = []

        def http(m, u, b=None, t=0):
            calls.append(u)
            raise urllib.error.HTTPError(u, 500, "boom", {}, None)
        sc.engine_http = http
        sc.check_projection_scale("f", ProductionChecks.FakeDomain(), 20000, [1000], page_size=10)
        e = sc.results["projection"][0]
        self.assertEqual(1000, e["target_rows"])
        self.assertTrue(all(v is None for k, v in e.items() if k != "target_rows"), e)

    def test_projection_numbers_of_a_good_run(self):
        sc = self.sc()
        BulkAndMinimalRole("_projection_fake")._projection_fake(sc, 40)
        sc.check_projection_scale("f", ProductionChecks.FakeDomain(counts={"projection_dragons": 40}), 20000, [1000], page_size=10)
        e = sc.results["projection"][0]
        self.assertEqual((40, 4), (e["saved_rows"], e["read_back_pages"]))
        for k in ("normal_run_ms", "write_ms", "read_back_ms", "aggregate_p50_ms", "rerun_first_page_p50_ms", "read_first_page_p50_ms"):
            self.assertIsInstance(e[k], int, k)

    def test_reads_after_the_bulk_load_go_to_their_own_sections(self):
        sc = self.sc()
        sc.engine_run = lambda *a, **k: ({}, 0, {})
        self.addCleanup(setattr, sc, "engine_run_paged", sc.engine_run_paged)
        sc.engine_run_paged = lambda *a, **k: ({"Horse": 3}, 1)
        sc.check_latency = lambda f, d: sc.latency_row("count of Dragon", [5, 6])
        sc.check_concurrency = lambda f, d: None
        sc.check_budgets = lambda f, d: None
        sc.check_scale_reads("f", ProductionChecks.FakeDomain(), runs=2)
        self.assertIn("count of Dragon", sc.results["latency_ms_with_bulk_rows"])
        self.assertIn("count of Horse (bulk rows, pages of 10000)", sc.results["latency_ms_with_bulk_rows"])
        self.assertEqual({}, sc.results["latency_ms"])
        self.assertEqual("", sc.results_ctx)

    def test_the_probe_phase_adds_to_the_file_and_keeps_the_checks_numbers(self):
        sc = self.sc()
        self.fake_run(sc)
        path = os.path.join(tempfile.mkdtemp(), "results.json")
        self.addCleanup(shutil.rmtree, os.path.dirname(path))
        sc.write_results(path)
        sc.rows.clear()
        sc.new_results(None, None, None, None, "2.19")
        sc.results["probe"]["write_rejected"] = 3
        sc.add("probe check", "-", "-", True)
        sc.tally_checks()
        sc.write_results(path)
        r = json.load(open(path))
        self.assertEqual(3, r["probe"]["write_rejected"])
        self.assertEqual(20000, r["bulk_load"]["rows_per_second"])
        self.assertEqual("medium", r["scale"])
        self.assertEqual(2, r["checks"]["passed"])
        self.assertEqual(["check_load"], r["checks"]["failed_names"])

    def test_main_writes_the_file_only_when_asked_and_after_a_failed_run(self):
        sc = HopExpectations().load()
        importlib.reload(sc)
        names = ("check_load", "check_counts", "check_hops", "check_fuse_system", "check_index_settings", "check_latency",
                 "check_concurrency", "check_projection_and_delete", "write_summary")
        orig = {n: getattr(sc, n) for n in names}
        for n in names:
            setattr(sc, n, lambda *a, **k: None)
        sc.check_load = lambda *a, **k: sc.add("load", "-", "-", False)
        out = os.path.join(tempfile.mkdtemp(), "results.json")
        self.addCleanup(shutil.rmtree, os.path.dirname(out))
        try:
            base = ["--local-opensearch", "http://127.0.0.1:1"]
            self.assertEqual(1, sc.main(base))
            self.assertFalse(os.path.exists(out))
            sc.rows.clear()
            self.assertEqual(1, sc.main(base + ["--results-json", out, "--scale", "small", "--instance-type", "t3.small.search", "--volume-gb", "10"]))
        finally:
            for n, f in orig.items():
                setattr(sc, n, f)
        r = json.load(open(out))
        self.assertEqual(("small", "t3.small.search", 10, 1), (r["scale"], r["instance_type"], r["volume_gb"], r["checks"]["failed"]))
        self.assertEqual(["load"], r["checks"]["failed_names"])

    def test_the_workflow_uploads_the_file_for_14_days_and_never_prints_it(self):
        w = workflow_text()
        self.assertRegex(w, r"name: aws-smoke-results\n          path: results.json\n          retention-days: 14")
        code = "\n".join(l for l in w.splitlines() if not l.lstrip().startswith("#"))
        self.assertIsNone(re.search(r"\b(cat|echo|jq|head|tail|print)\b[^\n]*results\.json", code), "results.json is printed")
        self.assertEqual(3, code.count("--results-json results.json"))  # the checks step, the probe step and the standing domain's end cleanup


class MultiNodeDomain(unittest.TestCase):
    """data_nodes, zone_aware, dedicated_masters: the create arguments, the offline refusals and the multi-node rows."""

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.log = os.path.join(self.tmp, "calls.log")
        fake = os.path.join(self.tmp, "aws")
        with open(fake, "w") as f:
            f.write(f"""#!/usr/bin/env bash
echo "$*" >> "{self.log}"
case "$*" in
  *list-domain-names*) ;;
  *DomainStatus.Processing*) echo False ;;
  *DomainStatus.Endpoint*) echo search-x.us-east-2.es.amazonaws.com ;;
  *"sts get-caller-identity"*) echo 123456789012 ;;
  *create-domain*) echo yangdb-smoke-2-19 ;;
esac
""")
        os.chmod(fake, 0o755)
        self.env = {k: v for k, v in os.environ.items() if not k.startswith("SMOKE_")}
        self.env.update(PATH=self.tmp + os.pathsep + os.environ["PATH"], AWS_REGION="us-east-2",
                        DEPLOYER_ROLE_ARN="arn:aws:iam::123456789012:role/deployer")

    def tearDown(self):
        shutil.rmtree(self.tmp)

    def sh(self, sub, **env):
        return subprocess.run(["bash", SMOKE_SH, sub], env=dict(self.env, **env), capture_output=True, text=True)

    def cluster_config(self, **env):
        r = self.sh("create", **env)
        self.assertEqual(0, r.returncode, r.stderr)
        with open(self.log) as f:
            call = [l for l in f.read().splitlines() if l.startswith("opensearch create-domain")][0]
        return re.search(r"--cluster-config (\S+) --ebs-options", call).group(1)

    def test_defaults_reproduce_the_one_node_create_call_exactly(self):
        want = "InstanceType=t3.small.search,InstanceCount=1,DedicatedMasterEnabled=false,ZoneAwarenessEnabled=false"
        self.assertEqual(want, self.cluster_config())
        os.remove(self.log)
        self.assertEqual(want, self.cluster_config(SMOKE_DATA_NODES="1", SMOKE_ZONE_AWARE="false", SMOKE_DEDICATED_MASTERS="false"))
        os.remove(self.log)
        self.assertEqual(want, self.cluster_config(SMOKE_DATA_NODES="", SMOKE_ZONE_AWARE="", SMOKE_DEDICATED_MASTERS=""))
        self.assertEqual("", self.sh("cluster-args").stdout.strip())

    def test_two_nodes_zone_aware_use_two_zones(self):
        env = dict(SMOKE_SCALE="medium", SMOKE_DATA_NODES="2", SMOKE_ZONE_AWARE="true")
        self.assertEqual("InstanceType=m6g.large.search,InstanceCount=2,DedicatedMasterEnabled=false,ZoneAwarenessEnabled=true,"
                         "ZoneAwarenessConfig={AvailabilityZoneCount=2}", self.cluster_config(**env))
        self.assertEqual("--data-nodes 2 --zone-aware", self.sh("cluster-args", **env).stdout.strip())

    def test_three_nodes_with_masters(self):
        env = dict(SMOKE_SCALE="large", SMOKE_DATA_NODES="3", SMOKE_DEDICATED_MASTERS="true")
        self.assertEqual("InstanceType=m6g.large.search,InstanceCount=3,DedicatedMasterEnabled=true,DedicatedMasterType=m6g.large.search,"
                         "DedicatedMasterCount=3,ZoneAwarenessEnabled=false", self.cluster_config(**env))
        self.assertEqual("--data-nodes 3 --dedicated-masters", self.sh("cluster-args", **env).stdout.strip())

    def test_three_nodes_zone_aware_use_three_zones(self):
        c = self.cluster_config(SMOKE_SCALE="medium", SMOKE_DATA_NODES="3", SMOKE_ZONE_AWARE="true")
        self.assertIn("ZoneAwarenessConfig={AvailabilityZoneCount=3}", c)

    def test_invalid_combinations_are_refused_before_any_aws_call(self):
        cases = [(dict(SMOKE_ZONE_AWARE="true"), "zone_aware needs data_nodes"),
                 (dict(SMOKE_SCALE="medium", SMOKE_ZONE_AWARE="true"), "zone_aware needs data_nodes"),
                 (dict(SMOKE_DATA_NODES="2"), "scale medium or large"),
                 (dict(SMOKE_DATA_NODES="3", SMOKE_ZONE_AWARE="true"), "scale medium or large"),
                 (dict(SMOKE_DEDICATED_MASTERS="true"), "scale medium or large"),
                 (dict(SMOKE_DATA_NODES="4", SMOKE_SCALE="medium"), "must be 1, 2 or 3"),
                 (dict(SMOKE_ZONE_AWARE="maybe"), "must be true or false"),
                 (dict(SMOKE_SCALE="medium", SMOKE_DEDICATED_MASTERS="yes"), "must be true or false")]
        for env, text in cases:
            for sub in ("preflight", "create"):
                if os.path.exists(self.log):
                    os.remove(self.log)
                r = self.sh(sub, **env)
                self.assertEqual(2, r.returncode, (env, sub, r.stderr))
                self.assertIn(text, r.stderr, env)
                self.assertFalse(os.path.exists(self.log), f"no aws call: {env} {sub}")

    def test_valid_combinations_pass_the_preflight(self):
        for env in ({}, dict(SMOKE_SCALE="medium", SMOKE_DATA_NODES="2", SMOKE_ZONE_AWARE="true"),
                    dict(SMOKE_SCALE="large", SMOKE_DATA_NODES="3", SMOKE_ZONE_AWARE="true", SMOKE_DEDICATED_MASTERS="true"),
                    dict(SMOKE_SCALE="medium", SMOKE_DEDICATED_MASTERS="true")):
            self.assertEqual(0, self.sh("preflight", **env).returncode, env)

    def test_workflow_passes_the_inputs_checks_first_and_keeps_the_defaults(self):
        w = workflow_text()
        for name in ("data_nodes", "zone_aware", "dedicated_masters"):
            self.assertIn(f"      {name}:\n", w)
        self.assertIn("SMOKE_DATA_NODES: ${{ github.event.inputs.data_nodes || '1' }}", w)
        self.assertIn("SMOKE_ZONE_AWARE: ${{ github.event.inputs.zone_aware || 'false' }}", w)
        self.assertIn("SMOKE_DEDICATED_MASTERS: ${{ github.event.inputs.dedicated_masters || 'false' }}", w)
        self.assertRegex(w, r'(?s)data_nodes:.*?default: "1"')
        self.assertLess(w.index("smoke.sh preflight"), w.index("Build the distribution"))
        self.assertLess(w.index("smoke.sh preflight"), w.index("smoke.sh create"))
        self.assertRegex(re.split(r"(?m)^      - ", w)[-1], DELETE_ALWAYS)  # the delete step stays last and always

    # ---- the rows

    def sc(self):
        sc = HopExpectations().load()
        importlib.reload(sc)
        sc.new_results("medium", "m6g.large.search", 50, None, "2.19", "2026-12-18")
        return sc

    def domain(self, nodes=2, health="green", shards=None, zones=True, scratch="green", attrs=True):
        shards = shards if shards is not None else [
            {"index": "dragon", "shard": "0", "prirep": "p", "state": "STARTED", "node": "node-a"},
            {"index": "dragon", "shard": "0", "prirep": "r", "state": "STARTED", "node": "node-b"},
            {"index": "memberof", "shard": "0", "prirep": "p", "state": "STARTED", "node": "node-b"},
            {"index": "memberof", "shard": "0", "prirep": "r", "state": "STARTED", "node": "node-a"},
            {"index": ".kibana", "shard": "0", "prirep": "p", "state": "STARTED", "node": "node-a"}]
        seen = []

        def handler(m, p, b):
            seen.append((m, p))
            if p == "/_cluster/health":
                return 200, json.dumps({"status": health, "number_of_data_nodes": nodes})
            if p.startswith("/_cluster/health/smoke_scratch"):
                return 200, json.dumps({"status": scratch, "timed_out": scratch != "green"})
            if p.startswith("/_cat/shards"):
                return 200, json.dumps(shards)
            if p.startswith("/_cat/nodeattrs"):
                if not attrs:
                    return 200, "[]"
                return 200, json.dumps([{"node": "node-a", "attr": "zone", "value": "z1"}, {"node": "node-b", "attr": "zone", "value": "z2" if zones else "z1"}])
            if m == "GET" and "_settings" in p:
                return 200, json.dumps({"dragon": {"settings": {"index.number_of_replicas": "1"}}, "memberof": {"settings": {"index.number_of_replicas": "1"}}})
            return 200, "{}"
        d = ProductionChecks.FakeDomain(handler)
        d.seen = seen
        return d

    def test_a_good_two_node_domain_passes_every_row_and_records_numbers_only(self):
        sc = self.sc()
        d = self.domain()
        sc.check_multi_node(d, 2, zone_aware=True)
        self.assertEqual([], [r for r in sc.rows if r[3] == "FAIL"], sc.rows)
        self.assertEqual({"data_nodes": 2, "zone_aware": True, "dedicated_masters": False, "status": "green", "shards_per_node": [2, 2]}, sc.results["cluster"])
        self.assertIn(("DELETE", "/smoke_scratch_replicas"), d.calls[2:])
        put = [c for c in d.calls if c[0] == "PUT"]
        self.assertEqual(1, len(put))

    def test_the_scratch_index_has_n_minus_one_replicas_capped_and_is_always_deleted(self):
        sc = self.sc()
        bodies = []
        d = self.domain(nodes=3)
        inner = d.handler
        d.handler = lambda m, p, b: (bodies.append(b) if m == "PUT" else None) or inner(m, p, b)
        sc.check_multi_node(d, 3)
        self.assertEqual(2, bodies[0]["settings"]["index"]["number_of_replicas"])
        sc.rows.clear()
        d2 = self.domain(nodes=2, scratch="yellow")
        sc.check_multi_node(d2, 2)
        self.assertIn(("DELETE", "/smoke_scratch_replicas"), d2.calls[3:])
        self.assertIn("FAIL", [r[3] for r in sc.rows if "scratch" in r[0]])

    def test_wrong_node_count_or_yellow_health_fails(self):
        sc = self.sc()
        sc.check_multi_node(self.domain(nodes=1), 2)
        self.assertEqual("FAIL", sc.rows[0][3])
        sc.rows.clear()
        sc.check_multi_node(self.domain(nodes=2, health="yellow"), 2)
        self.assertEqual("FAIL", sc.rows[0][3])
        self.assertEqual("yellow", sc.results["cluster"]["status"])

    def test_the_shard_listing_asks_only_for_the_engine_indices_and_a_refusal_names_what_was_asked(self):
        sc = self.sc()
        d = self.domain()
        sc.check_multi_node(d, 2)
        asked = [p.split("?")[0] for m, p in d.seen if p.startswith("/_cat/shards")]
        self.assertEqual(["/_cat/shards/" + ",".join(sc.ENGINE_INDICES)], asked)
        sc.rows.clear()
        refused = self.domain()
        inner = refused.handler
        refused.handler = lambda m, p, b: (403, "no permissions") if p.startswith("/_cat/shards") else inner(m, p, b)
        sc.check_multi_node(refused, 2)
        row = [r for r in sc.rows if r[0] == "shards per node"][0]
        self.assertEqual("FAIL", row[3])
        self.assertIn("HTTP 403 for GET /_cat/shards/dragon,", row[2])

    def test_a_node_without_shards_fails_the_spread_row(self):
        sc = self.sc()
        only_a = [{"index": "dragon", "shard": "0", "prirep": "p", "state": "STARTED", "node": "node-a"}]
        sc.check_multi_node(self.domain(shards=only_a), 2)
        spread = [r for r in sc.rows if r[0].startswith("shards per node")][0]
        self.assertEqual("FAIL", spread[3])
        self.assertEqual([1], sc.results["cluster"]["shards_per_node"])

    def test_zone_row_fails_when_a_primary_and_its_replica_share_a_zone_and_is_info_when_unknown(self):
        sc = self.sc()
        sc.check_multi_node(self.domain(zones=False), 2, zone_aware=True)
        self.assertEqual("FAIL", [r for r in sc.rows if "zones" in r[0]][0][3])
        sc.rows.clear()
        sc.check_multi_node(self.domain(attrs=False), 2, zone_aware=True)
        row = [r for r in sc.rows if "zones" in r[0]][0]
        self.assertEqual("info", row[3])
        self.assertIn("not checked", row[2])

    def test_no_zone_row_without_zone_aware(self):
        sc = self.sc()
        sc.check_multi_node(self.domain(), 2)
        self.assertEqual([], [r for r in sc.rows if "zones" in r[0]])

    def test_the_written_results_hold_no_node_name_or_address(self):
        sc = self.sc()
        sc.check_multi_node(self.domain(), 2, zone_aware=True)
        sc.tally_checks()
        path = os.path.join(self.tmp, "results.json")
        sc.write_results(path)
        text = open(path).read()
        for bad in ("node-a", "node-b", "z1", "z2"):
            self.assertNotIn(bad, text)
        for pat in ResultsJson.PATTERNS:
            self.assertIsNone(re.search(pat, text), pat)
        self.assertEqual([2, 2], json.loads(text)["cluster"]["shards_per_node"])

    def test_one_node_run_has_a_null_cluster_and_the_probe_phase_fills_the_checks_file(self):
        sc = self.sc()
        self.assertIsNone(sc.results["cluster"])
        path = os.path.join(self.tmp, "results.json")
        sc.results["cluster"] = {"data_nodes": 2, "zone_aware": False, "dedicated_masters": False, "status": None, "shards_per_node": None}
        sc.tally_checks()
        sc.write_results(path)
        self.assertIsNone(json.load(open(path))["cluster"]["status"])
        sc.rows.clear()
        sc.new_results(None, None, None, None, "2.19")
        sc.check_multi_node(self.domain(), 2)
        sc.tally_checks()
        sc.write_results(path)
        r = json.load(open(path))
        self.assertEqual(("green", [2, 2], "medium"), (r["cluster"]["status"], r["cluster"]["shards_per_node"], r["scale"]))

    def test_main_probe_phase_runs_the_rows_only_with_data_nodes_and_rejects_zone_aware_on_one_node(self):
        sc = HopExpectations().load()
        importlib.reload(sc)
        ran = []
        orig = (sc.probe_service, sc.check_multi_node, sc.write_summary)
        sc.probe_service = lambda d: None
        sc.measure_storage = lambda d: None
        sc.check_multi_node = lambda d, n, z=False, m=False: ran.append((n, z, m))
        sc.write_summary = lambda *a, **k: None
        try:
            base = ["--phase", "probe", "--local-opensearch", "http://127.0.0.1:1"]
            self.assertEqual(0, sc.main(base))
            self.assertEqual([], ran)
            self.assertEqual(0, sc.main(base + ["--data-nodes", "3", "--zone-aware", "--dedicated-masters"]))
            self.assertEqual([(3, True, True)], ran)
            with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                sc.main(base + ["--zone-aware"])
        finally:
            sc.probe_service, sc.check_multi_node, sc.write_summary = orig


class BulkLoadEngineBudget(unittest.TestCase):
    """A paged scan of the bulk rows adds its nodes up per cursor, so a bulk load raises maxNodes and timeoutMs for the run
    and results.json says so; scale off keeps the image's caps."""

    def sh(self, *args, **env):
        e = {k: v for k, v in os.environ.items() if not k.startswith(("SMOKE_", "GITHUB_", "ENGINE_"))}
        e.update(AWS_REGION="us-east-2", **env)
        return subprocess.run(["bash", SMOKE_SH, *args], env=e, capture_output=True, text=True)

    def extra_conf(self, command, **env):
        """The extra engine config the command mounts into its container (a fake docker copies the mounted file)."""
        tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, tmp)
        creds_json = '{"AccessKeyId": "AKFAKE", "SecretAccessKey": "SKFAKE", "SessionToken": "TKFAKE", "Expiration": "2030-01-01T00:00:00Z"}'
        for name, body in (("aws", f'case "$*" in *DomainStatus.Endpoint*) echo search-x.us-east-2.es.amazonaws.com ;; *assume-role*) echo \'{creds_json}\' ;; esac'),
                           ("docker", f'for a in "$@"; do case "$a" in *:/tmp/smoke-extra.conf:ro) cp "${{a%%:*}}" "{tmp}/extra.conf" ;; esac; done'),
                           ("curl", "exit 0")):
            with open(os.path.join(tmp, name), "w") as f:
                f.write("#!/usr/bin/env bash\n" + body + "\n")
            os.chmod(os.path.join(tmp, name), 0o755)
        creds = dict(PATH=tmp + os.pathsep + os.environ["PATH"], SMOKE_ENGINE_CREDS_DIR=os.path.join(tmp, "creds"), SMOKE_CREDS_DIR=os.path.join(tmp, "renew"))
        self.assertEqual(0, self.sh("assume", **creds).returncode)
        r = self.sh(command, **creds, **env)
        self.assertEqual(0, r.returncode, r.stderr)
        return open(os.path.join(tmp, "extra.conf")).read()

    def test_a_bulk_load_raises_the_caps_in_both_engine_configs(self):
        big = dict(SMOKE_SCALE="large", SMOKE_BULK_ROWS="10000500")
        for command in ("engine", "refresh"):
            conf = self.extra_conf(command, **big)
            self.assertIn("fuse.traversal.budget.maxNodes = 20001000\n", conf, command)
            self.assertIn("fuse.traversal.budget.timeoutMs = 3400170\n", conf, command)
            self.assertIn("\nopensearch.default_search_size = 20001000\n", conf, command)
            self.assertNotIn("fuse.traversal.budget.opensearch", conf, command)
            self.assertNotIn("max_search_size", conf, command)

    def test_the_caps_never_go_below_the_images_and_scale_off_sets_none(self):
        conf = self.extra_conf("engine", SMOKE_SCALE="medium")
        self.assertIn("fuse.traversal.budget.maxNodes = 5000000\n", conf)
        self.assertIn("fuse.traversal.budget.timeoutMs = 600000\n", conf)
        self.assertIn("\nopensearch.default_search_size = 10000000\n", conf)
        self.assertNotIn("default_search_size", self.extra_conf("engine"))
        self.assertNotIn("fuse.traversal.budget", self.extra_conf("engine"))
        self.assertNotIn("fuse.traversal.budget", self.extra_conf("refresh"))
        self.assertEqual("", self.sh("image-args").stdout.strip())

    def test_the_caps_hold_the_aggregation_benchmarks_own_rows_and_a_run_without_it_is_unchanged(self):
        load = dict(SMOKE_SCALE="large", SMOKE_BULK_ROWS="1000000")
        plain = "--engine-budget maxNodes=5000000,timeoutMs=600000,opensearch.default_search_size=10000000"
        self.assertEqual(plain, self.sh("image-args", **load).stdout.strip())
        self.assertEqual(plain, self.sh("image-args", SMOKE_AGG_ROWS="10000000", **load).stdout.strip(), "agg_rows without agg_bench loads nothing")
        self.assertEqual("--engine-budget maxNodes=40000000,timeoutMs=3740000,opensearch.default_search_size=22000000,maxFrontier=20000000,maxEdgesPerNode=10000000",
                         self.sh("image-args", SMOKE_AGG_BENCH="true", SMOKE_AGG_ROWS="10000000", **load).stdout.strip())
        self.assertIn("maxFrontier=2000000,maxEdgesPerNode=1000000", self.sh("image-args", SMOKE_AGG_BENCH="true", **load).stdout, "no agg_rows: the load's rows")
        self.assertEqual("--engine-budget maxNodes=202000000,timeoutMs=34340000,opensearch.default_search_size=202000000",
                         self.sh("image-args", SMOKE_AGG_BENCH="true", SMOKE_AGG_ROWS="100000000", **load).stdout.strip(), "no edges above 10,000,000 rows, so no hop caps")
        conf = self.extra_conf("engine", SMOKE_AGG_BENCH="true", SMOKE_AGG_ROWS="10000000", **load)
        for line in ("fuse.traversal.budget.maxNodes = 40000000\n", "fuse.traversal.budget.maxFrontier = 20000000\n", "fuse.traversal.budget.maxEdgesPerNode = 10000000\n"):
            self.assertIn(line, conf)

    def test_image_args_name_the_caps_and_results_json_records_them(self):
        args = self.sh("image-args", SMOKE_SCALE="large", SMOKE_BULK_ROWS="10000500").stdout.strip()
        self.assertEqual("--engine-budget maxNodes=20001000,timeoutMs=3400170,opensearch.default_search_size=20001000", args)
        sc = HopExpectations().load()
        importlib.reload(sc)
        budget = {"maxNodes": 20001000, "timeoutMs": 3400170, "opensearch.default_search_size": 20001000}
        sc.new_results("large", "m6g.large.search", 100, None, "2.19", "2026-12-18", engine_budget=budget)
        path = os.path.join(tempfile.mkdtemp(), "results.json")
        self.addCleanup(shutil.rmtree, os.path.dirname(path))
        sc.write_results(path)
        with open(path) as f:
            self.assertEqual(budget, json.load(f)["engine_budget"])
        sc.new_results("off", "t3.small.search", 10, None, "2.19", "2026-12-18")
        self.assertIsNone(sc.results["engine_budget"])

    # smoke.sh: default_search_size never passes the engine's 32-bit limit, and index_shards reaches the engine's config
    def test_the_scan_cap_is_twice_the_rows_up_to_the_largest_32_bit_value_and_never_more(self):
        for rows, want in (("1073741823", "2147483646"), ("1073741824", "2147483647"), ("1400000000", "2147483647"), ("100000000", "200000000")):
            conf = self.extra_conf("engine", SMOKE_SCALE="large", SMOKE_BULK_ROWS=rows)
            self.assertIn(f"\nopensearch.default_search_size = {want}\n", conf, rows)
            self.assertIn(f"fuse.traversal.budget.maxNodes = {min(2 * int(rows), 2147483647)}\n", conf, rows)
            self.assertNotRegex(conf, r"= -\d", rows)

    def test_the_sweep_sizes_the_caps_to_all_four_loads(self):
        env = dict(SMOKE_PROJECTION_RUN="true", SMOKE_USE_EXISTING_DOMAIN="true", SMOKE_EXISTING_DOMAIN="abc", SMOKE_PROJECTION_ROWS="10000000")
        one = self.sh("image-args", **env).stdout
        sweep = self.sh("image-args", SMOKE_LOAD_SWEEP="true", **env).stdout
        self.assertIn("opensearch.default_search_size=20000000", one)
        self.assertIn("opensearch.default_search_size=80000000", sweep)

    def test_the_shard_setting_is_written_only_when_asked_for_and_in_both_configs(self):
        for command in ("engine", "refresh"):
            self.assertNotIn("index.shards", self.extra_conf(command, SMOKE_SCALE="large"), command)
            self.assertNotIn("index.shards", self.extra_conf(command, SMOKE_SCALE="large", SMOKE_INDEX_SHARDS=""), command)
            self.assertIn("\nopensearch.index.shards = 6\n", self.extra_conf(command, SMOKE_SCALE="large", SMOKE_INDEX_SHARDS="6"), command)
        self.assertIn("\nopensearch.index.shards = 24\n", self.extra_conf("engine", SMOKE_INDEX_SHARDS="24"))

    def test_streams_shards_and_sweep_reach_the_check_arguments_and_nothing_else_changes(self):
        env = dict(SMOKE_PROJECTION_RUN="true", SMOKE_USE_EXISTING_DOMAIN="true", SMOKE_EXISTING_DOMAIN="abc", SMOKE_PROJECTION_ROWS="1000000")
        base = "--phase projection --bulk-rows 1000000 --bulk-request-rows 250000 --projection-sizes 100000,1000000"
        self.assertEqual(base + "\n", self.sh("projection-args", **env).stdout)
        self.assertEqual(base + " --load-streams 8 --index-shards 6\n", self.sh("projection-args", SMOKE_LOAD_STREAMS="8", SMOKE_INDEX_SHARDS="6", **env).stdout)
        self.assertEqual(base + " --index-shards 6 --load-sweep\n", self.sh("projection-args", SMOKE_LOAD_SWEEP="true", SMOKE_INDEX_SHARDS="6", **env).stdout)
        for bad in ({"SMOKE_LOAD_STREAMS": "9"}, {"SMOKE_INDEX_SHARDS": "25"}, {"SMOKE_LOAD_SWEEP": "true", "SMOKE_LOAD_STREAMS": "2"}):
            r = self.sh("projection-args", **bad, **env)
            self.assertEqual(2, r.returncode, bad)


PROJECTION_WORKFLOW = os.path.join(ROOT, ".github", "workflows", "aws-projection-smoke.yml")
EC2_WORKFLOW = os.path.join(ROOT, ".github", "workflows", "aws-engine-ec2-smoke.yml")


class EngineOnEc2(unittest.TestCase):
    """The engine-on-EC2 smoke: ec2.sh against a fake `aws` that keeps one instance's state and runs each SSM command in a local folder
    standing in for the instance, and the shape of its workflow."""

    INSTANCE = "i-0123456789abcdef0"
    ENDPOINT = "search-private-name.us-east-2.es.amazonaws.com"
    PRIVATE = ("i-0123456789abcdef0", "subnet-0aaa1111", "sg-0bbb2222", "example-profile", "123456789012", "private-name")
    AWS = r"""#!/usr/bin/env python3
import json, os, subprocess, sys
fake, a = os.environ["FAKE"], sys.argv[1:]
def path(n): return os.path.join(fake, n)
def read(n): return open(path(n)).read() if os.path.exists(path(n)) else ""
def write(n, text): open(path(n), "w").write(text)
def arg(name): return a[a.index(name) + 1]
with open(path("aws.log"), "a") as f: f.write(" ".join(a) + "\n")
call = " ".join(a[:2])
if call in read("refuse").splitlines():
    sys.exit("An error occurred (UnauthorizedOperation) when calling the " + a[1].title().replace("-", "") + " operation: User arn:aws:sts::123456789012:assumed-role/private-name/x may not touch i-0123456789abcdef0")
if call == "configure export-credentials": print("export AWS_ACCESS_KEY_ID=NEWKEY")
elif call == "ec2 describe-instances":
    print("" if read("instance") in ("", "terminated") else "i-0123456789abcdef0")
elif call == "ssm get-parameter": print("ami-0ccc3333")
elif call == "ec2 run-instances": write("instance", "running"); print("i-0123456789abcdef0")
elif call == "ec2 terminate-instances":
    if not read("stuck"): write("instance", "terminated")
    print("shutting-down")
elif call == "ssm describe-instance-information": print("Online")
elif call == "ssm send-command":
    text = json.loads(arg("--parameters"))["commands"][0].replace("/opt/yangdb-smoke", path("work")).replace("/run/systemd/shutdown/scheduled", path("timer"))
    r = subprocess.run(["bash", "-c", text], capture_output=True, text=True)
    write("out", r.stdout[:24000]); write("err", r.stderr); write("status", "Success" if r.returncode == 0 else "Failed"); print("command-1")
elif call == "ssm get-command-invocation": print(read({"Status": "status", "StandardOutputContent": "out", "StandardErrorContent": "err"}[arg("--query")]))
else: sys.exit("unexpected call " + call)
"""

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp)
        self.work = os.path.join(self.tmp, "work")
        os.makedirs(os.path.join(self.work, "repo", "docs", "deploy", "aws"))
        shutil.copytree(SMOKE, os.path.join(self.work, "repo", "docs", "deploy", "aws", "smoke"))
        log = f'echo "$(basename "$0") $*" >> "{self.tmp}/instance.log"'
        for name, body in (("aws", self.AWS), ("shutdown", log), ("systemd-run", log), ("curl", log), ("tar", "cat > /dev/null; " + log),
                           ("systemctl", f'cat "{self.tmp}/unit"'), ("docker", "echo engine log line; echo calling https://" + self.ENDPOINT)):
            self.put(name, body if body.startswith("#!") else "#!/usr/bin/env bash\n" + body + "\n")
            os.chmod(os.path.join(self.tmp, name), 0o755)
        self.put("timer", "")
        self.put("unit", "active\n")
        base = {k: v for k, v in os.environ.items() if not k.startswith(("SMOKE_", "GITHUB_", "AWS_", "ACTIONS_", "ENGINE_"))}
        self.env = dict(base, PATH=self.tmp + os.pathsep + os.environ["PATH"], FAKE=self.tmp, AWS_REGION="us-east-2", OPENSEARCH_VERSION="2.19",
                        DEPLOYER_ROLE_ARN="arn:aws:iam::123456789012:role/private-name", SMOKE_PROJECTION_RUN="true", SMOKE_USE_EXISTING_DOMAIN="true",
                        SMOKE_EXISTING_DOMAIN="abc", SMOKE_PROJECTION_ROWS="100000000", SMOKE_PROJECTION_SIZES="100000,10000000", SMOKE_ENGINE_HEAP="8g",
                        SMOKE_ENGINE_IMAGE="ghcr.io/yang-db/yang.db:0.20.0", SMOKE_DATA_NODES="3", SMOKE_EC2_INSTANCE_TYPE="m7g.2xlarge",
                        SMOKE_EC2_PROFILE="example-profile", SMOKE_EC2_SUBNET="subnet-0aaa1111", SMOKE_EC2_SG="sg-0bbb2222", SMOKE_EC2_POLL_SECONDS="0",
                        SMOKE_ENDPOINT=self.ENDPOINT, SMOKE_INSTANCE_TYPE="r8g.large.search", SMOKE_VOLUME_GB="100", GITHUB_RUN_ID="4242", GITHUB_SHA="a" * 40,
                        **{k: os.path.join(self.tmp, k) for k in ("GITHUB_ENV", "GITHUB_OUTPUT", "GITHUB_STEP_SUMMARY")})

    def put(self, name, text):
        with open(os.path.join(self.tmp, name), "w") as f:
            f.write(text)

    def get(self, name):
        p = os.path.join(self.tmp, name)
        if not os.path.exists(p):
            return ""
        with open(p) as f:
            return f.read()

    def ec2(self, *args, script=None, **env):
        r = subprocess.run(["bash", script or os.path.join(SMOKE, "ec2.sh"), *args], env=dict(self.env, **env), capture_output=True, text=True, cwd=self.tmp)
        shown = "\n".join(l for l in (r.stdout + r.stderr).splitlines() if not l.startswith("::add-mask::"))
        for word in self.PRIVATE:
            self.assertNotIn(word, shown, args)   # whatever happened, no identifier in the log
        return r

    def short_wait(self):
        """ec2.sh with a wait of 0 minutes, next to the files it sources."""
        d = os.path.join(self.tmp, "short")
        shutil.copytree(SMOKE, d)
        with open(os.path.join(d, "ec2.sh")) as f:
            text = f.read()
        self.assertEqual(1, text.count("\nWAIT_MINUTES=315\n"))
        with open(os.path.join(d, "ec2.sh"), "w") as f:
            f.write(text.replace("\nWAIT_MINUTES=315\n", "\nWAIT_MINUTES=0\n"))
        return os.path.join(d, "ec2.sh")

    def test_preflight_accepts_the_defaults_and_refuses_each_bad_setting_before_any_aws_call(self):
        self.assertEqual(0, self.ec2("preflight").returncode)
        for key, bad, said in (("SMOKE_EC2_INSTANCE_TYPE", "m5.large", "instance_type"), ("SMOKE_EC2_INSTANCE_TYPE", "m7g.2xlarge m7g.xlarge;x", "instance_type"),
                               ("SMOKE_EC2_INSTANCE_TYPE", "", "instance_type"), ("SMOKE_ENGINE_IMAGE", "", "engine_image"),
                               ("SMOKE_ENGINE_IMAGE", "ghcr.io/yang-db/yang.db:latest", "engine_image"), ("SMOKE_ENGINE_HEAP", "8g; id", "SMOKE_ENGINE_HEAP"),
                               ("SMOKE_PROJECTION_SIZES", "100000001", "projection_sizes"), ("SMOKE_PROJECTION_SIZES", "$(id)", "projection_sizes"),
                               ("SMOKE_PROJECTION_ROWS", "10", "SMOKE_PROJECTION_ROWS"), ("SMOKE_DATA_NODES", "4", "SMOKE_DATA_NODES"),
                               ("SMOKE_USE_EXISTING_DOMAIN", "false", "standing domain only"), ("SMOKE_EC2_PROFILE", "", "AWS_SMOKE_EC2_PROFILE"),
                               ("SMOKE_EC2_PROFILE", "arn:aws:iam::123456789012:instance-profile/private-name", "AWS_SMOKE_EC2_PROFILE"),
                               ("SMOKE_EC2_SUBNET", "vpc-private-name", "AWS_SMOKE_EC2_SUBNET"), ("SMOKE_EC2_SG", "", "AWS_SMOKE_EC2_SG")):
            r = self.ec2("preflight", **{key: bad})
            self.assertEqual(2, r.returncode, (key, bad))
            self.assertIn(said, r.stderr)
        self.assertEqual("", self.get("aws.log"))

    def test_launch_starts_one_locked_down_instance_that_ends_itself(self):
        r = self.ec2("launch")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn(f"::add-mask::{self.INSTANCE}", r.stdout)
        self.assertIn("SMOKE_EC2_LAUNCHED=1", self.get("GITHUB_ENV"))
        call = self.get("aws.log").split("ec2 run-instances", 1)[1].split("\nssm describe-instance-information")[0]
        for part in ("--count 1", "--instance-type m7g.2xlarge", "--iam-instance-profile Name=example-profile", "HttpTokens=required,HttpPutResponseHopLimit=2",
                     "--instance-initiated-shutdown-behavior terminate", "#!/bin/bash\nshutdown -h +350 ", "DeleteOnTermination=true}",
                     "{Key=purpose,Value=yangdb-smoke-ec2}", "{Key=yangdb-smoke-run,Value=4242}"):
            self.assertIn(part, call)
        self.assertNotIn("--key-name", call)

    def test_the_shutdown_timer_ends_the_instance_no_later_than_about_the_job(self):
        with open(os.path.join(SMOKE, "ec2.sh")) as f:
            n = {k: int(v) for k, v in re.findall(r"(?m)^(\w+_MINUTES)=(\d+)", f.read())}
        limits = {int(m) for m in re.findall(r"timeout-minutes: (\d+)", self.workflow())}
        self.assertEqual(1, len(limits))
        job = limits.pop()
        self.assertLess(job, 360)
        self.assertLessEqual(n["DEADMAN_MINUTES"], job)
        self.assertLessEqual(n["WAIT_MINUTES"] + 30, n["DEADMAN_MINUTES"])           # time to collect before the timer
        self.assertLess(n["WAIT_MINUTES"], n["HANDOVER_DEADMAN_MINUTES"])

    def test_launch_refuses_a_second_instance_and_a_listing_that_failed(self):
        self.put("instance", "running")
        self.assertEqual(1, self.ec2("launch").returncode)
        self.put("instance", "")
        self.put("refuse", "ec2 describe-instances")
        r = self.ec2("launch")
        self.assertEqual(1, r.returncode)
        self.assertIn("(UnauthorizedOperation)", r.stderr)
        self.assertNotIn("run-instances", self.get("aws.log"))

    def test_a_refused_launch_shows_only_the_error_code_and_terminate_still_looks(self):
        self.put("refuse", "ec2 run-instances")
        r = self.ec2("launch")
        self.assertEqual(1, r.returncode)
        self.assertIn("aws ec2 run-instances failed: (UnauthorizedOperation) when calling the RunInstances operation", r.stderr)
        r = self.ec2("terminate", SMOKE_EC2_LAUNCHED="1")
        self.assertEqual(0, r.returncode)
        self.assertEqual(8, self.get("aws.log").count("ec2 describe-instances"))   # the launch's own check, then asked seven times

    def test_start_passes_the_settings_and_the_check_arguments_and_no_credential(self):
        self.put("instance", "running")
        r = self.ec2("start", SMOKE_STANDING_TEMPLATE="absent")
        self.assertEqual(0, r.returncode, r.stderr)
        log = self.get("instance.log")
        self.assertIn(f"codeload.github.com/YANG-DB/yang-db/tar.gz/{'a' * 40}", log)
        self.assertRegex(log, r"systemd-run --unit=yangdb-smoke .* bash \S+/ec2\.sh on-instance")
        for part in ("--setenv=SMOKE_INSTANCE_PROFILE=true", f"--setenv=SMOKE_ENDPOINT={self.ENDPOINT}", "--setenv=SMOKE_ENGINE_HEAP=8g",
                     "--setenv=SMOKE_PROJECTION_ROWS=100000000", "--phase projection --bulk-rows 100000000 --bulk-request-rows 250000 --projection-sizes 100000,10000000",
                     "--standing-domain --standing-template absent --engine-image ghcr.io/yang-db/yang.db:0.20.0", "--data-nodes 3 --scale ec2 --engine-host m7g.2xlarge"):
            self.assertIn(part, log)
        self.assertGreater(log.index("--scale ec2"), log.index("--scale projection"))   # the last one wins
        for word in ("SMOKE_EC2_PROFILE", "DEPLOYER_ROLE_ARN", "ACCESS_KEY", "SMOKE_EXISTING_DOMAIN"):
            self.assertNotIn(word, log)

    def test_the_slice_test_is_off_unless_asked_for_and_refuses_more_than_ten_million_rows(self):
        self.put("instance", "running")
        for off in ({}, {"SMOKE_SLICE_TEST": ""}, {"SMOKE_SLICE_TEST": "false"}):
            self.assertEqual(0, self.ec2("preflight", **off).returncode)
            self.assertEqual(0, self.ec2("start", **off).returncode)
        self.assertNotIn("SLICE_TEST", self.get("instance.log"))
        self.assertEqual(0, self.ec2("start", SMOKE_SLICE_TEST="true").returncode)
        self.assertIn(" --setenv=SMOKE_SLICE_TEST=true bash ", self.get("instance.log"))
        few = dict(SMOKE_SLICE_TEST="true", SMOKE_PROJECTION_SIZES="100000")
        self.assertEqual(0, self.ec2("preflight", SMOKE_PROJECTION_ROWS="10000000", **few).returncode)
        for bad in (dict(few, SMOKE_PROJECTION_ROWS="10000001"), {"SMOKE_SLICE_TEST": "$(id)"}):
            r = self.ec2("preflight", **bad)
            self.assertEqual(2, r.returncode)
            self.assertIn("slice_test", r.stderr)
        self.assertRegex(self.workflow(), r"(?m)^      slice_test:\n(?:        .*\n)*?        type: boolean\n        default: false$")

    def test_the_agg_bench_is_off_unless_asked_for_and_needs_a_whole_number_of_rows(self):
        self.put("instance", "running")
        for off in ({}, {"SMOKE_AGG_BENCH": ""}, {"SMOKE_AGG_BENCH": "false"}):
            self.assertEqual(0, self.ec2("preflight", **off).returncode)
            self.assertEqual(0, self.ec2("start", **off).returncode)
        self.assertNotIn("AGG_BENCH", self.get("instance.log"))
        self.assertEqual(0, self.ec2("start", SMOKE_AGG_BENCH="true").returncode)
        self.assertIn(" --setenv=SMOKE_AGG_BENCH=true ", self.get("instance.log"))
        self.assertEqual(0, self.ec2("preflight", SMOKE_AGG_BENCH="true", SMOKE_PROJECTION_ROWS="100000000", SMOKE_PROJECTION_SIZES="100000").returncode)   # it caps nothing
        for bad in ({"SMOKE_AGG_BENCH": "$(id)"}, {"SMOKE_AGG_BENCH": "true", "SMOKE_PROJECTION_ROWS": "many"}):
            r = self.ec2("preflight", **bad)
            self.assertEqual(2, r.returncode)
            self.assertIn("agg_bench", r.stderr)
        self.assertRegex(self.workflow(), r"(?m)^      agg_bench:\n(?:        .*\n)*?        type: boolean\n        default: false$")
        self.assertIn("SMOKE_AGG_BENCH: ${{ github.event.inputs.agg_bench }}", self.workflow())

    def test_start_stops_when_one_part_of_the_arguments_is_missing(self):
        self.put("instance", "running")
        r = self.ec2("start", SMOKE_INSTANCE_TYPE="")   # attach did not read the domain's size
        self.assertEqual(1, r.returncode)
        self.assertNotIn("send-command", self.get("aws.log"))

    def test_start_does_not_run_anything_without_the_shutdown_timer(self):
        self.put("instance", "running")
        os.remove(os.path.join(self.tmp, "timer"))
        self.put("sleep", "#!/usr/bin/env bash\n")
        os.chmod(os.path.join(self.tmp, "sleep"), 0o755)
        r = self.ec2("start")
        self.assertEqual(1, r.returncode)
        self.assertIn("shutdown timer is not set", r.stderr)
        self.assertNotIn("systemd-run", self.get("instance.log"))

    def test_wait_ends_with_the_run_and_fails_when_it_vanished_or_never_answers(self):
        self.put("instance", "running")
        self.put("work/state", "done 1\n")
        self.put("unit", "inactive\n")
        self.assertEqual(0, self.ec2("wait", "first").returncode)   # collect says that the run failed
        self.put("work/state", "running checks\n")
        r = self.ec2("wait", "first")
        self.assertEqual(1, r.returncode)
        self.assertIn("without an exit code", r.stderr)
        self.put("refuse", "ssm send-command")
        r = self.ec2("wait", "first")
        self.assertEqual(1, r.returncode)
        self.assertIn("did not answer 15 times", r.stderr)
        self.put("instance", "terminated")
        self.assertIn("no live instance of this run", self.ec2("wait", "last").stderr)

    def test_only_a_long_run_hands_over_and_it_moves_the_shutdown_timer(self):
        script = self.short_wait()
        self.put("instance", "running")
        self.put("work/state", "running checks\n")
        for window, long_run in (("first", "false"), ("last", "true"), ("last", "false")):
            r = self.ec2("wait", window, script=script, SMOKE_EC2_LONG_RUN=long_run)
            self.assertEqual(1, r.returncode, (window, long_run))
        self.assertEqual("", self.get("GITHUB_ENV") + self.get("GITHUB_OUTPUT") + self.get("instance.log"))
        r = self.ec2("wait", "first", script=script, SMOKE_EC2_LONG_RUN="true")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertEqual(("SMOKE_EC2_HANDOVER=true\n", "handover=true\n", "shutdown -h +420\n"),
                         (self.get("GITHUB_ENV"), self.get("GITHUB_OUTPUT"), self.get("instance.log")))

    def test_collect_brings_large_files_back_whole_and_masks_what_is_public(self):
        self.put("instance", "running")
        noise = "".join(f"{(i * 2654435761) % 2**32:08x}" for i in range(12000))   # does not compress below one SSM answer
        self.put("work/results.json", json.dumps({"scale": "ec2", "noise": noise}))
        self.put("work/run.log", f"loading\nhost {self.INSTANCE}\nopensearch.hosts = https://{self.ENDPOINT}:443\n")
        self.put("work/summary.md", f"| a row | 5 | 5 | pass |\n- 403: User arn:aws:sts::123456789012:assumed-role/x/{self.INSTANCE} on {self.INSTANCE} at {self.ENDPOINT}\n")
        self.put("work/state", "done 0\n")
        r = self.ec2("collect")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertEqual(self.get("work/results.json"), self.get("results.json"))
        self.assertGreater(self.get("aws.log").count("head -c 20000"), 4)
        self.assertIn("loading", self.get("ec2-run.log"))
        self.assertIn("engine log line", self.get("engine.log"))
        self.assertIn("| a row | 5 | 5 | pass |", self.get("GITHUB_STEP_SUMMARY"))
        for name in ("ec2-run.log", "engine.log", "GITHUB_STEP_SUMMARY"):
            for word in self.PRIVATE:
                self.assertNotIn(word, self.get(name), name)

    def test_collect_fails_after_a_failed_run_but_keeps_what_there_is(self):
        self.put("instance", "running")
        self.put("work/run.log", "Traceback\n")
        self.put("work/state", "done 137\n")
        r = self.ec2("collect")
        self.assertEqual(1, r.returncode)
        self.assertIn("ended as: done 137", r.stderr)
        self.assertIn("Traceback", self.get("ec2-run.log"))
        self.assertFalse(os.path.exists(os.path.join(self.tmp, "results.json")))   # no numbers invented

    def test_terminate_verifies_repeats_safely_and_says_when_it_could_not(self):
        self.put("instance", "running")
        r = self.ec2("terminate", SMOKE_EC2_LAUNCHED="1")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("Verified: no instance of this run is left", r.stdout)
        self.assertEqual(1, self.get("aws.log").count("terminate-instances"))
        self.assertIn("Name=tag:yangdb-smoke-run,Values=4242", self.get("aws.log"))
        self.assertEqual(0, self.ec2("terminate").returncode)
        self.put("refuse", "ec2 describe-instances")   # not readable is never "none left"
        r = self.ec2("terminate")
        self.assertEqual(1, r.returncode)
        self.assertIn("NOT VERIFIED", r.stderr)
        self.put("refuse", "")
        self.put("instance", "running")
        self.put("stuck", "yes")
        self.assertEqual(1, self.ec2("terminate").returncode)

    def test_terminate_goes_on_when_github_gives_no_token(self):
        self.put("instance", "running")
        self.put("curl", "#!/usr/bin/env bash\nexit 22\n")
        r = self.ec2("terminate", ACTIONS_ID_TOKEN_REQUEST_URL="https://oidc.example/token?v=1", ACTIONS_ID_TOKEN_REQUEST_TOKEN="REQUEST-VALUE")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertEqual("terminated", self.get("instance"))

    def test_the_engine_on_the_instance_signs_with_the_instance_profile_and_calls_no_aws(self):
        self.put("docker", f'#!/usr/bin/env bash\necho "$*" >> "{self.tmp}/docker.log"\n')
        env = dict(self.env, SMOKE_INSTANCE_PROFILE="true")
        r = subprocess.run(["bash", SMOKE_SH, "engine"], env=env, capture_output=True, text=True)
        self.assertEqual(0, r.returncode, r.stderr)
        run = [l for l in self.get("docker.log").splitlines() if l.startswith("run ")][0]
        self.assertTrue(run.startswith("run -d --name yangdb-smoke -p 8888:8888 -e AWS_REGION=us-east-2 -v "), run)
        for word in ("AWS_EC2_METADATA_DISABLED", "/creds", "AWS_CONFIG_FILE"):
            self.assertNotIn(word, run)
        self.assertIn("--heapSize 8g", run)
        self.assertIn(f'opensearch.hosts = [ "https://{self.ENDPOINT}:443" ]', r.stdout)
        self.assertIn("fuse.traversal.budget.maxNodes = 200000000", r.stdout)
        self.assertEqual("", self.get("aws.log"))

    def test_the_run_on_the_instance_leaves_its_exit_code_whatever_ends_it(self):
        d = os.path.join(self.work, "repo", "docs", "deploy", "aws", "smoke", "ec2.sh")
        with open(d) as f:
            text = f.read()
        with open(d, "w") as f:
            f.write(text.replace("WORK=/opt/yangdb-smoke ", f"WORK={self.work} "))
        fakes = {"dnf": "exit 0", "systemctl": "exit 0", "docker": "exit 0", "curl": "exit 0",
                 "python3.12": f'mkdir -p venv/bin; cp "{self.tmp}/dnf" venv/bin/pip; cp "{self.tmp}/checks" venv/bin/python',
                 "checks": f'echo "$*" > "{self.tmp}/checks.log"; exit 3'}
        for name, body in fakes.items():
            self.put(name, "#!/usr/bin/env bash\n" + body + "\n")
            os.chmod(os.path.join(self.tmp, name), 0o755)
        env = dict(SMOKE_INSTANCE_PROFILE="true", SMOKE_CHECK_ARGS="--phase projection --scale ec2")
        self.assertEqual(3, self.ec2("on-instance", script=d, **env).returncode)
        self.assertEqual("done 3\n", self.get("work/state"))
        self.assertIn(f"--endpoint {self.ENDPOINT} --version 2.19 --phase projection --scale ec2 --results-json results.json --summary summary.md", self.get("checks.log"))
        self.assertNotIn("slice_test.py", self.get("checks.log"))
        for on, code, ran in (("true", 3, False), ("false", 0, False), ("true", 0, True)):   # opt-in, and only after a run that passed
            self.put("checks", f'#!/usr/bin/env bash\necho "$*" >> "{self.tmp}/checks.log"\nexit {code}\n')
            self.put("checks.log", "")
            self.assertEqual(code, self.ec2("on-instance", script=d, SMOKE_SLICE_TEST=on, **env).returncode)
            self.assertEqual(ran, f"slice_test.py --endpoint {self.ENDPOINT} --split-phases --results-json results.json --summary summary.md" in self.get("checks.log"))
        want = f"agg_bench.py --endpoint {self.ENDPOINT} --rows 100000 --load-rows 100000 --results-json results.json --summary summary.md"
        for slice_on, agg_on, code, ran_slice, ran_agg in (("false", "true", 0, False, True), ("true", "true", 0, True, True), ("false", "false", 0, False, False), ("false", "true", 3, False, False)):
            self.put("checks", f'#!/usr/bin/env bash\necho "$*" >> "{self.tmp}/checks.log"\nexit {code}\n')
            self.put("checks.log", "")
            self.assertEqual(code, self.ec2("on-instance", script=d, SMOKE_SLICE_TEST=slice_on, SMOKE_AGG_BENCH=agg_on, SMOKE_PROJECTION_ROWS="100000", **env).returncode)
            log = self.get("checks.log")
            self.assertEqual(ran_agg, want in log)   # opt-in, and only after a run that passed
            self.assertEqual(ran_slice, "slice_test.py" in log)
            if ran_slice and ran_agg:
                self.assertLess(log.index("slice_test.py"), log.index("agg_bench.py"))
        self.put("checks", f'#!/usr/bin/env bash\necho "$PYTHONUNBUFFERED" > "{self.tmp}/checks.log"\nkill -TERM $PPID\n')
        self.assertEqual(143, self.ec2("on-instance", script=d, **env).returncode)
        self.assertEqual(("done 143\n", "1\n"), (self.get("work/state"), self.get("checks.log")))   # stopped from outside: never "done 0"
        os.remove(os.path.join(self.tmp, "checks.log"))
        self.put("dnf", "#!/usr/bin/env bash\nexit 7\n")   # an install that failed: nothing after it runs
        self.assertEqual(7, self.ec2("on-instance", script=d, **env).returncode)
        self.assertEqual(("done 7\n", ""), (self.get("work/state"), self.get("checks.log")))

    @unittest.skipUnless(HAVE_BOTOCORE, "botocore is not installed (pip install botocore==1.44.22)")
    def test_the_checks_on_the_instance_sign_with_the_metadata_credentials_only(self):
        sys.path.insert(0, SMOKE)
        self.addCleanup(sys.path.remove, SMOKE)
        import sigv4_call
        answers = iter([{"role_name": "r", "access_key": f"KEY{i}", "secret_key": "S", "token": "T", "expiry_time": "2099-01-01T00:00:00Z"} for i in (1, 2)] + [{}])
        with unittest.mock.patch.dict(os.environ, SMOKE_INSTANCE_PROFILE="true", AWS_ACCESS_KEY_ID="ENVKEY", AWS_SECRET_ACCESS_KEY="x"), \
                unittest.mock.patch.object(sigv4_call.InstanceMetadataFetcher, "retrieve_iam_role_credentials", lambda self: next(answers)):
            self.assertEqual(["KEY1", "KEY2"], [sigv4_call.credentials().access_key for _ in range(2)])   # asked again on each call
            with self.assertRaises(RuntimeError):   # never the environment's instead
                sigv4_call.credentials()

    def test_results_json_names_the_engine_host_or_null(self):
        sc = HopExpectations().load()
        importlib.reload(sc)
        self.addCleanup(importlib.reload, sc)
        path = os.path.join(self.tmp, "r.json")
        sc.new_results("ec2", "r8g.large.search", 100, 100000000, "2.19", "2026-12-26", standing=True, engine_host="m7g.2xlarge")
        sc.write_results(path)
        self.assertEqual(("ec2", "m7g.2xlarge", True), tuple(json.loads(self.get("r.json"))[k] for k in ("scale", "engine_host", "standing_domain")))
        sc.new_results("small")
        self.assertIsNone(sc.results["engine_host"])

    def test_load_streams_shards_and_sweep_are_checked_before_any_aws_call_and_default_to_todays_run(self):
        self.assertEqual(0, self.ec2("preflight", SMOKE_LOAD_STREAMS="8", SMOKE_INDEX_SHARDS="6").returncode)
        for key, bad, said in (("SMOKE_LOAD_STREAMS", "0", "load_streams"), ("SMOKE_LOAD_STREAMS", "9", "load_streams"), ("SMOKE_LOAD_STREAMS", "2; id", "load_streams"),
                               ("SMOKE_INDEX_SHARDS", "0", "index_shards"), ("SMOKE_INDEX_SHARDS", "25", "index_shards"), ("SMOKE_INDEX_SHARDS", "$(id)", "index_shards"),
                               ("SMOKE_LOAD_SWEEP", "yes", "load_sweep")):
            r = self.ec2("preflight", **{key: bad})
            self.assertEqual(2, r.returncode, (key, bad))
            self.assertIn(said, r.stderr)
        r = self.ec2("preflight", SMOKE_LOAD_SWEEP="true", SMOKE_LOAD_STREAMS="4")
        self.assertEqual(2, r.returncode)
        self.assertIn("leave load_streams at 1", r.stderr)
        for off in ({}, {"SMOKE_LOAD_STREAMS": "1", "SMOKE_INDEX_SHARDS": "", "SMOKE_LOAD_SWEEP": "false"}):
            self.put("instance", "running")
            self.assertEqual(0, self.ec2("start", **off).returncode)
        log = self.get("instance.log")
        self.assertNotIn("--load-streams", log)
        self.assertNotIn("--index-shards", log)
        self.assertNotIn("--load-sweep", log)

    def test_start_sends_the_streams_the_shards_and_the_sweep_to_the_instance(self):
        self.put("instance", "running")
        self.assertEqual(0, self.ec2("start", SMOKE_LOAD_STREAMS="8", SMOKE_INDEX_SHARDS="6").returncode)
        log = self.get("instance.log")
        self.assertIn("--setenv=SMOKE_INDEX_SHARDS=6", log)
        self.assertIn("--load-streams 8 --index-shards 6", log)
        self.put("instance.log", "")
        self.assertEqual(0, self.ec2("start", SMOKE_LOAD_SWEEP="true", SMOKE_INDEX_SHARDS="6", SMOKE_PROJECTION_ROWS="10000000").returncode)
        log = self.get("instance.log")
        self.assertIn("--setenv=SMOKE_LOAD_SWEEP=true", log)
        self.assertIn("--bulk-rows 10000000 ", log)
        self.assertIn("--index-shards 6 --load-sweep", log)

    def test_the_workflow_inputs_default_to_one_stream_the_images_shards_and_no_sweep(self):
        code = self.workflow()
        inputs = "\n".join(top_level_block(code, "on"))
        for name, default in (("load_streams", '"1"'), ("index_shards", '""'), ("load_sweep", "false")):
            block = re.search(rf"      {name}:\n((?:        .*\n)+)", inputs + "\n").group(1)
            self.assertIn(f"default: {default}", block, name)
        for line in ("SMOKE_LOAD_STREAMS: ${{ github.event.inputs.load_streams || '1' }}", "SMOKE_INDEX_SHARDS: ${{ github.event.inputs.index_shards }}",
                     "SMOKE_LOAD_SWEEP: ${{ github.event.inputs.load_sweep || 'false' }}"):
            self.assertIn(line, code)

    def test_agg_bench_has_its_own_row_count_and_ids_above_the_loads(self):
        self.assertEqual("--rows 1000000 --load-rows 1000000", self.ec2("agg-args", SMOKE_PROJECTION_ROWS="1000000").stdout.strip(), "no agg_rows: scale_rows, as before")
        self.assertEqual("--rows 10000000 --load-rows 1400000000", self.ec2("agg-args", SMOKE_PROJECTION_ROWS="1400000000", SMOKE_AGG_ROWS="10000000").stdout.strip())
        self.assertEqual("--rows 10000000 --load-rows 4000000000", self.ec2("agg-args", SMOKE_PROJECTION_ROWS="1000000000", SMOKE_AGG_ROWS="10000000",
                                                                            SMOKE_LOAD_SWEEP="true").stdout.strip(), "a sweep stores four times the rows")
        self.put("instance", "running")
        self.assertEqual(0, self.ec2("start", SMOKE_AGG_BENCH="true", SMOKE_AGG_ROWS="10000000").returncode)
        self.assertIn(" --setenv=SMOKE_AGG_ROWS=10000000 ", self.get("instance.log"))
        with open(os.path.join(SMOKE, "ec2.sh")) as f:
            code = f.read()
        self.assertIn('agg_bench.py" --endpoint "$SMOKE_ENDPOINT" $(cmd_agg_args) --results-json', code)

    def test_the_files_ec2_ships_cover_every_repo_file_the_scripts_open_on_the_instance(self):
        """The instance has only the tar members ec2.sh extracts: a repo path a smoke script opens that no pattern covers fails on the instance."""
        import fnmatch
        with open(os.path.join(SMOKE, "ec2.sh")) as f:
            line = next(l for l in f if "codeload.github.com" in l and "tar xz" in l)
        patterns = re.findall(r"'(\*/[^']+)'", line)
        self.assertTrue(patterns, line)
        e2e = os.path.join(ROOT, "docker", "e2e")
        sys.path.insert(0, e2e)
        try:
            import load_tutorial, register_animals
        finally:
            sys.path.remove(e2e)
        for needed in (register_animals.PROVIDER, load_tutorial.ONTOLOGY, os.path.join(SMOKE, "agg_bench.py"), os.path.join(SMOKE, "smoke_checks.py"),
                       os.path.join(SMOKE, "..", "fgac-role.json")):
            member = "top/" + os.path.relpath(needed, ROOT)
            self.assertTrue(os.path.exists(needed), needed)
            self.assertTrue(any(fnmatch.fnmatch(member, p) for p in patterns), f"ec2.sh does not ship {member}: {patterns}")

    def test_agg_rows_must_be_a_whole_number_and_a_load_of_more_than_100_million_rows_needs_it(self):
        ok = dict(SMOKE_AGG_BENCH="true", SMOKE_PROJECTION_SIZES="100000")
        self.assertEqual(0, self.ec2("preflight", SMOKE_PROJECTION_ROWS="1400000000", SMOKE_AGG_ROWS="10000000", **ok).returncode)
        self.assertEqual(0, self.ec2("preflight", SMOKE_PROJECTION_ROWS="100000000", **ok).returncode)
        r = self.ec2("preflight", SMOKE_PROJECTION_ROWS="1400000000", **ok)
        self.assertEqual(2, r.returncode)
        self.assertIn("set agg_rows", r.stderr)
        for bad in ("0", "-5", "ten", "1;id", "1000000000000"):
            r = self.ec2("preflight", SMOKE_PROJECTION_ROWS="1000000", SMOKE_AGG_ROWS=bad, **ok)
            self.assertEqual(2, r.returncode, bad)
            self.assertIn("agg_rows", r.stderr)
        self.assertRegex(self.workflow(), r"(?m)^      agg_rows:\n(?:        .*\n)*?        type: string\n        default: \"\"$")
        self.assertIn("SMOKE_AGG_ROWS: ${{ github.event.inputs.agg_rows }}", self.workflow())

    def workflow(self):
        with open(EC2_WORKFLOW) as f:
            return "\n".join(l for l in f.read().splitlines() if not l.lstrip().startswith("#"))

    def test_the_workflow_is_manual_only_approved_and_shares_the_smoke_group(self):
        code = self.workflow()
        self.assertEqual(["workflow_dispatch"], [l.strip().rstrip(":") for l in top_level_block(code, "on") if re.match(r"^  \S", l)])
        for word in ("pull_request", "push:", "schedule", "workflow_run"):
            self.assertNotIn(word, code)
        self.assertEqual(code.count("runs-on:"), len(re.findall(r"(?m)^    environment: aws-smoke$", code)))
        self.assertRegex(code, r"(?m)^  group: aws-smoke$")
        self.assertEqual(["id-token: write", "contents: read"], [l.strip() for l in top_level_block(code, "permissions") if l.strip()])
        for word in ("smoke.sh create", "domain-up", "domain-down", "teardown.sh", "create-domain", "delete-domain", "SMOKE_DOMAIN_CREATED"):
            self.assertNotIn(word, code)
        for use in re.findall(r"uses: (aws-actions/\S+)", code):
            self.assertRegex(use, r"@[0-9a-f]{40}$")

    def test_inputs_and_secrets_reach_the_scripts_through_the_environment_only(self):
        code = self.workflow()
        for line in code.splitlines():
            if "github.event.inputs" in line:
                self.assertRegex(line, r"^(      [A-Z_0-9]+: |    name: )", line)
            if "secrets." in line:
                self.assertRegex(line, r"^(      [A-Z_0-9]+|          role-to-assume): \$\{\{ secrets\.\w+ \}\}$", line)
        inputs = "\n".join(top_level_block(code, "on"))
        for word in ("subnet", "security_group", "profile", "region", "account"):
            self.assertNotIn(word + ":", inputs)
        types = re.findall(r"- (\w+\.\w+)$", inputs, re.M)
        with open(os.path.join(SMOKE, "ec2.sh")) as f:
            self.assertEqual(re.search(r'INSTANCE_TYPES="(.*)"', f.read()).group(1).split(), types)

    def test_every_job_terminates_the_instance_whatever_happened(self):
        first, second = self.workflow().split("\n  engine-on-ec2-continued:\n")
        for job, condition in ((first, "${{ always() && (cancelled() || env.SMOKE_EC2_HANDOVER != 'true') }}"), (second, "always()")):
            step = [s for s in steps_of(job) if "ec2.sh terminate" in s]
            self.assertEqual(1, len(step))
            self.assertIn(f"if: {condition}\n", step[0])
            self.assertLess(job.index("ec2.sh collect"), job.index("ec2.sh terminate"))
        self.assertIn("if: ${{ always() && needs.engine-on-ec2.outputs.handover == 'true' }}", second)
        # the second job waits before any setup that could fail: a failure there would terminate a healthy run
        self.assertEqual(["*mask", "*checkout"], [s.strip() for s in steps_of(second)[:2]])
        self.assertIn("ec2.sh wait last", steps_of(second)[2])
        self.assertLess(first.index("ec2.sh preflight"), first.index("configure-aws-credentials"))
        # the end cleanup deletes the indices the run still uses: never while the second job is to go on
        for step in steps_of(first):
            if "cleanup-stage end" in step or "pool-stage after" in step:
                self.assertIn("env.SMOKE_EC2_HANDOVER != 'true'", step)


class SliceTest(unittest.TestCase):
    """slice_test.py from end to end, its worker processes included, against a small stand-in for OpenSearch: a PIT search with slices, _seq_no
    ranges and search_after, bulk, count, and the node stats."""

    ROWS = 25

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp)
        self.indices, self.bulks, self.pits, self.settings, self.lost, self.refuse, self.stats = {}, [], [], [], 0, 0, True
        self.broken = None
        self.lock = threading.Lock()
        test = self

        class Handler(http.server.BaseHTTPRequestHandler):
            def handle_any(self):
                body = self.rfile.read(int(self.headers.get("Content-Length") or 0)).decode()
                with test.lock:
                    status, answer = test.answer(self.command, self.path.split("?")[0], body)
                data = json.dumps(answer).encode()
                self.send_response(status)
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)
            do_GET = do_POST = do_PUT = do_DELETE = handle_any

            def log_message(self, *args):
                pass
        server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        self.url = f"http://127.0.0.1:{server.server_port}"

    def answer(self, method, path, body):
        index = path.split("/")[1]
        if (method, path) == self.broken and self.indices.get(index):   # a filled target that can't be deleted, once
            self.broken = None
            self.indices.pop(index)
            return 500, {}
        if path == "/projection_dragons":
            return 200, {index: {"mappings": {"properties": {"rowId": {"type": "long"}}}, "settings": {"index": {"number_of_shards": "1", "codec": "zstd", "uuid": "u"}}}}
        if path == "/_nodes/stats/thread_pool,os":
            return (200, {"nodes": {"a": {"thread_pool": {"write": {"queue": 3}}, "os": {"cpu": {"percent": 40}}}}}) if self.stats else (403, {})
        if path.endswith("/_search/point_in_time"):
            self.pits.append(method)
            return 200, {"pit_id": "p"}
        if path == "/horse/_search":
            return 200, {"hits": {"hits": [{"sort": [self.ROWS - 1]}]}}
        if path == "/_search":
            q = json.loads(body)
            part, seq = q.get("slice", {"id": 0, "max": 1}), q.get("query", {}).get("range", {}).get("_seq_no", {"gte": 0, "lt": self.ROWS})
            cut = "slice" in q or "query" in q
            rows = [i for i in range(self.ROWS) if i % part["max"] == part["id"] and seq["gte"] <= i < seq["lt"] and i > q.get("search_after", [-1])[0]]
            if cut and self.lost:
                rows = [i for i in rows if i != self.lost]
            return 200, {"hits": {"hits": [{"_id": f"h{i}", "_source": {"id": f"h{i}", "type": "Horse", "weight": i}, "sort": [i, "horse", f"h{i}"]} for i in rows[:q["size"]]]}}
        if path.endswith("/_bulk"):
            lines = [json.loads(l) for l in body.splitlines()]
            if self.refuse:   # one row of this bulk: a full write queue
                self.refuse -= 1
                lines = lines[2:]
                items = [{"index": {"status": 429}}] + [{"index": {"status": 201}} for _ in lines[::2]]
            else:
                items = []
            self.bulks.append((index, lines[1::2]))
            self.indices[index].update((l["index"]["_id"], row) for l, row in zip(lines[::2], lines[1::2]))
            return 200, {"errors": True, "items": items} if items else {"errors": False}
        if path.endswith("/_refresh"):
            return 200, {}
        if path.endswith("/_count"):
            return 200, {"count": self.ROWS if index == "horse" else len(self.indices[index])}
        if method == "PUT":
            self.settings.append(json.loads(body))
            self.indices[index] = {}
        if method == "DELETE":
            self.indices.pop(index, None)
        return 200, {}

    def run_it(self, *args):
        """(exit code, slice_test of results.json, everything printed), with pages of 4 rows."""
        with open(os.path.join(SMOKE, "slice_test.py")) as f:
            text = f.read()
        self.assertEqual(1, text.count("RETRIES, BACKOFF_SECONDS, KEEP_ALIVE = 10000, "))
        script = os.path.join(self.tmp, "slice_test.py")
        with open(script, "w") as f:
            f.write(text.replace("KEEP_ALIVE = 10000, ", "KEEP_ALIVE = 4, ").replace("HERE = os.path.dirname(os.path.abspath(__file__))", f"HERE = {SMOKE!r}"))
        path = os.path.join(self.tmp, "results.json")
        with open(path, "w") as f:
            json.dump({"scale": "ec2"}, f)
        r = subprocess.run([sys.executable, script, "--local-opensearch", self.url, "--results-json", path, *args], capture_output=True, text=True, timeout=120)
        with open(path) as f:
            out = json.load(f)
        self.assertEqual("ec2", out["scale"], r.stderr)   # what the normal run wrote is kept
        self.assertEqual({}, self.indices)                # whatever happened, no index and no Point in Time is left
        self.assertEqual(self.pits.count("POST"), self.pits.count("DELETE"))
        return r.returncode, out.get("slice_test"), r.stdout + r.stderr

    def test_every_case_copies_each_row_once_into_an_index_like_the_engines(self):
        self.refuse = 1
        code, result, said = self.run_it("--workers", "1,3", "--split-phases", "--cases", "slice/own,range/own,range/shared")
        self.assertEqual(0, code, said)
        self.assertEqual([("slice/own", 1, 4), ("slice/own", 3, 4), ("range/own", 1, 4), ("range/own", 3, 4), ("range/shared", 1, 4), ("range/shared", 3, 4), ("slice/own", 1, 1)],
                         [(r["case"], r["workers"], r["bulks_in_flight"]) for r in result["runs"]])
        self.assertEqual([1] + [0] * 6, [r["bulk_rejections"] for r in result["runs"]])   # sent again, and counted
        for r in result["runs"]:
            self.assertEqual((self.ROWS, None), (r["rows"], r["error"]))
            self.assertGreater(r["rows_per_second"], 0)
        self.assertEqual(1 + 3 + 1 + 3 + 1 + 1 + 1, len(self.settings))                    # one target per worker, or a shared one
        self.assertEqual({"mappings": {"properties": {"rowId": {"type": "long"}}}, "settings": {"index": {"number_of_shards": "1", "codec": "zstd"}}}, self.settings[0])
        self.assertEqual({"id": "h0", "type": "Horse", "tag": "h", "weight": "0"}, next(row for _, rows in self.bulks for row in rows if row["Horse"][0]["id"] == "h0")["Horse"][0])

    def test_the_shared_index_with_several_shards_is_measured_for_each_shard_count_and_worker_count(self):
        code, result, said = self.run_it("--workers", "1,2", "--cases", "range/shared,range/shared-shards", "--shards", "2,4")
        self.assertEqual(0, code, said)
        self.assertEqual([("range/shared", 1, 1), ("range/shared", 2, 1), ("range/shared-shards", 1, 2), ("range/shared-shards", 2, 2), ("range/shared-shards", 1, 4),
                          ("range/shared-shards", 2, 4)], [(r["case"], r["workers"], r["shards"]) for r in result["runs"]])
        self.assertEqual([(self.ROWS, None)] * 6, [(r["rows"], r["error"]) for r in result["runs"]])   # rows read, stored and the id checksum are checked as ever
        shards = [s["settings"]["index"]["number_of_shards"] for s in self.settings]
        self.assertEqual(["1", "1", "2", "2", "4", "4"], shards)                                        # one shared index per run, only the shard count differs
        self.assertEqual([{"mappings": {"properties": {"rowId": {"type": "long"}}}, "settings": {"index": {"number_of_shards": n, "codec": "zstd"}}} for n in shards], self.settings)
        self.assertEqual({"projection_slicetest_0"}, {index for index, _ in self.bulks})              # the name the cleanup pattern covers
        with open(os.path.join(SMOKE, "slice_test.py")) as f, open(os.path.join(SMOKE, "smoke_checks.py")) as g:
            self.assertIn('--shards", default="2,4,8"', f.read())
            self.assertIn('("smoke_probe_", "projection_slicetest_")', g.read())                      # what the domain's cleanup deletes

    def test_the_summary_table_shows_the_shard_count_of_each_run(self):
        code, _, said = self.run_it("--workers", "1", "--cases", "range/shared-shards", "--shards", "2", "--summary", os.path.join(self.tmp, "summary.md"))
        self.assertEqual(0, code, said)
        with open(os.path.join(self.tmp, "summary.md")) as f:
            rows = [l for l in f.read().splitlines() if l.startswith("| range/shared-shards")]
        self.assertEqual(1, len(rows))
        self.assertTrue(rows[0].startswith("| range/shared-shards | 2 | 1 | 4 | 25 |"), rows[0])   # case, shards, workers, bulks in flight, rows

    def test_a_row_that_no_slice_reads_fails_the_run_and_leaves_no_speed(self):
        self.lost = 7
        code, result, _ = self.run_it("--workers", "1,2", "--cases", "slice/own")
        self.assertEqual(1, code)
        self.assertIsNone(result["runs"][0]["error"])
        self.assertIn("wrong rows", result["runs"][1]["error"])
        self.assertIsNone(result["runs"][1]["rows_per_second"])

    def test_a_failed_delete_is_said_and_loses_no_measurement(self):
        self.broken = ("DELETE", "/projection_slicetest_0")
        code, result, _ = self.run_it("--workers", "1,2", "--cases", "range/shared")
        self.assertEqual(1, code)
        self.assertIn("cleanup: RuntimeError: DELETE /projection_slicetest_0: HTTP 500", result["runs"][0]["error"])
        self.assertGreater(result["runs"][0]["rows_per_second"], 0)
        self.assertEqual((2, None), (result["runs"][1]["workers"], result["runs"][1]["error"]))

    def test_node_stats_the_role_may_not_read_are_null_and_nothing_else_changes(self):
        self.stats = False
        code, result, said = self.run_it("--workers", "1", "--cases", "slice/own")
        self.assertEqual(0, code, said)
        self.assertEqual((None, None), (result["runs"][0]["write_queue_max"], result["runs"][0]["cpu_percent_max"]))

    def test_the_sizes_are_the_engines_and_the_first_run_is_never_cut(self):
        with open(os.path.join(SMOKE, "slice_test.py")) as f:
            page, bulks, retries, backoff = re.search(r"= (\d+), (\d+), (\d+), ([\d.]+), \"5m\"", f.read()).groups()
        def java(name, constant):
            with open(os.path.join(ROOT, "fuse-dv", "fuse-dv-core", "src", "main", "java", "com", "yangdb", "fuse", "executor", *name)) as f:
                return int(re.search(constant + r" = ([\d_]+)", f.read()).group(1).replace("_", ""))
        settings = ("ontology", "schema", "load", "LoadSettings.java")
        self.assertEqual(java(("cursor", "discrete", "IndexProjectionCursor.java"), "DEFAULT_BULKS_IN_FLIGHT"), int(bulks))
        self.assertEqual((java(settings, "DEFAULT_RETRIES"), java(settings, "DEFAULT_BACKOFF_MS")), (int(retries), round(float(backoff) * 1000)))
        with open(os.path.join(ROOT, "distribution", "resources", "assembly", "Dragons", "config", "application.test.engine3.m1.dfs.dragons.public.conf")) as f:
            self.assertEqual(re.search(r"(?m)^opensearch.scroll_size = (\d+)", f.read()).group(1), page)
        for bad in (["--workers", "2,4"], ["--cases", "slice/shared"], ["--shards", "0"], ["--shards", "x"], ["--shards", "2,2"]):
            r = subprocess.run([sys.executable, os.path.join(SMOKE, "slice_test.py"), "--local-opensearch", self.url, *bad], capture_output=True, text=True)
            self.assertEqual(2, r.returncode)


class ProjectionSmoke(unittest.TestCase):
    """The dedicated projection smoke: its own manual-only workflow on the standing domain, validated inputs, and the main smoke
    keeping only the small projection."""

    ENV = {"AWS_REGION": "us-east-2", "OPENSEARCH_VERSION": "2.19", "SMOKE_PROJECTION_RUN": "true",
           "SMOKE_USE_EXISTING_DOMAIN": "true", "SMOKE_EXISTING_DOMAIN": "abc"}

    def sh(self, sub, **env):
        e = {k: v for k, v in os.environ.items() if not k.startswith("SMOKE_")}
        e.update(self.ENV)
        e.update(env)
        return subprocess.run(["bash", SMOKE_SH, sub], env=e, capture_output=True, text=True)

    def sc(self):
        sc = HopExpectations().load()
        importlib.reload(sc)
        self.addCleanup(importlib.reload, sc)
        return sc

    def test_defaults_are_100000_and_the_rows_of_one_million(self):
        r = self.sh("projection-args")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertEqual("--phase projection --bulk-rows 1000000 --bulk-request-rows 250000 --projection-sizes 100000,1000000\n", r.stdout)
        r = self.sh("projection-args", SMOKE_PROJECTION_ROWS="10000000")
        self.assertIn("--bulk-rows 10000000 --bulk-request-rows 250000 --projection-sizes 100000,10000000", r.stdout)

    def test_a_valid_list_is_used_as_given(self):
        r = self.sh("projection-args", SMOKE_PROJECTION_ROWS="10000000", SMOKE_PROJECTION_SIZES="100000,2000000,10000000")
        self.assertIn("--projection-sizes 100000,2000000,10000000", r.stdout)
        self.assertEqual(0, self.sh("preflight", SMOKE_PROJECTION_SIZES="100000").returncode)

    def test_an_invalid_list_is_refused_in_preflight_and_nothing_reaches_a_command(self):
        for bad in ("abc", "100000,", ",100000", "100000, 200000", "0", "-5", "1.5", "100000;echo x", "$(id)", "1000000,1000001",
                    "0100000", ",".join(["1000"] * 11), "99999999999999999999"):
            for sub in ("preflight", "projection-args"):
                r = self.sh(sub, SMOKE_PROJECTION_SIZES=bad)
                self.assertEqual(2, r.returncode, (sub, bad))
                self.assertNotIn("echo x", r.stdout)
        self.assertEqual(2, self.sh("preflight", SMOKE_PROJECTION_ROWS="99999").returncode)

    def test_it_runs_on_the_standing_domain_only(self):
        r = self.sh("preflight", SMOKE_USE_EXISTING_DOMAIN="false")
        self.assertEqual(2, r.returncode)
        self.assertIn("standing domain only", r.stderr)
        r = self.sh("create", SMOKE_USE_EXISTING_DOMAIN="false")   # refused before any AWS call
        self.assertEqual(2, r.returncode)

    def test_the_results_are_named_projection(self):
        r = self.sh("scale-meta", SMOKE_INSTANCE_TYPE="m6g.large.search", SMOKE_VOLUME_GB="100")
        self.assertEqual("--scale projection --instance-type m6g.large.search --volume-gb 100\n", r.stdout)

    def test_the_main_smoke_keeps_only_the_small_projection(self):
        for scale, rows in (("medium", "250000"), ("large", "10000000")):
            r = self.sh("scale-args", SMOKE_PROJECTION_RUN="false", SMOKE_SCALE=scale, SMOKE_BULK_ROWS=rows)
            self.assertIn(f"--bulk-rows {rows} --projection-sizes 100000 ", r.stdout)
        r = self.sh("scale-args", SMOKE_PROJECTION_RUN="false", SMOKE_SCALE="off")
        self.assertEqual("--bulk-rows 100000 --projection-sizes 1000,10000,100000\n", r.stdout)   # unchanged

    def test_the_main_workflow_does_not_take_the_projection_inputs(self):
        w = workflow_text()
        for word in ("projection_sizes", "SMOKE_PROJECTION", "projection-args"):
            self.assertNotIn(word, w)

    def test_the_workflow_is_manual_only_on_the_same_environment_and_group(self):
        text = open(PROJECTION_WORKFLOW).read()
        code = "\n".join(l for l in text.splitlines() if not l.lstrip().startswith("#"))
        self.assertEqual(["workflow_dispatch"], [l.strip().rstrip(":") for l in top_level_block(text, "on") if re.match(r"^  \S", l)])
        for word in ("pull_request", "push:", "schedule", "workflow_run"):
            self.assertNotIn(word, code)
        self.assertRegex(text, r"(?m)^    environment: aws-smoke$")
        self.assertRegex(text, r"(?m)^  group: aws-smoke$")
        self.assertIn("secrets.AWS_SMOKE_ROLE_ARN", text)
        for name in ("opensearch_version", "scale_rows", "projection_sizes", "engine_heap", "data_nodes"):
            self.assertRegex(text, rf"(?m)^      {name}:$")
        self.assertRegex(text, r'scale_rows:\n(?:        .*\n)*?        default: "1000000"')

    def test_the_workflow_never_creates_or_deletes_a_domain(self):
        text = open(PROJECTION_WORKFLOW).read()
        code = "\n".join(l for l in text.splitlines() if not l.lstrip().startswith("#"))
        for word in ("smoke.sh create", "smoke.sh domain-up", "smoke.sh domain-down", "teardown.sh", "delete-domain", "create-domain",
                     "update-domain", "SMOKE_DOMAIN_CREATED"):
            self.assertNotIn(word, code)
        self.assertIn('SMOKE_USE_EXISTING_DOMAIN: "true"', code)
        self.assertIn("smoke.sh attach", code)
        self.assertIn("smoke.sh preflight", code)

    def test_the_inputs_reach_the_scripts_through_the_environment_only(self):
        text = open(PROJECTION_WORKFLOW).read()
        code = "\n".join(l for l in text.splitlines() if not l.lstrip().startswith("#"))
        for var, inp in (("SMOKE_PROJECTION_ROWS", "scale_rows"), ("SMOKE_PROJECTION_SIZES", "projection_sizes"),
                         ("SMOKE_ENGINE_HEAP", "engine_heap")):
            self.assertIn(f"{var}: ${{{{ github.event.inputs.{inp} }}}}", code)
        # an input inside a run: script would be interpolated into the command line: only job env entries and the job name may name one
        for line in code.splitlines():
            if "github.event.inputs" in line:
                self.assertRegex(line, r"^(      [A-Z_]+: |    name: )", line)

    def test_the_workflow_renews_credentials_like_the_main_smoke(self):
        code = "\n".join(l for l in open(PROJECTION_WORKFLOW).read().splitlines() if not l.lstrip().startswith("#"))
        self.assertIn("SMOKE_CREDS_FILE: /tmp/smoke-engine-creds/current.json", code)
        self.assertIn('--renew-every 15 --renew-cmd "bash docs/deploy/aws/smoke/smoke.sh assume"', code)
        self.assertNotIn("ENGINE_AWS_ACCESS_KEY_ID", code)
        # the deployer signs in again before the steps that sign as the master user after the projections
        after = code[code.index("--phase projection") if "--phase projection" in code else code.index("projection-args"):]
        self.assertLess(after.index("aws-actions/configure-aws-credentials"), after.index("--pool-stage after"))

    def test_it_runs_the_projection_phase_and_not_the_other_suites(self):
        code = "\n".join(l for l in open(PROJECTION_WORKFLOW).read().splitlines() if not l.lstrip().startswith("#"))
        self.assertIn("--phase pool --pool-stage before", code)
        self.assertIn("--phase pool --pool-stage after", code)
        self.assertIn("smoke.sh projection-args", code)
        for word in ("--feature-checks", "--mcp-cmd", "--restart-cmd", "--rerun-after-bulk", "--phase minimize", "--phase refresh"):
            self.assertNotIn(word, code)

    def test_the_projection_phase_refuses_bad_sizes_and_the_helpers_parse_them(self):
        sc = self.sc()
        self.assertEqual([100000, 1000000], sc.parse_projection_sizes("100000,1000000", 1000000))
        for bad, rows in (("", 1000000), ("1000001", 1000000), ("0", 10), ("a", 10), ("1,", 10), ("1000000", 0), (",".join(["1"] * 11), 10)):
            self.assertEqual([], sc.parse_projection_sizes(bad, rows), bad)
        with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            sc.main(["--phase", "projection", "--endpoint", "x", "--region", "us-east-2", "--bulk-rows", "1000", "--projection-sizes", "5000"])

    def test_pool_snapshot_and_result_on_a_fake_domain(self):
        sc = self.sc()

        class Dom:
            def __init__(self, w, s, cpu, heap):
                self.w, self.s, self.cpu, self.heap = w, s, cpu, heap

            def call(self, method, path, body=None):
                if path == "/_nodes/stats/thread_pool":
                    return 200, json.dumps({"nodes": {"a": {"thread_pool": {"write": {"rejected": self.w}, "search": {"rejected": self.s}}},
                                                      "b": {"thread_pool": {"write": {"rejected": 1}, "search": {"rejected": 0}}}}})
                if path == "/_nodes/stats/os,jvm":
                    return 200, json.dumps({"nodes": {"a": {"os": {"cpu": {"percent": self.cpu}}, "jvm": {"mem": {"heap_used_percent": self.heap}}},
                                                      "b": {"os": {"cpu": {"percent": 3}}, "jvm": {"mem": {"heap_used_percent": 20}}}}})
                return 404, ""
        before, after = sc.pool_snapshot(Dom(2, 5, 10, 30)), sc.pool_snapshot(Dom(9, 5, 80, 70))
        self.assertEqual({"write_rejected": 3, "search_rejected": 5, "cpu_percent_max": 10, "heap_percent_max": 30}, before)
        r = sc.pool_result(before, after)
        self.assertEqual((7, 0, 10, 80, 30, 70), (r["write_rejected_during"], r["search_rejected_during"], r["cpu_percent_before_max"],
                         r["cpu_percent_after_max"], r["heap_percent_before_max"], r["heap_percent_after_max"]))
        self.assertIsNone(sc.pool_result(after, before)["write_rejected_during"])   # a counter that went down: a node restarted
        self.assertIsNone(sc.pool_result(None, after)["write_rejected_during"])

    def test_the_pool_phase_adds_projection_pool_to_the_results_file_and_keeps_the_rest(self):
        sc = self.sc()
        d = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, d)
        path = os.path.join(d, "results.json")
        sc.new_results("projection", "m6g.large.search", 100, 1000000, "2.19", "2026-12-26", standing=True)
        sc.results["projection"].append({"target_rows": 100000, "saved_rows": 100000})
        sc.write_results(path)
        sc.new_results(None, None, None, None, "2.19", "2026-12-26")
        sc.results["projection_pool"] = {"write_rejected_during": 0, "search_rejected_during": 0, "cpu_percent_before_max": 5,
                                         "cpu_percent_after_max": 40, "heap_percent_before_max": 30, "heap_percent_after_max": 60}
        sc.write_results(path)
        with open(path) as f:
            out = json.load(f)
        self.assertEqual("projection", out["scale"])
        self.assertEqual([100000], [e["target_rows"] for e in out["projection"]])
        self.assertEqual(40, out["projection_pool"]["cpu_percent_after_max"])


class ParallelLoadStreams(unittest.TestCase):
    """docs/benchmarks/LOAD_100GB_PLAN.md, PR 1: K load requests in flight, the index's primary shards, the load sweep, checkpoints and
    part-way results. A stub engine and a stub domain count what they are sent; nothing here needs AWS."""

    class Cluster:
        """The engine and the domain in one: the engine route stores the ids of the CSV it gets, the domain counts them."""
        def __init__(self, delay=0.0, fail_on=None, lose_after=None, shards="6"):
            self.lock = threading.Lock()
            self.delay, self.fail_on, self.lose_after, self.shards = delay, fail_on, lose_after, shards
            self.docs, self.sent, self.firsts, self.inflight, self.peak, self.calls = set(), [], [], 0, 0, 0
            self.lost = 0

        def engine(self, method, url, body=None, timeout=0):
            ids = [r[0] for r in csv.reader(io.StringIO(body.decode()))][1:]
            with self.lock:
                self.calls += 1
                n = self.calls
                self.inflight += 1
                self.peak = max(self.peak, self.inflight)
                self.firsts.append(ids[0])
            try:
                time.sleep(self.delay)
                if self.fail_on == n:
                    raise urllib.error.HTTPError(url, 500, "Server Error", {}, io.BytesIO(b"java.lang.OutOfMemoryError: Java heap space"))
                with self.lock:
                    self.sent += ids
                    self.docs.update(ids)
                    if self.lose_after is not None and len(self.docs) > self.lose_after:   # the domain silently keeps fewer than it was told
                        self.lost = len(self.docs) - self.lose_after
                return {"responses": [{"successes": [1] * len(ids), "failures": []}]}
            finally:
                with self.lock:
                    self.inflight -= 1

        def domain(self):
            cluster = self

            class D(ProductionChecks.FakeDomain):
                def count(self, index, query=None):
                    return len(cluster.docs) - cluster.lost

                def call(self, method, path, body=None):
                    if "_settings" in path:
                        return 200, json.dumps({"horse": {"settings": {"index": {"number_of_shards": cluster.shards}}}})
                    return 200, "{}"
            return D()

    def sc(self):
        sc = HopExpectations().load()
        sc.rows.clear(); sc.forbidden.clear()
        sc.results.clear(); sc.new_results()
        old = dict(sc.partial)
        self.addCleanup(sc.partial.update, old)
        self.addCleanup(setattr, sc, "engine_http", sc.engine_http)
        self.addCleanup(setattr, sc, "CHECKPOINT_MIN_ROWS", sc.CHECKPOINT_MIN_ROWS)
        sc.partial.update(path=None, written=False)
        return sc

    def test_k_streams_send_every_request_exactly_once_never_more_than_k_at_a_time_with_disjoint_ids(self):
        sc = self.sc()
        c = self.Cluster(delay=0.05)
        sc.engine_http = c.engine
        sc.check_bulk_load("f", c.domain(), 120, request_rows=10, streams=3)
        self.assertEqual(12, c.calls)
        self.assertEqual(3, c.peak, "three at a time: parallel, and never a fourth")
        self.assertEqual(120, len(c.sent))
        self.assertEqual(120, len(set(c.sent)), "no id is sent twice")
        self.assertEqual({str(10_000_000 + i) for i in range(120)}, set(c.sent), "the ids are the row numbers, as with one stream")
        self.assertEqual("pass", sc.rows[0][3])
        self.assertIn(", 3 at a time", sc.rows[0][0])
        b = sc.results["bulk_load"]
        self.assertEqual((3, 12, 12, 120, 0), (b["workers"], b["requests"], b["requests_answered"], b["rows_stored"], b["failed_rows"]))
        self.assertIsNotNone(b["rows_per_second"])
        self.assertIsNotNone(b["request_seconds_p50"])
        self.assertGreaterEqual(b["request_seconds_p95"], b["request_seconds_p50"])

    def test_one_stream_sends_the_same_requests_in_the_same_order_as_before(self):
        sc = self.sc()
        c = self.Cluster()
        sc.engine_http = c.engine
        sc.check_bulk_load("f", c.domain(), 25, request_rows=10)
        self.assertEqual([str(10_000_000 + i) for i in (0, 10, 20)], c.firsts)
        self.assertEqual(1, c.peak)
        self.assertEqual(1, sc.results["bulk_load"]["workers"])
        self.assertNotIn("checkpoints", sc.results["bulk_load"])
        self.assertNotIn("shards", sc.results["bulk_load"], "no shard count asked, none recorded")
        self.assertEqual(["pass", "info"], [r[3] for r in sc.rows if not r[0].startswith("size on disk")])

    def test_a_failed_request_stops_new_ones_lets_those_in_flight_end_and_leaves_no_rate(self):
        sc = self.sc()
        c = self.Cluster(delay=0.05, fail_on=2)
        sc.engine_http = c.engine
        sc.check_bulk_load("f", c.domain(), 400, request_rows=10, streams=4)
        self.assertLessEqual(c.calls, 8, "no new request once one failed: only those in flight, plus what was taken before the failure was seen")
        self.assertLess(c.calls, 40)
        self.assertEqual(0, c.inflight)
        b = sc.results["bulk_load"]
        self.assertIsNone(b["rows_per_second"])
        self.assertIsNone(b["seconds"])
        self.assertIn("HTTP 500: java.lang.OutOfMemoryError", b["error"])
        self.assertRegex(b["error"], r"^request \d+ of 40 \(10 rows, after \d+ s\)")
        self.assertEqual(c.calls - 1, b["requests_answered"])
        self.assertEqual("FAIL", sc.rows[0][3])
        self.assertEqual(10 * b["requests_answered"], b["rows_stored"], "the answered rows are all in the domain")

    def test_the_shards_asked_for_are_read_back_from_the_domain_and_a_different_count_fails(self):
        sc = self.sc()
        c = self.Cluster(shards="6")
        sc.engine_http = c.engine
        sc.check_bulk_load("f", c.domain(), 20, request_rows=10, streams=2, shards=6)
        self.assertEqual(6, sc.results["bulk_load"]["shards"])
        self.assertEqual(["pass"], [r[3] for r in sc.rows if r[0].startswith("primary shards")])
        sc.rows.clear()
        c2 = self.Cluster(shards="1")
        sc.engine_http = c2.engine
        sc.check_bulk_load("f", c2.domain(), 20, request_rows=10, shards=6)
        self.assertEqual(["FAIL"], [r[3] for r in sc.rows if r[0].startswith("primary shards")])
        self.assertEqual(1, sc.results["bulk_load"]["shards"])

    def test_segments_end_at_the_checkpoint_percents_and_a_small_load_is_one_segment(self):
        sc = self.sc()
        self.assertEqual([100], sc.segment_bounds(100, 1_000_000, (10, 50, 100)))
        self.assertEqual([10, 50, 100], sc.segment_bounds(100, sc.CHECKPOINT_MIN_ROWS, (10, 50, 100)))
        self.assertEqual([1, 3, 5], sc.segment_bounds(5, sc.CHECKPOINT_MIN_ROWS, (10, 50, 100)), "rounded up, never past the last request")
        self.assertEqual([4], sc.segment_bounds(4, sc.CHECKPOINT_MIN_ROWS, ()))
        self.assertEqual([10, 50], sc.parse_percents("10,50"))
        for bad in ("", "0", "101", "50,10", "10,10", "a", "10;50", "1000"):
            self.assertIsNone(sc.parse_percents(bad), bad)

    def test_a_checkpoint_reconciles_the_domains_count_and_writes_the_results_so_far(self):
        sc = self.sc()
        sc.CHECKPOINT_MIN_ROWS = 20
        d = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, d)
        path = os.path.join(d, "results.json")
        sc.partial["path"] = path
        c = self.Cluster()
        seen = []
        real = sc.save_partial
        sc.save_partial = lambda: (real(), seen.append(json.load(open(path))["bulk_load"].get("requests_answered")))
        self.addCleanup(setattr, sc, "save_partial", real)
        sc.engine_http = c.engine
        sc.check_bulk_load("f", c.domain(), 100, request_rows=10, streams=2, percents=(10, 50, 100))
        cps = sc.results["bulk_load"]["checkpoints"]
        self.assertEqual([1, 5], [x["requests_answered"] for x in cps])
        self.assertEqual([10, 50], [x["rows_stored"] for x in cps])
        self.assertTrue(all(x["reconciled"] for x in cps))
        self.assertEqual(2 + 1, len(seen), "written at each checkpoint and at the end of the load")
        with open(path) as f:
            on_disk = json.load(f)
        self.assertTrue(on_disk["partial"])
        self.assertEqual(10, on_disk["bulk_load"]["requests_answered"])
        self.assertEqual(2, len([r for r in sc.rows if r[0].startswith("bulk load checkpoint")]))

    def test_a_count_that_differs_from_the_rows_answered_stops_the_load_and_the_part_way_file_says_so(self):
        sc = self.sc()
        sc.CHECKPOINT_MIN_ROWS = 20
        d = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, d)
        path = os.path.join(d, "results.json")
        sc.partial["path"] = path
        c = self.Cluster(lose_after=30)
        sc.engine_http = c.engine
        sc.check_bulk_load("f", c.domain(), 100, request_rows=10, percents=(10, 50, 100))
        b = sc.results["bulk_load"]
        self.assertEqual(5, b["requests_answered"], "stopped at the 50% checkpoint, not run on to the end")
        self.assertIn("the domain holds", b["error"])
        self.assertIsNone(b["rows_per_second"])
        self.assertEqual(["pass", "FAIL"], [r[3] for r in sc.rows if r[0].startswith("bulk load checkpoint")])
        with open(path) as f:
            self.assertTrue(json.load(f)["partial"])

    def test_a_cut_off_run_leaves_a_valid_results_file_and_the_final_write_replaces_it_without_doubling_the_counts(self):
        sc = self.sc()
        d = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, d)
        path = os.path.join(d, "results.json")
        sc.partial["path"] = path
        sc.add("first check", "-", "x", True)
        sc.save_partial()
        with open(path) as f:
            cut = json.load(f)
        self.assertTrue(cut["partial"])
        self.assertEqual(1, cut["checks"]["passed"])
        self.assertEqual(sc.RESULTS_SCHEMA_VERSION, cut["schema_version"])
        sc.add("second check", "-", "y", True)
        sc.finish_results(types.SimpleNamespace(results_json=path))
        with open(path) as f:
            final = json.load(f)
        self.assertNotIn("partial", final)
        self.assertEqual(2, final["checks"]["passed"])

    def test_a_results_file_another_phase_wrote_is_never_replaced_by_a_part_way_write(self):
        sc = self.sc()
        d = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, d)
        path = os.path.join(d, "results.json")
        with open(path, "w") as f:
            f.write('{"schema_version": 1, "scale": "earlier"}')
        sc.partial["path"] = path
        sc.save_partial()
        with open(path) as f:
            self.assertEqual("earlier", json.load(f)["scale"])

    def test_the_sweep_loads_each_stream_count_into_one_index_with_continuing_ids_and_reconciles_each_step(self):
        sc = self.sc()
        c = self.Cluster(delay=0.01)
        sc.engine_http = c.engine
        sc.check_load_sweep("f", c.domain(), 40, request_rows=5, shards=6)
        sweep = sc.results["load_sweep"]
        self.assertEqual([1, 2, 4, 8], [s["streams"] for s in sweep["steps"]])
        self.assertEqual(160, len(c.sent))
        self.assertEqual(160, len(set(c.sent)), "no id is used by two steps or two streams")
        self.assertEqual(160, len(c.docs))
        for s in sweep["steps"]:
            self.assertEqual((40, 8, 8, 0, 40, True), (s["rows"], s["requests"], s["requests_answered"], s["failed_rows"], s["rows_stored"], s["count_reconciled"]), s)
            self.assertIsNotNone(s["rows_per_second"])
            self.assertIsNotNone(s["request_seconds_p95"])
            self.assertIsNone(s["engine_cpu_percent"], "the harness does not sample the engine: not measured, never invented")
            self.assertEqual(["engine_cpu_percent", "engine_heap_percent"], s["not_measured"])
            self.assertIsNone(s["domain_cpu_percent_after"], "the stub domain answered nothing about CPU")
        self.assertEqual(8, c.peak)
        self.assertEqual(160, sc.results["bulk_rows"])
        self.assertEqual(6, sweep["shards"])

    def test_a_failed_sweep_step_ends_the_sweep_with_no_rate_and_no_go_or_no_go(self):
        sc = self.sc()
        c = self.Cluster(fail_on=10)   # the first step has 8 requests: the second step's second request
        sc.engine_http = c.engine
        sc.check_load_sweep("f", c.domain(), 40, request_rows=5)
        steps = sc.results["load_sweep"]["steps"]
        self.assertEqual([1, 2], [s["streams"] for s in steps])
        self.assertIsNotNone(steps[0]["rows_per_second"])
        self.assertIsNone(steps[1]["rows_per_second"])
        self.assertIn("HTTP 500", steps[1]["error"])
        self.assertIsNone(sc.results["load_sweep"]["go"], "neither the 4 nor the 8 stream step has a speed: not measured")

    def test_go_needs_four_or_eight_streams_at_90000_rows_a_second_with_no_failed_row_and_a_matching_count(self):
        sc = self.sc()
        def step(streams, rate, failed=0, ok=True):
            return {"streams": streams, "rows_per_second": rate, "failed_rows": failed, "count_reconciled": ok}
        self.assertTrue(sc.sweep_go([step(1, 30000), step(4, 90000), step(8, 50000)]))
        self.assertTrue(sc.sweep_go([step(8, 120000)]))
        self.assertFalse(sc.sweep_go([step(1, 30000), step(4, 89999), step(8, 89999)]))
        self.assertFalse(sc.sweep_go([step(4, 200000, failed=1), step(8, 200000, ok=False)]))
        self.assertFalse(sc.sweep_go([step(2, 500000), step(4, 40000)]), "two streams do not decide it")
        self.assertIsNone(sc.sweep_go([step(1, 30000), step(2, 50000)]))
        self.assertIsNone(sc.sweep_go([step(4, None), step(8, None)]))

    def test_the_projection_filter_gets_finer_when_the_load_is_over_1000_times_the_target(self):
        sc = self.sc()
        q = lambda w: f"MATCH (h:Horse) WHERE {w} RETURN *"
        self.assertEqual(q("h.distance < 50"), sc.projection_query(1000, 20000))
        self.assertEqual(q("h.distance < 1"), sc.projection_query(100000, 100_000_000), "exactly 0.1%: the filter alone is enough")
        self.assertEqual(q("h.distance < 1 AND h.weight < 101"), sc.projection_query(10, 20000), "every 2,000th row: exactly 10 of 20,000")
        self.assertEqual(q("h.distance < 1 AND h.maxSpeed < 11"), sc.projection_query(5, 20000), "every 3,000th row: 7 rows, never fewer than asked")
        self.assertEqual(q("h.distance < 1 AND h.weight < 101 AND h.maxSpeed < 11"), sc.projection_query(100000, 1_400_000_000), "233,334 rows: the finest, still over")
        self.assertEqual(q("h.distance < 1"), sc.projection_query(10_000_000, 14_000_000_001), "the finer ones would keep fewer than asked")
        self.assertEqual(q("h.distance < 1000"), sc.projection_query(1_400_000_000, 1_400_000_000))
        self.assertNotIn("LIMIT", sc.projection_query(10, 20000), "the projection cursors refuse a LIMIT")
        # the generated rows really are every 2,000th / 3,000th / 6,000th for those filters
        rows = range(12000)
        pick = lambda f: sum(1 for i in rows if f(i))
        self.assertEqual(6, pick(lambda i: i % 1000 < 1 and 100 + i % 400 < 101))
        self.assertEqual(4, pick(lambda i: i % 1000 < 1 and 10 + i % 30 < 11))
        self.assertEqual(2, pick(lambda i: i % 1000 < 1 and 100 + i % 400 < 101 and 10 + i % 30 < 11))

    def test_the_sweep_phase_runs_init_and_the_sweep_only_and_the_arguments_are_checked(self):
        sc = self.sc()
        ran = []
        orig = (sc.init_engine, sc.check_load_sweep, sc.check_bulk_load, sc.check_projection_scale, sc.write_summary)
        sc.init_engine = lambda fuse: ran.append("init")
        sc.check_load_sweep = lambda fuse, domain, rows, request_rows, shards=None: ran.append(("sweep", rows, request_rows, shards))
        sc.check_bulk_load = lambda *a, **k: ran.append("load")
        sc.check_projection_scale = lambda *a, **k: ran.append("projection")
        sc.write_summary = lambda *a, **k: None
        try:
            base = ["--phase", "projection", "--local-opensearch", "http://127.0.0.1:1"]
            self.assertEqual(0, sc.main(base + ["--bulk-rows", "10000000", "--bulk-request-rows", "250000", "--load-sweep", "--index-shards", "6"]))
            self.assertEqual(["init", ("sweep", 10000000, 250000, 6)], ran)
            ran.clear()
            self.assertEqual(0, sc.main(base + ["--bulk-rows", "1000", "--projection-sizes", "100", "--load-streams", "4"]))
            self.assertEqual(["init", "load", "projection"], ran)
            for bad in (["--load-streams", "0"], ["--load-streams", "9"], ["--index-shards", "0"], ["--index-shards", "25"],
                        ["--load-checkpoints", "50,10"]):
                with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit, msg=str(bad)):
                    sc.main(base + ["--bulk-rows", "1000", "--projection-sizes", "100"] + bad)
            with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit, msg="a sweep outside the projection phase"):
                sc.main(["--local-opensearch", "http://127.0.0.1:1", "--bulk-rows", "1000", "--load-sweep"])
        finally:
            sc.init_engine, sc.check_load_sweep, sc.check_bulk_load, sc.check_projection_scale, sc.write_summary = orig
