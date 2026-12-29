#!/usr/bin/env bash
# AWS smoke test: the steps that talk to AWS, one sub-command each. The workflow .github/workflows/aws-smoke.yml
# runs them in this order; the runbook is README.md next to this file.
#
#   smoke.sh refresh    start a second engine (port 8889) on renewable credentials (credential_process), first ones valid 15 minutes
#   smoke.sh renew      write a fresh set of engine-role credentials for that engine
#   smoke.sh create     create the domain yangdb-smoke-<version> and wait until it is active (refuses a second one)
#   smoke.sh attach     use_existing_domain only: read the endpoint of the standing domain (name yangdb-smoke-<SMOKE_EXISTING_DOMAIN>), require it to be
#                       Active and not Processing; creates nothing and never deletes (README.md, "Run against a standing domain")
#   smoke.sh domain-up   the standing domain (name yangdb-smoke-<SMOKE_EXISTING_DOMAIN>): refuse if it exists, create it, wait until Active (workflow aws-domain-up.yml)
#   smoke.sh domain-template  as the master user, delete the stale index template yangdb-standing-no-replicas from the standing domain (it hid the engine's mappings)
#   smoke.sh domain-down  delete ONLY the standing domain, only with DOMAIN_DOWN_CONFIRM=delete, wait until it is gone (aws-domain-down.yml)
#   smoke.sh image-args print --engine-image <tag> when SMOKE_ENGINE_IMAGE is set, --engine-heap <size> when SMOKE_ENGINE_HEAP is set (nothing otherwise)
#   smoke.sh standing-args print --standing-domain for use_existing_domain (nothing otherwise)
#   smoke.sh fgac       as the domain's master user, create the FGAC role from ../fgac-role.json and map the engine role
#   smoke.sh assume     assume the engine role for an hour and write the credentials where the engine and the checks read them
#                       (SMOKE_ENGINE_CREDS_DIR/current.json); run again it renews them, and signs in as the deployer again first
#   smoke.sh engine     start the engine image against the domain with opensearch.auth.type = sigv4
#   smoke.sh scale-args print the --bulk-rows / --projection-sizes arguments of smoke_checks.py for $SMOKE_SCALE
#   smoke.sh projection-args print the --phase projection arguments of smoke_checks.py for the dedicated projection smoke
#                       (workflow aws-projection-smoke.yml; SMOKE_PROJECTION_RUN=true); validates its inputs first, no AWS call
#   smoke.sh scale-meta print the --scale / --instance-type / --volume-gb arguments (they name the run in results.json)
#   smoke.sh preflight  check SMOKE_DATA_NODES / SMOKE_ZONE_AWARE / SMOKE_DEDICATED_MASTERS against $SMOKE_SCALE; refuses an invalid
#                       combination before anything is created (create runs it first; no AWS call)
#   smoke.sh cluster-config print the --cluster-config value create passes to aws opensearch create-domain
#   smoke.sh cluster-args print the --data-nodes / --zone-aware / --dedicated-masters arguments of smoke_checks.py (nothing for
#                       the usual one-node domain)
#   smoke.sh task-args  print the --balancer / --tasks arguments of smoke_checks.py for $SMOKE_ENGINE_TASKS (nothing for 1)
#   smoke.sh task-names print the engine containers' names, one per task
#   smoke.sh restart-cmd print the command that restarts the engine (every task, then the balancer)
#
# Needs: aws CLI, jq, python3 with botocore (sigv4_call.py), docker (engine). Credentials of the deployer role in the
# environment (the workflow gets them from OIDC). No credential is ever an argument, and none is printed but
# as the ::add-mask:: lines that hide it in the workflow's log (stderr).
#
# Settings (environment):
#   AWS_REGION             required, e.g. us-east-2
#   OPENSEARCH_VERSION     default 2.19 (domain engine version OpenSearch_<it>)
#   DEPLOYER_ROLE_ARN      required for create and fgac: the identity that is the domain's master user; and in the workflow for
#                          assume, refresh and renew, which sign in as it again
#   SMOKE_ENGINE_CREDS_DIR default /tmp/smoke-engine-creds: the engine role's credentials for the engine and the checks (assume)
#   SMOKE_CREDS_DIR        default /tmp/smoke-creds: the 15-minute ones of the second engine (refresh, renew)
#   ENGINE_ROLE_NAME       default yangdb-smoke-engine
#   ENGINE_IMAGE           default yangdb/yang.db:Dragons (built by the workflow)
#   SMOKE_ENGINE_IMAGE     optional, workflow input engine_image: a published image, exactly ghcr.io/yang-db/yang.db:<X.Y.Z> (release tag, no
#                          leading v, never latest); it becomes ENGINE_IMAGE and the workflow does not build. Checked by preflight. Unset = build
#   SMOKE_USE_EXISTING_DOMAIN  false (default) or true: run against a standing domain made by hand instead of creating one. The
#                          domain is then never created and never deleted by this script (SMOKE_DOMAIN_CREATED stays unset)
#   SMOKE_EXISTING_DOMAIN  with use_existing_domain: the SUFFIX of the domain name (a masked secret in the workflow; the domain is yangdb-smoke-<it>), not the endpoint
#   DOMAIN_INSTANCE_TYPE   domain-up only, default r8g.large.search; DOMAIN_VOLUME_GB default 100 (gp3 GiB per node); the node count, zone awareness and
#                          dedicated masters are SMOKE_DATA_NODES / SMOKE_ZONE_AWARE / SMOKE_DEDICATED_MASTERS (domain-up needs no scale)
#   DOMAIN_DOWN_CONFIRM    domain-down only: must be exactly "delete", checked before any aws call
#   SMOKE_SCALE            off (default), medium or large: the domain size and the load size (see the constants below). With
#                          use_existing_domain medium and large mean the load size only: nothing is created or resized, the instance
#                          type and volume come from the domain
#   SMOKE_BULK_ROWS        medium and large only: rows of the bulk load, default the scale's BULK_ROWS
#   SMOKE_PROJECTION_RUN   true only in the dedicated projection smoke (aws-projection-smoke.yml): the standing domain only (preflight refuses
#                          anything else, so it never creates or deletes a domain), load size SMOKE_PROJECTION_ROWS (default 1000000, at
#                          least 100000), projection sizes SMOKE_PROJECTION_SIZES (comma-separated positive whole numbers, at most 10, each at most the
#                          rows; default 100000 and the rows; checked by preflight before any AWS call). Results are named projection
#   SMOKE_LOAD_STREAMS     1 (default) to 8: load requests in flight at once (smoke_checks.py --load-streams). 1 sends them one at a time, as always
#   SMOKE_INDEX_SHARDS     empty (default: the image's own, 1) or 1 to 24: primary shards of every entity and relation index the engine creates
#                          (opensearch.index.shards in the engine's config, set before the engine creates the indices; it cannot change later)
#   SMOKE_LOAD_SWEEP       false (default) or true, with SMOKE_PROJECTION_RUN: load SMOKE_PROJECTION_ROWS rows at 1, 2, 4 and 8 streams in turn
#                          (4 loads in all) instead of the load and the projections (smoke_checks.py --load-sweep)
#   SMOKE_INSTANCE_PROFILE true only on the EC2 instance of the engine-on-EC2 smoke (set by ec2.sh, never by the workflow): `engine` takes the
#                          endpoint from SMOKE_ENDPOINT (no AWS call) and the engine signs with the instance profile, which AWS renews
#   SMOKE_ENGINE_HEAP      optional, workflow input engine_heap, e.g. 2g or 1536m: passed to the engine as --heapSize. Unset = the image's default (1g). The runner has
#                          limited RAM: raise it only for a run that needs it
#   SMOKE_ENGINE_TASKS     1 (default, one engine as always), 2 or 3: that many engine containers on this runner behind
#                          balancer.sh (nginx least_conn). They share the runner's CPU: balancing, not scale-out
#   SMOKE_DATA_NODES       1 (default), 2 or 3 data nodes of the domain (2 and 3 need scale medium or large)
#   SMOKE_ZONE_AWARE       false (default) or true: spread the data nodes over 2 availability zones (3 with 3 nodes); needs 2 or 3 nodes
#   SMOKE_DEDICATED_MASTERS false (default) or true: three dedicated master nodes of MASTER_TYPE (needs scale medium or large)
# the scale constants are read through _scale_var (indirect expansion), which shellcheck cannot follow
# shellcheck disable=SC2034
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REGION="${AWS_REGION:?set AWS_REGION, e.g. us-east-2}"
# shellcheck source=/dev/null
. "$HERE/standing.sh"
# shellcheck source=/dev/null
. "$HERE/deployer.sh"
VERSION="${OPENSEARCH_VERSION:-2.19}"
PREFIX="yangdb-smoke-"
if ! [[ "$VERSION" =~ ^[0-9]+\.[0-9]+$ ]]; then
    echo "OPENSEARCH_VERSION must look like 2.19, not '$VERSION'" >&2
    exit 2
