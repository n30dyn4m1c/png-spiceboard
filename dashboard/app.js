/* Spice Board dashboard. Plain JavaScript, no build step, served by the API.
 *
 * Everything that comes from the server (names, villages, notes) is put into the page with
 * textContent, never innerHTML, because officers type it on phones in the field.
 */
"use strict";

// Colour follows the grade, never its rank: a filter that drops grade B does not repaint C.
const SERIES = { A: "--series-1", B: "--series-2", C: "--series-3", D: "--series-4", REJECT: "--series-5", UNGRADED: "--series-6" };
const GRADE_ORDER = ["A", "B", "C", "D", "REJECT", "UNGRADED"];
const GRADE_LABEL = { A: "Grade A", B: "Grade B", C: "Grade C", D: "Grade D", REJECT: "Reject", UNGRADED: "Not graded" };
// Filled from /api/reference at sign-in: the Board configures its commodities (see Settings).
// These are only the fallback names if that call fails.
const COMMODITY_LABEL = {
  VANILLA: "Vanilla", CARDAMOM: "Cardamom", NUTMEG: "Nutmeg and mace", ANNATTO: "Annatto", GINGER: "Ginger",
  TURMERIC: "Turmeric", CINNAMON: "Cinnamon", PEPPER: "Black pepper", CLOVES: "Cloves", MINT: "Mint",
  CHILLI: "Chillies", OTHER: "Other",
};
const CATEGORY_LABEL = { POD_SEED: "Pod and seed", ROOT_BARK: "Root and bark", FRUIT_BUD_LEAF: "Fruit, bud and leaf", OTHER: "Other" };
const FORM_LABEL = { GREEN: "Green", CURED: "Cured", DRIED: "Dried", OTHER: "Other" };
const TABLE_LABEL = { farmers: "Farmer", plots: "Plot", visits: "Visit", harvests: "Harvest", purchases: "Purchase", inspection_lots: "Inspection" };
const PNG_TZ = "Pacific/Port_Moresby";

const state = { me: null, features: {}, reference: { commodities: [], grade_rules: [], licence_types: [] }, map: null, mapLayer: null, mapControl: null, mapLoaded: false, tab: "overview" };
const ROLE_LABEL = {
  ADMIN: "Admin", REGISTRY: "Register staff", INSPECTOR: "Spice Inspector", FINANCE: "Finance", VIEWER: "Viewer (read only)",
  EXPORTER: "Exporter", OPERATOR: "Buyer / processor", CUSTOMS: "PNG Customs",
};
const BUSINESS_ROLES = ["EXPORTER", "OPERATOR"];
const CASE_TYPE_LABEL = {
  UNLICENSED_TRADING: "Unlicensed trading", EXPIRED_LICENCE: "Expired licence", TAMPERED_PRODUCT: "Tampered product",
  IMMATURE_HARVEST: "Immature harvest", BORDER_TRADE: "Border trade", UNDERPAYMENT: "Underpayment",
  AUDIT_NON_COMPLIANCE: "Failed site audit", UNPAID_LEVY: "Levy not paid", OTHER: "Other",
};
const CASE_STATUS_LABEL = { OPEN: "Open", INVESTIGATING: "Investigating", ACTION_TAKEN: "Action taken", CLOSED: "Closed" };

// ------------------------------------------------------------------ small helpers

const $ = (sel) => document.querySelector(sel);
const cssVar = (name) => getComputedStyle(document.documentElement).getPropertyValue(name).trim();

function el(tag, attrs = {}, ...children) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (v == null || v === false) continue;
    if (k === "class") node.className = v;
    else if (k.startsWith("on")) node.addEventListener(k.slice(2), v);
    else node.setAttribute(k, v === true ? "" : v);
  }
  for (const c of children.flat()) {
    if (c == null) continue;
    node.append(c instanceof Node ? c : document.createTextNode(String(c)));
  }
  return node;
}

const SVG_NS = "http://www.w3.org/2000/svg";
function svg(tag, attrs = {}, text) {
  const node = document.createElementNS(SVG_NS, tag);
  for (const [k, v] of Object.entries(attrs)) if (v != null) node.setAttribute(k, v);
  if (text != null) node.textContent = text;
  return node;
}

const num = (v, digits = 0) => (v == null ? "–" : Number(v).toLocaleString("en-AU", { maximumFractionDigits: digits, minimumFractionDigits: 0 }));
const kina = (toea, digits = 2) => (toea == null ? "–" : "K" + (Number(toea) / 100).toLocaleString("en-AU", { minimumFractionDigits: digits, maximumFractionDigits: digits }));
const pct = (part, whole) => (whole ? Math.round((100 * part) / whole) + "%" : "–");
const dateTime = (iso) => (iso ? new Date(iso).toLocaleString("en-AU", { timeZone: PNG_TZ, dateStyle: "medium", timeStyle: "short" }) : "–");
const date = (iso) => (iso ? new Date(iso).toLocaleDateString("en-AU", { timeZone: PNG_TZ, dateStyle: "medium" }) : "–");
const monthLabel = (ym) => {
  const [y, m] = ym.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, 15)).toLocaleDateString("en-AU", { month: "short", year: "2-digit", timeZone: "UTC" });
};

