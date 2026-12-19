# CSP Monitor — Next Release Plan (v1.3.0)

Created: 2026-11-29
Source baseline: v1.2.3 (versionCode 6), Room v8, audit module local-only
Scope owner sign-off needed before coding starts.

This document is the working TODO + implementation plan for the batch requested on 2026-11-29. It records what is feasible on the device, what requires Supabase-side changes, and how each item will be verified.

---

## 0. Ground truth discovered before planning

| Fact | Evidence |
|---|---|
| Only 19 pre-existing tables sync | `online/RemoteSyncManager.kt` → `TRACKED_TABLES` |
| Audit tables/evidence/findings never sync | no audit table in `TRACKED_TABLES`; no push/pull functions |
| Supabase has **no** audit tables | `GET /rest/v1/audits` → `404 PGRST205` (same for sections/evidence/findings) |
| Supabase `csp_points` has no `bc_name` | `select=bc_name` → `400 42703` |
| `pushCsps()` sends no BC name | `RemoteSyncManager.kt:211` |
| Session auto-lock exists but is fixed | `AuthManager.SESSION_TIMEOUT_MINUTES = 10`, no setting, no lock screen |
| DND bypass not implemented | no `ACCESS_NOTIFICATION_POLICY` / channel `bypassDnd` |
| Update check is passive only | `UpdateManager` checks on manual/start attempt, no worker, no notification |
| Demo data still exposed | Dashboard + Settings buttons, `loadDemoNetwork()` |
| Audit download has no byte/ETA feedback | `ReportDownloads` posts indeterminate notification only |
| PDF crash root cause fixed in last batch | exporter stale-canvas bug |

Backend constraints that shape the plan:

- The app holds a **publishable** key; it cannot run DDL. Schema and Storage buckets must be created once in the Supabase SQL editor / dashboard.
- PostgREST cannot carry binary files. Evidence photos require **Supabase Storage** + RLS.
- There is no FCM push channel. "Instantly find a new APK" means: on app launch, on every resume, plus a periodic worker (minimum 15 min). True push requires FCM + a backend sender, which is a separate project.
- Google Play policy does not allow blocking the whole app behind permissions that are not strictly required. Camera/notifications will be requested with in-context rationale; location/DND/install-packages remain opt-in with clear value statements.

---

## 1. Phase 1 — Supabase as the real backend

### 1.1 Schema (run once in Supabase SQL editor)

Create `supabase/2026_11_29_audit_sync.sql` in the repo containing:

1. `ALTER TABLE csp_points ADD COLUMN bc_name TEXT NOT NULL DEFAULT '';`
2. Six audit tables mirroring Room, snake_case, with `deleted_at`:

```
audits                 id uuid pk, audit_code text unique, csp_id text fk,
                       audit_date date, created_at/updated_at bigint,
                       inspector_name, inspector_user_id uuid, status,
                       completion_percent int, risk_status, submitted_at,
                       review_status, remarks, admin_remarks, reviewed_by,
                       reviewed_at, revision_number int,
                       csp_snapshot jsonb, main_ko_snapshot jsonb,
                       sub_kos_snapshot jsonb, operators_snapshot jsonb,
                       visit_timestamp, latitude, longitude, location_text,
                       created_by uuid, deleted_at bigint
audit_sections         id uuid, audit_id fk, section_code, section_title,
                       sort_order int, status, completion_percent int,
                       data jsonb, remarks, updated_at,
                       unique(audit_id, section_code)
audit_evidence         id uuid, remote_id text, audit_id fk, section_code,
                       field_key, evidence_type, storage_path, display_name,
                       description, captured_at, metadata jsonb
audit_operators        id uuid, audit_id fk, role, slot_index int,
                       operator_name, contact_number,
                       unique(audit_id, role, slot_index)
audit_revisions        id uuid, audit_id fk, revision_number int, actor,
                       remarks, snapshot jsonb, created_at,
                       unique(audit_id, revision_number)
audit_findings         id uuid, audit_id fk, finding_code, title, description,
                       severity, status, assigned_to, due_date, closed_at,
                       closure_remarks, created_at, updated_at,
                       unique(audit_id, finding_code)
audit_finding_actions  id uuid, remote_id text, finding_id fk, action, status,
                       remarks, actor, created_at
```

