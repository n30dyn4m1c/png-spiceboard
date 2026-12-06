import psycopg

from .conftest import DB_URL, login_as, purchase


def _business(client, name="Sepik Spice Ltd", kinds=("BUYER", "EXPORTER"), **kw):
    r = client.post("/api/register/businesses", json={"name": name, "kinds": list(kinds), **kw})
    assert r.status_code == 201, r.text
    return r.json()["id"]


def _licence(client, business_id, **kw):
    body = {"business_id": business_id, "licence_type": "BUYER", "status": "ACTIVE", "licence_no": "SB-123",
            "issued_on": "2026-01-01", "expires_on": "2099-12-31", **kw}
    r = client.post("/api/register/licences", json=body)
    assert r.status_code == 201, r.text
    return r.json()["id"]


def test_application_to_renewal(admin):
    bid = _business(admin, ipa_no="1-23456", phone="7000 0000")
    assert admin.post("/api/register/businesses", json={"name": "sepik spice ltd ", "kinds": ["BUYER"]}).status_code == 409

    app_id = admin.post("/api/register/licences", json={"business_id": bid, "licence_type": "EXPORTER"}).json()["id"]
    alerts = admin.get("/api/register/alerts").json()
    assert [a["id"] for a in alerts["applications"]] == [app_id]

    # Approving needs the number and dates; numbers are unique regardless of case.
    _licence(admin, bid, licence_no="EX-001")
    r = admin.post(f"/api/register/licences/{app_id}/approve",
                   json={"licence_no": "ex-001", "issued_on": "2026-01-01", "expires_on": "2026-12-31"})
    assert r.status_code == 409
    r = admin.post(f"/api/register/licences/{app_id}/approve",
                   json={"licence_no": "EX-002", "issued_on": "2026-01-01", "expires_on": "2026-12-20",
                         "fee_toea": 150_000, "fee_paid_on": "2026-01-02", "receipt_no": "R-77"})
    assert r.status_code == 200, r.text
    assert admin.post(f"/api/register/licences/{app_id}/approve",
                      json={"licence_no": "EX-003", "issued_on": "2026-01-01", "expires_on": "2026-12-31"}).status_code == 409

    detail = admin.get(f"/api/register/businesses/{bid}").json()
    ex = next(l for l in detail["licences"] if l["licence_no"] == "EX-002")
    assert ex["status"] == "ACTIVE" and ex["fee_toea"] == 150_000 and ex["receipt_no"] == "R-77"

    # Renewal opens a new application linked to the old licence, once.
    renewal = admin.post(f"/api/register/licences/{app_id}/renew")
    assert renewal.status_code == 201
    assert admin.post(f"/api/register/licences/{app_id}/renew").status_code == 409
    apps = admin.get("/api/register/alerts").json()["applications"]
    assert apps[0]["renews_id"] == app_id

    with psycopg.connect(DB_URL) as conn:
        actions = [r[0] for r in conn.execute("SELECT action FROM audit_log WHERE entity = 'licence' ORDER BY id")]
    assert actions == ["create", "create", "approve", "renew"]


def test_status_changes_and_expiry(admin):
    bid = _business(admin)
    lid = _licence(admin, bid, licence_no="OLD-1", issued_on="2025-01-01", expires_on="2025-12-31")
    detail = admin.get(f"/api/register/businesses/{bid}").json()
    assert detail["licences"][0]["effective_status"] == "EXPIRED"
    assert [a["licence_no"] for a in admin.get("/api/register/alerts").json()["expired"]] == ["OLD-1"]

    live = _licence(admin, bid, licence_no="LIVE-1")
    assert admin.post(f"/api/register/licences/{live}/status", json={"status": "SUSPENDED", "note": "Unpaid levy"}).status_code == 200
    assert admin.post(f"/api/register/licences/{live}/status", json={"status": "REJECTED", "note": "x"}).status_code == 409
    assert admin.post(f"/api/register/licences/{live}/status", json={"status": "ACTIVE", "note": "Paid"}).status_code == 200
    assert admin.post(f"/api/register/licences/{live}/status", json={"status": "REVOKED", "note": ""}).status_code == 422
    # An issued licence cannot lose its number.
    r = admin.put(f"/api/register/licences/{live}", json={"licence_type": "BUYER", "issued_on": "2026-01-01",
                                                          "expires_on": "2099-12-31"})
    assert r.status_code == 422
    rows = admin.get("/api/register/businesses", params={"q": "live-1"}).json()
    assert [r["name"] for r in rows] == ["Sepik Spice Ltd"]
    assert lid


def test_unlicensed_purchases(admin, device):
    device_id, headers = device
    bid = _business(admin)
    _licence(admin, bid, licence_no="SB-123")
    _licence(admin, bid, licence_no="SB-OLD", issued_on="2020-01-01", expires_on="2020-12-31")
    batch = [
        purchase(device_id, None),                                             # valid
        purchase(device_id, None, buyer_licence_no=" sb-123 "),                # valid, typed loosely
        purchase(device_id, None, buyer_name="Bush Buyer", buyer_licence_no=None),
        purchase(device_id, None, buyer_name="Bush Buyer", buyer_licence_no=None, quantity_kg=5.0),
        purchase(device_id, None, buyer_name="Fake Co", buyer_licence_no="XX-9"),
        purchase(device_id, None, buyer_name="Lapsed Co", buyer_licence_no="SB-OLD"),
    ]
    admin.post("/api/v1/sync/push", json={"purchases": batch}, headers=headers)
    rows = admin.get("/api/register/unlicensed-purchases").json()["rows"]
    got = {(r["buyer_name"], r["reason"]): (r["purchases"], r["kg"]) for r in rows}
    assert got == {("Bush Buyer", "NO_NUMBER"): (2, 15.0), ("Fake Co", "UNKNOWN_NUMBER"): (1, 10.0),
                   ("Lapsed Co", "NOT_VALID_ON_DATE"): (1, 10.0)}


def test_roles_and_public_register(admin, app):
    bid = _business(admin)
    _licence(admin, bid)
    assert admin.get("/api/public/register").status_code == 404  # off by default

    for role in ("VIEWER", "REGISTRY"):
        admin.post("/api/admin/staff", json={"email": f"{role.lower()}@b.test", "display_name": role,
                                             "password": "long-enough-pw", "role": role})
    login_as(admin, "viewer@b.test", "long-enough-pw")
    assert admin.get("/api/register/businesses").status_code == 200
    assert admin.post("/api/register/businesses", json={"name": "X", "kinds": ["BUYER"]}).status_code == 403
    login_as(admin, "registry@b.test", "long-enough-pw")
    assert admin.post("/api/register/businesses", json={"name": "X", "kinds": ["BUYER"]}).status_code == 201
    assert admin.post("/api/admin/enrollment-codes", json={"label": "x"}).status_code == 403
    csv = admin.get("/api/register/licences.csv")
    assert csv.status_code == 200 and "SB-123" in csv.text

    from dataclasses import replace
    original = app.state.settings
    app.state.settings = replace(original, public_register=True)
    try:
        admin.post("/api/auth/logout")
        pub = admin.get("/api/public/register").json()
        assert [l["licence_no"] for l in pub["licences"]] == ["SB-123"]
        assert "phone" not in pub["licences"][0] and "fee_toea" not in pub["licences"][0]
    finally:
        app.state.settings = original
