# From a logical entity to OpenSearch queries

You have OpenSearch indices and a Cypher query. This page shows what a **logical entity** is, and how a query on one
becomes OpenSearch searches. It follows three entities of two small examples, and shows what the engine really
planned and sent. Every output below was captured from a running engine (see [How it was captured](#how-it-was-captured)).

## The idea

A Cypher query names **types**: `(f:Flight)`, `(a:Airport)`, `(d:Dragon)`. These are the entities of the
**ontology**, the logical schema. An OpenSearch index is a **physical** thing: a name, a mapping, documents. YANG-DB
keeps the two apart:

| | Lives in | Says |
|---|---|---|
| **Ontology** (logical) | `entityTypes`, `relationshipTypes` | there is a `Dragon` with `name`, `color`; a `Flight` can depart from an `Airport` |
| **Index provider** (physical) | `entities`, `relations` | `Dragon` is the documents of index `dragon`; `Airport` is read from a field of the flight documents |

A logical entity is not always "an index". Three kinds appear on this page, and the first two are one line each in
the provider:

| Kind | Has documents of its own? | Where its rows come from |
|---|---|---|
| **Stored** (`Index`, `Event`) | yes | the documents of its index |
| **Derived** (`Derived`) | no | the distinct values of a field in other documents |
| **Filter** (`Filter`) | no, it is a view | the documents of another entity that match a query |

The query always says `(x:Type)`. The provider decides what searching that type means.

## 1. A stored entity: Dragon

The Dragons sample (`docker/e2e/load_tutorial.py` loads it) has one index per type. The ontology entry
(`Dragons.json`):

```json
{"eType": "Dragon", "name": "Dragon", "metadata": ["id", "type"], "properties": ["name", "birthDate", "power", "gender", "color"]}
```

The provider entry (`DragonsIndexProvider.conf`):

```json
{"type": "Dragon", "partition": "static", "mapping": "Index", "props": {"values": ["dragon"]}}
```

A document of index `dragon` (it carries a `type` field, because the loader shares one layout between types):

```json
{"id": "100", "type": "Dragon", "birthDate": "1968-10-03 08:52:15.000", "color": "WHITE", "gender": "MALE", "name": "Bernard Essovius", "power": "29"}
```

The query:

```cypher
MATCH (d:Dragon {color: 'WHITE'}) RETURN *
```

What the engine does is below. The plan is from `GET /fuse/query/{id}/plan/print`. The searches are from
OpenSearch's search slow log (see [watch it yourself](#watch-it-yourself)).

```
[cost:DoubleCost{estimation=132.0}
, ──Typ[:Dragon d#1]──?[..][101]]
```

The plan is one step: start at `Dragon` with its filter group `101`. The cost, 132, is how many documents that start
returns: the planner asked OpenSearch (the first search below, `size: 0`). Then the engine fetches them:

```jsonc
// 1. planning: count the start entity
index dragon, 132 hits
{"size":0,"query":{"bool":{"filter":[{"bool":{"must":[{"term":{"type":{"value":"Dragon"}}},
  {"bool":{"filter":[{"bool":{"must":[{"term":{"color":{"value":"WHITE"}}}]}}]}}]}}]}},
 "_source":{"includes":["gender","color","name","power","type","birthDate"]},"track_total_hits":2147483647}
// 2. execution: fetch them
index dragon, 132 hits
{"size":10000,"query":{…the same…},
 "_source":{"includes":["color","gender","name","power","type","birthDate"]},"sort":[{"_doc":{"order":"asc"}}]}
```

Read it as a translation of three things the query said:
- `:Dragon` became `term type = Dragon` on index `dragon`: the provider says the type lives in that index, and the
  loader layout marks the type in each document.
- `{color: 'WHITE'}` became `term color = WHITE`.
- `RETURN *` became `_source.includes`: only the ontology's properties are read, never the whole document.

The answer: 132 dragons, each tagged `d`.

## 2. A derived entity: Airport

Most indices you already have look like OpenSearch Dashboards' flight sample: **one document per flight**, with the
airports written inline. There is no airport index and no airport document:

```json
{"FlightNum": "9HY9SWR", "OriginAirportID": "FRA", "Origin": "Frankfurt am Main Airport", "OriginCityName": "Frankfurt am Main",
 "OriginCountry": "DE", "DestAirportID": "SYD", "Dest": "Sydney Kingsford Smith International Airport",
 "DestCityName": "Sydney", "Cancelled": false, "AvgTicketPrice": 841.2656419677076, "…": "…"}
```

(`GET airport/_count` on the engine's cluster answers `index_not_found_exception`: there is no such index.)
Still, `Airport` is a perfectly good entity of the ontology (`FlightEvents.json`):

```json
{"eType": "Airport", "name": "Airport", "metadata": ["id", "type"], "properties": ["name", "city", "country", "region", "location"]}
{"rType": "DepartsFrom", "name": "DepartsFrom", "directional": true, "ePairs": [{"eTypeA": "Flight", "eTypeB": "Airport"}], "metadata": ["id", "type"], "properties": []}
```

The provider connects them to the fields (`FlightEvents-indexProvider.json`, shortened):

```json
{"type": "Flight",  "partition": "static", "mapping": "Event", "idField": "FlightNum",
 "props": {"values": ["opensearch_dashboards_sample_data_flights"]},
 "fields": {"flightNum": "FlightNum", "price": "AvgTicketPrice", "cancelled": "Cancelled"}}
{"type": "Airport", "partition": "static", "mapping": "Derived", "props": {"values": []}}
{"type": "DepartsFrom", "partition": "static", "mapping": "Field", "targetIdField": "OriginAirportID",
 "props": {"values": ["opensearch_dashboards_sample_data_flights"]},
 "redundant": [{"side": ["entityB"], "name": "city", "redundant_name": "OriginCityName", "type": "string"}, "…"]}
```

Three lines carry the whole idea:
- `Flight` is `Event`: one vertex per document; `fields` renames properties onto document fields (`price` is
  `AvgTicketPrice`).
- `Airport` is `Derived`: it has no `props.values`, so no index.
- `DepartsFrom` is `Field`: it is stored once, in the flight document, with the target's id in `targetIdField`. The
  `redundant` list says which fields of the same document describe the target: an airport's `city` is
  `OriginCityName`.

So an airport is a *value* (`FRA`) plus the fields next to it. Nothing is copied or reshaped. Reference:
[IndexProvider.md](../info/components/IndexProvider.md#existing-indices-event-derived-and-field-since-0120).
To get this pair written for you from your own indices, see [Map your existing indices](map-your-indices.md).

### Starting at a derived entity

```cypher
MATCH (a:Airport {city: 'Sydney'}) RETURN *
```

```
[cost:DoubleCost{estimation=1.0}
, ──Typ[:Airport a#1]──?[..][101]]
```

The engine sends one search per relationship that points at Airport (`DepartsFrom` reads `Origin*` fields,
`ArrivesAt` reads `Dest*` fields). Each finds the distinct ids with a `terms` aggregation, and takes the airport's
properties from the first document of each bucket:

```jsonc
index opensearch_dashboards_sample_data_flights, 150 hits   // DepartsFrom: flights whose origin city is Sydney
{"size":0,"query":{"bool":{"filter":[{"exists":{"field":"OriginAirportID"}},{"exists":{"field":"FlightNum"}},{"terms":{"OriginCityName":["Sydney"]}}]}},
 "aggregations":{"ids":{"terms":{"field":"OriginAirportID","size":10000,"min_doc_count":1,"shard_min_doc_count":0,
   "show_term_doc_count_error":false,"order":[{"_count":"desc"},{"_key":"asc"}]},
  "aggregations":{"first":{"top_hits":{"from":0,"size":1,"version":false,"seq_no_primary_term":false,"explain":false,
   "_source":{"includes":["OriginCountry","OriginCityName","Origin","OriginLocation","OriginRegion","OriginAirportID"]}}}}}}}
index opensearch_dashboards_sample_data_flights, 269 hits   // ArrivesAt: the same on DestCityName / DestAirportID
{"size":0,"query":{"bool":{"filter":[{"exists":{"field":"DestAirportID"}},{"exists":{"field":"FlightNum"}},{"terms":{"DestCityName":["Sydney"]}}]}},
 "aggregations":{"ids":{"terms":{"field":"DestAirportID", …the same…}}}}
```

The answer is one airport, `SYD`, with its name, country, region and location, all read from flight documents. The
property filter `city = Sydney` became the `terms` query on `OriginCityName`, because the provider said that field is
where an airport's city is stored. At most 10,000 distinct values are read per relationship.

### Following a relationship

```cypher
MATCH (f:Flight)-[d:DepartsFrom]->(a:Airport {city: 'Sydney'}) RETURN *
```

```
[cost:DoubleCost{estimation=1.0}
, ──Typ[:Airport a#3]──?[..][301]-<--Rel(:DepartsFrom d#2)──?[..][201]──Typ[:Flight f#1]──?[..][302]]
```

The planner starts at the airport, the selective end (cost 1), and walks `DepartsFrom` backwards, with `-<--`. The
searches, in the order the log shows them (the airport aggregations of the previous section also appear, between the count and the edge search, and are left out):

```jsonc
// planning: counts the other end, Flight
{"size":0,"query":{"bool":{"filter":[{"bool":{"must":[{"exists":{"field":"FlightNum"}}]}}]}},"track_total_hits":2147483647}   // 13059 hits
// execution: the relationship. Flights whose OriginAirportID is the airport found above
index opensearch_dashboards_sample_data_flights, 150 hits
{"size":10000,"query":{"bool":{"filter":[{"bool":{"must":[{"exists":{"field":"FlightNum"}},{"terms":{"OriginAirportID":["SYD"]}}]}}]}},
 "_source":{"includes":["FlightNum","type","OriginAirportID"]},"sort":[{"_doc":{"order":"asc"}}]}
// execution: the flights themselves, by id
index opensearch_dashboards_sample_data_flights, 150 hits
{"size":10000,"query":{"bool":{"filter":[{"bool":{"must":[{"exists":{"field":"FlightNum"}},{"terms":{"FlightNum":["B3CVVO3","FWWUQ9Y","SUN79FJ", …150 ids…]}}]}}]}}, "_source":{…}}
```

The edge is not a document of its own: the engine builds it from the same index, searching the flights' own field
with the airport id. Flights are found by `exists FlightNum` (the `idField`) where Dragons were found by a `type` term.

## 3. A filter entity: CancelledFlight

A **filter entity** is a name for a subset. You add it to the provider and to the ontology; no data changes:

```json
{"type": "CancelledFlight", "mapping": "Filter", "of": "Flight", "query": {"term": {"Cancelled": true}}}
```

The ontology lists `CancelledFlight` as an entity with a subset of `Flight`'s properties, and every relationship
pair of `Flight` that you want it to have, with `CancelledFlight` in place of `Flight`. The rules and limits are in
[IndexProvider.md](../info/components/IndexProvider.md#filter-entities-since-0190).

```cypher
MATCH (f:CancelledFlight)-[d:DepartsFrom]->(a:Airport {id: 'AICM'}) RETURN *
```

```
[cost:DoubleCost{estimation=1.0}
, ──Typ[:Airport a#3]──?[..][301]-<--Rel(:DepartsFrom d#2)──?[..][201]──Typ[:CancelledFlight f#1]──?[..][302]]
```

The plan has the same shape as before. The difference is in the last search, the one that fetches the flights:

```jsonc
index opensearch_dashboards_sample_data_flights, 134 hits   // the relationship: all flights leaving AICM
{"size":10000,"query":{"bool":{"filter":[{"bool":{"must":[{"exists":{"field":"FlightNum"}},{"terms":{"OriginAirportID":["AICM"]}}]}}]}},
 "_source":{"includes":["FlightNum","type","OriginAirportID"]},"sort":[{"_doc":{"order":"asc"}}]}
index opensearch_dashboards_sample_data_flights, 17 hits    // the flights, with the filter entity's query ANDed in
{"size":10000,"query":{"bool":{"filter":[{"bool":{"must":[{"exists":{"field":"FlightNum"}},{"term":{"Cancelled":{"value":true}}},
  {"terms":{"FlightNum":["58U013N","P0WMFH7","C7IBZ42", …134 ids…]}}]}}]}},"_source":{…}}
```

134 flights leave AICM, 17 of them were cancelled. The filter entity did not run a new kind of search: it added its
`query` (`term Cancelled = true`) next to the ones the engine was already sending. Started alone,
`MATCH (f:CancelledFlight) RETURN *` is one search on the same index with that same term: the count search reported
1,678 hits (it is the first page that returns 1,000 of them, the default page size).

## 4. The mapping that connects them

| Logical (ontology) | Physical (index provider) | Query becomes |
|---|---|---|
| `Dragon` | `Index` on `dragon`, `type` field | `term type = Dragon` on `dragon` |
| `Flight` | `Event` on the flights index, `idField` | `exists FlightNum` (+ renamed fields) |
| `Airport` | `Derived`, read through `Field` relationships | `terms` aggregation on `OriginAirportID` / `DestAirportID` |
| `DepartsFrom` | `Field`: `targetIdField` + `redundant` | search on `OriginAirportID`, one document per edge |
| `CancelledFlight` | `Filter` of `Flight` | the base's search ANDed with `term Cancelled = true` |

Properties follow the same rule: `price` is a name in the ontology, and the provider says it is the field
`AvgTicketPrice`, so `WHERE f.price > 570` is `{"range":{"AvgTicketPrice":{"from":570.0,"to":null,"include_lower":false,"include_upper":true}}}` (captured: 7,599 hits).

## Classes and relationships follow the same logic

- **Class hierarchies** (since 0.20.0, F47): give `Dragon` and `Horse` `"parentType": ["Animal"]` in the ontology, and
  `MATCH (a:Animal)` is expanded to its subtypes before planning, so a parent needs no index of its own.
  See the [ontology reference](../info/components/ontology.md) and the
  [hierarchies example](https://yang-db.github.io/yang-db/examples/hierarchies/index.html).
- **Relationships** are logical too. In the loader layout `Own` is a document in index `own` (stored twice, once per
  direction); `DepartsFrom` above is a field of a flight (`Field`). Either way the query says `-[:Own]->` and the plan decides
  the direction. The loader layout is walked through in [the life of a query](architecture/query-lifecycle.md#how-the-data-is-stored).

## What to remember

- The query names ontology types. The index provider says what each one means physically.
- A type can be **stored** (its own documents), **derived** (values of a field) or a **filter** (a stored type plus a
  query). The query is the same for all three.
- The plan (`/fuse/query/{id}/plan/print`) shows *where it starts and which way it walks*. Start points are chosen by
  cost, so the selective end wins, whichever end you wrote first.
- Properties in the query are ontology names. The provider's `fields` and `redundant` lists turn them into document
  fields, and `RETURN *` turns into a `_source.includes` list.
- A filter entity adds its query to searches that already exist. A derived entity is read with an aggregation, so
  keep an eye on the 10,000 distinct values limit.

## Watch it yourself

Start the quickstart stack ([docker/README.md](https://github.com/YANG-DB/yang-db/blob/main/docker/README.md)), load the
data (`python3 docker/e2e/load_tutorial.py --reset`, `python3 examples/flights/load_flights.py --in-place`), then:

```bash
F=http://localhost:8888/fuse
# turn the slow log on for the indices a query reads, run it, read the log, turn it off
for i in dragon; do curl -s -X PUT localhost:9200/$i/_settings -H 'Content-Type: application/json' \
  -d '{"index.search.slowlog.threshold.query.trace":"0ms","index.search.slowlog.level":"trace"}'; done
ID=$(curl -s -G $F/query/cypher/run --data-urlencode ontology=Dragons \
  --data-urlencode "cypher=MATCH (d:Dragon {color: 'WHITE'}) RETURN *" \
  | python3 -c 'import json,sys; print(json.load(sys.stdin)["data"]["resourceId"])')
curl -s $F/query/$ID/plan/print | python3 -c 'import json,sys; print(json.load(sys.stdin)["data"])'
docker logs opensearch 2>&1 | grep 'i.s.s.query'
for i in dragon; do curl -s -X PUT localhost:9200/$i/_settings -H 'Content-Type: application/json' \
  -d '{"index.search.slowlog.threshold.query.trace":null,"index.search.slowlog.level":null}'; done
```

Use `FlightEvents` and the flights index name for the other queries. The planner caches its count searches for ten
minutes, so a repeated query shows fewer searches.

### How it was captured

The engine was built from `main` (0.20.0 line) and run next to OpenSearch 2.19.7 in throwaway containers, with Dragons
loaded by `load_tutorial.py`, the flights sample indexed in place by `load_flights.py --in-place` (13,059 flights),
and `CancelledFlight` registered as the document above. The plans are printed as the engine returns them. The
searches are from the OpenSearch search slow log, with `boost` and `adjust_pure_negative` (always the defaults) and an
empty `excludes` removed, and long id lists and repeated bodies shortened where marked with `…`. The slow log shows
the same aggregation more than once per relationship for one query. The cause, found in the code and checked against the slow
log: the count aggregation runs once while planning (its cost is cached for 10 minutes) and once while executing, and it runs
twice as often when a `Filter` entity such as `CancelledFlight` is registered (`DerivedVertexSearch.sources()` removes repeats
by index, id field and source entity, so the `Filter` entity's source is searched too; KNOWN_ISSUES Q89). Both relationships
of the entity are read because the search is not told the next hop. On the 13,059-flight sample an aggregation took about
1.1 to 2.2 ms and no end-to-end difference could be measured; large or multi-shard indices are not measured.
Row counts are the sizes of the returned page.

## Related

- [Map your existing indices](map-your-indices.md): write the ontology and the provider from your indices.
- [The life of a query](architecture/query-lifecycle.md): every stage between the text and the searches.
- [Index provider reference](../info/components/IndexProvider.md) and [ontology reference](../info/components/ontology.md).
- [Dragons tutorial](sample/dragons/README.md) and the [Flights example](https://yang-db.github.io/yang-db/examples/flights/index.html).
