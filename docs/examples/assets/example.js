/* The example tutorial pages (docs/examples/<name>/index.html) share this script. Each page defines window.EXAMPLE in
   its data.js: the ontology (entity and relationship types, with their properties), the index layout, sample stored
   documents, the queries and the projection walkthrough. This script draws the schema, the index map, the query
   workbench and the projection lab from it.

   With a YANG-DB engine reachable from the browser (default http://localhost:8888/fuse; the engine answers every
   origin, CORS *), queries run live. Without one, the page shows responses recorded from a real engine (recorded.js,
   written by docker/e2e/record_example_pages.py), labelled as recorded.

   A query is Cypher ("cypher") or V1 JSON ("v1", sent to POST /query/v1/run); "later" shows the Cypher it will be
   once a planned feature lands. The schema, index map and projection lab are drawn only when the page has them. */
(function(){
"use strict";
const X = window.EXAMPLE;
/* A page may show its data in several layouts (Flights: reshaped into YANG-DB's layout, or the sample index as it
   is). X.layouts lists them; the chosen one (?layout=<id>, else the last one chosen, else the first) is merged into X
   before anything is drawn: its ontology, per-type overrides, the types and queries it lacks, and its recordings. */
const LAYOUT = (() => {
  if (!X.layouts || !X.layouts.length) return null;
  let id = new URLSearchParams(location.search).get("layout");
  try { id = id || localStorage.getItem("yangdb-layout-" + X.id); } catch(e){}
  const L = X.layouts.find(l => l.id === id) || X.layouts[0];
  if (L.ontology) X.ontology = L.ontology;
  const drop = new Set(L.drop || []);
  X.relations = X.relations.filter(r => !drop.has(r.type));
  X.entities = X.entities.filter(e => !drop.has(e.type));
  X.queries = X.queries.filter(q => !drop.has(q.id));
  const over = L.types || {};
  [...X.entities, ...X.relations].forEach(x => { if (over[x.type]) Object.assign(x, over[x.type]); });
  ["countNote", "reading"].forEach(k => { if (L[k] !== undefined) X[k] = L[k]; });
  return L;
})();
const root = document.documentElement;
const reduce = matchMedia("(prefers-reduced-motion: reduce)").matches;
const $ = (s, el) => (el || document).querySelector(s);
const $$ = (s, el) => [...(el || document).querySelectorAll(s)];
const esc = s => String(s ?? "").replace(/[&<>"']/g, c => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
const fmt = n => n == null || n === "" ? "–" : typeof n === "number" ? n.toLocaleString("en-US", {maximumFractionDigits: 2}) : String(n);
const css = n => getComputedStyle(root).getPropertyValue(n).trim();
const ENT = Object.fromEntries(X.entities.map(e => [e.type, e]));
const REL = Object.fromEntries(X.relations.map(r => [r.type, r]));
const colorVar = t => `var(--${(ENT[t] || {}).color || "accent"})`;
const NUMERIC = new Set(["int", "long", "float", "double"]);
const LS = "yangdb-example-engine";

/* ------------------------------------------------------------------ layout switch */
if (LAYOUT){
  // text that belongs to one layout: data-layout="<id>"
  document.querySelectorAll("[data-layout]").forEach(el => { el.hidden = el.dataset.layout !== LAYOUT.id; });
  document.querySelectorAll(".layout-switch").forEach(box => {
    box.innerHTML = X.layouts.map(l => `<button type="button" aria-pressed="${l.id === LAYOUT.id}" data-l="${l.id}" title="${(l.title || "").replace(/"/g, "&quot;")}">${l.label}</button>`).join("");
    box.addEventListener("click", ev => {
      const b = ev.target.closest("button"); if (!b || b.dataset.l === LAYOUT.id) return;
      try { localStorage.setItem("yangdb-layout-" + X.id, b.dataset.l); } catch(e){}
      const u = new URL(location.href); u.searchParams.set("layout", b.dataset.l); location.href = u.toString();
    });
  });
}

/* ------------------------------------------------------------------ theme, nav, reveal */
try { const t = localStorage.getItem("yangdb-theme"); if (t) root.dataset.theme = t; } catch(e){}
$("#themeBtn").addEventListener("click", () => {
  const dark = root.dataset.theme ? root.dataset.theme === "dark" : !matchMedia("(prefers-color-scheme: light)").matches;
  root.dataset.theme = dark ? "light" : "dark";
  try { localStorage.setItem("yangdb-theme", root.dataset.theme); } catch(e){}
  readColors(); rgraph && rgraph.draw();
});
const nav = $("#nav");
addEventListener("scroll", () => nav.classList.toggle("scrolled", scrollY > 8), {passive:true});
const io = "IntersectionObserver" in window ? new IntersectionObserver(es => es.forEach(e => { if (e.isIntersecting){ e.target.classList.add("in"); io.unobserve(e.target); } }), {rootMargin:"0px 0px -8% 0px"}) : null;
$$(".reveal").forEach(el => io ? io.observe(el) : el.classList.add("in"));

let COLORS = {};
function readColors(){ COLORS = {}; X.entities.forEach(e => COLORS[e.type] = css("--" + e.color)); COLORS._edge = css("--edge"); COLORS._text = css("--text"); COLORS._text2 = css("--text-2"); COLORS._accent = css("--accent"); COLORS._surface = css("--surface"); }
readColors();

/* ------------------------------------------------------------------ highlighting */
const KW = new Set(["match","where","return","and","or","not","count","distinct","as","optional","with","limit"]);
function hlCypher(src){
  const re = /('[^']*'|"[^"]*")|(:)(\s*)([A-Za-z_]\w*)|([A-Za-z_]\w*)|(\d+(?:\.\d+)?)|([{}()\[\]<>\-])/g;
  let out = "", at = 0, m;
  while ((m = re.exec(src))){
    out += esc(src.slice(at, m.index)); at = re.lastIndex;
    const [all, str, colon, sp, lab, w, num, punc] = m;
    if (str) out += `<span class="s">${esc(str)}</span>`;
    else if (colon) out += `:${sp}<span class="${/^[A-Z]{2,}$/.test(lab) ? "c" : "l"}">${esc(lab)}</span>`;
    else if (w) out += KW.has(w.toLowerCase()) ? `<span class="k">${esc(w)}</span>` : /^[A-Z]{3,}$/.test(w) ? `<span class="c">${esc(w)}</span>` : esc(w);
    else if (num) out += `<span class="n">${num}</span>`;
    else if (punc) out += `<span class="p">${esc(punc)}</span>`;
    else out += esc(all);
  }
  return out + esc(src.slice(at));
}
function hlJson(v, ind = "", hot){
  const nl = "\n" + ind + "  ";
  if (v === null) return `<span class="jb">null</span>`;
  if (typeof v === "string") return `<span class="js">${esc(JSON.stringify(v))}</span>`;
  if (typeof v === "number" || typeof v === "boolean") return `<span class="${typeof v === "number" ? "jn" : "jb"}">${v}</span>`;
  if (Array.isArray(v)) return v.length ? "[" + v.map(x => nl + hlJson(x, ind + "  ", hot)).join(",") + "\n" + ind + "]" : "[]";
  const ks = Object.keys(v);
  return ks.length ? "{" + ks.map(k => nl + `<span class="jk${hot && hot.has(k) ? " hlf" : ""}">${esc(JSON.stringify(k))}</span>: ` + hlJson(v[k], ind + "  ", hot)).join(",") + "\n" + ind + "}" : "{}";
}
function copyText(text, btn){
  const label = btn.dataset.label || btn.textContent;
  btn.dataset.label = label;
  const done = () => { btn.textContent = "Copied"; setTimeout(() => { btn.textContent = label; }, 1300); };
  if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(text).then(done, fallback); else fallback();
  function fallback(){ const ta = document.createElement("textarea"); ta.value = text; ta.style.position = "fixed"; ta.style.opacity = "0"; document.body.appendChild(ta); ta.select(); try { document.execCommand("copy"); done(); } catch(e){} ta.remove(); }
}
/* <pre class="code"> blocks with data-copy get a copy button */
function codeBlock(html, copy, extra){
  return `<pre class="code${copy != null ? " has-copy" : ""}${extra ? " " + extra : ""}">${copy != null ? `<button class="copy" data-copy="${esc(copy)}">Copy</button>` : ""}${html}</pre>`;
}
document.addEventListener("click", e => {
  const b = e.target.closest(".copy");
  if (!b) return;
  if (b.dataset.copy != null) copyText(b.dataset.copy, b);
  else { const pre = b.parentElement; copyText([...pre.childNodes].filter(n => n !== b).map(n => n.textContent).join("").trim(), b); }
});

/* ------------------------------------------------------------------ engine connection */
const liveCounts = {};   // logical counts per type, from "Count through YANG-DB"
const state = { base: "http://localhost:8888/fuse", mode: "demo", ontology: false, version: null };
try { const b = localStorage.getItem(LS); if (b) state.base = b; } catch(e){}
const recorded = () => window.RECORDED || null;
const live = () => state.mode === "live";

function url(path, params){
  const q = params ? new URLSearchParams(Object.entries(params).filter(([, v]) => v != null && v !== "")).toString() : "";
  return state.base.replace(/\/+$/, "") + path + (q ? "?" + q : "");
}
const sq = t => "'" + String(t).replace(/'/g, "'\\''") + "'";
const curl = (path, params, method, body) => `curl${method && method !== "GET" ? " -X " + method : ""} -H 'Accept: application/json'${body != null ? ` -H 'Content-Type: application/json' -d ${sq(body)}` : ""} ${sq(url(path, params))}`;
function errText(body, text){   // {data: {errorDescription}}, {error: {error: {errorDescription}}} or {message}
  const pick = o => o && typeof o === "object" ? (o.errorDescription || pick(o.error)) : null;
  return pick(body && body.data) || pick(body && body.error) || (body && body.message) || String(text || "").slice(0, 300) || "no details";
}
async function api(path, params, opt = {}){
  const ctl = new AbortController(), to = setTimeout(() => ctl.abort(), opt.timeout || 120000);
  let r;
  try { r = await fetch(url(path, params), Object.assign({method: opt.method || "GET", headers: Object.assign({Accept: "application/json"}, opt.body != null ? {"Content-Type": "application/json"} : {}), signal: ctl.signal, cache: "no-store"}, opt.body != null ? {body: opt.body} : {})); }
  catch(e){
    const blocked = location.protocol === "https:" && /^http:/.test(state.base) && !/\/\/(localhost|127\.0\.0\.1)\b/.test(state.base);
    // Before 0.12.0 the engine's 404 and 500 answers carried no CORS header (KNOWN_ISSUES A12), so the browser reports them as a failed
    // request. Once the engine is known to answer, that is the likely cause.
    const opaque = live() && e.name !== "AbortError";
    const err = new Error(e.name === "AbortError" ? "the request timed out" : blocked ? "the browser blocked an http:// request from this https:// page; open the page from a local copy instead (see Connect)"
      : opaque ? `the engine answered with an error the browser can't read (probably HTTP 404 or 500; the engine log has it)${/\/projection/.test(path) ? ". Reading saved results needs YANG-DB 0.10.1 or later" : ""}` : `could not reach ${state.base}`);
    err.opaque = opaque; throw err;
  } finally { clearTimeout(to); }
  const text = await r.text();
  let body = null; try { body = JSON.parse(text); } catch(e){}
  if (!r.ok) {
    const old = r.status === 404 && /\/projection/.test(path) ? " (reading saved results needs YANG-DB 0.10.1 or later)" : "";
    const err = new Error(`HTTP ${r.status}: ${errText(body, text)}${old}`); err.status = r.status; throw err;
  }
  return body == null ? text : body;
}
function cursorPage(body){
  const d = body && body.data;
  if (!d) throw new Error("unexpected response: " + JSON.stringify(body).slice(0, 200));
  if (d.errorDescription || d.error) throw new Error(errText(body));
  const c = (d.cursorResourceInfos || [])[0];
  if (!c) throw new Error("the response has no cursor");
  if (c.error) throw new Error(errText({data: c.error}));
  const p = (c.pageResourceInfos || [])[0];
  return {queryId: d.resourceId, data: (p && p.data) || {}, elapsed: +body.totalElapsed || null};
}
const runQuery = (cypher, extra) => api("/query/cypher/run", Object.assign({cypher, ontology: X.ontology}, extra));

const pill = $("#conn");
function setMode(mode, note){
  state.mode = mode;
  pill.dataset.state = mode === "live" ? (state.ontology ? "live" : "warn") : mode === "demo" ? "demo" : "";
  $("span", pill).textContent = mode === "live" ? (state.ontology ? "Live engine" : "Engine: no " + X.ontology) : mode === "checking" ? "Connecting…" : "Recorded results";
  pill.title = mode === "live" ? "Connected to " + state.base : "Not connected to an engine: showing recorded results. Click to connect.";
  $$("[data-live-only]").forEach(el => el.disabled = mode !== "live");
  $$(".demo-flag").forEach(el => el.hidden = mode === "live");
  if (note !== undefined) $("#connNote").innerHTML = note;
  document.dispatchEvent(new CustomEvent("modechange"));
}
pill.addEventListener("click", () => { $("#connect").scrollIntoView({behavior: reduce ? "auto" : "smooth"}); setTimeout(() => $("#engineUrl").focus(), 400); });

async function connect(quiet){
  const checks = $("#checks");
  const items = [["reach", `The engine answers at <code>${esc(state.base)}/health</code>`], ["ont", `The <b>${esc(X.ontology)}</b> ontology is registered`], ["data", `The ${esc(X.entities.find(e => e.docs).type)} index has data`]];
  checks.innerHTML = items.map(([k, t]) => `<li id="ck-${k}">${t}</li>`).join("");
  const mark = (k, cls, extra) => { const li = $("#ck-" + k); li.className = cls; if (extra) li.insertAdjacentHTML("beforeend", ` <span class="small">${extra}</span>`); };
  setMode("checking");
  mark("reach", "wait");
  try {
    const h = await api("/health", null, {timeout: quiet ? 2500 : 8000});
    if (!/alive/i.test(String(h))) throw new Error("unexpected answer: " + String(h).slice(0, 80));
    mark("reach", "ok");
  } catch(e){
    mark("reach", "bad", esc(e.message));
    setMode("demo", quiet ? "" : `<span class="status err">Not connected: ${esc(e.message)}. The page keeps showing recorded results.</span>`);
    return false;
  }
  mark("ont", "wait");
  try {
    const o = await api("/catalog/ontology/" + encodeURIComponent(X.ontology));
    state.ontology = !!(o && o.data && (o.data.ont === X.ontology || (o.data.entityTypes || []).length));
  } catch(e){ state.ontology = false; }
  mark("ont", state.ontology ? "ok" : "bad", state.ontology ? "" : "not yet: run the load step below");
  let rows = 0;
  if (state.ontology){
    mark("data", "wait");
    const first = X.entities.find(e => e.docs);
    try { rows = countOf(cursorPage(await runQuery(`Match (x:${first.type}) return *`, {cursorType: "count"})).data, first.type); } catch(e){}
    mark("data", rows ? "ok" : "bad", rows ? `${fmt(rows)} ${esc(first.type)} entities` : "empty: run the load step below");
  } else mark("data", "bad");
  try { localStorage.setItem(LS, state.base); } catch(e){}
  setMode("live", state.ontology && rows ? `<span class="status ok"><b>Connected.</b>&nbsp;Queries on this page now run on your engine.</span>` : `<span class="status">Connected, but the ${esc(X.ontology)} data isn't loaded yet. Load it below, then connect again.</span>`);
  return true;
}
$("#connectForm").addEventListener("submit", e => { e.preventDefault(); state.base = $("#engineUrl").value.trim().replace(/\/+$/, "") || state.base; connect(false); });
$("#engineUrl").value = state.base;
$("#demoBtn").addEventListener("click", () => setMode("demo", `<span class="status">Showing recorded results.</span>`));

/* one-click load (Dragons): POST {base}/dragons/tutorial/load?reset=true */
const loadBtn = $("#oneClickLoad");
if (loadBtn) loadBtn.addEventListener("click", async () => {
  if (!confirm(`This drops the ${X.ontology} indices on ${state.base} and loads the tutorial data again. Continue?`)) return;
  const out = $("#loadOut");
  loadBtn.disabled = true; out.innerHTML = `<span class="spin"></span> Loading… (about a minute)`;
  try {
    const r = await api(X.oneClickLoad, {reset: "true"}, {method: "POST", timeout: 600000});
    out.innerHTML = r && r.ok ? `<span class="status ok"><b>Loaded.</b>&nbsp;Connecting again…</span>` : `<span class="status err">The load reported problems: ${esc(JSON.stringify(r).slice(0, 300))}</span>`;
    if (r && r.ok) connect(false);
  } catch(e){ out.innerHTML = `<span class="status err">${esc(e.message)}</span>`; }
  finally { loadBtn.disabled = !live(); }
});

/* ------------------------------------------------------------------ hero graph */
(function hero(){
  const canvas = $("#heroGraph"); if (!canvas) return;
  const ctx = canvas.getContext("2d");
  let W = 0, H = 0, seed = 11;
  const rnd = () => (seed = (seed * 16807) % 2147483647) / 2147483647;
  const nodes = [], edges = [], byType = {};
  const total = X.entities.reduce((s, e) => s + Math.log10((e.docs || 1) + 1), 0);
  X.entities.forEach(e => { byType[e.type] = []; const n = Math.max(2, Math.round(46 * Math.log10((e.docs || 1) + 1) / total)); for (let i = 0; i < n; i++){ const v = {t: e.type, x: 0, y: 0, vx: 0, vy: 0, r: 3 + Math.min(5, 12 / n + 2)}; nodes.push(v); byType[e.type].push(v); } });
  X.relations.forEach(r => r.pairs.forEach(([a, b]) => { const A = byType[a], B = byType[b]; if (!A || !B) return; for (let i = 0; i < Math.min(14, A.length + B.length); i++){ const u = A[Math.floor(rnd() * A.length)], v = B[Math.floor(rnd() * B.length)]; if (u !== v) edges.push([u, v]); } }));
  function resize(){ const d = Math.min(devicePixelRatio || 1, 2), r = canvas.getBoundingClientRect(); W = r.width; H = r.height; canvas.width = W * d; canvas.height = H * d; ctx.setTransform(d, 0, 0, d, 0, 0); }
  const center = () => W > 900 ? {x: W * .74, y: H * .5} : {x: W * .5, y: H * .5};
  resize(); const c0 = center(); nodes.forEach(n => { n.x = c0.x + (rnd() - .5) * 300; n.y = c0.y + (rnd() - .5) * 300; });
  addEventListener("resize", resize);
  let t = 0;
  function frame(){
    const c = center();
    for (let i = 0; i < nodes.length; i++) for (let j = i + 1; j < nodes.length; j++){ const a = nodes[i], b = nodes[j]; let dx = a.x - b.x, dy = a.y - b.y, d2 = dx * dx + dy * dy + .01; if (d2 > 40000) continue; const f = 700 / d2; a.vx += dx * f / 10; a.vy += dy * f / 10; b.vx -= dx * f / 10; b.vy -= dy * f / 10; }
    edges.forEach(([a, b]) => { const dx = b.x - a.x, dy = b.y - a.y, d = Math.hypot(dx, dy) || 1, f = (d - 60) * .004; a.vx += dx / d * f * 10; a.vy += dy / d * f * 10; b.vx -= dx / d * f * 10; b.vy -= dy / d * f * 10; });
    nodes.forEach(n => { n.vx += (c.x - n.x) * .0012; n.vy += (c.y - n.y) * .0012; n.vx *= .86; n.vy *= .86; n.x += n.vx; n.y += n.vy; });
    t += .01;
    ctx.clearRect(0, 0, W, H);
    ctx.lineWidth = 1;
    edges.forEach(([a, b], i) => { ctx.strokeStyle = COLORS._edge; ctx.globalAlpha = .55 + .45 * Math.sin(t * 2 + i); ctx.beginPath(); ctx.moveTo(a.x, a.y); ctx.lineTo(b.x, b.y); ctx.stroke(); });
    ctx.globalAlpha = 1;
    nodes.forEach(n => { ctx.fillStyle = COLORS[n.t]; ctx.shadowColor = COLORS[n.t]; ctx.shadowBlur = 10; ctx.beginPath(); ctx.arc(n.x, n.y, n.r, 0, 6.283); ctx.fill(); });
    ctx.shadowBlur = 0;
    if (!reduce) requestAnimationFrame(frame);
  }
  if (reduce) { for (let i = 0; i < 300; i++) frame(); } else frame();
})();

/* ------------------------------------------------------------------ schema graph (SVG) */
const SVGNS = "http://www.w3.org/2000/svg";
function svgEl(tag, attrs, parent){ const e = document.createElementNS(SVGNS, tag); for (const k in attrs) e.setAttribute(k, attrs[k]); if (parent) parent.appendChild(e); return e; }
const EDGES = [];   // one per (relation, pair)
X.relations.forEach(r => r.pairs.forEach(([a, b]) => { if (ENT[a] && ENT[b]) EDGES.push({rel: r.type, a, b}); }));
(function assignCurves(){
  const groups = {};
  EDGES.forEach(e => { const k = e.a === e.b ? "self:" + e.a : [e.a, e.b].sort().join("|"); (groups[k] = groups[k] || []).push(e); });
  Object.values(groups).forEach(g => g.forEach((e, i) => { e.k = i; e.n = g.length; }));
})();

function schemaGraph(svg, opts){
  const R = opts.r || 38, pos = {}, nodeEls = {}, edgeEls = [];
  X.entities.forEach(e => pos[e.type] = {x: e.x, y: e.y});
  svg.setAttribute("viewBox", opts.viewBox || "0 0 1000 600");
  const defs = svgEl("defs", {}, svg);
  [["arr", "var(--border-2)"], ["arr-on", "var(--accent)"]].forEach(([n, c]) => {   // context-stroke isn't everywhere yet
    const mk = svgEl("marker", {id: `${opts.id}-${n}`, viewBox: "0 0 10 10", refX: 9, refY: 5, markerWidth: 7, markerHeight: 7, orient: "auto"}, defs);
    svgEl("path", {d: "M0 0L10 5L0 10z", style: `fill:${c}`}, mk);
  });
  const gE = svgEl("g", {}, svg), gN = svgEl("g", {}, svg);
  EDGES.forEach(e => {
    const g = svgEl("g", {class: "ge", "data-rel": e.rel}, gE);
    const hit = svgEl("path", {class: "hit"}, g);
    const line = svgEl("path", {class: "line", "marker-end": `url(#${opts.id}-arr)`}, g);
    let rect, text;
    if (opts.labels !== false){ rect = svgEl("rect", {height: 20, rx: 6}, g); text = svgEl("text", {}, g); text.textContent = e.rel; }
    edgeEls.push({e, g, hit, line, rect, text});
    if (opts.onEdge) g.addEventListener("click", () => opts.onEdge(e.rel));
  });
  X.entities.forEach(ent => {
    const g = svgEl("g", {class: "gn", style: `--c:${colorVar(ent.type)}`, tabindex: opts.interactive ? 0 : -1, role: opts.interactive ? "button" : "img", "aria-label": ent.type}, gN);
    svgEl("circle", {class: "halo", r: R}, g);
    svgEl("circle", {class: "bg", r: R}, g);
    const t = svgEl("text", {y: opts.sub === false ? 5 : -1}, g); t.textContent = ent.type;
    if (opts.sub !== false){ const s = svgEl("text", {class: "sub", y: 15}, g); s.textContent = ent.docs != null ? fmt(ent.docs) : ent.subtypes ? "class" : ent.derivedFrom ? "derived" : "nested"; ent._sub = s; }
    nodeEls[ent.type] = g;
    if (opts.interactive){
      let drag = null;
      g.addEventListener("pointerdown", ev => { const p = svgPoint(svg, ev); drag = {dx: pos[ent.type].x - p.x, dy: pos[ent.type].y - p.y, moved: false}; g.setPointerCapture(ev.pointerId); });
      g.addEventListener("pointermove", ev => { if (!drag) return; const p = svgPoint(svg, ev); const vb = svg.viewBox.baseVal; pos[ent.type] = {x: Math.max(R, Math.min(vb.width - R, p.x + drag.dx)), y: Math.max(R, Math.min(vb.height - R, p.y + drag.dy))}; drag.moved = true; layout(); });
      g.addEventListener("pointerup", () => { if (drag && !drag.moved && opts.onNode) opts.onNode(ent.type); drag = null; });
      g.addEventListener("keydown", ev => { if (ev.key === "Enter" || ev.key === " "){ ev.preventDefault(); opts.onNode(ent.type); } });
      g.addEventListener("mouseenter", () => hover(ent.type)); g.addEventListener("mouseleave", () => hover(null));
    }
  });
  function hover(t){ if (!opts.interactive) return; edgeEls.forEach(x => x.g.classList.toggle("near", !!t && (x.e.a === t || x.e.b === t))); }
  function layout(){
    edgeEls.forEach(({e, hit, line, rect, text}) => {
      const A = pos[e.a], B = pos[e.b];
      let d, lx, ly;
      if (e.a === e.b){
        const ang = (opts.loopAngle && opts.loopAngle[e.a] != null ? opts.loopAngle[e.a] : -90) * Math.PI / 180 + (e.k - (e.n - 1) / 2) * .95;
        const L = R + 62 + e.k * 6, s = .42, c = .75;
        const p1 = [A.x + R * Math.cos(ang - s), A.y + R * Math.sin(ang - s)], p2 = [A.x + R * Math.cos(ang + s), A.y + R * Math.sin(ang + s)];
        const c1 = [A.x + L * 1.25 * Math.cos(ang - c), A.y + L * 1.25 * Math.sin(ang - c)], c2 = [A.x + L * 1.25 * Math.cos(ang + c), A.y + L * 1.25 * Math.sin(ang + c)];
        d = `M${p1}C${c1} ${c2} ${p2}`; lx = A.x + L * .98 * Math.cos(ang); ly = A.y + L * .98 * Math.sin(ang);
      } else {
        const [P, Q] = e.a < e.b ? [A, B] : [B, A];            // a stable orientation for the offset
        const dx = Q.x - P.x, dy = Q.y - P.y, len = Math.hypot(dx, dy) || 1, nx = -dy / len, ny = dx / len;
        const off = (e.k - (e.n - 1) / 2) * 64;
        const C = {x: (A.x + B.x) / 2 + nx * off, y: (A.y + B.y) / 2 + ny * off};
        const u = (p, q) => { const vx = q.x - p.x, vy = q.y - p.y, l = Math.hypot(vx, vy) || 1; return {x: p.x + vx / l * (R + 2), y: p.y + vy / l * (R + 2)}; };
        const s = u(A, C), t = u(B, C);
        d = `M${s.x},${s.y}Q${C.x},${C.y} ${t.x},${t.y}`; lx = (s.x + 2 * C.x + t.x) / 4; ly = (s.y + 2 * C.y + t.y) / 4;
      }
      hit.setAttribute("d", d); line.setAttribute("d", d);
      if (text){ text.setAttribute("x", lx); text.setAttribute("y", ly); const w = e.rel.length * 7.2 + 14; rect.setAttribute("x", lx - w / 2); rect.setAttribute("y", ly - 10); rect.setAttribute("width", w); }
    });
    X.entities.forEach(e => nodeEls[e.type].setAttribute("transform", `translate(${pos[e.type].x},${pos[e.type].y})`));
  }
  layout();
  return {
    highlight(types, rels, focus){
      const any = types.length || rels.length;
      svg.classList.toggle("dim", !!any);
      for (const t in nodeEls) nodeEls[t].classList.toggle("on", types.includes(t));
      edgeEls.forEach(x => { const on = rels.includes(x.e.rel) && (!focus || !types.length || (types.includes(x.e.a) && types.includes(x.e.b)) || types.length === 1);
        x.g.classList.toggle("on", on); x.line.setAttribute("marker-end", `url(#${opts.id}-${on ? "arr-on" : "arr"})`); });
    },
    reset(){ X.entities.forEach(e => pos[e.type] = {x: e.x, y: e.y}); layout(); },
    setSub(type, text){ const e = ENT[type]; if (e && e._sub) e._sub.textContent = text; }
  };
}
function svgPoint(svg, ev){ const p = svg.createSVGPoint(); p.x = ev.clientX; p.y = ev.clientY; return p.matrixTransform(svg.getScreenCTM().inverse()); }

/* the types and relationship types a Cypher query mentions */
function patternOf(q){
  const types = new Set(), rels = new Set();
  for (const m of q.matchAll(/\(\s*\w*\s*:\s*([A-Za-z_]\w*)/g)) if (ENT[m[1]]) types.add(m[1]);
  for (const m of q.matchAll(/\b\w+\s*:\s*([A-Z]\w*)\b/g)) if (ENT[m[1]]) types.add(m[1]);   // WHERE p:Person
  for (const m of q.matchAll(/\[\s*\w*\s*:\s*([A-Za-z_]\w*)/g)) if (REL[m[1]]) rels.add(m[1]);
  return {types: [...types], rels: [...rels]};
}

/* the types and relationship types of a query, Cypher or V1 */
function patternOfQ(q){
  if (!q.v1) return patternOf(q.cypher);
  const els = q.v1.elements || [];
  return {types: [...new Set(els.map(e => e.eType).filter(t => ENT[t]))], rels: [...new Set(els.map(e => e.rType).filter(r => REL[r]))]};
}
/* the editor text of a query: Cypher as written, V1 JSON one element per line */
const v1Text = v => `{"ont": ${JSON.stringify(v.ont)}, "elements": [\n` + v.elements.map(e => "  " + JSON.stringify(e).replace(/([,:])(?=["{\[\w-])/g, "$1 ")).join(",\n") + "\n]}";
const qSource = q => q.v1 ? v1Text(q.v1) : q.cypher;
const norm = t => { try { return JSON.stringify(JSON.parse(t)); } catch(e){ return String(t).replace(/\s+/g, " ").trim(); } };

/* ------------------------------------------------------------------ schema explorer + inspector */
const inspector = $("#inspector");
const schema = $("#schemaSvg") ? schemaGraph($("#schemaSvg"), {id: "sg", interactive: true, viewBox: X.viewBox, loopAngle: X.loopAngle, onNode: t => inspect("e", t), onEdge: r => inspect("r", r)}) : null;
if (schema) $("#schemaReset").addEventListener("click", () => schema.reset());
function propChips(props){ return props.length ? `<div class="props">${props.map(([p, t]) => `<span class="prop">${esc(p)} <em>${esc(t || "")}</em></span>`).join("")}</div>` : `<p class="small" style="margin:0">No properties.</p>`; }
function partitionPill(x){ return x.subtypes ? `<span class="pill c4">a class</span>` : x.derivedFrom ? `<span class="pill c4">derived</span>` : x.layout === "field" ? `<span class="pill c4">a field</span>` : x.layout === "event" ? `<span class="pill good">as is</span>` : x.partition === "time" ? `<span class="pill warn">time partition</span>` : x.partition === "nested" ? `<span class="pill c4">nested</span>` : `<span class="pill">one index</span>`; }
function physicalOf(kind, x){
  const idx = x.index.map(i => `<code>${esc(i)}</code>`).join(" ");
  const parts = [];
  const host = X.entities.find(e => e.docs != null) || {index: []}, hostIdx = host.index.map(i => `<code>${esc(i)}</code>`).join(" ");
  if (kind === "e" && x.subtypes) parts.push(`No index and no documents: <code>${esc(x.type)}</code> stands for its subtypes (${x.subtypes.map(s => `<b>${esc(s)}</b>`).join(", ")}, set by <code>parentType</code> in the ontology). A query for it searches their indices, and each row keeps its stored type.`);
  else if (kind === "e" && x.derivedFrom) parts.push(`No documents and no index: each distinct value of <code>${esc(x.derivedFrom)}</code> in ${hostIdx} is one ${esc(x.type)}, and that value is its id.`);
  else if (kind === "e" && x.nestedIn) parts.push(`Stored inside each <b>${esc(x.nestedIn)}</b> document, as a nested field.`);
  else if (kind === "e" && x.layout === "event") parts.push(`One document per ${esc(x.type)} in ${idx}, as the source wrote it. Its id is the <code>${esc(x.idField)}</code> field, not the document <code>_id</code>.`);
  else if (kind === "e") parts.push(`One document per ${esc(x.type)} in ${idx}.`);
  if (kind === "e" && x.nested && x.nested.length) parts.push(`Carries nested ${x.nested.map(n => `<b>${esc(n)}</b>`).join(", ")} entities inside each document.`);
  if (kind === "r" && x.layout === "field") parts.push(`No documents of its own: the <code>${esc(x.field)}</code> field of each ${esc(x.pairs[0][0])} document in ${idx}. Stored once, followed either way: outwards it reads the field, inwards it searches it.`);
  else if (kind === "r" && x.partition === "nested") parts.push(`A nested field of ${idx}: no documents of its own.`);
  else if (kind === "r"){
    parts.push(`Each relationship is stored <b>twice</b>, as <code>&lt;id&gt;.out</code> and <code>&lt;id&gt;.in</code>, so it can be found from either end.`);
    if (x.partition === "time") parts.push(`Split by year of <code>${esc(x.time["partition.field"])}</code> into ${idx}. A query filtered on the date reads only the partitions that can match.`);
    else parts.push(`Index: ${idx}.`);
    if (x.redundant && x.redundant.length) parts.push(`Declares redundant fields copied from its ends: ${x.redundant.map(([n, s]) => `<code>${esc(n)}</code> (${esc(s.join(", "))})`).join(", ")}. A filter on them needs no extra search.`);
  }
  if (x.physicalNote) parts.push(x.physicalNote);
  return `<div class="phys">${parts.map(p => `<p style="margin:0;font-size:14px;color:var(--text-2)">${p}</p>`).join("")}</div>`;
}
function inspect(kind, name){
  const x = kind === "e" ? ENT[name] : REL[name];
  if (!x || !schema) return;
  const types = kind === "e" ? [name] : [...new Set(x.pairs.flat())];
  schema.highlight(types, kind === "e" ? X.relations.filter(r => r.pairs.some(p => p.includes(name))).map(r => r.type) : [name]);
  const q = X.queries.find(q => { const p = patternOfQ(q); return kind === "e" ? p.types.includes(name) : p.rels.includes(name); });
  const live = liveCounts[name];
  inspector.innerHTML = `
    <div class="eyebrow">${kind === "e" ? "Entity type" : "Relationship type"}</div>
    <h3 style="--c:${kind === "e" ? colorVar(name) : "var(--accent)"}"><i></i>${esc(name)} ${partitionPill(x)}${x.symmetric ? ` <span class="pill good">symmetric</span>` : ""}</h3>
    ${x.about ? `<p style="margin:0;color:var(--text-2);font-size:14.5px">${x.about}</p>` : ""}
    <dl class="kv">
      ${kind === "r" ? `<dt>Connects</dt><dd>${x.pairs.map(([a, b]) => `${esc(a)} → ${esc(b)}`).join("<br>")}</dd>` : ""}
      <dt>${kind === "e" ? "Entities" : "Relationships"}</dt><dd>${x.count != null ? fmt(x.count) : x.docs != null ? fmt(kind === "r" ? x.docs / 2 : x.docs) : x.subtypes ? "those of its subtypes" : "none in the tutorial data"}${live != null ? ` <span class="pill good">live ${fmt(live)}</span>` : ""}</dd>
      ${x.docs != null && x.partition !== "nested" ? `<dt>Documents</dt><dd>${fmt(x.docs)}</dd>` : ""}
    </dl>
    <div class="sec-t">Properties</div>${propChips(x.props)}
    <div class="sec-t">In OpenSearch</div>${physicalOf(kind, x)}
    ${x.sample ? `<div class="sec-t">${kind === "r" && x.layout === "field" ? "A document it is read from" : `A stored document${kind === "r" ? " (the .out copy)" : ""}`}</div>${codeBlock(hlJson(x.sample), JSON.stringify(x.sample, null, 2))}` : ""}
    ${q ? `<div><button class="btn btn-ghost btn-sm" id="tryQ">Try a query: ${esc(q.title)} →</button></div>` : ""}`;
  const b = $("#tryQ", inspector);
  if (b) b.addEventListener("click", () => { selectQuery(X.queries.indexOf(q)); $("#queries").scrollIntoView({behavior: reduce ? "auto" : "smooth"}); });
  inspector.scrollTop = 0;
}
inspect("e", X.start || X.entities[0].type);

/* ------------------------------------------------------------------ index map */
const countOf = (data, type) => { const a = (data.assignments || [])[0] || {}; return +a[type] || 0; };
(function indices(){
  const grid = $("#idxGrid");
  if (!grid) return;
  const items = [...X.entities.map(e => ({kind: "e", x: e})), ...X.relations.map(r => ({kind: "r", x: r}))];
  const max = Math.max(...items.map(i => i.x.docs || 0));
  grid.innerHTML = items.map(({kind, x}) => `
    <button class="ix" aria-pressed="false" data-k="${kind}" data-t="${esc(x.type)}" style="--c:${kind === "e" ? colorVar(x.type) : "var(--accent)"}">
      <div class="top"><span class="name">${esc(x.type)}</span>${partitionPill(x)}</div>
      <div class="names">${x.derivedFrom ? `<span class="small">from <code>${esc(x.derivedFrom)}</code></span>` : x.layout === "field" ? `<code>${esc(x.index[0])}</code><span class="small"> › <code>${esc(x.field)}</code></span>` : x.nestedIn ? `<code>${esc(x.nestedIn.toLowerCase())} › ${esc(x.type)}</code>` : x.index.map(i => `<code>${esc(i)}</code>`).join("")}</div>
      <div class="count">${x.docs != null ? fmt(x.docs) : x.count != null && (x.derivedFrom || x.layout === "field") ? fmt(x.count) : "–"}<small>${x.docs != null ? "documents" : x.derivedFrom ? "values, no documents" : x.layout === "field" ? "from a field, no documents" : "nested, none loaded"}</small><span class="live" data-live="${esc(x.type)}"></span></div>
      <div class="meter"><i data-w="${x.docs ? Math.max(3, 100 * Math.log10(x.docs + 1) / Math.log10(max + 1)) : 0}"></i></div>
    </button>`).join("");
  const show = (kind, t) => {
    $$(".ix", grid).forEach(b => b.setAttribute("aria-pressed", b.dataset.t === t && b.dataset.k === kind ? "true" : "false"));
    const x = kind === "e" ? ENT[t] : REL[t], view = $("#docView");
    let twin = "";
    if (kind === "r" && x.sample && x.layout !== "field"){
      const out = x.sample, inn = Object.assign({}, out, {direction: "in", entityA: out.entityB, entityB: out.entityA});
      const short = d => `<b>${esc(out.id)}.${esc(d.direction)}</b><br>direction: ${esc(d.direction)}<br>entityA: ${esc(d.entityA.type)} ${esc(d.entityA.id)}<br>entityB: ${esc(d.entityB.type)} ${esc(d.entityB.id)}`;
      twin = `<div class="sec-t" style="margin-top:14px">One relationship, two documents</div><div class="twin"><div class="doc">${short(out)}</div><div class="arrow" aria-hidden="true">⇄</div><div class="doc">${short(inn)}</div></div>
        <p class="small" style="margin:8px 0 0">The engine searches <code>entityA.id</code> of the copy whose direction matches the hop, so a hop costs one <code>terms</code> search whichever end it starts from.</p>`;
    }
    let parts = "";
    if (x.partitions) parts = `<div class="sec-t" style="margin-top:14px">Partitions</div><div class="hbars" style="margin-top:10px">${x.partitions.map(([n, c, l]) => `<div class="hbar"><span class="lbl"><code>${esc(n)}</code></span><span class="bar" style="--c:var(--warn)"><i data-w="${c ? Math.max(2, 100 * c / Math.max(...x.partitions.map(p => p[1]))) : 0}"></i></span><span class="val">${fmt(c)} <span class="small">${esc(l || "")}</span></span></div>`).join("")}</div>`;
    view.innerHTML = `<div class="card"><div class="eyebrow">${x.derivedFrom ? "Derived entity" : kind === "e" ? "Entity index" : x.layout === "field" ? "Relationship from a field" : "Relationship index"}</div><h3 style="margin:10px 0 8px">${esc(t)}</h3>${physicalOf(kind, x)}${parts}${twin}</div>
      <div class="card"><div class="eyebrow">${kind === "r" && x.layout === "field" ? "The document it is read from" : `Stored document${kind === "r" ? " (.out)" : ""}`}</div>${x.sample ? codeBlock(hlJson(x.sample), JSON.stringify(x.sample, null, 2)) : `<p class="muted">${x.derivedFrom ? `No document of its own: a ${esc(x.type)} is a value of <code>${esc(x.derivedFrom)}</code>, read from the documents that carry it.` : x.nestedIn ? `No document of its own: it would sit inside a ${esc(x.nestedIn)} document. The tutorial data has none.` : "No documents."}</p>`}
        ${x.sample ? `<p class="small" style="margin:10px 0 0">Look it up yourself: <code>${x.lookup ? esc(x.lookup) : `curl localhost:9200/${esc(x.index[x.index.length - 1])}/_doc/${esc(x.sample.id + (kind === "r" ? ".out" : ""))}`}</code></p>` : ""}</div>`;
    requestAnimationFrame(() => $$("[data-w]", view).forEach(i => i.style.width = i.dataset.w + "%"));
  };
  grid.addEventListener("click", e => { const b = e.target.closest(".ix"); if (b) show(b.dataset.k, b.dataset.t); });
  const first = X.relations.find(r => r.partition === "time") || X.relations[0];
  show("r", first.type);
  const obs = io ? new IntersectionObserver(es => es.forEach(e => { if (e.isIntersecting){ $$(".meter i", grid).forEach(i => i.style.width = i.dataset.w + "%"); obs.disconnect(); } })) : null;
  obs ? obs.observe(grid) : $$(".meter i", grid).forEach(i => i.style.width = i.dataset.w + "%");

  $("#countLive").addEventListener("click", async ev => {
    const btn = ev.currentTarget, out = $("#countOut");
    btn.disabled = true; out.innerHTML = `<span class="spin"></span> Counting through YANG-DB…`;
    let done = 0;
    try {
      for (const e of X.entities.filter(e => e.docs != null || e.derivedFrom)){
        liveCounts[e.type] = countOf(cursorPage(await runQuery(`Match (x:${e.type}) return *`, {cursorType: "count"})).data, e.type);
        $(`[data-live="${e.type}"]`, grid).textContent = "live " + fmt(liveCounts[e.type]); if (schema) schema.setSub(e.type, fmt(liveCounts[e.type])); done++;
      }
      for (const r of X.relations.filter(r => r.partition !== "nested")){
        let n = 0;
        for (const [a, b] of r.pairs) n += countOf(cursorPage(await runQuery(`Match (a:${a})-[r:${r.type}]->(b:${b}) return *`, {cursorType: "count"})).data, r.type);
        liveCounts[r.type] = n; $(`[data-live="${r.type}"]`, grid).textContent = `live ${fmt(n)} rel.`; done++;
      }
      out.innerHTML = `<span class="status ok"><b>Counted ${done} types</b> by traversing them. ${X.countNote || "A relationship is counted once (it is stored as two documents), and only when both its ends exist: the tutorial data has relationships to missing entities, which a traversal never reaches."}</span>`;
    } catch(e){ out.innerHTML = `<span class="status err">${esc(e.message)}</span>`; }
    btn.disabled = !live();
  });
})();

/* ------------------------------------------------------------------ the result graph (canvas force layout) */
let rgraph = null;
function ResultGraph(box){
  const canvas = document.createElement("canvas"), ctx = canvas.getContext("2d");
  box.innerHTML = ""; box.appendChild(canvas);
  const legend = document.createElement("div"); legend.className = "legend"; box.appendChild(legend);
  const tip = document.createElement("div"); tip.className = "tip"; box.appendChild(tip);
  let W = 0, H = 0, nodes = [], links = [], tf = {k: 1, x: 0, y: 0}, touched = false, alpha = 1, hoverN = null, raf = 0;
  function resize(){ const d = Math.min(devicePixelRatio || 1, 2), r = box.getBoundingClientRect(); W = r.width; H = r.height; canvas.width = W * d; canvas.height = H * d; ctx.setTransform(d, 0, 0, d, 0, 0); }
  function set(assignments){
    const byKey = new Map(); links = [];
    const node = (type, id, props, tag) => { const k = type + ":" + id; let n = byKey.get(k); if (!n){ n = {k, type, id, props, tags: new Set(), x: (Math.random() - .5) * 200, y: (Math.random() - .5) * 200, vx: 0, vy: 0, deg: 0}; byKey.set(k, n); } if (tag) n.tags.add(tag); return n; };
    const seen = new Set();
    assignments.forEach(a => {
      const tagType = {};
      (a.entities || []).forEach(e => { const tag = (e.eTag || [])[0] || e.tag; tagType[tag] = e.eType; node(e.eType, e.id, e.properties || [], tag); });
      (a.relationships || []).forEach(r => {
        const A = byKey.get(tagType[r.eTag1] + ":" + r.eID1), B = byKey.get(tagType[r.eTag2] + ":" + r.eID2);
        if (!A || !B || seen.has(r.rID)) return; seen.add(r.rID);
        links.push({a: A, b: B, type: r.rType, dir: r.directional}); A.deg++; B.deg++;
      });
    });
    nodes = [...byKey.values()].slice(0, 600);
    const keep = new Set(nodes);
    links = links.filter(l => keep.has(l.a) && keep.has(l.b));
    const types = [...new Set(nodes.map(n => n.type))];
    legend.innerHTML = types.map(t => `<span><i style="background:${colorVar(t)}"></i>${esc(t)} ${fmt(nodes.filter(n => n.type === t).length)}</span>`).join("") + (links.length ? `<span style="color:var(--text-3)">${fmt(links.length)} relationships</span>` : "");
    touched = false; alpha = 1; tf = {k: 1, x: 0, y: 0}; resize(); loop();
  }
  function label(n){ const p = n.props.find(p => p.pType === (ENT[n.type] || {}).label) || n.props.find(p => p.pType === "name"); return p ? String(p.value) : n.id; }
  function tick(){
    const N = nodes.length, rep = N > 250 ? 500 : 900;
    for (let i = 0; i < N; i++){ const a = nodes[i]; for (let j = i + 1; j < N; j++){ const b = nodes[j]; let dx = a.x - b.x, dy = a.y - b.y, d2 = dx * dx + dy * dy; if (d2 < .01){ dx = Math.random() - .5; dy = Math.random() - .5; d2 = .25; } if (d2 > 90000) continue; const f = rep / d2 * alpha; a.vx += dx * f; a.vy += dy * f; b.vx -= dx * f; b.vy -= dy * f; } }
    links.forEach(l => { const dx = l.b.x - l.a.x, dy = l.b.y - l.a.y, d = Math.hypot(dx, dy) || 1, f = (d - 46) * .05 * alpha; l.a.vx += dx / d * f; l.a.vy += dy / d * f; l.b.vx -= dx / d * f; l.b.vy -= dy / d * f; });
    nodes.forEach(n => { if (n.fixed) { n.vx = n.vy = 0; return; } const g = n.deg ? .012 : .05; n.vx += -n.x * g * alpha; n.vy += -n.y * g * alpha; n.vx *= .62; n.vy *= .62; n.x += n.vx; n.y += n.vy; });
    alpha = Math.max(.02, alpha * .985);
    if (!touched && nodes.length && W > 80 && H > 80){ let x0 = 1e9, x1 = -1e9, y0 = 1e9, y1 = -1e9; nodes.forEach(n => { x0 = Math.min(x0, n.x); x1 = Math.max(x1, n.x); y0 = Math.min(y0, n.y); y1 = Math.max(y1, n.y); }); const k = Math.min(2, Math.min((W - 60) / (x1 - x0 + 1), (H - 60) / (y1 - y0 + 1))); tf.k += (k - tf.k) * .2; tf.x = W / 2 - (x0 + x1) / 2 * tf.k; tf.y = H / 2 - (y0 + y1) / 2 * tf.k; }
  }
  function draw(){
    ctx.clearRect(0, 0, W, H);
    ctx.save(); ctx.translate(tf.x, tf.y); ctx.scale(tf.k, tf.k);
    const hot = hoverN ? new Set(links.filter(l => l.a === hoverN || l.b === hoverN).flatMap(l => [l.a, l.b])) : null;
    ctx.lineWidth = 1.2 / tf.k;
    links.forEach(l => {
      const on = hot && (l.a === hoverN || l.b === hoverN);
      ctx.strokeStyle = on ? COLORS._accent : COLORS._edge; ctx.globalAlpha = hot && !on ? .25 : 1;
      ctx.beginPath(); ctx.moveTo(l.a.x, l.a.y); ctx.lineTo(l.b.x, l.b.y); ctx.stroke();
      if (on || links.length < 150){ const dx = l.b.x - l.a.x, dy = l.b.y - l.a.y, d = Math.hypot(dx, dy) || 1, r = rad(l.b) + 2, ex = l.b.x - dx / d * r, ey = l.b.y - dy / d * r, s = 5 / Math.sqrt(tf.k);
        ctx.fillStyle = ctx.strokeStyle; ctx.beginPath(); ctx.moveTo(ex, ey); ctx.lineTo(ex - dx / d * s * 1.6 - dy / d * s * .7, ey - dy / d * s * 1.6 + dx / d * s * .7); ctx.lineTo(ex - dx / d * s * 1.6 + dy / d * s * .7, ey - dy / d * s * 1.6 - dx / d * s * .7); ctx.fill(); }
      if (on){ ctx.globalAlpha = 1; ctx.fillStyle = COLORS._accent; ctx.font = `${11 / tf.k}px JetBrains Mono, monospace`; ctx.textAlign = "center"; ctx.fillText(l.type, (l.a.x + l.b.x) / 2, (l.a.y + l.b.y) / 2 - 4 / tf.k); }
    });
    ctx.globalAlpha = 1;
    const showLabels = nodes.length <= 60 || tf.k > 1.6;
    nodes.forEach(n => {
      const dim = hot && !hot.has(n) && n !== hoverN;
      ctx.globalAlpha = dim ? .25 : 1;
      ctx.fillStyle = COLORS[n.type] || COLORS._accent; ctx.shadowColor = ctx.fillStyle; ctx.shadowBlur = n === hoverN ? 18 : 6;
      ctx.beginPath(); ctx.arc(n.x, n.y, rad(n), 0, 6.283); ctx.fill(); ctx.shadowBlur = 0;
      if ((showLabels || n === hoverN || (hot && hot.has(n))) && !dim){ ctx.fillStyle = COLORS._text2; ctx.font = `${11 / tf.k}px Inter, sans-serif`; ctx.textAlign = "center"; ctx.fillText(label(n).slice(0, 22), n.x, n.y + rad(n) + 12 / tf.k); }
    });
    ctx.restore();
  }
  const rad = n => Math.min(14, 5 + Math.sqrt(n.deg) * 1.6) / Math.min(1, tf.k);   // never smaller than on screen at 1:1
  function loop(){ cancelAnimationFrame(raf); let i = 0; const go = () => { tick(); draw(); if (++i < 600 && (alpha > .03 || dragN)) raf = requestAnimationFrame(go); }; if (reduce){ for (let k = 0; k < 300; k++) tick(); draw(); } else go(); }
  const toWorld = ev => { const r = canvas.getBoundingClientRect(); return {x: (ev.clientX - r.left - tf.x) / tf.k, y: (ev.clientY - r.top - tf.y) / tf.k, sx: ev.clientX - r.left, sy: ev.clientY - r.top}; };
  const pick = p => { let best = null, bd = 1e9; nodes.forEach(n => { const d = Math.hypot(n.x - p.x, n.y - p.y); if (d < rad(n) + 6 / tf.k && d < bd){ best = n; bd = d; } }); return best; };
  let dragN = null, pan = null;
  canvas.addEventListener("pointerdown", ev => { const p = toWorld(ev); dragN = pick(p); if (dragN){ dragN.fixed = true; alpha = Math.max(alpha, .3); loop(); } else pan = {x: ev.clientX - tf.x, y: ev.clientY - tf.y}; touched = true; canvas.setPointerCapture(ev.pointerId); });
  canvas.addEventListener("pointermove", ev => {
    const p = toWorld(ev);
    if (dragN){ dragN.x = p.x; dragN.y = p.y; draw(); return; }
    if (pan){ tf.x = ev.clientX - pan.x; tf.y = ev.clientY - pan.y; draw(); return; }
    const n = pick(p);
    if (n !== hoverN){ hoverN = n; draw(); }
    if (n){
      tip.innerHTML = `<b style="color:${colorVar(n.type)}">${esc(n.type)} · ${esc(label(n))}</b><dl class="kv"><dt>id</dt><dd>${esc(n.id)}</dd>${n.props.slice(0, 9).map(p => `<dt>${esc(p.pType)}</dt><dd>${esc(String(p.value).slice(0, 60))}</dd>`).join("")}</dl>${n.tags.size ? `<div class="small" style="margin-top:4px">tag ${[...n.tags].map(esc).join(", ")}</div>` : ""}`;
      tip.style.opacity = 1; const tw = tip.offsetWidth, th = tip.offsetHeight;
      tip.style.left = Math.min(W - tw - 8, p.sx + 14) + "px"; tip.style.top = Math.min(H - th - 8, p.sy + 14) + "px";
    } else tip.style.opacity = 0;
  });
  const end = () => { if (dragN){ dragN.fixed = false; } dragN = null; pan = null; };
  canvas.addEventListener("pointerup", end); canvas.addEventListener("pointercancel", end);
  canvas.addEventListener("pointerleave", () => { hoverN = null; tip.style.opacity = 0; draw(); });
  canvas.addEventListener("wheel", ev => { ev.preventDefault(); touched = true; const r = canvas.getBoundingClientRect(), mx = ev.clientX - r.left, my = ev.clientY - r.top, f = Math.exp(-ev.deltaY * .0015), k = Math.max(.2, Math.min(6, tf.k * f)); tf.x = mx - (mx - tf.x) * k / tf.k; tf.y = my - (my - tf.y) * k / tf.k; tf.k = k; draw(); }, {passive: false});
  addEventListener("resize", () => { resize(); draw(); });
  resize();
  return {set, draw, fit(){ touched = false; alpha = Math.max(alpha, .1); loop(); }};
}

/* rows table: one row per assignment, one column per tag (in query order) */
function rowsTable(assignments, query, startAt){
  if (!assignments.length) return `<div class="empty"><div><b>No rows</b>The query matched nothing.</div></div>`;
  const order = []; const add = t => { if (t && !order.includes(t)) order.push(t); };
  if (query) for (const m of query.matchAll(/[(\[]\s*([A-Za-z_]\w*)\s*:/g)) add(m[1]);
  assignments.forEach(a => { (a.entities || []).forEach(e => add((e.eTag || [])[0] || e.tag)); (a.relationships || []).forEach(r => add(r.rTag)); });
  const cell = (a, t) => {
    const e = (a.entities || []).find(e => ((e.eTag || [])[0] || e.tag) === t);
    if (e){ const lp = (ENT[e.eType] || {}).label; const p = (e.properties || []).find(p => p.pType === lp) || (e.properties || []).find(p => p.pType === "name"); return `<span class="ent" style="--c:${colorVar(e.eType)}"><i></i>${esc(p ? p.value : e.eType)}</span> <span class="id">${esc(e.id)}</span>`; }
    const r = (a.relationships || []).find(r => r.rTag === t);
    if (r){ const pr = (r.properties || []).map(p => `${esc(p.pType)}=${esc(String(p.value).slice(0, 24))}`).join(" "); return `<span class="id">${esc(r.rID)}</span>${pr ? ` <span class="small">${pr}</span>` : ""}`; }
    return `<span class="small">–</span>`;
  };
  return `<div class="tbl"><table><thead><tr><th>#</th>${order.map(t => `<th>${esc(t)}</th>`).join("")}</tr></thead><tbody>${assignments.map((a, i) => `<tr><td class="num">${fmt((startAt || 0) + i + 1)}</td>${order.map(t => `<td>${cell(a, t)}</td>`).join("")}</tr>`).join("")}</tbody></table></div>`;
}
function tally(assignments){
  const ents = {}, rels = new Set();
  assignments.forEach(a => { (a.entities || []).forEach(e => (ents[e.eType] = ents[e.eType] || new Set()).add(e.id)); (a.relationships || []).forEach(r => rels.add(r.rID)); });
  return Object.entries(ents).map(([t, s]) => `<b>${fmt(s.size)}</b> ${esc(t)}`).concat(rels.size ? [`<b>${fmt(rels.size)}</b> relationships`] : []).join(" · ");
}

/* ------------------------------------------------------------------ query workbench */
const qlist = $("#qlist"), ta = $("#qText"), pre = $("#qPre");
const mini = schemaGraph($("#miniSvg"), {id: "mini", r: 44, labels: false, sub: false, viewBox: X.viewBox, loopAngle: X.loopAngle});
let curQ = 0, lastRun = null, tab = "graph";
let group = null;
X.queries.forEach((q, i) => {
  if (q.group !== group){ group = q.group; qlist.insertAdjacentHTML("beforeend", `<div class="grp">${esc(group)}</div>`); }
  qlist.insertAdjacentHTML("beforeend", `<button class="qbtn" role="tab" aria-selected="false" data-i="${i}"><span class="id">${esc(q.id)}</span><span class="t">${esc(q.title)}</span></button>`);
});
qlist.addEventListener("click", e => { const b = e.target.closest(".qbtn"); if (b) selectQuery(+b.dataset.i); });
qlist.addEventListener("keydown", e => { if (e.key !== "ArrowDown" && e.key !== "ArrowUp") return; e.preventDefault(); selectQuery((curQ + (e.key === "ArrowDown" ? 1 : X.queries.length - 1)) % X.queries.length, true); });
function syncEditor(){
  const q = X.queries[curQ];
  if (q && q.v1){
    pre.innerHTML = esc(ta.value) + "\n";
    let p; try { p = patternOfQ({v1: JSON.parse(ta.value)}); } catch(e){ p = patternOfQ(q); }
    mini.highlight(p.types, p.rels, true);
    $("#qCurl").dataset.copy = curl("/query/v1/run", {pageSize: $("#qSize").value}, "POST", norm(ta.value));
    return;
  }
  pre.innerHTML = hlCypher(ta.value) + "\n"; const p = patternOf(ta.value); mini.highlight(p.types, p.rels, true); $("#qCurl").dataset.copy = curl("/query/cypher/run", {cypher: ta.value.replace(/\s+/g, " ").trim(), ontology: X.ontology, pageSize: $("#qSize").value}); }
ta.addEventListener("input", syncEditor);
ta.addEventListener("keydown", e => { if ((e.metaKey || e.ctrlKey) && e.key === "Enter"){ e.preventDefault(); run(); } });
$("#qSize").addEventListener("change", syncEditor);
$("#qCurl").addEventListener("click", e => copyText(e.currentTarget.dataset.copy, e.currentTarget));
function selectQuery(i, focus){
  curQ = i; const q = X.queries[i];
  $$(".qbtn", qlist).forEach(b => b.setAttribute("aria-selected", +b.dataset.i === i ? "true" : "false"));
  const b = $(`.qbtn[data-i="${i}"]`, qlist); if (focus) b.focus();
  $("#qId").textContent = q.id; $("#qTitle").textContent = q.title; $("#qAbout").innerHTML = q.about || "";
  $("#qPhys").innerHTML = q.physical ? `<b>Under the hood:</b> ${q.physical}` : ""; $("#qPhys").hidden = !q.physical;
  const later = $("#qLater");
  if (later){ later.innerHTML = q.later ? `<b>${esc(q.laterLabel || "Planned")}:</b> ${esc(q.laterNote || "the same query in Cypher")}${codeBlock(hlCypher(q.later), q.later, "nowrap")}` : ""; later.hidden = !q.later; }
  const lang = $("#qLang"); if (lang) lang.textContent = q.v1 ? "V1 (JSON)" : "Cypher";
  ta.setAttribute("aria-label", q.v1 ? "V1 query (JSON)" : "Cypher query");
  const pb = $("#qProject"); if (pb) pb.hidden = !lab || !!q.v1;
  ta.value = qSource(q); syncEditor();
  showResult(null);
  if (!live() && recorded() && recorded().runs[q.id]) run();
}
$("#qRun").addEventListener("click", () => run());
if ($("#qProject")) $("#qProject").addEventListener("click", () => { lab.use(ta.value, X.queries[curQ]); $("#projection").scrollIntoView({behavior: reduce ? "auto" : "smooth"}); });
$("#qReset").addEventListener("click", () => selectQuery(curQ));
$$(".tabs .tab", $("#queries")).forEach(t => t.addEventListener("click", () => { tab = t.dataset.tab; showResult(lastRun); }));
async function run(){
  const q = X.queries[curQ], text = ta.value.trim(), status = $("#qStatus"), btn = $("#qRun");
  status.className = "status"; status.innerHTML = `<span class="spin"></span> Running…`; btn.disabled = true;
  try {
    let res;
    if (live()){
      const t0 = performance.now();
      const pg = cursorPage(q.v1 ? await api("/query/v1/run", {pageSize: $("#qSize").value}, {method: "POST", body: norm(text)}) : await runQuery(text, {pageSize: $("#qSize").value}));
      res = {assignments: pg.data.assignments || [], ms: Math.round(performance.now() - t0), live: true, query: text, queryId: pg.queryId};
    } else {
      const r = recorded() && recorded().runs[q.id];
      if (!r || norm(text) !== norm(qSource(q))) throw new Error(r ? "Connect an engine to run an edited query: recorded results exist only for the queries as written." : "Connect an engine to run this query (see Connect).");
      res = {assignments: r.assignments, ms: r.ms, live: false, query: text, total: r.total};
    }
    lastRun = res; showResult(res);
    status.className = "status ok";
    status.innerHTML = `${res.live ? "" : `<span class="demo-flag">recorded</span>`} <b>${fmt(res.assignments.length)} rows</b> in ${fmt(res.ms)} ms · ${tally(res.assignments)}${res.assignments.length >= +$("#qSize").value || (res.total && res.total > res.assignments.length) ? ` <span class="small">(first page${res.total ? ` of ${fmt(res.total)} rows` : ""})</span>` : ""}`;
  } catch(e){ status.className = "status err"; status.textContent = e.message; lastRun = null; showResult(null); }
  btn.disabled = false;
}
function showResult(res){
  $$(".tabs .tab", $("#queries")).forEach(t => t.setAttribute("aria-selected", t.dataset.tab === tab ? "true" : "false"));
  const panel = $("#qPanel");
  if (!res){ panel.innerHTML = `<div class="empty"><div><b>Run the query to see its result</b>${live() ? "It runs on your engine." : "Recorded results are shown until you connect an engine."}<br><span class="small">⌘/Ctrl + Enter runs it from the editor.</span></div></div>`; return; }
  if (tab === "graph"){ panel.innerHTML = `<div class="rgraph" id="rgBox"></div><p class="small" style="margin:8px 0 0">Drag a node, scroll to zoom, hover for its properties. One dot per distinct entity in the rows shown.</p>`; rgraph = ResultGraph($("#rgBox")); rgraph.set(res.assignments); }
  else if (tab === "table") panel.innerHTML = rowsTable(res.assignments, res.query);
  else if (tab === "json") panel.innerHTML = codeBlock(hlJson({assignments: res.assignments.slice(0, 5)}), JSON.stringify({assignments: res.assignments}, null, 2), "nowrap") + `<p class="small" style="margin:8px 0 0">The first ${Math.min(5, res.assignments.length)} of ${fmt(res.assignments.length)} rows, as <code>data.cursorResourceInfos[0].pageResourceInfos[0].data.assignments</code>. Copy gets them all.</p>`;
}

/* ------------------------------------------------------------------ projection lab */
const lab = !$("#labBody") ? null : (function(){
  const P = X.projection;
  const s = {query: null, q: null, queryId: null, total: 0, agg: null, computed: false, rows: null, step: 0, tag: null, field: null, page: null, demo: false};
  const body = $("#labBody"), steps = $$(".lstep");
  const STEPS = ["run", "summary", "field", "rows", "slice"];
  steps.forEach((b, i) => b.addEventListener("click", () => { if (b.getAttribute("aria-disabled") !== "true") go(i); }));
  function mark(){ steps.forEach((b, i) => { b.setAttribute("aria-selected", i === s.step ? "true" : "false"); b.classList.toggle("done", i === 0 ? !!s.queryId : i < s.step && !!s.queryId); b.setAttribute("aria-disabled", i > 0 && !s.queryId ? "true" : "false"); }); }
  function use(query, q){ s.query = query; s.q = q || X.queries.find(x => x.cypher === query) || null; s.queryId = null; s.agg = null; s.rows = null; s.tag = null; s.field = null; go(0); }
  const call = (path, params) => `<div class="sec-t">The call</div>${codeBlock(`<span class="k">GET</span> ${esc(path)}${params ? "?" + esc(new URLSearchParams(params).toString()) : ""}`, curl(path, params))}`;
  const demoNote = () => s.demo ? `<div class="callout"><span class="demo-flag">recorded</span> These are responses recorded from a real engine${recorded() && recorded().recordedWith ? ` (${esc(recorded().recordedWith)})` : ""}. Connect an engine to project any query live.</div>` : "";
  function go(i){
    s.step = i; mark();
    ({run: viewRun, summary: viewSummary, field: viewField, rows: viewRows, slice: viewSlice})[STEPS[i]]();
  }
  function viewRun(){
    const cf = /count\s*\(/i.test(s.query);
    body.innerHTML = `<div class="eyebrow">Step 1</div><h3>Run the query with the projection cursor</h3>
      <p>The same query, with <code>cursorType=projection</code>: instead of handing back pages, the engine writes every result row into the <code>projection</code> index as one document, tagged with the query id. A pattern of any shape becomes a flat set of documents that OpenSearch can count, group and page.</p>
      ${codeBlock(hlCypher(s.query), s.query)}
      ${cf ? `<div class="callout warn">The projection cursor doesn't support count filters (<code>WHERE count(k) &gt; n</code>) yet: this query would save nothing. Pick another one.</div>` : ""}
      <div class="runbar"><button class="btn btn-primary" id="pRun"${cf ? " disabled" : ""}>Project it</button><span class="status" id="pStatus"></span></div>
      ${call("/query/cypher/run", {cypher: s.query.replace(/\s+/g, " ").trim(), ontology: X.ontology, cursorType: "projection"})}
      ${s.queryId ? `<div class="tiles"><div class="tile"><div class="v">${fmt(s.total)}</div><div class="l">rows saved</div></div><div class="tile"><div class="v" style="font-size:14px;font-family:JetBrains Mono,monospace;word-break:break-all">${esc(s.queryId)}</div><div class="l">query id: the key to the saved rows</div></div></div>` : ""}`;
    $("#pRun").addEventListener("click", project);
  }
  async function project(){
    const st = $("#pStatus"), btn = $("#pRun");
    btn.disabled = true; st.className = "status"; st.innerHTML = `<span class="spin"></span> Running and saving every row…`;
    try {
      if (live()){
        s.demo = false;
        const t0 = performance.now();
        const pg = cursorPage(await runQuery(s.query, {cursorType: "projection"}));
        s.queryId = pg.queryId; const ms = Math.round(performance.now() - t0);
        st.innerHTML = `<span class="spin"></span> Saved in ${fmt(ms)} ms; waiting for OpenSearch to make the rows searchable…`;
        // the rows become searchable as OpenSearch refreshes the index: wait until the count stops growing
        for (let i = 0, last = -1; i < 20; i++){ const p = (await api(`/query/${s.queryId}/projection`, {pageSize: 1})).data; s.total = p.total; if (s.total > 0 && s.total === last) break; last = s.total; await new Promise(r => setTimeout(r, 700)); }
        st.className = "status ok"; st.innerHTML = `<b>${fmt(s.total)} rows saved</b> in ${fmt(ms)} ms.`;
      } else {
        const R = recorded() && recorded().projection;
        if (!R || R.cypher.replace(/\s+/g, " ") !== s.query.replace(/\s+/g, " ")) throw new Error(R ? `Connect an engine to project this query. Recorded responses exist for ${R.id} only.` : "Connect an engine to run the projection.");
        s.demo = true; s.queryId = R.queryId; s.total = R.total;
      }
      s.agg = null; s.rows = null; s.page = null;
      go(1);
    } catch(e){ st.className = "status err"; st.textContent = e.message; btn.disabled = false; }
  }
  async function aggregate(tag, field, size){
    const params = {tag, field, size};
    if (s.demo){ const R = recorded().projection; const k = tag ? `${tag}|${field}` : ""; const r = R.aggregate[k]; if (!r) throw new Error("not recorded: connect an engine to aggregate this field"); s.computed = !!R.computed; return r; }
    if (!s.computed){
      try { return (await api(`/query/${s.queryId}/projection/aggregate`, params)).data; }
      catch(e){ if (e.status !== 500 && !e.opaque) throw e; s.computed = true; s.aggError = e.status ? e.message : "an HTTP 500 the browser can't read"; }
    }
    if (!s.rows) s.rows = await readAll();
    return clientAggregate(s.rows, tag, field, size || 10);
  }
  async function readAll(){
    const rows = []; let after = null;
    for (let i = 0; i < 50; i++){ const p = (await api(`/query/${s.queryId}/projection`, {pageSize: 1000, after})).data; rows.push(...((p.results || {}).assignments || [])); after = p.next; if (after == null) break; }
    return rows;
  }
  /* the tag and field to start step 3 with: the walkthrough's facet when the projected query has that tag, else the
     first tag, and a field that groups well (keyword or number) */
  function defaults(){
    const groups = (s.agg && s.agg.groups) || [];
    if (!s.tag || !groups.some(g => g.tag === s.tag)) s.tag = ((P.facets.find(f => groups.some(g => g.tag === f[0])) || [])[0]) || (groups[0] || {}).tag;
    const props = propsOf(typeOfTag(s.tag));
    if (!s.field || !props.some(p => p[0] === s.field)){
      const facet = P.facets.find(f => f[0] === s.tag && props.some(p => p[0] === f[1]));
      s.field = facet ? facet[1] : ((props.find(p => p[1] === "string" || NUMERIC.has(p[1])) || props[0] || [])[0]);
    }
  }
  function typeOfTag(tag){ const g = (s.agg && s.agg.groups || []).find(g => g.tag === tag); return g ? g.type : null; }
  const PRIMITIVE = new Set([...NUMERIC, "string", "text", "date", "boolean", "geo"]);   // fields the aggregate call can group on
  function propsOf(type){ const x = ENT[type] || REL[type]; return x ? x.props.filter(p => PRIMITIVE.has(p[1])) : []; }
  async function viewSummary(){
    body.innerHTML = `<div class="eyebrow">Step 2</div><h3>Summarise the saved rows</h3><p>One call returns, for every tag of the query, how many saved rows it appears in and how many <i>different</i> elements it matched. Nothing is read back to the client: it is one OpenSearch search with nested aggregations, and it works after the query itself has expired.</p><div class="status"><span class="spin"></span> Aggregating…</div>`;
    try {
      s.agg = s.agg || await aggregate();
      const g = s.agg.groups || [];
      body.innerHTML = `<div class="eyebrow">Step 2</div><h3>Summarise the saved rows</h3><p>One call returns, for every tag of the query, how many saved rows it appears in and how many <i>different</i> elements it matched. Click a tag to break it down by a field.</p>
        ${demoNote()}${computedNote()}
        <div class="tiles"><div class="tile"><div class="v">${fmt(s.agg.total)}</div><div class="l">saved rows</div></div>${g.map(x => `<div class="tile"><div class="v" style="color:${x.relationship ? "var(--accent)" : colorVar(x.type)}">${fmt(x.distinct)}</div><div class="l">different ${esc(x.type)} as <code>${esc(x.tag)}</code></div></div>`).join("")}</div>
        <div class="groups">${g.map(x => `<button class="group" aria-pressed="false" data-tag="${esc(x.tag)}" style="--c:${x.relationship ? "var(--accent)" : colorVar(x.type)}"><div class="h"><i></i>${esc(x.type)} <code>${esc(x.tag)}</code>${x.relationship ? ` <span class="pill">relationship</span>` : ""}</div>
          <div class="nums"><span>in <b>${fmt(x.rows)}</b> rows</span><span><b>${fmt(x.distinct)}</b> distinct</span></div><div class="bar"><i data-w="${s.agg.total ? 100 * x.distinct / Math.max(...g.map(y => y.distinct)) : 0}"></i></div>
          <div class="small">${x.rows && x.distinct ? `each appears in ${fmt(x.rows / x.distinct)} row${x.rows === x.distinct ? "" : "s"} on average` : ""}</div></button>`).join("")}</div>
        ${call(`/query/${s.queryId}/projection/aggregate`)}`;
      requestAnimationFrame(() => $$("[data-w]", body).forEach(i => i.style.width = i.dataset.w + "%"));
      $$(".group", body).forEach(b => b.addEventListener("click", () => { s.tag = b.dataset.tag; s.field = null; go(2); }));
    } catch(e){ body.innerHTML += `<div class="status err">${esc(e.message)}</div>`; $(".status .spin", body) && $(".status .spin", body).parentElement.remove(); }
  }
  const computedNote = () => s.computed ? `<div class="callout warn"><b>Computed in the browser.</b> The engine's aggregate call failed for this ontology${s.aggError ? ` (<code>${esc(s.aggError.slice(0, 120))}</code>)` : ""}: before 0.13 every ontology saved to one <code>projection</code> index mapped from the engine's own ontology, so the ${esc(X.ontology)} types aren't nested there. Since 0.13 each ontology has its own index and the call works. The numbers below come from reading the saved rows back (step 4) and counting them here. ${X.projection.issue ? X.projection.issue : ""}</div>` : "";
  async function viewField(){
    s.agg = s.agg || await aggregate().catch(() => null);
    const groups = (s.agg && s.agg.groups) || [];
    defaults();
    const props = propsOf(typeOfTag(s.tag));
    body.innerHTML = `<div class="eyebrow">Step 3</div><h3>Break a tag down by a field</h3><p>The most frequent values of one field of one tag, each with the rows it appears in and the different elements behind it. A numeric field also gets statistics.</p>${demoNote()}
      <div class="runbar"><label>Tag <select class="select" id="fTag">${groups.map(g => `<option value="${esc(g.tag)}"${g.tag === s.tag ? " selected" : ""}>${esc(g.tag)} (${esc(g.type)})</option>`).join("")}</select></label>
      <label>Field <select class="select" id="fField">${props.map(([p, t]) => `<option value="${esc(p)}"${p === s.field ? " selected" : ""}>${esc(p)} · ${esc(t)}</option>`).join("")}</select></label></div>
      <div id="fOut" class="stack"><div class="status"><span class="spin"></span> Aggregating…</div></div>`;
    $("#fTag").addEventListener("change", e => { s.tag = e.target.value; s.field = null; viewField(); });
    $("#fField").addEventListener("change", e => { s.field = e.target.value; viewField(); });
    const out = $("#fOut");
    try {
      const r = await aggregate(s.tag, s.field, 10);
      const g = (r.groups || [])[0];
      if (!g){ out.innerHTML = `<div class="status err">No group for ${esc(s.tag)}.</div>`; return; }
      const vals = g.values || [], max = Math.max(1, ...vals.map(v => v.rows)), st = g.stats;
      out.innerHTML = `${computedNote()}
        ${st ? `<div class="tiles">${["count", "min", "avg", "max"].map(k => `<div class="tile"><div class="v">${fmt(st[k])}</div><div class="l">${k}</div></div>`).join("")}</div>` : ""}
        ${vals.length ? `<div class="hbars">${vals.map(v => `<div class="hbar" style="--c:${g.relationship ? "var(--accent)" : colorVar(g.type)}"><span class="lbl" title="${esc(v.value)}">${esc(v.value)}</span><span class="bar"><i data-w="${100 * v.rows / max}"></i></span><span class="val">${fmt(v.rows)} rows · ${fmt(v.distinct)}</span></div>`).join("")}</div><p class="small" style="margin:0">Rows · distinct ${esc(g.type)} elements with that value. The top ${vals.length} values.</p>` : `<p class="muted" style="margin:0">No values to group for <code>${esc(s.field)}</code>${NUMERIC.has((props.find(p => p[0] === s.field) || [])[1]) ? "" : ": dates and free text aren't grouped as keywords"}.</p>`}
        ${call(`/query/${s.queryId}/projection/aggregate`, {tag: s.tag, field: s.field, size: 10})}`;
      requestAnimationFrame(() => $$("[data-w]", out).forEach(i => i.style.width = i.dataset.w + "%"));
    } catch(e){ out.innerHTML = `<div class="status err">${esc(e.message)}</div>`; }
  }
  async function viewRows(dir){
    const size = 10;
    body.innerHTML = `<div class="eyebrow">Step 4</div><h3>Read the saved rows back, page by page</h3><p>Paging uses <code>search_after</code> on the row number, so nothing is held on the server between pages, a deep page costs the same as the first, and any page can be fetched again later, even after a restart.</p>${demoNote()}<div id="rOut" class="stack"><div class="status"><span class="spin"></span> Reading…</div></div>`;
    const out = $("#rOut");
    try {
      let page;
      const pageNo = s.page ? s.page.no + (dir || 0) : 1;
      const params = {pageSize: size};
      if (dir === 1 && s.page && s.page.next != null) params.after = s.page.next; else if (pageNo > 1) params.page = pageNo;
      if (s.demo){ page = recorded().projection.pages[pageNo - 1]; if (!page) throw new Error("Only the first pages were recorded. Connect an engine to read further."); }
      else page = (await api(`/query/${s.queryId}/projection`, params)).data;
      s.page = {no: pageNo, next: page.next};
      const pages = Math.ceil(page.total / size);
      out.innerHTML = `<div class="pager"><button class="btn btn-ghost btn-sm" id="rPrev"${pageNo <= 1 ? " disabled" : ""}>← Previous</button><span class="small">Page <b>${fmt(pageNo)}</b> of ${fmt(pages)} · rows ${fmt((pageNo - 1) * size + 1)}–${fmt((pageNo - 1) * size + page.returned)} of ${fmt(page.total)}</span><button class="btn btn-ghost btn-sm" id="rNext"${page.next == null ? " disabled" : ""}>Next →</button></div>
        ${rowsTable((page.results || {}).assignments || [], s.query, (pageNo - 1) * size)}
        ${call(`/query/${s.queryId}/projection`, params)}
        <p class="small" style="margin:0">The response's <code>next</code> (${page.next == null ? "absent: this is the last page" : fmt(page.next)}) is the <code>after</code> of the following page; <code>page=n</code> jumps to any page.</p>`;
      $("#rPrev").addEventListener("click", () => viewRows(-1)); $("#rNext").addEventListener("click", () => viewRows(1));
    } catch(e){ out.innerHTML = `<div class="status err">${esc(e.message)}</div>`; }
  }
  // the ontology's saved-results index (ProjectionIndex.name, since 0.13; one shared "projection" index before)
  const projIndex = () => "projection_" + X.ontology.toLowerCase().replace(/[^a-z0-9_-]/g, "_");
  const engineBase = () => (state.base || "http://localhost:8888/fuse").replace(/\/+$/, "");
  async function viewSlice(){
    s.agg = s.agg || await aggregate().catch(() => null);
    defaults();
    const tag = s.tag, field = s.field, type = typeOfTag(tag) || "";
    const rel = !!REL[type];
    const kwField = ((propsOf(type).find(p => p[0] === field) || [])[1] === "text") ? field + ".keyword" : field;
    const path = rel ? null : type;
    const dsl = {size: 0, query: {term: {queryId: s.queryId}}, aggs: {by_type: {nested: {path}, aggs: {only_tag: {filter: {term: {[`${path}.tag`]: tag}}, aggs: {values: {terms: {field: `${path}.${kwField}`, size: 10}}}}}}}};
    body.innerHTML = `<div class="eyebrow">Step 5</div><h3>Slice it in OpenSearch, then clean up</h3>
      <p>The saved rows are ordinary documents: each row's entities sit in nested arrays named after their type, and each relationship is nested under its source entity. Any OpenSearch aggregation works on them directly, for whatever the aggregate call doesn't cover. Below: the values of <code>${esc(tag)}.${esc(field)}</code>, the same breakdown as step 3.</p>
      ${rel ? `<div class="callout">Relationship fields are nested one level deeper, under the source entity (for example <code>Person.Know</code>).</div>` : codeBlock(hlJson(dsl), `curl -H 'Content-Type: application/json' 'localhost:9200/${projIndex()}/_search' -d '${JSON.stringify(dsl)}'`)}
      ${s.computed ? `<div class="callout warn">On an engine before 0.13 this search fails for ${esc(X.ontology)}, for the reason shown in step 2: its rows go to the shared <code>projection</code> index, where its types aren't mapped as nested.</div>` : ""}
      <div class="sec-t">Clean up</div>
      <p>The saved rows stay until you delete them; they outlive the query. List what is saved, delete this query's rows, or expire every run older than a week (YANG-DB 0.13 and later):</p>
      ${codeBlock(esc(`curl '${engineBase()}/projection?ontology=${X.ontology}'\ncurl -XDELETE '${engineBase()}/query/${s.queryId}/projection'\ncurl -XDELETE '${engineBase()}/projection?olderThan=7d'`), `curl -XDELETE '${engineBase()}/query/${s.queryId}/projection'`, "nowrap")}
      <p class="small">Before 0.13, delete them in OpenSearch: <code>POST projection/_delete_by_query</code> with the <code>queryId</code>.</p>
      <p class="small" style="margin:0">More in <a href="https://github.com/YANG-DB/yang-db/blob/main/docs/tutorial/sample/dragons/projection-and-count.md">Projection &amp; count cursors</a> and <a href="https://github.com/YANG-DB/yang-db/blob/main/docs/tutorial/sample/dragons/long-running-queries.md">Long-running graph queries</a>.</p>`;
  }
  function clientAggregate(rows, tag, field, size){
    const groups = new Map();
    rows.forEach(a => {
      const seen = new Set();
      (a.entities || []).forEach(e => { const t = (e.eTag || [])[0] || e.tag; add(t, e.eType, false, e.id, e.properties, seen); });
      (a.relationships || []).forEach(r => add(r.rTag, r.rType, true, r.rID, r.properties, seen));
    });
    function add(t, type, rel, id, props, seen){
      if (tag && t !== tag) return;
      const k = t + "|" + type; let g = groups.get(k);
      if (!g){ g = {tag: t, type, relationship: rel, rows: 0, ids: new Set(), vals: new Map(), nums: []}; groups.set(k, g); }
      if (!seen.has(k)){ g.rows++; seen.add(k); }
      g.ids.add(id);
      if (field){ const p = (props || []).find(p => p.pType === field); if (p && p.value != null){ let v = g.vals.get(p.value); if (!v){ v = {value: p.value, rows: 0, ids: new Set()}; g.vals.set(p.value, v); } v.rows++; v.ids.add(id); const n = +p.value; if (!isNaN(n)) g.nums.push(n); } }
    }
    const numeric = field && NUMERIC.has(((ENT[typeOfTag(tag)] || REL[typeOfTag(tag)] || {props: []}).props.find(p => p[0] === field) || [])[1]);
    return {total: rows.length, field, computed: true, groups: [...groups.values()].map(g => {
      const o = {tag: g.tag, type: g.type, relationship: g.relationship, rows: g.rows, distinct: g.ids.size};
      if (field){ o.values = [...g.vals.values()].sort((a, b) => b.rows - a.rows).slice(0, size).map(v => ({value: numeric ? +v.value : v.value, rows: v.rows, distinct: v.ids.size}));
        if (numeric && g.nums.length){ const sum = g.nums.reduce((a, b) => a + b, 0); o.stats = {count: g.nums.length, min: Math.min(...g.nums), max: Math.max(...g.nums), avg: sum / g.nums.length, sum}; } }
      return o;
    })};
  }
  document.addEventListener("modechange", () => { if (s.queryId && s.demo === live()){ s.queryId = null; go(0); } });
  return {use, go, s};
})();

/* ------------------------------------------------------------------ one source document -> entities and relationships */
(function reading(){
  // the layout reads the source document as it is: which fields make which part of the graph
  const R = X.reading, box = $("#reading");
  if (!R || !box) return;
  const tColor = t => ENT[t] ? colorVar(t) : "var(--accent)";
  const byField = {};
  R.reads.forEach((r, i) => r.fields.forEach(f => (byField[f] = byField[f] || []).push(i)));
  const val = v => typeof v === "object" && v ? (v.lat != null ? `{lat: ${v.lat}, lon: ${v.lon}}` : JSON.stringify(v)) : JSON.stringify(v);
  const src = Object.keys(R.source).map(k => {
    const to = byField[k] || [];
    return `<span class="f" tabindex="0" data-f="${esc(k)}" style="--c:${to.length ? tColor(R.reads[to[0]].type) : "var(--text-3)"}"><i>${esc(k)}</i>: <s>${esc(val(R.source[k]))}</s>${to.length ? "" : ` <span style="color:#8b949e">← not mapped</span>`}</span>`;
  }).join("");
  const reads = R.reads.map((r, i) => `<div class="tdoc" data-t="${i}" style="--c:${tColor(r.type)}"><h5>${esc(r.title || r.type)} <code>${esc(r.fields[0])}${r.fields.length > 1 ? ", …" : ""}</code></h5>${
    (r.rows || []).map(x => `<span class="r">${esc(x)}</span>`).join("")}${r.note ? `<div class="small" style="margin-top:6px">${r.note}</div>` : ""}</div>`).join("");
  box.innerHTML = `<div><div class="sec-t" style="margin-bottom:10px">One document of <code>${esc(R.index)}</code>, as it is</div><div class="srcdoc">${src}</div></div>
    <div><div class="sec-t" style="margin-bottom:10px">Read as</div><div class="targets">${reads}</div></div>`;
  const clear = () => $$(".f.on, .tdoc.on", box).forEach(e => e.classList.toggle("on", false));
  const light = f => { clear(); const el = $(`.f[data-f="${CSS.escape(f)}"]`, box); el && el.classList.add("on"); (byField[f] || []).forEach(i => $(`.tdoc[data-t="${i}"]`, box).classList.add("on")); };
  const lightRead = i => { clear(); $(`.tdoc[data-t="${i}"]`, box).classList.add("on"); R.reads[i].fields.forEach(f => { const el = $(`.f[data-f="${CSS.escape(f)}"]`, box); el && el.classList.add("on"); }); };
  $$(".f", box).forEach(el => { el.addEventListener("mouseenter", () => light(el.dataset.f)); el.addEventListener("focus", () => light(el.dataset.f)); });
  $$(".tdoc", box).forEach(el => el.addEventListener("mouseenter", () => lightRead(+el.dataset.t)));
  box.addEventListener("mouseleave", clear);
  lightRead(0);
})();

(function reshape(){
  const R = X.reshape, box = $("#reshape");
  if (!R || !box || X.reading) return;
  const tColor = t => ENT[t] ? colorVar(t) : "var(--accent)";
  const feeds = {};   // source field -> [target index]
  R.targets.forEach((t, i) => Object.values(t.from).forEach(f => (feeds[f] = feeds[f] || []).includes(i) || feeds[f].push(i)));
  const val = v => typeof v === "object" && v ? (v.lat != null ? `{lat: ${v.lat}, lon: ${v.lon}}` : JSON.stringify(v)) : JSON.stringify(v);
  const src = Object.keys(R.source).map(k => {
    const to = feeds[k] || [];
    return `<span class="f" tabindex="0" data-f="${esc(k)}" style="--c:${to.length ? tColor(R.targets[to[0]].type) : "var(--text-3)"}"><i>${esc(k)}</i>: <s>${esc(val(R.source[k]))}</s>${to.length ? "" : ` <span style="color:#8b949e">← not loaded</span>`}</span>`;
  }).join("");
  const row = (k, v) => k === "entityA" || k === "entityB" ? `${k}: ${v.type} ${v.id}` : `${k}: ${v}`;
  const tgt = R.targets.map((t, i) => `<div class="tdoc" data-t="${i}" style="--c:${tColor(t.type)}"><h5>${esc(t.type)} <code>${esc(t.index)}/${esc(t.doc.id)}${ENT[t.type] ? "" : ".out"}</code></h5>${
    Object.entries(t.doc).filter(([k]) => k !== "type" && k !== "direction").map(([k, v]) => `<span class="r" data-src="${esc(t.from[k] || "")}">${esc(row(k, v))}</span>`).join("")}${t.note ? `<div class="small" style="margin-top:6px">${esc(t.note)}</div>` : ""}</div>`).join("");
  box.innerHTML = `<div><div class="sec-t" style="margin-bottom:10px">One document of <code>${esc(R.index)}</code></div><div class="srcdoc" id="srcDoc">${src}</div></div>
    <div><div class="sec-t" style="margin-bottom:10px">Feeds ${R.targets.length} graph documents in ${new Set(R.targets.map(t => t.index)).size} indices</div><div class="targets" id="tgtDocs">${tgt}</div></div>`;
  const clear = () => { $$(".f.on, .tdoc.on, .r.on", box).forEach(e => e.classList.remove("on")); };
  const lightField = f => { clear(); const el = $(`.f[data-f="${CSS.escape(f)}"]`, box); el && el.classList.add("on"); (feeds[f] || []).forEach(i => { const t = $(`.tdoc[data-t="${i}"]`, box); t.classList.add("on"); $$(`.r[data-src="${CSS.escape(f)}"]`, t).forEach(r => r.classList.add("on")); }); };
  const lightTarget = i => { clear(); const t = $(`.tdoc[data-t="${i}"]`, box); t.classList.add("on"); Object.values(R.targets[i].from).forEach(f => { const el = $(`.f[data-f="${CSS.escape(f)}"]`, box); el && el.classList.add("on"); }); $$(".r", t).forEach(r => r.dataset.src && r.classList.add("on")); };
  $$(".f", box).forEach(el => { el.addEventListener("mouseenter", () => lightField(el.dataset.f)); el.addEventListener("focus", () => lightField(el.dataset.f)); });
  $$(".tdoc", box).forEach(el => el.addEventListener("mouseenter", () => lightTarget(+el.dataset.t)));
  box.addEventListener("mouseleave", clear);
  lightField("FlightNum" in R.source ? "FlightNum" : Object.keys(R.source)[0]);
})();

/* ------------------------------------------------------------------ start */
setMode("demo", "");
selectQuery(0);
if (lab) lab.use((X.queries.find(q => q.id === X.projection.query) || X.queries[0]).cypher);
connect(true).then(ok => { if (ok){ selectQuery(curQ); if (lab) lab.use(lab.s.query); } });
const rs = document.createElement("script");   // recorded responses, for visitors without an engine
rs.src = (LAYOUT && LAYOUT.recorded) || "recorded.js"; rs.onload = () => { if (!live()){ selectQuery(curQ); if (lab) lab.use(lab.s.query); } };
document.head.appendChild(rs);
})();
