# Spice Board server

One small service that does two jobs:

1. **Sync API** for the field app. Phones upload farmers, plots, visits, harvests, purchases,
   inspections, compliance cases and site audits into a central **PostgreSQL + PostGIS**
   database. They download farmers for their areas, the licence register and the Board's
   reference data.
2. **Management dashboard** for Board staff (`/dashboard` folder, served by the same container).
   It also serves the logins of licensed businesses and PNG Customs. It covers:
   - Field figures and the map.
   - The licence register.
   - Export returns.
   - Enforcement (cases and site audits).
   - Levy rates and the Spice Stabilization Fund.
   - Export clearance.
   - Settings (commodities, grade limits, licence types).
   - Phones and staff.

These carry out the Board's functions under the Spice Industry Act 1989 (as amended):
- licensing
- inspection and quality
- the export levy
- the Stabilization Fund
- export clearance

See `ARCHITECTURE.md` for how each function maps to the code.

Stack: Python 3.12, FastAPI, psycopg 3, plain SQL migrations, PostGIS 3.4 on Postgres 16. The
dashboard is plain HTML, CSS and JavaScript with Leaflet bundled in `dashboard/vendor`, so there is
no front-end build step and nothing to fetch from a CDN. Map tiles come from OpenStreetMap and need
internet; everything else works on a closed office network.

---

## 1. Run it

Needs Docker with the Compose plugin on any Linux machine (an office server, a government data
centre VM or a cloud VM; nothing here is tied to a provider).

```bash
cp .env.example .env      # set POSTGRES_PASSWORD, ADMIN_EMAIL, ADMIN_PASSWORD
docker compose up -d      # database + API/dashboard on http://<machine>:8000
```

For a server the phones reach over the internet, use HTTPS (release builds of the app refuse plain
http). Point a DNS name at the machine, set `DOMAIN`, `FORWARDED_ALLOW_IPS=*` and
`API_PORT=127.0.0.1:8000` in `.env`, then:

```bash
docker compose --profile https up -d   # adds Caddy, which gets a Let's Encrypt certificate
```

If the Board already has a reverse proxy, skip the profile and point that proxy at port 8000.

**First sign-in.** On first start the server creates one admin from `ADMIN_EMAIL` and
`ADMIN_PASSWORD` (only if there are no accounts yet). Sign in, add real accounts under **Staff**,
then remove those two lines from `.env`.

**Demo data.** To show the dashboard before real data exists, on a *test* database only:
`docker compose exec api python -m app.demo_seed` (refuses if any farmers exist; every record is
marked "(demo)"). `python -m app.demo_seed --remove` deletes it again.

### Day-to-day operations

| Task | Command |
|---|---|
| Back up the database | `docker compose exec -T db pg_dump -U spiceboard -Fc spiceboard > spiceboard-$(date +%F).dump` |
| Restore a backup | `docker compose exec -T db pg_restore -U spiceboard -d spiceboard --clean < file.dump` |
| Update to a new version | `git pull && docker compose up -d --build` (migrations run on start) |
| Add a staff account from the shell | `docker compose exec api python -m app.cli create-staff --email x@y --name "Name" --role VIEWER` |
| Reset a password | `docker compose exec api python -m app.cli reset-password --email x@y` |
| Logs | `docker compose logs -f api` |

Run the backup daily (cron) and copy the file off the machine. The phones are not a backup of each
other: each holds only its own records.

---

## 2. How phones connect

1. An admin opens **Phones & sync** in the dashboard and makes a **connection code** (8 characters,
   single use, valid 7 days). Only its hash is stored.
2. On the phone: menu, **Server connection**, enter the server address and the code.
3. The server returns a long random **device token**. The phone keeps it encrypted with an Android
   Keystore key and sends it with every upload. The server stores only its hash.
4. A lost phone is cut off with **Revoke** in the dashboard. Its records already uploaded stay.

Officers keep their offline PIN login on the phone. The server does not see PINs; each upload
includes the officers' names and roles so the dashboard can say who collected what.

## 3. Sync rules

`POST /api/v1/sync/push` takes up to 200 records per table (2,000 in total) in the phone's own
format: Room column names, epoch milliseconds, enums by name. The answer lists which
`(table, id, version)` were **accepted** and which were **conflicts**.

Every local edit on the phone raises the record's `version`. Per record the server then does:

