/* Finance and Clearances tabs: levy rates, the Spice Stabilization Fund (one ring-fenced account
 * per spice), grower bounties, export clearances and the Customs check.
 * Uses helpers from app.js and register.js (openForm, badge, toToea, kinaInput). */
"use strict";

const isFinance = () => state.me && (state.me.role === "ADMIN" || state.me.role === "FINANCE");
const isCustoms = () => state.me && state.me.role === "CUSTOMS";

const MARKET = { FAVOURABLE: ["Favourable: levy collected", "ok"], DEPRESSED: ["Depressed: bounties payable", "bad"], NORMAL: ["Normal", ""] };
const BOUNTY_STATUS = { ASSESSED: ["Assessed", "warn"], APPROVED: ["Approved", "warn"], PAID: ["Paid", "ok"], REJECTED: ["Rejected", ""] };
const CLEARANCE_STATUS = {
  READY: ["Ready to issue", "warn"], CLEARED: ["Cleared", "ok"], AWAITING_PAYMENT: ["Export levy unpaid", "warn"],
  PROHIBITED: ["Prohibited export", "bad"], BLOCKED: ["Blocked", "bad"], CANCELLED: ["Cancelled", ""],
};
const clearanceBadge = (s) => badge(...(CLEARANCE_STATUS[s] || [s, ""]));
const rateText = (r) => (r.basis === "PCT_FOB" ? `${num(r.rate, 2)}% of FOB` : `${kina(r.rate)} / kg`);
const regulatedOptions = () => commodityOptions(true);
const crop = (c) => COMMODITY_LABEL[c] || c;

// ------------------------------------------------------------------ Finance tab

async function loadFinance() {
  const [fund, rates, bounties] = await Promise.all([
    api("api/finance/fund"), api("api/finance/levy-rates"), api(`api/finance/bounties?${$("#bounty-filter").value ? `status=${$("#bounty-filter").value}` : ""}`),
  ]);
  const fin = isFinance();
  $("#fund-table").replaceChildren(table([
    { label: "Spice", value: (a) => el("span", {}, crop(a.commodity), a.active ? null : badge("Closed", "warn")) },
    { label: "Market", value: (a) => (a.market ? badge(...MARKET[a.market]) : el("span", { class: "muted" }, "No price")) },
    { label: "Reference price", value: (a) => (a.price_toea_per_kg == null ? "–" : `${kina(a.price_toea_per_kg)}/kg (${a.period})`) },
    { label: "Levy trigger", value: (a) => (a.levy_trigger_toea_per_kg == null ? "Always" : `≥ ${kina(a.levy_trigger_toea_per_kg)}`) },
    { label: "Bounty floor", wrap: true, value: (a) => (a.bounty_floor_toea_per_kg == null ? "None"
      : `< ${kina(a.bounty_floor_toea_per_kg)}: ${num(a.bounty_share_pct, 1)}% of gap${a.bounty_cap_toea_per_kg != null ? `, max ${kina(a.bounty_cap_toea_per_kg)}` : ""}`) },
    { label: "Levies in", num: true, value: (a) => kina(a.levies_toea, 0) },
    { label: "Bounties paid", num: true, value: (a) => kina(a.bounties_toea, 0) },
    { label: "Balance", num: true, value: (a) => el("b", {}, kina(a.balance_toea)) },
    { label: "Claims pending", num: true, value: (a) => (a.pending_bounties_toea ? kina(a.pending_bounties_toea, 0) : "–") },
    { label: "", value: (a) => el("span", {},
      el("button", { class: "link", onclick: () => showLedger(a.commodity) }, "Ledger"),
      fin ? el("button", { class: "link", onclick: () => priceForm(a.commodity) }, "Set price") : null,
      fin ? el("button", { class: "link", onclick: () => bandForm(a) }, "Price band") : null,
      isAdmin() ? el("button", { class: "link", onclick: () => adjustForm(a.commodity) }, "Adjust") : null) },
  ], fund, "No accounts."));

  $("#levy-table").replaceChildren(table([
    { label: "Spice", value: (r) => crop(r.commodity) }, { label: "Levy", value: (r) => (r.kind === "EXPORT" ? "Export levy" : "Stabilization levy") },
    { label: "Grade", value: (r) => r.grade || "All grades" }, { label: "Rate", value: rateText },
    { label: "From", value: (r) => date(r.effective_from) }, { label: "To", value: (r) => (r.effective_to ? date(r.effective_to) : "Open") },
    { label: "Note", wrap: true, value: (r) => r.note || "" },
    { label: "", value: (r) => (fin ? el("button", { class: "link", onclick: () => rateForm(r) }, "Edit") : "") },
  ], rates, "No levy rates yet. Until the Board sets them, no levy is charged or shown."));

  $("#bounty-table").replaceChildren(table([
    { label: "Assessed", value: (b) => date(b.assessed_at) }, { label: "Grower", wrap: true,
      value: (b) => el("span", {}, b.grower_name, b.village ? el("div", { class: "muted small" }, `${b.village}, ${b.district}`) : null) },
    { label: "Spice", value: (b) => crop(b.commodity) }, { label: "Month", value: (b) => b.period },
    { label: "kg", num: true, value: (b) => num(b.quantity_kg, 1) },
    { label: "Price / floor", value: (b) => `${kina(b.market_price_toea)} / ${kina(b.floor_toea)}` },
    { label: "Bounty", num: true, value: (b) => el("span", {}, el("b", {}, kina(b.amount_toea)), el("div", { class: "muted small" }, `${kina(b.rate_toea_per_kg)}/kg`)) },
    { label: "Status", value: (b) => el("span", {}, badge(...BOUNTY_STATUS[b.status]), b.payment_ref ? ` ${b.payment_ref}` : "") },
    { label: "", value: (b) => (!fin ? "" : el("span", {},
      b.status === "ASSESSED" ? el("button", { class: "link", onclick: () => bountyAction(b, "approve") }, "Approve") : null,
      b.status === "APPROVED" ? el("button", { class: "link", onclick: () => payBounty(b) }, "Pay") : null,
      ["ASSESSED", "APPROVED"].includes(b.status) ? el("button", { class: "link", onclick: () => bountyAction(b, "reject") }, "Reject") : null)) },
  ], bounties, "No bounty claims."));
}

