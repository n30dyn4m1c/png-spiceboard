"""Buyer, processor and exporter register with licences (plan module 6).

Licence lifecycle:
    APPLIED --approve--> ACTIVE --(expiry date passes)--> shown as EXPIRED
       |                   |  \\--suspend--> SUSPENDED --reinstate--> ACTIVE
       \\--reject--> REJECTED \\--revoke--> REVOKED
A renewal is a new licence row (APPLIED, renews_id = the old one), so each year's fee,
receipt and dates stay on record.

Fees are typed in per licence: the Board's current fee schedule is not yet confirmed, so the
server does not assume one. Every change is written to audit_log.
"""

import csv
import io
import uuid
from datetime import date, datetime, timedelta, timezone
from typing import Annotated, Literal

import psycopg
from fastapi import APIRouter, HTTPException, Query, Request, status
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, Field, field_validator, model_validator

from .audit import audit
from .auth import Conn, Registry, Staff
from .reference import require_commodities
from .schemas import Commodity

router = APIRouter(prefix="/api/register")
public_router = APIRouter(prefix="/api/public")

# Licence dates are calendar days in Papua New Guinea (UTC+10, no daylight saving).
PNG = timezone(timedelta(hours=10))
TODAY = "(now() AT TIME ZONE 'Pacific/Port_Moresby')::date"
EFFECTIVE_STATUS = (
    f"CASE WHEN l.status = 'ACTIVE' AND l.expires_on < {TODAY} THEN 'EXPIRED' ELSE l.status END"
)

BusinessKind = Literal["BUYER", "PROCESSOR", "EXPORTER"]
# Licence types are configurable (licence_types table, see licensing.py); checked on write.
LicenceType = Annotated[str, Field(pattern=r"^[A-Z][A-Z0-9_]{1,31}$")]
Text200 = Annotated[str, Field(max_length=200)]
Text2000 = Annotated[str, Field(max_length=2000)]


def _clean(v):
    if isinstance(v, str):
        v = v.strip()
        return v or None
    return v


# ------------------------------------------------------------------ businesses


class BusinessIn(BaseModel):
    name: Annotated[str, Field(min_length=1, max_length=200)]
    kinds: Annotated[list[BusinessKind], Field(min_length=1, max_length=3)]
    ipa_no: Text200 | None = None
    tin: Text200 | None = None
    contact_name: Text200 | None = None
    phone: Text200 | None = None
    email: Text200 | None = None
    province: Text200 | None = None
    district: Text200 | None = None
    address: Text2000 | None = None
    notes: Text2000 | None = None
    active: bool = True

    @field_validator("*", mode="before")
    @classmethod
    def _strip(cls, v):
        return _clean(v)

    @field_validator("kinds")
    @classmethod
    def _unique(cls, v):
        return sorted(set(v))


_BUSINESS_COLS = ("name", "kinds", "ipa_no", "tin", "contact_name", "phone", "email", "province",
                  "district", "address", "notes", "active")

_LICENCE_SUMMARY = (
    "coalesce((SELECT json_agg(json_build_object('id', l.id, 'licence_type', l.licence_type,"
    f" 'licence_no', l.licence_no, 'status', {EFFECTIVE_STATUS}, 'expires_on', l.expires_on)"
    " ORDER BY l.expires_on DESC NULLS FIRST)"
    " FROM licences l WHERE l.business_id = b.id AND l.status <> 'REJECTED'), '[]')"
)


