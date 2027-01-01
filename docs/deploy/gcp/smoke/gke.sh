#!/usr/bin/env bash
# The GCP smoke test: YANG-DB next to a self-managed OpenSearch on a throw-away GKE cluster. Runbook: README.md.
#
#   GCP_PROJECT=<project id> ./gke.sh run      preflight, up, deploy, checks and always down
#   gke.sh preflight   read only: the project, its quota, the tools (needs the Compute Engine API on)
#   gke.sh up          create the cluster (this costs credit until `down`)
#   gke.sh deploy      OpenSearch, the engine and the client pod
#   gke.sh checks      run the checks in the client pod; results.json, checks.log and the pods' state (pods.txt, events.txt,
#                      engine-previous.log) land in OUT. With AGG_BENCH=1 (set it for
#                      deploy too) the aggregation benchmark follows when they passed; its log is agg.log
#   gke.sh down        delete the cluster and its disks, then list what is left; DELAY_MINUTES=n (0 to 270) does it n minutes later
#
# GCP_PROJECT is always required and passed to every gcloud call: gcloud's own default project is never used. The kubeconfig
# is a file of this script, so your own is not touched. With KUBE_CONTEXT set (the CI rehearsal on kind), deploy and checks
# run on that context and no gcloud call is made.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../../../.." && pwd)"

ZONE="${ZONE:-us-central1-a}"
CLUSTER="${CLUSTER:-yangdb-smoke}"
NAMESPACE=yangdb-smoke
MACHINE_TYPE="${MACHINE_TYPE:-n2-standard-2}"   # 2 vCPU, 8 GB; three of them: OpenSearch, the engine, the client
NODES=3
BOOT_GB=30
VOLUME_GB="${VOLUME_GB:-50}"
OS_VERSION="${OS_VERSION:-3.10.1}"
OS_HEAP="${OS_HEAP:-2g}"
# AGG_BENCH=1: the aggregation benchmark (agg_bench.py of the AWS smoke, through run_agg.py) after checks that passed. It needs an
# engine with the Cypher aggregates (0.22.0 or later): on an older one the aggregate cases are recorded as skipped.
AGG_BENCH="${AGG_BENCH:-0}"
case "$AGG_BENCH" in
    0) ENGINE_IMAGE="${ENGINE_IMAGE:-ghcr.io/yang-db/yang.db:0.20.0}" ;;
    1) ENGINE_IMAGE="${ENGINE_IMAGE:-ghcr.io/yang-db/yang.db:0.22.0}" ;;
    *) echo "AGG_BENCH must be 0 or 1" >&2; exit 2 ;;
esac
ENGINE_HEAP="${ENGINE_HEAP:-2g}"
# The engine pod's memory limit (its request is 3Gi; the limit itself when that is smaller or the heap is above 2g). The default holds the default heap. The AWS
# aggregation run used an 8g heap: for it set ENGINE_HEAP=8g ENGINE_MEM=11Gi on nodes with room (MACHINE_TYPE=n2-standard-4).
ENGINE_MEM="${ENGINE_MEM:-4Gi}"
# mem_mb 2g: a JVM or Kubernetes memory size (k, m, g, t, also Ki Mi Gi Ti, a whole number) in MiB, rounded down; fails for anything else.
mem_mb() {
    local n="${1%%[!0-9]*}" u="${1#"${1%%[!0-9]*}"}"
    [ -n "$n" ] || return 1
    case "$u" in
        k | K | Ki | ki) echo $((n / 1024)) ;; m | M | Mi | mi) echo "$n" ;; g | G | Gi | gi) echo $((n * 1024)) ;;
        t | T | Ti | ti) echo $((n * 1048576)) ;; *) return 1 ;;
    esac
}
# The heap is only part of what the JVM uses (metaspace, threads, buffers): it must stay within 75% of the pod's limit, or the
# kernel kills the pod ("OOMKilled") when the heap fills. Checked before anything is created.
# JVM sizes (heap) are k, m or g; Kubernetes quantities (limit) are Mi or Gi: the two are not interchangeable (2Gi breaks -Xmx, 4g is no quantity)
[[ "$ENGINE_HEAP" =~ ^[1-9][0-9]*[kKmMgG]$ ]] || { echo "ENGINE_HEAP must be a JVM size like 2g or 512m" >&2; exit 2; }
[[ "$ENGINE_MEM" =~ ^[1-9][0-9]*(Mi|Gi)$ ]] || { echo "ENGINE_MEM must be a Kubernetes size like 4Gi or 11Gi (Mi or Gi)" >&2; exit 2; }
heap_mb="$(mem_mb "$ENGINE_HEAP")" || { echo "ENGINE_HEAP must be a size like 2g or 512m" >&2; exit 2; }
mem_mb_limit="$(mem_mb "$ENGINE_MEM")" || { echo "ENGINE_MEM must be a size like 4Gi or 11Gi" >&2; exit 2; }
if [ $((heap_mb * 4)) -gt $((mem_mb_limit * 3)) ]; then
    echo "ENGINE_HEAP=$ENGINE_HEAP does not fit the engine pod's limit ENGINE_MEM=$ENGINE_MEM: the heap may be at most 75% of it (the JVM needs the rest)." >&2
    echo "Raise ENGINE_MEM to at least $(( (heap_mb * 4 + 2) / 3 ))Mi (and use a MACHINE_TYPE with room), or lower ENGINE_HEAP." >&2
    exit 2
