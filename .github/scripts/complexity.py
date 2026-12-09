#!/usr/bin/env python3
"""Complexity-aware gates (F37.6), from the cyclomatic complexity JaCoCo already reports per method.

    python3 .github/scripts/complexity.py touched Foo.java Bar.java   # estimate-card input: complexity of methods
    python3 .github/scripts/complexity.py touched --base main         #   ... or of the methods the branch changes
    python3 .github/scripts/complexity.py rank --since "12 months ago" --top 30   # backfill ranking for F37.4

Both read coverage/coverage.xml (coverage.sh output, or the `coverage` artifact of a CI run on main).
diff_coverage.py imports `risky` for the risk-weighted diff check.

A method's extent is not in the XML, only its first line, so a line belongs to the method with the greatest start
line at or before it, in the same source file. Lambdas and inner classes in the same file blur that (a line after a
lambda in its enclosing method is credited to the lambda). Treat the numbers as a guide, not an audit. Stdlib only.
"""
import argparse, bisect, collections, re, subprocess, sys
import xml.etree.ElementTree as ET

COMPLEX = 15        # a changed method above this is "complex": estimate card moves to Opus, diff coverage needs MIN_DIFF
MIN_DIFF = 90.0     # percent of a complex changed method's changed lines that must be covered (F37.2 baseline is 80)
SRC = re.compile(r'(?:^|/)src/main/(?:java|kotlin)/(.+\.java)$')


def counter(el, kind):
    c = next((c for c in el.findall('counter') if c.get('type') == kind), None)
    return (int(c.get('covered')), int(c.get('missed'))) if c is not None else (0, 0)


def parse_methods(path):
    """{'pkg/Foo.java': [(start line, 'Class.method', complexity, lines covered, lines missed)]} sorted by line."""
    out = collections.defaultdict(list)
    for pkg in ET.parse(path).getroot().iter('package'):
        for cl in pkg.findall('class'):
            f = pkg.get('name') + '/' + cl.get('sourcefilename', '')
            cname = cl.get('name').rsplit('/', 1)[-1]
            for m in cl.findall('method'):
                if m.get('line') is None:
                    continue
                cc, cm = counter(m, 'COMPLEXITY')
                lc, lm = counter(m, 'LINE')
                out[f].append((int(m.get('line')), f"{cname}.{m.get('name')}", cc + cm, lc, lm))
    for v in out.values():
        v.sort()
    return out


def method_at(methods, f, line):
    """The method record that holds `line` in file f, or None."""
    ms = methods.get(f)
    if not ms:
        return None
    i = bisect.bisect_right([m[0] for m in ms], line) - 1
    return ms[i] if i >= 0 else None


def risky(changed, methods, report, complex_above=COMPLEX, min_diff=MIN_DIFF):
    """Changed methods above `complex_above` whose changed executable lines are covered below `min_diff` percent.
    changed: {file: {line}}; report: {file: {line: covered?}} (diff_coverage.parse_report).
    Returns (complex changed methods, failing ones) as lists of (file, name, complexity, covered, executable, missed)."""
    per = collections.OrderedDict()
    for f, nrs in changed.items():
        rep = report.get(f) or {}
        for n in sorted(nrs):
            if n not in rep:
                continue
            m = method_at(methods, f, n)
            if m is None or m[2] <= complex_above:
                continue
            e = per.setdefault((f, m[0]), [f, m[1], m[2], 0, 0, []])
            e[4] += 1
            if rep[n]:
                e[3] += 1
            else:
                e[5].append(n)
    allm = [tuple(e) for e in per.values()]
    return allm, [e for e in allm if 100.0 * e[3] / e[4] < min_diff]


