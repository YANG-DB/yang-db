#!/usr/bin/env bash
# The engine-on-EC2 smoke (workflow .github/workflows/aws-engine-ec2-smoke.yml): ONE EC2 instance runs the engine container and the load and
# projection phase of smoke_checks.py against the standing domain. The GitHub runner only launches it, asks it how far it is, brings the results
# back and terminates it. Runbook: README.md, "The engine on EC2".
#
#   ec2.sh preflight    check the inputs and the environment secrets (smoke.sh preflight, then this script's own). No AWS call
#   ec2.sh launch       start the instance (refuses while another one of this smoke is live) and wait until SSM reaches it
#   ec2.sh start        fetch this commit's scripts on the instance and start `ec2.sh on-instance` there as a systemd unit
#   ec2.sh wait first|last  wait until the run on the instance ends. When WAIT_MINUTES are over: `first` with SMOKE_EC2_LONG_RUN=true moves the
#                       instance's shutdown timer and hands over to the workflow's second job; anything else fails
#   ec2.sh collect      bring results.json, the summary and the masked log tails back; fails when the run on the instance failed
#   ec2.sh terminate    terminate every instance of this workflow run and wait until none is left. Safe to repeat
#   ec2.sh on-instance  (on the instance) install, start the engine, run the phase
#
# Two things end the instance: `terminate` in an always() step, and its own `shutdown -h` timer, set by the first line of its user data, which
# terminates it (InstanceInitiatedShutdownBehavior=terminate) when the runner is gone.
# No identifier is printed: each is masked first, and a failed AWS call shows only its error code (aws_call).
#
# Settings (environment): AWS_REGION, DEPLOYER_ROLE_ARN, GITHUB_RUN_ID, GITHUB_SHA, the SMOKE_* settings of smoke.sh, and
#   SMOKE_EC2_INSTANCE_TYPE   one of INSTANCE_TYPES
#   SMOKE_EC2_PROFILE, SMOKE_EC2_SUBNET, SMOKE_EC2_SG   the instance profile's name, the subnet and the security group (environment secrets)
#   SMOKE_EC2_LONG_RUN        true: the run may outlast one job (wait first)
#   SMOKE_LOAD_STREAMS, SMOKE_INDEX_SHARDS, SMOKE_LOAD_SWEEP   parallel load streams, primary shards, the load sweep (smoke.sh; checked by its preflight)
#   SMOKE_SLICE_TEST          true: after a normal run that passed, slice_test.py on the same rows (at most SLICE_TEST_MAX_ROWS)
#   SMOKE_AGG_ROWS            with SMOKE_AGG_BENCH: the rows agg_bench loads (empty: SMOKE_PROJECTION_ROWS, as before). Its ids start above the load's
#   SMOKE_AGG_BENCH           true: after a normal run that passed (and the slice test, if on), agg_bench.py with SMOKE_PROJECTION_ROWS generated rows
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REGION="${AWS_REGION:?set AWS_REGION, e.g. us-east-2}"
# shellcheck source=/dev/null
. "$HERE/deployer.sh"
INSTANCE_TYPES="c7g.xlarge c7g.2xlarge c7g.4xlarge m7g.xlarge m7g.2xlarge m7g.4xlarge r7g.xlarge r7g.2xlarge r7g.4xlarge"
AMI_PARAMETER=/aws/service/ami-amazon-linux-latest/al2023-ami-kernel-default-arm64
PURPOSE=yangdb-smoke-ec2          # the tags purpose and Name; the deployer role may only touch instances that carry it
WORK=/opt/yangdb-smoke            # on the instance
# The workflow's jobs stop at 355 minutes. WAIT_MINUTES leaves the rest of the job for the steps before and after the wait
WAIT_MINUTES=315
DEADMAN_MINUTES=350               # from boot: about the end of the first job
HANDOVER_DEADMAN_MINUTES=420      # from the handover: the second job's wait and up to about 90 minutes until a person approves it
POLL_SECONDS="${SMOKE_EC2_POLL_SECONDS:-60}"
CHUNK=20000                       # characters per SSM answer (get-command-invocation returns at most 24,000)
MAX_CHUNKS=20
SLICE_TEST_MAX_ROWS=10000000      # its 25 runs each copy every row
AGG_DEFAULT_MAX_ROWS=100000000      # agg_bench takes scale_rows as its own row count only up to this many; above, agg_rows must be set

