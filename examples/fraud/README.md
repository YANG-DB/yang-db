# Transfers with planted fraud (showcase S5)

Bank transfers as a graph, with fraud of a known shape planted in them, found with Cypher variable-length paths
(`[:Transfer*n..m]`, new in 0.19.0). The data is generated, not downloaded: a seeded background of ordinary customers,
companies, accounts and transfers, plus fixed planted shapes, so every query's right answer is computed exactly from
the generated rows.

```
(Customer|Company)-[Holds]->(Account)
(Account)-[Transfer {amount, ts, day, currency, channel}]->(Account)
(Device)-[SignIn {lastSeen, logins}]->(Account)
(Customer)-[LivesAt]->(Address)
(Loan)-[DepositTo {amount, day}]->(Account)
```

| File | What it is |
|---|---|
| `fraud_data.py` | the generator: seed `20261222`, about 1,100 transfers between 294 accounts, the planted shapes (`PLANTED`) |
| `fraud_queries.py` | the queries and their oracle: run it to print each query with its answer on the generated data |
| `ontology/Fraud.json` | the ontology; the engine generates the index layout from it (one index per type) |
| `load_fraud.py` | generates the data and loads it through the documented API (the CSV loader of `examples/flights`) |
| `page_data.py` | writes the example page's `docs/examples/fraud/data.js` from the generator and the oracle |
| `test_fraud.py` | offline tests: the generator, the planted shapes, the oracle, the loader's requests, the page data |

