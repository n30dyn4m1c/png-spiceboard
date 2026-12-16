"""Monthly export returns (plan module 7).

An exporter declares each shipment of the month: date, crop, kilograms, destination and the
documents the Board already asks for (invoice, NAQIA phytosanitary certificate, airway bill
or bill of lading, certificate of origin), plus the inspection lot codes that were shipped.

Who does what:
  * an EXPORTER account fills in and submits its own business's returns, with scans attached
  * Board register staff (ADMIN, REGISTRY) can enter a paper return on an exporter's behalf,
    and accept a submitted return or send it back with a query
  * VIEWER accounts read everything, change nothing

A return can be edited while DRAFT or QUERIED, and is frozen once SUBMITTED or ACCEPTED.

Each return is reconciled against what field staff recorded: the lots it names must exist,
not be rejects, not be claimed by another return, and add up to roughly the kilograms
declared. The checks are warnings for a person to weigh, never automatic refusals.

The export levy is computed only when LEVY_ENABLED is on (it waits on the Spice Industry Act
review); otherwise no levy figures appear anywhere in the API.
"""

import hashlib
import re
import uuid
from datetime import date, datetime
from typing import Annotated, Literal

from fastapi import APIRouter, HTTPException, Query, Request, status
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import FileResponse
from pydantic import BaseModel, Field, field_validator

from .audit import audit
from .auth import AnyUser, Conn, Registry, Staff, StaffUser
from .reference import require_commodities
from .register import PNG, TODAY
from .schemas import Commodity, ProductForm, QualityGrade

router = APIRouter(prefix="/api/returns")

PERIOD_RE = r"^\d{4}-(0[1-9]|1[0-2])$"
EDITABLE = ("DRAFT", "QUERIED")
DOC_TYPES = {b"%PDF": "application/pdf", b"\xff\xd8\xff": "image/jpeg", b"\x89PNG": "image/png"}


def _period(value: str) -> date:
    y, m = value.split("-")
    return date(int(y), int(m), 1)


def _next_month(d: date) -> date:
    return date(d.year + (d.month == 12), d.month % 12 + 1, 1)


def _due_date(period: date, due_day: int) -> date:
    nxt = _next_month(period)
    return nxt.replace(day=min(max(due_day, 1), 28))


# ------------------------------------------------------------------ access


def _require_returns_user(user: StaffUser) -> None:
    if not (user.is_board or user.role == "EXPORTER"):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Not allowed")


def _load(conn, user: StaffUser, return_id: uuid.UUID, *, write: bool = False, lock: bool = False) -> dict:
    _require_returns_user(user)
    row = conn.execute(
        "SELECT r.*, to_char(r.period, 'YYYY-MM') AS period_label, b.name AS business_name"
        " FROM export_returns r JOIN businesses b ON b.id = r.business_id WHERE r.id = %s"
        + (" FOR UPDATE OF r" if lock else ""),
        (return_id,),
    ).fetchone()
    # An exporter cannot tell another business's return from one that does not exist.
    if row is None or (user.role == "EXPORTER" and row["business_id"] != user.business_id):
        raise HTTPException(status.HTTP_404_NOT_FOUND, "No such return")
    if write:
        if not (user.role == "EXPORTER" or user.can_edit_register):
            raise HTTPException(status.HTTP_403_FORBIDDEN, "Read-only account")
        if row["status"] not in EDITABLE:
            raise HTTPException(status.HTTP_409_CONFLICT, f"A {row['status'].lower()} return cannot be changed")
    return row


# ------------------------------------------------------------------ list and create


@router.get("")
def list_returns(user: AnyUser, conn: Conn,
                 period: Annotated[str | None, Query(pattern=PERIOD_RE)] = None,
                 status_: Annotated[Literal["DRAFT", "SUBMITTED", "ACCEPTED", "QUERIED"] | None,
                                    Query(alias="status")] = None,
                 business_id: uuid.UUID | None = None) -> list[dict]:
    _require_returns_user(user)
    where, params = ["TRUE"], []
    if user.role == "EXPORTER":
        where.append("r.business_id = %s")
        params.append(user.business_id)
    elif business_id:
        where.append("r.business_id = %s")
        params.append(business_id)
    if period:
        where.append("r.period = %s")
        params.append(_period(period))
    if status_:
        where.append("r.status = %s")
        params.append(status_)
    return conn.execute(
        "SELECT r.id, r.business_id, b.name AS business_name, to_char(r.period, 'YYYY-MM') AS period, r.status,"
        " r.nil_return, r.submitted_at, r.reviewed_at, r.review_note,"
        " (SELECT count(*) FROM export_consignments c WHERE c.return_id = r.id) AS consignments,"
        " (SELECT coalesce(sum(c.quantity_kg), 0) FROM export_consignments c WHERE c.return_id = r.id) AS kg"
        f" FROM export_returns r JOIN businesses b ON b.id = r.business_id WHERE {' AND '.join(where)}"
        " ORDER BY r.period DESC, lower(b.name) LIMIT 1000",
        params,
    ).fetchall()


