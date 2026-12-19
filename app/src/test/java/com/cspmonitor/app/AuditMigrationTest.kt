package com.cspmonitor.app

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import com.cspmonitor.app.data.db.AuditEntity
import com.cspmonitor.app.data.db.CspMonitorDatabase
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AuditMigrationTest {

    @Test
    fun migration4to5_createsAuditTables_andPreservesExistingData() {
        val db = newJvmSqliteDatabase()
        try {
            db.execSQL(
                "CREATE TABLE `csp_points` (" +
                    "`cspId` TEXT PRIMARY KEY NOT NULL, " +
                    "`cspName` TEXT NOT NULL, " +
                    "`mainKoContact` TEXT NOT NULL)"
            )
            db.execSQL("INSERT INTO `csp_points` (`cspId`, `cspName`, `mainKoContact`) VALUES ('CSP-1', 'Existing Owner', '9876543210')")
            db.execSQL("PRAGMA user_version = 4")

            CspMonitorDatabase.MIGRATION_4_5.migrate(db)

            val tables = mutableSetOf<String>()
            db.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { cursor ->
                while (cursor.moveToNext()) tables += cursor.getString(0)
            }
            assertTrue(tables.containsAll(listOf(
                "audits", "audit_sections", "audit_evidence", "audit_operators", "audit_revisions"
            )))

            db.query("SELECT cspName FROM csp_points WHERE cspId = 'CSP-1'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Existing Owner", cursor.getString(0))
            }

            val auditColumns = mutableSetOf<String>()
            db.query("PRAGMA table_info(`audits`)").use { cursor ->
                while (cursor.moveToNext()) auditColumns += cursor.getString(cursor.getColumnIndexOrThrow("name"))
            }
            assertTrue(auditColumns.containsAll(listOf(
                "auditCode", "cspId", "cspSnapshotJson", "mainKoSnapshotJson",
                "subKosSnapshotJson", "inspectorUserId", "submittedAt", "riskStatus"
            )))

            val sectionsFk = mutableSetOf<String>()
            db.query("PRAGMA foreign_key_list(`audit_sections`)").use { cursor ->
                while (cursor.moveToNext()) sectionsFk += cursor.getString(cursor.getColumnIndexOrThrow("table"))
            }
            assertTrue(sectionsFk.contains("audits"))

            var rejected = false
            try {
                db.execSQL(
                    "INSERT INTO `audit_sections` " +
                        "(`auditId`, `sectionCode`, `sectionTitle`, `sortOrder`, `status`, " +
                        "`completionPercent`, `dataJson`, `remarks`, `updatedAt`) " +
                        "VALUES (999, 'S1', 'Visit', 1, 'NOT_STARTED', 0, '{}', '', 1)"
                )
            } catch (_: Exception) {
                rejected = true
            }
            assertTrue("Foreign key should reject an orphan section", rejected)
        } finally {
            db.close()
        }
    }

    @Test
    fun roomV7_opensWithAuditSchema_andPersistsAuditRow() = runTest {
        val context = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getPackageName(): String = "com.cspmonitor.app"
        }
        val db = Room.inMemoryDatabaseBuilder(context, CspMonitorDatabase::class.java)
            .openHelperFactory(JvmSqliteSupportFactory())
            .allowMainThreadQueries()
            .build()
        try {
            val id = db.auditDao().insertAudit(
                AuditEntity(
                    auditCode = "AUD-TEST-1",
                    cspId = "CSP-1",
                    auditDate = "2026-11-28"
                )
            )
            assertEquals(10, db.openHelper.writableDatabase.version)
            assertEquals("AUD-TEST-1", db.auditDao().getById(id)?.auditCode)
        } finally {
            db.close()
        }
    }

    @Test
    fun migration4to5_runsAgainstTheFullV4Schema() {
        val schemaFile = listOf(
            File("schemas/com.cspmonitor.app.data.db.CspMonitorDatabase/4.json"),
            File("app/schemas/com.cspmonitor.app.data.db.CspMonitorDatabase/4.json")
        ).firstOrNull { it.exists() } ?: error("v4 schema JSON not found")
        val database = Json.parseToJsonElement(schemaFile.readText())
            .jsonObject.getValue("database").jsonObject

        val db = newJvmSqliteDatabase()
        try {
            database.getValue("entities").jsonArray.forEach { element ->
                val entity = element.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                db.execSQL(
                    entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table)
                )
                entity["indices"]?.jsonArray?.forEach { index ->
                    db.execSQL(
                        index.jsonObject.getValue("createSql").jsonPrimitive.content
                            .replace("\${TABLE_NAME}", table)
                    )
                }
            }

            db.execSQL(
                "INSERT INTO `csp_points` (`cspId`, `cspName`, `mainKoContact`, `branchId`, `branchName`, " +
                    "`branchCode`, `subKoAssigned`, `isActive`, `remarks`, `isDemo`, `createdAt`, `updatedAt`) " +
                    "VALUES ('CSP-V4', 'V4 Owner', '9876500000', 1, 'Main', 'BR01', 0, 1, '', 0, 10, 10)"
            )
            db.execSQL(
                "INSERT INTO `activity_logs` (`id`, `category`, `title`, `details`, `actor`, `createdAt`) " +
                    "VALUES (1, 'TEST', 'Before migration', '', 'Inspector', 10)"
            )
            db.execSQL("PRAGMA user_version = 4")

            CspMonitorDatabase.MIGRATION_4_5.migrate(db)

            db.query("SELECT cspName FROM csp_points WHERE cspId = 'CSP-V4'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("V4 Owner", cursor.getString(0))
            }
            db.query("SELECT title FROM activity_logs WHERE id = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Before migration", cursor.getString(0))
            }
            db.query("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'audits'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
        } finally {
            db.close()
        }
    }


    @Test
    fun migration5to6_addsAuditColumns_withoutTouchingExistingAudits() {
        val schemaFile = listOf(
            File("schemas/com.cspmonitor.app.data.db.CspMonitorDatabase/5.json"),
            File("app/schemas/com.cspmonitor.app.data.db.CspMonitorDatabase/5.json")
        ).firstOrNull { it.exists() } ?: error("v5 schema JSON not found")
        val database = Json.parseToJsonElement(schemaFile.readText())
            .jsonObject.getValue("database").jsonObject

        val db = newJvmSqliteDatabase()
        try {
            database.getValue("entities").jsonArray.forEach { element ->
                val entity = element.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                db.execSQL(
                    entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table)
                )
                entity["indices"]?.jsonArray?.forEach { index ->
                    db.execSQL(
                        index.jsonObject.getValue("createSql").jsonPrimitive.content
                            .replace("\${TABLE_NAME}", table)
                    )
                }
            }

            db.execSQL(
                "INSERT INTO `audits` (`auditCode`, `cspId`, `auditDate`, `createdAt`, `updatedAt`, " +
                    "`inspectorName`, `status`, `completionPercent`, `riskStatus`, `reviewStatus`, " +
                    "`remarks`, `revisionNumber`, `cspSnapshotJson`, `mainKoSnapshotJson`, " +
                    "`subKosSnapshotJson`, `operatorsSnapshotJson`, `locationText`) " +
                    "VALUES ('AUD-V5-1', 'CSP-V5', '2026-11-28', 10, 10, 'Inspector', 'SUBMITTED', " +
                    "100, 'LOW', 'NOT_REVIEWED', '', 2, '{}', '{}', '[]', '[]', '')"
            )
            db.execSQL("PRAGMA user_version = 5")

            CspMonitorDatabase.MIGRATION_5_6.migrate(db)

            fun columns(table: String): Set<String> {
                val result = mutableSetOf<String>()
                db.query("PRAGMA table_info(`$table`)").use { cursor ->
                    while (cursor.moveToNext()) result += cursor.getString(cursor.getColumnIndexOrThrow("name"))
                }
                return result
            }

            assertTrue(columns("audits").containsAll(listOf("adminRemarks", "reviewedBy", "reviewedAt")))
            assertTrue(columns("audit_evidence").contains("fieldKey"))
            assertTrue(columns("app_settings").contains("auditBcName"))

            db.query("SELECT auditCode, adminRemarks FROM audits WHERE cspId = 'CSP-V5'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("AUD-V5-1", cursor.getString(0))
                assertEquals("", cursor.getString(1))
            }
        } finally {
            db.close()
        }
    }


    @Test
    fun migration6to7_createsFindingsTables_andPreservesAudits() {
        val schemaFile = listOf(
            File("schemas/com.cspmonitor.app.data.db.CspMonitorDatabase/6.json"),
            File("app/schemas/com.cspmonitor.app.data.db.CspMonitorDatabase/6.json")
        ).firstOrNull { it.exists() } ?: error("v6 schema JSON not found")
        val database = Json.parseToJsonElement(schemaFile.readText())
            .jsonObject.getValue("database").jsonObject

        val db = newJvmSqliteDatabase()
        try {
            database.getValue("entities").jsonArray.forEach { element ->
                val entity = element.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                db.execSQL(
                    entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table)
                )
                entity["indices"]?.jsonArray?.forEach { index ->
                    db.execSQL(
                        index.jsonObject.getValue("createSql").jsonPrimitive.content
                            .replace("\${TABLE_NAME}", table)
                    )
                }
            }

            db.execSQL(
                "INSERT INTO `audits` (`auditCode`, `cspId`, `auditDate`, `createdAt`, `updatedAt`, " +
                    "`inspectorName`, `status`, `completionPercent`, `riskStatus`, `reviewStatus`, " +
                    "`remarks`, `adminRemarks`, `reviewedBy`, `revisionNumber`, `cspSnapshotJson`, " +
                    "`mainKoSnapshotJson`, `subKosSnapshotJson`, `operatorsSnapshotJson`, `locationText`) " +
                    "VALUES ('AUD-V6-1', 'CSP-V6', '2026-11-28', 10, 10, 'Inspector', 'SUBMITTED', " +
                    "100, 'LOW', 'NOT_REVIEWED', '', '', '', 2, '{}', '{}', '[]', '[]', '')"
            )
            db.execSQL("PRAGMA user_version = 6")

            CspMonitorDatabase.MIGRATION_6_7.migrate(db)

            val tables = mutableSetOf<String>()
            db.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { cursor ->
                while (cursor.moveToNext()) tables += cursor.getString(0)
            }
            assertTrue(tables.containsAll(listOf("audit_findings", "audit_finding_actions")))

            val findingColumns = mutableSetOf<String>()
            db.query("PRAGMA table_info(`audit_findings`)").use { cursor ->
                while (cursor.moveToNext()) findingColumns += cursor.getString(cursor.getColumnIndexOrThrow("name"))
            }
            assertTrue(findingColumns.containsAll(listOf(
                "auditId", "cspId", "findingCode", "severity", "status",
                "assignedTo", "dueDate", "closedAt", "closureRemarks"
            )))

            db.query("SELECT auditCode FROM audits WHERE cspId = 'CSP-V6'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("AUD-V6-1", cursor.getString(0))
            }
        } finally {
            db.close()
        }
    }


    @Test
    fun migration7to8_addsBcName_andPreservesCspRows() {
        val schemaFile = listOf(
            File("schemas/com.cspmonitor.app.data.db.CspMonitorDatabase/7.json"),
            File("app/schemas/com.cspmonitor.app.data.db.CspMonitorDatabase/7.json")
        ).firstOrNull { it.exists() } ?: error("v7 schema JSON not found")
        val database = Json.parseToJsonElement(schemaFile.readText())
            .jsonObject.getValue("database").jsonObject

        val db = newJvmSqliteDatabase()
        try {
            database.getValue("entities").jsonArray.forEach { element ->
                val entity = element.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                db.execSQL(
                    entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table)
                )
                entity["indices"]?.jsonArray?.forEach { index ->
                    db.execSQL(
                        index.jsonObject.getValue("createSql").jsonPrimitive.content
                            .replace("\${TABLE_NAME}", table)
                    )
                }
            }

            db.execSQL(
                "INSERT INTO `csp_points` (`cspId`, `cspName`, `mainKoContact`, `branchId`, " +
                    "`branchName`, `branchCode`, `subKoAssigned`, `isActive`, `remarks`, " +
                    "`isDemo`, `createdAt`, `updatedAt`) VALUES " +
                    "('CSP-V7', 'Main KO', '9999999999', 0, 'Branch', 'BR01', 0, 1, '', 0, 10, 10)"
            )
            db.execSQL("PRAGMA user_version = 7")

            CspMonitorDatabase.MIGRATION_7_8.migrate(db)

            val columns = mutableSetOf<String>()
            db.query("PRAGMA table_info(`csp_points`)").use { cursor ->
                while (cursor.moveToNext()) {
                    columns += cursor.getString(cursor.getColumnIndexOrThrow("name"))
                }
            }
            assertTrue(columns.contains("bcName"))

            db.query("SELECT cspId, bcName FROM csp_points WHERE cspId = 'CSP-V7'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("CSP-V7", cursor.getString(0))
                assertEquals("", cursor.getString(1))
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun migration8to9_addsSyncColumnsAndLockSettings_andPreservesData() {
        val schemaFile = listOf(
            File("schemas/com.cspmonitor.app.data.db.CspMonitorDatabase/8.json"),
            File("app/schemas/com.cspmonitor.app.data.db.CspMonitorDatabase/8.json")
        ).firstOrNull { it.exists() } ?: error("v8 schema JSON not found")
        val database = Json.parseToJsonElement(schemaFile.readText())
            .jsonObject.getValue("database").jsonObject

        val db = newJvmSqliteDatabase()
        try {
            database.getValue("entities").jsonArray.forEach { element ->
                val entity = element.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                db.execSQL(
                    entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table)
                )
                entity["indices"]?.jsonArray?.forEach { index ->
                    db.execSQL(
                        index.jsonObject.getValue("createSql").jsonPrimitive.content
                            .replace("\${TABLE_NAME}", table)
                    )
                }
            }

            db.execSQL(
                "INSERT INTO `csp_points` (`cspId`, `cspName`, `mainKoContact`, `branchId`, " +
                    "`branchName`, `branchCode`, `subKoAssigned`, `isActive`, `remarks`, " +
                    "`isDemo`, `createdAt`, `updatedAt`, `bcName`) VALUES " +
                    "('CSP-V8', 'Main KO', '9999999999', 0, 'Branch', 'BR01', 0, 1, '', 0, 10, 10, 'BC One')"
            )
            db.execSQL("PRAGMA user_version = 8")

            CspMonitorDatabase.MIGRATION_8_9.migrate(db)

            val evidenceColumns = mutableSetOf<String>()
            db.query("PRAGMA table_info(`audit_evidence`)").use { cursor ->
                while (cursor.moveToNext()) {
                    evidenceColumns += cursor.getString(cursor.getColumnIndexOrThrow("name"))
                }
            }
            assertTrue(evidenceColumns.contains("remoteId"))

            val actionColumns = mutableSetOf<String>()
            db.query("PRAGMA table_info(`audit_finding_actions`)").use { cursor ->
                while (cursor.moveToNext()) {
                    actionColumns += cursor.getString(cursor.getColumnIndexOrThrow("name"))
                }
            }
            assertTrue(actionColumns.contains("remoteId"))

            val settingColumns = mutableSetOf<String>()
            db.query("PRAGMA table_info(`app_settings`)").use { cursor ->
                while (cursor.moveToNext()) {
                    settingColumns += cursor.getString(cursor.getColumnIndexOrThrow("name"))
                }
            }
            assertTrue(
                settingColumns.containsAll(
                    listOf(
                        "autoLockEnabled",
                        "autoLockMinutes",
                        "updateNotificationsEnabled",
                        "dndBypassChoice"
                    )
                )
            )

            db.query(
                "SELECT cspName, bcName FROM csp_points WHERE cspId = 'CSP-V8'"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Main KO", cursor.getString(0))
                assertEquals("BC One", cursor.getString(1))
            }
            db.query("SELECT autoLockEnabled, autoLockMinutes FROM app_settings LIMIT 1").use { cursor ->
                if (cursor.moveToFirst()) {
                    assertEquals(1, cursor.getInt(0))
                    assertEquals(10, cursor.getInt(1))
                }
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun migration9to10_createsExcelReportPresetsTable_andPreservesData() {
        val schemaFile = listOf(
            File("schemas/com.cspmonitor.app.data.db.CspMonitorDatabase/9.json"),
            File("app/schemas/com.cspmonitor.app.data.db.CspMonitorDatabase/9.json")
        ).firstOrNull { it.exists() } ?: error("v9 schema JSON not found")
        val database = Json.parseToJsonElement(schemaFile.readText())
            .jsonObject.getValue("database").jsonObject

        val db = newJvmSqliteDatabase()
        try {
            database.getValue("entities").jsonArray.forEach { element ->
                val entity = element.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                db.execSQL(
                    entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table)
                )
                entity["indices"]?.jsonArray?.forEach { index ->
                    db.execSQL(
                        index.jsonObject.getValue("createSql").jsonPrimitive.content
                            .replace("\${TABLE_NAME}", table)
                    )
                }
            }

            db.execSQL(
                "INSERT INTO `csp_points` (`cspId`, `cspName`, `mainKoContact`, `branchId`, " +
                    "`branchName`, `branchCode`, `subKoAssigned`, `isActive`, `remarks`, " +
                    "`bcName`, `isDemo`, `createdAt`, `updatedAt`) VALUES " +
                    "('CSP-V9', 'Main KO', '9999999999', 0, 'Branch', 'BR01', 0, 1, '', 'BC Nine', 0, 10, 10)"
            )
            db.execSQL("PRAGMA user_version = 9")

            CspMonitorDatabase.MIGRATION_9_10.migrate(db)

            val presetColumns = mutableSetOf<String>()
            db.query("PRAGMA table_info(`excel_report_presets`)").use { cursor ->
                while (cursor.moveToNext()) {
                    presetColumns += cursor.getString(cursor.getColumnIndexOrThrow("name"))
                }
            }
            assertTrue(
                presetColumns.containsAll(
                    listOf(
                        "id",
                        "name",
                        "fileName",
                        "templateFilePath",
                        "sheetName",
                        "sheetPath",
                        "headerRowNumber",
                        "cspIdColumn",
                        "paramMappingsJson",
                        "dateCellRef",
                        "unmatchedPolicy"
                    )
                )
            )

            db.query("SELECT cspName FROM csp_points WHERE cspId = 'CSP-V9'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Main KO", cursor.getString(0))
            }
        } finally {
            db.close()
        }
    }
}
