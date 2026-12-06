/* Enforcement tab (plan module 8): compliance cases reported from phones, the office follow-up,
 * and purchases by buyers without a valid licence. Uses helpers from app.js and register.js. */
"use strict";

async function loadEnforcement() {
  const open = $("#case-filter").value === "open";
  const days = $("#f-days").value;
  const p = new URLSearchParams();
  if (open) p.set("open_only", "true");
  if (days) p.set("days", days);
  const [cases, unlicensed] = await Promise.all([
    api(`api/cases?${p}`), api(`api/register/unlicensed-purchases?days=${days || 3660}`),
  ]);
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
    { label: "", value: (r) => (isRegistry() ? el("button", { class: "link", onclick: () => reviewCase(r) }, "Update") : "") },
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
tabLoaders.enforcement = loadEnforcement;
