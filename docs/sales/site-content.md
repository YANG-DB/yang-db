# YANG-DB sales and product site: page content

Content only. No design, no HTML. Every product claim is traced in "Claim check" at the end.
Placeholders are marked [TBD: ...]. Status words used on the page: "available now", "design-partner preview", "planned".

---

## 1. Hero

<!-- Purpose: say what it is in one breath, give two clear actions, back it with three facts. -->

**Headline:** Graph queries and evidence paths on OpenSearch

**Subhead:**
Give your AI agents the relationships between your records, not just similar chunks of text. YANG-DB runs directly on your existing OpenSearch indices, with no copy and no second database.

**CTAs:**
- [Book a demo](#engagement-form)
- [Become a design partner](#design-partner-program)

**Proof chips:**
- Open source, Apache 2.0
- Runs as a container next to your domain, no plugin needed
- Smoke-tested on Amazon OpenSearch Service 2.19 and 3.9

---

## 2. The problem

<!-- Purpose: name the pain in the reader's words. Be fair about the alternatives. -->

### Agents find similar text. They miss how things connect.

A retrieval agent on OpenSearch is good at one question: which chunks look like this query?

Many real questions are different:

- Which suppliers are two steps away from this delayed shipment?
- Who cited the papers that this author wrote?
- Which services sit downstream of the failing one?

The answer is not in any single chunk. It is in the links between records. Vector search does not follow links.

### What teams do today

| Approach | What it costs you |
|---|---|
| Copy the data into a graph database and keep it in sync | A second store, a pipeline to run, a delay between the two copies, and a second system to secure. |
| Join in application code | Several round trips per question, join logic spread over services, and hard to reuse across agents. |
| OpenSearch PPL join and lookup | Useful for simple cases. A subsearch is capped at 50,000 rows. The experimental graphlookup starts from at most 100 documents. |

Each of these works for some teams. If you already run OpenSearch and want multi-hop questions without a second system, there is a gap. That is where YANG-DB fits.

---

## 3. What YANG-DB does

<!-- Purpose: four pillars, one idea each. No feature lists. -->

YANG-DB is an open-source graph query engine. You describe your indices as an ontology (types of things and the links between them). Then you query them as a graph. The data stays where it is.

### No copy
Nothing is copied or reindexed. YANG-DB reads your existing indices as they are. There is no sync pipeline to build or watch.

### Vectors, text and multi-hop in one query
Start from a vector match with `knn()`. Filter by full-text search. Then follow links across two or three hops. All in one pattern, over the same indices.

### Evidence paths
An answer comes with the connected subgraph behind it: the records and links that produced it. Your agent can cite them. A person can check them.

### Guard rails
Graph queries can grow fast. You set budgets on nodes, frontier size and edges per node. A query that would exceed them is refused with HTTP 422, so a runaway query stops early instead of loading your cluster.

### Built for agents (MCP)
A read-only MCP server lets any MCP client discover and query your graph. The ontology can carry descriptions, synonyms, instructions and example questions for the model. Refusals explain the nearest supported query form, so an agent can retry.

---

## 4. How it works

<!-- Purpose: make it feel small. Four steps, one diagram, one example. -->

### Four steps

1. **Point YANG-DB at your indices.** Run it as a container next to your domain.
2. **Draft the ontology.** The mapping assistant (`POST /fuse/mapping/suggest`) proposes types and links from your index mappings and checks them against your data. You review and edit.
3. **Ask.** Write Cypher, or let an agent call the MCP tools.
4. **Get the answer and its evidence.** Ask for the subgraph and you receive the connected records behind the result.

### Diagram

```
  Agent / app
      |  Cypher or MCP (read-only)
      v
  +-----------+   budgets, ontology
  |  YANG-DB  |   (container)
  +-----------+
      |  your OpenSearch credentials
      v
  Your OpenSearch indices   <-- unchanged, not copied
```

### Example (illustrative)

Find documents close to a question, then the companies two steps away from them.

```cypher
// Illustrative: labels and fields depend on your ontology. $v is the question's embedding.
MATCH (d:Document)-[:MENTIONS]->(c:Company)-[:SUPPLIES]->(p:Company)
WHERE knn(d.embedding, $v, 10)
RETURN d.title, c.name, p.name
```

The result can be returned as a subgraph, so the path from `d` through `c` to `p` is the evidence.

See the [GraphRAG tutorial](https://github.com/YANG-DB/yang-db/blob/main/docs/tutorial/openalex-graphrag.md) for real queries on a public data set, and [Map your indices](https://github.com/YANG-DB/yang-db/blob/main/docs/tutorial/map-your-indices.md) to try it on yours.

---

## 5. Use cases

<!-- Purpose: show five concrete questions. Be plain about status. Do not oversell previews. -->

Status key: **Available now** means the capability ships in the open-source release. **Design-partner preview** means the building blocks exist and we want to prove it on your data with you. **Planned** means not built yet.

### 5.1 Agentic enterprise retrieval with citations
**Status:** Available now (building blocks); example on public data.
**Who:** Teams building RAG or agents over documents, tickets, people and accounts already in OpenSearch.
**Question an agent can answer:** "Which projects involve people who wrote about this topic, and who do those people report to?"
**What the evidence path shows:** The matched documents, the authors, the projects and the links between them. The agent cites the path, not only a text chunk.
**Try it:** The GraphRAG tutorial walks through papers, authors and citations.

### 5.2 Operational data as a graph, through zero-ETL
**Status:** Design-partner preview. Not built yet as a packaged flow.
**Who:** Teams whose operational data lives in DynamoDB or DocumentDB.
**How it would work:** OpenSearch Ingestion brings the data into OpenSearch. YANG-DB then maps those indices. You do not build a separate graph pipeline.
**Question an agent can answer:** "Which orders, customers and devices are linked to this account?"
**What the evidence path shows:** The records across tables that connect the account to the answer.

### 5.3 Observability: blast radius
**Status:** Design-partner preview.
**Who:** Platform and SRE teams with traces and logs in OpenSearch.
**Question an agent can answer:** "Which services call this one, directly or through one other service?"
**What the evidence path shows:** The call chain between services, taken from your spans.
**Caveat:** This shows structure. A graph does not by itself prove causation. This is not a root-cause or production incident product. An example on OpenTelemetry data (2,035 spans, 82 traces) is in the repo.

### 5.4 Financial and risk relationship investigation
**Status:** Design-partner preview. A demo is planned, not built.
**Who:** Risk, compliance and research teams with news, filings and entity data in OpenSearch.
**Question an agent can answer:** "Which of our holdings are exposed, at second order, to this event in the news?"
**What the evidence path shows:** The article, the entity it names, and the ownership or supply links to each holding.

### 5.5 Commerce: related products for shopping agents
**Status:** Planned.
**Who:** Retail and marketplace teams with catalogs and behavior data in OpenSearch.
**Question an agent can answer:** "What goes with this item, given what this shopper already bought?"
**What the evidence path shows:** The linked items and the shopper history behind each suggestion.

---

## 6. Proof

<!-- Purpose: measured facts only. Show the caveat. Turn the unmeasured part into an invitation. -->

### What we have measured

These are single runs, not statistically repeated benchmarks.

**On a real Amazon OpenSearch Service domain (single node, OpenSearch 2.19; repeated on 3.9):**
- SigV4 authentication with a least-privilege role: no 403 errors.
- 50 of 50 concurrent one-hop queries returned the right answer, at 6.2 queries per second on a t3.small.
- The engine restarted healthy in 6 seconds.
- Credentials renewed across expiry (17 of 17).

**On OpenSearch 3.9, 2026-12-19:**
- 2,000,000 rows. 62 of 62 checks passed.
- 50 of 50 concurrent queries right, at 12.7 queries per second.
- A saved result of 2,000,000 rows read back in 2,001 pages.

**Latency on a one-node t3.small:**
- One-hop query: p50 533 ms, p95 981 ms.
- First page of 10: p50 328 ms, p95 414 ms.

**Engineering:** About 1,300 tests. CI runs the build and a Docker end-to-end suite on every change.

Details: [AWS benchmark](https://yang-db.github.io/yang-db/benchmarks/aws.html) and [AWS guide](https://github.com/YANG-DB/yang-db/blob/main/docs/deploy/aws.md).

### What we have not measured yet

We have not published a result on answer quality against plain vector RAG. We have a test harness: 2,000 papers from OpenAlex, 36 questions, scored for precision, recall and F1. We have not run it to a published result, so we make no claim.

We also have not measured the AWS cost of these runs, and we have not run on multi-node domains.

**An invitation:** We want to run this comparison on your questions and your data, with success metrics you pick. That is what the design-partner program is for.

---

## 7. How it compares

<!-- Purpose: fair table. Each option is good at something. No FUD. -->

| | Data copy | Multi-hop | Vector + text inside the pattern | Evidence paths | Ops burden |
|---|---|---|---|---|---|
| **YANG-DB on your indices** | None | Yes, ad hoc patterns | Yes (`knn()` and full-text in the pattern) | Yes (subgraph result) | One container, read-only, budgets to set |
| **Graph database copy (Neptune, Neo4j)** | Yes, plus a pipeline | Yes, mature and rich | Depends on the product | Yes | A second store to run, sync and secure |
| **OpenSearch PPL join / graphlookup** | None | Limited (50,000-row subsearch cap; graphlookup experimental, 100 start documents) | Not as a graph pattern | No | None extra |
| **App-side joins** | None | Yes, by hand | By hand | By hand | Logic in every service |
| **Vector-only RAG** | None | No | Vector only | Source chunks only | Lowest |

Notes, in fairness:
- Dedicated graph databases are mature and have features we do not have. If you need graph algorithms, writes or per-user authorization in the graph, they may be the right choice.
- Neptune Analytics keeps an in-memory copy and sits behind Bedrock Knowledge Bases GraphRAG. If that fits your stack, it is a reasonable path.
- Vector-only RAG is simple and often enough. Use a graph where the question is about connections.

---

## 8. Design-partner program

<!-- Purpose: make the ask small and the return clear. Free during preview. -->

We are looking for a small group of teams to shape the next releases.

### What you get
- Direct access to the engineers who build YANG-DB.
- Influence on the roadmap.
- Help mapping your indices to an ontology.
- A joint evaluation over about 4 weeks, with success metrics agreed up front.
- Free during the preview.

### What we ask
- One concrete use case.
- A sample of your data, or a domain we can model with you. We can start with synthetic or public data if you cannot share.
- Feedback as you test.
- Optional: a case study, if the results are good and you are happy to share them.

### A good fit
- You run OpenSearch or Amazon OpenSearch Service.
- You build RAG or agents, or plan to.
- You have a question that needs connections between records.

[Become a design partner](#engagement-form)

---

## 9. For partners

<!-- Purpose: second audience. Generic on purpose. Do not name any company. -->

### Offer graph queries as an add-on to OpenSearch

If you run managed OpenSearch, advise AWS customers, or build AI and agent platforms, your customers are asking for retrieval that understands relationships. YANG-DB lets you offer that without selling them a second database.

- **Add-on offering.** Sits next to a customer's domain. Their data does not move.
- **Open source, Apache 2.0.** You can inspect, run and extend it.
- **Container deployment.** Fits the way you already deploy.
- **Co-selling.** We would like to work with you on joint offers. [TBD: partner terms and program details]

### Who this is for
- Managed OpenSearch providers.
- AWS consulting and implementation partners.
- AI and agent platform builders who need a relationship-aware retrieval step.

[Talk to us about partnering](#engagement-form)

---

## 10. Engagement form (spec)

<!-- Purpose: spec for the form, not copy for the form. Keep it short to lift conversion. -->

**Title:** Tell us what you are building

| Field | Type | Required |
|---|---|---|
| Name | Text | Yes |
| Work email | Email (reject free-mail domains: [TBD: decide]) | Yes |
| Company | Text | Yes |
| Role | Text | Yes |
| OpenSearch setup | Single select: Amazon OpenSearch Service / Self-managed / Other managed service / Serverless / Not using OpenSearch yet | Yes |
| Data size | Single select: under 1 GB / 1 GB to 100 GB / 100 GB to 1 TB / over 1 TB / Not sure | No |
| Use case | Checkboxes: Enterprise retrieval with citations / DynamoDB or operational data graph / Observability blast radius / Financial or risk relationships / Commerce related products / Other (free text) | No |
| Agent framework | Text or select: [TBD: list, e.g. none yet, MCP client, other] | No |
| Interest | Single select: Book a demo / Design partner / Partner or reseller / Just follow along | Yes |
| Anything else | Long text | No |
| Consent | Checkbox | Yes |

**Consent line:** "I agree that YANG-DB may contact me about this request and store the details I entered. I can ask for deletion at any time." [TBD: link to privacy notice and contact address]

**Note on Serverless:** If a visitor picks Serverless, show: "Serverless is not supported yet. Leave your details and we will tell you when it is."

**After submit:**
1. Show: "Thanks. We read every request and reply within [TBD: reply time]."
2. Send a confirmation email with a short summary of what they entered.
3. For demo requests, a person replies with times. For design partners, a person replies with a short call invitation and a one-page program outline. For partners, a person replies about next steps. [TBD: owner and routing]
4. Store the entry in [TBD: where leads are stored].

---

## 11. FAQ

<!-- Purpose: remove the common blockers: security, data location, versions, limits, price. -->

**Is it secure? How does it use IAM?**
YANG-DB connects to OpenSearch with your credentials: none, basic, or AWS SigV4. We tested SigV4 with a least-privilege role on a real Amazon OpenSearch Service domain, with no 403 errors. API authentication (basic and API keys, with read and admin roles) exists and is off by default. YANG-DB reads with its own role. It does not yet apply per-user authorization to results. Plan access with that in mind.

**Does my data leave my domain?**
YANG-DB is a container you run next to your domain. It does not copy your data into another store. Your queries go to your domain. If you use the MCP text search with Amazon Bedrock embeddings, the query text goes to Bedrock. That path has not yet been run on AWS.

**Which OpenSearch versions work?**
We smoke-tested on Amazon OpenSearch Service 2.19 and 3.9, on single-node domains. The release builds and tests against OpenSearch 3.10.1 in Docker. [TBD: confirm against the releases page before publishing.]

**Does it work with OpenSearch Serverless?**
Not yet.

**What about performance?**
On a one-node t3.small we measured p50/p95 of 533/981 ms for a one-hop query, and 328/414 ms for a first page of 10. 50 of 50 concurrent queries returned right at 12.7 queries per second on OpenSearch 3.9 with 2,000,000 rows. These are single runs on small hardware. We have not tested multi-node domains. Traversal budgets keep heavy queries from running away. Budgets are set in the shipped demo configuration. A custom configuration must set them.

**What is the license?**
Apache 2.0.

**What does it cost?**
Free during the preview, and free as open source. [TBD: commercial support and managed options will be announced.]

**Can it write data?**
No. The engine and the MCP server are read-only.

**Does it support variable-length paths or graph algorithms?**
Not yet. Variable-length paths are planned. We do not offer graph algorithms such as PageRank. You can still run fixed multi-hop patterns, shortest path and neighbourhood ranking.

**How does this relate to OpenSearch's own agentic search?**
It complements it. OpenSearch's agentic features help an agent find and rank content. YANG-DB adds relationships: which records connect, and the path that shows why. [TBD: confirm wording against current OpenSearch agentic search docs.]

**Is there a Python client?**
Yes, installed from git. It is not on PyPI.

---

## 12. Footer CTA and links

<!-- Purpose: last chance to act. Repeat the two CTAs and give the proof links. -->

### See it on your indices

Bring one question that needs connections between records. We will map your indices and run it with you.

- [Book a demo](#engagement-form)
- [Become a design partner](#design-partner-program)

### Links
- [GitHub repository](https://github.com/YANG-DB/yang-db)
- [Project site](https://yang-db.github.io/yang-db/)
- [Releases](https://yang-db.github.io/yang-db/releases.html)
- [AWS benchmark](https://yang-db.github.io/yang-db/benchmarks/aws.html)
- [AWS deployment guide](https://github.com/YANG-DB/yang-db/blob/main/docs/deploy/aws.md)
- [MCP for agents](https://github.com/YANG-DB/yang-db/blob/main/docs/info/mcp.md)
- [MCP quickstart](https://github.com/YANG-DB/yang-db/blob/main/docs/info/mcp-quickstart.md)
- [GraphRAG tutorial](https://github.com/YANG-DB/yang-db/blob/main/docs/tutorial/openalex-graphrag.md)
- [Map your indices](https://github.com/YANG-DB/yang-db/blob/main/docs/tutorial/map-your-indices.md)

Latest release: 0.18.1 (2026-12-19). Open source, Apache 2.0.

[TBD: contact email, privacy notice link, company legal line]

---

## Claim check

Line numbers refer to the facts sheet used to write this page (not in the repo); each fact traces to the release notes, docs/deploy/aws.md and the AWS benchmark page.

| Claim on the page | Source (facts.md) |
|---|---|
| Open source, Apache 2.0 | line 4 |
| Nothing copied or reindexed; runs as a container next to the domain; no plugin needed | line 4 |
| Query languages: Cypher (page leads with Cypher and MCP) | line 4 |
| Latest release 0.18.1, 2026-12-19 | line 5 |
| "Runs on the OpenSearch you already run" style lines, no second database, no sync pipeline | line 6 |
| Mapping assistant `POST /fuse/mapping/suggest`, drafts ontology and checks against data | line 9 |
| Full-text inside graph patterns | line 10 |
| shortestPath() | line 10 |
| Basic auth + API keys, roles read/admin, off by default; OpenSearch credentials none/basic/SigV4 | line 11 |
| `knn()` start nodes inside a pattern | line 12 |
| Budgets on nodes, frontier, edges per node; refusal = HTTP 422 | line 12 |
| `subgraph` cursor returns connected subgraph as evidence | line 12 |
| MCP server, read-only; AI context on ontology (descriptions, synonyms, instructions, example questions) | line 12 |
| Neighbourhood ranking and search | line 12 |
| Refusals explain nearest supported form; MCP agent guidance | line 13 |
| Python client from git, not on PyPI | line 13 |
| MCP `search_by_text` embeds via Amazon Bedrock; not yet run on AWS | line 13 |
| Budgets set only in the shipped demo config; custom config must set them | line 15 |
| Tested on real Amazon OpenSearch Service domain, 2.19 and 3.9 | line 18 |
| SigV4 least-privilege, no 403s; 50/50 concurrent one-hop right; 6.2 q/s on t3.small; restart healthy in 6 s; credentials renewed 17/17 | line 18 |
| 2,000,000 rows; 62/62 checks; 50/50 concurrent at 12.7 q/s; 2,000,000-row saved result read in 2,001 pages (OpenSearch 3.9, 2026-12-19) | line 19 |
| Latency p50/p95 533/981 ms one-hop; 328/414 ms first page of 10; one-node t3.small | line 20 |
| AWS cost not measured; about 1,300 tests; CI build + Docker e2e on every change | line 21 |
| Answer-quality harness (OpenAlex, 2,000 papers, 36 questions, precision/recall/F1); no result published; no better-answers claim | line 22 |
| GraphRAG tutorial on OpenAlex | line 25 |
| OpenTelemetry example, 2,035 spans, 82 traces | line 26 |
| Financial exposure demo, incident blast radius, shopping memory are draft plans, nothing built; "graph doesn't by itself prove causation" | line 27 |
| Zero-ETL: OpenSearch Ingestion brings DynamoDB/DocumentDB into OpenSearch; YANG-DB mapping is not built yet | line 29 |
| PPL join 50,000-row subsearch cap; graphlookup experimental, 100 start docs | line 32 |
| Neptune Database needs copy and pipeline; Neptune Analytics in-memory copy behind Bedrock KB GraphRAG; Neo4j separate store; hand-written app joins | line 32 |
| Differentiators: no copy, one engine over existing indices, search and vectors inside a pattern, ad hoc multi-hop | line 33 |
| Not claimed: variable-length paths (said "planned"), writes (said read-only), aggregations in graph queries, graph algorithms (said not offered), per-user authorization (said not applied), serverless (said not yet), answer quality, AWS cost savings, multi-node, PyPI, F55 tiers | line 36 |
| Links | lines 39-40 |

**Claims NOT in facts.md (from the task brief) that a reviewer must confirm:**
- "Docker uses OpenSearch 3.10.1": verified (`opensearch.version` 3.10.1 in pom.xml).
- `knn(<var>.<field>, $v, <k>)` syntax: verified against docs/info/mcp.md and the OpenAlex tutorial.
- Comparison table row for graph databases: "mature and rich" multi-hop and "Depends on the product" for vectors are general statements, not from facts.md. Soften or verify.
- "Reject free-mail domains", reply time, partner terms, privacy: product decisions, all marked [TBD].
- FAQ on OpenSearch agentic search ("helps an agent find and rank content") is a general statement. Marked [TBD].
- Design-partner terms (~4 weeks, free during preview) come from the brief, not facts.md.
- "Variable-length paths are planned" comes from facts.md line 36 ("planned 0.19/0.20"). Dates deliberately left out.
