#!/usr/bin/env python3
"""The aggregation benchmark of the GCP smoke test, run in the client pod by gke.sh (AGG_BENCH=1) after the checks passed: the AWS
smoke's agg_bench.py, the same code, against an OpenSearch that asks for a user and a password (run_checks.sign_in).

    python3 run_agg.py --rows 1000000 --load-rows 1000000 --results-json results.json

Every other argument goes to agg_bench.py as it is. Environment: OPENSEARCH_PASSWORD. The results are the key agg_bench of the file."""
import argparse, os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import run_checks  # noqa: E402  (puts the AWS smoke's and docker/e2e's scripts on the path)
import agg_bench  # noqa: E402


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://yangdb:8888/fuse")
    p.add_argument("--opensearch", default="http://opensearch:9200")
    p.add_argument("--user", default="admin")
    a, rest = p.parse_known_args(argv)
    run_checks.sign_in(a.opensearch, a.user, os.environ["OPENSEARCH_PASSWORD"])
    return agg_bench.main(["--local-opensearch", a.opensearch, "--fuse", a.fuse, *rest])


if __name__ == "__main__":
    sys.exit(main())