class ReturnCreate(BaseModel):
    period: Annotated[str, Field(pattern=PERIOD_RE)]
    business_id: uuid.UUID | None = None


@router.post("", status_code=201)
def create_return(body: ReturnCreate, user: AnyUser, conn: Conn) -> dict:
    _require_returns_user(user)
    if user.role == "EXPORTER":
        business_id = user.business_id
    elif user.can_edit_register:
        if body.business_id is None:
            raise HTTPException(422, "Choose the exporter")
        business_id = body.business_id
    else:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Read-only account")
    period = _period(body.period)
    if period > datetime.now(PNG).date():
        raise HTTPException(422, "That month has not started yet")
    with conn.transaction():
        if not conn.execute("SELECT 1 FROM businesses WHERE id = %s", (business_id,)).fetchone():
            raise HTTPException(status.HTTP_404_NOT_FOUND, "No such business")
        existing = conn.execute(
            "SELECT id FROM export_returns WHERE business_id = %s AND period = %s", (business_id, period)
        ).fetchone()
        if existing:
            raise HTTPException(status.HTTP_409_CONFLICT,
                                {"message": "A return for that month already exists", "id": str(existing["id"])})
        rid = uuid.uuid4()
        conn.execute(
            "INSERT INTO export_returns (id, business_id, period, created_by) VALUES (%s, %s, %s, %s)",
            (rid, business_id, period, user.id),
        )
        audit(conn, user, "create", "export_return", str(rid), {"business_id": str(business_id), "period": body.period})
    return {"id": str(rid)}


# ------------------------------------------------------------------ edit lines


class ConsignmentIn(BaseModel):
    ship_date: date
    commodity: Commodity
    form: ProductForm
    grade: QualityGrade | None = None
    quantity_kg: Annotated[float, Field(gt=0, le=1_000_000)]
    fob_value_toea: Annotated[int, Field(ge=0)] | None = None
    destination_country: Annotated[str, Field(min_length=1, max_length=100)]
    invoice_no: Annotated[str, Field(min_length=1, max_length=100)]
    phyto_cert_no: Annotated[str, Field(max_length=100)] | None = None
    transport_doc_no: Annotated[str, Field(max_length=100)] | None = None
    origin_cert_no: Annotated[str, Field(max_length=100)] | None = None
    lot_codes: Annotated[list[Annotated[str, Field(min_length=1, max_length=64)]], Field(max_length=500)] = []
    notes: Annotated[str, Field(max_length=2000)] | None = None

    @field_validator("destination_country", "invoice_no", "phyto_cert_no", "transport_doc_no",
                     "origin_cert_no", "notes", mode="before")
    @classmethod
    def _strip(cls, v):
        if isinstance(v, str):
            v = v.strip()
            return v or None
        return v

    @field_validator("lot_codes")
    @classmethod
    def _codes(cls, v):
        seen, out = set(), []
        for code in (c.strip().upper() for c in v):
            if code and code not in seen:
                seen.add(code)
                out.append(code)
        return out


class ReturnUpdate(BaseModel):
    nil_return: bool = False
    consignments: Annotated[list[ConsignmentIn], Field(max_length=500)] = []


_LINE_COLS = ("ship_date", "commodity", "form", "grade", "quantity_kg", "fob_value_toea", "destination_country",
              "invoice_no", "phyto_cert_no", "transport_doc_no", "origin_cert_no", "lot_codes", "notes")


