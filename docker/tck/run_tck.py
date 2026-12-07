#!/usr/bin/env python3
"""F36.2: translate-only run of the openCypher TCK against YANG-DB's Cypher route (design: docs/revival/F36_TCK.md).

For each read-only scenario of the TCK the runner sends its query to `POST /fuse/query/cypher` without a cursor
request, so the query is transformed, rewritten and validated but never executed, and then deletes the stored query.
The outcome is one of:
  accepted  the route answers without an error (translates and validates)
  refused   an explicit refusal: "Unsupported Cypher ..." or "... is not supported"
  error     anything else (parser failure, unexpected message, exception class, HTTP failure, timeout). A crash is
            always `error`, never `refused`.
No graph is loaded and the TCK's expected rows are ignored: this never says whether a result is correct.
Scenarios that expect an error are reported apart as `negative`.

    python3 docker/tck/run_tck.py                    # fetch TCK 2024.3, run, write docker/tck/results.json
    python3 docker/tck/run_tck.py --features DIR     # use an unpacked tck/features directory
    python3 docker/tck/run_tck.py --dry-run          # parse and count only; no service needed
Stdlib only. The feature files are read as text and nothing from them is executed."""
import argparse, collections, io, json, os, re, subprocess, sys, tarfile, time, urllib.error, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
TCK_RELEASE = "2024.3"
TCK_COMMIT = "677cbafabb8c3c5eed458fd3b1ec0daec8d67d23"
TCK_URL = "https://codeload.github.com/opencypher/openCypher/tar.gz/refs/tags/" + TCK_RELEASE
CLAIM = "accepted = translates and validates; not a result-correctness claim"
ONTOLOGY = "TCK"
ROUTE = "POST /fuse/query/cypher (no cursor)"

# ---------------------------------------------------------------- fetching

def fetch_tck(dest, url=TCK_URL):
    """Download the pinned tarball, check its commit SHA (the tarball's pax comment) and extract only the .feature
    files, LICENSE and NOTICE into dest. Returns dest/tck/features."""
    with urllib.request.urlopen(url, timeout=120) as r:
        data = r.read()
    tf = tarfile.open(fileobj=io.BytesIO(data), mode="r:gz")
    sha = tf.pax_headers.get("comment", "")
    if sha != TCK_COMMIT:
        raise SystemExit(f"TCK commit mismatch: got '{sha}', want {TCK_COMMIT}")
    for m in tf.getmembers():
        rel = m.name.split("/", 1)[1] if "/" in m.name else ""
        if not m.isfile() or not (rel in ("LICENSE", "NOTICE") or (rel.startswith("tck/features/") and rel.endswith(".feature"))):
            continue
        out = os.path.join(dest, rel)
        os.makedirs(os.path.dirname(out), exist_ok=True)
        with open(out, "wb") as f:
            f.write(tf.extractfile(m).read())
    return os.path.join(dest, "tck", "features")

# ---------------------------------------------------------------- Gherkin parsing

def split_row(line):
    """Cells of a Gherkin table row; `\\|` is an escaped bar."""
    s = line.strip()
    s = s[1:-1] if s.endswith("|") else s[1:]
    return [c.strip().replace("\\|", "|").replace("\\\\", "\\") for c in re.split(r"(?<!\\)\|", s)]


