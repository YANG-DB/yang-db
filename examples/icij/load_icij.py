#!/usr/bin/env python3
"""Load the Offshore Leaks showcase (S6) into YANG-DB as the Offshore ontology, through the documented API: idgen/init,
POST catalog/ontology, load/ontology/Offshore/init, then the CSV loader for every type (the same sequence as
examples/fraud, through examples/flights/load_flights.py, which this script reuses).

Two sources, the same ontology:

    python3 examples/icij/load_icij.py --reset                 # the generated stand-in (icij_data.py), the default

    python3 examples/icij/load_icij.py --download /tmp/icij --jurisdiction SAM --limit 500 --reset
    python3 examples/icij/load_icij.py --from-icij /tmp/icij --jurisdiction SAM --limit 500 --reset
                                                               # a slice of the real ICIJ database

THE REAL DATABASE IS NOT IN THIS REPOSITORY. --download fetches ICIJ's bulk CSV file (about 73 MB zipped, 2 million
nodes) from offshoreleaks.icij.org into the folder you name. Using it means accepting ICIJ's terms: the database is
under the Open Database Licence (ODbL), its contents under CC BY-SA, and the data names real people and companies
(https://offshoreleaks.icij.org/terms-of-use). Whatever you publish from it must credit the International Consortium
of Investigative Journalists and the Offshore Leaks Database, and keep the same licences.

A slice (--jurisdiction, --limit) is the first --limit companies of that jurisdiction code (the `jurisdiction` column of
nodes-entities.csv, e.g. SAM for Samoa), plus every record linked to them by a kept relationship, plus the links among
those records. Relationship kinds the ontology has no type for (similar, underlying, same_as, ...) are skipped and
counted. The queries' answers on the stand-in (README.md) do not hold for a slice.

--csv-dir writes the CSV files that would be loaded; --no-load only generates. Python 3 standard library only.
"""
import argparse, csv, os, sys, urllib.request, zipfile
from datetime import datetime

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "flights"))
import icij_data  # noqa: E402
import load_flights  # noqa: E402

ONTOLOGY = os.path.join(HERE, "ontology", "Offshore.json")
DOWNLOAD_URL = "https://offshoreleaks-data.icij.org/offshoreleaks/csv/full-oldb.LATEST.zip"
ATTRIBUTION = ("Data: ICIJ Offshore Leaks Database (https://offshoreleaks.icij.org), International Consortium of "
               "Investigative Journalists; database under the ODbL, contents under CC BY-SA.")

NODE_FILES = {"Entity": "nodes-entities.csv", "Officer": "nodes-officers.csv", "Intermediary": "nodes-intermediaries.csv",
              "Address": "nodes-addresses.csv", "Other": "nodes-others.csv"}
# the real column of each ontology column, per node type; ids are ICIJ's node_id
NODE_COLUMNS = {
    "Officer": {"name": "name", "countries": "countries", "countryCodes": "country_codes", "sourceId": "sourceID"},
    "Entity": {"name": "name", "jurisdiction": "jurisdiction", "jurisdictionDescription": "jurisdiction_description",
               "companyType": "company_type", "status": "status", "incorporationDate": "incorporation_date",
               "countryCodes": "country_codes", "sourceId": "sourceID"},
    "Intermediary": {"name": "name", "status": "status", "countryCodes": "country_codes", "sourceId": "sourceID"},
    "Address": {"address": "address", "countryCodes": "country_codes", "sourceId": "sourceID"},
    "Other": {"name": "name", "otherType": "type", "jurisdiction": "jurisdiction", "countryCodes": "country_codes",
              "sourceId": "sourceID"},
}
DATE_COLUMNS = {"incorporationDate", "startDate", "endDate"}
EDGE_COLUMNS = {
    "OfficerOf": {"link": "link", "status": "status", "startDate": "start_date", "endDate": "end_date", "sourceId": "sourceID"},
    "IntermediaryOf": {"link": "link", "status": "status", "sourceId": "sourceID"},
    "RegisteredAddress": {"link": "link", "sourceId": "sourceID"},
    "ConnectedTo": {"link": "link", "sourceId": "sourceID"},
    "SameNameAs": {"link": "link", "sourceId": "sourceID"},
    "SameCompanyAs": {"link": "link", "sourceId": "sourceID"},
}
REL_LABEL = {"officer_of": "OfficerOf", "intermediary_of": "IntermediaryOf", "registered_address": "RegisteredAddress",
             "connected_to": "ConnectedTo", "same_name_as": "SameNameAs", "same_company_as": "SameCompanyAs"}


def iso_date(text):
    """ICIJ writes 23-MAR-2006; the ontology's date is 2006-03-23; blank or unreadable stays blank"""
    text = (text or "").strip()
    for fmt in ("%d-%b-%Y", "%Y-%m-%d"):
        try:
            return datetime.strptime(text.title() if fmt == "%d-%b-%Y" else text, fmt).strftime("%Y-%m-%d")
        except ValueError:
            pass
    return ""


def download(directory, url=DOWNLOAD_URL):
    """fetches ICIJ's bulk CSV zip into directory and unpacks it; returns the directory"""
    os.makedirs(directory, exist_ok=True)
    target = os.path.join(directory, "full-oldb.zip")
    print(ATTRIBUTION)
    print(f"Downloading {url} (about 73 MB) ...")
    urllib.request.urlretrieve(url, target)
    return unzip(target, directory)


