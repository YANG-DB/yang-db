# GraphRAG evidence on OpenAlex (ROADMAP S7)

Does graph retrieval answer relationship questions better than plain vector retrieval? This directory has the
question set, its ground truth, a runner for a live YANG-DB and OpenSearch, and unit tests for the scoring.

## The data

`data/` is a fixed copy of `fetch_openalex.py --max-papers 2000 --embed` (fetched 2026-12-14): the 2,000 most cited
papers since 2018 matching "graph neural network" that have an abstract, with 8,821 authors, 1,861 institutions, 635
topics and 4,211 citations among them, 384-dim all-MiniLM-L6-v2 embeddings, and `paper-docs.ndjson.gz` (what each
paper lists itself: its authors, the institutions given on it, its topics). About 3.7 MB. It is committed because
the ground truth refers to its ids; a new fetch would return a slightly different set.
[OpenAlex](https://openalex.org) data is CC0.

## The questions

`questions.json`: 36 questions about one paper each (the anchor), described in words but not named.

| Relation | Asks for | Questions |
|---|---|---|
| `authors` | its authors | 4 |
| `author_institutions` | every institution its authors are affiliated with in the data | 5 |
| `coauthor_papers` | the other papers of its authors | 5 |
| `citing_papers` | the papers that cite it | 5 |
| `cited_papers` | the papers it cites | 5 |
| `citing_authors` | the authors of the papers that cite it | 3 |
| `topics` | its topics | 3 |
| `paper` (control) | the paper itself | 6 |

The ground truth (`truth`) comes from the data's edges alone (`evidence.truth`), not from either method.
`build_questions.py --show` prints each question with its truth by name; it was read through by hand against
the anchor's title and abstract (authors, institutions and citations that look right for the paper). The runner
and the unit tests refuse a question set whose truth no longer matches the data. `question-vectors.ndjson.gz` holds
the questions embedded with the same model, so the runner needs no model.

## The two methods

Both use the question's vector and the same k, so they start from the same papers.

- **vector**: OpenSearch k-NN on `paper.embedding`; the k nearest papers are the documents. The answer is every
  entity of the asked type those documents mention (title, abstract, and the paper's own authors, institutions and
  topics). For questions about other papers, the nearest document is taken as the paper asked about and the
  others are the answer.
- **graph**: one `POST /query/cypher` with `WHERE knn(p.embedding, $v, k)` starting the relation's pattern (for
  example `MATCH (x:Paper)-[:cites]->(p:Paper)`) and the `subgraph` cursor (F27). The answer is the nodes bound to the
  answer variable `x`; for other papers, nodes that are also start papers are left out.

No LLM is involved: each answer is everything of the asked type in the retrieved context, the most a reader of that
context could name. Precision, recall and F1 are per question; the summary gives the mean with a 95% bootstrap
interval over questions (10,000 resamples), the paired difference graph − vector with its interval, the number of
requests (one per method per question) and the time of each.

## Run it

Needs YANG-DB with F16 and F27 (0.17.0, or an image built from main) and OpenSearch, on the default ports:

```
python3 examples/openalex/evidence/run_evidence.py --load --ks 1,5 --out evidence-results.json --summary summary.md
```

`--load` replaces the OpenAlex indices with `data/`. In CI it runs only on a manual run of the CI workflow (Actions >
CI > Run workflow, or `gh workflow run ci.yml --ref <branch>`), in the Docker e2e job; the summary is on the run page
and the rows in the `evidence-results` artifact.

Unit tests (no engine, no OpenSearch, no model):

```
python3 -m unittest discover -s examples/openalex/evidence -p 'test_evidence.py'
```

To change the questions, edit `questions.json` (id, group, relation, anchor, question), then
`python3 build_questions.py --embed --show` (needs `pip install sentence-transformers`).

## Limits

One dataset, one topic, 36 questions written by one person, one run. The questions are about one paper each and
the anchors are well-cited papers, which suits a pattern. The ground truth uses the same edges the graph method
reads, so the comparison measures whether reading those edges helps, given the same start; it does not test edges
that are wrong or missing in OpenAlex.

## Results (one run, 2026-12-14)

**Setup:** CI run [49359239473](https://github.com/YANG-DB/yang-db/actions/runs/49359239473) (manual), Docker
e2e job on a GitHub-hosted `ubuntu-latest` runner; YANG-DB image built from commit `cb3c325` of this branch, OpenSearch
3.10.1 single node (`docker/docker-compose-os.yml`); `run_evidence.py --load --ks 1,5`; all 72 graph requests
answered without an error. Mean over questions, 95% bootstrap interval in brackets.

| Questions, k | Method | Precision | Recall | F1 | Median ms |
|---|---|---|---|---|---|
| 30 relationship, k = 1 | vector | 0.33 [0.17, 0.50] | 0.30 [0.15, 0.46] | 0.31 [0.16, 0.47] | 3 |
| | graph | 0.77 [0.61, 0.90] | 0.78 [0.62, 0.91] | 0.77 [0.61, 0.91] | 57 |
| | graph − vector | 0.44 [0.27, 0.60] | 0.48 [0.31, 0.65] | 0.46 [0.30, 0.63] | |
| 30 relationship, k = 5 | vector | 0.29 [0.20, 0.39] | 0.38 [0.25, 0.53] | 0.25 [0.17, 0.34] | 3 |
| | graph | 0.44 [0.34, 0.53] | 0.97 [0.94, 0.99] | 0.55 [0.46, 0.64] | 69 |
| | graph − vector | 0.14 [0.07, 0.23] | 0.59 [0.45, 0.73] | 0.30 [0.19, 0.41] | |
| 6 control, k = 1 | vector and graph | 0.83 [0.50, 1.00] | 0.83 [0.50, 1.00] | 0.83 [0.50, 1.00] | 3 and 26 |
| 6 control, k = 5 | vector and graph | 0.20 | 1.00 | 0.33 | 3 and 24 |

What it shows, and what it does not:

- **Graph retrieval helped on the relationship questions, on this data:** citing papers, cited papers, the other
  papers of the authors, and the authors of citing papers are not in any document, so plain vector retrieval
  found almost none of them (recall 0 for each of these relations at k = 1), while the pattern returned them.
  The intervals of the difference are above zero at both k.
- **No gain where the documents already say it:** authors and topics (listed on the paper) scored the same both
  ways; the controls tied, as they must, since both methods take the same nearest papers.
- **The start decides everything:** at k = 1 the nearest paper was the paper asked about in 23 of the 30
  relationship questions. In the other 7 both methods missed; in those cases graph retrieval returned confidently
  wrong sets (for example 70 authors for one question, 9 of them right). At k = 5, graph recall is near 1 but
  precision drops, because the pattern expands from five papers instead of one.
- **Cost:** one request per question each way. The k-NN search took about 3 ms; the graph request (query,
  cursor and page in one call) took a median of 57 to 69 ms on relationship questions. Timings from one run on a
  shared CI runner.
- **Caveats:** one dataset, one topic, 36 questions, one run. The ground truth is computed from the same edges the
  graph method reads, which favours it by design: the run measures whether following the edges helps given the
  same start, not whether the edges are right. The vector side has no LLM; it gets credit for every entity its
  documents mention, the most a reader could name. Per-question rows are in the run's `evidence-results`
  artifact (kept 90 days).
