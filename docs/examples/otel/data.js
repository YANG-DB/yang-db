/* The OpenTelemetry traces example page's data: ontology, index layout, stored documents, queries and the projection walkthrough.
   Facts (types, properties, counts, samples) come from examples/otel (OtelTraces.json, OtelTraces-indexProvider.json and
   otel-spans-sample.ndjson.gz, loaded by load_otel.py); docker/e2e/record_example_pages.py checks every query against a
   live engine and records its result into recorded.js. Read by ../assets/example.js. */
window.EXAMPLE = {
 "id": "otel",
 "ontology": "OtelTraces",
 "viewBox": "0 0 1000 600",
 "loopAngle": {
  "Span": -90
 },
 "start": "Span",
 "layout": "event",
 "countNote": "Services and traces are counted as distinct values of their field. ChildOf counts the spans whose parent is in the sample: a root span has none.",
 "entities": [
  {
   "type": "Span",
   "color": "c1",
   "x": 430,
   "y": 330,
   "label": "name",
   "props": [
    [
     "spanId",
     "string"
    ],
    [
     "traceId",
     "string"
    ],
    [
     "parentSpanId",
     "string"
    ],
    [
     "serviceName",
     "string"
    ],
    [
     "name",
     "string"
    ],
    [
     "kind",
     "string"
    ],
    [
     "durationInNanos",
     "long"
    ],
    [
     "startTime",
     "date"
    ]
   ],
   "index": [
    "otel_spans"
   ],
   "partition": "static",
   "nested": [],
   "docs": 2035,
   "layout": "event",
   "idField": "spanId",
   "sample": {
    "traceId": "a53b3b1605e4ee63c23178c515a4a1a4",
    "spanId": "bf0745bd9163565a",
    "parentSpanId": "",
    "serviceName": "frontend",
    "name": "HTTP POST",
    "kind": "SPAN_KIND_SERVER",
    "durationInNanos": 50099712,
    "startTime": "2024-10-16T03:10:20.681999872Z",
    "endTime": "2024-10-16T03:10:20.732099584Z",
    "traceGroup": "HTTP POST",
    "status.code": 0
   },
   "lookup": "curl 'localhost:9200/otel_spans/_search?q=spanId:bf0745bd9163565a'",
   "about": "One span per document, as Data Prepper writes it for trace analytics. Its id is <code>spanId</code>; the document <code>_id</code> is whatever OpenSearch generated."
  },
  {
   "type": "Service",
   "color": "c2",
   "x": 820,
   "y": 150,
   "label": "id",
   "props": [],
   "index": [],
   "partition": "static",
   "nested": [],
   "docs": null,
   "count": 15,
   "derivedFrom": "serviceName",
   "about": "The 15 services of the OpenTelemetry demo shop. There is no service document: a service is a value of <code>serviceName</code>."
  },
  {
   "type": "Trace",
   "color": "c3",
   "x": 820,
   "y": 470,
   "label": "id",
   "props": [
    [
     "traceGroup",
     "string"
    ]
   ],
   "index": [],
   "partition": "static",
   "nested": [],
   "docs": null,
   "count": 82,
   "derivedFrom": "traceId",
   "about": "The 82 traces of the sample, each a value of <code>traceId</code>. Its <code>traceGroup</code> (the entry point) is read from the spans."
  }
 ],
 "relations": [
  {
   "type": "ChildOf",
   "pairs": [
    [
     "Span",
     "Span"
    ]
   ],
   "props": [],
   "index": [
    "otel_spans"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": null,
   "count": 1952,
   "layout": "field",
   "field": "parentSpanId",
   "sample": {
    "traceId": "48c1123005aff7a16c8c9e9f20e8ee93",
    "spanId": "744bc1422ae9d08d",
    "parentSpanId": "fed3ff2085dbc875",
    "serviceName": "frauddetectionservice",
    "name": "orders process",
    "kind": "SPAN_KIND_CONSUMER",
    "durationInNanos": 3215417,
    "startTime": "2024-10-16T03:09:14.607710543Z",
    "endTime": "2024-10-16T03:09:14.610925960Z",
    "traceGroup": "HTTP POST",
    "status.code": 0
   },
   "lookup": "curl 'localhost:9200/otel_spans/_search?q=spanId:744bc1422ae9d08d'",
   "about": "A span and the span that called it. Root spans have an empty <code>parentSpanId</code> and no parent."
  },
  {
   "type": "Of",
   "pairs": [
    [
     "Span",
     "Service"
    ]
   ],
   "props": [],
   "index": [
    "otel_spans"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [],
   "time": null,
   "docs": null,
   "count": 2035,
   "layout": "field",
   "field": "serviceName",
   "sample": {
    "traceId": "48c1123005aff7a16c8c9e9f20e8ee93",
    "spanId": "744bc1422ae9d08d",
    "parentSpanId": "fed3ff2085dbc875",
    "serviceName": "frauddetectionservice",
    "name": "orders process",
    "kind": "SPAN_KIND_CONSUMER",
    "durationInNanos": 3215417,
    "startTime": "2024-10-16T03:09:14.607710543Z",
    "endTime": "2024-10-16T03:09:14.610925960Z",
    "traceGroup": "HTTP POST",
    "status.code": 0
   },
   "lookup": "curl 'localhost:9200/otel_spans/_search?q=spanId:744bc1422ae9d08d'",
   "about": "The service that emitted the span."
  },
  {
   "type": "In",
   "pairs": [
    [
     "Span",
     "Trace"
    ]
   ],
   "props": [],
   "index": [
    "otel_spans"
   ],
   "partition": "static",
   "symmetric": false,
   "redundant": [
    [
     "traceGroup",
     [
      "entityB"
     ]
    ]
   ],
   "time": null,
   "docs": null,
   "count": 2035,
   "layout": "field",
   "field": "traceId",
   "sample": {
    "traceId": "48c1123005aff7a16c8c9e9f20e8ee93",
    "spanId": "744bc1422ae9d08d",
    "parentSpanId": "fed3ff2085dbc875",
    "serviceName": "frauddetectionservice",
    "name": "orders process",
    "kind": "SPAN_KIND_CONSUMER",
    "durationInNanos": 3215417,
    "startTime": "2024-10-16T03:09:14.607710543Z",
    "endTime": "2024-10-16T03:09:14.610925960Z",
    "traceGroup": "HTTP POST",
    "status.code": 0
   },
   "lookup": "curl 'localhost:9200/otel_spans/_search?q=spanId:744bc1422ae9d08d'",
   "about": "The trace the span belongs to."
  }
 ],
 "queries": [
  {
   "id": "O1",
   "group": "Start here",
   "title": "The services",
   "cypher": "Match (s:Service) return *",
   "about": "The 15 services of the demo shop.",
   "physical": "Service has no documents: one <code>terms</code> aggregation on <code>serviceName</code> lists its values."
  },
  {
   "id": "O2",
   "group": "Start here",
   "title": "Every span of one checkout trace",
   "cypher": "Match (t:Trace {id: 'a53b3b1605e4ee63c23178c515a4a1a4'})<-[i:In]-(s:Span) return *",
   "about": "The 56 spans of the largest checkout trace in the sample.",
   "physical": "The pattern starts at the trace, a value of <code>traceId</code>, then one search for the spans that carry it."
  },
  {
   "id": "O3",
   "group": "One hop",
   "title": "Checkout calls to fraud detection",
   "cypher": "Match (c:Span {serviceName: 'checkoutservice'})<-[r:ChildOf]-(f:Span {serviceName: 'frauddetectionservice'}) return *",
   "about": "The 42 fraud-detection spans whose parent is a checkout span: one row per call."
  },
  {
   "id": "O4",
   "group": "One hop",
   "title": "... the slower half of them",
   "cypher": "Match (c:Span {serviceName: 'checkoutservice'})<-[r:ChildOf]-(f:Span {serviceName: 'frauddetectionservice'}) where f.durationInNanos > 448500 return *",
   "about": "The same calls, slower than the median (448,500 ns). A condition on either end of a hop is part of the pattern."
  },
  {
   "id": "O5",
   "group": "Patterns",
   "title": "Two hops: checkout, any span, then payment",
   "cypher": "Match (a:Span {serviceName: 'checkoutservice'})<-[r1:ChildOf]-(b:Span)<-[r2:ChildOf]-(c:Span {serviceName: 'paymentservice'}) return *",
   "about": "Payment spans two levels below a checkout span, with the span in between. The trace view shows this for one trace; this is every trace at once."
  },
  {
   "id": "O6",
   "group": "Patterns",
   "title": "The services checkout calls",
   "cypher": "Match (p:Span {serviceName: 'checkoutservice'})<-[c:ChildOf]-(x:Span)-[o:Of]->(t:Service) return *",
   "about": "From checkout's spans, through the spans they called, to the services those belong to: 1,067 calls to 9 services. A service map from the spans themselves.",
   "physical": "Service is derived: the last hop reads each child span's serviceName from its document and makes it a vertex, with no index of services."
  },
  {
   "id": "OP",
   "group": "Aggregation",
   "title": "What checkout's spans call",
   "cypher": "Match (p:Span {serviceName: 'checkoutservice'})<-[c:ChildOf]-(x:Span) return *",
   "about": "Every call made from a checkout span: 1,067 rows. Project it to see which services and operations they go to, and how long they take."
  }
 ],
 "projection": {
  "query": "OP",
  "facets": [
   [
    "x",
    "serviceName",
    "Span"
   ],
   [
    "x",
    "name",
    "Span"
   ],
   [
    "x",
    "kind",
    "Span"
   ],
   [
    "x",
    "durationInNanos",
    "Span"
   ]
  ],
  "issue": "Fixed in 0.13: each ontology saves to its own <code>projection_&lt;ontology&gt;</code> index (<a href=\"https://github.com/YANG-DB/yang-db/blob/main/docs/revival/ROADMAP.md\">ROADMAP F22.3</a>)."
 }
};
