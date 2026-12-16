/* Settings tab: the Board's configurable reference data. Commodities and grade limits here;
 * licence types and levy rates are added by later sections of this file. Admins edit, every
 * Board account reads. Phones receive the same data on their next sync.
 * Uses helpers from app.js and register.js (openForm, badge). */
"use strict";

const settingsLoaders = [];

async function loadSettings() {
  await loadReference();
  for (const fn of settingsLoaders) await fn();
}

function loadCommoditySettings() {
  const ref = state.reference;
  const rules = (code) => ref.grade_rules.filter((r) => r.commodity === code);
  const lim = (v) => (v == null ? "–" : `${num(v, 1)}%`);
  $("#commodity-table").replaceChildren(table([
    { label: "Code", value: (c) => el("code", {}, c.code) },
    { label: "Name", wrap: true, value: (c) => el("span", {}, c.name, c.name_tpi ? el("div", { class: "muted small" }, c.name_tpi) : null,
      c.includes ? el("div", { class: "muted small" }, `Includes ${c.includes}`) : null) },
    { label: "Group", value: (c) => CATEGORY_LABEL[c.category] || c.category },
    { label: "Status", value: (c) => el("span", {}, c.regulated ? badge("Regulated", "ok") : badge("Not regulated"),
      c.active ? null : badge("Hidden", "warn")) },
    { label: "Grading", value: (c) => (c.grading === "VANILLA" ? "Vanilla beans" : "Moisture, foreign matter, defects") },
    { label: "Grade limits (A / B / C)", wrap: true, value: (c) => (c.grading === "VANILLA" ? "Set in the app (bean length, colour, splits)"
      : el("span", { class: "small" }, rules(c.code).map((r) =>
        `${r.grade}: moisture ≤ ${lim(r.max_moisture_pct)}, foreign ≤ ${lim(r.max_foreign_matter_pct)}, defects ≤ ${lim(r.max_defects_pct)}`).join(" · ") || "None set")) },
    { label: "", value: (c) => (isAdmin() ? el("span", {},
      el("button", { class: "link", onclick: () => commodityForm(c) }, "Edit"),
      c.grading === "GENERIC" ? el("button", { class: "link", onclick: () => gradeRulesForm(c, rules(c.code)) }, "Grade limits") : null) : "") },
  ], ref.commodities, "No commodities configured."));
}
settingsLoaders.push(loadCommoditySettings);

function commodityForm(c) {
  const yesNo = [["true", "Yes"], ["false", "No"]];
  openForm(c ? `Edit ${c.name}` : "Add a commodity", [
    ...(c ? [] : [{ name: "code", label: "Code", required: true, hint: "Capital letters, e.g. LEMONGRASS. Cannot be changed later." }]),
    { name: "name", label: "Name", value: c && c.name, required: true },
    { name: "name_tpi", label: "Name in Tok Pisin", value: c && c.name_tpi },
    { name: "category", label: "Group", type: "select", value: c ? c.category : "FRUIT_BUD_LEAF", options: Object.entries(CATEGORY_LABEL) },
    { name: "includes", label: "Also covers", value: c && c.includes, hint: "e.g. paprika, pimento, tabasco" },
    { name: "regulated", label: "Regulated under the Act", type: "select", value: String(c ? c.regulated : true), options: yesNo },
    { name: "active", label: "Offered on phones", type: "select", value: String(c ? c.active : true), options: yesNo },
    { name: "grading", label: "Grading", type: "select", value: c ? c.grading : "GENERIC",
      options: [["GENERIC", "Moisture, foreign matter, defects"], ["VANILLA", "Vanilla beans"]] },
    { name: "sort_order", label: "Order in lists", type: "number", value: c ? c.sort_order : 100 },
  ], async (v) => {
    const code = c ? c.code : (v.code || "").toUpperCase();
    delete v.code;
    v.regulated = v.regulated === "true";
    v.active = v.active === "true";
    v.sort_order = Number(v.sort_order || 100);
    await api(`api/reference/commodities/${encodeURIComponent(code)}`, { method: "PUT", body: JSON.stringify(v) });
    loadSettings();
  });
}

