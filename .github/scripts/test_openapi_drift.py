#!/usr/bin/env python3
"""Tests for openapi_drift.py.

    python3 -m unittest discover -s .github/scripts -p 'test_openapi_drift.py'
"""
import os, pathlib, sys, tempfile, unittest

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import openapi_drift as od  # noqa: E402

EXEMPT = set(od.KNOWN_GAPS) | set(od.ALLOWLIST)
CONSTS = {"store": 'appUrlSupplier.queryStoreUrl()', "LANG": '"lang"'}


def spec(*ops):
    paths = {}
    for m, p, extra in ops:
        paths.setdefault(p, {})[m.lower()] = dict(extra)
    return {"openapi": "3.1.0", "paths": paths}


class ResolveTest(unittest.TestCase):
    def test_literalIsKept(self):
        self.assertEqual(od.resolve('"/fuse/health"', {}), "/fuse/health")

    def test_queryStoreUrlAndSuffix(self):
        self.assertEqual(od.resolve('appUrlSupplier.queryStoreUrl() + "/v1/run"', {}), "/fuse/query/v1/run")

    def test_resourceUrlNestsQueryCursorPageFormat(self):
        self.assertEqual(od.resolve('appUrlSupplier.resourceUrl(":queryId", ":cursorId")', {}),
                         "/fuse/query/:queryId/cursor/:cursorId")
        self.assertEqual(od.resolve('appUrlSupplier.resourceUrl(":q", ":c", ":p", ":f") + "/data"', {}),
                         "/fuse/query/:q/cursor/:c/page/:p/format/:f/data")

    def test_storeUrlsAndBaseUrl(self):
        self.assertEqual(od.resolve('appUrlSupplier.cursorStoreUrl(":q")', {}), "/fuse/query/:q/cursor")
        self.assertEqual(od.resolve('appUrlSupplier.pageStoreUrl(":q", ":c")', {}), "/fuse/query/:q/cursor/:c/page")
        self.assertEqual(od.resolve('appUrlSupplier.baseUrl() + "/projection"', {}), "/fuse/projection")
        self.assertEqual(od.resolve("appUrlSupplier.catalogStoreUrl()", {}), "/fuse/catalog/ontology")

    def test_constantsAreFollowed(self):
        self.assertEqual(od.resolve('store + "/:" + LANG + "/run"', CONSTS), "/fuse/query/:lang/run")

    def test_unknownTermIsAnError(self):
        with self.assertRaises(ValueError):
            od.resolve('somethingElse() + "/x"', {})

    def test_plusInsideAStringIsNotASplit(self):
        self.assertEqual(od.resolve('"/a+b"', {}), "/a+b")


class RoutesTest(unittest.TestCase):
    def test_findsRoutesInARegistrarAndSkipsTests(self):
        root = tempfile.mkdtemp()
        d = os.path.join(root, "fuse-service/src/main/java/x")
        os.makedirs(d)
        pathlib.Path(d, "R.java").write_text(
            'class R { void r(Jooby app, AppUrlSupplier appUrlSupplier) {\n'
            '  app.get("/fuse/a/:id",\n    req -> 1);\n'
            '  app.delete(appUrlSupplier.queryStoreUrl() + "/b", (req, res) -> {});\n'
            '  app.post(NOPE + "/c", req -> 1);\n}}')
        t = os.path.join(root, "fuse-service/src/main/java/test")
        os.makedirs(t)
        pathlib.Path(t, "T.java").write_text('class T { void r() { app.get("/in/a/test/dir", x); } }')
        found, bad = od.routes(root)
        self.assertEqual(found, {("GET", "/fuse/a/:id"), ("DELETE", "/fuse/query/b")})
        self.assertEqual(len(bad), 1)
        self.assertIn("NOPE", bad[0])

    def test_skipsAppleDoubleFilesOfExternalDrives(self):
        root = tempfile.mkdtemp()
        d = os.path.join(root, "fuse-service/src/main/java/x")
        os.makedirs(d)
        pathlib.Path(d, "R.java").write_text('class R { void r() { app.get("/fuse/a", x); } }')
        pathlib.Path(d, "._R.java").write_bytes(b"\x00\x05\x16\x07\xff\xfe not utf-8")
        found, bad = od.routes(root)
        self.assertEqual((found, bad), ({("GET", "/fuse/a")}, []))


