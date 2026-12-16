/* Export returns tab (plan module 7). Board staff see every exporter for a month; an exporter's
 * own login sees and submits only its business's returns. Uses helpers from app.js and register.js. */
"use strict";

const RETURN_STATUS = {
  DRAFT: ["Draft", "warn"], SUBMITTED: ["Submitted", ""], ACCEPTED: ["Accepted", "ok"], QUERIED: ["Queried", "bad"],
  MISSING: ["Not started", "bad"],
};
const returnBadge = (s) => badge(...(RETURN_STATUS[s] || [s, ""]));
const DOC_KIND = { INVOICE: "Invoice", PHYTO: "Phytosanitary certificate", TRANSPORT: "Airway bill / bill of lading",
  ORIGIN: "Certificate of origin", OTHER: "Other" };
const CHECK_HELP = {
  NO_LOTS: "Name the inspection lot codes shipped, from the inspector's lot tags.",
};

function previousMonth() {
  const d = new Date(Date.now() + 10 * 3600 * 1000); // PNG time
  d.setUTCDate(1);
  d.setUTCMonth(d.getUTCMonth() - 1);
  return d.toISOString().slice(0, 7);
}

async function loadReturns() {
  const month = $("#ret-month");
  if (!month.value) month.value = previousMonth();
  $("#return-detail").hidden = true;
  $("#returns-list-card").hidden = false;
  $("#ret-new").hidden = !(isBusiness() || isRegistry());
  if (isBusiness()) return loadExporterReturns();
  return loadBoardReturns();
}

async function loadExporterReturns() {
  $("#returns-title").textContent = `Export returns for ${state.me.business_name}`;
  $("#returns-help").textContent = "Each month, list every shipment with its invoice, NAQIA phytosanitary certificate, airway bill or bill of lading, and the inspection lot codes shipped. Attach scans, then submit. If nothing was exported, submit a nil return.";
  $("#returns-summary").replaceChildren();
  const rows = await api("api/returns");
  $("#returns-table").replaceChildren(table([
    { label: "Month", value: (r) => monthLabel(r.period) }, { label: "Status", value: (r) => returnBadge(r.status) },
    { label: "Shipments", num: true, value: (r) => (r.nil_return ? "Nil" : num(r.consignments)) },
    { label: "kg", num: true, value: (r) => num(r.kg, 1) },
    { label: "Board's note", wrap: true, value: (r) => r.review_note || "" },
    { label: "", value: (r) => el("button", { class: "link", onclick: () => openReturn(r.id) }, "Open") },
  ], rows, "No returns yet. Choose the month and press Start a return."));
}

async function loadBoardReturns() {
  const period = $("#ret-month").value;
  $("#returns-title").textContent = "Monthly export returns";
  const ov = await api(`api/returns/overview/${period}`);
  $("#returns-help").textContent = `Every exporter licensed during ${monthLabel(period)}. Returns are due by ${date(ov.due_on)}` +
    " (the due day is a setting until the Board confirms it). Inspected kg counts only the lots each return names, excluding rejects.";
  const inCount = ov.exporters.filter((r) => r.status === "SUBMITTED" || r.status === "ACCEPTED").length;
  const late = ov.exporters.filter((r) => r.late).length;
  const declared = ov.declared_by_crop.reduce((s, r) => s + r.declared_kg, 0);
  $("#returns-summary").replaceChildren(
    tile("Returns in", `${num(inCount)} of ${num(ov.exporters.length)}`, late ? el("span", { class: "warn" }, `${num(late)} late`) : "None late"),
    tile("Declared exports", `${num(declared, 0)} kg`, ov.declared_by_crop.map((r) => `${COMMODITY_LABEL[r.commodity] || r.commodity} ${num(r.declared_kg, 0)} kg`).join(" · ") || "Nothing declared yet"),
    tile("Recorded in the field this month", `${num(ov.field_records.inspected_kg, 0)} kg`, "passed inspection",
      `${num(ov.field_records.purchased_kg, 0)} kg bought from farmers`),
    ov.levy ? tile("Export levy on returns", kina(ov.levy.amount_toea, 0),
      `${num(ov.levy.kg, 0)} kg declared${ov.levy.problems ? `; ${ov.levy.problems} line(s) with no rate` : ""}`) : null,
  );
  $("#returns-table").replaceChildren(table([
    { label: "Exporter", value: (r) => el("button", { class: "link", onclick: () => openBusiness(r.business_id) }, r.business_name) },
    { label: "Status", value: (r) => el("span", {}, returnBadge(r.status || "MISSING"), r.late ? badge("Late", "bad") : null) },
    { label: "", value: (r) => (r.nil_return ? "Nil return" : "") },
    { label: "Declared kg", num: true, value: (r) => (r.return_id ? num(r.declared_kg, 1) : "–") },
    { label: "Inspected kg of lots named", num: true, value: (r) => (r.return_id ? num(r.inspected_kg, 1) : "–") },
    { label: "Submitted", value: (r) => dateTime(r.submitted_at) },
    { label: "", value: (r) => (r.return_id
      ? el("button", { class: "link", onclick: () => openReturn(r.return_id) }, "Open")
      : isRegistry() ? el("button", { class: "link", onclick: () => startReturn(r.business_id) }, "Enter paper return") : "") },
  ], ov.exporters, "No exporter held a licence that month."));
}

