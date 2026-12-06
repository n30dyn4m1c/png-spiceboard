"""Two kinds of caller:

* Board staff using the dashboard: email + password, then an HttpOnly session cookie.
* Phones: enrolled once with a single-use code made in the dashboard, then a long random
  bearer token. Officers on a phone keep their offline PIN login; the server trusts the phone,
  and records already say which officer made them.
"""

import uuid
from datetime import datetime, timedelta, timezone
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Request, Response, status
from pydantic import BaseModel, Field

from .ratelimit import AttemptLimiter
from .schemas import EnrollIn
from .security import hash_password, new_token, normalise_code, token_hash, verify_password

SESSION_COOKIE = "sb_session"

login_limiter = AttemptLimiter(max_attempts=10, window_s=15 * 60)
enroll_limiter = AttemptLimiter(max_attempts=10, window_s=15 * 60)

router = APIRouter()


def _client_ip(request: Request) -> str:
    return request.client.host if request.client else "unknown"


def get_conn(request: Request):
    with request.app.state.pool.connection() as conn:
        yield conn


Conn = Annotated[object, Depends(get_conn)]


# ------------------------------------------------------------------ staff


class StaffUser(BaseModel):
    id: uuid.UUID
    email: str
    display_name: str
    role: str


def current_staff(request: Request, conn: Conn) -> StaffUser:
    token = request.cookies.get(SESSION_COOKIE)
    if not token:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Not signed in")
    row = conn.execute(
        "SELECT u.id, u.email, u.display_name, u.role FROM staff_sessions s"
        " JOIN staff_users u ON u.id = s.user_id"
        " WHERE s.token_hash = %s AND s.expires_at > now() AND u.active",
        (token_hash(token),),
    ).fetchone()
    if row is None:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Session expired")
    return StaffUser(**row)


def require_admin(user: Annotated[StaffUser, Depends(current_staff)]) -> StaffUser:
    if user.role != "ADMIN":
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Admins only")
    return user


Staff = Annotated[StaffUser, Depends(current_staff)]
Admin = Annotated[StaffUser, Depends(require_admin)]


class LoginIn(BaseModel):
    email: str = Field(max_length=320)
    password: str = Field(max_length=200)


@router.post("/api/auth/login")
def login(body: LoginIn, request: Request, response: Response, conn: Conn) -> StaffUser:
    if not login_limiter.allow(_client_ip(request)):
        raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, "Too many attempts, try again later")
    row = conn.execute(
        "SELECT id, email, display_name, role, password_hash FROM staff_users"
        " WHERE lower(email) = lower(%s) AND active",
        (body.email.strip(),),
    ).fetchone()
    if row is None or not verify_password(body.password, row["password_hash"]):
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Wrong email or password")
    settings = request.app.state.settings
    token = new_token()
    expires = datetime.now(timezone.utc) + timedelta(hours=settings.session_hours)
    with conn.transaction():
        conn.execute("DELETE FROM staff_sessions WHERE expires_at < now()")
        conn.execute(
            "INSERT INTO staff_sessions (token_hash, user_id, expires_at) VALUES (%s, %s, %s)",
            (token_hash(token), row["id"], expires),
        )
    response.set_cookie(
        SESSION_COOKIE, token, max_age=settings.session_hours * 3600, httponly=True,
        secure=settings.cookie_secure, samesite="strict", path="/",
    )
    return StaffUser(**{k: row[k] for k in ("id", "email", "display_name", "role")})


@router.post("/api/auth/logout", status_code=204)
def logout(request: Request, response: Response, conn: Conn) -> None:
    token = request.cookies.get(SESSION_COOKIE)
    if token:
        conn.execute("DELETE FROM staff_sessions WHERE token_hash = %s", (token_hash(token),))
    response.delete_cookie(SESSION_COOKIE, path="/")


@router.get("/api/auth/me")
def me(user: Staff) -> StaffUser:
    return user


def create_staff_user(conn, email: str, display_name: str, password: str, role: str) -> uuid.UUID:
    if len(password) < 10:
        raise ValueError("Password must be at least 10 characters")
    user_id = uuid.uuid4()
    conn.execute(
        "INSERT INTO staff_users (id, email, display_name, password_hash, role) VALUES (%s, %s, %s, %s, %s)",
        (user_id, email.strip().lower(), display_name.strip(), hash_password(password), role),
    )
    return user_id


# ------------------------------------------------------------------ devices


def current_device(request: Request, conn: Conn) -> str:
    header = request.headers.get("authorization", "")
    scheme, _, token = header.partition(" ")
    if scheme.lower() != "bearer" or not token:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Device token missing")
    row = conn.execute(
        "SELECT id FROM devices WHERE token_hash = %s AND revoked_at IS NULL", (token_hash(token.strip()),)
    ).fetchone()
    if row is None:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Device not enrolled or revoked")
    return row["id"]


Device = Annotated[str, Depends(current_device)]


@router.post("/api/v1/devices/enroll")
def enroll(body: EnrollIn, request: Request, conn: Conn) -> dict:
    if not enroll_limiter.allow(_client_ip(request)):
        raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, "Too many attempts, try again later")
    code_hash = token_hash(normalise_code(body.code))
    token = new_token()
    with conn.transaction():
        code = conn.execute(
            "SELECT label FROM enrollment_codes WHERE code_hash = %s AND used_at IS NULL"
            " AND expires_at > now() FOR UPDATE",
            (code_hash,),
        ).fetchone()
        if code is None:
            raise HTTPException(status.HTTP_403_FORBIDDEN, "Code is wrong, used or expired")
        label = body.label.strip() or code["label"]
        # Re-enrolling the same phone (e.g. after its token was revoked) replaces its token.
        conn.execute(
            "INSERT INTO devices (id, label, token_hash, enrolled_at) VALUES (%s, %s, %s, now())"
            " ON CONFLICT (id) DO UPDATE SET label = EXCLUDED.label, token_hash = EXCLUDED.token_hash,"
            " enrolled_at = now(), revoked_at = NULL",
            (body.device_id, label, token_hash(token)),
        )
        conn.execute(
            "UPDATE enrollment_codes SET used_at = now(), device_id = %s WHERE code_hash = %s",
            (body.device_id, code_hash),
        )
    return {"device_token": token, "label": label}