class CheckTest(unittest.TestCase):
    def test_shapeIgnoresParameterNames(self):
        self.assertEqual(od.shape("/fuse/query/:queryId/x"), od.shape("/fuse/query/{id}/x"))

    def test_matchingSpecPasses(self):
        found = {("GET", "/fuse/q/:id")} | EXEMPT
        self.assertEqual(od.check(found, [], spec(("GET", "/q/{x}", {}))), [])

    def test_routeMissingFromSpecFails(self):
        errs = od.check({("GET", "/fuse/q"), ("GET", "/fuse/new")} | EXEMPT, [], spec(("GET", "/q", {})))
        self.assertEqual(len(errs), 1)
        self.assertIn("GET /fuse/new is not in the spec", errs[0])

    def test_allowlistedRouteIsFine(self):
        self.assertEqual(od.check(set(EXEMPT), [], spec()), [])

    def test_knownGapThatIsNowInTheSpecFails(self):
        errs = od.check(set(EXEMPT), [],
                        spec(("POST", "/catalog/indexProvider", {})))
        self.assertTrue(any("remove it from the ALLOWLIST" in e for e in errs), errs)

    def test_staleAllowlistEntryFails(self):
        errs = od.check(set(), [], spec())
        self.assertTrue(any("no longer a route" in e for e in errs))

    def test_specOperationWithoutRouteFails(self):
        errs = od.check(EXEMPT, [], spec(("GET", "/ghost", {})))
        self.assertEqual(len(errs), 1)
        self.assertIn("GET /fuse/ghost has no route", errs[0])

    def test_duplicateOperationIdFails(self):
        found = EXEMPT | {("GET", "/fuse/a"), ("GET", "/fuse/b")}
        errs = od.check(found, [], spec(("GET", "/a", {"operationId": "x"}), ("GET", "/b", {"operationId": "x"})))
        self.assertEqual(len(errs), 1)
        self.assertIn("operationId x", errs[0])

    def test_unresolvedPathFails(self):
        errs = od.check(EXEMPT, ["R.java: cannot resolve"], spec())
        self.assertEqual(errs, ["unresolved route path: R.java: cannot resolve"])

    def test_validatorErrorsAreReported(self):
        errs = od.check(EXEMPT, [], spec(), lambda s: ["bad spec"])
        self.assertEqual(errs, ["bad spec"])


class ValidatorTest(unittest.TestCase):
    def setUp(self):
        try:
            import openapi_spec_validator  # noqa: F401
        except ImportError:
            self.skipTest("openapi-spec-validator not installed")

    def test_validSpecPasses(self):
        self.assertEqual(od.validator({"openapi": "3.1.0", "info": {"title": "t", "version": "1"}, "paths": {}}), [])

    def test_externalRefIsRejected(self):
        bad = {"openapi": "3.1.0", "info": {"title": "t", "version": "1"}, "paths": {},
               "components": {"schemas": {"Q": {"$ref": "/fuse/query/v1/schema"}}}}
        errs = od.validator(bad)
        self.assertEqual(len(errs), 1)
        self.assertIn("rejects the spec", errs[0])


class RepoTest(unittest.TestCase):
    def test_theRepositorySpecMatchesTheRoutes(self):
        import json
        found, bad = od.routes()
        s = json.load(open(os.path.join(od.ROOT, od.SPEC), encoding="utf-8"))
        self.assertEqual(od.check(found, bad, s), [])

    def test_theInlinedV1SchemaHasNoExternalRefs(self):
        import json
        s = json.load(open(os.path.join(od.ROOT, od.SPEC), encoding="utf-8"))
        refs = set()

        def walk(o):
            if isinstance(o, dict):
                if isinstance(o.get("$ref"), str):
                    refs.add(o["$ref"])
                for v in o.values():
                    walk(v)
            elif isinstance(o, list):
                for v in o:
                    walk(v)
        walk(s)
        self.assertEqual([r for r in refs if not r.startswith("#/")], [])
        self.assertTrue(all(r[len("#/components/schemas/"):] in s["components"]["schemas"]
                            for r in refs if r.startswith("#/components/schemas/")))

    def test_errorBudgetEnumListsEveryBudgetTheEngineRefusesOn(self):
        import json
        s = json.load(open(os.path.join(od.ROOT, od.SPEC), encoding="utf-8"))
        enum = s["components"]["schemas"]["Error"]["properties"]["budget"]["enum"]
        self.assertEqual(set(enum), (set(s["components"]["schemas"]["TraversalBudget"]["properties"]) - {"onBreach"}) | {"scanLimit"})

    def test_everyQueryCursorPageProjectionCatalogHealthRouteHasAnOperationId(self):
        import json
        s = json.load(open(os.path.join(od.ROOT, od.SPEC), encoding="utf-8"))
        missing = [f"{m.upper()} {p}" for p, item in s["paths"].items() for m, op in item.items()
                   if m in ("get", "post", "put", "delete")
                   and (p.startswith(("/query", "/projection", "/catalog")) or p in ("/health", "/version"))
                   and "operationId" not in op]
        self.assertEqual(missing, [])


if __name__ == "__main__":
    unittest.main()
