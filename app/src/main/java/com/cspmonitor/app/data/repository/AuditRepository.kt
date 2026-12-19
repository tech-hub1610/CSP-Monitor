package com.cspmonitor.app.data.repository

import androidx.room.withTransaction
import com.cspmonitor.app.audit.*
import com.cspmonitor.app.data.db.*
import com.cspmonitor.app.online.RemoteDeleteQueue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

data class AuditSummary(
    val total: Int = 0,
    val drafts: Int = 0,
    val submitted: Int = 0,
    val highRisk: Int = 0,
    val mediumRisk: Int = 0,
    val lowRisk: Int = 0,
    val unassessed: Int = 0,
    val lastSubmittedAt: Long? = null
)

sealed interface AuditCreateResult {
    data class Created(val auditId: Long, val auditCode: String) : AuditCreateResult
    data class Existing(val auditId: Long, val auditCode: String) : AuditCreateResult
    data class Error(val message: String) : AuditCreateResult
}

sealed interface AuditSaveResult {
    data object Success : AuditSaveResult
    data class Error(val message: String) : AuditSaveResult
}

sealed interface AuditSubmitResult {
    data class Success(val auditId: Long, val auditCode: String) : AuditSubmitResult
    data class ValidationFailed(val result: AuditValidationResult) : AuditSubmitResult
    data class Error(val message: String) : AuditSubmitResult
}

class AuditRepository(private val db: CspMonitorDatabase) {

    private val auditDao = db.auditDao()

    val audits: Flow<List<AuditEntity>> = auditDao.observeAll()
    val drafts: Flow<List<AuditEntity>> = auditDao.observeByStatus(AuditStatus.DRAFT)
    val submitted: Flow<List<AuditEntity>> = auditDao.observeByStatus(AuditStatus.SUBMITTED)
    val summary: Flow<AuditSummary> = auditDao.observeAll().map { list ->
        AuditSummary(
            total = list.size,
            drafts = list.count { it.status == AuditStatus.DRAFT },
            submitted = list.count { it.status == AuditStatus.SUBMITTED },
            highRisk = list.count { it.riskStatus == AuditRiskStatus.HIGH },
            mediumRisk = list.count { it.riskStatus == AuditRiskStatus.MEDIUM },
            lowRisk = list.count { it.riskStatus == AuditRiskStatus.LOW },
            unassessed = list.count { it.riskStatus == AuditRiskStatus.UNASSESSED },
            lastSubmittedAt = list.filter { it.status == AuditStatus.SUBMITTED }
                .maxOfOrNull { it.submittedAt ?: it.updatedAt }
        )
    }

    fun observeForCsp(cspId: String): Flow<List<AuditEntity>> = auditDao.observeForCsp(cspId)

    fun observeAudit(auditId: Long): Flow<AuditEntity?> = auditDao.observeById(auditId)

    fun observeDetails(auditId: Long): Flow<AuditWithDetails?> = auditDao.observeDetails(auditId)

    suspend fun getDetails(auditId: Long): AuditWithDetails? = auditDao.getDetails(auditId)

    suspend fun findDraft(cspId: String): AuditEntity? =
        auditDao.findLatestForCspByStatus(cspId, AuditStatus.DRAFT)

