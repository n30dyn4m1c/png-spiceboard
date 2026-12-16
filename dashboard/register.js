/* Licences tab: buyer, processor and exporter register (plan module 6).
 * Uses the helpers in app.js (el, api, table, date, kina, ...). Loaded after it. */
"use strict";

const KIND_LABEL = { BUYER: "Buyer", PROCESSOR: "Processor", EXPORTER: "Exporter" };
const ACTIVITY_LABEL = { TRADE: "Buy and sell", PROCESS: "Process", EXPORT: "Export" };
/* Licence types are configured by the Board (Settings); the three seeded ones fall back to KIND_LABEL. */
const licenceTypeLabel = (code) => ((state.reference.licence_types || []).find((t) => t.code === code) || {}).name || KIND_LABEL[code] || code;
const LICENCE_STATUS = {
  APPLIED: ["Application", "warn"], ACTIVE: ["In force", "ok"], EXPIRED: ["Expired", "bad"],
  SUSPENDED: ["Suspended", "bad"], REVOKED: ["Revoked", "bad"], REJECTED: ["Rejected", ""],
};
const badge = (text, kind = "") => el("span", { class: `badge ${kind}` }, text);
const licenceBadge = (status) => badge(...(LICENCE_STATUS[status] || [status, ""]));
const kinaInput = (toea) => (toea == null ? "" : (toea / 100).toFixed(2));
const toToea = (v) => (v === "" || v == null ? null : Math.round(Number(v) * 100));

// ------------------------------------------------------------------ a small form dialog shared by the tabs

/* fields: [{ name, label, type, options: [[value, label]], value, required, full, hint }]
 * onSave(values) may throw; its message is shown in the dialog. */
function openForm(title, fields, onSave, saveLabel = "Save") {
  const dlg = $("#form-dialog");
  const form = dlg.querySelector("form");
  dlg.querySelector(".dlg-title").textContent = title;
  dlg.querySelector(".dlg-error").textContent = "";
  form.querySelector('button[value="save"]').textContent = saveLabel;
  const grid = el("div", { class: "form-grid" });
  for (const f of fields) {
    let input;
    if (f.type === "select") {
      input = el("select", { name: f.name, required: f.required }, f.options.map(([v, l]) => el("option", { value: v }, l)));
      if (f.value != null) input.value = f.value;
    } else if (f.type === "checks") {
      input = el("div", { class: "checkset" }, f.options.map(([v, l]) => el("label", {},
        el("input", { type: "checkbox", name: f.name, value: v, checked: (f.value || []).includes(v) }), " ", l)));
    } else if (f.type === "textarea") {
      input = el("textarea", { name: f.name, rows: 3, maxlength: 2000 });
      input.value = f.value || "";
    } else {
      input = el("input", { name: f.name, type: f.type || "text", required: f.required, step: f.step,
        min: f.min, maxlength: f.type ? null : 200 });
      input.value = f.value == null ? "" : f.value;
    }
    grid.append(el("label", { class: f.full || f.type === "textarea" || f.type === "checks" ? "full" : null },
      f.label, input, f.hint ? el("span", { class: "muted small" }, f.hint) : null));
  }
  dlg.querySelector(".dlg-body").replaceChildren(grid);
  form.onsubmit = async (e) => {
    e.preventDefault();
    if (e.submitter && e.submitter.value === "cancel") { dlg.close(); return; }
    const values = {};
    for (const f of fields) {
      if (f.type === "checks") values[f.name] = [...form.querySelectorAll(`input[name="${f.name}"]:checked`)].map((i) => i.value);
      else {
        const v = form.elements[f.name].value.trim();
        values[f.name] = v === "" ? null : v;
      }
    }
    try {
      await onSave(values);
      dlg.close();
    } catch (err) {
      dlg.querySelector(".dlg-error").textContent = err.message;
    }
  };
  dlg.showModal();
}

// ------------------------------------------------------------------ tab

