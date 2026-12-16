"""Export clearance: licence gate, both levies, prohibited exports, Customs verification."""

from datetime import date, timedelta

from .conftest import ADMIN_PASSWORD, ADMIN_EMAIL, login_as
from .test_licensing import _business

SHIP = (date.today() + timedelta(days=10)).isoformat()
VANILLA = {"commodity": "VANILLA", "grade": "A", "quantity_kg": 200, "fob_value_toea": 6_000_000_00, "lot_codes": ["esp-1"]}
PEPPER = {"commodity": "PEPPER", "quantity_kg": 1000, "fob_value_toea": 2_000_000_00}


def _exporter(admin, name="Sepik Exports Ltd", licence_no="EX-1", **kw):
    bid = _business(admin, name, kinds=("EXPORTER",))
    body = {"business_id": bid, "licence_type": "EXPORTER", "status": "ACTIVE", "licence_no": licence_no,
            "issued_on": "2026-01-01", "expires_on": "2099-12-31", **kw}
    r = admin.post("/api/register/licences", json=body)
    assert r.status_code == 201, r.text
    return bid, r.json()["id"]


def _apply(client, bid, *lines, invoice="INV-1"):
    r = client.post("/api/clearances", json={"business_id": bid, "destination_country": "France", "ship_date": SHIP,
                                             "invoice_no": invoice, "lines": list(lines) or [VANILLA]})
    assert r.status_code == 201, r.text
    return r.json()


def _rates(admin):
    for body in ({"kind": "EXPORT", "commodity": "VANILLA", "rate": 1500},                  # K15/kg
                 {"kind": "EXPORT", "commodity": "PEPPER", "basis": "PCT_FOB", "rate": 1},   # 1% FOB
                 {"kind": "STABILIZATION", "commodity": "VANILLA", "rate": 500},             # K5/kg
                 {"kind": "STABILIZATION", "commodity": "PEPPER", "rate": 20}):
        assert admin.post("/api/finance/levy-rates", json={"effective_from": "2026-01-01", **body}).status_code == 201
    # Vanilla's market is favourable (price above trigger); pepper's is not.
    month = SHIP[:7]
    admin.put("/api/finance/fund/VANILLA", json={"levy_trigger_toea_per_kg": 3000, "bounty_floor_toea_per_kg": 1500})
    admin.put(f"/api/finance/prices/VANILLA/{month}", json={"price_toea_per_kg": 4000})
    admin.put("/api/finance/fund/PEPPER", json={"levy_trigger_toea_per_kg": 900})
    admin.put(f"/api/finance/prices/PEPPER/{month}", json={"price_toea_per_kg": 700})


def test_unlicensed_or_unrated_shipments_are_blocked(admin):
    bid = _business(admin, "No Licence Ltd", kinds=("EXPORTER",))
    out = _apply(admin, bid)
    assert out["status"] == "BLOCKED"
    codes = [r["code"] for r in out["reasons"]]
    assert "LICENCE" in codes and "RATE_MISSING" in codes

    # A buyer's licence does not permit exporting.
    buyer = _business(admin, "Buyer Ltd")
    admin.post("/api/register/licences", json={"business_id": buyer, "licence_type": "BUYER", "status": "ACTIVE",
                                               "licence_no": "B-1", "issued_on": "2026-01-01", "expires_on": "2099-12-31"})
    _rates(admin)
    reasons = _apply(admin, buyer, invoice="INV-B")["reasons"]
    assert [r["reason"] for r in reasons if r["code"] == "LICENCE"] == ["WRONG_TYPE"]


