# Spice Board Field

Offline-first Android app for PNG Spice Industry Board extension officers and quality
inspectors in East and West Sepik. Phase 1 covers the core field work for the vanilla pilot:

1. **Register farmers** (with consent) and their **plots** (GPS pin, optional walked boundary)
2. **Extension visits and group trainings**
3. **Harvest** records
4. **Buyer purchases** with farm-gate price per kg
5. **Vanilla quality inspections** (A–D or reject, with a QR-ready lot code)

The statutory work (Spice Industry Act 1989, as amended) adds:

6. **Commodities**: the Board can configure all 11 commodity categories, each with generic grade
   limits.
7. **Licence check**: officers can check the licence register offline before a trade. The app
   warns when a purchase names a buyer without an active licence for that activity and spice.
8. **Spice Inspector site audits**: one for each stage (production/drying, handling/grading,
   packing, storage, transport). A non-compliant audit opens a compliance case. Officers can also
   file incident reports.
9. **Export levy estimate** on a quality check, and a **grower bounty** card on the farmer page.
   Both use the Board's rates and price bands.

Collecting the levy, the Stabilization Fund and export clearance run on the server and the
dashboard (see `ARCHITECTURE.md`).

Everything is stored in an encrypted database on the phone and works with no signal for days.
**Phase 2** adds the central server in [`backend/`](backend/README.md): a sync API on
PostgreSQL/PostGIS, the Board's web dashboard (`dashboard/`), and Docker Compose to run both
anywhere. The app connects to it once with a code from the dashboard and then uploads in the
background (WorkManager). See [backend/README.md](backend/README.md) for setup, sync rules and
security.

> **Build status.** The code was written in an environment that could not reach Google's Maven
> repository or the Android SDK, so the first real compile happens in GitHub Actions
> (`.github/workflows/android.yml`: unit tests + debug APK, uploaded as a build artifact).
> GitHub Actions remains the reference build. A later session with a local Android SDK ran
> `testDebugUnitTest` and `assembleDebug` (see `STATUS.md` for the latest counts).

---

## 1. Architecture

```
Compose screens  ──>  ViewModels (form state in SavedStateHandle)
                          │
                          ▼
                    Repositories  ──>  Room DAOs  ──>  SQLCipher-encrypted SQLite
                          │
                    RecordStamper (UUID, user, device, timestamps, version, sync status)
                          │
   SyncWorker (WorkManager) ──> SyncRepository ──> RemoteApi (HttpRemoteApi ──> backend/)

   domain/  pure Kotlin, no Android: validation, money, geo, grading, lot codes, PIN hashing
   device/  GPS (fused provider, raw-GPS fallback), photos (system camera + compression), device ID
```

* **MVVM, one activity, Jetpack Compose, Navigation-Compose.**
* **Manual dependency container** (`AppContainer`) instead of Hilt: less build time and generated
  code at this size. Swap to Hilt when the app passes roughly 15 screens.
* **`domain/` has no Android imports**, so the business rules are unit-tested on the plain JVM
  and can be shared with a future Kotlin backend.

### Offline and low-end phone decisions

| Decision | Why |
|---|---|
| Every form draft lives in `SavedStateHandle` (Parcelable form classes) | On 2 GB phones Android often kills the app while the camera app is open. The half-filled form and the pending photo come back intact. |
| Officer session persists for 12 h | Same reason: returning from the camera must not land on the login screen. |
| Photos via the system camera app (`TakePicture`), not CameraX | No CAMERA permission, far less code and RAM, a camera the officer already knows. Each photo is shrunk to 1280 px / JPEG 75 (typically 150–300 KB). |
| Bitmaps decoded with `inSampleSize` and RGB_565 | Avoids out-of-memory on full-size 13 MP photos. |
| GPS via fused provider, raw `GPS_PROVIDER` fallback | Works offline; also works on phones without Google Play services. Live accuracy shown with a good / fair / poor label; the officer decides when to accept. |
| "No GPS fix possible here" tick box on plots | Under heavy shade a fix can take many minutes. The record is still saved and the gap is visible. |
| Lazy lists, no image library, core icons only, R8 in release | Small APK and low memory. |
| One high-contrast light theme, 18 sp body text, 56 dp touch targets | Readability in direct sun and with work-worn hands. |
| Date pickers convert between local time and UTC | Otherwise a 7 am visit in Wewak (UTC+10) would show as "yesterday". |

### Security

* Database encrypted with **SQLCipher**. A random 256-bit passphrase is wrapped by an AES key in
  the **Android Keystore**. The key is tied to the install, not to a PIN, so a forgotten PIN never
  loses data.