async function loadRegister() {
  const q = $("#biz-q").value.trim();
  const kind = $("#biz-kind").value;
  const p = new URLSearchParams();
  if (q) p.set("q", q);
  if (kind) p.set("kind", kind);
  const [alerts, businesses] = await Promise.all([api("api/register/alerts"), api(`api/register/businesses?${p}`)]);

  const open = (r) => el("button", { class: "link", onclick: () => openBusiness(r.business_id) }, r.business_name);
  $("#alert-applications").replaceChildren(table([
    { label: "Business", value: open },
    { label: "Licence", value: (r) => licenceTypeLabel(r.licence_type) + (r.renews_id ? " renewal" : "") },
    { label: "Applied", value: (r) => date(r.applied_on) },
  ], alerts.applications, "No applications waiting."));
  $("#alert-expiring").replaceChildren(table([
    { label: "Business", value: open }, { label: "Licence", value: (r) => r.licence_no },
    { label: "Expires", value: (r) => date(r.expires_on) },
  ], alerts.expiring, "None in the next 60 days."));
  $("#alert-expired").replaceChildren(table([
    { label: "Business", value: open }, { label: "Licence", value: (r) => r.licence_no },
    { label: "Expired", value: (r) => date(r.expires_on) },
  ], alerts.expired, "None."));

  $("#biz-table").replaceChildren(table([
    { label: "Name", value: (r) => el("button", { class: "link", onclick: () => openBusiness(r.id) }, r.name) },
    { label: "Kind", value: (r) => r.kinds.map((k) => KIND_LABEL[k]).join(", ") },
    { label: "Licences", wrap: true, value: (r) => (r.licences.length ? el("span", {}, r.licences.map((l) => el("span", { class: "lic" },
      `${l.licence_no || licenceTypeLabel(l.licence_type) + " application"} `, licenceBadge(l.status),
      l.expires_on ? ` to ${date(l.expires_on)}  ` : "  "))) : el("span", { class: "muted" }, "None")) },
    { label: "IPA no.", value: (r) => r.ipa_no || "–" },
    { label: "Province", value: (r) => [r.province, r.district].filter(Boolean).join(", ") || "–" },
    { label: "Contact", value: (r) => [r.contact_name, r.phone].filter(Boolean).join(", ") || "–" },
  ], businesses, q || kind ? "No business matches." : "No businesses registered yet."));
}

let searchTimer;
$("#biz-q").addEventListener("input", () => { clearTimeout(searchTimer); searchTimer = setTimeout(() => loadRegister().catch(() => {}), 300); });
$("#biz-kind").addEventListener("change", () => loadRegister().catch(() => {}));
$("#biz-add").addEventListener("click", () => businessForm(null));
$("#business-close").addEventListener("click", () => $("#business-dialog").close());

// ------------------------------------------------------------------ business form and detail

function businessForm(b) {
  openForm(b ? `Edit ${b.name}` : "Register a business", [
    { name: "name", label: "Business name", required: true, value: b && b.name, full: true },
    { name: "kinds", label: "Kind", type: "checks", value: b ? b.kinds : ["BUYER"],
      options: Object.entries(KIND_LABEL) },
    { name: "ipa_no", label: "IPA registration no.", value: b && b.ipa_no },
    { name: "tin", label: "TIN (IRC)", value: b && b.tin },
    { name: "contact_name", label: "Contact person", value: b && b.contact_name },
    { name: "phone", label: "Phone", value: b && b.phone },
    { name: "email", label: "Email", type: "email", value: b && b.email },
    { name: "province", label: "Province", value: b && b.province },
    { name: "district", label: "District", value: b && b.district },
    { name: "address", label: "Address", type: "textarea", value: b && b.address },
    { name: "notes", label: "Notes", type: "textarea", value: b && b.notes },
    ...(b ? [{ name: "active", label: "Status", type: "select", value: String(b.active),
      options: [["true", "Active"], ["false", "Closed / no longer trading"]] }] : []),
  ], async (v) => {
    const body = { ...v, active: v.active == null ? true : v.active === "true" };
    if (b) await api(`api/register/businesses/${b.id}`, { method: "PUT", body: JSON.stringify(body) });
    else {
      const r = await api("api/register/businesses", { method: "POST", body: JSON.stringify(body) });
      b = { id: r.id };
    }
    await loadRegister();
    openBusiness(b.id);
  });
}

