"""Levy rates and the Spice Stabilization Fund (Finance tab).

    GET  /api/finance/levy-rates                      every rate, past and future (Board)
    POST /api/finance/levy-rates                      add a rate (finance)
    PUT  /api/finance/levy-rates/{id}                 change a rate (finance)
    GET  /api/finance/fund                            accounts: balance, price band, latest price
    PUT  /api/finance/fund/{commodity}                set an account's price band (finance)
    GET  /api/finance/fund/{commodity}/transactions   that account's ledger
    POST /api/finance/fund/{commodity}/adjustments    opening balance or correction (admin)
    PUT  /api/finance/prices/{commodity}/{YYYY-MM}    monthly reference price (finance)
    GET  /api/finance/prices                          recent reference prices
    POST /api/finance/bounties                        assess a grower bounty (finance)
    GET  /api/finance/bounties                        list
    POST /api/finance/bounties/{id}/approve|reject|pay

Every spice has its own ring-fenced account. Levies are credited to the spice's account when an
export clearance's stabilization levy is paid (clearances.py); bounties are paid only from the
same spice's account, and never beyond its balance (the account row is locked while paying).
"""

import uuid
from datetime import date
from typing import Annotated, Literal

from fastapi import APIRouter, HTTPException, Path, Query, status
from pydantic import BaseModel, Field, model_validator

from . import levy, reference
from .audit import audit
from .auth import Admin, Conn, Finance, Staff

router = APIRouter(prefix="/api/finance")

PERIOD_RE = r"^\d{4}-(0[1-9]|1[0-2])$"
Money = Annotated[int, Field(ge=0, le=10_000_000_00)]


def _period(p: str) -> date:
    return date(int(p[:4]), int(p[5:7]), 1)


# ------------------------------------------------------------------ reference snapshot sections


def levy_rates(conn, current_only: bool = False) -> list[dict]:
    where = "WHERE effective_to IS NULL OR effective_to >= (now() AT TIME ZONE 'Pacific/Port_Moresby')::date" \
        if current_only else ""
    rows = conn.execute(
        "SELECT id, kind, commodity, grade, basis, rate, effective_from, effective_to, note FROM levy_rates"
        f" {where} ORDER BY commodity, kind, grade NULLS FIRST, effective_from"
    ).fetchall()
    return [{**r, "id": str(r["id"]), "rate": float(r["rate"])} for r in rows]


def price_bands(conn) -> list[dict]:
    """Each account's band and latest reference price: what phones need to judge bounties offline."""
    rows = conn.execute(
        "SELECT a.commodity, a.active, a.levy_trigger_toea_per_kg, a.bounty_floor_toea_per_kg,"
        " a.bounty_share_pct, a.bounty_cap_toea_per_kg,"
        " p.period, p.price_toea_per_kg FROM stabilization_accounts a"
        " LEFT JOIN LATERAL (SELECT to_char(period, 'YYYY-MM') AS period, price_toea_per_kg FROM market_prices m"
        "   WHERE m.commodity = a.commodity ORDER BY m.period DESC LIMIT 1) p ON true ORDER BY a.commodity"
    ).fetchall()
    return [{**r, "bounty_share_pct": float(r["bounty_share_pct"])} for r in rows]


reference.SNAPSHOT_SECTIONS["levy_rates"] = lambda conn: levy_rates(conn, current_only=True)
reference.SNAPSHOT_SECTIONS["price_bands"] = price_bands


def _open_account(conn, code: str, vals: dict) -> None:
    """Every regulated spice gets its own fund account (commodity hook)."""
    if vals.get("regulated"):
        conn.execute("INSERT INTO stabilization_accounts (commodity) VALUES (%s) ON CONFLICT DO NOTHING", (code,))


reference.COMMODITY_HOOKS.append(_open_account)


# ------------------------------------------------------------------ levy rates


class LevyRateIn(BaseModel):
    kind: Literal["EXPORT", "STABILIZATION"]
    commodity: Annotated[str, Field(pattern=reference.CODE_PATTERN)]
    grade: Annotated[str, Field(pattern=r"^[A-Z0-9_]{1,16}$")] | None = None
    basis: Literal["PER_KG", "PCT_FOB"] = "PER_KG"
    rate: Annotated[float, Field(ge=0, le=1_000_000)]
    effective_from: date
    effective_to: date | None = None
    note: Annotated[str, Field(max_length=500)] | None = None

    @model_validator(mode="after")
    def _check(self):
        if self.effective_to and self.effective_to < self.effective_from:
            raise ValueError("effective_to is before effective_from")
        if self.basis == "PCT_FOB" and self.rate > 100:
            raise ValueError("a percentage rate is at most 100")
        return self


