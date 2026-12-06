# Decisions

Each item is backed by code or docs in this repo; the source is given.

1. **System camera app, not CameraX.** `ActivityResultContracts.TakePicture` in
   `ui/components/PhotoControls.kt`. No CAMERA permission, less code and RAM. Photos shrunk to
   1280 px, JPEG 75 (`device/PhotoStore.kt`, README section 1).
2. **Manual DI (`AppContainer`) instead of Hilt.** Less build time at this size; README suggests
   moving to Hilt past roughly 15 screens.
3. **DB key tied to the install, not the PIN.** `data/db/DatabaseKeyProvider.kt`: random 256-bit
   SQLCipher passphrase wrapped by an Android Keystore AES key. A forgotten PIN loses no data;
   backups are off (`allowBackup=false`), server sync is the backup.
4. **Form drafts in `SavedStateHandle`, 12 h officer session.** Survives process death while the
   camera app is open on 2 GB phones.
5. **GPS: fused provider with raw `GPS_PROVIDER` fallback**; "no GPS fix possible" tick box on plots.
6. **Device ID is a random install UUID**, no IMEI or ANDROID_ID.
7. **Officer login is an offline 4 to 8 digit PIN**, salted PBKDF2, never synced.
8. **Sync is upload-only with per-record versions** (`backend/app/sync.py`): higher version
   overwrites; same version and same edit is accepted as a retry; same version different edit is
   `COMPETING_EDIT`; lower is `STALE_VERSION`; invalid is `INVALID`. Conflicts go to
   `sync_conflicts`, server copy kept, one savepoint per record.
9. **Phones enrol with a single-use dashboard code** (8 chars, 7 days) and then use a device bearer
   token; only hashes stored server-side. Revoke cuts a phone off.
10. **Staff auth: email/password (scrypt), HttpOnly SameSite=Strict cookie, roles ADMIN and VIEWER.**
11. **No foreign keys between field tables** on phone or server, because records arrive in any order.
12. **Money in toea as integers** (`price_per_kg_toea`, `total_toea`).
13. **Hosting-neutral deployment**: Docker Compose, optional Caddy for HTTPS; DB has no published port.
14. **Plain SQL migrations**, applied in name order, tracked in `schema_migrations`.
15. **App suggests a vanilla grade, inspector decides**; a differing grade needs a note.

## Corrected from the earlier draft
- "Levy behind a flag, off": not in the merged code. The unpushed Phase 3 session work put the levy
  behind a flag, off by default, because the Spice Industry Act is not yet amended (see `STATUS.md`).
