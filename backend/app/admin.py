"""Admin actions: enrol phones, revoke them, set their areas, review sync conflicts, manage
dashboard accounts (Board staff and exporter logins)."""

import uuid
from datetime import datetime, timedelta, timezone
from typing import Annotated, Literal

import psycopg
from fastapi import APIRouter, HTTPException, Request, status
from psycopg.types.json import Jsonb
from pydantic import BaseModel, Field, model_validator

from .audit import audit
from .auth import BUSINESS_ROLES, Admin, Conn, Staff, create_staff_user
from .security import hash_password, new_enrollment_code, token_hash

router = APIRouter(prefix="/api/admin")


class CodeIn(BaseModel):
    label: Annotated[str, Field(min_length=1, max_length=200)]


@router.post("/enrollment-codes")
def create_code(body: CodeIn, request: Request, admin: Admin, conn: Conn) -> dict:
    """The plain code is shown once, here. Only its hash is stored."""
    days = request.app.state.settings.enrollment_code_days
    code = new_enrollment_code()
    expires = datetime.now(timezone.utc) + timedelta(days=days)
    conn.execute(
        "INSERT INTO enrollment_codes (code_hash, label, created_by, expires_at) VALUES (%s, %s, %s, %s)",
        (token_hash(code), body.label.strip(), admin.id, expires),
    )
    return {"code": code, "label": body.label.strip(), "expires_at": expires.isoformat()}


@router.get("/devices")
def list_devices(_: Staff, conn: Conn) -> list[dict]:
    return conn.execute(
        "SELECT d.id, d.label, d.enrolled_at, d.last_seen_at, d.last_pull_at, d.revoked_at, d.areas,"
        " (SELECT count(*) FROM officers o WHERE o.device_id = d.id) AS officers,"
        " (SELECT count(*) FROM sync_conflicts c WHERE c.device_id = d.id AND c.resolved_at IS NULL) AS open_conflicts"
        " FROM devices d ORDER BY d.revoked_at NULLS FIRST, d.last_seen_at DESC NULLS LAST"
    ).fetchall()


@router.post("/devices/{device_id}/revoke", status_code=204)
def revoke_device(device_id: str, _: Admin, conn: Conn) -> None:
    cur = conn.execute(
        "UPDATE devices SET revoked_at = now() WHERE id = %s AND revoked_at IS NULL", (device_id,)
    )
    if cur.rowcount == 0:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "No such active device")


class AreaIn(BaseModel):
    province: Annotated[str, Field(min_length=1, max_length=200)]
    district: Annotated[str, Field(min_length=1, max_length=200)] | None = None


class AreasIn(BaseModel):
    areas: Annotated[list[AreaIn], Field(max_length=50)]


@router.put("/devices/{device_id}/areas")
def set_device_areas(device_id: str, body: AreasIn, admin: Admin, conn: Conn) -> dict:
    """Farmers and plots registered in these areas (by any phone) are copied down to this phone.
    Changing the list makes the phone start its download again from the beginning."""
    areas = [a.model_dump() for a in body.areas]
    with conn.transaction():
        cur = conn.execute(
            "UPDATE devices SET areas = %s, areas_rev = areas_rev + 1 WHERE id = %s RETURNING areas_rev",
            (Jsonb(areas), device_id),
        )
        row = cur.fetchone()
        if row is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "No such device")
        audit(conn, admin, "set_areas", "device", device_id, {"areas": areas})
    return {"areas": areas, "areas_rev": row["areas_rev"]}


@router.get("/conflicts")
def list_conflicts(_: Staff, conn: Conn, include_resolved: bool = False) -> list[dict]:
    where = "" if include_resolved else "WHERE c.resolved_at IS NULL"
    return conn.execute(
        "SELECT c.id, c.table_name, c.record_id, c.kind, c.detail, c.incoming_version, c.stored_version,"
        " c.incoming, c.device_id, d.label AS device_label, c.received_at, c.resolved_at, c.resolution"
        f" FROM sync_conflicts c LEFT JOIN devices d ON d.id = c.device_id {where}"
        " ORDER BY c.received_at DESC LIMIT 500"
    ).fetchall()