# An aws call whose failure prints the error code and the operation only: the whole message can name the account, a role or an instance.
aws_call() {
    local err rc=0
    err="$(mktemp)"
    aws "$@" --region "$REGION" 2> "$err" || rc=$?
    [ "$rc" = 0 ] || echo "aws $1 $2 failed: $(grep -oE '\([A-Za-z.]+\) when calling the [A-Za-z]+ operation' "$err" || echo 'no AWS error code')" >&2
    rm -f "$err"
    return "$rc"
}

# A new hour of the deployer role, as plain credentials: GitHub's token is only good for a few minutes, less than some of the loops below.
sign_in() {
    local session
    renew_deployer || return 1
    [ -n "${AWS_WEB_IDENTITY_TOKEN_FILE:-}" ] || return 0   # by hand: the caller's own credentials
    session="$(aws configure export-credentials --format env 2> /dev/null)" || { echo "the deployer role's sign-in was refused" >&2; return 1; }
    eval "$session"
}

# The live instances (everything but terminated) with the tag $1=$2, one per line. A failed call is a failure, never "none".
live_instances() {
    local ids
    ids="$(aws_call ec2 describe-instances --filters "Name=tag:$1,Values=$2" "Name=instance-state-name,Values=pending,running,shutting-down,stopping,stopped" \
        --query 'Reservations[].Instances[].InstanceId' --output text)" || return 1
    echo "$ids" | tr -s '[:space:]' '\n' | sed '/^$/d'
}

# The one instance of this workflow run, in $ID, masked. The second job finds it the same way. One failed call must not end a run of hours.
find_instance() {
    local i
    for i in 1 2 3 4 5; do
        if ID="$(live_instances yangdb-smoke-run "$GITHUB_RUN_ID")"; then break; fi
        [ "$i" -lt 5 ] || return 1
        sleep "$POLL_SECONDS"
        sign_in || true
    done
    [ -n "$ID" ] || { echo "no live instance of this run: it was terminated, or its shutdown timer ended it" >&2; return 1; }
    echo "::add-mask::$ID"
}

# Runs shell text on the instance through SSM and prints its stdout (at most 24,000 characters); a failure prints its masked stderr.
on_instance() {
    local command status i
    command="$(aws_call ssm send-command --instance-ids "$ID" --document-name AWS-RunShellScript \
        --parameters "$(jq -n --arg c "$1" '{commands: [$c], executionTimeout: ["300"]}')" --query Command.CommandId --output text)" || return 1
    answer() { aws_call ssm get-command-invocation --command-id "$command" --instance-id "$ID" --query "$1" --output text; }
    for i in $(seq 1 100); do
        sleep "$((POLL_SECONDS < 3 ? POLL_SECONDS : 3))"
        # right after send-command the invocation may not exist yet
        status="$(answer Status 2>/dev/null)" || status=Pending
        case "$status" in
            Pending|InProgress|Delayed) ;;
            Success) answer StandardOutputContent; return ;;
            *) break ;;
        esac
    done
    echo "a command on the instance ended as $status after $i checks" >&2
    answer StandardErrorContent | python3 "$HERE/log_tail.py" --last 20 --errors 5 >&2
    return 1
}

