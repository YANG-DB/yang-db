#!/usr/bin/env python3
"""Style guard (F37.5): the Java lines a PR adds or changes must follow the measured style in CLAUDE.md.

    python3 .github/scripts/style_guard.py --base main            # CI: diffs origin/main...HEAD
    python3 .github/scripts/style_guard.py --range <a>..<b>       # any commit range (dry runs on merged PRs)
    python3 .github/scripts/style_guard.py --diff-file my.diff    # a saved `git diff -U1` instead of git

Checks only added lines of *.java files (lines a PR does not change are never looked at):
  - indentation uses spaces, no tab in the leading whitespace
  - LF line endings (a CR at the end of an added line fails)
  - no opening brace alone on its own line (braces go on the same line); an initializer block after a line
    ending in { } or ; is allowed, and a brace at the start of a hunk with no context line is not judged
  - the file ends with a newline (checked only when the PR adds or changes the last line)
Not enforced, by decision: trailing whitespace (1,646 of 1,677 files have it), indent width, line length.
Exit 1 on a violation, with file:line and the rule in a Markdown list for $GITHUB_STEP_SUMMARY. Python stdlib only.
"""
import argparse, re, subprocess, sys

HUNK = re.compile(r'^@@ -\d+(?:,\d+)? \+(\d+)(?:,(\d+))? @@')


def check(diff_text):
    """[(path, line number, rule)] for the added lines of .java files in a `git diff -U1` text."""
    out, path, no, last, prev = [], None, 0, None, None  # last: (kind, line number) of the previous diff body line
    for raw in diff_text.split('\n'):
        if raw.startswith('+++ '):
            p = raw[4:].strip()
            path = None if p == '/dev/null' or not p.endswith('.java') else (p[2:] if p[:2] in ('a/', 'b/') else p)
            last = None
        elif raw.startswith('--- ') or raw.startswith('diff --git'):
            last = None
        elif path is None:
            continue
        elif HUNK.match(raw):
            no = int(HUNK.match(raw).group(1)); last = prev = None
        elif raw.startswith('+'):
            body = raw[1:]
            if body.endswith('\r'):
                out.append((path, no, 'CRLF line ending (use LF)')); body = body[:-1]
            if re.match(r'^ *\t', body):
                out.append((path, no, 'tab in indentation (use 4 spaces)'))
            # a lone brace after a line ending in { } or ; is an initializer block, not Allman style
            if re.match(r'^\s*\{\s*$', body) and prev is not None and not prev.rstrip().endswith(('{', '}', ';')):
                out.append((path, no, 'opening brace alone on its line (put it at the end of the previous line)'))
            last = ('+', no); prev = body; no += 1
        elif raw.startswith(' '):
            last = ('=', no); prev = raw[1:]; no += 1
        elif raw.startswith('-'):
            last = ('-', no)
        elif raw.startswith('\\') and last and last[0] == '+':
            out.append((path, last[1], 'no newline at end of file'))
    return out


def report(viol):
    if not viol:
        return '### Style guard\nNo style violations on the changed Java lines.'
    rows = ['### Style guard', f'{len(viol)} violation(s) on changed Java lines '
            '(trailing whitespace, indent width and line length are not checked):', '']
    rows += [f'- `{p}:{n}`: {r}' for p, n, r in viol]
    return '\n'.join(rows)


def main():
    a = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    a.add_argument('--base', default='main', help='base branch; diffs origin/<base>...HEAD')
    a.add_argument('--range', help='git revision range instead of origin/<base>...HEAD, e.g. M^1..M')
    a.add_argument('--diff-file', help='use this saved diff instead of git')
    o = a.parse_args()
    if o.diff_file:
        text = open(o.diff_file, newline='').read()
    else:
        base = o.base[len('origin/'):] if o.base.startswith('origin/') else o.base  # --base origin/main works too
        rng = o.range or f'origin/{base}...HEAD'
        text = subprocess.run(['git', 'diff', '-U1', '--no-color', '--no-ext-diff', rng, '--', '*.java'],
                              check=True, capture_output=True).stdout.decode('utf-8', 'replace')
    v = check(text)
    print(report(v))
    return 1 if v else 0


if __name__ == '__main__':
    sys.exit(main())