async function openBusiness(id) {
  const b = await api(`api/register/businesses/${id}`);
  const dlg = $("#business-dialog");
  dlg.querySelector(".dlg-title").textContent = b.name;
  const fact = (label, value) => (value ? el("span", {}, el("span", { class: "muted" }, label + " "), el("b", {}, value)) : null);
  const reg = isRegistry();
  const act = (label, fn, cls = "link") => el("button", { class: cls, onclick: fn }, label);

  const licenceActions = (l) => {
    if (!reg) return "";
    const out = [];
    if (l.status === "APPLIED") out.push(act("Approve", () => approveForm(b, l)), act("Reject", () => statusForm(b, l, "REJECTED")));
    if (l.status === "ACTIVE") out.push(act("Renew", () => renew(b, l)), act("Suspend", () => statusForm(b, l, "SUSPENDED")),
      act("Revoke", () => statusForm(b, l, "REVOKED")));
    if (l.status === "SUSPENDED") out.push(act("Reinstate", () => statusForm(b, l, "ACTIVE")), act("Revoke", () => statusForm(b, l, "REVOKED")));
    out.push(act("Edit", () => licenceForm(b, l)));
    return el("span", {}, out);
  };

  dlg.querySelector(".dlg-body").replaceChildren(...[
    el("div", { class: "facts" }, fact("Kind", b.kinds.map((k) => KIND_LABEL[k]).join(", ")), fact("IPA", b.ipa_no),
      fact("TIN", b.tin), fact("Contact", b.contact_name), fact("Phone", b.phone), fact("Email", b.email),
      fact("Province", [b.province, b.district].filter(Boolean).join(", ")), b.active ? null : badge("Closed", "bad")),
    b.address ? el("p", { class: "small" }, b.address) : null,
    b.notes ? el("p", { class: "small muted" }, b.notes) : null,
    reg ? el("div", { class: "actions-row" }, act("Edit details", () => businessForm(b)),
      act("Record a licence or application", () => licenceForm(b, null), "primary")) : null,
    complianceBlock(b),
    el("h3", {}, "Licences"),
    table([
      { label: "Type", value: (l) => licenceTypeLabel(l.licence_type) }, { label: "Number", value: (l) => l.licence_no || "–" },
      { label: "Status", value: (l) => el("span", {}, licenceBadge(l.effective_status), l.status_note ? ` ${l.status_note}` : "") },
      { label: "Issued", value: (l) => date(l.issued_on) }, { label: "Expires", value: (l) => date(l.expires_on) },
      { label: "Crops", value: (l) => (l.commodities.length ? l.commodities.map((c) => COMMODITY_LABEL[c] || c).join(", ") : "All spices") },
      { label: "Fee", num: true, value: (l) => kina(l.fee_toea) }, { label: "Receipt", value: (l) => l.receipt_no || "–" },
      { label: "", value: licenceActions },
    ], b.licences, "No licences or applications recorded."),
    b.kinds.includes("EXPORTER") ? el("div", {},
      el("h3", {}, "Export returns"),
      table([
        { label: "Month", value: (r) => monthLabel(r.period) }, { label: "Status", value: (r) => returnBadge(r.status) },
        { label: "", value: (r) => (r.nil_return ? "Nil return" : "") },
        { label: "Submitted", value: (r) => dateTime(r.submitted_at) },
        { label: "", value: (r) => act("Open", () => { dlg.close(); selectTab("returns"); openReturn(r.id); }) },
      ], b.returns, "No returns yet."),
      el("p", { class: "muted small" }, b.accounts.length
        ? `Exporter logins: ${b.accounts.map((a) => `${a.display_name} (${a.email})${a.active ? "" : " deactivated"}`).join(", ")}`
        : "No exporter login yet. An admin can add one under Staff, so the exporter submits returns directly.")) : null,
    b.audits && b.audits.length ? el("div", {}, el("h3", {}, "Site audits"), auditTable(b.audits, "")) : null,
  ].filter(Boolean));
  if (!dlg.open) dlg.showModal();
}

/* Active-status compliance: what the business may do today under its licences, and its latest audit. */
function complianceBlock(b) {
  const c = b.compliance;
  if (!c) return null;
  const last = c.latest_audit;
  return el("div", { class: "facts" },
    ...Object.entries(ACTIVITY_LABEL).map(([a, label]) => el("span", {}, el("span", { class: "muted" }, label + " "),
      c.may[a] ? badge("Licensed", "ok") : badge("Not licensed", "bad"))),
    el("span", {}, el("span", { class: "muted" }, "Latest audit "), last
      ? el("span", {}, date(last.audit_date), " ", auditBadge(last.outcome), last.follow_up_date ? ` follow-up ${date(last.follow_up_date)}` : "")
      : el("b", {}, "None")));
}