def unzip(path, directory):
    with zipfile.ZipFile(path) as z:
        for name in z.namelist():
            if name.endswith(".csv") and os.path.basename(name) == name:  # flat files only, no path tricks
                z.extract(name, directory)
    return directory


def _rows(path):
    with open(path, newline="", encoding="utf-8-sig") as f:
        yield from csv.DictReader(f)


def read_icij(directory, jurisdiction=None, limit=None):
    """a slice of ICIJ's bulk CSV files as generate()'s {label: (kind, header, rows)}, plus a report of what was
    skipped: ({label: rows}, {"skipped": {rel_type, start type, end type: count}}). Without a jurisdiction, all of it."""
    kinds, seeds = {}, []
    for label, name in NODE_FILES.items():
        for r in _rows(os.path.join(directory, name)):
            kinds[r["node_id"]] = label
            if (label == "Entity" and jurisdiction and r["jurisdiction"] == jurisdiction
                    and (limit is None or len(seeds) < limit)):
                seeds.append(r["node_id"])
    rels, skipped = [], {}
    for line, r in enumerate(_rows(os.path.join(directory, "relationships.csv")), start=2):
        label = REL_LABEL.get(r["rel_type"])
        pair = (kinds.get(r["node_id_start"]), kinds.get(r["node_id_end"]))
        if label is None or None in pair or pair not in _declared_pairs()[label]:
            key = (r["rel_type"], *pair)
            skipped[key] = skipped.get(key, 0) + 1
            continue
        rels.append((line, label, r, pair))
    if jurisdiction:
        seed = set(seeds)
        keep = set(seed)
        for _, _, r, _ in rels:
            if r["node_id_start"] in seed or r["node_id_end"] in seed:
                keep.update((r["node_id_start"], r["node_id_end"]))
        rels = [x for x in rels if x[2]["node_id_start"] in keep and x[2]["node_id_end"] in keep]
        nodes = keep
    else:
        nodes = None
    data = {label: ("vertex", ["id"] + list(cols), []) for label, cols in NODE_COLUMNS.items()}
    for label, name in NODE_FILES.items():
        cols = NODE_COLUMNS[label]
        for r in _rows(os.path.join(directory, name)):
            if nodes is None or r["node_id"] in nodes:
                data[label][2].append([r["node_id"]] + [iso_date(r[c]) if k in DATE_COLUMNS else r[c]
                                                         for k, c in cols.items()])
    for label, cols in EDGE_COLUMNS.items():
        data[label] = ("edge", ["id", "entityA.id", "entityA.type", "entityB.id", "entityB.type"] + list(cols), [])
    for line, label, r, (a, b) in rels:
        data[label][2].append([f"R{line}", r["node_id_start"], a, r["node_id_end"], b]
                              + [iso_date(r[c]) if k in DATE_COLUMNS else r[c] for k, c in EDGE_COLUMNS[label].items()])
    return data, {"skipped": skipped}


def _declared_pairs():
    import json
    if not hasattr(_declared_pairs, "cache"):
        onto = json.load(open(ONTOLOGY))
        _declared_pairs.cache = {r["rType"]: {(p["eTypeA"], p["eTypeB"]) for p in r["ePairs"]}
                                 for r in onto["relationshipTypes"]}
    return _declared_pairs.cache


def load(fuse, os_url, data, reset=True, chunk_rows=5000):
    """loads data (icij_data.generate() or read_icij()); returns the number of problems"""
    return load_flights.load(fuse, os_url, data, reset, chunk_rows, ontology_file=ONTOLOGY)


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
    p.add_argument("--seed", type=int, default=icij_data.SEED,
                   help="another seed gives other background data; the queries' answers are for the default seed")
    p.add_argument("--download", metavar="DIR", help="download ICIJ's bulk CSV files into DIR, then load from them")
    p.add_argument("--from-icij", metavar="DIR", help="load the real ICIJ CSV files from DIR instead of the stand-in")
    p.add_argument("--jurisdiction", help="with the real files: only companies of this jurisdiction code, and their records")
    p.add_argument("--limit", type=int, help="with --jurisdiction: at most this many companies")
    p.add_argument("--reset", action="store_true", help="drop the Offshore indices first (INSERT rejects existing ids)")
    p.add_argument("--chunk-rows", type=int, default=5000, help="rows per load request")
    p.add_argument("--csv-dir", help="also write the CSV files here")
    p.add_argument("--no-load", action="store_true", help="only generate (with --csv-dir: only write the files)")
    a = p.parse_args(argv)

    if a.limit and not a.jurisdiction:
        p.error("--limit needs --jurisdiction")
    real = a.from_icij or (download(a.download) if a.download else None)
    if real:
        if not a.jurisdiction:
            print("Loading the whole database (2 million nodes) is far more than a laptop needs: "
                  "add --jurisdiction CODE --limit N for a slice.", file=sys.stderr)
        data, report = read_icij(real, a.jurisdiction, a.limit)
        print(ATTRIBUTION)
        print("Skipped relationships (no type in the Offshore ontology): "
              + (", ".join(f"{'/'.join(map(str, k))} {n}" for k, n in sorted(report["skipped"].items())) or "none"))
    else:
        data = icij_data.generate(a.seed)
        print("Generated STAND-IN data (fictional; not ICIJ data)")
    print("Rows: " + ", ".join(f"{label} {len(rows)}" for label, (_, _, rows) in data.items()))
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
