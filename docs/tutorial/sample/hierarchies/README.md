# Class hierarchies: ask for an Animal, get the dragons and the horses

F47 (YANG-DB 0.20.0, not released yet): a query for a class also matches its subclasses. This walkthrough adds an
`Animal` class above `Dragon` and `Horse` in the Dragons ontology and runs the queries of the
[class hierarchies example page](../../../examples/hierarchies/index.html), which shows them with results recorded from a
real engine. For the setup of the engine itself (Docker, ports, the first load) follow the
[Dragons tutorial](../dragons/README.md), then come back. The design is in the
[F47 design note](https://github.com/YANG-DB/yang-db/blob/main/docs/revival/F47_HIERARCHIES.md).

## The ontology

An entity type lists its direct parents in `parentType`. `Animal` has no index and no documents of its own:

```json
{ "eType": "Animal", "name": "Animal", "metadata": ["id", "type"], "properties": ["name"] }
{ "eType": "Dragon", "name": "Dragon", "parentType": ["Animal"], "properties": ["name", "birthDate", "power", "gender", "color"] }
{ "eType": "Horse",  "name": "Horse",  "parentType": ["Animal"], "properties": ["name", "weight", "maxSpeed", "distance"] }
```

`python3 docker/e2e/register_animals.py` registers this as a second ontology, `DragonsAnimals`, with a copy of the
Dragons index provider, so the Dragons ontology stays as it is. Run it after
`python3 docker/e2e/load_tutorial.py --reset`, then pass `ontology=DragonsAnimals` to the query API.

## The queries

| Query | What it shows |
|---|---|
| `MATCH (a:Animal) RETURN *` | Dragons and horses, each row with its stored type |
| `MATCH (a:Animal) WHERE a.name STARTS WITH 'A' RETURN *` | a condition on a class property applies to every subtype |
| `MATCH (p:Person)-[o:Own]->(a:Animal) RETURN *` | a hop that ends at a class |
| `MATCH (a:Animal)-[o:OriginatedIn]->(k:Kingdom) RETURN *` | a hop that starts at a class |
| `MATCH (p:Person)-[o:Own]->(a:Animal)-[f:Fire]->(b:Animal)-[i:OriginatedIn]->(k:Kingdom) RETURN *` | three hops: only dragons fire, so both animal nodes become `Dragon` |
| `MATCH (a:Animal)-[:Fire*1..2]->(b:Animal) WHERE a.name = 'Delfina Balerion' RETURN *` | a variable-length path between classes |

`python3 docker/e2e/record_example_pages.py --pages hierarchies` runs each of them, runs the same query for `Dragon`
and for `Horse`, fails unless the class query returns exactly their rows together, and records the answers.

## What is refused or missing

A cycle in `parentType` makes a query for a type in it fail with HTTP 400, naming the cycle. An undirected hop from a
class to a kingdom is refused by the validator. Relationship and data-property hierarchies are not built;
relationships and properties are not inherited. The example page lists them in full.
