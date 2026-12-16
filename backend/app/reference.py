"""Reference data the Board configures: regulated commodities and their grade limits.

Everything here is data the Spice Industry Act review (2025-2026) may change, so none of it is
hard-coded. Phones receive a snapshot in every pull (see pull.py) and keep working with their
last copy while out of signal.

    GET  /api/reference                       everything, for the dashboard pickers
    PUT  /api/reference/commodities/{code}    add or edit a commodity (admin)
    PUT  /api/reference/grade-rules/{code}    replace a commodity's grade limits (admin)

Later slices add licence types (licensing) and levy rates and price bands (finance) to the same
snapshot, so a phone has one etag to compare.
"""

import hashlib
import json
import re
from typing import Annotated, Literal

from fastapi import APIRouter, HTTPException, status
from pydantic import BaseModel, Field

from .audit import audit
from .auth import Admin, AnyUser, Conn

router = APIRouter(prefix="/api/reference")

Category = Literal["POD_SEED", "ROOT_BARK", "FRUIT_BUD_LEAF", "OTHER"]
CODE_PATTERN = r"^[A-Z][A-Z0-9_]{1,31}$"

_COMMODITY_COLS = ("code", "name", "name_tpi", "category", "includes", "regulated", "active", "grading", "sort_order")


def commodities(conn, active_only: bool = False) -> list[dict]:
    where = "WHERE active" if active_only else ""
    return conn.execute(
        f"SELECT {', '.join(_COMMODITY_COLS)} FROM commodities {where} ORDER BY sort_order, code"
    ).fetchall()


def grade_rules(conn) -> list[dict]:
    return conn.execute(
        "SELECT commodity, grade, max_moisture_pct, max_foreign_matter_pct, max_defects_pct"
        " FROM grade_rules ORDER BY commodity, grade"
    ).fetchall()


def require_commodities(conn, codes, *, regulated: bool = False) -> None:
    """422 unless every code is in the commodities table (and regulated, when asked)."""
    codes = sorted(set(c for c in codes if c))
    if not codes:
        return
    rows = conn.execute("SELECT code, regulated FROM commodities WHERE code = ANY (%s)", (codes,)).fetchall()
    known = {r["code"]: r["regulated"] for r in rows}
    unknown = [c for c in codes if c not in known]
    if unknown:
        raise HTTPException(422, f"Unknown commodity: {', '.join(unknown)}")
    if regulated:
        not_regulated = [c for c in codes if not known[c]]
        if not_regulated:
            raise HTTPException(422, f"Not a regulated spice: {', '.join(not_regulated)}")


# Sections other modules add to the snapshot: name -> function(conn) -> list[dict].
SNAPSHOT_SECTIONS: dict = {
    "commodities": lambda conn: commodities(conn),
    "grade_rules": grade_rules,
}


def snapshot(conn) -> tuple[str, dict]:
    """Everything phones need, and an etag that changes whenever any of it does."""
    data = {name: fn(conn) for name, fn in SNAPSHOT_SECTIONS.items()}
    etag = hashlib.sha256(json.dumps(data, sort_keys=True, default=str).encode()).hexdigest()[:24]
    return etag, data


@router.get("")
def get_reference(_: AnyUser, conn: Conn) -> dict:
    return snapshot(conn)[1]


class CommodityIn(BaseModel):
    name: Annotated[str, Field(min_length=1, max_length=100)]
    name_tpi: Annotated[str, Field(max_length=100)] | None = None
    category: Category
    includes: Annotated[str, Field(max_length=200)] | None = None
    regulated: bool = True
    active: bool = True
    grading: Literal["VANILLA", "GENERIC"] = "GENERIC"
    sort_order: Annotated[int, Field(ge=0, le=10_000)] = 100


@router.put("/commodities/{code}")
def put_commodity(code: str, body: CommodityIn, user: Admin, conn: Conn) -> dict:
    if not re.match(CODE_PATTERN, code):
        raise HTTPException(422, "Codes are capital letters, digits and _, e.g. LEMONGRASS")
    vals = {"code": code, **body.model_dump()}
    cols = _COMMODITY_COLS
    with conn.transaction():
        before = conn.execute("SELECT * FROM commodities WHERE code = %s", (code,)).fetchone()
        conn.execute(
            f"INSERT INTO commodities ({', '.join(cols)}, updated_by) VALUES ({', '.join(['%s'] * len(cols))}, %s)"
            f" ON CONFLICT (code) DO UPDATE SET {', '.join(f'{c} = EXCLUDED.{c}' for c in cols if c != 'code')},"
            " updated_at = now(), updated_by = EXCLUDED.updated_by",
            [*[vals[c] for c in cols], user.id],
        )
        for hook in COMMODITY_HOOKS:
            hook(conn, code, vals)
        audit(conn, user, "update" if before else "create", "commodity", code, body.model_dump())
    return {"code": code}


# Called after a commodity is added or changed, inside the same transaction (the stabilization
# fund opens an account for every regulated spice, see fund.py).
COMMODITY_HOOKS: list = []


class GradeRuleIn(BaseModel):
    grade: Literal["A", "B", "C"]
    max_moisture_pct: Annotated[float, Field(ge=0, le=100)] | None = None
    max_foreign_matter_pct: Annotated[float, Field(ge=0, le=100)] | None = None
    max_defects_pct: Annotated[float, Field(ge=0, le=100)] | None = None


@router.put("/grade-rules/{code}")
def put_grade_rules(code: str, body: Annotated[list[GradeRuleIn], Field(max_length=3)], user: Admin,
                    conn: Conn) -> dict:
    if len({r.grade for r in body}) != len(body):
        raise HTTPException(422, "Each grade once")
    with conn.transaction():
        row = conn.execute("SELECT grading FROM commodities WHERE code = %s", (code,)).fetchone()
        if row is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "No such commodity")
        conn.execute("DELETE FROM grade_rules WHERE commodity = %s", (code,))
        for r in body:
            conn.execute(
                "INSERT INTO grade_rules (commodity, grade, max_moisture_pct, max_foreign_matter_pct,"
                " max_defects_pct, updated_by) VALUES (%s, %s, %s, %s, %s, %s)",
                (code, r.grade, r.max_moisture_pct, r.max_foreign_matter_pct, r.max_defects_pct, user.id),
            )
        audit(conn, user, "update", "grade_rules", code, {"rules": [r.model_dump() for r in body]})
    return {"code": code, "rules": len(body)}
