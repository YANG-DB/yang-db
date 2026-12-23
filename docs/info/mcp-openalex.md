# The OpenAlex questions through the MCP server (no vectors)

First time with the MCP server? See the [MCP quickstart](mcp-quickstart.md).

The [S7 OpenAlex sample](../tutorial/openalex-graphrag.md) holds papers, authors, institutions, topics and citations.
This page shows five of its questions as an agent would ask them through the [MCP server](mcp.md), using only
`get_ontology`, `run_cypher`, `explain_cypher` and the projection tools: filters and traversals, no `knn`. The
vector part (finding papers by meaning) is planned for 0.20.0, see [Next release: embedding](mcp.md#next-release-embedding).

What is and is not verified:

- The two first questions are the "without vectors, today" shapes the tutorial lists. The others use only forms the
  cheat sheet (`yangdb://guide/cypher`) lists as accepted. None of the five was run live against the S7 data for this
  page, so no result is claimed: the answers below are described by shape only.
- `OpenAlexQuestionsTest` (in `fuse-mcp`, fake service) checks that each question passes the read-only guard, reaches
  the run route with the ontology and a capped page size, that the count question is saved as a projection and
  aggregated, that `explain_cypher` stores, prints and deletes, and that the refusal hints appear. It checks this
  server, not the engine's answers.
- The ontology in `examples/openalex/ontology/OpenAlex.json` is `Paper(title, abstract, year, citedByCount, doi,
  embedding)`, `Author(name)`, `Institution(name, country)`, `Topic(name, field)`, with
  `(Author)-[:authored]->(Paper)`, `(Author)-[:affiliated_with]->(Institution)`, `(Paper)-[:has_topic]->(Topic)` and
  `(Paper)-[:cites]->(Paper)`. The ontology name below is `OpenAlex`; use the name `list_ontologies` gives.

## The session

The agent starts with `list_ontologies`, then `get_ontology` with `ontology: OpenAlex` (answer: entity types,
`(A)-[:Rel]->(B)` connections, each property with its type; the `embedding` property is a `knn_vector`, which these
questions do not touch).

### 1. Which papers carry a topic?

Cypher (the topic name is an example; use one from the data):

```
MATCH (p:Paper)-[:has_topic]->(t:Topic {name: 'Graph neural network'}) RETURN p.title, p.year
```

`run_cypher` with `ontology: OpenAlex`, this `query`, `pageSize: 20`. Returns the service's JSON for one page: rows
with `p.title` and `p.year`, and the paging fields.

### 2. Which recent papers cite which?

```
MATCH (a:Paper)-[:cites]->(b:Paper) WHERE a.year > 2022 RETURN a.title, b.title
```

One page of rows, citing title and cited title. `cites` keeps only citations between papers of the subset.

### 3. Who wrote papers matching a word, and where do they work?

```
MATCH (p:Paper)<-[:authored]-(a:Author)-[:affiliated_with]->(i:Institution)
WHERE search.match(p.abstract, 'contrastive') AND p.year = 2019
RETURN p.title, a.name, i.name
```

Two hops with a text condition (`search.match`, keyword matching on the abstract, not meaning) and a filter. Rows with
paper title, author name and institution name. Before running it the agent can call `explain_cypher` with the same
arguments: it answers the plan as text (the server stores the query for a minute, prints the plan and deletes it).

### 4. Which topics are most frequent among recent papers? (counting)

`RETURN count(...)` is refused. The agent runs

```
MATCH (p:Paper)-[:has_topic]->(t:Topic) WHERE p.year >= 2020 RETURN t
```

with `resultFormat: projection`. The answer's `data.resourceId` is a query id; `aggregate_projection` with that id,
`tag: t` and `field: name` returns per-tag counts and the most frequent `name` values of the saved rows, so the whole
result never enters the agent's context. `list_projections` and `read_projection` read the same saved rows.

### 5. A citation chain through a highly cited paper

```
MATCH (a:Paper)-[:cites]->(b:Paper)-[:cites]->(c:Paper) WHERE c.citedByCount > 500 RETURN a.title, c.title
```

Hops are written out here, though a variable-length `[:cites*2]` also runs on engine 0.19.0 and later. Rows with the two titles.

## What the agent is told when it asks for too much

The same agent may ask "the ten most cited papers" and write `... RETURN p.title ORDER BY p.citedByCount DESC LIMIT 10`.
The engine refuses `ORDER BY` outside the score form, and the tool error keeps the engine's text and adds a line:

```
Hint: Drop ORDER BY, SKIP and LIMIT and use run_cypher's pageSize; the only ordering is ORDER BY search.score(n) DESC [LIMIT k] ...
```

A second `MATCH` gets `Hint: Put the patterns in one MATCH, separated by commas ...`, and a write keyword is refused by
the guard before anything is sent. Asking for papers similar to a sentence is not possible in these tools without an
embedding: that is the 0.19.0 work.
