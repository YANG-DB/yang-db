# OpenTelemetry traces as a graph (showcase S2)

Spans as Data Prepper writes them for OpenSearch trace analytics (`otel-v1-apm-span-*`), queried as a graph **as they
are**, with no reindexing. The data is a sample of OpenSearch Dashboards' "Sample Observability Logs, Traces, and
Metrics" (Apache 2.0): 82 traces of the OpenTelemetry demo shop, 2,035 spans, every trace that touches
`checkoutservice` plus 40 others.

```
(Span)-[ChildOf]->(Span)        a span and its parent, by parentSpanId
(Span)-[Of]->(Service)          Service is derived from serviceName
(Span)-[In]->(Trace)            Trace is derived from traceId (with its traceGroup)
```

| File | What it is |
|---|---|
| `OtelTraces.json` | the ontology |
| `OtelTraces-indexProvider.json` | the mapping onto the span index: `Span` is an `Event` entity keyed by `spanId`, `ChildOf` / `Of` / `In` are `Field` relationships, `Service` and `Trace` are `Derived` ([IndexProvider.md](../../docs/info/components/IndexProvider.md#existing-indices-event-derived-and-field-since-0120)) |
| `otel-spans-sample.ndjson.gz` | the spans, unchanged |

## What it answers

These are structural questions the trace view (one trace) and the service map (one hop, aggregated) don't ask
directly. The Docker e2e suite runs them on every pull request, with expected numbers computed from the data:

| Question | Cypher | Rows |
|---|---|---|
| Checkout spans that called fraud detection | `MATCH (c:Span {serviceName: 'checkoutservice'})<-[r:ChildOf]-(f:Span {serviceName: 'frauddetectionservice'}) RETURN *` | 42 calls |
| ... where the fraud call was slower than the median | the same `WHERE f.durationInNanos > 448500` | 20 |
| Two hops: checkout, any span, then payment | `MATCH (a:Span {serviceName: 'checkoutservice'})<-[r1:ChildOf]-(b:Span)<-[r2:ChildOf]-(c:Span {serviceName: 'paymentservice'}) RETURN *` | 123 relationships |
| Every span of one trace, starting at the trace | `MATCH (t:Trace {id: '...'})<-[i:In]-(s:Span) RETURN *` | 56 spans |
| The services checkout calls | `MATCH (s:Service {id: 'checkoutservice'})<-[o1:Of]-(p:Span)<-[c:ChildOf]-(x:Span)-[o2:Of]->(t:Service) RETURN *` | 9 services |

## Where this fits next to OpenSearch's trace analytics and Prometheus

It complements them; it doesn't replace them.
- **Use the existing tools for:** the waterfall of one trace, the service map, RED metrics, SLOs and alerting
  (PromQL).
- **Use the graph for:** cross-trace questions about structure, such as which calls went checkout → payment and how
  slow they were, or which services a service reaches through its spans. It's also the way to join spans to other data
  you keep in OpenSearch.

**Limits:**
- Call chains have variable depth, and patterns here have fixed depth. Arbitrary depth needs variable-length paths
  (ROADMAP F2).
- Each hop is one search per batch of spans, so start from something selective: a service, a trace, a time window.
- The sample has no error spans (`status.code` is 0 or 1), so the queries use structure and latency.