@router.put("/{return_id}")
def update_return(return_id: uuid.UUID, body: ReturnUpdate, user: AnyUser, conn: Conn) -> dict:
    if body.nil_return and body.consignments:
        raise HTTPException(422, "A nil return has no shipments")
    with conn.transaction():
        ret = _load(conn, user, return_id, write=True, lock=True)
        require_commodities(conn, [c.commodity for c in body.consignments])
        start = ret["period"]
        end = _next_month(start)
        for i, c in enumerate(body.consignments, 1):
            if not (start <= c.ship_date < end):
                raise HTTPException(422,
                                    f"Shipment {i}: the date is not in {ret['period_label']}")
        conn.execute("DELETE FROM export_consignments WHERE return_id = %s", (return_id,))
        for n, c in enumerate(body.consignments, 1):
            vals = c.model_dump()
            conn.execute(
                f"INSERT INTO export_consignments (id, return_id, line_no, {', '.join(_LINE_COLS)})"
                f" VALUES (%s, %s, %s, {', '.join(['%s'] * len(_LINE_COLS))})",
                [uuid.uuid4(), return_id, n, *[vals[k] for k in _LINE_COLS]],
            )
        conn.execute("UPDATE export_returns SET nil_return = %s, updated_at = now() WHERE id = %s",
                     (body.nil_return, return_id))
        audit(conn, user, "update", "export_return", str(return_id),
              {"nil_return": body.nil_return, "consignments": len(body.consignments),
               "kg": sum(c.quantity_kg for c in body.consignments)})
    return {"id": str(return_id)}


@router.post("/{return_id}/submit")
def submit_return(return_id: uuid.UUID, user: AnyUser, conn: Conn) -> dict:
    with conn.transaction():
        ret = _load(conn, user, return_id, write=True, lock=True)
        lines = conn.execute("SELECT count(*) AS n FROM export_consignments WHERE return_id = %s",
                             (return_id,)).fetchone()["n"]
        if not ret["nil_return"] and lines == 0:
            raise HTTPException(422,
                                "Add the month's shipments, or mark it a nil return if nothing was exported")
        conn.execute(
            "UPDATE export_returns SET status = 'SUBMITTED', submitted_at = now(), submitted_by = %s,"
            " updated_at = now() WHERE id = %s",
            (user.id, return_id),
        )
        audit(conn, user, "submit", "export_return", str(return_id))
    return {"id": str(return_id), "status": "SUBMITTED"}


class ReviewIn(BaseModel):
    decision: Literal["ACCEPTED", "QUERIED"]
    note: Annotated[str, Field(max_length=2000)] | None = None


@router.post("/{return_id}/review")
def review_return(return_id: uuid.UUID, body: ReviewIn, user: Registry, conn: Conn) -> dict:
    note = (body.note or "").strip() or None
    if body.decision == "QUERIED" and not note:
        raise HTTPException(422, "Say what the exporter needs to fix")
    with conn.transaction():
        ret = _load(conn, user, return_id, lock=True)
        if ret["status"] != "SUBMITTED":
            raise HTTPException(status.HTTP_409_CONFLICT, "Only a submitted return can be reviewed")
        conn.execute(
            "UPDATE export_returns SET status = %s, review_note = %s, reviewed_at = now(), reviewed_by = %s,"
            " updated_at = now() WHERE id = %s",
            (body.decision, note, user.id, return_id),
        )
        audit(conn, user, "review", "export_return", str(return_id), {"decision": body.decision, "note": note})
    return {"id": str(return_id), "status": body.decision}


# ------------------------------------------------------------------ detail and reconciliation


def _levy(settings, lines: list[dict]) -> dict | None:
    if not settings.levy_enabled:
        return None
    rate = settings.levy_rate_toea_per_kg
    kg = sum(c["quantity_kg"] for c in lines if c["commodity"] in settings.levy_commodities)
    return {"rate_toea_per_kg": rate, "commodities": list(settings.levy_commodities),
            "kg": kg, "amount_toea": round(kg * rate)}