@router.get("/levy-rates")
def list_levy_rates(_: Staff, conn: Conn) -> list[dict]:
    return levy_rates(conn)


def _save_rate(conn, user, rate_id: uuid.UUID, body: LevyRateIn, action: str) -> None:
    reference.require_commodities(conn, [body.commodity], regulated=True)
    vals = body.model_dump()
    cols = ("kind", "commodity", "grade", "basis", "rate", "effective_from", "effective_to", "note")
    try:
        with conn.transaction():
            if action == "create":
                conn.execute(
                    f"INSERT INTO levy_rates (id, {', '.join(cols)}, updated_by)"
                    f" VALUES (%s, {', '.join(['%s'] * len(cols))}, %s)",
                    [rate_id, *[vals[c] for c in cols], user.id],
                )
            else:
                cur = conn.execute(
                    f"UPDATE levy_rates SET {', '.join(f'{c} = %s' for c in cols)}, updated_at = now(), updated_by = %s"
                    " WHERE id = %s",
                    [*[vals[c] for c in cols], user.id, rate_id],
                )
                if cur.rowcount == 0:
                    raise HTTPException(status.HTTP_404_NOT_FOUND, "No such rate")
            audit(conn, user, action, "levy_rate", str(rate_id), {k: str(v) for k, v in vals.items()})
    except HTTPException:
        raise
    except Exception as e:  # the unique index: one rate per kind, commodity, grade and start date
        if "levy_rates_key" in str(e):
            raise HTTPException(status.HTTP_409_CONFLICT, "A rate for that spice, grade and start date already exists")
        raise


@router.post("/levy-rates", status_code=201)
def create_levy_rate(body: LevyRateIn, user: Finance, conn: Conn) -> dict:
    rate_id = uuid.uuid4()
    _save_rate(conn, user, rate_id, body, "create")
    return {"id": str(rate_id)}


@router.put("/levy-rates/{rate_id}")
def update_levy_rate(rate_id: uuid.UUID, body: LevyRateIn, user: Finance, conn: Conn) -> dict:
    _save_rate(conn, user, rate_id, body, "update")
    return {"id": str(rate_id)}


# ------------------------------------------------------------------ fund accounts


@router.get("/fund")
def fund(_: Staff, conn: Conn) -> list[dict]:
    bands = price_bands(conn)
    totals = {r["commodity"]: r for r in conn.execute(
        "SELECT commodity, coalesce(sum(amount_toea), 0)::bigint AS balance_toea,"
        " coalesce(sum(amount_toea) FILTER (WHERE kind = 'LEVY'), 0)::bigint AS levies_toea,"
        " coalesce(-sum(amount_toea) FILTER (WHERE kind = 'BOUNTY'), 0)::bigint AS bounties_toea"
        " FROM fund_transactions GROUP BY commodity").fetchall()}
    pending = {r["commodity"]: r["toea"] for r in conn.execute(
        "SELECT commodity, sum(amount_toea)::bigint AS toea FROM grower_bounties WHERE status IN ('ASSESSED', 'APPROVED')"
        " GROUP BY commodity").fetchall()}
    out = []
    for b in bands:
        t = totals.get(b["commodity"], {})
        price = b["price_toea_per_kg"]
        trigger, floor = b["levy_trigger_toea_per_kg"], b["bounty_floor_toea_per_kg"]
        market = None if price is None else (
            "FAVOURABLE" if trigger is not None and price >= trigger else
            "DEPRESSED" if floor is not None and price < floor else "NORMAL")
        out.append({**b, "balance_toea": t.get("balance_toea", 0), "levies_toea": t.get("levies_toea", 0),
                    "bounties_toea": t.get("bounties_toea", 0), "pending_bounties_toea": pending.get(b["commodity"], 0),
                    "market": market})
    return out


