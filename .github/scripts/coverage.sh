#!/usr/bin/env bash
# Line coverage of the tests that just ran (`mvn test`), across all modules.
#
# Each module's test JVM runs the JaCoCo agent (root pom: prepare-agent fills @{surefireArgLine}) and writes
# <module>/target/coverage-reports/jacoco-ut.exec. Per-module reports only count a module's classes against its own
# tests; this script merges every exec file and reports it against the classes of every module, so code that one
# module's tests exercise in another module counts too.
#
# Output: coverage/coverage.xml, coverage/html/, coverage/coverage.json ({"line": 61.2, ...}) and, on stdout, a
# Markdown summary for $GITHUB_STEP_SUMMARY.
set -euo pipefail

JACOCO_VERSION=$(mvn -q -B -ntp help:evaluate -Dexpression=jacoco-maven-plugin.version -DforceStdout)
CLI=target/jacoco-cli/org.jacoco.cli-${JACOCO_VERSION}-nodeps.jar
if [ ! -f "$CLI" ]; then
  mvn -q -B -ntp dependency:copy -Dartifact="org.jacoco:org.jacoco.cli:${JACOCO_VERSION}:jar:nodeps" \
    -DoutputDirectory=target/jacoco-cli >&2
fi

# Core modules only: examples/ and distribution/ aren't part of `mvn test`'s default build.
execs=(); classes=()   # (no mapfile: macOS ships bash 3.2)
while IFS= read -r f; do execs+=("$f"); done < <(find . -path ./examples -prune -o -path ./distribution -prune \
  -o -path ./.claude -prune -o -path '*/target/coverage-reports/jacoco-ut.exec' -print)
while IFS= read -r d; do classes+=("$d"); done < <(find . -path ./examples -prune -o -path ./distribution -prune \
  -o -path ./.claude -prune -o -path '*/target/classes' -type d -print)
[ "${#execs[@]}" -gt 0 ] || { echo "no jacoco-ut.exec files: did the tests run with the JaCoCo agent?" >&2; exit 1; }

args=()
for c in "${classes[@]}"; do
  args+=(--classfiles "$c")
  src="${c%/target/classes}/src/main/java"
  if [ -d "$src" ]; then args+=(--sourcefiles "$src"); fi
done

mkdir -p coverage
java -jar "$CLI" report "${execs[@]}" "${args[@]}" --name "YANG-DB" \
  --xml coverage/coverage.xml --html coverage/html >&2

python3 - "${#execs[@]}" "${#classes[@]}" <<'EOF'
import json, sys, xml.etree.ElementTree as ET
root = ET.parse('coverage/coverage.xml').getroot()
pct = {}
rows = []
for c in root.findall('counter'):                      # report-level totals
    covered, missed = int(c.get('covered')), int(c.get('missed'))
    pct[c.get('type').lower()] = round(100 * covered / max(covered + missed, 1), 1)
    rows.append((c.get('type').capitalize(), covered, covered + missed))
json.dump(pct, open('coverage/coverage.json', 'w'), indent=2)
print(f"### Coverage: {pct.get('line', 0)}% of lines")
print(f"\nUnit and integration tests, {sys.argv[1]} modules' test runs merged over {sys.argv[2]} modules' classes.\n")
print("| Counter | Covered | Total | % |\n|---|---:|---:|---:|")
for name, cov, tot in rows:
    print(f"| {name} | {cov:,} | {tot:,} | {100 * cov / max(tot, 1):.1f} |")
EOF
