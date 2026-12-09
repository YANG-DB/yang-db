#!/usr/bin/env bash
# Delete the smoke-test domain(s), then check they are gone. Safe to run when there is nothing to delete.
# Manual use (credentials of the deployer role, or any identity allowed es:DeleteDomain on yangdb-smoke-*):
#
#   AWS_REGION=us-east-2 docs/deploy/aws/smoke/teardown.sh            # every domain named yangdb-smoke-*
#   AWS_REGION=us-east-2 docs/deploy/aws/smoke/teardown.sh yangdb-smoke-2-19
#
# Only domains whose name starts with yangdb-smoke- are ever touched.
set -euo pipefail

REGION="${AWS_REGION:?set AWS_REGION, e.g. us-east-2}"
PREFIX="yangdb-smoke-"

run() { echo "+ $*"; "$@"; }

list_smoke() {
    aws opensearch list-domain-names --region "$REGION" \
        --query "DomainNames[?starts_with(DomainName, '${PREFIX}')].DomainName" --output text | tr '\t' '\n' | sed '/^$/d'
}

if [ "$#" -gt 0 ]; then
    names="$*"
else
    names="$(list_smoke)"
fi

if [ -z "$names" ]; then
    echo "No ${PREFIX}* domain exists in $REGION. Nothing to delete."
    exit 0
fi

for name in $names; do
    case "$name" in
        "${PREFIX}"*) ;;
        *) echo "Refusing to delete '$name': the name does not start with ${PREFIX}" >&2; exit 2 ;;
    esac
    run aws opensearch delete-domain --region "$REGION" --domain-name "$name" --query 'DomainStatus.DomainName' --output text || \
        echo "delete-domain failed for $name (already gone?); checking below"
done

# Deleting takes a few minutes: poll until the names are gone from the list, at most 30 minutes.
deadline=$((SECONDS + 1800))
while :; do
    left="$(list_smoke)"
    if [ -z "$left" ]; then
        echo "Verified: no ${PREFIX}* domain is left in $REGION."
        exit 0
    fi
    if [ "$SECONDS" -ge "$deadline" ]; then
        echo "STILL PRESENT after 30 minutes: $left. Delete it in the console, it costs money while it exists." >&2
        exit 1
    fi
    echo "waiting for deletion: $left"
    sleep 30
done
