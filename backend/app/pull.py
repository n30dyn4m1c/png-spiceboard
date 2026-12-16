"""Copying shared records down to phones.

A phone receives, for the areas an admin assigned to it in the dashboard:
  * farmers registered in those areas by any other phone, and their plots
  * the whole licence register (it is small), so officers can check a buyer's licence offline
  * the Board's reference data (commodities, grade limits, licence types, levy rates and
    stabilization price bands; see reference.py), when it differs from the phone's copy

Paging is by (server_xid, id): server_xid is the transaction that last wrote the row (set by
every upload, see sync.py). Only rows from transactions older than every transaction still
running are handed out, so an upload that is slow to commit can never be skipped by a phone
whose cursor has already moved past it. Deleted rows are sent too, so the phone hides them.

The cursor is opaque to the phone. It carries the device's areas revision: when an admin
changes the areas, the server starts the phone from the beginning again.
"""

import base64
import hashlib
import json

from . import reference
from .schemas import FarmerIn, PlotIn, dt_to_ms

PULL_TABLES = {
    "farmers": ("farmers", FarmerIn),
    "plots": ("plots", PlotIn),
}
MAX_LIMIT = 1000

_START = ["0", ""]


def encode_cursor(rev: int, positions: dict[str, list[str]]) -> str:
    raw = json.dumps({"rev": rev, **positions}, separators=(",", ":")).encode()
    return base64.urlsafe_b64encode(raw).decode().rstrip("=")


def decode_cursor(cursor: str | None, rev: int) -> dict[str, list[str]]:
    """Positions per table, or the start when the cursor is missing, unreadable or stale."""
    start = {key: list(_START) for key in PULL_TABLES}
    if not cursor:
        return start
    try:
        padded = cursor + "=" * (-len(cursor) % 4)
        data = json.loads(base64.urlsafe_b64decode(padded.encode()))
        if data.get("rev") != rev:
            return start
        out = {}
        for key in PULL_TABLES:
            xid, rid = data[key]
            if not (isinstance(xid, str) and xid.isdigit() and isinstance(rid, str) and len(rid) <= 64):
                return start
            out[key] = [xid, rid]
        return out
    except (ValueError, KeyError, TypeError):
        return start


def _wire(row: dict, model) -> dict:
    out = {k: row[k] for k in model.model_fields if k in row}
    for name in model.__private_attributes__["_time_fields"].default:
        out[name] = dt_to_ms(out.get(name))
    return out


_AREA_MATCH = (
    "EXISTS (SELECT 1 FROM jsonb_array_elements(%(areas)s::jsonb) a"
    " WHERE a->>'province' = f.province AND (a->>'district' IS NULL OR a->>'district' = f.district))"
)


def _page(conn, key: str, device_id: str, areas, position: list[str], limit: int) -> list[dict]:
    table, model = PULL_TABLES[key]
    cols = ", ".join(f"t.{c}" for c in model.model_fields)
    # Plots follow their farmer's area.
    join = " JOIN farmers f ON f.id = t.farmer_id" if table != "farmers" else ""
    area = _AREA_MATCH if table != "farmers" else _AREA_MATCH.replace("f.", "t.")
    sql = (
        f"SELECT {cols}, t.server_xid::text AS server_xid FROM {table} t{join}"
        f" WHERE t.received_from <> %(device)s AND {area}"
        " AND t.server_xid < pg_snapshot_xmin(pg_current_snapshot())"
        " AND (t.server_xid, t.id) > (%(xid)s::xid8, %(rid)s)"
        " ORDER BY t.server_xid, t.id LIMIT %(limit)s"
    )
    return conn.execute(sql, {
        "device": device_id, "areas": json.dumps(areas), "xid": position[0], "rid": position[1], "limit": limit,
    }).fetchall()


def register_snapshot(conn) -> tuple[str, list[dict]]:
    """Issued licences with their holder, for checking in the field. Returns (etag, rows)."""
    rows = conn.execute(
        "SELECT l.licence_no, l.licence_type, l.status, l.commodities,"
        " to_char(l.issued_on, 'YYYY-MM-DD') AS issued_on, to_char(l.expires_on, 'YYYY-MM-DD') AS expires_on,"
        " b.name AS business_name, b.province, b.district"
        " FROM licences l JOIN businesses b ON b.id = l.business_id"
        " WHERE l.licence_no IS NOT NULL AND l.status IN ('ACTIVE', 'SUSPENDED', 'REVOKED')"
        " ORDER BY upper(l.licence_no)"
    ).fetchall()
    etag = hashlib.sha256(json.dumps(rows, sort_keys=True, default=str).encode()).hexdigest()[:24]
    return etag, rows


def pull(conn, device_id: str, cursor: str | None, register_etag: str | None, limit: int,
         reference_etag: str | None = None) -> dict:
    limit = max(1, min(limit, MAX_LIMIT))
    dev = conn.execute("SELECT areas, areas_rev FROM devices WHERE id = %s", (device_id,)).fetchone()
    areas, rev = dev["areas"], dev["areas_rev"]
    positions = decode_cursor(cursor, rev)

    out: dict = {"areas": areas, "more": False}
    for key, (_, model) in PULL_TABLES.items():
        rows = _page(conn, key, device_id, areas, positions[key], limit) if areas else []
        if rows:
            positions[key] = [rows[-1]["server_xid"], rows[-1]["id"]]
        if len(rows) == limit:
            out["more"] = True
        out[key] = [_wire(r, model) for r in rows]

    etag, licences = register_snapshot(conn)
    out["register"] = None if etag == register_etag else {"etag": etag, "licences": licences}
    ref_etag, ref = reference.snapshot(conn)
    out["reference"] = None if ref_etag == reference_etag else {"etag": ref_etag, **ref}
    out["cursor"] = encode_cursor(rev, positions)
    conn.execute("UPDATE devices SET last_pull_at = now() WHERE id = %s", (device_id,))
    return out