function rateForm(r) {
  openForm(r ? "Edit levy rate" : "Add a levy rate", [
    { name: "kind", label: "Levy", type: "select", value: r ? r.kind : "EXPORT", options: [["EXPORT", "Export levy"], ["STABILIZATION", "Stabilization levy"]] },
    { name: "commodity", label: "Spice", type: "select", value: r && r.commodity, options: regulatedOptions() },
    { name: "grade", label: "Grade", value: r && r.grade, hint: "Leave empty for every grade, or e.g. A" },
    { name: "basis", label: "Charged", type: "select", value: r ? r.basis : "PER_KG", options: [["PER_KG", "Per kg"], ["PCT_FOB", "% of FOB value"]] },
    { name: "rate", label: "Rate", type: "number", step: "0.0001", required: true,
      value: r ? (r.basis === "PER_KG" ? r.rate / 100 : r.rate) : null, hint: "Kina per kg, or percent" },
    { name: "effective_from", label: "In force from", type: "date", required: true, value: r ? r.effective_from : new Date().toISOString().slice(0, 10) },
    { name: "effective_to", label: "Until (last day)", type: "date", value: r && r.effective_to },
    { name: "note", label: "Note (e.g. Board decision no.)", value: r && r.note, full: true },
  ], async (v) => {
    const body = { ...v, grade: v.grade ? v.grade.toUpperCase() : null,
      rate: v.basis === "PER_KG" ? Math.round(Number(v.rate) * 10000) / 100 : Number(v.rate) };
    await api(r ? `api/finance/levy-rates/${r.id}` : "api/finance/levy-rates", { method: r ? "PUT" : "POST", body: JSON.stringify(body) });
    loadFinance();
  });
}

