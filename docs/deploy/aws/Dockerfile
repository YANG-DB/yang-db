# An engine image for one Amazon OpenSearch Service domain: the released image, pointed at the SigV4 signing
# sidecar, with your ontology and index mapping baked in. See docs/deploy/aws.md.
#
#   docker build -f docs/deploy/aws/Dockerfile -t <account>.dkr.ecr.<region>.amazonaws.com/yangdb:<tag> <context>
#
# <context> holds ontology/<Name>.json and indexProvider/<Name>IndexProvider.conf (the index mapping, JSON content).
# BASE: a released image (0.12.0 has the Event / Derived / Field mappings), or one built from main
# (docker/buildDocker.sh) for features not released yet.
ARG BASE=ghcr.io/yang-db/yang.db:0.12.0
FROM ${BASE}

# The engine reads only its config file, not environment variables. Point it at the sidecar on localhost:8080, which
# signs each request and forwards it to the domain over HTTPS. A host with an explicit port ignores opensearch.port.
RUN sed -i 's|^opensearch.hosts = .*|opensearch.hosts = [ "http://localhost:8080" ]|' /opt/engine/config/application.conf \
 && grep -q '^opensearch.hosts = \[ "http://localhost:8080" \]' /opt/engine/config/application.conf

# Loaded at start-up: every *.json in ontology/ and every *.conf in indexProvider/. Ontologies and mappings sent to
# the catalog API are kept on the task's own disk only: a replaced task loses them and a second task never has them;
# baking them in keeps tasks stateless.
COPY ontology/ /opt/engine/ontology/
COPY indexProvider/ /opt/engine/indexProvider/

# Heap: about three quarters of the task's memory (the template's default task has 4 GB).
CMD ["/opt/engine/start-fuse-service.sh", "--heapSize", "3g"]