def risk_markdown(allm, bad, complex_above=COMPLEX, min_diff=MIN_DIFF):
    if not allm:
        return f"\nNo changed method above complexity {complex_above}: risk-weighted check not needed.\n"
    md = [f"\n### Risk-weighted diff coverage: changed methods above complexity {complex_above} need {min_diff:g}%\n",
          "| Method | Complexity | Changed lines covered | |", "|---|---:|---:|---|"]
    for f, name, cx, cov, exe, miss in allm:
        md.append(f"| `{f}` {name} | {cx} | {100.0 * cov / exe:.0f}% ({cov} of {exe}) | "
                  + ("FAIL, uncovered: " + ", ".join(map(str, miss)) if (f, name, cx, cov, exe, miss) in bad else "pass") + " |")
    return "\n".join(md) + "\n"


def git(*a):
    return subprocess.run(['git', *a], check=True, capture_output=True, text=True).stdout


def changed_from_git(base):
    """{'pkg/Foo.java': {added lines}} for the branch against origin/<base>."""
    import diff_coverage as dc
    return dc.parse_diff(git('diff', '-U0', f'origin/{base}...HEAD', '--', '*/src/main/**/*.java'))


def touched(methods, files=None, changed=None):
    """Rows (file, method, complexity) for every method in `files` (name or suffix match), or holding a changed line."""
    rows = set()
    if changed:
        for f, nrs in changed.items():
            for n in nrs:
                m = method_at(methods, f, n)
                if m:
                    rows.add((f, m[1], m[2]))
    for want in files or []:
        for f, ms in methods.items():
            if f == want or f.endswith('/' + want) or want.endswith('/' + f):
                rows.update((f, m[1], m[2]) for m in ms)
    return sorted(rows, key=lambda r: -r[2])


def touched_markdown(rows, complex_above=COMPLEX):
    if not rows:
        return "No methods found for the given files or changes.\n"
    hi = [r for r in rows if r[2] > complex_above]
    md = [f"{len(rows)} methods, {len(hi)} above complexity {complex_above}"
          + (": raise the unit count and plan Opus (EFFICIENCY.md section 1)." if hi else "."), "",
          "| Complexity | Method |", "|---:|---|"]
    md += [f"| {c} | `{f}` {n} |" for f, n, c in rows[:40]]
    return "\n".join(md) + "\n"


def change_counts(since, paths_git=git):
    """{'pkg/Foo.java': number of commits that touched it since `since`} from git history of src/main Java files."""
    out = paths_git('log', f'--since={since}', '--name-only', '--pretty=format:@@', '--', '*/src/main/**/*.java')
    cnt = collections.Counter()
    for ln in out.splitlines():
        m = SRC.search(ln.strip())
        if m:
            cnt[m.group(1)] += 1
    return cnt


def rank(methods, counts, top=30):
    """Backfill ranking: complexity x commits touching the file x share of the method's lines not covered.
    Only methods that git has seen change and that have missed lines score above zero."""
    rows = []
    for f, ms in methods.items():
        n = counts.get(f, 0)
        for start, name, cx, lc, lm in ms:
            tot = lc + lm
            if n and lm and cx > 1:
                rows.append((cx * n * lm / tot, f, name, cx, n, lm, tot))
    rows.sort(key=lambda r: (-r[0], r[1], r[2]))
    return rows[:top]


def rank_markdown(rows):
    md = ["| Score | Method | Complexity | Commits | Lines missed |", "|---:|---|---:|---:|---:|"]
    md += [f"| {s:.0f} | `{f}` {n} | {c} | {k} | {m} of {t} |" for s, f, n, c, k, m, t in rows]
    return "\n".join(md) + "\n"


def main():
    p = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    p.add_argument('cmd', choices=['touched', 'rank'])
    p.add_argument('files', nargs='*')
    p.add_argument('--xml', default='coverage/coverage.xml')
    p.add_argument('--base', help='touched: use the methods this branch changes against origin/<base>')
    p.add_argument('--since', default='12 months ago')
    p.add_argument('--top', type=int, default=30)
    a = p.parse_intermixed_args()
    methods = parse_methods(a.xml)
    if a.cmd == 'touched':
        print(touched_markdown(touched(methods, a.files, changed_from_git(a.base) if a.base else None)))
    else:
        print(rank_markdown(rank(methods, change_counts(a.since), a.top)))
    return 0


if __name__ == '__main__':
    sys.exit(main())