@router.get("/businesses")
def list_businesses(_: Staff, conn: Conn, q: str | None = Query(default=None, max_length=200),
                    kind: BusinessKind | None = None, include_inactive: bool = False) -> list[dict]:
    where, params = ["TRUE"], []
    if not include_inactive:
        where.append("b.active")
    if q:
        where.append("(b.name ILIKE %s OR b.ipa_no ILIKE %s OR EXISTS (SELECT 1 FROM licences l"
                     " WHERE l.business_id = b.id AND l.licence_no ILIKE %s))")
        like = f"%{q.strip()}%"
        params += [like, like, like]
    if kind:
        where.append("%s = ANY (b.kinds)")
        params.append(kind)
    return conn.execute(
        f"SELECT b.id, b.name, b.kinds, b.ipa_no, b.province, b.district, b.contact_name, b.phone, b.active,"
        f" {_LICENCE_SUMMARY} AS licences FROM businesses b WHERE {' AND '.join(where)}"
        " ORDER BY lower(b.name) LIMIT 1000",
        params,
    ).fetchall()


def _business_or_404(conn, business_id: uuid.UUID) -> dict:
    row = conn.execute("SELECT * FROM businesses WHERE id = %s", (business_id,)).fetchone()
    if row is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "No such business")
    return row


@router.get("/businesses/{business_id}")
def get_business(business_id: uuid.UUID, _: Staff, conn: Conn) -> dict:
    b = _business_or_404(conn, business_id)
    b["licences"] = conn.execute(
        f"SELECT l.*, {EFFECTIVE_STATUS} AS effective_status FROM licences l WHERE l.business_id = %s"
        " ORDER BY l.created_at DESC",
        (business_id,),
    ).fetchall()
    b["accounts"] = conn.execute(
        "SELECT id, email, display_name, active FROM staff_users WHERE business_id = %s ORDER BY display_name",
        (business_id,),
    ).fetchall()
    from .licensing import AUDIT_SELECT, latest_audit, permission

    b["audits"] = conn.execute(
        f"{AUDIT_SELECT} WHERE NOT a.deleted AND (upper(trim(a.licence_no)) IN (SELECT upper(licence_no) FROM licences"
        " WHERE business_id = %s AND licence_no IS NOT NULL) OR lower(a.business_name) = lower(%s))"
        " ORDER BY a.audit_date DESC LIMIT 20",
        (business_id, b["name"]),
    ).fetchall()
    # Active-status compliance: what the business may do today, and its latest audit.
    b["compliance"] = {
        "may": {a: permission(conn, a, None, business_id=business_id)["allowed"] for a in ("TRADE", "PROCESS", "EXPORT")},
        "latest_audit": latest_audit(conn, business_id),
    }
    b["returns"] = conn.execute(
        "SELECT id, to_char(period, 'YYYY-MM') AS period, status, nil_return, submitted_at FROM export_returns"
        " WHERE business_id = %s ORDER BY period DESC LIMIT 24",
        (business_id,),
    ).fetchall()
    return b


def _unique_name_error() -> HTTPException:
    return HTTPException(status.HTTP_409_CONFLICT, "A business with that name is already registered")


@router.post("/businesses", status_code=201)
def create_business(body: BusinessIn, user: Registry, conn: Conn) -> dict:
    bid = uuid.uuid4()
    vals = body.model_dump()
    try:
        with conn.transaction():
            conn.execute(
                f"INSERT INTO businesses (id, {', '.join(_BUSINESS_COLS)}, created_by, updated_by)"
                f" VALUES (%s, {', '.join(['%s'] * len(_BUSINESS_COLS))}, %s, %s)",
                [bid, *[vals[c] for c in _BUSINESS_COLS], user.id, user.id],
            )
            audit(conn, user, "create", "business", str(bid), {"name": body.name})
    except psycopg.errors.UniqueViolation:
        raise _unique_name_error() from None
    return {"id": str(bid)}


@router.put("/businesses/{business_id}")
def update_business(business_id: uuid.UUID, body: BusinessIn, user: Registry, conn: Conn) -> dict:
    vals = body.model_dump()
    try:
        with conn.transaction():
            before = _business_or_404(conn, business_id)
            conn.execute(
                f"UPDATE businesses SET {', '.join(f'{c} = %s' for c in _BUSINESS_COLS)},"
                " updated_at = now(), updated_by = %s WHERE id = %s",
                [*[vals[c] for c in _BUSINESS_COLS], user.id, business_id],
            )
            changed = {c: [before[c], vals[c]] for c in _BUSINESS_COLS if before[c] != vals[c]}
            audit(conn, user, "update", "business", str(business_id), {"changed": changed})
    except psycopg.errors.UniqueViolation:
        raise _unique_name_error() from None
    return {"id": str(business_id)}


