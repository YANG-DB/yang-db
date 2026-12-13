# OpenAlex papers for GraphRAG (showcase S7)

Papers on one topic with their abstracts, authors, institutions, topics and citations, from
[OpenAlex](https://openalex.org) (CC0, no attribution required; please cite OpenAlex anyway). It is the dataset for
GraphRAG questions: find the passages that match a question by meaning, then follow the graph around them.
Abstracts are embedded with the open model `sentence-transformers/all-MiniLM-L6-v2` into the `embedding` field of the
`paper` index.

```
(Author)-[authored]->(Paper)   (Author)-[affiliated_with]->(Institution)
(Paper)-[has_topic]->(Topic)   (Paper)-[cites]->(Paper)
```

`cites` keeps only citations between papers of the subset.

## Fetch, embed, load

From `examples/openalex` in the repository (Python 3):

```
python3 fetch_openalex.py --out data --query "graph neural network" --max-papers 3000
python3 fetch_openalex.py --out data --max-papers 3000 --embed     # also needs: pip install sentence-transformers
python3 load_openalex.py --data data --reset                       # needs YANG-DB and OpenSearch running
```

- **Fetch** uses only the standard library and the public API (no key needed; set `OPENALEX_API_KEY` to use your own
  budget). The default subset is the 3,000 most cited papers since 2018 matching "graph neural network" that have an
  abstract: 12,734 authors, 2,424 institutions, 802 topics, 6,595 citations among them (December 2026).
- **Embed** is optional: without `--embed` there is no `paper-embeddings.ndjson.gz` and the graph loads without
  vectors. The model produces 384 normalised dimensions.
- **Load** with no `--data` uses the committed sample in `examples/openalex/sample`: the 200 most cited papers, with
  embeddings, 0.37 MB. When embeddings are present the loader first creates the `paper` index with the mapping in
  `mappings/paper-index.json` and adds the vectors after the papers are loaded.

| Field | Value |
|---|---|
| `embedding` | `knn_vector`, dimension 384, `space_type` cosinesimil, engine lucene, index setting `index.knn: true` |

Status: `embedding` is an ontology property of type `knn_vector(384, cosinesimil, lucene)`. Checked on a live engine
(an image built from main, 2026-12-12): the 200-paper sample loads, `knn(p.embedding, $v, 5)` returns the same papers
as OpenSearch's own k-NN search, and adding the authors (30) and then their institutions (21) matches the CSVs.

## Questions it is for

The first query shape below is checked live in the e2e suite (F16, 0.17.0); the hybrid one has a known gap (Q52).

- **Papers similar to a question, and who is two hops from them.** Embed the question with the same model, then
  start the pattern at its nearest papers: `MATCH (p:Paper)<-[:authored]-(a:Author)-[:affiliated_with]->(i:Institution)`
  with `p` chosen by `knn(p.embedding, $v, 10)`, with the vector passed in `parameters` of `POST /query/cypher`. *Checked live.*
- **Hybrid start.** Keyword filter and vector together: papers whose abstract matches `contrastive` (text search, works
  today) and are among the 50 nearest to the question. *Does not work yet:* `knn(...) AND search.match(p.abstract, '...')` applies the text condition after the k nearest are chosen, so it can return fewer than k papers (known issue Q52). A non-text condition such as `p.year = 2019` is folded into the k-NN filter and is correct.
- **Without vectors, today:** `MATCH (p:Paper)-[:has_topic]->(t:Topic {name: '...'}) RETURN *` and
  `MATCH (a:Paper)-[:cites]->(b:Paper) WHERE a.year > 2022 RETURN *`.

The subgraph as an LLM's context (F27) and the same questions asked by an agent (F28) follow. Measuring the answers
against plain vector search is a later step, not part of this page.

## Tests

`python3 -m unittest discover -s examples/openalex -p 'test_openalex.py'` checks the abstract rebuild and graph
building, that the sample's edges point at loaded vertices and its embeddings cover every paper with 384 dimensions,
that the ontology matches the files the loader reads, and the mapping's vector contract.
