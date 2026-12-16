
from .conftest import inspection, login_as, purchase
from .test_register import _business, _licence

PERIOD = "2026-11"


def _exporter(admin, device):
    """An exporter with a licence, two inspected lots and one reject, and its own login."""
    device_id, headers = device
    bid = _business(admin, "Wewak Vanilla Exports", kinds=["EXPORTER"])
    _licence(admin, bid, licence_type="EXPORTER", licence_no="EX-100", issued_on="2026-01-01", expires_on="2026-12-31")
    lots = [inspection(device_id, None, lot_code="ESP-AAA111", weight_kg=100.0),
            inspection(device_id, None, lot_code="ESP-BBB222", weight_kg=50.0),
            inspection(device_id, None, lot_code="ESP-REJ333", weight_kg=20.0, grade="REJECT")]
    buys = [purchase(device_id, None, buyer_licence_no="EX-100", quantity_kg=80.0,
                     purchase_date=1_794_000_000_000)]  # 2026-11-07
    r = admin.post("/api/v1/sync/push", json={"inspections": lots, "purchases": buys}, headers=headers)
    assert r.json()["conflicts"] == []
    r = admin.post("/api/admin/staff", json={"email": "ops@wve.test", "display_name": "WVE Ops",
                                             "password": "exporter-pass-1", "role": "EXPORTER", "business_id": bid})
    assert r.status_code == 201, r.text
    return bid


LINE = {"ship_date": "2026-11-20", "commodity": "VANILLA", "form": "CURED", "grade": "A", "quantity_kg": 150.0,
        "fob_value_toea": 4_500_000_00, "destination_country": "France", "invoice_no": "INV-9",
        "phyto_cert_no": "NAQIA-1", "transport_doc_no": "AWB-1", "origin_cert_no": "CO-1",
        "lot_codes": ["esp-aaa111", "ESP-BBB222"]}


def test_exporter_submits_and_board_reviews(admin, device):
    bid = _exporter(admin, device)
    assert admin.post("/api/admin/staff", json={"email": "x@y.test", "display_name": "X", "password": "long-enough-pw",
                                                "role": "EXPORTER"}).status_code == 422

    login_as(admin, "ops@wve.test", "exporter-pass-1")
    me = admin.get("/api/auth/me").json()
    assert me["role"] == "EXPORTER" and me["business_name"] == "Wewak Vanilla Exports"
    # Exporters see nothing of the field data or other businesses.
    for path in ("/api/dashboard/summary", "/api/register/businesses", "/api/admin/devices", "/api/cases",
                 "/api/export/farmers.csv", f"/api/returns/overview/{PERIOD}"):
        assert admin.get(path).status_code == 403, path
    assert admin.post("/api/returns", json={"period": "2099-01"}).status_code == 422

    rid = admin.post("/api/returns", json={"period": PERIOD}).json()["id"]
    assert admin.post("/api/returns", json={"period": PERIOD}).status_code == 409
    assert admin.post(f"/api/returns/{rid}/submit").status_code == 422  # empty, not nil
    bad = {**LINE, "ship_date": "2026-10-31"}
    assert admin.put(f"/api/returns/{rid}", json={"consignments": [bad]}).status_code == 422
    assert admin.put(f"/api/returns/{rid}", json={"consignments": [LINE]}).status_code == 200

    pdf = b"%PDF-1.4 fake invoice"
    r = admin.post(f"/api/returns/{rid}/documents", params={"kind": "INVOICE", "filename": "../inv 9.pdf"}, content=pdf)
    assert r.status_code == 201 and r.json()["content_type"] == "application/pdf"
    assert admin.post(f"/api/returns/{rid}/documents", params={"kind": "OTHER", "filename": "x.exe"},
                      content=b"MZ\x90\x00").status_code == 415

    detail = admin.get(f"/api/returns/{rid}").json()
    assert detail["editable"] is True and detail["documents"][0]["filename"] == "inv 9.pdf"
    assert detail["consignments"][0]["lot_codes"] == ["ESP-AAA111", "ESP-BBB222"]
    rec = detail["reconciliation"]
    assert rec["declared_kg"] == 150.0 and rec["inspected_kg_of_named_lots"] == 150.0
    assert rec["purchases_recorded_kg"] == 80.0 and rec["export_licence_no"] == "EX-100"
    assert rec["checks"] == []
    assert "levy" not in detail  # hidden while the levy is switched off

    doc_id = detail["documents"][0]["id"]
    dl = admin.get(f"/api/returns/{rid}/documents/{doc_id}")
    assert dl.status_code == 200 and dl.content == pdf

    assert admin.post(f"/api/returns/{rid}/submit").json()["status"] == "SUBMITTED"
    assert admin.put(f"/api/returns/{rid}", json={"nil_return": True}).status_code == 409
    assert admin.post(f"/api/returns/{rid}/review", json={"decision": "ACCEPTED"}).status_code == 403

    login_as(admin, "admin@spiceboard.test", "correct horse battery")
    assert admin.post(f"/api/returns/{rid}/review", json={"decision": "QUERIED"}).status_code == 422
    assert admin.post(f"/api/returns/{rid}/review",
                      json={"decision": "QUERIED", "note": "Attach the phyto certificate"}).status_code == 200

    login_as(admin, "ops@wve.test", "exporter-pass-1")
    listed = admin.get("/api/returns").json()
    assert listed[0]["status"] == "QUERIED" and listed[0]["review_note"] == "Attach the phyto certificate"
    admin.post(f"/api/returns/{rid}/submit")

    login_as(admin, "admin@spiceboard.test", "correct horse battery")
    assert admin.post(f"/api/returns/{rid}/review", json={"decision": "ACCEPTED"}).status_code == 200
    ov = admin.get(f"/api/returns/overview/{PERIOD}").json()
    row = ov["exporters"][0]
    assert (row["business_name"], row["status"], row["declared_kg"], row["inspected_kg"]) == \
        ("Wewak Vanilla Exports", "ACCEPTED", 150.0, 150.0)
    assert ov["declared_by_crop"] == [{"commodity": "VANILLA", "declared_kg": 150.0}]
    assert "levy" not in ov
    assert bid