# ------------------------------------------------------------------ licences


class LicenceFields(BaseModel):
    licence_type: LicenceType
    licence_no: Annotated[str, Field(max_length=64)] | None = None
    commodities: Annotated[list[Commodity], Field(max_length=32)] = []
    applied_on: date | None = None
    issued_on: date | None = None
    expires_on: date | None = None
    fee_toea: Annotated[int, Field(ge=0, le=10_000_000_00)] | None = None
    fee_paid_on: date | None = None
    receipt_no: Text200 | None = None
    notes: Text2000 | None = None

    @field_validator("licence_no", "receipt_no", "notes", mode="before")
    @classmethod
    def _strip(cls, v):
        return _clean(v)

    @model_validator(mode="after")
    def _dates(self):
        if self.issued_on and self.expires_on and self.expires_on < self.issued_on:
            raise ValueError("expiry date is before the issue date")
        return self


class LicenceCreate(LicenceFields):
    business_id: uuid.UUID
    # Record an application, or enter a licence that was already issued on paper.
    status: Literal["APPLIED", "ACTIVE"] = "APPLIED"

    @model_validator(mode="after")
    def _issued_needs_details(self):
        if self.status == "ACTIVE" and not (self.licence_no and self.issued_on and self.expires_on):
            raise ValueError("an issued licence needs its number, issue date and expiry date")
        return self


_LICENCE_COLS = ("licence_type", "licence_no", "commodities", "applied_on", "issued_on", "expires_on",
                 "fee_toea", "fee_paid_on", "receipt_no", "notes")


def _licence_or_404(conn, licence_id: uuid.UUID, lock: bool = False) -> dict:
    row = conn.execute(
        f"SELECT l.*, {EFFECTIVE_STATUS} AS effective_status FROM licences l WHERE l.id = %s"
        + (" FOR UPDATE" if lock else ""),
        (licence_id,),
    ).fetchone()
    if row is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "No such licence")
    return row


def _licence_write(fn):
    """Maps database rule failures on licences to readable errors."""
    try:
        return fn()
    except psycopg.errors.UniqueViolation:
        raise HTTPException(status.HTTP_409_CONFLICT, "That licence number is already in use") from None
    except psycopg.errors.CheckViolation:
        raise HTTPException(422,
                            "An issued licence needs its number, issue date and expiry date") from None


@router.post("/licences", status_code=201)
def create_licence(body: LicenceCreate, user: Registry, conn: Conn) -> dict:
    lid = uuid.uuid4()
    vals = body.model_dump()
    if body.status == "APPLIED" and vals["applied_on"] is None:
        vals["applied_on"] = datetime.now(PNG).date()

    def write():
        with conn.transaction():
            _business_or_404(conn, body.business_id)
            require_commodities(conn, body.commodities, regulated=True)
            _require_type(conn, body.licence_type)
            conn.execute(
                f"INSERT INTO licences (id, business_id, status, {', '.join(_LICENCE_COLS)}, created_by, updated_by)"
                f" VALUES (%s, %s, %s, {', '.join(['%s'] * len(_LICENCE_COLS))}, %s, %s)",
                [lid, body.business_id, body.status, *[vals[c] for c in _LICENCE_COLS], user.id, user.id],
            )
            audit(conn, user, "create", "licence", str(lid),
                  {"business_id": str(body.business_id), "status": body.status, "licence_no": body.licence_no})

    _licence_write(write)
    return {"id": str(lid)}


