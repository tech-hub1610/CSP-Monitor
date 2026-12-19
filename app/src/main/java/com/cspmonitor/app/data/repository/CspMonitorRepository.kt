package com.cspmonitor.app.data.repository

import androidx.room.withTransaction
import com.cspmonitor.app.data.db.*
import com.cspmonitor.app.online.RemoteDeleteQueue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class SubKoInput(
    val name: String,
    val contact: String
)

sealed class SaveReportResult {
    data class Success(val reportId: Long, val isDraft: Boolean) : SaveReportResult()
    data class DuplicateExists(val existingReportId: Long, val status: String) : SaveReportResult()
    data class Error(val message: String) : SaveReportResult()
}

class CspMonitorRepository(val db: CspMonitorDatabase) {

    private val branchDao = db.branchDao()
    private val cspDao = db.cspDao()
    private val paramDao = db.reportParameterDao()
    private val cycleDao = db.reportCycleDao()
    private val reportDao = db.dailyReportDao()
    private val targetDao = db.targetDao()
    private val followUpDao = db.followUpDao()
    private val settingsDao = db.settingsAndCommsDao()
    private val excelPresetDao = db.excelReportPresetDao()

    val cspsWithOperators: Flow<List<CspWithOperators>> = cspDao.observeAllWithOperators()
    val branches: Flow<List<BranchEntity>> = branchDao.observeAll()
    val allParameters: Flow<List<ReportParameterEntity>> = paramDao.observeAll()
    val enabledParameters: Flow<List<ReportParameterEntity>> = paramDao.observeEnabled()
    val allCycles: Flow<List<ReportCycleEntity>> = cycleDao.observeAll()
    val enabledCycles: Flow<List<ReportCycleEntity>> = cycleDao.observeEnabled()
    val allReports: Flow<List<DailyReportWithValues>> = reportDao.observeAllWithValues()
    val editHistory: Flow<List<ReportEditHistoryEntity>> = reportDao.observeAllEditHistory()
    val allTargets: Flow<List<CspTargetWithValues>> = targetDao.observeAllWithValues()
    val targetHistory: Flow<List<TargetHistoryEntity>> = targetDao.observeHistory()
    val targetTemplates: Flow<List<TargetTemplateEntity>> = targetDao.observeTemplates()
    val allFollowUps: Flow<List<FollowUpEntity>> = followUpDao.observeAll()
    val quickRemarks: Flow<List<FollowUpQuickRemarkEntity>> = followUpDao.observeQuickRemarks()
    val enabledQuickRemarks: Flow<List<FollowUpQuickRemarkEntity>> = followUpDao.observeEnabledQuickRemarks()
    val whatsAppTemplates: Flow<List<WhatsAppTemplateEntity>> = settingsDao.observeWhatsAppTemplates()
    val appSettings: Flow<AppSettingsEntity?> = settingsDao.observeAppSettings()
    val notificationSettings: Flow<NotificationSettingsEntity?> = settingsDao.observeNotificationSettings()
    val activityLogs: Flow<List<ActivityLogEntity>> = settingsDao.observeRecentLogs()
    val backupHistory: Flow<List<BackupMetadataEntity>> = settingsDao.observeBackupHistory()
    val excelPresets: Flow<List<ExcelReportPresetEntity>> = excelPresetDao.observeAll()

    suspend fun ensureSeeded() {
        CspMonitorDatabase.seedDefaults(db)
    }

    fun observeCsp(cspId: String): Flow<CspWithOperators?> = cspDao.observeByIdWithOperators(cspId)
    fun observeAssignmentHistory(cspId: String): Flow<List<OperatorAssignmentEntity>> = cspDao.observeAssignmentHistory(cspId)
    fun observeReportsForDate(date: String): Flow<List<DailyReportWithValues>> = reportDao.observeByDateWithValues(date)
    fun observeReportsForCsp(cspId: String): Flow<List<DailyReportWithValues>> = reportDao.observeByCspWithValues(cspId)
    fun observeTargetsForDate(date: String): Flow<List<CspTargetWithValues>> = targetDao.observeByDateWithValues(date)
    fun observeTargetsForCsp(cspId: String): Flow<List<CspTargetWithValues>> = targetDao.observeByCspWithValues(cspId)
    fun observeFollowUpsForCsp(cspId: String): Flow<List<FollowUpEntity>> = followUpDao.observeByCsp(cspId)