* **Backups are off** (`allowBackup=false` plus data-extraction rules). A backup could not be
  decrypted on another phone anyway. Server sync is the real backup.
* Officers log in with a **4–8 digit PIN**, stored as a salted PBKDF2 hash. There is a 30 s pause
  after every 5 wrong attempts. The PIN keeps out a casual person with the phone; the encryption
  protects the data.
* No IMEI or ANDROID_ID: the device ID is a random UUID made at install.

## 2. Data model

Every table carries the same audit and sync columns (`RecordMeta`, embedded):

| Column | Meaning |
|---|---|
| `id` | UUID made on the phone (primary key) |
| `created_by`, `updated_by` | Officer user ID |
| `device_id` | Random per-install ID |
| `created_at`, `updated_at` | Epoch ms |
| `sync_status` | `PENDING` / `SYNCED` / `CONFLICT` |
| `version` | +1 on every local edit |
| `synced_at`, `deleted` | Last upload time; soft delete |

| Entity (table) | Key fields |
|---|---|
| **User** (`users`) | display name, role, PIN hash (never uploaded) |
| **Farmer** (`farmers`) | full name, gender, birth year *or* age band, phone, province, district, LLG, village, group, photo, consent + consent time |
| **Plot** (`plots`) | farmer, name, commodity, variety, area (ha) + source (estimated / GPS boundary), vine count, planting year, GPS pin + accuracy, boundary corners |
| **Visit** (`visits`) | farm visit or group training, date, farmer/plot (optional for training), topic codes, advice, pests seen, attendees (total/female), photos, GPS |
| **Harvest** (`harvests`) | farmer, plot, date, commodity, green/cured, kg |
| **Purchase** (`purchases`) | seller type (farmer/group/other), farmer link + seller name, buyer + licence no., date, commodity, form, grade, kg, **price/kg and total in toea**, place, GPS, receipt photo |
| **ComplianceCase** (`compliance_cases`) | case type, business/licence no., commodity, place, description, photos, GPS; status reviewed on the dashboard |
| **SiteAudit** (`site_audits`) | business, licence no., stage, commodity, checklist answers, findings, outcome (compliant / minor / non-compliant), linked case, photos, GPS |
| **RegisterLicence**, **ReferenceRow** | read-only copies pulled from the server: licence register, commodities, grade limits, licence types, levy rates, price bands |
| **InspectionLot** (`inspection_lots`) | **lot code** (unique, QR-ready, e.g. `VAN-261206-7F3A2C`), farmer/seller, date, commodity, form, weight, bean length, colour, moisture %, splits %, mould, **suggested grade**, **final grade**, photos, GPS |

Notes:
* **Commodity** is a text code on every product record (vanilla is the default). The Board
  configures the list on the server, and the phone pulls it.
* **Money is stored in toea** (`Long`) to avoid rounding drift.
* **No SQL foreign keys**, only indexes. Synced records can arrive in any order.
* **Topic codes are stored as text**, so codes the server adds later will not crash older app versions.
* Photos are files in app storage. The database holds only their file names.

### Sync contract

