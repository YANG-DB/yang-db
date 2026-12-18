# Query vectors: what a client does

YANG-DB does **not** turn text into a vector. `knn(d.embedding, $v, k)` takes a vector the caller brings, and the
engine runs the nearest-neighbour search and expands the pattern from the `k` documents it finds (F16, 0.17.0).
This is a decision, not a gap to be closed in 0.17.0: embedding needs a model, its credentials, its cost and its
version, and those belong to the client. This page is the best practice for the client. The syntax and the known limits
are in [the OpenAlex GraphRAG tutorial](../tutorial/openalex-graphrag.md).

## The rules

1. **Use the model that made the stored vectors.** A question vector from another model, or another version of the
   same model, lands in a different space and the nearest neighbours are noise. Record the model name and version
   with the data (the sample's `fetch_openalex.py --embed` uses `all-MiniLM-L6-v2`).
2. **Match the dimension and the space.** The ontology declares the field as `knn_vector(dim, space, engine)`: the
   sample's `embedding` is `knn_vector(384, cosinesimil, lucene)`. Read it from the ontology (`get_ontology` on the MCP
   server, or the catalog API) and check the length of your vector against it before you send the query. What the
   engine answers to a vector of the wrong length was not tested for this page.
3. **Embed the question the way the documents were embedded.** If documents were embedded as title plus abstract,
   embed a question as a question, with the same text cleaning and truncation the loader used. Say in your client what
   the model's input limit is and what it does beyond it.
4. **Send the vector as a parameter, not as text.** On `POST /query/cypher`, pass it in `parameters` and write `$v` in
   the query. A list of hundreds of numbers inline works but makes the query large, hard to read in logs and different
   every time. `GET /query/cypher/run` takes no `parameters` yet (open item in the roadmap).
5. **Keep `k` modest, and filter inside the search.** The start search returns exactly the `k` nearest overall.
   Conditions on other fields (`p.year = 2019`) and text conditions (`search.match(p.abstract, 'graph')`,
   `STARTS WITH`) are folded into the k-NN filter: you get the `k` nearest among the matching nodes (Q52, fixed in
   0.17.0). The score stays the vector similarity; the text match adds none.
6. **One `knn` per query, at the start of one `MATCH`.** The planner starts at the knn node; a second `knn`, `knn`
   under `OR` or `NOT`, and `knn` on a relationship are refused, and so is a second `MATCH` clause (Q35).
7. **Bound the expansion.** The vector decides where to start, not how far to go. Send a [budget](../tutorial/sample/dragons/traversal-budgets.md)
   with the request so a hop through a hub node cannot run away.
8. **Cache and fail visibly.** Cache the embedding of a repeated question (same text, same model version). If the
   embedding call fails, do not fall back to a query without `knn` and present its answer as a similarity answer.
9. **Keep the vector out of logs and prompts** unless you need it: it is large and says nothing to a person. Log the
   text, the model version and `k`.
10. **Check the answer, not only the call.** A graph answer is only as good as its start. In the OpenAlex evidence
    run (one run, one dataset) the nearest paper was missed on some questions at `k = 1`, and the graph step then
    returned confidently wrong sets. Use `k` of 5 or more when the question needs the right paper, and read
    [the evidence page](https://github.com/YANG-DB/yang-db/tree/main/examples/openalex) for what was and was not measured.

## An agent on the MCP server

`run_cypher` on the [MCP server](mcp.md) has no `parameters` argument, so with it an agent can only put the vector in
the query as a literal list. From 0.18.0 the MCP server has `search_by_text`, a tool **next to** the engine that takes
text, embeds it (Amazon Bedrock, Titan Text Embeddings), checks its length against the field's `knn_vector(dim, ...)`
and sends the query with the vector as the parameter `v`; the agent never sees the numbers and the engine still does
not embed. It follows rules 1 to 4, 8 and 9 above. Rule 1 still applies: Titan vectors do not match the OpenAlex
sample's `all-MiniLM-L6-v2` (384) vectors, and the tool refuses that pairing. See
[search by text](mcp.md#search-by-text-amazon-bedrock).

## Sketch of a client

<!-- docs-test: skip -->
```python
vec = embed(question)                      # the same model and version as the stored vectors
assert len(vec) == ontology_dim            # from the ontology's knn_vector(dim, ...)
body = {
    "query": "MATCH (p:Paper)<-[:authored]-(a:Author) WHERE knn(p.embedding, $v, 5) RETURN *",
    "parameters": {"v": vec},
}
# POST it to /query/cypher with the ontology and a budget, as in the tutorial
```

The request fields beyond `query` and `parameters` are in the tutorial and the API reference; this sketch shows only
the vector's part.

## The same with the Python client

The [Python client](python-client.md) does the dimension check and sends the vector as a parameter:

<!-- docs-test: papers_ontology cypher_run cypher_next_page_1 cypher_next_page_2 -->
```python
from yangdb import YangDB

db = YangDB("http://localhost:8888")
vec = embed(question := "graph databases")           # the same model and version as the stored vectors
assert len(vec) == db.knn_dimension("Papers", "Paper", "embedding")   # from knn_vector(dim, ...)
res = db.cypher("MATCH (p:Paper)<-[:authored]-(a:Author) WHERE knn(p.embedding, $v, 5) RETURN *",
                ontology="Papers", parameters={"v": vec})
for row in res.rows():
    ...
```
