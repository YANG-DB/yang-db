#!/usr/bin/env python3
"""Tests for the AWS smoke test (.github/workflows/aws-smoke.yml, docs/deploy/aws/smoke/). None needs AWS.

The workflow creates an Amazon OpenSearch Service domain, which costs money, so the first group pins that it can only
be started by hand, needs the approved environment, and always deletes the domain. The rest run the scripts against a
fake `aws` command and a local stub server.

    python3 -m unittest discover -s .github/scripts -p 'test_aws_smoke.py'
"""
import http.server, os, re, shutil, stat, subprocess, sys, tempfile, threading, unittest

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
