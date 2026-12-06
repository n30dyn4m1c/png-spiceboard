# Status (checked against the repo on 2026-12-06)

## Merged
| PR | Branch | Merged | What |
|---|---|---|---|
| #1 | `phase1-field-app` | 2026-12-06 | Offline-first Android app |
| #2 | `phase2-sync-dashboard` | 2026-12-06 | Sync server, dashboard, app upload |

PR #3 (handover docs) is merged too. Phase 3 is open as PR #4 (see below).

## CI on main
Both workflows green on the PR #2 merge commit: **Android build** (unit tests + debug APK
artifact) and **Backend and dashboard** (pytest against PostGIS 16-3.4, `node --check`,
Docker Compose smoke test).

Test counts: 39 Kotlin unit tests (`app/src/test`), 23 backend tests
(`test_sync.py` 13, `test_dashboard.py` 10).

## Phase 1 (app): done
Farmers with consent, plots (GPS pin, walked boundary), visits and group trainings, harvests,
purchases, vanilla inspections with lot codes. SQLCipher DB, English and Tok Pisin (draft).

## Phase 2 (server): done
Enrolment, `POST /api/v1/sync/push`, conflict review, staff accounts, dashboard (summary,
prices, grades, districts, map, recent purchases), CSV exports, Compose deploy.

## Phase 3: work in progress, PR #4 (not merged)
A separate Claude session (2026-12-06, 04:02 to 04:24 UTC) worked on Phase 3: close the Phase 2 gaps,
then plan modules 6 (licensing), 7 (export returns) and 8 (enforcement). By its last progress report it had
written:
- Server: resumable chunked photo upload; pull of farmers, plots and the licence register to phones by area
- Server: buyer/exporter register, licences, expiry alerts, unlicensed-buyer check
- Server: monthly export returns, exporter logins, reconciliation; levy behind a flag, off
- Server: compliance cases from the field and case review; 42 server tests passing locally
- Dashboard pages for licences, returns and enforcement
- App side unfinished: entities, DAOs and `LicenceCheck` are in; AppDatabase v2 migration, sync
  (pull, cases, photo upload), incident and licence-check screens, and strings are not

It is pushed as branch `phase3-licensing-returns`, open PR #4, marked WIP. Read that PR's description
for what is unfinished before continuing it.

## Not built (from README section 7 and backend/README section 7)
- Photo upload (records carry file names; files stay on the phone)
- Pull to phones (upload-only)
- QR image rendering and label printing
- Licensing, levy and export-return modules
- Offline map tiles, map-based plot editing
- Edit/delete for visits, purchases, inspections (farmers are editable)
- Supervisor PIN reset, officer deactivation, role-limited screens
- Orphan photo clean-up; authoritative LLG/ward lists
- Instrumented UI tests and Room migration tests

## Known loose ends
- `NoServerApi` still defined in `sync/SyncRepository.kt` but not referenced anywhere else
  (`AppContainer` uses the HTTP client). Safe to remove later.
- `app/schemas/` holds only `.gitkeep`; Room schema JSON is uploaded as a CI artifact, not committed.
- App never run on a physical device.

## Open questions
- Board's official vanilla grading standard (thresholds in `VanillaGrading.kt` are placeholders).
- Server hosting, data ownership, who may see farmer data, backup policy.
- Native-speaker review of Tok Pisin strings.
- Authoritative LLG/ward lists and any existing farmer ID scheme.
- Consent wording approval; own vs shared phones; pilot phone models; label printer.
- Phase 3 (PR #4): finish the app side, get CI green, then review and merge.
