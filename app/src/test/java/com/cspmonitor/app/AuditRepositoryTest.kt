package com.cspmonitor.app

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import com.cspmonitor.app.audit.*
import com.cspmonitor.app.data.db.CspMonitorDatabase
import com.cspmonitor.app.data.repository.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class AuditRepositoryTest {

    private lateinit var context: Context
    private lateinit var db: CspMonitorDatabase
    private lateinit var cspRepo: CspMonitorRepository
    private lateinit var auditRepo: AuditRepository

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
        cspRepo = CspMonitorRepository(db)
        auditRepo = AuditRepository(db)
    }

    @After
    fun teardown() {
        db.close()
    }

    private suspend fun createCsp(id: String, subKos: List<SubKoInput> = emptyList()) {
        val result = cspRepo.createOrUpdateCsp(
            isEdit = false,
            cspId = id,
            cspName = "Owner $id",
            mainKoContact = "9876500000",
            branchName = "Main Branch",
            branchCode = "BR01",
            subKoAssigned = subKos.isNotEmpty(),
            subKos = subKos,
            isActive = true,
            remarks = ""
        )
        assertTrue(result.exceptionOrNull()?.message, result.isSuccess)
    }

    private suspend fun createDraft(cspId: String): Long {
        val result = auditRepo.createDraft(
            cspId = cspId,
            auditDate = "2026-11-28",
            inspectorName = "Inspector One",
            inspectorUserId = "user-1"
        )
        assertTrue(result.toString(), result is AuditCreateResult.Created)
        return (result as AuditCreateResult.Created).auditId
    }

    private fun answerFor(type: AuditFieldType, options: List<Pair<String, String>> = emptyList()): String =
        when (type) {
            AuditFieldType.YES_NO, AuditFieldType.YES_NO_NA -> "YES"
            AuditFieldType.PASS_FAIL_NA -> "PASS"
            AuditFieldType.NUMBER -> "0"
            AuditFieldType.DECIMAL -> "0"
            AuditFieldType.OPTIONS -> options.firstOrNull()?.first.orEmpty()
            AuditFieldType.TEXT -> "ok"
            AuditFieldType.DATE -> "2027-01-01"
        }

    private suspend fun fillAll(auditId: Long) {
        val details = auditRepo.getDetails(auditId)!!
        val operators = details.operators.map { it.toRef() }
        AuditSchema.sections.forEach { spec ->
            val existing = AuditJson.decodeSection(
                details.sections.first { it.sectionCode == spec.code }.dataJson
            )
            val answers = existing.answers.toMutableMap()
            spec.fields.filter { it.required }.forEach { field ->
                answers[field.key] = answerFor(field.type, field.options)
            }
            if (spec.code == AuditSectionCodes.VISIT) {
                answers["csp_opened"] = "YES"
            }
            if (spec.code == AuditSectionCodes.EQUIPMENT) {
                answers["atm_remarks"] = "MATM checked"
                answers["passbook_remarks"] = "Passbook printer checked"
            }
            if (spec.code == AuditSectionCodes.SUB_KO) {
                operators.filter { it.role == AuditRoles.SUB_KO }.forEach { op ->
                    AuditSubKoFields.required.forEach { field ->
                        answers[AuditSubKoFields.answerKey(op.slotIndex, field.key)] = answerFor(field.type)
                    }
                }
            }
            val state = existing.copy(answers = answers)
            val result = auditRepo.saveSection(auditId, spec.code, state, "Inspector One")
            assertTrue(result.toString(), result is AuditSaveResult.Success)
        }
        val evidenceRows = listOf(
            Triple(AuditSectionCodes.VISIT, "selfie", "selfie.jpg"),
            Triple(AuditSectionCodes.VISIT, "", "visit-photo.jpg"),
            Triple(AuditSectionCodes.EQUIPMENT, "", "device-setup.jpg"),
            Triple(AuditSectionCodes.EQUIPMENT, "", "cctv.jpg"),
            Triple(AuditSectionCodes.EQUIPMENT, "", "counter.jpg")
        )
        evidenceRows.forEach { (section, fieldKey, name) ->
            val evidence = auditRepo.addEvidence(
                auditId = auditId,
                sectionCode = section,
                fieldKey = fieldKey,
                evidenceType = AuditEvidenceType.PHOTO,
                uri = "content://test/$name",
                displayName = name
            )
            assertTrue(evidence.toString(), evidence is AuditSaveResult.Success)
        }
    }

    @Test
    fun draft_snapshotsCspAndEverySubKo_andResumesExistingDraft() = runTest {
        createCsp(
            "CSP-A",
            listOf(SubKoInput("Sub A", "9811111111"), SubKoInput("Sub B", "9822222222"))
        )
        val first = auditRepo.createDraft("CSP-A", "2026-11-28", "Inspector One")
        val created = first as AuditCreateResult.Created
        val details = auditRepo.getDetails(created.auditId)!!
        assertEquals(9, details.sections.size)
        assertEquals(3, details.operators.size) // Main KO + 2 Sub KOs
        assertTrue(details.audit.cspSnapshotJson.contains("Owner CSP-A"))
        assertTrue(details.audit.mainKoSnapshotJson.contains("Owner CSP-A"))
        assertTrue(details.audit.subKosSnapshotJson.contains("Sub A"))
        assertTrue(details.audit.subKosSnapshotJson.contains("Sub B"))
        assertEquals(AuditStatus.DRAFT, details.audit.status)
        assertEquals("Inspector One", details.audit.inspectorName)

        val section4 = details.sections.first { it.sectionCode == AuditSectionCodes.SUB_KO }
        val state4 = AuditJson.decodeSection(section4.dataJson)
        assertEquals("Sub A", state4.answers[AuditSubKoFields.answerKey(1, AuditSubKoFields.NAME)])
        assertEquals("Sub B", state4.answers[AuditSubKoFields.answerKey(2, AuditSubKoFields.NAME)])

        val second = auditRepo.createDraft("CSP-A", "2026-11-28", "Inspector One")
        assertTrue(second is AuditCreateResult.Existing)
        assertEquals(created.auditId, (second as AuditCreateResult.Existing).auditId)
    }

    @Test
    fun draft_survivesReopen_andSectionProgressIsPersisted() = runTest {
        createCsp("CSP-B")
        val auditId = createDraft("CSP-B")
        val state = AuditSectionState(answers = mapOf("shop_ownership" to "RENTED"), remarks = "Met the CSP")
        assertTrue(auditRepo.saveSection(auditId, AuditSectionCodes.VISIT, state, "Inspector") is AuditSaveResult.Success)

        val reopenedRepo = AuditRepository(db)
        val reopened = reopenedRepo.getDetails(auditId)!!
        val reopenSection = reopened.sections.first { it.sectionCode == AuditSectionCodes.VISIT }
        assertEquals("RENTED", AuditJson.decodeSection(reopenSection.dataJson).answers["shop_ownership"])
        assertEquals("Met the CSP", reopenSection.remarks)
        assertTrue(reopened.audit.completionPercent > 0)
    }

    @Test
    fun zeroSubKos_makeSectionFourNotApplicable() = runTest {
        createCsp("CSP-C")
        val auditId = createDraft("CSP-C")
        val validation = auditRepo.validationFor(auditId)!!
        val section4 = validation.completions.first { it.code == AuditSectionCodes.SUB_KO }
        assertEquals(AuditSectionStatus.NOT_APPLICABLE, section4.status)
        assertEquals(100, section4.percent)
    }

    @Test
    fun submission_validates_locksAudit_andProtectsAgainstDuplicates() = runTest {
        createCsp("CSP-D", listOf(SubKoInput("Sub D", "9833333333")))
        val auditId = createDraft("CSP-D")

        val tooEarly = auditRepo.submit(auditId, "Inspector")
        assertTrue(tooEarly is AuditSubmitResult.ValidationFailed)
        assertTrue((tooEarly as AuditSubmitResult.ValidationFailed).result.issues.isNotEmpty())

        fillAll(auditId)
        val submitted = auditRepo.submit(auditId, "Inspector")
        assertTrue(submitted.toString(), submitted is AuditSubmitResult.Success)
        val saved = auditRepo.getDetails(auditId)!!
        assertEquals(AuditStatus.SUBMITTED, saved.audit.status)
        assertNotNull(saved.audit.submittedAt)
        assertEquals(2, saved.audit.revisionNumber)
        assertTrue(saved.audit.riskStatus != AuditRiskStatus.UNASSESSED)
        assertEquals(5, saved.evidence.size)

        val duplicate = auditRepo.submit(auditId, "Inspector")
        assertTrue(duplicate is AuditSubmitResult.Error)

        val editAfterSubmit = auditRepo.saveSection(
            auditId,
            AuditSectionCodes.VISIT,
            AuditSectionState(answers = mapOf("shop_ownership" to "OWNED")),
            "Inspector"
        )
        assertTrue(editAfterSubmit is AuditSaveResult.Error)

        val deleteAfterSubmit = auditRepo.deleteDraft(auditId, "Inspector")
        assertTrue(deleteAfterSubmit is AuditSaveResult.Error)
    }

    @Test
    fun submittedAudit_keepsHistoricalSnapshot_whenCspChanges() = runTest {
        createCsp("CSP-E")
        val auditId = createDraft("CSP-E")
        val before = auditRepo.getDetails(auditId)!!
        val csp = db.cspDao().getById("CSP-E")!!
        db.cspDao().update(csp.copy(cspName = "Renamed Owner"))

        val after = auditRepo.getDetails(auditId)!!
        assertEquals(before.audit.cspSnapshotJson, after.audit.cspSnapshotJson)
        assertTrue(after.audit.cspSnapshotJson.contains("Owner CSP-E"))
        assertFalse(after.audit.cspSnapshotJson.contains("Renamed Owner"))
    }

    @Test
    fun deleteDraft_worksForDrafts_andLogsActivity() = runTest {
        createCsp("CSP-F")
        val auditId = createDraft("CSP-F")
        assertTrue(auditRepo.deleteDraft(auditId, "Inspector") is AuditSaveResult.Success)
        assertNull(auditRepo.getDetails(auditId))
        val logs = db.settingsAndCommsDao().getAllLogs()
        assertTrue(logs.any { it.category == "AUDIT" && it.title.contains("deleted") })
    }

    @Test
    fun auditHistory_returnsAuditsForCsp() = runTest {
        createCsp("CSP-G")
        val auditId = createDraft("CSP-G")
        val history = auditRepo.observeForCsp("CSP-G").first()
        assertEquals(1, history.size)
        assertEquals(auditId, history.first().id)
    }

    @Test
    fun highRisk_isStoredWhenThreeIndicatorsAreSelected() = runTest {
        createCsp("CSP-H")
        val auditId = createDraft("CSP-H")
        fillAll(auditId)
        val details = auditRepo.getDetails(auditId)!!
        val fraudSection = details.sections.first { it.sectionCode == AuditSectionCodes.FRAUD_FLAGS }
        val state = AuditJson.decodeSection(fraudSection.dataJson)
        val flagged = AuditFraudFlags.all.take(3).map { it.key }.toSet()
        auditRepo.saveSection(
            auditId,
            AuditSectionCodes.FRAUD_FLAGS,
            state.copy(
                answers = state.answers + flagged.associateWith { "YES" }
            ),
            "Inspector"
        )
        val submitted = auditRepo.submit(auditId, "Inspector")
        assertTrue(submitted.toString(), submitted is AuditSubmitResult.Success)
        assertEquals(AuditRiskStatus.HIGH, auditRepo.getDetails(auditId)!!.audit.riskStatus)
    }

    @Test
    fun cashSection_persistsDerivedRollingAndStatus() = runTest {
        createCsp("CSP-M")
        val auditId = createDraft("CSP-M")
        val state = AuditSectionState(
            answers = mapOf(
                "closing_balance" to "1000",
                "physical_cash" to "500",
                "cash_received" to "2000",
                "cash_paid" to "1000"
            )
        )
        assertTrue(auditRepo.saveSection(auditId, AuditSectionCodes.CASH, state, "Inspector") is AuditSaveResult.Success)
        val saved = AuditJson.decodeSection(
            auditRepo.getDetails(auditId)!!.sections.first { it.sectionCode == AuditSectionCodes.CASH }.dataJson
        )
        assertEquals("1500.00", saved.answers["total_cash_rolling"])
        assertEquals(AuditCash.RED_FLAG, saved.answers["cash_status"])
    }

    @Test
    fun inactiveCsp_cannotBeAudited() = runTest {
        createCsp("CSP-I")
        val csp = db.cspDao().getById("CSP-I")!!
        db.cspDao().update(csp.copy(isActive = false))
        val result = auditRepo.createDraft("CSP-I", "2026-11-28", "Inspector")
        assertTrue(result is AuditCreateResult.Error)
    }

    @Test
    fun evidenceMetadata_isStoredAndRemovedSafely() = runTest {
        createCsp("CSP-J")
        val auditId = createDraft("CSP-J")
        val added = auditRepo.addEvidence(
            auditId = auditId,
            sectionCode = AuditSectionCodes.SIGNAGE,
            evidenceType = AuditEvidenceType.PHOTO,
            uri = "content://test/signage.jpg",
            displayName = "signage.jpg",
            description = "Front banner",
            metadataJson = """{"size":1024,"mime":"image/jpeg"}"""
        )
        assertTrue(added is AuditSaveResult.Success)
        val details = auditRepo.getDetails(auditId)!!
        val evidence = details.evidence.single()
        assertEquals("signage.jpg", evidence.displayName)
        assertEquals("Front banner", evidence.description)
        assertEquals(AuditSectionCodes.SIGNAGE, evidence.sectionCode)
        assertTrue(evidence.metadataJson.contains("image/jpeg"))

        assertTrue(auditRepo.deleteEvidence(evidence.id) is AuditSaveResult.Success)
        assertTrue(auditRepo.getDetails(auditId)!!.evidence.isEmpty())
        // Removing a stale reference reports an error instead of crashing.
        assertTrue(auditRepo.deleteEvidence(evidence.id) is AuditSaveResult.Error)
    }

    @Test
    fun previewValidation_reportsSectionsAndRiskWithoutWriting() = runTest {
        createCsp("CSP-K")
        val auditId = createDraft("CSP-K")
        val before = auditRepo.getDetails(auditId)!!.audit.updatedAt
        val validation = auditRepo.validationFor(auditId)!!
        assertEquals(9, validation.completions.size)
        assertEquals(AuditRiskStatus.LOW, validation.risk.status)
        assertTrue(validation.issues.isNotEmpty())
        assertEquals(before, auditRepo.getDetails(auditId)!!.audit.updatedAt)
    }

    @Test
    fun auditRemarks_areSavedOnDraft_andLockedAfterSubmission() = runTest {
        createCsp("CSP-L")
        val auditId = createDraft("CSP-L")
        assertTrue(auditRepo.updateRemarks(auditId, "Closing note") is AuditSaveResult.Success)
        assertEquals("Closing note", auditRepo.getDetails(auditId)!!.audit.remarks)

        fillAll(auditId)
        assertTrue(auditRepo.submit(auditId, "Inspector") is AuditSubmitResult.Success)
        assertTrue(auditRepo.updateRemarks(auditId, "Changed") is AuditSaveResult.Error)
        assertEquals("Closing note", auditRepo.getDetails(auditId)!!.audit.remarks)
    }

    @Test
    fun selfieRule_requiresSelfieWhenOpen_andRemarksWhenClosed() = runTest {
        createCsp("CSP-N")
        val auditId = createDraft("CSP-N")
        val section = auditRepo.getDetails(auditId)!!
            .sections.first { it.sectionCode == AuditSectionCodes.VISIT }
        val base = AuditJson.decodeSection(section.dataJson)

        // No explicit choice yet -> validator asks for it.
        var validation = auditRepo.validationFor(auditId)!!
        assertTrue(validation.issues.any { it.fieldKey == "csp_opened" })

        // Closed without remarks -> remarks mandatory.
        auditRepo.saveSection(
            auditId,
            AuditSectionCodes.VISIT,
            base.copy(answers = base.answers + mapOf("csp_opened" to "NO", "csp_opening_remarks" to "")),
            "Inspector"
        )
        validation = auditRepo.validationFor(auditId)!!
        assertTrue(validation.issues.any { it.fieldKey == "csp_opening_remarks" })
        assertFalse(validation.issues.any { it.fieldKey == "selfie" })

        // Closed with remarks -> no selfie requirement.
        auditRepo.saveSection(
            auditId,
            AuditSectionCodes.VISIT,
            base.copy(
                answers = base.answers + mapOf(
                    "csp_opened" to "NO",
                    "csp_opening_remarks" to "Shutter closed at visit"
                )
            ),
            "Inspector"
        )
        validation = auditRepo.validationFor(auditId)!!
        assertFalse(validation.issues.any { it.fieldKey == "selfie" })
        assertFalse(validation.issues.any { it.fieldKey == "csp_opening_remarks" })

        // Open without selfie -> selfie mandatory.
        auditRepo.saveSection(
            auditId,
            AuditSectionCodes.VISIT,
            base.copy(answers = base.answers + mapOf("csp_opened" to "YES", "csp_opening_remarks" to "")),
            "Inspector"
        )
        validation = auditRepo.validationFor(auditId)!!
        assertTrue(validation.issues.any { it.fieldKey == "selfie" })

        auditRepo.addEvidence(
            auditId = auditId,
            sectionCode = AuditSectionCodes.VISIT,
            fieldKey = "selfie",
            evidenceType = AuditEvidenceType.PHOTO,
            uri = "content://test/selfie.jpg",
            displayName = "selfie.jpg"
        )
        validation = auditRepo.validationFor(auditId)!!
        assertFalse(validation.issues.any { it.fieldKey == "selfie" })
    }

    @Test
    fun adminReview_editAndDelete_areRecordedInHistory() = runTest {
        createCsp("CSP-O")
        val auditId = createDraft("CSP-O")
        fillAll(auditId)
        assertTrue(auditRepo.submit(auditId, "Inspector") is AuditSubmitResult.Success)

        val rejected = auditRepo.adminReview(auditId, AuditStatus.REJECTED, "Banner missing", "Admin")
        assertTrue(rejected is AuditSaveResult.Success)
        var details = auditRepo.getDetails(auditId)!!
        assertEquals(AuditStatus.REJECTED, details.audit.status)
        assertEquals("Banner missing", details.audit.adminRemarks)
        assertEquals("Admin", details.audit.reviewedBy)

        val visit = details.sections.first { it.sectionCode == AuditSectionCodes.VISIT }
        val state = AuditJson.decodeSection(visit.dataJson)
        val edit = auditRepo.saveSection(
            auditId,
            AuditSectionCodes.VISIT,
            state.copy(answers = state.answers + ("shop_ownership" to "RENTED")),
            "Admin",
            allowLockedEdit = true
        )
        assertTrue(edit is AuditSaveResult.Success)
        details = auditRepo.getDetails(auditId)!!
        assertEquals(
            "RENTED",
            AuditJson.decodeSection(
                details.sections.first { it.sectionCode == AuditSectionCodes.VISIT }.dataJson
            ).answers["shop_ownership"]
        )
        val revisions = db.auditDao().getRevisions(auditId)
        assertTrue(revisions.any { it.changeType == "ADMIN_EDIT" })
        assertTrue(revisions.any { it.changeType == "ADMIN_REJECTED" })

        assertTrue(auditRepo.adminDeleteAudit(auditId, "Admin") is AuditSaveResult.Success)
        assertNull(auditRepo.getDetails(auditId))
        assertTrue(
            db.settingsAndCommsDao().getAllLogs().any {
                it.category == "AUDIT" && it.title.contains("deleted by administrator")
            }
        )
    }


    @Test
    fun findings_requireSubmittedAudit_andTrackCorrectiveActions() = runTest {
        createCsp("CSP-FND")
        val auditId = createDraft("CSP-FND")

        val onDraft = auditRepo.createFinding(
            auditId = auditId,
            title = "Too early",
            actor = "Admin"
        )
        assertTrue(onDraft is AuditSaveResult.Error)

        fillAll(auditId)
        assertTrue(auditRepo.submit(auditId, "Inspector") is AuditSubmitResult.Success)

        val created = auditRepo.createFinding(
            auditId = auditId,
            title = "Banner missing at counter",
            description = "RuPay banner not displayed",
            severity = AuditFindingSeverity.HIGH,
            assignedTo = "Main Owner",
            dueDate = "2026-12-15",
            sectionCode = AuditSectionCodes.SIGNAGE,
            sourceKey = "rupay",
            actor = "Admin"
        )
        assertTrue(created is AuditSaveResult.Success)

        val finding = auditRepo.findings.first().single()
        assertEquals(AuditFindingStatus.OPEN, finding.status)
        assertEquals(AuditFindingSeverity.HIGH, finding.severity)
        assertEquals("CSP-FND", finding.cspId)
        assertEquals(1, auditRepo.observeActionsForFinding(finding.id).first().size)

        val withoutRemarks = auditRepo.updateFindingStatus(
            finding.id,
            AuditFindingStatus.RESOLVED,
            "",
            "Admin"
        )
        assertTrue(withoutRemarks is AuditSaveResult.Error)

        val resolved = auditRepo.updateFindingStatus(
            finding.id,
            AuditFindingStatus.RESOLVED,
            "Banner installed and photographed",
            "Admin"
        )
        assertTrue(resolved is AuditSaveResult.Success)
        val resolvedEntity = db.auditDao().getFinding(finding.id)!!
        assertEquals(AuditFindingStatus.RESOLVED, resolvedEntity.status)
        assertNotNull(resolvedEntity.closedAt)
        assertEquals("Banner installed and photographed", resolvedEntity.closureRemarks)
        assertEquals(2, auditRepo.observeActionsForFinding(finding.id).first().size)

        assertTrue(
            auditRepo.addFindingFollowUp(
                finding.id,
                "Supervisor re-verified on site",
                "Admin"
            ) is AuditSaveResult.Success
        )
        assertEquals(3, auditRepo.observeActionsForFinding(finding.id).first().size)

        assertTrue(auditRepo.deleteFinding(finding.id, "Admin") is AuditSaveResult.Success)
        assertTrue(auditRepo.findings.first().isEmpty())
        assertNull(db.auditDao().getFinding(finding.id))
    }

    @Test
    fun deletingAudit_cascadesFindings() = runTest {
        createCsp("CSP-CAS")
        val auditId = createDraft("CSP-CAS")
        fillAll(auditId)
        assertTrue(auditRepo.submit(auditId, "Inspector") is AuditSubmitResult.Success)
        assertTrue(
            auditRepo.createFinding(auditId, "Cash variance", actor = "Admin") is AuditSaveResult.Success
        )
        val finding = auditRepo.findings.first().single()
        assertTrue(auditRepo.adminDeleteAudit(auditId, "Admin") is AuditSaveResult.Success)
        assertNull(db.auditDao().getFinding(finding.id))
    }

    @Test
    fun createDraft_leavesOptionsDeselectedByDefault_andXlsxExportSucceeds() = runTest {
        createCsp("CSP-DEF")
        val auditId = createDraft("CSP-DEF")
        val details = auditRepo.getDetails(auditId)!!

        val visitState = AuditJson.decodeSection(
            details.sections.first { it.sectionCode == AuditSectionCodes.VISIT }.dataJson
        )
        assertNull(visitState.answers["outlet_active"])
        assertNull(visitState.answers["shop_ownership"])

        val cashState = AuditJson.decodeSection(
            details.sections.first { it.sectionCode == AuditSectionCodes.CASH }.dataJson
        )
        assertTrue(cashState.answers.isEmpty())

        val fraudState = AuditJson.decodeSection(
            details.sections.first { it.sectionCode == AuditSectionCodes.FRAUD_FLAGS }.dataJson
        )
        assertTrue(fraudState.answers.isEmpty())

        val out = java.io.ByteArrayOutputStream()
        com.cspmonitor.app.export.AuditReportExporter.writeXlsx(details, out)
        val bytes = out.toByteArray()
        assertTrue(bytes.size > 100)
        assertEquals('P'.code.toByte(), bytes[0])
        assertEquals('K'.code.toByte(), bytes[1])

        val zipEntries = mutableMapOf<String, String>()
        java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                zipEntries[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                entry = zis.nextEntry
            }
        }
        val sheetXml = zipEntries.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheetXml.contains("SBI CSP AUDIT REPORT ( GPWS )"))
        assertTrue(sheetXml.contains("CSP Basic Info"))
        assertTrue(sheetXml.contains("cash verification"))
        assertTrue(sheetXml.contains("Transaction verification With Slip"))
        assertTrue(sheetXml.contains("Infrastructure Checklist"))
        assertTrue(sheetXml.contains("Banner &amp; Certificate Display in CSP outlet"))
        assertTrue(sheetXml.contains("CSP Mandatory Document"))
        assertTrue(sheetXml.contains("Fraudulent activity"))
        assertFalse(sheetXml.contains("Customer feedback"))
    }

}