3. RLS on every new table, matching the existing per-role pattern: supervisors read/write their own CSP scope; admins read/write all; deletes soft (`deleted_at`) or admin-only.
4. Indexes: `audits(csp_id)`, `audits(status)`, `audits(audit_date)`, `audit_sections(audit_id)`, `audit_evidence(audit_id)`, `audit_findings(audit_id)`, `audit_finding_actions(finding_id)`.
5. **Storage bucket** `audit-evidence` (private), with policies: authenticated read for CSP scope, insert by inspector, delete by uploader/admin.

### 1.2 Room changes (DB v8 → v9, additive only)

- `audit_evidence.remoteId TEXT NOT NULL DEFAULT ''`
- `audit_finding_actions.remoteId TEXT NOT NULL DEFAULT ''`
- `app_settings.autoLockMinutes INTEGER NOT NULL DEFAULT 10`
- `app_settings.autoLockEnabled INTEGER NOT NULL DEFAULT 1`
- `app_settings.updateNotificationsEnabled INTEGER NOT NULL DEFAULT 1`
- `app_settings.dndBypassChoice TEXT NOT NULL DEFAULT 'ASK'`
- Migration test for v8 → v9 plus schema JSON 9.

### 1.3 Sync engine

New `online/AuditSyncManager.kt`, wired into `CspMonitorApp`, sharing `BackendHttp` and `AuthManager`:

- Add audit tables to `TRACKED_TABLES` (but route them through `AuditSyncManager`, not the generic push).
- Push order per audit: audit row → sections → operators → evidence metadata → findings → finding actions → revisions.
- Conflict keys: `audit_code` for audits, `(audit_code, section_code)` for sections, `remote_id` for evidence/actions, `(audit_code, finding_code)` for findings.
- Submitted audits are immutable: only admin edits push a new revision + updated snapshot.
- Soft deletes: write `deleted_at` before hard delete; pull treats `deleted_at` as delete.
- Pull merges remote → Room with `applyingRemote` guard so the invalidation observer does not loop.
- Offline queue: reuse `RemoteDeleteQueue` pattern for audit deletes; failed pushes retried with backoff on next sync.
- Evidence files: upload to Storage before metadata push; store `storage_path`; download on demand into `filesDir/audit_evidence/remote/`; never block the audit form UI.
- `bc_name` added to `pushCsps()` and `pullCsps()` (snake_case).
- Follow-up quick remarks: verify column set (`label`, `sort_order`, `updated_at`, `deleted_at`), fix `pushQuickRemarks`/pull merge, add missing delete propagation; add a test.
- New: a compact `SyncStatus` (idle/pushing/pulling/error/lastSyncedAt) exposed for the new Audit workspace and Settings.

### 1.4 Acceptance criteria

- Fresh install → create audit + capture photo → Supabase rows appear in all six tables + Storage object.
- Second device/logged-in account → pull restores drafts, submitted audits, findings.
- Admin edit on device A appears as revision on device B.
- `bc_name` round-trips; CSP card on both devices shows the same BC.
- Quick remark added online appears on another device without restart.
- All existing sync tests still pass; new integration tests use a fake `BackendHttp`.

---

## 2. Phase 2 — Downloads and reports

### 2.1 Download progress modal (fixes "pending, no size/ETA")

