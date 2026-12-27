#!/usr/bin/env bash
# Sourced by smoke.sh and ec2.sh (needs DEPLOYER_ROLE_ARN in the workflow): the deployer role's sign-in for work that outlasts its one-hour session.

# In the workflow: sign in as the deployer role again with a new GitHub OIDC token, through the AWS CLI's own web-identity
# provider, for the rest of this script. The AWS_* the workflow's sign-in step exported last an hour, and no step can be
# repeated while the checks step runs. The same role, audience and session name as that step, so IAM needs no change.
# Run by hand there is no OIDC: the caller's own credentials stay.
renew_deployer() {
    [ -n "${ACTIONS_ID_TOKEN_REQUEST_URL:-}" ] || return 0
    local token_file
    token_file="$(mktemp)" || return 1
    curl -sSf --retry 3 --max-time 30 -H @<(printf 'Authorization: bearer %s' "${ACTIONS_ID_TOKEN_REQUEST_TOKEN:-}") \
        "${ACTIONS_ID_TOKEN_REQUEST_URL}&audience=sts.amazonaws.com" | jq -er .value > "$token_file" \
        || { echo "no OIDC token from GitHub" >&2; return 1; }
    unset AWS_ACCESS_KEY_ID AWS_SECRET_ACCESS_KEY AWS_SESSION_TOKEN
    export AWS_WEB_IDENTITY_TOKEN_FILE="$token_file" AWS_ROLE_ARN="$DEPLOYER_ROLE_ARN" AWS_ROLE_SESSION_NAME=GitHubActions
}
