#!/usr/bin/env python3
"""The checks of the GCP smoke test, run in the client pod by gke.sh: the AWS smoke checks (../../aws/smoke/smoke_checks.py,
the same code, so the numbers compare) and the fraud showcase (docker/e2e/doc_queries.py fraud_check) against an OpenSearch
that asks for a user and a password.

Those scripts call OpenSearch without credentials. Instead of changing them, this one installs a urllib opener that adds the
password to OpenSearch's URL and to no other. Environment: OPENSEARCH_PASSWORD.

results.json is the file smoke_checks.py writes (its docstring lists the keys), plus:
  cloud  {provider, service, zone, machine_type, nodes}
  fraud  {failed, seconds}: failed checks of the fraud showcase (0 = every answer equals the one computed from the data)
"""
import argparse, json, os, sys, time, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.normpath(os.path.join(HERE, "..", "..", "..", ".."))
sys.path[:0] = [os.path.join(REPO, "docs", "deploy", "aws", "smoke"), os.path.join(REPO, "docker", "e2e")]


def sign_in(os_url, user, password):
    """Every urllib call to os_url carries the password from the first request on; calls to other hosts never do."""
    known = urllib.request.HTTPPasswordMgrWithPriorAuth()
    known.add_password(None, os_url, user, password, is_authenticated=True)
    urllib.request.install_opener(urllib.request.build_opener(urllib.request.HTTPBasicAuthHandler(known)))


def smoke_args(a, phase):
    args = ["--fuse", a.fuse, "--local-opensearch", a.opensearch, "--version", a.version, "--phase", phase,
            "--results-json", a.results, "--scale", a.scale, "--instance-type", a.machine_type, "--volume-gb", str(a.volume_gb)]
    if a.engine_budget:
        args += ["--engine-budget", a.engine_budget]
    if phase == "checks":
        args += ["--reset", "--feature-checks", "--engine-image", a.engine_image, "--engine-heap", a.engine_heap,
                 "--engine-host", a.machine_type, "--bulk-rows", str(a.bulk_rows), "--bulk-request-rows", str(a.bulk_request_rows),
                 "--projection-sizes", a.projection_sizes, "--rerun-after-bulk", "--read-back-cap", str(a.read_back_cap),
                 "--restart-cmd", f"{sys.executable} {os.path.join(HERE, 'restart_engine.py')}"]
    return args


def add_results(path, a, fraud):
    with open(path) as f:
        r = json.load(f)
    r["cloud"] = {"provider": a.provider, "service": a.service, "zone": a.zone, "machine_type": a.machine_type, "nodes": a.nodes}
    r["fraud"] = fraud
    with open(path, "w") as f:
        json.dump(r, f, indent=2)
        f.write("\n")


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://yangdb:8888/fuse")
    p.add_argument("--opensearch", default="http://opensearch:9200")
    p.add_argument("--user", default="admin")
    p.add_argument("--version", required=True, help="the OpenSearch version")
    p.add_argument("--engine-image", required=True)
    p.add_argument("--engine-heap", required=True)
    p.add_argument("--provider", required=True, help="gcp, or kind for the CI rehearsal")
    p.add_argument("--service", default="self-managed OpenSearch on GKE")
    p.add_argument("--zone", required=True)
    p.add_argument("--machine-type", required=True)
    p.add_argument("--nodes", type=int, required=True)
    p.add_argument("--volume-gb", type=int, required=True)
    p.add_argument("--scale", required=True)
    p.add_argument("--bulk-rows", type=int, required=True)
    p.add_argument("--bulk-request-rows", type=int, default=250000)
    p.add_argument("--projection-sizes", required=True)
    p.add_argument("--engine-budget", help="name=value,... the budgets gke.sh gave the engine for a load above 2,000,000 rows; recorded in results.json")
    p.add_argument("--read-back-cap", type=int, default=10000000, help="the full count of all bulk rows is skipped above this many rows (gke.sh READ_BACK_CAP)")
    p.add_argument("--results", default="results.json")
    a = p.parse_args(argv)
    sign_in(a.opensearch, a.user, os.environ["OPENSEARCH_PASSWORD"])

    import doc_queries, smoke_checks as sc
    t = time.time()   # before the restart check: an ontology sent to the catalog lives on the engine's own disk
    fraud = {"failed": doc_queries.fraud_check(a.fuse, a.opensearch), "seconds": round(time.time() - t, 1)}

    summary = sc.write_summary
    note = f"{a.service} ({a.provider}), `opensearch.auth.type = basic`. Every value was measured in this run."
    sc.write_summary = lambda path, version, _note, title="": summary(path, version, note, title="GCP smoke test")
    code = 0
    for phase in ("checks", "probe"):   # the probe adds the storage and the rejection numbers to the same file
        sc.rows.clear()
        sc.forbidden.clear()
        code |= sc.main(smoke_args(a, phase))
    add_results(a.results, a, fraud)
    print(f"FRAUD {'PASS' if not fraud['failed'] else 'FAIL: %d check(s)' % fraud['failed']}")
    return 1 if code or fraud["failed"] else 0


if __name__ == "__main__":
    sys.exit(main())