async function api(path, options = {}) {
  const raw = options.body instanceof Blob || options.body instanceof ArrayBuffer;
  const res = await fetch(path, {
    credentials: "same-origin",
    headers: options.body && !raw ? { "Content-Type": "application/json" } : {},
    ...options,
  });
  if (res.status === 401 && !path.startsWith("api/auth/login")) {
    showLogin();
    throw new Error("signed out");
  }
  if (!res.ok) {
    let detail = res.statusText;
    try { detail = (await res.json()).detail || detail; } catch (_) { /* not JSON */ }
    if (Array.isArray(detail)) detail = detail.map((d) => String(d.msg).replace(/^Value error, /, "")).join("; ");
    else if (detail && typeof detail === "object" && detail.message) detail = detail.message;
    throw new Error(typeof detail === "string" ? detail : JSON.stringify(detail));
  }
  return res.status === 204 ? null : res.json();
}

function filterParams(extra = {}) {
  const p = new URLSearchParams();
  const days = $("#f-days").value;
  const province = $("#f-province").value;
  const commodity = $("#f-commodity").value;
  if (days) p.set("days", days);
  if (province) p.set("province", province);
  if (commodity) p.set("commodity", commodity);
  for (const [k, v] of Object.entries(extra)) if (v) p.set(k, v);
  return p.toString();
}

function table(columns, rows, emptyText = "Nothing yet.") {
  if (!rows.length) return el("p", { class: "empty" }, emptyText);
  return el("table", {},
    el("thead", {}, el("tr", {}, columns.map((c) => el("th", { class: c.num ? "num" : null, scope: "col" }, c.label)))),
    el("tbody", {}, rows.map((r) => el("tr", { class: r.__class || null },
      columns.map((c) => {
        const v = c.value(r);
        return el("td", { class: [c.num && "num", c.wrap && "wrap"].filter(Boolean).join(" ") || null }, v);
      })))));
}

// ------------------------------------------------------------------ tooltip

const tip = $("#tooltip");
function showTip(x, y, title, rows) {
  tip.replaceChildren(el("div", { class: "tt-title" }, title),
    ...rows.map((r) => el("div", { class: "tt-row" },
      r.color ? el("i", { style: `background:${r.color}` }) : null, el("b", {}, r.value), el("span", {}, r.label))));
  tip.hidden = false;
  const pad = 14;
  const w = tip.offsetWidth, h = tip.offsetHeight;
  tip.style.left = Math.min(window.innerWidth - w - 8, x + pad) + "px";
  tip.style.top = Math.max(8, Math.min(window.innerHeight - h - 8, y + pad)) + "px";
}
const hideTip = () => { tip.hidden = true; };

// ------------------------------------------------------------------ auth

function showLogin() {
  $("#app-view").hidden = true;
  $("#login-view").hidden = false;
}

$("#login-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const f = new FormData(e.target);
  $("#login-error").textContent = "";
  try {
    state.me = await api("api/auth/login", { method: "POST", body: JSON.stringify({ email: f.get("email"), password: f.get("password") }) });
    e.target.reset();
    await start();
  } catch (err) {
    $("#login-error").textContent = err.message;
  }
});

$("#logout").addEventListener("click", async () => {
  await api("api/auth/logout", { method: "POST" }).catch(() => {});
  state.me = null;
  showLogin();
});

// ------------------------------------------------------------------ tabs

document.querySelectorAll(".tabs button").forEach((b) => b.addEventListener("click", () => selectTab(b.dataset.tab)));

function selectTab(name) {
  state.tab = name;
  document.querySelectorAll(".tabs button").forEach((b) => b.setAttribute("aria-selected", String(b.dataset.tab === name)));
  document.querySelectorAll(".tab").forEach((s) => { s.hidden = s.id !== `tab-${name}`; });
  // The period/province/crop filters only apply to the field-data tabs.
  $(".filters").hidden = isBusiness() || isCustoms() || ["register", "returns", "phones", "staff", "settings", "finance", "clearances"].includes(name);
  loadTab();
}

// Other scripts (register.js, returns.js, enforcement.js) add their tabs here.
const tabLoaders = {};

async function loadTab() {
  document.body.classList.add("loading");
  $("#loading").textContent = "Loading…";
  try {
    if (tabLoaders[state.tab]) await tabLoaders[state.tab]();
    $("#loading").textContent = "";
  } catch (err) {
    if (err.message !== "signed out") $("#loading").textContent = "Could not load: " + err.message;
  } finally {
    document.body.classList.remove("loading");
  }
}

["#f-days", "#f-province", "#f-commodity"].forEach((s) => $(s).addEventListener("change", () => { state.mapLoaded = false; loadTab(); }));
["#price-commodity", "#price-form"].forEach((s) => $(s).addEventListener("change", () => loadPrices().catch(() => {})));
document.querySelectorAll("[data-toggle-table]").forEach((b) => b.addEventListener("click", () => {
  const which = b.dataset.toggleTable;
  const t = $(`#${which}-table`);
  t.hidden = !t.hidden;
  b.textContent = t.hidden ? "Table" : "Hide table";
}));

// ------------------------------------------------------------------ overview

function tile(label, value, ...subs) {
  return el("div", { class: "tile" }, el("div", { class: "label" }, label), el("div", { class: "value" }, value),
    subs.filter(Boolean).map((s) => el("div", { class: "sub" }, s)));
}

