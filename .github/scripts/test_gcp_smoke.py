#!/usr/bin/env python3
"""Offline tests of the GCP smoke test (docs/deploy/gcp/smoke): no Google Cloud, no cluster. gke.sh runs with a fake gcloud
and a fake kubectl on the PATH that write down every call.

    python3 -m unittest discover -s .github/scripts -p 'test_gcp_smoke.py'
"""
import base64, shlex, http.server, importlib.util, json, os, re, shutil, subprocess, sys, tempfile, threading, time, unittest, urllib.request
from unittest import mock

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
SMOKE = os.path.join(ROOT, "docs", "deploy", "gcp", "smoke")
GKE = os.path.join(SMOKE, "gke.sh")
MAX_ROWS = 100000000   # the most BULK_ROWS gke.sh takes
SIZE_PLAN = os.path.join(ROOT, "docs", "deploy", "aws", "smoke", "size_plan.py")

# What the fake kubectl answers when gke.sh saves the pods' state (capture_state). FAIL_STATE makes every one of these calls fail. The text holds
# a project id, an account, a 12-digit number and an address: all four must be masked in what lands in OUT.
STATE = r'''case "$*" in
    *"get pods -o name"* | *"get pods -o wide"* | *describe* | *"get events"* | *"top pods"* | *"logs deployment/yangdb --previous"*)
        [ -z "${FAIL_STATE:-}" ] || exit 1 ;;
esac
case "$*" in
    *"get pods -o name"*) echo pod/yangdb-0 ;;
    *"get pods -o wide"*) echo "yangdb-0  1/1  Running  3  10.8.1.7  node-of-proj-seven" ;;
    *describe*) printf 'Name: yangdb-0\nAnnotations: ignored\nContainers:\n  yangdb:\n    Last State: Terminated\n      Reason: OOMKilled\n      Exit Code: 137\n    Restart Count: 3\nConditions:\nEvents:\n  Killed by admin@example.com in proj-seven account 123456789012\n' ;;
    *"get events"*) echo "5m Warning OOMKilling node/node-of-proj-seven Memory cgroup out of memory" ;;
    *"top pods"*) echo "yangdb-0  900m  3500Mi" ;;
    *"logs deployment/yangdb --previous"*) echo "previous log of the engine, 10.8.1.7" ;;
esac
'''