| Situation | Result |
|---|---|
| New record | Stored |
| Higher version than the server's | Server copy replaced |
| Same version, same edit (a retry after a dropped connection) | Accepted again, nothing changes |
| Same version, different edit | Conflict `COMPETING_EDIT`, server copy kept |
| Lower version | Conflict `STALE_VERSION`, server copy kept |
| Fails validation (e.g. no consent, unknown grade, duplicate lot code) | Conflict `INVALID` |

A bad record never blocks the rest of the batch: each record has its own savepoint, and the phone is
told "accepted" only for rows that were committed. Conflicts are kept with the full incoming record
in `sync_conflicts` and listed in the dashboard. The phone marks them `CONFLICT` (the home screen
shows how many) and stops resending them. If the officer edits the record again, its version rises
and the next upload is judged afresh.

Deletes are soft (`deleted = true`) and travel as a new version. Dashboard figures leave them out.

## 4. Security notes

* Staff passwords: scrypt (standard library), at least 10 characters. Sessions: random token in an
  HttpOnly, SameSite=Strict, Secure cookie, 12 hours. Login and enrolment are rate-limited per IP.
* Device tokens and enrolment codes are stored as SHA-256 hashes.
* Roles (see `ARCHITECTURE.md`):
  * Board staff: **Admin**, **Registry**, **Inspector**, **Finance** and **Viewer**.
  * Licensed business logins: **Exporter** and **Operator**. These see only their own returns
    and clearances.
  * **Customs**: can only verify export clearances.
* Money moves only through recorded receipts; nothing here takes payments. Each spice's
  Stabilization Fund account can only pay out of its own balance. Bounties need a second finance
  officer to approve them.
* CSV downloads neutralise cells starting with `=`, `+`, `-` or `@` so text typed in the field
  cannot run as a spreadsheet formula.
* The database has no published port; only the API container reaches it.
* Farmer data is personal data. Who may see it, and where the server lives, is still a decision for
  the Board (see the open questions in the main README).

## 5. API overview

Interactive docs at `/api/docs` on a running server.

| Path | Who | What |
|---|---|---|
| `POST /api/v1/devices/enroll` | phone + code | returns the device token |
| `POST /api/v1/sync/push`, `GET /api/v1/ping` | phone token | upload, connection check |
| `POST /api/auth/login`, `/logout`, `GET /api/auth/me` | staff | sign in and out |
| `GET /api/dashboard/{summary,prices,grades,districts,map,recent-purchases,filters}` | staff | figures; filters `province`, `commodity`, `days` |
| `GET /api/export/{farmers,plots,visits,harvests,purchases,inspections}.csv` | staff | downloads |
| `/api/admin/{enrollment-codes,devices,conflicts,staff}` | admin (lists: staff) | phones, conflicts, accounts |
| `GET /api/v1/sync/pull` | phone token | farmers/plots for the phone's areas, licence register, reference data |
| `/api/reference/*`, `/api/register/*`, `/api/register/check` | logins | commodities, grade limits, licence types; register; activity check |
| `/api/returns/*`, `/api/cases/*` (incl. `/api/cases/audits`) | Board or own business | export returns, compliance cases, site audits |
| `/api/finance/*` | Board; writes Finance | levy rates, fund accounts, prices, ledger, bounties |
| `/api/clearances/*`, `GET /api/clearances/verify` | Board, own business; verify: Customs | export clearance |

The full table is in `REFERENCE.md`.

## 6. Develop and test

```bash
cd backend
python -m venv .venv && . .venv/bin/activate
pip install -r requirements-dev.txt
# Tests need a PostGIS database they may wipe:
TEST_DATABASE_URL=postgresql://postgres@localhost:5432/spice_test pytest
# Run locally against your own database:
DATABASE_URL=postgresql://... ADMIN_EMAIL=a@b.c ADMIN_PASSWORD=long-password COOKIE_SECURE=false \
  uvicorn app.asgi:app --reload
```

Migrations are plain SQL files in `app/migrations`, applied in name order and recorded in
`schema_migrations`. Never edit one that has run on a real server; add the next number instead.

## 7. Not built yet

* **Photo upload from the phone.** The server's chunked upload (`/api/v1/photos`) is ready. The
  phone still needs an upload queue.
* **Payment processing and Customs system integration.** Finance records receipts by hand, and
  Customs uses a read-only login.
* **Reports beyond the dashboard.**
