/* Enforcement tab (plan module 8): compliance cases reported from phones, the office follow-up,
 * Spice Inspectors' site audits, and purchases by buyers without a valid licence.
 * Uses helpers from app.js and register.js. */
"use strict";

const AUDIT_STAGE_LABEL = {
  PRODUCTION_DRYING: "Production and drying", HANDLING_GRADING: "Handling and grading", PACKING: "Packing",
  STORAGE: "Storage", TRANSPORT: "Transport",
};
const AUDIT_OUTCOME_LABEL = { COMPLIANT: "Compliant", MINOR_ISSUES: "Minor issues", NON_COMPLIANT: "Non-compliant" };
const AUDIT_CHECK_LABEL = {
  LICENCE_DISPLAYED: "Licence shown", RECORDS_KEPT: "Purchase records", HARVEST_MATURE: "Mature harvest only",
  DRYING_RAISED_SURFACE: "Raised drying surface", DRYING_COVERED_FROM_RAIN: "Drying covered from rain",
  GRADING_STANDARD_USED: "Board grade standard", NO_MIXED_GRADES: "Grades not mixed", CLEAN_HANDLING_AREA: "Clean handling area",
  CLEAN_PACKAGING: "Clean packaging", LOTS_LABELLED: "Lots labelled", WEIGHTS_VERIFIED: "Scales checked",
  STORAGE_OFF_GROUND: "Stored off the ground", STORAGE_DRY_VENTILATED: "Dry, ventilated store", PEST_CONTROL: "No pests or mould",
  TRANSPORT_COVERED: "Load covered", TRANSPORT_DOCUMENTS: "Movement papers", NO_MIXED_LOADS: "No fuel or chemicals in load",
};

const auditBadge = (outcome) => badge(AUDIT_OUTCOME_LABEL[outcome] || outcome,
  { COMPLIANT: "ok", MINOR_ISSUES: "warn", NON_COMPLIANT: "bad" }[outcome]);

function auditTable(rows, empty) {
  return table([
    { label: "Date", value: (r) => date(r.audit_date) },
    { label: "Business", wrap: true, value: (r) => el("span", {}, r.business_name,
      r.licence_no ? el("div", { class: "muted small" }, `licence ${r.licence_no}`) : null,
      r.licence_no && !r.registered_business ? el("div", { class: "muted small" }, "Licence number not in the register") : null) },
    { label: "Stage", value: (r) => AUDIT_STAGE_LABEL[r.stage] || r.stage },
    { label: "Spice", value: (r) => (r.commodity ? COMMODITY_LABEL[r.commodity] || r.commodity : "–") },
    { label: "Result", value: (r) => auditBadge(r.outcome) },
    { label: "Failed checks", wrap: true, value: (r) => (r.failed_checks.length
      ? r.failed_checks.map((c) => AUDIT_CHECK_LABEL[c] || c).join(", ") : "None") },
    { label: "Findings", wrap: true, value: (r) => el("span", {}, r.findings || "–",
      r.corrective_action ? el("div", { class: "muted small" }, `To fix: ${r.corrective_action}`) : null) },
    { label: "Follow-up", value: (r) => el("span", {}, r.follow_up_date ? date(r.follow_up_date) : "–",
      r.case_status ? el("div", { class: "small" }, `Case: ${CASE_STATUS_LABEL[r.case_status] || r.case_status}`) : null) },
    { label: "Inspector", value: (r) => r.officer },
  ], rows, empty);
}

