"""Export clearance: the Board's pre-shipment check that a spice export may leave the country.

    POST /api/clearances                     apply (exporter account for itself, or Board staff)
    GET  /api/clearances                     list (a business sees its own only)
    GET  /api/clearances/verify              Customs: look up by clearance or invoice number
    GET  /api/clearances/{id}                detail with status and reasons
    POST /api/clearances/{id}/reassess       recompute levies with today's rates (nothing paid yet)
    POST /api/clearances/{id}/payments       record a levy payment (finance)
    POST /api/clearances/{id}/issue          issue the clearance number (finance)
    POST /api/clearances/{id}/cancel         withdraw (nothing paid yet)

Status is worked out every time it is read, never stored, so a licence suspended after the
application blocks the shipment at once:

    CANCELLED          withdrawn
    CLEARED            clearance number issued
    BLOCKED            no export licence covering every regulated spice on the day, or the
                       levy cannot be assessed (no rate set, FOB value missing)
    PROHIBITED         stabilization levy unpaid on a regulated spice: a prohibited export
                       under the Customs Act 1951 until it is paid
    AWAITING_PAYMENT   export levy unpaid
    READY              everything paid; finance may issue the clearance number

No payment is processed here: finance staff record payments received (receipt number), and
Customs only reads. Each levy is paid in full, once (levy_payments is unique per kind).
"""

import uuid
from datetime import date, datetime
from typing import Annotated, Literal

from fastapi import APIRouter, HTTPException, Query, status
from psycopg.types.json import Jsonb
from pydantic import BaseModel, Field

from . import levy, reference
from .audit import audit
from .auth import AnyUser, Conn, Finance, StaffUser
from .licensing import permission
from .register import PNG

router = APIRouter(prefix="/api/clearances")

STATUSES = ("CANCELLED", "CLEARED", "BLOCKED", "PROHIBITED", "AWAITING_PAYMENT", "READY")


def _today() -> date:
    return datetime.now(PNG).date()


# ------------------------------------------------------------------ access


def _may_read(user: StaffUser) -> None:
    if not (user.is_board or user.is_business):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Not allowed")


def _may_apply(user: StaffUser) -> None:
    if not (user.is_business or user.can_edit_register or user.can_manage_finance):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Not allowed")


def _load(conn, user: StaffUser, cid: uuid.UUID, *, lock: bool = False) -> dict:
    row = conn.execute(
        "SELECT c.*, b.name AS business_name FROM export_clearances c JOIN businesses b ON b.id = c.business_id"
        " WHERE c.id = %s" + (" FOR UPDATE OF c" if lock else ""),
        (cid,),
    ).fetchone()
    if row is None or (user.is_business and row["business_id"] != user.business_id):
        raise HTTPException(status.HTTP_404_NOT_FOUND, "No such clearance")
    return row


# ------------------------------------------------------------------ status


def _lines(conn, cid) -> list[dict]:
    return conn.execute(
        "SELECT line_no, commodity, grade, quantity_kg, fob_value_toea, lot_codes, export_levy_toea,"
        " stabilization_levy_toea FROM export_clearance_lines WHERE clearance_id = %s ORDER BY line_no",
        (cid,),
    ).fetchall()


def _payments(conn, cid) -> list[dict]:
    return conn.execute(
        "SELECT p.id, p.kind, p.amount_toea, p.receipt_no, p.paid_on, p.recorded_at, u.display_name AS recorded_by"
        " FROM levy_payments p LEFT JOIN staff_users u ON u.id = p.recorded_by WHERE p.clearance_id = %s"
        " ORDER BY p.recorded_at",
        (cid,),
    ).fetchall()