class AccountIn(BaseModel):
    active: bool = True
    levy_trigger_toea_per_kg: Money | None = None
    bounty_floor_toea_per_kg: Money | None = None
    bounty_share_pct: Annotated[float, Field(ge=0, le=100)] = 50
    bounty_cap_toea_per_kg: Money | None = None

    @model_validator(mode="after")
    def _band(self):
        t, f = self.levy_trigger_toea_per_kg, self.bounty_floor_toea_per_kg
        if t is not None and f is not None and f > t:
            raise ValueError("the bounty floor must not be above the levy trigger")
        return self


@router.put("/fund/{commodity}")
def put_account(commodity: str, body: AccountIn, user: Finance, conn: Conn) -> dict:
    vals = body.model_dump()
    with conn.transaction():
        cur = conn.execute(
            "UPDATE stabilization_accounts SET active = %(active)s, levy_trigger_toea_per_kg = %(levy_trigger_toea_per_kg)s,"
            " bounty_floor_toea_per_kg = %(bounty_floor_toea_per_kg)s, bounty_share_pct = %(bounty_share_pct)s,"
            " bounty_cap_toea_per_kg = %(bounty_cap_toea_per_kg)s, updated_at = now(), updated_by = %(by)s"
            " WHERE commodity = %(c)s",
            {**vals, "by": user.id, "c": commodity},
        )
        if cur.rowcount == 0:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "No fund account for that spice")
        audit(conn, user, "update", "stabilization_account", commodity, vals)
    return {"commodity": commodity}


@router.get("/fund/{commodity}/transactions")
def transactions(commodity: str, _: Staff, conn: Conn, limit: int = Query(default=200, ge=1, le=2000)) -> dict:
    if levy.account(conn, commodity) is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "No fund account for that spice")
    rows = conn.execute(
        "SELECT t.id, t.kind, t.amount_toea, t.ref_type, t.ref_id, t.note, t.created_at, u.display_name AS by"
        " FROM fund_transactions t LEFT JOIN staff_users u ON u.id = t.created_by"
        " WHERE t.commodity = %s ORDER BY t.created_at DESC LIMIT %s",
        (commodity, limit),
    ).fetchall()
    return {"commodity": commodity, "balance_toea": levy.balance(conn, commodity), "transactions": rows}


class AdjustmentIn(BaseModel):
    amount_toea: Annotated[int, Field(ge=-10_000_000_00, le=10_000_000_00)]
    note: Annotated[str, Field(min_length=3, max_length=500)]


@router.post("/fund/{commodity}/adjustments", status_code=201)
def adjust(commodity: str, body: AdjustmentIn, user: Admin, conn: Conn) -> dict:
    if body.amount_toea == 0:
        raise HTTPException(422, "Amount must not be zero")
    with conn.transaction():
        if levy.account(conn, commodity, lock=True) is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "No fund account for that spice")
        if levy.balance(conn, commodity) + body.amount_toea < 0:
            raise HTTPException(status.HTTP_409_CONFLICT, "The account cannot go below zero")
        tid = uuid.uuid4()
        conn.execute(
            "INSERT INTO fund_transactions (id, commodity, kind, amount_toea, note, created_by)"
            " VALUES (%s, %s, 'ADJUSTMENT', %s, %s, %s)",
            (tid, commodity, body.amount_toea, body.note, user.id),
        )
        audit(conn, user, "adjust", "stabilization_account", commodity, body.model_dump())
    return {"id": str(tid), "balance_toea": levy.balance(conn, commodity)}


# ------------------------------------------------------------------ reference prices


class PriceIn(BaseModel):
    price_toea_per_kg: Money
    source: Annotated[str, Field(max_length=200)] | None = None


@router.put("/prices/{commodity}/{period}")
def put_price(commodity: str, period: Annotated[str, Path(pattern=PERIOD_RE)], body: PriceIn, user: Finance,
              conn: Conn) -> dict:
    reference.require_commodities(conn, [commodity], regulated=True)
    with conn.transaction():
        conn.execute(
            "INSERT INTO market_prices (commodity, period, price_toea_per_kg, source, updated_by)"
            " VALUES (%s, %s, %s, %s, %s) ON CONFLICT (commodity, period) DO UPDATE SET"
            " price_toea_per_kg = EXCLUDED.price_toea_per_kg, source = EXCLUDED.source,"
            " updated_at = now(), updated_by = EXCLUDED.updated_by",
            (commodity, _period(period), body.price_toea_per_kg, body.source, user.id),
        )
        audit(conn, user, "set_price", "market_price", f"{commodity}/{period}", body.model_dump())
    return {"commodity": commodity, "period": period}