/* [[code, name]] of the licence types the Board offers, for the licence form. */
const LICENCE_TYPES = () => {
  const active = (state.reference.licence_types || []).filter((t) => t.active);
  return active.length ? active.map((t) => [t.code, t.name]) : Object.entries(KIND_LABEL);
};
const CROP_OPTIONS = () => commodityOptions(true);

function licenceForm(b, l) {
  const issued = l ? l.status !== "APPLIED" && l.status !== "REJECTED" : false;
  openForm(l ? `Edit licence ${l.licence_no || ""}` : `Licence for ${b.name}`, [
    ...(l ? [] : [{ name: "status", label: "What are you recording?", type: "select", value: "APPLIED",
      options: [["APPLIED", "An application (approve it later)"], ["ACTIVE", "A licence already issued"]] }]),
    { name: "licence_type", label: "Licence type", type: "select", value: l ? l.licence_type : (b.kinds[0] || "BUYER"), options: LICENCE_TYPES() },
    { name: "licence_no", label: "Licence number", value: l && l.licence_no, hint: issued || !l ? "Needed once issued" : null },
    { name: "applied_on", label: "Applied on", type: "date", value: l && l.applied_on },
    { name: "issued_on", label: "Issued on", type: "date", value: l && l.issued_on },
    { name: "expires_on", label: "Expires on", type: "date", value: l && l.expires_on },
    { name: "fee_kina", label: "Fee charged (Kina)", type: "number", step: "0.01", min: 0, value: l ? kinaInput(l.fee_toea) : "" },
    { name: "fee_paid_on", label: "Fee paid on", type: "date", value: l && l.fee_paid_on },
    { name: "receipt_no", label: "Receipt no.", value: l && l.receipt_no },
    { name: "commodities", label: "Crops covered (none ticked = all spices)", type: "checks", value: l ? l.commodities : [], options: CROP_OPTIONS() },
    { name: "notes", label: "Notes", type: "textarea", value: l && l.notes },
  ], async (v) => {
    const body = { ...v, fee_toea: toToea(v.fee_kina) };
    delete body.fee_kina;
    if (l) {
      delete body.status;
      await api(`api/register/licences/${l.id}`, { method: "PUT", body: JSON.stringify(body) });
    } else {
      await api("api/register/licences", { method: "POST", body: JSON.stringify({ ...body, business_id: b.id }) });
    }
    await openBusiness(b.id);
    loadRegister().catch(() => {});
  });
}

function approveForm(b, l) {
  const today = new Date().toISOString().slice(0, 10);
  const yearEnd = `${today.slice(0, 4)}-12-31`;
  openForm(`Approve ${licenceTypeLabel(l.licence_type).toLowerCase()} licence for ${b.name}`, [
    { name: "licence_no", label: "Licence number", required: true, value: l.licence_no },
    { name: "issued_on", label: "Issued on", type: "date", required: true, value: l.issued_on || today },
    { name: "expires_on", label: "Expires on", type: "date", required: true, value: l.expires_on || yearEnd },
    { name: "fee_kina", label: "Fee charged (Kina)", type: "number", step: "0.01", min: 0, value: kinaInput(l.fee_toea) },
    { name: "fee_paid_on", label: "Fee paid on", type: "date", value: l.fee_paid_on },
    { name: "receipt_no", label: "Receipt no.", value: l.receipt_no },
  ], async (v) => {
    const body = { ...v, fee_toea: toToea(v.fee_kina) };
    delete body.fee_kina;
    await api(`api/register/licences/${l.id}/approve`, { method: "POST", body: JSON.stringify(body) });
    await openBusiness(b.id);
    loadRegister().catch(() => {});
  }, "Approve");
}

function statusForm(b, l, to) {
  const verb = { SUSPENDED: "Suspend", REVOKED: "Revoke", REJECTED: "Reject", ACTIVE: "Reinstate" }[to];
  openForm(`${verb} ${l.licence_no || "application"}`, [
    { name: "note", label: "Reason (kept on the licence and in the audit log)", type: "textarea" },
  ], async (v) => {
    await api(`api/register/licences/${l.id}/status`, { method: "POST", body: JSON.stringify({ status: to, note: v.note || "" }) });
    await openBusiness(b.id);
    loadRegister().catch(() => {});
  }, verb);
}

async function renew(b, l) {
  try {
    await api(`api/register/licences/${l.id}/renew`, { method: "POST" });
  } catch (err) { window.alert(err.message); return; }
  await openBusiness(b.id);
  loadRegister().catch(() => {});
}

tabLoaders.register = loadRegister;
