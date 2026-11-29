# F4: Gremlin front-end (design note)

Status: **plan approved; F4.0 spike done** (2026-11-28, [results below](#f40-spike-results-2026-11-28)). Roadmap
entry: [ROADMAP.md, Phase 9, F4](ROADMAP.md). Step IDs are `F4.0`–`F4.9`. They avoid `G1`–`G3`, which
[KNOWN_ISSUES.md](KNOWN_ISSUES.md) already uses for GraphQL.

## Goal

Let people query YANG-DB in Gremlin, the most widely used graph query language, with the clients and tools they
already have: the Gremlin console, `client.submit(...)` in every driver, graph-notebook, G.V() and AWS Graph Explorer.

Gremlin is handled like Cypher. It is parsed, translated into the engine's abstract syntax graph (ASG), then planned
and run by the existing engine. Gremlin queries therefore get the cost-based planner, paged cursors and the REST API
with no extra work.

**Out of scope:**
- **Writes**: `addV`, `addE`, `property`, `drop`. These come with F6.
- **Variable-length traversal**: `repeat`, `until`, `emit`, `times`. These come with F2.
- **Lambdas and Groovy.** Gremlin text is never evaluated as Groovy, because that would let a query run arbitrary
  code.
- **Full TinkerPop compliance.** The process test suite is not a target. A documented, read-only subset is.

## What exists today

| Fact | Consequence |
|---|---|
| The engine runs on TinkerPop **3.2.5** (2017) through unipop. `FuseUniGraph` is a real TinkerPop `Graph`, built per ontology. | It looks like it could run raw Gremlin, but it can't (next row). |
| The OpenSearch controllers read only the planner's internal step, `has(CONSTRAINT, Constraint.by(...))`, plus `PROMISE_FILTER` edges. | A plain `has('color','BLACK')` run on `FuseUniGraph` would be **silently ignored**, and the query would return wrong results. Running raw Gremlin is ruled out. |
| Phase 4 added a language extension point. Languages register in the `QueryLanguages` map binder, and the generic `/fuse/query/{lang}` and `/fuse/query/{lang}/run` routes serve them. GraphQL lives in `extensions/graphql`. | Gremlin can be added as **`extensions/gremlin`**, with no changes to core routes. |
| Cypher is translated in `fuse-asg/.../translator/cypher`: `CypherTranslator` and an ordered list of translation strategies. | This is the pattern to copy. It also lets tests compare the ASG built from Gremlin with the ASG built from the equivalent Cypher query. |
| The old `gremlin-server` branch (2020-05-04) contains only a commented-out `gremlin-server` dependency. Everything else on it is a refactor of the query driver. | Nothing on it is reusable. The branch can go in the Phase 8 branch review. |
| `antlr4-runtime` is pinned at **4.13.1**, the version OpenSearch 3.10.1's Painless parser needs. | The Gremlin parser must be generated with ANTLR 4.13.x. |

**TinkerPop itself:**
- **The `gremlin-language` module.** It contains an ANTLR grammar, `Gremlin.g4`, and `GremlinLangScriptEngine`. It
  parses Gremlin text without Groovy, and it does not support lambdas.
- **TinkerPop 4.0** is in beta. It removes Bytecode, has clients send gremlin-lang text, and replaces WebSocket with
  plain HTTP. 3.8.x is the current stable line.
- **What this means for YANG-DB.** The text-based design is the direction TinkerPop is taking. Bytecode support
  (F4.7) only matters for 3.x clients.

## Architecture

```
 Gremlin console / graph-notebook / G.V() / Graph Explorer / gremlin-python ...
        │  WebSocket or HTTP: text (eval) or Bytecode, encoded as GraphSON 3 or GraphBinary 1
        ▼
 ┌──────────────────────────── gremlin-gateway (F4.6–F4.8, separate service) ───────────────────────────┐
 │ speaks the Gremlin Server protocol, decodes Bytecode into steps, encodes results; modern TinkerPop   │
 └──────────────────────────────────────────────┬───────────────────────────────────────────────────────┘
                                                │  REST: POST /fuse/query/gremlin/run  (text + ontology)
                                                ▼
 ┌──────────────────────────────── YANG-DB engine (unchanged core) ─────────────────────────────────────┐
 │ extensions/gremlin: parser (from Gremlin.g4) → GremlinTranslator (strategies) → AsgQuery             │
 │   → existing ASG strategies → cost-based planner → unipop → OpenSearch                               │
 │ "gremlin" cursor: shapes the results as Gremlin values, elements, paths, maps or counts              │
 └──────────────────────────────────────────────────────────────────────────────────────────────────────┘
```

**Why the gateway is a separate service.** The Gremlin Server serializers (`gremlin-driver` / `gremlin-util`) come
from a current TinkerPop release. On the engine's classpath they would clash with gremlin-core 3.2.5. A small
gateway:
- keeps the engine's dependencies untouched;
- ships as one more container in the compose stack and the Helm chart;
- can move to TinkerPop 4 without touching the engine.

F4.0 settled this: a separate gateway. Shading would mean relocating all of gremlin-core 3.8 (spike result 5).

**Why the parser is generated in the extension.** The extension generates its parser from `Gremlin.g4` (Apache-2.0)
with `antlr4-maven-plugin` 4.13.1, from a pinned TinkerPop tag, rather than depending on the `gremlin-language` jar.
F4.0 confirmed this: the jar doesn't bring gremlin-core, but its parser is built with ANTLR 4.9.1 and fails to
load on our 4.13.1 runtime (spike result 2).

### Choosing the ontology

A Gremlin traversal source name maps to an ontology:
- `g` maps to the configured default ontology, the `gremlin.defaultOntology` setting (Dragons in the playground).
- Any other name is used as the ontology name. For example, `dragons.V()` over REST, the Gremlin Server request's
  `aliases: {g: "dragons"}`, or TinkerPop 4's `"g": "dragons"` field.
- Over REST, an explicit `ontology` parameter takes precedence, as it does for Cypher.

## Supported subset

### Tier A: linear traversals (F4.2)

| Gremlin | ASG / V1 element |
|---|---|
| `g.V()` | `EUntyped` (allowed, but it scans every entity type; the docs warn about this) |
| `g.V(id, ...)`, `hasId(...)` | `EConcrete` / id constraint |
| `hasLabel('Dragon')` | `ETyped(Dragon)` |
| `hasLabel('Dragon','Horse')` | `EUntyped` with `vTypes` = {Dragon, Horse} |
| `has('k', v)`, `has('Dragon','k',v)` | `EPropGroup` / `EProp` with `eq` (with a label, also `ETyped`) |
| `has('k', P.neq/gt/gte/lt/lte(v))` | `ne` / `gt` / `ge` / `lt` / `le` |
| `has('k', P.within/without(...))` | `inSet` / `notInSet` |
| `has('k', P.between/inside/outside(a,b))` | `inRange` / `notInRange`, with the bounds Gremlin defines |
| `has('k', TextP.containing/startingWith/endingWith(s))` and their `not…` forms | `contains` / `startsWith` / `endsWith` and their negations |
| `has('k')`, `hasNot('k')` | `notEmpty` / `empty` |
| `out('Fire')`, `in(...)`, `both(...)` | `Rel(Fire, R/L/RL)` followed by `EUntyped`, which the ontology narrows to the allowed types |
| `outE('Fire').has(...).inV()`, `inE().outV()`, `bothE().otherV()` | `Rel`, with a `RelPropGroup` for the edge filters |
| `as('d')` | tag on the current element |
| `values('name', ...)` | projection of those properties |
| `valueMap()`, `elementMap()` | projection of the whole element |
| `select('a','b')` | projection of the tagged elements, returned as a map |
| `path()` | path result (paths cursor) |
| `count()` | count cursor |
| `limit(n)` | page size of the first page |
| `dedup()`, `dedup('f')` | distinct results, or distinct by tag |
| `P.gt(a).and(P.lt(b))`, `P.lt(a).or(P.gt(b))` | composed constraints (Bytecode sends `between` this way) |
| variables such as `has('name', n)` | values from `bindings` (Gremlin Server) or REST parameters |
| `select('x')` followed by more steps | the pattern continues from tag `x`, another branch of the same pattern |

### Tier B: branching and ordering (F4.5)

| Gremlin | ASG / V1 element |
|---|---|
| `where(__.out('Own'))`, `where(__.not(...))` | `Quant1` branch (`all`), with a negated branch for `not` |
| `where(__.outE('Know').count().is(P))` | the count constraint behind Cypher's `WHERE count(k) > 15` (Q7, Q8, R1–R3, R9, R10) |
| `and(__.has(...), __.has(...))`, `or(...)` | `EPropGroup` with `all` / `some` quantifiers (`or` over branches maps to `Quant1` `some`) |
| `match(__.as('a').out('Fire').as('b'), ...)` | pattern with several branches. This is the closest match to Cypher's `MATCH`. |
| `order().by('k', asc/desc)` | sort, if the engine supports it. Otherwise it is rejected until it does. |
| `project('x','y').by(...)` | projection map |
| `range(lo, hi)`, `skip(n)` | cursor offset |

### Rejected, with an error that names the step and points to the roadmap item

| Step | Why |
|---|---|
| `repeat`, `until`, `emit`, `times`, `simplePath`, `cyclicPath`, `shortestPath` | variable-length paths: F2 |
| `addV`, `addE`, `property`, `drop`, `mergeV`, `mergeE` | writes: F6 |
| `group`, `groupCount`, `sum`, `mean`, `max`, `min`, `fold` | aggregations: F18 (see the Graph Explorer exception in F4.6) |
| lambdas, `map`, `flatMap`, `filter(Lambda)`, `sack`, `math`, `inject`, `subgraph`, `V()` in mid-traversal | no equivalent in the ASG, or a security risk |

Each error has this shape: `Unsupported Gremlin step 'repeat()' at 1:23: variable-length paths are planned (ROADMAP
F2)`. The position comes from the ANTLR parse tree.

### How results differ from Gremlin

- **Duplicates.** Gremlin produces one traverser per path, so `g.V().out().out()` can return the same vertex more
  than once. YANG-DB returns pattern matches. The `gremlin` cursor returns one result per match (per path), which is
  how Gremlin behaves; `dedup()` then gives distinct elements. The tests check this against Cypher, which counts the
  same way.
- **Edges whose ends have no declared type.** The ontology narrows `out()` to the types it allows. A Gremlin user
  expects every vertex type, and with a valid ontology the results are the same.
- **Property cardinality.** `valueMap()` returns lists, as Gremlin does, even though YANG-DB properties have a single
  value.

## F4.0 spike results (2026-11-28)

The code and how to rerun it are in [f4-spike/](f4-spike/README.md).

**1. Parser: generate it ourselves, from the 3.8.2 grammar, with ANTLR 4.13.1.**
- **It works.** A parser generated from `Gremlin.g4` at tag 3.8.2 with `antlr4-maven-plugin` 4.13.1 compiles under
  Java 11 and parses all 30 Gremlin versions of the Dragons queries
  ([dragons.gremlin](f4-spike/src/main/resources/dragons.gremlin)). It also parses queries with bindings
  (`has('name', n)`) and the queries that must be rejected (`repeat`, `addV`, `groupCount`). A Groovy lambda
  (`map{ it.get() }`) is a syntax error, reported with its position: `1:10 no viable alternative`.
- **Speed.** The first parse takes about 90 ms while ANTLR loads its tables; after that, parsing takes 0.03–10 ms.
  The extension should parse one query at startup to warm up.
- **Using the parse tree.** ANTLR names a context class after each step and argument signature, such as
  `TraversalMethod_has_String_P`, `TraversalMethod_where_Traversal` and `TraversalPredicate_gt`. The translator can
  visit these classes directly and doesn't need its own table of steps.
- **Which grammar version.** 3.8.2 is the newest one published to Maven Central. 3.8.3 is tagged with the same
  grammar but not yet released.

**2. The `gremlin-language` jar can't be used directly.**
- TinkerPop 3.8.x builds it with ANTLR **4.9.1**. On our 4.13.1 runtime, loading its parser fails with
  `Could not deserialize ATN with version 3 (expected 4)`; it only loads on a 4.9.1 runtime.
- Its dependencies are small (`antlr4-runtime`, `javatuples`, `commons-text`, no gremlin-core), so the ANTLR version
  is the only obstacle.
- 4.0.0-beta builds with ANTLR 4.13.2. Once TinkerPop 4 is GA, the jar could replace our generated copy.

**3. What clients send.** Captured with gremlin-python 3.8.2 ([capture.py](f4-spike/capture.py)); Graph Explorer
v3.3.2 and graph-notebook 5.3.0 were read from source.

| Client | Transport | Format | Request |
|---|---|---|---|
| gremlin-python `client.submit` | WebSocket `/gremlin` | **GraphBinary 1 by default**; GraphSON 3 if configured | `op: "eval"`, `processor: ""`, `args: {gremlin, aliases: {g: <source>}, bindings?}`. **No `language` field.** |
| gremlin-python code-built traversal | WebSocket `/gremlin` | the same | `op: "bytecode"`, `processor: "traversal"`, `args.gremlin` = `g:Bytecode` (`step: [[name, args...]]`). `__` sub-traversals arrive as nested Bytecode; `P` and `TextP` arrive as `{predicate, value}`. |
| Gremlin console 3.8.2 (`conf/remote.yaml`) | WebSocket | GraphBinary 1 with **`serializeResultToString: true`** (`application/vnd.graphbinary-v1.0-stringd`) | `eval`. Results are returned as strings, which makes them easy to produce. |
| graph-notebook `%%gremlin` (non-Neptune host) | WebSocket | **GraphSON 3 by default**; GraphSON 2 or GraphBinary 1 can be configured | `eval` only, **never Bytecode**. `aliases` comes from `gremlin.traversal_source`, and SASL authentication follows a 407 response. `path()` results must be typed `g:Path`. |
| AWS Graph Explorer | **HTTP `POST /gremlin` only** (never WebSocket) | typed GraphSON 3 (`Accept: application/vnd.gremlin-v3.0+json`) | Body `{"gremlin": "..."}`, plus `queryId` when sent through its proxy. A direct connection sends `Content-Type: text/plain` but the body is still JSON. It first tries the Neptune-only `GET /pg/statistics/summary`, and falls back to Gremlin when that returns any error. |

**4. Graph Explorer needs more than Tier A/B.** Its queries come from fixed templates in
`packages/graph-explorer/src/connector/gremlin/`:
- **Schema:** `g.V().groupCount().by(label)`, `g.E().groupCount().by(label)`, and per-label samples such as
  `g.V().limit(1).project('a',...).by(V().hasLabel('a').limit(1))`, plus a `union(...).group()...` query for edge
  connections.
- **Exploring:** `g.V(ids)`, `g.E(ids)`, keyword search with `or(has(k, containing(t)), ...)` and `range`,
  one-hop expansion with `project('vertex','edges')` and `where(eq('neighbor'))`, and neighbour counts with
  `group().by(id).by(both().dedup().groupCount().by(label))`.

Most of these steps are outside the subset: `groupCount`, `group`, `fold`, `union`, `V()` in mid-traversal, `g.E()`
and `label()`. They are fixed templates, though, not open-ended queries. The gateway can recognise each template and
answer it with dedicated code: the schema from the ontology, counts with one count query per type, and expansion with
a one-hop pattern query. That gets its own step, **F4.9**. Its raw-query tab passes user text through like any other
client.

**5. Decision: a separate gateway, built on TinkerPop's serializer library.**
- **Shading into the engine is ruled out.** `gremlin-util` 3.8.2, which holds the serializers, depends on
  `gremlin-core` 3.8.2, in the same `org.apache.tinkerpop.gremlin.*` packages as the engine's 3.2.5. Shading would
  mean relocating all of gremlin-core.
- **Stock Gremlin Server plus our own request handler is ruled out too.** Gremlin Server 3.8 loads request handlers
  (`OpProcessor`) through `ServiceLoader`, and `OpLoader` throws on a duplicate name (`There is a naming conflict
  with the ... OpProcessor implementations`). The standard `""` and `traversal` handlers are always registered, so
  ours can't replace them. TinkerPop 4.0 removes `OpProcessor` altogether.
- **So:** `gremlin-gateway` is a small standalone service (Java 21) on `gremlin-util` 3.8.x, which provides the
  GraphBinary 1 and GraphSON 2/3 message serializers, with a Netty WebSocket and HTTP front end. It forwards Gremlin
  text to `POST /fuse/query/gremlin/run`.

**6. Bytecode: the gateway writes its own Gremlin text.**
- TinkerPop's `GroovyTranslator` writes Groovy, which isn't always valid gremlin-lang: `P.gt((int) 2)` and
  `range(0L,10L)` ([bytecode/](f4-spike/bytecode/)). The grammar rejects the `(int)` casts.
- The same traversals with plain literals (`2`, `5L`, `600.5d`) parse.
- So F4.7 adds a small Bytecode-to-gremlin-lang writer to the gateway: steps, nested `__`, `P`/`TextP` including
  `and`/`or`, and literals with suffixes.
- The translator also sees `between` arrive as `P.gte(a).and(P.lt(b))`, so **composed predicates** (`and`/`or` on
  `P`) are part of Tier A.

**7. Changes to the plan that follow from the spike:**
- **Tier A** gains bindings (variables bound from `bindings` or REST parameters), composed `P` predicates, and
  `select('x')` followed by more steps. That last one continues the pattern from an earlier tag; QF-linear in the
  spike file uses it.
- **Tier B** gains `where(__.outE('Know').count().is(P))`, which maps to the count constraint the Cypher translator
  already builds for `WHERE count(k) > 15`. It covers Q7, Q8, R1–R3, R9 and R10. The spike file marks Q8 as needing
  checking: in YANG-DB, does `count(k)` count only the relationships whose other end matches `p2`'s filter?
- **F4.6** has to serve both WebSocket (console, notebooks, drivers) and HTTP `POST /gremlin` (Graph Explorer). It
  must accept a JSON body sent as `text/plain`, ignore unknown fields like `queryId`, and return 404 for Neptune-only
  paths (`/pg/statistics/summary`, `/gremlin/explain`, `/gremlin/profile`).
- **F4.9** is new: support for Graph Explorer's templates.

## Steps

- [x] **F4.0 Spike** *(small)*, done 2026-11-28; results above. It answered these questions:
  1. Generate the parser from `Gremlin.g4` (pinned to a 3.7.x/3.8.x tag) with ANTLR 4.13.1, and parse all 31 Dragons
     queries written in Gremlin.
  2. Check whether the `gremlin-language` jar can be used directly: which ANTLR version its parser needs, and what it
     depends on.
  3. Point gremlin-python (`client.submit` and a code-built traversal), the Gremlin console, graph-notebook and Graph
     Explorer at a stub endpoint, and record the exact requests: ops, serializers, Graph Explorer's schema-discovery
     queries.
  4. Decide between a separate gateway and shading the serializers into the engine.
  5. Write the results back into this note.
- [ ] **F4.1 Extension skeleton** *(small)*. Create the `extensions/gremlin` module (the same layout as
  `extensions/graphql`) and register language `gremlin` (`CreateQueryRequestMetadata.TYPE_GREMLIN`) in the map
  binder. The generic routes then serve `/fuse/query/gremlin` and `/fuse/query/gremlin/run`. Generate the parser at
  build time. Add syntax errors with line and column, and the "unsupported step" errors. Ship the module in the
  distribution.
- [ ] **F4.2 Tier A translator** *(medium)*. Write `GremlinTranslator` plus one strategy per step family (start,
  label and id, has and predicates, vertex steps, edge steps, tags and projections, terminal steps), following the
  layout of `translator/cypher/strategies`. The translated ASG goes through the existing ASG strategies, so ontology
  checks and the planner apply unchanged.
- [ ] **F4.3 Gremlin results** *(small–medium)*. Add a `gremlin` cursor type that returns results by what the
  traversal ends on:
  - values as a list of values;
  - elements as `{id, label, properties}`;
  - `select` and `project` as maps;
  - `path()` as a list of elements;
  - `count()` as a number.

  The JSON shape follows GraphSON 3's untyped layout, so the gateway only adds type information.
- [ ] **F4.4 Tests, docs and the site** *(medium)*:
  - **Unit tests.** For each Tier A step, the translator's ASG equals the ASG the Cypher translator builds for the
    equivalent query, wherever an equivalent exists.
  - **e2e tests.** A Gremlin version of each documented Dragons query runs in the Docker e2e job, and its rows must
    equal those of the Cypher version.
  - **Docs.** A Gremlin page under `docs/tutorial` with the supported-steps table and the rejected-steps table; a
    Gremlin tab in the playground; Gremlin in the site's query explorer; an OpenAPI entry.
  - **Release.** The first release that includes Gremlin carries "REST only" in its notes.
- [ ] **F4.5 Tier B** *(medium)*: `where`, `not`, `and`, `or`, `match()`, `order`, `project`, `range` and `skip`, with
  the same two kinds of tests as F4.4.
- [ ] **F4.6 Gremlin Server compatibility, text** *(medium–large)*. Build `gremlin-gateway` (a container next to the
  engine):
  - **Built on** `gremlin-util` 3.8.x and Netty; see spike result 5.
  - **Protocol.** The 3.x WebSocket `/gremlin` endpoint with the `eval` op, and the 3.x HTTP `POST /gremlin`
    endpoint. A missing or `gremlin-groovy` `language` field is accepted, but the text is always parsed with the
    grammar. `aliases` picks the ontology, and `bindings` fill the query's variables. The HTTP endpoint accepts a
    JSON body sent as `text/plain` and ignores unknown fields (`queryId`). Neptune-only paths return 404.
  - **Serializers.** GraphBinary 1 (the driver default, including the console's `-stringd` variant), GraphSON 3
    (graph-notebook's default) and GraphSON 2.
  - **Verified clients.** The Gremlin console, gremlin-python `client.submit` and graph-notebook, each with a smoke
    test in the Docker e2e job. G.V() is checked by hand, because it is not open source.
  - **Authentication.** Follows F1. Until then, the gateway has the same "run it on a private network" note as the
    engine.
- [ ] **F4.7 Bytecode** *(medium)*. Add the `bytecode` op, for code-built traversals from 3.x drivers. The gateway
  decodes the Bytecode (a list of steps and arguments) and writes it out as gremlin-lang text for the translator, so
  translation happens in one place. The writer is our own, because `GroovyTranslator` writes `(int)` casts the
  grammar rejects (spike result 6). Test it with gremlin-python, gremlin-javascript and the Java driver.
- [ ] **F4.8 TinkerPop 4 protocol** *(small–medium, once 4.0 is GA)*. Add HTTP `POST /gremlin` with
  `{"gremlin": "...", "g": "..."}` and the 4.0 serializers. 4.x clients send text, so no translator change is
  expected. At that point the `gremlin-language` jar (built with ANTLR 4.13.2) could replace the generated parser.
- [ ] **F4.9 AWS Graph Explorer** *(medium)*. The gateway recognises Graph Explorer v3's fixed query templates (spike
  result 4) and answers each with dedicated code:
  - vertex and edge labels with counts: the ontology, plus one count query per type;
  - property names per label: the ontology;
  - edge connections: the ontology's relationship pairs;
  - `g.V(ids)` / `g.E(ids)`: lookups by id;
  - keyword search: a filter query;
  - one-hop expansion and neighbour counts: one-hop pattern queries.

  Results are returned as typed GraphSON 3 (`g:List`, `g:Map`, `g:Vertex` with `g:VertexProperty`, and `g:Edge` with
  `outV`/`inV`). Pin the supported Graph Explorer version, and add an e2e check that connects, loads the schema and
  expands a vertex.

**Where Gremlin becomes usable:** F4.1–F4.4 give Gremlin over REST. F4.6 is the step that lets people use their
existing Gremlin tools. F4.7 adds support for application code written with 3.x drivers.

## Acceptance criteria

- **REST queries.** Every documented Dragons query that has a Tier A/B equivalent returns the same rows through
  `/fuse/query/gremlin/run` as its Cypher version, and the Docker e2e job checks this.
- **Unsupported steps.** Every unsupported step fails with a 400 response and an error that names the step, its
  position and the roadmap item. A query never returns partial or silently wrong results.
- **Groovy.** No code path evaluates Gremlin text as Groovy. A test checks that `gremlin-groovy` and
  `GremlinGroovyScriptEngine` are not on the classpath.
- **Clients (F4.6).** The Gremlin console and graph-notebook connect to the gateway and run the Dragons Gremlin
  queries.
- **Graph Explorer (F4.9).** It connects, shows the schema, and expands a vertex.

## Risks and open questions

| Risk | Mitigation |
|---|---|
| The ANTLR runtime clash (the jar is built with ANTLR 4.9.1, against runtime 4.13.1) | **Confirmed and resolved** in F4.0: we generate the parser ourselves. |
| Graph Explorer sends queries outside the subset | **Confirmed** in F4.0: they are fixed templates, handled in F4.9. graph-notebook sends only what the user types. |
| A new Graph Explorer release changes its templates | Pin the supported version; the e2e check in F4.9 catches changes. Unknown queries fall through to the translator and get its normal error. |
| Users expect full Gremlin semantics (duplicates, multi-valued properties) | The "How results differ" section goes in the user docs, and the tests compare results with Cypher. |
| `g.V()` with no label is expensive | Allowed, with a warning in the response and the docs. F3 (profiling) shows the cost. |
| TinkerPop 4 changes the protocol again before GA | F4.8 stays separate and waits for GA. The engine side is text-based, so it isn't affected. |
| Steps that need features the planner lacks (`order`, aggregations) | Rejected with a pointer to the roadmap, never approximated. |

## Sources

- [TINKERPOP-2533: the gremlin-language grammar](https://issues.apache.org/jira/browse/TINKERPOP-2533)
- [GremlinLangScriptEngine javadoc](https://tinkerpop.apache.org/javadocs/3.8.0/core/org/apache/tinkerpop/gremlin/jsr223/GremlinLangScriptEngine.html)
- [TinkerPop 4.0.0-beta.1 announcement](https://groups.google.com/g/gremlin-users/c/_dtzGrmFFjM)
- [TinkerPop future directions (3.8.x dev docs)](https://tinkerpop.apache.org/docs/3.8.1/dev/future/)
- [TinkerPop downloads](https://tinkerpop.apache.org/download.html)
- [Graph Explorer: connecting to Gremlin Server](https://aws.github.io/graph-explorer/guides/connecting-to-gremlin-server/)
- [graph-notebook: Gremlin Server setup](https://github.com/aws/graph-notebook/blob/main/additional-databases/gremlin-server/README.md)
