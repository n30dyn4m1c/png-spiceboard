# Original requests (project chat, 2026-12-06)

Copied verbatim from the project chat before the Claude Project was archived.

## 1. First request (2026-12-06)

> Can you do some research in the PNG Spice Board and prepare plans to create an Android app for data collection and dashboard etc. based on the their functions and the users or spice farmers etc

Result: the plan in `docs/PLAN.md`.

## Later requests, in order

| Time (UTC) | Request | Result |
| --- | --- | --- |
| 01:56 | "Build it in this repo https://github.com/n30dyn4m1c/png-spiceboard" | PR #1 |
| 03:34 | "Open a new thread and continue with the next phase of the build" | PR #2 |
| 04:01 | "Merge pr and close thread" | PR #2 merged |
| 04:02 | "Open new thread and do the next phase" | Phase 3 session, see `STATUS.md` |
| 10:19 | Move to Claude Code: extract everything of lasting value into repo files | PR #3 and this file |

## 2. Phase 1 brief (2026-12-06)

Result: PR #1 (the field app). Its delivered README and Tok Pisin sheet are kept as first written in
`docs/history/phase1/`, with the original project zip.

---

You are the lead Android developer and product owner for the PNG Spice Industry Board’s first field data app. The goal is a practical, offline-first basic version that field officers in East and West Sepik can actually use on low-end phones. The full long-term plan (9 modules, dashboard, levy, licensing, etc.) is context only — do not try to build everything now. Focus on a clean, extensible foundation for Phase 1 core work that can be iterated on.

Context (extract the essentials; do not invent conflicting requirements):
- Offline-first Android app for extension officers and quality inspectors.
- Main early use: register farmers and plots (with GPS), record extension visits/training, log production/harvest, record buyer purchases with farm-gate prices, and perform basic vanilla quality inspections (A–D grades).
- Vanilla is the priority commodity for the pilot. Other spices can be added later via the data model.
- Must work on low-end devices (Android 8+, ~2 GB RAM), with no signal for days. Every form saves locally and can sync later.
- Languages: English + Tok Pisin from the start (simple switch).
- Key data needs: farmer (name, gender, age band/birth year, village/LLG/district/province, phone, photo, consent), plot (GPS pin or simple boundary, area, variety, vine count, planting year), extension visit (date, topics, advice, pests, photos), purchase (farmer/group, kg, grade, price/kg, location, receipt photo), inspection lot (length, colour, moisture %, grade A–D or reject, photos, QR-ready).
- Every record needs a locally generated UUID, user ID, timestamps, device ID, and sync status.
- Security for basic version: simple PIN or local login, encrypted local database preferred.
- Photos should be compressed. GPS must work offline. Offline map tiles are nice-to-have but not required for the first version.
- Recommended stack from the plan: Kotlin, Jetpack Compose, Room (SQLite) + SQLCipher if practical, WorkManager for future sync, CameraX, fused location. Stick close to this unless you have a strong reason to deviate for the basic version.

Success criteria:
- A complete, runnable Android project structure that can be opened in Android Studio.
- Working local persistence with Room for the core entities (Farmer, Plot, Visit, Harvest, Purchase, InspectionLot, User).
- At least the main flows implemented or clearly stubbed with real UI: farmer registration + plot pin, new extension visit, new purchase log, and new quality inspection.
- Offline-first: all screens work with no network; data is stored locally.
- Clear data model and repository layer that supports future sync (UUIDs, sync status, versioning).
- Tok Pisin + English string resources.
- Clean architecture (MVVM or similar), readable code, and comments on non-obvious decisions.
- README with setup instructions, how to run, and notes on what is intentionally left for later (full sync backend, QR generation, dashboard, licensing, etc.).
- The app feels usable on a low-end phone (simple screens, large touch targets, minimal memory use).

Requirements:
- Produce the full project (or the key modules + clear instructions for the rest) as code.
- Use progressive disclosure: start with project structure and data model overview, then key screens and repositories.
- Explicitly list assumptions and open questions at the end (especially anything you simplified for the basic version).
- Prefer simplicity and extensibility over completeness. It is better to have solid core flows than half-finished advanced features.
- Include basic validation (required fields, reasonable ranges for moisture, price, etc.).
- Make the UI practical for field use (large buttons, clear icons, photo capture, GPS status shown).
- Effort: high. Think carefully about offline constraints and future extension.
- Check your work against the success criteria before finishing.
- Do not stop until the success criteria are met and the output is self-contained enough for a developer to continue from.

Output format:
1. Short architecture overview and data model summary.
2. Project structure.
3. Key code files (entities, DAOs, repositories, ViewModels, Compose screens for the main flows).
4. String resources (English + Tok Pisin).
5. README.
6. Assumptions, open questions, and recommended next steps.

The user’s notes and the longer plan are inspiration only. Own the design of this basic version so it is genuinely useful and easy to grow.
