# YANG-DB Project Documentation

[![CI](https://github.com/YANG-DB/yang-db/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/YANG-DB/yang-db/actions/workflows/ci.yml)
[![Coverage](https://img.shields.io/endpoint?url=https%3A%2F%2Fyang-db.github.io%2Fyang-db%2Fcoverage-badge.json)](https://github.com/YANG-DB/yang-db/actions/workflows/ci.yml?query=branch%3Amain)
[![CodeQL](https://github.com/YANG-DB/yang-db/actions/workflows/codeql.yml/badge.svg?branch=main)](https://github.com/YANG-DB/yang-db/actions/workflows/codeql.yml)
[![Docs site](https://github.com/YANG-DB/yang-db/actions/workflows/pages.yml/badge.svg)](https://yang-db.github.io/yang-db/)

[![Latest release](https://img.shields.io/github/v/release/YANG-DB/yang-db)](https://github.com/YANG-DB/yang-db/releases/latest)
[![OpenSearch 3.10.1](https://img.shields.io/badge/OpenSearch-3.10.1-005EB8?logo=opensearch&logoColor=white)](https://yang-db.github.io/yang-db/releases.html)
[![Java 21](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)](https://yang-db.github.io/yang-db/releases.html)
[![Docker image](https://img.shields.io/badge/docker-ghcr.io%2Fyang--db%2Fyang.db-2496ED?logo=docker&logoColor=white)](https://github.com/YANG-DB/yang-db/pkgs/container/yang.db)
[![License: Apache 2.0](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE)

[![Last commit](https://img.shields.io/github/last-commit/YANG-DB/yang-db/main)](https://github.com/YANG-DB/yang-db/commits/main)
[![Contributors](https://img.shields.io/github/contributors/YANG-DB/yang-db)](https://github.com/YANG-DB/yang-db/graphs/contributors)
[![Stars](https://img.shields.io/github/stars/YANG-DB/yang-db?style=flat)](https://github.com/YANG-DB/yang-db/stargazers)

* How it works inside: the [architecture tutorial](docs/tutorial/architecture/README.md) (every module, and one query followed from text to results)

### Run
* Download the latest release, [0.11.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.11.0) (OpenSearch 3.10.1, Java 21):
  unpack the attached `yangdb-0.11.0-distribution.tar.gz`, set `opensearch.hosts` (and `opensearch.http.port`, default
  9200) in `dragon/config/application.conf` to your OpenSearch, then run `dragon/start-fuse-service.sh` with Java 21.
  On OpenSearch 2.19, use [0.10.1](https://github.com/YANG-DB/yang-db/releases/tag/v0.10.1) (Java 11); [0.8.0](https://github.com/YANG-DB/yang-db/releases/tag/v0.8.0) runs on OpenSearch 1.3. Which release
  runs on which OpenSearch and Java: [releases and compatibility](https://yang-db.github.io/yang-db/releases.html).
* Or run it with Docker next to OpenSearch: build the image and start the stack as described in
  [docker/README.md](docker/README.md), then open http://localhost:8888/dragons/swagger.
* Prebuilt images: `ghcr.io/yang-db/yang.db:<version>` from 0.9.1 on ([docker/README.md](docker/README.md#prebuilt-image)). The `yangdb/yang.db` images on Docker Hub are from 2020 (Elasticsearch era) and are not updated.

#### Latest News
 * opensearch community lecture given on yangDb
 * https://github.com/YANG-DB/yang-db/blob/main/docs/info/YangDbOpenSearch.pdf
 * https://github.com/YANG-DB/yang-db/blob/main/docs/info/KnowledgeGraphDeck.md


#### Project YANG-DB
* [wiki](https://github.com/YANG-DB/yang-db/wiki)
* [Version Info](https://github.com/YANG-DB/yang-db/wiki/Version-Features-Summary)
* [Release notes](docs/releases) ([0.11.0](docs/releases/v0.11.0.md), [0.10.1](https://github.com/YANG-DB/yang-db/releases/tag/v0.10.1), [0.10.0](docs/releases/v0.10.0.md), [0.9.1](docs/releases/v0.9.1.md), [0.9.0](docs/releases/v0.9.0.md), [0.8.0](docs/releases/v0.8.0.md); next: [0.12.0, draft](docs/releases/v0.12.0.md); older: [V0.51](https://github.com/YANG-DB/yang-db/wiki/V0.51---Relaese.notes))

##### Members:

* [Lior Perry](https://www.linkedin.com/in/lior-perry-yang-db/)


* [Roman Margolis](https://www.linkedin.com/in/roman-margolis-2b181531/)

* [Moti Cohen](https://www.linkedin.com/in/moti-cohen-8815a577/)

* [Elad Wies](https://www.linkedin.com/in/elad-weiss-0b588525/)

* [Shimon Benoshti](https://www.linkedin.com/in/benishue/)

##### Contributors:

* [Lior Kogan](https://www.linkedin.com/in/liorkogan/)

##### Evangelist:

* [Dana](https://www.linkedin.com/in/dana-perry-51148334/)

##### License:
[![License: Apache 2.0](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE)

##### Build:
[![CI](https://github.com/YANG-DB/yang-db/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/YANG-DB/yang-db/actions/workflows/ci.yml):
the full build and the Docker end-to-end suite, on every pull request.



Infrastructure Technologies
-----------------------------------------------------------------------------------------------

* [opensearch](https://www.opensearch.org/)
* [jooby](https://jooby.org/)
* [tinkerpop](http://tinkerpop.apache.org/)

Introduction
------------
> A Post introducing our new Open source initiative for building a Scalable Distributed Graph DB Over Opensearch
> <https://www.linkedin.com/pulse/making-db-lior-perry/>

> Another usage of Opensearch as a graph DB
> https://medium.com/@imriqwe/elasticsearch-as-a-graph-database-bc0eee7f7622

The world of graph databases has had a tremendous impact during the last few years, in particularity relating to social networks and their effect of our everyday activity.

The once mighty (and lonely) RDBMS is now obliged to make room for an emerging and increasingly important partner in the data center: the graph database.

Twitter's using it, Facebook's using it, even online dating sites are using it; they are using a relationship graphs. After all, social is social, and ultimately, it's all about relationships.

There are two main elements that distinguish graph technology: storage and processing.

Graph DB - Storage
------------------

Graph storage commonly refers to the structure of the database that contains graph data.

Such graph storage is optimized for graphs in many aspects, ensuring that data is stored efficiently, keeping nodes and relationships close to each other in the actual physical layer.

Graph storage is classified as non-native when the storage comes from an outside source, such as a relational, columnar or any other type of database (most cases a NoSQL store is preferable)

Non-native graph databases usually comprise of existing relational, document and key value stores, adapted for the graph data model query scenarios.

Graph DB - Processing
---------------------

Graph Processing includes accessing the graph, traversing the vertices & edges and collecting the results.

A traversal is how you query a graph, navigating from starting nodes to related nodes, following relationships according to some rules.

finding answers to questions like "what music do my friends like that I don't yet own?"

Graph Models
------------

One of the more popular models for representing a graph is the Property Model.

![](https://media.licdn.com/dms/image/C4E12AQH552USMnUS1Q/article-inline_image-shrink_1000_1488/0?e=1547683200&v=beta&t=R78C65in40IFykehY0OCTILpNQLGdGe82kd0yRQFUJ8)

### Property model

This model contains connected entities (the nodes) which can hold any number of attributes (key-value-pairs).
### Nodes

Nodes have a unique id and list of attributes represent their features and content.

Nodes can be marked with labels representing their different roles in your domain. In addition to relationship properties, labels can also serve metadata over graph elements.

Nodes are often used to represent entities but depending on the domain relationships may be used for that purpose as well.


### Relationships

Relationship is represented by the source and target node they are connecting and in case of multiple connections between the same vertices – additional label of property to distinguish (type of relationship)

Relationships organize nodes into arbitrary structures, allowing a graph to resemble a list, a tree, a map, or a compound entity — any of which may be combined into yet more complex structures.

Very much like foreign keys between tables in relational DB model, In the graph model relationship describes the relations between the vertices.

One major difference in this model (compared to the strict relational schema) is that this schema-less structure enables adding / removing relationship between vertices without any constraints.

Additional graph model is the Resource Description Framework (RDF) model.


Why Opensearch
===========
![](https://media.licdn.com/dms/image/C4E12AQFR7RVJvIIVxA/article-inline_image-shrink_1000_1488/0?e=1547683200&v=beta&t=thjzxR2XgRNw1ldZCaRXzn4K7Nuc-giG0zAdtUIW7XU)

Our use-case is in the domain of the social networks. A very large
social graph that must be frequently updated and available for both:

-   simple (mostly textual) search

-   graph based queries.

All the read & write are made in concurrency with reasonable response
time and ever growing throughput.

The first requirement was fulfilled using Opensearch – a well
known and established NoSql document search and storage engine capable
of containing very large volume of data.

For the second requirement **we decided that our best solution would be to
use Opensearch as the non-native graph-DB storage layer**.

As mentioned before, a graph-DB storage layer can be implemented using a
non-native storage such as NoSql storage.

*In future discussion I'll get into details why the most popular
community alternative for graph-DB – Neo4J, could not fit our needs.*

#####

Modeling data as graph
----------------------

The first issue on our plate is to design the data model representing the graph, as a set of vertices and edges.

With Opensearch we can utilize its powerful search abilities to efficiently fetch node & relation documents according to the query filters.

##### Opensearch Index

In Opensearch each index can be described as a table for a specific
schema, the index itself is partitioned into shards which allow scale
and redundancy (with replicas) across the cluster.

A document is routed to a particular shard in an index using the
following formula:

*shard_num = hash(_routing) % num_primary_shards*

Each index has a schema (called mapping in Opensearch) which defines the
documents structure. OpenSearch has no mapping types (Elasticsearch 6
allowed only one per index, and they were later removed), so the graph
element's type is stored as a field of the document.

The vertices index will contain the vertices documents with the
properties, the edges index will contain the edges documents with their
properties.


Query Language
--------------

The way we describe how to traverse the graph (data source)

There are few graph-oriented query languages:

-   [Cypher](https://en.wikipedia.org/wiki/Cypher_Query_Language) is
    a query language for
    the [Neo4j](https://en.wikipedia.org/wiki/Neo4j) graph database (see
    openCypher initative)

-   [Gremlin](https://en.wikipedia.org/wiki/Gremlin_(programming_language)) is
    an [Apache Software
    Foundation](https://en.wikipedia.org/wiki/Apache_Software_Foundation) graph
    traversal language for OLTP and OLAP graph systems.

-   [SPARQL](https://en.wikipedia.org/wiki/SPARQL) is a query
    language
    for [RDF](https://en.wikipedia.org/wiki/Resource_Description_Framework) [graphs](https://en.wikipedia.org/wiki/Graph_(discrete_mathematics)).

Some of the languages are more pattern based and declarative, some are
more imperative – they all describe the logical way of traversing the
data.

Cypher
------

Let's consider Cypher - a declarative, SQL-inspired language for
describing patterns in graphs visually using an ascii-art syntax.

It allows us to state what we want to select, insert, update or delete
from our graph data without requiring us to describe exactly how to do
it.

![alt text](https://s3.amazonaws.com/dev.assets.neo4j.com/wp-content/uploads/cypher_pattern_simple.png)


From logical to physical
------------------------

Once a logical query is given we need to translate it to the physical layer
of the data storage which is Opensearch.

Opensearch has a query DSL which is focused on search and aggregations –
not on traversing, we need an additional translation phase that will
take into account the schematic structure of the graph (and the
underlying indices).

Logical to physical query translation is a process that involves few
steps:

-   validating the query against the schema

-   translating the labels into real schema entities (indices)

-   creating the physical Opensearch query

This is the process in a high-level review, in practice - there will be
more stages that optimize the logical query; in some cases it is
possible to create multiple physical plans (execution plans) and rank
them according to some efficiency (cost) strategy such as count of
elements needed to fetch...


Conclusion
---------------
We started with discussing the purpose of graphs DB in today's business use cases and reviewed different models for representing a graph. Understanding the fundamental logical building blocks that a potential graph DB should consist and discussed an existing NoSql candidate to fulfill the storage layer requirements.

Once we selected Opensearch as the storage layer we took the LDBC Social Network Benchmark graph model and simplified it to be optimized in that specific storage. We discussed the actual storage schema with the redundant properties and reviewed cypher language to query the storage in an sql-like graph pattern language.

We continued to see the actual transformation of the cypher query into a physical execution query that will run by Opensearch.

In the last section we took a simple graph query and drilled down into the details of the execution strategies and the bulking mechanism.

Start Using
---------------
 - See [Version Info](https://github.com/YANG-DB/yang-db/wiki/Version-Features-Summary)

Please review the following tutorial pages:
---------------
Start here (setup to queries, with Docker):

 - https://github.com/YANG-DB/yang-db/blob/main/docs/tutorial/sample/dragons/README.md

Schema creation tutorial:

 - https://github.com/YANG-DB/yang-db/blob/main/docs/tutorial/sample/dragons/create-ontology.md

Data Loading tutorial:

 - https://github.com/YANG-DB/yang-db/blob/main/docs/tutorial/sample/dragons/load-data.md

Query the Graph tutorial:

 - https://github.com/YANG-DB/yang-db/blob/main/docs/tutorial/sample/dragons/query-the-data.md

Projection materialization & count tutorial:

 - https://github.com/YANG-DB/yang-db/blob/main/docs/tutorial/sample/dragons/projection-and-count.md