cmd_preflight() {
    local bad=0
    problem() { echo "refused: $*" >&2; bad=1; }
    bash "$HERE/smoke.sh" preflight || bad=1
    [ -n "${SMOKE_ENGINE_IMAGE:-}" ] || problem "engine_image is empty: this workflow builds nothing, the instance pulls a published release image"
    case " $INSTANCE_TYPES " in
        *" ${SMOKE_EC2_INSTANCE_TYPE:-none} "*) ;;
        *) problem "instance_type must be one of: $INSTANCE_TYPES" ;;
    esac
    [[ "${SMOKE_SLICE_TEST:-false}" =~ ^(true|false)$ ]] || problem "slice_test must be true or false"
    if [ "${SMOKE_SLICE_TEST:-false}" = true ] && [[ "${SMOKE_PROJECTION_ROWS:-}" =~ ^[0-9]+$ ]] && [ "$SMOKE_PROJECTION_ROWS" -gt "$SLICE_TEST_MAX_ROWS" ]; then
        problem "slice_test copies every row 25 times: scale_rows must be at most $SLICE_TEST_MAX_ROWS"
    fi
    [[ "${SMOKE_AGG_BENCH:-false}" =~ ^(true|false)$ ]] || problem "agg_bench must be true or false"
    [[ -z "${SMOKE_AGG_ROWS:-}" || "${SMOKE_AGG_ROWS:-}" =~ ^[1-9][0-9]{0,11}$ ]] || problem "agg_rows must be empty or a positive whole number, not '${SMOKE_AGG_ROWS:-}'"
    if [ "${SMOKE_AGG_BENCH:-false}" = true ] && [ -z "${SMOKE_AGG_ROWS:-}" ] && [[ "${SMOKE_PROJECTION_ROWS:-}" =~ ^[0-9]+$ ]] && [ "${#SMOKE_PROJECTION_ROWS}" -le 12 ] \
        && [ "$SMOKE_PROJECTION_ROWS" -gt "$AGG_DEFAULT_MAX_ROWS" ]; then
        problem "agg_bench would load scale_rows ($SMOKE_PROJECTION_ROWS) more rows of its own, a second copy of the data: set agg_rows (at most $AGG_DEFAULT_MAX_ROWS is taken from scale_rows)"
    fi
    if [ "${SMOKE_AGG_BENCH:-false}" = true ] && ! [[ "${SMOKE_PROJECTION_ROWS:-}" =~ ^[0-9]+$ ]]; then
        problem "agg_bench loads scale_rows generated rows of its own: scale_rows must be a whole number"
    fi
    # the values are never printed, only the secret's name
    [[ "${SMOKE_EC2_PROFILE:-}" =~ ^[A-Za-z0-9+=,.@_-]+$ ]] || problem "the environment secret AWS_SMOKE_EC2_PROFILE is missing or is not an instance profile name (the name, not the ARN)"
    [[ "${SMOKE_EC2_SUBNET:-}" =~ ^subnet-[0-9a-f]+$ ]] || problem "the environment secret AWS_SMOKE_EC2_SUBNET is missing or is not a subnet id"
    [[ "${SMOKE_EC2_SG:-}" =~ ^sg-[0-9a-f]+$ ]] || problem "the environment secret AWS_SMOKE_EC2_SG is missing or is not a security group id"
    return $((bad * 2))
}

cmd_launch() {
    cmd_preflight || exit 2
    local live ami i
    live="$(live_instances purpose "$PURPOSE")" || exit 1
    [ -z "$live" ] || { echo "refused: an instance of this smoke is still live. Look at it, then terminate it (README.md, \"The engine on EC2\")." >&2; exit 1; }
    ami="$(aws_call ssm get-parameter --name "$AMI_PARAMETER" --query Parameter.Value --output text)" || exit 1
    # before the call: a launch that is cut off half-way is still looked for by terminate
    echo "SMOKE_EC2_LAUNCHED=1" >> "$GITHUB_ENV"
    # hop limit 2: the engine reads the instance profile's credentials from inside its container
    ID="$(aws_call ec2 run-instances --count 1 --client-token "$PURPOSE-$GITHUB_RUN_ID-${GITHUB_RUN_ATTEMPT:-1}" \
        --image-id "$ami" --instance-type "$SMOKE_EC2_INSTANCE_TYPE" --iam-instance-profile "Name=$SMOKE_EC2_PROFILE" \
        --network-interfaces "DeviceIndex=0,SubnetId=$SMOKE_EC2_SUBNET,Groups=$SMOKE_EC2_SG,AssociatePublicIpAddress=true,DeleteOnTermination=true" \
        --metadata-options HttpTokens=required,HttpPutResponseHopLimit=2 \
        --block-device-mappings 'DeviceName=/dev/xvda,Ebs={VolumeSize=30,VolumeType=gp3,Encrypted=true,DeleteOnTermination=true}' \
        --instance-initiated-shutdown-behavior terminate \
        --user-data "$(printf '#!/bin/bash\nshutdown -h +%s\n' "$DEADMAN_MINUTES")" \
        --tag-specifications "ResourceType=instance,Tags=[{Key=Name,Value=$PURPOSE},{Key=purpose,Value=$PURPOSE},{Key=yangdb-smoke-run,Value=$GITHUB_RUN_ID}]" \
        --query 'Instances[0].InstanceId' --output text)" || exit 1
    echo "::add-mask::$ID"
    echo "launched one $SMOKE_EC2_INSTANCE_TYPE; it shuts itself down $DEADMAN_MINUTES minutes after boot"
    for i in $(seq 1 60); do
        if [ "$(aws_call ssm describe-instance-information --filters "Key=InstanceIds,Values=$ID" --query 'InstanceInformationList[0].PingStatus' --output text)" = Online ]; then
            echo "SSM reaches the instance"
            return 0
        fi
        sleep "$((POLL_SECONDS < 10 ? POLL_SECONDS : 10))"
    done
    echo "SSM did not reach the instance in 10 minutes: check that the profile's role has AmazonSSMManagedInstanceCore and that the subnet has a route to the internet" >&2
    exit 1
}

