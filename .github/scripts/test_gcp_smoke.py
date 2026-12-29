#!/usr/bin/env python3
"""Offline tests of the GCP smoke test (docs/deploy/gcp/smoke): no Google Cloud, no cluster. gke.sh runs with a fake gcloud
and a fake kubectl on the PATH that write down every call.

    python3 -m unittest discover -s .github/scripts -p 'test_gcp_smoke.py'
"""
import base64, shlex, http.server, importlib.util, json, os, re, shutil, subprocess, sys, tempfile, threading, time, unittest, urllib.request

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
SMOKE = os.path.join(ROOT, "docs", "deploy", "gcp", "smoke")
GKE = os.path.join(SMOKE, "gke.sh")

FAKE = r'''#!/usr/bin/env bash
echo "$(basename "$0") $*" >> "$CALLS"
case "$*" in *"apply -f -"*) cat >> "$CALLS.stdin" ;; esac   # the manifest the script sends
case "$*" in *"exec -i"*) cat > /dev/null ;; *"get pod"*jsonpath*) echo client-pod ;; esac
[ "$(basename "$0")" = gcloud ] || { [ -z "${FAIL_ON:-}" ] || [[ "$*" != *"$FAIL_ON"* ]] || exit 1; exit 0; }
case "$*" in
    *"clusters list"*resourceLabels*) echo "${LABEL:-}" ;;
    *"clusters list"*) echo "${EXISTING:-}" ;;
    *"clusters describe"*) [ -n "${EXISTING:-}" ] ;;
    *"disks list"*) echo "${DISKS:-}" ;;
    *"describe"*) echo "{\"quotas\": [{\"metric\": \"N2_CPUS\", \"limit\": ${N2:-8}, \"usage\": 0}]}" ;;
esac
'''


def load(name):
    spec = importlib.util.spec_from_file_location(name, os.path.join(SMOKE, name + ".py"))
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m


