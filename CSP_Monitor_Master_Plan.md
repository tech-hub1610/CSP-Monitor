# CSP Monitor — CSP Daily Monitoring & Performance Management

## Project Objective
Build a complete, functional, native Android application named **CSP Monitor** for CSP daily monitoring, banking business performance management, report collection, target management, follow-ups, analytics and operational monitoring. The application must be a real, installable Android APK—not a UI-only prototype.

## 1. Technology Stack
- Kotlin
- Jetpack Compose
- Material Design 3
- Android Studio / Gradle
- Room Database (SQLite)
- Kotlin Coroutines and Flow
- ViewModel
- Navigation Compose
- Android notification system
- Native Android phone and WhatsApp integration
- PDF generation, CSV export, Excel-compatible export
- Android Storage Access Framework for backup and restore

**Restrictions:** Native Android app only. No WebView, HTML/web app, PHP, Node.js, mandatory server, cloud API or internet dependency. Core functionality must work offline.

## 2. App Name and Design System
**Name:** CSP Monitor  
**Subtitle:** CSP Daily Monitoring & Performance Management  
**Design:** Emerald Luxe—premium banking-style light theme with deep emerald primary accents, soft mint accents, white and soft-neutral surfaces, deep slate typography, restrained semantic status colors, Material 3, smooth transitions, touch-friendly controls, compact but readable layouts and professional data visualization.

Avoid generic CRUD/admin-template styling, excessive gradients, oversized cards, unnecessary animations, desktop-style layouts on mobile and empty placeholder screens.

## 3. Core Business Structure
**Critical rule: ONE CSP ID = ONE CSP POINT.** Each CSP point has a unique CSP ID, CSP Name (Main KO/owner), branch, branch code, contact number, zero to five Sub KOs/operators, reports, targets, follow-ups and performance history.

Main KO and Sub KOs are operators associated with the same CSP point—not separate CSP IDs. All reporting, performance calculations, targets, follow-ups and analytics are associated with the CSP ID. Operator changes must preserve historical assignments.

## 4. Main Navigation
Bottom navigation:
1. Dashboard
2. CSPs
3. Reports
4. Follow-ups
5. More

More menu:
- Hourly Monitoring
- Targets
- Analytics
- Reports & Export
- Report History
- Notifications
- WhatsApp Templates
- Settings
- Backup & Restore
- About

## 5. Dashboard
Create a professional, data-rich but compact dashboard.

**Header:** App title, current date, selected reporting date, notification shortcut and refresh action. Reporting date defaults to today.

**Summary cards:** Total Active CSPs, Reports Received, Reports Pending, Partial Reports, Late Reports and Follow-ups Required. Additional indicators: Target Achievers, Target Pending, Inactive CSPs and Corrections Required.

**Parameters:** PMJJBY, PMSBY, APY, JDY, INOP, REKYC, QR REKYC, INOP REKYC BR. SUBMIT and WHATSAPP BANKING. For each show total achievement, assigned target, remaining target and achievement percentage.

Include pending CSP monitoring, recent follow-ups, reporting progress chart, parameter-wise chart, target-versus-achievement chart, CSP ranking and pending report breakdown.

Pending CSP list fields: CSP ID, CSP Name, Branch, Main KO, report status and target status. Quick actions: Call, WhatsApp, Quick Report, Detailed Report, Follow-up and View Profile.

The Dashboard must show aggregate information for the selected reporting date and must not silently change the report scope.

## 6. Quick Entry Reports
This is one of the highest-priority features. Make it fast and mobile-friendly for collecting daily reports from multiple CSPs.

Accessible from Dashboard, CSP Directory, CSP Profile, Reports and an appropriate floating action button.

**CSP selection:** Search by CSP ID, CSP Name, Main KO, Branch or contact number. Automatically populate CSP ID, CSP Name, Main KO and Branch.

**Fields:** Report date, reporting cycle, PMJJBY, PMSBY, APY, JDY, INOP, REKYC, QR REKYC, INOP REKYC BR. SUBMIT, WHATSAPP BANKING and remarks.

**Cycles:** Morning, configured hourly cycle, Final and Custom cycle.

Requirements: compact numeric entry, numeric keyboard, easy field navigation, touch-friendly inputs, zero values, partial reports where permitted, optional remarks, Save Draft, Submit Report, Clear Form with confirmation, Next CSP, previous submission status, duplicate report protection, validation, submission confirmation, remember date/cycle where appropriate and preserve unfinished drafts.

After submission, allow immediate next CSP selection.

## 7. Quick Entry Queue
Implement a dedicated Quick Entry Queue:
1. Select CSP.
2. Enter report values.
3. Submit report.
4. Confirm submission.
5. Return to CSP selection.
6. Select next CSP.
7. Enter report.
8. Submit and repeat without returning to Dashboard.