def _licence_reasons(conn, c: dict, lines: list[dict]) -> tuple[list[dict], str | None]:
    """The exporter must hold an export licence covering each regulated spice, today and on the ship date."""
    regulated = {r["code"] for r in reference.commodities(conn) if r["regulated"]}
    reasons, licence_no = [], None
    days = sorted({_today(), c["ship_date"]})
    for commodity in sorted({ln["commodity"] for ln in lines if ln["commodity"] in regulated}):
        for on in days:
            p = permission(conn, "EXPORT", commodity, on, business_id=c["business_id"])
            if not p["allowed"]:
                reasons.append({"code": "LICENCE", "commodity": commodity, "reason": p["reason"],
                                "message": f"No export licence in force for {commodity} on {on.isoformat()}"
                                           f" ({p['reason'].replace('_', ' ').lower()})"})
                break
            licence_no = licence_no or p["licence_no"]
    return reasons, licence_no


def evaluate(conn, c: dict, lines: list[dict] | None = None, payments: list[dict] | None = None) -> dict:
    lines = _lines(conn, c["id"]) if lines is None else lines
    payments = _payments(conn, c["id"]) if payments is None else payments
    paid = {k: sum(p["amount_toea"] for p in payments if p["kind"] == k) for k in ("EXPORT", "STABILIZATION")}
    export_due = max(c["export_levy_toea"] - paid["EXPORT"], 0)
    stab_due = max(c["stabilization_levy_toea"] - paid["STABILIZATION"], 0)
    out = {"paid": paid, "export_levy_due_toea": export_due, "stabilization_levy_due_toea": stab_due,
           "prohibited_export": stab_due > 0, "reasons": [], "licence_no": c["licence_no"]}
    if c["stored_status"] == "CANCELLED":
        return {**out, "status": "CANCELLED", "prohibited_export": False}
    if c["stored_status"] == "ISSUED":
        return {**out, "status": "CLEARED"}
    reasons, licence_no = _licence_reasons(conn, c, lines)
    reasons += c["assessment"].get("problems", [])
    out["licence_no"] = licence_no or c["licence_no"]
    if stab_due > 0:
        reasons.append({"code": "STABILIZATION_UNPAID", "message": "Stabilization levy not paid:"
                        " a prohibited export under the Customs Act 1951 until it is"})
    if export_due > 0:
        reasons.append({"code": "EXPORT_LEVY_UNPAID", "message": "Export levy not paid"})
    out["reasons"] = reasons
    if any(r["code"] in ("LICENCE", "RATE_MISSING", "FOB_MISSING") for r in reasons):
        out["status"] = "BLOCKED"
    elif stab_due > 0:
        out["status"] = "PROHIBITED"
    elif export_due > 0:
        out["status"] = "AWAITING_PAYMENT"
    else:
        out["status"] = "READY"
    return out


# ------------------------------------------------------------------ apply


class LineIn(BaseModel):
    commodity: Annotated[str, Field(pattern=reference.CODE_PATTERN)]
    grade: Annotated[str, Field(max_length=16)] | None = None
    quantity_kg: Annotated[float, Field(gt=0, le=10_000_000)]
    fob_value_toea: Annotated[int, Field(ge=0, le=100_000_000_000)] | None = None
    lot_codes: Annotated[list[Annotated[str, Field(max_length=64)]], Field(max_length=200)] = []


class ClearanceIn(BaseModel):
    business_id: uuid.UUID | None = None
    destination_country: Annotated[str, Field(min_length=2, max_length=100)]
    ship_date: date
    invoice_no: Annotated[str, Field(min_length=1, max_length=100)]
    lines: Annotated[list[LineIn], Field(min_length=1, max_length=50)]


def _assess_into(conn, cid: uuid.UUID, ship_date: date, lines: list[dict]) -> dict:
    a = levy.assess(conn, lines, ship_date)
    conn.execute("DELETE FROM export_clearance_lines WHERE clearance_id = %s", (cid,))
    for ln, al in zip(lines, a["lines"]):
        conn.execute(
            "INSERT INTO export_clearance_lines (clearance_id, line_no, commodity, grade, quantity_kg, fob_value_toea,"
            " lot_codes, export_levy_toea, stabilization_levy_toea) VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s)",
            (cid, al["line_no"], ln["commodity"], ln.get("grade"), ln["quantity_kg"], ln.get("fob_value_toea"),
             [c.strip().upper() for c in ln.get("lot_codes", []) if c.strip()], al["export_levy_toea"],
             al["stabilization_levy_toea"]),
        )
    conn.execute(
        "UPDATE export_clearances SET export_levy_toea = %s, stabilization_levy_toea = %s, assessment = %s WHERE id = %s",
        (a["export_levy_toea"], a["stabilization_levy_toea"],
         Jsonb({"assessed_on": _today().isoformat(), "lines": a["lines"], "problems": a["problems"]}), cid),
    )
    return a


