# Status (checked against the repo on 2026-12-06)

## Merged
| PR | Branch | Merged | What |
|---|---|---|---|
| #1 | `phase1-field-app` | 2026-12-06 | Offline-first Android app |
| #2 | `phase2-sync-dashboard` | 2026-12-06 | Sync server, dashboard, app upload |

`main` head: `ed7f8ce` (PR #2). There are no other PRs and no Phase 3 branch.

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

## Phase 3: not started
No code, branch or PR exists for it.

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
- What Phase 3 should contain: not defined in the repo.
