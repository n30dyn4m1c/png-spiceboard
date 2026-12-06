# Reference

## API (`backend/app/`; live docs at `/api/docs`)
| Method and path | Auth | Source |
|---|---|---|
| GET `/healthz` | none | main.py |
| POST `/api/v1/devices/enroll` | enrolment code | auth.py |
| POST `/api/v1/sync/push` | device token | main.py, sync.py |
| GET `/api/v1/ping` | device token | main.py |
| POST `/api/auth/login`, POST `/api/auth/logout`, GET `/api/auth/me` | staff | auth.py |
| GET `/api/dashboard/{filters,summary,prices,grades,districts,map,recent-purchases}` | staff | dashboard_api.py |
| GET `/api/export/{name}.csv` (farmers, plots, visits, harvests, purchases, inspections) | staff | dashboard_api.py |
| POST `/api/admin/enrollment-codes` | admin | admin.py |
| GET `/api/admin/devices`, POST `/api/admin/devices/{id}/revoke` | admin | admin.py |
| GET `/api/admin/conflicts`, POST `/api/admin/conflicts/{id}/resolve` | admin | admin.py |
| GET `/api/admin/staff` | staff | admin.py |
| POST `/api/admin/staff`, POST `/api/admin/staff/{id}/deactivate` | admin | admin.py |

Dashboard filters: `province`, `commodity`, `days`.

## Database (`backend/app/migrations/001_init.sql`, the only migration)
- `staff_users` (role ADMIN|VIEWER), `staff_sessions` (token_hash)
- `devices` (id = phone install ID, token_hash, revoked_at), `enrollment_codes` (code_hash, expires_at, used_at)
- `officers` (from phones; no PINs)
- Field tables, each with `created_by, device_id, created_at, updated_at, updated_by, version,
  deleted, received_at, received_from`: `farmers`, `plots` (boundary jsonb + `boundary_geom`
  Polygon), `visits`, `harvests`, `purchases` (toea bigint), `inspection_lots` (`lot_code` unique)
- Generated `geom` Point(4326) on plots, visits, purchases, inspection_lots
- `sync_conflicts` (kind STALE_VERSION|COMPETING_EDIT|INVALID; resolution KEPT_SERVER|APPLIED_INCOMING)
- `schema_migrations` created by `db.py`
- No foreign keys between field tables.

## Environment variables (names only)
`.env` / compose: `POSTGRES_PASSWORD` (secret), `ADMIN_EMAIL`, `ADMIN_PASSWORD` (secret),
`DOMAIN`, `COOKIE_SECURE`, `FORWARDED_ALLOW_IPS`, `API_PORT`.
`config.py` also reads: `DATABASE_URL`, `SESSION_HOURS` (12), `DASHBOARD_DIR`, `ENROLLMENT_CODE_DAYS` (7).
Tests: `TEST_DATABASE_URL`.

## Operations (backend/README.md)
- Backup: `docker compose exec -T db pg_dump -U spiceboard -Fc spiceboard > spiceboard-$(date +%F).dump`
- Restore: `docker compose exec -T db pg_restore -U spiceboard -d spiceboard --clean < file.dump`
- Update: `git pull && docker compose up -d --build`
- Logs: `docker compose logs -f api`

## App validation limits (`domain/Validation.kt`)
Moisture 5 to 60 %, price K0.50 to K2,000/kg, quantity 0.01 to 20,000 kg, bean length 5 to 35 cm,
plot area 0.001 to 200 ha, PNG phone format, no future dates, boundary needs 3+ corners.