Queue modes: Manual CSP selection, Next Pending CSP and Selected CSP queue where practical.

Queue features: Recent submitted CSPs, pending CSPs, submitted CSPs, search, duplicate prevention, correction workflow, cycle consistency, confirmation, draft preservation, exit queue and next-pending shortcut.

After a successful submission, the interface should be ready for the next CSP. Prioritize speed, accuracy and minimal navigation.

## 8. Detailed Report Entry
Separate detailed entry workflow with CSP ID, CSP Name, Main KO, Sub KO attribution where applicable, branch, report date, reporting cycle, submission time, parameter values, remarks and entered by.

Features: draft, submit, edit, correction, validation, zero reports, partial reports, timestamps, attribution and revision history.

## 9. Reporting Modes
**Cumulative reporting (default):** Each cycle represents total accumulated achievement up to that time. Example: 12 PM = 2, 3 PM = 5, 6:30 PM = 8; final total is 8, not 15.

**Incremental reporting:** Each cycle represents only new business since the previous cycle.

Calculations must respect the selected reporting mode. Make the mode configurable.

## 10. CSP Directory
Display CSP ID, CSP Name, Main KO, Branch, contact number, Sub KO summary, active/inactive status, today's report status and target status.

Search by CSP ID, CSP Name, Main KO, Sub KO, phone or branch.

Filters: All, Active, Inactive, Submitted, Pending, Partial, Late, Follow-up Required, Target Achieved and Target Not Achieved.

Sorting: CSP ID, Name, Branch, reporting status and target status.

Actions: Call, WhatsApp, Quick Report, Detailed Report, Follow-up, View Profile, Edit CSP and Assign Target.

## 11. CSP Profile Management
Add/Edit fields: CSP ID, CSP Name (Main KO/owner), contact number, branch, branch code, Sub KO Assigned (Yes/No), CSP status (Active/Inactive) and remarks.

If Sub KO Assigned is No, hide Sub KO fields. If Yes, allow one to five Sub KOs, dynamically generating Name and Contact Number fields.

Features: Add, edit, deactivate, reactivate, operator management, historical operator assignments, report history, target history, follow-up history and performance history. Do not permanently delete CSP records by default.

Profile sections: Overview, Operators, Reports, Targets, Performance, Follow-ups and History.

## 12. Hourly Monitoring
Configurable cycles, for example 11:00 AM, 12:00 PM, 2:00 PM, 4:00 PM and 6:30 PM Final. Final reporting deadline configurable; default 6:30 PM.

Show selected date, cycle, CSP list, submitted, pending, partial, late, not applicable, on-time status and late reporting compliance.

Features: configure slots, enable/disable slots, mandatory/optional cycles, designate final cycle and reminders. Use a compact mobile-friendly monitoring layout.

## 13. Target Management
Target assignment options: individual CSP, selected CSPs, all CSPs, optional CSP groups, daily and weekly/monthly where appropriate; parameter-wise targets.

Features: assign targets to all/selected/individual CSPs, copy previous day's targets, reuse templates and configure parameters.

Assignment form: date, assignment type, CSP selection, parameter, target value and remarks.

Monitoring: target, achieved, remaining and percentage. Statuses: Achieved, In Progress, Not Achieved and No Target.

History: date, CSP, parameter, target, achievement, percentage, assigned by and modification history.

## 14. Follow-up Manager
Sections: Today's Follow-ups, Pending, Completed, Overdue, Not Reachable and Escalated.

Form: CSP ID, CSP Name, contact person (Main KO or Sub KO), contact method, date, time, quick remark, detailed remark, status, next follow-up date/time and recorded by.

Contact methods: Phone, WhatsApp, In-person and Other.

Quick remarks:
- Report Awaited
- Target Reminder Given
- CSP Not Reachable
- CSP Busy
- Will Submit Shortly
- Report Received After Follow-up
- Target Achieved
- Target Pending
- Training/Guidance Provided
- Data Correction Required
- Re-KYC Reminder Given
- QR Re-KYC Reminder Given
- INOP Reminder Given
- Other

Statuses: Pending, Completed, Follow-up Later, Not Reachable and Escalated.

Features: history, next follow-up scheduling, reminder notifications and quick follow-up from Dashboard, Directory, Profile, Pending Reports and Target Monitoring.

## 15. Phone and WhatsApp Integration
Use native Android intents for phone calls and WhatsApp chat opening. Allow selection of Main KO or Sub KO.

Configurable templates: Daily Report Reminder, Pending Report Reminder, Target Reminder, Re-KYC Reminder, QR Re-KYC Reminder, General Message and Custom Template.