    suspend fun logActivity(category: String, title: String, details: String = "", actor: String = "Supervisor") {
        settingsDao.insertLog(ActivityLogEntity(category = category, title = title, details = details, actor = actor))
    }

    // --- CSP Management ---

    suspend fun createOrUpdateCsp(
        isEdit: Boolean,
        cspId: String,
        cspName: String,
        mainKoContact: String,
        branchName: String,
        branchCode: String,
        subKoAssigned: Boolean,
        subKos: List<SubKoInput>,
        isActive: Boolean,
        remarks: String,
        bcName: String = ""
    ): Result<Unit> = runCatching {
        val cleanId = cspId.trim().uppercase()
        val cleanName = cspName.trim()
        val cleanPhone = CspImportParser.normalizePhone(mainKoContact)
        val cleanBranchName = branchName.trim()
        val cleanBranchCode = branchCode.trim().uppercase()

        require(cleanId.isNotBlank()) { "CSP ID is required." }
        require(cleanName.isNotBlank()) { "CSP Name (Main KO) is required." }
        require(CspImportParser.isValidPhone(cleanPhone)) { "Enter a valid 10-digit Main KO mobile number." }
        require(cleanBranchName.isNotBlank() && cleanBranchCode.isNotBlank()) { "Branch name and code are required." }

        val activeSubKos = if (subKoAssigned) {
            require(subKos.isNotEmpty()) { "Add at least 1 Sub KO or switch Sub KO Assigned to No." }
            require(subKos.size <= 5) { "Maximum 5 Sub KOs are allowed per CSP Point." }
            subKos.mapIndexed { idx, s ->
                val sn = s.name.trim()
                val sp = CspImportParser.normalizePhone(s.contact)
                require(sn.isNotBlank()) { "Sub KO ${idx + 1} name is required." }
                require(CspImportParser.isValidPhone(sp)) { "Sub KO ${idx + 1} phone number is invalid." }
                SubKoInput(sn, sp)
            }
        } else {
            emptyList()
        }

        val now = System.currentTimeMillis()
        db.withTransaction {
            val existingCsp = cspDao.getByIdWithOperators(cleanId)
            if (!isEdit && existingCsp != null) {
                throw IllegalArgumentException("Duplicate CSP ID '$cleanId'. Each CSP Point must have a unique CSP ID.")
            }

            var branch = branchDao.findByCode(cleanBranchCode)
            if (branch == null) {
                val bId = branchDao.upsert(BranchEntity(branchCode = cleanBranchCode, branchName = cleanBranchName))
                branch = BranchEntity(id = bId, branchCode = cleanBranchCode, branchName = cleanBranchName)
            } else if (branch.branchName != cleanBranchName) {
                branchDao.upsert(branch.copy(branchName = cleanBranchName))
            }

            val cspEntity = CspPointEntity(
                cspId = cleanId,
                cspName = cleanName,
                mainKoContact = cleanPhone,
                branchId = branch.id,
                branchName = cleanBranchName,
                branchCode = cleanBranchCode,
                subKoAssigned = subKoAssigned && activeSubKos.isNotEmpty(),
                isActive = isActive,
                remarks = remarks.trim(),
                bcName = bcName.trim(),
                isDemo = existingCsp?.csp?.isDemo ?: false,
                createdAt = existingCsp?.csp?.createdAt ?: now,
                updatedAt = now
            )

            if (existingCsp == null) {
                cspDao.insert(cspEntity)
            } else {
                cspDao.update(cspEntity)
            }

            // Preserve historical operator assignments before updating active operators
            val oldOps = existingCsp?.operators?.filter { it.isActive } ?: emptyList()
            val newOps = mutableListOf(
                CspOperatorEntity(
                    cspId = cleanId,
                    role = "MAIN_KO",
                    slotIndex = 0,
                    operatorName = cleanName,
                    contactNumber = cleanPhone,
                    isActive = isActive,
                    assignedAt = now
                )
            )
            activeSubKos.forEachIndexed { idx, sub ->
                newOps.add(
                    CspOperatorEntity(
                        cspId = cleanId,
                        role = "SUB_KO",
                        slotIndex = idx + 1,
                        operatorName = sub.name,
                        contactNumber = sub.contact,
                        isActive = isActive,
                        assignedAt = now
                    )
                )
            }

            // Record diffs in OperatorAssignmentEntity
            if (existingCsp == null) {
                newOps.forEach { op ->
                    cspDao.insertAssignmentHistory(
                        OperatorAssignmentEntity(
                            cspId = cleanId,
                            operatorName = op.operatorName,
                            contactNumber = op.contactNumber,
                            role = op.role,
                            slotIndex = op.slotIndex,
                            action = "ASSIGNED",
                            effectiveFrom = now,
                            remarks = "Initial CSP setup"
                        )
                    )
                }
            } else {
                val oldBySlot = oldOps.associateBy { it.slotIndex }
                val newBySlot = newOps.associateBy { it.slotIndex }
                for (slot in 0..5) {
                    val prev = oldBySlot[slot]
                    val curr = newBySlot[slot]
                    when {
                        prev == null && curr != null -> {
                            cspDao.insertAssignmentHistory(
                                OperatorAssignmentEntity(
                                    cspId = cleanId,
                                    operatorName = curr.operatorName,
                                    contactNumber = curr.contactNumber,
                                    role = curr.role,
                                    slotIndex = slot,
                                    action = "ASSIGNED",
                                    effectiveFrom = now,
                                    remarks = "Added operator"
                                )
                            )
                        }
                        prev != null && curr == null -> {
                            cspDao.insertAssignmentHistory(
                                OperatorAssignmentEntity(
                                    cspId = cleanId,
                                    operatorName = prev.operatorName,
                                    contactNumber = prev.contactNumber,
                                    role = prev.role,
                                    slotIndex = slot,
                                    action = "REMOVED",
                                    effectiveFrom = prev.assignedAt,
                                    effectiveTo = now,
                                    remarks = "Removed from slot $slot"
                                )
                            )
                        }
                        prev != null && curr != null && (prev.operatorName != curr.operatorName || prev.contactNumber != curr.contactNumber) -> {
                            cspDao.insertAssignmentHistory(
                                OperatorAssignmentEntity(
                                    cspId = cleanId,
                                    operatorName = prev.operatorName,
                                    contactNumber = prev.contactNumber,
                                    role = prev.role,
                                    slotIndex = slot,
                                    action = "REPLACED",
                                    effectiveFrom = prev.assignedAt,
                                    effectiveTo = now,
                                    remarks = "Replaced by ${curr.operatorName}"
                                )
                            )
                            cspDao.insertAssignmentHistory(
                                OperatorAssignmentEntity(
                                    cspId = cleanId,
                                    operatorName = curr.operatorName,
                                    contactNumber = curr.contactNumber,
                                    role = curr.role,
                                    slotIndex = slot,
                                    action = "ASSIGNED",
                                    effectiveFrom = now,
                                    remarks = "Assigned replacing ${prev.operatorName}"
                                )
                            )
                        }
                    }
                }
            }

            cspDao.deleteOperatorsForCsp(cleanId)
            cspDao.insertOperators(newOps)

            logActivity(
                category = "CSP",
                title = if (isEdit) "Updated CSP $cleanId" else "Added CSP $cleanId",
                details = "$cleanName • $cleanBranchName ($cleanBranchCode) • ${activeSubKos.size} Sub KOs"
            )
        }
    }