fi
# a heap above the default needs its memory reserved (the JVM takes the whole heap at start): the request is the limit, so a node that is too small leaves the pod Pending
if [ "$heap_mb" -gt 2048 ] || [ "$mem_mb_limit" -lt 3072 ]; then ENGINE_MEM_REQUEST="$ENGINE_MEM"; else ENGINE_MEM_REQUEST=3Gi; fi
BULK_ROWS="${BULK_ROWS:-1000000}"
PROJECTION_SIZES="${PROJECTION_SIZES:-1000,100000}"
OUT="${OUT:-$PWD/gcp-smoke-results}"
KUBE_CONTEXT="${KUBE_CONTEXT:-}"
DELAY_MINUTES="${DELAY_MINUTES:-0}"   # only `down` honours it; `run` always deletes when it ends

# Up to 2,000,000 rows the image's own traversal budgets hold (the 1M run passed under them); above that, up to 100,000,000, the
# budgets are raised as smoke.sh budget_overrides does on AWS (same formulas, see budget_overrides below).
MAX_BULK_ROWS=100000000
case "$BULK_ROWS" in
    '' | *[!0-9]* | 0*) echo "BULK_ROWS must be a whole number from 1 to $MAX_BULK_ROWS" >&2; exit 2 ;;
esac
{ [ "${#BULK_ROWS}" -le 9 ] && [ "$BULK_ROWS" -le "$MAX_BULK_ROWS" ]; } || { echo "BULK_ROWS is at most $MAX_BULK_ROWS here" >&2; exit 2; }
# The rows the aggregation benchmark adds on top of the load (default: as many again); 0 when it is off.
if [ "$AGG_BENCH" = 1 ]; then
    AGG_ROWS="${AGG_ROWS:-$BULK_ROWS}"
    case "$AGG_ROWS" in *[!0-9]* | 0*) echo "AGG_ROWS must be a whole number from 1 to $MAX_BULK_ROWS" >&2; exit 2 ;; esac
    { [ "${#AGG_ROWS}" -le 9 ] && [ "$AGG_ROWS" -le "$MAX_BULK_ROWS" ]; } || { echo "AGG_ROWS is at most $MAX_BULK_ROWS here" >&2; exit 2; }
