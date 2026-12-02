/* The "Map your indices" page (ROADMAP F32.4): the mapping assistant's suggest, validate and register, from the browser.
   Without an engine it shows answers recorded by docker/e2e/record_example_pages.py --pages map (recorded.js). */
(function(){
"use strict";
const R = window.MAP_RECORDED || {samples: []};
const root = document.documentElement;
const $ = (s, el) => (el || document).querySelector(s);
const $$ = (s, el) => [...(el || document).querySelectorAll(s)];
const esc = s => String(s ?? "").replace(/[&<>"']/g, c => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
const fmt = n => typeof n === "number" ? n.toLocaleString("en-US", {maximumFractionDigits: 2}) : String(n ?? "–");
const LS = "yangdb-example-engine";
const KIND_COLOR = {Event: "c1", Index: "c2", Nested: "c3", Derived: "c4"};

/* ------------------------------------------------------------------ theme, nav */
try { const t = localStorage.getItem("yangdb-theme"); if (t) root.dataset.theme = t; } catch(e){}
$("#themeBtn").addEventListener("click", () => {
  const dark = root.dataset.theme ? root.dataset.theme === "dark" : !matchMedia("(prefers-color-scheme: light)").matches;
  root.dataset.theme = dark ? "light" : "dark";
  try { localStorage.setItem("yangdb-theme", root.dataset.theme); } catch(e){}
});
addEventListener("scroll", () => $("#nav").classList.toggle("scrolled", scrollY > 8), {passive: true});
document.addEventListener("click", e => {
  const b = e.target.closest(".copy"); if (!b) return;
  const pre = b.parentElement, text = [...pre.childNodes].filter(n => n !== b).map(n => n.textContent).join("");
  const done = () => { b.textContent = "Copied"; setTimeout(() => b.textContent = "Copy", 1200); };
  if (navigator.clipboard) navigator.clipboard.writeText(text).then(done, () => {}); else done();
});

/* ------------------------------------------------------------------ engine */
const state = {base: "http://localhost:8888/fuse", mode: "demo", sample: null, request: null, suggestion: null, report: null,
               choices: {}, renames: {}, registered: null, tab: "ont"};
try { const b = localStorage.getItem(LS); if (b) state.base = b; } catch(e){}
const live = () => state.mode === "live";

function errText(body, text){
  const pick = o => o && typeof o === "object" ? (o.errorDescription || o.message || pick(o.error)) : null;
  return pick(body && body.data) || pick(body) || String(text || "").slice(0, 300) || "no details";
}
async function api(path, opt = {}){
  const q = opt.params ? "?" + new URLSearchParams(opt.params).toString() : "";
  const ctl = new AbortController(), to = setTimeout(() => ctl.abort(), opt.timeout || 300000);
  let r;
  try {
    r = await fetch(state.base.replace(/\/+$/, "") + path + q, {method: opt.body ? "POST" : "GET", signal: ctl.signal, cache: "no-store",
      headers: Object.assign({Accept: "application/json"}, opt.body ? {"Content-Type": "application/json"} : {}),
      body: opt.body ? JSON.stringify(opt.body) : undefined});
  } catch(e){
    const blocked = location.protocol === "https:" && /^http:/.test(state.base) && !/\/\/(localhost|127\.0\.0\.1)\b/.test(state.base);
    throw new Error(e.name === "AbortError" ? "the request timed out" : blocked ? "the browser blocked an http:// request from this https:// page; open the page from a local copy" : "could not reach " + state.base);
  } finally { clearTimeout(to); }
  const text = await r.text();
  let body = null; try { body = JSON.parse(text); } catch(e){}
  if (!r.ok){ const err = new Error(`HTTP ${r.status}: ${errText(body, text)}`); err.status = r.status; err.body = body; throw err; }
  return body;
}

function setMode(mode, note){
  state.mode = mode;
  const pill = $("#conn");
  pill.dataset.state = mode === "live" ? "live" : mode === "demo" ? "demo" : "";
  $("span", pill).textContent = mode === "live" ? "Live engine" : mode === "checking" ? "Connecting…" : "Recorded results";
  $$("[data-live-only]").forEach(el => el.disabled = mode !== "live" || !state.suggestion);
  $$(".demo-flag").forEach(el => el.hidden = mode === "live");
  if (note !== undefined) $("#connNote").innerHTML = note;
  renderSamples(); syncButtons();
}
$("#conn").addEventListener("click", () => { $("#connect").scrollIntoView({behavior: "smooth"}); setTimeout(() => $("#engineUrl").focus(), 400); });
async function connect(){
  const items = [["reach", `The engine answers at <code>${esc(state.base)}/health</code>`], ["map", "The mapping assistant is installed (YANG-DB 0.12 or later)"]];
  $("#checks").innerHTML = items.map(([k, t]) => `<li id="ck-${k}">${t}</li>`).join("");
  const mark = (k, cls, extra) => { const li = $("#ck-" + k); li.className = cls; if (extra) li.insertAdjacentHTML("beforeend", ` <span class="small">${extra}</span>`); };
  setMode("checking"); mark("reach", "wait");
  try { await api("/health", {timeout: 8000}); mark("reach", "ok"); }
  catch(e){ mark("reach", "bad", esc(e.message)); setMode("demo", `<span class="status err">Not connected: ${esc(e.message)}. The page keeps showing recorded results.</span>`); return; }
  mark("map", "wait");
  try {
    const p = (await api("/mapping/plugins")).data || [];
    mark("map", "ok", `${p.filter(x => x.kind === "rule").length} rules, ${p.filter(x => x.kind === "check").length} checks, ${p.filter(x => x.kind === "recommender").length} recommenders`);
  } catch(e){ mark("map", "bad", esc(e.message)); setMode("demo", `<span class="status err">This engine has no mapping assistant (it came in 0.12.0). The page keeps showing recorded results.</span>`); return; }
  try { localStorage.setItem(LS, state.base); } catch(e){}
  setMode("live", `<span class="status ok"><b>Connected.</b>&nbsp;Suggestions, checks and registration now run on your engine.</span>`);
}
$("#connectForm").addEventListener("submit", e => { e.preventDefault(); state.base = $("#engineUrl").value.trim().replace(/\/+$/, "") || state.base; connect(); });
$("#engineUrl").value = state.base;
$("#demoBtn").addEventListener("click", () => setMode("demo", `<span class="status">Showing recorded results.</span>`));

/* ------------------------------------------------------------------ step 1: indices */
function renderSamples(){
  $("#samples").innerHTML = R.samples.map(s => `<button class="sample" role="listitem" type="button" data-s="${esc(s.id)}" aria-pressed="${state.sample === s.id}">
    <b>${esc(s.title)}</b><span>${esc(s.blurb)}</span><code>${esc(s.indices.join("  "))}</code></button>`).join("");
}
$("#samples").addEventListener("click", e => {
  const b = e.target.closest(".sample"); if (!b) return;
  const s = R.samples.find(x => x.id === b.dataset.s);
  $("#indicesIn").value = s.indices.join(" "); $("#nameIn").value = s.ontology;
  if (live()) { $("#pickOut").innerHTML = `Load the sample into your OpenSearch first (${esc(s.load)}), then suggest.`; state.sample = s.id; renderSamples(); return; }
  showRecorded(s);
});
function showRecorded(s){
  state.sample = s.id; renderSamples();
  state.request = {indices: s.indices, ontology: s.ontology, choices: {}, renames: {}};
  state.choices = {}; state.renames = {}; state.registered = null;
  setSuggestion(s.suggestion, s.report);
  $("#pickOut").innerHTML = `<span class="demo-flag">recorded</span> The suggestion for ${esc(s.indices.join(", "))}, recorded ${esc(s.recordedAt || R.recordedAt || "")} with ${esc(s.recordedWith || R.recordedWith || "YANG-DB")}.`;
  $("#graph").scrollIntoView({behavior: "smooth"});
}
const splitIndices = v => v.split(/[\s,]+/).map(x => x.trim()).filter(Boolean);
$("#pickForm").addEventListener("submit", async e => {
  e.preventDefault();
  const indices = splitIndices($("#indicesIn").value), name = $("#nameIn").value.trim();
  if (!indices.length) { $("#pickOut").innerHTML = `<span class="status err">Name at least one index or pattern.</span>`; return; }
  if (!live()){
    const s = R.samples.find(x => x.indices.join(" ") === indices.join(" "));
    if (s) return showRecorded(s);
    $("#pickOut").innerHTML = `<span class="status err">Recorded results cover the samples above. Connect your engine to map ${esc(indices.join(", "))}.</span>`; return;
  }
  state.choices = {}; state.renames = {};
  await suggest({indices, ontology: name || undefined, choices: {}, renames: {}}, $("#pickOut"));
});
async function suggest(request, out){
  out.innerHTML = `<span class="spin"></span> Reading the mappings and sampling the values…`;
  const t0 = performance.now();
  try {
    const s = (await api("/mapping/suggest", {body: request})).data;
    state.request = request; state.registered = null;
    setSuggestion(s, null);
    out.innerHTML = `<span class="status ok"><b>Suggested</b>&nbsp;in ${Math.round(performance.now() - t0)} ms: ${s.indexProvider.entities.length} entity types, ${s.indexProvider.relations.length} relationship types over ${esc(s.indices.join(", "))}.</span>`;
    return true;
  } catch(e){ out.innerHTML = `<span class="status err">${esc(e.message)}</span>`; return false; }
}

/* ------------------------------------------------------------------ step 2: the graph */
const EV = () => Object.fromEntries((state.suggestion.evidence || []).map(e => [e.element, e]));
function kindOf(e){ return e.mapping === "Event" ? "Event" : e.mapping === "Derived" ? "Derived" : e.partition === "nested" ? "Nested" : "Index"; }
let G = null;   // {nodes, edges, sel}
function setSuggestion(s, report){
  state.suggestion = s; state.report = report;
  // a nested entity is listed under its parent too: one node per type
  const ents = s.indexProvider.entities.filter((e, i, all) => all.findIndex(x => x.type === e.type) === i);
  const prev = G ? Object.fromEntries(G.nodes.map(n => [n.id, n])) : {};
  const nodes = ents.map((e, i) => {
    const a = 2 * Math.PI * i / ents.length, p = prev[e.type];
    return {id: e.type, kind: kindOf(e), x: p ? p.x : 450 + 230 * Math.cos(a), y: p ? p.y : 260 + 170 * Math.sin(a), vx: 0, vy: 0};
  });
  const edges = [];
  (s.ontology.relationshipTypes || []).forEach(r => (r.ePairs || []).forEach(p => edges.push({id: r.rType, a: p.eTypeA, b: p.eTypeB})));
  G = {nodes, edges, sel: null, stage: null};
  layout(); draw(); renderBuild();
  $("#graphTitle").textContent = `${s.ontology.ont}: ${nodes.length} entity types, ${s.indexProvider.relations.length} relationship types.`;
  renderLegend(); renderChoices(); renderRenames(); renderNotes(); renderPair();
  inspect(null);
  renderReport(report, report ? "recorded" : null);
  $("#queries").innerHTML = `<p class="small">After registering.</p>`; $("#registerOut").innerHTML = "";
  if (!live() && state.sample) renderQueries(R.samples.find(x => x.id === state.sample).queries, true);
  syncButtons();
}
function layout(){
  const N = G.nodes, byId = Object.fromEntries(N.map(n => [n.id, n]));
  for (let it = 0; it < 400; it++){
    const alpha = 1 - it / 400;
    for (let i = 0; i < N.length; i++) for (let j = i + 1; j < N.length; j++){
      const a = N[i], b = N[j]; let dx = b.x - a.x, dy = b.y - a.y, d2 = dx * dx + dy * dy || 1, d = Math.sqrt(d2);
      const f = 26000 / d2 * alpha; dx /= d; dy /= d; a.x -= dx * f; a.y -= dy * f; b.x += dx * f; b.y += dy * f;
    }
    G.edges.forEach(e => { const a = byId[e.a], b = byId[e.b]; if (!a || !b || a === b) return;
      const dx = b.x - a.x, dy = b.y - a.y, d = Math.sqrt(dx * dx + dy * dy) || 1, f = (d - 190) * 0.02 * alpha;
      a.x += dx / d * f; a.y += dy / d * f; b.x -= dx / d * f; b.y -= dy / d * f; });
    N.forEach(n => { n.x += (450 - n.x) * 0.01 * alpha; n.y += (260 - n.y) * 0.01 * alpha; n.x = Math.max(70, Math.min(830, n.x)); n.y = Math.max(60, Math.min(460, n.y)); });
  }
  // fill the stage: scale the layout into it (self loops need room above their node)
  if (N.length > 1){
    const xs = N.map(n => n.x), ys = N.map(n => n.y), x0 = Math.min(...xs), x1 = Math.max(...xs), y0 = Math.min(...ys), y1 = Math.max(...ys);
    const s = Math.min(660 / Math.max(x1 - x0, 1), 340 / Math.max(y1 - y0, 1), 2.2);
    N.forEach(n => { n.x = 450 + (n.x - (x0 + x1) / 2) * s; n.y = 290 + (n.y - (y0 + y1) / 2) * s; });
  }
}
const SVGNS = "http://www.w3.org/2000/svg";
const el = (tag, attrs, parent) => { const e = document.createElementNS(SVGNS, tag); for (const k in attrs) e.setAttribute(k, attrs[k]); if (parent) parent.appendChild(e); return e; };
function draw(){
  const svg = $("#mapSvg"); svg.innerHTML = ""; svg.setAttribute("viewBox", "0 0 900 520");
  const defs = el("defs", {}, svg), m = el("marker", {id: "arr", viewBox: "0 0 10 10", refX: 10, refY: 5, markerWidth: 7, markerHeight: 7, orient: "auto-start-reverse"}, defs);
  el("path", {d: "M0,0 L10,5 L0,10 z"}, m);
  const byId = Object.fromEntries(G.nodes.map(n => [n.id, n])), ev = EV(), R0 = 30;
  const seen = {}, st = G.stage, shown = (k, id) => st == null || stageOf(k, id) <= st, fresh = (k, id) => st != null && stageOf(k, id) === st;
  if (st === 0){ const t = el("text", {x: 450, y: 260, class: "empty"}, svg); t.textContent = `Reading ${state.suggestion.indices.length} ${state.suggestion.indices.length === 1 ? "index" : "indices"}: nothing mapped yet`; }
  G.edges.forEach(e => {
    const a = byId[e.a], b = byId[e.b]; if (!a || !b) return;
    if (!shown("r", e.id) || !shown("e", e.a) || !shown("e", e.b)) return;
    const key = [e.a, e.b].sort().join("|"), k = seen[key] = (seen[key] || 0) + 1;
    const g = el("g", {class: "e" + (G.sel && G.sel.kind === "r" && G.sel.id === e.id ? " sel" : "") + ((ev["relation:" + e.id] || {}).confidence === "LOW" ? " low" : "") + (fresh("r", e.id) ? " new" : "")}, svg);
    let d, lx, ly;
    if (a === b){
      const r = 26 + 10 * k; d = `M${a.x - 12},${a.y - R0 + 2} C${a.x - r * 2},${a.y - R0 - r * 2.2} ${a.x + r * 2},${a.y - R0 - r * 2.2} ${a.x + 12},${a.y - R0 + 2}`;
      lx = a.x; ly = a.y - R0 - r * 1.7;
    } else {
      const dx = b.x - a.x, dy = b.y - a.y, len = Math.sqrt(dx * dx + dy * dy) || 1, ux = dx / len, uy = dy / len;
      const bend = (k - 1) * 34 * (e.a < e.b ? 1 : -1), mx = (a.x + b.x) / 2 - uy * bend, my = (a.y + b.y) / 2 + ux * bend;
      const sx = a.x + ux * R0, sy = a.y + uy * R0, tx = b.x - ux * (R0 + 3), ty = b.y - uy * (R0 + 3);
      d = `M${sx},${sy} Q${mx},${my} ${tx},${ty}`; lx = (sx + 2 * mx + tx) / 4; ly = (sy + 2 * my + ty) / 4 - 4;
    }
    el("path", {d, "marker-end": "url(#arr)"}, g); el("path", {d, class: "hit"}, g);
    const t = el("text", {x: lx, y: ly}, g); t.textContent = e.id;
    g.addEventListener("click", ev2 => { ev2.stopPropagation(); select("r", e.id); });
  });
  G.nodes.forEach(n => {
    if (!shown("e", n.id)) return;
    const g = el("g", {class: "n" + (G.sel && G.sel.kind === "e" && G.sel.id === n.id ? " sel" : "") + (fresh("e", n.id) || (st === 4 && choiceTypes().has(n.id)) ? " new" : ""), transform: `translate(${n.x},${n.y})`}, svg);
    if (g.classList.contains("new")) el("circle", {r: R0 + 7, class: "halo"}, g);
    el("circle", {r: R0, fill: `var(--${KIND_COLOR[n.kind]})`, "fill-opacity": (ev["entity:" + n.id] || {}).confidence === "LOW" ? .55 : 1}, g);
    const t = el("text", {y: R0 + 17}, g); t.textContent = n.id;
    const k = el("text", {y: 4, class: "k"}, g); k.textContent = n.kind.toLowerCase();
    drag(g, n);
  });
  svg.onclick = () => select(null);
}
function drag(g, n){
  let start = null, moved = false;
  g.addEventListener("pointerdown", e => { e.stopPropagation(); start = {x: e.clientX, y: e.clientY, nx: n.x, ny: n.y}; moved = false; g.setPointerCapture(e.pointerId); });
  g.addEventListener("pointermove", e => {
    if (!start) return; const svg = $("#mapSvg"), s = 900 / svg.getBoundingClientRect().width;
    n.x = start.nx + (e.clientX - start.x) * s; n.y = start.ny + (e.clientY - start.y) * s;
    if (Math.abs(e.clientX - start.x) + Math.abs(e.clientY - start.y) > 3) { moved = true; draw(); }
  });
  g.addEventListener("pointerup", e => { if (start && !moved) select("e", n.id); start = null; e.stopPropagation(); });
}
function renderLegend(){
  const kinds = [...new Set(G.nodes.map(n => n.kind))];
  const label = {Event: "one per document", Derived: "from field values", Index: "YANG-DB's layout", Nested: "nested"};
  $("#legend").innerHTML = kinds.map(k => `<span><i style="background:var(--${KIND_COLOR[k]})"></i>${label[k]}</span>`).join("") + `<span>- - low confidence</span>`;
}
function select(kind, id){ G.sel = kind ? {kind, id} : null; draw(); inspect(G.sel); }

/* ------------------------------------------------------------------ step 2: watch it build */
/* Replays a suggestion stage by stage, from the rule each element's evidence names: what the assistant reads, then
   the entities it detects, the links between them, the entities it derives from values, and the names and choices. */
const STAGES = [
  {title: "Read", head: "Read the indices",
   what: `For every index the assistant reads the mapping (field names and types), counts the documents, and runs a few aggregations: distinct values per keyword field, a sample of up to 200 values each, which fields every document has. It only reads: nothing is written to your indices.`},
  {title: "Detect", head: "Detect the things the documents are",
   what: `An index whose documents each carry a unique keyword field holds one thing per document: an <b>Event</b> entity, keyed by that field. Indices with the same fields under one pattern are one type. YANG-DB's own layout (<code>type</code> fields, <code>entityA</code>/<code>entityB</code>, time partitions) is recognised as it is.`},
  {title: "Link", head: "Link fields to the ids they hold",
   what: `A field whose sampled values are another entity's ids (80% or more, <code>settings.linkCoverage</code>) becomes a <b>Field</b> relationship. The link stays where it is, on the source document; nothing is copied. An array of ids links to every value.`},
  {title: "Derive", head: "Derive entities from repeating values",
   what: `A keyword field whose values repeat and name a thing (a service, an airport, a trace) becomes a <b>Derived</b> entity: it has no documents of its own, its vertices are the distinct values. Fields that take one value per key become its properties. The same values in several fields or indices become one entity.`},
  {title: "Name", head: "Name it, and leave you the choices",
   what: `Types are named from their fields (<code>parentSpanId</code> → ParentSpan, <code>serviceName</code> → Service). A relationship found in several indices gets one type per source. What statistics can't settle comes back as a <b>choice</b>, with the assistant's answer; change it, or rename anything, below.`}
];
function stageOf(kind, id){
  const s = state.suggestion, ev = EV();
  const ent = t => { const e = s.indexProvider.entities.find(x => x.type === t); return e ? kindOf(e) : "Event"; };
  if (kind === "e"){ const x = ev["entity:" + id]; if (x && (x.rule === "event-index" || x.rule === "native-layout")) return 1; return ent(id) === "Derived" ? 3 : 1; }
  const x = ev["relation:" + id] || {};
  if (x.rule === "native-layout") return 1;
  const rt = (s.ontology.relationshipTypes || []).find(r => r.rType === id);
  const toDerived = rt && rt.ePairs.some(p => ent(p.eTypeA) === "Derived" || ent(p.eTypeB) === "Derived");
  return x.rule === "link" || !toDerived ? 2 : 3;
}
function choiceTypes(){
  return new Set((state.suggestion.alternatives || []).map(a => a.element.split(":")[1].split(".")[0]));
}
let buildTimer = null;
function setStage(i){
  if (i == null || i >= STAGES.length) { G.stage = null; } else G.stage = Math.max(0, i);
  if (G.stage == null) stopPlay();
  G.sel = null; draw(); renderBuild(); inspect(null);
}
function stopPlay(){ clearInterval(buildTimer); buildTimer = null; }
function play(){
  if (buildTimer){ stopPlay(); renderBuild(); return; }
  setStage(G.stage == null || G.stage >= STAGES.length - 1 ? 0 : G.stage + 1);
  buildTimer = setInterval(() => { if (G.stage == null || G.stage >= STAGES.length - 1) { stopPlay(); renderBuild(); } else setStage(G.stage + 1); }, 3200);
  renderBuild();
}
function renderBuild(){
  const box = $("#build"); if (!box || !G) return;
  const st = G.stage, s = state.suggestion, ev = EV();
  $("#buildSteps").innerHTML = STAGES.map((x, i) => `<button type="button" data-i="${i}" class="${st === i ? "on" : st != null && i < st ? "done" : ""}"><span>${i + 1}</span>${x.title}</button>`).join("");
  $("#buildPlay").textContent = buildTimer ? "Pause" : st == null ? "▶ Watch it build" : st >= STAGES.length - 1 ? "▶ Replay" : "▶ Play";
  $("#buildPrev").disabled = st == null || st === 0; $("#buildNext").hidden = st == null; $("#buildAll").hidden = st == null;
  $("#buildNext").textContent = st === STAGES.length - 1 ? "Done" : "Next";
  if (st == null){ $("#buildText").innerHTML = `<p class="small">The full suggestion. Replay it to see how each part is found, from your indices to the names.</p>`; return; }
  const item = (k, id, x) => `<li><button type="button" class="link" data-k="${k}" data-id="${esc(id)}">${esc(id)}</button>${x && x.confidence ? ` <span class="conf ${x.confidence}">${x.confidence}</span>` : ""}${x && x.reason ? ` <span class="why">${esc(x.reason)}</span>` : ""}</li>`;
  let list = "";
  if (st === 0){
    const ents = s.indexProvider.entities.filter((e, i, all) => all.findIndex(y => y.type === e.type) === i && stageOf("e", e.type) === 1);
    list = `<ul class="blist">${s.indices.map(i => `<li><code>${esc(i)}</code></li>`).join("")}</ul>` +
      (ents.some(e => (ev["entity:" + e.type] || {}).facts) ? `<p class="small">${ents.map(e => { const f = (ev["entity:" + e.type] || {}).facts || {}; return f.documents != null ? `${esc(e.type)}: ${fmt(f.documents)} documents` : ""; }).filter(Boolean).join(" · ")}</p>` : "");
  } else if (st === 4){
    const alts = s.alternatives || [];
    list = alts.length ? `<ul class="blist">${alts.map(a => `<li><b>${esc(a.question)}</b> <span class="why">The assistant's answer: ${esc((a.options.find(o => o.id === a.chosen) || {}).description || a.chosen)}.</span></li>`).join("")}</ul>`
      : `<p class="small">The data settled everything: no choices left.</p>`;
  } else {
    const ents = G.nodes.filter(n => stageOf("e", n.id) === st).map(n => item("e", n.id, ev["entity:" + n.id]));
    const rels = [...new Set(G.edges.map(e => e.id))].filter(id => stageOf("r", id) === st).map(id => item("r", id, ev["relation:" + id]));
    list = ents.length + rels.length ? `<ul class="blist">${ents.join("")}${rels.join("")}</ul>` : `<p class="small">Nothing in these indices at this stage.</p>`;
  }
  $("#buildText").innerHTML = `<h4>${st + 1}. ${STAGES[st].head}</h4><p>${STAGES[st].what}</p>${list}`;
}
$("#buildSteps").addEventListener("click", e => { const b = e.target.closest("button"); if (b) { stopPlay(); setStage(+b.dataset.i); } });
$("#buildPlay").onclick = play;
$("#buildPrev").onclick = () => { stopPlay(); setStage(G.stage - 1); };
$("#buildNext").onclick = () => { stopPlay(); setStage(G.stage + 1); };
$("#buildAll").onclick = () => setStage(null);
$("#buildText").addEventListener("click", e => { const b = e.target.closest("button.link"); if (b) select(b.dataset.k, b.dataset.id); });

/* renames are keyed by the suggestion's original names (rules see those); the screen shows the new ones */
function origType(name){ return Object.keys(state.renames).find(k => !k.includes(".") && state.renames[k] === name) || name; }
function origProp(type, prop){
  const t = origType(type), k = Object.keys(state.renames).find(k => k.startsWith(t + ".") && state.renames[k] === prop);
  return k ? k.slice(t.length + 1) : prop;
}
function shownRequestRenames(){ return state.request ? (state.request.renames || {}) : {}; }

function inspect(sel){
  const box = $("#inspector"), s = state.suggestion;
  if (!s){ return; }
  if (!sel){
    box.innerHTML = `<h3 style="font-size:18px">${esc(s.ontology.ont)}</h3><p class="why">Click an entity or a relationship for the evidence behind it and to rename it.</p>
      <dl class="kv"><dt>Indices</dt><dd>${esc(s.indices.join(", "))}</dd><dt>Entities</dt><dd>${s.indexProvider.entities.length}</dd><dt>Relationships</dt><dd>${s.indexProvider.relations.length}</dd><dt>Choices</dt><dd>${(s.alternatives || []).length}</dd></dl>`;
    return;
  }
  const ev = EV();
  if (sel.kind === "e"){
    const e = s.indexProvider.entities.find(x => x.type === sel.id), et = s.ontology.entityTypes.find(x => x.eType === sel.id) || {properties: []};
    const x = ev["entity:" + sel.id] || {}, kind = kindOf(e);
    const fieldOf = p => (e.fields || {})[p] || derivedField(sel.id, p) || p;
    const renamable = kind === "Event" || kind === "Derived";
    box.innerHTML = `<h3 style="--c:var(--${KIND_COLOR[kind]})"><i></i>${esc(sel.id)} ${x.confidence ? `<span class="conf ${x.confidence}">${x.confidence}</span>` : ""}</h3>
      ${x.reason ? `<p class="why">${esc(x.reason)}</p>` : ""}
      <dl class="kv"><dt>Kind</dt><dd>${esc(e.mapping || e.partition)}${kind === "Derived" ? " (no documents of its own)" : ""}</dd>
        ${e.idField ? `<dt>Id field</dt><dd><code>${esc(e.idField)}</code></dd>` : ""}
        ${(e.props.values || []).length ? `<dt>Indices</dt><dd>${esc(e.props.values.join(", "))}</dd>` : ""}</dl>
      ${factLine(x.facts)}
      <div class="rename"><input id="rnType" value="${esc(sel.id)}" aria-label="Rename ${esc(sel.id)}"><button class="btn btn-ghost btn-sm" id="rnTypeBtn" type="button">Rename</button></div>
      <div><div class="small" style="margin-bottom:6px">Properties${renamable ? " (rename any)" : ""}</div><div class="plist">${et.properties.filter(p => p !== "id" && p !== "type").map(p => {
        const pe = ev[`property:${sel.id}.${p}`];
        return `<div class="rename"><input data-p="${esc(p)}" value="${esc(p)}" ${renamable ? "" : "disabled"} aria-label="Rename ${esc(p)}"><span title="field">${esc(fieldOf(p))}</span>${pe && pe.confidence !== "HIGH" ? `<span class="conf ${pe.confidence}" title="${esc(pe.reason)}">${pe.confidence}</span>` : ""}</div>`;
      }).join("") || `<p class="small">None.</p>`}</div></div>`;
    $("#rnTypeBtn").onclick = () => rename(origType(sel.id), $("#rnType").value.trim());
    $$(".plist input", box).forEach(inp => inp.addEventListener("change", () => rename(origType(sel.id) + "." + origProp(sel.id, inp.dataset.p), inp.value.trim())));
  } else {
    const r = s.indexProvider.relations.find(x => x.type === sel.id), rt = s.ontology.relationshipTypes.find(x => x.rType === sel.id);
    const x = ev["relation:" + sel.id] || {};
    box.innerHTML = `<h3 style="--c:var(--accent)"><i></i>${esc(sel.id)} ${x.confidence ? `<span class="conf ${x.confidence}">${x.confidence}</span>` : ""}</h3>
      ${x.reason ? `<p class="why">${esc(x.reason)}</p>` : ""}
      <dl class="kv"><dt>From → to</dt><dd>${esc((rt ? rt.ePairs : []).map(p => p.eTypeA + " → " + p.eTypeB).join(", "))}</dd>
        <dt>Stored as</dt><dd>${r.mapping === "Field" ? `a field, <code>${esc(r.targetIdField)}</code>, of the source document` : esc(r.partition) + " relationship documents"}</dd>
        ${(r.props.values || []).length ? `<dt>Indices</dt><dd>${esc(r.props.values.join(", "))}</dd>` : ""}
        ${(r.redundant || []).length ? `<dt>Carries</dt><dd>${esc(r.redundant.map(d => d.name + (d.redundant_name !== d.name ? " ← " + d.redundant_name : "")).join(", "))}</dd>` : ""}</dl>
      ${factLine(x.facts)}
      <div class="rename"><input id="rnType" value="${esc(sel.id)}" aria-label="Rename ${esc(sel.id)}"><button class="btn btn-ghost btn-sm" id="rnTypeBtn" type="button">Rename</button></div>`;
    $("#rnTypeBtn").onclick = () => rename(origType(sel.id), $("#rnType").value.trim());
  }
}
function derivedField(type, prop){
  for (const r of state.suggestion.indexProvider.relations) for (const d of (r.redundant || [])) if (d.name === prop && (d.side || []).includes("entityB")) {
    const rt = state.suggestion.ontology.relationshipTypes.find(x => x.rType === r.type);
    if (rt && rt.ePairs.some(p => p.eTypeB === type)) return d.redundant_name;
  }
  return null;
}
function factLine(f){
  if (!f || !Object.keys(f).length) return "";
  return `<p class="facts">${Object.entries(f).map(([k, v]) => `${esc(k)}: ${esc(Array.isArray(v) ? v.slice(0, 6).join(", ") + (v.length > 6 ? ", …" : "") : typeof v === "object" ? JSON.stringify(v) : fmt(v))}`).join(" · ")}</p>`;
}
function rename(key, to){
  if (!to) return;
  const cur = key.includes(".") ? key.split(".").slice(1).join(".") : key;
  const shown = state.renames[key] || shownRequestRenames()[key] || cur;
  if (to === shown) return;
  if (to === cur) delete state.renames[key]; else state.renames[key] = to;
  renderRenames(); syncButtons();
}

function renderChoices(){
  const alts = state.suggestion.alternatives || [];
  if (!alts.length){ $("#choices").innerHTML = `<p class="small">The data settled everything.</p>`; return; }
  const order = a => a.confidence === "LOW" ? 0 : a.confidence === "MEDIUM" ? 1 : 2;
  $("#choices").innerHTML = alts.slice().sort((a, b) => order(a) - order(b)).map((a, i) => {
    const key = origElement(a.element), cur = state.choices[key] || a.chosen;
    return `<div class="choice${state.choices[key] && state.choices[key] !== a.chosen ? " changed" : ""}"><p>${esc(a.question)} <span class="conf ${a.confidence}">${a.confidence}</span></p>
      ${a.options.map(o => `<label><input type="radio" name="alt${i}" value="${esc(o.id)}" data-el="${esc(key)}" data-chosen="${esc(a.chosen)}" ${o.id === cur ? "checked" : ""}> ${esc(o.description)}</label>`).join("")}</div>`;
  }).join("");
  $$("#choices input").forEach(inp => inp.addEventListener("change", () => {
    if (inp.value === inp.dataset.chosen && !(state.request.choices || {})[inp.dataset.el]) delete state.choices[inp.dataset.el];
    else state.choices[inp.dataset.el] = inp.value;
    inp.closest(".choice").classList.toggle("changed", inp.value !== inp.dataset.chosen);
    syncButtons();
  }));
}
function origElement(element){   // property:Type.prop as the rules named it
  const m = /^property:([^.]+)\.(.+)$/.exec(element);
  return m ? `property:${origType(m[1])}.${origProp(m[1], m[2])}` : element;
}
function renderRenames(){
  const all = Object.assign({}, shownRequestRenames(), state.renames);
  const keys = Object.keys(all);
  $("#renames").innerHTML = keys.length ? keys.map(k => `<div class="rn"><span>${esc(k)} → <b>${esc(all[k])}</b></span><button type="button" data-k="${esc(k)}" title="Remove">✕</button></div>`).join("")
    : `<p class="small">Rename a type or a property in the panel above; the names are listed here.</p>`;
  $$("#renames button").forEach(b => b.onclick = () => { delete state.renames[b.dataset.k]; if (state.request && state.request.renames) delete state.request.renames[b.dataset.k]; renderRenames(); syncButtons(); });
}
function pending(){
  const req = state.request || {};
  const choices = Object.assign({}, req.choices || {}, state.choices), renames = Object.assign({}, req.renames || {}, state.renames);
  const changed = JSON.stringify(choices) !== JSON.stringify(req.choices || {}) || JSON.stringify(renames) !== JSON.stringify(req.renames || {});
  return {choices, renames, changed};
}
function cliFor(req){
  const q = v => `'${String(v).replace(/'/g, "'\\''")}'`;
  return `tools/map_index.py suggest ${req.indices.map(q).join(" ")}${req.ontology ? " --name " + q(req.ontology) : ""}`
    + Object.entries(req.choices || {}).map(([k, v]) => ` \\\n    --choose ${q(k + "=" + v)}`).join("")
    + Object.entries(req.renames || {}).map(([k, v]) => ` \\\n    --rename ${q(k + "=" + v)}`).join("");
}
function syncButtons(){
  const p = pending();
  $("#applyBtn").disabled = !state.suggestion || !p.changed;
  $("#validateBtn").disabled = !state.suggestion;
  $("#registerBtn").disabled = !live() || !state.suggestion;
  $("#downloadBtn").disabled = !state.suggestion;
  const box = $("#applyCli");
  if (state.request && (p.changed || Object.keys(p.choices).length || Object.keys(p.renames).length)){
    box.hidden = false; box.innerHTML = `<button class="copy">Copy</button>` + esc(cliFor(Object.assign({}, state.request, {choices: p.choices, renames: p.renames})));
  } else box.hidden = true;
}
$("#applyBtn").addEventListener("click", async () => {
  const p = pending();
  if (!live()){ $("#applyOut").innerHTML = `<span class="status">Connect your engine to suggest again with these; or run the command below.</span>`; return; }
  const req = Object.assign({}, state.request, {choices: p.choices, renames: p.renames});
  if (await suggest(req, $("#applyOut"))) { state.choices = {}; state.renames = {}; renderRenames(); syncButtons(); }
});
$("#resetBtn").addEventListener("click", () => { state.choices = {}; state.renames = {}; renderChoices(); renderRenames(); syncButtons(); $("#applyOut").innerHTML = ""; });
function renderNotes(){
  const n = state.suggestion.notes || [];
  $("#notesCard").hidden = !n.length; $("#notes").innerHTML = n.map(x => `<li>${esc(x)}</li>`).join("");
}

/* ------------------------------------------------------------------ step 3: check */
$("#validateBtn").addEventListener("click", async () => {
  if (!live()){
    const s = R.samples.find(x => x.id === state.sample);
    renderReport(s && s.report, "recorded");
    $("#validateOut").innerHTML = `<span class="demo-flag">recorded</span>`; return;
  }
  $("#validateOut").innerHTML = `<span class="spin"></span> Checking against the data…`;
  try {
    const r = (await api("/mapping/validate", {body: {ontology: state.suggestion.ontology, indexProvider: state.suggestion.indexProvider}})).data;
    state.report = r; renderReport(r);
    $("#validateOut").innerHTML = r.ok ? `<span class="status ok"><b>No errors.</b></span>` : `<span class="status err">${r.errors} error${r.errors > 1 ? "s" : ""}: registering would give a broken graph.</span>`;
  } catch(e){ $("#validateOut").innerHTML = `<span class="status err">${esc(e.message)}</span>`; }
});
function renderReport(r){
  if (!r){ $("#findings").innerHTML = `<p class="small">Not run yet.</p>`; $("#recs").innerHTML = `<p class="small">Not run yet.</p>`; return; }
  const sevOrder = {ERROR: 0, WARNING: 1, INFO: 2};
  const fs = r.findings.slice().sort((a, b) => sevOrder[a.severity] - sevOrder[b.severity]);
  $("#findings").innerHTML = `<div class="summary"><span class="sev ERROR">${r.errors} errors</span><span class="sev WARNING">${r.warnings} warnings</span><span class="sev INFO">${r.infos} info</span></div>`
    + fs.map(f => `<div class="finding"><span class="sev ${f.severity}">${f.severity}</span><div><b>${esc(f.check)}</b> <span class="el">${esc(f.element)}</span><br>${esc(f.message)}</div></div>`).join("");
  const recs = r.recommendations || [];
  $("#recs").innerHTML = recs.length ? recs.map(x => `<div class="rec"><span class="pill">${esc(x.kind)}</span> <span class="el small">${esc(x.element)}</span><p>${esc(x.advice)}</p>
      ${x.change ? `<pre class="code has-copy"><button class="copy">Copy</button>${esc(JSON.stringify(x.change, null, 2))}</pre>` : ""}</div>`).join("")
    : `<p class="small">Nothing to add.</p>`;
}

/* ------------------------------------------------------------------ step 4: register, query */
function firstQueries(o){
  const out = [];
  (o.relationshipTypes || []).forEach(r => (r.ePairs || []).forEach(p => out.push(`MATCH (a:${p.eTypeA})-[r:${r.rType}]->(b:${p.eTypeB}) RETURN *`)));
  (o.entityTypes || []).forEach(e => out.push(`MATCH (n:${e.eType}) RETURN *`));
  return out;
}
$("#registerBtn").addEventListener("click", async () => {
  const out = $("#registerOut"), s = state.suggestion;
  out.innerHTML = `<span class="spin"></span> Checking and registering ${esc(s.ontology.ont)}…`;
  try {
    const r = (await api("/mapping/register", {body: {ontology: s.ontology, indexProvider: s.indexProvider, force: $("#forceIn").checked}})).data;
    renderReport(r.report); state.registered = s.ontology.ont;
    out.innerHTML = `<span class="status ok"><b>${esc(r.message)}</b>${r.initialized ? "" : " (not initialised)"}</span>`;
    runQueries();
  } catch(e){
    if (e.status === 409 && e.body && e.body.data){ renderReport(e.body.data.report); out.innerHTML = `<span class="status err">Not registered: the checks found errors (step 3). Fix them, or force it.</span>`; }
    else out.innerHTML = `<span class="status err">${esc(e.message)}</span>`;
  }
});
function found(v, key){
  if (v && typeof v === "object"){ if (!Array.isArray(v) && v[key] && (!Array.isArray(v[key]) || v[key].length)) return v[key]; for (const x of Object.values(v)) { const r = found(x, key); if (r) return r; } }
  return null;
}
async function runQueries(){
  const qs = firstQueries(state.suggestion.ontology), results = qs.map(q => ({cypher: q, rows: null}));
  renderQueries(results);
  for (const r of results){
    try {
      const d = await api("/query/cypher/run", {params: {cypher: r.cypher, ontology: state.registered, pageSize: 10}});
      const rows = found(d, "assignments") || [], err = found(d, "errorDescription");
      r.rows = err ? null : rows.length; r.error = err || null;
      r.ids = rows.slice(0, 5).map(a => (a.entities || []).map(e => e.eType + ":" + e.id).join(" "));
    } catch(e){ r.error = e.message; }
    renderQueries(results);
  }
}
function renderQueries(results, recorded){
  if (!results || !results.length){ $("#queries").innerHTML = `<p class="small">After registering.</p>`; return; }
  $("#queries").innerHTML = (recorded ? `<p class="small"><span class="demo-flag">recorded</span> First 10 rows of each, recorded after registering the suggestion.</p>` : "")
    + results.map(r => `<div class="qrow"><code>${esc(r.cypher)}</code><span class="n">${r.error ? `<span style="color:var(--bad)">error</span>` : r.rows == null ? `<span class="spin"></span>` : r.rows + " rows"}</span><span></span>
      ${r.error ? `<div class="ids" style="color:var(--bad)">${esc(r.error)}</div>` : (r.ids || []).length ? `<div class="ids">${esc(r.ids.join("  ·  "))}</div>` : ""}</div>`).join("");
}
$("#downloadBtn").addEventListener("click", () => {
  const s = state.suggestion, name = s.ontology.ont;
  [[name + ".json", s.ontology], [name + "-indexProvider.json", s.indexProvider]].forEach(([f, v], i) => setTimeout(() => {
    const a = document.createElement("a"); a.href = URL.createObjectURL(new Blob([JSON.stringify(v, null, 2) + "\n"], {type: "application/json"}));
    a.download = f; document.body.appendChild(a); a.click(); a.remove();
  }, i * 300));
});
function renderPair(){
  const s = state.suggestion; if (!s) return;
  $("#pairJson").innerHTML = `<button class="copy">Copy</button>` + esc(JSON.stringify(state.tab === "ont" ? s.ontology : s.indexProvider, null, 2));
  $$(".tabs .tab").forEach(t => t.setAttribute("aria-selected", String(t.dataset.t === state.tab)));
}
$$(".tabs .tab").forEach(t => t.addEventListener("click", () => { state.tab = t.dataset.t; renderPair(); }));

/* ------------------------------------------------------------------ start */
renderSamples();
setMode("demo");
if (R.samples.length){
  const s = R.samples[0];
  $("#indicesIn").value = s.indices.join(" "); $("#nameIn").value = s.ontology;
  state.sample = s.id; state.request = {indices: s.indices, ontology: s.ontology, choices: {}, renames: {}};
  setSuggestion(s.suggestion, null); renderSamples();
}
try { if (localStorage.getItem(LS)) connect(); } catch(e){}
})();
