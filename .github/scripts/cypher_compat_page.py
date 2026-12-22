#!/usr/bin/env python3
"""Generate docs/cypher-compatibility.html (F36.3) from docs/spec/cypher-coverage.yml.

  --write  (re)write the page
  --check  exit 1 if the committed page differs from what the yml generates (CI)
The page shows each feature's status and linked evidence, and describes the openCypher TCK measurement in words.
It prints no TCK counts, percentages or group figures. Stdlib only."""
import html, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import cypher_coverage as cc  # noqa: E402

GH = "https://github.com/YANG-DB/yang-db/blob/main/"
OUT = os.path.join(cc.ROOT, "docs/cypher-compatibility.html")
ORDER = [("clause", "Clauses"), ("pattern", "Patterns"), ("expression", "Expressions"),
         ("operator", "Operators"), ("function", "Functions")]
ITEM = re.compile(r"\b(F\d+(?:\.\d+)?|Q\d+)\b")


def evidence_html(ev, files):
    if ev == "none":
        return '<span class="small">none yet</span>'
    kind, _, ref = ev.partition(":")
    if kind == "test":
        cls, _, meth = ref.partition("#")
        hits = [f for f in files if f.endswith("/" + cls + ".java")]
        label = html.escape(cls + ("#" + meth if meth else ""))
        return f'<a href="{GH}{hits[0]}"><code>{label}</code></a>' if hits else f"<code>{label}</code>"
    if kind == "e2e":
        return f'end-to-end case <a href="{GH}{cc.OPENAPI}"><code>{html.escape(ref)}</code></a>'
    if kind == "issue":
        return f'<a href="{GH}docs/revival/KNOWN_ISSUES.md">known issue <code>{html.escape(ref)}</code></a>'
    return html.escape(ev)


def note_html(note):
    out = html.escape(note)
    return ITEM.sub(lambda m: f'<a href="{GH}docs/revival/{"KNOWN_ISSUES" if m.group(1)[0] == "Q" else "ROADMAP"}.md">{m.group(1)}</a>', out)


def render(rows, files):
    sections = []
    for g, title in ORDER:
        rs = [r for r in rows if r["group"] == g]
        if not rs:
            continue
        body = "".join(
            f'<tr><th scope="row">{html.escape(r["feature"])}</th>'
            f'<td><span class="st {r["status"]}">{r["status"]}</span></td>'
            f'<td class="wrapcell">{evidence_html(r["evidence"], files)}</td>'
            f'<td class="wrapcell">{note_html(r.get("note", ""))}</td></tr>\n' for r in rs)
        sections.append(f'<h3 id="{g}">{title}</h3>\n<div class="tbl"><table>\n'
                        '<thead><tr><th>Feature</th><th>Status</th><th>Linked evidence</th><th>Note</th></tr></thead>\n'
                        f'<tbody>\n{body}</tbody></table></div>')
    return PAGE.replace("@@TABLES@@", "\n".join(sections)).replace("@@GH@@", GH)


def main(argv):
    rows = cc.parse(open(cc.YML).read())
    page = render(rows, cc.java_files(cc.ROOT))
    if "--check" in argv:
        cur = open(OUT).read() if os.path.exists(OUT) else ""
        if cur != page:
            print("docs/cypher-compatibility.html is stale: run python3 .github/scripts/cypher_compat_page.py --write")
            return 1
        return 0
    if "--write" in argv:
        open(OUT, "w").write(page)
        return 0
    print(__doc__)
    return 2


