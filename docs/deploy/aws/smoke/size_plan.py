#!/usr/bin/env python3
"""Turn a measured bytes per row into a row count for a target data size, and check it against the domain's disks. No AWS call.

    size_plan.py --target-gb 100 --bytes-per-row 70 --replicas 1 --nodes 3 --volume-gb 100
    size_plan.py --target-gb 100 --from-results results.json --nodes 3 --volume-gb 100

The bytes per row is measured, never assumed: run about 20,000,000 rows first (README.md, "Plan a data size") and read
`storage.bytes_per_row_primary` of its results.json (--from-results does that). It holds for the generated Horse rows of the smoke
only. A GB here is 1024^3 bytes, the unit of an EBS volume. The target is the data on disk (primary shards) unless --total is given,
which makes it primary plus replicas. OpenSearch stops allocating to a node at 85 % disk used (the low watermark), so
primary + replicas must fit in 85 % of nodes x volume_gb, with the segment merge and translog headroom still to come.
"""
import argparse, json, sys

GB = 1024 ** 3
WATERMARK = 0.85


def plan(target_gb, bytes_per_row_primary, replicas=0, nodes=None, volume_gb=None, target_is_total=False):
    """{rows, primary_bytes, total_bytes, replicas, watermark_bytes, fits, free_after_watermark_bytes}; the last three are None
    without nodes and volume_gb. Raises ValueError for a figure that cannot be planned from."""
    if not (isinstance(target_gb, (int, float)) and target_gb > 0):
        raise ValueError("the target size must be positive")
    if not (isinstance(bytes_per_row_primary, (int, float)) and bytes_per_row_primary > 0):
        raise ValueError("bytes per row must be a measured positive number (not measured: run the calibration first)")
    if not (isinstance(replicas, int) and replicas >= 0):
        raise ValueError("replicas must be 0 or more")
    copies = 1 + replicas
    target = target_gb * GB
    primary = target / copies if target_is_total else target
    rows = int(primary // bytes_per_row_primary)
    primary_bytes = int(round(rows * bytes_per_row_primary))
    out = {"rows": rows, "primary_bytes": primary_bytes, "total_bytes": primary_bytes * copies, "replicas": replicas,
           "watermark_bytes": None, "fits": None, "free_after_watermark_bytes": None}
    if nodes and volume_gb:
        if replicas >= nodes:
            raise ValueError("replicas must be below the number of data nodes (a copy of a shard needs its own node)")
        limit = int(nodes * volume_gb * GB * WATERMARK)
        out["watermark_bytes"] = limit
        out["free_after_watermark_bytes"] = limit - out["total_bytes"]
        out["fits"] = out["total_bytes"] <= limit
    return out


def from_results(path):
    """(bytes_per_row_primary, replicas) of a results.json, or raises ValueError when its storage block was not measured."""
    with open(path) as f:
        st = (json.load(f) or {}).get("storage")
    if not isinstance(st, dict) or not isinstance(st.get("bytes_per_row_primary"), (int, float)):
        raise ValueError("this results.json has no measured storage.bytes_per_row_primary (not measured)")
    return st["bytes_per_row_primary"], st.get("replicas") if isinstance(st.get("replicas"), int) else 0


def render(p, target_gb):
    lines = [f"rows to load: {p['rows']:,}",
             f"primary on disk: {p['primary_bytes'] / GB:.1f} GB; with {p['replicas']} replica(s): {p['total_bytes'] / GB:.1f} GB"]
    if p["fits"] is not None:
        lines.append(f"85% of the raw disk: {p['watermark_bytes'] / GB:.1f} GB; " + (
            f"fits, {p['free_after_watermark_bytes'] / GB:.1f} GB below the watermark" if p["fits"] else
            f"DOES NOT FIT, {-p['free_after_watermark_bytes'] / GB:.1f} GB over the watermark: more nodes, bigger volumes, or fewer rows"))
    return "\n".join(lines)


def main(argv=None):
    a = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    a.add_argument("--target-gb", type=float, required=True)
    a.add_argument("--bytes-per-row", type=float, help="primary bytes per row, measured")
    a.add_argument("--from-results", help="a results.json whose storage block holds bytes_per_row_primary (and replicas)")
    a.add_argument("--replicas", type=int, help="replica count of the planned index (default: the one in --from-results, else 0)")
    a.add_argument("--nodes", type=int)
    a.add_argument("--volume-gb", type=float)
    a.add_argument("--total", action="store_true", help="the target counts primary plus replicas (default: primary only)")
    a.add_argument("--json", action="store_true")
    o = a.parse_args(argv)
    try:
        bpr, measured_replicas = (from_results(o.from_results) if o.from_results else (o.bytes_per_row, 0))
        if bpr is None:
            a.error("give --bytes-per-row or --from-results")
        p = plan(o.target_gb, bpr, measured_replicas if o.replicas is None else o.replicas, o.nodes, o.volume_gb, o.total)
    except (ValueError, OSError) as e:
        print(f"size_plan: {e}", file=sys.stderr)
        return 2
    print(json.dumps(p, indent=2) if o.json else render(p, o.target_gb))
    return 0 if p["fits"] in (None, True) else 1


if __name__ == "__main__":
    sys.exit(main())