function bandForm(a) {
  openForm(`Price band for ${crop(a.commodity)}`, [
    { name: "levy_trigger", label: "Collect stabilization levy at or above (K/kg)", type: "number", step: "0.01",
      value: kinaInput(a.levy_trigger_toea_per_kg), hint: "Empty: whenever a stabilization rate is set" },
    { name: "bounty_floor", label: "Pay bounties below (K/kg)", type: "number", step: "0.01", value: kinaInput(a.bounty_floor_toea_per_kg) },
    { name: "bounty_share_pct", label: "Bounty: share of the gap (%)", type: "number", step: "0.1", value: a.bounty_share_pct },
    { name: "bounty_cap", label: "Bounty cap (K/kg)", type: "number", step: "0.01", value: kinaInput(a.bounty_cap_toea_per_kg) },
    { name: "active", label: "Account open", type: "select", value: String(a.active), options: [["true", "Yes"], ["false", "No"]] },
  ], async (v) => {
    await api(`api/finance/fund/${a.commodity}`, { method: "PUT", body: JSON.stringify({
      active: v.active === "true", levy_trigger_toea_per_kg: toToea(v.levy_trigger), bounty_floor_toea_per_kg: toToea(v.bounty_floor),
      bounty_share_pct: Number(v.bounty_share_pct ?? 50), bounty_cap_toea_per_kg: toToea(v.bounty_cap) }) });
    loadFinance();
  });
}

function priceForm(commodity) {
  openForm(`Reference price for ${crop(commodity)}`, [
    { name: "period", label: "Month", type: "month", required: true, value: new Date().toISOString().slice(0, 7) },
    { name: "price", label: "Price (K/kg)", type: "number", step: "0.01", required: true },
    { name: "source", label: "Source", hint: "e.g. Board market survey" },
  ], async (v) => {
    await api(`api/finance/prices/${commodity}/${v.period}`, { method: "PUT",
      body: JSON.stringify({ price_toea_per_kg: toToea(v.price), source: v.source }) });
    loadFinance();
  });
}

function adjustForm(commodity) {
  openForm(`Adjust the ${crop(commodity)} account`, [
    { name: "amount", label: "Amount (K, negative to take out)", type: "number", step: "0.01", required: true },
    { name: "note", label: "Reason", required: true, full: true, hint: "e.g. Opening balance from Board accounts" },
  ], async (v) => {
    await api(`api/finance/fund/${commodity}/adjustments`, { method: "POST", body: JSON.stringify({ amount_toea: toToea(v.amount), note: v.note }) });
    loadFinance();
  });
}

async function showLedger(commodity) {
  const t = await api(`api/finance/fund/${commodity}/transactions`);
  const dlg = $("#business-dialog");
  dlg.querySelector(".dlg-title").textContent = `${crop(commodity)} account: ${kina(t.balance_toea)}`;
  dlg.querySelector(".dlg-body").replaceChildren(
    el("p", { class: "muted small" }, "This account only. Levies on other spices never reach it, and its bounties are never paid from them."),
    table([
      { label: "When", value: (r) => dateTime(r.created_at) },
      { label: "What", value: (r) => ({ LEVY: "Stabilization levy", BOUNTY: "Bounty paid", ADJUSTMENT: "Adjustment" })[r.kind] },
      { label: "Amount", num: true, value: (r) => el("span", { class: r.amount_toea < 0 ? "neg" : null }, kina(r.amount_toea)) },
      { label: "Detail", wrap: true, value: (r) => r.note || "" }, { label: "By", value: (r) => r.by || "–" },
    ], t.transactions, "No transactions yet."));
  if (!dlg.open) dlg.showModal();
}

function assessBountyForm() {
  openForm("Assess a grower bounty", [
    { name: "commodity", label: "Spice", type: "select", options: regulatedOptions() },
    { name: "period", label: "Month", type: "month", required: true, value: new Date().toISOString().slice(0, 7) },
    { name: "grower_name", label: "Grower name", required: true },
    { name: "farmer_id", label: "Farmer ID (from the phone, optional)" },
    { name: "quantity_kg", label: "Quantity sold (kg)", type: "number", step: "0.1", required: true },
    { name: "note", label: "Evidence (receipts, buyer)", full: true },
  ], async (v) => {
    await api("api/finance/bounties", { method: "POST", body: JSON.stringify({ ...v, quantity_kg: Number(v.quantity_kg) }) });
    loadFinance();
  }, "Assess");
}

