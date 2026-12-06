# CLAUDE.md

PNG Spice Industry Board field data system: an offline-first Android app for extension
officers and inspectors (East and West Sepik vanilla pilot), a sync server, and a web dashboard.

Read next: `STATUS.md` (what is done), `ARCHITECTURE.md`, `REFERENCE.md` (API, schema),
`docs/DECISIONS.md`, `docs/PLAN.md` (original plan: modules, phases, gates),
`docs/PHASE1_BRIEF.md` (original requests). Longer docs: `README.md` (app) and `backend/README.md` (server).

## Layout
- `app/` Android app, Kotlin + Compose, package `pg.spiceboard.field`, minSdk 26
- `backend/` FastAPI + psycopg3 sync API and dashboard API; SQL migrations in `backend/app/migrations/`
- `dashboard/` plain JS/HTML/CSS, Leaflet vendored in `dashboard/vendor/`; served by the API at `/`
- `docker-compose.yml` PostGIS `db` + `api`; optional `caddy` under `--profile https` (`deploy/Caddyfile`)
- `.github/workflows/android.yml`, `.github/workflows/backend.yml`
- `docs/TOK_PISIN_REVIEW.md` translator review sheet; `docs/screenshots/` dashboard images

## Commands
Android (needs JDK 17 and Android SDK 35):
- `./gradlew testDebugUnitTest`
- `./gradlew assembleDebug`

Backend tests (need a PostGIS database the tests may wipe):
```
cd backend && pip install -r requirements-dev.txt
TEST_DATABASE_URL=postgresql://postgres@localhost:5432/spice_test python -m pytest -q
```
Dashboard syntax check: `node --check dashboard/app.js`

Run the stack: `cp .env.example .env` (edit values), then `docker compose up -d`.
Admin CLI inside the container: `docker compose exec api python -m app.cli {migrate|create-staff|reset-password}`.
Demo data (test DB only): `docker compose exec api python -m app.demo_seed` (`--remove` to undo).

## Rules
- Never edit a migration that may have run on a server; add `00N_*.sql` instead.
- Field tables in Postgres mirror the phone's Room tables one-to-one. Change both sides together,
  and update `SyncJson.kt` plus `backend/app/schemas.py`.
- Every phone edit bumps `version`; deletes are soft (`deleted = true`). Keep that contract.
- `domain/` stays free of Android imports (pure JVM unit tests).
- Every user-facing string goes in both `values/strings.xml` and `values-b+tpi/strings.xml`.
- Officer PINs and PIN hashes never leave the phone.
- Never commit `.env`. Secret settings by name only: `POSTGRES_PASSWORD`, `ADMIN_PASSWORD`.

## Environment notes (cloud sessions)
- Cloud sessions could not reach Google's Maven / Android SDK, so the app has only been
  compiled in GitHub Actions. Use CI to compile.
- Bump Kotlin and KSP together (`gradle/libs.versions.toml`).

## Work in progress
Phase 3 (licensing, export returns, compliance, photo upload, pull sync) is open as PR #4,
branch `phase3-licensing-returns`, not merged. Backend and dashboard done; Android part unfinished
(DB v2 migration, sync, screens, strings). See `STATUS.md` and the PR description.

## Not yet decided by the Board
Vanilla grade thresholds (`domain/VanillaGrading.kt` holds placeholders), server hosting and
data ownership, Tok Pisin review. See `STATUS.md`.
