"""Who changed what in the dashboard. Phone uploads are traced by their own audit columns."""

from psycopg.types.json import Jsonb


def audit(conn, user, action: str, entity: str, entity_id: str, detail: dict | None = None) -> None:
    conn.execute(
        "INSERT INTO audit_log (staff_id, action, entity, entity_id, detail) VALUES (%s, %s, %s, %s, %s)",
        (user.id if user else None, action, entity, str(entity_id), Jsonb(detail or {})),
    )
