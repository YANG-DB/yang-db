# YANG-DB on Google Cloud

**Status: built, not yet run on Google Cloud.** The setup below is rehearsed in CI on a kind cluster (Kubernetes in
Docker). No Google Cloud number exists until a run is recorded here, so treat Google Cloud as planned, not supported.

Google Cloud has no OpenSearch service of its own. OpenSearch there is either self-managed (Kubernetes or VMs) or run by
a partner such as Aiven. This guide covers self-managed OpenSearch on Google Kubernetes Engine (GKE), with YANG-DB next
to it. Nothing is installed in OpenSearch: the engine sends it ordinary searches over HTTP.

```
 GKE cluster, namespace yangdb-smoke (nothing is reachable from outside)
 ┌───────────────────────────────────────────────────────────────────────┐
 │  client pod ──► yangdb :8888 ──(user and password)──► opensearch :9200 │
 │  runs the checks      the engine                      balanced disk    │
 └───────────────────────────────────────────────────────────────────────┘
```

| File | What it is |
|---|---|
| [yangdb-gke.yaml](gcp/yangdb-gke.yaml) | The manifest: OpenSearch, the engine, the client pod, the network policies |
| [smoke/README.md](gcp/smoke/README.md) | Runbook of the smoke test: create a cluster, run the checks, delete everything |

## This is a test setup

Before using it for real data, change at least these:

| In the test setup | For real use |
|---|---|
| One OpenSearch node, no replicas | Three or more nodes with replicas, for example with the [OpenSearch Kubernetes operator](https://github.com/opensearch-project/opensearch-k8s-operator) |
| Plain HTTP between the pods, so the password crosses the pod network readable | HTTPS on OpenSearch, `https://` in `opensearch.hosts`; for a private CA see [Credentials towards OpenSearch](aws.md#credentials-towards-opensearch-f1b) |
| The engine signs in as OpenSearch's `admin` | A user of its own with the rights of [fgac-role.json](aws/fgac-role.json), which is a role of the OpenSearch security plugin and not specific to AWS |
| The engine's API has no sign-in; a network policy admits the client pod only | `fuse.auth.enabled = true`, and an internal load balancer with TLS |

## Existing OpenSearch on Google Cloud

The engine needs three settings, whoever runs OpenSearch:

```hocon
opensearch.hosts = [ "https://your-opensearch-host:9200" ]
opensearch.auth.type = basic
opensearch.auth.username = "yangdb"
opensearch.auth.password = ${?OPENSEARCH_PASSWORD}
```

Mapping your indices works as in the [AWS guide, step 2](aws.md#step-2-describe-your-data). Aiven for OpenSearch has not
been tried.