    suspend fun createDraft(
        cspId: String,
        auditDate: String,
        inspectorName: String,
        inspectorUserId: String? = null,
        bcName: String = "",
        latitude: Double? = null,
        longitude: Double? = null,
        locationText: String = "",
        actor: String = inspectorName.ifBlank { "Supervisor" }
    ): AuditCreateResult = runCatching {
        db.withTransaction {
            val source = db.cspDao().getByIdWithOperators(cspId)
                ?: return@withTransaction AuditCreateResult.Error("CSP $cspId was not found")
            if (!source.csp.isActive) {
                return@withTransaction AuditCreateResult.Error("CSP $cspId is inactive and cannot be audited")
            }
            auditDao.findLatestForCspByStatus(cspId, AuditStatus.DRAFT)?.let {
                return@withTransaction AuditCreateResult.Existing(it.id, it.auditCode)
            }

            val now = System.currentTimeMillis()
            val bundle = AuditSnapshotFactory.build(source, now)
            val auditCode = newAuditCode(auditDate)
            val previousAddress = auditDao.getLatestFinishedDetailsForCsp(cspId)
                ?.sections
                ?.firstOrNull { it.sectionCode == AuditSectionCodes.VISIT }
                ?.let { AuditJson.decodeSection(it.dataJson).answers["csp_address"] }
                ?.trim()
                .orEmpty()
            val resolvedAddress = previousAddress
                .ifBlank { source.csp.remarks.trim() }
                .ifBlank { locationText.trim() }

            val audit = AuditEntity(
                auditCode = auditCode,
                cspId = cspId,
                auditDate = auditDate,
                createdAt = now,
                updatedAt = now,
                inspectorName = inspectorName,
                inspectorUserId = inspectorUserId,
                status = AuditStatus.DRAFT,
                completionPercent = 0,
                riskStatus = AuditRiskStatus.UNASSESSED,
                reviewStatus = AuditReviewStatus.NOT_REVIEWED,
                revisionNumber = 1,
                cspSnapshotJson = bundle.cspJson,
                mainKoSnapshotJson = bundle.mainKoJson,
                subKosSnapshotJson = bundle.subKosJson,
                operatorsSnapshotJson = bundle.operatorsJson,
                visitTimestamp = now,
                latitude = latitude,
                longitude = longitude,
                locationText = locationText
            )
            val auditId = auditDao.insertAudit(audit)

            val subKoCount = bundle.operators.count { it.role == AuditRoles.SUB_KO }
            val sections = AuditSchema.sections.sortedBy { it.sortOrder }.map { spec ->
                val initialStatus = when {
                    spec.code == AuditSectionCodes.SUB_KO && subKoCount == 0 -> AuditSectionStatus.NOT_APPLICABLE
                    spec.code == AuditSectionCodes.EVIDENCE -> AuditSectionStatus.COMPLETE
                    spec.code == AuditSectionCodes.FRAUD_FLAGS -> AuditSectionStatus.COMPLETE
                    else -> AuditSectionStatus.NOT_STARTED
                }
                AuditSectionEntity(
                    auditId = auditId,
                    sectionCode = spec.code,
                    sectionTitle = spec.title,
                    sortOrder = spec.sortOrder,
                    status = initialStatus,
                    completionPercent = if (initialStatus == AuditSectionStatus.COMPLETE ||
                        initialStatus == AuditSectionStatus.NOT_APPLICABLE
                    ) 100 else 0,
                    dataJson = AuditJson.encodeSection(defaultState(spec, bundle.operators, bcName, resolvedAddress)),
                    remarks = "",
                    updatedAt = now
                )
            }
            auditDao.insertSections(sections)

            auditDao.insertOperators(
                bundle.operators.map { op ->
                    AuditOperatorEntity(
                        auditId = auditId,
                        sourceOperatorId = op.sourceOperatorId,
                        role = op.role,
                        slotIndex = op.slotIndex,
                        operatorName = op.operatorName,
                        contactNumber = op.contactNumber,
                        isActiveAtAudit = op.isActive,
                        createdAt = now
                    )
                }
            )

            val revisionSnapshot = AuditJson.codec.encodeToString(
                AuditRevisionSnapshot(
                    auditCode = auditCode,
                    status = AuditStatus.DRAFT,
                    sections = sections.associate { it.sectionCode to AuditJson.decodeSection(it.dataJson) }
                )
            )
            auditDao.insertRevision(
                AuditRevisionEntity(
                    auditId = auditId,
                    revisionNumber = 1,
                    changeType = "DRAFT_CREATED",
                    snapshotJson = revisionSnapshot,
                    actor = actor,
                    createdAt = now
                )
            )

            log(
                title = "Audit draft created",
                details = "$auditCode for $cspId (${source.operators.count { it.isActive && it.role == AuditRoles.SUB_KO }} Sub KO(s))",
                actor = actor,
                timestamp = now
            )
            AuditCreateResult.Created(auditId, auditCode)
        }
    }.getOrElse { AuditCreateResult.Error(it.message ?: "Could not create audit draft") }

