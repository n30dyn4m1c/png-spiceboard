"""Who may trade, process or export a regulated spice (Spice Industry Act: only registered,
licensed operators may).

One rule, used everywhere a licence matters:

    permission(conn, activity, commodity, on, licence_no=... | business_id=...)

A licence permits an activity when, on the day:
  * its status is ACTIVE (not APPLIED, SUSPENDED, REVOKED or REJECTED) and the day falls between
    its issue and expiry dates
  * its type permits the activity (licence_types.permits, configurable)
  * it covers the commodity (an empty commodity list covers every regulated spice)

The phone applies the same rule offline (domain/TradePermission.kt) to its copy of the register.

    GET /api/register/check            the rule, for one licence number or business
    PUT /api/reference/licence-types   configure licence types (admin)
"""

import calendar
import re
import uuid
from datetime import date, datetime, timedelta
from typing import Annotated, Literal

from fastapi import APIRouter, HTTPException, Query, status
from pydantic import BaseModel, Field

from . import reference
from .audit import audit
from .auth import Admin, AnyUser, Conn
from .register import PNG

router = APIRouter()

Activity = Literal["TRADE", "PROCESS", "EXPORT"]

# Why a licence does not permit something, most serious first when several licences fail.
REASONS = ("NOT_FOUND", "REVOKED", "SUSPENDED", "NOT_ISSUED", "NOT_YET_VALID", "EXPIRED", "WRONG_TYPE",
           "COMMODITY_NOT_COVERED")


def licence_types(conn) -> list[dict]:
    return conn.execute(
        "SELECT code, name, name_tpi, permits, term_months, fee_toea, active, sort_order FROM licence_types"
        " ORDER BY sort_order, code"
    ).fetchall()


reference.SNAPSHOT_SECTIONS["licence_types"] = licence_types


def judge(lic: dict, permits: list[str], activity: str, commodity: str | None, on: date) -> str | None:
    """None when the licence permits the activity, else the reason (one of REASONS)."""
    if lic["status"] == "REVOKED":
        return "REVOKED"
    if lic["status"] == "SUSPENDED":
        return "SUSPENDED"
    if lic["status"] != "ACTIVE":
        return "NOT_ISSUED"
    if lic["issued_on"] and on < lic["issued_on"]:
        return "NOT_YET_VALID"
    if lic["expires_on"] is None or on > lic["expires_on"]:
        return "EXPIRED"
    if activity not in permits:
        return "WRONG_TYPE"
    if commodity and lic["commodities"] and commodity not in lic["commodities"]:
        return "COMMODITY_NOT_COVERED"
    return None


def permission(conn, activity: str, commodity: str | None, on: date | None = None, *,
               licence_no: str | None = None, business_id: uuid.UUID | None = None) -> dict:
    """{"allowed", "reason", "licence_no", "business_id", "business_name"} for the best licence."""
    on = on or datetime.now(PNG).date()
    if licence_no is not None:
        where, param = "upper(l.licence_no) = upper(trim(%s))", licence_no
    elif business_id is not None:
        where, param = "l.business_id = %s", business_id
    else:
        raise ValueError("licence_no or business_id")
    rows = conn.execute(
        "SELECT l.id, l.licence_no, l.licence_type, l.status, l.commodities, l.issued_on, l.expires_on,"
        " l.business_id, b.name AS business_name, b.active AS business_active, t.permits"
        " FROM licences l JOIN businesses b ON b.id = l.business_id JOIN licence_types t ON t.code = l.licence_type"
        f" WHERE {where}",
        (param,),
    ).fetchall()
    best = None
    for r in rows:
        reason = judge(r, r["permits"], activity, commodity, on)
        if reason is None and not r["business_active"]:
            reason = "NOT_ISSUED"
        rank = -1 if reason is None else REASONS.index(reason)
        if best is None or rank < best[0] or (rank == best[0] and (r["expires_on"] or date.min) > (best[1]["expires_on"] or date.min)):
            best = (rank, r, reason)
    if best is None:
        return {"allowed": False, "reason": "NOT_FOUND", "licence_no": licence_no, "business_id": business_id,
                "business_name": None, "licence_type": None, "expires_on": None}
    _, r, reason = best
    return {"allowed": reason is None, "reason": reason, "licence_no": r["licence_no"],
            "business_id": r["business_id"], "business_name": r["business_name"],
            "licence_type": r["licence_type"], "expires_on": r["expires_on"]}


@router.get("/api/register/check")
def check(user: AnyUser, conn: Conn, activity: Activity,
          licence_no: Annotated[str | None, Query(max_length=64)] = None,
          business_id: uuid.UUID | None = None,
          commodity: Annotated[str | None, Query(max_length=32)] = None,
          on: date | None = None) -> dict:
    """May this licence (or business) trade / process / export this spice on this day?"""
    if user.is_business:
        business_id, licence_no = user.business_id, None
    if not licence_no and business_id is None:
        raise HTTPException(422, "Give a licence number or a business")
    return permission(conn, activity, commodity, on, licence_no=licence_no or None, business_id=business_id)