else AGG_ROWS=0; fi
# The checks of a bigger load take longer: more time to wait unless CHECK_MINUTES is set (an upper bound, not a measured time).
# Above 10,000,000 rows: the 10M run took 437 s to load and the full-row count took about 485 s a pass, two passes (measured). Scaled
# linearly to 100M that is about 73 min of load plus 162 min of counting (ESTIMATES, linear scaling), 235 min with the other
# checks not yet counted, so 360 min leaves about 50% on top for them and for a slower rate.
if [ "$BULK_ROWS" -gt 10000000 ]; then CHECK_MINUTES="${CHECK_MINUTES:-360}"
elif [ "$BULK_ROWS" -gt 2000000 ]; then CHECK_MINUTES="${CHECK_MINUTES:-180}"
else CHECK_MINUTES="${CHECK_MINUTES:-90}"; fi
# The benchmark's own wait (when it is on), counted from its start. Guesses with room, NOT measured: the one measured load of 10,000,000 rows with
# their edges took 41 min (on AWS), and each case then runs 4 times.
if [ "$AGG_ROWS" -gt 10000000 ]; then AGG_MINUTES="${AGG_MINUTES:-720}"
elif [ "$AGG_ROWS" -gt 2000000 ]; then AGG_MINUTES="${AGG_MINUTES:-360}"
else AGG_MINUTES="${AGG_MINUTES:-120}"; fi
case "$AGG_MINUTES" in *[!0-9]* | 0*) echo "AGG_MINUTES must be a whole number of minutes, 1 or more" >&2; exit 2 ;; esac
# Above this many rows the full count of every bulk row is skipped (an info row says "not measured"): it keeps every id in memory.
READ_BACK_CAP="${READ_BACK_CAP:-10000000}"
case "$READ_BACK_CAP" in '' | *[!0-9]*) echo "READ_BACK_CAP must be a whole number of rows" >&2; exit 2 ;; esac
# Disk: the primary bytes of a row measured at 10M rows (86.1) rounded up, times 3 for the merges and the translog, must stay under
# 85% of the volume of the one OpenSearch pod (size_plan.py, the AWS smoke's; checked in preflight). Not measured at 100M rows.
BYTES_PER_ROW=87
DISK_MARGIN=3
# What one benchmark row stores: itself, and up to AGG_HOP_MAX_ROWS rows (agg_bench.py HOP_MAX_ROWS) its two edges (two documents
# each) and a saved row in each of the 4 runs of the 2 projection cases. Planned at BYTES_PER_ROW each: an edge's size is not measured.
AGG_HOP_MAX_ROWS=10000000
AGG_HOP_DOCS=13

case "$DELAY_MINUTES" in
    0 | [1-9] | [1-9][0-9] | 1[0-9][0-9] | 2[0-6][0-9] | 270) ;;
    *) echo "DELAY_MINUTES must be a whole number from 0 to 270" >&2; exit 2 ;;
esac

project() { : "${GCP_PROJECT:?set GCP_PROJECT to the project id to use (gcloud projects list)}"; }
gc() { gcloud --project "$GCP_PROJECT" --quiet "$@"; }
# The engine's traversal budgets for a bulk load, one name=value per word; nothing up to 2,000,000 rows without the aggregation
# benchmark (the image's caps stay). With it, its rows count too, and its hop cases also raise maxFrontier and maxEdgesPerNode.
# The formulas and the reasons are those of budget_overrides in docs/deploy/aws/smoke/smoke.sh: maxNodes twice the rows (never
# below the image's 5,000,000), timeoutMs 0.34 ms a row (never below 600,000; a starting value, NOT measured at this size) and
# opensearch.default_search_size twice the rows (never below the image's 10,000,000: a scan that reaches it answers 422).
budget_overrides() {
    [ "$BULK_ROWS" -gt 2000000 ] || [ "$AGG_ROWS" -gt 0 ] || return 0
    local rows=$((BULK_ROWS + AGG_ROWS)) agg=""
    local nodes=$((rows * 2)) ms=$((rows * 34 / 100)) scan=$((rows * 2))
    if [ "$AGG_ROWS" -gt 0 ] && [ "$AGG_ROWS" -le "$AGG_HOP_MAX_ROWS" ]; then
        [ "$nodes" -ge $((AGG_ROWS * 4)) ] || nodes=$((AGG_ROWS * 4))
        agg=" maxFrontier=$((AGG_ROWS > 500000 ? AGG_ROWS * 2 : 1000000)) maxEdgesPerNode=$((AGG_ROWS > 100000 ? AGG_ROWS : 100000))"
    fi
    [ "$nodes" -ge 5000000 ] || nodes=5000000
    [ "$ms" -ge 600000 ] || ms=600000
    [ "$scan" -ge 10000000 ] || scan=10000000
    echo "maxNodes=$nodes timeoutMs=$ms opensearch.default_search_size=$scan$agg"
}

# the manifest's budget lines: the config key and value, or nothing (an empty line) up to 2,000,000 rows
budget_value() { local kv; for kv in $(budget_overrides); do [ "${kv%%=*}" != "$1" ] || echo "${kv#*=}"; done; }
budget_line() { local v; v="$(budget_value "$2")"; [ -z "$v" ] || echo "$1 = $v"; }

kc() { kubectl ${KUBE_CONTEXT:+--context "$KUBE_CONTEXT"} -n "$NAMESPACE" "$@"; }

