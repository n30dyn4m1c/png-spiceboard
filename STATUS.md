# Status (checked against the repo on 2026-12-16)

## Merged
| PR | Branch | Merged | What |
|---|---|---|---|
| #1 | `phase1-field-app` | 2026-12-06 | Offline-first Android app |
| #2 | `phase2-sync-dashboard` | 2026-12-06 | Sync server, dashboard, app upload |
| #4 | `phase3-licensing-returns` | 2026-12-06 | Phase 3 server and dashboard; app side partial |
| #8 | `claude/jolly-thompson-b0yxgu` | 2026-12-16 | Statutory alignment (below) |

PR #3 (handover docs) and #7 (LICENSE) are merged too.

## Statutory alignment (merged in #8)
Aligns the system with the Board's functions under the Spice Industry Act 1989 (as amended).
It was built in three commits, each tested on its own. CI passed on the merge commit, and the
debug APK is in the `spiceboard-field-debug-apk` artifact of the "Android build" workflow run on `main`:

1. **Commodities.** Migration 003 and Room v2. The 11 regulated categories are configurable:
   - Pod & Seed: vanilla, cardamom, nutmeg/mace, annatto
   - Root & Bark: ginger, turmeric, cinnamon
   - Fruit, Bud & Leaf: black pepper, cloves, mint, chillies

   Other changes in this commit:
   - Generic grading (moisture, foreign matter, defects) for non-vanilla spices.
   - Reference data sent to phones in every pull.
   - Pull sync on the phone.
2. **Licensing and audits.** Migration 004 and Room v3.
   - Configurable licence types (what each allows, its term and fee).
   - Active-status check for buying and selling, processing and exporting.
   - Spice Inspector site audits at the five stages. A non-compliant audit opens a compliance case.
   - Licence check, site audit and incident report screens on the phone.
   - INSPECTOR and OPERATOR roles.
3. **Levy, fund and clearance.** Migration 005.
   - Export levy and stabilization levy rates by spice and grade.
   - Spice Stabilization Fund, with one ring-fenced account per spice. Includes price bands,
     reference prices, a ledger, and grower bounties (assess, approve, pay).
   - Export clearance, which checks the licence and both levies. An unpaid stabilization levy
     means a prohibited export.
   - Customs verification.
   - FINANCE and CUSTOMS roles.
   - The phone estimates levies on inspections and shows bounty eligibility to farmers.

The `LEVY_ENABLED` / `LEVY_RATE_TOEA_PER_KG` environment variables are gone. The levy now appears
once the Board enters a rate.

### Tests (all run locally on 2026-12-16)
| Check | Result |
|---|---|
| `./gradlew testDebugUnitTest` | 84 tests, 0 failures. New suites: `LevyCalculatorTest`, `BountyEligibilityTest`, `CommodityCatalogTest`, `SpiceGradingTest`, `LicenceValidationTest`, `AuditRulesTest`, `ReferenceJsonTest`, `PullTest`, `MigrationSqlTest` |
| `MigrationSqlTest` | Replays every Room schema bump (1→2→3) against the exported schemas in `app/schemas/`, with data in every table |
| `./gradlew assembleDebug` | OK |
| Backend `pytest` | 58 passed. New files: `test_reference.py`, `test_licensing.py`, `test_finance.py` (levy rates, fund segregation, bounties) and `test_clearances.py` (clearance status, Customs) |
| `node --check dashboard/*.js` | OK |
| Browser smoke test (Playwright, demo data) | All tabs load as admin, with no JS errors. A Customs login sees only Export clearance, and `DEMO-INV-2` shows as a prohibited export |

### Statutory coverage
| # | Function (Act) | Coverage | Where |
|---|---|---|---|
| 1 | Licensing and registration of buyers, processors and exporters; active-status checks | Done | Register and licences (Licences tab). Configurable `licence_types` (Settings). `GET /api/register/check`. Offline licence check on the phone. The purchase form warns about an unlicensed buyer. Unlicensed-purchase report |
| 2 | Inspection and quality at production/drying, handling/grading, packing, storage and transport; grading for every spice | Done | Site audits with a checklist per stage (phone, Enforcement tab). Generic grade rules per spice (Settings). Vanilla grading kept. Business compliance view |
| 3 | Export levy, configurable by spice type and grade | Done | `levy_rates` (Levy & fund tab). Per kg or % of FOB, with dates. A grade's own rate wins over the all-grades rate. Levy figures on export returns. Estimate on the phone |
| 4 | Spice Stabilization Fund: ring-fenced per spice, levies in favourable markets, bounties when prices drop | Done | `stabilization_accounts`, `fund_transactions`, `market_prices`, `grower_bounties`. Payments lock the account and check its own balance. Bounty card on the farmer page |
| 5 | Export clearance: levies verified; an unpaid stabilization levy means a prohibited export under the Customs Act 1951 | Done | `export_clearances` (Export clearance tab). The status is worked out each time it is read. Customs check by clearance or invoice number |

All five functions can be reached end to end (see the checklist below). The roles are Growers
(farmer records and bounties), Buyers/Processors (OPERATOR), Exporters (EXPORTER),
Spice Inspectors (phone + INSPECTOR), PNGSIB Admin/Finance (ADMIN, FINANCE) and Customs (CUSTOMS).
The items below are still partial, so coverage is estimated at about 90%, not 100%:
- Payment processing and Customs integration are out of scope. Payments are recorded by receipt
  number, and Customs uses a login.