fi
# The standing-domain commands (domain-up, domain-template, domain-down) always work on the domain named by SMOKE_EXISTING_DOMAIN
case "${1:-}" in domain-up|domain-template|domain-down) SMOKE_USE_EXISTING_DOMAIN=true ;; esac
USE_EXISTING="${SMOKE_USE_EXISTING_DOMAIN:-false}"
if [ "$USE_EXISTING" = true ]; then
    # the standing domain: its name is yangdb-smoke-<the secret's value>. Never created or deleted by attach or by a smoke run
    STANDING_SUFFIX="${SMOKE_EXISTING_DOMAIN:-}"
    DOMAIN="${STANDING_SUFFIX:+${PREFIX}${STANDING_SUFFIX}}"
else
    DOMAIN="${PREFIX}${VERSION//./-}"
fi
ENGINE_ROLE_NAME="${ENGINE_ROLE_NAME:-yangdb-smoke-engine}"
INSTANCE_PROFILE="${SMOKE_INSTANCE_PROFILE:-false}"
PUBLISHED_IMAGE="${SMOKE_ENGINE_IMAGE:-}"   # empty = the workflow builds the image
ENGINE_IMAGE="${PUBLISHED_IMAGE:-${ENGINE_IMAGE:-yangdb/yang.db:Dragons}}"
CREATE_TIMEOUT_SECONDS=2700   # 45 minutes
ENGINE_CREDS_DIR="${SMOKE_ENGINE_CREDS_DIR:-/tmp/smoke-engine-creds}"   # the engine's and the checks' (assume)
RENEW_CREDS_DIR="${SMOKE_CREDS_DIR:-/tmp/smoke-creds}"                  # the second engine's (refresh, renew)

# Scale: one place for every number that differs between the default run and the bigger ones. One block per scale; a new
# scale (huge) is one more block here, its name in SCALES and its entry in benchmarks/report/benchmark_report.py.
# off    = what the smoke test always did: one t3.small.search node, 10 GB gp3, 100,000 rows. Its name in the benchmark
#          report is small (docs/benchmarks/aws/small.json).
# medium = one m6g.large.search data node, 50 GB gp3, 250,000 rows. Change the numbers here.
# large  = one m6g.large.search data node (10 MiB request limit, gp3 10 GiB to 1 TiB per the AWS quotas page, so 100 GB is
#          inside it), 100 GB gp3, 1,000,000 rows. Change the large numbers here.
# medium and large take SMOKE_BULK_ROWS (at least BIGGER_PROJECTION_FIXED) and project only BIGGER_PROJECTION_FIXED rows: the large
# projections (the bulk rows, up to 10,000,000) are the dedicated projection smoke's job (SMOKE_PROJECTION_RUN, aws-projection-smoke.yml),
# so the other smoke runs stay short (a 10,000,000-row run spent about 50 minutes in them).
SCALE="${SMOKE_SCALE:-off}"
PROJECTION_RUN="${SMOKE_PROJECTION_RUN:-false}"
[ "$PROJECTION_RUN" != true ] || SCALE=large   # the load size, the request size and the budget caps of large; preflight checks the rest
SCALES="off medium large"
OFF_REPORT_NAME=small
OFF_INSTANCE_TYPE=t3.small.search
OFF_VOLUME_GB=10
OFF_BULK_ROWS=100000
OFF_PROJECTION_SIZES=1000,10000,100000
MEDIUM_REPORT_NAME=medium
MEDIUM_INSTANCE_TYPE=m6g.large.search
MEDIUM_VOLUME_GB=50
MEDIUM_BULK_ROWS=250000
LARGE_REPORT_NAME=large
LARGE_INSTANCE_TYPE=m6g.large.search
LARGE_VOLUME_GB=100
LARGE_BULK_ROWS=1000000
BIGGER_PROJECTION_FIXED=100000   # the one projection size of medium and large
# medium and large send the bulk load in requests of at most this many rows (smoke_checks.py --bulk-request-rows). The engine
# holds a whole request in memory while it loads it (1 GB heap in the image): 500,000 rows in one request loaded on medium,
# 750,000 in one request failed on large with no row stored (docs/benchmarks/BULK_LOAD_INVESTIGATION.md). Half the size that
# loaded; not a measured optimum. off keeps its one request of 100,000 rows.
BULK_REQUEST_ROWS=250000
case " $SCALES " in
    *" $SCALE "*) ;;
    *) echo "SMOKE_SCALE must be one of: ${SCALES// /, } (not '$SCALE')" >&2; exit 2 ;;
esac
SCALE_UP="$(echo "$SCALE" | tr '[:lower:]' '[:upper:]')"
_scale_var() { local v="${SCALE_UP}_$1"; echo "${!v}"; }
REPORT_NAME="$(_scale_var REPORT_NAME)"
INSTANCE_TYPE="$(_scale_var INSTANCE_TYPE)"
VOLUME_GB="$(_scale_var VOLUME_GB)"
if [ "$SCALE" = off ]; then
    BULK_ROWS=$OFF_BULK_ROWS; PROJECTION_SIZES=$OFF_PROJECTION_SIZES
else
    BULK_ROWS="${SMOKE_BULK_ROWS:-$(_scale_var BULK_ROWS)}"
    if ! [[ "$BULK_ROWS" =~ ^[0-9]+$ ]] || [ "$BULK_ROWS" -lt "$BIGGER_PROJECTION_FIXED" ]; then
        echo "SMOKE_BULK_ROWS must be a number of at least $BIGGER_PROJECTION_FIXED, not '$BULK_ROWS'" >&2
        exit 2
    fi
    PROJECTION_SIZES="$BIGGER_PROJECTION_FIXED"
fi
if [ "$PROJECTION_RUN" = true ]; then
    # the dedicated projection smoke: its own rows and sizes; the sizes are validated by preflight (only digits and commas get past it)
    BULK_ROWS="${SMOKE_PROJECTION_ROWS:-$LARGE_BULK_ROWS}"
    if ! [[ "$BULK_ROWS" =~ ^[0-9]+$ ]] || [ "$BULK_ROWS" -lt "$BIGGER_PROJECTION_FIXED" ]; then
        echo "SMOKE_PROJECTION_ROWS must be a number of at least $BIGGER_PROJECTION_FIXED, not '$BULK_ROWS'" >&2
        exit 2
    fi
    REPORT_NAME=projection
    if [ "$BULK_ROWS" = "$BIGGER_PROJECTION_FIXED" ]; then PROJECTION_SIZES="$BIGGER_PROJECTION_FIXED"; else PROJECTION_SIZES="$BIGGER_PROJECTION_FIXED,$BULK_ROWS"; fi
    PROJECTION_SIZES="${SMOKE_PROJECTION_SIZES:-$PROJECTION_SIZES}"
fi