async function bountyAction(b, action) {
  const note = window.prompt(`${action === "approve" ? "Approve" : "Reject"} the bounty for ${b.grower_name}? Note (optional):`, "");
  if (note === null) return;
  try {
    await api(`api/finance/bounties/${b.id}/${action}`, { method: "POST", body: JSON.stringify({ note: note || null }) });
  } catch (err) { window.alert(err.message); }
  loadFinance();
}

async function payBounty(b) {
  const ref = window.prompt(`Pay ${kina(b.amount_toea)} to ${b.grower_name} from the ${crop(b.commodity)} account. Payment reference:`);
  if (!ref) return;
  try {
    await api(`api/finance/bounties/${b.id}/pay`, { method: "POST", body: JSON.stringify({ payment_ref: ref }) });
  } catch (err) { window.alert(err.message); }
  loadFinance();
}

$("#levy-add").addEventListener("click", () => rateForm(null));
$("#bounty-add").addEventListener("click", assessBountyForm);
$("#bounty-filter").addEventListener("change", () => loadTab());
tabLoaders.finance = loadFinance;

// ------------------------------------------------------------------ Clearances tab

async function loadClearances() {
  $("#clearance-list-card").hidden = isCustoms();
  $("#verify-card").hidden = isBusiness();   // the Customs check is for Customs and Board staff
  $("#clearance-detail").hidden = true;
  if (isCustoms()) return;
  $("#clearance-add").hidden = !(isBusiness() || isRegistry() || isFinance());
  const s = $("#clearance-filter").value;
  const rows = await api(`api/clearances${s ? `?status=${s}` : ""}`);
  $("#clearance-table").replaceChildren(table([
    { label: "Applied", value: (c) => date(c.created_at) }, { label: "Exporter", value: (c) => c.business_name },
    { label: "Invoice", value: (c) => c.invoice_no }, { label: "Ship date", value: (c) => date(c.ship_date) },
    { label: "To", value: (c) => c.destination_country },
    { label: "Spices", wrap: true, value: (c) => (c.commodities || []).map(crop).join(", ") }, { label: "kg", num: true, value: (c) => num(c.kg, 1) },
    { label: "Export levy", num: true, value: (c) => kina(c.export_levy_toea) },
    { label: "Stabilization", num: true, value: (c) => kina(c.stabilization_levy_toea) },
    { label: "Status", value: (c) => el("span", {}, clearanceBadge(c.status), c.clearance_no ? el("div", { class: "small" }, c.clearance_no) : null) },
    { label: "", value: (c) => el("button", { class: "link", onclick: () => openClearance(c.id) }, "Open") },
  ], rows, "No clearance applications."));
}

