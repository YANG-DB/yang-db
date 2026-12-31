#!/usr/bin/env python3
"""Keep the served OpenAPI spec in step with the engine's routes (F12, spec work item 8).

  --check   (default) exit 1 when
            - a route registered with app.get/post/put/delete(...) in the route registrars is missing from the spec
              (and is neither allowlisted nor in KNOWN_GAPS),
            - a KNOWN_GAPS or ALLOWLIST entry is no longer needed (the route is in the spec, or gone),
            - a spec operation has no route in the registrars,
            - two operations share an operationId,
            - `openapi-spec-validator` rejects the spec.
  --list    print the routes found and exit 0

The route's path argument is resolved from string literals, the AppUrlSupplier calls (baseUrl, queryStoreUrl, resourceUrl,
cursorStoreUrl, pageStoreUrl, catalogStoreUrl) and String constants in the scanned files; a path it cannot resolve is an
error, so a new way of writing a path is noticed. Path parameter names are ignored (`:queryId` matches `{id}`).
Needs `pip install openapi-spec-validator`. Stdlib otherwise."""
import json, os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SPEC = "distribution/resources/assembly/Dragons/public/assets/swagger/openapi.json"
SERVER = "/fuse"  # the spec's servers[0].url
REGISTRAR_DIRS = ["fuse-service/src/main/java", "extensions", "examples/dragons/ext/src/main/java"]
BASE = "/fuse"  # DefaultAppUrlSupplier("/fuse") in FuseApp

# Routes that are not API calls: not in the spec on purpose.
ALLOWLIST = {
    ("GET", "/"): "HTML home page",
    ("GET", "/fuse/metrics"): "Prometheus text",
    ("GET", "/dragons/swagger"): "Dragons playground page (its own spec)",
    ("GET", "/dragons/swagger/openapi.json"): "Dragons playground spec",
    ("POST", "/fuse/dragons/tutorial/load"): "an example extension, in the playground spec",
}
# Real API routes the spec does not describe yet. Spec work item 11 (docs/revival/PYTHON_CLIENT_DESIGN.md section 5)
# adds them; remove each entry when it does (the check fails on an entry that is no longer missing).
KNOWN_GAPS = {
    ("POST", "/fuse/catalog/indexProvider"): "item 11",
    ("GET", "/fuse/catalog/indexProvider/:id"): "item 11",
    ("POST", "/fuse/mapping/suggest"): "item 11: in docs/spec/mapping/openapi.yaml",
    ("POST", "/fuse/mapping/validate"): "item 11: in docs/spec/mapping/openapi.yaml",
    ("POST", "/fuse/mapping/register"): "item 11: in docs/spec/mapping/openapi.yaml",
    ("POST", "/fuse/mapping/r2rml"): "item 11: in docs/spec/mapping/openapi.yaml",
    ("GET", "/fuse/mapping/plugins"): "item 11: in docs/spec/mapping/openapi.yaml",
}

CALL = re.compile(r"\b(?:app|jooby)\.(get|post|put|delete)\(")
CONST = re.compile(r"\bString\s+(\w+)\s*=\s*([^;]+);")


def java_files(root=ROOT):
    for d in REGISTRAR_DIRS:
        for dp, dn, fn in os.walk(os.path.join(root, d)):
            dn[:] = [x for x in dn if x not in ("test", "target")]
            for f in fn:
                if f.endswith(".java") and not f.startswith("._"):  # AppleDouble files on external drives
                    yield os.path.join(dp, f)


def split_top(s, sep):
    """split s on sep at bracket depth 0 and outside string literals"""
    parts, depth, cur, q = [], 0, "", False
    for i, ch in enumerate(s):
        if ch == '"' and (i == 0 or s[i - 1] != "\\"):
            q = not q
        if not q:
            if ch in "([{":
                depth += 1
            elif ch in ")]}":
                depth -= 1
            elif ch == sep and depth == 0:
                parts.append(cur)
                cur = ""
                continue
        cur += ch
    parts.append(cur)
    return parts


def first_argument(text, start):
    """the text of the first call argument, from just after the opening parenthesis"""
    depth, q = 0, False
    for i in range(start, len(text)):
        ch = text[i]
        if ch == '"' and text[i - 1] != "\\":
            q = not q
        if q:
            continue
        if ch in "([{":
            depth += 1
        elif ch in ")]}":
            if depth == 0:
                return text[start:i]
            depth -= 1
        elif ch == "," and depth == 0:
            return text[start:i]
    raise ValueError("unterminated call")


def constants(files):
    c = {}
    for f in files:
        for name, expr in CONST.findall(open(f, encoding="utf-8").read()):
            c[name] = expr.strip()
    return c


def literal_args(s):
    return [a.strip().strip('"') for a in split_top(s, ",") if a.strip()]