# Domain topology: the defaults are the one data node of every earlier run. Rules checked by preflight, before anything is
# created (AWS's own rules for zone awareness: the data node count is a multiple of the zone count; one node cannot be
# zone aware). t3.small.search (scale off) is refused for more than one node and for dedicated masters: not verified
# against AWS, the smoke test asks for m6g.large.search (scale medium or large), which is documented for both.
LOAD_STREAMS="${SMOKE_LOAD_STREAMS:-1}"
INDEX_SHARDS="${SMOKE_INDEX_SHARDS:-}"
LOAD_SWEEP="${SMOKE_LOAD_SWEEP:-false}"
SWEEP_STEPS=4                       # the stream counts of the sweep: 1, 2, 4, 8
LOAD_TOTAL_ROWS=$BULK_ROWS          # the rows the run puts in the index: the budget caps below are sized to it
[ "$LOAD_SWEEP" != true ] || LOAD_TOTAL_ROWS=$((BULK_ROWS * SWEEP_STEPS))
AGG_ROWS=0                          # the rows agg_bench.py adds after the load (ec2.sh, SMOKE_AGG_BENCH)
[ "${SMOKE_AGG_BENCH:-false}" != true ] || AGG_ROWS="${SMOKE_AGG_ROWS:-$BULK_ROWS}"
MAX_SEARCH_SIZE=2147483647          # the engine casts opensearch.default_search_size to a 32-bit integer (KNOWN_ISSUES Q100)
DATA_NODES="${SMOKE_DATA_NODES:-1}"
ZONE_AWARE="${SMOKE_ZONE_AWARE:-false}"
DEDICATED_MASTERS="${SMOKE_DEDICATED_MASTERS:-false}"
MASTER_TYPE=m6g.large.search
MASTER_COUNT=3
if [ "$DATA_NODES" = 3 ]; then AZ_COUNT=3; else AZ_COUNT=2; fi

# Engine tasks: task 1 is the container yangdb-smoke on port 8888 (what every run had), task k is yangdb-smoke-task<k> on
# port 8888+k (8889 is the renewal engine's). With 2 or more they share the network yangdb-smoke-net with the balancer,
# published on BALANCER_PORT. The checks stay on task 1; the multi-task rows use the balancer and each task directly.
TASKS="${SMOKE_ENGINE_TASKS:-1}"
TASK_NETWORK=yangdb-smoke-net
BALANCER_PORT=8880
if ! [[ "$TASKS" =~ ^[1-3]$ ]]; then
    echo "SMOKE_ENGINE_TASKS must be 1, 2 or 3, not '$TASKS'" >&2
    exit 2
fi
task_name() { if [ "$1" = 1 ]; then echo yangdb-smoke; else echo "yangdb-smoke-task$1"; fi; }
task_port() { echo $((8888 + ($1 > 1 ? $1 : 0))); }
task_names() { local t; for t in $(seq 1 "$TASKS"); do task_name "$t"; done; }

# Index patterns of the Dragons tutorial data (docker/e2e/load_tutorial.py FILES), the indices the engine loads and reads,
# and smoke_knn, the generated knn_vector documents of the feature checks (smoke_checks.py --feature-checks).
DRAGONS_PATTERNS='["dragon","person","horse","kingdom","guild","idx_fire_*","idx_freeze_*","know","memberof","originatedin","own","registeredin","subjectof","smoke_knn"]'

# What loading through the engine needs on those indices, beyond fgac-role.json's read block (docs/deploy/aws.md
# step 1, "to load data through the engine"). indices:admin/create is not in that list: the loader's init call
# creates the indices, so it is needed; the first run confirms it, and README.md says how to fold it back.
LOAD_ACTIONS='["write","indices:admin/create","indices:admin/settings/update","indices:admin/mapping/put","indices:monitor/settings/get","indices:monitor/stats","indices:admin/mappings/get","indices:admin/refresh*"]'

# Prints every problem of the topology settings on stderr and returns 2 if there is one. No AWS call.
preflight() {
    local bad=0 problem
    problem() { echo "refused: $*" >&2; bad=1; }
    [[ "$DATA_NODES" =~ ^[1-3]$ ]] || problem "SMOKE_DATA_NODES must be 1, 2 or 3, not '$DATA_NODES'"
    [[ "$ZONE_AWARE" =~ ^(true|false)$ ]] || problem "SMOKE_ZONE_AWARE must be true or false, not '$ZONE_AWARE'"
    [[ "$DEDICATED_MASTERS" =~ ^(true|false)$ ]] || problem "SMOKE_DEDICATED_MASTERS must be true or false, not '$DEDICATED_MASTERS'"
    [[ "$USE_EXISTING" =~ ^(true|false)$ ]] || problem "SMOKE_USE_EXISTING_DOMAIN must be true or false, not '$USE_EXISTING'"
    [[ -z "${SMOKE_ENGINE_HEAP:-}" || "${SMOKE_ENGINE_HEAP:-}" =~ ^[1-9][0-9]*[mMgG]$ ]] || problem "SMOKE_ENGINE_HEAP must look like 2g or 1536m, not '${SMOKE_ENGINE_HEAP:-}'"
    [[ -z "$PUBLISHED_IMAGE" || "$PUBLISHED_IMAGE" =~ ^ghcr\.io/yang-db/yang\.db:[0-9]+\.[0-9]+\.[0-9]+$ ]] || problem "engine_image must be empty (build) or a published release tag like ghcr.io/yang-db/yang.db:0.18.0 (X.Y.Z, no v, not latest), not '$PUBLISHED_IMAGE'"
    [[ "$PROJECTION_RUN" =~ ^(true|false)$ ]] || problem "SMOKE_PROJECTION_RUN must be true or false, not '$PROJECTION_RUN'"
    [[ "$LOAD_STREAMS" =~ ^[1-8]$ ]] || problem "load_streams must be a whole number from 1 to 8, not '$LOAD_STREAMS'"
    [[ -z "$INDEX_SHARDS" || "$INDEX_SHARDS" =~ ^([1-9]|1[0-9]|2[0-4])$ ]] || problem "index_shards must be empty or a whole number from 1 to 24, not '$INDEX_SHARDS'"
    [[ "$LOAD_SWEEP" =~ ^(true|false)$ ]] || problem "load_sweep must be true or false, not '$LOAD_SWEEP'"
    if [ "$LOAD_SWEEP" = true ]; then
        [ "$PROJECTION_RUN" = true ] || problem "load_sweep belongs to the projection smoke (SMOKE_PROJECTION_RUN)"
        [ "$LOAD_STREAMS" = 1 ] || problem "load_sweep sets the streams itself (1, 2, 4, 8): leave load_streams at 1"
    fi
    if [ "$PROJECTION_RUN" = true ]; then
        local sz sizes
        [ "$USE_EXISTING" = true ] || problem "the projection smoke runs on the standing domain only (use_existing_domain): it never creates or deletes a domain"
        if [[ ! "$PROJECTION_SIZES" =~ ^[1-9][0-9]*(,[1-9][0-9]*)*$ ]]; then
            problem "projection_sizes must be comma-separated positive whole numbers like 100000,1000000 (no spaces), not '$PROJECTION_SIZES'"
        else
            IFS=, read -r -a sizes <<< "$PROJECTION_SIZES"
            [ "${#sizes[@]}" -le 10 ] || problem "projection_sizes lists at most 10 sizes, not ${#sizes[@]}"
            for sz in "${sizes[@]}"; do
                # more than 12 digits is certainly more than the rows (and not safe to compare)
                if [ "${#sz}" -gt 12 ] || [ "$sz" -gt "$BULK_ROWS" ]; then
                    problem "projection_sizes: $sz is more than the rows of the load ($BULK_ROWS)"
                fi
            done
        fi
    fi
    if [ "$bad" = 0 ] && [ "$USE_EXISTING" = true ]; then
        # data_nodes, zone_aware and dedicated_masters DECLARE the standing domain's shape (attach compares them with describe-domain and
        # refuses a difference): this run never creates, resizes or changes it
        [ -n "$STANDING_SUFFIX" ] || problem "use_existing_domain: the environment secret AWS_SMOKE_EXISTING_DOMAIN (the suffix of the domain name) is empty or missing"
        # the secret holds only the suffix: the domain is ${PREFIX}<suffix>. A value that already starts with the prefix is the old full name
        [[ "$STANDING_SUFFIX" != "${PREFIX}"* ]] || problem "use_existing_domain: AWS_SMOKE_EXISTING_DOMAIN must hold only the suffix of the name (the domain is ${PREFIX}<suffix>), not the full name"
        [[ -z "$STANDING_SUFFIX" || "$STANDING_SUFFIX" =~ ^[a-z0-9][a-z0-9-]{2,14}$ ]] || problem "use_existing_domain: AWS_SMOKE_EXISTING_DOMAIN must be a suffix of 3 to 15 lowercase letters, digits, hyphens (the whole name is at most 28 characters), not an endpoint or an ARN"
        # a per-run domain is ${PREFIX}<major>-<minor>: a suffix of that form would be the name of the per-run domain
        [[ ! "$STANDING_SUFFIX" =~ ^[0-9]+-[0-9]+$ ]] || problem "use_existing_domain: AWS_SMOKE_EXISTING_DOMAIN must not look like a version (digits-digits): that is the name of the per-run smoke domain"
    fi
    if [ "$bad" = 0 ]; then
        if [ "$ZONE_AWARE" = true ]; then
            if [ "$DATA_NODES" -lt 2 ]; then
                problem "zone_aware needs data_nodes of 2 or 3: one node cannot be spread over zones"
            elif [ $((DATA_NODES % AZ_COUNT)) != 0 ]; then
                problem "zone_aware: data_nodes ($DATA_NODES) must be a multiple of the zone count ($AZ_COUNT)"
            fi
        fi
        if [ "$USE_EXISTING" != true ] && [ "$SCALE" = off ] && { [ "$DATA_NODES" -gt 1 ] || [ "$DEDICATED_MASTERS" = true ]; }; then
            problem "more than one data node or dedicated masters need scale medium or large ($MASTER_TYPE): scale off is the one-node $OFF_INSTANCE_TYPE domain"
        fi
    fi
    return $((bad * 2))
}

