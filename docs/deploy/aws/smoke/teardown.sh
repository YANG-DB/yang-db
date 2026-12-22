#!/usr/bin/env bash
# Delete the smoke-test domain(s), then check they are gone. Safe to run when there is nothing to delete.
# Manual use (credentials of the deployer role, or any identity allowed es:DeleteDomain on yangdb-smoke-*):
#
#   AWS_REGION=us-east-2 docs/deploy/aws/smoke/teardown.sh            # every domain named yangdb-smoke-* that is not the standing domain
#   AWS_REGION=us-east-2 docs/deploy/aws/smoke/teardown.sh yangdb-smoke-2-19
#
# Only domains whose name starts with yangdb-smoke- are ever touched, and never one tagged yangdb-standing=true (the standing domain,
# which the aws-domain-down workflow deletes). The tag is read with es:ListTags; if it cannot be read, a domain found by the sweep is
# skipped (and the exit code is 1), and only a domain whose exact name you gave is deleted.
set -euo pipefail

REGION="${AWS_REGION:?set AWS_REGION, e.g. us-east-2}"
PREFIX="yangdb-smoke-"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=/dev/null
. "$HERE/standing.sh"

# A domain this run did not create is never deleted. With use_existing_domain nothing is deleted. In the workflow, only
# SMOKE_DOMAIN_CREATED=1 (set by smoke.sh create, never by attach) lets this script delete anything. Checked before any aws call.
if [ "${SMOKE_USE_EXISTING_DOMAIN:-false}" = true ]; then
    echo "use_existing_domain: the standing domain is not this run's to delete. Nothing deleted."
    exit 0
fi
if [ "${GITHUB_ACTIONS:-}" = true ] && [ "${SMOKE_DOMAIN_CREATED:-}" != 1 ]; then
    echo "This run did not create a domain (SMOKE_DOMAIN_CREATED is not 1). Nothing deleted."
    exit 0
fi

run() { echo "+ $*"; "$@"; }

list_smoke() {
    aws opensearch list-domain-names --region "$REGION" \
        --query "DomainNames[?starts_with(DomainName, '${PREFIX}')].DomainName" --output text | tr '\t' '\n' | sed '/^$/d'
}

named=0
if [ "$#" -gt 0 ]; then
    names="$*"
    named=1
else
    names="$(list_smoke)"
fi

if [ -z "$names" ]; then
    echo "No ${PREFIX}* domain exists in $REGION. Nothing to delete."
    exit 0
fi

deleted="" unreadable=0
for name in $names; do
    case "$name" in
        "${PREFIX}"*) ;;
        *) echo "Refusing to delete '$name': the name does not start with ${PREFIX}" >&2; exit 2 ;;
    esac
    case "$(domain_kind "$name")" in
        standing)
            echo "Skipping $name: it is tagged ${STANDING_TAG_KEY}=true, the standing domain. Tear it down with the aws-domain-down workflow."
            continue ;;
        plain) ;;
        *)
            if [ "$named" = 0 ]; then
                echo "Skipping $name: its tags cannot be read (es:ListTags), so it cannot be told from the standing domain. Name it on the command line to delete it." >&2
                unreadable=1
                continue
            fi ;;
    esac
    deleted="$deleted $name"
    run aws opensearch delete-domain --region "$REGION" --domain-name "$name" --query 'DomainStatus.DomainName' --output text || \
        echo "delete-domain failed for $name (already gone?); checking below"
done

if [ -z "$deleted" ]; then
    echo "Nothing was deleted."
    exit "$unreadable"
fi

# Deleting takes a few minutes: poll until the deleted names are gone from the list, at most 30 minutes.
deadline=$((SECONDS + 1800))
while :; do
    left="" current="$(list_smoke)"
    for d in $deleted; do
        if printf '%s\n' "$current" | grep -Fx -- "$d" > /dev/null; then left="$left $d"; fi
    done
    if [ -z "$left" ]; then
        echo "Verified: no ${PREFIX}* domain deleted here is left in $REGION."
        exit "$unreadable"
    fi
    if [ "$SECONDS" -ge "$deadline" ]; then
        echo "STILL PRESENT after 30 minutes:$left. Delete it in the console, it costs money while it exists." >&2
        exit 1
    fi
    echo "waiting for deletion:$left"
    sleep 30
done