def parse_feature(text, path):
    """Scenarios of one .feature file: dicts {id, row, group, query, expects_error}. A scenario outline gives one
    dict per Examples row (row is 1-based); scenarios without an `executing query:` step are skipped. `id` is the
    path plus the scenario's own `[n]` number (its position when the name has none). The first query step is used;
    `Given`/`And having executed` setup and expected rows are ignored."""
    lines = text.splitlines()
    scenarios, cur, i = [], None, 0
    while i < len(lines):
        s = lines[i].strip()
        m = re.match(r"^(Scenario Outline|Scenario):\s*(.*)$", s)
        if m:
            cur = {"outline": m.group(1) == "Scenario Outline", "name": m.group(2), "query": None, "pending": False,
                   "expects_error": False, "examples": [], "header": None, "in_examples": False}
            scenarios.append(cur)
        elif cur is not None and s.startswith('"""'):
            body, i = [], i + 1
            while i < len(lines) and not lines[i].strip().startswith('"""'):
                body.append(lines[i])
                i += 1
            if cur["pending"] and cur["query"] is None:
                ind = min((len(l) - len(l.lstrip()) for l in body if l.strip()), default=0)
                cur["query"] = "\n".join(l[ind:] for l in body).strip()
            cur["pending"] = False
        elif cur is not None and s.startswith("Examples:"):
            cur["in_examples"], cur["header"] = True, None
        elif cur is not None and s.startswith("|") and cur["in_examples"]:
            cells = split_row(s)
            if cur["header"] is None:
                cur["header"] = cells
            else:
                cur["examples"].append(dict(zip(cur["header"], cells)))
        elif cur is not None and re.match(r"^(When|And|Given|Then|But)\b", s):
            cur["in_examples"] = False
            if re.match(r"^(When|And)\s+executing query:\s*$", s):
                cur["pending"] = True
            if re.match(r"^(Then|And)\s+an?\s+\w*Error\s+should be raised", s):
                cur["expects_error"] = True
        i += 1
    out = []
    for n, sc in enumerate(scenarios, 1):
        if sc["query"] is None:
            continue
        num = re.match(r"^\[(\d+)\]", sc["name"])
        sid = f"{path}:[{num.group(1) if num else n}]"
        base = {"group": feature_group(path), "expects_error": sc["expects_error"]}
        if sc["outline"] and sc["examples"]:
            for r, ex in enumerate(sc["examples"], 1):
                q = sc["query"]
                for k, v in ex.items():
                    q = q.replace("<" + k + ">", v)
                out.append(dict(base, id=sid, row=r, query=q))
        else:
            out.append(dict(base, id=sid, row=None, query=sc["query"]))
    return out


def feature_group(rel):
    """`clauses/match/Match1.feature` -> `clauses/match`; the two useCases groups share one (design note section 3)."""
    d = os.path.dirname(rel)
    return "useCases" if d.startswith("useCases") else d


def load_scenarios(features_dir):
    out = []
    for root, _, files in os.walk(features_dir):
        for f in sorted(files):
            if f.endswith(".feature"):
                full = os.path.join(root, f)
                rel = os.path.relpath(full, features_dir).replace(os.sep, "/")
                with open(full, encoding="utf-8") as fh:
                    out += parse_feature(fh.read(), rel)
    return sorted(out, key=lambda s: (s["id"], s["row"] or 0))


WRITE_WORDS = re.compile(r"\b(CREATE|MERGE|SET|DELETE|REMOVE)\b", re.I)
LITERALS = re.compile(r"'(?:[^'\\]|\\.)*'|\"(?:[^\"\\]|\\.)*\"|`[^`]*`")
DOT_NAME = re.compile(r"\.\s*\w+")


def is_read_only(query):
    """No whole-word CREATE / MERGE / SET / DELETE / REMOVE outside string literals, backticked names and `.name`."""
    return not WRITE_WORDS.search(DOT_NAME.sub(" ", LITERALS.sub(" ", query)))

# ---------------------------------------------------------------- TCK ontology (schema only, decision D2)

NUM = r"-?\d+(?:\.\d+)?"