class GkeScript(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.dir)
        with open(os.path.join(self.dir, "sleep"), "w") as f:   # the polling of the checks does not wait
            f.write("#!/bin/sh\n")
        os.chmod(os.path.join(self.dir, "sleep"), 0o755)
        for tool in ("gcloud", "kubectl", "gke-gcloud-auth-plugin", "nohup"):
            path = os.path.join(self.dir, tool)
            with open(path, "w") as f:
                f.write(FAKE)
            os.chmod(path, 0o755)

    def run_script(self, command, script=GKE, **env):
        calls = os.path.join(self.dir, "calls")
        open(calls, "w").close()
        open(calls + ".stdin", "w").close()
        base = {k: v for k, v in os.environ.items() if k not in ("GCP_PROJECT", "KUBE_CONTEXT", "KUBECONFIG")}
        r = subprocess.run(["bash", script, command], capture_output=True, text=True, timeout=120, stdin=subprocess.DEVNULL,
                           env={**base, "PATH": self.dir + os.pathsep + os.environ["PATH"], "CALLS": calls, "TMPDIR": self.dir, **env})
        with open(calls) as f:
            return r, f.read().splitlines()

    def test_without_a_project_nothing_is_called(self):
        for command in ("preflight", "up", "deploy", "checks", "down", "run"):
            r, calls = self.run_script(command)
            self.assertNotEqual(0, r.returncode, command)
            self.assertIn("set GCP_PROJECT", r.stderr, command)
            self.assertEqual([], calls, command)

    def test_every_gcloud_call_that_reaches_the_cloud_names_the_project(self):
        for command in ("up", "down"):
            _, calls = self.run_script(command, GCP_PROJECT="trial-1", EXISTING="yangdb-smoke", LABEL="yangdb-smoke")
            cloud = [c for c in calls if c.startswith("gcloud") and "config get-value" not in c]
            self.assertTrue(cloud, command)
            for c in cloud:
                self.assertIn("--project trial-1", c)

    def test_up_creates_a_labelled_cluster_after_the_quota_check(self):
        r, calls = self.run_script("up", GCP_PROJECT="trial-1")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("clusters create yangdb-smoke", calls[-1])
        self.assertIn("--labels purpose=yangdb-smoke", calls[-1])

    def test_up_creates_nothing_when_the_quota_is_too_small(self):
        r, calls = self.run_script("up", GCP_PROJECT="trial-1", N2="4")
        self.assertNotEqual(0, r.returncode)
        self.assertFalse([c for c in calls if "clusters create" in c])

    def test_down_leaves_a_cluster_without_the_label_alone(self):
        r, calls = self.run_script("down", GCP_PROJECT="trial-1", EXISTING="yangdb-smoke")
        self.assertNotEqual(0, r.returncode)
        self.assertIn("not deleting it", r.stderr)
        self.assertFalse([c for c in calls if "delete" in c])

    def test_down_deletes_the_namespace_before_the_cluster(self):
        r, calls = self.run_script("down", GCP_PROJECT="trial-1", EXISTING="yangdb-smoke", LABEL="yangdb-smoke")
        self.assertEqual(0, r.returncode, r.stderr)
        deletes = [c for c in calls if " delete " in c]
        self.assertEqual(["kubectl", "gcloud"], [c.split()[0] for c in deletes])
        self.assertIn("nothing of the smoke test is left", r.stdout)

    def test_down_fails_and_names_the_disks_that_are_left(self):
        r, _ = self.run_script("down", GCP_PROJECT="trial-1", DISKS="pvc-1 us-central1-a 50")
        self.assertNotEqual(0, r.returncode)
        self.assertIn("pvc-1", r.stderr)

    def test_run_deletes_the_cluster_when_a_step_fails(self):
        r, calls = self.run_script("run", GCP_PROJECT="trial-1", LABEL="yangdb-smoke", FAIL_ON="rollout status")
        self.assertNotEqual(0, r.returncode)
        self.assertTrue([c for c in calls if "clusters create" in c])
        self.assertTrue([c for c in calls if "clusters delete yangdb-smoke" in c])

    def test_run_cleans_up_without_the_executable_bit(self):
        copy = os.path.join(self.dir, "docs", "deploy", "gcp", "smoke")
        shutil.copytree(SMOKE, copy, ignore=shutil.ignore_patterns("__pycache__", "._*"))
        os.chmod(os.path.join(copy, "gke.sh"), 0o644)
        r, calls = self.run_script("run", script=os.path.join(copy, "gke.sh"), GCP_PROJECT="trial-1", LABEL="yangdb-smoke",
                                   FAIL_ON="create namespace")
        self.assertNotEqual(0, r.returncode)
        self.assertTrue([c for c in calls if "clusters delete yangdb-smoke" in c], r.stderr)

    def test_run_refuses_an_existing_cluster_and_keeps_it(self):
        r, calls = self.run_script("run", GCP_PROJECT="trial-1", EXISTING="yangdb-smoke", LABEL="yangdb-smoke")
        self.assertNotEqual(0, r.returncode)
        self.assertFalse([c for c in calls if "create" in c or "delete" in c])

    def test_the_script_has_valid_bash_syntax(self):
        r = subprocess.run(["bash", "-n", GKE], capture_output=True, text=True)
        self.assertEqual(0, r.returncode, r.stderr)

    def test_a_delay_outside_0_to_270_is_refused_before_any_call(self):
        for bad in ("-1", "271", "1.5", "abc", "07", "9999"):
            r, calls = self.run_script("down", GCP_PROJECT="trial-1", DELAY_MINUTES=bad)
            self.assertEqual(2, r.returncode, bad)
            self.assertIn("DELAY_MINUTES must be a whole number from 0 to 270", r.stderr, bad)
            self.assertEqual([], calls, bad)

    def test_the_delay_bounds_are_accepted(self):
        for ok in ("0", "1", "99", "100", "269", "270"):
            r, _ = self.run_script("down", GCP_PROJECT="trial-1", DELAY_MINUTES=ok)
            self.assertNotIn("DELAY_MINUTES must", r.stderr, ok)

    def test_down_with_a_delay_deletes_nothing_now_and_hands_over_to_a_detached_process(self):
        r, calls = self.run_script("down", GCP_PROJECT="trial-1", EXISTING="yangdb-smoke", LABEL="yangdb-smoke", DELAY_MINUTES="30")
        self.assertEqual(0, r.returncode, r.stderr)
        for _ in range(50):  # the fake nohup is a background job: wait for its line
            if calls:
                break
            time.sleep(0.1)
            with open(os.path.join(self.dir, "calls")) as f:
                calls = f.read().splitlines()
        self.assertEqual(1, len(calls), calls)
        self.assertTrue(calls[0].startswith("nohup bash -c"), calls)
        self.assertIn(" bash 30 trial-1 us-central1-a yangdb-smoke ", calls[0])
        self.assertFalse([c for c in calls if c.startswith("gcloud") or c.startswith("kubectl")])
        self.assertIn("deleted in 30 minutes", r.stdout)

    def test_down_with_a_delay_still_needs_the_project(self):
        r, calls = self.run_script("down", DELAY_MINUTES="30")
        self.assertNotEqual(0, r.returncode)
        self.assertEqual([], calls)

    def test_run_deletes_at_once_even_when_a_delay_is_set(self):
        r, calls = self.run_script("run", GCP_PROJECT="trial-1", LABEL="yangdb-smoke", FAIL_ON="rollout status", DELAY_MINUTES="30")
        self.assertIn("does not apply to run", r.stderr)
        self.assertTrue([c for c in calls if "clusters delete yangdb-smoke" in c])
        self.assertFalse([c for c in calls if c.startswith("nohup")])

    def test_with_a_kube_context_deploy_calls_no_gcloud(self):
        r, calls = self.run_script("deploy", KUBE_CONTEXT="kind-x")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertFalse([c for c in calls if c.startswith("gcloud")])
        self.assertTrue(all("--context kind-x -n yangdb-smoke" in c for c in calls), calls)

    def test_up_to_2000000_rows_the_engine_keeps_the_images_budgets(self):
        for rows in ("1000000", "2000000"):
            r, calls = self.run_script("deploy", KUBE_CONTEXT="kind-x", BULK_ROWS=rows)
            self.assertEqual(0, r.returncode, r.stderr)
            self.assertEqual([], [c for c in self.applied(calls) if re.search(r"maxNodes|timeoutMs|default_search_size", c)], rows)

    def test_above_2000000_rows_the_budgets_are_raised_as_on_aws(self):
        for rows, want in (("2000001", (5000000, 680000, 10000000)), ("10000000", (20000000, 3400000, 20000000))):
            r, calls = self.run_script("deploy", KUBE_CONTEXT="kind-x", BULK_ROWS=rows)
            self.assertEqual(0, r.returncode, r.stderr)
            conf = "\n".join(self.applied(calls))
            self.assertIn(f"fuse.traversal.budget.maxNodes = {want[0]}", conf, rows)
            self.assertIn(f"fuse.traversal.budget.timeoutMs = {want[1]}", conf, rows)
            self.assertIn(f"opensearch.default_search_size = {want[2]}", conf, rows)
            self.assertNotIn("__", conf.replace("__NODE", ""))

    def test_the_formulas_are_those_of_the_aws_smoke(self):
        aws = subprocess.run(["bash", "-c", "SCALE=large BULK_ROWS=10000000 LOAD_TOTAL_ROWS=10000000 MAX_SEARCH_SIZE=2147483647; eval \"$(sed -n '/^budget_overrides() {/,/^}/p' "
                              + shlex.quote(os.path.join(ROOT, "docs/deploy/aws/smoke/smoke.sh")) + ")\"; budget_overrides"],
                             capture_output=True, text=True).stdout.strip()
        gcp = subprocess.run(["bash", "-c", "BULK_ROWS=10000000; eval \"$(sed -n '/^budget_overrides() {/,/^}/p' " + shlex.quote(GKE) + ")\"; budget_overrides"],
                             capture_output=True, text=True).stdout.strip()
        self.assertEqual("maxNodes=20000000 timeoutMs=3400000 opensearch.default_search_size=20000000", aws)
        self.assertEqual(aws, gcp)

    def test_more_than_10000000_rows_or_a_bad_number_is_refused_before_any_call(self):
        for rows in ("10000001", "100000000", "abc", "0", "-5", "1e7"):
            r, calls = self.run_script("deploy", GCP_PROJECT="trial-1", BULK_ROWS=rows)
            self.assertEqual(2, r.returncode, rows)
            self.assertIn("BULK_ROWS", r.stderr)
            self.assertEqual([], calls, rows)

    def test_checks_pass_the_budgets_to_the_client_only_above_2000000_rows(self):
        for rows, expect in (("2000000", False), ("10000000", True)):
            r, calls = self.run_script("checks", KUBE_CONTEXT="kind-x", BULK_ROWS=rows, OUT=os.path.join(self.dir, "out"), CHECK_MINUTES="0")
            run = [c for c in calls if "run_checks.py" in c]
            self.assertTrue(run, rows)
            self.assertEqual(expect, "--engine-budget maxNodes=20000000,timeoutMs=3400000,opensearch.default_search_size=20000000" in run[0], rows)
            self.assertIn(f"--bulk-rows {rows}", run[0])

    def applied(self, calls):
        """The lines of the manifest the script applied (the fake kubectl keeps what it was sent on stdin)."""
        with open(os.path.join(self.dir, "calls.stdin")) as f:
            return f.read().splitlines()

    def test_the_files_sent_to_the_client_are_enough_for_the_checks(self):
        with open(GKE) as f:
            listed = re.search(r"git ls-files -z (.*?)\| COPYFILE", f.read(), re.S).group(1).replace("\\\n", " ").split()
        files = subprocess.run(["git", "ls-files", "-z", *listed], cwd=ROOT, capture_output=True, text=True, check=True).stdout
        work = os.path.join(self.dir, "work")
        for name in files.strip("\0").split("\0"):
            os.makedirs(os.path.dirname(os.path.join(work, name)), exist_ok=True)
            shutil.copy(os.path.join(ROOT, name), os.path.join(work, name))
        code = """import os, sys
sys.path.insert(0, "docs/deploy/gcp/smoke")
import run_checks, doc_queries, smoke_checks, load_tutorial
sys.path.insert(0, doc_queries.FRAUD_DIR)
import fraud_data, fraud_queries, load_fraud
for path in (load_tutorial.CSV_DIR, load_tutorial.ONTOLOGY, load_fraud.ONTOLOGY, "docs/examples/fraud/data.js"):
    assert os.path.exists(path), path
"""
        r = subprocess.run([sys.executable, "-c", code], cwd=work, capture_output=True, text=True)
        self.assertEqual(0, r.returncode, r.stderr)


