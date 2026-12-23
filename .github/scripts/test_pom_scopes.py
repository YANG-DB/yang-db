#!/usr/bin/env python3
"""AR1 guard: the test framework is test scope only, so it never reaches the runnable server's lib/ folder.

    python3 -m unittest discover -s .github/scripts -p 'test_pom_scopes.py'
"""
import pathlib, unittest
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[2]
NS = {"m": "http://maven.apache.org/POM/4.0.0"}
TEST_ONLY = "fuse-test-framework"


def declarations(pom, artifact):
    """(section, scope) for every declaration of the artifact: section is 'managed' or 'direct'."""
    tree = ET.parse(pom).getroot()
    found = []
    for dep in tree.iterfind(".//m:dependency", NS):
        if dep.findtext("m:artifactId", namespaces=NS) != artifact:
            continue
        managed = any(dep in mgmt.iter() for mgmt in tree.iterfind(".//m:dependencyManagement", NS))
        found.append(("managed" if managed else "direct", dep.findtext("m:scope", namespaces=NS)))
    return found


class PomScopesTest(unittest.TestCase):
    def poms(self):
        return [p for p in ROOT.rglob("pom.xml") if "target" not in p.parts and "node_modules" not in p.parts]

    def test_every_declaration_of_the_test_framework_is_test_scope(self):
        seen = 0
        for pom in self.poms():
            for section, scope in declarations(pom, TEST_ONLY):
                if pom.parent.name == TEST_ONLY:
                    continue
                seen += 1
                self.assertEqual("test", scope, "%s declares %s (%s) without <scope>test</scope>" % (pom, TEST_ONLY, section))
        self.assertGreater(seen, 5, "the scan found no declarations: the guard is not looking at the poms")

    def test_the_distribution_does_not_declare_the_test_framework_at_all(self):
        self.assertEqual([], declarations(ROOT / "distribution" / "pom.xml", TEST_ONLY))


if __name__ == "__main__":
    unittest.main()