credentials() {
    [ -z "$KUBE_CONTEXT" ] || return 0
    project
    export KUBECONFIG="${TMPDIR:-/tmp}/yangdb-smoke-$GCP_PROJECT-$CLUSTER.kubeconfig"
    gc container clusters get-credentials "$CLUSTER" --zone "$ZONE"
}

# Does the planned data fit the volume? The numbers are those above; one OpenSearch pod, no replicas (yangdb-gke.yaml).
check_disk() {
    case "$VOLUME_GB" in '' | *[!0-9]* | 0*) echo "VOLUME_GB must be a whole number of GB, 1 or more" >&2; return 1 ;; esac
    local docs=$((BULK_ROWS + AGG_ROWS))
    if [ "$AGG_ROWS" -gt 0 ]; then
        [ "$AGG_ROWS" -gt "$AGG_HOP_MAX_ROWS" ] || docs=$((BULK_ROWS + AGG_ROWS * AGG_HOP_DOCS))
        echo "aggregation benchmark: $AGG_ROWS rows of its own, planned as $((docs - BULK_ROWS)) documents (edges and saved rows included)"
    fi
    echo "disk: $docs rows x $BYTES_PER_ROW bytes x $DISK_MARGIN (merge and translog room) on 1 volume of $VOLUME_GB GB:"
    python3 "$REPO/docs/deploy/aws/smoke/size_plan.py" --bytes-per-row $((BYTES_PER_ROW * DISK_MARGIN)) --replicas 0 --nodes 1 \
        --volume-gb "$VOLUME_GB" --target-gb "$(python3 -c "print($docs * $BYTES_PER_ROW * $DISK_MARGIN / 2**30)")" \
        || { echo "the data would not fit: raise VOLUME_GB or lower BULK_ROWS (or AGG_ROWS)" >&2; return 1; }
}

cmd_preflight() {
    project
    local tool dir
    for tool in gcloud kubectl gke-gcloud-auth-plugin python3; do
        command -v "$tool" >/dev/null || { echo "missing: $tool (Google Cloud Shell has all of them)" >&2; exit 1; }
    done
    check_disk
    echo "project $GCP_PROJECT, zone $ZONE, $NODES x $MACHINE_TYPE, signed in as $(gcloud config get-value account 2>/dev/null)"
    dir="$(mktemp -d)"
    gc compute regions describe "${ZONE%-*}" --format=json > "$dir/region.json"
    gc compute project-info describe --format=json > "$dir/project.json"
    python3 "$HERE/quota_check.py" "$dir/region.json" "$dir/project.json" --machine-type "$MACHINE_TYPE" --nodes "$NODES" \
        --disk-gb $((NODES * BOOT_GB + VOLUME_GB))
    rm -r "$dir"
}

cmd_up() {
    project
    check_disk   # before the first call to the cloud
    gc services enable compute.googleapis.com container.googleapis.com
    cmd_preflight
    echo "creating the cluster $CLUSTER (several minutes); it uses credit until: $0 down"
    gc container clusters create "$CLUSTER" --zone "$ZONE" --num-nodes "$NODES" --machine-type "$MACHINE_TYPE" \
        --disk-type pd-balanced --disk-size "$BOOT_GB" --enable-dataplane-v2 --labels purpose=yangdb-smoke
}

