# Architecture

```
Android app (app/)                         Server (backend/ + dashboard/)
Compose screens -> ViewModels              FastAPI (uvicorn, app.asgi:app)
  -> Repositories -> Room DAOs             ├─ /api/v1/*        phones (device token): push, pull, photos
  -> SQLCipher SQLite (DB v3)              ├─ /api/auth/*      staff and business logins (cookie)
SyncWorker (WorkManager)                   ├─ /api/dashboard/*, /api/export/*.csv
  -> SyncRepository -> HttpRemoteApi ───►  ├─ /api/register/*, /api/returns/*, /api/cases/*
     push, then pull (cursor + etags)      ├─ /api/reference/*  Board-configured reference data
                                           ├─ /api/finance/*    levy rates, Stabilization Fund
                                           ├─ /api/clearances/* export clearance, Customs check
                                           ├─ /api/admin/*      ADMIN only
                                           └─ /  static dashboard (DASHBOARD_DIR)
                                           psycopg3 -> PostgreSQL 16 + PostGIS 3.4
```

## Statutory functions → code
| Function (Spice Industry Act) | Server | Dashboard | App |
|---|---|---|---|
| 1 Licensing and registration | `register.py`, `licensing.py` (`licence_types`, `permission()`) | Licences, Settings | `LicenceCheckScreen`, `TradePermission`, purchase warning |
| 2 Inspection and quality | `licensing.py` (site audits), `reference.py` (grade rules), `cases.py` | Enforcement, Settings | `SiteAuditForm`, `CaseForm`, `InspectionForm`, `SpiceGrading`, `AuditRules` |
| 3 Export levy | `levy.py` (rate lookup, assessment), `finance.py` (rates), `returns.py` | Levy & fund, Export returns | `LevyCalculator` (estimate on inspections) |
| 4 Stabilization Fund | `finance.py` (accounts, prices, ledger, bounties), `levy.py` | Levy & fund | `BountyEligibility` (farmer page) |
| 5 Export clearance | `clearances.py` (status, payments, issue, Customs verify) | Export clearance | — |

Configurable data (commodities, grade rules, licence types, levy rates and price bands) lives in
database tables edited on the dashboard. It reaches phones as one `reference` block, with its own
etag, in every pull (`reference.SNAPSHOT_SECTIONS`). The phone stores the block as JSON in
`reference_data`, parses it leniently (`ReferenceJson`), and falls back to built-in defaults
until its first sync.

## App (`app/src/main/java/pg/spiceboard/field/`)
- `domain/`: pure Kotlin with no Android imports. Contents:
  - Enums, Places, Validation, Money, Geo, LotCodes, PinHasher
  - Commodities (`CommodityCatalog`), VanillaGrading, SpiceGrading, ReferenceData
  - LicenceCheck, TradePermission, AuditRules, LevyCalculator, BountyEligibility
- `data/model`: RecordMeta and the entities:
  - User, Farmer, Plot, Visit, Harvest, Purchase, InspectionLot
  - ComplianceCase, SiteAudit, RegisterLicence, ReferenceRow, UploadedPhoto
- `data/dao`: one DAO per table.
- `data/db`: AppDatabase (version `MigrationSql.LATEST` = 3), MigrationSql (raw SQL for each
  step, replayed by a JVM test), Converters, DatabaseKeyProvider.
- `data/repo`: AuthRepository, RecordStamper, FieldRepositories, ReferenceRepository,
  EnforcementRepository.
- `device/`: LocationService, PhotoStore, DeviceIdentity.
- `sync/`: SyncRepository (push, then pull, with `PullMerge`), HttpRemoteApi, SyncJson,
  ReferenceJson, ServerConfig, SyncWorker.
- `ui/`:
  - Screens: auth, home, farmer, plot, visit, harvest, purchase, inspection, records, sync
  - `enforcement` (licence check, site audit, incident report)
  - `finance` (levy estimate and bounty cards)
  - components, theme