$("#ret-month").addEventListener("change", () => loadTab());
$("#ret-new").addEventListener("click", async () => {
  if (isBusiness()) return startReturn(null);
  const exporters = await api("api/register/businesses?kind=EXPORTER");
  openForm("Enter a paper return", [
    { name: "business_id", label: "Exporter", type: "select", required: true,
      options: [["", "Choose"], ...exporters.map((b) => [b.id, b.name])] },
    { name: "period", label: "Month", type: "month", required: true, value: $("#ret-month").value },
  ], async (v) => {
    const r = await api("api/returns", { method: "POST", body: JSON.stringify(v) });
    openReturn(r.id);
  }, "Start");
});

async function startReturn(businessId) {
  const body = { period: $("#ret-month").value };
  if (businessId) body.business_id = businessId;
  try {
    const r = await api("api/returns", { method: "POST", body: JSON.stringify(body) });
    openReturn(r.id);
  } catch (err) {
    $("#returns-help").textContent = err.message;
  }
}

// ------------------------------------------------------------------ one return

const LINE_FIELDS = [
  ["ship_date", "Ship date", "date"], ["commodity", "Crop", "commodity"], ["form", "State", "form"],
  ["grade", "Grade", "grade"], ["quantity_kg", "kg", "number"], ["fob_kina", "FOB value (K)", "number"],
  ["destination_country", "Destination", "text"], ["invoice_no", "Invoice no.", "text"],
  ["phyto_cert_no", "Phyto cert no.", "text"], ["transport_doc_no", "AWB / B/L no.", "text"],
  ["origin_cert_no", "Origin cert no.", "text"], ["lot_codes", "Lot codes (comma separated)", "lots"],
];

function lineInput(field, type, value) {
  if (type === "commodity" || type === "form" || type === "grade") {
    const labels = type === "commodity" ? COMMODITY_LABEL : type === "form" ? FORM_LABEL : { "": "–", A: "A", B: "B", C: "C", D: "D" };
    const s = el("select", { "data-f": field }, Object.entries(labels).map(([v, l]) => el("option", { value: v }, l)));
    s.value = value == null ? "" : value;
    return s;
  }
  const i = el("input", { "data-f": field, type: type === "lots" ? "text" : type, step: type === "number" ? "any" : null,
    class: type === "lots" ? "lots" : null, maxlength: type === "text" || type === "lots" ? 2000 : null });
  i.value = value == null ? "" : value;
  return i;
}

function lineRow(c) {
  const v = { ...c, fob_kina: c.fob_value_toea == null ? "" : c.fob_value_toea / 100, lot_codes: (c.lot_codes || []).join(", ") };
  const tr = el("tr", {}, LINE_FIELDS.map(([f, , t]) => el("td", {}, lineInput(f, t, v[f]))),
    el("td", {}, el("button", { class: "link", type: "button", onclick: () => tr.remove() }, "Remove")));
  return tr;
}