cmd_start() {
    find_instance || exit 1
    local args part settings="" name
    # the same arguments as the projection smoke, under the results' own name (argparse: the last --scale wins)
    args=""
    for part in projection-args scale-meta standing-args image-args cluster-args; do
        part="$(bash "$HERE/smoke.sh" "$part")" || exit 1   # one at a time: a failed one must not leave its arguments out
        args="$args$part "
    done
    args="$args--scale ec2 --engine-host $SMOKE_EC2_INSTANCE_TYPE"
    export SMOKE_CHECK_ARGS="$args" SMOKE_INSTANCE_PROFILE=true
    for name in AWS_REGION OPENSEARCH_VERSION SMOKE_ENDPOINT SMOKE_ENGINE_IMAGE SMOKE_ENGINE_HEAP SMOKE_PROJECTION_RUN SMOKE_PROJECTION_ROWS \
        SMOKE_USE_EXISTING_DOMAIN SMOKE_INSTANCE_PROFILE SMOKE_CHECK_ARGS SMOKE_LOAD_STREAMS SMOKE_INDEX_SHARDS SMOKE_LOAD_SWEEP; do
        settings="$settings $(printf -- '--setenv=%s=%q' "$name" "${!name:-}")"
    done
    [ "${SMOKE_SLICE_TEST:-false}" != true ] || settings="$settings --setenv=SMOKE_SLICE_TEST=true"
    [ "${SMOKE_AGG_BENCH:-false}" != true ] || settings="$settings --setenv=SMOKE_AGG_BENCH=true --setenv=SMOKE_AGG_ROWS=$(printf '%q' "${SMOKE_AGG_ROWS:-}")"
    # the repository is public: the scripts of exactly this commit, no credential. No timer, no run.
    on_instance "set -eu
for i in \$(seq 1 60); do [ ! -e /run/systemd/shutdown/scheduled ] || break; sleep 1; done
[ -e /run/systemd/shutdown/scheduled ] || { echo 'the shutdown timer is not set' >&2; exit 1; }
mkdir -p $WORK/repo && cd $WORK/repo
curl -sSfL --retry 3 https://codeload.github.com/YANG-DB/yang-db/tar.gz/$GITHUB_SHA | tar xz --strip-components=1 --wildcards '*/docs/deploy/aws/*' '*/docker/e2e/*' '*/distribution/resources/assembly/Dragons/ontology/*' '*/distribution/resources/assembly/Dragons/indexProvider/*'
echo starting > $WORK/state
systemd-run --unit=yangdb-smoke --collect$settings bash $WORK/repo/docs/deploy/aws/smoke/ec2.sh on-instance" > /dev/null || exit 1
    echo "the run started on the instance: $args"
}

