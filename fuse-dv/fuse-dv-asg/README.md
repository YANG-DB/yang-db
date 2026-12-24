# fuse-dv-asg

`fuse-dv-asg` holds the ASG rewrite strategies that need the **physical schema**, meaning how each field is indexed
in OpenSearch. These rules can't live in [fuse-asg](../../fuse-asg), because that module only knows the logical
ontology. This module also holds `M2AsgModule`, the ASG pipeline the shipped configuration uses.

Maven artifact: `com.yangdb:fuse-dv-asg`.
Architecture layer: L5. It depends on `fuse-model`, `fuse-core`, `fuse-asg`, `fuse-dv-core` and `fuse-dv-unipop`.
The full module map is in [the architecture tutorial](../../docs/tutorial/architecture/modules.md).

## What it's responsible for

- **Schema-aware rewrites** (`asg/strategy/schema`):
  - `ExactConstraintTransformationAsgStrategy` sends an equality on a `text` property to its exact-match `.keyword`
    sub-field.
  - `LikeConstraintTransformationAsgStrategy` and `LikeAnyConstraintTransformationAsgStrategy` choose between
    wildcard and term queries for `like` and `likeAny`, according to the field's mapping.
- **The shipped rewrite order.** `M2AsgStrategyRegistrar` lists every ASG strategy in the order the engine applies
  them: the generic ones from `fuse-asg`, then these schema ones, then the redundant-field ones. Among them:
  - default tags and named parameters;
  - type inference for untyped elements;
  - expansion of a class to its subtypes (`parentType`);
  - property grouping and constraint normalization;
  - `like` → `eq`, and the schema rewrites above;
  - redundant-field constraints;
  - default selection.
- **Wiring.** `M2AsgModule` binds the ASG transformer, the language registry (`QueryLanguages`) and this registrar.
  It appears in `application.conf`.

## How it fits the architecture

```
fuse-asg (parse, generic rewrites) ──> fuse-dv-asg (schema rewrites, ordering) ──> fuse-dv-epb (planning)
                                             │
                                             └── physical schema from fuse-dv-core
```

## Inside

| Class | Role |
|---|---|
| `asg/M2AsgModule` | the Guice module the configuration lists |
| `asg/strategy/M2AsgStrategyRegistrar` | the ordered list of ASG strategies |
| `asg/strategy/schema/*` | the rewrites that depend on the mapping |

## Working on it

```bash
mvn -pl fuse-dv/fuse-dv-asg -am test
```

To add a rule that depends on how a field is indexed, write an `AsgStrategy` here and insert it into
`M2AsgStrategyRegistrar` at the right position. A rule that needs only the ontology belongs in `fuse-asg`.
