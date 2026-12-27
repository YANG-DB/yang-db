# Kubernetes deployment architecture

How YANG-DB runs on Google Kubernetes Engine (GKE) in the [smoke test](smoke/README.md). This is the setup of
[yangdb-gke.yaml](yangdb-gke.yaml): a test setup, not a production one (see [what to change](README.md#this-is-a-test-setup)).

![The client pod calls the engine, the engine calls OpenSearch with a password, and only OpenSearch has a disk](architecture.svg)

## The pieces

| Kubernetes object | Name | What it does |
|---|---|---|
| StatefulSet | `opensearch` | One OpenSearch node with a 50 GB volume. An init container raises the node's `vm.max_map_count` first, which needs a privileged container |
| Deployment | `yangdb` | One engine pod. It keeps nothing on disk: graph data, saved results and cursors are in OpenSearch, so the pod can be replaced |
| Deployment | `smoke-client` | Runs the checks inside the cluster, so your own connection is not part of the measured times |
| Service (ClusterIP) | `opensearch`, `yangdb` | Fixed names and ports, 9200 and 8888, inside the cluster only |
| Secret | `opensearch-admin` | The OpenSearch password, new for each cluster |
| ConfigMap | `yangdb-extra-config` | OpenSearch's address and the sign-in settings, added to the engine's `application.conf` |
| ServiceAccount, Role | `smoke-client` | Lets the client list and delete pods in this namespace, for the restart check |
| NetworkPolicy | two | OpenSearch accepts the engine and the client; the engine accepts the client only |

## A query, step by step

1. The client sends a Cypher query to `yangdb:8888`.
2. The engine plans it and sends OpenSearch ordinary searches, signed in with the password.
3. OpenSearch answers from its disk; the engine joins the results into graph rows and returns them.
4. The client compares the answer with the test data, or with a count it asks OpenSearch for directly.

## Placement

The three pods **prefer** three different nodes, so that they don't compete for CPU. It is a preference, not a rule: on a
one-node cluster, such as the CI rehearsal, all three share the node. All nodes are in one zone, so losing the zone, or the
one OpenSearch pod, stops the service.

## What can be reached from where

- **No pod is reachable from outside:** there is no Ingress, load balancer or node port.
- **The GKE control plane has a public address.** Google sign-in and project rights protect it. `gke.sh` works through it.
- **Outgoing connections are not limited:** the nodes pull the container images from the internet.
- **Inside the cluster the traffic is plain HTTP.**

## Towards production

Not built or measured here. The parts that would change: three or more OpenSearch nodes across zones with replicas, HTTPS on
OpenSearch, a user of its own for the engine, sign-in on the engine's API, and several engine pods behind an internal load
balancer. The [AWS guide](../aws.md) describes several engine tasks; its settings are the engine's own and apply here too.
