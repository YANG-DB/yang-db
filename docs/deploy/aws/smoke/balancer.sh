#!/usr/bin/env bash
# The stand-in for the AWS load balancer when the smoke test runs several engine containers on one runner
# (workflow input engine_tasks 2 or 3, and the CI rehearsal of it). No AWS here: docker and curl only.
#
#   balancer.sh conf ENGINE...          print the nginx config for these engine containers (port 8888 each)
#   balancer.sh up NETWORK ENGINE...    start nginx (container yangdb-smoke-lb) on NETWORK, published on port 8880, and
#                                       wait until GET /fuse/health answers through it
#   balancer.sh down                    remove the balancer container
#
# least_conn sends each request to the engine with the fewest open connections from nginx, the closest local match to
# the AWS load balancer's "least outstanding requests" algorithm (an approximation, not the same code). Deliberately
# no stickiness: the smoke test wants to see what a next page asked on another engine answers. No retry on another
# engine (proxy_next_upstream off) and no passive health marking (max_fails=0), so every failure is seen as it happens.
set -euo pipefail

NAME="${BALANCER_NAME:-yangdb-smoke-lb}"
PORT="${BALANCER_PORT:-8880}"
IMAGE="${BALANCER_IMAGE:-nginx:1.27-alpine}"

run() { echo "+ $*"; "$@"; }

conf() {
    [ "$#" -ge 1 ] || { echo "conf needs at least one engine container" >&2; exit 2; }
    echo "upstream yangdb_engines {"
    echo "    least_conn;"
    local e
    for e in "$@"; do
        echo "    server ${e}:8888 max_fails=0;"
    done
    echo "    keepalive 32;"
    echo "}"
    cat <<'EOF'
server {
    listen 80;
    # the bulk load is one request of up to tens of MB, and the projection test at scale waits minutes for an answer
    client_max_body_size 0;
    proxy_request_buffering off;
    location / {
        proxy_pass http://yangdb_engines;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_set_header Host $host;
        proxy_next_upstream off;
        # which engine answered (an address): the smoke checks count requests per engine from it, never store it
        add_header X-Upstream-Addr $upstream_addr always;
        proxy_connect_timeout 10s;
        proxy_read_timeout 3600s;
        proxy_send_timeout 3600s;
    }
}
EOF
}

up() {
    local network="${1:?up needs a docker network and the engine containers}"
    shift
    [ "$#" -ge 2 ] || { echo "up needs at least two engine containers (one engine needs no balancer)" >&2; exit 2; }
    local file
    file="$(mktemp)"
    conf "$@" > "$file"
    chmod 644 "$file"
    echo "balancer config:"; cat "$file"
    run docker rm -f "$NAME" >/dev/null 2>&1 || true
    run docker run -d --name "$NAME" --network "$network" -p "${PORT}:80" \
        -v "$file:/etc/nginx/conf.d/default.conf:ro" "$IMAGE"
    local i
    for i in $(seq 1 30); do
        if curl -sf -o /dev/null "http://localhost:${PORT}/fuse/health"; then
            echo "balancer is up after about $((i * 2)) seconds, in front of: $*"
            return 0
        fi
        sleep 2
    done
    echo "the balancer did not answer /fuse/health in 60 seconds; its log:" >&2
    docker logs "$NAME" 2>&1 | tail -30 >&2
    return 1
}

case "${1:-}" in
    conf) shift; conf "$@" ;;
    up) shift; up "$@" ;;
    down) run docker rm -f "$NAME" >/dev/null 2>&1 || true ;;
    *) sed -n '2,8p' "${BASH_SOURCE[0]}"; exit 2 ;;
esac