cmd_deploy() {
    credentials
    kc create namespace "$NAMESPACE" --dry-run=client -o yaml | kc apply -f -
    # a new password per cluster, sent on stdin: never in an argument, a file or the output
    if ! kc get secret opensearch-admin >/dev/null 2>&1; then
        printf 'apiVersion: v1\nkind: Secret\nmetadata: {name: opensearch-admin}\nstringData: {password: "Yd-%s-Z"}\n' \
            "$(openssl rand -hex 20)" | kc create -f -
    fi
    sed -e "s|__OS_VERSION__|$OS_VERSION|g" -e "s|__OS_HEAP__|$OS_HEAP|g" -e "s|__VOLUME_GB__|$VOLUME_GB|g" \
        -e "s|__ENGINE_IMAGE__|$ENGINE_IMAGE|g" -e "s|__ENGINE_HEAP__|$ENGINE_HEAP|g" \
        -e "s|__ENGINE_MEM__|$ENGINE_MEM|g" -e "s|__ENGINE_MEM_REQUEST__|$ENGINE_MEM_REQUEST|g" \
        -e "s|__MAX_NODES_LINE__|$(budget_line fuse.traversal.budget.maxNodes maxNodes)|g" \
        -e "s|__TIMEOUT_MS_LINE__|$(budget_line fuse.traversal.budget.timeoutMs timeoutMs)|g" \
        -e "s|__SCAN_LIMIT_LINE__|$(budget_line opensearch.default_search_size opensearch.default_search_size)|g" \
        -e "s|__MAX_FRONTIER_LINE__|$(budget_line fuse.traversal.budget.maxFrontier maxFrontier)|g" \
        -e "s|__MAX_EDGES_LINE__|$(budget_line fuse.traversal.budget.maxEdgesPerNode maxEdgesPerNode)|g" "$HERE/../yangdb-gke.yaml" | kc apply -f -
    local what
    for what in statefulset/opensearch deployment/yangdb deployment/smoke-client; do
        kc rollout status "$what" --timeout=10m || { diagnose; return 1; }
    done
    echo "pods per node (three nodes: one each):"
    kc get pods -o custom-columns=POD:.metadata.name,NODE:.spec.nodeName
}

diagnose() {
    kc get pods,pvc -o wide || true
    kc get events --sort-by=.lastTimestamp | tail -20 || true
    kc logs statefulset/opensearch --tail=40 || true
    kc logs deployment/yangdb --tail=40 || true
}

# Masks 12-digit numbers, e-mail addresses and IPv4 addresses, then cuts each line at 300 characters.
redact() { sed -E 's/[0-9]{12}/[removed]/g; s/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+/[removed]/g; s/[0-9]{1,3}(\.[0-9]{1,3}){3}/[removed]/g' | cut -c1-300; }

# redact_state: redact (above), plus the project id and the signed-in account, which a pod description may carry.
redact_state() {
    local account="" needle script="s/^/&/"
    if [ -z "$KUBE_CONTEXT" ]; then account="$(gcloud config get-value account 2>/dev/null || true)"; fi
    for needle in "${GCP_PROJECT:-}" "$account"; do
        [ -z "$needle" ] || script="$script;s|$(printf '%s' "$needle" | sed 's/[][\.*^$|+?(){}\/&]/\\&/g')|[removed]|g"
    done
    sed -E "$script" | redact
}

# capture_state: the pods' state, saved to OUT as pods.txt, events.txt and engine-previous.log, masked as the other logs are. A run can end
# with an engine that was restarted or killed (OOMKilled and the like) and the cluster is deleted next: the restart count, last state and
# exit code are gone then. Best effort: a failed call leaves what the earlier capture saved, and the run never fails because of it.
# Called when a step ends, when the benchmark reports a lost engine (the marker file of run_agg.py) and before a run deletes the cluster.
capture_state() {
    # never ask the user's own cluster: without KUBE_CONTEXT only the kubeconfig of this script (credentials) is used
    [ -n "$KUBE_CONTEXT" ] || case "${KUBECONFIG:-}" in *yangdb-smoke-*) ;; *) return 0 ;; esac
    mkdir -p "$OUT" 2>/dev/null || return 0
    local f tmp="$OUT/.state.$$" pod
    if kc --request-timeout=15s get pods -o wide > "$tmp.raw" 2>&1; then
        {
            echo "== kubectl get pods -o wide"; cat "$tmp.raw"
            echo; echo "== per pod: restart count, last state (reason, exit code) and events, from kubectl describe pod"
            for pod in $(kc --request-timeout=15s get pods -o name 2>/dev/null); do
                echo; echo "--- $pod"
                kc --request-timeout=15s describe "$pod" 2>&1 | sed -n '/^Name:/p;/^Node:/p;/^Status:/p;/Containers:/,/Conditions:/p;/^Events:/,$p'
            done
            echo; echo "== kubectl top pods"; kc --request-timeout=15s top pods 2>&1 || echo "(not available)"
        } 2>&1 | redact_state > "$tmp.pods" || true
    fi
    if kc --request-timeout=15s get events --sort-by=.lastTimestamp > "$tmp.raw" 2>&1; then redact_state < "$tmp.raw" > "$tmp.events" || true; fi
    # without a previous container (the pod never restarted) kubectl says so: that is worth keeping too
    # only a successful read replaces an earlier file; kubectl's message ("no previous container") is kept only when there is none yet
    if kc --request-timeout=15s logs deployment/yangdb --previous > "$tmp.raw" 2>&1; then redact_state < "$tmp.raw" > "$tmp.prev" || true
    elif [ ! -f "$OUT/engine-previous.log" ]; then redact_state < "$tmp.raw" > "$tmp.prev" || true; fi
    rm -f "$tmp.raw"
    # events.txt and engine-previous.log: a refused connection is no evidence; pods.txt is already gated by get pods succeeding
    for f in pods:pods.txt events:events.txt prev:engine-previous.log; do
        # keep the file only when the call produced real output (not just a refused connection to a cluster that is already gone)
        if [ -s "$tmp.${f%%:*}" ] && { [ "${f%%:*}" = pods ] || ! grep -q -E '^(The connection to the server|Unable to connect to the server)' "$tmp.${f%%:*}"; }; then
            mv "$tmp.${f%%:*}" "$OUT/${f#*:}" || rm -f "$tmp.${f%%:*}"
        else rm -f "$tmp.${f%%:*}"; fi
    done
    return 0
}