FAKE = r'''#!/usr/bin/env bash
echo "$(basename "$0") $*" >> "$CALLS"
if [ "$(basename "$0")" = kubectl ]; then
'''+STATE+r'''fi
case "$*" in *"apply -f -"*) cat >> "$CALLS.stdin" ;; esac   # the manifest the script sends
case "$*" in *"cat /work/checks.log"*) printf '%s\n' "${CHECKS_LOG:-}" ;; esac   # what the client pod's log holds
case "$*" in *"test -f /work/checks.log"*) [ -n "${FAKE_UNREACH:-}" ] || { [ -z "${FAKE_NO:-}" ] && echo yes || echo no; } ;; esac   # FAKE_UNREACH: no answer at all
case "$*" in *"get pod"*range*) printf '%s\n' "${POD_LIST-client-pod Running}" ;; esac   # the client pod by label (POD_LIST="" is no pod)
case "$*" in *"get deployment"*image*) echo "${DEPLOYED:-$DEFAULT_IMAGE}" ;; *"exec -i"*) cat > /dev/null ;; *"get pod"*jsonpath*) [[ "$*" == *range* ]] || echo client-pod ;; esac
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
        image = "ghcr.io/yang-db/yang.db:" + ("0.22.0" if env.get("AGG_BENCH") == "1" else "0.20.0")   # what deploy starts with the same settings
        env = {"DEFAULT_IMAGE": env.get("ENGINE_IMAGE", image), "OUT": os.path.join(self.dir, "default-out"), **env}   # never the folder of the working directory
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
        aws = os.path.join(self.dir, "docs", "deploy", "aws", "smoke")   # preflight's disk check runs the AWS smoke's size_plan.py
        os.makedirs(aws)
        shutil.copy(SIZE_PLAN, aws)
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
        for rows, want in (("2000001", (5000000, 680000, 10000000)), ("10000000", (20000000, 3400000, 20000000)),
                           ("100000000", (200000000, 34000000, 200000000))):
            r, calls = self.run_script("deploy", KUBE_CONTEXT="kind-x", BULK_ROWS=rows)
            self.assertEqual(0, r.returncode, r.stderr)
            conf = "\n".join(self.applied(calls))
            self.assertIn(f"fuse.traversal.budget.maxNodes = {want[0]}", conf, rows)
            self.assertIn(f"fuse.traversal.budget.timeoutMs = {want[1]}", conf, rows)
            self.assertIn(f"opensearch.default_search_size = {want[2]}", conf, rows)
            self.assertNotIn("__", conf.replace("__NODE", ""))

    def test_the_formulas_are_those_of_the_aws_smoke(self):
        for rows, want in (("10000000", "maxNodes=20000000 timeoutMs=3400000 opensearch.default_search_size=20000000"),
                           ("100000000", "maxNodes=200000000 timeoutMs=34000000 opensearch.default_search_size=200000000")):
            aws = subprocess.run(["bash", "-c", f"SCALE=large BULK_ROWS={rows} LOAD_TOTAL_ROWS={rows} MAX_SEARCH_SIZE=2147483647; eval \"$(sed -n '/^budget_overrides() {{/,/^}}/p' "
                                  + shlex.quote(os.path.join(ROOT, "docs/deploy/aws/smoke/smoke.sh")) + ")\"; budget_overrides"],
                                 capture_output=True, text=True).stdout.strip()
            gcp = subprocess.run(["bash", "-c", f"BULK_ROWS={rows}; eval \"$(sed -n '/^budget_overrides() {{/,/^}}/p' " + shlex.quote(GKE) + ")\"; budget_overrides"],
                                 capture_output=True, text=True).stdout.strip()
            self.assertEqual(want, aws, rows)
            self.assertEqual(aws, gcp, rows)

    def budgets(self, script, rows, agg_rows, prelude):
        r = subprocess.run(["bash", "-c", f"BULK_ROWS={rows}; AGG_ROWS={agg_rows}; {prelude}; eval \"$(sed -n '/^budget_overrides() {{/,/^}}/p' "
                            + shlex.quote(script) + ")\"; budget_overrides"], capture_output=True, text=True)
        self.assertEqual("", r.stderr)
        return r.stdout.strip()

    def test_with_the_aggregation_benchmark_the_budgets_are_those_of_the_aws_smoke_at_every_size(self):
        aws = os.path.join(ROOT, "docs", "deploy", "aws", "smoke", "smoke.sh")
        for rows, agg in ((20000, 20000), (1000000, 1000000), (1000000, 10000000), (10000000, 10000000), (100000000, 10000001), (MAX_ROWS, MAX_ROWS)):
            want = self.budgets(aws, rows, agg, f"SCALE=large LOAD_TOTAL_ROWS={rows} MAX_SEARCH_SIZE=2147483647")
            self.assertEqual(agg <= 10000000, "maxFrontier=" in want, agg)
            self.assertEqual(want, self.budgets(GKE, rows, agg, "AGG_HOP_MAX_ROWS=10000000"), (rows, agg))
            self.assertTrue(all(int(v) < 2147483647 for v in re.findall(r"=(\d+)", want)), want)

    def test_deploy_gives_the_engine_the_benchmarks_budgets_and_an_image_with_the_aggregates(self):
        r, calls = self.run_script("deploy", KUBE_CONTEXT="kind-x", AGG_BENCH="1")
        self.assertEqual(0, r.returncode, r.stderr)
        conf = "\n".join(self.applied(calls))
        for want in ("maxNodes = 5000000", "maxFrontier = 2000000", "maxEdgesPerNode = 1000000"):
            self.assertIn("fuse.traversal.budget." + want, conf)
        self.assertIn("image: ghcr.io/yang-db/yang.db:0.22.0", conf)
        self.assertNotRegex(conf, r"__[A-Z_]+__")
        r, calls = self.run_script("deploy", KUBE_CONTEXT="kind-x", AGG_BENCH="1", ENGINE_IMAGE="my/engine:1")
        self.assertIn("image: my/engine:1", "\n".join(self.applied(calls)))

    def test_without_the_benchmark_deploy_is_as_before_even_when_agg_rows_is_set(self):
        r, calls = self.run_script("deploy", KUBE_CONTEXT="kind-x", AGG_ROWS="5000000")
        self.assertEqual(0, r.returncode, r.stderr)
        conf = "\n".join(self.applied(calls))
        self.assertNotRegex(conf, r"maxNodes|maxFrontier|maxEdgesPerNode|__[A-Z_]+__")
        self.assertIn("image: ghcr.io/yang-db/yang.db:0.20.0", conf)

    def test_a_bad_benchmark_setting_is_refused_before_any_call(self):
        for env, word in (({"AGG_BENCH": "yes"}, "AGG_BENCH"), *(({"AGG_BENCH": "1", "AGG_ROWS": v}, "AGG_ROWS") for v in ("0", "-5", "1e6", "100000001", "9" * 20)),
                          *(({"AGG_BENCH": "1", "AGG_MINUTES": v}, "AGG_MINUTES") for v in ("2h", "08", "0"))):
            r, calls = self.run_script("deploy", GCP_PROJECT="trial-1", **env)
            self.assertEqual(2, r.returncode, env)
            self.assertIn(word, r.stderr, env)
            self.assertEqual([], calls, env)

    def test_the_disk_plan_counts_the_benchmarks_rows_edges_and_saved_rows(self):
        r, _ = self.run_script("preflight", GCP_PROJECT="trial-1", BULK_ROWS="10000000", AGG_BENCH="1")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("disk: 140000000 rows", r.stdout)
        r, calls = self.run_script("up", GCP_PROJECT="trial-1", BULK_ROWS="100000000", AGG_BENCH="1")   # two copies of 100M rows
        self.assertNotEqual(0, r.returncode)
        self.assertIn("DOES NOT FIT", r.stdout)
        self.assertEqual([], calls)

    def test_the_documents_planned_per_row_are_those_agg_bench_writes(self):
        sys.path.insert(0, os.path.join(ROOT, "docs", "deploy", "aws", "smoke"))
        self.addCleanup(sys.path.remove, os.path.join(ROOT, "docs", "deploy", "aws", "smoke"))
        import agg_bench as ab
        with open(GKE) as f:
            text = f.read()
        docs, hop_max = (int(re.search(rf"^{k}=(\d+)", text, re.M).group(1)) for k in ("AGG_HOP_DOCS", "AGG_HOP_MAX_ROWS"))
        saved = sum(c["kind"] == "projection" for c in ab.CASES) * (ab.COLD_RUNS + ab.WARM_RUNS)
        self.assertEqual((1 + 2 + 2 + saved, ab.HOP_MAX_ROWS), (docs, hop_max))

    def test_the_benchmarks_wait_grows_with_its_rows_and_a_set_value_wins(self):
        def wait(rows, **env):
            r = subprocess.run(["bash", "-c", f"AGG_BENCH=1; BULK_ROWS={rows}; eval \"$(sed -n '/^MAX_BULK_ROWS=/,/^DISK_MARGIN=/p' {shlex.quote(GKE)})\"; echo $AGG_MINUTES"],
                               capture_output=True, text=True, env={**os.environ, **env})
            return r.stdout.strip()
        self.assertEqual(["120", "360", "720"], [wait(n) for n in (1000000, 10000000, 10000001)])
        self.assertEqual("5", wait(10000000, AGG_MINUTES="5"))

    def pod_run(self, checks_exit="0", agg_exit="0", **env):
        """gke.sh checks with a client pod that runs its commands for real, in a folder of the test instead of /work; python3 there is a stub that
        notes its arguments, writes the results as the scripts do and ends with the given code (none: it hangs)."""
        work, out = os.path.join(self.dir, "pod"), os.path.join(self.dir, "out")
        os.makedirs(work, exist_ok=True)
        scripts = {"kubectl": '''#!/usr/bin/env bash