@router.post("", status_code=201)
def apply(body: ClearanceIn, user: AnyUser, conn: Conn) -> dict:
    _may_apply(user)
    if user.is_business:
        business_id = user.business_id
    elif body.business_id is None:
        raise HTTPException(422, "Choose the exporter")
    else:
        business_id = body.business_id
        if conn.execute("SELECT 1 FROM businesses WHERE id = %s", (business_id,)).fetchone() is None:
            raise HTTPException(422, "No such business")
    reference.require_commodities(conn, [ln.commodity for ln in body.lines])
    lines = [{**ln.model_dump(), "line_no": i} for i, ln in enumerate(body.lines, start=1)]
    cid = uuid.uuid4()
    with conn.transaction():
        conn.execute(
            "INSERT INTO export_clearances (id, business_id, destination_country, ship_date, invoice_no, created_by)"
            " VALUES (%s, %s, %s, %s, %s, %s)",
            (cid, business_id, body.destination_country.strip(), body.ship_date, body.invoice_no.strip(), user.id),
        )
        _assess_into(conn, cid, body.ship_date, lines)
        c = _load(conn, user, cid)
        ev = evaluate(conn, c)
        conn.execute("UPDATE export_clearances SET licence_no = %s WHERE id = %s", (ev["licence_no"], cid))
        audit(conn, user, "apply", "export_clearance", str(cid), {"invoice_no": body.invoice_no, "status": ev["status"]})
    return {"id": str(cid), **_summary(c, ev)}


def _summary(c: dict, ev: dict) -> dict:
    return {"status": ev["status"], "export_levy_toea": c["export_levy_toea"],
            "stabilization_levy_toea": c["stabilization_levy_toea"], "reasons": ev["reasons"],
            "prohibited_export": ev["prohibited_export"]}


@router.post("/{cid}/reassess")
def reassess(cid: uuid.UUID, user: AnyUser, conn: Conn) -> dict:
    _may_apply(user)
    with conn.transaction():
        c = _load(conn, user, cid, lock=True)
        if c["stored_status"] != "APPLIED" or _payments(conn, cid):
            raise HTTPException(status.HTTP_409_CONFLICT, "Only an unpaid application can be reassessed")
        _assess_into(conn, cid, c["ship_date"], _lines(conn, cid))
        c = _load(conn, user, cid)
        ev = evaluate(conn, c)
        audit(conn, user, "reassess", "export_clearance", str(cid), {"status": ev["status"]})
    return _summary(c, ev)


# ------------------------------------------------------------------ read


@router.get("")
def list_clearances(user: AnyUser, conn: Conn, status_: Annotated[Literal[STATUSES] | None, Query(alias="status")] = None,
                    business_id: uuid.UUID | None = None) -> list[dict]:
    _may_read(user)
    where, params = ["TRUE"], []
    if user.is_business:
        where.append("c.business_id = %s")
        params.append(user.business_id)
    elif business_id:
        where.append("c.business_id = %s")
        params.append(business_id)
    rows = conn.execute(
        "SELECT c.*, b.name AS business_name,"
        " (SELECT coalesce(sum(quantity_kg), 0) FROM export_clearance_lines l WHERE l.clearance_id = c.id) AS kg,"
        " (SELECT array_agg(DISTINCT commodity) FROM export_clearance_lines l WHERE l.clearance_id = c.id) AS commodities"
        f" FROM export_clearances c JOIN businesses b ON b.id = c.business_id WHERE {' AND '.join(where)}"
        " ORDER BY c.created_at DESC LIMIT 500",
        params,
    ).fetchall()
    out = []
    for c in rows:
        ev = evaluate(conn, c)
        if status_ and ev["status"] != status_:
            continue
        out.append({k: c[k] for k in ("id", "business_id", "business_name", "destination_country", "ship_date",
                                      "invoice_no", "clearance_no", "export_levy_toea", "stabilization_levy_toea",
                                      "kg", "commodities", "created_at", "issued_at")} | {
            "status": ev["status"], "licence_no": ev["licence_no"], "export_levy_due_toea": ev["export_levy_due_toea"],
            "stabilization_levy_due_toea": ev["stabilization_levy_due_toea"]})
    return out


