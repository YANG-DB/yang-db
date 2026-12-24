#!/usr/bin/env python3
"""F47: the Animals variant of the Dragons ontology that the hierarchies page queries. No network."""
import json, os, sys, unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import register_animals as ra  # noqa: E402

DRAGONS = os.path.join(ra.load_tutorial.ONTOLOGY)


class AnimalVariantTest(unittest.TestCase):
    def setUp(self):
        self.dragons = json.load(open(DRAGONS))

    def types(self, o):
        return {e["eType"]: e for e in o["entityTypes"]}

    def test_dragon_and_horse_are_kinds_of_animal(self):
        t = self.types(ra.animal_ontology(self.dragons))
        self.assertEqual(t["Dragon"]["parentType"], ["Animal"])
        self.assertEqual(t["Horse"]["parentType"], ["Animal"])
        self.assertNotIn("parentType", t["Person"])
        self.assertEqual(t["Animal"]["properties"], ["name"])

    def test_the_variant_has_its_own_name_and_the_input_is_kept(self):
        o = ra.animal_ontology(self.dragons)
        self.assertEqual(o["ont"], "DragonsAnimals")
        self.assertEqual(self.dragons["ont"], "Dragons")
        self.assertNotIn("Animal", self.types(self.dragons))

    def test_relationships_are_not_inherited(self):
        pairs = {(p["eTypeA"], p["eTypeB"]) for r in ra.animal_ontology(self.dragons)["relationshipTypes"] for p in r["ePairs"]}
        self.assertFalse([p for p in pairs if "Animal" in p], "ePairs name the concrete types (F47 not done 3)")

    def test_the_cyclic_variant_makes_animal_a_kind_of_dragon(self):
        v = ra.animal_ontology(self.dragons)
        c = ra.cyclic(v)
        self.assertEqual(self.types(c)["Animal"]["parentType"], ["Dragon"])
        self.assertNotIn("parentType", self.types(v)["Animal"])

    def test_the_provider_is_dragons_under_the_new_name(self):
        provider = json.load(open(ra.PROVIDER))
        p = ra.animal_provider(provider)
        self.assertEqual(p["ontology"], "DragonsAnimals")
        self.assertEqual(provider["ontology"], "Dragons")
        self.assertEqual(p["entities"], provider["entities"])
        self.assertFalse([e for e in p["entities"] if e["type"] == "Animal"], "Animal has no index of its own")


class SubtypesRecordingTest(unittest.TestCase):
    """record_example_pages.subtypes_of: a class query is compared with the same query for each subtype."""

    def rows(self, answers):
        import record_example_pages as rec
        def fake_run(fuse, ont, cypher, **params):
            return "id", {"assignments": [{"entities": [{"eTag": ["a"], "eType": t, "id": str(i)}]} for i, t in enumerate(answers[cypher])]}
        rec.run = fake_run
        return rec

    def test_equal_when_the_class_rows_are_the_twins_together(self):
        q = {"cypher": "MATCH (a:Animal) RETURN *", "twins": ["Dragon", "Horse"]}
        rec = self.rows({q["cypher"]: ["Dragon", "Horse", "Dragon"], "MATCH (a:Dragon) RETURN *": ["Dragon"] * 2,
                         "MATCH (a:Horse) RETURN *": ["Horse"]})
        s = rec.subtypes_of("f", "o", q)
        self.assertTrue(s["same"])
        self.assertEqual((s["rows"], s["byType"], s["twins"]), (3, {"Dragon": 2, "Horse": 1}, {"Dragon": 2, "Horse": 1}))

    def test_not_equal_when_a_subtype_is_missing(self):
        q = {"cypher": "MATCH (a:Animal) RETURN *", "twins": ["Dragon", "Horse"]}
        rec = self.rows({q["cypher"]: ["Dragon"], "MATCH (a:Dragon) RETURN *": ["Dragon"], "MATCH (a:Horse) RETURN *": ["Horse"]})
        self.assertFalse(rec.subtypes_of("f", "o", q)["same"])


if __name__ == "__main__":
    unittest.main()
