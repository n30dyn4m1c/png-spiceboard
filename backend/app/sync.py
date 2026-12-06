"""Applying a phone's upload.

Conflict rule, per record (the phone bumps `version` on every local edit):

  * new id                                   -> insert, accepted
  * incoming version  > stored version       -> overwrite, accepted
  * same version, same updated_at/updated_by -> a retry of something already stored, accepted
  * same version, different content          -> COMPETING_EDIT conflict, server copy kept
  * incoming version  < stored version       -> STALE_VERSION conflict, server copy kept
  * fails validation or a database rule      -> INVALID conflict

Every conflict is parked in sync_conflicts for a person to review in the dashboard, and the
phone is told, so it marks the record CONFLICT instead of retrying forever. If the officer
edits the record again, its version rises and the next upload is judged afresh.

The whole batch runs in one transaction with a savepoint per record: a bad record is rolled
back on its own, and the phone only hears "accepted" for rows that were committed.
"""

from dataclasses import dataclass

import psycopg
from psycopg.types.json import Jsonb
from pydantic import ValidationError

from .schemas import RECORD_TYPES, OfficerIn, PlotIn, PushIn, ms_to_dt



@dataclass
class Outcome:
    accepted: list[dict]
    conflicts: list[dict]

    def as_json(self) -> dict:
        return {"accepted": self.accepted, "conflicts": self.conflicts}


def _short_validation_message(err: ValidationError) -> str:
    parts = []
    for e in err.errors()[:5]:
        loc = ".".join(str(x) for x in e["loc"])
        parts.append(f"{loc}: {e['msg']}")
    return "; ".join(parts)


def _upsert_sql(table: str, columns: list[str], boundary: bool) -> str:
    values = []
    for c in columns:
        if c == "boundary":
            values.append("%(boundary)s")
        else:
            values.append(f"%({c})s")
    insert_cols = list(columns)
    if boundary:
        insert_cols.append("boundary_geom")
        values.append("ST_GeomFromText(%(boundary_wkt)s, 4326)")
    updates = ", ".join(f"{c} = EXCLUDED.{c}" for c in insert_cols if c != "id")
    # Marks the row for phones pulling changes (see pull.py).
    updates += ", server_xid = pg_current_xact_id()"
    return (
        f"INSERT INTO {table} ({', '.join(insert_cols)}, received_at) "
        f"VALUES ({', '.join(values)}, now()) "
        f"ON CONFLICT (id) DO UPDATE SET {updates}, received_at = now() "
        f"WHERE {table}.version < EXCLUDED.version "
        "RETURNING id"
    )


def _record_conflict(conn, *, table, record_id, kind, detail, incoming_version, stored_version, raw, device_id):
    conn.execute(
        "INSERT INTO sync_conflicts (table_name, record_id, kind, detail, incoming_version,"
        " stored_version, incoming, device_id) VALUES (%s, %s, %s, %s, %s, %s, %s, %s)",
        (table, record_id, kind, detail, incoming_version, stored_version, Jsonb(raw), device_id),
    )


def _upsert_officers(conn, officers: list[dict], device_id: str) -> None:
    for raw in officers:
        try:
            o = OfficerIn.model_validate(raw)
        except ValidationError:
            continue  # officer names are a convenience for the dashboard; never block an upload
        conn.execute(
            "INSERT INTO officers (id, display_name, role, active, device_id, updated_at)"
            " VALUES (%s, %s, %s, %s, %s, now())"
            " ON CONFLICT (id) DO UPDATE SET display_name = EXCLUDED.display_name,"
            " role = EXCLUDED.role, active = EXCLUDED.active, device_id = EXCLUDED.device_id,"
            " updated_at = now()",
            (o.id, o.display_name, o.role, o.active, device_id),
        )


def apply_push(conn: psycopg.Connection, push: PushIn, device_id: str) -> Outcome:
    out = Outcome(accepted=[], conflicts=[])
    with conn.transaction():
        _upsert_officers(conn, push.officers, device_id)
        for wire_key, (table, model) in RECORD_TYPES.items():
            for raw in getattr(push, wire_key):
                _apply_one(conn, out, wire_key, table, model, raw, device_id)
        conn.execute("UPDATE devices SET last_seen_at = now() WHERE id = %s", (device_id,))
    return out


def _apply_one(conn, out: Outcome, wire_key: str, table: str, model, raw: dict, device_id: str) -> None:
    record_id = str(raw.get("id", ""))[:64] if isinstance(raw, dict) else ""
    raw_version = raw.get("version") if isinstance(raw, dict) else None
    version = raw_version if isinstance(raw_version, int) else None

    def conflict(kind: str, detail: str, stored_version: int | None) -> None:
        _record_conflict(
            conn, table=table, record_id=record_id or "?", kind=kind, detail=detail,
            incoming_version=version, stored_version=stored_version,
            raw=raw if isinstance(raw, dict) else {"value": raw}, device_id=device_id,
        )
        if record_id and version is not None:
            out.conflicts.append({"table": wire_key, "id": record_id, "version": version, "kind": kind, "detail": detail})

    try:
        rec = model.model_validate(raw)
    except ValidationError as e:
        conflict("INVALID", _short_validation_message(e), None)
        return

    row = rec.to_row()
    row["received_from"] = device_id
    is_plot = isinstance(rec, PlotIn)
    if is_plot:
        row["boundary"] = Jsonb(row["boundary"])
        row["boundary_wkt"] = rec.boundary_wkt()
    columns = [c for c in row if c != "boundary_wkt"]

    try:
        with conn.transaction():
            inserted = conn.execute(_upsert_sql(table, columns, is_plot), row).fetchone()
    except psycopg.errors.IntegrityError as e:
        detail = "duplicate lot code" if "lot_code" in str(e) else "database rule failed"
        conflict("INVALID", detail, None)
        return
    except psycopg.errors.DataError as e:
        conflict("INVALID", f"bad value: {e.diag.message_primary or 'data error'}", None)
        return

    if inserted is not None:
        out.accepted.append({"table": wire_key, "id": rec.id, "version": rec.version})
        return

    stored = conn.execute(
        f"SELECT version, updated_at, updated_by FROM {table} WHERE id = %s", (rec.id,)
    ).fetchone()
    if stored is None:  # deleted between the two statements; vanishingly rare
        conflict("INVALID", "record changed during upload, retry", None)
        return
    if rec.version == stored["version"]:
        same = stored["updated_by"] == rec.updated_by and stored["updated_at"] == ms_to_dt(rec.updated_at)
        if same:
            out.accepted.append({"table": wire_key, "id": rec.id, "version": rec.version})
        else:
            conflict("COMPETING_EDIT", "another edit with the same version number is already on the server", stored["version"])
    else:
        conflict("STALE_VERSION", f"server already has version {stored['version']}", stored["version"])
