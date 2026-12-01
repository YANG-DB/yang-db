# Sample data for the mapping assistant

Layouts the other examples don't have, for trying the mapping assistant
([guide](../../docs/tutorial/map-your-indices.md), ROADMAP F32):

| Indices | Layout |
|---|---|
| `shop_customers`, `shop_products`, `shop_orders` | Normalized: one index per kind of thing, pointing at each other by key; an order holds an array of product ids |
| `dyn_users`, `dyn_events` | Written without a mapping: every string is text with a keyword sub-field |
| `otel_logs`, `otel_service_map` | Made from the spans in `otel_spans` (load [examples/otel](../otel/README.md) first): a log line for every third span, and the service map Data Prepper writes |

```bash
python3 examples/mapping/load_samples.py --opensearch http://localhost:9200            # shop and dyn
python3 examples/mapping/load_samples.py --opensearch http://localhost:9200 --only traces
tools/map_index.py suggest 'shop_*' --name Shop
```

The data is generated with fixed seeds. The e2e suite loads it and checks what the assistant suggests for it
(`docker/e2e/doc_queries.py`, `mapping_golden_check`).
