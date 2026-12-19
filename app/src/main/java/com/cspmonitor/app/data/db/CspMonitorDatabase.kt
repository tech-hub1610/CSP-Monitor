package com.cspmonitor.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [
        BranchEntity::class,
        CspPointEntity::class,
        CspOperatorEntity::class,
        OperatorAssignmentEntity::class,
        ReportParameterEntity::class,
        ReportCycleEntity::class,
        DailyReportEntity::class,
        DailyReportValueEntity::class,
        ReportEditHistoryEntity::class,
        CspTargetEntity::class,
        TargetValueEntity::class,
        TargetHistoryEntity::class,
        TargetTemplateEntity::class,
        FollowUpEntity::class,
        FollowUpQuickRemarkEntity::class,
        WhatsAppTemplateEntity::class,
        NotificationSettingsEntity::class,
        AppSettingsEntity::class,
        ActivityLogEntity::class,
        BackupMetadataEntity::class,
        AuditEntity::class,
        AuditSectionEntity::class,
        AuditEvidenceEntity::class,
        AuditOperatorEntity::class,
        AuditRevisionEntity::class,
        AuditFindingEntity::class,
        AuditFindingActionEntity::class,
        ExcelReportPresetEntity::class
    ],
    version = 10,
    exportSchema = true
)
abstract class CspMonitorDatabase : RoomDatabase() {
    abstract fun branchDao(): BranchDao
    abstract fun cspDao(): CspDao
    abstract fun reportParameterDao(): ReportParameterDao
    abstract fun reportCycleDao(): ReportCycleDao
    abstract fun dailyReportDao(): DailyReportDao
    abstract fun targetDao(): TargetDao
    abstract fun followUpDao(): FollowUpDao
    abstract fun settingsAndCommsDao(): SettingsAndCommsDao
    abstract fun auditDao(): AuditDao
    abstract fun excelReportPresetDao(): ExcelReportPresetDao

