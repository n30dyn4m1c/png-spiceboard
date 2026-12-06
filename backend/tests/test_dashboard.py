import psycopg

from .conftest import ADMIN_PASSWORD, DB_URL, farmer, inspection, plot, purchase, visit


def _seed(client, device):
    device_id, headers = device
    f1 = farmer(device_id)
    f2 = farmer(device_id, full_name="Peter Wani", gender="MALE", province="West Sepik", district="Aitape",
                village="Malol")
    batch = {
        "officers": [{"id": "officer-1", "display_name": "John Officer", "role": "EXTENSION_OFFICER"}],
        "farmers": [f1, f2],
        "plots": [plot(device_id, f1["id"]), plot(device_id, f2["id"], area_ha=1.5, vine_count=1000)],
        "visits": [visit(device_id, f1["id"]),
                   visit(device_id, None, visit_type="GROUP_TRAINING", attendees_total=30, attendees_female=12)],
        # East Sepik: 10 kg at K50 and 30 kg at K70 -> weighted K65/kg
        "purchases": [purchase(device_id, f1["id"], quantity_kg=10.0, price_per_kg_toea=5_000),
                      purchase(device_id, f1["id"], quantity_kg=30.0, price_per_kg_toea=7_000),
                      purchase(device_id, f2["id"], quantity_kg=5.0, price_per_kg_toea=4_000, grade="C",
                               seller_name="=HYPERLINK(\"http://x\")")],
        "inspections": [inspection(device_id, f1["id"]),
                        inspection(device_id, f2["id"], grade="B", suggested_grade="A"),
                        inspection(device_id, f2["id"], grade="REJECT", suggested_grade="REJECT", mould_present=True)],
    }
    r = client.post("/api/v1/sync/push", json=batch, headers=headers)
    assert r.json()["conflicts"] == []
    return f1, f2


def test_dashboard_needs_sign_in(client):
    for path in ("/api/dashboard/summary", "/api/dashboard/map", "/api/export/farmers.csv", "/api/admin/devices"):
        assert client.get(path).status_code == 401


def test_wrong_password_and_rate_limit(client):
    for _ in range(10):
        assert client.post("/api/auth/login", json={"email": "admin@spiceboard.test", "password": "nope"}).status_code == 401
    r = client.post("/api/auth/login", json={"email": "admin@spiceboard.test", "password": ADMIN_PASSWORD})
    assert r.status_code == 429


def test_session_cookie_is_httponly(client):
    r = client.post("/api/auth/login", json={"email": "ADMIN@spiceboard.test", "password": ADMIN_PASSWORD})
    cookie = r.headers["set-cookie"].lower()
    assert "httponly" in cookie and "samesite=strict" in cookie
    assert client.get("/api/auth/me").json()["role"] == "ADMIN"
    client.post("/api/auth/logout")
    assert client.get("/api/auth/me").status_code == 401


def test_summary(admin, device):
    _seed(admin, device)
    s = admin.get("/api/dashboard/summary").json()
    assert s["farmers"] == {"total": 2, "female": 1, "male": 1, "new_in_period": 2}
    assert s["plots"]["total"] == 2 and s["plots"]["area_ha"] == 2.0 and s["plots"]["with_boundary"] == 2
    assert s["visits"] == {"farm_visits": 1, "trainings": 1, "attendees": 30, "attendees_female": 12}
    assert s["purchases"]["total"] == 3 and s["purchases"]["kg"] == 45.0
    assert s["purchases"]["value_toea"] == 50_000 + 210_000 + 20_000  # a number, not a string
    assert s["plots"]["vines"] == 1400
    assert s["inspections"] == {"total": 3, "kg": 15.0, "rejected": 1, "overridden": 1}
    assert s["sync"]["devices"] == 1 and s["sync"]["officers"] == 1

    east = admin.get("/api/dashboard/summary", params={"province": "East Sepik"}).json()
    assert east["farmers"]["total"] == 1
    assert east["purchases"]["kg"] == 40.0
    assert east["purchases"]["avg_price_toea_per_kg"] == 6_500
    # Group training has no farmer, so it has no province.
    assert east["visits"]["trainings"] == 0


