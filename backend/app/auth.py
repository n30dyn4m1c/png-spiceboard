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


# Board staff. INSPECTOR: chief Spice Inspector (reads everything, reviews audits and cases).
# FINANCE: levy rates, levy payments, the Spice Stabilization Fund and export clearances.
BOARD_ROLES = ("ADMIN", "REGISTRY", "INSPECTOR", "FINANCE", "VIEWER")
# PNG Customs officers: may only verify export clearances (no field data, no register).
CUSTOMS_ROLE = "CUSTOMS"
# A licensed business's own login: sees and submits only its own returns and clearances.
BUSINESS_ROLES = ("EXPORTER", "OPERATOR")


class StaffUser(BaseModel):
    id: uuid.UUID
    email: str
    display_name: str
    role: str
    # Set only for business accounts (EXPORTER, OPERATOR): the business whose returns and
    # clearances they may see and submit.
    business_id: uuid.UUID | None = None
    business_name: str | None = None

    @property
    def is_board(self) -> bool:
        return self.role in BOARD_ROLES

    @property
    def is_business(self) -> bool:
        return self.role in BUSINESS_ROLES

    @property
    def can_edit_register(self) -> bool:
        return self.role in ("ADMIN", "REGISTRY")

    @property
    def can_review_cases(self) -> bool:
        return self.role in ("ADMIN", "REGISTRY", "INSPECTOR")

    @property
    def can_manage_finance(self) -> bool:
        return self.role in ("ADMIN", "FINANCE")

    @property
    def is_customs(self) -> bool:
        return self.role == CUSTOMS_ROLE


def current_user(request: Request, conn: Conn) -> StaffUser:
    """Anyone signed in to the dashboard, Board staff or an exporter."""
    token = request.cookies.get(SESSION_COOKIE)
    if not token:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Not signed in")
    row = conn.execute(
        "SELECT u.id, u.email, u.display_name, u.role, u.business_id, b.name AS business_name"
        " FROM staff_sessions s JOIN staff_users u ON u.id = s.user_id"
        " LEFT JOIN businesses b ON b.id = u.business_id"
        " WHERE s.token_hash = %s AND s.expires_at > now() AND u.active",
        (token_hash(token),),
    ).fetchone()
    if row is None:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Session expired")
    return StaffUser(**row)


def current_staff(user: Annotated[StaffUser, Depends(current_user)]) -> StaffUser:
    """Board staff only. Exporter accounts never reach field data, phones or other businesses."""
    if not user.is_board:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Board staff only")
    return user


def require_registry(user: Annotated[StaffUser, Depends(current_staff)]) -> StaffUser:
    if not user.can_edit_register:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Register staff only")
    return user


def require_case_reviewer(user: Annotated[StaffUser, Depends(current_staff)]) -> StaffUser:
    if not user.can_review_cases:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Register staff or inspectors only")
    return user


def require_admin(user: Annotated[StaffUser, Depends(current_staff)]) -> StaffUser:
    if user.role != "ADMIN":
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Admins only")
    return user


def require_finance(user: Annotated[StaffUser, Depends(current_staff)]) -> StaffUser:
    if not user.can_manage_finance:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Finance staff only")
    return user


AnyUser = Annotated[StaffUser, Depends(current_user)]
Staff = Annotated[StaffUser, Depends(current_staff)]
Registry = Annotated[StaffUser, Depends(require_registry)]
CaseReviewer = Annotated[StaffUser, Depends(require_case_reviewer)]
Admin = Annotated[StaffUser, Depends(require_admin)]
Finance = Annotated[StaffUser, Depends(require_finance)]


class LoginIn(BaseModel):
    email: str = Field(max_length=320)
    password: str = Field(max_length=200)


@router.post("/api/auth/login")
def login(body: LoginIn, request: Request, response: Response, conn: Conn) -> StaffUser:
    if not login_limiter.allow(_client_ip(request)):
        raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, "Too many attempts, try again later")
    row = conn.execute(
        "SELECT u.id, u.email, u.display_name, u.role, u.password_hash, u.business_id, b.name AS business_name"
        " FROM staff_users u LEFT JOIN businesses b ON b.id = u.business_id"
        " WHERE lower(u.email) = lower(%s) AND u.active",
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
    return StaffUser(**{k: v for k, v in row.items() if k != "password_hash"})


@router.post("/api/auth/logout", status_code=204)
def logout(request: Request, response: Response, conn: Conn) -> None:
    token = request.cookies.get(SESSION_COOKIE)
    if token:
        conn.execute("DELETE FROM staff_sessions WHERE token_hash = %s", (token_hash(token),))
    response.delete_cookie(SESSION_COOKIE, path="/")


@router.get("/api/auth/me")
def me(user: AnyUser) -> StaffUser:
    return user


@router.get("/api/auth/features")
def features(request: Request, _: AnyUser, conn: Conn) -> dict:
    """Which optional parts of the dashboard are switched on."""
    s = request.app.state.settings
    # The levy appears once the Board has entered at least one levy rate (Settings / Finance).
    levy = conn.execute("SELECT EXISTS (SELECT 1 FROM levy_rates) AS on").fetchone()["on"]
    return {"levy_enabled": levy, "public_register": s.public_register}


def create_staff_user(conn, email: str, display_name: str, password: str, role: str,
                      business_id: uuid.UUID | None = None) -> uuid.UUID:
    if len(password) < 10:
        raise ValueError("Password must be at least 10 characters")
    user_id = uuid.uuid4()
    conn.execute(
        "INSERT INTO staff_users (id, email, display_name, password_hash, role, business_id)"
        " VALUES (%s, %s, %s, %s, %s, %s)",
        (user_id, email.strip().lower(), display_name.strip(), hash_password(password), role, business_id),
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
