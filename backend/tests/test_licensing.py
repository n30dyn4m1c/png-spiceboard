from datetime import date, timedelta

import psycopg

from .conftest import DB_URL, case, login_as, site_audit


def _business(client, name="Sepik Spice Ltd", kinds=("BUYER",)):
    r = client.post("/api/register/businesses", json={"name": name, "kinds": list(kinds)})
    assert r.status_code == 201, r.text
    return r.json()["id"]


def _check(client, **params):
    r = client.get("/api/register/check", params=params)
    assert r.status_code == 200, r.text
    return r.json()


def test_licence_lifecycle_and_activity_check(admin):
    bid = _business(admin)
    # The licence type's term and fee fill in what the officer leaves out on approval.
    admin.put("/api/reference/licence-types/BUYER", json={"name": "Buyer", "permits": ["TRADE"], "term_months": 12,
                                                          "fee_toea": 50_000, "sort_order": 10})
    app_id = admin.post("/api/register/licences", json={"business_id": bid, "licence_type": "BUYER",
                                                        "commodities": ["VANILLA", "CARDAMOM"]}).json()["id"]
    # An application permits nothing yet.
    assert admin.get("/api/register/check", params={"activity": "TRADE", "business_id": bid}).json()["reason"] == "NOT_ISSUED"

    today = date.today()
    r = admin.post(f"/api/register/licences/{app_id}/approve", json={"licence_no": "SB-123", "issued_on": today.isoformat()})
    assert r.status_code == 200, r.text
    lic = next(l for l in admin.get(f"/api/register/businesses/{bid}").json()["licences"] if l["id"] == app_id)
    assert lic["fee_toea"] == 50_000
    assert date.fromisoformat(lic["expires_on"]) > today + timedelta(days=360)

    assert _check(admin, activity="TRADE", licence_no="sb 123".replace(" ", "-"), commodity="VANILLA")["allowed"] is True
    assert _check(admin, activity="TRADE", licence_no="SB-123", commodity="CLOVES")["reason"] == "COMMODITY_NOT_COVERED"
    assert _check(admin, activity="EXPORT", licence_no="SB-123", commodity="VANILLA")["reason"] == "WRONG_TYPE"
    assert _check(admin, activity="TRADE", licence_no="NOPE-1")["reason"] == "NOT_FOUND"
    future = (today + timedelta(days=400)).isoformat()
    assert _check(admin, activity="TRADE", licence_no="SB-123", on=future)["reason"] == "EXPIRED"

    detail = admin.get(f"/api/register/businesses/{bid}").json()
    assert detail["compliance"]["may"] == {"TRADE": True, "PROCESS": False, "EXPORT": False}

    admin.post(f"/api/register/licences/{app_id}/status", json={"status": "SUSPENDED", "note": "Failed audit"})
    assert _check(admin, activity="TRADE", licence_no="SB-123")["reason"] == "SUSPENDED"
    assert admin.get(f"/api/register/businesses/{bid}").json()["compliance"]["may"]["TRADE"] is False


def test_licence_types_are_configurable(admin):
    bid = _business(admin, kinds=("BUYER", "PROCESSOR"))
    base = {"business_id": bid, "status": "ACTIVE", "issued_on": "2026-01-01", "expires_on": "2099-12-31"}
    assert admin.post("/api/register/licences", json={**base, "licence_type": "WHOLESALER", "licence_no": "W-1"}).status_code == 422
    try:
        r = admin.put("/api/reference/licence-types/WHOLESALER",
                      json={"name": "Wholesaler", "permits": ["TRADE", "PROCESS"], "term_months": 24})
        assert r.status_code == 200, r.text
        assert admin.put("/api/reference/licence-types/WHOLESALER", json={"name": "x", "permits": ["SMUGGLE"]}).status_code == 422
        assert admin.post("/api/register/licences", json={**base, "licence_type": "WHOLESALER", "licence_no": "W-1"}).status_code == 201
        assert _check(admin, activity="PROCESS", licence_no="W-1")["allowed"] is True
        types = {t["code"]: t for t in admin.get("/api/reference").json()["licence_types"]}
        assert types["WHOLESALER"]["permits"] == ["PROCESS", "TRADE"] and types["EXPORTER"]["permits"] == ["EXPORT", "TRADE"]
    finally:
        with psycopg.connect(DB_URL, autocommit=True) as conn:
            conn.execute("DELETE FROM licences WHERE licence_type = 'WHOLESALER'")
            conn.execute("DELETE FROM licence_types WHERE code = 'WHOLESALER'")