@router.post("/conflicts/{conflict_id}/resolve", status_code=204)
def resolve_conflict(conflict_id: int, admin: Admin, conn: Conn) -> None:
    """Marks a conflict reviewed; the server copy stays. To change the record, the officer
    edits it on the phone, which raises its version and uploads it again."""
    cur = conn.execute(
        "UPDATE sync_conflicts SET resolved_at = now(), resolved_by = %s, resolution = 'KEPT_SERVER'"
        " WHERE id = %s AND resolved_at IS NULL",
        (admin.id, conflict_id),
    )
    if cur.rowcount == 0:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "No such open conflict")


class StaffIn(BaseModel):
    email: Annotated[str, Field(min_length=3, max_length=320, pattern=r"^[^@\s]+@[^@\s]+$")]
    display_name: Annotated[str, Field(min_length=1, max_length=200)]
    password: Annotated[str, Field(min_length=10, max_length=200)]
    role: Literal["ADMIN", "REGISTRY", "INSPECTOR", "FINANCE", "VIEWER", "EXPORTER", "OPERATOR", "CUSTOMS"] = "VIEWER"
    business_id: uuid.UUID | None = None

    @model_validator(mode="after")
    def _exporter_needs_business(self):
        if (self.role in BUSINESS_ROLES) != (self.business_id is not None):
            raise ValueError("an exporter or operator account needs a business, and only those accounts have one")
        return self


@router.get("/staff")
def list_staff(_: Admin, conn: Conn) -> list[dict]:
    return conn.execute(
        "SELECT u.id, u.email, u.display_name, u.role, u.active, u.created_at, u.business_id,"
        " b.name AS business_name FROM staff_users u LEFT JOIN businesses b ON b.id = u.business_id"
        " ORDER BY u.role IN ('EXPORTER', 'OPERATOR'), u.display_name"
    ).fetchall()


@router.post("/staff", status_code=201)
def add_staff(body: StaffIn, admin: Admin, conn: Conn) -> dict:
    try:
        with conn.transaction():
            if body.business_id and not conn.execute(
                "SELECT 1 FROM businesses WHERE id = %s", (body.business_id,)
            ).fetchone():
                raise HTTPException(status.HTTP_404_NOT_FOUND, "No such business")
            user_id = create_staff_user(conn, body.email, body.display_name, body.password, body.role,
                                        body.business_id)
            audit(conn, admin, "create", "staff_user", str(user_id),
                  {"email": body.email, "role": body.role, "business_id": str(body.business_id or "")})
    except psycopg.errors.UniqueViolation:
        raise HTTPException(status.HTTP_409_CONFLICT, "That email already has an account") from None
    return {"id": str(user_id)}


class PasswordIn(BaseModel):
    password: Annotated[str, Field(min_length=10, max_length=200)]


@router.post("/staff/{user_id}/password", status_code=204)
def set_password(user_id: uuid.UUID, body: PasswordIn, admin: Admin, conn: Conn) -> None:
    """For an exporter or staff member who forgot theirs. Signs them out everywhere."""
    with conn.transaction():
        cur = conn.execute("UPDATE staff_users SET password_hash = %s WHERE id = %s",
                           (hash_password(body.password), user_id))
        if cur.rowcount == 0:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "No such user")
        conn.execute("DELETE FROM staff_sessions WHERE user_id = %s", (user_id,))
        audit(conn, admin, "set_password", "staff_user", str(user_id))


@router.post("/staff/{user_id}/deactivate", status_code=204)
def deactivate_staff(user_id: str, admin: Admin, conn: Conn) -> None:
    if user_id == str(admin.id):
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "You cannot deactivate yourself")
    with conn.transaction():
        cur = conn.execute("UPDATE staff_users SET active = false WHERE id::text = %s", (user_id,))
        conn.execute("DELETE FROM staff_sessions WHERE user_id::text = %s", (user_id,))
        if cur.rowcount:
            audit(conn, admin, "deactivate", "staff_user", user_id)
    if cur.rowcount == 0:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "No such user")
