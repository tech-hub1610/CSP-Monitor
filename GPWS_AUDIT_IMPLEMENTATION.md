# CSP Audit System — Implementation (Phase 1 & 2)

**Project:** CSP Monitor (`com.cspmonitor.app`)  
**App version:** 1.2.3 (versionCode 6)  
**Database:** Room version 7 (migrated 4 → 5 → 6 → 7, non-destructive)  
**Scope delivered:** database-backed audit workspace, pre-audit gate, nine active audit sections, drafts, per-field evidence, preview, animated submission, risk classification, CSP profile integration, audit history, admin review/edit/delete, findings and corrective follow-ups, PDF audit reports, document expiry tracking, backup integration, tests.

The Android wizard mirrors the existing GPWS web application. The authoritative source is:

- `gpws_webapp/pages/new-audit.php` — ten wizard steps and field names
- `gpws_webapp/assets/js/audit-wizard.js` — Sub KO cards, feedback cards, cash calculation, limits
- `gpws_webapp/ajax/audit.php` — submission mapping, cash flag and risk rule

---

## 1. Architecture

The audit module is an additive package inside the existing application. CSP, operator, report, target, follow-up, authentication, theme, export and updater code paths were left intact.

```
com.cspmonitor.app.audit
  AuditConstants.kt      statuses, section codes, evidence types
  AuditModels.kt         section state, records, operator refs, policy, validation results
  AuditSchema.kt         nine active section definitions (legacy S9 retired), Sub KO fields,
                         feedback fields, fraud indicators, cash rules, conditional visibility
  AuditProgress.kt       per-section and overall completion
  AuditRiskEngine.kt     pure risk classification matching ajax/audit.php
  AuditValidator.kt      required fields, conditional remarks, dates, amounts, feedback, evidence

com.cspmonitor.app.data.db
  AuditEntities.kt       5 new Room entities + relation holders
  AuditDaos.kt           AuditDao (CRUD, relations, backup export/restore)
  CspMonitorDatabase.kt  version 7, audit entity registration, MIGRATION_4_5 + 5_6 + 6_7

com.cspmonitor.app.data.repository
  AuditRepository.kt     draft lifecycle, snapshots, section saves, evidence, submit, summary
  AuditSnapshotFactory.kt CSP/Main KO/Sub KO snapshot JSON

com.cspmonitor.app.ui.viewmodel
  AuditViewModel.kt      flows, draft creation, save, submit, delete, evidence, location

com.cspmonitor.app.ui.screens
  AuditWorkspaceScreens.kt  workspace, CSP selection, CSP profile audit section
  AuditStartScreen.kt       pre-audit gate: open/closed choice, remarks, selfie
  AuditFormScreen.kt        nine-step wizard, per-field photos, dynamic Sub KOs,
                             eight indicators, cash rolling/discrepancy, GPS
  AuditPreviewScreens.kt    preview, animated submission, detail, admin review/edit/delete
  AuditReportsScreen.kt     CSP-wise PDF reports and document-expiry tracker
  AuditFindingsScreen.kt    findings list, create/update dialogs, action trail
  AuditComponents.kt        chips, fields, multi-colour accents, thumbnails, evidence
```

UI code never touches Room directly. Composable state is local; all writes go through `AuditViewModel` → `AuditRepository`.

### Navigation routes

| Route | Screen |
|---|---|
| `audit_workspace` | Workspace with summary, drafts, submitted, history, reports entry |
| `audit_new` | CSP selection + audit date |
| `audit_start/{auditId}` | Pre-audit gate: open/closed, remarks, selfie |
| `audit_form/{auditId}?section={code}&adminEdit={bool}` | Nine-step form (admin edit supported) |
| `audit_preview/{auditId}` | Validation, preview, animated submit |
| `audit_detail/{auditId}` | Read-only audit, PDF report, admin review/edit/delete |
| `audit_reports` | Audit PDF downloads and document expiry |
| `audit_findings` | Findings and corrective follow-ups across audits |

Entry points: More → **GPWS audits**, and **Audits** tab in each CSP profile.

---

## 2. Database changes and migration

Room version 4 → 5. `MIGRATION_4_5` only creates new tables and indices. It does not alter, recreate or wipe existing tables.

### New tables