@router.put("/licences/{licence_id}")
def update_licence(licence_id: uuid.UUID, body: LicenceFields, user: Registry, conn: Conn) -> dict:
    vals = body.model_dump()

    def write():
        with conn.transaction():
            before = _licence_or_404(conn, licence_id, lock=True)
            require_commodities(conn, body.commodities, regulated=True)
            _require_type(conn, body.licence_type)
            conn.execute(
                f"UPDATE licences SET {', '.join(f'{c} = %s' for c in _LICENCE_COLS)},"
                " updated_at = now(), updated_by = %s WHERE id = %s",
                [*[vals[c] for c in _LICENCE_COLS], user.id, licence_id],
            )
            changed = {c: [str(before[c]), str(vals[c])] for c in _LICENCE_COLS if before[c] != vals[c]}
            audit(conn, user, "update", "licence", str(licence_id), {"changed": changed})

    _licence_write(write)
    return {"id": str(licence_id)}


def _require_type(conn, code: str) -> dict:
    from .licensing import require_licence_type

    return require_licence_type(conn, code)


class ApproveIn(BaseModel):
    licence_no: Annotated[str, Field(min_length=1, max_length=64)]
    issued_on: date
    # Left out: the licence type's term (licence_types.term_months) sets it.
    expires_on: date | None = None
    fee_toea: Annotated[int, Field(ge=0, le=10_000_000_00)] | None = None
    fee_paid_on: date | None = None
    receipt_no: Text200 | None = None

    @model_validator(mode="after")
    def _dates(self):
        if self.expires_on is not None and self.expires_on < self.issued_on:
            raise ValueError("expiry date is before the issue date")
        return self


@router.post("/licences/{licence_id}/approve")
def approve_licence(licence_id: uuid.UUID, body: ApproveIn, user: Registry, conn: Conn) -> dict:
    def write():
        with conn.transaction():
            lic = _licence_or_404(conn, licence_id, lock=True)
            if lic["status"] != "APPLIED":
                raise HTTPException(status.HTTP_409_CONFLICT, "Only an application can be approved")
            from .licensing import default_expiry

            ltype = _require_type(conn, lic["licence_type"])
            expires = body.expires_on or default_expiry(body.issued_on, ltype["term_months"])
            fee = body.fee_toea if body.fee_toea is not None else (lic["fee_toea"] if lic["fee_toea"] is not None else ltype["fee_toea"])
            conn.execute(
                "UPDATE licences SET status = 'ACTIVE', licence_no = %s, issued_on = %s, expires_on = %s,"
                " fee_toea = coalesce(%s, fee_toea), fee_paid_on = coalesce(%s, fee_paid_on),"
                " receipt_no = coalesce(%s, receipt_no), updated_at = now(), updated_by = %s WHERE id = %s",
                (body.licence_no.strip(), body.issued_on, expires, fee, body.fee_paid_on,
                 _clean(body.receipt_no), user.id, licence_id),
            )
            audit(conn, user, "approve", "licence", str(licence_id),
                  {**body.model_dump(mode="json"), "expires_on": expires.isoformat(), "fee_toea": fee})

    _licence_write(write)
    return {"id": str(licence_id), "status": "ACTIVE"}


class StatusIn(BaseModel):
    status: Literal["SUSPENDED", "REVOKED", "REJECTED", "ACTIVE"]
    note: Annotated[str, Field(min_length=1, max_length=2000)]


# Which status changes are allowed, from -> to.
_TRANSITIONS = {
    "APPLIED": {"REJECTED"},
    "ACTIVE": {"SUSPENDED", "REVOKED"},
    "SUSPENDED": {"ACTIVE", "REVOKED"},
}


@router.post("/licences/{licence_id}/status")
def change_status(licence_id: uuid.UUID, body: StatusIn, user: Registry, conn: Conn) -> dict:
    with conn.transaction():
        lic = _licence_or_404(conn, licence_id, lock=True)
        if body.status not in _TRANSITIONS.get(lic["status"], set()):
            raise HTTPException(status.HTTP_409_CONFLICT,
                                f"A licence that is {lic['status'].lower()} cannot become {body.status.lower()}")
        conn.execute(
            "UPDATE licences SET status = %s, status_note = %s, updated_at = now(), updated_by = %s WHERE id = %s",
            (body.status, body.note.strip(), user.id, licence_id),
        )
        audit(conn, user, "status", "licence", str(licence_id),
              {"from": lic["status"], "to": body.status, "note": body.note.strip()})
    return {"id": str(licence_id), "status": body.status}


