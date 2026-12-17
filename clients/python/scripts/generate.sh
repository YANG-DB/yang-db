#!/usr/bin/env bash
# Regenerate src/yangdb/_generated/ from the served OpenAPI spec. One command, same output on every machine.
#   pip install "openapi-python-client==0.30.0"   (or: pip install -e "clients/python[generate]")
#   clients/python/scripts/generate.sh [spec.json]
# The optional argument replaces the spec (used by the drift-check test); the default is the distribution's spec.
set -euo pipefail

here="$(cd "$(dirname "$0")/.." && pwd)"
repo="$(cd "$here/../.." && pwd)"
spec="${1:-$repo/distribution/resources/assembly/Dragons/public/assets/swagger/openapi.json}"
out="${YANGDB_GENERATED_OUT:-$here/src/yangdb/_generated}"

want="0.30.0"
have="$(openapi-python-client --version 2>/dev/null | awk '{print $NF}')"
if [ "$have" != "$want" ]; then
    echo "openapi-python-client $want is required, found '${have:-none}'" >&2
    exit 2
fi

openapi-python-client generate --path "$spec" --config "$here/openapi-python-client.yml" \
    --meta none --output-path "$out" --overwrite