def reconcile(conn, ret: dict, lines: list[dict], tolerance_pct: float) -> dict:
    """Compares a return with field records. Returns figures and a list of checks."""
    checks: list[dict] = []

    def flag(code: str, message: str, line: int | None = None, severity: str = "warn"):
        checks.append({"code": code, "severity": severity, "message": message, "line": line})

    start, end = ret["period"], _next_month(ret["period"])
    codes = sorted({code for c in lines for code in c["lot_codes"]})
    lots = {r["lot_code"]: r for r in conn.execute(
        "SELECT lot_code, grade, weight_kg, commodity, form, inspection_date, seller_name FROM inspection_lots"
        " WHERE NOT deleted AND upper(lot_code) = ANY (%s)",
        (codes,),
    ).fetchall()} if codes else {}
    lots = {k.upper(): v for k, v in lots.items()}
    elsewhere = {}
    if codes:
        for r in conn.execute(
            "SELECT DISTINCT code, b.name AS business_name, to_char(r.period, 'YYYY-MM') AS period"
            " FROM export_consignments c JOIN export_returns r ON r.id = c.return_id"
            " JOIN businesses b ON b.id = r.business_id, unnest(c.lot_codes) AS code"
            " WHERE c.return_id <> %s AND code = ANY (%s)",
            (ret["id"], codes),
        ).fetchall():
            elsewhere.setdefault(r["code"], []).append(f"{r['business_name']} {r['period']}")

    inspected_total = 0.0
    for i, c in enumerate(lines, 1):
        found = [lots[code] for code in c["lot_codes"] if code in lots]
        unknown = [code for code in c["lot_codes"] if code not in lots]
        inspected = sum(l["weight_kg"] or 0 for l in found if l["grade"] != "REJECT")
        inspected_total += inspected
        c["inspected_kg"] = inspected
        if not c["lot_codes"]:
            flag("NO_LOTS", "No inspection lots named for this shipment", i)
        if unknown:
            flag("UNKNOWN_LOTS", "Lot codes not found in inspections: " + ", ".join(unknown), i)
        rejects = [l["lot_code"] for l in found if l["grade"] == "REJECT"]
        if rejects:
            flag("REJECTED_LOTS", "Lots that failed inspection: " + ", ".join(rejects), i)
        dup = [f"{code} (also in {'; '.join(elsewhere[code])})" for code in c["lot_codes"] if code in elsewhere]
        if dup:
            flag("LOTS_CLAIMED_TWICE", "Lots already declared in another return: " + ", ".join(dup), i)
        wrong_crop = [l["lot_code"] for l in found if l["commodity"] != c["commodity"]]
        if wrong_crop:
            flag("LOT_CROP_MISMATCH", "Lots of a different crop: " + ", ".join(wrong_crop), i)
        if c["lot_codes"] and c["quantity_kg"] > inspected * (1 + tolerance_pct / 100):
            flag("MORE_THAN_INSPECTED",
                 f"Declared {c['quantity_kg']:g} kg but the lots named weigh {inspected:g} kg", i)
        if not c["phyto_cert_no"]:
            flag("NO_PHYTO_CERT", "No phytosanitary certificate number", i)

    licence_nos = [r["licence_no"] for r in conn.execute(
        "SELECT upper(licence_no) AS licence_no FROM licences WHERE business_id = %s AND licence_no IS NOT NULL",
        (ret["business_id"],),
    ).fetchall()]
    export_licence = conn.execute(
        "SELECT licence_no FROM licences WHERE business_id = %s AND licence_type = 'EXPORTER'"
        " AND status IN ('ACTIVE', 'SUSPENDED', 'REVOKED') AND issued_on < %s AND expires_on >= %s"
        " ORDER BY expires_on DESC LIMIT 1",
        (ret["business_id"], end, start),
    ).fetchone()
    if lines and export_licence is None:
        flag("NO_EXPORT_LICENCE", "No export licence covering this month")
    purchases = conn.execute(
        "SELECT coalesce(sum(quantity_kg), 0) AS kg, count(*) AS n FROM purchases"
        " WHERE NOT deleted AND upper(trim(buyer_licence_no)) = ANY (%s)"
        " AND (purchase_date AT TIME ZONE 'Pacific/Port_Moresby')::date >= %s"
        " AND (purchase_date AT TIME ZONE 'Pacific/Port_Moresby')::date < %s",
        (licence_nos, start, end),
    ).fetchone()
    declared = sum(c["quantity_kg"] for c in lines)
    return {
        "declared_kg": declared,
        "inspected_kg_of_named_lots": inspected_total,
        "purchases_recorded_kg": purchases["kg"],
        "purchases_recorded": purchases["n"],
        "export_licence_no": export_licence["licence_no"] if export_licence else None,
        "checks": checks,
    }