def test_clearance_needs_both_levies_and_credits_the_fund(admin):
    _rates(admin)
    bid, lid = _exporter(admin)
    out = _apply(admin, bid, VANILLA, PEPPER)
    # Export: vanilla 200 kg x K15 = K3,000; pepper 1% of K2,000,000 = K20,000.
    assert out["export_levy_toea"] == 300_000 + 2_000_000
    # Stabilization: vanilla only (pepper's price is below its trigger): 200 kg x K5 = K1,000.
    assert out["stabilization_levy_toea"] == 100_000
    assert out["status"] == "PROHIBITED" and out["prohibited_export"] is True
    cid = out["id"]

    assert admin.post(f"/api/clearances/{cid}/issue").status_code == 409
    pay = {"receipt_no": "R-1", "paid_on": date.today().isoformat()}
    assert admin.post(f"/api/clearances/{cid}/payments", json={**pay, "kind": "STABILIZATION", "amount_toea": 50_000}).status_code == 422
    r = admin.post(f"/api/clearances/{cid}/payments", json={**pay, "kind": "STABILIZATION", "amount_toea": 100_000})
    assert r.json()["status"] == "AWAITING_PAYMENT"
    assert admin.post(f"/api/clearances/{cid}/payments", json={**pay, "kind": "STABILIZATION", "amount_toea": 100_000}).status_code == 409
    fund = {a["commodity"]: a for a in admin.get("/api/finance/fund").json()}
    assert fund["VANILLA"]["balance_toea"] == 100_000 and fund["PEPPER"]["balance_toea"] == 0   # ring-fenced

    r = admin.post(f"/api/clearances/{cid}/payments", json={**pay, "receipt_no": "R-2", "kind": "EXPORT", "amount_toea": 2_300_000})
    assert r.json()["status"] == "READY"
    assert admin.post(f"/api/clearances/{cid}/cancel", json={"note": "changed mind"}).status_code == 409

    # Suspending the licence before issue blocks the shipment straight away.
    admin.post(f"/api/register/licences/{lid}/status", json={"status": "SUSPENDED", "note": "Audit"})
    assert admin.get(f"/api/clearances/{cid}").json()["status"] == "BLOCKED"
    assert admin.post(f"/api/register/licences/{lid}/status", json={"status": "ACTIVE", "note": "Fixed"}).status_code == 200

    r = admin.post(f"/api/clearances/{cid}/issue")
    assert r.status_code == 200, r.text
    number = r.json()["clearance_no"]
    assert number.startswith("EC-")
    detail = admin.get(f"/api/clearances/{cid}").json()
    assert detail["status"] == "CLEARED" and detail["licence_no"] == "EX-1" and len(detail["payments"]) == 2

    # Customs sees only the verification, nothing else.
    admin.post("/api/admin/staff", json={"email": "c@customs.test", "display_name": "Customs", "password": "long-enough-pw",
                                         "role": "CUSTOMS"})
    login_as(admin, "c@customs.test", "long-enough-pw")
    v = admin.get("/api/clearances/verify", params={"clearance_no": number.lower()}).json()
    assert v[0]["may_export"] is True and v[0]["stabilization_levy_paid"] is True and v[0]["exporter"] == "Sepik Exports Ltd"
    assert admin.get(f"/api/clearances/{cid}").status_code == 403
    assert admin.get("/api/clearances").status_code == 403
    assert admin.get("/api/finance/fund").status_code == 403
    assert admin.get("/api/register/businesses").status_code == 403
    assert admin.get("/api/returns").status_code == 403


def test_customs_sees_a_prohibited_export_by_invoice(admin):
    _rates(admin)
    bid, _ = _exporter(admin)
    _apply(admin, bid, invoice="INV-77")
    admin.post("/api/admin/staff", json={"email": "c@customs.test", "display_name": "Customs", "password": "long-enough-pw",
                                         "role": "CUSTOMS"})
    login_as(admin, "c@customs.test", "long-enough-pw")
    v = admin.get("/api/clearances/verify", params={"invoice_no": "inv-77"}).json()
    assert v[0]["status"] == "PROHIBITED" and v[0]["may_export"] is False and v[0]["prohibited_export"] is True
    assert any("Customs Act" in m for m in v[0]["reasons"])


def test_exporter_applies_for_itself_only(admin):
    _rates(admin)
    bid, _ = _exporter(admin)
    other, _ = _exporter(admin, "Other Exports", licence_no="EX-2")
    theirs = _apply(admin, other, invoice="INV-O")["id"]
    admin.post("/api/admin/staff", json={"email": "e@b.test", "display_name": "E", "password": "long-enough-pw",
                                         "role": "EXPORTER", "business_id": bid})
    login_as(admin, "e@b.test", "long-enough-pw")
    mine = _apply(admin, other, invoice="INV-E")      # business_id ignored: an exporter applies for itself
    assert [c["id"] for c in admin.get("/api/clearances").json()] == [mine["id"]]
    assert admin.get(f"/api/clearances/{theirs}").status_code == 404
    assert admin.post(f"/api/clearances/{mine['id']}/payments", json={"kind": "EXPORT", "amount_toea": 1,
                                                                      "receipt_no": "x", "paid_on": "2026-01-01"}).status_code == 403
    assert admin.post(f"/api/clearances/{mine['id']}/cancel", json={"note": "wrong invoice"}).json()["status"] == "CANCELLED"
    login_as(admin, ADMIN_EMAIL, ADMIN_PASSWORD)
    assert admin.get(f"/api/clearances/{mine['id']}").json()["business_name"] == "Sepik Exports Ltd"
