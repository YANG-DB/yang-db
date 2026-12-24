/* The class hierarchies page's two recorded tables: each class query against the same query for each subtype, and the
   refusals. Both come from recorded.js (docker/e2e/record_example_pages.py), which example.js loads. */
(function(){
"use strict";
const X = window.EXAMPLE;
const fmt = n => n == null ? "–" : Number(n).toLocaleString("en-US");
const cell = (tr, text, cls, tag) => { const c = document.createElement(tag || "td"); c.textContent = text; if (cls) c.className = cls; tr.appendChild(c); return c; };
function render(R){
  const body = document.getElementById("eqBody");
  body.textContent = "";
  X.queries.forEach(q => {
    const s = R.runs[q.id] && R.runs[q.id].subtypes;
    if (!s) return;
    const tr = document.createElement("tr");
    const c = cell(tr, "");
    const id = document.createElement("b"); id.textContent = q.id + " "; c.appendChild(id); c.appendChild(document.createTextNode(q.title));
    cell(tr, fmt(s.rows), "n");
    cell(tr, s.byType.Dragon ? fmt(s.byType.Dragon) : "–", "n");
    cell(tr, s.byType.Horse ? fmt(s.byType.Horse) : "–", "n");
    cell(tr, s.twins.Dragon != null ? fmt(s.twins.Dragon) : "–", "n");
    cell(tr, s.twins.Horse != null ? fmt(s.twins.Horse) : "–", "n");
    cell(tr, s.same ? "yes" : "NO");
    body.appendChild(tr);
  });
  document.getElementById("eqNote").textContent = `Recorded with ${R.recordedWith}, ${R.recordedAt}. H5 and H6 have no Horse column because only dragons can breathe fire: the engine narrows both animal nodes to Dragon.`;
  const box = document.getElementById("refusals");
  box.textContent = "";
  (X.refusals || []).forEach(r => {
    const rec = R.refusals && R.refusals[r.id];
    const d = document.createElement("div");
    d.className = "card refusal reveal in";
    const h = document.createElement("h3"); h.style.margin = "0 0 8px"; h.textContent = r.title; d.appendChild(h);
    const p = document.createElement("p"); p.className = "small"; p.style.margin = "0 0 10px"; p.innerHTML = r.about; d.appendChild(p);
    const q = document.createElement("pre"); q.className = "code nowrap"; q.textContent = r.cypher; d.appendChild(q);
    const e = document.createElement("pre"); e.className = "code"; e.style.marginTop = "10px";
    e.textContent = rec && rec.error ? rec.error : "Not recorded.";
    d.appendChild(e);
    box.appendChild(d);
  });
}
let tries = 0;
const timer = setInterval(() => {
  if (window.RECORDED && window.RECORDED.runs){ clearInterval(timer); render(window.RECORDED); }
  else if (++tries > 100){ clearInterval(timer); document.getElementById("eqBody").innerHTML = '<tr><td colspan="7" class="small">No recording found.</td></tr>'; }
}, 100);
})();