class Manifest(unittest.TestCase):
    def text(self):
        with open(os.path.join(ROOT, "docs", "deploy", "gcp", "yangdb-gke.yaml")) as f:
            return f.read()

    def test_the_script_fills_in_every_placeholder(self):
        with open(GKE) as f:
            script = f.read()
        names = set(re.findall(r"__[A-Z_]+__", self.text()))
        self.assertTrue(names)
        for name in names:
            self.assertIn(f"s|{name}|", script)

    def test_nothing_is_reachable_from_outside(self):
        self.assertNotRegex(self.text(), r"LoadBalancer|NodePort|kind: Ingress\b|hostPort|hostNetwork")

    def test_the_init_container_needs_no_sysctl_program(self):
        self.assertNotRegex(self.text(), r"command: \[sysctl")
        self.assertIn("/proc/sys/vm/max_map_count", self.text())


class Results(unittest.TestCase):
    FOLDER = os.path.join(ROOT, "docs", "benchmarks", "gcp")

    def test_the_result_file_names_no_project_or_address(self):
        with open(os.path.join(ROOT, "benchmarks", "report", "benchmark_report.py")) as f:
            forbidden = re.findall(r'r"((?:[^"])+)"', re.search(r"^FORBIDDEN = (.*)$", f.read(), re.M).group(1))
        self.assertTrue(forbidden)
        for name in [n for n in os.listdir(self.FOLDER) if n.endswith(".json") and not n.startswith("._")]:
            with open(os.path.join(self.FOLDER, name)) as f:
                text = f.read()
            for pattern in forbidden + ["yang-db-graph"]:
                self.assertIsNone(re.search(pattern, text), f"{name}: {pattern}")

    def test_the_page_shows_the_numbers_of_the_file(self):
        with open(os.path.join(self.FOLDER, "gke-1m.json")) as f:
            r = json.load(f)
        with open(os.path.join(self.FOLDER, "README.md")) as f:
            page = f.read()
        self.assertEqual((0, 0), (r["checks"]["failed"], r["fraud"]["failed"]))
        self.assertIn(f"{r['bulk_load']['rows_per_second']:,} rows per second", page)
        for name, v in r["latency_ms_with_bulk_rows"].items():
            self.assertIn(f"| {name} | {v['p50']:,} ms | {v['p95']:,} ms | {v['runs']} |", page)