function gradeRulesForm(c, rules) {
  const by = Object.fromEntries(rules.map((r) => [r.grade, r]));
  const fields = [];
  for (const g of ["A", "B", "C"]) {
    const r = by[g] || {};
    fields.push(
      { name: `${g}_m`, label: `Grade ${g}: max moisture %`, type: "number", step: "0.1", value: r.max_moisture_pct },
      { name: `${g}_f`, label: `Grade ${g}: max foreign matter %`, type: "number", step: "0.1", value: r.max_foreign_matter_pct },
      { name: `${g}_d`, label: `Grade ${g}: max defects %`, type: "number", step: "0.1", value: r.max_defects_pct });
  }
  const n = (v) => (v == null ? null : Number(v));
  openForm(`Grade limits for ${c.name}`, fields, async (v) => {
    const body = ["A", "B", "C"].filter((g) => v[`${g}_m`] != null || v[`${g}_f`] != null || v[`${g}_d`] != null)
      .map((g) => ({ grade: g, max_moisture_pct: n(v[`${g}_m`]), max_foreign_matter_pct: n(v[`${g}_f`]), max_defects_pct: n(v[`${g}_d`]) }));
    await api(`api/reference/grade-rules/${encodeURIComponent(c.code)}`, { method: "PUT", body: JSON.stringify(body) });
    loadSettings();
  });
}

// ------------------------------------------------------------------ licence types

function loadLicenceTypeSettings() {
  $("#licence-type-table").replaceChildren(table([
    { label: "Code", value: (t) => el("code", {}, t.code) },
    { label: "Name", wrap: true, value: (t) => el("span", {}, t.name, t.name_tpi ? el("div", { class: "muted small" }, t.name_tpi) : null) },
    { label: "Allows", wrap: true, value: (t) => t.permits.map((a) => ACTIVITY_LABEL[a] || a).join(", ") },
    { label: "Term", value: (t) => `${t.term_months} months` },
    { label: "Fee", num: true, value: (t) => kina(t.fee_toea) },
    { label: "Status", value: (t) => (t.active ? badge("Offered", "ok") : badge("Not offered", "warn")) },
    { label: "", value: (t) => (isAdmin() ? el("button", { class: "link", onclick: () => licenceTypeForm(t) }, "Edit") : "") },
  ], state.reference.licence_types || [], "No licence types configured."));
}
settingsLoaders.push(loadLicenceTypeSettings);

function licenceTypeForm(t) {
  openForm(t ? `Edit ${t.name}` : "Add a licence type", [
    ...(t ? [] : [{ name: "code", label: "Code", required: true, hint: "Capital letters, e.g. WHOLESALER. Cannot be changed later." }]),
    { name: "name", label: "Name", value: t && t.name, required: true },
    { name: "name_tpi", label: "Name in Tok Pisin", value: t && t.name_tpi },
    { name: "permits", label: "Allows the holder to", type: "checks", value: t ? t.permits : ["TRADE"], options: Object.entries(ACTIVITY_LABEL) },
    { name: "term_months", label: "Term (months)", type: "number", value: t ? t.term_months : 12, required: true },
    { name: "fee_kina", label: "Fee (kina)", type: "number", step: "0.01", value: t && t.fee_toea != null ? t.fee_toea / 100 : null },
    { name: "active", label: "Offered", type: "select", value: String(t ? t.active : true), options: [["true", "Yes"], ["false", "No"]] },
    { name: "sort_order", label: "Order in lists", type: "number", value: t ? t.sort_order : 100 },
  ], async (v) => {
    const code = t ? t.code : (v.code || "").toUpperCase();
    const body = {
      name: v.name, name_tpi: v.name_tpi || null, permits: v.permits, term_months: Number(v.term_months),
      fee_toea: v.fee_kina == null || v.fee_kina === "" ? null : Math.round(Number(v.fee_kina) * 100),
      active: v.active === "true", sort_order: Number(v.sort_order || 100),
    };
    await api(`api/reference/licence-types/${encodeURIComponent(code)}`, { method: "PUT", body: JSON.stringify(body) });
    loadSettings();
  });
}

$("#licence-type-add").addEventListener("click", () => licenceTypeForm(null));
$("#commodity-add").addEventListener("click", () => commodityForm(null));
tabLoaders.settings = loadSettings;