| Table | Purpose | Key relationships |
|---|---|---|
| `audits` | One audit header, status, risk, completion, snapshots, location | `cspId` indexed only — **no FK to `csp_points`** so deleting a CSP cannot erase audit history |
| `audit_sections` | Ten section payloads per audit (`dataJson`, completion, remarks) | FK `auditId` → `audits.id` CASCADE; unique (`auditId`, `sectionCode`) |
| `audit_evidence` | Evidence metadata (URI, name, type, timestamp) | FK `auditId` CASCADE |
| `audit_operators` | Operator snapshot and Sub KO verification anchors | FK `auditId` CASCADE; unique (`auditId`, `role`, `slotIndex`) |
| `audit_revisions` | Immutable revision snapshots | FK `auditId` CASCADE; unique (`auditId`, `revisionNumber`) |

Indices cover `cspId`, `status`, `auditDate`, unique `auditCode`, and the child lookup/unique keys. Schema export produced `app/schemas/com.cspmonitor.app.data.db.CspMonitorDatabase/5.json`.

**Why no foreign key to CSPs:** audit history must survive CSP deletion and historical snapshots must not change when the CSP profile or operator assignments change later. The audit stores `cspSnapshotJson`, `mainKoSnapshotJson`, `subKosSnapshotJson` and `operatorsSnapshotJson` at draft creation.

---

## 3. Data model

`AuditEntity` stores:

- audit ID, unique `auditCode`, `cspId`, audit date
- created/updated/submitted timestamps
- inspector name and user ID (when available)
- status (`DRAFT`, `SUBMITTED`; future review statuses supported as strings)
- completion percent, risk status, review status
- remarks, revision number
- CSP, Main KO, Sub KO and operator snapshots
- visit timestamp, latitude/longitude, location text

`AuditSectionState` is serialized JSON:

```json
{
  "answers": {
    "shop_ownership": "OWNED",
    "internet_type": "BROADBAND",
    "kyc": "NO",
    "kyc_remarks": "KYC pending",
    "op_1_name": "Sub KO One",
    "op_1_kyc": "YES",
    "total_cash_rolling": "1500.00",
    "cash_status": "RED FLAG",
    "proxy_biometric": "NO"
  },
  "remarks": "",
  "records": [
    {
      "id": "uuid",
      "type": "FEEDBACK",
      "values": {
        "customer_name": "Ramesh",
        "receipt_provided": "NO",
        "extra_charges": "YES"
      }
    }
  ]
}
```

Section 7 uses `records` for repeatable customer feedback (maximum five). Section 8 uses eight Yes/No answer keys, one per web checkbox. Section 6 stores the derived `total_cash_rolling`, `cash_status` and `cash_reason` alongside the entered amounts. JSON parsing is centralized in `AuditJson`.

Sub KO answers use `op_<slotIndex>_<field>` where `slotIndex` comes from the operator snapshot. This keeps the audit independent of the live CSP operator rows.

---

## 4. Audit workflow

1. **New audit** from the workspace or a CSP profile.
2. **Select CSP**: only active CSPs visible to the signed-in user are listed. The audit date defaults to today and can be changed before starting.
3. **Draft creation**:
   - an existing draft for that CSP is resumed instead of creating a duplicate;
   - CSP, Main KO, all active Sub KOs and all operator rows are snapshotted;
   - ten section rows are created;
   - defaults matching the web form are applied: shop ownership Owned, internet Broadband, connectivity Good, power/UPS No, all eight fraud indicators No, business counts 0, Sub KO name/contact prefilled from the snapshot;
   - revision 1 (`DRAFT_CREATED`) and an activity log entry are written.
4. **Step editing**: ten chips, per-step and overall progress; Previous/Next, Save Draft, Preview; moving between steps saves the current step.
5. **Evidence**: section-scoped attachments through the Android document picker; stored as content URI + metadata.
6. **Preview**: recomputes completion and validation, shows issues with a “Fix” link, all section summaries, indicators, cash status, feedback flags and risk.
7. **Submit**: confirmation dialog → transaction:
   - revalidates required fields, conditional remarks, dates, amounts, feedback entries and evidence;
   - sets `SUBMITTED`, submitted timestamp, completion, risk, review status;
   - writes revision 2 (`SUBMITTED`) and an activity log;
   - refuses a second submission.