def test_site_audit_feeds_compliance(admin, device):
    device_id, headers = device
    bid = _business(admin)
    admin.post("/api/register/licences", json={"business_id": bid, "licence_type": "BUYER", "status": "ACTIVE",
                                               "licence_no": "SB-123", "issued_on": "2026-01-01", "expires_on": "2099-12-31"})
    ok = site_audit(device_id, audit_date=1_767_225_600_000)  # 2026-01-01, older
    linked = case(device_id, case_type="AUDIT_NON_COMPLIANCE", business_name="Sepik Spice Ltd", licence_no="SB-123",
                  description="Mouldy beans stored on a dirt floor")
    bad = site_audit(device_id, outcome="NON_COMPLIANT", stage="STORAGE",
                     failed_checks=["STORAGE_OFF_GROUND", "PEST_CONTROL"], findings="Bags on the floor, rats",
                     corrective_action="Pallets within 14 days", case_id=linked["id"], lot_codes=["VAN-260101-AAAAAA"])
    r = admin.post("/api/v1/sync/push", json={"site_audits": [ok, bad], "compliance_cases": [linked]}, headers=headers).json()
    assert r["conflicts"] == [] and len(r["accepted"]) == 3

    invalid = site_audit(device_id, stage="TELEPORT")
    r = admin.post("/api/v1/sync/push", json={"site_audits": [invalid]}, headers=headers).json()
    assert r["conflicts"][0]["kind"] == "INVALID"

    audits = admin.get("/api/cases/audits", params={"outcome": "NON_COMPLIANT"}).json()
    assert [a["id"] for a in audits] == [bad["id"]]
    assert audits[0]["registered_business"] == "Sepik Spice Ltd"
    assert audits[0]["case_status"] == "OPEN"
    assert audits[0]["failed_checks"] == ["STORAGE_OFF_GROUND", "PEST_CONTROL"]

    detail = admin.get(f"/api/register/businesses/{bid}").json()
    assert detail["compliance"]["latest_audit"]["outcome"] == "NON_COMPLIANT"
    assert len(detail["audits"]) == 2

    # The chief inspector reviews the case but cannot touch the register.
    admin.post("/api/admin/staff", json={"email": "chief@sb.test", "display_name": "Chief", "password": "inspector-pw-1",
                                         "role": "INSPECTOR"})
    login_as(admin, "chief@sb.test", "inspector-pw-1")
    assert admin.put(f"/api/cases/{linked['id']}/review", json={"status": "INVESTIGATING"}).status_code == 200
    assert admin.get("/api/cases/audits").json()[0]["case_status"] == "INVESTIGATING"
    assert admin.post("/api/register/businesses", json={"name": "X", "kinds": ["BUYER"]}).status_code == 403


def test_operator_accounts_belong_to_a_business(admin):
    bid = _business(admin, name="Maprik Processing", kinds=("PROCESSOR",))
    body = {"email": "op@sb.test", "display_name": "Op", "password": "operator-pw-1", "role": "OPERATOR"}
    assert admin.post("/api/admin/staff", json=body).status_code == 422
    assert admin.post("/api/admin/staff", json={**body, "business_id": bid}).status_code == 201
    login_as(admin, "op@sb.test", "operator-pw-1")
    # A business login only ever sees its own standing, whatever it asks for.
    r = admin.get("/api/register/check", params={"activity": "PROCESS", "licence_no": "SOMEONE-ELSE"}).json()
    assert r["reason"] == "NOT_FOUND" and r["business_id"] == bid
    assert admin.get("/api/cases/audits").status_code == 403
    assert admin.get("/api/register/businesses").status_code == 403
