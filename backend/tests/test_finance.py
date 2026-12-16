"""Levy rates and the Spice Stabilization Fund: rate lookup, ring-fenced accounts, bounties."""

from datetime import date

import psycopg

from app import levy

from .conftest import ADMIN_PASSWORD, DB_URL, farmer, login_as
from .test_reference import _restore


def _rate(client, **kw):
    body = {"kind": "EXPORT", "commodity": "VANILLA", "rate": 1500, "effective_from": "2026-01-01", **kw}
    r = client.post("/api/finance/levy-rates", json=body)
    assert r.status_code == 201, r.text
    return r.json()["id"]


def _finance_user(admin, email="fin@b.test"):
    r = admin.post("/api/admin/staff", json={"email": email, "display_name": "Finance", "password": "long-enough-pw",
                                             "role": "FINANCE"})
    assert r.status_code == 201, r.text


def test_rate_lookup_by_grade_date_and_basis(admin):
    _rate(admin)                                                    # all grades from 1 Jan
    _rate(admin, grade="A", rate=2000)                              # grade A has its own rate
    _rate(admin, rate=1800, effective_from="2026-07-01")            # new all-grades rate from July
    _rate(admin, commodity="CARDAMOM", basis="PCT_FOB", rate=2.5)
    assert admin.post("/api/finance/levy-rates", json={"kind": "EXPORT", "commodity": "VANILLA", "rate": 1,
                                                       "effective_from": "2026-01-01"}).status_code == 409
    assert admin.post("/api/finance/levy-rates", json={"kind": "EXPORT", "commodity": "OTHER", "rate": 1,
                                                       "effective_from": "2026-01-01"}).status_code == 422

    with psycopg.connect(DB_URL, row_factory=psycopg.rows.dict_row) as conn:
        def r(grade, on, commodity="VANILLA"):
            return levy.rate_for(conn, "EXPORT", commodity, grade, date.fromisoformat(on))
        assert float(r("A", "2026-03-01")["rate"]) == 2000
        assert float(r("B", "2026-03-01")["rate"]) == 1500
        assert float(r(None, "2026-08-01")["rate"]) == 1800
        assert float(r("A", "2026-08-01")["rate"]) == 2000        # the grade's own rate still wins
        assert r(None, "2025-12-31") is None
        pct = r(None, "2026-03-01", "CARDAMOM")
        assert levy.amount(pct, 100, 1_000_000) == 25_000          # 2.5% of K10,000
        assert levy.amount(pct, 100, None) is None

    # Rates reach the phones in the reference snapshot.
    ref = admin.get("/api/reference").json()
    assert {x["commodity"] for x in ref["levy_rates"]} == {"VANILLA", "CARDAMOM"}
    assert any(b["commodity"] == "CLOVES" for b in ref["price_bands"])


def test_viewer_cannot_set_rates(admin):
    admin.post("/api/admin/staff", json={"email": "v@b.test", "display_name": "V", "password": "long-enough-pw",
                                         "role": "VIEWER"})
    login_as(admin, "v@b.test", "long-enough-pw")
    assert admin.get("/api/finance/levy-rates").status_code == 200
    assert admin.post("/api/finance/levy-rates", json={"kind": "EXPORT", "commodity": "VANILLA", "rate": 1,
                                                       "effective_from": "2026-01-01"}).status_code == 403


def test_new_regulated_commodity_gets_its_own_account(admin):
    try:
        admin.put("/api/reference/commodities/LEMONGRASS", json={"name": "Lemongrass", "category": "FRUIT_BUD_LEAF"})
        assert any(a["commodity"] == "LEMONGRASS" for a in admin.get("/api/finance/fund").json())
    finally:
        _restore("LEMONGRASS")