8. **After submission**: edits, evidence changes and draft deletion are rejected by the repository. Viewing is read-only. Correction workflow is reserved for a later revision-based phase.

Drafts persist across app restarts because every section save is written to Room.

### Statuses

`DRAFT`, `SUBMITTED` are active. `PENDING_REVIEW`, `APPROVED`, `REJECTED`, `CORRECTION_REQUESTED` are defined and accepted by the data model without schema changes.

---

## 5. Sections (mirrored from `pages/new-audit.php`)

| # | Web step | Fields implemented |
|---|---|---|
| 1 | CSP information | CSP code/name/branch read-only, visit date, BC name, shop ownership (Owned/Rented/Shared), daily footfall, internet type (Mobile Hotspot/Broadband/Airfiber), connectivity (Excellent/Good/Average/Poor), power backup, UPS, auditor selfie, GPS, timestamp |
| 2 | Banner verification | CSP signage, service charges, Do & Don't, products, RuPay, Aadhaar link, SSS — each Yes/No with optional photo |
| 3 | Main KO verification | ID card, dressed well, KYC, agreement + expiry, PCC, room rent + expiry, trade licence + expiry, insurance + expiry, IIBF; remarks required when the answer is No |
| 4 | Sub KO verification | one card per active Sub KO: name, contact, KYC, agreement + expiry, ID card, PCC + valid-until; remarks required when the answer is No |
| 5 | Equipment & infrastructure | speaker, CCTV, ATM, inverter, passbook printer (Yes/No + mandatory remarks when No + commitment date); three required photos (device setup, CCTV, counter) |
| 6 | Cash verification | opening cash, current account balance, closing balance, physical cash, cash received, cash paid, auto total rolling, less-deposits flag, locker, cash exposed, safe storage, dual lock, remarks, cash drawer photo |
| 7 | Customer feedback | up to five entries: customer name, contact, feedback, receipt provided Yes/No, extra charges Yes/No; auto-flag when extra charges Yes or receipt No |
| 8 | Fraud monitoring & AML | eight checkboxes: proxy biometric, multiple Aadhaar, illegal charges, forced transactions, customer complaints, suspicious withdrawals, fake customer, unauthorized person; additional remarks |
| 9 | Business performance | account opening, JJBY, SBY, APY, ReKYC done, inoperative ReKYC (numeric, independent of daily reports) |
| 10 | Room photos | multiple room/counter photos |

Section 4 is generated from the audit's operator snapshot. Zero Sub KOs → section marked N/A; one or many are supported; no new Sub KO master data is created. Unlike the web count selector, Android preloads every active Sub KO, as required by the integration brief.

### Validation and completion

- Required fields per section must be answered before submission.
- Conditional remarks are mandatory when the related answer is No (Main KO, Sub KO, equipment).
- Choice fields accept only `YES/NO`, `YES/NO/NA`, `PASS/FAIL/NA` or the declared options.
- Numeric fields accept whole numbers ≥ 0; cash fields accept non-negative amounts.
- Date fields (agreement/room-rent/trade/insurance expiry, PCC valid-until, commitments) must be valid `YYYY-MM-DD`.
- Section 1 requires at least one visitor/selfie evidence item.
- Section 5 requires at least three equipment photos.
- Section 7 allows at most five entries; each entry needs a customer name and both Yes/No answers.
- Drafts can be saved incomplete.
- Section completion = required fields answered; N/A sections are 100% complete. Overall completion is the average of the ten sections.

---

## 6. Risk engine

Pure function `AuditRiskEngine.evaluate(...)` mirrors `ajax/audit.php`:

- **HIGH** — 3+ Section 8 indicators selected, or 2+ Section 7 entries auto-flagged.
- **MEDIUM** — at least one indicator or flagged feedback entry, below HIGH thresholds.
- **LOW** — none.

Section 7 auto-flags an entry when `extra_charges == YES` or `receipt_provided == NO`. Thresholds live in `AuditRiskRules` and can be revised in one place. The UI displays a notice that indicators are observations, not proof of fraud, and that review determines findings.

---

## 7. Cash rule

`AuditCash.summary(answers)` mirrors `audit-wizard.js`:

- total cash rolling = closing balance + physical cash;
- **FRAUD ACTIVITY** when both cash received and cash paid exceed the rolling total;
- **RED FLAG** when either one exceeds it;
- **NORMAL** otherwise.

The summary is shown live in step 6 and persisted as `total_cash_rolling`, `cash_status` and `cash_reason`. Cash status does not alter the risk level; review decides any finding.

---

## 8. Evidence handling

- Android `OpenDocument` (SAF) — no new dependency.
- `takePersistableUriPermission` is attempted; failures are ignored safely.
- Stored: URI string, display name, MIME/size metadata, evidence type, section, description, capture time.
- No large images are copied or duplicated into the database.
- Missing or revoked URIs never crash the UI; they render as text references.
- Evidence is section-scoped and shown in the form, preview and detail.
- Backup carries metadata only, not file bytes. Document picker URIs are device-specific.

---

## 9. Backup, restore and sync

- Backup payload upgraded to `formatVersion = 3` with `audits`, `auditSections`, `auditEvidence`, `auditOperators`, `auditRevisions`, `auditFindings`, `auditFindingActions`.
- Version 1 and 2 backups still validate and restore; existing local audits are preserved when restoring a v1 payload.
- Version 2/3 restore clears and re-inserts audit tables inside the existing transaction, after CSP/report data. Findings are inserted only for v3 payloads.
- Validation rejects duplicate audit/finding IDs, duplicate audit codes, and child rows referencing missing parents.
- Restore preview now shows the audit count (`findingCount` is also available).

**Sync:** audit data is **local only**. No `RemoteSyncManager` endpoint or backend contract was invented or modified. The tables carry stable IDs, timestamps, statuses and revision numbers so a future backend sync can be added. Required backend work is listed under Phase 3.

---

## 10. CSP profile integration

`CspProfileScreen` keeps its five existing tabs and gains a sixth **Audits** tab. It reuses the existing CSP ID and shows:

- current draft (Resume) or Start GPWS audit;
- last submitted date/risk;
- the five most recent audits with status, risk and completion.

Starting from the profile creates/resumes the CSP's draft through `AuditRepository`.

---

## 11. Tests

New tests:

- `AuditDomainTest` (8): risk thresholds (including receipt-only auto-flag), zero/one/five Sub KO progress, complete validation + selfie/equipment evidence, conditional remarks for Main KO/Sub KO/equipment, feedback validation, numeric validation, cash summary rules, JSON round-trip.
- `AuditRepositoryTest` (13): snapshots and draft reuse, Sub KO prefill, reopen persistence, zero Sub KO N/A, validation + submit + duplicate protection + post-submit edit/delete rejection, historical snapshot stability after CSP rename, draft deletion + activity log, history flow, high-risk submission, cash rolling/status persistence, inactive CSP rejection, evidence metadata/removal, preview without writes, audit-level remarks draft/read-only behavior.
- `AuditMigrationTest` (3): `MIGRATION_4_5` against SQLite preserving existing table data, creating audit tables/indices/FK, rejecting orphan child rows; full v4 schema built from `4.json` then migrated with CSP and activity-log rows preserved; Room v5 opens and persists an audit row.
- `AuditBackupTest` (3): v2 round-trip restore, v1 compatibility preserving local audits, corrupted audit reference rejection.

Existing regression tests remain unchanged.