async function openClearance(id) {
  const c = await api(`api/clearances/${id}`);
  const host = $("#clearance-detail");
  const fin = isFinance();
  const open = c.stored_status === "APPLIED";
  const paid = (k) => c.payments.find((p) => p.kind === k);
  const levyRow = (kind, label, total, due) => el("div", {}, el("span", { class: "muted" }, `${label}: `), el("b", {}, kina(total)), " ",
    total === 0 ? badge("None due") : paid(kind) ? badge(`Paid, receipt ${paid(kind).receipt_no}`, "ok") : badge("Unpaid", kind === "STABILIZATION" ? "bad" : "warn"),
    fin && open && due > 0 ? el("button", { class: "link", onclick: () => paymentForm(c, kind, due) }, "Record payment") : null);
  const stabNote = (ln) => {
    const s = (c.assessment.lines || []).find((x) => x.line_no === ln.line_no);
    if (!s || !s.regulated) return "Not regulated";
    if (!s.stabilization) return "–";
    return s.stabilization.collected ? kina(ln.stabilization_levy_toea)
      : ({ PRICE_BELOW_TRIGGER: "Not collected (price below trigger)", NO_PRICE: "Not collected (no reference price)",
        NO_RATE: "Not collected (no rate)", ACCOUNT_CLOSED: "Not collected (account closed)" })[s.stabilization.reason] || "Not collected";
  };
  host.replaceChildren(
    el("header", { class: "card-head" }, el("h2", {}, `${c.business_name}: invoice ${c.invoice_no}`),
      el("div", { class: "card-tools" }, el("button", { class: "link", onclick: () => { host.hidden = true; } }, "Close"))),
    el("div", { class: "facts" }, clearanceBadge(c.status), c.clearance_no ? el("b", {}, c.clearance_no) : null,
      el("span", {}, el("span", { class: "muted" }, "Ship "), date(c.ship_date)), el("span", {}, el("span", { class: "muted" }, "To "), c.destination_country),
      el("span", {}, el("span", { class: "muted" }, "Export licence "), c.licence_no || "none")),
    c.prohibited_export ? el("p", { class: "error" }, "Stabilization levy unpaid: this shipment is a prohibited export under the Customs Act 1951 until it is paid.") : null,
    ...[c.reasons.filter((r) => r.code !== "STABILIZATION_UNPAID")].filter((rs) => rs.length)
      .map((rs) => el("ul", { class: "small" }, rs.map((r) => el("li", {}, r.message)))),
    levyRow("EXPORT", "Export levy", c.export_levy_toea, c.export_levy_due_toea),
    levyRow("STABILIZATION", "Stabilization levy", c.stabilization_levy_toea, c.stabilization_levy_due_toea),
    table([
      { label: "#", value: (l) => l.line_no }, { label: "Spice", value: (l) => crop(l.commodity) }, { label: "Grade", value: (l) => l.grade || "–" },
      { label: "kg", num: true, value: (l) => num(l.quantity_kg, 1) }, { label: "FOB", num: true, value: (l) => kina(l.fob_value_toea, 0) },
      { label: "Export levy", num: true, value: (l) => kina(l.export_levy_toea) }, { label: "Stabilization", value: stabNote },
      { label: "Lots", wrap: true, value: (l) => l.lot_codes.join(", ") || "–" },
    ], c.lines),
    el("div", { class: "actions-row" },
      fin && c.status === "READY" ? el("button", { class: "primary", onclick: () => issueClearance(c) }, "Issue clearance") : null,
      open && !c.payments.length ? el("button", { class: "link", onclick: () => reassess(c) }, "Reassess with current rates") : null,
      open && !c.payments.length ? el("button", { class: "danger", onclick: () => cancelClearance(c) }, "Cancel application") : null),
  );
  host.hidden = false;
  host.scrollIntoView({ behavior: "smooth" });
}

function applyForm() {
  const lineFields = [1, 2, 3].flatMap((i) => [
    { name: `c${i}`, label: `Line ${i}: spice`, type: "select", options: [["", i === 1 ? "Choose" : "(none)"], ...commodityOptions(false)] },
    { name: `g${i}`, label: `Line ${i}: grade` },
    { name: `kg${i}`, label: `Line ${i}: kg`, type: "number", step: "0.1" },
    { name: `fob${i}`, label: `Line ${i}: FOB value (K)`, type: "number", step: "0.01" },
    { name: `lots${i}`, label: `Line ${i}: lot codes`, hint: "comma separated", full: true },
  ]);
  const pick = isBusiness() ? [] : [{ name: "business_id", label: "Exporter", type: "select", options: state.clearanceBusinesses || [] }];
  openForm("Apply for export clearance", [
    ...pick,
    { name: "invoice_no", label: "Invoice no.", required: true },
    { name: "destination_country", label: "Destination country", required: true },
    { name: "ship_date", label: "Planned ship date", type: "date", required: true },
    ...lineFields,
  ], async (v) => {
    const lines = [1, 2, 3].filter((i) => v[`c${i}`] && v[`kg${i}`]).map((i) => ({
      commodity: v[`c${i}`], grade: v[`g${i}`] ? v[`g${i}`].toUpperCase() : null, quantity_kg: Number(v[`kg${i}`]),
      fob_value_toea: toToea(v[`fob${i}`]), lot_codes: (v[`lots${i}`] || "").split(",").map((x) => x.trim()).filter(Boolean) }));
    if (!lines.length) throw new Error("Enter at least one line with a spice and kg");
    const r = await api("api/clearances", { method: "POST", body: JSON.stringify({
      business_id: v.business_id, invoice_no: v.invoice_no, destination_country: v.destination_country, ship_date: v.ship_date, lines }) });
    await loadClearances();
    openClearance(r.id);
  }, "Apply");
}