@router.get("/{return_id}")
def get_return(return_id: uuid.UUID, request: Request, user: AnyUser, conn: Conn) -> dict:
    ret = _load(conn, user, return_id)
    lines = conn.execute(
        f"SELECT id, {', '.join(_LINE_COLS)} FROM export_consignments WHERE return_id = %s"
        " ORDER BY line_no",
        (return_id,),
    ).fetchall()
    docs = conn.execute(
        "SELECT id, kind, filename, content_type, size_bytes, uploaded_at FROM return_documents"
        " WHERE return_id = %s ORDER BY uploaded_at",
        (return_id,),
    ).fetchall()
    settings = request.app.state.settings
    out = {k: v for k, v in ret.items() if k not in ("period", "created_by", "submitted_by", "reviewed_by")}
    out["period"] = ret["period_label"]
    out["due_on"] = _due_date(ret["period"], settings.return_due_day)
    out["editable"] = ret["status"] in EDITABLE and (user.role == "EXPORTER" or user.can_edit_register)
    out["consignments"] = lines
    out["documents"] = docs
    out["reconciliation"] = reconcile(conn, ret, lines, settings.return_tolerance_pct)
    levy = _levy(settings, lines)
    if levy is not None:
        out["levy"] = levy
    return out


# ------------------------------------------------------------------ documents


def _safe_filename(name: str) -> str:
    name = name.replace("\\", "/").rsplit("/", 1)[-1]
    name = re.sub(r"[^\w.\- ()]", "_", name).strip(" .")
    return (name or "document")[:150]


@router.post("/{return_id}/documents", status_code=201)
async def upload_document(return_id: uuid.UUID, request: Request, user: AnyUser, conn: Conn,
                          kind: Literal["INVOICE", "PHYTO", "TRANSPORT", "ORIGIN", "OTHER"],
                          filename: Annotated[str, Query(min_length=1, max_length=300)]) -> dict:
    """The file is the raw request body (PDF, JPEG or PNG, up to 8 MB)."""
    data = await request.body()
    if not data:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Empty file")
    content_type = next((t for magic, t in DOC_TYPES.items() if data.startswith(magic)), None)
    if content_type is None:
        raise HTTPException(status.HTTP_415_UNSUPPORTED_MEDIA_TYPE, "Send a PDF, JPEG or PNG")
    folder = request.app.state.settings.document_dir

    def store() -> dict:
        doc_id = uuid.uuid4()
        stored = f"{doc_id.hex}"
        with conn.transaction():
            _load(conn, user, return_id, write=True, lock=True)
            folder.mkdir(parents=True, exist_ok=True)
            (folder / stored).write_bytes(data)
            conn.execute(
                "INSERT INTO return_documents (id, return_id, kind, filename, content_type, size_bytes, sha256,"
                " stored_name, uploaded_by) VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s)",
                (doc_id, return_id, kind, _safe_filename(filename), content_type, len(data),
                 hashlib.sha256(data).hexdigest(), stored, user.id),
            )
            audit(conn, user, "upload", "return_document", str(doc_id), {"return_id": str(return_id), "kind": kind})
        return {"id": str(doc_id), "content_type": content_type}

    return await run_in_threadpool(store)


@router.get("/{return_id}/documents/{doc_id}")
def download_document(return_id: uuid.UUID, doc_id: uuid.UUID, request: Request, user: AnyUser,
                      conn: Conn) -> FileResponse:
    _load(conn, user, return_id)
    doc = conn.execute("SELECT * FROM return_documents WHERE id = %s AND return_id = %s",
                       (doc_id, return_id)).fetchone()
    path = request.app.state.settings.document_dir / doc["stored_name"] if doc else None
    if doc is None or not path.is_file():
        raise HTTPException(status.HTTP_404_NOT_FOUND, "No such document")
    return FileResponse(path, media_type=doc["content_type"], filename=doc["filename"],
                        headers={"Cache-Control": "private, no-store"})


@router.delete("/{return_id}/documents/{doc_id}", status_code=204)
def delete_document(return_id: uuid.UUID, doc_id: uuid.UUID, request: Request, user: AnyUser, conn: Conn) -> None:
    with conn.transaction():
        _load(conn, user, return_id, write=True, lock=True)
        doc = conn.execute("DELETE FROM return_documents WHERE id = %s AND return_id = %s RETURNING stored_name",
                           (doc_id, return_id)).fetchone()
        if doc is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "No such document")
        audit(conn, user, "delete", "return_document", str(doc_id), {"return_id": str(return_id)})
    (request.app.state.settings.document_dir / doc["stored_name"]).unlink(missing_ok=True)