def test_bounty_paid_only_from_its_own_spice_account(admin, device):
    device_id, headers = device
    f = farmer(device_id)
    assert admin.post("/api/v1/sync/push", json={"farmers": [f]}, headers=headers).status_code == 200
    _finance_user(admin)

    # Vanilla's market is depressed: floor K15, price K10, half the gap (K2.50/kg) capped at K2/kg.
    assert admin.put("/api/finance/fund/VANILLA", json={"levy_trigger_toea_per_kg": 3000, "bounty_floor_toea_per_kg": 1500,
                                                       "bounty_share_pct": 50, "bounty_cap_toea_per_kg": 200}).status_code == 200
    assert admin.put("/api/finance/fund/VANILLA", json={"levy_trigger_toea_per_kg": 1000,
                                                       "bounty_floor_toea_per_kg": 1500}).status_code == 422
    admin.put("/api/finance/prices/VANILLA/2026-10", json={"price_toea_per_kg": 1000, "source": "Board survey"})
    # Plenty of money in the pepper account, little in vanilla's.
    assert admin.post("/api/finance/fund/PEPPER/adjustments", json={"amount_toea": 10_000_000, "note": "Opening balance"}).status_code == 201
    assert admin.post("/api/finance/fund/VANILLA/adjustments", json={"amount_toea": 10_000, "note": "Opening balance"}).status_code == 201
    assert admin.post("/api/finance/fund/VANILLA/adjustments", json={"amount_toea": -20_000, "note": "Too much"}).status_code == 409

    r = admin.post("/api/finance/bounties", json={"commodity": "VANILLA", "period": "2026-10", "farmer_id": f["id"],
                                                  "quantity_kg": 100})
    assert r.status_code == 201, r.text
    assert r.json() == {"id": r.json()["id"], "rate_toea_per_kg": 200, "amount_toea": 20_000}
    bid = r.json()["id"]
    # Separation of duties: the assessor cannot approve.
    assert admin.post(f"/api/finance/bounties/{bid}/approve", json={}).status_code == 403
    login_as(admin, "fin@b.test", "long-enough-pw")
    assert admin.post(f"/api/finance/bounties/{bid}/pay", json={"payment_ref": "CHQ-1"}).status_code == 409   # not approved
    assert admin.post(f"/api/finance/bounties/{bid}/approve", json={}).status_code == 200
    # K200 due, K100 in the vanilla account: refused although pepper's account holds K100,000.
    r = admin.post(f"/api/finance/bounties/{bid}/pay", json={"payment_ref": "CHQ-1"})
    assert r.status_code == 409 and "Other spices" in r.json()["detail"]
    login_as(admin, "admin@spiceboard.test", ADMIN_PASSWORD)
    admin.post("/api/finance/fund/VANILLA/adjustments", json={"amount_toea": 50_000, "note": "Board top-up"})
    r = admin.post(f"/api/finance/bounties/{bid}/pay", json={"payment_ref": "CHQ-1"})
    assert r.status_code == 200, r.text
    assert r.json()["balance_toea"] == 40_000
    fund = {a["commodity"]: a for a in admin.get("/api/finance/fund").json()}
    assert fund["VANILLA"]["bounties_toea"] == 20_000 and fund["VANILLA"]["market"] == "DEPRESSED"
    assert fund["PEPPER"]["balance_toea"] == 10_000_000
    assert admin.get(f"/api/finance/bounties?farmer_id={f['id']}").json()[0]["status"] == "PAID"

    # No bounty when the market is not depressed, or with no price for the month.
    admin.put("/api/finance/prices/VANILLA/2026-11", json={"price_toea_per_kg": 2000})
    r = admin.post("/api/finance/bounties", json={"commodity": "VANILLA", "period": "2026-11", "grower_name": "X", "quantity_kg": 5})
    assert r.status_code == 422 and r.json()["detail"]["reason"] == "PRICE_NOT_BELOW_FLOOR"
    r = admin.post("/api/finance/bounties", json={"commodity": "VANILLA", "period": "2026-12", "grower_name": "X", "quantity_kg": 5})
    assert r.json()["detail"]["reason"] == "NO_PRICE"


def test_bounty_rules():
    acct = {"active": True, "bounty_floor_toea_per_kg": 1500, "bounty_share_pct": 50, "bounty_cap_toea_per_kg": None,
            "levy_trigger_toea_per_kg": 3000}
    assert levy.bounty_rate(acct, 1000) == (250, None)
    assert levy.bounty_rate({**acct, "bounty_cap_toea_per_kg": 100}, 1000) == (100, None)
    assert levy.bounty_rate(acct, 1500) == (None, "PRICE_NOT_BELOW_FLOOR")
    assert levy.bounty_rate({**acct, "active": False}, 1000) == (None, "ACCOUNT_CLOSED")
    assert levy.bounty_rate({**acct, "bounty_floor_toea_per_kg": None}, 1000) == (None, "NO_FLOOR")
    assert levy.market_favourable(acct, {"price_toea_per_kg": 3000}) == (True, None)
    assert levy.market_favourable(acct, {"price_toea_per_kg": 2999}) == (False, "PRICE_BELOW_TRIGGER")
    assert levy.market_favourable(acct, None) == (False, "NO_PRICE")
    assert levy.market_favourable({**acct, "levy_trigger_toea_per_kg": None}, None) == (True, None)