# fetch_progress POD NAME: copies NAME.log and the results file of the client pod to OUT; a copy that fails leaves the earlier one.
fetch_progress() {
    local f
    for f in "$2.log" results.json; do
        if kc exec "$1" -- cat "/work/$f" > "$OUT/$f.new" 2>/dev/null; then mv "$OUT/$f.new" "$OUT/$f"; else rm -f "$OUT/$f.new"; fi
    done
}

cmd_checks() {
    credentials
    mkdir -p "$OUT"
    rm -f "${OUT:?}"/{checks.log,agg.log,results.json,pods.txt,events.txt,engine-previous.log}{,.new}   # nothing of an earlier run is reported as this one's
    local client provider=gcp service="self-managed OpenSearch on GKE" zone="$ZONE" budget=""
    [ -z "$(budget_overrides)" ] || budget=" --engine-budget $(budget_overrides | tr ' ' ',')"
    [ -z "$KUBE_CONTEXT" ] || { provider=kind; service="rehearsal on kind"; zone=none; }
    # the engine is named in the results: it must be the one deploy started (AGG_BENCH changes the default image)
    local deployed
    deployed="$(kc get deployment yangdb -o jsonpath='{.spec.template.spec.containers[0].image}')"
    [ "$deployed" = "$ENGINE_IMAGE" ] || { echo "the cluster runs the engine $deployed, not $ENGINE_IMAGE: run deploy again with the same AGG_BENCH and ENGINE_IMAGE" >&2; return 1; }
    client="$(kc get pod -l app=smoke-client -o jsonpath='{.items[0].metadata.name}')"
    (cd "$REPO" && git ls-files -z docker/e2e docs/deploy docs/examples/fraud examples/fraud examples/flights \
            docs/tutorial/sample/dragons/csv distribution/resources/assembly/Dragons/ontology/Dragons.json \
            distribution/resources/assembly/Dragons/indexProvider/DragonsIndexProvider.conf \
            examples/dragons/ext/src/main/resources/dragons/playground/openapi.json \
        | COPYFILE_DISABLE=1 tar --no-xattrs --null -T - -cf -) | kc exec -i "$client" -- sh -c 'rm -rf /work && mkdir /work && tar -xf - -C /work'
    run_in_client "$client" checks "the checks" "$CHECK_MINUTES" \
        "python3 -u docs/deploy/gcp/smoke/run_checks.py --version $OS_VERSION --engine-image $ENGINE_IMAGE --engine-heap $ENGINE_HEAP \
--provider $provider --service '$service' --zone $zone --machine-type $MACHINE_TYPE --nodes $NODES --volume-gb $VOLUME_GB \
--scale gke --bulk-rows $BULK_ROWS --projection-sizes $PROJECTION_SIZES --read-back-cap $READ_BACK_CAP$budget"
    # checks that failed or were cut off have ended the script (set -e)
    [ "$AGG_BENCH" = 1 ] || return 0
    echo "aggregation benchmark: $AGG_ROWS rows of its own, at most $AGG_MINUTES minutes"
    run_in_client "$client" agg "the aggregation benchmark" "$AGG_MINUTES" \
        "python3 -u docs/deploy/gcp/smoke/run_agg.py --rows $AGG_ROWS --load-rows $BULK_ROWS --results-json results.json"
}