def build_ontology(queries):
    """An ontology of the labels, relationship types and property keys that appear in the queries: every entity type
    has every property. A relationship type connects the label pairs it is written between, plus every pair among
    the six most used labels (untyped ends, other directions), to keep the file small. Property type is `int` when
    some query compares the key with a number, else `string`. Schema only: no index, no data."""
    labels, rels, props, ints, seen = collections.Counter(), set(), set(), set(), set()
    for q in queries:
        s = LITERALS.sub(" ", q)
        for m in re.finditer(r"\(\s*\w*\s*:\s*(\w+)[^()]*\)\s*(?:<-|-)\s*\[\s*\w*\s*:\s*(\w+)[^\]]*\]\s*(?:->|-)\s*\(\s*\w*\s*:\s*(\w+)", s):
            seen.add((m.group(2), m.group(1), m.group(3)))
            seen.add((m.group(2), m.group(3), m.group(1)))
        for m in re.finditer(r"\(\s*\w*((?:\s*:\s*\w+)+)", s):
            labels.update(re.findall(r":\s*(\w+)", m.group(1)))
        for m in re.finditer(r"\b(?:WHERE|AND|OR|NOT)\s+\(?\s*\w+\s*((?::\s*\w+)+)", s, re.I):
            labels.update(re.findall(r":\s*(\w+)", m.group(1)))
        for m in re.finditer(r"\[\s*\w*\s*:\s*(\w+(?:\s*\|\s*:?\s*\w+)*)", s):
            rels.update(re.findall(r"\w+", m.group(1)))
        for m in re.finditer(r"(?<!\d)\.\s*([A-Za-z_]\w*)\b(?!\s*\()", s):
            props.add(m.group(1))
        for m in re.finditer(r"\{\s*(\w+)\s*:", s):
            props.add(m.group(1))
        for m in re.finditer(r"\.\s*(\w+)\s*(?:=|<>|<=|>=|<|>)\s*" + NUM + r"\b", s):
            ints.add(m.group(1))
        for m in re.finditer(r"\b" + NUM + r"\s*(?:=|<>|<=|>=|<|>)\s*\w+\s*\.\s*(\w+)", s):
            ints.add(m.group(1))
    top = [l for l, _ in sorted(labels.items(), key=lambda kv: (-kv[1], kv[0]))[:6]]
    labels = sorted(labels) or ["Node"]
    props -= {"id", "type"}
    plist = sorted(props)
    properties = [{"pType": "id", "name": "id", "type": "string"}, {"pType": "type", "name": "type", "type": "string"}]
    properties += [{"pType": p, "name": p, "type": "int" if p in ints else "string"} for p in plist]
    entities = [{"eType": l, "name": l, "metadata": ["id", "type"], "properties": plist} for l in labels]
    def pairs(r):
        ps = {(a, b) for a in top for b in top} | {(a, b) for (rr, a, b) in seen if rr == r}
        return [{"eTypeA": a, "eTypeB": b} for a, b in sorted(ps)]
    relations = [{"rType": r, "name": r, "directional": True, "ePairs": pairs(r), "metadata": ["id", "type"],
                  "properties": []} for r in sorted(rels)]
    return {"ont": ONTOLOGY, "entityTypes": entities, "relationshipTypes": relations, "properties": properties}

# ---------------------------------------------------------------- classification

CRASH = re.compile(r"\b[\w.]*(?-i:Exception|Error)\b|cannot be cast|\bCannot invoke\b|\bat [\w.$]+\([\w.]*:\d+\)|\bjava\.|\bNPE\b", re.I)
REFUSED = re.compile(r"\bUnsupported Cypher\b|\b(?:is|are) not supported\b|Relation with No entity Attached", re.I)
PARSE = re.compile(r"SyntaxException|syntax error|Invalid input|mismatched input|extraneous input|no viable alternative|"
                   r"missing \S+ at|token recognition error|ParseCancellation", re.I)


def classify(http_status, body, exc=None):
    """(outcome, kind, reason) from one route response. `body` is the decoded JSON (or None / raw text). `exc` is a
    transport exception (timeout, connection reset). kind is "" unless the outcome is `error`:
    parse | validation | crash | http."""
    if exc is not None:
        return "error", "crash", f"{type(exc).__name__}: {exc}"[:200]
    data = body.get("data", body) if isinstance(body, dict) else None
    err = None
    if isinstance(data, dict):
        err = data.get("error") if data.get("error") else (data if data.get("errorDescription") or data.get("errorCode") else None)
    if isinstance(err, str):
        err = {"errorDescription": err}
    if err:
        code, desc = str(err.get("errorCode") or ""), str(err.get("errorDescription") or "")
        text = (desc or code)[:200]
        if code.startswith("Unsupported Cypher"):
            return "refused", "", text
        full = code + " " + desc + " " + str(err.get("message") or "")
        # a FuseErrorException toString is a validator message, not a crash: its class name doesn't count
        if CRASH.search(full.replace("FuseErrorException", "").replace("FuseError", "")) or err.get("stackTrace"):
            return "error", "crash", text
        if REFUSED.search(full):
            return "refused", "", text
        if PARSE.search(full):
            return "error", "parse", text
        return "error", "validation", text
    if http_status in (200, 201) and isinstance(data, dict):
        return "accepted", "", ""
    raw = body if isinstance(body, str) else ""
    return "error", "http", (f"HTTP {http_status} {raw}".strip())[:200]

# ---------------------------------------------------------------- client

def http(method, url, body=None, timeout=30):
    """(status, decoded body) of a JSON request; HTTP error statuses are returned, not raised."""
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Content-Type": "application/json", "Accept": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            status, raw = r.status, r.read()
    except urllib.error.HTTPError as e:
        status, raw = e.code, e.read()
    text = raw.decode("utf-8", errors="replace")
    try:
        return status, json.loads(text) if text else None
    except ValueError:
        return status, text