class Quota(unittest.TestCase):
    q = load("quota_check")

    def test_the_family_picks_the_cpu_quota(self):
        self.assertEqual(6, self.q.needs("n2-standard-2", 3, 140)["N2_CPUS"])
        self.assertEqual(12, self.q.needs("e2-standard-4", 3, 140)["CPUS"])
        with self.assertRaises(ValueError):
            self.q.needs("e2-medium", 3, 140)

    def test_usage_counts_and_an_unlisted_quota_passes(self):
        rows = {r[0]: r[3] for r in self.q.check([{"metric": "CPUS", "limit": 8, "usage": 3}], {"CPUS": 6, "SSD_TOTAL_GB": 140})}
        self.assertEqual({"CPUS": False, "SSD_TOTAL_GB": True}, rows)


class RestartEngine(unittest.TestCase):
    def test_it_waits_until_the_old_pod_is_gone(self):
        calls, lists = [], [["a"], ["a"], ["a", "b"], ["b"]]

        def api(method, path):
            calls.append((method, path))
            return {"items": [{"metadata": {"uid": u, "name": "pod-" + u}} for u in lists.pop(0)]} if method == "GET" else {}
        self.assertEqual(1, load("restart_engine").restart(api, "ns", sleep=lambda s: None))
        self.assertEqual([("DELETE", "/api/v1/namespaces/ns/pods/pod-a")], [c for c in calls if c[0] == "DELETE"])
        self.assertEqual([], lists)

    def test_no_engine_pod_is_an_error(self):
        with self.assertRaises(RuntimeError):
            load("restart_engine").restart(lambda m, p: {"items": []}, "ns")


