package com.cspmonitor.app

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import com.cspmonitor.app.data.backup.BackupManager
import com.cspmonitor.app.data.db.CspMonitorDatabase
import com.cspmonitor.app.data.db.DailyReportEntity
import com.cspmonitor.app.data.db.DailyReportValueEntity
import com.cspmonitor.app.data.db.FollowUpEntity
import com.cspmonitor.app.data.db.InitialSeedData
import com.cspmonitor.app.data.repository.*
import com.cspmonitor.app.export.ExportReportType
import com.cspmonitor.app.export.ReportExportEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class CspMonitorTestSuite {

    private lateinit var context: Context
    private lateinit var db: CspMonitorDatabase
    private lateinit var repo: CspMonitorRepository
    private lateinit var backupManager: BackupManager

    @Before
    fun setup() = runTest {
        context = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getPackageName(): String = "com.cspmonitor.app"
        }
        db = Room.inMemoryDatabaseBuilder(context, CspMonitorDatabase::class.java)
            .openHelperFactory(JvmSqliteSupportFactory())
            .allowMainThreadQueries()
            .build()
        CspMonitorDatabase.seedDefaults(db)
        repo = CspMonitorRepository(db)
        backupManager = BackupManager(context, db)
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun cspCreation_enforcesUniqueId_andSupportsZeroToFiveSubKos() = runTest {
        // 0 Sub KO
        val r0 = repo.createOrUpdateCsp(
            isEdit = false,
            cspId = "CSP001",
            cspName = "Amit Kumar",
            mainKoContact = "9876543210",
            branchName = "Main Branch",
            branchCode = "BR01",
            subKoAssigned = false,
            subKos = emptyList(),
            isActive = true,
            remarks = ""
        )
        assertTrue(r0.isSuccess)

        // Duplicate CSP ID must fail
        val dup = repo.createOrUpdateCsp(
            isEdit = false,
            cspId = "CSP001",
            cspName = "Duplicate",
            mainKoContact = "9876543299",
            branchName = "Main Branch",
            branchCode = "BR01",
            subKoAssigned = false,
            subKos = emptyList(),
            isActive = true,
            remarks = ""
        )
        assertTrue(dup.isFailure)

        // 1 Sub KO
        val r1 = repo.createOrUpdateCsp(
            isEdit = false,
            cspId = "CSP002",
            cspName = "Neha Sharma",
            mainKoContact = "9876543211",
            branchName = "East Branch",
            branchCode = "BR02",
            subKoAssigned = true,
            subKos = listOf(SubKoInput("Sub One", "9811111111")),
            isActive = true,
            remarks = ""
        )
        assertTrue(r1.isSuccess)

        // 5 Sub KOs
        val r5 = repo.createOrUpdateCsp(
            isEdit = false,
            cspId = "CSP003",
            cspName = "Vikram Singh",
            mainKoContact = "9876543212",
            branchName = "West Branch",
            branchCode = "BR03",
            subKoAssigned = true,
            subKos = (1..5).map { SubKoInput("Sub $it", "982222222$it") },
            isActive = true,
            remarks = ""
        )
        assertTrue(r5.isSuccess)

        // 6 Sub KOs must fail
        val r6 = repo.createOrUpdateCsp(
            isEdit = false,
            cspId = "CSP004",
            cspName = "Too Many",
            mainKoContact = "9876543213",
            branchName = "West Branch",
            branchCode = "BR03",
            subKoAssigned = true,
            subKos = (1..6).map { SubKoInput("Sub $it", "983333333$it") },
            isActive = true,
            remarks = ""
        )
        assertTrue(r6.isFailure)
    }

    @Test
    fun operatorChanges_preserveHistoricalAssignments_andDeactivationWorks() = runTest {
        repo.createOrUpdateCsp(
            isEdit = false,
            cspId = "CSP010",
            cspName = "Original Owner",
            mainKoContact = "9876500001",
            branchName = "Central",
            branchCode = "BR10",
            subKoAssigned = true,
            subKos = listOf(SubKoInput("Old Sub", "9876500002")),
            isActive = true,
            remarks = ""
        )

        // Replace Sub KO
        repo.createOrUpdateCsp(
            isEdit = true,
            cspId = "CSP010",
            cspName = "Original Owner",
            mainKoContact = "9876500001",
            branchName = "Central",
            branchCode = "BR10",
            subKoAssigned = true,
            subKos = listOf(SubKoInput("New Sub", "9876500003")),
            isActive = true,
            remarks = "Updated sub KO"
        )

        val history = db.cspDao().observeAssignmentHistory("CSP010").first()
        assertTrue(history.any { it.operatorName == "Old Sub" && it.action == "REPLACED" })
        assertTrue(history.any { it.operatorName == "New Sub" && it.action == "ASSIGNED" })

        // Deactivate and reactivate
        repo.toggleCspActive("CSP010", false)
        assertFalse(db.cspDao().getById("CSP010")!!.isActive)
        repo.toggleCspActive("CSP010", true)
        assertTrue(db.cspDao().getById("CSP010")!!.isActive)
    }

    @Test
    fun reportingModes_cumulativeVsIncremental_andAuditTrail() = runTest {
        repo.createOrUpdateCsp(
            isEdit = false,
            cspId = "CSP020",
            cspName = "Suresh",
            mainKoContact = "9876501111",
            branchName = "Central",
            branchCode = "BR20",
            subKoAssigned = false,
            subKos = emptyList(),
            isActive = true,
            remarks = ""
        )

        val cyclesById = InitialSeedData.defaultCycles().associateBy { it.id }
        val r12 = DailyReportEntity(id = 1, cspId = "CSP020", reportDate = "2026-11-24", cycleId = "cycle_12pm", cycleLabel = "12:00 PM", status = "SUBMITTED", submittedAt = 1000L)
        val r4 = DailyReportEntity(id = 2, cspId = "CSP020", reportDate = "2026-11-24", cycleId = "cycle_4pm", cycleLabel = "4:00 PM", status = "SUBMITTED", submittedAt = 2000L)
        val rFinal = DailyReportEntity(id = 3, cspId = "CSP020", reportDate = "2026-11-24", cycleId = "cycle_final", cycleLabel = "6:30 PM Final", status = "SUBMITTED", submittedAt = 3000L)

        val dayPairs = listOf(
            r12 to listOf(DailyReportValueEntity(1, "PMJJBY", 2)),
            r4 to listOf(DailyReportValueEntity(2, "PMJJBY", 5)),
            rFinal to listOf(DailyReportValueEntity(3, "PMJJBY", 8))
        )

        val cum = ReportCalculator.computeCspDayAchievements(dayPairs, cyclesById, "CUMULATIVE")
        assertEquals(8, cum["PMJJBY"])

        val inc = ReportCalculator.computeCspDayAchievements(dayPairs, cyclesById, "INCREMENTAL")
        assertEquals(15, inc["PMJJBY"])

        // Duplicate prevention & correction audit history
        val save1 = repo.saveOrSubmitReport(
            cspId = "CSP020",
            reportDate = "2026-11-24",
            cycleId = "cycle_12pm",
            parameterValues = mapOf("PMJJBY" to 2),
            isDraft = false,
            isPartial = false,
            isZeroReport = false,
            attributedOperatorName = "Suresh",
            attributedRole = "MAIN_KO",
            remarks = "Initial"
        )
        assertTrue(save1 is SaveReportResult.Success)

        val autoUpdate = repo.saveOrSubmitReport(
            cspId = "CSP020",
            reportDate = "2026-11-24",
            cycleId = "cycle_12pm",
            parameterValues = mapOf("PMJJBY" to 4),
            isDraft = false,
            isPartial = false,
            isZeroReport = false,
            attributedOperatorName = "Suresh",
            attributedRole = "MAIN_KO",
            remarks = "Auto-updated",
            allowOverwriteDuplicate = true
        )
        assertTrue(autoUpdate is SaveReportResult.Success)
        val edits = db.dailyReportDao().getAllEditHistory()
        assertEquals(1, edits.size)
        assertEquals("2", edits.first().originalValue)
        assertEquals("4", edits.first().updatedValue)
        // Remarks-only submission saves as NOT_REPORTED
        val remarksOnly = repo.saveOrSubmitReport(
            cspId = "CSP020",
            reportDate = "2026-11-25",
            cycleId = "cycle_final",
            parameterValues = mapOf("PMJJBY" to 0),
            isDraft = false,
            isPartial = false,
            isZeroReport = false,
            attributedOperatorName = "Suresh",
            attributedRole = "MAIN_KO",
            remarks = "Kiosk closed today"
        )
        assertTrue(remarksOnly is SaveReportResult.Success)
        val nrSaved = db.dailyReportDao().findByCspDateCycle("CSP020", "2026-11-25", "cycle_final")
        assertEquals("NOT_REPORTED", nrSaved?.report?.status)
        assertEquals("Kiosk closed today", nrSaved?.report?.remarks)
    }

    @Test
    fun targets_followUps_csvImport_and_backupRestore() = runTest {
        repo.createOrUpdateCsp(
            isEdit = false,
            cspId = "CSP030",
            cspName = "Meena",
            mainKoContact = "9876502222",
            branchName = "North",
            branchCode = "BR30",
            subKoAssigned = false,
            subKos = emptyList(),
            isActive = true,
            remarks = ""
        )

        repo.assignTargets(
            cspIds = listOf("CSP030"),
            targetDate = "2026-11-24",
            periodType = "DAILY",
            assignmentType = "INDIVIDUAL",
            values = mapOf("PMJJBY" to 5, "PMSBY" to 10),
            remarks = "Daily goal"
        )
        val tgt = db.targetDao().findTarget("CSP030", "2026-11-24", "DAILY")
        assertNotNull(tgt)
        assertEquals(15, tgt!!.values.sumOf { it.targetValue })

        repo.saveFollowUp(
            FollowUpEntity(
                cspId = "CSP030",
                contactPersonName = "Meena",
                contactRole = "MAIN_KO",
                contactNumber = "9876502222",
                contactMethod = "PHONE",
                followUpDate = "2026-11-24",
                followUpTime = "14:30",
                quickRemark = "Target Reminder Given",
                status = "PENDING"
            )
        )
        assertEquals(1, db.followUpDao().getAll().size)

        // CSV Import Validation
        val csv = """
            CSP ID,CSP Name,Main KO Contact,Branch,Branch Code,Sub KO 1 Name,Sub KO 1 Contact
            CSP030,Dup User,9876509999,North,BR30,,
            CSP031,Valid User,9876503333,South,BR31,Helper One,9876504444
            CSP032,Bad Phone,123,South,BR31,,
        """.trimIndent()
        val preview = CspImportParser.parseCsv(csv, setOf("CSP030"))
        assertEquals(1, preview.validRows.size)
        assertEquals(2, preview.invalidRows.size)

        // WhatsApp Template Variable Substitution (12-hr AM/PM deadline)
        val waMsg = ReportCalculator.substituteWhatsAppVariables(
            templateBody = "Hi {CSP Name} ({CSP ID}) on {Date}, pending {Parameter}: {Pending Target} by {Reporting Deadline}",
            cspName = "Meena",
            cspId = "CSP030",
            dateDisplay = "24 Nov 2026",
            deadline = "18:30",
            pendingTarget = "5",
            parameterName = "PMJJBY"
        )
        assertEquals("Hi Meena (CSP030) on 24 Nov 2026, pending PMJJBY: 5 by 06:30 PM", waMsg)

        // Follow-up modification & deletion
        val savedFu = db.followUpDao().getAll().first()
        val remarkEntity = db.followUpDao().getAllQuickRemarks().first { it.label == "Target Reminder Given" }
        repo.renameQuickRemark(remarkEntity, "Target Reminder Sent")
        assertEquals("Target Reminder Sent", db.followUpDao().getById(savedFu.id)?.quickRemark)
        repo.deleteFollowUp(savedFu.id)
        assertEquals(0, db.followUpDao().getAll().size)

        // Backup & Restore Round-trip + Invalid Backup Rejection
        val json = backupManager.serializeBackup()
        val parsed = backupManager.parseAndValidateBackupJson(json)
        assertTrue(parsed.isSuccess)
        assertEquals(1, parsed.getOrThrow().cspCount)

        // Corrupt JSON must fail validation
        assertTrue(backupManager.parseAndValidateBackupJson("{bad json").isFailure)
        assertTrue(backupManager.parseAndValidateBackupJson("").isFailure)

        // Clear DB and Restore
        db.cspDao().clearAll()
        assertEquals(0, db.cspDao().getAll().size)
        val restored = backupManager.restoreFromBackup(parsed.getOrThrow().payload)
        assertTrue(restored.isSuccess)
        assertEquals(1, db.cspDao().getAll().size)

        // Export CSV sanity check
        val table = ReportExportEngine.buildExportTable(
            type = ExportReportType.CSP_DIRECTORY,
            startDate = "2026-11-24",
            endDate = "2026-11-24",
            branchFilter = "ALL",
            cspFilter = "ALL",
            statusFilter = "ALL",
            csps = db.cspDao().observeAllWithOperators().first(),
            reports = emptyList(),
            targets = emptyList(),
            followUps = emptyList(),
            parameters = InitialSeedData.defaultParameters(),
            cyclesById = InitialSeedData.defaultCycles().associateBy { it.id },
            reportingMode = "CUMULATIVE"
        )
        val csvOut = ReportExportEngine.generateCsvString(table)
        assertTrue(csvOut.contains("CSP030"))
    }
}