    suspend fun toggleCspActive(cspId: String, active: Boolean) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val csp = cspDao.getById(cspId) ?: return@withTransaction
            cspDao.setActiveStatus(cspId, active, now)
            val ops = cspDao.getActiveOperatorsForCsp(cspId)
            cspDao.insertAssignmentHistory(
                OperatorAssignmentEntity(
                    cspId = cspId,
                    operatorName = csp.cspName,
                    contactNumber = csp.mainKoContact,
                    role = "MAIN_KO",
                    slotIndex = 0,
                    action = if (active) "REACTIVATED" else "DEACTIVATED",
                    effectiveFrom = now,
                    remarks = if (active) "CSP Point reactivated" else "CSP Point deactivated (history preserved)"
                )
            )
            if (ops.isEmpty() && active) {
                cspDao.insertOperators(
                    listOf(
                        CspOperatorEntity(
                            cspId = cspId,
                            role = "MAIN_KO",
                            slotIndex = 0,
                            operatorName = csp.cspName,
                            contactNumber = csp.mainKoContact,
                            isActive = true,
                            assignedAt = now
                        )
                    )
                )
            }
            logActivity("CSP", if (active) "Reactivated $cspId" else "Deactivated $cspId", csp.cspName)
        }
    }

    suspend fun deleteCsp(cspId: String) {
        db.withTransaction {
            val existing = cspDao.getById(cspId)
            cspDao.deleteById(cspId)
            if (existing != null) {
                logActivity("CSP", "Deleted CSP $cspId", existing.cspName)
            }
        }
        RemoteDeleteQueue.record("csp_points", cspId)
    }

    suspend fun importParsedCsps(rows: List<ParsedImportCspRow>): Int {
        var imported = 0
        for (row in rows) {
            val res = createOrUpdateCsp(
                isEdit = false,
                cspId = row.cspId,
                cspName = row.cspName,
                mainKoContact = row.mainKoContact,
                branchName = row.branchName,
                branchCode = row.branchCode,
                subKoAssigned = row.subKos.isNotEmpty(),
                subKos = row.subKos.map { SubKoInput(it.name, it.contact) },
                isActive = true,
                remarks = row.remarks.ifBlank { "Imported via CSV" }
            )
            if (res.isSuccess) imported++
        }
        return imported
    }

    // --- Reports ---

    suspend fun findExistingReport(cspId: String, date: String, cycleId: String): DailyReportWithValues? {
        return reportDao.findByCspDateCycle(cspId, date, cycleId)
    }

    suspend fun saveOrSubmitReport(
        existingReportId: Long? = null,
        cspId: String,
        reportDate: String,
        cycleId: String,
        parameterValues: Map<String, Int>,
        isDraft: Boolean,
        isPartial: Boolean,
        isZeroReport: Boolean,
        attributedOperatorName: String,
        attributedRole: String,
        remarks: String,
        allowOverwriteDuplicate: Boolean = false,
        correctionReason: String = ""
    ): SaveReportResult {
        val csp = cspDao.getById(cspId) ?: return SaveReportResult.Error("CSP '$cspId' not found.")
        val cycle = cycleDao.getById(cycleId) ?: return SaveReportResult.Error("Reporting cycle '$cycleId' not found.")
        val settings = settingsDao.getAppSettings() ?: AppSettingsEntity()
        val now = System.currentTimeMillis()

        // Validate non-negative numbers
        if (parameterValues.values.any { it < 0 }) {
            return SaveReportResult.Error("Report values cannot be negative.")
        }

        val cleanRemarks = remarks.trim()
        val totalSum = parameterValues.values.sum()
        val isRemarksOnlyNotReported = !isDraft && !isZeroReport && !isPartial && totalSum == 0 && cleanRemarks.isNotBlank()
        if (!isDraft && !isZeroReport && !isPartial && totalSum == 0 && cleanRemarks.isBlank()) {
            return SaveReportResult.Error("Enter values, enable 'Zero Report', or enter remarks.")
        }

        val existingForSlot = if (existingReportId != null) {
            reportDao.getByIdWithValues(existingReportId)
        } else {
            reportDao.findByCspDateCycle(cspId, reportDate, cycleId)
        }

        val nowTime = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
        val isLate = !isDraft && !isRemarksOnlyNotReported && (
            ReportCalculator.isSubmissionLate(nowTime, settings.finalDeadlineTime) ||
                (reportDate < ReportCalculator.todayIso()) ||
                ReportCalculator.isSubmissionLate(nowTime, cycle.scheduledTime) && cycle.isFinal
            )

        val status = when {
            isDraft -> "DRAFT"
            isRemarksOnlyNotReported -> "NOT_REPORTED"
            isLate -> "LATE"
            isPartial -> "PARTIAL"
            isZeroReport || totalSum == 0 -> "ZERO_REPORT"
            else -> "SUBMITTED"
        }

        val reportEntity = DailyReportEntity(
            id = existingForSlot?.report?.id ?: 0L,
            cspId = cspId,
            reportDate = reportDate,
            cycleId = cycle.id,
            cycleLabel = cycle.label,
            reportingMode = settings.reportingMode,
            status = status,
            isZeroReport = !isRemarksOnlyNotReported && (isZeroReport || (totalSum == 0 && !isDraft)),
            isPartial = isPartial,
            isLate = isLate,
            attributedOperatorName = attributedOperatorName.ifBlank { csp.cspName },
            attributedRole = attributedRole.ifBlank { "MAIN_KO" },
            enteredBy = settings.operatorDisplayName,
            remarks = cleanRemarks,
            submittedAt = if (isDraft) existingForSlot?.report?.submittedAt else (existingForSlot?.report?.submittedAt ?: now),
            createdAt = existingForSlot?.report?.createdAt ?: now,
            updatedAt = now
        )

        val valEntities = parameterValues.map { (code, value) ->
            DailyReportValueEntity(reportId = reportEntity.id, parameterCode = code, value = value)
        }

        val savedId = db.withTransaction {
            val id = if (reportEntity.id == 0L) {
                reportDao.insertReport(reportEntity)
            } else {
                reportDao.updateReport(reportEntity)
                reportEntity.id
            }
            reportDao.deleteValuesForReport(id)
            reportDao.insertValues(valEntities.map { it.copy(reportId = id) })
            if (existingForSlot != null && existingForSlot.report.status != "DRAFT" && !isDraft) {
                // Record audit trail for every modified parameter
                val oldMap = existingForSlot.values.associate { it.parameterCode to it.value }
                val historyEntries = mutableListOf<ReportEditHistoryEntity>()
                val allKeys = (oldMap.keys + parameterValues.keys).distinct()
                for (key in allKeys) {
                    val oldVal = oldMap[key] ?: 0
                    val newVal = parameterValues[key] ?: 0
                    if (oldVal != newVal) {
                        historyEntries.add(
                            ReportEditHistoryEntity(
                                reportId = id,
                                cspId = cspId,
                                reportDate = reportDate,
                                cycleLabel = cycle.label,
                                parameterCode = key,
                                originalValue = oldVal.toString(),
                                updatedValue = newVal.toString(),
                                correctionReason = correctionReason.ifBlank { "Auto-updated" },
                                editedBy = settings.operatorDisplayName,
                                editedAt = now
                            )
                        )
                    }
                }
                if (existingForSlot.report.status != status) {
                    historyEntries.add(
                        ReportEditHistoryEntity(
                            reportId = id,
                            cspId = cspId,
                            reportDate = reportDate,
                            cycleLabel = cycle.label,
                            parameterCode = "STATUS",
                            originalValue = existingForSlot.report.status,
                            updatedValue = status,
                            correctionReason = correctionReason.ifBlank { "Auto-updated" },
                            editedBy = settings.operatorDisplayName,
                            editedAt = now
                        )
                    )
                }
                if (historyEntries.isNotEmpty()) {
                    reportDao.insertEditHistory(historyEntries)
                }
            }
            settingsDao.upsertAppSettings(
                settings.copy(lastQuickCycleId = cycle.id, lastQuickDate = reportDate)
            )
            logActivity(
                category = "REPORT",
                title = if (isDraft) "Saved Draft for $cspId" else "Report $status for $cspId",
                details = "${cycle.label} • $reportDate • Total: $totalSum"
            )
            id
        }

        return SaveReportResult.Success(savedId, isDraft)
    }

    suspend fun deleteReport(reportId: Long) {
        var syncKey: String? = null
        db.withTransaction {
            val existing = reportDao.getByIdWithValues(reportId)
            reportDao.deleteReportById(reportId)
            if (existing != null) {
                syncKey = "${existing.report.cspId}|${existing.report.reportDate}|${existing.report.cycleId}"
                logActivity("REPORT", "Deleted report for ${existing.report.cspId}", "${existing.report.reportDate} • ${existing.report.cycleLabel}")
            }
        }
        syncKey?.let { RemoteDeleteQueue.record("daily_reports", it) }
    }

    // --- Targets ---

    suspend fun assignTargets(
        cspIds: List<String>,
        targetDate: String,
        periodType: String,
        assignmentType: String,
        values: Map<String, Int>,
        remarks: String
    ) {
        val settings = settingsDao.getAppSettings() ?: AppSettingsEntity()
        val now = System.currentTimeMillis()
        db.withTransaction {
            for (cspId in cspIds) {
                val existing = targetDao.findTarget(cspId, targetDate, periodType)
                val targetEntity = CspTargetEntity(
                    id = existing?.target?.id ?: 0L,
                    cspId = cspId,
                    targetDate = targetDate,
                    periodType = periodType,
                    assignmentType = assignmentType,
                    remarks = remarks.trim(),
                    assignedBy = settings.operatorDisplayName,
                    createdAt = existing?.target?.createdAt ?: now,
                    updatedAt = now
                )
                val tId = if (targetEntity.id == 0L) {
                    targetDao.insertTarget(targetEntity)
                } else {
                    targetDao.updateTarget(targetEntity)
                    targetEntity.id
                }
                targetDao.deleteValuesForTarget(tId)
                targetDao.insertValues(values.map { (k, v) -> TargetValueEntity(tId, k, v.coerceAtLeast(0)) })

                val oldMap = existing?.values?.associate { it.parameterCode to it.targetValue } ?: emptyMap()
                val historyEntries = values.mapNotNull { (code, newVal) ->
                    val prev = oldMap[code] ?: 0
                    if (existing == null || prev != newVal) {
                        TargetHistoryEntity(
                            cspId = cspId,
                            targetDate = targetDate,
                            parameterCode = code,
                            previousValue = prev,
                            newValue = newVal,
                            assignedBy = settings.operatorDisplayName,
                            remarks = remarks.trim(),
                            modifiedAt = now
                        )
                    } else null
                }
                if (historyEntries.isNotEmpty()) {
                    targetDao.insertHistory(historyEntries)
                }
            }
            logActivity(
                category = "TARGET",
                title = "Assigned $periodType targets to ${cspIds.size} CSP(s)",
                details = "Date: $targetDate • Mode: $assignmentType"
            )
        }
    }

    suspend fun copyPreviousDayTargets(targetDate: String): Int {
        val prevDate = LocalDate.parse(targetDate).minusDays(1).format(ReportCalculator.ISO_DATE)
        val prevTargets = targetDao.getByDateAndPeriod(prevDate, "DAILY")
        if (prevTargets.isEmpty()) return 0
        var copied = 0
        for (item in prevTargets) {
            val map = item.values.associate { it.parameterCode to it.targetValue }
            assignTargets(
                cspIds = listOf(item.target.cspId),
                targetDate = targetDate,
                periodType = "DAILY",
                assignmentType = item.target.assignmentType,
                values = map,
                remarks = "Copied from $prevDate"
            )
            copied++
        }
        return copied
    }

    suspend fun saveTargetTemplate(name: String, periodType: String, values: Map<String, Int>, remarks: String) {
        val json = Json.encodeToString(values)
        targetDao.upsertTemplate(
            TargetTemplateEntity(
                name = name.trim(),
                periodType = periodType,
                valuesJson = json,
                remarks = remarks.trim()
            )
        )
    }

    suspend fun deleteTargetTemplate(id: Long) {
        val template = targetDao.getAllTemplates().firstOrNull { it.id == id }
        targetDao.deleteTemplate(id)
        template?.let { RemoteDeleteQueue.record("target_templates", "${it.name}|${it.createdAt}") }
    }

    // --- Follow-ups ---

    suspend fun saveFollowUp(followUp: FollowUpEntity): Long {
        val settings = settingsDao.getAppSettings() ?: AppSettingsEntity()
        val id = followUpDao.upsert(
            followUp.copy(
                recordedBy = followUp.recordedBy.ifBlank { settings.operatorDisplayName },
                updatedAt = System.currentTimeMillis()
            )
        )
        logActivity(
            category = "FOLLOWUP",
            title = "Follow-up ${followUp.status} for ${followUp.cspId}",
            details = "${followUp.contactMethod} • ${followUp.quickRemark}"
        )
        return id
    }

    suspend fun updateFollowUpStatus(id: Long, status: String) {
        followUpDao.updateStatus(id, status)
        logActivity("FOLLOWUP", "Updated follow-up #$id status", status)
    }

    suspend fun deleteFollowUp(id: Long) {
        var syncKey: String? = null
        db.withTransaction {
            syncKey = followUpDao.getById(id)?.let { "${it.cspId}|${it.createdAt}" }
            followUpDao.deleteById(id)
            logActivity("FOLLOWUP", "Deleted follow-up #$id", "")
        }
        syncKey?.let { RemoteDeleteQueue.record("follow_ups", it) }
    }

    suspend fun renameQuickRemark(remark: FollowUpQuickRemarkEntity, newLabel: String) {
        val clean = newLabel.trim()
        if (clean.isBlank()) return
        db.withTransaction {
            val oldLabel = remark.label
            followUpDao.upsertQuickRemark(remark.copy(label = clean))
            if (oldLabel != clean) {
                followUpDao.renameQuickRemarkReferences(oldLabel, clean)
            }
        }
    }

    suspend fun upsertQuickRemark(remark: FollowUpQuickRemarkEntity) {
        followUpDao.upsertQuickRemark(remark)
    }

    suspend fun deleteQuickRemark(id: Long) {
        val label = followUpDao.getAllQuickRemarks().firstOrNull { it.id == id }?.label
        followUpDao.deleteQuickRemark(id)
        label?.let { RemoteDeleteQueue.record("follow_up_quick_remarks", it) }
    }

    // --- Settings, Parameters, Cycles, WhatsApp ---

    suspend fun updateAppSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        val curr = settingsDao.getAppSettings() ?: AppSettingsEntity()
        settingsDao.upsertAppSettings(transform(curr))
    }

    suspend fun updateNotificationSettings(transform: (NotificationSettingsEntity) -> NotificationSettingsEntity) {
        val curr = settingsDao.getNotificationSettings() ?: NotificationSettingsEntity()
        settingsDao.upsertNotificationSettings(transform(curr))
    }

    suspend fun upsertParameter(param: ReportParameterEntity) {
        paramDao.upsert(param)
    }

    suspend fun moveParameterOrder(param: ReportParameterEntity, delta: Int) {
        val all = paramDao.getAll().sortedBy { it.sortOrder }.toMutableList()
        val idx = all.indexOfFirst { it.code == param.code }
        val targetIdx = (idx + delta).coerceIn(0, all.lastIndex)
        if (idx >= 0 && idx != targetIdx) {
            val item = all.removeAt(idx)
            all.add(targetIdx, item)
            paramDao.upsertAll(all.mapIndexed { i, p -> p.copy(sortOrder = i + 1) })
        }
    }

    suspend fun upsertCycle(cycle: ReportCycleEntity) {
        cycleDao.upsert(cycle)
        if (cycle.isFinal) {
            cycleDao.setFinalCycle(cycle.id)
        }
    }

    suspend fun deleteCustomCycle(id: String) {
        cycleDao.deleteCustom(id)
        RemoteDeleteQueue.record("report_cycles", id)
    }

    suspend fun deleteCycle(id: String) {
        db.withTransaction {
            val all = cycleDao.getAll().sortedBy { it.sortOrder }
            if (all.size <= 1) return@withTransaction
            val target = all.firstOrNull { it.id == id } ?: return@withTransaction
            cycleDao.deleteById(id)
            if (target.isFinal) {
                val fallback = all.lastOrNull { it.id != id }
                if (fallback != null) {
                    cycleDao.setFinalCycle(fallback.id)
                }
            }
        }
        RemoteDeleteQueue.record("report_cycles", id)
    }

    suspend fun upsertWhatsAppTemplate(template: WhatsAppTemplateEntity) {
        settingsDao.upsertWhatsAppTemplate(template)
    }

    suspend fun deleteWhatsAppTemplate(id: Long) {
        val name = settingsDao.getAllWhatsAppTemplates().firstOrNull { it.id == id }?.name
        settingsDao.deleteWhatsAppTemplate(id)
        name?.let { RemoteDeleteQueue.record("whatsapp_templates", it) }
    }

    // --- Excel Report Presets ---

    suspend fun upsertExcelPreset(preset: ExcelReportPresetEntity): Long =
        excelPresetDao.upsert(preset)

    suspend fun deleteExcelPreset(id: Long) {
        excelPresetDao.deleteById(id)
    }
}
