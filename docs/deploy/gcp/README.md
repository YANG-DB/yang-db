# YANG-DB on Google Cloud

**Status: run once on Google Cloud, as a test setup** (2026-12-27, 1,000,000 rows): all 78 checks passed. The numbers are in
the [Google Cloud benchmark](../../benchmarks/gcp/README.md). A production setup on Google Cloud has not been tried.

Google Cloud has no OpenSearch service of its own. OpenSearch there is either self-managed (Kubernetes or VMs) or run by
a partner such as Aiven. This guide covers self-managed OpenSearch on Google Kubernetes Engine (GKE), with YANG-DB next
to it. Nothing is installed in OpenSearch: the engine sends it ordinary searches over HTTP.

![The client pod calls the engine, the engine calls OpenSearch with a password, and only OpenSearch has a disk](architecture.svg)

| File | What it is |
|---|---|
| [architecture.md](architecture.md) | The Kubernetes deployment: every object, the path of a query, what is reachable |
| [yangdb-gke.yaml](yangdb-gke.yaml) | The manifest: OpenSearch, the engine, the client pod, the network policies |
| [smoke/README.md](smoke/README.md) | Runbook of the smoke test: create a cluster, run the checks, delete everything |
| [Benchmark](../../benchmarks/gcp/README.md) | The recorded runs and their numbers, also as a [report page](https://yang-db.github.io/yang-db/benchmarks/gcp.html) |

## This is a test setup

Before using it for real data, change at least these:

| In the test setup | For real use |
|---|---|
| One OpenSearch node, no replicas | Three or more nodes with replicas, for example with the [OpenSearch Kubernetes operator](https://github.com/opensearch-project/opensearch-k8s-operator) |
| Plain HTTP between the pods, so the password crosses the pod network readable | HTTPS on OpenSearch, `https://` in `opensearch.hosts`; for a private CA see [Credentials towards OpenSearch](../aws.md#credentials-towards-opensearch-f1b) |
| The engine signs in as OpenSearch's `admin` | A user of its own with the rights of [fgac-role.json](../aws/fgac-role.json), which is a role of the OpenSearch security plugin and not specific to AWS |
| The engine's API has no sign-in; a network policy admits the client pod only | `fuse.auth.enabled = true`, and an internal load balancer with TLS |

## Existing OpenSearch on Google Cloud

The engine needs three settings, whoever runs OpenSearch:

```hocon
opensearch.hosts = [ "https://your-opensearch-host:9200" ]
opensearch.auth.type = basic
opensearch.auth.username = "yangdb"
opensearch.auth.password = ${?OPENSEARCH_PASSWORD}
```

Mapping your indices works as in the [AWS guide, step 2](../aws.md#step-2-describe-your-data). Aiven for OpenSearch has not
been tried.