# The value of --cluster-config: with the defaults exactly what create always passed.
cluster_config() {
    local c="InstanceType=${INSTANCE_TYPE},InstanceCount=${DATA_NODES}"
    if [ "$DEDICATED_MASTERS" = true ]; then
        c="$c,DedicatedMasterEnabled=true,DedicatedMasterType=${MASTER_TYPE},DedicatedMasterCount=${MASTER_COUNT}"
    else
        c="$c,DedicatedMasterEnabled=false"
    fi
    if [ "$ZONE_AWARE" = true ]; then
        c="$c,ZoneAwarenessEnabled=true,ZoneAwarenessConfig={AvailabilityZoneCount=${AZ_COUNT}}"
    else
        c="$c,ZoneAwarenessEnabled=false"
    fi
    echo "$c"
}

# Values no log line may show (the standing domain's name, the account, role ARNs, the endpoint): the standing-domain commands fill this
# and mask each with ::add-mask::. run() and hide() print <redacted> in their place. Empty for create and attach, which print as before.
REDACT=()
hide() { local s="$*" v; for v in ${REDACT[@]+"${REDACT[@]}"}; do s="${s//"$v"/<redacted>}"; done; echo "$s"; }
# longest value first, so a short one (a suffix of digits) cannot cut a longer one (the account) into pieces before it is replaced
redact() {
    local v i new placed
    for v in "$@"; do
        [ -n "$v" ] || continue
        echo "::add-mask::$v"
        new=(); placed=0
        for i in ${REDACT[@]+"${REDACT[@]}"}; do
            if [ "$placed" = 0 ] && [ "${#v}" -gt "${#i}" ]; then new+=("$v"); placed=1; fi
            new+=("$i")
        done
        [ "$placed" = 1 ] || new+=("$v")
        REDACT=("${new[@]}")
    done
}
run() { echo "+ $(hide "$*")"; "$@"; }
log() { echo "== $(hide "$*")"; }

account_id() { aws sts get-caller-identity --query Account --output text; }

# Wait for the domain to finish processing and report its endpoint in $ENDPOINT.
wait_active() {
    local deadline=$((SECONDS + CREATE_TIMEOUT_SECONDS)) processing endpoint
    while :; do
        processing="$(aws opensearch describe-domain --region "$REGION" --domain-name "$DOMAIN" --query 'DomainStatus.Processing' --output text)"
        endpoint="$(aws opensearch describe-domain --region "$REGION" --domain-name "$DOMAIN" --query 'DomainStatus.Endpoint' --output text)"
        echo "  $(date -u +%H:%M:%S) processing=$processing endpoint=$([ ${#REDACT[@]} -eq 0 ] && echo "$endpoint" || echo "<hidden>")"
        if [ "$processing" = "False" ] && [ -n "$endpoint" ] && [ "$endpoint" != "None" ]; then
            ENDPOINT="$endpoint"
            return 0
        fi
        if [ "$SECONDS" -ge "$deadline" ]; then
            hide "The domain $DOMAIN was not active after $((CREATE_TIMEOUT_SECONDS / 60)) minutes." >&2
            return 1
        fi
        sleep 30
    done
}

endpoint_of() {
    aws opensearch describe-domain --region "$REGION" --domain-name "$DOMAIN" --query 'DomainStatus.Endpoint' --output text
}

# The access policy of a domain this script creates, as one line: only the deployer and the engine role may sign requests to it
# (FGAC then decides what each may do).
access_policy_json() {
    local account engine_arn policy
    account="$(account_id)"
    engine_arn="arn:aws:iam::${account}:role/${ENGINE_ROLE_NAME}"
    policy="$(mktemp)"
    cat > "$policy" <<EOF
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Principal": { "AWS": ["${DEPLOYER_ROLE_ARN}", "${engine_arn}"] },
      "Action": "es:ESHttp*",
      "Resource": "arn:aws:es:${REGION}:${account}:domain/${DOMAIN}/*"
    }
  ]
}
EOF
    # CreateDomain validates accessPolicies against the pattern ".*", which does not match a line break, a final one
    # included: one line and no newline at the end
    # (the $(...) below also strips any trailing newline)
    python3 -c 'import json,sys; sys.stdout.write(json.dumps(json.load(open(sys.argv[1])), separators=(",", ":")))' "$policy"
    rm -f "$policy"
}

# aws opensearch create-domain with the shape of the globals (cluster_config, VOLUME_GB, VERSION); $1 is the purpose tag, $2 the policy,
# the rest is passed to aws (the output selection). Shared by create (per-run domain) and domain-up (standing domain).
create_domain_call() {
    local purpose="$1" policy_json="$2" tags
    shift 2
    tags=("Key=purpose,Value=${purpose}")
    # the standing domain is marked, so no sweep of yangdb-smoke-* domains touches it (standing.sh)
    [ "$purpose" != yangdb-standing ] || tags+=("Key=${STANDING_TAG_KEY},Value=true")
    run aws opensearch create-domain --region "$REGION" --domain-name "$DOMAIN" \
        --engine-version "OpenSearch_${VERSION}" \
        --cluster-config "$(cluster_config)" \
        --ebs-options EBSEnabled=true,VolumeType=gp3,VolumeSize="${VOLUME_GB}" \
        --node-to-node-encryption-options Enabled=true \
        --encryption-at-rest-options Enabled=true \
        --domain-endpoint-options EnforceHTTPS=true,TLSSecurityPolicy=Policy-Min-TLS-1-2-2019-07 \
        --advanced-security-options "Enabled=true,InternalUserDatabaseEnabled=false,MasterUserOptions={MasterUserARN=${DEPLOYER_ROLE_ARN}}" \
        --access-policies "$policy_json" \
        --tag-list "${tags[@]}" "$@"
}