@router.post("/licences/{licence_id}/renew", status_code=201)
def renew_licence(licence_id: uuid.UUID, user: Registry, conn: Conn) -> dict:
    """Opens a renewal application carrying over the business, type and crops."""
    new_id = uuid.uuid4()
    with conn.transaction():
        lic = _licence_or_404(conn, licence_id, lock=True)
        if lic["status"] not in ("ACTIVE", "SUSPENDED"):
            raise HTTPException(status.HTTP_409_CONFLICT, "Only an issued licence can be renewed")
        if conn.execute("SELECT 1 FROM licences WHERE renews_id = %s AND status IN ('APPLIED', 'ACTIVE')",
                        (licence_id,)).fetchone():
            raise HTTPException(status.HTTP_409_CONFLICT, "A renewal is already open for this licence")
        conn.execute(
            "INSERT INTO licences (id, business_id, licence_type, commodities, status, applied_on, renews_id,"
            f" created_by, updated_by) VALUES (%s, %s, %s, %s, 'APPLIED', {TODAY}, %s, %s, %s)",
            (new_id, lic["business_id"], lic["licence_type"], lic["commodities"], licence_id, user.id, user.id),
        )
        audit(conn, user, "renew", "licence", str(new_id), {"renews_id": str(licence_id)})
    return {"id": str(new_id)}


# ------------------------------------------------------------------ alerts and checks


@router.get("/alerts")
def alerts(_: Staff, conn: Conn, days: int = Query(default=60, ge=1, le=365)) -> dict:
    not_renewed = ("NOT EXISTS (SELECT 1 FROM licences r WHERE r.renews_id = l.id"
                   " AND r.status IN ('APPLIED', 'ACTIVE'))")
    base = (f"SELECT l.id, l.licence_no, l.licence_type, l.expires_on, l.business_id, b.name AS business_name,"
            f" b.phone, b.email FROM licences l JOIN businesses b ON b.id = l.business_id")
    expiring = conn.execute(
        f"{base} WHERE l.status = 'ACTIVE' AND l.expires_on BETWEEN {TODAY} AND {TODAY} + %s"
        f" AND {not_renewed} ORDER BY l.expires_on",
        (days,),
    ).fetchall()
    expired = conn.execute(
        f"{base} WHERE l.status = 'ACTIVE' AND l.expires_on < {TODAY} AND l.expires_on >= {TODAY} - 365"
        f" AND {not_renewed} ORDER BY l.expires_on DESC"
    ).fetchall()
    applications = conn.execute(
        "SELECT l.id, l.licence_type, l.applied_on, l.renews_id, l.business_id, b.name AS business_name"
        " FROM licences l JOIN businesses b ON b.id = l.business_id WHERE l.status = 'APPLIED'"
        " ORDER BY l.applied_on NULLS LAST"
    ).fetchall()
    return {"expiring": expiring, "expired": expired, "applications": applications}


