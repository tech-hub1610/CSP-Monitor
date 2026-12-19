package com.cspmonitor.app

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import com.cspmonitor.app.audit.AuditStatus
import com.cspmonitor.app.data.backup.BackupManager
import com.cspmonitor.app.data.db.CspMonitorDatabase
import com.cspmonitor.app.data.repository.AuditCreateResult
import com.cspmonitor.app.data.repository.AuditRepository
import com.cspmonitor.app.data.repository.CspMonitorRepository
import com.cspmonitor.app.data.repository.SubKoInput
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class AuditBackupTest {

    private lateinit var context: Context
    private lateinit var db: CspMonitorDatabase
    private lateinit var auditRepo: AuditRepository
    private lateinit var backup: BackupManager

    @Before
    fun setup() {
        context = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getPackageName(): String = "com.cspmonitor.app"
        }
        db = Room.inMemoryDatabaseBuilder(context, CspMonitorDatabase::class.java)
            .openHelperFactory(JvmSqliteSupportFactory())
            .allowMainThreadQueries()
            .build()
        auditRepo = AuditRepository(db)
        backup = BackupManager(context, db)
    }

    @After
    fun teardown() {
        db.close()
    }

    private suspend fun seedAudit(): Long {
        val cspRepo = CspMonitorRepository(db)
        assertTrue(
            cspRepo.createOrUpdateCsp(
                isEdit = false,
                cspId = "CSP-BK",
                cspName = "Backup Owner",
                mainKoContact = "9876500011",
                branchName = "Backup Branch",
                branchCode = "BK01",
                subKoAssigned = true,
                subKos = listOf(SubKoInput("Backup Sub", "9876500012")),
                isActive = true,
                remarks = ""
            ).isSuccess
        )
        val result = auditRepo.createDraft("CSP-BK", "2026-11-28", "Inspector")
        assertTrue(result is AuditCreateResult.Created)
        return (result as AuditCreateResult.Created).auditId
    }

    @Test
    fun backupFormatVersionTwo_includesAudits_andRestoresThem() = runTest {
        val auditId = seedAudit()
        val payload = backup.buildBackupPayload()
        assertEquals(3, payload.formatVersion)
        assertEquals(1, payload.audits.size)
        assertEquals(9, payload.auditSections.size)
        assertTrue(payload.auditOperators.isNotEmpty())

        val parsed = backup.parseAndValidateBackupJson(backup.serializeBackup()).getOrThrow()
        assertEquals(1, parsed.auditCount)
        assertEquals(AuditStatus.DRAFT, parsed.payload.audits.single().status)

        assertTrue(auditRepo.deleteDraft(auditId, "Inspector") is com.cspmonitor.app.data.repository.AuditSaveResult.Success)
        backup.restoreFromBackup(parsed.payload).getOrThrow()

        val restored = AuditRepository(db).getDetails(auditId)
        assertNotNull(restored)
        assertEquals(9, restored!!.sections.size)
        assertEquals(2, restored.operators.size)
        assertEquals("CSP-BK", restored.audit.cspId)
    }

    @Test
    fun versionOneBackup_remainsCompatible_andKeepsLocalAudits() = runTest {
        val auditId = seedAudit()
        val v2 = backup.buildBackupPayload()
        val v1 = v2.copy(
            formatVersion = 1,
            audits = emptyList(),
            auditSections = emptyList(),
            auditEvidence = emptyList(),
            auditOperators = emptyList(),
            auditRevisions = emptyList()
        )
        val parsed = backup.parseAndValidateBackupJson(
            kotlinx.serialization.json.Json { encodeDefaults = true }.encodeToString(
                com.cspmonitor.app.data.backup.CspMonitorBackupPayload.serializer(),
                v1
            )
        )
        assertTrue(parsed.isSuccess)
        backup.restoreFromBackup(v1).getOrThrow()
        assertNotNull(AuditRepository(db).getDetails(auditId))
    }

    @Test
    fun corruptedAuditReferences_areRejectedBeforeRestore() = runTest {
        seedAudit()
        val payload = backup.buildBackupPayload()
        val broken = payload.copy(
            auditSections = payload.auditSections.map { it.copy(auditId = 999_999L) }
        )
        val text = kotlinx.serialization.json.Json { encodeDefaults = true }
            .encodeToString(com.cspmonitor.app.data.backup.CspMonitorBackupPayload.serializer(), broken)
        val parsed = backup.parseAndValidateBackupJson(text)
        assertTrue(parsed.isFailure)
        assertTrue(parsed.exceptionOrNull()?.message.orEmpty().contains("audit sections"))
    }
}