cmd_create() {
    if [ "$USE_EXISTING" = true ]; then
        echo "refused: create never runs with use_existing_domain (the standing domain is attached, not created)" >&2
        exit 2
    fi
    preflight || exit 2   # before any AWS call
    : "${DEPLOYER_ROLE_ARN:?set DEPLOYER_ROLE_ARN (the role that becomes the master user of the domain)}"
    log "Domain $DOMAIN, OpenSearch_$VERSION, $REGION, scale=$SCALE ($INSTANCE_TYPE, ${VOLUME_GB} GB gp3), data nodes $DATA_NODES, zone aware $ZONE_AWARE, dedicated masters $DEDICATED_MASTERS"

    # one smoke domain at a time: a left-over one costs money and may be what a failed run needs to be looked at. The standing domain
    # (tag yangdb-standing) is not one of them; if a domain's tags cannot be read, refuse (fail safe)
    local existing="" n kind
    for n in $(aws opensearch list-domain-names --region "$REGION" \
        --query "DomainNames[?starts_with(DomainName, '${PREFIX}')].DomainName" --output text); do
        kind="$(domain_kind "$n")"
        case "$kind" in
            standing) ;;
            plain) existing="$existing $n" ;;
            *) echo "Cannot read the tags of $n (es:ListTags): cannot tell it from the standing domain. Refusing to create." >&2; exit 1 ;;
        esac
    done
    if [ -n "$existing" ]; then
        echo "A smoke domain already exists in $REGION:$existing" >&2
        echo "Refusing to create another. Look at it, then run docs/deploy/aws/smoke/teardown.sh" >&2
        exit 1
    fi

    local policy_json
    policy_json="$(access_policy_json)"
    echo "access policy: $policy_json"

    # Ownership: only a domain this run starts creating is one it may delete (teardown.sh and the workflow's delete step need
    # SMOKE_DOMAIN_CREATED=1). Set before the call, so a create that fails halfway is still cleaned up.
    if [ -n "${GITHUB_ENV:-}" ]; then echo "SMOKE_DOMAIN_CREATED=1" >> "$GITHUB_ENV"; echo "SMOKE_DOMAIN=$DOMAIN" >> "$GITHUB_ENV"; fi
    create_domain_call yangdb-smoke "$policy_json" --query 'DomainStatus.DomainName' --output text

    log "Waiting for the domain to be active (at most $((CREATE_TIMEOUT_SECONDS / 60)) minutes)"
    local started=$SECONDS
    wait_active
    log "Active after $((SECONDS - started)) seconds: https://$ENDPOINT"
    if [ -n "${GITHUB_ENV:-}" ]; then
        { echo "SMOKE_ENDPOINT=$ENDPOINT"; echo "SMOKE_CREATE_SECONDS=$((SECONDS - started))"; } >> "$GITHUB_ENV"
    fi
}

# use_existing_domain: find the standing domain's endpoint and refuse unless it is Active and not Processing. Read-only (describe-domain
# only). It never sets SMOKE_DOMAIN_CREATED, so nothing in this run may delete the domain.
cmd_attach() {
    [ "$USE_EXISTING" = true ] || { echo "attach is for use_existing_domain only" >&2; exit 2; }
    redact "$DOMAIN" "$STANDING_SUFFIX"
    preflight || exit 2
    local processing status endpoint deleted itype volume engine_version
    q() { aws opensearch describe-domain --region "$REGION" --domain-name "$DOMAIN" --query "DomainStatus.$1" --output text; }
    endpoint="$(q Endpoint 2>/dev/null)" || {
        echo "Cannot describe the standing domain in $REGION: AWS_SMOKE_EXISTING_DOMAIN names no domain there, or the deployer role may not call es:DescribeDomain on it (README.md, 'Run against a standing domain')." >&2
        exit 1
    }
    # the version label of the results comes from OPENSEARCH_VERSION: refuse a standing domain that runs another one
    engine_version="$(q EngineVersion)" || engine_version=""
    if [ "$engine_version" != "OpenSearch_$VERSION" ]; then
        echo "The standing domain runs ${engine_version:-an unknown engine version}, but OPENSEARCH_VERSION (the workflow's version input) is $VERSION: the results would be labelled with the wrong version. Set the input to the domain's version (OpenSearch_<x.y> becomes <x.y>) and run again." >&2
        exit 1
    fi
    processing="$(q Processing)"; status="$(q DomainProcessingStatus)"; deleted="$(q Deleted)"
    if [ "$deleted" = True ] || [ "$processing" != False ] || { [ -n "$status" ] && [ "$status" != None ] && [ "$status" != Active ]; }; then
        echo "The standing domain is not ready: processing=$processing, status=${status:-unknown}, deleted=$deleted. Wait until it is Active and not Processing (a change may be running), then run again." >&2
        exit 1
    fi
    if [ -z "$endpoint" ] || [ "$endpoint" = None ]; then
        echo "The standing domain has no endpoint (a VPC domain is not reachable from the runner, or it is still being created)." >&2
        exit 1
    fi
    itype="$(q ClusterConfig.InstanceType)"; volume="$(q EBSOptions.VolumeSize)"
    # results.json must report the domain's real size, never the scale's table: no size, no run
    if ! [[ "$itype" =~ ^[a-z0-9]+\.[a-z0-9]+\.search$ ]] || ! [[ "$volume" =~ ^[0-9]+$ ]]; then
        echo "Cannot read the standing domain's instance type and volume size (got '${itype:-}' and '${volume:-}'): it must be an EBS domain." >&2
        exit 1
    fi
    # the declared shape (data_nodes, zone_aware, dedicated_masters) must be the domain's real one: the results record it
    local count zone masters want_zone want_masters
    count="$(q ClusterConfig.InstanceCount)"; zone="$(q ClusterConfig.ZoneAwarenessEnabled)"; masters="$(q ClusterConfig.DedicatedMasterEnabled)"
    want_zone=False; [ "$ZONE_AWARE" = true ] && want_zone=True
    want_masters=False; [ "$DEDICATED_MASTERS" = true ] && want_masters=True
    if [ "$count" != "$DATA_NODES" ] || [ "$zone" != "$want_zone" ] || [ "$masters" != "$want_masters" ]; then
        echo "The standing domain has ${count:-an unknown number of} data nodes, zone awareness ${zone:-unknown}, dedicated masters ${masters:-unknown}, but the inputs declare data_nodes $DATA_NODES, zone_aware $ZONE_AWARE, dedicated_masters $DEDICATED_MASTERS: the results would describe the wrong cluster. Set the inputs to the domain's shape and run again (this run never changes the domain)." >&2
        exit 1
    fi
    echo "::add-mask::$endpoint"
    log "Attached to the standing domain (nothing is created, nothing will be deleted)"
    if [ -n "${GITHUB_ENV:-}" ]; then
        {
            echo "SMOKE_ENDPOINT=$endpoint"
            # what results.json reports as the domain's size: the standing domain's own, never the scale's table
            echo "SMOKE_INSTANCE_TYPE=$itype"
            echo "SMOKE_VOLUME_GB=$volume"
        } >> "$GITHUB_ENV"
    fi
    return 0
}

# ---- the standing domain: spin up and tear down (workflows aws-domain-up.yml and aws-domain-down.yml) ----------------------------------
# The domain is named yangdb-smoke-<the environment secret AWS_SMOKE_EXISTING_DOMAIN>, the one use_existing_domain attaches to. spin-up tags it
# yangdb-standing=true, so the per-run smoke's checks and sweeps skip it (standing.sh). No line these commands
# print, and nothing they write to $GITHUB_STEP_SUMMARY, names the domain, the account, a role or the endpoint (redact masks each).
# They never set SMOKE_DOMAIN_CREATED: the smoke run's delete step stays unable to delete a standing domain.

# A failed listing stops the script: "could not list" is never read as "absent" (tear-down would report success on a domain that is still there)
standing_exists() {
    local names
    names="$(aws opensearch list-domain-names --region "$REGION" --query 'DomainNames[].DomainName' --output text)" || {
        echo "cannot list the domains in $REGION (es:ListDomainNames): stopping" >&2
        exit 1
    }
    printf '%s\n' "$names" | tr '\t' '\n' | grep -Fx -- "$DOMAIN" > /dev/null
}

# One sanitized line for the job summary: shape, durations, status. No identifier.
summary_line() { [ -z "${GITHUB_STEP_SUMMARY:-}" ] || echo "$*" >> "$GITHUB_STEP_SUMMARY"; }