@router.get("/unlicensed-purchases")
def unlicensed_purchases(_: Staff, conn: Conn, days: int = Query(default=90, ge=1, le=3660)) -> dict:
    """Purchases logged by officers where the buyer had no valid licence on the day, grouped by
    buyer. A lead for enforcement, not proof: the officer may have mistyped the number."""
    rows = conn.execute(
        f"""
        WITH pu AS (
            SELECT p.*, upper(nullif(trim(p.buyer_licence_no), '')) AS lic_no,
                   (p.purchase_date AT TIME ZONE 'Pacific/Port_Moresby')::date AS day
            FROM purchases p
            WHERE NOT p.deleted AND p.purchase_date >= now() - make_interval(days => %s)
        ), judged AS (
            SELECT pu.*,
              CASE
                WHEN pu.lic_no IS NULL THEN 'NO_NUMBER'
                WHEN NOT EXISTS (SELECT 1 FROM licences l WHERE upper(l.licence_no) = pu.lic_no) THEN 'UNKNOWN_NUMBER'
                WHEN EXISTS (SELECT 1 FROM licences l WHERE upper(l.licence_no) = pu.lic_no
                             AND l.status = 'ACTIVE' AND pu.day BETWEEN l.issued_on AND l.expires_on) THEN NULL
                WHEN EXISTS (SELECT 1 FROM licences l WHERE upper(l.licence_no) = pu.lic_no
                             AND l.status IN ('SUSPENDED', 'REVOKED')) THEN 'SUSPENDED_OR_REVOKED'
                ELSE 'NOT_VALID_ON_DATE'
              END AS reason
            FROM pu
        )
        SELECT buyer_name, lic_no AS licence_no, reason, count(*) AS purchases,
               coalesce(sum(quantity_kg), 0) AS kg, coalesce(sum(total_toea), 0)::bigint AS value_toea,
               max(purchase_date) AS last_purchase,
               array_agg(DISTINCT location_name) FILTER (WHERE location_name IS NOT NULL) AS places
        FROM judged WHERE reason IS NOT NULL
        GROUP BY buyer_name, lic_no, reason ORDER BY kg DESC LIMIT 500
        """,
        (days,),
    ).fetchall()
    return {"rows": rows}


# ------------------------------------------------------------------ CSV and public register


def _csv_safe(value):
    if isinstance(value, str) and value[:1] in ("=", "+", "-", "@", "\t", "\r"):
        return "'" + value
    if isinstance(value, list):
        return "|".join(str(v) for v in value)
    return value


@router.get("/licences.csv")
def licences_csv(_: Staff, conn: Conn) -> StreamingResponse:
    cur = conn.execute(
        f"SELECT b.name AS business, array_to_string(b.kinds, '|') AS kinds, b.ipa_no, b.tin, b.province,"
        f" b.district, b.contact_name, b.phone, b.email, l.licence_type, l.licence_no, {EFFECTIVE_STATUS} AS status,"
        " array_to_string(l.commodities, '|') AS commodities, l.applied_on, l.issued_on, l.expires_on,"
        " l.fee_toea / 100.0 AS fee_kina, l.fee_paid_on, l.receipt_no"
        " FROM businesses b LEFT JOIN licences l ON l.business_id = b.id"
        " ORDER BY lower(b.name), l.expires_on DESC NULLS FIRST"
    )
    columns = [d.name for d in cur.description]
    buf = io.StringIO()
    buf.write("﻿")
    w = csv.writer(buf)
    w.writerow(columns)
    for row in cur.fetchall():
        w.writerow([_csv_safe(row[c]) for c in columns])
    return StreamingResponse(iter([buf.getvalue()]), media_type="text/csv; charset=utf-8",
                             headers={"Content-Disposition": 'attachment; filename="spiceboard-licences.csv"'})


@public_router.get("/register")
def public_register(request: Request, conn: Conn) -> dict:
    """Licences in force today, for farmers and traders to check who may buy. Off unless the
    Board switches it on (PUBLIC_REGISTER=true). Shows no contact details or fees."""
    if not request.app.state.settings.public_register:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Not published")
    rows = conn.execute(
        "SELECT b.name AS business_name, l.licence_type, l.licence_no, l.commodities, l.expires_on, b.province"
        f" FROM licences l JOIN businesses b ON b.id = l.business_id"
        f" WHERE l.status = 'ACTIVE' AND l.expires_on >= {TODAY} AND b.active"
        " ORDER BY lower(b.name), l.licence_type"
    ).fetchall()
    as_of = conn.execute(f"SELECT {TODAY} AS d").fetchone()["d"]
    return {"as_of": as_of, "licences": rows}