- Grade thresholds, levy rates, fees and price bands are placeholders until the Board sets them.
- Phones cannot yet upload photos (the server side is ready).

### Manual verification checklist (run on demo data)
Start the stack and load the demo data:
`docker compose up -d && docker compose exec api python -m app.demo_seed`
Then sign in as the admin.

1. **Licensing**
   - Open Licences, then *Demo Sepik Exporters Ltd*. The compliance row shows Buy and sell /
     Export as *Licensed* and Process as *Not licensed*.
   - In Settings > Licence types, add a type. It appears in the licence form.
   - On the phone, after a sync: *Check a licence*, then type `DEMO-003`. It shows *Licence expired*.
   - In a purchase, a buyer licence of `DEMO-003` shows the same warning.
2. **Inspection**
   - On the phone, run a *Site audit* at Storage and tick *No pests or mould*. The suggested result
     is *Non-compliant*. Save it.
   - After a sync, it is listed on the Enforcement tab under *Site audits*, with a new case under
     *Compliance cases*.
   - Run an inspection for Cloves. You see the moisture, foreign matter and defects fields, and the
     suggested grade follows Settings > Grade limits.
3. **Export levy**
   - Levy & fund > Levy rates lists the demo rates.
   - An export return shows *Export levy on these shipments*.
   - Add a grade A rate. It wins for grade A lines.
   - A phone inspection of vanilla with a weight shows *Estimated levies*.
4. **Stabilization Fund**
   - The Vanilla account is *Favourable* (price K40, trigger K30).
   - Set a price below K15 for a month. *Assess a bounty* for that month then works. In any month
     with a price at or above the floor, it is refused.
   - A second FINANCE user approves the bounty. *Pay* is refused while the vanilla balance is too
     low, even when another account holds money. Use *Adjust* to top up, then pay. The Ledger shows
     both entries.
   - The farmer page on the phone shows the bounty card.
5. **Export clearance**
   - Export clearance > `DEMO-INV-2` shows *Prohibited export*.
   - Record the stabilization levy. The status becomes *Export levy unpaid*.
   - Record the export levy. The status becomes *Ready to issue*. Issue it to get `EC-YYYY-000001`.
   - Suspend DEMO-EX1 before issuing and the status becomes *Blocked*.
   - Add a CUSTOMS account under Staff and sign in with it. Only *Export clearance* is visible, and
     checking the number shows *cleared to export*.

## Assumption checks (discrepancies found before the work)
- `AppDatabase` was still at version 1, and the Phase 3 entities were not registered. The phone
  had no pull and no migration test. Fixed in slice 1 (v2) and slice 2 (v3).
- Server commodities were a hard-coded `Literal` of 9 codes. Annatto, cloves and mint were
  missing. Now a table.
- Licence types were a fixed check constraint (BUYER/PROCESSOR/EXPORTER). Now a table.
- The levy was one environment-variable rate for a list of commodities, with no grade and no fund.
  Replaced by `levy_rates`.
- `CaseDao.upsert(case: …)` would not compile in Room's generated Java (`case` is a keyword).
  This bug was hidden until the DAO was registered. Renamed.
- There was no stabilization fund, export clearance or Customs role anywhere.

## New assumptions (for the Board to confirm)
1. The stabilization levy is collected when the latest monthly reference price is at or above the
   spice's levy trigger. With no trigger set, it is collected whenever a stabilization rate exists.
2. Bounty = share% of (floor − reference price) per kg, rounded down to the toea and capped. A
   second finance officer approves it, and it is paid from the spice's own account only.
3. Each levy on a clearance is paid in full, once. Partial payments and refunds are not modelled,
   so a paid application cannot be cancelled.
4. A regulated spice with no export levy rate blocks clearance. The Board must set a rate, even 0.
5. Export licences permit buying and selling too. Processor licences permit buying and selling.
   This is configurable per licence type.
6. A non-compliant site audit opens a compliance case automatically. Minor issues do not.
7. Customs checks clearances through a read-only login. There is no system integration.
8. Grade thresholds, levy rates, fees and price bands are placeholders. The demo data uses
   invented figures marked `DEMO DATA`.
9. A licence must be in force both today and on the planned ship date.

## Not built
- Photo upload from the phone. The server's chunked upload is ready; the app still needs a queue.
- QR image rendering and label printing.
- Offline map tiles and map-based plot editing.
- Edit and delete for visits, purchases and inspections. Farmers are editable.
- Supervisor PIN reset, officer deactivation, and screens limited by role.
- Orphan photo clean-up, and authoritative LLG/ward lists.
- Instrumented UI tests. Room migrations are covered by JVM tests.

## Known loose ends
- The app has only been compiled locally and in CI. It has never run on a physical device.
- The dashboard tab bar wraps on narrow screens now that there are 10 tabs.

## Open questions
- The Board's grading standards (vanilla thresholds in `VanillaGrading.kt`, generic limits in `grade_rules`).
- Levy rates, stabilization price bands, bounty share and cap, and licence fees and terms.
- Server hosting, data ownership, who may see farmer data, and the backup policy.
- Native-speaker review of Tok Pisin strings, including the new enforcement and levy screens.
- Authoritative LLG/ward lists, and any existing farmer ID scheme.
- Consent wording approval; own or shared phones; pilot phone models; label printer.
