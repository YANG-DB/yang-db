# S8: second-order exposure from news, GraphRAG on one OpenSearch (demo plan)

Status: **draft plan**, 2026-12-12 (data design revised to hybrid, same day). Nothing here is built or run. Thresholds in §5 are proposals: the maintainer fixes
them before the first run. Target release: **0.17.0** or later (needs F16, F26, F27, F28, all done).

**The claim to test.** *An asset manager whose data is already in OpenSearch can find holdings exposed to a news event
through a supplier or customer (two or three hops away) with one query on that OpenSearch, and get answers at least as
good as the multi-service graph pipeline AWS publishes for the same problem.*

**Why this case.** The AWS sample
[uncovering-hidden-connections-in-unstructured-financial-data](https://github.com/aws-samples/uncovering-hidden-connections-in-unstructured-financial-data)
builds this solution from Textract, Step Functions, SQS, Fargate, DynamoDB, Bedrock and Amazon Neptune. It is the
clearest public statement of the problem, and the question it asks ("which of my holdings does this news reach through
a supplier?") is a short fixed-length traversal that starts from a similarity search. That is the shape F16 + F27 serve.

**What this is not.** A claim that YANG-DB beats Neptune at graph analytics (it does not; see
[S4_COMPETITIVE_LANDSCAPE.md](S4_COMPETITIVE_LANDSCAPE.md), L1/L2). The claim is *same answers, no second system*.

## 1. What is built on, and what is new

| Piece | Status |
|---|---|
| `knn` start node, then expansion (F16), traversal budgets (F26), `subgraph` cursor (F27), MCP server (F28), ontology AI context (F46) | done, for 0.17.0 |
| `shortestPath()` (F2.1), `?profile=true` (F3.1) | done |
| Embedding loader, `knn_vector` mapping, 200-paper sample (S7, `examples/openalex`) | done; **not yet run against a live engine** |
| Financial ontology, dataset generator, queries, comparison harness | **new (this plan)** |

S7's first run against a live engine is therefore a **prerequisite** (step 0). If it exposes engine problems, they are
fixed or recorded first.

## 2. Data: a real skeleton, a synthetic supplier layer, two tiers

No free source gives a complete supplier→customer graph (Compustat, FactSet Revere and Bloomberg are paid), and an
LLM-extracted graph has no ground truth. So the data is real where real data exists, synthetic where it must be, and
the two are never mixed in one claim.

**Real sources** (check each one's terms and format at step 1; none was verified beyond reachability on 2026-12-12):

| Layer | Source | Gives |
|---|---|---|
| Portfolios | SEC Form 13F data sets (public domain; the SEC requires a declared User-Agent) | fund → issuer holdings, with CUSIPs |
| Ownership | GLEIF Golden Copy, level 2 relationships (open data) | parent → subsidiary chains between legal entities |
| News text | GDELT (organisation tags per article), or a Hugging Face news set | real articles to embed (same open model as S7: all-MiniLM-L6-v2, 384 dimensions) |
| Supplier/customer text | SEC EDGAR 10-K (major-customer disclosures, supplier-dependence risk factors) | raw text for LLM extraction, Tier 2 only |

**Tier 1, scored (ground truth known).**
- *Structure from reality:* the portfolios' holdings, the ownership chains and the degree distributions (hubs, long
  tails) come from 13F and GLEIF. Ownership edges are real, so exposure through `SUBSIDIARY_OF` has **real ground truth**.
- *Names are replaced* by generated fictional names (a stable mapping, kept out of the published data). The demo never
  says a real company has a supplier or an incident.
- *Synthetic supplier layer:* `SUPPLIES` edges generated over that skeleton (tiered, skewed, a few hubs with
  thousands of customers).
- *News:* 30 planted articles about a supplier-side event (plant fire, recall, sanction) naming fictional companies,
  each with a recorded list of the holdings exposed at 1, 2 and 3 hops (supplier and ownership hops). Around 20,000
  real articles, embedded, with company mentions removed, serve as realistic **decoys** for vector search (plus
  hand-built look-alike decoys about unrelated companies).
- Scoring needs no human labelling.

**Tier 2, unscored, real names (the "does it work on real data" page).**
- Real 13F holdings, real GLEIF ownership, real news linked to companies by GDELT's organisation tags.
- Supplier/customer edges **extracted from 10-K text by an LLM**. These are labelled as extracted, with their source
  sentence stored on the edge.
- No recall figure. Quality is a **hand check of about 100 sampled edges** (precision only), published with the result.
- Claim limited to "finds plausible exposure paths from real news on real holdings".

**Join problem (a known risk).** 13F identifies issuers by name and CUSIP; GLEIF by LEI. A CUSIP/ISIN→LEI mapping may
exist in GLEIF's or ANNA's published files (unverified). If not, join by normalised name, and report the match rate and
what was dropped. Both tiers use the same joined skeleton.

**Redistribution.** Raw downloads are never committed: the repo holds the fetch-and-join scripts, the generator and a
small sample (as S7 does). Tier 1 published data carries fictional names only. Before committing any sample, check the
news source's licence (several Hugging Face news sets say "other") and GDELT's terms. 13F and GLEIF terms to be
confirmed and recorded on the example page.

## 3. Ontology (`examples/financial`)

Entities: `Company` (name, sector, identifiers: LEI, CUSIP where known; `tier`: `fictional` or `real`), `Article`
(title, text, published, source, `embedding knn_vector(384)`), `Portfolio` (a 13F manager's holdings, or a generated one).
`Person` and `DIRECTS` are dropped from the first cut: no real source in the skeleton, so they would be synthetic filler.
Relationships: `SUPPLIES` (Company→Company; synthetic in Tier 1, extracted with `source_text` in Tier 2),
`SUBSIDIARY_OF` (Company→Company; real, from GLEIF), `MENTIONS` (Article→Company), `HOLDS` (Portfolio→Company; real
from 13F). `COMPETES_WITH` is dropped for now (no real source).
Add F46 AI context (descriptions, synonyms, example questions) so the MCP agent can write correct queries.

## 4. The queries (each within today's limits: one `MATCH`, fixed length, one `knn`, not under `OR`/`NOT`)

| # | Question | Shape |
|---|---|---|
| Q1 | News similar to "fire at a battery cell plant": which companies does it mention? | `knn` on `Article` → `MENTIONS` |
| Q2 | Which holdings of portfolio P depend directly on that company? | `knn` → `MENTIONS` → `SUPPLIES` ← `HOLDS` |
| Q3 | Second-order: through a supplier of a supplier | same, two `SUPPLIES` hops |
| Q4 | Third-order, with a budget (hub suppliers) | three `SUPPLIES` hops, `budget` set; show `truncated` flag |
| Q5 | How is holding H connected to company X? | `shortestPath()` |
| Q6 | Return the evidence as context for an LLM | Q3 as a `subgraph` cursor |
| Q7 | Ask Q3 in plain English through an MCP agent | `list_ontologies`, `get_ontology`, `run_cypher` |
| Q8 | Cost of Q3 | `?profile=true`: searches, hits, time, planner estimate |
| Q9 | Exposure through ownership: holdings that are subsidiaries of a company named in the news | `knn` → `MENTIONS` → `SUBSIDIARY_OF` ← `HOLDS` (real ground truth from GLEIF) |
| Q10 | Tier 2: Q3 on real news and real names | same pattern; results show the extracted edge's source sentence |

**Known gaps, stated in the write-up rather than hidden:** variable-length paths (F2.2, 0.18.0) so depth is fixed per
query; no aggregation (F18) so "exposure count per portfolio" is computed client-side; a second `MATCH` is refused, so
"two news items at once" is not shown; no hybrid text+vector scoring yet; `parameters` is POST-only.

## 5. Comparison

Four arms, same data and questions (scored on Tier 1; Tier 2 is run on C only, plus D if it is cheap to load):

| Arm | What it is | Why |
|---|---|---|
| A. Keyword alert | holdings' names matched in article text (the baseline the AWS sample argues against) | shows what second-order misses |
| B. Vector-only RAG | `knn` over articles, no traversal | what OpenSearch gives today |
| C. YANG-DB GraphRAG | Q2–Q4 | the claim |
| D. Reference pipeline | the AWS sample's design on Neptune, loaded with the *same* Tier 1 graph (skip its LLM extraction step) | "what exists today" |

D is the costly arm. Options, for the maintainer to choose: (i) run it for real on one Neptune instance for a few hours
(low tens of dollars, needs an AWS account); (ii) use Neptune Analytics (the S4 option 5); (iii) compare against its
documented architecture and published pricing only, and say so. Plan assumes (i) or (ii); (iii) weakens the case.

**Measures, with proposed pass lines (fix before running):**

| Measure | Pass line for the claim |
|---|---|
| Recall of planted exposed holdings, at 1/2/3 hops (Tier 1) | C finds ≥ 95% at 2 hops; A and B find clearly fewer (report the numbers) |
| Recall of ownership-based exposure (Q9, real GLEIF truth) | C ≥ 95%; reported separately from the planted-event recall |
| Precision of extracted supplier edges (Tier 2) | hand check of ~100 sampled edges; reported, no pass line, no recall claim |
| Precision | C ≥ 90% (decoy articles must not leak in) |
| p95 latency, Q2/Q3 | C within 3× of D; Q4 within the F26 budget or truncated and flagged |
| Components to deploy and operate | C adds none to an existing OpenSearch; D lists its services |
| Freshness | new article queryable in C within the refresh interval; D's measured pipeline delay |
| OpenSearch work per query | recorded from `benchmarks/engine` (operations, hits) and `?profile=true` |
| Hub safety | Q4 on a million-edge supplier fails fast or truncates, never overloads the cluster |

Losses are published. Expected: D wins raw latency on depth ≥ 3 (L1).

## 6. Steps

0. Run S7 against a live engine; fix or record what breaks. *(small, Opus if engine bugs)*
1. **Data skeleton:** fetch scripts for 13F, GLEIF and the news source; the CUSIP/ISIN→LEI join with a match-rate
   report; licence and terms check recorded. *(medium, Sonnet)*
2. **Tier 1 generator:** name mapping, synthetic `SUPPLIES` layer, planted articles with ground-truth file, decoys;
   ontology, mappings, loader (reuse `load_openalex.py` structure). *(medium, Sonnet)*
3. Queries Q1–Q9 as e2e checks against ground truth, in `docker/e2e`. *(medium, Sonnet; Opus for any engine bug)*
4. Arms A and B scripts; scoring script; run C. *(small–medium, Sonnet)*
5. Arm D: load the Tier 1 graph into Neptune, run the same questions, measure. *(medium, needs AWS account; see §5)*
6. **Tier 2:** 10-K fetch, LLM extraction with source sentences, load, hand check of ~100 edges, Q10. *(medium; the
   LLM extraction cost is small but confirm the model and budget first)*
7. Example page in `docs/tutorial` and `docs/examples/financial`, recorded results, honest write-up, labelling what
   is real, extracted and synthetic. *(small, Sonnet)*
8. ROADMAP, the site's "Where the project is heading", dashboard snapshot and, if connection/permissions change,
   `docs/deploy/aws.md`, in each PR. Tests for each use case touched.

One PR per step 1–4, 6, 7. Nothing merges without the maintainer's say-so.

## 7. Risks

- S7 has never run on a live engine; step 0 may find bugs (cost grows).
- Generator realism: a graph that is too regular flatters C. The real 13F/GLEIF skeleton and its degree
  distribution reduce this; the synthetic supplier layer still needs hubs, skew and decoys.
- Join quality: if the CUSIP→LEI join is mostly name matching, the skeleton shrinks and holdings go missing. The match
  rate is reported; below an agreed floor (say 70% of holdings) the skeleton is reduced to what matched.
- Pseudonymisation can be undone by degree patterns (a famous hub is recognisable). Acceptable for a demo; the page
  does not claim anonymity, only that no real company is named in Tier 1.
- Tier 2 extraction errors look authoritative. Every edge shows its source sentence, and the page states the
  measured precision.
- Licences and terms of the news source, GDELT, 13F and GLEIF are unverified; a sample is not committed until checked.
- Embedding model quality: planted articles must be retrievable by vector alone at some k, or B and C both fail
  trivially. Calibrate k in step 1.
- Arm D cost and AWS access; and a fair D needs Neptune tuned, not defaults (ask someone who has run it).
- Recall counted only against planted truth; say so. Real-world precision is unmeasured.

## 8. Open questions for the maintainer

1. Arm D: real Neptune, Neptune Analytics, or documented comparison only?
2. Pass lines in §5: accept, or change, before any run.
3. Tier 2 (real names, LLM-extracted supplier edges, hand-checked precision): in scope, or Tier 1 only for now?
4. Which news source, GDELT or a Hugging Face set (decide after the licence check)?
5. The SEC User-Agent contact to declare for the 13F and EDGAR downloads (not chosen here).
6. Same release as S7 (0.17.0), or after?