- Reusable `DownloadProgressDialog` composable (animated ring, stages, percent, `x.y / z MB`, ETA, cancel where safe).
- Introduce a `DownloadProgress` model: `indeterminate`, `stage`, `bytesWritten`, `bytesTotal?`, `percent`, `etaSeconds`.
- `AuditReportExporter` gains an optional `onProgress(pagesDone, pagesTotal, imagesDone)` callback; PDF pages are known, so percent + ETA are real, not fake.
- `ReportDownloads` reports bytes written while the PDF streams (count via a wrapping `OutputStream`), so size grows live even before the file is final.
- Notification: replace spinner-only with determinate progress where available (`setProgress(100, percent, false)`), completion with file name and tap-to-open.
- Apply to: audit PDF, CSP/parameter report, backup export, CSV/XLSX exports.

### 2.2 CSP + parameter report redesign

New `export/ParameterReportBuilder.kt` used by both PDF and XLSX:

- Input: date range or single date, selected parameter(s), CSP filter.
- Output table: one row per CSP (`CSP ID`, `CSP name`, `BC`, branch, then one column per selected parameter with reported value, target, % achievement).
- Summary row at the end: totals per parameter, overall target, overall %, CSPs reported vs total.
- PDF: landscape A4, header with app name, date range, parameter names, total row highlighted.
- XLSX: real `.xlsx` (already have an Excel-compatible path — confirm/upgrade), frozen header, numeric cells, bold total row.
- Empty-state text when no CSP reported, instead of a blank table.

### 2.3 Acceptance criteria

- Downloading a 40-photo audit shows a moving percent, MB counter and ETA; cancel leaves no partial file.
- CSP+parameter report contains exactly CSP rows and the chosen parameters, plus a correct total row, in both formats.
- Report opens from Downloads and from the in-app list.

---

## 3. Phase 3 — Audit experience

### 3.1 Reworked CSP Audit workspace (modern)

- Hero header: total audits, drafts, submitted, high-risk, pending review chips; last sync status.
- Segmented tabs (Drafts / Submitted / Review / All) with counts.
- Search + filters (risk, date, BC, CSP) and sort (newest, risk, completion).
- Card-based list: CSP + BC, audit code, status/risk chips, last submitted date, thumbnail of first evidence, quick actions (open, download, delete for admin).
- Empty states with a single clear CTA.
- Keep Emerald Luxe tokens; no new libraries.

### 3.2 Expiring documents drill-down

- In Reports → Expiring documents, each CSP card is clickable → new `AuditCspExpiryScreen(cspId)`.
- Detail shows: CSP header (BC, branch), Main KO section, each Sub KO section, every tracked document with expiry date, days left, state chip, source audit code/date, and photo thumbnail where present.
- Filters within the detail: All / Expired / Due soon / Upcoming / Valid.
- Admin action: “Open CSP profile”, “Download CSP expiry PDF”.

### 3.3 Audit form scroll fix

- `rememberLazyListState()` in `AuditFormScreen`; `LaunchedEffect(sectionIndex) { listState.scrollToItem(0) }` on step change and on section chip selection.
- Also reset scroll when returning from a photo capture.

### 3.4 Sign-in animation

- Add `SignInOverlay` next to the existing `SignOutOverlay`: logo pulse + progress ring + “Signing you in…” then a checkmark morph before navigating.
- Trigger on successful credential/PIN/biometric login; keep the minimum duration short (~900 ms) so it does not feel slow.
- Respect reduced-motion (no infinite pulse when animator duration scale is 0).

### 3.5 Acceptance criteria

- Step change always starts at the top of the form.
- CSP expiry card opens the full per-CSP document list.
- Workspace usable one-handed with 6+ audits; no placeholder buttons.
- Sign-in shows visible progress instead of an instant jump.

---

## 4. Phase 4 — First-run onboarding, DND, security

### 4.1 First-launch onboarding wizard

Runs before login on a fresh install (and once per device install), not just after sign-in:

1. Welcome + app value summary.
2. **Permissions step** (contextual rationale, per permission):
   - Camera — required for audit selfies/evidence (required to use audit).
   - Notifications (13+) — reminders, download completion, update alerts.
   - Storage (≤ Android 9) — saving reports to Downloads.
   - Location — optional, used for audit GPS.
   - Install unknown apps — only when an update is ready.
   - Battery optimisation exemption — optional, for reminders.