async function loadOverview() {
  const q = filterParams();
  const [s, grades, districts, recent, lots] = await Promise.all([
    api(`api/dashboard/summary?${q}`), api(`api/dashboard/grades?${q}`),
    api(`api/dashboard/districts?${q}`), api(`api/dashboard/recent-purchases?${q}`),
    api(`api/dashboard/recent-inspections?${q}`),
  ]);
  const f = s.farmers, pl = s.plots, v = s.visits, pu = s.purchases, ins = s.inspections, sy = s.sync;
  $("#tiles").replaceChildren(
    tile("Farmers registered", num(f.total), `${pct(f.female, f.total)} women`, `${num(f.new_in_period)} new in period`),
    tile("Plots", num(pl.total), `${num(pl.area_ha, 1)} ha · ${num(pl.vines)} vines`, `${pct(pl.with_gps, pl.total)} with GPS, ${num(pl.with_boundary)} walked`),
    tile("Extension", num(v.farm_visits + v.trainings), `${num(v.farm_visits)} farm visits · ${num(v.trainings)} trainings`,
      v.attendees ? `${num(v.attendees)} trained, ${pct(v.attendees_female, v.attendees)} women` : "No group trainings"),
    tile("Purchases recorded", `${num(pu.kg, 0)} kg`, `${kina(pu.value_toea, 0)} paid · ${num(pu.total)} purchases`,
      `Average ${kina(pu.avg_price_toea_per_kg)}/kg · ${num(pu.buyers)} buyers`),
    tile("Lots inspected", num(ins.total), `${num(ins.kg, 0)} kg · ${pct(ins.rejected, ins.total)} rejected`,
      `${num(ins.overridden)} grades changed from the app's suggestion`),
    syncTile(sy),
    registerTile(s.register),
  );

  renderGrades(grades.rows);
  $("#district-table").replaceChildren(table([
    { label: "Province", value: (r) => r.province }, { label: "District", value: (r) => r.district },
    { label: "Farmers", num: true, value: (r) => num(r.farmers) }, { label: "Women", num: true, value: (r) => pct(r.female_farmers, r.farmers) },
    { label: "Plots", num: true, value: (r) => num(r.plots) }, { label: "Area (ha)", num: true, value: (r) => num(r.area_ha, 1) },
    { label: "Bought (kg)", num: true, value: (r) => num(r.purchased_kg, 1) }, { label: "Paid", num: true, value: (r) => kina(r.purchased_toea, 0) },
    { label: "Lots inspected", num: true, value: (r) => num(r.inspections) },
  ], districts.rows, "No farmers registered yet."));
  $("#purchase-table").replaceChildren(table([
    { label: "Date", value: (r) => date(r.purchase_date) }, { label: "Buyer", value: (r) => r.buyer_name },
    { label: "Licence", value: (r) => r.buyer_licence_no || "–" }, { label: "Seller", value: (r) => r.seller_name },
    { label: "Crop", value: (r) => `${COMMODITY_LABEL[r.commodity] || r.commodity}, ${(FORM_LABEL[r.form] || r.form).toLowerCase()}` },
    { label: "Grade", value: (r) => GRADE_LABEL[r.grade || "UNGRADED"] }, { label: "kg", num: true, value: (r) => num(r.quantity_kg, 2) },
    { label: "Per kg", num: true, value: (r) => kina(r.price_per_kg_toea) }, { label: "Total", num: true, value: (r) => kina(r.total_toea) },
    { label: "Place", value: (r) => r.location_name || "–" }, { label: "Officer", value: (r) => r.officer },
    { label: "Receipt", value: (r) => (r.receipt_photo ? photoLink(r.receipt_photo, "Photo") : "–") },
  ], recent.rows, "No purchases in this period."));
  $("#inspection-table").replaceChildren(table([
    { label: "Date", value: (r) => date(r.inspection_date) }, { label: "Lot", value: (r) => r.lot_code },
    { label: "Seller", value: (r) => r.seller_name || "–" },
    { label: "Crop", value: (r) => `${COMMODITY_LABEL[r.commodity] || r.commodity}, ${(FORM_LABEL[r.form] || r.form).toLowerCase()}` },
    { label: "kg", num: true, value: (r) => num(r.weight_kg, 1) },
    { label: "Moisture", num: true, value: (r) => (r.moisture_pct == null ? "–" : num(r.moisture_pct, 1) + "%") },
    { label: "Grade", value: (r) => GRADE_LABEL[r.grade] + (r.suggested_grade && r.suggested_grade !== r.grade ? ` (app said ${GRADE_LABEL[r.suggested_grade]})` : "") },
    { label: "Photos", value: (r) => photoLinks(r.photos, r.photos_taken) },
    { label: "Inspector", value: (r) => r.officer },
  ], lots.rows, "No inspections in this period."));
  await loadPrices();
}

function syncTile(sy) {
  const conflicts = sy.open_conflicts
    ? el("span", { class: "warn" }, `${num(sy.open_conflicts)} upload conflicts to review`)
    : "No upload conflicts";
  return tile("Phones uploading", num(sy.devices), `${num(sy.officers)} officers · last upload ${sy.last_upload ? dateTime(sy.last_upload) : "never"}`,
    `${num(sy.photos)} photos received`, el("span", {}, conflicts));
}