**Try it in the browser:** the [fraud example page](https://yang-db.github.io/yang-db/examples/fraud/) shows the
schema, the indices and the queries, and runs them on your own engine once connected. No results are recorded for it
yet (the page was written without a running engine; `docker/e2e/record_example_pages.py --pages fraud` records them).

## Load it

With YANG-DB 0.19 or later and OpenSearch running (for example `docker/docker-compose-os.yml`), from the repository
root:

```
python3 examples/fraud/load_fraud.py --reset
```

`--csv-dir out` also writes the CSV files; `--no-load` only generates. `--seed` gives other background data, for which
the answers below no longer hold (the planted shapes stay, the background around them changes).

## The planted shapes

| Shape | Where | What a query should find |
|---|---|---|
| 3-account ring with a shortcut | `A-R3-1` → `A-R3-2` → `A-R3-3` → `A-R3-1`, and `A-R3-1` → `A-R3-3` | two cycles back to `A-R3-1` |
| 4-account ring in one day | `A-R4-1` … `A-R4-4`, all on 2026-03-14 | one cycle when every hop is on that day |
| 5-account ring over five days | `A-R5-1` … `A-R5-5` | one cycle of five transfers, the engine's maximum length |
| layering | loan `L-LAYER` → `A-LAY-0` → `A-LAY-1` → (`A-LAY-2` → `A-LAY-3` or `A-LAY-2B`) → `A-CASHOUT`, on 2026-03-09 | two chains |
| smurfing | twelve `A-MULE-xx` send 9,000 to 9,999 each to `A-COLLECT` on one day, which passes the money to `A-CASHOUT` | twelve deposits in the band (three ordinary ones outside it) |
| device farm, drop address | phone `D-FARM` signs in to the twelve mule accounts, held by twelve customers; five of them give `AD-DROP` | eleven other accounts behind the device; four other customers at the address |
| fan-out | `A-DIST` pays fifteen accounts on 2026-03-11 | fifteen transfers that day |
| payment hub | `A-HUB` (company `CO-HUB`), 350 transfers in and out | the high-degree start the traversal budgets are for |

## What it answers

The Docker e2e suite (`fraud_check` in `docker/e2e/doc_queries.py`) runs these on every pull request and compares each
with the oracle: fixed patterns as distinct ids per type and distinct relationships, variable-length ones row for row
(each path's transfers in walk order). The answers are those of the generated data (`python3 fraud_queries.py`).

| | Question | Cypher | Answer |
|---|---|---|---|
| F1 | Who holds the collector | `MATCH (c:Customer)-[h:Holds]->(a:Account {id: 'A-COLLECT'}) RETURN *` | 1 customer |
| F2 | Smurfing | `MATCH (s:Account)-[t:Transfer]->(c:Account {id: 'A-COLLECT'}) WHERE t.amount >= 9000 AND t.amount < 10000 RETURN *` | 12 transfers from 12 accounts |
| F3 | Fan-out on one day | `MATCH (d:Account {id: 'A-DIST'})-[t:Transfer {day: '2026-03-11'}]->(b:Account) RETURN *` | 15 transfers |
| F4 | Shared device | `MATCH (a:Account {id: 'A-MULE-01'})<-[s1:SignIn]-(d:Device)-[s2:SignIn]->(b:Account)<-[h:Holds]-(c:Customer) RETURN *` | 1 device, 11 other accounts, 11 customers |
| F5 | Shared address | `MATCH (c:Customer {id: 'C-MULE-01'})-[l1:LivesAt]->(ad:Address)<-[l2:LivesAt]-(o:Customer)-[h:Holds]->(b:Account) RETURN *` | 4 other customers, 4 accounts |
| F6 | Cycles | `MATCH (a:Account {id: 'A-R3-1'})-[:Transfer*2..5]->(b:Account {id: 'A-R3-1'}) RETURN *` | 2 paths |
| F7 | A ring inside one day | `MATCH (a:Account {id: 'A-R4-1'})-[:Transfer*2..5 {day: '2026-03-14'}]->(b:Account {id: 'A-R4-1'}) RETURN *` | 1 path |
| F8 | A ring at the maximum depth | `MATCH (a:Account {id: 'A-R5-1'})-[:Transfer*1..5]->(b:Account {id: 'A-R5-1'}) RETURN *` | 1 path |
| F9 | Layering | `MATCH (l:Loan {id: 'L-LAYER'})-[d:DepositTo]->(a:Account)-[:Transfer*1..4 {day: '2026-03-09'}]->(b:Account {id: 'A-CASHOUT'}) RETURN *` | 2 paths |
| F10 | Mule chains | `MATCH (d:Device {id: 'D-FARM'})-[s:SignIn]->(a:Account)-[:Transfer*1..3]->(b:Account {id: 'A-CASHOUT'}) RETURN *` | 12 paths |
| F11 | Two transfers from the hub | `MATCH (h:Account {id: 'A-HUB'})-[:Transfer*1..2]->(b:Account) RETURN *` | 789 paths (184 + 605) |

## Traversal budgets on the hub

The e2e also checks how the engine stops a query on the hub ([traversal budgets](../../docs/tutorial/sample/dragons/traversal-budgets.md)):

| Request | Answer |
|---|---|
| F11 with `"budget": {"maxPaths": 200}` | HTTP 422 naming `maxPaths=200`: the second level holds 605 paths |
| F11 with `{"maxPaths": 200, "onBreach": "truncate"}` | HTTP 201, part of the paths (none twice, all real), `truncated.budget = "maxPaths"` |
| `MATCH (h:Account {id: 'A-HUB'})-[:Transfer*1..3]-(b:Account) RETURN *` (either direction) | HTTP 422 naming `maxPaths=100000`, the engine's default: the third level holds 159,888 paths |
| `[:Transfer*1..6]` | HTTP 400: `is over the engine maximum 5 (query.variableLength.maxHops)` |

The path counts are computed from the generated data. The engine's time and memory on these queries are not measured.

## Limits

- **Rings start at an account.** Finding every ring at once needs `a = b` between two variables, and a path needs a
  node with a label and a filter. Start from suspects (the collector of F2, the accounts of F4).
- **A window on every hop is an equality.** `{day: '…'}` holds on every transfer of the path; a range, or "each
  transfer after the one before", needs `all(x IN r WHERE …)` (KNOWN_ISSUES Q35, ROADMAP F42).
- **One variable-length relationship per `MATCH`**, no `length(p)` or `RETURN r`, no sums along a path.
- **The layout is YANG-DB's own** (one index per type, loaded by the engine). Transaction logs already in an event
  index would be mapped in place, as the traces of `examples/otel` are; variable-length paths over such a mapping are
  not checked by the e2e yet.
- The `projection`, `subgraph` and `neighbourhood` cursors refuse a variable-length query (HTTP 400).
