#!/usr/bin/env python3
"""Registers the "Animals" variant of the Dragons ontology that the class hierarchies page (docs/examples/hierarchies)
queries (ROADMAP F47): an entity type `Animal` with no index of its own, and `parentType: ["Animal"]` on Dragon and
Horse. The variant is registered as its own ontology, DragonsAnimals, over the same indices as Dragons (a copy of
Dragons' index provider under the new name), so the Dragons ontology and its queries stay as they are.

    python3 docker/e2e/register_animals.py                    # the engine at http://localhost:8888/fuse, Dragons loaded
    python3 docker/e2e/register_animals.py --fuse http://localhost:18888/fuse

Python 3 standard library only.
"""
import argparse, json, os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import load_tutorial  # noqa: E402  (http(), and the Dragons ontology's path)

NAME = "DragonsAnimals"
PROVIDER = os.path.join(load_tutorial.REPO, "distribution", "resources", "assembly", "Dragons", "indexProvider",
                        "DragonsIndexProvider.conf")
SUBTYPES = ("Dragon", "Horse")


def animal_ontology(dragons, name=NAME):
    """Dragons' ontology (a dict) as the Animals variant: Dragon and Horse are kinds of Animal. A copy; the input is kept."""
    o = json.loads(json.dumps(dragons))
    o["ont"] = name
    for e in o["entityTypes"]:
        if e["eType"] in SUBTYPES:
            e["parentType"] = ["Animal"]
    o["entityTypes"].append({"eType": "Animal", "name": "Animal", "metadata": ["id", "type"], "properties": ["name"]})
    return o


def cyclic(variant):
    """The variant with a cycle: Animal is a kind of Dragon, which is a kind of Animal. A copy."""
    o = json.loads(json.dumps(variant))
    next(e for e in o["entityTypes"] if e["eType"] == "Animal")["parentType"] = ["Dragon"]
    return o


def animal_provider(provider, name=NAME):
    """Dragons' index provider (a dict) under the variant's name. A copy."""
    p = json.loads(json.dumps(provider))
    p["ontology"] = name
    return p


def register(fuse, name=NAME):
    """Registers the variant's ontology and index provider; returns the ontology (the engine's copy)."""
    dragons = load_tutorial.http("GET", f"{fuse}/catalog/ontology/Dragons")["data"]
    variant = animal_ontology(dragons, name)
    load_tutorial.http("POST", f"{fuse}/catalog/ontology", variant)
    load_tutorial.http("POST", f"{fuse}/catalog/indexProvider", animal_provider(json.load(open(PROVIDER)), name))
    return variant


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fuse", default="http://localhost:8888/fuse", help="Fuse base URL")
    a = p.parse_args(argv)
    register(a.fuse)
    print(f"registered {NAME}: Dragon and Horse are kinds of Animal (queries: ontology={NAME})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