function registerTile(r) {
  const cases = r.open_cases ? el("span", { class: "warn" }, `${num(r.open_cases)} open compliance cases`) : "No open compliance cases";
  return tile("Licences in force", num(r.active_licences), `${num(r.businesses)} businesses registered`,
    `${num(r.expiring_60_days)} expire within 60 days · ${num(r.applications)} applications waiting`, el("span", {}, cases));
}

// Photos open in a new tab; the server only serves ones that finished uploading.
function photoLink(name, label) {
  return el("a", { href: `api/photos/${encodeURIComponent(name)}`, target: "_blank", rel: "noopener" }, label);
}
function photoLinks(names, taken) {
  const parts = [];
  (names || []).forEach((n, i) => { if (i) parts.push(" "); parts.push(photoLink(n, `${i + 1}`)); });
  const waiting = (taken == null ? 0 : taken) - (names || []).length;
  if (waiting > 0) parts.push(` ${waiting} still on phone`);
  return parts.length ? el("span", {}, parts) : "–";
}

// ------------------------------------------------------------------ price chart (lines, one per grade)

async function loadPrices() {
  const commodity = $("#price-commodity").value || "VANILLA";
  const form = $("#price-form").value;
  const p = new URLSearchParams({ commodity, form });
  if ($("#f-province").value) p.set("province", $("#f-province").value);
  if ($("#f-days").value) p.set("days", $("#f-days").value);
  const data = await api(`api/dashboard/prices?${p}`);
  renderPrices(data.rows);
}

function niceMax(v) {
  if (v <= 0) return 1;
  const mag = 10 ** Math.floor(Math.log10(v));
  return [1, 2, 2.5, 5, 10].map((m) => m * mag).find((m) => m >= v);
}

function renderPrices(rows) {
  const host = $("#price-chart");
  const months = [...new Set(rows.map((r) => r.month))].sort();
  const grades = GRADE_ORDER.filter((g) => rows.some((r) => r.grade === g));
  $("#price-table").replaceChildren(table([
    { label: "Month", value: (r) => monthLabel(r.month) }, { label: "Grade", value: (r) => GRADE_LABEL[r.grade] },
    { label: "Price per kg", num: true, value: (r) => kina(r.price_toea_per_kg) }, { label: "kg bought", num: true, value: (r) => num(r.kg, 1) },
    { label: "Purchases", num: true, value: (r) => num(r.purchases) },
  ], rows, "No purchases."));
  if (!rows.length) { host.replaceChildren(el("p", { class: "empty" }, "No purchases of this crop and state in the period.")); return; }

  const W = 640, H = 260, m = { t: 12, r: 78, b: 28, l: 52 };
  const iw = W - m.l - m.r, ih = H - m.t - m.b;
  const yMax = niceMax(Math.max(...rows.map((r) => r.price_toea_per_kg / 100)) * 1.05);
  const x = (i) => m.l + (months.length === 1 ? iw / 2 : (i * iw) / (months.length - 1));
  const y = (k) => m.t + ih - (k / yMax) * ih;
  const value = (g, mo) => rows.find((r) => r.grade === g && r.month === mo);

  const root = svg("svg", { viewBox: `0 0 ${W} ${H}`, role: "img", "aria-label": "Farm-gate price per kilogram by grade and month" });
  const axis = svg("g", { class: "axis" });
  for (let i = 0; i <= 4; i++) {
    const k = (yMax * i) / 4;
    axis.append(svg("line", { class: i === 0 ? "baseline" : "gridline", x1: m.l, x2: m.l + iw, y1: y(k), y2: y(k) }));
    axis.append(svg("text", { x: m.l - 8, y: y(k) + 4, "text-anchor": "end" }, "K" + num(k, k < 10 ? 1 : 0)));
  }
  const step = Math.ceil(months.length / 8);
  months.forEach((mo, i) => { if (i % step === 0) axis.append(svg("text", { x: x(i), y: H - 8, "text-anchor": "middle" }, monthLabel(mo))); });
  root.append(axis);

  const ends = [];
  for (const g of grades) {
    const color = cssVar(SERIES[g]);
    const pts = months.map((mo, i) => { const r = value(g, mo); return r ? [x(i), y(r.price_toea_per_kg / 100)] : null; });
    // Break the line where a grade had no purchases that month instead of drawing across the gap.
    let d = "", pen = false;
    for (const p of pts) { if (!p) { pen = false; continue; } d += (pen ? "L" : "M") + p[0].toFixed(1) + " " + p[1].toFixed(1); pen = true; }
    if (d) root.append(svg("path", { class: "series-line", d, stroke: color }));
    pts.forEach((p) => { if (p) root.append(svg("circle", { class: "series-dot", cx: p[0], cy: p[1], r: 4, fill: color })); });
    const last = pts.filter(Boolean).pop();
    if (last) ends.push({ g, y: last[1], x: last[0] });
  }
  // Direct labels at line ends, nudged apart so they never collide.
  ends.sort((a, b) => a.y - b.y);
  for (let i = 1; i < ends.length; i++) if (ends[i].y - ends[i - 1].y < 13) ends[i].y = ends[i - 1].y + 13;
  ends.forEach((e) => root.append(svg("text", { class: "direct-label", x: m.l + iw + 8, y: e.y + 4 }, GRADE_LABEL[e.g])));

  // Crosshair: snaps to the nearest month and lists every grade there.
  const cross = svg("line", { class: "crosshair", y1: m.t, y2: m.t + ih, visibility: "hidden" });
  const hit = svg("rect", { x: m.l - 10, y: m.t, width: iw + 20, height: ih, fill: "transparent", tabindex: 0,
    "aria-label": "Price chart: use left and right arrow keys to read each month" });
  root.append(cross, hit);
  let focusIdx = months.length - 1;
  const showAt = (i, cx, cy) => {
    focusIdx = i;
    cross.setAttribute("x1", x(i)); cross.setAttribute("x2", x(i)); cross.setAttribute("visibility", "visible");
    const items = grades.map((g) => ({ g, r: value(g, months[i]) })).filter((it) => it.r);
    showTip(cx, cy, monthLabel(months[i]), items.map(({ g, r }) => ({
      color: cssVar(SERIES[g]), value: kina(r.price_toea_per_kg), label: `${GRADE_LABEL[g]} · ${num(r.kg, 1)} kg`,
    })));
  };
  hit.addEventListener("pointermove", (ev) => {
    const box = root.getBoundingClientRect();
    const px = ((ev.clientX - box.left) / box.width) * W;
    const i = months.length === 1 ? 0 : Math.max(0, Math.min(months.length - 1, Math.round(((px - m.l) / iw) * (months.length - 1))));
    showAt(i, ev.clientX, ev.clientY);
  });
  const hide = () => { cross.setAttribute("visibility", "hidden"); hideTip(); };
  hit.addEventListener("pointerleave", hide);
  hit.addEventListener("blur", hide);
  hit.addEventListener("keydown", (ev) => {
    if (ev.key !== "ArrowLeft" && ev.key !== "ArrowRight") return;
    ev.preventDefault();
    const i = Math.max(0, Math.min(months.length - 1, focusIdx + (ev.key === "ArrowRight" ? 1 : -1)));
    const box = root.getBoundingClientRect();
    showAt(i, box.left + (x(i) / W) * box.width, box.top + 20);
  });

  const legend = el("div", { class: "legend", "aria-hidden": "true" },
    grades.map((g) => el("span", { class: "key" }, el("i", { style: `background:${cssVar(SERIES[g])}` }), GRADE_LABEL[g])));
  host.replaceChildren(legend, root);
}

