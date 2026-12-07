#!/usr/bin/env python3
"""Tests for cypher_coverage.py.

    python3 -m unittest discover -s .github/scripts -p 'test_cypher_coverage.py'
"""
import os, pathlib, sys, tempfile, unittest

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import cypher_coverage as cc  # noqa: E402


def row(**kw):
    r = {"id": "x", "feature": "f", "group": "clause", "status": "refused", "evidence": "none", "note": ""}
    r.update(kw)
    return r


class CypherCoverageTest(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.mkdtemp()
        os.makedirs(os.path.join(self.root, "docs/revival"))
        pathlib.Path(self.root, "docs/revival/KNOWN_ISSUES.md").write_text("### Q35 later clauses\n")
        pathlib.Path(self.root, "A.java").write_text("class ATest { void doesIt() {} }")
        self.files = ["m/A/ATest.java"]
        os.makedirs(os.path.join(self.root, "m/A"))
        pathlib.Path(self.root, "m/A/ATest.java").write_text("class ATest { void doesIt() {} }")

    def errs(self, **kw):
        return cc.check([row(**kw)], self.root, self.files)

    def test_parseReadsFlatRows(self):
        rows = cc.parse('rows:\n  - id: a\n    feature: "F x"\n    status: refused\n  - id: b\n')
        self.assertEqual([r["id"] for r in rows], ["a", "b"])
        self.assertEqual(rows[0]["feature"], "F x")

    def test_validTestEvidencePasses(self):
        self.assertEqual(self.errs(status="supported", evidence="test:ATest#doesIt"), [])

    def test_missingClassFails(self):
        self.assertTrue(self.errs(evidence="test:NopeTest"))

    def test_missingMethodFails(self):
        self.assertTrue(self.errs(evidence="test:ATest#gone"))

    def test_supportedNeedsEvidence(self):
        self.assertTrue(self.errs(status="supported", evidence="none"))

    def test_unknownIssueFails(self):
        self.assertEqual(self.errs(evidence="issue:Q35"), [])
        self.assertTrue(self.errs(evidence="issue:Q99"))

    def test_badStatusAndDuplicateIdFail(self):
        self.assertTrue(self.errs(status="maybe"))
        self.assertTrue(cc.check([row(), row()], self.root, self.files))

    def test_tckCountsSumTheRowsGroups(self):
        res = {"groups": {"a": {"accepted": 1, "refused": 2, "error": 3, "measured": 6},
                          "b": {"accepted": 4, "refused": 0, "error": 0, "measured": 4}}}
        self.assertEqual(cc.tck_counts(row(tck="a, b"), res), (5, 2, 3, 10))
        self.assertIsNone(cc.tck_counts(row(tck="a, missing"), res))
        self.assertIsNone(cc.tck_counts(row(), res))
        self.assertEqual(len(cc.tck_report([row(tck="a"), row()], res)), 1)

    def test_theRealInventoryPasses(self):
        rows = cc.parse(pathlib.Path(cc.YML).read_text())
        self.assertGreater(len(rows), 40)
        self.assertEqual(cc.check(rows), [])


if __name__ == "__main__":
    unittest.main()