Support variables where practical: CSP Name, CSP ID, Date, Reporting Deadline, Pending Target and Parameter.

Do not falsely report a message as sent or delivered merely because WhatsApp opened. Optionally prompt to record a follow-up after opening a call or WhatsApp contact.

## 16. Analytics
Daily, weekly and monthly analytics for total business, parameter-wise business, CSP-wise business, target performance, reporting compliance, pending/late reports, follow-ups, trends, rankings and consistency.

Rank CSPs by total achievement, individual parameter, target achievement, reporting punctuality and consistency.

Filters: date range, CSP, branch, parameter and target status.

Provide daily/weekly/monthly CSP performance, parameter-wise performance, target achievement, reporting compliance, follow-up history and operator history.

## 17. Reports and Export
Report types: Daily, Weekly, Monthly, CSP Performance, Target Achievement, Reporting Compliance, Parameter Analysis, Follow-up Report, CSP Directory and Report History.

Formats: PDF, CSV, Excel-compatible and print-friendly reports.

Filters: date range, CSP, branch, parameter, reporting status and target status.

PDF: professional banking-style formatting, title, date range, CSP details where applicable, summary, totals, targets, achievements, percentages, tables and parameter breakdown.

CSV: clean headers and structured data compatible with spreadsheet applications. Export must work offline.

## 18. Report History
Filters: date, CSP ID, CSP Name, reporting cycle, submitted, partial and late.

Display CSP, date, cycle, submission time, parameter values, report status, attribution and remarks.

Features: view, edit/correct where authorized, revision history, correction reason, original and updated values, modification date/time and recorded by. Never silently overwrite important history.

## 19. Notifications
Native Android notifications for pending report reminders, reporting deadline, final reminder, hourly reminder, follow-up reminder, overdue follow-up, target reminder and backup reminder.

Settings: enable/disable, reporting reminders, follow-up reminders, daily summary, backup reminders and reminder time. Use appropriate Android scheduling APIs and respect platform restrictions.

## 20. Settings
- CSP management: add, edit, import, export, activate, deactivate and operator management.
- Report parameters: add, rename, reorder, enable and disable.
- Reporting schedule: cycles, slots, final deadline and reminders.
- Targets: templates and default targets.
- Follow-ups: quick remarks, statuses and contact methods.
- WhatsApp: template add/edit/delete/enable/disable.
- App settings: theme, date format, PIN, biometrics, notifications and display preferences.
- Data management: backup, restore, import and export.
- About: app name, version and developer information.

## 21. CSP Import
Support CSV and spreadsheet-compatible files where practical.

Fields: CSP ID, CSP Name, Main KO contact, branch, branch code, Sub KO names and Sub KO contacts. Support multiple Sub KOs using a sensible import structure.

Validate duplicate CSP IDs, missing fields, invalid phone numbers, duplicate records, invalid values and data consistency.

Before importing, display preview, valid records, invalid records and warnings, then allow confirmation.

## 22. Database Architecture
Use Room and SQLite.

Suggested entities: CSP Points, CSP Operators, Operator Assignments, Branches, Report Parameters, Daily Reports, Daily Report Values, Report Cycles, CSP Targets, Target Values, Follow-ups, Follow-up Remarks, WhatsApp Templates, App Settings, Activity Logs, Report Edit History, Notification Settings and Backup Metadata.

Integrity requirements: unique CSP ID, Main KO/Sub KO linked to CSP, reports/targets/follow-ups linked to CSP ID, historical operator assignments preserved, report revisions preserved, deactivation instead of permanent deletion, configurable cycles and parameters, transaction-safe operations and foreign-key validation.

## 23. Offline-First Architecture
Completely offline functionality must include CSP Directory, CSP Profile, Operator Management, Daily Reports, Quick Entry Reports, Quick Entry Queue, Report History, Hourly Monitoring, Targets, Follow-ups, Analytics, PDF Export, CSV Export, Backup, Restore and Settings.

No mandatory server, cloud or API. An optional future sync architecture may be considered but is not required for version 1.

## 24. Backup and Restore
Use Android Storage Access Framework.

Backup: create, save, share and select destination.

Restore: select backup, preview where feasible, validate, confirm and restore safely.

Include CSPs, operators, historical assignments, reports, report history, targets, follow-ups, settings, reporting cycles, templates and logs where applicable.

Protect against accidental destructive restoration and validate backup integrity.

## 25. Security
Implement secure credential storage, PIN/password protection, optional biometric authentication, database integrity, validation, duplicate report protection, revision history, activity logging, safe backup/restore, destructive-action confirmation, error handling, transaction-safe database operations and no plaintext password storage.

