# TinkerPop upgrade assessment for unipop-core

Assessed 2026-11-30, against `main` at the F21.2 work-in-progress commit. The question: does anything in
TinkerPop since 3.2.5 justify upgrading unipop-core?

**Short answer.** Moving the engine to TinkerPop 3.8 brings little real value. It would cost a rewrite of most of
`org.unipop.process` plus a re-check of every plan. One cheap fix was worth doing at once, and is done: the engine
shipped Groovy 2.4 and the TinkerPop test suite as runtime dependencies, and nothing in it needed either.

## How the engine uses TinkerPop

TinkerPop runs inside the engine and nothing outside can reach it:

- `fuse-dv-gta` builds each traversal from the plan through the Java API (`V()`, `E()`, `as()`, `union()` and so
  on), and `unipop-core` runs it in the same process. No Gremlin text, Bytecode or Gremlin Server is involved.
- Filters reach OpenSearch only through the planner's `has(CONSTRAINT, Constraint.by(...))` step, which uses fuse's
  own `ConstraintOp`. TinkerPop's `P` and `TextP` predicates are not part of the query language. This is also why
  raw Gremlin can't run on `FuseUniGraph` (see [F4_GREMLIN.md](../docs/revival/F4_GREMLIN.md)).
- `FuseStandardStrategyProvider` (`fuse-dv-unipop`) registers 12 unipop strategies: start, start count, vertex,
  start edge count, edge steps, properties, coalesce, where, union, repeat, order and optional. It then adds
  **all of TinkerPop's global default strategies** except `PathRetractionStrategy`.

So the parts of TinkerPop that matter are the step and strategy SPI and the default strategy set. User-facing
Gremlin features don't affect the engine.

## What unipop-core depends on

`src/main` imports about 90 distinct TinkerPop types. Most often: `Traversal`, `HasContainer`,
`AbstractTraversalStrategy`, `TraversalHelper`, `P`, `Traverser`, `Step`, `StringFactory`, `TraversalParent`.

These are the internal APIs that changed most between 3.2 and 3.8. 22 strategy and step classes subclass or
rewrite them directly:

| Area | unipop classes | TinkerPop internals used |
|---|---|---|
| Reducing / count | `UniGraphCountStep`, `UniGraphCountStepStrategy`, `UniGraphStartCountStepStrategy`, `UniGraphStartEdgeCountStepStrategy` | `ReducingBarrierStep`, `CountGlobalStep` |
| Grouping | `UniGraphGroupStep`, `UniGraphGroupStepStrategy`, `UniGraphGroupCountStepStrategy` | `GroupStep`, `GroupCountStep`, `ElementValueTraversal`, `TokenTraversal` |
| Repeat / branch | `UniGraphRepeatStep`, `UniGraphRepeatStepStrategy`, `UniGraphUnionStepStrategy`, `UniGraphCoalesceStepStrategy`, `UniGraphOptionalStepStrategy`, `UniGraphNestedStepStrategy` | `RepeatStep`, `ComputerAwareStep`, `UnionStep`, `BranchStep`, `CoalesceStep`, `LocalStep` |
| Filters / selection | `UniGraphWhereStepStrategy`, `UniGraphOrderStrategy`, `PredicatesUtil` | `WhereTraversalStep`, `MatchStep`, `SelectStep`, `OrderGlobalStep`, `ConnectiveP`/`AndP`/`OrP`, `ConnectiveStrategy` |
| Graph / vertex steps | `UniGraphStartStepStrategy`, `UniGraphVertexStepStrategy`, `EdgeStepsStrategy`, `UniGraphPropertiesStrategy` | `GraphStep`, `VertexStep`, `EdgeVertexStep`, `PropertiesStep`, `HasContainerHolder` |
| Infrastructure | `OptimizedStrategyProvider`, `StandardStrategyProvider`, `Profiler` | `DefaultTraversalStrategies`, `TraversalStrategies.GlobalCache`, `MutableMetrics`, `B_O_S_SE_SL_Traverser`, `DefaultTraversalSideEffects` |

## What changed in TinkerPop since 3.2.5, and whether it matters here

| Release | Main changes | Value for unipop-core |
|---|---|---|
| 3.3 (2017) | Removed APIs deprecated in 3.1–3.2 (including the 3.0-style group steps); GraphSON 3; Gryo 3 | None on its own. It is the first release that breaks the step classes above. |
| 3.4 (2019) | `TextP` (`containing`, `startingWith`, `endingWith`); the `with()` modulator; `elementMap()`; new default optimization strategies | Low. Fuse filters use `ConstraintOp`, which already has like, contains and prefix operators. |
| 3.5 (2021) | Groovy 3; remote transactions; Java 11 | Low. The engine doesn't use Groovy or remote connections. |
| 3.6 (2022) | `mergeV`/`mergeE`; `TextP.regex`; the `gremlin-language` ANTLR grammar; `by()` filters out traversers that lack the key instead of throwing | `mergeV`/`mergeE` would only matter if F6 (writes) went through Gremlin, and that plan uses Cypher and GraphQL. The `by()` change alters results. The grammar is used by F4, which generates its own parser instead (ANTLR version clash). |
| 3.7 (2023) | String, list and date steps (`concat`, `split`, `asDate`, `dateDiff`, `intersect`, …); Groovy 4; Java 17 | None. The ASG and the planner never produce these steps. |
| 3.8 (2025, current stable) | Further removal of deprecated APIs; current runtime support | Official support for Java 21, which the engine runs on. 3.2.5 already works on it. |
| 4.0 (beta) | Bytecode removed in favour of gremlin-lang text; HTTP replaces WebSocket; `OpProcessor` removed | Matters only to the separate `gremlin-gateway` (F4.8), not to the engine. |

