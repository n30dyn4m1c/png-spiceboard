# Architecture

```
Android app (app/)                         Server (backend/ + dashboard/)
Compose screens -> ViewModels              FastAPI (uvicorn, app.asgi:app)
  -> Repositories -> Room DAOs             ├─ /api/v1/*      phones (device token)
  -> SQLCipher SQLite                      ├─ /api/auth/*    staff login (cookie)
SyncWorker (WorkManager)                   ├─ /api/dashboard/*, /api/export/*.csv
  -> SyncRepository -> HttpRemoteApi ───►  ├─ /api/admin/*   ADMIN only
                                           └─ /  static dashboard (DASHBOARD_DIR)
                                           psycopg3 -> PostgreSQL 16 + PostGIS 3.4
```

## App (`app/src/main/java/pg/spiceboard/field/`)
- `domain/` pure Kotlin: Enums, Places, Validation, Money, Geo, VanillaGrading, LotCodes, PinHasher
- `data/model` RecordMeta + entities (User, Farmer, Plot, Visit, Harvest, Purchase, InspectionLot);
  `data/dao` one DAO per table; `data/db` AppDatabase, Converters, DatabaseKeyProvider;
  `data/repo` AuthRepository, RecordStamper, FieldRepositories
- `device/` LocationService, PhotoStore, DeviceIdentity
- `sync/` SyncRepository (+ RemoteApi), HttpRemoteApi, SyncJson, ServerConfig, SyncWorker
- `ui/` auth, home, farmer, plot, visit, harvest, purchase, inspection, records, sync
  (ServerSetupScreen), components, theme
- Wiring: `AppContainer` (manual DI), `SpiceFieldApp`, `MainActivity`

## Stack (from `gradle/libs.versions.toml`, `app/build.gradle.kts`)
AGP 8.7.3, Gradle 8.11.1, Kotlin 2.1.0, KSP 2.1.0-1.0.29, Compose BOM 2024.12.01,
Room 2.6.1, SQLCipher 4.6.1, WorkManager 2.10.0, Navigation 2.8.5, play-services-location
21.3.0. compileSdk/targetSdk 35, minSdk 26, JVM target 17. Version 0.2.0-phase2 (code 2).

## Server (`backend/app/`)
`main.py` app + `/healthz`, sync push, ping; `auth.py` login and device enrol; `sync.py`
conflict rules; `dashboard_api.py` figures and CSV; `admin.py`; `schemas.py` pydantic models;
`db.py` migration runner; `cli.py`; `demo_seed.py`; `ratelimit.py`; `security.py`; `config.py`.
Pinned: fastapi 0.165.2, uvicorn 0.55.0, psycopg 3.3.9, pydantic 2.14.4; Python 3.12 image.

## Deploy
`docker-compose.yml`: `db` (postgis/postgis:16-3.4, no host port), `api` (built from
`backend/Dockerfile`, includes `dashboard/`, port `${API_PORT:-8000}`), `caddy` (profile `https`).
Migrations run on API start.

## Sync flow
Phone stamps each record (UUID, user, device, timestamps, `version`, sync status), uploads
batches (max 200 per table, 2,000 total) with its device token; server replies with accepted and
conflict lists; phone marks conflicts `CONFLICT` and stops resending until edited again.