// ------------------------------------------------------------------ grade chart (horizontal bars, one series)

function renderGrades(rows) {
  const host = $("#grade-chart");
  const total = rows.reduce((s, r) => s + r.lots, 0);
  $("#grade-table").replaceChildren(table([
    { label: "Grade", value: (r) => GRADE_LABEL[r.grade] }, { label: "Lots", num: true, value: (r) => num(r.lots) },
    { label: "Share", num: true, value: (r) => pct(r.lots, total) }, { label: "kg", num: true, value: (r) => num(r.kg, 1) },
    { label: "Avg moisture", num: true, value: (r) => (r.avg_moisture_pct == null ? "–" : num(r.avg_moisture_pct, 1) + "%") },
    { label: "Avg length", num: true, value: (r) => (r.avg_length_cm == null ? "–" : num(r.avg_length_cm, 1) + " cm") },
    { label: "Changed from suggestion", num: true, value: (r) => num(r.overridden) },
  ], rows, "No inspections."));
  if (!rows.length) { host.replaceChildren(el("p", { class: "empty" }, "No lots inspected in the period.")); return; }

  const W = 640, rowH = 34, m = { t: 6, r: 150, b: 6, l: 90 };
  const H = m.t + m.b + rows.length * rowH;
  const iw = W - m.l - m.r;
  const max = Math.max(...rows.map((r) => r.lots));
  const root = svg("svg", { viewBox: `0 0 ${W} ${H}`, role: "img", "aria-label": "Lots inspected by grade" });
  root.append(svg("line", { class: "baseline", x1: m.l, x2: m.l, y1: m.t, y2: H - m.b }));
  rows.forEach((r, i) => {
    const y0 = m.t + i * rowH + 7, bh = rowH - 14;
    const w = Math.max(2, (r.lots / max) * iw);
    root.append(svg("text", { class: "cat-label", x: m.l - 10, y: y0 + bh / 2 + 4, "text-anchor": "end" }, GRADE_LABEL[r.grade]));
    // Hit target spans the whole row, bigger than the bar itself.
    const hitRect = svg("rect", { class: "bar-hit", x: m.l, y: y0 - 6, width: iw + m.r, height: bh + 12, tabindex: 0,
      "aria-label": `${GRADE_LABEL[r.grade]}: ${r.lots} lots` });
    // Square at the baseline, 4px rounded at the data end.
    const rr = Math.min(4, w / 2);
    const d = `M${m.l} ${y0}h${w - rr}a${rr} ${rr} 0 0 1 ${rr} ${rr}v${bh - 2 * rr}a${rr} ${rr} 0 0 1 -${rr} ${rr}h-${w - rr}z`;
    const bar = svg("path", { class: "bar", d });
    root.append(bar, svg("text", { class: "bar-label", x: m.l + w + 8, y: y0 + bh / 2 + 4 }, `${num(r.lots)} lots · ${pct(r.lots, total)}`));
    root.append(hitRect); // on top, so the whole row answers the pointer
    const show = (cx, cy) => bar.classList.add("hover") || showTip(cx, cy, GRADE_LABEL[r.grade], [
      { value: num(r.lots), label: "lots" }, { value: num(r.kg, 1), label: "kg" },
      { value: r.avg_moisture_pct == null ? "–" : num(r.avg_moisture_pct, 1) + "%", label: "average moisture" },
      { value: num(r.overridden), label: "changed from app suggestion" },
    ]);
    hitRect.addEventListener("pointermove", (ev) => show(ev.clientX, ev.clientY));
    const hide = () => { bar.classList.remove("hover"); hideTip(); };
    hitRect.addEventListener("pointerleave", hide);
    hitRect.addEventListener("focus", () => { const b = hitRect.getBoundingClientRect(); show(b.left + 40, b.top); });
    hitRect.addEventListener("blur", hide);
  });
  host.replaceChildren(root);
}