cmd_wait() {
    local window="${1:?first or last}" deadline=$((SECONDS + WAIT_MINUTES * 60)) misses=0 state last=""
    find_instance || exit 1
    while :; do
        # a job of several hours outlasts the deployer's session: signed in again for each question
        if sign_in && state="$(on_instance "systemctl is-active yangdb-smoke || true; cat $WORK/state")"; then
            misses=0
            state="$(echo "$state" | tr -s '[:space:]' ' ')"   # "<unit state> <running <step> | done <exit code>>"
            [ "$state" = "$last" ] || echo "$(date -u +%H:%M:%S) $state"
            last="$state"
            case "$state" in
                *" done "*) return 0 ;;
                active\ *|activating\ *) ;;
                *) echo "the run on the instance stopped without an exit code" >&2; return 1 ;;
            esac
        else
            misses=$((misses + 1))
            [ "$misses" -lt 15 ] || { echo "the instance did not answer 15 times in a row" >&2; return 1; }
        fi
        [ "$SECONDS" -lt "$deadline" ] || break
        sleep "$POLL_SECONDS"
    done
    if [ "$window" = first ] && [ "${SMOKE_EC2_LONG_RUN:-false}" = true ]; then
        for misses in 1 2 3 4 5; do
            if on_instance "shutdown -h +$HANDOVER_DEADMAN_MINUTES" > /dev/null; then break; fi
            [ "$misses" -lt 5 ] || return 1
            sleep "$POLL_SECONDS"
        done
        echo "SMOKE_EC2_HANDOVER=true" >> "$GITHUB_ENV"
        echo "handover=true" >> "$GITHUB_OUTPUT"
        echo "still running after $WAIT_MINUTES minutes: the second job goes on once a person approves it; without it the instance ends itself in $HANDOVER_DEADMAN_MINUTES minutes"
        return 0
    fi
    echo "the run did not end in $WAIT_MINUTES minutes" >&2
    return 1
}

# A file of the instance, gzipped and in base64 pieces that fit an SSM answer; the checksum shows a lost or cut piece.
fetch() {
    local remote="$1" out="$2" head size sum i encoded=""
    head="$(on_instance "set -eu; cd $WORK; [ -f $remote ]; gzip -9nc $remote | base64 -w0 > $remote.b64; echo \$(wc -c < $remote.b64) \$(sha256sum < $remote)")" || return 1
    read -r size sum _ <<< "$head"
    [ "$size" -le $((CHUNK * MAX_CHUNKS)) ] || { echo "$out is too large to bring back ($size characters)" >&2; return 1; }
    for ((i = 0; i * CHUNK < size; i++)); do
        encoded="$encoded$(on_instance "tail -c +$((i * CHUNK + 1)) $WORK/$remote.b64 | head -c $CHUNK")" || return 1
    done
    printf '%s' "$encoded" | base64 -d | gzip -d > "$out.part" || return 1
    [ "$(sha256sum < "$out.part" | cut -d' ' -f1)" = "$sum" ] || { echo "$out arrived damaged" >&2; return 1; }
    mv "$out.part" "$out"
}