# ------------------------------------------------------------------ month overview (Board only)


@router.get("/overview/{period}")
def overview(period: str, request: Request, _: Staff, conn: Conn) -> dict:
    """Every exporter licensed during the month, with its return (or the lack of one), and the
    month's totals beside what inspectors and officers recorded."""
    if not re.match(PERIOD_RE, period):
        raise HTTPException(422, "Period must be YYYY-MM")
    settings = request.app.state.settings
    start = _period(period)
    end = _next_month(start)
    due = _due_date(start, settings.return_due_day)
    rows = conn.execute(
        f"""
        WITH exporters AS (
            SELECT DISTINCT b.id, b.name FROM businesses b JOIN licences l ON l.business_id = b.id
            WHERE l.licence_type = 'EXPORTER' AND l.status IN ('ACTIVE', 'SUSPENDED', 'REVOKED')
              AND l.issued_on < %(end)s AND l.expires_on >= %(start)s
            UNION
            SELECT b.id, b.name FROM businesses b JOIN export_returns r ON r.business_id = b.id
            WHERE r.period = %(start)s
        )
        SELECT e.id AS business_id, e.name AS business_name, r.id AS return_id, r.status, r.nil_return,
               r.submitted_at,
               (SELECT coalesce(sum(c.quantity_kg), 0) FROM export_consignments c WHERE c.return_id = r.id) AS declared_kg,
               (SELECT coalesce(sum(i.weight_kg), 0) FROM inspection_lots i
                 WHERE NOT i.deleted AND i.grade <> 'REJECT' AND upper(i.lot_code) IN (
                   SELECT DISTINCT code FROM export_consignments c, unnest(c.lot_codes) code WHERE c.return_id = r.id)
               ) AS inspected_kg,
               (r.id IS NULL OR r.status IN ('DRAFT', 'QUERIED')) AND {TODAY} > %(due)s AS late
        FROM exporters e LEFT JOIN export_returns r ON r.business_id = e.id AND r.period = %(start)s
        ORDER BY lower(e.name)
        """,
        {"start": start, "end": end, "due": due},
    ).fetchall()
    by_crop = conn.execute(
        "SELECT c.commodity, sum(c.quantity_kg) AS declared_kg FROM export_consignments c"
        " JOIN export_returns r ON r.id = c.return_id WHERE r.period = %s AND r.status IN ('SUBMITTED', 'ACCEPTED')"
        " GROUP BY c.commodity ORDER BY 2 DESC",
        (start,),
    ).fetchall()
    field = conn.execute(
        "SELECT (SELECT coalesce(sum(weight_kg), 0) FROM inspection_lots WHERE NOT deleted AND grade <> 'REJECT'"
        "  AND (inspection_date AT TIME ZONE 'Pacific/Port_Moresby')::date >= %(start)s"
        "  AND (inspection_date AT TIME ZONE 'Pacific/Port_Moresby')::date < %(end)s) AS inspected_kg,"
        " (SELECT coalesce(sum(quantity_kg), 0) FROM purchases WHERE NOT deleted"
        "  AND (purchase_date AT TIME ZONE 'Pacific/Port_Moresby')::date >= %(start)s"
        "  AND (purchase_date AT TIME ZONE 'Pacific/Port_Moresby')::date < %(end)s) AS purchased_kg",
        {"start": start, "end": end},
    ).fetchone()
    out = {"period": period, "due_on": due, "exporters": rows, "declared_by_crop": by_crop,
           "field_records": field}
    if settings.levy_enabled:
        kg = conn.execute(
            "SELECT coalesce(sum(c.quantity_kg), 0) AS kg FROM export_consignments c"
            " JOIN export_returns r ON r.id = c.return_id"
            " WHERE r.period = %s AND r.status IN ('SUBMITTED', 'ACCEPTED') AND c.commodity = ANY (%s)",
            (start, list(settings.levy_commodities)),
        ).fetchone()["kg"]
        out["levy"] = {"rate_toea_per_kg": settings.levy_rate_toea_per_kg, "kg": kg,
                       "amount_toea": round(kg * settings.levy_rate_toea_per_kg)}
    return out