    suspend fun saveSection(
        auditId: Long,
        sectionCode: String,
        state: AuditSectionState,
        actor: String,
        allowLockedEdit: Boolean = false
    ): AuditSaveResult = runCatching {
        db.withTransaction {
            val audit = auditDao.getById(auditId)
                ?: error("Audit not found")
            if (audit.status != AuditStatus.DRAFT && !allowLockedEdit) {
                error("Submitted audits are read-only. Create a correction revision instead.")
            }
            val section = auditDao.getSection(auditId, sectionCode)
                ?: error("Audit section $sectionCode not found")
            val spec = AuditSchema.section(sectionCode)
                ?: error("Unknown audit section $sectionCode")

            val normalized = normalizeState(sectionCode, state)
            val operands = auditDao.getOperators(auditId).map { it.toRef() }
            val states = auditDao.getSections(auditId).associate { row ->
                row.sectionCode to if (row.sectionCode == sectionCode) normalized else AuditJson.decodeSection(row.dataJson)
            }
            val completion = AuditProgress.evaluate(spec, normalized, operands)
            val completions = AuditProgress.evaluateAll(states, operands)
            val overall = AuditProgress.overall(completions)
            val risk = AuditRiskEngine.evaluate(states)
            val now = System.currentTimeMillis()

            auditDao.updateSection(
                section.copy(
                    status = completion.status,
                    completionPercent = completion.percent,
                    dataJson = AuditJson.encodeSection(normalized),
                    remarks = normalized.remarks,
                    updatedAt = now
                )
            )
            auditDao.getSections(auditId)
                .filter { it.sectionCode != sectionCode }
                .forEach { row ->
                    val rowCompletion = completions.firstOrNull { it.code == row.sectionCode }
                    if (rowCompletion != null &&
                        (row.status != rowCompletion.status || row.completionPercent != rowCompletion.percent)
                    ) {
                        auditDao.updateSection(
                            row.copy(
                                status = rowCompletion.status,
                                completionPercent = rowCompletion.percent,
                                updatedAt = now
                            )
                        )
                    }
                }
            val lockedEdit = audit.status != AuditStatus.DRAFT
            val revisionNumber = if (lockedEdit) audit.revisionNumber + 1 else audit.revisionNumber
            auditDao.updateAudit(
                audit.copy(
                    completionPercent = overall,
                    riskStatus = risk.status,
                    updatedAt = now,
                    revisionNumber = revisionNumber
                )
            )
            if (lockedEdit) {
                auditDao.insertRevision(
                    AuditRevisionEntity(
                        auditId = auditId,
                        revisionNumber = revisionNumber,
                        changeType = "ADMIN_EDIT",
                        snapshotJson = AuditJson.codec.encodeToString(
                            AuditRevisionSnapshot(
                                auditCode = audit.auditCode,
                                status = audit.status,
                                submittedAt = audit.submittedAt,
                                sections = states
                            )
                        ),
                        actor = actor,
                        reason = "Administrator edited submitted audit",
                        createdAt = now
                    )
                )
                log(
                    title = "Submitted audit edited by administrator",
                    details = "${audit.auditCode} · ${audit.cspId} · revision $revisionNumber",
                    actor = actor,
                    timestamp = now
                )
            }
        }
        AuditSaveResult.Success
    }.getOrElse { AuditSaveResult.Error(it.message ?: "Could not save section") }

    suspend fun addEvidence(
        auditId: Long,
        sectionCode: String,
        fieldKey: String = "",
        evidenceType: String,
        uri: String,
        displayName: String,
        description: String = "",
        metadataJson: String = "{}",
        allowLockedEdit: Boolean = false
    ): AuditSaveResult = runCatching {
        require(uri.isNotBlank()) { "Evidence file reference is empty" }
        db.withTransaction {
            val audit = auditDao.getById(auditId) ?: error("Audit not found")
            if (audit.status != AuditStatus.DRAFT && !allowLockedEdit) {
                error("Submitted audits are read-only")
            }
            auditDao.getSection(auditId, sectionCode) ?: error("Unknown audit section $sectionCode")
            auditDao.insertEvidence(
                AuditEvidenceEntity(
                    auditId = auditId,
                    sectionCode = sectionCode,
                    fieldKey = fieldKey,
                    evidenceType = evidenceType,
                    uri = uri,
                    displayName = displayName,
                    description = description,
                    metadataJson = metadataJson
                )
            )
            auditDao.updateAudit(audit.copy(updatedAt = System.currentTimeMillis()))
        }
        AuditSaveResult.Success
    }.getOrElse { AuditSaveResult.Error(it.message ?: "Could not attach evidence") }

