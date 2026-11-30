#!/usr/bin/env python3
"""Links in docs/ must not point outside docs/.

    python3 .github/scripts/doc_links.py         # exit 1 and list the links that leave docs/
    python3 .github/scripts/doc_links.py --fix   # rewrite them as github.com/YANG-DB/yang-db/{blob,tree}/main/... URLs

The Pages site (.github/workflows/pages.yml) publishes only docs/. A relative link such as
../../../examples/dragons/README.md works when browsing the repo on GitHub, but on https://yang-db.github.io/yang-db/
it resolves outside the site and returns 404. Link to the file on GitHub instead.

Checks Markdown links [text](target) and HTML href="target" in tracked .md and .html files under docs/, outside
fenced code blocks. Absolute URLs, site-absolute paths (/...) and anchors (#...) are not checked.
Python 3 standard library only.
"""
import pathlib, re, subprocess, sys

REPO_URL = "https://github.com/YANG-DB/yang-db/"
LINK = re.compile(r'(\]\()([^)\s]+)(\))|(href=")([^"]+)(")')
SKIP = re.compile(r'[a-zA-Z][a-zA-Z0-9+.-]*:|#|/')
FENCE = re.compile(r'^\s*(```|~~~)')

ROOT = pathlib.Path(subprocess.run(["git", "rev-parse", "--show-toplevel"],
                                   capture_output=True, text=True, check=True).stdout.strip()).resolve()
DOCS = ROOT / "docs"


def outside(page, target):
    """The repo-relative GitHub URL for target if it leaves docs/, else None."""
    if SKIP.match(target):
        return None
    path, _, anchor = target.partition("#")
    resolved = (page.parent / path).resolve()
    if resolved == DOCS or DOCS in resolved.parents:
        return None
    kind = "tree" if resolved.is_dir() else "blob"
    try:
        rel = resolved.relative_to(ROOT).as_posix()
    except ValueError:  # above the repository root
        rel = None
    url = f"{REPO_URL}{kind}/main/{rel}" + (f"#{anchor}" if anchor else "") if rel else None
    return url or ""


def process(page, fix):
    """[(line, target, replacement)] for the page; rewrites the file when fix is set."""
    found, out, in_fence = [], [], False
    for n, line in enumerate(page.read_text().splitlines(keepends=True), 1):
        if page.suffix == ".md" and FENCE.match(line):
            in_fence = not in_fence
        if in_fence:
            out.append(line)
            continue

        def repl(m):
            pre, target, post = (m.group(1), m.group(2), m.group(3)) if m.group(2) else (m.group(4), m.group(5), m.group(6))
            url = outside(page, target)
            if url is None:
                return m.group(0)
            found.append((n, target, url))
            return pre + url + post if (fix and url) else m.group(0)

        out.append(LINK.sub(repl, line))
    if fix and found:
        page.write_text("".join(out))
    return found


def main():
    fix = "--fix" in sys.argv[1:]
    files = subprocess.run(["git", "ls-files", "docs/*.md", "docs/*.html"], cwd=ROOT,
                           capture_output=True, text=True, check=True).stdout.split()
    bad = []
    for f in files:
        page = ROOT / f
        for n, target, url in process(page, fix):
            bad.append((f, n, target, url))

    if not bad:
        print("docs/: no links leave the published site")
        return 0
    for f, n, target, url in bad:
        hint = f" -> {url}" if url else " (above the repository root, fix by hand)"
        print(f"{f}:{n}: {target}{hint}")
    if fix:
        unfixable = sum(1 for b in bad if not b[3])
        print(f"\nrewrote {len(bad) - unfixable} link(s); {unfixable} need fixing by hand")
        return 1 if unfixable else 0
    print(f"\n{len(bad)} link(s) in docs/ point outside docs/, which the Pages site does not publish, so they 404 there.\n"
          "Link to the file on GitHub instead; `python3 .github/scripts/doc_links.py --fix` rewrites them.")
    return 1


if __name__ == "__main__":
    sys.exit(main())
