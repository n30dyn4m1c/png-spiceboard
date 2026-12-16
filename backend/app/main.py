"""Spice Board sync API and management dashboard.

    /api/v1/...        phones (device bearer token)
    /api/auth/...      dashboard sign-in
    /api/dashboard/... figures for the dashboard (staff session)
    /api/admin/...     phones, conflicts, staff accounts (admin session)
    /api/export/...    CSV downloads (staff session)
    /api/register/...  buyer / exporter register and licences (staff session)
    /api/returns/...   monthly export returns (staff, or an exporter's own login)
    /api/cases/...     compliance cases reported from the field (staff session)
    /api/photos/...    photos uploaded by phones (staff session)
    /api/reference/... commodities, grade limits and other Board settings
    /api/public/...    the public licence register, only when PUBLIC_REGISTER is on
    /                  the dashboard itself (static files)
"""

import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI, HTTPException, Query, Request
from fastapi.responses import JSONResponse
from fastapi.staticfiles import StaticFiles

from . import admin, auth, cases, clearances, dashboard_api, finance, licensing, photos, reference, register, returns
from .auth import Conn, Device
from .config import Settings, load_settings
from .db import make_pool, migrate
from .pull import pull as pull_records
from .schemas import MAX_RECORDS_PER_PUSH, RECORD_TYPES, PushIn
from .sync import apply_push

log = logging.getLogger("spiceboard")

# Phones send at most 200 records per table per round (SyncRepository.BATCH), a few hundred KB.
MAX_BODY_BYTES = 8 * 1024 * 1024


def bootstrap_admin(pool, settings: Settings) -> None:
    if not (settings.admin_email and settings.admin_password):
        return
    with pool.connection() as conn:
        if conn.execute("SELECT 1 FROM staff_users LIMIT 1").fetchone():
            return
        auth.create_staff_user(conn, settings.admin_email, "Administrator", settings.admin_password, "ADMIN")
        log.warning("Created first admin account %s", settings.admin_email)


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or load_settings()

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        applied = migrate(settings.database_url)
        if applied:
            log.warning("Applied migrations: %s", ", ".join(applied))
        pool = make_pool(settings.database_url)
        app.state.pool = pool
        bootstrap_admin(pool, settings)
        try:
            yield
        finally:
            pool.close()

    app = FastAPI(title="Spice Board API", version="0.3.0", lifespan=lifespan,
                  docs_url="/api/docs", openapi_url="/api/openapi.json", redoc_url=None)
    app.state.settings = settings

    @app.middleware("http")
    async def limits_and_headers(request: Request, call_next):
        length = request.headers.get("content-length")
        if length and length.isdigit() and int(length) > MAX_BODY_BYTES:
            return JSONResponse({"detail": "Upload too large"}, status_code=413)
        response = await call_next(request)
        response.headers.setdefault("X-Content-Type-Options", "nosniff")
        response.headers.setdefault("Referrer-Policy", "same-origin")
        response.headers.setdefault("X-Frame-Options", "DENY")
        if request.url.path.startswith("/api/"):
            response.headers.setdefault("Cache-Control", "no-store")
        return response

    @app.get("/healthz")
    def healthz(conn: Conn) -> dict:
        conn.execute("SELECT 1")
        return {"ok": True}

    @app.post("/api/v1/sync/push")
    def push(body: PushIn, device_id: Device, conn: Conn) -> dict:
        total = sum(len(getattr(body, key)) for key in RECORD_TYPES)
        if total > MAX_RECORDS_PER_PUSH:
            raise HTTPException(413, f"At most {MAX_RECORDS_PER_PUSH} records per upload")
        if body.schema_version != 1:
            raise HTTPException(400, "Unsupported schema_version; update the server")
        return apply_push(conn, body, device_id).as_json()

    @app.get("/api/v1/sync/pull")
    def pull(device_id: Device, conn: Conn, cursor: str | None = Query(default=None, max_length=2000),
             register_etag: str | None = Query(default=None, max_length=64),
             reference_etag: str | None = Query(default=None, max_length=64),
             limit: int = Query(default=500, ge=1, le=1000)) -> dict:
        """Farmers and plots for this phone's areas, changed since `cursor`, plus the licence
        register and reference data when they differ from `register_etag` / `reference_etag`. Call again while `more` is true."""
        return pull_records(conn, device_id, cursor, register_etag, limit, reference_etag)

    @app.get("/api/v1/ping")
    def ping(device_id: Device, conn: Conn) -> dict:
        """Lets the phone check its server address and token without sending data."""
        row = conn.execute("SELECT label FROM devices WHERE id = %s", (device_id,)).fetchone()
        return {"ok": True, "device_label": row["label"] if row else None}

    app.include_router(auth.router)
    app.include_router(admin.router)
    app.include_router(dashboard_api.router)
    app.include_router(dashboard_api.export_router)
    app.include_router(photos.device_router)
    app.include_router(photos.staff_router)
    app.include_router(register.router)
    app.include_router(register.public_router)
    app.include_router(returns.router)
    app.include_router(cases.router)
    app.include_router(reference.router)
    app.include_router(licensing.router)
    app.include_router(finance.router)
    app.include_router(clearances.router)

    if settings.dashboard_dir and settings.dashboard_dir.is_dir():
        app.mount("/", StaticFiles(directory=settings.dashboard_dir, html=True), name="dashboard")

    return app