@router.get("/verify")
def verify(user: AnyUser, conn: Conn, clearance_no: Annotated[str | None, Query(max_length=40)] = None,
           invoice_no: Annotated[str | None, Query(max_length=100)] = None) -> list[dict]:
    """What a Customs officer needs at the border: may this shipment leave? No payment details
    beyond paid / not paid, no field data."""
    if not (user.is_customs or user.is_board):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Customs or Board staff only")
    if clearance_no:
        where, param = "upper(c.clearance_no) = upper(trim(%s))", clearance_no
    elif invoice_no:
        where, param = "upper(c.invoice_no) = upper(trim(%s))", invoice_no
    else:
        raise HTTPException(422, "Give a clearance number or an invoice number")
    rows = conn.execute(
        "SELECT c.*, b.name AS business_name FROM export_clearances c JOIN businesses b ON b.id = c.business_id"
        f" WHERE {where} ORDER BY c.created_at DESC LIMIT 20",
        (param,),
    ).fetchall()
    out = []
    for c in rows:
        lines = _lines(conn, c["id"])
        ev = evaluate(conn, c, lines)
        out.append({
            "clearance_no": c["clearance_no"], "status": ev["status"], "may_export": ev["status"] == "CLEARED",
            "prohibited_export": ev["prohibited_export"], "exporter": c["business_name"], "licence_no": ev["licence_no"],
            "invoice_no": c["invoice_no"], "destination_country": c["destination_country"], "ship_date": c["ship_date"],
            "issued_at": c["issued_at"],
            "export_levy_paid": ev["export_levy_due_toea"] == 0,
            "stabilization_levy_paid": ev["stabilization_levy_due_toea"] == 0,
            "lines": [{"commodity": ln["commodity"], "grade": ln["grade"], "quantity_kg": ln["quantity_kg"],
                       "lot_codes": ln["lot_codes"]} for ln in lines],
            "reasons": [r["message"] for r in ev["reasons"]],
        })
    if user.is_customs:
        audit(conn, user, "verify", "export_clearance", clearance_no or invoice_no, {"found": len(out)})
    return out


@router.get("/{cid}")
def get_clearance(cid: uuid.UUID, user: AnyUser, conn: Conn) -> dict:
    _may_read(user)
    c = _load(conn, user, cid)
    lines, payments = _lines(conn, cid), _payments(conn, cid)
    ev = evaluate(conn, c, lines, payments)
    return {**{k: v for k, v in c.items() if k not in ("created_by", "issued_by")}, **ev, "lines": lines,
            "payments": payments}


# ------------------------------------------------------------------ pay, issue, cancel


class PaymentIn(BaseModel):
    kind: Literal["EXPORT", "STABILIZATION"]
    amount_toea: Annotated[int, Field(gt=0, le=100_000_000_000)]
    receipt_no: Annotated[str, Field(min_length=1, max_length=100)]
    paid_on: date


