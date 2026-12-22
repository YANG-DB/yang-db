#!/usr/bin/env python3
"""Checks for the static sales site in site/ (stdlib only).

  python3 .github/scripts/site_check.py

Checks every page under site/. Fails when: an in-page link or a root link (/x.html) has no target, or an in-page link (#id) has no target, an id is duplicated, a placeholder like [TBD is left in the page, a
claim the page must not make appears (see FORBIDDEN), llms.txt is missing, or the form posts to a hard-coded endpoint.
"""
import re
import sys
from html.parser import HTMLParser
from pathlib import Path

SITE = Path(__file__).resolve().parents[2] / "site"

# Things the page must not claim today (see docs/sales/site-content.md, "Claim check"). The page may say "not yet".
FORBIDDEN = [
    r"\bthe only\b", r"\brevolutionary\b", r"\bseamless", r"\bunlock", r"\bsupercharge", r"\bblazing",
    r"\bcost savings?\b", r"\bsave[sd]? (you )?(money|cost)", r"\bbetter answers\b", r"\bproduction[- ]ready\b",
]


class Page(HTMLParser):
    def __init__(self):
        super().__init__()
        self.ids, self.hrefs, self.dup = set(), [], []

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        if "id" in a:
            if a["id"] in self.ids:
                self.dup.append(a["id"])
            self.ids.add(a["id"])
        if tag == "a" and a.get("href", "").startswith("#") and len(a["href"]) > 1:
            self.hrefs.append(a["href"][1:])


def check_page(path, problems):
    html = path.read_text()
    rel = path.relative_to(SITE)
    p = Page()
    p.feed(html)
    problems += [f"{rel}: duplicate id: {i}" for i in p.dup]
    problems += [f"{rel}: link #{h} has no target" for h in p.hrefs if h not in p.ids and h != "top"]
    if re.search(r"\[TBD", html):
        problems.append(f"{rel}: a [TBD placeholder is left")
    text = re.sub(r"<[^>]+>", " ", html).lower()
    for pat in FORBIDDEN:
        if re.search(pat, text):
            problems.append(f"{rel}: forbidden claim matches /{pat}/")
    if "styles.css" not in html:
        problems.append(f"{rel}: does not load styles.css")
    for href in re.findall(r'href="(/[^"#?]*)', html):
        target = SITE / href.lstrip("/")
        if href != "/" and not target.is_file():
            problems.append(f"{rel}: link {href} has no file")
    return p


def main():
    problems = []
    pages = sorted(f for f in SITE.rglob("*.html") if not f.name.startswith("._"))
    idx = None
    for page in pages:
        p = check_page(page, problems)
        if page.name == "index.html" and page.parent == SITE:
            idx = p
    if idx is None:
        problems.append("index.html is missing")
    index_html = (SITE / "index.html").read_text()
    if not (SITE / "llms.txt").read_text().strip():
        problems.append("llms.txt is empty")
    if re.search(r"https?://", (SITE / "config.js").read_text().split("formEndpoint:")[1].split(",")[0]):
        problems.append("config.js has a form endpoint set: check it is meant to be committed")
    for f in ("styles.css", "app.js", "config.js"):
        if f not in index_html:
            problems.append(f"index.html does not load {f}")
    if problems:
        print("site_check: FAIL")
        print("\n".join(" - " + x for x in problems))
        return 1
    print(f"site_check: ok ({len(pages)} pages, {len(idx.ids)} ids on index, {len(idx.hrefs)} in-page links on index)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