# The instance types the spin-up accepts (the workflow's choice input is the same list)
STANDING_INSTANCE_TYPES="r8g.medium.search r8g.large.search r8g.xlarge.search r8g.2xlarge.search"

cmd_domain_up() {
    : "${DEPLOYER_ROLE_ARN:?set DEPLOYER_ROLE_ARN (the role that becomes the master user of the domain)}"
    INSTANCE_TYPE="${DOMAIN_INSTANCE_TYPE:-r8g.large.search}"
    VOLUME_GB="${DOMAIN_VOLUME_GB:-100}"
    redact "$DOMAIN" "$STANDING_SUFFIX" "$DEPLOYER_ROLE_ARN" "$(printf '%s' "$DEPLOYER_ROLE_ARN" | cut -d: -f5)"   # before the first line of output
    case " $STANDING_INSTANCE_TYPES " in
        *" $INSTANCE_TYPE "*) ;;
        *) echo "refused: DOMAIN_INSTANCE_TYPE must be one of: $STANDING_INSTANCE_TYPES" >&2; exit 2 ;;
    esac
    [[ "$VOLUME_GB" =~ ^[1-9][0-9]*$ ]] || { echo "refused: DOMAIN_VOLUME_GB must be a number of GiB" >&2; exit 2; }
    preflight || exit 2   # the suffix (set, valid) and the shape, before any AWS call
    if standing_exists; then
        echo "refused: the standing domain already exists in $REGION. Nothing is created. Tear it down first (aws-domain-down.yml), or use it as it is." >&2
        exit 1
    fi
    local account policy_json started=$SECONDS
    account="$(account_id)"
    redact "arn:aws:iam::${account}:role/${ENGINE_ROLE_NAME}" "$account" "$ENGINE_ROLE_NAME"
    policy_json="$(access_policy_json)"
    log "Creating the standing domain: OpenSearch_$VERSION, $REGION, $DATA_NODES x $INSTANCE_TYPE, ${VOLUME_GB} GiB gp3 per node, dedicated masters $DEDICATED_MASTERS, zone aware $ZONE_AWARE"
    create_domain_call yangdb-standing "$policy_json" --query 'DomainStatus.DomainName' --output text > /dev/null
    log "Waiting for the domain to be active (at most $((CREATE_TIMEOUT_SECONDS / 60)) minutes)"
    wait_active
    redact "$ENDPOINT"
    local took=$((SECONDS - started))
    log "Active after $took seconds"
    summary_line "### Standing domain: spin up"
    summary_line "Active after ${took} seconds. OpenSearch ${VERSION}, ${DATA_NODES} x ${INSTANCE_TYPE}, ${VOLUME_GB} GiB gp3 per node, dedicated masters ${DEDICATED_MASTERS}, zone aware ${ZONE_AWARE}, public access, HTTPS (TLS 1.2+), node-to-node and at-rest encryption, fine-grained access control (IAM master user)."
}

# No index template on the standing domain. The engine creates its indices bare and relies on the legacy _template API for their mappings and
# settings; OpenSearch ignores every legacy template once a composable (_index_template) one matches the index. An earlier version of this
# step put a composable template over the engine's indices: the mappings were lost (a type became text, horse got 5 shards instead of 1) and
# the engine's reads came back empty. Replicas 0 come from the quickstart config the image is built on (opensearch.index.replicas = 0), and the smoke's own indices set theirs.
# So the step only deletes that stale template, which repairs a domain that already has it.
STANDING_TEMPLATE=yangdb-standing-no-replicas

cmd_domain_template() {
    local endpoint i err rc state
    redact "$DOMAIN" "$STANDING_SUFFIX"
    preflight || exit 2
    endpoint="$(endpoint_of)"
    [ -n "$endpoint" ] && [ "$endpoint" != "None" ] || { echo "the standing domain has no endpoint" >&2; exit 1; }
    redact "$endpoint"
    # a domain that has just turned Active can still refuse the master user's first calls for a moment; a 404 is the wanted state
    for i in 1 2 3 4 5; do
        rc=0
        err="$(python3 "$HERE/sigv4_call.py" DELETE "https://${endpoint}/_index_template/${STANDING_TEMPLATE}" 2>&1 > /dev/null)" || rc=$?
        if [ "$rc" = 0 ] || [ "$err" = "HTTP 404" ]; then
            state=present_deleted; [ "$rc" = 0 ] || state=absent
            log "Index template ${STANDING_TEMPLATE} is absent (${state}; a composable template hides the engine's mappings)"
            summary_line "Index template \`${STANDING_TEMPLATE}\` is absent (${state}): a composable template over the engine's indices would hide their legacy-template mappings."
            # the smoke run (aws-smoke.yml) passes this on to the checks as --standing-template (standing-args)
            [ -z "${GITHUB_ENV:-}" ] || echo "SMOKE_STANDING_TEMPLATE=${state}" >> "$GITHUB_ENV"
            return 0
        fi
        echo "template call refused (attempt $i of 5): $err; waiting 20 seconds" >&2
        sleep 20
    done
    echo "the stale index template could not be removed" >&2
    exit 1
}

cmd_domain_down() {
    [ "${DOMAIN_DOWN_CONFIRM:-}" = delete ] || { echo "refused: the confirmation must be exactly 'delete'. Nothing was called." >&2; exit 2; }   # before any aws call
    redact "$DOMAIN" "$STANDING_SUFFIX"
    preflight || exit 2   # the secret holds a valid suffix, and not one that makes the per-run smoke's name
    if ! standing_exists; then
        log "The standing domain does not exist in $REGION: nothing to delete"
        summary_line "### Standing domain: tear down"
        summary_line "No such domain: nothing to delete."
        return 0
    fi
    local started=$SECONDS deadline=$((SECONDS + 1800))
    run aws opensearch delete-domain --region "$REGION" --domain-name "$DOMAIN" --query 'DomainStatus.DomainName' --output text > /dev/null
    while standing_exists; do
        if [ "$SECONDS" -ge "$deadline" ]; then
            echo "The standing domain is STILL PRESENT after 30 minutes. Delete it in the console: it costs money while it exists." >&2
            exit 1
        fi
        echo "waiting for deletion"
        sleep 30
    done
    log "Deleted after $((SECONDS - started)) seconds"
    summary_line "### Standing domain: tear down"
    summary_line "Deleted after $((SECONDS - started)) seconds."
}

cmd_fgac() {
    local endpoint body mapping
    endpoint="$(endpoint_of)"
    [ -n "$endpoint" ] && [ "$endpoint" != "None" ] || { echo "domain $DOMAIN has no endpoint" >&2; exit 1; }
    local account engine_arn
    account="$(account_id)"
    engine_arn="arn:aws:iam::${account}:role/${ENGINE_ROLE_NAME}"
    body="$(mktemp)"; mapping="$(mktemp)"

    # fgac-role.json with the tutorial's index patterns in place of the placeholder, plus the load block
    jq --argjson patterns "$DRAGONS_PATTERNS" --argjson load "$LOAD_ACTIONS" '
        .index_permissions |= map(if .index_patterns == ["your-index-pattern-*"] then .index_patterns = $patterns else . end)
        | .index_permissions += [{"index_patterns": $patterns, "allowed_actions": $load}]' \
        "$HERE/../fgac-role.json" > "$body"
    jq -n --arg arn "$engine_arn" '{backend_roles: [$arn]}' > "$mapping"
    echo "role body:"; cat "$body"

    # as the master user (the deployer role, IAM, no password anywhere)
    run python3 "$HERE/sigv4_call.py" PUT "https://${endpoint}/_plugins/_security/api/roles/yangdb_engine" --data "$body"
    run python3 "$HERE/sigv4_call.py" PUT "https://${endpoint}/_plugins/_security/api/rolesmapping/yangdb_engine" --data "$mapping"
    run python3 "$HERE/sigv4_call.py" GET "https://${endpoint}/_plugins/_security/api/rolesmapping/yangdb_engine"
    rm -f "$body" "$mapping"
}