function paymentForm(c, kind, due) {
  openForm(`${kind === "EXPORT" ? "Export" : "Stabilization"} levy received`, [
    { name: "amount", label: "Amount (K)", type: "number", step: "0.01", required: true, value: kinaInput(due), hint: "Paid in full" },
    { name: "receipt_no", label: "Board receipt no.", required: true },
    { name: "paid_on", label: "Paid on", type: "date", required: true, value: new Date().toISOString().slice(0, 10) },
  ], async (v) => {
    await api(`api/clearances/${c.id}/payments`, { method: "POST", body: JSON.stringify({ kind, amount_toea: toToea(v.amount), receipt_no: v.receipt_no, paid_on: v.paid_on }) });
    loadClearances();
    openClearance(c.id);
  });
}

async function issueClearance(c) {
  if (!window.confirm(`Issue the export clearance for invoice ${c.invoice_no}?`)) return;
  try {
    const r = await api(`api/clearances/${c.id}/issue`, { method: "POST" });
    window.alert(`Clearance ${r.clearance_no} issued.`);
  } catch (err) { window.alert(err.message); }
  loadClearances();
  openClearance(c.id);
}

async function reassess(c) {
  await api(`api/clearances/${c.id}/reassess`, { method: "POST" });
  loadClearances();
  openClearance(c.id);
}

async function cancelClearance(c) {
  const note = window.prompt("Why is this application cancelled?");
  if (!note) return;
  try { await api(`api/clearances/${c.id}/cancel`, { method: "POST", body: JSON.stringify({ note }) }); } catch (err) { window.alert(err.message); }
  loadClearances();
}

$("#verify-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const q = e.target.elements.q.value.trim();
  if (!q) return;
  const param = /^EC-/i.test(q) ? "clearance_no" : "invoice_no";
  const out = $("#verify-result");
  try {
    const rows = await api(`api/clearances/verify?${param}=${encodeURIComponent(q)}`);
    out.replaceChildren(...(rows.length ? rows.map((v) => el("div", { class: `verify ${v.may_export ? "ok" : "bad"}` },
      el("h3", {}, v.may_export ? `${v.clearance_no}: cleared to export` : v.prohibited_export ? "PROHIBITED EXPORT: stabilization levy unpaid" : "NOT CLEARED"),
      el("div", { class: "facts" }, el("span", {}, el("span", { class: "muted" }, "Exporter "), v.exporter),
        el("span", {}, el("span", { class: "muted" }, "Licence "), v.licence_no || "none"), el("span", {}, el("span", { class: "muted" }, "Invoice "), v.invoice_no),
        el("span", {}, el("span", { class: "muted" }, "To "), v.destination_country), el("span", {}, el("span", { class: "muted" }, "Ship "), date(v.ship_date))),
      el("p", { class: "small" }, v.lines.map((l) => `${crop(l.commodity)} ${l.grade || ""} ${num(l.quantity_kg, 1)} kg`).join("; ")),
      el("p", { class: "small" }, `Export levy ${v.export_levy_paid ? "paid" : "NOT paid"}; stabilization levy ${v.stabilization_levy_paid ? "paid" : "NOT paid"}.`),
      v.reasons.length ? el("ul", { class: "small" }, v.reasons.map((r) => el("li", {}, r))) : null))
      : [el("p", { class: "error" }, "No clearance found. Without a Board clearance the shipment must not be exported.")]));
  } catch (err) { out.replaceChildren(el("p", { class: "error" }, err.message)); }
  out.hidden = false;
});

$("#clearance-add").addEventListener("click", async () => {
  if (!isBusiness()) {
    const list = await api("api/register/businesses?kind=EXPORTER");
    state.clearanceBusinesses = list.map((b) => [b.id, b.name]);
  }
  applyForm();
});
$("#clearance-filter").addEventListener("change", () => loadTab());
tabLoaders.clearances = loadClearances;