# run_in_client POD NAME WHAT MINUTES COMMAND: the command runs detached in the client pod and is polled, so a dropped connection does
# not end it. Its output goes to NAME.log; its exit code is this function's. A command still running after MINUTES is a failure.
run_in_client() {
    local client="$1" name="$2" what="$3" minutes="$4" i code="" lost=0 miss=0 seen_lost=0 unreach=0 pods
    # shellcheck disable=SC2016  # the pod's shell expands these, not this one
    kc exec "$client" -- sh -c 'cd /work && nohup sh -c "$1; echo \$? > $2.exit" > "$2.log" 2>&1 &' sh "$5" "$name"
    for i in $(seq 1 $((minutes * 4))); do
        sleep 15
        code="$(kc exec "$client" -- cat "/work/$name.exit" 2>/dev/null || true)"
        [ -z "$code" ] || break
        [ $((i % 4)) -ne 0 ] || {
            echo "$((i / 4)) min: $(kc exec "$client" -- tail -n 1 "/work/$name.log" 2>/dev/null | redact | cut -c1-150 || true)"
            fetch_progress "$client" "$name"   # a copy every minute: a pod that is lost takes its files with it
            # run_agg.py writes this file when the engine stops answering: save the pods' state now, once, while the restart is fresh
            if [ "$name" = agg ] && [ "$seen_lost" -eq 0 ] && kc exec "$client" -- test -f /work/engine-unreachable 2>/dev/null; then
                seen_lost=1; echo "the engine stopped answering: saving the pods' state"; capture_state || true
            fi
            # the 100M run's pod lost /work and the wait went on for 4 hours: two minutes without the log end the wait
            # only the pod's own "no" counts: a failed exec (API server, connection) says nothing about the files
            case "$(kc exec "$client" -- sh -c "test -f /work/$name.log && echo yes || echo no" 2>/dev/null || true)" in
                no) miss=$((miss + 1)); unreach=0 ;;
                yes) miss=0; unreach=0 ;;
                *) unreach=$((unreach + 1)) ;;
            esac
            [ "$miss" -lt 2 ] || { lost=1; break; }
            # a pod that was evicted or replaced answers nothing (its name no longer exists): after 5 minutes of that, ask by label.
            # Our pod still listed as Running and not being deleted: keep waiting. Not listed (or not running): stop with its state. A failed call: keep waiting.
            if [ "$unreach" -ge 5 ]; then
                if pods="$(kc --request-timeout=15s get pod -l app=smoke-client -o jsonpath='{range .items[*]}{.metadata.name} {.status.phase}{.metadata.deletionTimestamp}{"\n"}{end}' 2>/dev/null)"; then
                    case "$(printf '%s\n' "$pods" | grep -x -F "$client Running" || true)" in
                        "") lost=2; break ;;
                        *) unreach=0 ;;
                    esac
                fi
            fi
        }
    done
    fetch_progress "$client" "$name"
    kc logs deployment/yangdb > "$OUT/engine.log" 2>&1 || true
    capture_state || true   # whatever the end: success, failure or a wait that ran out; before the caller deletes the cluster
    if [ -z "$code" ]; then
        # cut off: what the step wrote so far, before the caller deletes the cluster
        if [ "$lost" -eq 2 ]; then
            echo "the client pod $client is gone or not running: its state by label (phase, reason, events):" >&2
            { kc --request-timeout=15s get pod -l app=smoke-client -o wide 2>&1
              kc --request-timeout=15s describe pod -l app=smoke-client 2>&1 | sed -n '/^Name:/p;/^Status:/p;/^Reason:/p;/Containers:/,/Conditions:/p;/^Events:/,$p'
            } | redact_state >&2 || true
        fi
        if [ "$lost" -eq 1 ]; then
            echo "the client pod lost /work (restarts and last state: $(kc get pod "$client" -o jsonpath='{.status.containerStatuses[0].restartCount} {.status.containerStatuses[0].lastState.terminated.reason}' 2>/dev/null || true))" >&2
        fi
        echo "last lines of $name.log (saved in $OUT):"
        tail -n 40 "$OUT/$name.log" 2>/dev/null | redact || true
        [ -f "$OUT/results.json" ] && echo "partial results: $OUT/results.json"
        if [ "$lost" -eq 2 ]; then echo "$what stopped: the client pod is gone or not running (see above)" >&2
        elif [ "$lost" -eq 1 ]; then echo "$what stopped: the client pod lost its files (see above)" >&2; else echo "$what did not finish in $minutes minutes" >&2; fi
        return 1
    fi
    cat "$OUT/$name.log"
    echo "results: $OUT"
    return "$code"
}