def run_one(fuse, qid, query, timeout=30):
    """Sends one query to the route and deletes the stored resource. Returns (outcome, kind, reason, http, ms)."""
    body = {"id": qid, "name": qid, "ontology": ONTOLOGY, "query": query}
    t0 = time.time()
    try:
        status, resp = http("POST", f"{fuse}/query/cypher", body, timeout)
        result = classify(status, resp)
    except Exception as e:  # noqa: BLE001  timeouts, resets: always `error`
        status, result = 0, classify(0, None, exc=e)
    ms = int((time.time() - t0) * 1000)
    try:
        http("DELETE", f"{fuse}/query/{qid}", None, timeout)
    except Exception:  # noqa: BLE001  cleanup only
        pass
    return result + (status, ms)

# ---------------------------------------------------------------- results

def aggregate(scen):
    """Totals, negative counts and per-group counts from scenario records."""
    def blank():
        return {"measured": 0, "accepted": 0, "refused": 0, "error": 0,
                "negative": {"scenarios": 0, "rejected": 0, "accepted": 0}}
    groups, total = {}, blank()
    for s in scen:
        for agg in (groups.setdefault(s["group"], blank()), total):
            if s["expects_error"]:
                agg["negative"]["scenarios"] += 1
                agg["negative"]["accepted" if s["outcome"] == "accepted" else "rejected"] += 1
            else:
                agg["measured"] += 1
                agg[s["outcome"]] += 1
    return total, dict(sorted(groups.items()))


BUCKETS_FILE = os.path.join(HERE, "buckets.json")
BUCKETS = ("out_of_scope", "planned_gap", "bug")


def load_buckets(path=BUCKETS_FILE):
    with open(path) as f:
        return json.load(f)


def bucket_of(s, cfg):
    """(bucket, roadmap) of one scenario record, or ("", "") when nothing needs attention.
    bug: an expects-error scenario that was accepted, and every `error` outcome (crash, unexpected message).
    out_of_scope: a refusal in a group listed in buckets.json under out_of_scope (deliberately not supported).
    planned_gap: any other refusal; roadmap is the first buckets.json rule whose regex matches the reason."""
    if s["expects_error"]:
        return ("bug", "") if s["outcome"] == "accepted" else ("", "")
    if s["outcome"] == "error":
        return "bug", ""
    if s["outcome"] != "refused":
        return "", ""
    if s["group"] in cfg.get("out_of_scope", {}):
        return "out_of_scope", ""
    for rule in cfg.get("planned_gap", []):
        if re.search(rule["match"], s.get("reason", ""), re.I):
            return "planned_gap", rule["roadmap"]
    return "planned_gap", cfg.get("default_roadmap", "")


def bucket_counts(scen):
    """{bucket: n, "planned_gap_by_roadmap": {id: n}} over scenario records that carry a `bucket`."""
    out = {b: 0 for b in BUCKETS}
    by = {}
    for s in scen:
        if s.get("bucket"):
            out[s["bucket"]] += 1
            if s["bucket"] == "planned_gap":
                by[s["roadmap"] or "unmapped"] = by.get(s["roadmap"] or "unmapped", 0) + 1
    out["planned_gap_by_roadmap"] = dict(sorted(by.items()))
    return out


def build_results(scen, engine, cfg=None, generated=None):
    cfg = cfg if cfg is not None else load_buckets()
    scen = [dict(s) for s in scen]
    for s in scen:
        s["bucket"], s["roadmap"] = bucket_of(s, cfg)
        if not s["bucket"]:
            del s["bucket"]
        if not s["roadmap"]:
            del s["roadmap"]
    total, groups = aggregate(scen)
    for g, c in groups.items():
        c["buckets"] = bucket_counts([s for s in scen if s["group"] == g])
    neg = total.pop("negative")
    totals = {k: total[k] for k in ("measured", "accepted", "refused", "error")}
    return {"claim": CLAIM, "tck": {"release": TCK_RELEASE, "commit": TCK_COMMIT}, "engine": engine, "route": ROUTE,
            "ontology": ONTOLOGY, "generated": generated or time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
            "totals": totals, "negative": neg, "buckets": bucket_counts(scen),
            "out_of_scope_groups": cfg.get("out_of_scope", {}), "groups": groups,
            "scenarios": sorted(scen, key=lambda s: (s["id"], s["row"] or 0))}