@router.get("/prices")
def prices(_: Staff, conn: Conn, commodity: str | None = None) -> list[dict]:
    where, params = "", []
    if commodity:
        where, params = "WHERE commodity = %s", [commodity]
    return conn.execute(
        "SELECT commodity, to_char(period, 'YYYY-MM') AS period, price_toea_per_kg, source FROM market_prices"
        f" {where} ORDER BY period DESC, commodity LIMIT 500",
        params,
    ).fetchall()


# ------------------------------------------------------------------ grower bounties


class BountyIn(BaseModel):
    commodity: Annotated[str, Field(pattern=reference.CODE_PATTERN)]
    period: Annotated[str, Field(pattern=PERIOD_RE)]
    farmer_id: Annotated[str, Field(max_length=64)] | None = None
    grower_name: Annotated[str, Field(min_length=1, max_length=200)] | None = None
    quantity_kg: Annotated[float, Field(gt=0, le=1_000_000)]
    note: Annotated[str, Field(max_length=500)] | None = None


@router.post("/bounties", status_code=201)
def assess_bounty(body: BountyIn, user: Finance, conn: Conn) -> dict:
    """Works out a grower's bounty for a month from that month's reference price and the account's
    band. Refused (422, with the reason) when the market is not depressed for that spice."""
    start = _period(body.period)
    name = body.grower_name
    if body.farmer_id:
        f = conn.execute("SELECT full_name FROM farmers WHERE id = %s AND NOT deleted", (body.farmer_id,)).fetchone()
        if f is None:
            raise HTTPException(422, "No such registered farmer")
        name = name or f["full_name"]
    if not name:
        raise HTTPException(422, "Give the grower's name or choose a registered farmer")
    acct = levy.account(conn, body.commodity)
    price = conn.execute("SELECT price_toea_per_kg FROM market_prices WHERE commodity = %s AND period = %s",
                         (body.commodity, start)).fetchone()
    price_toea = price["price_toea_per_kg"] if price else None
    rate, why = levy.bounty_rate(acct, price_toea)
    if rate is None:
        raise HTTPException(422, {"reason": why, "message": BOUNTY_REASON[why]})
    amount = round(rate * body.quantity_kg)
    bid = uuid.uuid4()
    with conn.transaction():
        conn.execute(
            "INSERT INTO grower_bounties (id, commodity, period, farmer_id, grower_name, quantity_kg, market_price_toea,"
            " floor_toea, rate_toea_per_kg, amount_toea, note, assessed_by)"
            " VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)",
            (bid, body.commodity, start, body.farmer_id, name, body.quantity_kg, price_toea,
             acct["bounty_floor_toea_per_kg"], rate, amount, body.note, user.id),
        )
        audit(conn, user, "assess", "grower_bounty", str(bid), {**body.model_dump(), "amount_toea": amount})
    return {"id": str(bid), "rate_toea_per_kg": rate, "amount_toea": amount}


BOUNTY_REASON = {
    "NO_ACCOUNT": "That spice has no stabilization account",
    "ACCOUNT_CLOSED": "That spice's stabilization account is closed",
    "NO_FLOOR": "No bounty floor price set for that spice",
    "NO_PRICE": "No reference price recorded for that spice and month",
    "PRICE_NOT_BELOW_FLOOR": "The reference price is not below the bounty floor: no bounty is payable",
}


@router.get("/bounties")
def list_bounties(_: Staff, conn: Conn, status_: Annotated[str | None, Query(alias="status")] = None,
                  farmer_id: str | None = None) -> list[dict]:
    where, params = ["TRUE"], []
    if status_:
        where.append("b.status = %s")
        params.append(status_)
    if farmer_id:
        where.append("b.farmer_id = %s")
        params.append(farmer_id)
    return conn.execute(
        "SELECT b.id, b.commodity, to_char(b.period, 'YYYY-MM') AS period, b.farmer_id, b.grower_name, b.quantity_kg,"
        " b.market_price_toea, b.floor_toea, b.rate_toea_per_kg, b.amount_toea, b.status, b.note, b.payment_ref,"
        " b.assessed_at, b.approved_at, b.paid_at, f.village, f.district"
        f" FROM grower_bounties b LEFT JOIN farmers f ON f.id = b.farmer_id WHERE {' AND '.join(where)}"
        " ORDER BY b.assessed_at DESC LIMIT 1000",
        params,
    ).fetchall()


