#!/usr/bin/env bash
# Sourced by smoke.sh and teardown.sh (needs REGION): tells the standing domain from a per-run smoke domain. Both are named
# yangdb-smoke-<something>, so the name cannot. spin-up (smoke.sh domain-up) puts the tag below on the domain it creates, and every place
# that sweeps yangdb-smoke-* skips a domain that has it. Reading a tag needs es:ListTags (docs/deploy/aws/smoke/README.md, "IAM": check).
STANDING_TAG_KEY=yangdb-standing

# Prints one word for the domain named $1: standing (tag set to true), plain (no such tag) or unknown (the tags could not be read:
# callers fail safe, they never treat unknown as plain unless the person named that exact domain).
domain_kind() {
    local account value
    account="$(aws sts get-caller-identity --query Account --output text 2>/dev/null)" || { echo unknown; return 0; }
    value="$(aws opensearch list-tags --region "$REGION" --arn "arn:aws:es:${REGION}:${account}:domain/$1" \
        --query "TagList[?Key=='${STANDING_TAG_KEY}'].Value" --output text 2>/dev/null)" || { echo unknown; return 0; }
    if [ "$value" = true ]; then echo standing; else echo plain; fi
}
