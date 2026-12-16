# Reference

## API (`backend/app/`; live docs at `/api/docs`)
| Method and path | Auth | Source |
|---|---|---|
| GET `/healthz` | none | main.py |
| POST `/api/v1/devices/enroll` | enrolment code | auth.py |
| POST `/api/v1/sync/push`; GET `/api/v1/sync/pull` (`cursor`, `register_etag`, `reference_etag`) | device token | main.py, sync.py, pull.py |
| GET `/api/v1/ping`; photo upload under `/api/v1/photos` | device token | main.py, photos.py |
| POST `/api/auth/login`, `/api/auth/logout`; GET `/api/auth/me`, `/api/auth/features` | any login | auth.py |
| GET `/api/dashboard/*`, `/api/export/{name}.csv` | Board staff | dashboard_api.py |
| GET `/api/reference`; PUT `/api/reference/commodities/{code}`, `/grade-rules/{code}`, `/licence-types/{code}` | any login; PUT admin | reference.py, licensing.py |
| `/api/register/businesses`, `/api/register/licences` (+ approve, renew, status) | staff; writes REGISTRY | register.py |
| GET `/api/register/check?activity=TRADE\|PROCESS\|EXPORT&licence_no=\|business_id=&commodity=&on=` | any login (a business sees only its own) | licensing.py |
| `/api/returns/*` | Board or own business | returns.py |
| GET `/api/cases`, PUT `/api/cases/{id}/review`; GET `/api/cases/audits` | Board; review REGISTRY/INSPECTOR | cases.py, licensing.py |
| GET/POST/PUT `/api/finance/levy-rates` | Board; writes FINANCE | finance.py |
| GET `/api/finance/fund`, PUT `/api/finance/fund/{commodity}`, GET `.../transactions`, POST `.../adjustments` | Board; writes FINANCE; adjustments ADMIN | finance.py |
| PUT `/api/finance/prices/{commodity}/{YYYY-MM}`, GET `/api/finance/prices` | FINANCE / Board | finance.py |
| POST/GET `/api/finance/bounties`; POST `/api/finance/bounties/{id}/approve\|reject\|pay` | FINANCE | finance.py |
| POST/GET `/api/clearances`, GET `/api/clearances/{id}`, POST `.../reassess`, `.../cancel` | Board or own business | clearances.py |
| POST `/api/clearances/{id}/payments`, `.../issue` | FINANCE | clearances.py |
| GET `/api/clearances/verify?clearance_no=\|invoice_no=` | CUSTOMS or Board | clearances.py |
| `/api/admin/*` (enrolment codes, devices, conflicts, staff) | admin (staff list: Board) | admin.py |

Dashboard filters: `province`, `commodity`, `days`.

## Database (`backend/app/migrations/`)
- **001_init**:
  - `staff_users`, `staff_sessions`, `devices`, `enrollment_codes`, `officers`.
  - The field tables `farmers`, `plots`, `visits`, `harvests`, `purchases`, `inspection_lots`.
    Each has `created_by, device_id, created_at, updated_at, updated_by, version, deleted,
    received_at, received_from`.
  - `sync_conflicts`.
- **002_phase3**:
  - Photos: `photos`.
  - Register: `businesses`, `licences`.
  - Returns: `export_returns`, `export_consignments`, `return_documents`.
  - Cases: `compliance_cases` (field table), `case_reviews`.
  - Pull: device areas, plus `server_xid` on the field tables.
- **003_commodities**:
  - `commodities` (code, category POD_SEED / ROOT_BARK / FRUIT_BUD_LEAF / OTHER, regulated,
    active, grading VANILLA / GENERIC).
  - `grade_rules`.
  - `inspection_lots.foreign_matter_pct` and `defects_pct`.
- **004_licensing_audits**:
  - `licence_types` (permits ⊆ TRADE / PROCESS / EXPORT, term_months, fee_toea), with an FK
    from `licences.licence_type`.
  - `site_audits` (field table).
  - Roles INSPECTOR and OPERATOR.
- **005_levy_fund_clearance**:
  - `levy_rates`: kind EXPORT / STABILIZATION; commodity; grade (NULL means all); basis PER_KG
    (toea) or PCT_FOB; effective_from/to.
  - Fund: `stabilization_accounts` (one per regulated spice), `market_prices`,
    `fund_transactions` (signed toea), `grower_bounties`.
  - Clearance: `export_clearances`, `export_clearance_lines`, `levy_payments` (unique per
    clearance and kind).
  - Roles FINANCE and CUSTOMS.
- `schema_migrations` is created by `db.py`. There are no foreign keys between field tables.

## Phone database (Room, `app/schemas/…/{1,2,3}.json`)
- v1 is the Phase 1 tables.
- v2 adds `compliance_cases`, `register_licences`, `uploaded_photos` and `reference_data`, plus
  the inspection columns `foreign_matter_pct` and `defects_pct`.
- v3 adds `site_audits`.

The SQL is in `data/db/MigrationSql.kt`. `MigrationSqlTest` checks each step against the
exported schemas.

## Clearance status (worked out each time it is read, in `clearances.evaluate`)
CANCELLED → CLEARED (number issued) → BLOCKED (no export licence covering a regulated spice today
or on the ship date; no rate; FOB missing) → PROHIBITED (stabilization levy unpaid) →
AWAITING_PAYMENT (export levy unpaid) → READY.

## Environment variables (names only)
- `.env` / compose: `POSTGRES_PASSWORD` (secret), `ADMIN_EMAIL`, `ADMIN_PASSWORD` (secret),
  `DOMAIN`, `COOKIE_SECURE`, `FORWARDED_ALLOW_IPS`, `API_PORT`, `PUBLIC_REGISTER`, `RETURN_DUE_DAY`.
- `config.py` also reads: `DATABASE_URL`, `SESSION_HOURS` (12), `DASHBOARD_DIR`,
  `ENROLLMENT_CODE_DAYS` (7), `DATA_DIR`, `RETURN_TOLERANCE_PCT` (5).
- Removed in migration 005: `LEVY_ENABLED`, `LEVY_RATE_TOEA_PER_KG`, `LEVY_COMMODITIES`. If they
  are still set, the API logs a warning that they are ignored. Rates are entered on the dashboard.
- Tests: `TEST_DATABASE_URL`.

## Operations (backend/README.md)
- Backup: `docker compose exec -T db pg_dump -U spiceboard -Fc spiceboard > spiceboard-$(date +%F).dump`
- Restore: `docker compose exec -T db pg_restore -U spiceboard -d spiceboard --clean < file.dump`
- Update: `git pull && docker compose up -d --build`
- Logs: `docker compose logs -f api`

## App validation limits (`domain/Validation.kt`)
- Moisture 5 to 60 %.
- Price K0.50 to K2,000/kg.
- Quantity 0.01 to 20,000 kg.
- Bean length 5 to 35 cm.
- Foreign matter and defects 0 to 100 %.
- Plot area 0.001 to 200 ha.
- PNG phone format.
- No future dates.
- A boundary needs 3 or more corners.
