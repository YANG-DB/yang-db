#!/usr/bin/env python3
"""Generate the synthetic transfers with planted fraud (showcase S5, fraud_data.py) and load them into YANG-DB as the
Fraud ontology, through the documented API: idgen/init, POST catalog/ontology, load/ontology/Fraud/init, then the CSV
loader for every type (the same sequence as examples/flights, whose load() this script reuses).

    python3 examples/fraud/load_fraud.py --reset                 # generate and load, default URLs
    python3 examples/fraud/load_fraud.py --csv-dir /tmp/fraud    # also write the CSV files
    python3 examples/fraud/load_fraud.py --csv-dir out --no-load # only write them

Python 3 standard library only.
"""
import argparse, os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "flights"))
import fraud_data  # noqa: E402
import load_flights  # noqa: E402

ONTOLOGY = os.path.join(HERE, "ontology", "Fraud.json")


def load(fuse, os_url, data=None, reset=True, chunk_rows=5000):
    """loads the generated data (generated with the default seed when None); returns the number of problems"""
    return load_flights.load(fuse, os_url, data or fraud_data.generate(), reset, chunk_rows, ontology_file=ONTOLOGY)


def write_csv(data, directory):
    os.makedirs(directory, exist_ok=True)
    for label, (_, header, rows) in data.items():
        with open(os.path.join(directory, f"{label}.csv"), "wb") as f:
            for part in load_flights.csv_chunks(header, rows, len(rows) or 1):
                f.write(part)


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse", help="YANG-DB base URL")
    p.add_argument("--opensearch", default="http://localhost:9200", help="OpenSearch URL behind YANG-DB (counts)")
    p.add_argument("--seed", type=int, default=fraud_data.SEED,
                   help="another seed gives other background data; the queries' answers are for the default seed")
    p.add_argument("--reset", action="store_true", help="drop the Fraud indices first (INSERT rejects existing ids)")
    p.add_argument("--chunk-rows", type=int, default=5000, help="rows per load request")
    p.add_argument("--csv-dir", help="also write the generated CSV files here")
    p.add_argument("--no-load", action="store_true", help="only generate (with --csv-dir: only write the files)")
    a = p.parse_args(argv)

    data = fraud_data.generate(a.seed)
    print("Generated " + ", ".join(f"{label} {len(rows)}" for label, (_, _, rows) in data.items()))
    if a.csv_dir:
        write_csv(data, a.csv_dir)
        print(f"Wrote {len(data)} CSV files to {a.csv_dir}")
    if a.no_load:
        return 0
    problems = load(a.fuse, a.opensearch, data, a.reset, a.chunk_rows)
    print(f"\n{'LOAD OK' if not problems else f'LOAD FAILED: {problems} problem(s)'}")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