    companion object {
        @Volatile
        private var INSTANCE: CspMonitorDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notification_settings ADD COLUMN soundEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN hourlyReportingActive INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN themePalette TEXT NOT NULL DEFAULT 'EMERALD_LUXE'")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN dailyTextReportTemplate TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notification_settings ADD COLUMN soundKey TEXT NOT NULL DEFAULT 'notif_chime'")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN displayScale TEXT NOT NULL DEFAULT 'STANDARD'")
            }
        }


        /** Findings and corrective-action trail. Additive only. */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `audit_findings` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`auditId` INTEGER NOT NULL, " +
                        "`cspId` TEXT NOT NULL, " +
                        "`findingCode` TEXT NOT NULL, " +
                        "`sectionCode` TEXT NOT NULL, " +
                        "`sourceKey` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`description` TEXT NOT NULL, " +
                        "`severity` TEXT NOT NULL, " +
                        "`status` TEXT NOT NULL, " +
                        "`assignedTo` TEXT NOT NULL, " +
                        "`dueDate` TEXT NOT NULL, " +
                        "`openedBy` TEXT NOT NULL, " +
                        "`openedAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "`closedAt` INTEGER, " +
                        "`closureRemarks` TEXT NOT NULL, " +
                        "FOREIGN KEY(`auditId`) REFERENCES `audits`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_findings_auditId` ON `audit_findings` (`auditId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_findings_cspId` ON `audit_findings` (`cspId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_findings_status` ON `audit_findings` (`status`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_audit_findings_auditId_findingCode` ON `audit_findings` (`auditId`, `findingCode`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `audit_finding_actions` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`findingId` INTEGER NOT NULL, " +
                        "`action` TEXT NOT NULL, " +
                        "`status` TEXT NOT NULL, " +
                        "`remarks` TEXT NOT NULL, " +
                        "`actor` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`findingId`) REFERENCES `audit_findings`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_finding_actions_findingId` ON `audit_finding_actions` (`findingId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_finding_actions_createdAt` ON `audit_finding_actions` (`createdAt`)")
            }
        }

        /**
         * Adds sync identifiers for evidence/actions plus the per-device
         * security and update preferences.
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE audit_evidence ADD COLUMN remoteId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE audit_finding_actions ADD COLUMN remoteId TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_evidence_remoteId` ON `audit_evidence` (`remoteId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_finding_actions_remoteId` ON `audit_finding_actions` (`remoteId`)")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN autoLockEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN autoLockMinutes INTEGER NOT NULL DEFAULT 10")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN updateNotificationsEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN dndBypassChoice TEXT NOT NULL DEFAULT 'ASK'")
            }
        }

        /**
         * Adds the BC name to each CSP point so a CSP belongs to a specific BC
         * without duplicating CSP master data.
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE csp_points ADD COLUMN bcName TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * Adds the CSP audit tables. Existing tables are untouched and no
         * destructive fallback is registered, so a v4 database keeps every CSP,
         * operator, report, target and follow-up row.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN auditBcName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE audit_evidence ADD COLUMN fieldKey TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE audits ADD COLUMN adminRemarks TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE audits ADD COLUMN reviewedBy TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE audits ADD COLUMN reviewedAt INTEGER")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `audits` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`auditCode` TEXT NOT NULL, " +
                        "`cspId` TEXT NOT NULL, " +
                        "`auditDate` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "`inspectorName` TEXT NOT NULL, " +
                        "`inspectorUserId` TEXT, " +
                        "`status` TEXT NOT NULL, " +
                        "`completionPercent` INTEGER NOT NULL, " +
                        "`riskStatus` TEXT NOT NULL, " +
                        "`submittedAt` INTEGER, " +
                        "`reviewStatus` TEXT NOT NULL, " +
                        "`remarks` TEXT NOT NULL, " +
                        "`revisionNumber` INTEGER NOT NULL, " +
                        "`cspSnapshotJson` TEXT NOT NULL, " +
                        "`mainKoSnapshotJson` TEXT NOT NULL, " +
                        "`subKosSnapshotJson` TEXT NOT NULL, " +
                        "`operatorsSnapshotJson` TEXT NOT NULL, " +
                        "`visitTimestamp` INTEGER, " +
                        "`latitude` REAL, " +
                        "`longitude` REAL, " +
                        "`locationText` TEXT NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audits_cspId` ON `audits` (`cspId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audits_status` ON `audits` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audits_auditDate` ON `audits` (`auditDate`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_audits_auditCode` ON `audits` (`auditCode`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `audit_sections` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`auditId` INTEGER NOT NULL, " +
                        "`sectionCode` TEXT NOT NULL, " +
                        "`sectionTitle` TEXT NOT NULL, " +
                        "`sortOrder` INTEGER NOT NULL, " +
                        "`status` TEXT NOT NULL, " +
                        "`completionPercent` INTEGER NOT NULL, " +
                        "`dataJson` TEXT NOT NULL, " +
                        "`remarks` TEXT NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`auditId`) REFERENCES `audits`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_sections_auditId` ON `audit_sections` (`auditId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_audit_sections_auditId_sectionCode` ON `audit_sections` (`auditId`, `sectionCode`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_sections_sectionCode` ON `audit_sections` (`sectionCode`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `audit_evidence` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`auditId` INTEGER NOT NULL, " +
                        "`sectionCode` TEXT NOT NULL, " +
                        "`evidenceType` TEXT NOT NULL, " +
                        "`uri` TEXT NOT NULL, " +
                        "`displayName` TEXT NOT NULL, " +
                        "`description` TEXT NOT NULL, " +
                        "`capturedAt` INTEGER NOT NULL, " +
                        "`metadataJson` TEXT NOT NULL, " +
                        "FOREIGN KEY(`auditId`) REFERENCES `audits`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_evidence_auditId` ON `audit_evidence` (`auditId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_evidence_auditId_sectionCode` ON `audit_evidence` (`auditId`, `sectionCode`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `audit_operators` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`auditId` INTEGER NOT NULL, " +
                        "`sourceOperatorId` INTEGER, " +
                        "`role` TEXT NOT NULL, " +
                        "`slotIndex` INTEGER NOT NULL, " +
                        "`operatorName` TEXT NOT NULL, " +
                        "`contactNumber` TEXT NOT NULL, " +
                        "`isActiveAtAudit` INTEGER NOT NULL, " +
                        "`verificationJson` TEXT NOT NULL, " +
                        "`remarks` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`auditId`) REFERENCES `audits`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_operators_auditId` ON `audit_operators` (`auditId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_audit_operators_auditId_role_slotIndex` ON `audit_operators` (`auditId`, `role`, `slotIndex`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `audit_revisions` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`auditId` INTEGER NOT NULL, " +
                        "`revisionNumber` INTEGER NOT NULL, " +
                        "`changeType` TEXT NOT NULL, " +
                        "`snapshotJson` TEXT NOT NULL, " +
                        "`actor` TEXT NOT NULL, " +
                        "`reason` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`auditId`) REFERENCES `audits`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_revisions_auditId` ON `audit_revisions` (`auditId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_audit_revisions_auditId_revisionNumber` ON `audit_revisions` (`auditId`, `revisionNumber`)")
            }
        }

        /**
         * Stores reusable uploaded Excel (.xlsx) report templates and their column mappings.
         */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `excel_report_presets` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`fileName` TEXT NOT NULL, " +
                        "`templateFilePath` TEXT NOT NULL, " +
                        "`sheetName` TEXT NOT NULL, " +
                        "`sheetPath` TEXT NOT NULL, " +
                        "`headerRowNumber` INTEGER NOT NULL, " +
                        "`cspIdColumn` TEXT NOT NULL, " +
                        "`paramMappingsJson` TEXT NOT NULL, " +
                        "`dateCellRef` TEXT NOT NULL, " +
                        "`unmatchedPolicy` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL)"
                )
            }
        }

        fun getInstance(context: Context): CspMonitorDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun buildDatabase(context: Context): CspMonitorDatabase {
            lateinit var db: CspMonitorDatabase
            db = Room.databaseBuilder(
                context,
                CspMonitorDatabase::class.java,
                "csp_monitor.db"
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10)
                .addCallback(object : Callback() {
                    override fun onCreate(sqliteDb: SupportSQLiteDatabase) {
                        super.onCreate(sqliteDb)
                        CoroutineScope(Dispatchers.IO).launch {
                            seedDefaults(db)
                        }
                    }
                })
                .build()
            return db
        }

        suspend fun seedDefaults(db: CspMonitorDatabase) {
            if (db.reportParameterDao().getAll().isEmpty()) {
                db.reportParameterDao().upsertAll(InitialSeedData.defaultParameters())
            }
            if (db.reportCycleDao().getAll().isEmpty()) {
                db.reportCycleDao().upsertAll(InitialSeedData.defaultCycles())
            }
            if (db.followUpDao().getAllQuickRemarks().isEmpty()) {
                db.followUpDao().insertAllQuickRemarks(InitialSeedData.defaultQuickRemarks())
            }
            if (db.settingsAndCommsDao().getAllWhatsAppTemplates().isEmpty()) {
                db.settingsAndCommsDao().insertAllWhatsAppTemplates(InitialSeedData.defaultWhatsAppTemplates())
            }
            val currentSettings = db.settingsAndCommsDao().getAppSettings()
            if (currentSettings == null) {
                db.settingsAndCommsDao().upsertAppSettings(AppSettingsEntity())
            } else if (currentSettings.dailyTextReportTemplate.isBlank() ||
                currentSettings.dailyTextReportTemplate == AppSettingsEntity.LEGACY_DAILY_TEXT_TEMPLATE ||
                currentSettings.dailyTextReportTemplate == AppSettingsEntity.PREVIOUS_DAILY_TEXT_TEMPLATE
            ) {
                db.settingsAndCommsDao().upsertAppSettings(
                    currentSettings.copy(dailyTextReportTemplate = AppSettingsEntity.DEFAULT_DAILY_TEXT_TEMPLATE)
                )
            }
            if (db.settingsAndCommsDao().getNotificationSettings() == null) {
                db.settingsAndCommsDao().upsertNotificationSettings(NotificationSettingsEntity())
            }
        }
    }
}
