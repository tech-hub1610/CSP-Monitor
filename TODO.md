# CSP Monitor — Master Implementation & Tracking TODO

**Project:** `CSP Monitor` (`com.cspmonitor.app`)  
**Subtitle:** CSP Daily Monitoring & Performance Management  
**Master Specification:** [CSP_Monitor_Master_Plan.md](./CSP_Monitor_Master_Plan.md)  
**Design System:** Emerald Luxe (Material 3, Deep Emerald `#065F46`, Soft Mint `#D1FAE5`, Deep Slate `#0F172A`, Crisp White `#FFFFFF`)  
**Iconography:** Official **Iconoir** & **Lucide** stroke vector icons (embedded offline as Compose `ImageVector`s in `AppIcons.kt`)

---

## Phase 0: Environment & Toolchain
- [x] Configure JDK 17 (`java-17-openjdk-arm64`), Gradle 8.9, Android SDK (`android-35`), and native `aarch64` build-tools (`aapt2` 35.0.2)
- [x] Fetch official `lucide-static` (v1.79.0) & `iconoir` (v7.12.2) SVG assets and generate native Jetpack Compose `ImageVector` icon library (`AppIcons.kt`, 68 icons)
- [x] Verify full Gradle + Compose + Room APK build on `aarch64` host

## Phase 1: Project Foundation, Theme, Auth & Shell
- [x] Create Gradle project structure (`settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, `AndroidManifest.xml`)
- [x] Implement Emerald Luxe Material 3 theme (`Color.kt`, `Type.kt`, `Theme.kt`) with tabular numerals and optional dark theme
- [x] Implement `AppIcons.kt` combining Iconoir & Lucide vector icons across all screens, tabs, quick actions, and metrics
- [x] Implement security & credential storage (`PinSecurityManager` using PBKDF2WithHmacSHA256 salted hashing + `EncryptedSharedPreferences`, optional `BiometricPrompt`)
- [x] Build Screen 1: **Splash Screen** (branding, DB initialization, auth routing)
- [x] Build Screen 2: **Login / Authentication Screen** (PIN setup on first launch or optional PIN/Biometric unlock)
- [x] Implement Main Navigation Shell: 5-tab Bottom Bar (**Dashboard**, **CSPs**, **Reports**, **Follow-ups**, **More**) + Screen 25: **More Menu** + floating Quick Entry action

## Phase 2: Offline-First Room Database & Repositories
- [x] Define 20 core Room Entities & Foreign Key Integrity (`ONE CSP ID = ONE CSP POINT`) in `Entities.kt`; 5 GPWS audit entities added in DB v5 (`AuditEntities.kt`)
- [x] Implement DAOs (`Daos.kt`) with `@Transaction` safety, Flow reactivity, and audit history
- [x] Implement `CspMonitorDatabase` with pre-populated default 9 parameters, 5 cycles, 14 quick remarks, 7 WhatsApp templates, and optional removable `DemoDataSeeder`
- [x] Implement `CspMonitorRepository`, `ReportCalculator`, `CspImportParser`, `BackupManager`, `ReportExportEngine`

## Phase 3: CSP Management (Screens 4–8)
- [x] Screen 4: **CSP Directory** (search by CSP ID, Name, Main KO, Sub KO, phone, branch; 10 filters; 5 sort options; 8 quick actions per CSP)
- [x] Screen 5 & 6: **Add CSP / Edit CSP** (unique CSP ID validation, Main KO, Branch & code, Sub KO Assigned Yes/No toggle dynamically managing 1–5 Sub KOs, Active/Inactive status)
- [x] Screen 7 & 8: **CSP Profile & Operator Management** (7 sections: Overview, Operators + `OperatorAssignmentEntity` historical timeline, Reports, Targets, Performance, Follow-ups, History)
- [x] **CSP CSV Import** (preview screen with valid/invalid/warning validation before confirmation)

## Phase 4: Daily Reports, Quick Entry & Quick Entry Queue (Screens 9–12)
- [x] Screen 9: **Quick Entry Reports** (fast CSP search, cycle & date memory, numeric keyboard traversal, zero/partial flags, remarks, Save Draft, Submit, Clear confirmation, Next CSP, duplicate protection)
- [x] Screen 10: **Quick Entry Queue** (Next Pending, Manual Select, Selected List queue modes; Recent/Pending/Queue strip; Submit -> Confirm -> Ready for next CSP; Exit Queue)
- [x] Screen 11: **Detailed Report Entry** (Main KO / Sub KO attribution, entered by, edit/correction with mandatory correction reason)
- [x] Screen 12: **Report History** (filters by date, CSP, cycle, status; Edit/Correct & `ReportEditHistoryEntity` audit trail)
- [x] **Reporting Mode Engine**: Cumulative (default) vs Incremental, reflected across Dashboard, Analytics, Targets, and Exports

## Phase 5: Hourly Monitoring, Targets & Follow-ups (Screens 13–17)
- [x] Screen 13: **Hourly Monitoring** (date & cycle selector, On-Time/Pending/Partial/Late/N/A compliance, cycle & deadline configuration)
- [x] Screen 14 & 15: **Target Management** (Individual/Selected/All CSPs, Daily/Weekly/Monthly, Copy Previous Day, Templates, Progress tracking, Target History)
- [x] Screen 16 & 17: **Follow-up Manager** (Today's/Pending/Completed/Overdue/Not Reachable/Escalated sections, contact person Main/Sub KO, 14 quick remarks, next follow-up scheduling)

## Phase 6: Dashboard, Analytics, Integrations, Exports, Backup & Settings (Screens 3, 18–24)
- [x] Screen 3: **Dashboard** (date-scoped header, 10 summary KPIs, 9-parameter breakdown, Canvas donut & bar charts, CSP ranking, pending CSP list with 6 quick actions, recent follow-ups)
- [x] Screen 18: **Analytics** (Daily/Weekly/Monthly views, branch/parameter/date filters, 5 ranking metrics, parameter bar chart)
- [x] **Phone & WhatsApp Integration** (native `ACTION_DIAL` and `https://wa.me/` chooser for Main KO/Sub KOs, variable substitution, optional follow-up prompt)
- [x] Screen 19: **Reports & Export** (10 report types; offline native `PdfDocument` PDF, CSV, Excel `.xls`; SAF Save & `FileProvider` Share)
- [x] Screen 20: **WhatsApp Templates** (CRUD + variable chips)
- [x] Screen 21: **Notifications** (channels, WorkManager periodic reminders, 8 alert toggles, test notification)
- [x] Screen 22: **Settings** (reporting mode, security PIN/biometrics, dark theme, parameter management, quick remarks, demo data toggle, activity logs)
- [x] Screen 23 & 24: **Backup & Restore** (SAF JSON snapshot, schema & FK integrity validation, preview, destructive confirmation)

## Phase 7: Testing, Verification & APK Deliverables
- [x] Unit tests (`CspPureJvmUnitTests` + `CspMonitorTestSuite` on Room SQLite) covering CSP uniqueness, 0–5 Sub KOs, operator history, cumulative/incremental math, duplicate protection, targets, follow-ups, CSV import, WhatsApp variables, exports, and backup/restore
- [x] Compile and verify signed Debug APK (`app-debug.apk` & `/sdcard/Download/CSP-Monitor-debug.apk`)

## Recent Feature & UX Updates (Completed)
- [x] **Dashboard Target Visibility:** Target Achievement KPIs, target/remaining/% columns, and target badges only display when targets are assigned to CSPs
- [x] **Hourly Reminders & 12-Hr AM/PM Clock:** AlarmManager + WorkManager hourly cycle reminders when enabled, default `06:30 PM` daily reminder, notification sound + sound test, and 12-hour `hh:mm a` (AM/PM) clock across all screens
- [x] **Status Bar Contrast:** Added dedicated status bar inset strip & `SystemBarStyle.dark` edge-to-edge configuration so mobile time, Wi-Fi, network, and battery remain clearly visible
- [x] **Quick Entry & Queue Enhancements:** Combined `INOP. REKYC` parameter; reporting cycle selector hidden unless hourly reporting is active; final report time `06:30 PM`; Call & WhatsApp section on Quick Entry; Last Report Saved, Unfiled Drafts, and inline Follow-up section with report taking; auto-update without correction remarks prompt; keyboard dismissal + modal summary (`Received` / `Pending`) redirecting to CSP Directory; pending-only shrinking Quick Entry Queue
- [x] **CSP & Report Deletion + Direct Call:** Delete CSP action on CSP Directory cards/profile, Delete Report action on reports, and direct `ACTION_CALL` (with `CALL_PHONE` runtime permission)
- [x] **Follow-up Deletion & Modification:** Fixed `FollowUpDao.deleteById`, added Edit Follow-up modal, and cascading Quick Remark rename across existing follow-ups
- [x] **Daily Sharing & Themes:** Editable daily text report template for WhatsApp group sharing, CSP-wise + selected-parameter-wise Excel (`.xls`) & PNG Table Image sharing, safe SAF/Downloads export/import/backup/restore crash fixes, 4 selectable themes (`Emerald Luxe`, `Royal Sapphire`, `Sovereign Slate & Gold`, `Teal Horizon`), and manual build script (`build-debug-apk.sh`)
- [x] **In-App Updates & Sign-Out Feedback:** Startup/manual update checks against a public manifest, SHA-256 verified APK download with progress, system installer handoff with unknown-sources guidance, `publish-update.sh` release publisher, an "App updates" entry in More/Settings, and an animated full-screen sign-out overlay with staged sync/close feedback

## GPWS Audit System — Phase 1 & 2 (Completed)
- [x] **Database v5:** `audits`, `audit_sections`, `audit_evidence`, `audit_operators`, `audit_revisions` with `MIGRATION_4_5` (no destructive migration; existing data untouched)
- [x] **Webapp parity:** the ten-step wizard mirrors `gpws_webapp/pages/new-audit.php`, `assets/js/audit-wizard.js` and `ajax/audit.php` — CSP info, seven banners, Main KO, per-Sub-KO verification, equipment, cash, feedback (max 5), eight fraud indicators, business snapshot, room photos
- [x] **Domain:** section schema with conditional remarks, section state JSON, progress calculation, validation, webapp cash rule, configurable risk engine (3+ S8 or 2+ auto-flagged S7 = HIGH)
- [x] **Repository:** CSP/Main KO/Sub KO snapshot creation, draft reuse, per-Sub-KO prefill, section saves, derived cash rolling/status persistence, evidence metadata, atomic submission, revision snapshots, activity logging
- [x] **Workspace:** New audit, drafts, submitted, history, summary KPIs, draft deletion with confirmation
- [x] **CSP selection:** active/CSP-scoped search, audit date selection, zero/one/many Sub KOs
- [x] **Audit form:** ten-step wizard, touch-friendly Yes/No, option chips, number/decimal/date controls with picker, dynamic Sub KO cards, five-entry customer feedback, eight fraud checkboxes, evidence attachment, optional GPS
- [x] **Preview & submission:** validation issue list with fix links, risk summary, confirmation dialog, duplicate-submission and post-submit edit protection
- [x] **CSP profile:** sixth **Audits** tab with current draft, last submission and audit history
- [x] **Backup:** format v2 includes audits; v1 backups still restore and preserve existing local audits; audit integrity validation
- [x] **Tests:** 27 new tests (domain 8, repository 13, migration 3, backup 3); full suite **41/41 passing** (14 existing regression tests unchanged)
- [x] **Docs:** `GPWS_AUDIT_IMPLEMENTATION.md` (webapp parity, architecture, schema, workflow, testing, limitations, Phase 3 plan)
- [x] **Build:** Debug APK v1.2.1 (versionCode 4) assembled and signature-verified at `app/build/outputs/apk/debug/app-debug.apk` (copied to `/sdcard/Download/CSP-Monitor-debug.apk`); published to the in-app update manifest and mirrors; installation not verified because `adb`/a device is unavailable
- [ ] **Limitations:** audits are local-only (no backend sync), evidence backup carries metadata not files, web per-field photos are section-level evidence on Android, and there is no review/correction UI yet

## CSP Audit System — v1.2.2 Refinements (Completed)
- [x] **Pre-audit gate:** Start audit now opens a selfie screen with "Is the CSP open or closed?" Yes/No dropdown; Yes requires a selfie, No requires remarks; then the form opens
- [x] **Admin BC name:** admin-only Settings card stores `auditBcName`, prefilled into new audit drafts
- [x] **Power backup:** single option set UPS / Inverter / N/A; duplicate `ups` field removed
- [x] **Banner photos:** each banner has its own optional photo strip; remarks mandatory on No
- [x] **Main KO / Sub KO photos:** per-field optional photo strips; remarks mandatory on No
- [x] **Equipment:** ATM renamed MATM; MATM and passbook-printer remarks mandatory for Yes and No
- [x] **Section 9 removed:** Business performance retired from the active nine-section schema (legacy rows preserved, hidden)
- [x] **Multi-colour forms:** per-step accent colours on headers, progress and chips inside Emerald Luxe
- [x] **Cash rolling:** received excess, paid excess, discrepancy and net difference displayed live alongside the cash status
- [x] **Submission animation:** full-screen staged "Validating → Uploading → Saving → Finalising" overlay after confirm
- [x] **Last audit on CSP cards:** directory cards show `Last audit: <date>` from the latest non-draft audit
- [x] **Reports & expiry:** new `audit_reports` screen with CSP-wise PDF download (images embedded) and Main KO / Sub KO document expiry tabs
- [x] **Admin review:** approve, reject with mandatory remarks, edit submitted audit (revision + log), save admin remarks, delete submitted audit (logged)
- [x] **Access control:** `CSP_AUDIT` and `CSP_AUDIT_REPORTS` service keys; admin can grant reports to supervisors
- [x] **Rename:** user-facing "GPWS audits" replaced with "CSP audits" across More, workspace and CSP profile
- [x] **Database v6:** additive `MIGRATION_5_6` (`auditBcName`, `fieldKey`, `adminRemarks`, `reviewedBy`, `reviewedAt`), no data loss
- [x] **Tests:** full suite **47/47 passing** (domain 8, repository 15, migration 4, backup 3, expiry 3, existing 14)
- [x] **Build:** Debug APK v1.2.2 (versionCode 5) at `app/build/outputs/apk/debug/app-debug.apk`, SHA-256 `b4b4ebc63d4943f41e085790b4aac58ec817a6971e7cbef4b11b18919baf9ba8`; published to the update manifest and mirrors
- [ ] **Limitation:** audit data and evidence images remain local-only (no backend audit sync); JSON backup stores evidence metadata, not the image files; per-field photos cover banners, Main KO and Sub KO; installation not verified because `adb`/a device is unavailable

## CSP Audit System — v1.2.3 Findings & Corrective Follow-ups (Completed)
- [x] **Findings:** raise a finding from a submitted audit without altering S8 observations; severity, assignee, due date and description
- [x] **Status lifecycle:** OPEN → IN_PROGRESS → RESOLVED → CLOSED with mandatory remarks before resolving/closing
- [x] **Action trail:** append-only `audit_finding_actions` (`OPENED`, `STATUS_*`, `FOLLOW_UP`) with actor and timestamp
- [x] **Findings screen:** CSP-scoped list, summary, status filters, update dialog, audit jump
- [x] **Audit detail:** findings card with Raise/Update; admin-only delete with confirmation
- [x] **Backups:** `formatVersion = 3` carries findings and actions; v1/v2 restore still works
- [x] **Database v7:** additive `MIGRATION_6_7` for `audit_findings` and `audit_finding_actions`
- [x] **Tests:** full suite **50/50 passing** (domain 8, repository 17, migration 5, backup 3, expiry 3, existing 14)
- [x] **Build:** Debug APK v1.2.3 (versionCode 6), SHA-256 `71063d0bddf4a7eebfefb7eced00b135de70f079cdfe4a31bfb8ead4f9a229f6`; published to the update manifest
- [ ] **Limitation:** findings are not yet embedded in the PDF audit report

## GPWS Audit System — Remaining / Future Phases 3–7
- [x] Phase 3: Review queue (Approve / Reject with remarks) and revision-based admin corrections
- [x] Phase 3: Findings and corrective follow-up lifecycle (admin edit/delete delivered)
- [x] Phase 3: Per-field evidence for banners, Main KO and Sub KO `fieldKey` photos
- [ ] Phase 4: Backend audit sync endpoints + evidence file upload (audits are local-only today)
- [x] Phase 5: Generated PDF audit report with embedded evidence and document expiry tracker
- [ ] Phase 6: Configurable policy (required evidence per section, thresholds, enabled sections)
- [ ] Phase 7: Instrumentation/Compose UI tests (camera capture and thumbnails delivered)

## Release & Update Operations
- **Update manifest:** `https://rentry.co/csp-monitor-updates-e47982` (edit code stored in `.publish/rentry-edit-code`)
- **Publish a release:** `bash publish-update.sh` — runs the build/tests, uploads to the mirrors, verifies the SHA-256, and rewrites the manifest
- **Mirrors:** Catbox (permanent) and Filebin (verified fallback; its link expires after ~6 days), tried in that order by the app
- **Rollout note:** builds up to v1.1.x do not contain the updater, so v1.2.0 must be installed once manually; later versions update in-app
- [ ] Move APK hosting to a permanent backend bucket (Supabase Storage or similar) once write access is available

## Future Enhancements (Optional Post-v1 Backlog)
- [ ] Configure release keystore (`signingConfigs.release`) and build signed Release APK (`assembleRelease`)
- [ ] Add Jetpack Compose UI instrumentation tests (`androidTest`) on a physical Android device / emulator
- [ ] Optional cloud/branch sync adapter if multi-supervisor sync is added in v2

---

## v1.3.0 — Audit cloud sync, downloads, security & updates

### Audit sync (Supabase)
- [x] `AuditSyncManager` pushes/pulls audits, sections, operators, revisions, findings, finding actions and evidence metadata
- [x] Evidence photos upload/download through the private `audit-evidence` Storage bucket
- [x] Deletes replay through `RemoteDeleteQueue` (audits soft-delete, findings/evidence/actions hard-delete)
- [x] CSP `bc_name` sync with backend column probe
- [ ] Run `supabase/2026_11_29_audit_sync.sql` in the Supabase SQL editor (required before cloud audit sync works)

### Downloads and reports
- [x] Real byte progress with percentage, size and ETA; animated global download modal
- [x] Determinate download notification
- [x] CSP-wise parameter report reduced to CSP ID, CSP name, selected parameters and a TOTAL row
- [x] Native `.xlsx` workbook writer (no new dependency) plus PDF download buttons

### Audit UI
- [x] Colored workspace hero with draft/submitted/high-risk counts
- [x] Expiring-documents card opens a full CSP document drill-down
- [x] Audit form scrolls to top on every section change

### Security and onboarding
- [x] Configurable auto-lock (5/10/15/30/60 min) in Settings
- [x] Session-preserving lock screen with PIN, password and fingerprint unlock animation
- [x] First-launch permission onboarding before sign-in
- [x] DND permission modal (Always / Only this time / Never)
- [x] First-login admin BC-name step and fingerprint enrolment offer
- [x] Sign-in animation matching the sign-out overlay

### Updates and housekeeping
- [x] Update manifest extraction fixed for the rendered rentry page (first article may not contain the JSON)
- [x] Update check on resume + 6-hour WorkManager worker with notification
- [x] Version 1.3.0 (versionCode 7)
- [x] Hourly cycle times editable; duplicate time labels normalised
- [x] Demo-data entry points removed (existing demo rows are not deleted)

### Known limitations
- Device install, camera, DND and biometric prompts cannot be executed in this build environment.
- Update delivery is launch/resume + 6-hour worker, not FCM push.
- Audit cloud sync remains unverified until the SQL migration is applied and the APK runs on a device.

### v1.3.0 download crash hardening (follow-up)
- [x] Stream PDF generation to a cache file instead of holding the whole PDF and a byte-array copy in RAM
- [x] `android:largeHeap="true"` for evidence-heavy report rendering
- [x] Evidence bitmaps sampled to 720 px and decoded as RGB_565 with a bounds guard
- [x] PDF page surfaces scale down automatically on low-heap devices; very low heaps render a text-only report
- [x] Pre-flight heap check returns a clear message instead of letting the process die
- [x] One fixed download notification id; stale "Downloading report" notifications are cleared at app start
