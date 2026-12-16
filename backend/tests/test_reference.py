import psycopg

from .conftest import DB_URL, inspection, login_as

STATUTORY = {
    "POD_SEED": {"VANILLA", "CARDAMOM", "NUTMEG", "ANNATTO"},
    "ROOT_BARK": {"GINGER", "TURMERIC", "CINNAMON"},
    "FRUIT_BUD_LEAF": {"PEPPER", "CLOVES", "MINT", "CHILLI"},
}


def _restore(code):
    with psycopg.connect(DB_URL, autocommit=True) as conn:
        conn.execute("DELETE FROM grade_rules WHERE commodity = %s", (code,))
        conn.execute("DELETE FROM stabilization_accounts WHERE commodity = %s", (code,))
        conn.execute("DELETE FROM commodities WHERE code = %s", (code,))


def test_eleven_regulated_categories_seeded(admin):
    ref = admin.get("/api/reference").json()
    regulated = [c for c in ref["commodities"] if c["regulated"]]
    assert len(regulated) == 11
    for category, codes in STATUTORY.items():
        assert {c["code"] for c in regulated if c["category"] == category} == codes
    chilli = next(c for c in regulated if c["code"] == "CHILLI")
    assert "paprika" in chilli["includes"] and "tabasco" in chilli["includes"]
    assert next(c for c in regulated if c["code"] == "VANILLA")["grading"] == "VANILLA"
    # Every generic spice has grade limits to suggest a grade from.
    generic = {c["code"] for c in regulated if c["grading"] == "GENERIC"}
    assert {r["commodity"] for r in ref["grade_rules"]} == generic


def test_board_can_add_a_spice_and_phones_receive_it(admin, device):
    _, headers = device
    first = admin.get("/api/v1/sync/pull", headers=headers).json()["reference"]
    etag = first["etag"]
    assert admin.get(f"/api/v1/sync/pull?reference_etag={etag}", headers=headers).json()["reference"] is None
    try:
        r = admin.put("/api/reference/commodities/LEMONGRASS",
                      json={"name": "Lemongrass", "category": "FRUIT_BUD_LEAF", "sort_order": 120})
        assert r.status_code == 200, r.text
        assert admin.put("/api/reference/commodities/lemon grass", json={"name": "x", "category": "OTHER"}).status_code == 422
        r = admin.put("/api/reference/grade-rules/LEMONGRASS",
                      json=[{"grade": "A", "max_moisture_pct": 10}, {"grade": "B", "max_moisture_pct": 12}])
        assert r.status_code == 200, r.text
        again = admin.get(f"/api/v1/sync/pull?reference_etag={etag}", headers=headers).json()["reference"]
        assert again["etag"] != etag
        assert "LEMONGRASS" in [c["code"] for c in again["commodities"]]
        assert len([g for g in again["grade_rules"] if g["commodity"] == "LEMONGRASS"]) == 2

        # A phone record for the new spice is accepted; so is generic grading data.
        lot = inspection(device[0], None, commodity="LEMONGRASS", form="DRIED", bean_length_cm=None, colour=None,
                         moisture_pct=10.5, foreign_matter_pct=0.4, defects_pct=1.5, grade="A")
        r = admin.post("/api/v1/sync/push", json={"inspections": [lot]}, headers=headers).json()
        assert r["conflicts"] == [] and len(r["accepted"]) == 1
        with psycopg.connect(DB_URL) as conn:
            row = conn.execute("SELECT foreign_matter_pct, defects_pct FROM inspection_lots WHERE id = %s",
                               (lot["id"],)).fetchone()
        assert row == (0.4, 1.5)
    finally:
        _restore("LEMONGRASS")


def test_only_admins_configure_and_codes_are_checked(admin):
    admin.post("/api/admin/staff", json={"email": "v@sb.test", "display_name": "V", "password": "viewer-pass-1",
                                         "role": "VIEWER"})
    bid = admin.post("/api/register/businesses", json={"name": "Spice Co", "kinds": ["BUYER"]}).json()["id"]
    base = {"business_id": bid, "licence_type": "BUYER"}
    assert admin.post("/api/register/licences", json={**base, "commodities": ["SAFFRON"]}).status_code == 422
    assert admin.post("/api/register/licences", json={**base, "commodities": ["OTHER"]}).status_code == 422
    assert admin.post("/api/register/licences", json={**base, "commodities": ["CLOVES", "MINT"]}).status_code == 201
    login_as(admin, "v@sb.test", "viewer-pass-1")
    assert admin.get("/api/reference").status_code == 200
    assert admin.put("/api/reference/commodities/X1", json={"name": "X", "category": "OTHER"}).status_code == 403