def _bounty(conn, bounty_id: uuid.UUID) -> dict:
    row = conn.execute("SELECT * FROM grower_bounties WHERE id = %s FOR UPDATE", (bounty_id,)).fetchone()
    if row is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "No such bounty")
    return row


class DecisionIn(BaseModel):
    note: Annotated[str, Field(max_length=500)] | None = None


@router.post("/bounties/{bounty_id}/approve")
def approve_bounty(bounty_id: uuid.UUID, body: DecisionIn, user: Finance, conn: Conn) -> dict:
    with conn.transaction():
        b = _bounty(conn, bounty_id)
        if b["status"] != "ASSESSED":
            raise HTTPException(status.HTTP_409_CONFLICT, f"A {b['status'].lower()} bounty cannot be approved")
        # Separation of duties: whoever assessed a bounty does not approve it.
        if b["assessed_by"] == user.id:
            raise HTTPException(status.HTTP_403_FORBIDDEN, "Another finance officer must approve a bounty you assessed")
        conn.execute("UPDATE grower_bounties SET status = 'APPROVED', approved_at = now(), approved_by = %s,"
                     " note = coalesce(%s, note) WHERE id = %s", (user.id, body.note, bounty_id))
        audit(conn, user, "approve", "grower_bounty", str(bounty_id), body.model_dump())
    return {"id": str(bounty_id), "status": "APPROVED"}


@router.post("/bounties/{bounty_id}/reject")
def reject_bounty(bounty_id: uuid.UUID, body: DecisionIn, user: Finance, conn: Conn) -> dict:
    with conn.transaction():
        b = _bounty(conn, bounty_id)
        if b["status"] not in ("ASSESSED", "APPROVED"):
            raise HTTPException(status.HTTP_409_CONFLICT, f"A {b['status'].lower()} bounty cannot be rejected")
        conn.execute("UPDATE grower_bounties SET status = 'REJECTED', note = coalesce(%s, note) WHERE id = %s",
                     (body.note, bounty_id))
        audit(conn, user, "reject", "grower_bounty", str(bounty_id), body.model_dump())
    return {"id": str(bounty_id), "status": "REJECTED"}


class PayIn(BaseModel):
    payment_ref: Annotated[str, Field(min_length=1, max_length=100)]


@router.post("/bounties/{bounty_id}/pay")
def pay_bounty(bounty_id: uuid.UUID, body: PayIn, user: Finance, conn: Conn) -> dict:
    """Pays from the bounty's own spice account only, never beyond that account's balance."""
    with conn.transaction():
        b = _bounty(conn, bounty_id)
        if b["status"] != "APPROVED":
            raise HTTPException(status.HTTP_409_CONFLICT, "Only an approved bounty can be paid")
        levy.account(conn, b["commodity"], lock=True)   # serialise payments from this account
        available = levy.balance(conn, b["commodity"])
        if available < b["amount_toea"]:
            raise HTTPException(status.HTTP_409_CONFLICT,
                                f"The {b['commodity']} account holds {available} toea, less than the bounty."
                                " Other spices' accounts cannot be used.")
        conn.execute(
            "INSERT INTO fund_transactions (id, commodity, kind, amount_toea, ref_type, ref_id, note, created_by)"
            " VALUES (%s, %s, 'BOUNTY', %s, 'grower_bounty', %s, %s, %s)",
            (uuid.uuid4(), b["commodity"], -b["amount_toea"], bounty_id, f"Bounty to {b['grower_name']}", user.id),
        )
        conn.execute("UPDATE grower_bounties SET status = 'PAID', paid_at = now(), paid_by = %s, payment_ref = %s"
                     " WHERE id = %s", (user.id, body.payment_ref, bounty_id))
        audit(conn, user, "pay", "grower_bounty", str(bounty_id), body.model_dump())
    return {"id": str(bounty_id), "status": "PAID", "balance_toea": levy.balance(conn, b["commodity"])}