def test_reconciliation_flags(admin, device):
    bid = _exporter(admin, device)
    other = _business(admin, "Other Exporter", kinds=["EXPORTER"])
    rid_other = admin.post("/api/returns", json={"period": PERIOD, "business_id": other}).json()["id"]
    admin.put(f"/api/returns/{rid_other}", json={"consignments": [{**LINE, "lot_codes": ["ESP-BBB222"], "quantity_kg": 50}]})

    rid = admin.post("/api/returns", json={"period": PERIOD, "business_id": bid}).json()["id"]
    lines = [{**LINE, "quantity_kg": 200.0, "phyto_cert_no": None,
              "lot_codes": ["ESP-AAA111", "ESP-BBB222", "ESP-REJ333", "ESP-NOPE"]},
             {**LINE, "invoice_no": "INV-10", "lot_codes": []}]
    admin.put(f"/api/returns/{rid}", json={"consignments": lines})
    checks = admin.get(f"/api/returns/{rid}").json()["reconciliation"]["checks"]
    codes = {(c["code"], c["line"]) for c in checks}
    assert codes == {("UNKNOWN_LOTS", 1), ("REJECTED_LOTS", 1), ("LOTS_CLAIMED_TWICE", 1),
                     ("MORE_THAN_INSPECTED", 1), ("NO_PHYTO_CERT", 1), ("NO_LOTS", 2)}
    other_checks = {c["code"] for c in admin.get(f"/api/returns/{rid_other}").json()["reconciliation"]["checks"]}
    assert "NO_EXPORT_LICENCE" in other_checks and "LOTS_CLAIMED_TWICE" in other_checks

    # The exporter login only ever sees its own business.
    login_as(admin, "ops@wve.test", "exporter-pass-1")
    assert [r["id"] for r in admin.get("/api/returns").json()] == [rid]
    assert admin.get(f"/api/returns/{rid_other}").status_code == 404
    assert admin.post("/api/returns", json={"period": "2026-10", "business_id": other}).status_code == 201
    assert {r["business_name"] for r in admin.get("/api/returns").json()} == {"Wewak Vanilla Exports"}


def test_viewer_reads_only_and_late_returns(admin, device):
    _exporter(admin, device)
    admin.post("/api/admin/staff", json={"email": "v@b.test", "display_name": "V", "password": "long-enough-pw",
                                         "role": "VIEWER"})
    ov = admin.get("/api/returns/overview/2026-10").json()
    assert ov["exporters"][0]["return_id"] is None and ov["exporters"][0]["late"] is True
    login_as(admin, "v@b.test", "long-enough-pw")
    assert admin.post("/api/returns", json={"period": "2026-10", "business_id": ov["exporters"][0]["business_id"]}).status_code == 403


def test_levy_appears_once_the_board_sets_rates(admin, device):
    bid = _exporter(admin, device)
    rid = admin.post("/api/returns", json={"period": PERIOD, "business_id": bid}).json()["id"]
    admin.put(f"/api/returns/{rid}", json={"consignments": [LINE, {**LINE, "commodity": "CARDAMOM", "lot_codes": []}]})
    admin.post(f"/api/returns/{rid}/submit")
    assert admin.get("/api/auth/features").json() == {"levy_enabled": False, "public_register": False}

    # Vanilla K15/kg; cardamom has no rate yet, so its line is flagged rather than charged.
    r = admin.post("/api/finance/levy-rates", json={"kind": "EXPORT", "commodity": "VANILLA", "rate": 1500,
                                                    "effective_from": "2026-01-01"})
    assert r.status_code == 201, r.text
    detail = admin.get(f"/api/returns/{rid}").json()
    assert detail["levy"]["amount_toea"] == 225_000
    assert [p["code"] for p in detail["levy"]["problems"]] == ["RATE_MISSING"]
    assert admin.get(f"/api/returns/overview/{PERIOD}").json()["levy"]["amount_toea"] == 225_000
    assert admin.get("/api/auth/features").json()["levy_enabled"] is True
