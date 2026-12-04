#!/usr/bin/env bash
# Runs a command (a Maven build) and runs it again, up to 3 times, when it failed because Maven Central couldn't be
# reached: HTTP 429 / 5xx, "Network is unreachable", a timeout. Maven's own retry handler doesn't retry a refused or
# unreachable connection. A build or test failure is not retried (it fails on the first run).
# Usage (MVN holds the mvn command and its options): bash .github/scripts/mvn_retry.sh clean test
set -u
: "${MVN:?MVN must hold the mvn command}"
log=$(mktemp)
for attempt in 1 2 3; do
  $MVN "$@" 2>&1 | tee "$log"
  status=${PIPESTATUS[0]}
  [ "$status" -eq 0 ] && exit 0
  if ! grep -qE 'Could not transfer artifact|Could not resolve (dependencies|artifact)|plugin .* could not be resolved|Network is unreachable|Too Many Requests|Connection (timed out|reset)|Read timed out|Unknown host|status code: (429|5[0-9][0-9])' "$log"; then
    exit "$status"
  fi
  if [ "$attempt" -lt 3 ]; then
    echo "::warning::Maven could not download from Maven Central (attempt $attempt of 3); trying again in 60 s"
    sleep 60
  fi
done
exit "$status"