cmd_assume() {
    write_process_credentials "$ENGINE_CREDS_DIR" 3600   # an hour, the most AWS gives a role assumed from another role's session
}

# The traversal budget caps a bulk load needs, one name=value per word (nothing for scale off, which loads 100,000 rows under
# the image's caps). Before 0.20.0 maxNodes counted a paged scan across all the pages of one cursor (KNOWN_ISSUES Q68), so a
# scan of the bulk rows breached the image's 5,000,000 with a 422; a hop still counts that way: twice the bulk rows, and
# never below the image's 5,000,000. timeoutMs: 100,000 rows wrote in 11.3 s on a real run, so
# 0.34 ms per row is three times that rate; NOT measured at this size, a starting value (never below the image's 600,000).
# opensearch.default_search_size (not a budget key, written as is) is the most rows one unlimited search reads, and since
# KNOWN_ISSUES Q69 a scan that reaches it with rows left answers 422 (scan limit reached); the image's is 10,000,000: twice
# the bulk rows, never below that and never above 2,147,483,647. opensearch.max_search_size (1,000,000,000 by default) only clamps a step's own limit, so
# it stays.
budget_overrides() {
    [ "$SCALE" != off ] || return 0
    local rows=$((LOAD_TOTAL_ROWS + AGG_ROWS)) agg=""
    local nodes=$((rows * 2)) ms=$((rows * 34 / 100)) scan=$((rows * 2))
    if [ "$AGG_ROWS" -gt 0 ] && [ "$AGG_ROWS" -le 10000000 ]; then   # agg_bench.py HOP_MAX_ROWS: above it no edge is loaded and no hop case runs
        # its 2-hop cases reach every row's horse and both its edges: at the image's caps they are cut short or refused (measured at 20,000
        # rows: maxNodes 2 x rows is too few, 4 x is enough). One Kingdom holds an eighth of the edges, one frontier every horse.
        [ "$nodes" -ge $((AGG_ROWS * 4)) ] || nodes=$((AGG_ROWS * 4))
        agg=" maxFrontier=$((AGG_ROWS > 500000 ? AGG_ROWS * 2 : 1000000)) maxEdgesPerNode=$((AGG_ROWS > 100000 ? AGG_ROWS : 100000))"
    fi
    [ "$nodes" -ge 5000000 ] || nodes=5000000
    [ "$ms" -ge 600000 ] || ms=600000
    [ "$scan" -ge 10000000 ] || scan=10000000
    # Twice the rows overflows the engine's 32-bit integer above 1,073,741,823 rows (2.8 billion became -1,494,967,296 and every
    # query without a limit failed with "[size] parameter cannot be negative"): never more than the largest 32-bit value.
    [ "$scan" -le "$MAX_SEARCH_SIZE" ] || scan=$MAX_SEARCH_SIZE
    [ "$nodes" -le "$MAX_SEARCH_SIZE" ] || nodes=$MAX_SEARCH_SIZE
    [ "$ms" -le "$MAX_SEARCH_SIZE" ] || ms=$MAX_SEARCH_SIZE
    echo "maxNodes=$nodes timeoutMs=$ms opensearch.default_search_size=$scan$agg"
}

# The extra engine config (stdout): the domain, the sigv4 sign-in, and for a bulk load (scale medium or large) the budget
# overrides of budget_overrides. These keys come last, so they win over the image's.
engine_conf() {
    local endpoint="$1" kv
    cat <<EOF

opensearch.hosts = [ "https://${endpoint}:443" ]
opensearch.auth.type = sigv4
opensearch.auth.region = "${REGION}"
opensearch.auth.service = es
opensearch.index.codec = ""
opensearch.index.projection_codec = ""
fuse.resources.sweepMinutes = 1
EOF
    for kv in $(budget_overrides); do
        case "$kv" in
            opensearch.*) echo "${kv%%=*} = ${kv#*=}" ;;
            *) echo "fuse.traversal.budget.${kv%%=*} = ${kv#*=}" ;;
        esac
    done
    # primary shards of the indices the engine creates at init (the image's own is 1); a later line wins
    [ -z "$INDEX_SHARDS" ] || echo "opensearch.index.shards = $INDEX_SHARDS"
}

cmd_engine() {
    local endpoint conf
    if [ "$INSTANCE_PROFILE" = true ]; then
        endpoint="${SMOKE_ENDPOINT:?set SMOKE_ENDPOINT (ec2.sh start passes it to the instance)}"
    else
        [ -f "$ENGINE_CREDS_DIR/current.json" ] || { echo "no engine credentials: run assume first" >&2; exit 1; }
        endpoint="$(endpoint_of)"
    fi
    conf="$(mktemp)"
    # The engine reads only its config file. These keys come last, so they win over the image's
    # opensearch.hosts = ["opensearch"]. No key, secret or token here (start_engine). sweepMinutes = 1 makes the
    # background sweep of fuse_system run during the test.
    # The two codec lines set no index.codec (the cluster default applies): zstd on Amazon
    # OpenSearch Service is not verified, and it is not what this test is about.
    engine_conf "$endpoint" > "$conf"
    echo "extra engine config:"; cat "$conf"
    chmod 644 "$conf"
    local t net=()
    if [ "$TASKS" -gt 1 ]; then
        run docker network create "$TASK_NETWORK" >/dev/null 2>&1 || true
        net=(--network "$TASK_NETWORK")
    fi
    for t in $(seq 1 "$TASKS"); do
        start_engine "$(task_name "$t")" "$(task_port "$t")" "$conf" "$ENGINE_CREDS_DIR" ${net[@]+"${net[@]}"}
    done
    for t in $(seq 1 "$TASKS"); do
        wait_engine "$(task_name "$t")" "$(task_port "$t")" || return 1
    done
    if [ "$TASKS" -gt 1 ]; then
        # shellcheck disable=SC2046 # one word per container name
        BALANCER_PORT="$BALANCER_PORT" run bash "$HERE/balancer.sh" up "$TASK_NETWORK" $(task_names)
    fi
}

# One engine container (name, host port, extra config file, credentials folder, docker run options): the extra config appended
# to the image's. No AWS key in its environment: the SDK's default chain finds the profile in the folder, whose
# credential_process reads the file write_process_credentials replaces, so a renewal needs no restart. On EC2 the chain finds the
# instance profile instead, which AWS renews: no folder, no profile.
start_engine() {
    local name="$1" port="$2" conf="$3" creds="$4" heap=()
    shift 4
    local access=(-e AWS_CONFIG_FILE=/creds/config -e AWS_SHARED_CREDENTIALS_FILE=/creds/none -e AWS_EC2_METADATA_DISABLED=true
        -e AWS_REGION="$REGION" -v "$creds:/creds:ro")
    [ "$INSTANCE_PROFILE" != true ] || access=(-e AWS_REGION="$REGION")
    # the image's start script reads --heapSize (default 1g); only passed when SMOKE_ENGINE_HEAP is set
    [ -z "${SMOKE_ENGINE_HEAP:-}" ] || heap=(--heapSize "$SMOKE_ENGINE_HEAP")
    run docker rm -f "$name" >/dev/null 2>&1 || true
    run docker run -d --name "$name" -p "$port:8888" "$@" \
        "${access[@]}" -v "$conf:/tmp/smoke-extra.conf:ro" \
        --entrypoint bash "$ENGINE_IMAGE" \
        -c 'cat /tmp/smoke-extra.conf >> /opt/engine/config/application.conf && exec /opt/engine/start-fuse-service.sh "$@"' bash ${heap[@]+"${heap[@]}"}
}

wait_engine() {
    local name="$1" port="$2" i
    for i in $(seq 1 60); do
        if curl -sf -o /dev/null "http://localhost:$port/fuse/health"; then
            echo "engine $name is up after about $((i * 5)) seconds"
            return 0
        fi
        sleep 5
    done
    echo "the engine $name did not become healthy in 5 minutes; its log:" >&2
    docker logs "$name" 2>&1 | tail -60 >&2
    return 1
}

