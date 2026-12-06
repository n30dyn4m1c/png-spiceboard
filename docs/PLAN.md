# PNG Spice Board: Field Data App and Dashboard Plan

Dec 6, 2026

> Snapshot of the planning document (Claude Doc, exported 2026-12-06) from
> https://claude.ai/artifact/2qHeCzCPr9LXCV4VV9zGom. Its two embedded diagrams (system
> architecture and roadmap) are redrawn below as Mermaid and a table. This is the plan as
> written before the build; where the built system differs (for example system camera instead
> of CameraX, upload-only sync with per-record versions), see `docs/DECISIONS.md` and `STATUS.md`.

## Summary

Build one offline-first Android app for extension officers and inspectors, plus a web dashboard for Board management. Together they give the PNG Spice Industry Board (PNGSIB) its first digital register of farmers, buyers and exporters, farm-gate prices and export volumes. The pilot runs in East and West Sepik, which produce about 80% of PNG's vanilla.

- **Why now:** PNG supplies about 10% of world vanilla from about 17,000 smallholders, yet has no quality monitoring system, and a large share leaks across the Indonesian border untaxed (FAO). The Board has said it wants to collect a K15/kg export levy and certify quality through provincial inspectors (The National, Jan 2022). Both need reliable data.
- **What it does:** registers farmers and plots with GPS, records extension visits and training, logs buyer purchases and prices, runs vanilla quality inspections against the A to D grades, and tracks licences and monthly export returns.
- **How it works offline:** every form saves on the phone and syncs when a signal appears. Remote Sepik villages often have no coverage, and only 24% of Papua New Guineans use the internet (DataReportal 2026).
- **Recommended build:** Kotlin Android app with a local SQLite store, a Postgres and PostGIS backend, and a web dashboard. A cheaper first step is a 3-month pilot on ODK or KoboToolbox to validate the forms before custom development.
- **Rough cost:** about USD 180,000 to 260,000 for the first 12 months with a team of 5 to 7, then about USD 50,000 to 80,000 a year to run. This is an estimate, not a quote.

Items marked *(inference)* are my judgment, not taken from a source.

## About the PNG Spice Industry Board

