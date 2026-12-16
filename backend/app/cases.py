"""Compliance cases (plan module 8): reports officers make in the field about unlicensed
trading, tampered or immature beans, border trade and the like, and the Board's follow-up.

The report itself is a field record uploaded by the phone (see sync.py). The follow-up
(status, who is handling it, notes) lives in case_reviews so the two never overwrite each other.
"""

from typing import Annotated, Literal

from fastapi import APIRouter, HTTPException, Query, status
from pydantic import BaseModel, Field

from .audit import audit
from .auth import CaseReviewer, Conn, Staff
from .schemas import CaseType

router = APIRouter(prefix="/api/cases")

CaseStatus = Literal["OPEN", "INVESTIGATING", "ACTION_TAKEN", "CLOSED"]

_SELECT = (
    "SELECT c.id, c.case_date, c.case_type, c.business_name, c.licence_no, c.people_involved, c.commodity,"
    " c.quantity_kg, c.description, c.action_taken, c.photos, c.location_name, c.latitude, c.longitude,"
    " coalesce((SELECT array_agg(ph.name ORDER BY ph.name) FROM photos ph"
    "   WHERE ph.complete AND ph.name = ANY (c.photos)), '{}') AS uploaded_photos,"
    " coalesce(o.display_name, c.created_by) AS officer, c.received_at,"
    " coalesce(r.status, 'OPEN') AS status, r.assigned_to, r.note AS review_note, r.updated_at AS reviewed_at,"
    " (SELECT b.name FROM licences l JOIN businesses b ON b.id = l.business_id"
    "   WHERE c.licence_no IS NOT NULL AND upper(l.licence_no) = upper(trim(c.licence_no)) LIMIT 1) AS registered_business"
    " FROM compliance_cases c LEFT JOIN case_reviews r ON r.case_id = c.id"
    " LEFT JOIN officers o ON o.id = c.created_by"
)


@router.get("")
def list_cases(_: Staff, conn: Conn, status_: Annotated[CaseStatus | None, Query(alias="status")] = None,
               case_type: CaseType | None = None, days: int | None = Query(default=None, ge=1, le=3660),
               open_only: bool = False) -> list[dict]:
    where, params = ["NOT c.deleted"], []
    if status_:
        where.append("coalesce(r.status, 'OPEN') = %s")
        params.append(status_)
    if open_only:
        where.append("coalesce(r.status, 'OPEN') <> 'CLOSED'")
    if case_type:
        where.append("c.case_type = %s")
        params.append(case_type)
    if days:
        where.append("c.case_date >= now() - make_interval(days => %s)")
        params.append(days)
    return conn.execute(f"{_SELECT} WHERE {' AND '.join(where)} ORDER BY c.case_date DESC LIMIT 1000",
                        params).fetchall()


@router.get("/map")
def cases_map(_: Staff, conn: Conn, days: int | None = Query(default=None, ge=1, le=3660)) -> dict:
    where, params = ["NOT c.deleted", "c.geom IS NOT NULL"], []
    if days:
        where.append("c.case_date >= now() - make_interval(days => %s)")
        params.append(days)
    rows = conn.execute(
        "SELECT c.id, c.case_date, c.case_type, c.business_name, c.location_name,"
        " coalesce(r.status, 'OPEN') AS status, ST_AsGeoJSON(c.geom)::json AS point"
        " FROM compliance_cases c LEFT JOIN case_reviews r ON r.case_id = c.id"
        f" WHERE {' AND '.join(where)} ORDER BY c.case_date DESC LIMIT 5000",
        params,
    ).fetchall()
    return {"type": "FeatureCollection", "features": [
        {"type": "Feature", "geometry": r["point"],
         "properties": {**{k: v for k, v in r.items() if k != "point"}, "layer": "case"}}
        for r in rows
    ]}


class ReviewIn(BaseModel):
    status: CaseStatus
    assigned_to: Annotated[str, Field(max_length=200)] | None = None
    note: Annotated[str, Field(max_length=4000)] | None = None


@router.put("/{case_id}/review")
def review_case(case_id: str, body: ReviewIn, user: CaseReviewer, conn: Conn) -> dict:
    with conn.transaction():
        if not conn.execute("SELECT 1 FROM compliance_cases WHERE id = %s", (case_id,)).fetchone():
            raise HTTPException(status.HTTP_404_NOT_FOUND, "No such case")
        conn.execute(
            "INSERT INTO case_reviews (case_id, status, assigned_to, note, updated_by) VALUES (%s, %s, %s, %s, %s)"
            " ON CONFLICT (case_id) DO UPDATE SET status = EXCLUDED.status, assigned_to = EXCLUDED.assigned_to,"
            " note = EXCLUDED.note, updated_at = now(), updated_by = EXCLUDED.updated_by",
            (case_id, body.status, (body.assigned_to or "").strip() or None, (body.note or "").strip() or None, user.id),
        )
        audit(conn, user, "review", "compliance_case", case_id, body.model_dump())
    return {"id": case_id, "status": body.status}
