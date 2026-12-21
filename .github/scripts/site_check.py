#!/usr/bin/env python3
"""Checks for the static sales site in site/ (stdlib only).

  python3 .github/scripts/site_check.py

Fails when: an in-page link (#id) has no target, an id is duplicated, a placeholder like [TBD is left in the page, a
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


def main():
    problems = []
    html = (SITE / "index.html").read_text()
    p = Page()
    p.feed(html)
    problems += [f"duplicate id: {i}" for i in p.dup]
    problems += [f"link #{h} has no target" for h in p.hrefs if h not in p.ids and h != "top"]
    if "top" in p.hrefs and "top" not in p.ids:
        problems.append("link #top has no target")
    if re.search(r"\[TBD", html):
        problems.append("a [TBD placeholder is left in index.html")
    text = re.sub(r"<[^>]+>", " ", html).lower()
    for pat in FORBIDDEN:
        if re.search(pat, text):
            problems.append(f"forbidden claim matches /{pat}/")
    if not (SITE / "llms.txt").read_text().strip():
        problems.append("llms.txt is empty")
    if re.search(r"https?://", (SITE / "config.js").read_text().split("formEndpoint:")[1].split(",")[0]):
        problems.append("config.js has a form endpoint set: check it is meant to be committed")
    for f in ("styles.css", "app.js", "config.js"):
        if f not in html:
            problems.append(f"index.html does not load {f}")
    if problems:
        print("site_check: FAIL")
        print("\n".join(" - " + x for x in problems))
        return 1
    print(f"site_check: ok ({len(p.ids)} ids, {len(p.hrefs)} in-page links)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