    suspend fun deleteEvidence(evidenceId: Long, allowLockedEdit: Boolean = false): AuditSaveResult = runCatching {
        var remoteId = ""
        val result = db.withTransaction {
            val evidence = auditDao.getEvidenceById(evidenceId)
                ?: return@withTransaction AuditSaveResult.Error("Evidence not found")
            val audit = auditDao.getById(evidence.auditId)
                ?: return@withTransaction AuditSaveResult.Error("Audit not found")
            if (audit.status != AuditStatus.DRAFT && !allowLockedEdit) {
                return@withTransaction AuditSaveResult.Error("Submitted audits are read-only")
            }
            remoteId = evidence.remoteId
            auditDao.deleteEvidence(evidenceId)
            auditDao.updateAudit(audit.copy(updatedAt = System.currentTimeMillis()))
            AuditSaveResult.Success
        }
        if (result == AuditSaveResult.Success && remoteId.isNotBlank()) {
            RemoteDeleteQueue.record("audit_evidence", remoteId)
        }
        result
    }.getOrElse { AuditSaveResult.Error(it.message ?: "Could not remove evidence") }

    suspend fun updateLocation(
        auditId: Long,
        latitude: Double?,
        longitude: Double?,
        locationText: String
    ): AuditSaveResult = runCatching {
        db.withTransaction {
            val audit = auditDao.getById(auditId) ?: error("Audit not found")
            if (audit.status != AuditStatus.DRAFT) error("Submitted audits are read-only")
            auditDao.updateAudit(
                audit.copy(
                    latitude = latitude,
                    longitude = longitude,
                    locationText = locationText,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        AuditSaveResult.Success
    }.getOrElse { AuditSaveResult.Error(it.message ?: "Could not save location") }

    suspend fun updateRemarks(auditId: Long, remarks: String): AuditSaveResult = runCatching {
        db.withTransaction {
            val audit = auditDao.getById(auditId) ?: error("Audit not found")
            if (audit.status != AuditStatus.DRAFT) error("Submitted audits are read-only")
            auditDao.updateAudit(
                audit.copy(remarks = remarks, updatedAt = System.currentTimeMillis())
            )
        }
        AuditSaveResult.Success
    }.getOrElse { AuditSaveResult.Error(it.message ?: "Could not save remarks") }

    suspend fun logDraftSaved(auditId: Long, actor: String) {
        val audit = auditDao.getById(auditId) ?: return
        if (audit.status != AuditStatus.DRAFT) return
        log(
            title = "Audit draft saved",
            details = "${audit.auditCode} · ${audit.cspId} · ${audit.completionPercent}% complete",
            actor = actor
        )
    }

    suspend fun submit(auditId: Long, actor: String): AuditSubmitResult = runCatching {
        db.withTransaction {
            val details = auditDao.getDetails(auditId)
                ?: return@withTransaction AuditSubmitResult.Error("Audit not found")
            if (details.audit.status != AuditStatus.DRAFT) {
                return@withTransaction AuditSubmitResult.Error(
                    "This audit is already ${AuditStatus.label(details.audit.status).lowercase()} and cannot be submitted again."
                )
            }
            val sections = details.sections.associate { it.sectionCode to AuditJson.decodeSection(it.dataJson) }
            val operators = details.operators.map { it.toRef() }
            val evidenceCounts = details.evidence.groupingBy { it.sectionCode }.eachCount()
            val evidenceFieldCounts = details.evidence
                .groupingBy { "${it.sectionCode}:${it.fieldKey}" }
                .eachCount()
            val validation = AuditValidator.validate(
                sections = sections,
                operators = operators,
                evidenceCounts = evidenceCounts,
                evidenceFieldCounts = evidenceFieldCounts
            )
            if (!validation.isValid) {
                return@withTransaction AuditSubmitResult.ValidationFailed(validation)
            }

            val now = System.currentTimeMillis()
            val revisionNumber = details.audit.revisionNumber + 1
            details.sections.forEach { row ->
                val rowCompletion = validation.completions.firstOrNull { it.code == row.sectionCode }
                if (rowCompletion != null &&
                    (row.status != rowCompletion.status || row.completionPercent != rowCompletion.percent)
                ) {
                    auditDao.updateSection(
                        row.copy(
                            status = rowCompletion.status,
                            completionPercent = rowCompletion.percent,
                            updatedAt = now
                        )
                    )
                }
            }
            val updated = details.audit.copy(
                status = AuditStatus.SUBMITTED,
                submittedAt = now,
                updatedAt = now,
                completionPercent = validation.overallPercent,
                riskStatus = validation.risk.status,
                reviewStatus = AuditReviewStatus.NOT_REVIEWED,
                revisionNumber = revisionNumber
            )
            auditDao.updateAudit(updated)
            auditDao.insertRevision(
                AuditRevisionEntity(
                    auditId = auditId,
                    revisionNumber = revisionNumber,
                    changeType = "SUBMITTED",
                    snapshotJson = AuditJson.codec.encodeToString(
                        AuditRevisionSnapshot(
                            auditCode = updated.auditCode,
                            status = AuditStatus.SUBMITTED,
                            submittedAt = now,
                            sections = sections
                        )
                    ),
                    actor = actor,
                    reason = "Initial submission",
                    createdAt = now
                )
            )
            log(
                title = "Audit submitted",
                details = "${updated.auditCode} · ${updated.cspId} · ${validation.overallPercent}% · ${AuditRiskStatus.label(validation.risk.status)}",
                actor = actor,
                timestamp = now
            )
            AuditSubmitResult.Success(auditId, updated.auditCode)
        }
    }.getOrElse { AuditSubmitResult.Error(it.message ?: "Could not submit audit") }

    suspend fun deleteDraft(auditId: Long, actor: String): AuditSaveResult = runCatching {
        var code = ""
        db.withTransaction {
            val audit = auditDao.getById(auditId) ?: error("Audit not found")
            if (audit.status != AuditStatus.DRAFT) {
                error("Only drafts can be deleted. Submitted audits are preserved.")
            }
            code = audit.auditCode
            auditDao.deleteAuditById(auditId)
            log(
                title = "Audit draft deleted",
                details = "${audit.auditCode} · ${audit.cspId}",
                actor = actor
            )
        }
        if (code.isNotBlank()) RemoteDeleteQueue.record("audits", code)
        AuditSaveResult.Success
    }.getOrElse { AuditSaveResult.Error(it.message ?: "Could not delete draft") }

    suspend fun validationFor(auditId: Long): AuditValidationResult? {
        val details = auditDao.getDetails(auditId) ?: return null
        val sections = details.sections.associate { it.sectionCode to AuditJson.decodeSection(it.dataJson) }
        return AuditValidator.validate(
            sections = sections,
            operators = details.operators.map { it.toRef() },
            evidenceCounts = details.evidence.groupingBy { it.sectionCode }.eachCount(),
            evidenceFieldCounts = details.evidence
                .groupingBy { "${it.sectionCode}:${it.fieldKey}" }
                .eachCount()
        )
    }

    fun observeFinishedDetails(): Flow<List<AuditWithDetails>> = auditDao.observeFinishedDetails()

    suspend fun getLatestFinishedDetailsForCsp(cspId: String): AuditWithDetails? =
        auditDao.getLatestFinishedDetailsForCsp(cspId)

    suspend fun adminReview(
        auditId: Long,
        status: String,
        remarks: String,
        actor: String
    ): AuditSaveResult = runCatching {
        require(status == AuditStatus.APPROVED || status == AuditStatus.REJECTED) {
            "Review status must be approved or rejected"
        }
        db.withTransaction {
            val audit = auditDao.getById(auditId) ?: error("Audit not found")
            if (audit.status == AuditStatus.DRAFT) {
                error("Draft audits cannot be approved or rejected before submission")
            }
            val now = System.currentTimeMillis()
            val revisionNumber = audit.revisionNumber + 1
            val sections = auditDao.getSections(auditId).associate {
                it.sectionCode to AuditJson.decodeSection(it.dataJson)
            }
            auditDao.updateAudit(
                audit.copy(
                    status = status,
                    reviewStatus = status,
                    adminRemarks = remarks,
                    reviewedBy = actor,
                    reviewedAt = now,
                    updatedAt = now,
                    revisionNumber = revisionNumber
                )
            )
            auditDao.insertRevision(
                AuditRevisionEntity(
                    auditId = auditId,
                    revisionNumber = revisionNumber,
                    changeType = "ADMIN_$status",
                    snapshotJson = AuditJson.codec.encodeToString(
                        AuditRevisionSnapshot(
                            auditCode = audit.auditCode,
                            status = status,
                            submittedAt = audit.submittedAt,
                            sections = sections
                        )
                    ),
                    actor = actor,
                    reason = remarks.ifBlank { "Administrator review" },
                    createdAt = now
                )
            )
            log(
                title = "Audit ${AuditStatus.label(status).lowercase()} by administrator",
                details = "${audit.auditCode} · ${audit.cspId}${if (remarks.isNotBlank()) " · $remarks" else ""}",
                actor = actor,
                timestamp = now
            )
        }
        AuditSaveResult.Success
    }.getOrElse { AuditSaveResult.Error(it.message ?: "Could not update review status") }

    suspend fun adminSetRemarks(auditId: Long, remarks: String, actor: String): AuditSaveResult = runCatching {
        db.withTransaction {
            val audit = auditDao.getById(auditId) ?: error("Audit not found")
            if (audit.status == AuditStatus.DRAFT) {
                error("Use the draft form to add remarks before submission")
            }
            auditDao.updateAudit(
                audit.copy(
                    adminRemarks = remarks,
                    updatedAt = System.currentTimeMillis()
                )
            )
            log(
                title = "Audit administrator remarks updated",
                details = "${audit.auditCode} · ${audit.cspId}" +
                    if (remarks.isNotBlank()) " · $remarks" else "",
                actor = actor
            )
        }
        AuditSaveResult.Success
    }.getOrElse { AuditSaveResult.Error(it.message ?: "Could not save administrator remarks") }

    suspend fun adminDeleteAudit(auditId: Long, actor: String): AuditSaveResult = runCatching {
        var code = ""
        db.withTransaction {
            val audit = auditDao.getById(auditId) ?: error("Audit not found")
            if (audit.status == AuditStatus.DRAFT) {
                error("Draft audits are deleted from the audit workspace")
            }
            code = audit.auditCode
            auditDao.deleteAuditById(auditId)
            log(
                title = "Submitted audit deleted by administrator",
                details = "${audit.auditCode} · ${audit.cspId} · ${audit.auditDate}",
                actor = actor
            )
        }
        if (code.isNotBlank()) RemoteDeleteQueue.record("audits", code)
        AuditSaveResult.Success
    }.getOrElse { AuditSaveResult.Error(it.message ?: "Could not delete audit") }

    val findings: Flow<List<AuditFindingEntity>> = auditDao.observeAllFindings()
    val findingActions: Flow<List<AuditFindingActionEntity>> = auditDao.observeAllFindingActions()

    fun observeFindingsForAudit(auditId: Long): Flow<List<AuditFindingEntity>> =
        auditDao.observeFindingsForAudit(auditId)

    fun observeFindingsForCsp(cspId: String): Flow<List<AuditFindingEntity>> =
        auditDao.observeFindingsForCsp(cspId)

    fun observeActionsForFinding(findingId: Long): Flow<List<AuditFindingActionEntity>> =
        auditDao.observeActionsForFinding(findingId)

    suspend fun createFinding(
        auditId: Long,
        title: String,
        description: String = "",
        severity: String = AuditFindingSeverity.MEDIUM,
        assignedTo: String = "",
        dueDate: String = "",
        sectionCode: String = "",
        sourceKey: String = "",
        actor: String
    ): AuditSaveResult = runCatching {
        require(title.isNotBlank()) { "Finding title is required" }
        require(severity in AuditFindingSeverity.all) { "Invalid finding severity" }
        if (dueDate.isNotBlank()) {
            runCatching { LocalDate.parse(dueDate) }
                .getOrElse { error("Due date must be a valid date (YYYY-MM-DD)") }
        }
        db.withTransaction {
            val audit = auditDao.getById(auditId) ?: error("Audit not found")
            if (audit.status == AuditStatus.DRAFT) {
                error("Submit the audit before raising findings")
            }
            val now = System.currentTimeMillis()
            val findingId = auditDao.insertFinding(
                AuditFindingEntity(
                    auditId = auditId,
                    cspId = audit.cspId,
                    findingCode = newFindingCode(now),
                    sectionCode = sectionCode,
                    sourceKey = sourceKey,
                    title = title.trim(),
                    description = description.trim(),
                    severity = severity,
                    status = AuditFindingStatus.OPEN,
                    assignedTo = assignedTo.trim(),
                    dueDate = dueDate,
                    openedBy = actor,
                    openedAt = now,
                    updatedAt = now
                )
            )
            auditDao.insertFindingAction(
                AuditFindingActionEntity(
                    findingId = findingId,
                    action = "OPENED",
                    status = AuditFindingStatus.OPEN,
                    remarks = description.trim().ifBlank { "Finding raised" },
                    actor = actor,
                    createdAt = now
                )
            )
            log(
                title = "Audit finding raised",
                details = "${audit.auditCode} · ${audit.cspId} · $severity · $title",
                actor = actor,
                timestamp = now
            )
        }
        AuditSaveResult.Success
    }.getOrElse { AuditSaveResult.Error(it.message ?: "Could not raise finding") }

    suspend fun updateFindingStatus(
        findingId: Long,
        status: String,
        remarks: String,
        actor: String
    ): AuditSaveResult = runCatching {
        require(status in AuditFindingStatus.all) { "Invalid finding status" }
        if (status in AuditFindingStatus.closing && remarks.isBlank()) {
            error("Remarks are required when resolving or closing a finding")
        }
        db.withTransaction {
            val finding = auditDao.getFinding(findingId) ?: error("Finding not found")
            val now = System.currentTimeMillis()
            val closing = status in AuditFindingStatus.closing
            auditDao.updateFinding(
                finding.copy(
                    status = status,
                    updatedAt = now,
                    closedAt = if (closing) now else null,
                    closureRemarks = if (closing) remarks.trim() else finding.closureRemarks
                )
            )
            auditDao.insertFindingAction(
                AuditFindingActionEntity(
                    findingId = findingId,
                    action = "STATUS_${status}",
                    status = status,
                    remarks = remarks.trim(),
                    actor = actor,
                    createdAt = now
                )
            )
            log(
                title = "Finding ${AuditFindingStatus.label(status).lowercase()}",
                details = "${finding.findingCode} · ${finding.cspId} · ${finding.title}" +
                    if (remarks.isNotBlank()) " · ${remarks.trim()}" else "",
                actor = actor,
                timestamp = now
            )
        }
        AuditSaveResult.Success
    }.getOrElse { AuditSaveResult.Error(it.message ?: "Could not update finding") }

    suspend fun addFindingFollowUp(
        findingId: Long,
        remarks: String,
        actor: String
    ): AuditSaveResult = runCatching {
        require(remarks.isNotBlank()) { "Follow-up remarks are required" }
        db.withTransaction {
            val finding = auditDao.getFinding(findingId) ?: error("Finding not found")
            val now = System.currentTimeMillis()
            auditDao.updateFinding(finding.copy(updatedAt = now))
            auditDao.insertFindingAction(
                AuditFindingActionEntity(
                    findingId = findingId,
                    action = "FOLLOW_UP",
                    status = finding.status,
                    remarks = remarks.trim(),
                    actor = actor,
                    createdAt = now
                )
            )
            log(
                title = "Finding follow-up recorded",
                details = "${finding.findingCode} · ${finding.cspId} · ${remarks.trim()}",
                actor = actor,
                timestamp = now
            )
        }
        AuditSaveResult.Success
    }.getOrElse { AuditSaveResult.Error(it.message ?: "Could not record follow-up") }

    suspend fun deleteFinding(findingId: Long, actor: String): AuditSaveResult = runCatching {
        var code = ""
        db.withTransaction {
            val finding = auditDao.getFinding(findingId) ?: error("Finding not found")
            code = finding.findingCode
            auditDao.deleteFindingById(findingId)
            log(
                title = "Audit finding deleted",
                details = "${finding.findingCode} · ${finding.cspId} · ${finding.title}",
                actor = actor
            )
        }
        if (code.isNotBlank()) RemoteDeleteQueue.record("audit_findings", code)
        AuditSaveResult.Success
    }.getOrElse { AuditSaveResult.Error(it.message ?: "Could not delete finding") }

    private fun newFindingCode(now: Long): String {
        val stamp = java.time.Instant.ofEpochMilli(now)
            .atZone(java.time.ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        val suffix = UUID.randomUUID().toString().take(6).uppercase(Locale.US)
        return "FND-$stamp-$suffix"
    }

    private fun normalizeState(sectionCode: String, state: AuditSectionState): AuditSectionState {
        if (sectionCode != AuditSectionCodes.CASH) return state
        val summary = AuditCash.summary(state.answers)
        return state.copy(
            answers = state.answers + mapOf(
                "total_cash_rolling" to String.format(Locale.US, "%.2f", summary.totalRolling),
                "cash_status" to summary.status,
                "cash_reason" to summary.reason.orEmpty(),
                "cash_received_excess" to String.format(Locale.US, "%.2f", summary.receivedExcess),
                "cash_paid_excess" to String.format(Locale.US, "%.2f", summary.paidExcess),
                "cash_discrepancy" to String.format(Locale.US, "%.2f", summary.discrepancy),
                "cash_net_difference" to String.format(Locale.US, "%.2f", summary.netDifference)
            )
        )
    }

    private fun defaultState(
        spec: AuditSectionSpec,
        operators: List<AuditOperatorSnapshot> = emptyList(),
        bcName: String = "",
        cspAddress: String = ""
    ): AuditSectionState {
        return when (spec.code) {
            AuditSectionCodes.VISIT -> AuditSectionState(
                answers = buildMap {
                    if (bcName.isNotBlank()) put("bc_name", bcName)
                    if (cspAddress.isNotBlank()) put("csp_address", cspAddress)
                }
            )
            AuditSectionCodes.SUB_KO -> {
                val answers = mutableMapOf<String, String>()
                operators.filter { it.role == AuditRoles.SUB_KO }.forEach { op ->
                    answers[AuditSubKoFields.answerKey(op.slotIndex, AuditSubKoFields.NAME)] = op.operatorName
                    answers[AuditSubKoFields.answerKey(op.slotIndex, AuditSubKoFields.CONTACT)] = op.contactNumber
                }
                AuditSectionState(answers = answers)
            }
            AuditSectionCodes.FRAUD_FLAGS -> AuditSectionState()
            AuditSectionCodes.CASH -> AuditSectionState()
            else -> AuditSectionState()
        }
    }

    private fun newAuditCode(auditDate: String): String {
        val date = runCatching {
            LocalDate.parse(auditDate).format(DateTimeFormatter.BASIC_ISO_DATE)
        }.getOrElse { LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) }
        val suffix = UUID.randomUUID().toString().take(6).uppercase(Locale.US)
        return "AUD-$date-$suffix"
    }

    private suspend fun log(
        title: String,
        details: String,
        actor: String,
        timestamp: Long = System.currentTimeMillis()
    ) {
        db.settingsAndCommsDao().insertLog(
            ActivityLogEntity(
                category = AuditActivityCategory.AUDIT,
                title = title,
                details = details,
                actor = actor.ifBlank { "Supervisor" },
                createdAt = timestamp
            )
        )
    }
}

fun AuditOperatorEntity.toRef(): AuditOperatorRef = AuditOperatorRef(
    id = id,
    sourceOperatorId = sourceOperatorId,
    role = role,
    slotIndex = slotIndex,
    name = operatorName,
    contact = contactNumber
)
