#!/usr/bin/env python3
"""Does the project's quota hold the smoke cluster? Reads two `gcloud ... describe --format=json` answers and prints one line
per quota; exits 1 when one is too small. A Free Trial account can't ask for more, so this runs before anything is created.

    python3 quota_check.py region.json project.json --machine-type n2-standard-2 --nodes 3 --disk-gb 140
"""
import argparse, json, re, sys


def needs(machine_type, nodes, disk_gb):
    """{quota metric: amount} of the cluster. The vCPUs are the machine type's last number (n2-standard-2)."""
    m = re.fullmatch(r"([a-z0-9]+)-[a-z]+-(\d+)", machine_type)
    if not m:
        raise ValueError(f"machine type {machine_type}: expected <family>-<kind>-<vCPUs>, e.g. n2-standard-2")
    family, cpus = m.group(1), int(m.group(2)) * nodes
    # E2 and N1 count against CPUS, the other families against their own <FAMILY>_CPUS; all of them against CPUS_ALL_REGIONS
    own = "CPUS" if family in ("e2", "n1") else f"{family.upper()}_CPUS"
    return {own: cpus, "CPUS_ALL_REGIONS": cpus, "SSD_TOTAL_GB": disk_gb, "IN_USE_ADDRESSES": nodes}


def check(quotas, wanted):
    """[(metric, needed, free or None, ok)]. A quota the project does not list (None) is no reason to stop: gcloud says so later."""
    free = {}
    for q in quotas:
        left = q["limit"] - q.get("usage", 0)
        free[q["metric"]] = min(left, free.get(q["metric"], left))
    return [(k, n, free.get(k), k not in free or free[k] >= n) for k, n in wanted.items()]


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("region_json")
    p.add_argument("project_json")
    p.add_argument("--machine-type", required=True)
    p.add_argument("--nodes", type=int, required=True)
    p.add_argument("--disk-gb", type=int, required=True)
    a = p.parse_args(argv)
    quotas = []
    for path in (a.region_json, a.project_json):
        with open(path) as f:
            quotas += json.load(f).get("quotas") or []
    rows = check(quotas, needs(a.machine_type, a.nodes, a.disk_gb))
    for metric, need, free, ok in rows:
        print(f"  {'ok  ' if ok else 'FAIL'}  {metric}: needs {need:g}, free {'not listed' if free is None else f'{free:g}'}")
    if all(r[3] for r in rows):
        return 0
    print("The quota is too small. Try MACHINE_TYPE=e2-standard-2 (another CPU quota) or another ZONE.", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