cmd_collect() {
    find_instance || exit 1
    local bad=0 state
    # masked on the instance: the artifacts and the run page are public. log_tail.py knows the endpoint's and an ARN's form, not an instance id's
    on_instance "cd $WORK
masked() { python3 repo/docs/deploy/aws/smoke/log_tail.py \"\$@\" | sed 's/i-[0-9a-f]\{8,\}/[removed]/g'; }
masked --last 400 < run.log > run.tail
docker logs yangdb-smoke 2>&1 | masked --last 400 > engine.tail
[ ! -f summary.md ] || masked --all < summary.md > summary.masked" > /dev/null || bad=1
    fetch run.tail ec2-run.log || bad=1
    fetch engine.tail engine.log || bad=1
    if fetch summary.masked ec2-summary.md; then cat ec2-summary.md >> "$GITHUB_STEP_SUMMARY"; else bad=1; fi
    fetch results.json results.json || bad=1
    state="$(on_instance "cat $WORK/state")" || bad=1
    [ "$state" = "done 0" ] || { echo "the run on the instance ended as: $state (ec2-run.log in the artifact aws-engine-ec2-smoke-logs)" >&2; bad=1; }
    return "$bad"
}

cmd_terminate() {
    local ids i seen=0
    for i in $(seq 1 60); do
        if ids="$(live_instances yangdb-smoke-run "$GITHUB_RUN_ID")"; then
            if [ -n "$ids" ]; then
                seen=1
                # shellcheck disable=SC2086 # one word per instance
                printf '::add-mask::%s\n' $ids
                # shellcheck disable=SC2086
                aws_call ec2 terminate-instances --instance-ids $ids --query 'TerminatingInstances[].CurrentState.Name' --output text || true
            elif [ "$seen" = 1 ] || [ -z "${SMOKE_EC2_LAUNCHED:-}" ] || [ "$i" -ge 7 ]; then
                # launched but never seen: a new instance can be missing from the listing for a moment, so it is asked for a minute
                echo "Verified: no instance of this run is left"
                return 0
            fi
        fi
        sleep "$((POLL_SECONDS < 10 ? POLL_SECONDS : 10))"
    done
    echo "NOT VERIFIED: an instance of this run may still be live. Terminate instances tagged purpose=$PURPOSE in the EC2 console. Its own shutdown timer ends it at the latest." >&2
    exit 1
}

# agg_bench's row count and where its ids start: its own count (agg_rows, default the load's), ids above every id of the load (a load sweep, built
# separately, stores four times the rows: SMOKE_LOAD_SWEEP). No AWS call.
cmd_agg_args() {
    local load_rows="${SMOKE_PROJECTION_ROWS:?}"
    [ "${SMOKE_LOAD_SWEEP:-false}" != true ] || load_rows=$((load_rows * 4))
    echo "--rows ${SMOKE_AGG_ROWS:-$SMOKE_PROJECTION_ROWS} --load-rows $load_rows"
}

cmd_on_instance() {
    cd "$WORK"
    exec > run.log 2>&1
    trap 'echo "done $?" > state' EXIT
    trap 'exit 143' TERM            # stopped from outside (an out-of-memory kill stops the unit): never "done 0"
    export PYTHONUNBUFFERED=1       # the rows so far are in run.log when the run is cut off
    echo "running install" > state
    dnf install -y docker python3.12 python3.12-pip
    python3.12 -m venv venv
    venv/bin/pip install --quiet botocore==1.44.22
    systemctl start docker
    docker pull --quiet "$SMOKE_ENGINE_IMAGE"
    echo "running engine" > state
    bash "$HERE/smoke.sh" engine
    echo "running checks" > state
    # shellcheck disable=SC2086 # the arguments smoke.sh printed, one word each
    venv/bin/python "$HERE/smoke_checks.py" --endpoint "$SMOKE_ENDPOINT" --version "$OPENSEARCH_VERSION" $SMOKE_CHECK_ARGS \
        --results-json results.json --summary summary.md
    if [ "${SMOKE_SLICE_TEST:-false}" = true ]; then
        echo "running slice-test" > state
        venv/bin/python "$HERE/slice_test.py" --endpoint "$SMOKE_ENDPOINT" --split-phases --results-json results.json --summary summary.md
    fi
    if [ "${SMOKE_AGG_BENCH:-false}" = true ]; then
        echo "running agg-bench" > state
        # shellcheck disable=SC2046 # the arguments agg-args printed, one word each
        venv/bin/python "$HERE/agg_bench.py" --endpoint "$SMOKE_ENDPOINT" $(cmd_agg_args) --results-json results.json --summary summary.md
    fi
}

case "${1:-}" in launch|start|wait|collect|terminate) sign_in || echo "going on with the credentials of the sign-in step" >&2 ;; esac
case "${1:-}" in
    preflight) cmd_preflight ;;
    launch) cmd_launch ;;
    start) cmd_start ;;
    wait) cmd_wait "${2:-}" ;;
    collect) cmd_collect ;;
    terminate) cmd_terminate ;;
    on-instance) cmd_on_instance ;;
    agg-args) cmd_agg_args ;;
    *) sed -n '2,17p' "${BASH_SOURCE[0]}"; exit 2 ;;
esac