- Wiring: `AppContainer` (manual DI), `SpiceFieldApp`, `MainActivity`.

## Stack (from `gradle/libs.versions.toml`, `app/build.gradle.kts`)
AGP 8.7.3, Gradle 8.11.1, Kotlin 2.1.0, KSP 2.1.0-1.0.29, Compose BOM 2024.12.01,
Room 2.6.1, SQLCipher 4.6.1, WorkManager 2.10.0, Navigation 2.8.5, play-services-location
21.3.0. Test only: JUnit 4, sqlite-jdbc 3.47.1.0 (migration test). compileSdk/targetSdk 35,
minSdk 26, JVM target 17. Version 0.3.0-statutory (code 3).

## Server (`backend/app/`)
- `main.py`: the app, `/healthz`, sync push and ping.
- `auth.py`: logins, roles, device enrolment.
- `sync.py`: conflict rules. `pull.py`: the phone's download.
- `reference.py`: commodities, grade rules, snapshot.
- `register.py`: businesses and licences. `licensing.py`: licence types, the activity check and
  site audits.
- `returns.py`: export returns. `cases.py`: compliance cases. `photos.py`: photo uploads.
- `levy.py`: rate lookup and the levy, stabilization and bounty rules, shared by returns,
  clearances and the fund.
- `finance.py`: levy rates, fund accounts, prices, ledger and bounties. `clearances.py`: export
  clearance and the Customs check.
- `dashboard_api.py`, `admin.py`, `schemas.py`.
- `db.py`: migration runner. Also `cli.py`, `demo_seed.py`, `ratelimit.py`, `security.py`, `config.py`.

Pinned: fastapi 0.165.2, uvicorn 0.55.0, psycopg 3.3.9, pydantic 2.14.4. Python 3.12 image.

### Roles
| Role | Who | Can |
|---|---|---|
| ADMIN | Board administrator | Everything; reference data; staff; fund adjustments |
| REGISTRY | Register staff | Licences, returns, cases; clearance applications |
| INSPECTOR | Chief Spice Inspector | Read Board data; review audits and cases |
| FINANCE | Board finance | Levy rates, price bands, prices, bounties, levy payments, issuing clearances |
| VIEWER | Read-only Board staff | Read Board data |
| EXPORTER, OPERATOR | Licensed business | Own returns and clearance applications only |
| CUSTOMS | PNG Customs officer | `GET /api/clearances/verify` only |

Phone users (officers, quality inspectors, supervisors) log in offline with a PIN. The server
knows them only as officer records.

## Money and the fund
Amounts are integer toea. Each spice's Stabilization Fund balance is the sum of its own rows in
`fund_transactions`. Levies are credited per spice when a clearance's stabilization levy is
recorded. Bounty payments and adjustments lock the spice's `stabilization_accounts` row and
refuse to go below that account's own balance. Clearance status is worked out each time it is
read from the licence, the assessment and the payments; it is never stored, so a suspended
licence blocks a shipment at once.

## Deploy
`docker-compose.yml` defines three services:
- `db`: postgis/postgis:16-3.4, with no host port.
- `api`: built from `backend/Dockerfile`, includes `dashboard/`, on port `${API_PORT:-8000}`.
- `caddy`: optional, under the `https` profile.

Migrations 001 to 005 run when the API starts.

## Sync flow
Push works as follows:
1. The phone stamps each record with a UUID, user, device, timestamps, `version` and sync status.
2. It uploads batches (at most 200 per table, 2,000 in total) with its device token.
3. The server replies with the accepted and conflict lists.
4. The phone marks conflicts `CONFLICT` and stops resending them until they are edited again.

Pull runs after a successful push. It pages farmers and plots for the phone's areas by
`server_xid` cursor. It also returns the licence register and the reference block when their
etags have changed. A local copy is replaced only if it is missing, or if it is SYNCED and the
incoming version is at least the local one (`PullMerge`).