# With DELAY_MINUTES above 0 the deletion is handed to a detached process that sleeps first: nothing is deleted now. It
# survives closing the browser tab, but Cloud Shell may stop the machine (README.md, "Delete later"): then nothing is deleted.
down_later() {
    local log="${TMPDIR:-/tmp}/yangdb-smoke-down-$CLUSTER.log"
    # shellcheck disable=SC2016  # the single quotes are intended: the new shell expands $1..$5
    # the project and the names pass as arguments of the new shell; it deletes with DELAY_MINUTES=0
    nohup bash -c 'sleep "$(($1 * 60))"; DELAY_MINUTES=0 GCP_PROJECT="$2" ZONE="$3" CLUSTER="$4" bash "$5" down' \
        bash "$DELAY_MINUTES" "$GCP_PROJECT" "$ZONE" "$CLUSTER" "$HERE/gke.sh" > "$log" 2>&1 < /dev/null &
    echo "pid $!: the cluster $CLUSTER is deleted in $DELAY_MINUTES minutes if this Cloud Shell machine is still running then."
    echo "Its output: $log. To cancel: kill $!. Check later with: $0 down (safe to repeat)."
}

cmd_down() {
    project
    if [ "$DELAY_MINUTES" -gt 0 ]; then down_later; return 0; fi
    local label left
    label="$(gc container clusters list --filter="name=$CLUSTER AND location=$ZONE" --format='value(resourceLabels.purpose)')"
    if [ -n "$label" ] || gc container clusters describe "$CLUSTER" --zone "$ZONE" >/dev/null 2>&1; then
        [ "$label" = yangdb-smoke ] || { echo "$CLUSTER is not labelled purpose=yangdb-smoke: not deleting it" >&2; exit 1; }
        # the namespace first: deleting its volume claim deletes the data disk, which deleting the cluster would leave behind
        if (credentials && kc delete namespace "$NAMESPACE" --ignore-not-found --timeout=5m); then :; else
            echo "the namespace was not deleted; its disk may be left (listed below)" >&2
        fi
        gc container clusters delete "$CLUSTER" --zone "$ZONE"
    else
        echo "no cluster $CLUSTER in $ZONE"
    fi
    left="$(gc compute disks list --filter="labels.goog-k8s-cluster-name=$CLUSTER" --format='value(name,zone.basename(),sizeGb)')"
    if [ -n "$left" ]; then
        echo "disks of this cluster still there (delete them in the console or with gcloud compute disks delete):" >&2
        echo "$left" >&2
        exit 1
    fi
    echo "nothing of the smoke test is left in $GCP_PROJECT"
}

cmd_run() {
    project
    if [ -n "$(gc container clusters list --filter="name=$CLUSTER AND location=$ZONE" --format='value(name)' 2>/dev/null)" ]; then
        echo "the cluster $CLUSTER already exists: use deploy and checks, or down first" >&2; exit 1
    fi
    # through bash: the cleanup must not depend on this file's executable bit
    # the pods' state is saved first (best effort, a few seconds): a deploy that failed or an interrupt has no other record of it
    trap 'code=$?; trap - EXIT; trap "" INT TERM HUP; capture_state || true; trap "exit 130" INT TERM HUP; DELAY_MINUTES=0 bash "$HERE/gke.sh" down || code=1; exit $code' EXIT
    trap 'exit 130' INT TERM HUP
    [ "$DELAY_MINUTES" -eq 0 ] || echo "DELAY_MINUTES does not apply to run: it deletes the cluster as soon as it ends" >&2
    rm -f "${OUT:?}"/{pods.txt,events.txt,engine-previous.log}   # nothing of an earlier run is reported as this one's
    cmd_up
    cmd_deploy
    cmd_checks
}

case "${1:-}" in
    preflight | up | deploy | checks | down | run) "cmd_$1" ;;
    *) sed -n '2,15p' "$0" | sed 's/^# \{0,1\}//'; exit 2 ;;
esac