// ------------------------------------------------------------------ map

async function loadMap() {
  if (!state.map) {
    state.map = L.map("map", { preferCanvas: true }).setView([-3.7, 143.0], 7); // East and West Sepik
    L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
      maxZoom: 19, attribution: "© OpenStreetMap contributors",
    }).addTo(state.map);
  }
  setTimeout(() => state.map.invalidateSize(), 0);
  if (state.mapLoaded) return;
  const days = $("#f-days").value;
  const [fc, cases] = await Promise.all([api(`api/dashboard/map?${filterParams()}`),
    api(`api/cases/map${days ? "?days=" + days : ""}`)]);
  fc.features.push(...cases.features);
  if (state.mapLayer) { state.mapLayer.remove(); state.mapControl.remove(); }
  const plotColor = cssVar("--series-1"), buyColor = cssVar("--series-2"), caseColor = cssVar("--series-5"), ring = cssVar("--surface-1");
  const layerOf = (name) => L.geoJSON({ type: "FeatureCollection", features: fc.features.filter((f) => f.properties.layer === name) }, {
    style: () => ({ color: plotColor, weight: 2, fillOpacity: 0.15 }),
    pointToLayer: (f, latlng) => L.circleMarker(latlng, {
      radius: 6, weight: 2, color: ring, fillOpacity: 0.95,
      fillColor: name === "purchase" ? buyColor : name === "case" ? caseColor : plotColor,
    }),
    onEachFeature: (f, layer) => layer.bindPopup(() => popupFor(f.properties)),
  });
  const plots = L.featureGroup([layerOf("boundary"), layerOf("plot")]);
  const buys = layerOf("purchase");
  const caseLayer = layerOf("case");
  state.mapLayer = L.featureGroup([plots, buys, caseLayer]).addTo(state.map);
  state.mapControl = L.control.layers(null, { "Plots": plots, "Purchases": buys, "Compliance cases": caseLayer },
    { collapsed: false }).addTo(state.map);
  // Toggling a layer off removes it from the group on the map, not from mapLayer bookkeeping.
  const bounds = state.mapLayer.getBounds();
  if (bounds.isValid()) state.map.fitBounds(bounds.pad(0.2), { maxZoom: 13 });
  state.mapLoaded = true;
}

function popupFor(p) {
  const line = (label, value) => el("div", {}, el("b", {}, label + ": "), value == null ? "–" : String(value));
  if (p.layer === "case") {
    return el("div", {}, el("strong", {}, CASE_TYPE_LABEL[p.case_type] || p.case_type),
      line("Date", date(p.case_date)), line("Business", p.business_name), line("Place", p.location_name),
      line("Status", CASE_STATUS_LABEL[p.status] || p.status));
  }
  if (p.layer === "purchase") {
    return el("div", {}, el("strong", {}, "Purchase"),
      line("Date", date(p.purchase_date)), line("Buyer", p.buyer_name), line("Seller", p.seller_name),
      line("Crop", `${COMMODITY_LABEL[p.commodity] || p.commodity}, ${(FORM_LABEL[p.form] || p.form).toLowerCase()}`),
      line("Grade", GRADE_LABEL[p.grade || "UNGRADED"]), line("Quantity", `${num(p.quantity_kg, 2)} kg at ${kina(p.price_per_kg_toea)}/kg`),
      line("Place", p.location_name));
  }
  return el("div", {}, el("strong", {}, p.name || "Plot"),
    line("Farmer", p.farmer), line("Village", p.village), line("District", p.district),
    line("Crop", COMMODITY_LABEL[p.commodity] || p.commodity),
    p.area_ha != null ? line("Area", `${num(p.area_ha, 2)} ha`) : null,
    p.vine_count != null ? line("Vines", num(p.vine_count)) : null);
}

// ------------------------------------------------------------------ phones and conflicts