class SignIn(unittest.TestCase):
    def server(self):
        seen = []

        class H(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                seen.append(self.headers.get("Authorization"))
                self.send_response(200); self.end_headers(); self.wfile.write(b"{}")

            def log_message(self, *a):
                pass
        srv = http.server.HTTPServer(("127.0.0.1", 0), H)
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        self.addCleanup(srv.server_close)
        self.addCleanup(srv.shutdown)
        return f"http://127.0.0.1:{srv.server_address[1]}", seen

    def test_only_opensearch_gets_the_password(self):
        self.addCleanup(urllib.request.install_opener, None)
        opensearch, at_opensearch = self.server()
        engine, at_engine = self.server()
        load("run_checks").sign_in(opensearch, "admin", "pw")
        urllib.request.urlopen(opensearch + "/person/_count").close()
        urllib.request.urlopen(engine + "/fuse/health").close()
        self.assertEqual(["Basic " + base64.b64encode(b"admin:pw").decode()], at_opensearch)
        self.assertEqual([None], at_engine)

    def test_results_get_the_cloud_and_the_fraud_outcome(self):
        with tempfile.TemporaryDirectory() as d:
            path = os.path.join(d, "r.json")
            with open(path, "w") as f:
                json.dump({"scale": "gke"}, f)
            args = type("A", (), dict(provider="gcp", service="s", zone="z", machine_type="n2-standard-2", nodes=3))
            load("run_checks").add_results(path, args, {"failed": 0, "seconds": 1.0})
            with open(path) as f:
                r = json.load(f)
        self.assertEqual(("gke", "gcp", 0), (r["scale"], r["cloud"]["provider"], r["fraud"]["failed"]))


if __name__ == "__main__":
    unittest.main()