def engine_info():
    sha = subprocess.run(["git", "rev-parse", "HEAD"], capture_output=True, text=True, cwd=HERE).stdout.strip()
    version = os.environ.get("YANGDB_VERSION")
    if not version:
        try:
            with open(os.path.join(HERE, "..", "..", "pom.xml")) as f:
                version = re.search(r"<version>([^<]+)</version>", f.read()).group(1)
        except (OSError, AttributeError):
            version = "unknown"
    return {"version": version, "commit": sha}


def summary(res):
    t, n = res["totals"], res["negative"]
    lines = [f"openCypher TCK {res['tck']['release']}, translate-only: of {t['measured']} read-only scenarios, "
             f"accepted {t['accepted']}, refused {t['refused']}, error {t['error']}; "
             f"{n['scenarios']} that expect an error: {n['rejected']} rejected, {n['accepted']} accepted.",
             "'Accepted' means the query translates and passes validation; it does not mean the query returns "
             "the rows the TCK expects."]
    b = res["buckets"]
    lines.append(f"Not accepted, in three buckets: out of scope by design {b['out_of_scope']}, planned gap "
                 f"{b['planned_gap']} (by roadmap item: {b['planned_gap_by_roadmap']}), bug {b['bug']} "
                 "(errors, and error-expecting scenarios that were accepted).")
    for g, c in res["groups"].items():
        if c["measured"]:
            lines.append(f"  {g:36} {c['accepted']:4} accepted {c['refused']:4} refused {c['error']:4} error  of {c['measured']}")
    return "\n".join(lines)


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    p.add_argument("--fuse", default="http://localhost:8888/fuse", help="Fuse base URL")
    p.add_argument("--features", help="unpacked tck/features directory (default: fetch TCK %s)" % TCK_RELEASE)
    p.add_argument("--out", default=os.path.join(HERE, "results.json"))
    p.add_argument("--ontology-out", default=os.path.join(HERE, "tck-ontology.json"))
    p.add_argument("--limit", type=int, help="run only the first N measured scenarios (debugging)")
    p.add_argument("--timeout", type=int, default=30, help="seconds per request")
    p.add_argument("--rebucket", metavar="RESULTS", help="recompute the buckets of an existing results.json in place "
                   "(after editing buckets.json); needs no service")
    p.add_argument("--dry-run", action="store_true", help="parse and count only")
    a = p.parse_args(argv)

    if a.rebucket:
        with open(a.rebucket) as f:
            old = json.load(f)
        res = build_results(old["scenarios"], old["engine"], generated=old["generated"])
        with open(a.rebucket, "w") as f:
            json.dump(res, f, indent=1)
            f.write("\n")
        print(summary(res))
        return 0
    features = a.features
    if not features:
        import tempfile
        features = fetch_tck(tempfile.mkdtemp(prefix="tck-"))
    allsc = load_scenarios(features)
    read_only = [s for s in allsc if is_read_only(s["query"])]
    print(f"{len(allsc)} scenarios parsed, {len(read_only)} read-only "
          f"({sum(s['expects_error'] for s in read_only)} expect an error, "
          f"{sum(not s['expects_error'] for s in read_only)} measured)")
    if a.dry_run:
        return 0
    onto = build_ontology([s["query"] for s in read_only])
    with open(a.ontology_out, "w") as f:
        json.dump(onto, f, indent=1)
    status, resp = http("POST", f"{a.fuse}/catalog/ontology", onto, a.timeout)
    if status >= 400:
        print(f"WARN ontology registration answered HTTP {status}: {str(resp)[:200]} (continuing: it may exist)")

    todo = read_only
    if a.limit:
        todo = [s for s in read_only if not s["expects_error"]][:a.limit]
    scen = []
    for n, s in enumerate(todo):
        outcome, kind, reason, st, ms = run_one(a.fuse, f"tck-{n}", s["query"], a.timeout)
        rec = dict(s, outcome=outcome, http=st, reason=reason, ms=ms)
        if outcome == "error":
            rec["kind"] = kind
        scen.append(rec)
    res = build_results(scen, engine_info())
    with open(a.out, "w") as f:
        json.dump(res, f, indent=1)
        f.write("\n")
    print(summary(res))
    summ = os.environ.get("GITHUB_STEP_SUMMARY")
    if summ:
        with open(summ, "a") as f:
            f.write("### openCypher TCK (translate-only, report only)\n```\n" + summary(res) + "\n```\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
