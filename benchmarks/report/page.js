(function () {
  "use strict";
  var root = document.documentElement;
  try { var t = localStorage.getItem("yangdb-theme"); if (t) root.dataset.theme = t; } catch (e) {}
  document.getElementById("themeBtn").addEventListener("click", function () {
    var dark = root.dataset.theme ? root.dataset.theme === "dark" : !matchMedia("(prefers-color-scheme: light)").matches;
    root.dataset.theme = dark ? "light" : "dark";
    try { localStorage.setItem("yangdb-theme", root.dataset.theme); } catch (e) {}
  });

  var B = JSON.parse(document.getElementById("bench-data").textContent);
  var RUNS = B.runs, DATA = B.data, GH = B.gh;
  var PROBES = B.probes;
  var state = { run: RUNS.length ? RUNS[0].key : null, metric: "rps", scale: {}, cmpRuns: null };
  function hashRun() { var m = /^#run=([\w-]+)$/.exec(location.hash); return m && DATA[m[1]] ? m[1] : null; }
  if (hashRun()) state.run = hashRun();
  var NM = '<span class="notm">not measured</span>';
  var SER = ["var(--s1)", "var(--s2)", "var(--s3)"];

  function esc(s) { return String(s).replace(/[&<>"']/g, function (c) { return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]; }); }
  function isNum(v) { return typeof v === "number" && isFinite(v); }
  function fmt(v, dec) {
    if (!isNum(v)) return null;
    return v.toLocaleString("en-US", dec ? { minimumFractionDigits: dec, maximumFractionDigits: dec } : { maximumFractionDigits: 20 });
  }
  function dec1(v) { return Number.isInteger(v) ? 1 : 0; }
  function ms(v) { var f = fmt(v); return f === null ? null : f + " ms"; }
  function nm(s) { return s === null || s === undefined ? NM : esc(s); }
  function get(o) { for (var i = 1; i < arguments.length; i++) { if (o === null || typeof o !== "object" || !(arguments[i] in o)) return null; o = o[arguments[i]]; } return o === undefined ? null : o; }
  function cur() { return DATA[state.run]; }
  function runLabel(k) { for (var i = 0; i < RUNS.length; i++) if (RUNS[i].key === k) return RUNS[i].label; return k; }

  /* ---- tooltip ---- */
  var tip = document.getElementById("tip");
  function showTip(el, ev) {
    var s = el.getAttribute("data-tip"); if (!s) return;
    tip.textContent = s; tip.style.display = "block";
    var r = el.getBoundingClientRect(), x = ev && ev.clientX != null ? ev.clientX + 14 : r.left + 12, y = ev && ev.clientY != null ? ev.clientY + 14 : r.bottom + 6;
    var w = tip.offsetWidth, h = tip.offsetHeight;
    if (x + w > innerWidth - 8) x = Math.max(8, innerWidth - w - 8);
    if (y + h > innerHeight - 8) y = Math.max(8, y - h - 28);
    tip.style.left = x + "px"; tip.style.top = y + "px";
  }
  function hideTip() { tip.style.display = "none"; }
  document.addEventListener("mouseover", function (e) { var el = e.target.closest && e.target.closest("[data-tip]"); if (el) showTip(el, e); else hideTip(); });
  document.addEventListener("mousemove", function (e) { var el = e.target.closest && e.target.closest("[data-tip]"); if (el && tip.style.display === "block") showTip(el, e); });
  document.addEventListener("focusin", function (e) { var el = e.target.closest && e.target.closest("[data-tip]"); if (el) showTip(el, null); });
  document.addEventListener("focusout", hideTip);
  document.addEventListener("keydown", function (e) { if (e.key === "Escape") hideTip(); });
  document.addEventListener("click", function (e) { var el = e.target.closest && e.target.closest("[data-tip]"); if (el) showTip(el, e); });

  /* ---- generic grouped horizontal bars ----
     groups: [{name, sub, series:[{tag, color, value, text}]}]; scale "lin" | "log" */
  function barRows(groups, scale) {
    var max = 0;
    groups.forEach(function (g) { g.series.forEach(function (s) { if (isNum(s.value) && s.value > max) max = s.value; }); });
    function w(v) {
      if (!isNum(v) || max <= 0) return 0;
      var f = scale === "log" ? Math.log10(v + 1) / Math.log10(max + 1) : v / max;
      return Math.max(0.5, f * 100);
    }
    return groups.map(function (g) {
      var tipText = g.name + "\n" + g.series.map(function (s) { return s.tag + ": " + (s.text === null ? "not measured" : s.text); }).join("\n") + (g.extra ? "\n" + g.extra : "");
      var bars = g.series.map(function (s) {
        var none = !isNum(s.value);
        return '<div class="b' + (none ? " nm" : "") + '"><span class="t">' + esc(s.tag) + '</span><span class="track">' +
          (none ? "" : '<span class="bar" style="--c:' + s.color + ';width:calc(' + w(s.value).toFixed(2) + '% - 140px)"></span>') +
          '<span class="val">' + (none ? "not measured" : esc(s.text)) + "</span></span></div>";
      }).join("");
      return '<div class="row" tabindex="0" data-tip="' + esc(tipText) + '" aria-label="' + esc(tipText.replace(/\n/g, ", ")) + '"><div class="name">' +
        esc(g.name) + (g.sub ? "<small>" + esc(g.sub) + "</small>" : "") + "</div><div>" + bars + "</div></div>";
    }).join("");
  }
  function legend(items) { return '<div class="legend">' + items.map(function (i) { return '<span><i style="--c:' + i[1] + '"></i>' + esc(i[0]) + "</span>"; }).join("") + "</div>"; }
  function scaleToggle(id) {
    var s = state.scale[id] || "lin";
    return '<div class="seg" role="group" aria-label="Bar scale">' +
      '<button type="button" data-scale="' + id + '" data-v="lin" aria-pressed="' + (s === "lin") + '">Linear</button>' +
      '<button type="button" data-scale="' + id + '" data-v="log" aria-pressed="' + (s === "log") + '">Log</button></div>';
  }
  function card(title, sub, right, body) {
    return '<div class="card"><div class="cardhead"><div><h3>' + esc(title) + '</h3><p class="sub">' + sub + "</p></div>" + (right || "") + "</div>" + body + "</div>";
  }
  function mini(items) {
    return '<div class="mini">' + items.map(function (i) { return '<div><div class="k">' + esc(i[0]) + '</div><div class="v' + (i[1] === null ? " notm" : "") + '">' + (i[1] === null ? "not measured" : esc(i[1])) + "</div></div>"; }).join("") + "</div>";
  }

  /* ---- panels ---- */
  var panels = {};
  panels.hero = function (d) {
    var rows = fmt(d.bulk_rows), rps = fmt(get(d, "bulk_load", "rows_per_second"));
    var t = [["Rows loaded", rows, "rows"], ["Bulk load speed", rps, "rows/s"], ["Node type", d.instance_type || null, ""],
      ["OpenSearch", d.opensearch_version || null, ""], ["Volume", fmt(d.volume_gb), "GB"]];
    var cl = d.cluster;
    if (d.engine_heap) t.splice(3, 0, ["Engine heap", String(d.engine_heap).toUpperCase().replace(/^(\d+)([GM])$/, "$1 $2B"), ""]);
    if (d.engine_host) t.splice(3, 0, ["Engine on EC2", String(d.engine_host), ""]);
    if (cl && isNum(cl.data_nodes)) t.splice(3, 0, ["Data nodes", fmt(cl.data_nodes), ""]);
    return t.map(function (x) {
      return '<div class="tile"><div class="k">' + esc(x[0]) + "</div>" + (x[1] === null ? '<div class="v notm">not measured</div>' :
        '<div class="v' + (String(x[1]).length > 8 ? " long" : "") + '">' + esc(x[1]) + (x[2] ? '<span class="u">' + esc(x[2]) + "</span>" : "") + "</div>") + "</div>";
    }).join("");
  };
  panels.herosub = function (d) {
    return "Run of " + esc(d.date || "an unrecorded date") + ". Every number below is read from <code>" + esc(state.run) + ".json</code>.";
  };

  function probeNames(map) {
    var names = Object.keys(map || {}), first = PROBES.filter(function (p) { return names.indexOf(p) >= 0; });
    return first.concat(names.filter(function (n) { return first.indexOf(n) < 0; }).sort());
  }
  function latGroups(map) {
    var tags = [["p50", SER[0]], ["p95", SER[1]], ["max", SER[2]]];
    return probeNames(map).map(function (n) {
      var e = map[n] || {};
      return { name: n, sub: isNum(e.runs) ? fmt(e.runs) + " runs" : "", series: tags.map(function (t) { return { tag: t[0], color: t[1], value: e[t[0]], text: ms(e[t[0]]) }; }) };
    });
  }
  panels.latency = function (d) {
    var out = "", a = d.latency_ms || {}, b = d.latency_ms_with_bulk_rows || {};
    var lg = legend([["p50: half the runs were faster", SER[0]], ["p95: nearly every run was faster", SER[1]], ["max: slowest run", SER[2]]]);
    if (!Object.keys(a).length) out += card("Query latency", "Time to answer one query, in milliseconds.", "", '<p class="muted">' + NM + "</p>");
    else out += card("Query latency", "Time to answer one query, in milliseconds, over repeated runs. Hover or focus a row for the exact values.", scaleToggle("lat"), lg + barRows(latGroups(a), state.scale.lat || "lin"));
    if (Object.keys(b).length) out += card("Latency with the bulk rows loaded", "The same probes after the generated rows were loaded. Its own axis.", scaleToggle("latb"), lg + barRows(latGroups(b), state.scale.latb || "lin"));
    return out;
  };
  panels.bulk = function (d) {
    var bl = d.bulk_load || {};
    var head = mini([["Rows per second", fmt(bl.rows_per_second)], ["Seconds", fmt(bl.seconds, 1)], ["Rows loaded", fmt(d.bulk_rows)]]);
    var groups = [];
    RUNS.forEach(function (r) {
      var x = DATA[r.key], v = get(x, "bulk_load", "rows_per_second");
      groups.push({ name: r.label, sub: isNum(x.bulk_rows) ? fmt(x.bulk_rows) + " rows, " + (x.instance_type || "node type not measured") : "", cur: r.key === state.run,
        series: [{ tag: "rows/s", color: r.key === state.run ? SER[0] : SER[1], value: v, text: fmt(v) }] });
    });
    var many = groups.length > 1;
    return card("Bulk-load throughput", "Rows the engine loaded per second through its bulk endpoint.", "",
      head + (many ? '<div style="margin-top:14px">' + legend([["selected run", SER[0]], ["other runs", SER[1]]]) + barRows(groups.map(function (g) { g.series[0].tag = "r/s"; return g; }), "lin") + "</div>" : ""));
  };
  panels.proj = function (d) {
    var proj = (d.projection || []).slice().sort(function (a, b) { return (a.target_rows || 0) - (b.target_rows || 0); });
    if (!proj.length) return card("Saved results (projection)", "Saving a query's rows into the index, then reading them back.", "", '<p class="muted">' + NM + "</p>");
    var tags = [["write", "write_ms", SER[0]], ["read", "read_back_ms", SER[1]], ["rerun", "rerun_first_page_p50_ms", SER[2]]];
    var groups = proj.map(function (e) {
      return { name: "About " + fmt(e.target_rows) + " rows", sub: isNum(e.saved_rows) ? fmt(e.saved_rows) + " rows saved" : "",
        extra: "normal run: " + (ms(e.normal_run_ms) || "not measured") + "\nread back pages: " + (fmt(e.read_back_pages) || "not measured") +
          "\naggregate p50: " + (ms(e.aggregate_p50_ms) || "not measured") + "\nfirst page read p50: " + (ms(e.read_first_page_p50_ms) || "not measured"),
        series: tags.map(function (t) { return { tag: t[0], color: t[2], value: e[t[1]], text: ms(e[t[1]]) }; }) };
    });
    return card("Saved results (projection)", "Time in milliseconds, by size of the saved result. Write = run with the projection cursor; read = read every page back; rerun = first page when the query is run again instead.",
      scaleToggle("proj"), legend([["write", SER[0]], ["read back, all pages", SER[1]], ["rerun, first page p50", SER[2]]]) + barRows(groups, state.scale.proj || "lin"));
  };
  function concBlock(c, title) {
    if (!c) return '<h4>' + esc(title) + "</h4><p class=\"muted\">" + NM + "</p>";
    var right = c.right, asked = c.queries, ok = isNum(right) && isNum(asked) && asked > 0;
    var meter = ok ? '<div class="meter" role="img" aria-label="' + esc(fmt(right) + " of " + fmt(asked) + " answered right") + '"><span style="width:' + (right / asked * 100).toFixed(2) + '%"></span><span class="rest" style="width:' + ((asked - right) / asked * 100).toFixed(2) + '%"></span></div>' : "";
    return "<h4>" + esc(title) + "</h4>" + mini([["Queries per second", fmt(c.queries_per_second, 1)], ["Answered right", ok ? fmt(right) + " of " + fmt(asked) : null],
      ["Asked again", fmt(c.asked_again)], ["Workers", fmt(c.workers)], ["Cursors at once", fmt(c.cursors_created)]]) + meter;
  }
  panels.conc = function (d) {
    return card("Concurrency", "Several workers run the one-hop query at the same time. \"Right\" counts answers that matched the expected rows; \"asked again\" counts queries that had to be repeated.", "",
      concBlock(d.concurrency, "Concurrent queries") + (d.concurrency_with_bulk_rows !== undefined ? concBlock(d.concurrency_with_bulk_rows, "With the bulk rows loaded") : ""));
  };

  function donut(spread) {
    var tot = spread.reduce(function (a, b) { return a + b; }, 0), R = 70, C = 2 * Math.PI * R, off = 0, segs = "";
    spread.forEach(function (v, i) {
      var len = C * v / tot, gap = 2;
      var tt = "Engine " + (i + 1) + " answered " + fmt(v) + " requests (balancer header)";
      segs += '<circle class="seg1" cx="90" cy="90" r="' + R + '" fill="none" stroke="' + SER[i % 3] + '" stroke-width="22" stroke-dasharray="' + Math.max(0, len - gap).toFixed(2) + " " + (C - Math.max(0, len - gap)).toFixed(2) + '" stroke-dashoffset="' + (-off).toFixed(2) + '" transform="rotate(-90 90 90)" tabindex="0" data-tip="' + esc(tt) + '" aria-label="' + esc(tt) + '"></circle>';
      off += len;
    });
    var legendHtml = '<ul class="dl">' + spread.map(function (v, i) { return '<li><i style="--c:' + SER[i % 3] + '"></i><span>Engine ' + (i + 1) + ": <b>" + esc(fmt(v)) + "</b> requests</span></li>"; }).join("") + "</ul>";
    return '<div class="donutbox"><svg class="donut" viewBox="0 0 180 180" width="190" height="190" role="img" aria-label="Requests each engine answered">' + segs +
      '<text x="90" y="86" text-anchor="middle" font-size="26" font-weight="800">' + spread.length + '</text><text x="90" y="106" text-anchor="middle" font-size="12" style="fill:var(--text-2)">engines</text></svg>' + legendHtml + "</div>";
  }
  function pair(title, unitFn, a, b, dec) {
    var g = [{ name: title, series: [{ tag: "one", color: SER[0], value: a, text: unitFn(a) }, { tag: "bal", color: SER[1], value: b, text: unitFn(b) }] }];
    return barRows(g, "lin");
  }
  function diagram(m, spread) {
    var n = m.engine_tasks || (spread ? spread.length : 3), ys = [], i;
    for (i = 0; i < n; i++) ys.push(30 + i * 70);
    var H = 30 + (n - 1) * 70 + 60, s = "";
    s += '<rect class="box" x="10" y="' + (H / 2 - 28) + '" width="110" height="56" rx="10"/><text x="65" y="' + (H / 2 + 5) + '" text-anchor="middle">Client</text>';
    s += '<rect class="box" x="210" y="' + (H / 2 - 28) + '" width="130" height="56" rx="10"/><text x="275" y="' + (H / 2 - 2) + '" text-anchor="middle">Balancer</text><text class="dim" x="275" y="' + (H / 2 + 16) + '" text-anchor="middle">least_conn</text>';
    s += '<path class="ln" d="M120 ' + (H / 2) + ' H210"/>';
    ys.forEach(function (y, k) {
      s += '<path class="ln" d="M340 ' + (H / 2) + ' C 390 ' + (H / 2) + ' 380 ' + (y + 22) + ' 430 ' + (y + 22) + '"' + (k ? ' stroke-dasharray="5 4"' : "") + "/>";
      s += '<rect class="box" x="430" y="' + y + '" width="150" height="44" rx="10" style="stroke:' + SER[k % 3] + ';stroke-width:2.5"/><text x="505" y="' + (y + 19) + '" text-anchor="middle">Engine ' + (k + 1) + "</text>";
      s += '<text class="dim" x="505" y="' + (y + 35) + '" text-anchor="middle">' + (spread && isNum(spread[k]) ? esc(fmt(spread[k])) + " requests" : "requests not measured") + "</text>";
    });
    s += '<rect x="596" y="' + (ys[0] + 6) + '" width="150" height="32" rx="16" style="fill:var(--surface-2);stroke:' + SER[0] + ';stroke-width:2"/><text x="671" y="' + (ys[0] + 27) + '" text-anchor="middle" font-size="13">cursor made here</text>';
    if (n > 1) s += '<text class="dim" x="596" y="' + (ys[1] + 18) + '">next page of that cursor,</text><text x="596" y="' + (ys[1] + 36) + '" style="fill:var(--warn);font-weight:700">asked here: HTTP 409</text>';
    return '<svg class="diag" viewBox="0 0 800 ' + H + '" role="img" aria-label="A client calls a balancer that forwards to ' + n + ' engines. A cursor made on engine 1 is refused with 409 when the next page is asked of another engine.">' + s + "</svg>";
  }
  panels.multi = function (d) {
    var m = d.multi_task;
    if (!m) {
      var other = RUNS.filter(function (r) { return DATA[r.key].multi_task; })[0];
      return other ? '<div class="card"><h3>Several engines</h3><p class="sub">This run used one engine. ' + '<button type="button" class="pill" data-run="' + esc(other.key) + '">Show ' + esc(other.label) + "</button></p></div>" : "";
    }
    var spread = m.balancer_spread, one = get(m, "throughput", "one_task") || {}, bal = get(m, "throughput", "balanced") || {};
    var out = card("Several engines behind a balancer", fmt(m.engine_tasks) + " engine containers on one GitHub runner, sharing its CPU, behind nginx <code>" + esc(m.balancer || "not measured") + "</code>. This shows balancing and load behaviour. It is not scale-out: real separate tasks were not measured.", "",
      '<div class="cols"><div><h4 style="margin-top:0">Where the requests went</h4>' + (spread && spread.length ? donut(spread) : "<p class=\"muted\">" + NM + "</p>") + "</div>" +
      '<div><h4 style="margin-top:0">One engine vs balanced</h4>' + legend([["one engine alone", SER[0]], ["through the balancer", SER[1]]]) +
      pair("Queries per second", function (v) { return fmt(v, 1); }, one.queries_per_second, bal.queries_per_second) +
      pair("Query time p50", ms, one.p50_ms, bal.p50_ms) + pair("Query time p95", ms, one.p95_ms, bal.p95_ms) +
      '<p class="small">Answered right: one engine ' + nm(isNum(one.right) ? fmt(one.right) + " of " + fmt(one.queries) : null) + ", balanced " + nm(isNum(bal.right) ? fmt(bal.right) + " of " + fmt(bal.queries) : null) + "." +
      (bal.not_right && bal.not_right.length ? " " + fmt(bal.not_right.length) + " balanced " + (bal.not_right.length === 1 ? "query" : "queries") + " not answered right (" + esc(bal.not_right.map(function (x) { var mm = /^HTTP \d+/.exec(x); return mm ? mm[0] + " from the balancer" : "error"; }).join(", ")) + ")." : "") + "</p></div></div>");

    /* cursors */
    var lb = m.next_pages_through_balancer, nx = m.next_page_other_task || {}, segs = "";
    if (lb) {
      var parts = [["Answered", lb.answered, "var(--good)", "\u2713", "the asked engine owned the cursor"], ["409", lb.refused_409, "var(--warn)", "\u26A0", "the cursor belongs to another engine"], ["Other", lb.other, "var(--bad)", "\u2715", "some other reply"]];
      segs = '<div class="cur" role="group" aria-label="Next pages through the balancer">' + parts.map(function (p) {
        var t = p[0] + ": " + (fmt(p[1]) || "not measured") + " of " + (fmt(lb.asked) || "not measured") + " (" + p[4] + ")";
        return '<div class="seg2" style="--c:' + p[2] + ';--n:' + (isNum(p[1]) ? p[1] : 0) + '" tabindex="0" data-tip="' + esc(t) + '" aria-label="' + esc(t) + '"><b>' + p[3] + " " + (fmt(p[1]) === null ? "n/a" : fmt(p[1])) + "</b><em>" + esc(p[0]) + "</em></div>";
      }).join("") + "</div>";
    }
    var other = (nx.next_page === 409 || nx.new_page === 409);
    out += card("Cursor behaviour across engines", "A cursor is the bookmark for \"the next page\". It lives on the engine that made it.", "",
      '<div>' + diagram(m, spread) + "</div><div>" +
      (lb ? "<h4 style=\"margin-top:0\">Next pages asked through the balancer, no stickiness (" + esc(fmt(lb.asked)) + " asked)</h4>" + segs : "<p class=\"muted\">Next pages through the balancer: " + NM + "</p>") +
      mini([["Saved page, other engine", m.saved_page_other_task === undefined ? null : m.saved_page_other_task], ["Next page, other engine", isNum(nx.next_page) ? "HTTP " + nx.next_page : null], ["New page, other engine", isNum(nx.new_page) ? "HTTP " + nx.new_page : null]]) +
      '<div class="callout"><b>What 409 means:</b> the cursor belongs to another engine. The page was asked of an engine that did not create the cursor, so it refuses. This is why <b>sticky sessions</b> (every follow-up call of one client goes to the same engine) are advised behind a balancer.' +
      (other ? " Here, asking a different engine for the next page was refused." : "") + "</div>" +
      '<div class="callout ok">A saved (projection) page, by contrast, is read from the index, so any engine can answer it' + (m.saved_page_other_task ? ": " + esc(m.saved_page_other_task) + " when asked of another engine" : "") + ".</div></div></div>");

    /* per task */
    var pt = m.per_task || [];
    if (pt.length) {
      var unexplained = pt.filter(function (t) { return t.queries === null || t.queries === undefined; });
      function one(tag, f, tx) {
        return pt.map(function (t) { var i = (t.task || 1) - 1; return { name: "Engine " + t.task, series: [{ tag: tag, color: SER[i % 3], value: t[f], text: tx(t) }] }; });
      }
      var g1 = one("qry", "queries", function (t) { return fmt(t.queries); });
      var g2 = one("open", "cursors_open_after", function (t) { return isNum(t.cursors_open_after) ? fmt(t.cursors_open_after) + (isNum(t.cursors_open_before) ? " (was " + fmt(t.cursors_open_before) + ")" : "") : null; });
      out += card("Per-engine counters", "Queries counted on each engine, and cursors open on it after the load.", "", "<h4 style=\"margin-top:0\">Queries counted</h4>" + barRows(g1, "lin") + "<h4>Cursors open after the load</h4>" + barRows(g2, "lin") +
        (unexplained.length ? '<div class="callout">Engine ' + unexplained.map(function (t) { return t.task; }).join(" and ") + " report no query count in the file (null). The cause is unexplained, so nothing is guessed here; the balancer header above still shows every engine answered requests.</div>" : ""));
    }
    return out;
  };
  panels.cluster = function (d) {
    var c = d.cluster; if (!c || typeof c !== "object") return "";
    function yn(v) { return v === null || v === undefined ? null : v === true ? "yes" : v === false ? "no" : String(v); }
    return card("Cluster", "The shape of the domain this run used.", "", mini([["Data nodes", fmt(c.data_nodes)], ["Zone aware", yn(c.zone_aware)], ["Dedicated masters", isNum(c.dedicated_masters) ? fmt(c.dedicated_masters) : yn(c.dedicated_masters)], ["Cluster status", c.status === undefined ? null : c.status], ["Shards per node", fmt(c.shards_per_node)]]));
  };

  /* ---- compare ---- */
  var METRICS = [["rps", "Bulk rows/s"], ["p50", "Latency p50"], ["p95", "Latency p95"], ["max", "Latency max"], ["qps", "Queries/s"], ["write", "Projection write"], ["read", "Projection read back"], ["rerun", "Projection rerun"]];
  function compareRuns() { return RUNS.filter(function (r) { return !/-multi-task$/.test(r.key); }); }
  panels.compare = function () {
    var rs = compareRuns();
    if (rs.length < 2) return "";
    var mt = state.metric, groups = [], unit = mt === "rps" || mt === "qps" ? "" : " ms", fmtv = function (v) { var f = fmt(v, mt === "qps" ? 1 : 0); return f === null ? null : f + unit; };
    function ser(fn) { return rs.map(function (r, i) { var v = fn(DATA[r.key]); return { tag: /-standing$/.test(r.key) ? "std" : r.label.slice(0, 3).toLowerCase(), color: SER[i % 3], value: v, text: fmtv(v) }; }); }
    if (mt === "rps") groups.push({ name: "Bulk rows per second", series: ser(function (d) { return get(d, "bulk_load", "rows_per_second"); }) });
    else if (mt === "qps") groups.push({ name: "Concurrent queries per second", series: ser(function (d) { return get(d, "concurrency", "queries_per_second"); }) });
    else if (mt === "p50" || mt === "p95" || mt === "max") {
      var names = []; rs.forEach(function (r) { probeNames(DATA[r.key].latency_ms).forEach(function (n) { if (names.indexOf(n) < 0) names.push(n); }); });
      names.forEach(function (n) { groups.push({ name: n, series: ser(function (d) { return get(d, "latency_ms", n, mt); }) }); });
    } else {
      var key = { write: "write_ms", read: "read_back_ms", rerun: "rerun_first_page_p50_ms" }[mt], sizes = [];
      rs.forEach(function (r) { (DATA[r.key].projection || []).forEach(function (e) { if (isNum(e.target_rows) && sizes.indexOf(e.target_rows) < 0) sizes.push(e.target_rows); }); });
      sizes.sort(function (a, b) { return a - b; }).forEach(function (sz) {
        groups.push({ name: "About " + fmt(sz) + " rows", series: ser(function (d) { var e = (d.projection || []).filter(function (x) { return x.target_rows === sz; })[0]; return e ? e[key] : null; }) });
      });
    }
    var btns = '<div class="seg" role="group" aria-label="Metric to compare">' + METRICS.map(function (x) { return '<button type="button" data-metric="' + x[0] + '" aria-pressed="' + (x[0] === mt) + '">' + esc(x[1]) + "</button>"; }).join("") + "</div>";
    return card("Compare runs side by side", "Pick a metric. Runs are not the same hardware: each bar says what it ran on in the hover text.", "", btns + '<div style="margin-top:14px">' + legend(rs.map(function (r, i) { return [r.label + " (" + (DATA[r.key].instance_type || "node not measured") + ")", SER[i % 3]]; })) + barRows(groups, "lin") + "</div>");
  };

  /* ---- not measured ---- */
  var EXPECT = ["volume_gb", "bulk_load.seconds", "bulk_load.rows_per_second", "restart_healthy_seconds", "probe.write_rejected", "probe.search_rejected", "probe.projection_index_bytes", "concurrency.asked_again", "concurrency_with_bulk_rows", "projection"];
  function nullPaths(o, p, out) {
    if (o === null) out.push(p);
    else if (Array.isArray(o)) o.forEach(function (v, i) { nullPaths(v, p + "[" + i + "]", out); });
    else if (typeof o === "object") Object.keys(o).forEach(function (k) { if (k !== "not_right" && k !== "asked_again" || o[k] === null) nullPaths(o[k], p ? p + "." + k : k, out); });
    return out;
  }
  panels.notmeasured = function (d) {
    var items = ["<b>AWS cost</b>: the run does not read the bill. Not measured.", "<b>Scale-out across real, separate tasks</b>: the several-engine run puts every engine on one runner, so they share its CPU."];
    var cl = d.cluster;
    if (!cl || cl.zone_aware === null || cl.zone_aware === undefined) items.unshift("<b>Multi-AZ</b>: no run covers more than one availability zone.");
    if (!cl) items.push("<b>A multi-node domain</b>: no cluster section in this file.");
    items.push("<b>A real Claude Desktop MCP session</b>: only scripted calls were made.");
    var nulls = nullPaths(d, "", []);
    EXPECT.forEach(function (p) {
      var segs = p.split("."), v = d, miss = false;
      for (var i = 0; i < segs.length; i++) { if (v === null || typeof v !== "object" || !(segs[i] in v)) { miss = true; break; } v = v[segs[i]]; }
      if (miss && nulls.indexOf(p) < 0) nulls.push(p);
    });
    var li = items.map(function (x) { return "<li>" + x + "</li>"; }).join("");
    var nl = nulls.length ? "<p style=\"margin:14px 0 0\">Empty in <code>" + esc(state.run) + ".json</code> (shown as \"not measured\" above):</p><ul>" + nulls.map(function (p) { return "<li><code>" + esc(p) + "</code></li>"; }).join("") + "</ul>" : "";
    return "<h2 style=\"margin-top:0\">What was not measured</h2><ul>" + li + "</ul>" + nl;
  };
  panels.links = function () {
    return RUNS.map(function (r) { return '<a href="' + GH + "docs/benchmarks/aws/" + encodeURIComponent(r.key) + '.json">' + esc(r.key) + ".json</a>"; }).join("");
  };

  /* ---- wiring ---- */
  function setHTML(id, html) { var el = document.getElementById(id); if (el) el.innerHTML = html; }
  function drawPanel(id) {
    var d = cur(), ae = document.activeElement, key = ae && ae.getAttribute && (ae.getAttribute("data-scale") ? "s:" + ae.getAttribute("data-scale") + ":" + ae.getAttribute("data-v") : ae.getAttribute("data-metric") ? "m:" + ae.getAttribute("data-metric") : null);
    var map = { latency: "p-latency", bulk: "p-bulk", proj: "p-proj", conc: "p-conc", multi: "p-multi", cluster: "p-cluster", compare: "p-compare" };
    setHTML(map[id], panels[id](d));
    if (key) { var sel = key.charAt(0) === "s" ? '[data-scale="' + key.split(":")[1] + '"][data-v="' + key.split(":")[2] + '"]' : '[data-metric="' + key.split(":")[1] + '"]', n = document.querySelector(sel); if (n) n.focus(); }
  }
  function drawAll() {
    var d = cur();
    if (!d) { setHTML("p-hero", '<p class="muted"><b>No run recorded yet.</b></p>'); return; }
    setHTML("p-hero", panels.hero(d)); setHTML("p-herosub", panels.herosub(d));
    ["latency", "bulk", "proj", "conc", "multi", "cluster", "compare"].forEach(drawPanel);
    setHTML("p-notmeasured", panels.notmeasured(d));
    var cr = document.getElementById("cur-run"); if (cr) cr.textContent = runLabel(state.run);
    var tb = document.getElementById("runs-table"); if (tb) tb.dispatchEvent(new Event("run-selected"));
  }
  function selectRun(key, scroll) {
    if (!DATA[key]) return;
    state.run = key; drawAll();
    try { history.replaceState(null, "", "#run=" + key); } catch (e) {}
    if (scroll) { var t = document.getElementById("detail"); if (t) t.scrollIntoView(); }
  }
  document.addEventListener("click", function (e) {
    var a = e.target.closest && e.target.closest("#runs-table a[data-run]");
    if (a && (e.metaKey || e.ctrlKey || e.shiftKey)) return;
    if (a) { e.preventDefault(); selectRun(a.getAttribute("data-run"), true); return; }
    var tr = e.target.closest && e.target.closest("#runs-table tbody tr");
    if (tr && !e.target.closest("a")) { selectRun(tr.getAttribute("data-key"), true); return; }
    var b = e.target.closest && e.target.closest("button"); if (!b) return;
    if (b.hasAttribute("data-run")) selectRun(b.getAttribute("data-run"), false);
    else if (b.hasAttribute("data-scale")) { state.scale[b.getAttribute("data-scale")] = b.getAttribute("data-v"); drawPanel({ lat: "latency", latb: "latency", proj: "proj" }[b.getAttribute("data-scale")]); }
    else if (b.hasAttribute("data-metric")) { state.metric = b.getAttribute("data-metric"); drawPanel("compare"); }
  });
  window.addEventListener("hashchange", function () { var k = hashRun(); if (k && k !== state.run) selectRun(k, false); });

  /* ---- the run table: sort, filter, columns (rows and numbers are rendered by the generator; this only reorders and hides) ---- */
  (function () {
    var table = document.getElementById("runs-table"); if (!table) return;
    var body = table.tBodies[0], rows = Array.prototype.slice.call(body.rows), heads = Array.prototype.slice.call(table.tHead.rows[0].cells);
    var q = document.getElementById("runq"), sels = Array.prototype.slice.call(document.querySelectorAll("[data-filter]")), boxes = Array.prototype.slice.call(document.querySelectorAll("[data-showcol]"));
    var sort = { col: null, dir: 1 };
    function cellOf(tr, col) { return tr.querySelector('[data-col="' + col + '"]'); }
    function val(tr, col, num) { var v = cellOf(tr, col).getAttribute("data-v"); return v === null || v === "" ? null : num ? parseFloat(v) : v; }
    function applySort() {
      heads.forEach(function (h) { h.setAttribute("aria-sort", sort.col === h.getAttribute("data-col") ? (sort.dir > 0 ? "ascending" : "descending") : "none"); });
      var num = sort.col && table.querySelector('th[data-col="' + sort.col + '"]').getAttribute("data-type") === "num";
      rows.slice().sort(function (a, b) {
        if (!sort.col) return a.getAttribute("data-i") - b.getAttribute("data-i");
        var x = val(a, sort.col, num), y = val(b, sort.col, num);
        if (x === null || y === null) return x === y ? 0 : x === null ? 1 : -1;
        return (num ? x - y : String(x).localeCompare(String(y), "en", { numeric: true })) * sort.dir || a.getAttribute("data-i") - b.getAttribute("data-i");
      }).forEach(function (tr) { body.appendChild(tr); });
    }
    function applyFilter() {
      var text = q.value.trim().toLowerCase(), shown = 0;
      rows.forEach(function (tr) {
        var ok = !text || Array.prototype.some.call(tr.cells, function (c) { return !c.hidden && c.textContent.toLowerCase().indexOf(text) >= 0; });
        sels.forEach(function (s) { if (ok && s.value && cellOf(tr, s.getAttribute("data-filter")).textContent !== s.value) ok = false; });
        tr.hidden = !ok; if (ok) shown++;
      });
      document.getElementById("runcount").textContent = shown + " of " + rows.length + " runs";
    }
    function applyCols() {
      boxes.forEach(function (b) {
        var on = b.checked;
        Array.prototype.forEach.call(table.querySelectorAll('[data-col="' + b.getAttribute("data-showcol") + '"]'), function (c) { c.hidden = !on; });
      });
    }
    function mark() { rows.forEach(function (tr) { if (tr.getAttribute("data-key") === state.run) tr.setAttribute("aria-current", "true"); else tr.removeAttribute("aria-current"); }); }
    heads.forEach(function (h) {
      h.querySelector("button").addEventListener("click", function () {
        var c = h.getAttribute("data-col"); sort = { col: c, dir: sort.col === c ? -sort.dir : 1 }; applySort();
      });
    });
    q.addEventListener("input", applyFilter);
    sels.forEach(function (s) { s.addEventListener("change", applyFilter); });
    boxes.forEach(function (b) { b.addEventListener("change", applyCols); });
    document.getElementById("runreset").addEventListener("click", function () {
      q.value = ""; sels.forEach(function (s) { s.value = ""; }); sort = { col: null, dir: 1 }; applySort(); applyFilter();
    });
    table.addEventListener("run-selected", mark);
    applyCols(); applyFilter(); mark();
  })();

  if (RUNS.length) {
    var all = document.getElementById("all"); if (all) all.removeAttribute("open");
    document.getElementById("links-json").innerHTML = panels.links();
    drawAll();
  } else { document.getElementById("app").hidden = true; }
})();