function readLines(tbody) {
  return [...tbody.querySelectorAll("tr")].map((tr) => {
    const get = (f) => tr.querySelector(`[data-f="${f}"]`).value.trim();
    return {
      ship_date: get("ship_date"), commodity: get("commodity"), form: get("form"), grade: get("grade") || null,
      quantity_kg: Number(get("quantity_kg")), fob_value_toea: get("fob_kina") === "" ? null : Math.round(Number(get("fob_kina")) * 100),
      destination_country: get("destination_country"), invoice_no: get("invoice_no"),
      phyto_cert_no: get("phyto_cert_no") || null, transport_doc_no: get("transport_doc_no") || null,
      origin_cert_no: get("origin_cert_no") || null,
      lot_codes: get("lot_codes").split(/[\s,;]+/).filter(Boolean),
    };
  });
}

async function openReturn(id) {
  const r = await api(`api/returns/${id}`);
  const host = $("#return-detail");
  $("#returns-list-card").hidden = true;
  host.hidden = false;
  const rec = r.reconciliation;
  const msg = el("p", { class: "error", role: "alert" });
  const fact = (label, value) => el("span", {}, el("span", { class: "muted" }, label + " "), el("b", {}, value));

  const head = el("header", { class: "card-head" },
    el("h2", {}, `${r.business_name}: ${monthLabel(r.period)} `, returnBadge(r.status)),
    el("div", { class: "card-tools" }, el("button", { class: "link", onclick: () => loadTab() }, "Back to the list")));

  const note = r.review_note ? el("div", { class: "note" }, el("b", {}, r.status === "QUERIED" ? "Query from the Board: " : "Board's note: "), r.review_note) : null;
  const facts = el("div", { class: "facts" },
    fact("Due", date(r.due_on)), fact("Declared", `${num(rec.declared_kg, 1)} kg`),
    fact("Lots named weigh", `${num(rec.inspected_kg_of_named_lots, 1)} kg`),
    isBusiness() ? null : fact("Officers logged purchases under its licences", `${num(rec.purchases_recorded_kg, 1)} kg`),
    fact("Export licence", rec.export_licence_no || "none on record"),
    r.submitted_at ? fact("Submitted", dateTime(r.submitted_at)) : null);
  // Export levy at the Board's rates on each ship date. It is collected at export clearance.
  const levy = r.levy ? el("div", {}, el("div", { class: "facts" }, fact("Export levy on these shipments", kina(r.levy.amount_toea)),
    el("span", { class: "muted small" }, "Collected at export clearance, before shipping.")),
    r.levy.problems.length ? el("ul", { class: "small" }, r.levy.problems.map((p) => el("li", {}, `Line ${p.line || "?"}: ${p.message}`))) : null) : null;
  const checks = el("div", {}, el("h3", {}, "Checks against field records"),
    rec.checks.length
      ? el("ul", { class: "checks" }, rec.checks.map((c) => el("li", {}, c.line ? `Shipment ${c.line}: ` : "", c.message,
        CHECK_HELP[c.code] && isBusiness() ? el("span", { class: "muted" }, ` ${CHECK_HELP[c.code]}`) : null)))
      : el("ul", { class: "checks" }, el("li", { class: "ok" }, r.nil_return ? "Nil return." : "No problems found.")));

  // Shipments
  let shipments;
  if (r.editable) {
    const tbody = el("tbody", {}, r.consignments.map(lineRow));
    const nil = el("input", { type: "checkbox", checked: r.nil_return });
    const save = async () => {
      msg.textContent = "";
      const body = { nil_return: nil.checked, consignments: nil.checked ? [] : readLines(tbody) };
      try {
        await api(`api/returns/${id}`, { method: "PUT", body: JSON.stringify(body) });
        await openReturn(id);
        return true;
      } catch (err) { msg.textContent = err.message; return false; }
    };
    shipments = el("div", {},
      el("h3", {}, "Shipments"),
      el("label", { class: "small" }, nil, " Nothing was exported this month (nil return)"),
      el("div", { class: "table-wrap" }, el("table", { class: "lines" },
        el("thead", {}, el("tr", {}, LINE_FIELDS.map(([, l]) => el("th", {}, l)), el("th", {}))), tbody)),
      el("div", { class: "actions-row" },
        el("button", { class: "link", onclick: () => tbody.append(lineRow({ commodity: "VANILLA", form: "CURED", ship_date: `${r.period}-01` })) }, "Add a shipment"),
        el("button", { class: "primary", onclick: save }, "Save"),
        el("button", { class: "primary", onclick: async () => {
          if (!(await save())) return;
          try { await api(`api/returns/${id}/submit`, { method: "POST" }); openReturn(id); } catch (err) { msg.textContent = err.message; }
        } }, "Save and submit to the Board")));
  } else {
    shipments = el("div", {}, el("h3", {}, "Shipments"), r.nil_return ? el("p", {}, "Nil return: nothing exported.") : table([
      { label: "#", value: (c) => c.__n }, { label: "Ship date", value: (c) => date(c.ship_date) },
      { label: "Crop", value: (c) => `${COMMODITY_LABEL[c.commodity] || c.commodity}, ${(FORM_LABEL[c.form] || c.form).toLowerCase()}` },
      { label: "Grade", value: (c) => c.grade || "–" }, { label: "kg", num: true, value: (c) => num(c.quantity_kg, 1) },
      { label: "Lots weigh", num: true, value: (c) => num(c.inspected_kg, 1) },
      { label: "FOB", num: true, value: (c) => kina(c.fob_value_toea, 0) }, { label: "To", value: (c) => c.destination_country },
      { label: "Invoice", value: (c) => c.invoice_no }, { label: "Phyto cert", value: (c) => c.phyto_cert_no || "–" },
      { label: "AWB / B/L", value: (c) => c.transport_doc_no || "–" }, { label: "Origin cert", value: (c) => c.origin_cert_no || "–" },
      { label: "Lots", wrap: true, value: (c) => c.lot_codes.join(", ") || "–" },
    ], r.consignments.map((c, i) => ({ ...c, __n: i + 1 })))); // numbered to match "Shipment N" in the checks
  }

  // Documents
  const docTable = table([
    { label: "Document", value: (d) => el("a", { href: `api/returns/${id}/documents/${d.id}` }, d.filename) },
    { label: "Kind", value: (d) => DOC_KIND[d.kind] }, { label: "Size", num: true, value: (d) => `${num(d.size_bytes / 1024, 0)} KB` },
    { label: "Added", value: (d) => dateTime(d.uploaded_at) },
    { label: "", value: (d) => (r.editable ? el("button", { class: "link", onclick: async () => {
      await api(`api/returns/${id}/documents/${d.id}`, { method: "DELETE" }); openReturn(id);
    } }, "Remove") : "") },
  ], r.documents, "No documents attached.");
  let upload = null;
  if (r.editable) {
    const kind = el("select", {}, Object.entries(DOC_KIND).map(([v, l]) => el("option", { value: v }, l)));
    const file = el("input", { type: "file", accept: "application/pdf,image/jpeg,image/png" });
    upload = el("div", { class: "actions-row" }, kind, file, el("button", { class: "link", onclick: async () => {
      msg.textContent = "";
      const f = file.files[0];
      if (!f) { msg.textContent = "Choose a PDF, JPEG or PNG first"; return; }
      if (f.size > 8 * 1024 * 1024) { msg.textContent = "Files must be under 8 MB"; return; }
      try {
        await api(`api/returns/${id}/documents?kind=${kind.value}&filename=${encodeURIComponent(f.name)}`, { method: "POST", body: f });
        openReturn(id);
      } catch (err) { msg.textContent = err.message; }
    } }, "Attach"));
  }

  // Board review
  let review = null;
  if (r.status === "SUBMITTED" && isRegistry()) {
    const text = el("textarea", { rows: 2, placeholder: "Note for the exporter (needed to send it back)" });
    const decide = async (decision) => {
      try {
        await api(`api/returns/${id}/review`, { method: "POST", body: JSON.stringify({ decision, note: text.value }) });
        openReturn(id);
      } catch (err) { msg.textContent = err.message; }
    };
    review = el("div", {}, el("h3", {}, "Review"), text, el("div", { class: "actions-row" },
      el("button", { class: "primary", onclick: () => decide("ACCEPTED") }, "Accept"),
      el("button", { class: "danger", onclick: () => decide("QUERIED") }, "Send back with a query")));
  }

  host.replaceChildren(...[head, note, facts, levy, checks, shipments, el("h3", {}, "Documents"), docTable, upload, review, msg]
    .filter(Boolean));
  host.scrollIntoView({ block: "start" });
}

tabLoaders.returns = loadReturns;