# Assume the engine role for SECONDS and write DIR/current.json, the JSON the SDK's credential_process expects, by a rename
# (a reader never sees half a file); DIR/config is the profile that reads it. Run again, it is the renewal.
# The masks go to stderr: the renewals run under `smoke_checks.py | tee <log>`, and that log is uploaded as it is.
write_process_credentials() {
    local dir="$1" seconds="$2" account out err
    err="$(mktemp)"
    renew_deployer || return 1
    if ! { account="$(account_id 2> "$err")" && out="$(aws sts assume-role --role-arn "arn:aws:iam::${account}:role/${ENGINE_ROLE_NAME}" \
            --role-session-name yangdb-smoke --duration-seconds "$seconds" --output json --query 'Credentials' 2> "$err")"; }; then
        # only the error code and the operation: the whole message names the account and the roles
        echo "assuming the engine role failed: $(grep -oE '\([A-Za-z]+\) when calling the [A-Za-z]+ operation' "$err" || echo 'no AWS error code')" >&2
        rm -f "$err"
        return 1
    fi
    rm -f "$err"
    mkdir -p "$dir" && chmod 755 "$dir" || return 1   # this folder, the profile and the file: readable by the container's user
    [ -f "$dir/config" ] || { printf '[default]\ncredential_process = cat /creds/current.json\n' > "$dir/config"; chmod 644 "$dir/config"; }
    CREDS_JSON="$out" python3 - "$dir" <<'PY'
import json, os, sys, datetime
c = json.loads(os.environ["CREDS_JSON"])
exp = datetime.datetime.fromisoformat(c["Expiration"].replace("Z", "+00:00")).astimezone(datetime.timezone.utc)
for k in ("AccessKeyId", "SecretAccessKey", "SessionToken"):
    print(f"::add-mask::{c[k]}", file=sys.stderr)
tmp = sys.argv[1] + "/current.json.tmp"
with open(tmp, "w") as f:
    json.dump({"Version": 1, "AccessKeyId": c["AccessKeyId"], "SecretAccessKey": c["SecretAccessKey"],
               "SessionToken": c["SessionToken"], "Expiration": exp.strftime("%Y-%m-%dT%H:%M:%SZ")}, f)
os.chmod(tmp, 0o644)
os.replace(tmp, sys.argv[1] + "/current.json")
print(f"engine-role credentials written, valid until {exp:%H:%M:%S} UTC")
PY
}

cmd_refresh() {
    local endpoint conf
    cmd_renew
    endpoint="$(endpoint_of)"
    conf="$(mktemp)"
    engine_conf "$endpoint" > "$conf"
    chmod 644 "$conf"
    # the image's own heap: the main engine is still running next to it
    SMOKE_ENGINE_HEAP="" start_engine yangdb-smoke-renew 8889 "$conf" "$RENEW_CREDS_DIR"
    wait_engine yangdb-smoke-renew 8889
}

cmd_renew() {
    write_process_credentials "$RENEW_CREDS_DIR" 900   # the shortest AWS allows: the check waits for them to expire
}

cmd_scale_args() {
    local extra=""
    [ "$SCALE" != off ] && extra=" --bulk-request-rows $BULK_REQUEST_ROWS --rerun-after-bulk"   # off prints exactly what the workflow always passed
    echo "--bulk-rows $BULK_ROWS --projection-sizes $PROJECTION_SIZES$extra"
}

# The dedicated projection smoke: init, bulk load, each projection size, nothing else (smoke_checks.py --phase projection)
cmd_projection_args() {
    [ "$PROJECTION_RUN" = true ] || { echo "projection-args needs SMOKE_PROJECTION_RUN=true" >&2; exit 2; }
    preflight || exit 2
    local extra=""
    [ "$LOAD_STREAMS" = 1 ] || extra=" --load-streams $LOAD_STREAMS"
    [ -z "$INDEX_SHARDS" ] || extra="$extra --index-shards $INDEX_SHARDS"
    [ "$LOAD_SWEEP" != true ] || extra="$extra --load-sweep"   # the rows of each step are --bulk-rows; the sizes are not used
    echo "--phase projection --bulk-rows $BULK_ROWS --bulk-request-rows $BULK_REQUEST_ROWS --projection-sizes $PROJECTION_SIZES$extra"
}

cmd_scale_meta() {
    # a standing domain reports its own size (attach read it); otherwise the scale's table, as always
    if [ "$USE_EXISTING" = true ]; then
        # never the scale's table: with scale medium or large the table names a domain that was not created
        [ -n "${SMOKE_INSTANCE_TYPE:-}" ] && [ -n "${SMOKE_VOLUME_GB:-}" ] || { echo "scale-meta: the standing domain's size is unknown (run attach first)" >&2; exit 1; }
        INSTANCE_TYPE="$SMOKE_INSTANCE_TYPE"; VOLUME_GB="$SMOKE_VOLUME_GB"
    fi
    echo "--scale $REPORT_NAME --instance-type $INSTANCE_TYPE --volume-gb $VOLUME_GB"
}

# --engine-image <tag> when the run uses a published image (results.json engine_image), nothing when the workflow built it;
# --engine-heap <size> when SMOKE_ENGINE_HEAP is set (results.json engine_heap); --engine-budget name=value,... for a bulk
# load (results.json engine_budget, budget_overrides). Preflight has checked the format by then
cmd_image_args() {
    local out=""
    [ -z "$PUBLISHED_IMAGE" ] || out="--engine-image $PUBLISHED_IMAGE"
    [ -z "${SMOKE_ENGINE_HEAP:-}" ] || out="${out:+$out }--engine-heap $SMOKE_ENGINE_HEAP"
    local budget; budget="$(budget_overrides)"   # results.json engine_budget: the caps the engine ran under
    [ -z "$budget" ] || out="${out:+$out }--engine-budget ${budget// /,}"
    [ -z "$out" ] || echo "$out"
}

cmd_standing_args() {
    [ "$USE_EXISTING" = true ] || return 0
    echo "--standing-domain${SMOKE_STANDING_TEMPLATE:+ --standing-template $SMOKE_STANDING_TEMPLATE}"
}

cmd_cluster_args() {
    local out=""
    [ "$DATA_NODES" -gt 1 ] && out="--data-nodes $DATA_NODES"
    [ "$ZONE_AWARE" = true ] && out="$out --zone-aware"
    [ "$DEDICATED_MASTERS" = true ] && out="$out --dedicated-masters"
    echo "${out# }"
}

cmd_task_args() {
    [ "$TASKS" -gt 1 ] || return 0   # one task prints nothing: the checks run exactly as before
    local t urls=""
    for t in $(seq 1 "$TASKS"); do urls="${urls:+$urls,}http://localhost:$(task_port "$t")/fuse"; done
    echo "--balancer http://localhost:$BALANCER_PORT/fuse --tasks $urls"
}

cmd_restart_cmd() {
    if [ "$TASKS" -gt 1 ]; then
        # nginx resolves the engines' names when it starts: restart it after them
        echo "docker restart $(task_names | tr '\n' ' ')&& docker restart yangdb-smoke-lb"
    else
        echo "docker restart yangdb-smoke"
    fi
}

case "${1:-}" in
    scale-args) cmd_scale_args ;;
    scale-meta) cmd_scale_meta ;;
    projection-args) cmd_projection_args ;;
    preflight) preflight ;;
    cluster-config) cluster_config ;;
    cluster-args) cmd_cluster_args ;;
    task-args) cmd_task_args ;;
    task-names) task_names ;;
    restart-cmd) cmd_restart_cmd ;;
    refresh) cmd_refresh ;;
    renew) cmd_renew ;;
    standing-args) cmd_standing_args ;;
    image-args) cmd_image_args ;;
    attach) cmd_attach ;;
    domain-up) cmd_domain_up ;;
    domain-template) cmd_domain_template ;;
    domain-down) cmd_domain_down ;;
    create) cmd_create ;;
    fgac) cmd_fgac ;;
    assume) cmd_assume ;;
    engine) cmd_engine ;;
    *) sed -n '2,24p' "${BASH_SOURCE[0]}"; exit 2 ;;
esac