echo "kubectl $*" >> "$POD/kubectl.calls"
'''+STATE+r'''case "$*" in *"get pods -o"*|*describe*|*"get events"*|*"top pods"*|*"--previous"*) exit 0 ;; esac
case "$*" in *"exec -i"*) cat > /dev/null; exit 0 ;; *"get pod"*) echo client-pod; exit 0 ;; *"get deployment"*) echo "$DEFAULT_IMAGE"; exit 0 ;; *" exec "*) ;; *) exit 0 ;; esac
while [ "$1" != -- ]; do shift; done; shift
exec "${@//\/work/$POD}"
''', "nohup": '#!/bin/sh\nexec "$@"\n', "sleep": "#!/bin/sh\nexec /bin/sleep 0.05\n", "python3": '''#!/usr/bin/env bash
echo "$*" >> "$POD/ran"
case "$*" in
    *run_agg.py*) echo '{"checks": 1, "agg_bench": {"partial": true}}' > results.json; echo "agg line"; code=$AGG_EXIT
        [ -z "$LOSE_ENGINE" ] || { echo case-x > engine-unreachable; /bin/sleep 3; } ;;
    *) echo '{"checks": 1}' > results.json; echo "check line"; code=$CHECKS_EXIT ;;
esac
[ "$code" != none ] || exec /bin/sleep 20
exit "$code"
'''}
        for name, text in scripts.items():
            with open(os.path.join(self.dir, name), "w") as f:
                f.write(text)
            os.chmod(os.path.join(self.dir, name), 0o755)
        r, _ = self.run_script("checks", KUBE_CONTEXT="kind-x", OUT=out, POD=work, CHECKS_EXIT=checks_exit, AGG_EXIT=agg_exit, **env)
        with open(os.path.join(work, "ran")) as f:
            return r, f.read().splitlines(), out

    def test_checks_stop_when_deploy_started_another_engine(self):
        r, calls, _ = self.checks_run(AGG_BENCH="1", DEPLOYED="ghcr.io/yang-db/yang.db:0.20.0")
        self.assertEqual(1, r.returncode)
        self.assertIn("run deploy again with the same AGG_BENCH", r.stderr)
        self.assertFalse([c for c in calls if " exec " in c])

    def test_the_benchmark_runs_after_checks_that_passed_with_ids_above_the_load(self):
        r, ran, out = self.pod_run(AGG_BENCH="1", AGG_ROWS="3000", BULK_ROWS="5000")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertEqual(2, len(ran), ran)
        self.assertIn("run_checks.py", ran[0])
        self.assertIn("run_agg.py --rows 3000 --load-rows 5000 --results-json results.json", ran[1])
        for name, text in (("checks.log", "check line"), ("agg.log", "agg line"), ("results.json", "agg_bench")):
            with open(os.path.join(out, name)) as f:
                self.assertIn(text, f.read())

    def test_the_benchmark_is_off_by_default_and_not_started_after_failed_checks(self):
        r, ran, out = self.pod_run()
        self.assertEqual((0, 1), (r.returncode, len(ran)), r.stderr)
        self.assertFalse(os.path.exists(os.path.join(out, "agg.log")))
        os.unlink(os.path.join(self.dir, "pod", "ran"))
        os.unlink(os.path.join(self.dir, "pod", "checks.exit"))   # the real pod starts from an empty /work
        r, ran, _ = self.pod_run(checks_exit="3", AGG_BENCH="1")
        self.assertEqual((3, 1), (r.returncode, len(ran)))

    def test_a_failed_benchmark_fails_the_run(self):
        r, ran, _ = self.pod_run(agg_exit="1", AGG_BENCH="1")
        self.assertEqual((1, 2), (r.returncode, len(ran)))

    def test_a_benchmark_cut_off_by_its_own_limit_keeps_its_log_and_partial_results(self):
        r, ran, out = self.pod_run(agg_exit="none", AGG_BENCH="1", AGG_MINUTES="2")
        self.assertEqual(1, r.returncode)
        self.assertIn("the aggregation benchmark did not finish in 2 minutes", r.stderr)
        self.assertIn("last lines of agg.log", r.stdout)
        self.assertIn("agg line", r.stdout)
        with open(os.path.join(out, "results.json")) as f:
            self.assertTrue(json.load(f)["agg_bench"]["partial"])

    def test_the_pods_state_is_saved_masked_when_a_run_ends(self):
        r, _, out = self.pod_run(GCP_PROJECT="proj-seven")
        self.assertEqual(0, r.returncode, r.stderr)
        with open(os.path.join(out, "pods.txt")) as f:
            pods = f.read()
        for text in ("kubectl get pods -o wide", "Last State: Terminated", "Reason: OOMKilled", "Exit Code: 137", "Restart Count: 3", "kubectl top pods"):
            self.assertIn(text, pods)
        self.assertNotIn("Annotations", pods)   # only the lines about restarts and events are kept
        with open(os.path.join(out, "events.txt")) as f:
            self.assertIn("Memory cgroup out of memory", f.read())
        with open(os.path.join(out, "engine-previous.log")) as f:
            self.assertIn("previous log of the engine", f.read())
        for name in ("pods.txt", "events.txt", "engine-previous.log"):
            with open(os.path.join(out, name)) as f:
                text = f.read()
            for secret in ("proj-seven", "admin@example.com", "123456789012", "10.8.1.7"):
                self.assertNotIn(secret, text, name)
        self.assertIn("[removed]", pods)

    def test_the_pods_state_is_saved_when_the_checks_fail_too(self):
        r, _, out = self.pod_run(checks_exit="3")
        self.assertEqual(3, r.returncode)
        self.assertTrue(os.path.exists(os.path.join(out, "pods.txt")))

    def test_a_lost_engine_saves_the_state_at_once_and_the_run_still_ends_with_the_benchmarks_code(self):
        r, _, out = self.pod_run(agg_exit="1", AGG_BENCH="1", LOSE_ENGINE="1")
        self.assertEqual(1, r.returncode)
        self.assertIn("the engine stopped answering: saving the pods' state", r.stdout)
        with open(os.path.join(self.dir, "pod", "kubectl.calls")) as f:
            self.assertGreaterEqual(len([c for c in f.read().splitlines() if "describe" in c]), 2)   # at once, and again at the end

    def test_a_failed_capture_never_fails_the_run(self):
        r, _, out = self.pod_run(FAIL_STATE="1")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertFalse(os.path.exists(os.path.join(out, "pods.txt")))   # nothing but errors: no file

    def test_a_capture_that_gets_only_a_refused_connection_keeps_the_earlier_file(self):
        out = os.path.join(self.dir, "out")
        os.makedirs(out)
        with open(os.path.join(out, "pods.txt"), "w") as f:
            f.write("earlier state\n")
        with open(GKE) as f:
            text = f.read()
        funcs = "\n".join(m.group(0) for m in (re.search(rf"^{n}\(\) \{{(?:[^\n]*\}}$|.*?^\}}$)", text, re.M | re.S) for n in ("redact", "redact_state", "capture_state")))
        script = funcs + f"""
set -euo pipefail
kc() {{ echo 'The connection to the server localhost:8080 was refused'; return 1; }}
KUBE_CONTEXT=x OUT={shlex.quote(out)} capture_state"""
        r = subprocess.run(["bash", "-c", script], capture_output=True, text=True)
        self.assertEqual(0, r.returncode, r.stderr)
        with open(os.path.join(out, "pods.txt")) as f:
            self.assertEqual("earlier state\n", f.read())

    def deploy_text(self, **env):
        r, calls = self.run_script("deploy", KUBE_CONTEXT="kind-x", **env)
        return r, "\n".join(self.applied(calls))

    def test_the_engine_pod_keeps_its_default_memory_and_heap(self):
        r, manifest = self.deploy_text()
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("requests: {cpu: \"1\", memory: 3Gi}", manifest)
        self.assertIn("limits: {memory: 4Gi}", manifest)
        self.assertIn("--heapSize 2g", manifest)

    def test_an_8g_heap_runs_with_a_pod_limit_that_holds_it(self):
        r, manifest = self.deploy_text(ENGINE_HEAP="8g", ENGINE_MEM="11Gi")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("--heapSize 8g", manifest)
        self.assertIn("limits: {memory: 11Gi}", manifest)
        self.assertIn("requests: {cpu: \"1\", memory: 11Gi}", manifest)   # a big heap is reserved, so a node that is too small leaves the pod Pending
        r, manifest = self.deploy_text(ENGINE_HEAP="512m", ENGINE_MEM="2Gi")
        self.assertIn("requests: {cpu: \"1\", memory: 2Gi}", manifest)   # the request never exceeds the limit

    def test_a_heap_the_pod_limit_cannot_hold_fails_before_anything_is_created(self):
        for env in ({"ENGINE_HEAP": "8g"}, {"ENGINE_HEAP": "4g"}, {"ENGINE_HEAP": "9g", "ENGINE_MEM": "11Gi"}):
            r, calls = self.run_script("deploy", KUBE_CONTEXT="kind-x", **env)
            self.assertEqual(2, r.returncode, env)
            self.assertIn("does not fit the engine pod's limit", r.stderr)
            self.assertIn("ENGINE_MEM", r.stderr)
            self.assertEqual([], calls)
        r, _ = self.run_script("deploy", KUBE_CONTEXT="kind-x", ENGINE_HEAP="3g")   # 75% exactly: allowed
        self.assertEqual(0, r.returncode, r.stderr)

    def test_a_size_that_is_not_a_size_is_refused(self):
        for env in ({"ENGINE_HEAP": "lots"}, {"ENGINE_MEM": "11"}, {"ENGINE_HEAP": "2gb"}, {"ENGINE_HEAP": "2Gi"}, {"ENGINE_MEM": "4g"}, {"ENGINE_MEM": "4096m"}, {"ENGINE_MEM": "4G"}, {"ENGINE_HEAP": "010g", "ENGINE_MEM": "40Gi"}):
            r, calls = self.run_script("deploy", KUBE_CONTEXT="kind-x", **env)
            self.assertEqual(2, r.returncode, env)
            self.assertEqual([], calls)

    def test_at_the_most_rows_every_budget_stays_under_the_engines_32_bit_cap(self):
        """The engine casts opensearch.default_search_size to 32 bits (KNOWN_ISSUES Q100): a bigger value wraps around."""
        r, calls = self.run_script("deploy", KUBE_CONTEXT="kind-x", BULK_ROWS=str(MAX_ROWS))
        self.assertEqual(0, r.returncode, r.stderr)
        values = [int(m) for m in re.findall(r"(?:maxNodes|timeoutMs|default_search_size) = (\d+)", "\n".join(self.applied(calls)))]
        self.assertEqual(3, len(values))
        self.assertTrue(all(0 < v < 2147483647 for v in values), values)
        with open(GKE) as f:   # the cap in the script is the one these tests use
            self.assertIn(f"MAX_BULK_ROWS={MAX_ROWS}", f.read())

    def script_settings(self, rows, **env):
        """CHECK_MINUTES after the script's own defaults, read from its header (no call is made)."""
        r = subprocess.run(["bash", "-c", f"BULK_ROWS={rows}; eval \"$(sed -n '/^MAX_BULK_ROWS=/,/^DISK_MARGIN=/p' {shlex.quote(GKE)})\"; echo $CHECK_MINUTES"],
                           capture_output=True, text=True, env={**os.environ, **env})
        self.assertEqual(0, r.returncode, r.stderr)
        return int(r.stdout.strip())

    def test_check_minutes_grow_with_the_rows_and_a_set_value_wins(self):
        self.assertEqual([90, 90, 180, 180, 360, 360], [self.script_settings(n) for n in (1, 2000000, 2000001, 10000000, 10000001, MAX_ROWS)])
        self.assertEqual(45, self.script_settings(MAX_ROWS, CHECK_MINUTES="45"))

    def test_the_default_wait_at_the_most_rows_covers_the_estimated_load_and_counts_with_margin(self):
        """From the measured 10M run, scaled linearly (an estimate): load 437 s and two counts of all rows of 485 s each."""
        estimate_min = (437 + 2 * 485) * (MAX_ROWS // 10000000) / 60
        self.assertGreaterEqual(self.script_settings(MAX_ROWS), estimate_min * 1.4)

    def test_preflight_checks_the_disk_for_the_most_rows_and_the_default_volume_fits(self):
        r, calls = self.run_script("preflight", GCP_PROJECT="trial-1", BULK_ROWS=str(MAX_ROWS), MACHINE_TYPE="n2-standard-4", N2="12")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("fits", r.stdout)
        self.assertTrue([c for c in calls if "describe" in c])   # the quota check still follows the disk check

    def test_a_volume_too_small_for_the_data_stops_preflight_and_up_before_any_cloud_call(self):
        for command in ("preflight", "up"):
            r, calls = self.run_script(command, GCP_PROJECT="trial-1", BULK_ROWS=str(MAX_ROWS), VOLUME_GB="20")
            self.assertNotEqual(0, r.returncode, command)
            self.assertIn("DOES NOT FIT", r.stdout, command)
            self.assertEqual([], calls, command)

    def test_the_disk_plan_covers_the_measured_bytes_per_row_with_the_merge_margin(self):
        with open(GKE) as f:
            text = f.read()
        bpr, margin = (int(re.search(rf"^{k}=(\d+)", text, re.M).group(1)) for k in ("BYTES_PER_ROW", "DISK_MARGIN"))
        self.assertGreaterEqual(bpr, 86.1)   # measured at 10,000,000 rows: 86.1 bytes of primary data per row
        self.assertGreaterEqual(margin, 2)
        # the default 50 GB volume holds the most rows: 85% of it is the limit of the planned size
        self.assertLessEqual(MAX_ROWS * bpr * margin, 0.85 * 50 * 1024 ** 3)

    def test_a_volume_size_that_is_not_a_whole_number_is_refused_before_any_call(self):
        for vol in ("0", "abc", "50.5"):
            r, calls = self.run_script("up", GCP_PROJECT="trial-1", VOLUME_GB=vol)
            self.assertNotEqual(0, r.returncode, vol)
            self.assertEqual([], calls, vol)

    def test_run_at_the_most_rows_still_deletes_the_cluster_when_a_step_fails(self):
        r, calls = self.run_script("run", GCP_PROJECT="trial-1", LABEL="yangdb-smoke", FAIL_ON="rollout status",
                                   BULK_ROWS=str(MAX_ROWS), MACHINE_TYPE="n2-standard-4", N2="12")
        self.assertNotEqual(0, r.returncode)
        self.assertTrue([c for c in calls if "clusters create" in c])
        self.assertTrue([c for c in calls if "clusters delete yangdb-smoke" in c])

    def test_the_most_rows_are_accepted_and_more_or_a_bad_number_is_refused_before_any_call(self):
        r, _ = self.run_script("deploy", KUBE_CONTEXT="kind-x", BULK_ROWS=str(MAX_ROWS))
        self.assertEqual(0, r.returncode, r.stderr)
        for rows in ("100000001", "1000000000", "999999999999", "abc", "0", "-5", "1e7"):
            r, calls = self.run_script("deploy", GCP_PROJECT="trial-1", BULK_ROWS=rows)
            self.assertEqual(2, r.returncode, rows)
            self.assertIn("BULK_ROWS", r.stderr)
            self.assertEqual([], calls, rows)

    def test_checks_pass_the_budgets_to_the_client_only_above_2000000_rows(self):
        for rows, expect in (("2000000", None), ("10000000", "maxNodes=20000000,timeoutMs=3400000,opensearch.default_search_size=20000000"),
                             ("100000000", "maxNodes=200000000,timeoutMs=34000000,opensearch.default_search_size=200000000")):
            r, calls = self.run_script("checks", KUBE_CONTEXT="kind-x", BULK_ROWS=rows, OUT=os.path.join(self.dir, "out"), CHECK_MINUTES="0")
            run = [c for c in calls if "run_checks.py" in c]
            self.assertTrue(run, rows)
            self.assertEqual(expect is not None, "--engine-budget" in run[0], rows)
            if expect:
                self.assertIn(f"--engine-budget {expect}", run[0], rows)
            self.assertIn(f"--bulk-rows {rows}", run[0])

    def checks_run(self, **env):
        out = os.path.join(self.dir, "out")
        r, calls = self.run_script("checks", KUBE_CONTEXT="kind-x", BULK_ROWS="100000000", OUT=out, **env)
        return r, calls, out

    def test_the_full_read_back_is_capped_at_10000000_rows_unless_a_cap_is_set(self):
        for env, expect in (({}, "--read-back-cap 10000000"), ({"READ_BACK_CAP": "50"}, "--read-back-cap 50")):
            r, calls, _ = self.checks_run(CHECK_MINUTES="0", **env)
            self.assertIn(expect, [c for c in calls if "run_checks.py" in c][0])
        r, calls = self.run_script("checks", KUBE_CONTEXT="kind-x", READ_BACK_CAP="1e6", BULK_ROWS="1000")
        self.assertEqual(2, r.returncode)
        self.assertEqual([], calls)

    def test_a_wait_that_runs_out_saves_the_checks_log_and_the_partial_results_and_prints_the_redacted_tail(self):
        r, calls, out = self.checks_run(CHECK_MINUTES="1", CHECKS_LOG="  PASS a check: domain=1 engine=1 at 10.1.2.3 for a+b@example.org account 123456789012")
        self.assertEqual(1, r.returncode)
        self.assertIn("the checks did not finish in 1 minutes", r.stderr)
        self.assertIn("last lines of checks.log", r.stdout)
        self.assertIn("PASS a check", r.stdout)
        for leaked in ("10.1.2.3", "a+b@example.org", "123456789012"):
            self.assertNotIn(leaked, r.stdout)
        self.assertGreaterEqual(len([c for c in calls if "cat /work/results.json" in c]), 2, "copied each minute and at the end")
        self.assertTrue(os.path.exists(os.path.join(out, "checks.log")))
        with open(os.path.join(out, "checks.log")) as f:
            self.assertIn("PASS a check", f.read(), "the log saved is not redacted: it stays in OUT")

    def test_a_failing_exec_is_not_a_lost_pod_and_old_files_are_not_reported(self):
        out = os.path.join(self.dir, "out")
        os.makedirs(out)
        with open(os.path.join(out, "checks.log"), "w") as f:
            f.write("OLD RUN LINE")
        r, calls, _ = self.checks_run(CHECK_MINUTES="3", FAIL_ON="test -f /work/checks.log")
        self.assertNotIn("lost /work", r.stderr)
        self.assertIn("did not finish in 3 minutes", r.stderr)
        self.assertNotIn("OLD RUN LINE", r.stdout)

    def test_a_client_pod_that_lost_its_files_ends_the_wait_with_its_last_state(self):
        r, calls, _ = self.checks_run(CHECK_MINUTES="30", FAKE_NO="1")
        self.assertEqual(1, r.returncode)
        self.assertIn("lost /work", r.stderr)
        self.assertLess(len([c for c in calls if "test -f /work/checks.log" in c]), 5, "stopped after two minutes, not after 30")
        self.assertTrue([c for c in calls if "lastState" in c])

    def test_a_client_pod_that_is_gone_is_found_by_label_and_ends_the_wait_with_its_state(self):
        # every exec fails (the name is gone) and the label lists no pod of that name: stop after 5 minutes, not 30, and print the state
        r, calls, _ = self.checks_run(CHECK_MINUTES="30", FAKE_UNREACH="1", POD_LIST="client-2 Running")
        self.assertEqual(1, r.returncode)
        self.assertIn("is gone or not running", r.stderr)
        self.assertIn("Reason: OOMKilled", r.stderr)
        self.assertNotIn("123456789012", r.stderr)
        self.assertNotIn("did not finish in", r.stderr)
        self.assertEqual(5, len([c for c in calls if "test -f /work/checks.log" in c]))
        self.assertTrue([c for c in calls if "describe pod -l app=smoke-client" in c])

    def test_a_client_pod_that_cannot_be_reached_but_is_listed_running_keeps_the_wait_going(self):
        r, calls, _ = self.checks_run(CHECK_MINUTES="7", FAKE_UNREACH="1")
        self.assertIn("did not finish in 7 minutes", r.stderr)
        self.assertNotIn("is gone", r.stderr)
        self.assertEqual(1, len([c for c in calls if "get pod -l app=smoke-client" in c and "range" in c]), "asked once, at minute 5")

    def test_a_client_pod_being_deleted_is_not_taken_for_a_running_one(self):
        r, _, _ = self.checks_run(CHECK_MINUTES="6", FAKE_UNREACH="1", POD_LIST="client-pod Running2026-12-31T00:00:00Z")
        self.assertIn("is gone or not running", r.stderr)

    def test_a_failed_label_query_does_not_end_the_wait(self):
        r, calls, _ = self.checks_run(CHECK_MINUTES="6", FAKE_UNREACH="1", POD_LIST="")
        self.assertIn("is gone", r.stderr, "an empty answer that succeeded means no pod")
        r, calls, _ = self.checks_run(CHECK_MINUTES="6", FAKE_UNREACH="1", FAIL_ON="range")
        self.assertIn("did not finish in 6 minutes", r.stderr)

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
import run_checks, run_agg, agg_bench, register_animals, doc_queries, smoke_checks, load_tutorial
sys.path.insert(0, doc_queries.FRAUD_DIR)
import fraud_data, fraud_queries, load_fraud
for path in (load_tutorial.CSV_DIR, load_tutorial.ONTOLOGY, register_animals.PROVIDER, load_fraud.ONTOLOGY, "docs/examples/fraud/data.js"):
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


class RunChecks(unittest.TestCase):
    def test_the_cap_goes_to_the_smoke_checks_only_in_the_checks_phase(self):
        rc = load("run_checks")
        a = type("A", (), dict(fuse="f", opensearch="o", version="3", results="r", scale="gke", machine_type="m", volume_gb=1, engine_budget=None,
                               engine_image="i", engine_heap="2g", bulk_rows=9, bulk_request_rows=1, projection_sizes="1", read_back_cap=77))
        args = rc.smoke_args(a, "checks")
        self.assertEqual("77", args[args.index("--read-back-cap") + 1])
        self.assertNotIn("--read-back-cap", rc.smoke_args(a, "probe"))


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

    def test_the_benchmark_signs_in_to_opensearch_only_and_passes_its_arguments_on(self):
        self.addCleanup(urllib.request.install_opener, None)
        opensearch, at_opensearch = self.server()
        engine, at_engine = self.server()
        ra = load("run_agg")

        def bench(argv):
            seen.append(argv)
            for url in (opensearch + "/horse/_count", engine + "/fuse/health"):
                urllib.request.urlopen(url).close()
            return 7
        seen = []
        with mock.patch.object(ra.agg_bench, "main", bench), mock.patch.dict(os.environ, OPENSEARCH_PASSWORD="pw"):
            self.assertEqual(7, ra.main(["--opensearch", opensearch, "--fuse", engine + "/fuse", "--rows", "5", "--results-json", "r.json"]))
        self.assertEqual([["--local-opensearch", opensearch, "--fuse", engine + "/fuse", "--rows", "5", "--results-json", "r.json"]], seen)
        self.assertEqual(["Basic " + base64.b64encode(b"admin:pw").decode()], at_opensearch)
        self.assertEqual([None], at_engine)

    def test_a_lost_engine_is_said_once_and_the_later_cases_fail_with_one_short_message(self):
        ra = load("run_agg")
        engine, _ = self.server()
        marker = os.path.join(tempfile.mkdtemp(), "engine-unreachable")
        self.addCleanup(shutil.rmtree, os.path.dirname(marker))
        ran = []
        refused = "URLError: <urlopen error [Errno 111] Connection refused>"

        def run_case(case, ctx):
            ran.append(case["id"])
            bad = case["id"] == "b"
            return {"id": case["id"], "status": "failed" if bad else "ok", "message": refused if bad else None}
        cases = [{"id": i, "title": "t " + i, "slice": 1} for i in "abcd"]
        run = ra.watch_engine("http://127.0.0.1:9/fuse", run_case, marker, recovery=0)   # nothing listens on port 9
        ctx = {"scope": "bench"}
        with mock.patch.object(ra.agg_bench, "cypher_of", lambda case, scope: "Q " + case["id"]), mock.patch("builtins.print") as said:
            entries = [run(c, ctx) for c in cases]
        self.assertEqual(["a", "b"], ran)   # c and d were not tried
        self.assertEqual(["ok", "failed", "failed", "failed"], [e["status"] for e in entries])
        self.assertEqual({"engine unreachable since case b; see pods.txt"}, {e["message"] for e in entries[2:]})
        self.assertEqual([False, False], [e["correct"] for e in entries[2:]])
        self.assertEqual("Q c", entries[2]["cypher"])
        self.assertEqual(1, len(said.call_args_list))   # said once, not once a case
        self.assertIn("engine unreachable since case b", said.call_args_list[0][0][0])
        with open(marker) as f:
            self.assertEqual("b\n", f.read())
        # the same keys as an entry of agg_bench.run_case, so that the report and results.json do not change
        self.assertTrue({"wall_ms", "groups_returned", "correct", "cypher", "title", "slice"} <= set(entries[2]))
        # the engine answers again after a wait: the cases run again, and a later loss would be a new one
        run = ra.watch_engine("http://x/fuse", run_case, marker, recovery=30)
        ran.clear()
        answers = iter([False, False, True])   # the confirming probe of case b, one poll that fails, one that works
        with mock.patch.object(ra, "engine_answers", lambda fuse: next(answers, True)), mock.patch("time.sleep"), mock.patch("builtins.print"):
            run(cases[1], ctx)
            self.assertEqual("ok", run(cases[2], ctx)["status"])
        self.assertEqual(["b", "c"], ran)

    def test_a_refusal_the_engine_did_not_cause_is_not_a_lost_engine(self):
        """OpenSearch refusing a connection, or an HTTP 500 text that holds the words, while the engine answers its health check."""
        ra = load("run_agg")
        engine, _ = self.server()
        marker = os.path.join(tempfile.mkdtemp(), "engine-unreachable")
        self.addCleanup(shutil.rmtree, os.path.dirname(marker))
        for message in ("URLError: <urlopen error [Errno 111] Connection refused>", "run 1: HTTP 500: Connection refused by the data node"):
            run = ra.watch_engine(engine + "/fuse", lambda c, x, m=message: {"id": c["id"], "status": "failed", "message": m}, marker, recovery=0)
            run({"id": "a", "title": "a", "slice": 1}, {"scope": "bench"})
            self.assertFalse(os.path.exists(marker), message)

    def test_the_wait_for_the_engine_ends_when_it_answers_or_the_time_is_up(self):
        ra = load("run_agg")
        with mock.patch("time.sleep") as slept:
            self.assertFalse(ra.wait_for_engine("http://127.0.0.1:9/fuse", 30))
            self.assertEqual(4, slept.call_count)
        engine, _ = self.server()
        self.assertTrue(ra.wait_for_engine(engine + "/fuse", 30))

    def test_a_case_that_fails_for_another_reason_is_not_taken_for_a_lost_engine(self):
        ra = load("run_agg")
        marker = os.path.join(tempfile.mkdtemp(), "engine-unreachable")
        self.addCleanup(shutil.rmtree, os.path.dirname(marker))
        ran = []

        def run_case(case, ctx):
            ran.append(case["id"])
            return {"id": case["id"], "status": "failed", "message": "the engine's answer differs from OpenSearch: rows 3 != 4"}
        run = ra.watch_engine("http://127.0.0.1:9/fuse", run_case, marker)
        for i in "ab":
            run({"id": i, "title": i, "slice": 1}, {"scope": "bench"})
        self.assertEqual(["a", "b"], ran)
        self.assertFalse(os.path.exists(marker))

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