def test_prices_are_weighted_by_quantity(admin, device):
    _seed(admin, device)
    rows = admin.get("/api/dashboard/prices", params={"commodity": "VANILLA", "form": "GREEN"}).json()["rows"]
    by_grade = {r["grade"]: r for r in rows}
    assert by_grade["A"]["price_toea_per_kg"] == 6_500 and by_grade["A"]["kg"] == 40.0
    assert by_grade["C"]["price_toea_per_kg"] == 4_000
    assert admin.get("/api/dashboard/prices", params={"form": "CURED"}).json()["rows"] == []


def test_grades_districts_and_map(admin, device):
    _seed(admin, device)
    grades = admin.get("/api/dashboard/grades").json()["rows"]
    assert [g["grade"] for g in grades] == ["A", "B", "REJECT"]
    assert grades[1]["overridden"] == 1

    districts = admin.get("/api/dashboard/districts").json()["rows"]
    assert [(d["province"], d["district"], d["farmers"], d["plots"]) for d in districts] == [
        ("East Sepik", "Wewak", 1, 1), ("West Sepik", "Aitape", 1, 1)]
    assert districts[0]["purchased_kg"] == 40.0
    assert districts[0]["purchased_toea"] == 260_000

    fc = admin.get("/api/dashboard/map").json()
    layers = [f["properties"]["layer"] for f in fc["features"]]
    assert layers.count("plot") == 2 and layers.count("purchase") == 3 and layers.count("boundary") == 2
    pt = next(f for f in fc["features"] if f["properties"]["layer"] == "plot")
    assert pt["geometry"]["type"] == "Point"

    assert admin.get("/api/dashboard/filters").json()["provinces"] == ["East Sepik", "West Sepik"]
    assert len(admin.get("/api/dashboard/recent-purchases").json()["rows"]) == 3


def test_csv_export_escapes_formulas(admin, device):
    _seed(admin, device)
    r = admin.get("/api/export/purchases.csv")
    assert r.status_code == 200
    assert r.headers["content-type"].startswith("text/csv")
    text = r.content.decode("utf-8-sig")
    assert text.splitlines()[0].startswith("id,seller_type,farmer_id")
    assert "'=HYPERLINK" in text
    assert admin.get("/api/export/secrets.csv").status_code == 422


def test_viewer_cannot_administer(admin):
    r = admin.post("/api/admin/staff", json={"email": "viewer@spiceboard.test", "display_name": "Viewer",
                                             "password": "viewer-password-1", "role": "VIEWER"})
    assert r.status_code == 201
    admin.post("/api/auth/logout")
    admin.post("/api/auth/login", json={"email": "viewer@spiceboard.test", "password": "viewer-password-1"})
    assert admin.get("/api/dashboard/summary").status_code == 200
    assert admin.post("/api/admin/enrollment-codes", json={"label": "x"}).status_code == 403
    assert admin.get("/api/admin/staff").status_code == 403


def test_conflict_review(admin, device):
    device_id, headers = device
    f = farmer(device_id, consent_given=False)
    admin.post("/api/v1/sync/push", json={"farmers": [f]}, headers=headers)
    conflicts = admin.get("/api/admin/conflicts").json()
    assert len(conflicts) == 1 and conflicts[0]["device_label"] == "Wewak phone 1"
    assert admin.post(f"/api/admin/conflicts/{conflicts[0]['id']}/resolve").status_code == 204
    assert admin.get("/api/admin/conflicts").json() == []
    with psycopg.connect(DB_URL) as conn:
        assert conn.execute("SELECT resolution FROM sync_conflicts").fetchone() == ("KEPT_SERVER",)


def test_healthz_and_security_headers(client):
    r = client.get("/healthz")
    assert r.json() == {"ok": True}
    assert r.headers["x-content-type-options"] == "nosniff"
