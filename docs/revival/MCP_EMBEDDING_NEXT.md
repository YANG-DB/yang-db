# MCP embedding: design note for 0.19.0

Status: design only, nothing here is built. Decided by the owner for 0.18.0: the S7 OpenAlex showcase runs through the
MCP server with filters and traversals only ([page](https://github.com/YANG-DB/yang-db/blob/main/docs/info/mcp-openalex.md));
the vector part moves to 0.19.0. Nothing below was measured; where a number would help it says "not measured".

## Why the engine never embeds

The engine stores vectors and runs `knn(p.embedding, $v, k)`; the caller sends the vector as the parameter `v` of
`POST /query/cypher`. No model runs in the engine, so it has no model dependency, no embedding cost and no choice of
model to defend. Any client (the Python client, the evidence runner) embeds the question itself. See
[query vectors](https://github.com/YANG-DB/yang-db/blob/main/docs/info/query-vectors.md).

## Why the MCP server embeds for the agent

An MCP host (Claude Code, Claude Desktop) has no embedding step: the agent is a language model that emits tool calls,
and a vector of hundreds of numbers is neither something it can compute nor something it should carry in its context.
So `search_by_text` embeds `text` inside the server and sends the vector as `$v`; the agent never sees it. The engine
is unchanged, and the server is still a client of the REST API.

## What exists (#432)

- `EmbeddingClient` (`model()`, `embed(text)`), `EmbeddingClients.fromEnvironment`, and `BedrockEmbeddingClient` for Titan
  Text Embeddings V2 (`amazon.titan-embed-text-v2:0`; 256, 512 or 1024 dimensions) and V1 (1536).
- Environment: `YANGDB_EMBED_PROVIDER=bedrock`, `YANGDB_EMBED_MODEL`, `YANGDB_EMBED_DIMENSIONS` (default 1024),
  `YANGDB_EMBED_REGION` or `AWS_REGION`.
- `search_by_text` reads the field's `knn_vector(dim, ...)` from the ontology and refuses a vector of another length
  before anything is sent.
- Tested only with a fake provider; never run against Bedrock itself ("not measured").

## The mismatch

The S7 sample's `paper.embedding` is `knn_vector(384, cosinesimil, lucene)` from `all-MiniLM-L6-v2`. Titan V2 makes 256,
512 or 1024 numbers, Titan V1 1536: none is 384. Even at an equal length, vectors of two models live in different
spaces, so a question embedded by one model cannot be matched against documents embedded by another. The server refuses
the length mismatch; it cannot detect a same-length, different-model mismatch (the field does not record its model).

**Rule: the insert side and the query side use the same model and the same dimension.** The insert side is the loader
(`examples/openalex`, `fetch_openalex.py --embed`); the query side is `search_by_text`.

## Options

1. **Re-embed S7 offline with Titan V2 at 256 or 512, with an offline script.** A script reads the sample's papers,
   embeds each abstract through Bedrock and writes a new `paper-embeddings.ndjson.gz` plus a mapping with the new
   dimension; the ontology property becomes `knn_vector(256|512, ...)`. Smallest code change, and the server works as
   built. Costs Bedrock calls (the price of 200 sample papers, or of the 3,000-paper set, is not measured) and needs the
   owner's go-ahead for them. Ties the showcase to an AWS account: someone without Bedrock cannot reproduce the load.
2. **A local MiniLM provider behind `EmbeddingClient`.** Matches the existing sample and needs no cloud. It needs an
   inference runtime in `fuse-mcp` (for example ONNX Runtime plus the tokenizer and the model file): a new dependency,
   a larger jar, a model download or bundle, and a licence and security review. A large change; jar size and latency
   are not measured.
3. **Client-side only.** The MCP server stays vector-free; users embed with their own program (the Python client) and
   the agent uses the filters and traversals. No work, but no meaning search for an agent.

## Recommendation

Option 1 for 0.19.0, as an offline, opt-in script, because the server code already exists and is the smaller change;
keep the MiniLM sample as the default for people without AWS (it still serves the Python client). Revisit option 2 only
if users ask for a no-cloud agent search. This needs the owner's decision on Bedrock cost.

## Open questions

- Owner go-ahead for the Bedrock calls to re-embed (which set: the 200-paper sample, or the 3,000?).
- 256 or 512 dimensions (quality and index size trade-off: not measured).
- Should the ontology record the embedding model so the server can refuse a same-length, different-model field?
- Does the e2e suite get a Bedrock-free fake provider, or a recorded vector, for the S7 path?
- A second S7 sample (Titan) next to the MiniLM one, or replace it?

## Tests to write

- Offline script: unit tests with a fake provider (the embeddings cover every paper, the dimension is the one asked for,
  the output matches the mapping).
- Ontology and mapping: the property's dimension equals the sample's vectors (like the existing
  `test_openalex.py` contract check).
- `search_by_text` on the new sample against the fake service: the field's dimension equals the provider's, no
  mismatch refusal; and a test that a 384-dimension field still refuses with a Titan provider.
- If the ontology records the model: a refusal test for a same-length, different-model pair.
- e2e (separate decision): one `search_by_text` query against the Titan sample on a live engine, with the provider faked.