3. **DND modal** (see 4.2).
4. Sign in.

Rules: every request is preceded by an in-app rationale; denied permissions degrade gracefully (audit can still be opened but photos are blocked; reminders show a banner). Play-compliant: no forced "allow all" wall; the wizard can be completed with "Not now" and revisited from Settings.

### 4.2 Do Not Disturb / silent mode

- Add `ACCESS_NOTIFICATION_POLICY` permission + manifest entry.
- On first launch, detect `NotificationManager.currentInterruptionFilter != ALL` or ringer mode silent/vibrate, and show a modal:
  “Alerts can be silenced by Do Not Disturb. Allow CSP Monitor to alert you even then?”
  Choices persisted as `dndBypassChoice`: **Always allow**, **Only this time**, **Never**.
- If allowed and policy access granted: mark our notification channels `setBypassDnd(true)` (alarm + reminders + updates), keep importances unchanged.
- If policy access is missing: deep-link to `ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS` with a short explanation, then re-check on resume.
- “Only this time” grants channel bypass for the current session only; reset at next app start.
- Settings row to change the choice later.

### 4.3 First-login profile setup

- After the first successful login per account (flag stored per `userId`):
  - **Admin**: prompt “Set BC name” (writes `app_settings.auditBcName`, applied as default for new CSPs) with skip.
  - **All users**: prompt “Add fingerprint unlock” → `BiometricPrompt` availability check → `ACTION_BIOMETRIC_ENROLL` if no enrolment, then verify and enable.
  - Optional PIN setup if the account has none (reuse existing PIN flow).
- Show once per account; reachable later from Settings → Security.

### 4.4 Auto-lock with PIN / password / fingerprint

- New Settings → Security section visible to **all users**:
  - Toggle “Auto-lock after inactivity”.
  - Timeout picker: 1, 2, 5, 10, 30 minutes (default 10).
  - Unlock methods: fingerprint, PIN, account password (multiple allowed).
- `AuthManager` reads the setting instead of the constant; records `backgroundedAt` on `ON_STOP`, checks on resume and on a 30 s ticker (already exists).
- New full-screen `LockScreen` overlay:
  - Animated blurred/frosted backdrop with app mark, “Locked for your security”.
  - Fingerprint prompt auto-launch (if enabled), PIN pad, “Use password” fallback.
  - Success animation (ring → check → slide away); failure shake + attempt counter with cooldown.
  - Back button disabled while locked.
- Lock must not lose unsaved audit draft (state already persisted per section; add an explicit “draft saved” autosave before locking).

### 4.5 Acceptance criteria

- Fresh install shows onboarding with rationale before login; all requests reachable and skippable.
- DND modal appears when the device is silenced on first launch; choice persists and is honoured.
- First login prompts BC name (admin) and fingerprint (everyone), once per account.
- Inactivity lock works for every role, unlocks via all enabled methods, with animation.
- No data loss when the lock fires mid-audit.

---

## 5. Phase 5 — Update awareness

### 5.1 Background checks + notification

- `UpdateCheckWorker` (WorkManager) every 6 hours + one-shot on app start and on `ON_RESUME` when online.
- When a newer version exists:
  - Post notification “CSP Monitor 1.3.0 is available” with actions **Update** and **Later** (mandatory releases: no Later action).
  - Show the existing update dialog on next foreground; mandatory releases open it immediately.
- Ask `POST_NOTIFICATIONS` in onboarding before enabling the channel; if denied, show an in-app banner instead.
- Install permission (`REQUEST_INSTALL_PACKAGES` / unknown sources) is requested at the moment of install, with a Settings deep link.
- “Instantly” semantics documented: launch/resume + 6-hour worker (Android background limits prevent true push without FCM).
- Publishing: `publish-update.sh` already updates the manifest; add a verification step that the new `versionCode` is visible over HTTPS before announcing.

