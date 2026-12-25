# F47: class hierarchies at query time (design note)

Status: **classes built in the F47 pull request; relationship and data property hierarchies not built** (2026-12-23).
Target release **0.20.0**. See [ROADMAP](ROADMAP.md) F47, [KNOWN_ISSUES](KNOWN_ISSUES.md) Q5, Q9 and Q68, and the
[ontology reference](../info/components/ontology.md).

`MATCH (a:Animal)` returns the `Dragon` and `Horse` nodes when the ontology says both are kinds of `Animal`.

## Syntax: `parentType`, which already exists

An entity type lists its direct parents. Nothing new is added to the ontology format:

```json
{"eType": "Dragon", "name": "Dragon", "parentType": ["Animal"], "properties": ["name", "color"]}
```

Before F47 the field was stored, returned by the catalog and shown to agents by the MCP server, and no query read it. The
OWL import already fills it from `rdfs:subClassOf` (`OWLToOntologyTransformer`); a test now pins that.

The parent is an entity type of the ontology like any other. It needs no entry in the index provider: a class without
documents of its own only stands for its subtypes.

## What a query for a class means

One rewrite step, `SubTypesExpansionAsgStrategy` (fuse-asg), runs in the shipped pipeline after properties are grouped
and before the steps that read the physical schema. The planner and everything after it see a node of several types,
which they already supported (an untyped node with a list of types).

| In the query | Becomes |
|---|---|
| a node typed with a class that has subtypes | a node of the class and every type below it, at any depth |
| the listed or excluded types of an untyped V1 node (`vTypes`, `nvTypes`) | the same lists with the types below them |
| a condition on `type` (`WHERE a:Animal`, V1 `type eq`, `ne`, `inSet`, `notInSet`) | the condition over the class and the types below it |
| a node typed with a type without subtypes | itself: its plan and searches don't change |

- **Rows carry the stored type.** A dragon found through `(a:Animal)` is returned as a `Dragon`.
- **Relationships narrow the types.** A type that a relationship of the node can't connect (by the ontology's `ePairs`)
  is left out, so the start search doesn't read it: in `(a:Animal)-[:Fire]->(b)` `a` is a `Dragon`, because only dragons
  fire. The narrowing covers relationships under AND. The validator then wants every type left to fit every relationship,
  as it does for one type, and refuses the query if one doesn't: see *Not done* 10.
- **Deterministic.** The subtypes are the type itself, then depth first in the order the ontology lists them. A type
  reached through two parents is listed once. The node holds them as a set: their order has no meaning in the search.
- **Excluding every type is refused.** V1 `nvTypes` with a class above all the others would leave no type to search.
- **Cycles are refused.** A query for a type whose subtypes form a cycle answers HTTP 400 and names the cycle
  (`A > B > A`). Queries for types outside it still run. The check is at query time, not at registration, so an ontology
  that already has a cycle keeps loading.

## With the other features

- **Conditions.** An equality or string condition searches the exact field (`name.keyword`), and `like` its wildcard rules,
  as for one type. A condition on a property that only some subtypes
  have matches those subtypes only.
- **Returned properties.** `RETURN a` and `RETURN *` give each node the properties of its own type. `RETURN a.color` is
  accepted when the class or any subtype has the property; other rows have no value. The csv cursor's header has a column
  for every property of any of the types, not only those of the first row.
- **Search predicates.** `search.match` and the others run on the property's field in each type's index. A `knn`
  condition needs the vector field in every index of the union (not tested).
- **Budgets (F26).** A scan of a class, like a scan of one type, counts `maxNodes` per page (Q68). With a relationship,
  the nodes of all the subtypes count, after the narrowing above.
- **Variable-length paths (F2.2).** Both ends expand. The nodes in between are not typed by the query, so nothing changes.
- **Derived entities (F21.4).** A class whose subtypes are all derived from fields is read like one derived entity. A query
  can't start at a node that mixes derived subtypes and subtypes with documents, because one search reads only one kind.
  The planner starts at the other end of a relationship, and a query that has no other start fails with `No valid plan was found`.
- **Filter entities (F51.1).** They are not subtypes of their base unless `parentType` says so. If it does, the base's
  rows don't change, because the filter entity's documents are the base's. Two filter entities of one base under a class
  that leaves the base out are refused, as when both are written in the query.

## Answers that change without a `parentType`

A node of several types existed before F47: V1 `vTypes`, and V1 untyped nodes whose types follow from the
relationship between them (in Cypher, a node's conditions put a quantifier between the two, and
no type is inferred). These queries get the same corrections:

- a condition on it searches the exact or wildcard field, not the analyzed text field, so `name eq 'x'` no longer
  matches a document that only contains the word;
- its returned properties are those of its own types, not those of the typed node before it;
- the csv header has a column for every property of its types, and a scan of it counts `maxNodes` per page;
- on a backward or undirected hop its properties are read from the node, not from the wrong end of the relationship;
- a query no longer starts at a mix of derived and indexed types, which left out the derived ones.

An ontology that already declares `parentType`, as every imported OWL ontology with subclasses does, starts returning
the subtypes' rows.

## Not done

1. **Relationship type hierarchies (`rdfs:subPropertyOf` on object properties).** `[:knows]` doesn't match `[:likes]`. Two
   things are missing. A relationship type has nowhere to keep its parent, so the import drops it: that needs a new
   ontology field. And a pattern relationship has exactly one type from the translator to the cursors: Cypher refuses
   `[r:A|B]` (Q9), and the edge converter and the planner's statistics each assume one relationship type. The union of
   relationship types (Q9) comes first; expanding a hierarchy on top of it is then small.
2. **Data property hierarchies** (`rdfs:subPropertyOf` on data properties): dropped by the import too. A condition could
   become an OR; what a returned property should hold when several sub-properties have a value is undecided.
3. **Relationships are not inherited.** `ePairs` have to name each concrete type, because the physical schema of a
   relationship is built per pair. A pair declared on `Animal` alone holds for documents of type `Animal` alone. OWL
   declares domains and ranges on superclasses, so an imported ontology needs its pairs written out.
4. **`shortestPath()`** keeps its rule that both ends have the relationship's own type, so a class above it is refused.
5. **A node given by type and id** (`EConcrete`: V1, and the vertex and neighbours routes) is one document of one type.
6. **The neighbourhood cursor** needs a tag with one index, so it refuses a class with subtypes.
7. **A V1 relationship without a type** is still replaced by the relationships of the class as written, not of its subtypes.
8. **Properties are not inherited in the ontology.** A subtype lists its own properties.
9. **OWL 2 QL reasoning** beyond subclasses (equivalent classes, inverse properties, existentials).
10. **Relationships that only some of the subtypes left can have**: OR branches, optional branches (V1), and an undirected
    relationship between two different subtypes. The validator refuses the query and drops no rows: HTTP 400, and the
    message names the relationship, the types that don't fit and the node (Q80; before, 500). Accepting
    them means the validator asks for one fitting type, not all, for every node of several types.
11. **An undirected relationship written from its second side**, such as `(k:Kingdom)-[:OriginatedIn]-(a:Animal)`. The
    validator checks an undirected relationship as one that starts at the first node, for one type (`(d:Dragon)`) as for
    a class, so this isn't specific to hierarchies. Also HTTP 400 (Q80); write the direction:
    `(k:Kingdom)<-[:OriginatedIn]-(a:Animal)`.

## Cost

A class costs one search over the indices of its subtypes, not one per subtype; hops then search each type's vertices
separately, as for untyped nodes. How a wide hierarchy (hundreds of types) performs was **not measured**.