### Why the default strategies matter

The engine runs TinkerPop's whole global default strategy set on every traversal. Each release adds and
reorders strategies there (for example the early-limit, count and `by()`-optimization strategies added after
3.2). After an upgrade they would rewrite the traversals that GTA produces, **before or after** the unipop
strategies, depending on ordering rules that have also changed. Some unipop strategies match exact step
shapes and could silently stop matching. That kind of failure shows up as wrong or slow results, not as
compile errors, so the whole Dragons e2e suite and the planner cost tests would have to be checked again.

### Doesn't the F4 gateway need a newer TinkerPop?

No. F4 already chose a separate `gremlin-gateway` on `gremlin-util` 3.8. One reason was that 3.8 can't share a
classpath with the engine's 3.2.5. Upgrading the engine would remove that clash, but the other reasons stand:
`gremlin-language` is built with ANTLR 4.9.1 while OpenSearch needs 4.13.1, `OpProcessor` is gone in 4.0, and
the gateway can follow TinkerPop 4 on its own schedule. An engine upgrade doesn't unblock any F4 step.

## Done: Groovy and test libraries out of the runtime (2026-12-02)

[`pom.xml`](pom.xml) declared `gremlin-groovy` and `gremlin-test` at **compile** scope, although nothing in the
engine runs Groovy or TinkerPop's test suite. A second copy of Groovy (2.4.6) came from `rest-assured`, an HTTP
*testing* library that `fuse-core`'s Java client (`FuseClient`) used at compile scope for its HTTP calls. As a result
`fuse-core-*-all.jar` carried Groovy (about 2,600 classes under `org/codehaus/groovy` and `groovy/lang`, plus
`groovysh`, console and templates), along with JUnit and Mockito. Groovy before 2.4.21 has CVE-2020-17521 (insecure
temporary directory), and the extra jars widen the classpath that gadget-chain scanners flag.

What the change did:
1. Deleted `org.unipop.test.UnipopGraphProvider`, the TinkerPop test-suite wiring that sat in `src/main`. No test
   extended it. `UniGraph` referred to it through two `@Graph.OptIn` annotations, which went too; the standard
   suite opt-ins and opt-outs, which come from `gremlin-core`, stay.
2. Removed `gremlin-groovy` and `gremlin-test` from `unipop-core`.
3. Removed an unused `org.codehaus.groovy.ast.expr.VariableExpression` import from `M1CypherAsgStrategyRegistrar`
   (`fuse-asg`).
4. Moved `FuseClient`'s five HTTP calls (JSON GET, POST and DELETE, and a multipart CSV upload) from rest-assured to
   the JDK's `java.net.http.HttpClient`, in `FuseHttp`, keeping rest-assured's behaviour: objects are sent as JSON
   by a default Jackson mapper, the body comes back whatever the status. `FuseHttpTest` checks the requests against
   a local HTTP server. `fuse-core` no longer depends on rest-assured; the modules whose tests use it declare it.
5. Declared what had been arriving through those jars without being declared: `commons-lang3` in `unipop-core`;
   Mockito (test scope) in `fuse-dv-core`, `fuse-dv-unipop` and `fuse-service`; JUnit in `fuse-dv-asg`.

Checked: the `-all` jar has no `org/codehaus/groovy`, `groovy/lang`, `io/restassured`, `org/mockito` or `org/junit`
entries. The full build and the Docker e2e suite run in CI on the pull request.

## If the engine is upgraded later

Do it only when a concrete need appears: a TinkerPop CVE in `gremlin-core`, a dependency that requires newer
TinkerPop, or a decision to run Gremlin in-process. When it happens:

1. Step to **3.3.x** first, the release with the most API removals. Port the 22 classes above, then the fuse
   subclasses in `fuse-dv-unipop` (`FuseEdgeStepsStrategy`, `UniGraphUnionStepNewStrategy`, the traversal DSL
   and the controllers' `HasContainer` handling).
2. Before changing anything, record the strategy list that `FuseStandardStrategyProvider.get()` produces on 3.2.5.
   Diff it on each new version, and decide for each new default strategy whether to keep it, as was done for
   `PathRetractionStrategy`.
3. Use the Dragons e2e rows and the GTA translation tests as the golden output. Plans and traversals must be
   identical, not just results.
4. Then go 3.3 → 3.8 in one step if CI stays green, or one minor release at a time if it doesn't.

Rough size: large. Most of `org.unipop.process` would be rewritten, and the payoff is mostly staying current.