## 26. UI/UX Requirements
Designed specifically for Android smartphones using Material 3 and Emerald Luxe. Use native interactions, touch-friendly buttons, compact forms, readable typography, consistent spacing, professional banking aesthetic, smooth navigation, accessibility and responsive layouts.

Screens:
1. Splash Screen
2. Login/Authentication Screen
3. Dashboard
4. CSP Directory
5. Add CSP
6. Edit CSP
7. CSP Profile
8. Operator Management
9. Quick Entry Reports
10. Quick Entry Queue
11. Detailed Report Entry
12. Report History
13. Hourly Monitoring
14. Target Assignment
15. Target Progress
16. Follow-up Entry
17. Follow-up History
18. Analytics
19. Reports & Export
20. WhatsApp Templates
21. Notifications
22. Settings
23. Backup
24. Restore
25. More Menu

Do not leave screens as empty placeholders.

## 27. Development Phases
1. **Foundation:** Android project setup, Kotlin, Compose, Material 3, navigation, theme, app shell, splash and authentication.
2. **Database:** Room entities, DAOs, database, repositories, ViewModels and validation.
3. **CSP Management:** Directory, profiles, add/edit, Main KO, dynamic Sub KOs, branches and assignment history.
4. **Daily Reports:** Parameters, detailed form, draft, submit, edit, history and validation.
5. **Quick Entry:** CSP selection/search, parameter inputs, submission, drafts, queue, next pending, confirmation and duplicate prevention.
6. **Hourly Monitoring:** Reporting cycles, configuration, status monitor and deadlines.
7. **Targets:** Individual, selected and all CSP targets, templates and calculations.
8. **Follow-ups:** Form, quick remarks, contact person, statuses, next follow-up and history.
9. **Dashboard:** Summary cards, performance, pending reports, follow-ups and charts.
10. **Analytics:** Daily, weekly, monthly, parameter-wise, rankings and targets.
11. **Phone and WhatsApp:** Integration, templates and follow-up integration.
12. **Notifications:** Report, follow-up, target and backup reminders.
13. **Reports and Export:** PDF, CSV, Excel-compatible export and filters.
14. **Backup and Restore:** Backup, SAF, restore and validation.
15. **Settings:** Parameters, reporting schedule, follow-ups, WhatsApp and preferences.
16. **Testing and Finalization:** UI, database, reports, Quick Entry, queue, targets, follow-ups, backups, Android compatibility and APK compilation.

## 28. Testing Requirements
Test CSP creation, duplicate CSP ID, no Sub KO, one Sub KO, five Sub KOs, operator changes, deactivation/reactivation, reports, zero/partial reports, drafts, editing, duplicate submissions, history, cumulative/incremental reporting, Quick Entry, queue, search, next CSP, next pending, cycle handling, exit, targets, calculations, follow-ups, calls, WhatsApp, notifications, analytics, rankings, backup, restore, invalid backup and database integrity.

## 29. APK Deliverables
Deliver:
1. Complete Android Studio project.
2. Kotlin source code.
3. Jetpack Compose UI.
4. Room database.
5. Offline-first architecture.
6. Functional modules.
7. Quick Entry Reports.
8. Quick Entry Queue.
9. CSP Management.
10. Daily Reports.
11. Hourly Monitoring.
12. Target Management.
13. Follow-up Manager.
14. Analytics.
15. Phone Integration.
16. WhatsApp Integration.
17. Notifications.
18. PDF Export.
19. CSV Export.
20. Backup and Restore.
21. Settings.
22. Testing.
23. Installable APK.

Compile and provide a Debug APK and, if possible, a Release APK, plus the complete source project.

## 30. Final Implementation Instructions
Do not merely create a UI prototype. Build the actual functional application. Do not leave core buttons inert. Demo data must not be the permanent database; optional demo data must be removable.

Implement real local database operations, navigation, validation, calculations, report saving, history, targets, follow-ups, exports, backup/restore and Quick Entry Queue. Use a maintainable modular architecture. Build incrementally and test each major module.

Do not unnecessarily ask for approval at each phase. Make reasonable implementation decisions based on this specification.

Before delivery, compile the application, fix build and runtime errors, test major workflows, verify database operations, report calculations, Quick Entry Queue, backup/restore and APK installation.

## Final Product
**CSP Monitor — CSP Daily Monitoring & Performance Management.** A premium, fully functional, native Android banking operations application for managing CSP points, collecting daily banking reports, assigning targets, monitoring performance, recording follow-ups and managing the CSP network directly from an Android smartphone.

Prioritize fast report collection—particularly Quick Entry Reports and Quick Entry Queue—while maintaining data accuracy, historical records, offline functionality, security and a professional banking interface.