PAGE = """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<link rel="icon" href="data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 32 32'%3E%3Cg stroke='%2358a6ff' stroke-width='2'%3E%3Cline x1='8' y1='9' x2='23' y2='8'/%3E%3Cline x1='8' y1='9' x2='16' y2='24'/%3E%3Cline x1='23' y1='8' x2='16' y2='24'/%3E%3C/g%3E%3Ccircle cx='8' cy='9' r='4' fill='%2358a6ff'/%3E%3Ccircle cx='23' cy='8' r='4' fill='%23f0883e'/%3E%3Ccircle cx='16' cy='24' r='4' fill='%233fb950'/%3E%3C/svg%3E">
<title>YANG-DB Cypher compatibility</title>
<meta name="description" content="Which openCypher features YANG-DB supports, refuses or gets wrong, each with its status and a linked test, and how it is also measured against the openCypher TCK.">
<meta property="og:title" content="YANG-DB Cypher compatibility">
<meta property="og:description" content="Feature by feature: supported, partial, refused or wrong, with the test that shows it.">
<meta property="og:type" content="website">
<meta property="og:url" content="https://yang-db.github.io/yang-db/cypher-compatibility.html">
<style>
:root{--bg:#0b0f17;--surface:#131a26;--surface-2:#182131;--border:#253042;--text:#e6edf3;--text-2:#9aa7b8;--text-3:#6b788b;--accent:#58a6ff;--good:#3fb950;--warn:#e3b341;--bad:#f85149;color-scheme:dark}
@media (prefers-color-scheme: light){:root:not([data-theme="dark"]){--bg:#f7f9fc;--surface:#fff;--surface-2:#f3f6fa;--border:#d8dee8;--text:#111827;--text-2:#4b5565;--text-3:#7a8597;--accent:#0969da;--good:#1a7f37;--warn:#9a6700;--bad:#cf222e;color-scheme:light}}
:root[data-theme="light"]{--bg:#f7f9fc;--surface:#fff;--surface-2:#f3f6fa;--border:#d8dee8;--text:#111827;--text-2:#4b5565;--text-3:#7a8597;--accent:#0969da;--good:#1a7f37;--warn:#9a6700;--bad:#cf222e;color-scheme:light}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--text);font:16px/1.6 Inter,system-ui,-apple-system,Segoe UI,sans-serif}
a{color:var(--accent);text-decoration:none}a:hover{text-decoration:underline}
code{font-family:ui-monospace,Menlo,monospace;font-size:.86em;background:var(--surface-2);border:1px solid var(--border);border-radius:6px;padding:1px 6px}
.wrap{max-width:1180px;margin:0 auto;padding:0 24px}
header{position:sticky;top:0;z-index:10;background:var(--bg);border-bottom:1px solid var(--border)}
header .wrap{display:flex;align-items:center;justify-content:space-between;height:60px;gap:16px}
.brand{font-weight:800;color:var(--text)}
.hnav{display:flex;align-items:center;gap:18px;font-size:14px}.hnav a{color:var(--text-2)}
.icon-btn{background:none;border:1px solid var(--border);border-radius:10px;width:36px;height:36px;color:var(--text-2);cursor:pointer}
@media (max-width:640px){.hnav .opt{display:none}}
section{padding:48px 0 8px}
.eyebrow{font:600 12px/1 ui-monospace,monospace;letter-spacing:.12em;text-transform:uppercase;color:var(--accent)}
h1{font-size:clamp(32px,5vw,48px);line-height:1.1;margin:14px 0 12px;letter-spacing:-.02em}
h2{font-size:clamp(22px,3vw,30px);margin:10px 0 8px}h3{margin:28px 0 0}
.lead{color:var(--text-2);font-size:18px;max-width:780px;margin:0}
.muted{color:var(--text-2)}.small{font-size:13px;color:var(--text-3)}
.tbl{margin-top:14px;overflow-x:auto;border:1px solid var(--border);border-radius:16px;background:var(--surface)}
table{border-collapse:collapse;width:100%;font-size:14px}
th,td{padding:10px 14px;text-align:left;border-bottom:1px solid var(--border);vertical-align:top}
td.wrapcell{min-width:220px}
thead th{font:600 12px/1.3 ui-monospace,monospace;color:var(--text-3);background:var(--surface-2)}
tbody tr:last-child th,tbody tr:last-child td{border-bottom:0}
.st{display:inline-block;font:600 11px/1 ui-monospace,monospace;border-radius:999px;padding:4px 8px;border:1px solid currentColor}
.st.supported{color:var(--good)}.st.partial{color:var(--warn)}.st.refused{color:var(--text-2)}.st.wrong{color:var(--bad)}
.cards{display:grid;grid-template-columns:repeat(2,1fr);gap:16px;margin-top:20px}
@media (max-width:860px){.cards{grid-template-columns:1fr}}
.cards div{background:var(--surface);border:1px solid var(--border);border-radius:14px;padding:18px}
.cards h3{margin:0 0 6px;font-size:16px}.cards p{margin:0;font-size:14px;color:var(--text-2)}
footer{margin-top:64px;border-top:1px solid var(--border);padding:28px 0;font-size:13px;color:var(--text-3)}
footer .wrap{display:flex;justify-content:space-between;flex-wrap:wrap;gap:12px}footer nav{display:flex;gap:16px}
</style>
</head>
<body>
<header>
  <div class="wrap">
    <a class="brand" href="./">YANG-DB</a>
    <nav class="hnav" aria-label="Page">
      <a href="#how">How to read</a>
      <a href="#features">Features</a>
      <a href="#tck">openCypher TCK</a>
      <a class="opt" href="releases.html">Releases</a>
      <a class="opt" href="timeline.html">Timeline</a>
      <a class="opt" href="how-we-build.html">How we build</a>
      <button class="icon-btn" id="themeBtn" aria-label="Toggle light or dark theme" title="Toggle theme">&#9680;</button>
    </nav>
  </div>
</header>
<main>
<section>
  <div class="wrap">
    <div class="eyebrow">Cypher</div>
    <h1>What Cypher YANG-DB understands.</h1>
    <p class="lead">YANG-DB translates openCypher 9 into OpenSearch queries. It does not cover all of the language yet.
      This page lists every feature we track, says whether it works, and links the test that shows it. It is generated
      from <a href="@@GH@@docs/spec/cypher-coverage.yml">cypher-coverage.yml</a>, and CI fails if a linked test disappears.</p>
  </div>
</section>

<section id="how">
  <div class="wrap">
    <div class="eyebrow">Reading the table</div>
    <h2>Four statuses</h2>
    <div class="cards">
      <div><h3><span class="st supported">supported</span></h3><p>Works, and a linked test shows it. A supported feature may still have limits; the note says which.</p></div>
      <div><h3><span class="st partial">partial</span></h3><p>Some forms work and others do not. The note says which forms are accepted.</p></div>
      <div><h3><span class="st refused">refused</span></h3><p>Not supported, and YANG-DB says so: the query fails with an explicit error such as "Unsupported Cypher &hellip;". A refused feature gives an error, never a wrong answer, so you can rewrite the query or wait for the roadmap item in the note.</p></div>
      <div><h3><span class="st wrong">wrong</span></h3><p>A bug: the query is accepted but the answer is not what openCypher says. Each one is tracked under a Q-number in <a href="@@GH@@docs/revival/KNOWN_ISSUES.md">known issues</a>. A fixed bug leaves the status once the fix is released.</p></div>
    </div>
    <p class="small" style="margin-top:14px">Evidence is a unit test, an end-to-end case that runs on Docker in CI, or a known issue. "none yet" is allowed only for rows that are not supported, and the note then says what is unverified. Items such as F2.2 or Q35 in a note are items of the <a href="@@GH@@docs/revival/ROADMAP.md">roadmap</a> or <a href="@@GH@@docs/revival/KNOWN_ISSUES.md">known issues</a>.</p>
  </div>
</section>

<section id="features">
  <div class="wrap">
    <div class="eyebrow">Features</div>
    <h2>Feature by feature</h2>
    <p class="muted">Write clauses (<code>CREATE</code>, <code>SET</code>, <code>DELETE</code> and the like) are not supported: YANG-DB reads
      from OpenSearch, and loading data goes through its own load API. Write queries are roadmap item F6.</p>
@@TABLES@@
  </div>
</section>

<section id="tck">
  <div class="wrap">
    <div class="eyebrow">openCypher TCK</div>
    <h2>Also measured against the openCypher test suite</h2>
    <p class="muted">Besides the table above, YANG-DB is measured in CI against the read-only scenarios of the
      <a href="https://github.com/opencypher/openCypher">openCypher Technology Compatibility Kit</a> (TCK). The run is
      <b>translate-only</b> and <b>report-only</b>: it sends each scenario's query to YANG-DB's Cypher route without
      executing it and records whether the query is accepted, refused with an explicit message, or fails unexpectedly.
      It loads no data and compares no rows, so it makes <b>no claim that results are correct</b>; result correctness is
      what the linked tests and end-to-end cases above are for. "Accepted" means only that the query translates and
      passes validation. The step does not fail the build. The design is in the
      <a href="@@GH@@docs/revival/F36_TCK.md">design note</a>.</p>
    <p class="muted">Every scenario that is not accepted goes into one of three buckets:</p>
    <div class="cards">
      <div><h3>Out of scope by design</h3><p>Features we do not plan to support, such as temporal types and functions, and list quantifiers, which have no translation target in OpenSearch. Refusing them is not a gap.</p></div>
      <div><h3>Planned gap</h3><p>Refused, and on the roadmap. Each is mapped to the item that closes it: variable-length paths (<a href="@@GH@@docs/revival/ROADMAP.md">F2.2</a>), cyclic patterns (<a href="@@GH@@docs/revival/KNOWN_ISSUES.md">Q6</a>), aggregates in more places (<a href="@@GH@@docs/revival/ROADMAP.md">F18</a>), later <code>MATCH</code>, <code>WITH</code>, <code>UNWIND</code> and <code>UNION</code> clauses (<a href="@@GH@@docs/revival/KNOWN_ISSUES.md">Q35</a>), and the rest of the language under <a href="@@GH@@docs/revival/ROADMAP.md">F36.4</a>.</p></div>
      <div><h3>Bug</h3><p>A valid query that fails unexpectedly (a parser error, a validation message outside the known refusals, a crash), or an invalid query that is accepted. These are fixed, not planned.</p></div>
      <div><h3>No published totals</h3><p>We do not publish pass rates or scenario counts. One figure would mix features we will never support with real gaps, and would say nothing about correct answers.</p></div>
    </div>
  </div>
</section>
</main>

<footer>
  <div class="wrap">
    <span>YANG-DB &middot; Apache 2.0</span>
    <nav aria-label="Footer"><a href="./">Home</a><a href="https://github.com/YANG-DB/yang-db">GitHub</a><a href="releases.html">Releases</a></nav>
  </div>
</footer>
<script>
(function(){
  var root = document.documentElement;
  try { var t = localStorage.getItem("yangdb-theme"); if (t) root.dataset.theme = t; } catch(e){}
  document.getElementById("themeBtn").addEventListener("click", function(){
    var dark = root.dataset.theme ? root.dataset.theme === "dark" : !matchMedia("(prefers-color-scheme: light)").matches;
    root.dataset.theme = dark ? "light" : "dark";
    try { localStorage.setItem("yangdb-theme", root.dataset.theme); } catch(e){}
  });
})();
</script>
</body>
</html>
"""

if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