@router.post("/{cid}/payments", status_code=201)
def record_payment(cid: uuid.UUID, body: PaymentIn, user: Finance, conn: Conn) -> dict:
    """Records a levy received in full. A stabilization levy is credited, line by line, to each
    spice's own fund account in the same transaction."""
    with conn.transaction():
        c = _load(conn, user, cid, lock=True)
        if c["stored_status"] != "APPLIED":
            raise HTTPException(status.HTTP_409_CONFLICT, "This clearance is closed")
        due = c["export_levy_toea"] if body.kind == "EXPORT" else c["stabilization_levy_toea"]
        if due == 0:
            raise HTTPException(status.HTTP_409_CONFLICT, "No levy of that kind is due")
        if any(p["kind"] == body.kind for p in _payments(conn, cid)):
            raise HTTPException(status.HTTP_409_CONFLICT, "That levy is already paid")
        if body.amount_toea != due:
            raise HTTPException(422, f"Each levy is paid in full: {due} toea is due")
        pid = uuid.uuid4()
        conn.execute(
            "INSERT INTO levy_payments (id, clearance_id, kind, amount_toea, receipt_no, paid_on, recorded_by)"
            " VALUES (%s, %s, %s, %s, %s, %s, %s)",
            (pid, cid, body.kind, body.amount_toea, body.receipt_no.strip(), body.paid_on, user.id),
        )
        if body.kind == "STABILIZATION":
            by_spice: dict[str, int] = {}
            for ln in _lines(conn, cid):
                if ln["stabilization_levy_toea"]:
                    by_spice[ln["commodity"]] = by_spice.get(ln["commodity"], 0) + ln["stabilization_levy_toea"]
            for commodity, toea in sorted(by_spice.items()):
                levy.account(conn, commodity, lock=True)
                conn.execute(
                    "INSERT INTO fund_transactions (id, commodity, kind, amount_toea, ref_type, ref_id, note, created_by)"
                    " VALUES (%s, %s, 'LEVY', %s, 'export_clearance', %s, %s, %s)",
                    (uuid.uuid4(), commodity, toea, cid, f"Invoice {c['invoice_no']}, receipt {body.receipt_no}", user.id),
                )
        audit(conn, user, "payment", "export_clearance", str(cid), {**body.model_dump(mode="json")})
    c = _load(conn, user, cid)
    return {"id": str(pid), "status": evaluate(conn, c)["status"]}


@router.post("/{cid}/issue")
def issue(cid: uuid.UUID, user: Finance, conn: Conn) -> dict:
    with conn.transaction():
        c = _load(conn, user, cid, lock=True)
        ev = evaluate(conn, c)
        if ev["status"] != "READY":
            reasons = [r["message"] for r in ev["reasons"]]
            raise HTTPException(status.HTTP_409_CONFLICT, {"status": ev["status"], "reasons": reasons,
                                                           "message": "Not ready: " + "; ".join(reasons)})
        seq = conn.execute("SELECT nextval('export_clearance_no_seq') AS n").fetchone()["n"]
        number = f"EC-{_today().year}-{seq:06d}"
        conn.execute("UPDATE export_clearances SET stored_status = 'ISSUED', clearance_no = %s, issued_at = now(),"
                     " issued_by = %s, licence_no = %s WHERE id = %s", (number, user.id, ev["licence_no"], cid))
        audit(conn, user, "issue", "export_clearance", str(cid), {"clearance_no": number})
    return {"id": str(cid), "status": "CLEARED", "clearance_no": number}


class CancelIn(BaseModel):
    note: Annotated[str, Field(min_length=3, max_length=500)]


@router.post("/{cid}/cancel")
def cancel(cid: uuid.UUID, body: CancelIn, user: AnyUser, conn: Conn) -> dict:
    _may_apply(user)
    with conn.transaction():
        c = _load(conn, user, cid, lock=True)
        if c["stored_status"] != "APPLIED":
            raise HTTPException(status.HTTP_409_CONFLICT, "Only an open application can be cancelled")
        if _payments(conn, cid):
            raise HTTPException(status.HTTP_409_CONFLICT, "A levy has been paid: ask finance to handle a refund first")
        conn.execute("UPDATE export_clearances SET stored_status = 'CANCELLED', cancel_note = %s WHERE id = %s",
                     (body.note, cid))
        audit(conn, user, "cancel", "export_clearance", str(cid), body.model_dump())
    return {"id": str(cid), "status": "CANCELLED"}
