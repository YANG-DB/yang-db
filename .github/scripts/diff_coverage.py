#!/usr/bin/env python3
"""Diff-coverage gate (F37.2): coverage of the Java lines a PR changes, from the merged JaCoCo report.

    python3 .github/scripts/diff_coverage.py --base main          # CI: after coverage.sh, on a pull request
    python3 .github/scripts/diff_coverage.py --diff-file my.diff  # a saved `git diff -U0` instead of git

Fails (exit 1) when
  - the changed executable lines in src/main Java files are covered below --threshold percent (default 80), or
  - total line coverage is below the baseline in docs/coverage-badge.json on the base branch, minus --noise (0.1), or
  - a changed method above cyclomatic complexity --complex (15) has its changed lines covered below --complex-diff
    (90%): risk-weighted diff coverage (F37.6, see complexity.py). Untouched methods are never gated.
A change with no executable Java lines (docs, tests, comments, imports, deleted lines) passes the first check.
Prints a Markdown summary (uncovered changed lines per file) for $GITHUB_STEP_SUMMARY. Python stdlib only.
"""
import argparse, collections, json, re, subprocess, sys
import xml.etree.ElementTree as ET
import complexity

SRC = re.compile(r'(?:^|/)src/main/(?:java|kotlin)/(.+\.java)$')
HUNK = re.compile(r'^@@ -\d+(?:,\d+)? \+(\d+)(?:,(\d+))? @@')


def parse_diff(text):
    """{'pkg/Foo.java': {added line numbers}} for src/main Java files; the new path wins on a rename."""
    out, cur = collections.OrderedDict(), None
    for ln in text.splitlines():
        if ln.startswith('+++ '):
            path = ln[4:].strip()
            m = None if path == '/dev/null' else SRC.search(path[2:] if path[:2] in ('a/', 'b/') else path)
            cur = out.setdefault(m.group(1), set()) if m else None
        elif ln.startswith('--- '):
            cur = None
        elif cur is not None:
            h = HUNK.match(ln)
            if h:
                start, n = int(h.group(1)), int(h.group(2) if h.group(2) is not None else 1)
                cur.update(range(start, start + n))     # n == 0: only deleted lines, nothing added
    return out


def parse_report(path):
    """({'pkg/Foo.java': {line: covered?}}, total line coverage percent) from a JaCoCo XML report.
    A line counts as covered when it has any covered instruction (a partially covered branch line counts)."""
    root = ET.parse(path).getroot()
    lines = collections.defaultdict(dict)
    for pkg in root.iter('package'):
        for sf in pkg.findall('sourcefile'):
            d = lines[pkg.get('name') + '/' + sf.get('name')]
            for l in sf.findall('line'):
                d[int(l.get('nr'))] = int(l.get('ci')) > 0
    total = 0.0
    for c in root.findall('counter'):
        if c.get('type') == 'LINE':
            cov, mis = int(c.get('covered')), int(c.get('missed'))
            total = 100.0 * cov / max(cov + mis, 1)
    return lines, total


def measure(changed, report):
    """(covered, executable, {file: [uncovered lines]}); non-executable lines and unknown files are skipped."""
    cov = exe = 0
    missed = {}
    for f, nrs in changed.items():
        rep = report.get(f)
        if not rep:
            continue
        for n in sorted(nrs):
            if n in rep:
                exe += 1
                if rep[n]:
                    cov += 1
                else:
                    missed.setdefault(f, []).append(n)
    return cov, exe, missed


def badge_percent(text):
    return float(json.loads(text)['message'].rstrip('%'))


def run(diff_text, xml, baseline, threshold=80.0, noise=0.1, complex_above=complexity.COMPLEX,
        complex_diff=complexity.MIN_DIFF):
    """(ok, markdown summary)."""
    report, total = parse_report(xml)
    changed = parse_diff(diff_text)
    cov, exe, missed = measure(changed, report)
    allm, bad = complexity.risky(changed, complexity.parse_methods(xml), report, complex_above, complex_diff)
    pct = 100.0 * cov / exe if exe else 100.0
    ok_diff = exe == 0 or pct >= threshold
    ok_total = baseline is None or total >= baseline - noise
    md = ["### Diff coverage: " + ("no executable Java lines changed" if not exe else
          f"{pct:.1f}% ({cov} of {exe} changed lines)") + f", threshold {threshold:g}%: " + ("pass" if ok_diff else "FAIL")]
    md.append(f"\nTotal line coverage {total:.1f}%" + ("" if baseline is None else
              f", baseline on the base branch {baseline:.1f}% (noise {noise:g}): " + ("pass" if ok_total else "FAIL")))
    if missed:
        md.append("\nUncovered changed lines:\n")
        md += [f"- `{f}`: {', '.join(map(str, n))}" for f, n in sorted(missed.items())]
    return ok_diff and ok_total and not bad, "\n".join(md) + "\n" + complexity.risk_markdown(allm, bad, complex_above, complex_diff)


def git(*a):
    return subprocess.run(['git', *a], check=True, capture_output=True, text=True).stdout


def main():
    p = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    p.add_argument('--xml', default='coverage/coverage.xml')
    p.add_argument('--base', default='main', help='base branch; diffs origin/<base>...HEAD')
    p.add_argument('--diff-file', help='use this saved diff instead of git')
    p.add_argument('--baseline-file', help='coverage badge JSON instead of origin/<base>:docs/coverage-badge.json')
    p.add_argument('--threshold', type=float, default=80.0)
    p.add_argument('--noise', type=float, default=0.1)
    p.add_argument('--complex', type=float, default=complexity.COMPLEX, help='complexity above which a method is risky')
    p.add_argument('--complex-diff', type=float, default=complexity.MIN_DIFF)
    a = p.parse_args()
    diff = open(a.diff_file).read() if a.diff_file else git(
        'diff', '-U0', f'origin/{a.base}...HEAD', '--', '*/src/main/**/*.java')
    try:
        base = badge_percent(open(a.baseline_file).read() if a.baseline_file else
                             git('show', f'origin/{a.base}:docs/coverage-badge.json'))
    except Exception as e:                      # no baseline: the total check is skipped, and says so
        print(f"(no coverage baseline: {e.__class__.__name__}; total check skipped)", file=sys.stderr)
        base = None
    ok, md = run(diff, a.xml, base, a.threshold, a.noise, a.complex, a.complex_diff)
    print(md)
    return 0 if ok else 1


if __name__ == '__main__':
    sys.exit(main())