### 5.2 Acceptance criteria

- With a newer manifest online, a backgrounded app shows an update notification within the worker window, and prompts on next open.
- Tapping Update downloads with the progress modal, verifies SHA-256, installs.
- Mandatory updates cannot be dismissed.
- No notification when up to date.

---

## 6. Phase 6 — Housekeeping

### 6.1 Remove demo data

- Delete `loadDemoNetwork()` entry points (Dashboard empty state, Settings), remove “Load demo data” copy, remove demo seeder from production menu.
- Keep `isDemo` column for backwards compatibility; do **not** delete existing demo rows automatically (offer an admin-only “Remove demo CSPs” cleanup with confirmation).
- Update empty-state text to point to CSV import / Add CSP.

### 6.2 Hourly reporting cycles

- Settings → Reporting cycles: editable list (label + time + sort order), add/remove, validation (HH:mm, unique time), no duplicate time labels.
- Fix name duplication at source (`report_cycles` seed/label builder), migrate existing duplicates once (keep earliest, suffix or merge).
- Verify hourly reminders respect the edited times; test for reminder scheduling.

### 6.3 Stability: “options stop working until restart”

Investigation plan (not a blind fix):

1. Reproduce with Logcat; capture whether the UI thread is blocked, whether `collectAsState` flows stopped, or the session overlay is intercepting input.
2. Likely causes to check: `SharingStarted.WhileSubscribed` flows not restarting after process/background; `remember(key)` caching stale data; coroutine cancellation in `RemoteSyncManager`; Room invalidation during long sync.
3. Planned fixes: switch screen state to `collectAsStateWithLifecycle`, add timeout to backend calls, ensure sync jobs never cancel UI jobs, add a “reload” fallback that refreshes all flows without restart.
4. Add a diagnostics screen (Settings → Diagnostics) showing last sync, pending queue, DB version, failed pushes.

### 6.4 Acceptance criteria

- No demo references remain in UI; empty state is actionable.
- Editing a cycle time updates reminders and removes duplicate labels.
- A 30-minute scripted session (background/foreground, sync, dialogs) keeps all controls responsive; a regression test covers the flow-state restart.

---

## 7. Delivery order and estimates

| Order | Workstream | Depends on | Est. |
|---|---|---|---|
| 1 | SQL schema + Storage + `bc_name` + quick remarks sync | Supabase admin runs SQL | 1–2 days |
| 2 | Room v9 + migration tests | — | 0.5 day |
| 3 | Audit sync engine (push/pull/evidence) + tests | 1, 2 | 3–4 days |
| 4 | Download modal + progress + notification | — | 1 day |
| 5 | CSP/parameter PDF+XLSX report | 4 | 1–2 days |
| 6 | Audit workspace + expiry drill-down + scroll fix + sign-in animation | — | 2 days |
| 7 | Onboarding wizard + permissions + DND modal | — | 1–2 days |
| 8 | First-login setup + auto-lock + lock screen | — | 2 days |
| 9 | Update worker + notifications + install flow | 7 | 1 day |
| 10 | Demo removal + cycles edit + stability fixes | — | 1–2 days |
| 11 | Regression suite + build + APK | all | 1 day |

Versioning: bump to `1.3.0` / versionCode 7; DB v9; backup format unchanged (new columns have defaults).

---

## 8. Verification matrix

| Area | How |
|---|---|
| Migration | v8 DB fixture → apply v9 → assert columns/defaults; existing tests unchanged |
| Audit sync | Fake backend + two simulated users; create/edit/submit/approve/delete/revision round-trip |
| Evidence | Upload path + storage path persisted; missing object handled without crash |
| Reports | Golden-file check for PDF text and XLSX cell values incl. total row |
| Downloads | Progress callbacks monotonic; cancel removes partial file |
| Auto-lock | Idle timer fires, every unlock method works, draft survives |
| Permissions | Fresh install path with each permission allowed/denied |
| DND | Emulator DND on; choice matrix Always/Once/Never |
| Updates | Manifest with higher versionCode → worker notification → install prompt |
| Regression | Login, CSP CRUD, reports, targets, follow-ups, backup/restore, exports, themes |