class LicenceTypeIn(BaseModel):
    name: Annotated[str, Field(min_length=1, max_length=100)]
    name_tpi: Annotated[str, Field(max_length=100)] | None = None
    permits: Annotated[list[Activity], Field(min_length=1, max_length=3)]
    term_months: Annotated[int, Field(ge=1, le=120)] = 12
    fee_toea: Annotated[int, Field(ge=0, le=10_000_000_00)] | None = None
    active: bool = True
    sort_order: Annotated[int, Field(ge=0, le=10_000)] = 100


@router.put("/api/reference/licence-types/{code}")
def put_licence_type(code: str, body: LicenceTypeIn, user: Admin, conn: Conn) -> dict:
    if not re.match(reference.CODE_PATTERN, code):
        raise HTTPException(422, "Codes are capital letters, digits and _, e.g. WHOLESALER")
    vals = body.model_dump()
    vals["permits"] = sorted(set(vals["permits"]))
    cols = ("name", "name_tpi", "permits", "term_months", "fee_toea", "active", "sort_order")
    with conn.transaction():
        before = conn.execute("SELECT 1 FROM licence_types WHERE code = %s", (code,)).fetchone()
        conn.execute(
            f"INSERT INTO licence_types (code, {', '.join(cols)}, updated_by) VALUES (%s, {', '.join(['%s'] * len(cols))}, %s)"
            f" ON CONFLICT (code) DO UPDATE SET {', '.join(f'{c} = EXCLUDED.{c}' for c in cols)},"
            " updated_at = now(), updated_by = EXCLUDED.updated_by",
            [code, *[vals[c] for c in cols], user.id],
        )
        audit(conn, user, "update" if before else "create", "licence_type", code, vals)
    return {"code": code}


def require_licence_type(conn, code: str) -> dict:
    row = conn.execute("SELECT * FROM licence_types WHERE code = %s", (code,)).fetchone()
    if row is None:
        raise HTTPException(422, f"Unknown licence type: {code}")
    return row


def default_expiry(issued_on: date, term_months: int) -> date:
    """Last day of the term: issued 2026-03-15 for 12 months expires 2027-03-14."""
    m = issued_on.month - 1 + term_months
    y, m = issued_on.year + m // 12, m % 12 + 1
    d = min(issued_on.day, calendar.monthrange(y, m)[1])
    return date(y, m, d) - timedelta(days=1)


# Audits are listed beside cases on the Enforcement tab.
AUDIT_SELECT = (
    "SELECT a.id, a.audit_date, a.business_name, a.licence_no, a.stage, a.commodity, a.failed_checks, a.outcome,"
    " a.findings, a.corrective_action, a.follow_up_date, a.lot_codes, a.case_id, a.photos, a.location_name,"
    " a.latitude, a.longitude, coalesce(o.display_name, a.created_by) AS officer, a.received_at,"
    " (SELECT b.name FROM licences l JOIN businesses b ON b.id = l.business_id"
    "   WHERE a.licence_no IS NOT NULL AND upper(l.licence_no) = upper(trim(a.licence_no)) LIMIT 1) AS registered_business,"
    " coalesce(r.status, CASE WHEN a.case_id IS NULL THEN NULL ELSE 'OPEN' END) AS case_status"
    " FROM site_audits a LEFT JOIN officers o ON o.id = a.created_by"
    " LEFT JOIN case_reviews r ON r.case_id = a.case_id"
)


@router.get("/api/cases/audits")
def list_audits(user: AnyUser, conn: Conn, days: int | None = Query(default=None, ge=1, le=3660),
                outcome: Literal["COMPLIANT", "MINOR_ISSUES", "NON_COMPLIANT"] | None = None,
                business_id: uuid.UUID | None = None) -> list[dict]:
    if not user.is_board:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Board staff only")
    where, params = ["NOT a.deleted"], []
    if days:
        where.append("a.audit_date >= now() - make_interval(days => %s)")
        params.append(days)
    if outcome:
        where.append("a.outcome = %s")
        params.append(outcome)
    if business_id:
        where.append("(upper(trim(a.licence_no)) IN (SELECT upper(licence_no) FROM licences WHERE business_id = %s"
                     " AND licence_no IS NOT NULL) OR lower(a.business_name) = (SELECT lower(name) FROM businesses WHERE id = %s))")
        params += [business_id, business_id]
    return conn.execute(f"{AUDIT_SELECT} WHERE {' AND '.join(where)} ORDER BY a.audit_date DESC LIMIT 1000",
                        params).fetchall()


def latest_audit(conn, business_id: uuid.UUID) -> dict | None:
    """The business's most recent audit, matched by licence number or exact business name."""
    return conn.execute(
        "SELECT a.id, a.audit_date, a.stage, a.outcome, a.findings, a.follow_up_date FROM site_audits a"
        " WHERE NOT a.deleted AND (upper(trim(a.licence_no)) IN (SELECT upper(licence_no) FROM licences"
        "   WHERE business_id = %s AND licence_no IS NOT NULL)"
        "   OR lower(a.business_name) = (SELECT lower(name) FROM businesses WHERE id = %s))"
        " ORDER BY a.audit_date DESC LIMIT 1",
        (business_id, business_id),
    ).fetchone()