`SyncRepository.syncOnce()` reads up to 200 `PENDING` rows per table, adds the officers' names and
roles (never PIN hashes) and calls `RemoteApi.push(batch)`; it repeats until nothing is pending (at
most 20 rounds per run). `HttpRemoteApi` sends the batch as JSON (`SyncJson`: Room column names,
epoch ms, enums by name) to `POST /api/v1/sync/push` with the phone's device token. The server
answers with the `(table, id, version)` triples it **accepted** and those it parked as
**conflicts**. A row is marked `SYNCED` or `CONFLICT` **only if its version is unchanged**, so an
edit made during an upload is never lost; editing a `CONFLICT` row makes it `PENDING` again with a
higher version. `SyncWorker` runs every 6 h when there is a connection, and from "Upload now".
After the push, `GET /api/v1/sync/pull` downloads farmers and plots for the phone's areas, the
licence register and the reference snapshot (`ReferenceJson` parses it leniently).
Server-side rules: [backend/README.md](backend/README.md#3-sync-rules).

**Connecting a phone:** menu, **Server connection**, server address plus a one-time code from the
dashboard. The device token is stored encrypted with its own Keystore key (`ServerConfigStore`).
Release builds accept only `https://`; debug builds also allow `http://` for testing on a LAN.

## 3. Project structure

```
app/src/main/java/pg/spiceboard/field/
├── SpiceFieldApp.kt, AppContainer.kt, MainActivity.kt
├── domain/            Enums, Places (districts), Validation, Money, Geo, VanillaGrading, LotCodes, PinHasher
├── data/
│   ├── model/         RecordMeta, Entities (User, Farmer, Plot, Visit, Harvest, Purchase, InspectionLot)
│   ├── dao/           one DAO per table (+ joined rows for lists)
│   ├── db/            AppDatabase (Room + SQLCipher), Converters, DatabaseKeyProvider (Keystore)
│   └── repo/          AuthRepository, RecordStamper, Farmer/Activity/Trade repositories
├── device/            LocationService, PhotoStore, DeviceIdentity
├── sync/              SyncRepository (+ RemoteApi), HttpRemoteApi, SyncJson, ServerConfigStore,
│                      SyncWorker + SyncScheduler
└── ui/
    ├── AppRoot, AppNavHost (routes), LanguageToggle, Labels (enum → string), Format
    ├── components/    FormControls, GpsControls (pin + boundary walk), PhotoControls, FarmerPicker, SyncBadge
    ├── auth/          Login + officer setup
    ├── home/          Big-tile home with sync status
    ├── farmer/        List (search), detail, register/edit form
    ├── plot/ visit/ harvest/ purchase/ inspection/   one form each (ViewModel in the same file)
    └── records/       Recent records by type
app/src/main/res/values/strings.xml          English
app/src/main/res/values-b+tpi/strings.xml    Tok Pisin (draft, needs native review)
app/src/test/java/.../domain/                30 JVM unit tests
app/schemas/                                 Room schema JSON appears here after the first build
docs/TOK_PISIN_REVIEW.md                     side-by-side sheet for the translator
```

## 4. Setup and run

1. Install **Android Studio** (Ladybug 2024.2 or newer) with **JDK 17+** and Android SDK **35**.
2. *File → Open* this folder. Let Gradle sync (it downloads Gradle 8.11.1, AGP 8.7.3 and the libraries).
   If Studio offers to upgrade AGP/Kotlin, it is safe to accept; bump Kotlin and KSP together.
3. Run the **app** configuration on a device or emulator with Android 8.0+ (API 26).
   For realistic testing use a cheap 2 GB phone and turn on *Developer options → Don't keep activities*
   to exercise the process-death handling around the camera.
4. Unit tests: `./gradlew testDebugUnitTest`.
5. Release APK: `./gradlew assembleRelease` (configure signing first).

**First launch:** the app asks for the first officer's name, role and PIN. More officers can be
added from the ⋮ menu on the home screen. Tap **Tok Pisin / English** in the top bar to switch language.

**Testing GPS on an emulator:** use *Extended controls → Location* to send a point (for example Wewak
-3.553, 143.630).

## 5. Main flows

* **Register farmer → add plot:** Home → *Register farmer* → fill the form; read the consent script
  aloud and tick consent → Save. The app opens the farmer's page → *Add plot (GPS)* → stand in the plot,
  *Get GPS*, wait for "good" accuracy, *Use this location*. Optionally walk the boundary and tap
  *Add corner here* at each corner, then *Use this area*.
* **Extension visit:** Home or farmer page → *Extension visit*. Choose *Farm visit* (a farmer is required)
  or *Group training* (group name and attendee counts are required). Pick topics, add advice, pests and photos.
* **Purchase:** pick a registered farmer, or type a group or other seller. The buyer name is prefilled
  from the last purchase. Enter kg and price per kg, and the total shows live. Optional receipt photo.
* **Quality check:** a lot code appears at once, so it can be written on the bag. Enter length, moisture,
  colour, splits and mould. The app suggests a grade; the inspector picks the final grade. If it differs
  from the suggestion, a note is required. When the Board has set levy rates, an **export levy
  estimate** card shows the levy for this lot's spice, grade and weight. The figure is only a guide.
  The server assesses the real levy at export clearance.
* **Licence check:** Home → *Check a licence* → search the register by name or licence number. The
  app shows which activities (trade, process, export) each licence allows today for each spice.
* **Site audit:** Home → *Site audit* → pick the business and stage. Answer that stage's
  checklist, and the app suggests an outcome. Findings are required unless every answer passes.
  A non-compliant result opens a compliance case in the same save.
* **Incident report:** Home → *Report a problem* → case type, business, description and photos.
* **Grower bounty:** the farmer page shows whether a bounty applies for the farmer's spices at the
  latest price. Finance assesses and pays bounties on the dashboard.

## 6. Validation (summary)

Required fields are marked `*`. Hard limits, in `domain/Validation.kt` (`Limits`), catch typing slips:
moisture 5–60 %, price K0.50–K2,000/kg, quantity 0.01–20,000 kg, bean length 5–35 cm,
plot area 0.001–200 ha, birth year 1920 to (this year − 15), PNG phone format (7-digit landline or
8-digit mobile starting with 7, optional +675), no future dates, female attendees ≤ total,
3+ corners for a boundary. Commas are accepted as decimal points.

## 7. Intentionally left for later

| Item | Where it plugs in |
|---|---|
| Photo upload from the phone | The server's chunked upload (`/api/v1/photos`) is ready. Next: an upload queue on the phone |
| QR code image and label printing | `lotCode` is already unique and short. Add ZXing to render it, and a Bluetooth printer later |
| Reports beyond the dashboard | `backend/app/dashboard_api.py`; the dashboard is in `dashboard/` |
| Offline map tiles and map-based plot editing | Plot boundary is already stored as corner points |
| Editing and deleting visits, purchases and inspections | Farmers are editable now. The others are create-only; `RecordStamper.touch` and soft delete are ready |
| Supervisor PIN reset, deactivating officers, roles limiting screens | `User.role` and `User.active` exist |
| Orphan photo clean-up | Photos removed from an unsaved form stay on disk until a clean-up job is added |
| Authoritative LLG and ward lists | `Places.kt`; LLG and village are free text with suggestions for now |
| Instrumented UI tests | The Room migration steps are replayed in `MigrationSqlTest` (JVM) |
| Payment processing, Customs integration | Finance records receipts by hand, and Customs uses a read-only login |

## 8. Assumptions (simplifications for Phase 1)

1. **Vanilla grade thresholds are placeholders** (`VanillaGrading.kt`), modelled on common export
   practice. The app only *suggests* a grade; the inspector decides. They must be replaced with the
   Board's standard before the pilot.
2. Districts for East and West Sepik are hard-coded. LLG and village are free text.
3. One officer per login session. Several officers can share one phone.
4. Consent is a read-aloud script plus a tick box, recorded with a timestamp. No signature capture.
5. Prices are in Kina per kg at the farm gate. Purchases record kg and price, not currency conversions.
6. A purchase may be from an unregistered seller (group or other), so the farmer link is optional.
7. Inspections are not linked to a purchase yet (`purchase_id` is reserved).
8. Session length is 12 h, and the PIN is not asked again within that time.
9. Photos: up to 4 per visit or inspection, 1 per farmer and 1 receipt per purchase.
10. Levy and bounty figures on the phone are only estimates. The server decides.
    `STATUS.md` lists the assumptions added with the statutory work.

## 9. Open questions for the Board

1. What is the official vanilla grading standard (length, moisture, colour, splits per grade, reject rules)?
   Should green vanilla have its own grades?
2. Who issues the authoritative list of LLGs and wards, and is there a farmer ID scheme already (for
   example an NID or existing registry number) to store?
3. Is the consent wording acceptable to the Board's legal adviser, and must it be recorded in Tok Pisin?
4. Who will host the server and own the data (Board, DAL, or a contractor)? The Phase 2 server is
   hosting-neutral (Docker Compose), but the Board must decide where it runs, who may see farmer
   data, and the backup policy.
5. Will officers have their own phones, or share them? This changes the login and session design.
6. What are the levy rates, price bands and licence fees? Until the Board sets them, the levy
   tables stay empty and no levy is charged.
7. Which phone models will the pilot use? Test on those before training.
8. Is a Bluetooth label printer for lot codes planned?

## 10. Recommended next steps

1. Open in Android Studio, fix any compile issues, run on a 2 GB test phone.
2. Native-speaker review of Tok Pisin (`docs/TOK_PISIN_REVIEW.md`), then a short usability test with 3–5 officers.
3. Confirm grading thresholds and district/LLG lists with the Board.
4. Stand up the Phase 2 server on a test machine, connect one phone, and check a week of real
   uploads in the dashboard. Then add photo upload and instrumented tests for the main flows.
5. Add QR rendering and edit/delete for remaining record types.
6. Have the Board enter its real levy rates, price bands and licence types (Settings and
   *Levy & fund*), then run the manual checklist in `STATUS.md`.

## License

Copyright (c) 2026 Neo Malesa. All rights reserved. The source is public for review only; see
[LICENSE](LICENSE). Licensing terms will be set once ownership is agreed with the PNG Spice
Industry Board.

## Author

**Neo Malesa** — [n30dyn4m1c](https://github.com/n30dyn4m1c)