Commands:

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-arm64
export ANDROID_HOME=/opt/android-sdk
gradle testDebugUnitTest
bash ./build-debug-apk.sh
```

---

## 11a. Findings and corrective follow-ups (v1.2.3)

Indicators in section 8 are observations. A **finding** is a deliberate reviewed
outcome that requires corrective action. The distinction is preserved in data:
raising a finding never rewrites the audit's S8 answers.

### Data model
- `audit_findings` — `findingCode`, `auditId`, `cspId`, `sectionCode`, `sourceKey`,
  `title`, `description`, `severity`, `status`, `assignedTo`, `dueDate`,
  `openedBy/openedAt`, `updatedAt`, `closedAt`, `closureRemarks`.
- `audit_finding_actions` — append-only trail (`OPENED`, `STATUS_*`, `FOLLOW_UP`)
  with actor, remarks and timestamp.
- Both tables cascade from `audits`, so deleting an audit removes its findings
  inside the same transaction.

### Lifecycle
`OPEN → IN_PROGRESS → RESOLVED → CLOSED`. Resolving or closing **requires remarks**.
A follow-up note can be added without changing status.

### UI
- **Findings** screen (`audit_findings`) lists findings scoped to the supervisor's
  assigned CSPs, with All/Open/In progress/Resolved/Closed/Active filters, a
  summary card and per-finding Update/Audit actions.
- Submitted audit detail shows the findings for that audit and a **Raise** action.
- The update dialog shows the action trail, status chips, remarks, and an
  admin-only delete with confirmation.
- Every create/status/follow-up/delete writes an activity-log row.

### Migration 6 → 7
Adds `audit_findings` and `audit_finding_actions` with indices and foreign keys.
No existing table or row is modified.

### Tests
- Findings require a submitted audit.
- Create, resolve (remarks required), follow-up and delete.
- Cascade delete when the parent audit is removed.
- Backup/restore `formatVersion = 3` includes findings and actions.
- `migration6to7_createsFindingsTables_andPreservesAudits`.

---

## 12. Build and release (v1.2.3)

- Debug APK: `app/build/outputs/apk/debug/app-debug.apk`
- Downloaded copy: `/sdcard/Download/CSP-Monitor-debug.apk`
- Built by `build-debug-apk.sh` (unit tests + assemble + signature verification + copy).
- Version: **1.2.3 (versionCode 6)**, size 17,816,510 bytes, SHA-256 `71063d0bddf4a7eebfefb7eced00b135de70f079cdfe4a31bfb8ead4f9a229f6`.
- Tests: **50/50 passing** (`testDebugUnitTest`).
- Sources: `/sdcard/Download/CSP-Monitor-source-1.2.3-gpws-audit.zip`.
- Published through `publish-update.sh`; manifest at `https://rentry.co/csp-monitor-updates-e47982` with verified mirrors:
  - `https://filebin.net/csp-monitor-b510e8a5/CSP-Monitor-1.2.3.bin`
  - `https://files.catbox.moe/z90t5n.apk`
- Both mirrors were downloaded independently and matched the APK SHA-256.

Installation was **not** verified because this environment has no `adb`/device connection.

---

## 13. Known limitations

1. Audit records and evidence remain **local-only**; there is no backend audit sync endpoint.
2. JSON backups carry evidence **metadata**, not image bytes. `content://` grants can expire after a reinstall or on another device.
3. Per-field photo strips cover **banners, Main KO and Sub KO**. Other sections attach evidence at section level.
4. Admin **approve / reject / edit / delete** and **findings/corrective follow-ups** are implemented. A separate pending-review queue and a supervisor-facing correction-request flow are not.
5. Admin edits create revisions and activity-log rows; a full revision diff viewer is not implemented.
6. Findings are not yet embedded in the generated PDF report; they are visible in the app and included in backups.
6. GPS uses last-known location only and is optional.
7. PDF reports embed evidence that is still readable at export time; missing files are listed instead of failing the export.
8. No Compose instrumentation tests; domain, repository, migration, expiry and backup behaviour are covered by JVM tests.
9. Migrations were verified by building the v4/v5 schemas from exported JSON and applying the migrations on SQLite. They were not exercised by installing over a real on-device database.

---

## 14. Phase 3 plan (remaining)

1. **Findings in reports** — include findings and the action trail in the PDF export and a finding cover sheet.
2. **Auditor assignment and workload** — assign supervisors per branch/CSP and drive the audit workspace from assignments.
3. **Backend audit sync** — define audit endpoints, push/pull with revision conflict handling, and upload evidence files to private storage.
4. **Evidence file backup** — copy captured files into `filesDir/audit_evidence` archives so restores keep photos.
5. **Pending-review queue** — a dedicated admin queue for submitted audits plus a supervisor correction-request workflow.
6. **Configurable policy** — required evidence per section, section enablement, risk thresholds and enabled performance fields from settings.
7. **Instrumentation tests** — Compose navigation and form smoke tests on an emulator/device.

---

## 15. v1.2.2 refinements (current build)

### Pre-audit gate
`AuditStartScreen` runs before the form. It records `csp_opened` (YES/NO) and
`csp_opening_remarks`. Rules:

- **Yes (open):** auditor selfie is mandatory (`evidence.fieldKey = "selfie"` in S1); remarks optional.
- **No (closed):** remarks are mandatory; selfie optional.
- The gate cannot be skipped; the draft is created first, then the gate, then the form.

### Section changes
- CSP information **power backup** is a single option set: **UPS / Inverter / N/A**. The duplicate standalone `ups` field was removed.
- Banner section: every banner has a remarks field that is mandatory on **No**; each banner has its own optional photo strip.
- Main KO and Sub KO: remarks are mandatory on **No**; each Yes/No or date field has its own optional photo strip.
- Equipment: **ATM renamed MATM**; MATM and passbook-printer remarks are mandatory for both Yes and No.
- **Business performance (S9) removed** from the active schema. Legacy S9 rows from v1.2.1 are preserved untouched but no longer rendered. Room photos remain code `S10` so old evidence keeps working.
- Cash section shows total cash rolling, received excess, paid excess, **discrepancy** and net difference (received − paid), plus an alert reason.

### Colour system
Each step has its own accent (emerald, blue, indigo, violet, teal, rose, cyan, red, amber) used on the step header, progress row and section chips, without changing the Emerald Luxe theme.

### Submission feedback
After confirmation, a full-screen overlay animates through *Validating sections → Uploading evidence → Saving audit snapshot → Finalising submission* and holds for at least ~1.7 s before showing success.

### Admin workflow
- Admin-only **Audit defaults** card in Settings sets `AppSettingsEntity.auditBcName`, prefilled into new drafts.
- Admins can **approve** or **reject** (remarks mandatory on reject), **edit** a submitted audit (`allowLockedEdit`), save **administrator remarks**, and **delete** a submitted audit. Each action writes an activity log row and an `AuditRevisionEntity` (`ADMIN_*`, `ADMIN_EDIT`).
- Supervisors cannot edit submitted audits; the repository rejects it.

### Reports and document expiry
- `AuditReportExporter` generates a native PDF (PdfDocument): CSP/audit metadata, every section with answers and flags, cash rolling summary, evidence thumbnails embedded from `content://`/`file://`, admin remarks and signature lines. Missing files are listed, not fatal.
- `AuditReportsScreen` lists finished audits with a per-audit **Download PDF** action (SAF `CreateDocument`) and tabs to **Expiring documents**.
- `AuditExpiryTracker` derives Main KO (`agreement_expiry`, `room_rent_expiry`, `trade_expiry`, `insurance_expiry`) and Sub KO (`agreement_expiry`, `pcc_valid`) dates from the latest submitted audit per CSP, classifying Expired / Due soon (≤30 days) / Upcoming (≤90 days) / Valid.
- Access is controlled by the new `ServiceKey.CSP_AUDIT_REPORTS` (admin grants it to supervisors); `ServiceKey.CSP_AUDIT` gates the workspace.

### CSP directory
Directory cards now show **Last audit: <date>** from the latest non-draft audit per CSP (`CspMonitorViewModel.latestAuditDates`).

### Migration 5 → 6
```sql
ALTER TABLE app_settings ADD COLUMN auditBcName TEXT NOT NULL DEFAULT '';
ALTER TABLE audit_evidence ADD COLUMN fieldKey TEXT NOT NULL DEFAULT '';
ALTER TABLE audits ADD COLUMN adminRemarks TEXT NOT NULL DEFAULT '';
ALTER TABLE audits ADD COLUMN reviewedBy TEXT NOT NULL DEFAULT '';
ALTER TABLE audits ADD COLUMN reviewedAt INTEGER;
```
No table is recreated and no row is deleted. New columns default safely, so v1.2.1 backups restore unchanged.

### Tests added in 1.2.2
- `selfieRule_requiresSelfieWhenOpen_andRemarksWhenClosed`
- `adminReview_editAndDelete_areRecordedInHistory`
- `migration5to6_addsAuditColumns_withoutTouchingExistingAudits`
- `AuditExpiryTrackerTest` (latest-per-CSP selection, expired/due-soon/upcoming/valid windows, invalid dates skipped)
- Cash discrepancy/excess assertions

Full suite: **47/47 passing**.
- Existing submission, draft, snapshot, risk, expiry-covered domain and backup tests updated to the nine-section schema.
