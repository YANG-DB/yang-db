# fuse-asg

`fuse-asg` is the query front end. It turns **Cypher** and **SPARQL** text into an ASG (`AsgQuery`, the query as a
tree), and rewrites and validates the ASG before it reaches the planner.

Maven artifact: `com.yangdb:fuse-asg`.
Architecture layer: L3. It depends on `fuse-model` and `fuse-core`.
The full module map is in [the architecture tutorial](../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **Cypher → ASG** (`asg/translator/cypher`):
  - `AsgCypherModule` registers the `cypher` language, and `AsgCypherTransformer` calls `CypherTranslator`.
  - Parsing uses the openCypher front-end 9.0 parser (`org.opencypher:front-end-9.0`, written in Scala).
  - The `strategies` package walks the parsed statement and builds ASG elements directly.
- **SPARQL → ASG** (`asg/translator/sparql`): `AsgSparqlModule` and `SparqlTranslator`, parsed with Eclipse rdf4j.
- **Rewriting** (`AsgQueryTransformer` with `asg/strategy/**`): an ordered list of `AsgStrategy`s, among them
  - type inference for untyped elements;
  - expansion of a class to its subtypes (`parentType`);
  - property grouping;
  - constraint normalization, for example merging ranges, which happens only under AND;
  - named parameters and default selections.

  The order comes from a registrar: `M1AsgStrategyRegistrar`, or `M2AsgStrategyRegistrar` from `fuse-dv-asg`, which
  the shipped configuration uses.
- **Validation** (`AsgQueryValidator`, wired by `AsgValidationModule`): one strategy per rule, such as entity and
  relationship types existing in the ontology, property types, duplicate tags, cycles, step patterns and where-by
  constraints. A failed rule ends the query with a validation error, before any planning.
- **Language lookup:** `BasicJsonQueryTransformerFactory` finds a language's transformer in the `QueryLanguages`
  map, which comes from `fuse-extension-api`.

## How it fits the architecture

```
REST (fuse-service) ─ text ─> fuse-asg: parse -> ASG -> rewrite -> validate ─> fuse-dv-epb (plan)
                                   ^
                          fuse-dv-asg adds the rewrites that need the physical schema
```

V1 queries skip the parsing step: `fuse-core` turns them straight into an ASG, and they then share the same rewrite
and validation. GraphQL is parsed in its own extension
([extensions/graphql](../extensions/graphql)) and also joins the pipeline here.

## Inside

| Package (`com.yangdb.fuse.asg`) | Contents |
|---|---|
| `translator.cypher` | Cypher module, transformer, translator and its strategies |
| `translator.sparql` | SPARQL module and translator |
| `strategy`, `strategy.constraint`, `.type`, `.propertyGrouping`, `.selection`, `.mapping` | ASG rewrite strategies and their registrars |
| `validation` | `AsgQueryValidator` and one validator strategy per rule |
| (root) | `AsgModule`, `AsgValidationModule`, `AsgQueryTransformer` |

## Working on it

```bash
mvn -pl fuse-asg -am test
```

- A new rewrite rule is a new `AsgStrategy`, and its position in the registrar matters, because later strategies see
  what earlier ones produced.
- To see what a query becomes, call `GET /fuse/query/:id/asg/print` on a running server.

## See also

- [Query languages](../docs/info/components/query_language.md)
- [The life of a query](../docs/tutorial/architecture/query-lifecycle.md)
- [fuse-dv-asg](../fuse-dv/fuse-dv-asg)