async function loadEnforcement() {
  const open = $("#case-filter").value === "open";
  const days = $("#f-days").value;
  const p = new URLSearchParams();
  if (open) p.set("open_only", "true");
  if (days) p.set("days", days);
  const auditParams = new URLSearchParams();
  if (days) auditParams.set("days", days);
  if ($("#audit-filter").value) auditParams.set("outcome", $("#audit-filter").value);
  const [cases, unlicensed, audits] = await Promise.all([
    api(`api/cases?${p}`), api(`api/register/unlicensed-purchases?days=${days || 3660}`), api(`api/cases/audits?${auditParams}`),
  ]);
  $("#audit-table").replaceChildren(auditTable(audits, "No site audits in the period."));
  const statusKind = { OPEN: "bad", INVESTIGATING: "warn", ACTION_TAKEN: "warn", CLOSED: "ok" };
  $("#case-table").replaceChildren(table([
    { label: "Date", value: (r) => date(r.case_date) },
    { label: "Type", value: (r) => CASE_TYPE_LABEL[r.case_type] || r.case_type },
    { label: "Business / people", wrap: true, value: (r) => el("span", {},
      [r.business_name, r.licence_no ? `licence ${r.licence_no}` : null].filter(Boolean).join(", ") || "–",
      r.registered_business ? el("div", { class: "muted small" }, `Licence belongs to ${r.registered_business}`)
        : r.licence_no ? el("div", { class: "muted small" }, "Licence number not in the register") : null,
      r.people_involved ? el("div", { class: "muted small" }, r.people_involved) : null) },
    { label: "What happened", wrap: true, value: (r) => el("span", {}, r.description,
      r.quantity_kg ? ` (${num(r.quantity_kg, 1)} kg ${COMMODITY_LABEL[r.commodity] || ""})` : "",
      r.action_taken ? el("div", { class: "muted small" }, `Officer's action: ${r.action_taken}`) : null) },
    { label: "Place", value: (r) => r.location_name || (r.latitude != null ? `${num(r.latitude, 4)}, ${num(r.longitude, 4)}` : "–") },
    { label: "Photos", value: (r) => photoLinks(r.uploaded_photos, r.photos.length) },
    { label: "Officer", value: (r) => r.officer },
    { label: "Follow-up", wrap: true, value: (r) => el("span", {}, badge(CASE_STATUS_LABEL[r.status], statusKind[r.status]),
      r.assigned_to ? ` ${r.assigned_to}` : "", r.review_note ? el("div", { class: "muted small" }, r.review_note) : null) },
    { label: "", value: (r) => (canReviewCases() ? el("button", { class: "link", onclick: () => reviewCase(r) }, "Update") : "") },
  ], cases, open ? "No open cases." : "No cases reported."));

  const REASON = { NO_NUMBER: "No licence number given", UNKNOWN_NUMBER: "Number not in the register",
    SUSPENDED_OR_REVOKED: "Licence suspended or revoked", NOT_VALID_ON_DATE: "Not in force on the day" };
  $("#unlicensed-table").replaceChildren(table([
    { label: "Buyer", value: (r) => r.buyer_name }, { label: "Licence typed", value: (r) => r.licence_no || "–" },
    { label: "Problem", value: (r) => REASON[r.reason] || r.reason },
    { label: "Purchases", num: true, value: (r) => num(r.purchases) }, { label: "kg", num: true, value: (r) => num(r.kg, 1) },
    { label: "Paid", num: true, value: (r) => kina(r.value_toea, 0) }, { label: "Last", value: (r) => date(r.last_purchase) },
    { label: "Where", wrap: true, value: (r) => (r.places || []).join(", ") || "–" },
  ], unlicensed.rows, "Every purchase in the period names a licence in force."));
}

function reviewCase(c) {
  openForm(`${CASE_TYPE_LABEL[c.case_type]}, ${date(c.case_date)}`, [
    { name: "status", label: "Status", type: "select", value: c.status, options: Object.entries(CASE_STATUS_LABEL) },
    { name: "assigned_to", label: "Who is handling it", value: c.assigned_to },
    { name: "note", label: "Office notes", type: "textarea", value: c.review_note },
  ], async (v) => {
    await api(`api/cases/${encodeURIComponent(c.id)}/review`, { method: "PUT", body: JSON.stringify(v) });
    loadEnforcement();
  });
}

$("#case-filter").addEventListener("change", () => loadTab());
$("#audit-filter").addEventListener("change", () => loadTab());
tabLoaders.enforcement = loadEnforcement;