const isAdmin = () => state.me && state.me.role === "ADMIN";
const isRegistry = () => state.me && (state.me.role === "ADMIN" || state.me.role === "REGISTRY");
/* Spice Inspectors also follow up compliance cases (server: auth.can_review_cases). */
const canReviewCases = () => isRegistry() || (state.me && state.me.role === "INSPECTOR");
/* An exporter, buyer or processor login: sees its own business only. */
const isBusiness = () => state.me && BUSINESS_ROLES.includes(state.me.role);
const areaText = (a) => (a.district ? `${a.province} / ${a.district}` : a.province);

async function loadPhones() {
  const [devices, conflicts] = await Promise.all([api("api/admin/devices"), api("api/admin/conflicts")]);
  $("#device-table").replaceChildren(table([
    { label: "Phone", value: (r) => r.label }, { label: "Install ID", value: (r) => r.id.slice(0, 8) },
    { label: "Connected", value: (r) => date(r.enrolled_at) }, { label: "Last upload", value: (r) => dateTime(r.last_seen_at) },
    { label: "Officers", num: true, value: (r) => num(r.officers) }, { label: "Open conflicts", num: true, value: (r) => num(r.open_conflicts) },
    { label: "Downloads farmers for", wrap: true, value: (r) => el("span", {},
      r.areas.length ? r.areas.map(areaText).join("; ") : el("span", { class: "muted" }, "No areas"),
      isAdmin() && !r.revoked_at ? el("button", { class: "link", onclick: () => editAreas(r) }, "Change") : null) },
    { label: "Last download", value: (r) => dateTime(r.last_pull_at) },
    { label: "", value: (r) => (r.revoked_at ? `Revoked ${date(r.revoked_at)}` : isAdmin()
      ? el("button", { class: "danger", onclick: () => revoke(r) }, "Revoke") : "") },
  ], devices.map((d) => ({ ...d, __class: d.revoked_at ? "revoked" : null })), "No phones connected yet."));

  $("#conflict-table").replaceChildren(table([
    { label: "Received", value: (r) => dateTime(r.received_at) }, { label: "Phone", value: (r) => r.device_label || r.device_id.slice(0, 8) },
    { label: "Record", value: (r) => `${TABLE_LABEL[r.table_name] || r.table_name} ${r.record_id.slice(0, 8)}` },
    { label: "Name", value: (r) => r.incoming.full_name || r.incoming.name || r.incoming.lot_code || r.incoming.seller_name || "–" },
    { label: "Problem", value: (r) => ({ STALE_VERSION: "Older copy", COMPETING_EDIT: "Two different edits", INVALID: "Not valid" })[r.kind] || r.kind },
    { label: "Detail", wrap: true, value: (r) => r.detail },
    { label: "", value: (r) => (isAdmin() ? el("button", { class: "link", onclick: () => resolve(r) }, "Mark reviewed") : "") },
  ], conflicts, "No open conflicts."));
}

// One area per line: "East Sepik" for a whole province, "East Sepik / Wewak" for one district.
function editAreas(device) {
  const dlg = $("#areas-dialog");
  const form = dlg.querySelector("form");
  dlg.querySelector(".dlg-title").textContent = `Areas for ${device.label}`;
  form.areas.value = device.areas.map(areaText).join("\n");
  $("#areas-error").textContent = "";
  form.onsubmit = async (e) => {
    e.preventDefault();
    if (e.submitter && e.submitter.value === "cancel") { dlg.close(); return; }
    const areas = form.areas.value.split("\n").map((l) => l.trim()).filter(Boolean).map((l) => {
      const [province, district] = l.split("/").map((x) => x.trim());
      return { province, district: district || null };
    });
    try {
      await api(`api/admin/devices/${encodeURIComponent(device.id)}/areas`, { method: "PUT", body: JSON.stringify({ areas }) });
      dlg.close();
      loadPhones();
    } catch (err) { $("#areas-error").textContent = err.message; }
  };
  dlg.showModal();
}

async function revoke(device) {
  if (!window.confirm(`Stop "${device.label}" from uploading? It will need a new code to connect again.`)) return;
  await api(`api/admin/devices/${encodeURIComponent(device.id)}/revoke`, { method: "POST" });
  loadPhones();
}

async function resolve(conflict) {
  await api(`api/admin/conflicts/${conflict.id}/resolve`, { method: "POST" });
  loadPhones();
}

$("#code-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const label = new FormData(e.target).get("label");
  const out = $("#code-result");
  try {
    const r = await api("api/admin/enrollment-codes", { method: "POST", body: JSON.stringify({ label }) });
    out.replaceChildren(el("div", { class: "muted small" }, `Code for ${r.label}. Shown once; expires ${dateTime(r.expires_at)}.`),
      el("div", { class: "code" }, r.code), el("div", { class: "muted small" }, `Server address: ${location.origin}${location.pathname.replace(/\/$/, "")}`));
    out.hidden = false;
    e.target.reset();
  } catch (err) {
    out.replaceChildren(el("p", { class: "error" }, err.message));
    out.hidden = false;
  }
});

// ------------------------------------------------------------------ staff