The Board was set up under the [Spice Industry Act 1989](https://faolex.fao.org/es/documents/LEX-FAOC070772/spice-industry-act-1989-png-1989), which provides for control of the manufacture of and trade in spices. Since 2003 it has run as a programme under the Department of Agriculture and Livestock (DAL) after funding shortfalls, and its CEO has called for the Act to be reviewed and the Board turned into a self-funding authority ([The National, Apr 2022](https://www.thenational.com.pg/?p=388340)).

### Functions the app must support

| Board function | What it involves | Source |
| --- | --- | --- |
| Licensing and registers | Issues annual spice export licences (K1,500/yr) and keeps a register of licensed buyers, processors and exporters | [UNCTAD export guide](https://unctad.org/node/43846), [UNCTAD](https://unctad.org/node/43945) |
| Export reporting | Exporters report each month: invoice, phytosanitary certificate no., airway/shipping bill, species, volume, certificate of origin | [UNCTAD export guide](https://unctad.org/node/43846) |
| Statistics | Compiles production, import and export statistics | [UNCTAD](https://unctad.org/node/43945) |
| Quality and certification | Plans to certify exports and post inspectors in producing provinces; vanilla graded A, B, C, D and rejects by length, colour, moisture and vanillin | [The National, Jan 2022](https://www.thenational.com.pg/?p=376153), [UNCTAD](https://unctad.org/node/43945) |
| Levy collection | Plans a K15/kg vanilla export levy, paid before certification, once the Act is amended | [The National, Jan 2022](https://www.thenational.com.pg/?p=376153) |
| Fair farm-gate prices | Wants farmers paid K450 to K500/kg when the world price is about K600/kg | [The National, Jan 2022](https://www.thenational.com.pg/?p=376183) |
| Enforcement | Acts against unlicensed traders and illegal border trade with Indonesia | [RNZ](https://www.rnz.co.nz/international/pacific-news/358148/png-cracks-down-on-illegal-vanilla-trade-to-indonesia) |
| Research, extension, promotion | Runs research programmes and promotes spice exports; extension capacity is weak at provincial level | [UNCTAD](https://unctad.org/node/43945), [FAO OCOP](https://www.fao.org/one-country-one-priority-product/asia-pacific/papua-new-guinea/en) |

### Commodities and where they grow

- **Vanilla** is the lead spice: about 400 to 520 tonnes a year, worth over K300 million ([The National](https://www.thenational.com.pg/?p=376202)). East and West Sepik lead, with Maprik the main trading town. It is grown in every province except Enga, Hela and Southern Highlands. *V. tahitensis* dominates on the coast and *planifolia* in the Highlands ([The National, May 2022](https://www.thenational.com.pg/?p=390803)).
- **Other spices:** cardamom, ginger, turmeric, chilli, cinnamon, pepper, nutmeg and citronella ([The National](https://www.thenational.com.pg/?p=376202)). A spice development programme in Eastern Highlands works with about 200 farmers on turmeric, ginger, cardamom and chilli ([The National, 2018](https://www.thenational.com.pg/?p=230480)).

### Stakeholders

- About 17,000 smallholder vanilla farmers and lead farmers ([FAO OCOP](https://www.fao.org/one-country-one-priority-product/asia-pacific/papua-new-guinea/en))
- Licensed buyers, processors and exporters
- Board management and staff in Port Moresby, plus provincial officers
- DAL and provincial Divisions of Agriculture and Livestock
- NAQIA (phytosanitary certificates), Customs, National Trade Office, IPA and IRC
- Donor programmes such as [EU-STREIT PNG](https://www.fao.org/in-action/eu-streit-png/value-chain-development/vanilla/en), which already maps Sepik farmers to an online buyer page ([report, Apr 2024](https://www.selinawamucii.com/news/?p=20263))

## User personas

Five personas cover the work. Field staff and buyers use the Android app; management uses the dashboard. Farmers are mostly the subject of the data, not the users, because most do not own smartphones *(inference)*.

| Persona | Uses | Main jobs | Constraints |
| --- | --- | --- | --- |
| Extension officer (provincial DAL or Board) | Android app | Register farmers and plots, record visits and training, report pests and disease, collect production estimates | Days without signal, shared low-end phone, limited data budget |
| Quality inspector | Android app | Inspect lots, grade vanilla A to D, record moisture and length, photograph beans, issue inspection records | Must work at buying points such as Maprik with no connection |
| Licensed buyer or exporter | Android app (light) or web portal | Log purchases with price paid and grade, apply for or renew licence, submit monthly export returns | Paperwork burden; may resist price transparency *(inference)* |
| Lead farmer or farmer group leader | Android app (light, optional) | Register group members, report harvest and curing, see current prices and buyer list | Basic literacy, Tok Pisin first, very low-end phone |
| Board management and analysts | Web dashboard | Track registrations, production, prices, licences, levies, exports; plan extension; report to DAL and Minister | Need trusted numbers, exports to Excel and PDF |

A public price and buyer board, by SMS or a simple web page, can serve ordinary farmers without the app *(inference)*.

## Feature modules

Nine modules map one-to-one onto Board functions. Modules 1 to 5 are the pilot; 6 to 9 follow once the registers hold real data.

| # | Module | Board function | Android app | Dashboard | Phase |
| --- | --- | --- | --- | --- | --- |
| 1 | Farmer and plot registry | Statistics, extension | Register farmer (name, gender, age band, village, LLG, district, province, phone), photo, consent; walk the plot boundary or drop a GPS pin; crops, vine count, variety | Map of farmers and plots, counts by province and crop, duplicate check | 1 |
| 2 | Extension visits and training | Extension, research | Visit form with checklist, advice given, photos, pests and diseases; training attendance by group | Coverage map, visits per officer, gender and youth reach | 1 |
| 3 | Production and harvest | Statistics | Expected and actual harvest by crop, curing method, stock held | Production estimates by province and season | 1 |
| 4 | Purchases and farm-gate prices | Fair prices | Buyer logs each purchase: farmer or group, kg, grade, price per kg, location, receipt photo | Price trends by grade and town against the K450 to K500 target; buyers paying below the floor | 1 |
| 5 | Quality inspection | Quality, certification | Lot inspection: length, colour, moisture, marks, grade A to D or reject, photos, QR lot tag | Grade mix by province and buyer, rejection rates | 1 |
| 6 | Licensing and registers | Licensing | Look up any buyer or exporter by QR or licence no. to check validity in the field | Applications, renewals, expiry alerts, public register | 2 |
| 7 | Monthly export returns and levy | Export reporting, levy | Not needed | Exporter portal for monthly returns with document uploads; reconcile with inspections and purchases; levy invoices | 2 |
| 8 | Compliance and enforcement | Enforcement | Incident report for unlicensed trading or tampered beans, with GPS and photos | Case log, hotspot map along the border | 2 |
| 9 | Farmer information | Promotion | Current prices, licensed buyer list and grade guide, offline, in Tok Pisin | Content editor; SMS price broadcasts | 3 |

### Field app requirements

- **Offline first:** every screen works with no signal; data queues and syncs on 2G or Wi-Fi with resumable uploads and compressed photos (about 150 KB each).
- **Low-end devices:** Android 8 or later, 2 GB RAM, small APK, installable from a file or SD card as well as the Play Store.
- **Language:** Tok Pisin and English, switchable per user; icons and photos for low-literacy users; Hiri Motu later if needed.
- **GPS:** pin or walked boundary with accuracy shown; works without a data connection; offline map tiles for pilot districts.
- **Data quality:** required fields, range checks (moisture 18 to 35%, price bands), drop-down lists for province, district, LLG and village, duplicate warnings.
- **Security:** officer login with PIN for offline use, encrypted local database, role-based access, remote wipe for lost phones.
- **Traceability:** QR tags link farmer, purchase, inspection lot and export consignment.

## Data model

Every record carries a UUID made on the phone, the user who made it, created and updated times, a device ID and a sync status, so records can be made offline without clashing.

| Entity | Key fields | Links to |
| --- | --- | --- |
| Location | province, district, LLG, ward, village, centroid GPS | Farmer, Plot, Buyer |
| Farmer | name, gender, birth year, phone, photo, consent date, group, NID (optional) | Location, Group, Plot |
| Farmer group / cooperative | name, leader, member count | Farmer |
| Plot | GPS point or polygon, area (ha), crop, variety, vines or trees, planting year, organic status | Farmer, Commodity |
| Commodity | name (vanilla, cardamom, chilli, turmeric, ginger, pepper, nutmeg, cinnamon), units, grade scheme | Plot, Purchase, Lot |
| Extension visit | date, officer, topics, advice, pests and diseases, photos | Farmer, Plot |
| Training event | date, topic, location, attendees | Farmer, Officer |
| Harvest record | date, crop, green kg, cured kg, curing method | Plot |
| Buyer / exporter | business name, IPA no., TIN, type (buyer, processor, exporter), contacts | Licence, Location |
| Licence | type, number, issue and expiry dates, fee paid, status | Buyer / exporter |
| Purchase | date, kg, grade, price per kg, total, GPS, receipt photo | Farmer or group, Buyer, Lot |
| Inspection lot | QR code, commodity, kg, length, colour, moisture %, grade, result, photos | Purchases, Inspector, Export consignment |
| Export consignment | date, destination, kg, invoice no., phytosanitary cert no., airway or shipping bill, certificate of origin no. | Exporter, Inspection lots, Levy |
| Levy | kg, rate (K/kg), amount, paid date, receipt | Export consignment |
| Compliance case | date, GPS, type, people involved, photos, status | Buyer, Location |
| User | name, role, provinces covered, device | Every record they create |

The export consignment fields mirror the monthly return the Board already asks exporters for ([UNCTAD](https://unctad.org/node/43846)). The vanilla grade scheme follows the PNG A to D grades ([UNCTAD](https://unctad.org/node/43945)); grade schemes for other spices are still to be set.

## Tech stack

Recommendation: pilot on KoboToolbox or ODK for 3 months, then build a native Kotlin app and a custom backend. The pilot proves the forms with real officers at low cost; the custom build adds the linked registers, QR traceability and licensing that form tools handle poorly *(inference)*.

| Option | Strengths | Weaknesses | Fit |
| --- | --- | --- | --- |
| A. KoboToolbox or ODK Collect + Central | Free or cheap, proven offline in remote areas, GPS and photos built in, weeks to set up | Weak at linked records (farmer to purchase to lot), basic dashboards, no licensing workflow | Best for the pilot |
| B. DHIS2 Android Capture + DHIS2 | Strong offline, tracker model for people over time, used by PNG health sector | Built for health; commodity trade and licensing feel bolted on | Possible if a government DHIS2 team will host it |
| C. Native Kotlin app + custom backend | Full control of offline sync, QR traceability, small APK, best on low-end phones | Highest cost; needs a team to maintain | Recommended for production |
| D. Flutter or React Native app + custom backend | One codebase could later serve iOS; good UI speed | Larger APK and more memory on 2 GB phones | Acceptable alternative to C |

### Recommended production stack

- **Android app:** Kotlin, Jetpack Compose, Room (SQLite) with SQLCipher encryption, WorkManager for background sync, CameraX with photo compression, fused location with offline fallback, MapLibre with offline tiles, ML Kit barcode scanner for QR tags.
- **Sync:** outbox pattern; each record has a UUID and version; server keeps last-write-wins per field plus a conflict log for supervisors.
- **Backend:** REST API in Python (Django or FastAPI) or Node (NestJS); PostgreSQL with PostGIS; S3-compatible storage for photos; role-based auth with Keycloak or similar.
- **Dashboard:** React web app, or Metabase or Apache Superset over Postgres for faster reports; Excel, CSV and PDF exports.
- **Messaging:** SMS gateway through Digicel or Vodafone PNG for price broadcasts and licence reminders *(inference: needs a local aggregator)*.
- **Hosting:** a cloud region near PNG (Sydney) or a PNG government data centre if data must stay in-country; nightly backups.

How the parts fit. Phones work offline; one server feeds the dashboard, portal and SMS (diagram redrawn in Mermaid from the Claude Doc):

```mermaid
flowchart LR
  O["Extension officer app<br/>farmers, plots, visits"] --> API
  I["Inspector app<br/>lots, grades, photos"] --> API
  B["Buyer app<br/>purchases, prices"] --> API
  API["Sync and REST API<br/>auth, validation, conflict log"] --> DB["PostgreSQL + PostGIS<br/>registers, maps, levies"]
  API --> PH["Photo storage<br/>compressed images"]
  API --> D["Board dashboard<br/>management, analysts"]
  API --> P["Exporter portal<br/>licences, monthly returns"]
  API --> S["SMS gateway<br/>prices and buyers for farmers"]
```

Each phone keeps an encrypted local copy and syncs when a 2G or Wi-Fi signal appears.

Field apps write to their own phone first; the server is the single source for the dashboard, the exporter portal and SMS.

## Roadmap

Four phases over 24 months, each opened by a gate the Board signs off. Durations are estimates *(inference)*.

A cheap pilot proves the forms before the full build (diagram redrawn from the Claude Doc):

| Plan phase | Months | Contents | Gate to next phase |
| --- | --- | --- | --- |
| 1. Pilot | 1 to 5 | ODK or Kobo forms; East and West Sepik; about 20 officers; modules 1 to 5 | Forms proven |
| 2. Build | 4 to 9 | Kotlin app, backend; dashboard v1; migrate pilot data; field testing | Field acceptance |
| 3. Roll out | 10 to 15 | All vanilla provinces; licensing, returns; exporter portal; levy if Act amended | Data trusted |
| 4. Scale | 16 to 24 | Cardamom, chilli, turmeric, ginger; SMS price service; NAQIA, Customs links | |

Note: these plan phases are not the repo's "Phase 1" and "Phase 2", which are build milestones (field app, then sync server and dashboard) inside plan phase 2. The ODK/Kobo pilot was not built in this repo.

- **Gate 1, forms proven:** officers complete forms offline unaided; at least 80% of records sync within 7 days; the Board agrees the farmer and purchase fields.
- **Gate 2, field acceptance:** the custom app runs on the cheapest phone in use, syncs on 2G, and officers prefer it to the pilot tool.
- **Gate 3, data trusted:** dashboard totals reconcile with exporter returns and NAQIA certificate counts within an agreed margin.

Before Phase 1, agree data ownership, consent wording and hosting with DAL and the Board, and translate forms into Tok Pisin with field staff.

## Cost and team

The first 12 months cost about USD 180,000 to 260,000 (roughly K700,000 to K1,000,000). All figures are planning estimates assuming a mixed PNG and regional team, not quotes *(inference)*.

| Item, first 12 months | Low (USD) | High (USD) |
| --- | --- | --- |
| Pilot on ODK or KoboToolbox: form design, translation, setup | 20,000 | 25,000 |
| Build team, about 8 months (roles below) | 120,000 | 170,000 |
| 60 Android phones with cases, power banks and solar chargers | 10,000 | 15,000 |
| Field training and travel in Sepik and other provinces | 15,000 | 25,000 |
| Hosting, SMS, offline maps, backups | 5,000 | 10,000 |
| Contingency | 10,000 | 15,000 |
| **Total** | **180,000** | **260,000** |

Running costs after launch are about USD 50,000 to 80,000 a year: a part-time developer, hosting and SMS, phone replacement and refresher training.

| Role | Time | Notes |
| --- | --- | --- |
| Product lead and business analyst | Full time | Ideally inside the Board; owns forms, gates and reports |
| Android developer | 1 to 2, full time | Kotlin, offline sync, low-end device testing |
| Backend developer | Full time | API, sync, PostGIS, security |
| Dashboard and data analyst | Full time | Reports, data cleaning, exports |
| QA and field tester | Part time | Tests in villages with no signal |
| Provincial field coordinators | 2, part time | Train officers, support devices, check data quality |

Donor programmes such as EU-STREIT PNG and FAO's vanilla priority work are likely co-funding sources *(inference)*.

## Risks

| Risk | Effect | Mitigation |
| --- | --- | --- |
| No signal for days in remote villages | Data arrives late or is lost | Offline-first design, local encrypted store, sync on any signal, SD card export as last resort |
| Phones lost, stolen, broken or uncharged | Data loss, cost | Board-owned devices, rugged cases, solar chargers, remote wipe, sync often |
| Weak Board capacity and funding (FAO notes limits at national and provincial level) | System falls into disuse after donor money ends | Embed product lead in the Board; keep running costs low; tie to levy income |
| Buyers resist reporting prices | Gaps in price data | Make reporting a licence condition; give buyers a quick receipt feature they value |
| Fraud or data manipulation (Board officers were arrested for alleged fraud in 2022) | Untrusted numbers | Audit trail on every edit, GPS and photo evidence, supervisor review, role separation |
| Act not yet amended for levy and inspectors | Modules 7 and 8 lack legal basis | Build registers and inspections first; switch on levy when the law allows |
| Farmer privacy and consent | Legal and trust risk | Consent recorded in Tok Pisin, minimum personal data, role-based access, clear data-sharing rules |
| Duplicate or competing donor systems (such as the EU-STREIT farmer page) | Wasted effort, confused farmers | Agree one farmer ID and share data through an API |

## Open questions for the Board

- [ ] Who owns the data and where must it be hosted?
- [ ] Is the Spice Industry Act review complete, and does it create the levy and inspectors?
- [ ] How many extension officers and inspectors are there, and in which provinces?
- [ ] Are there existing paper or Excel registers of buyers, exporters and farmers to import?
- [ ] Which funding source covers the pilot?

## Sources

- [Spice Industry Act 1989, FAOLEX](https://faolex.fao.org/es/documents/LEX-FAOC070772/spice-industry-act-1989-png-1989)
- [Board wants to review Act, The National, 20 Apr 2022](https://www.thenational.com.pg/?p=388340)
- [Plans for K15/kg levy, The National, 11 Jan 2022](https://www.thenational.com.pg/?p=376153)
- [Exec urges farmers be paid global market price, The National, 11 Jan 2022](https://www.thenational.com.pg/?p=376183)
- [Vanilla leads in spice production, The National, 11 Jan 2022](https://www.thenational.com.pg/?p=376202)
- [Chief: Vanilla farming widespread, The National, 10 May 2022](https://www.thenational.com.pg/?p=390803)
- [K700mil potential seen in hot spice industry, The National, 14 Nov 2018](https://www.thenational.com.pg/?p=230480)
- [PNG vanilla export guide, UNCTAD (2023 data)](https://unctad.org/node/43846)
- [PNG vanilla quality and procedures, UNCTAD](https://unctad.org/node/43945)
- [FAO One Country One Priority Product: PNG vanilla](https://www.fao.org/one-country-one-priority-product/asia-pacific/papua-new-guinea/en)
- [EU-STREIT PNG vanilla value chain, FAO](https://www.fao.org/in-action/eu-streit-png/value-chain-development/vanilla/en)
- [Rural vanilla farming in PNG goes digital, 29 Apr 2024](https://www.selinawamucii.com/news/?p=20263)
- [PNG cracks down on illegal vanilla trade, RNZ](https://www.rnz.co.nz/international/pacific-news/358148/png-cracks-down-on-illegal-vanilla-trade-to-indonesia)
- [Digital 2026: Papua New Guinea, DataReportal](https://datareportal.com/reports/digital-2026-papua-new-guinea)

The Board has no website that I could find, so its current licensing fees, staffing and the status of the Act review should be confirmed with the Board directly.