No APK will be published until the user asks; builds and test results will be reported with the actual output paths and counts.

---

## 9. Open decisions (need confirmation before coding)

1. **Supabase DDL**: the app cannot create tables. Either you run the SQL file in the SQL editor, or provide a service-role key/CI step (not recommended to embed a service role in the app).
2. **Evidence storage quota**: photos will consume Storage. Confirm we should compress to ~1600 px JPEG (≈250 KB) before upload.
3. **Auth for RLS**: audit rows need the auth user id; confirm supervisor accounts exist in Supabase Auth (they do for the current sync).
4. **Mandatory permissions**: confirm the app may be usable without camera (audits blocked, rest usable) — Google Play does not allow a hard block on non-essential permissions.
5. **Update cadence**: 6-hour worker is the Play-safe maximum-effort; if true instant push is required, an FCM sender is a separate deliverable.
6. **BC name source of truth**: per-CSP value (new) overrides the global admin default; confirm.

---

## 10. Explicit non-goals for this release

- No backend rewrite; existing tables/contracts stay compatible.
- No new UI framework or dependency (Compose + Material 3 only, WorkManager already present).
- No destructive DB migration; no automatic deletion of existing demo rows.
- No claim of "instant" update delivery without FCM.
- No fake download percentages: ETA is computed from measured bytes/pages only.

---

## 11. Implementation status — v1.3.0 build

### Completed in source
- Supabase audit sync client: `online/AuditSyncManager.kt`, wired through `CspMonitorApp` and `MainActivity`; push/pull for audits, sections, operators, revisions, findings, finding actions and evidence metadata; Storage upload/download for the private `audit-evidence` bucket; delete replay through `RemoteDeleteQueue`.
- Additive SQL migration: `supabase/2026_11_29_audit_sync.sql` (run this in the Supabase SQL editor before cloud audit sync can work).
- CSP BC name sync with a column probe, so the existing CSP sync is unaffected until the SQL is applied.
- Room v9: `remoteId` on evidence/actions, auto-lock and update/DND settings, `MIGRATION_8_9`, migration test. No destructive migration.
- Real download progress: `utils/DownloadTracker.kt`, animated `ui/components/DownloadProgressDialog.kt` mounted at the shell, byte-counted writes and a determinate notification in `utils/ReportDownloads.kt`.
- Real `.xlsx` writer in `ReportExportEngine` (no new dependency). CSP-wise parameter report now has CSP id, CSP name, selected parameters and a TOTAL row; PDF/Excel download buttons added.
- CSP audit workspace hero + count chips; expiring-documents card opens a full CSP document drill-down.
- Sign-in overlay animation; audit form scrolls to top on every section change.
- Auto-lock: configurable minutes in Settings, session-preserving `AppLockOverlay` with PIN, password and fingerprint.
- First-launch permission onboarding now runs before sign-in; DND choice modal (Always / Only this time / Never).
- First-login steps: admin BC name, fingerprint enrolment offer.
- Update check: reset-extraction fix for the rendered rentry page, on-resume check, 6-hour `UpdateCheckWorker` with notification; About/version bumped to 1.3.0 (versionCode 7).
- Hourly cycle times editable; duplicate time labels normalised.
- Demo-data entry points removed (existing demo rows are not deleted).

### Still requiring the user
1. Run `supabase/2026_11_29_audit_sync.sql` in the Supabase SQL editor.
2. Publish a 1.3.0 APK to the update manifest (`rentry.co/csp-monitor-updates-e47982`) after the build.
3. Device install/QA for camera, notifications, DND and biometric prompts cannot be executed from this Linux environment.