async function loadStaff() {
  const [staff, businesses] = await Promise.all([api("api/admin/staff"), api("api/register/businesses")]);
  $("#staff-table").replaceChildren(table([
    { label: "Name", value: (r) => r.display_name }, { label: "Email", value: (r) => r.email },
    { label: "Role", value: (r) => ROLE_LABEL[r.role] || r.role }, { label: "Business", value: (r) => r.business_name || "–" },
    { label: "Status", value: (r) => (r.active ? "Active" : "Deactivated") }, { label: "Added", value: (r) => date(r.created_at) },
    { label: "", value: (r) => (r.active ? el("span", {},
      el("button", { class: "link", onclick: () => setPassword(r) }, "Set password"),
      r.id !== state.me.id ? el("button", { class: "danger", onclick: () => deactivate(r) }, "Deactivate") : null) : "") },
  ], staff));
  $("#staff-business").replaceChildren(
    el("option", { value: "" }, businesses.length ? "Choose the business" : "Register the business first"),
    ...businesses.map((b) => el("option", { value: b.id }, b.name)));
}

$("#staff-form").elements.role.addEventListener("change", (e) => {
  $("#staff-business-label").hidden = !BUSINESS_ROLES.includes(e.target.value);
});

async function setPassword(user) {
  const pw = window.prompt(`New temporary password for ${user.display_name} (at least 10 characters). They will be signed out.`);
  if (!pw) return;
  try {
    await api(`api/admin/staff/${user.id}/password`, { method: "POST", body: JSON.stringify({ password: pw }) });
    $("#staff-msg").textContent = `Password changed for ${user.email}. Give it to them in person.`;
  } catch (err) { $("#staff-msg").textContent = err.message; }
}

async function deactivate(user) {
  if (!window.confirm(`Deactivate ${user.display_name}? They will be signed out.`)) return;
  await api(`api/admin/staff/${user.id}/deactivate`, { method: "POST" });
  loadStaff();
}

$("#staff-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const f = Object.fromEntries(new FormData(e.target));
  if (!BUSINESS_ROLES.includes(f.role)) delete f.business_id;
  try {
    await api("api/admin/staff", { method: "POST", body: JSON.stringify(f) });
    $("#staff-msg").textContent = `Added ${f.email}. Give them the temporary password in person.`;
    e.target.reset();
    $("#staff-business-label").hidden = true;
    loadStaff();
  } catch (err) {
    $("#staff-msg").textContent = err.message;
  }
});

Object.assign(tabLoaders, { overview: loadOverview, map: loadMap, phones: loadPhones, staff: loadStaff });

// ------------------------------------------------------------------ reference data

async function loadReference() {
  try {
    state.reference = await api("api/reference");
    for (const c of state.reference.commodities) COMMODITY_LABEL[c.code] = c.name;
  } catch (_) { /* keep the fallback names */ }
}

/* [[code, name]] of active commodities, for pickers; regulatedOnly for licences, levies and the fund. */
function commodityOptions(regulatedOnly = false) {
  const list = state.reference.commodities.filter((c) => c.active && (!regulatedOnly || c.regulated));
  return list.length ? list.map((c) => [c.code, c.name])
    : Object.entries(COMMODITY_LABEL).filter(([code]) => !regulatedOnly || code !== "OTHER");
}

// ------------------------------------------------------------------ start

async function start() {
  $("#login-view").hidden = true;
  $("#app-view").hidden = false;
  $("#user-name").textContent = state.me.display_name + (state.me.business_name ? ` (${state.me.business_name})` : "");
  document.querySelectorAll("[data-admin]").forEach((n) => { n.hidden = !isAdmin(); });
  document.querySelectorAll("[data-registry]").forEach((n) => { n.hidden = !isRegistry(); });
  document.querySelectorAll("[data-finance]").forEach((n) => { n.hidden = !isFinance(); });
  // A Customs login checks clearances and sees nothing else.
  if (isCustoms()) {
    document.querySelectorAll(".tabs button").forEach((b) => { b.hidden = b.dataset.tab !== "clearances"; });
    selectTab("clearances");
    return;
  }
  state.features = await api("api/auth/features");
  await loadReference();
  document.querySelectorAll("[data-levy]").forEach((n) => { n.hidden = !state.features.levy_enabled; });
  // A business login (exporter, buyer, processor) sees its own export returns and clearances only.
  document.querySelectorAll(".tabs button").forEach((b) => {
    b.hidden = isBusiness() ? !["returns", "clearances"].includes(b.dataset.tab) : b.hasAttribute("data-admin") && !isAdmin();
  });
  if (isBusiness()) { selectTab("returns"); return; }
  const f = await api("api/dashboard/filters");
  const fill = (sel, values, labels, keepFirst) => {
    const s = $(sel);
    const first = keepFirst ? [s.options[0]] : [];
    s.replaceChildren(...first, ...values.map((v) => el("option", { value: v }, labels ? labels[v] || v : v)));
  };
  fill("#f-province", f.provinces, null, true);
  fill("#f-commodity", f.commodities, COMMODITY_LABEL, true);
  fill("#price-commodity", f.commodities.length ? f.commodities : ["VANILLA"], COMMODITY_LABEL, false);
  if (f.commodities.includes("VANILLA")) $("#price-commodity").value = "VANILLA";
  selectTab("overview");
}

// Runs once every script has loaded, so register.js, returns.js and enforcement.js have added their tabs.
window.addEventListener("DOMContentLoaded", async () => {
  try {
    state.me = await api("api/auth/me");
  } catch (_) {
    showLogin();
    return;
  }
  await start().catch((err) => { $("#loading").textContent = "Could not load: " + err.message; });
});