def resolve(expr, consts, depth=0):
    """the path an expression builds, or raise ValueError"""
    if depth > 8:
        raise ValueError("too deep: " + expr)
    out = ""
    for term in split_top(expr, "+"):
        term = term.strip()
        if len(term) >= 2 and term[0] == term[-1] == '"':
            out += term[1:-1]
            continue
        m = re.fullmatch(r"(?:\w+\.)?(\w+)\((.*)\)", term, re.S)
        if m and m.group(1) in ("baseUrl", "queryStoreUrl", "catalogStoreUrl", "cursorStoreUrl", "pageStoreUrl", "resourceUrl"):
            fn, args = m.group(1), literal_args(m.group(2))
            if fn == "baseUrl":
                out += BASE
            elif fn == "queryStoreUrl":
                out += BASE + "/query"
            elif fn == "catalogStoreUrl":
                out += BASE + "/catalog/ontology"
            elif fn == "cursorStoreUrl":
                out += f"{BASE}/query/{args[0]}/cursor"
            elif fn == "pageStoreUrl":
                out += f"{BASE}/query/{args[0]}/cursor/{args[1]}/page"
            else:
                names = ["query", "cursor", "page", "format"]
                out += BASE + "".join(f"/{names[i]}/{a}" for i, a in enumerate(args))
            continue
        if re.fullmatch(r"\w+", term) and term in consts:
            out += resolve(consts[term], consts, depth + 1)
            continue
        raise ValueError("cannot resolve path term `%s` in `%s`" % (term, expr.strip()))
    return out


def routes(root=ROOT):
    """({(METHOD, path)}, [unresolved]) for every app.get/post/put/delete in the registrars"""
    files = list(java_files(root))
    consts = constants(files)
    found, bad = set(), []
    for f in files:
        text = open(f, encoding="utf-8").read()
        for m in CALL.finditer(text):
            expr = first_argument(text, m.end())
            try:
                found.add((m.group(1).upper(), resolve(expr, consts)))
            except ValueError as e:
                bad.append(f"{os.path.relpath(f, root)}: {e}")
    return found, bad


def shape(path):
    """a path with every parameter (`:name` or `{name}`) as `{}`; trailing slash dropped"""
    p = re.sub(r"(:\w+|\{[^}]*\})", "{}", path)
    return p if p == "/" else p.rstrip("/")


def spec_operations(spec):
    ops = {}
    for path, item in spec.get("paths", {}).items():
        for m, op in item.items():
            if m in ("get", "post", "put", "delete", "patch"):
                ops[(m.upper(), shape(SERVER + (path if path != "/" else "")))] = op
    return ops


def check(found, bad, spec, validate=None):
    errs = ["unresolved route path: " + b for b in bad]
    ops = spec_operations(spec)
    seen = {(m, shape(p)): (m, p) for m, p in found}
    for key, (m, p) in sorted(seen.items()):
        if key in ops or (m, p) in ALLOWLIST:
            continue
        if (m, p) not in KNOWN_GAPS:
            errs.append(f"route {m} {p} is not in the spec: add it, or (if it is not an API call) allowlist it")
    for (m, p), why in {**ALLOWLIST, **KNOWN_GAPS}.items():
        if (m, shape(p)) in ops:
            errs.append(f"{m} {p} is in the spec now: remove it from the ALLOWLIST / KNOWN_GAPS ({why})")
        elif (m, shape(p)) not in seen:
            errs.append(f"{m} {p} is no longer a route: remove it from the ALLOWLIST / KNOWN_GAPS")
    for key in sorted(ops):
        if key not in seen:
            errs.append(f"spec operation {key[0]} {key[1]} has no route in the registrars")
    ids = {}
    for key, op in ops.items():
        oid = op.get("operationId")
        if oid:
            ids.setdefault(oid, []).append(key)
    for oid, keys in ids.items():
        if len(keys) > 1:
            errs.append(f"operationId {oid} is used by {len(keys)} operations")
    if validate:
        errs += validate(spec)
    return errs


def validator(spec):
    try:
        from openapi_spec_validator import validate
    except ImportError:
        return ["openapi-spec-validator is not installed: pip install openapi-spec-validator"]
    try:
        validate(spec)
    except Exception as e:  # the validator's errors are many classes
        return ["openapi-spec-validator rejects the spec: " + str(e).splitlines()[0]]
    return []


def main():
    found, bad = routes()
    if "--list" in sys.argv:
        for m, p in sorted(found, key=lambda x: (x[1], x[0])):
            print(m, p)
        return 0
    spec = json.load(open(os.path.join(ROOT, SPEC), encoding="utf-8"))
    errs = check(found, bad, spec, validator)
    print(f"{len(found)} routes, {len(spec_operations(spec))} spec operations, {len(ALLOWLIST)} allowlisted, "
          f"{len(KNOWN_GAPS)} known gaps")
    for e in errs:
        print("FAIL " + e)
    return 1 if errs else 0


if __name__ == "__main__":
    sys.exit(main())
