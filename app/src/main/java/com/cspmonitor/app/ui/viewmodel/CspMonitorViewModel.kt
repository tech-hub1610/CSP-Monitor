package com.cspmonitor.app.ui.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cspmonitor.app.CspMonitorApp
import com.cspmonitor.app.data.backup.BackupPreview
import com.cspmonitor.app.data.db.*
import com.cspmonitor.app.data.repository.*
import com.cspmonitor.app.export.ExportFormat
import com.cspmonitor.app.export.ExportReportType
import com.cspmonitor.app.export.ExportTableData
import com.cspmonitor.app.export.ReportExportEngine
import com.cspmonitor.app.export.UnmatchedCspPolicy
import com.cspmonitor.app.export.XlsxFillResult
import com.cspmonitor.app.export.XlsxPresetEngine
import com.cspmonitor.app.export.XlsxTemplateInspection
import com.cspmonitor.app.notifications.NotificationHelper
import com.cspmonitor.app.notifications.ReminderScheduler
import com.cspmonitor.app.security.AuthRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

data class CspCallRecord(
    val cspId: String,
    val operatorName: String,
    val phone: String,
    val calledAt: Long
)

data class DashboardSnapshot(
    val selectedDate: String,
    val reportingMode: String,
    val totalActiveCsps: Int,
    val inactiveCsps: Int,
    val reportsReceived: Int,
    val reportsPending: Int,
    val partialReports: Int,
    val lateReports: Int,
    val followUpsRequired: Int,
    val targetAchievers: Int,
    val targetPending: Int,
    val hasAnyTargetSet: Boolean,
    val correctionsRequired: Int,
    val parameterAggregates: List<ParameterAggregate>,
    val cspSummaries: List<CspDaySummary>,
    val pendingCsps: List<CspDaySummary>,
    val topPerformers: List<CspDaySummary>,
    val recentFollowUps: List<FollowUpEntity>
)

class CspMonitorViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as CspMonitorApp
    private val authManager = app.authManager
    val repository = app.repository
    val backupManager = app.backupManager
    val pinManager = app.pinManager

    private val _selectedDate = MutableStateFlow(ReportCalculator.todayIso())
    val selectedDate: StateFlow<String> = _selectedDate.asStateFlow()

    private val _directoryFilter = MutableStateFlow("ALL")
    val directoryFilter: StateFlow<String> = _directoryFilter.asStateFlow()

    private val _directorySearchQuery = MutableStateFlow("")
    val directorySearchQuery: StateFlow<String> = _directorySearchQuery.asStateFlow()

    private val _directorySort = MutableStateFlow("CSP_ID")
    val directorySort: StateFlow<String> = _directorySort.asStateFlow()

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    private val _uiMessage = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val uiMessage: SharedFlow<String> = _uiMessage.asSharedFlow()

    private val callPrefs = app.getSharedPreferences("csp_call_status_v1", Context.MODE_PRIVATE)
    private val _calledCspsToday = MutableStateFlow(loadCallsForToday())
    val calledCspsToday: StateFlow<Map<String, CspCallRecord>> = _calledCspsToday.asStateFlow()

    private fun loadCallsForToday(): Map<String, CspCallRecord> {
        val today = ReportCalculator.todayIso()
        val prefix = "${today}|"
        val map = mutableMapOf<String, CspCallRecord>()
        callPrefs.all.forEach { (key, raw) ->
            if (key.startsWith(prefix) && raw is String) {
                val cspId = key.removePrefix(prefix)
                val parts = raw.split("|", limit = 3)
                val ts = parts.getOrNull(0)?.toLongOrNull() ?: 0L
                val op = parts.getOrNull(1).orEmpty()
                val phone = parts.getOrNull(2).orEmpty()
                if (cspId.isNotBlank() && ts > 0L) {
                    map[cspId] = CspCallRecord(cspId, op, phone, ts)
                }
            }
        }
        return map
    }

    fun markCspCalled(cspId: String, operatorName: String, phone: String) {
        val today = ReportCalculator.todayIso()
        val now = System.currentTimeMillis()
        val cleanOp = operatorName.replace("|", " ").trim()
        val cleanPhone = phone.replace("|", " ").trim()
        callPrefs.edit().putString("$today|$cspId", "$now|$cleanOp|$cleanPhone").apply()
        val record = CspCallRecord(cspId, cleanOp, cleanPhone, now)
        _calledCspsToday.value = _calledCspsToday.value + (cspId to record)
        viewModelScope.launch {
            repository.logActivity(
                category = "CALL",
                title = "Called $cspId",
                details = listOf(cleanOp, cleanPhone).filter { it.isNotBlank() }.joinToString(" · "),
                actor = appSettings.value.operatorDisplayName
            )
        }
    }

    // Null means "no scoping": signed out and administrators see everything.
    // A non-null set restricts data to the supervisor's assigned CSP IDs.
    private val assignedCspIds: Flow<Set<String>?> = combine(
        authManager.session,
        authManager.assignments
    ) { session, assignments ->
        if (session == null || session.role == AuthRole.ADMIN) null
        else assignments[session.username]?.takeIf { it.isNotEmpty() }
    }

    val csps: StateFlow<List<CspWithOperators>> = combine(
        repository.cspsWithOperators,
        assignedCspIds
    ) { list, ids ->
        if (ids == null) list else list.filter { it.csp.cspId in ids }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Last submitted CSP audit date per CSP, shown on directory cards. */
    val latestAuditDates: StateFlow<Map<String, String>> = app.auditRepository.audits
        .map { audits ->
            audits
                .filter { it.status != com.cspmonitor.app.audit.AuditStatus.DRAFT }
                .groupBy { it.cspId }
                .mapValues { (_, rows) -> rows.maxOf { it.auditDate } }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val branches: StateFlow<List<BranchEntity>> = repository.branches
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val allParameters: StateFlow<List<ReportParameterEntity>> = repository.allParameters
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val enabledParameters: StateFlow<List<ReportParameterEntity>> = repository.enabledParameters
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val allCycles: StateFlow<List<ReportCycleEntity>> = repository.allCycles
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val enabledCycles: StateFlow<List<ReportCycleEntity>> = repository.enabledCycles
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val allReports: StateFlow<List<DailyReportWithValues>> = combine(
        repository.allReports,
        assignedCspIds
    ) { list, ids ->
        if (ids == null) list else list.filter { it.report.cspId in ids }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val editHistory: StateFlow<List<ReportEditHistoryEntity>> = combine(
        repository.editHistory,
        assignedCspIds
    ) { list, ids ->
        if (ids == null) list else list.filter { it.cspId in ids }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTargets: StateFlow<List<CspTargetWithValues>> = combine(
        repository.allTargets,
        assignedCspIds
    ) { list, ids ->
        if (ids == null) list else list.filter { it.target.cspId in ids }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val targetHistory: StateFlow<List<TargetHistoryEntity>> = repository.targetHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val targetTemplates: StateFlow<List<TargetTemplateEntity>> = repository.targetTemplates
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allFollowUps: StateFlow<List<FollowUpEntity>> = combine(
        repository.allFollowUps,
        assignedCspIds
    ) { list, ids ->
        if (ids == null) list else list.filter { it.cspId in ids }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val quickRemarks: StateFlow<List<FollowUpQuickRemarkEntity>> = repository.quickRemarks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val enabledQuickRemarks: StateFlow<List<FollowUpQuickRemarkEntity>> = repository.enabledQuickRemarks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val whatsAppTemplates: StateFlow<List<WhatsAppTemplateEntity>> = repository.whatsAppTemplates
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val appSettings: StateFlow<AppSettingsEntity> = repository.appSettings
        .map { it ?: AppSettingsEntity() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettingsEntity())

    val notificationSettings: StateFlow<NotificationSettingsEntity> = repository.notificationSettings
        .map { it ?: NotificationSettingsEntity() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NotificationSettingsEntity())

    val activityLogs: StateFlow<List<ActivityLogEntity>> = repository.activityLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val backupHistory: StateFlow<List<BackupMetadataEntity>> = repository.backupHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val excelPresets: StateFlow<List<ExcelReportPresetEntity>> = repository.excelPresets
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // Unified Dashboard & Selected-Date Summary Flow
    val dashboardSnapshot: StateFlow<DashboardSnapshot> = combine(
        selectedDate,
        csps,
        enabledParameters,
        allCycles,
        allReports,
        allTargets,
        allFollowUps,
        appSettings
    ) { arr ->
        val date = arr[0] as String
        @Suppress("UNCHECKED_CAST")
        val cspList = arr[1] as List<CspWithOperators>
        @Suppress("UNCHECKED_CAST")
        val params = arr[2] as List<ReportParameterEntity>
        @Suppress("UNCHECKED_CAST")
        val cycles = arr[3] as List<ReportCycleEntity>
        @Suppress("UNCHECKED_CAST")
        val reports = arr[4] as List<DailyReportWithValues>
        @Suppress("UNCHECKED_CAST")
        val targets = arr[5] as List<CspTargetWithValues>
        @Suppress("UNCHECKED_CAST")
        val followUps = arr[6] as List<FollowUpEntity>
        val settings = arr[7] as AppSettingsEntity

        buildDashboardSnapshot(date, cspList, params, cycles, reports, targets, followUps, settings.reportingMode)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        DashboardSnapshot(
            selectedDate = ReportCalculator.todayIso(),
            reportingMode = "CUMULATIVE",
            totalActiveCsps = 0,
            inactiveCsps = 0,
            reportsReceived = 0,
            reportsPending = 0,
            partialReports = 0,
            lateReports = 0,
            followUpsRequired = 0,
            targetAchievers = 0,
            targetPending = 0,
            hasAnyTargetSet = false,
            correctionsRequired = 0,
            parameterAggregates = emptyList(),
            cspSummaries = emptyList(),
            pendingCsps = emptyList(),
            topPerformers = emptyList(),
            recentFollowUps = emptyList()
        )
    )

    private fun buildDashboardSnapshot(
        date: String,
        cspList: List<CspWithOperators>,
        params: List<ReportParameterEntity>,
        cycles: List<ReportCycleEntity>,
        reports: List<DailyReportWithValues>,
        targets: List<CspTargetWithValues>,
        followUps: List<FollowUpEntity>,
        reportingMode: String
    ): DashboardSnapshot {
        val cyclesById = cycles.associateBy { it.id }
        val enabledCodes = params.map { it.code }.toSet()
        val reportsOnDate = reports.filter { it.report.reportDate == date }.groupBy { it.report.cspId }
        val targetsOnDate = targets.filter { it.target.targetDate == date && it.target.periodType == "DAILY" }
            .associateBy { it.target.cspId }

        val openFollowUpCspIds = followUps
            .filter { it.status in setOf("PENDING", "FOLLOW_UP_LATER", "NOT_REACHABLE", "ESCALATED") }
            .map { it.cspId }
            .toSet()

        val summaries = cspList.map { cw ->
            val myReports = reportsOnDate[cw.csp.cspId].orEmpty()
            val achMap = ReportCalculator.computeCspDayAchievements(
                myReports.map { it.report to it.values },
                cyclesById,
                reportingMode
            )
            val tgtMap = targetsOnDate[cw.csp.cspId]?.values?.associate { it.parameterCode to it.targetValue }.orEmpty()
            val totalAch = enabledCodes.sumOf { achMap[it] ?: 0 }
            val totalTgt = enabledCodes.sumOf { tgtMap[it] ?: 0 }
            val rStatus = ReportCalculator.determineCspDayStatus(cw.csp, myReports.map { it.report })
            val tStatus = ReportCalculator.computeTargetStatusFromMaps(achMap, tgtMap, enabledCodes)

            CspDaySummary(
                csp = cw.csp,
                operators = cw.operators,
                reportStatus = rStatus,
                targetStatus = tStatus,
                parameterValues = achMap,
                targetValues = tgtMap,
                totalAchieved = totalAch,
                totalTarget = totalTgt,
                reportsOnDate = myReports.map { it.report },
                hasPendingFollowUp = cw.csp.cspId in openFollowUpCspIds
            )
        }

        val activeSummaries = summaries.filter { it.csp.isActive }
        val received = activeSummaries.count {
            it.reportStatus in setOf(
                CspDailyReportStatus.SUBMITTED,
                CspDailyReportStatus.PARTIAL,
                CspDailyReportStatus.LATE,
                CspDailyReportStatus.ZERO_REPORT
            )
        }
        val pendingList = activeSummaries.filter {
            it.reportStatus == CspDailyReportStatus.PENDING ||
                it.reportStatus == CspDailyReportStatus.DRAFT ||
                it.reportStatus == CspDailyReportStatus.NOT_REPORTED
        }
        val partialCount = activeSummaries.count { it.reportStatus == CspDailyReportStatus.PARTIAL }
        val lateCount = activeSummaries.count { it.reportStatus == CspDailyReportStatus.LATE }
        val correctionsCount = activeSummaries.count { s ->
            s.reportStatus == CspDailyReportStatus.PARTIAL || s.hasPendingFollowUp
        }
        val achievers = activeSummaries.count { it.targetStatus == TargetStatus.ACHIEVED }
        val tgtPending = activeSummaries.count {
            it.targetStatus == TargetStatus.IN_PROGRESS || it.targetStatus == TargetStatus.NOT_ACHIEVED
        }

        val paramAggs = params.map { p ->
            val ach = activeSummaries.sumOf { it.parameterValues[p.code] ?: 0 }
            val tgt = activeSummaries.sumOf { it.targetValues[p.code] ?: 0 }
            ParameterAggregate(p, ach, tgt)
        }

        val topPerformers = activeSummaries
            .sortedByDescending { it.totalAchieved }
            .take(5)

        val hasAnyTarget = activeSummaries.any { it.totalTarget > 0 } || paramAggs.any { it.target > 0 }

        return DashboardSnapshot(
            selectedDate = date,
            reportingMode = reportingMode,
            totalActiveCsps = activeSummaries.size,
            inactiveCsps = summaries.count { !it.csp.isActive },
            reportsReceived = received,
            reportsPending = pendingList.size,
            partialReports = partialCount,
            lateReports = lateCount,
            followUpsRequired = openFollowUpCspIds.size,
            targetAchievers = achievers,
            targetPending = tgtPending,
            hasAnyTargetSet = hasAnyTarget,
            correctionsRequired = correctionsCount,
            parameterAggregates = paramAggs,
            cspSummaries = summaries,
            pendingCsps = pendingList,
            topPerformers = topPerformers,
            recentFollowUps = followUps.take(8)
        )
    }

    fun setSelectedDate(date: String) {
        _selectedDate.value = date
    }

    fun setDirectoryFilter(filter: String) {
        _directoryFilter.value = filter
    }

    fun setDirectorySearchQuery(query: String) {
        _directorySearchQuery.value = query
    }

    fun setDirectorySort(sort: String) {
        _directorySort.value = sort
    }

    fun emitMessage(msg: String) {
        _uiMessage.tryEmit(msg)
    }

    fun refreshData() {
        viewModelScope.launch {
            repository.ensureSeeded()
            emitMessage("Dashboard refreshed for ${selectedDate.value}")
        }
    }

    // --- Authentication ---
    fun markUnlocked() {
        _isUnlocked.value = true
    }

    fun lockApp() {
        _isUnlocked.value = false
    }

    fun setupPin(pin: String, enableBiometric: Boolean) {
        viewModelScope.launch {
            pinManager.setPin(pin)
            repository.updateAppSettings {
                it.copy(pinEnabled = true, biometricEnabled = enableBiometric)
            }
            _isUnlocked.value = true
            emitMessage("Security PIN configured")
        }
    }

    fun disablePin() {
        viewModelScope.launch {
            pinManager.clearPin()
            repository.updateAppSettings {
                it.copy(pinEnabled = false, biometricEnabled = false)
            }
            _isUnlocked.value = true
            emitMessage("PIN protection disabled")
        }
    }

    // --- Demo Data ---
    fun loadDemoNetwork() {
        viewModelScope.launch {
            DemoDataSeeder.loadDemoNetwork(app.database)
            emitMessage("Sample demo CSP network loaded (removable in Settings)")
        }
    }

    fun clearDemoNetwork() {
        viewModelScope.launch {
            DemoDataSeeder.clearDemoNetwork(app.database)
            emitMessage("Demo data removed cleanly")
        }
    }

    // --- CSP Actions ---
    fun saveCsp(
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
        bcName: String = "",
        onResult: (Result<Unit>) -> Unit
    ) {
        viewModelScope.launch {
            val res = repository.createOrUpdateCsp(
                isEdit, cspId, cspName, mainKoContact, branchName, branchCode,
                subKoAssigned, subKos, isActive, remarks, bcName
            )
            onResult(res)
        }
    }

    fun toggleCspActive(cspId: String, active: Boolean) {
        viewModelScope.launch {
            repository.toggleCspActive(cspId, active)
            emitMessage(if (active) "$cspId reactivated" else "$cspId deactivated")
        }
    }

    fun deleteCsp(cspId: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteCsp(cspId)
            emitMessage("CSP $cspId deleted")
            onDone()
        }
    }

    fun deleteReport(reportId: Long, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteReport(reportId)
            emitMessage("Report deleted")
            onDone()
        }
    }

    fun importCsps(rows: List<ParsedImportCspRow>, onDone: (Int) -> Unit) {
        viewModelScope.launch {
            val count = repository.importParsedCsps(rows)
            emitMessage("Imported $count CSP point(s)")
            onDone(count)
        }
    }

    // --- Report Actions ---
    fun saveOrSubmitReport(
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
        correctionReason: String = "",
        onResult: (SaveReportResult) -> Unit
    ) {
        viewModelScope.launch {
            val res = repository.saveOrSubmitReport(
                existingReportId, cspId, reportDate, cycleId, parameterValues,
                isDraft, isPartial, isZeroReport, attributedOperatorName, attributedRole,
                remarks, allowOverwriteDuplicate, correctionReason
            )
            onResult(res)
        }
    }

    // --- Target Actions ---
    fun assignTargets(
        cspIds: List<String>,
        targetDate: String,
        periodType: String,
        assignmentType: String,
        values: Map<String, Int>,
        remarks: String,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.assignTargets(cspIds, targetDate, periodType, assignmentType, values, remarks)
            emitMessage("Assigned targets to ${cspIds.size} CSP(s)")
            onDone()
        }
    }

    fun copyPreviousDayTargets(targetDate: String) {
        viewModelScope.launch {
            val prev = ReportCalculator.safeParseDate(targetDate).minusDays(1).format(ReportCalculator.ISO_DATE)
            val count = repository.copyPreviousDayTargets(targetDate)
            if (count > 0) emitMessage("Copied targets for $count CSP(s) from $prev")
            else emitMessage("No previous day targets found to copy")
        }
    }

    fun saveTargetTemplate(name: String, periodType: String, values: Map<String, Int>, remarks: String) {
        viewModelScope.launch {
            repository.saveTargetTemplate(name, periodType, values, remarks)
            emitMessage("Target template '$name' saved")
        }
    }

    fun deleteTargetTemplate(id: Long) {
        viewModelScope.launch { repository.deleteTargetTemplate(id) }
    }

    // --- Follow-ups ---
    fun saveFollowUp(followUp: FollowUpEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.saveFollowUp(followUp)
            emitMessage("Follow-up saved for ${followUp.cspId}")
            onDone()
        }
    }

    fun updateFollowUpStatus(id: Long, status: String) {
        viewModelScope.launch {
            repository.updateFollowUpStatus(id, status)
            emitMessage("Follow-up status updated to $status")
        }
    }

    fun deleteFollowUp(id: Long) {
        viewModelScope.launch {
            repository.deleteFollowUp(id)
            emitMessage("Follow-up deleted")
        }
    }

    fun renameQuickRemark(remark: FollowUpQuickRemarkEntity, newLabel: String) {
        viewModelScope.launch {
            repository.renameQuickRemark(remark, newLabel)
            emitMessage("Follow-up remark updated everywhere")
        }
    }

    // --- Export & Backup ---
    fun buildExportTable(
        type: ExportReportType,
        startDate: String,
        endDate: String,
        branchFilter: String,
        cspFilter: String,
        statusFilter: String
    ): ExportTableData {
        return ReportExportEngine.buildExportTable(
            type = type,
            startDate = startDate,
            endDate = endDate,
            branchFilter = branchFilter,
            cspFilter = cspFilter,
            statusFilter = statusFilter,
            csps = csps.value,
            reports = allReports.value,
            targets = allTargets.value,
            followUps = allFollowUps.value,
            parameters = allParameters.value,
            cyclesById = allCycles.value.associateBy { it.id },
            reportingMode = appSettings.value.reportingMode
        )
    }

    fun buildCustomFilteredTable(
        selectedCspIds: Set<String>,
        selectedParamCodes: Set<String>,
        startDate: String,
        endDate: String = startDate
    ): ExportTableData {
        val chosenCsps = csps.value.filter { it.csp.cspId in selectedCspIds }
        val availableParams = (allParameters.value + enabledParameters.value).distinctBy { it.code }
        val chosenParams = availableParams.filter { it.code in selectedParamCodes }.sortedBy { it.sortOrder }
        val fromDisp = ReportCalculator.formatDatedDdMmYyyy(startDate)
        val dateSubtitle = if (startDate == endDate) {
            fromDisp
        } else {
            "$fromDisp to ${ReportCalculator.formatDatedDdMmYyyy(endDate)}"
        }
        return ReportExportEngine.buildCustomFilteredTable(
            title = "CSP & Parameter Report",
            subtitle = dateSubtitle,
            selectedCsps = chosenCsps,
            selectedParams = chosenParams,
            reports = allReports.value,
            startDate = startDate,
            endDate = endDate,
            cyclesById = allCycles.value.associateBy { it.id },
            reportingMode = appSettings.value.reportingMode
        )
    }

    fun formatCustomFilteredText(table: ExportTableData): String =
        ReportExportEngine.formatTableAsText(table)

    fun exportAndShare(context: Context, table: ExportTableData, format: ExportFormat, prefix: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = ReportExportEngine.exportToShareFile(context, table, format, prefix)
            withContext(Dispatchers.Main) {
                res.onSuccess { file ->
                    ReportExportEngine.shareFile(context, file, format.mime)
                }.onFailure { err ->
                    emitMessage("Export failed: ${err.message}")
                }
            }
        }
    }

    fun saveExportToDownloads(context: Context, table: ExportTableData, format: ExportFormat, prefix: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
                .format(java.util.Date())
            val fileName = "${prefix}_$stamp.${format.ext}"
            val res = com.cspmonitor.app.utils.ReportDownloads.saveFile(
                context = context,
                fileName = fileName,
                extension = format.ext,
                mimeType = format.mime
            ) { out ->
                ReportExportEngine.writeFormattedToStream(out, table, format)
            }
            res.onSuccess { path -> emitMessage("Saved to $path") }
                .onFailure { err -> emitMessage("Save failed: ${err.message}") }
        }
    }

    fun saveBackupToDownloads(fileName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = backupManager.writeBackupToDownloads(fileName)
            res.onSuccess { emitMessage("Backup saved to Downloads/CSPMonitor ($it)") }
                .onFailure { emitMessage("Backup failed: ${it.message}") }
        }
    }

    fun exportToUri(context: Context, uri: Uri, table: ExportTableData, format: ExportFormat) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = ReportExportEngine.exportToSafUri(context, uri, table, format)
            res.onSuccess { emitMessage("${format.label} saved successfully") }
                .onFailure { emitMessage("Save failed: ${it.message}") }
        }
    }

    fun saveBackupToUri(uri: Uri, fileName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = backupManager.writeBackupToUri(uri, fileName)
            res.onSuccess { emitMessage("Backup saved: $it") }
                .onFailure { emitMessage("Backup failed: ${it.message}") }
        }
    }

    fun shareBackup(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = backupManager.createShareableBackupFile()
            withContext(Dispatchers.Main) {
                res.onSuccess { file ->
                    ReportExportEngine.shareFile(context, file, "application/json")
                }.onFailure { err ->
                    emitMessage("Backup share failed: ${err.message}")
                }
            }
        }
    }

    fun validateBackupUri(uri: Uri, onResult: (Result<BackupPreview>) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = backupManager.readAndValidateBackupUri(uri)
            withContext(Dispatchers.Main) { onResult(res) }
        }
    }

    fun restoreBackup(payload: com.cspmonitor.app.data.backup.CspMonitorBackupPayload, onDone: (Result<Unit>) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = backupManager.restoreFromBackup(payload)
            withContext(Dispatchers.Main) { onDone(res) }
        }
    }

    // --- Settings, Parameters, Cycles, Notifications, Templates ---
    fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        viewModelScope.launch { repository.updateAppSettings(transform) }
    }

    fun setHourlyReportingActive(context: Context, active: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(hourlyReportingActive = active) }
            repository.updateNotificationSettings { it.copy(hourlyReminder = active) }
            rescheduleAlarmsNow(context)
        }
    }

    fun saveAdminBcNameOnce(rawName: String) {
        val clean = rawName.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            val current = repository.db.settingsAndCommsDao().getAppSettings() ?: AppSettingsEntity()
            if (current.auditBcName.isNotBlank()) {
                emitMessage("BC name is already saved and cannot be changed")
                return@launch
            }
            repository.updateAppSettings { it.copy(auditBcName = clean) }
            val now = System.currentTimeMillis()
            repository.db.cspDao().getAll()
                .filter { it.bcName.isBlank() }
                .forEach { csp ->
                    repository.db.cspDao().update(csp.copy(bcName = clean, updatedAt = now))
                }
            if (authManager.session.value?.role == AuthRole.ADMIN) {
                val synced = app.remoteSync.saveAdminBcName(clean)
                emitMessage(
                    if (synced) "BC name saved to database"
                    else "BC name saved locally; database sync failed — check network"
                )
            } else {
                emitMessage("BC name saved")
            }
        }
    }

    fun updateNotifications(context: Context, transform: (NotificationSettingsEntity) -> NotificationSettingsEntity) {
        viewModelScope.launch {
            repository.updateNotificationSettings(transform)
            rescheduleAlarmsNow(context)
        }
    }

    fun rescheduleAlarms(context: Context) {
        viewModelScope.launch {
            rescheduleAlarmsNow(context)
        }
    }

    private suspend fun rescheduleAlarmsNow(context: Context) {
        val ns = repository.db.settingsAndCommsDao().getNotificationSettings() ?: NotificationSettingsEntity()
        val appSet = repository.db.settingsAndCommsDao().getAppSettings() ?: AppSettingsEntity()
        val cycles = repository.db.reportCycleDao().getAll()
        ReminderScheduler.scheduleAllReminders(
            context = context,
            enabled = ns.notificationsEnabled,
            hourlyActive = appSet.hourlyReportingActive,
            hourlyReminderEnabled = ns.hourlyReminder,
            dailyReminderTimeHHmm = ns.reminderTime,
            cycles = cycles,
            soundEnabled = ns.soundEnabled,
            soundKey = ns.soundKey
        )
    }

    fun sendTestNotification(context: Context) {
        val snap = dashboardSnapshot.value
        val ns = notificationSettings.value
        val appSet = appSettings.value
        NotificationHelper.showNotification(
            context,
            NotificationHelper.CHANNEL_REPORTING,
            9001,
            "CSP Monitor Alert Test (${ReportCalculator.nowTime12Hr()})",
            "Active CSPs: ${snap.totalActiveCsps} • Pending: ${snap.reportsPending} • Follow-ups: ${snap.followUpsRequired}",
            withSound = ns.soundEnabled,
            soundKey = ns.soundKey,
            bypassDndIfPermitted = appSet.dndBypassChoice != "NEVER"
        )
        emitMessage("Test notification with sound triggered")
    }

    fun upsertParameter(param: ReportParameterEntity) {
        viewModelScope.launch { repository.upsertParameter(param) }
    }

    fun moveParameterOrder(param: ReportParameterEntity, delta: Int) {
        viewModelScope.launch { repository.moveParameterOrder(param, delta) }
    }

    fun upsertCycle(cycle: ReportCycleEntity, context: Context? = null) {
        viewModelScope.launch {
            repository.upsertCycle(cycle)
            if (context != null) rescheduleAlarmsNow(context)
        }
    }

    fun deleteCustomCycle(id: String) {
        viewModelScope.launch { repository.deleteCustomCycle(id) }
    }

    fun deleteCycle(context: Context, id: String) {
        viewModelScope.launch {
            repository.deleteCycle(id)
            rescheduleAlarmsNow(context)
            emitMessage("Reporting cycle removed")
        }
    }

    fun upsertQuickRemark(remark: FollowUpQuickRemarkEntity) {
        viewModelScope.launch { repository.upsertQuickRemark(remark) }
    }

    fun deleteQuickRemark(id: Long) {
        viewModelScope.launch { repository.deleteQuickRemark(id) }
    }

    fun upsertWhatsAppTemplate(template: WhatsAppTemplateEntity) {
        viewModelScope.launch { repository.upsertWhatsAppTemplate(template) }
    }

    fun deleteWhatsAppTemplate(id: Long) {
        viewModelScope.launch { repository.deleteWhatsAppTemplate(id) }
    }

    // --- Excel Report Presets ---

    fun readUploadedXlsxUri(context: Context, uri: Uri, onResult: (Result<Pair<String, ByteArray>>) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                val resolver = context.contentResolver
                var displayName = "template.xlsx"
                resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) {
                                displayName = cursor.getString(idx).orEmpty().ifBlank { displayName }
                            }
                        }
                    }
                if (!displayName.lowercase(java.util.Locale.US).endsWith(".xlsx")) {
                    error("Please select an Excel (.xlsx) file")
                }
                val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Could not read selected Excel file")
                require(bytes.isNotEmpty()) { "Selected Excel file is empty" }
                // Validate that it parses cleanly as an .xlsx workbook
                val params = (allParameters.value + enabledParameters.value).distinctBy { it.code }.sortedBy { it.sortOrder }
                XlsxPresetEngine.inspectWorkbook(bytes, params).getOrThrow()
                displayName to bytes
            }
            withContext(Dispatchers.Main) { onResult(res) }
        }
    }

    fun inspectXlsxBytes(
        bytes: ByteArray,
        preferredSheetPath: String? = null,
        preferredHeaderRow: Int? = null
    ): Result<XlsxTemplateInspection> {
        val params = (allParameters.value + enabledParameters.value)
            .distinctBy { it.code }
            .sortedBy { it.sortOrder }
        return XlsxPresetEngine.inspectWorkbook(
            xlsxBytes = bytes,
            parameters = params,
            preferredSheetPath = preferredSheetPath,
            preferredHeaderRow = preferredHeaderRow
        )
    }

    fun readPresetBytes(context: Context, preset: ExcelReportPresetEntity): ByteArray? {
        val file = File(context.filesDir, preset.templateFilePath)
        return if (file.exists()) runCatching { file.readBytes() }.getOrNull() else null
    }

    fun parsePresetParamMappings(jsonStr: String): Map<String, String> =
        runCatching {
            Json.decodeFromString<Map<String, String>>(jsonStr)
        }.getOrElse { emptyMap() }

    fun saveExcelPreset(
        context: Context,
        existingPreset: ExcelReportPresetEntity? = null,
        name: String,
        fileName: String,
        templateBytes: ByteArray?,
        sheetName: String,
        sheetPath: String,
        headerRowNumber: Int,
        cspIdColumn: String,
        paramMappings: Map<String, String>,
        dateCellRef: String,
        unmatchedPolicy: UnmatchedCspPolicy,
        onDone: (Result<Long>) -> Unit = {}
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                val cleanName = name.trim().ifBlank { fileName.removeSuffix(".xlsx") }
                require(cspIdColumn.isNotBlank()) { "Select the CSP ID column" }
                require(paramMappings.isNotEmpty()) { "Map at least one parameter column" }

                val relPath = if (templateBytes != null) {
                    val dir = File(context.filesDir, "excel_presets").apply { mkdirs() }
                    val file = File(dir, "preset_${System.currentTimeMillis()}.xlsx")
                    file.writeBytes(templateBytes)
                    "excel_presets/${file.name}"
                } else {
                    existingPreset?.templateFilePath?.takeIf { it.isNotBlank() }
                        ?: error("Template file missing")
                }

                val now = System.currentTimeMillis()
                val entity = ExcelReportPresetEntity(
                    id = existingPreset?.id ?: 0L,
                    name = cleanName,
                    fileName = fileName,
                    templateFilePath = relPath,
                    sheetName = sheetName,
                    sheetPath = sheetPath,
                    headerRowNumber = headerRowNumber,
                    cspIdColumn = cspIdColumn,
                    paramMappingsJson = Json.encodeToString(paramMappings),
                    dateCellRef = dateCellRef.trim().uppercase(java.util.Locale.US),
                    unmatchedPolicy = unmatchedPolicy.name,
                    createdAt = existingPreset?.createdAt ?: now,
                    updatedAt = now
                )
                repository.upsertExcelPreset(entity)
            }
            withContext(Dispatchers.Main) {
                res.onSuccess { emitMessage("Excel preset '${name.trim()}' saved") }
                    .onFailure { emitMessage("Preset save failed: ${it.message}") }
                onDone(res)
            }
        }
    }

    fun deleteExcelPreset(context: Context, preset: ExcelReportPresetEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteExcelPreset(preset.id)
            runCatching { File(context.filesDir, preset.templateFilePath).delete() }
            emitMessage("Deleted preset '${preset.name}'")
        }
    }

    fun computeAchievementsByCsp(startDate: String, endDate: String): Map<String, Map<String, Int>> {
        val cyclesById = allCycles.value.associateBy { it.id }
        val mode = appSettings.value.reportingMode
        val rangeReports = allReports.value.filter {
            it.report.reportDate in startDate..endDate && it.report.status != "DRAFT"
        }
        val byCsp = rangeReports.groupBy { it.report.cspId }
        val result = linkedMapOf<String, Map<String, Int>>()
        // Include every CSP registered in the app so related CSP rows in the Excel
        // are always populated with collected figures (or 0 if no report yet),
        // while other/external CSP IDs follow the preset's UnmatchedCspPolicy.
        csps.value.forEach { cw ->
            val cspId = cw.csp.cspId
            val cspReports = byCsp[cspId].orEmpty()
            val agg = mutableMapOf<String, Int>()
            cspReports.groupBy { it.report.reportDate }.values.forEach { dayList ->
                val dayAch = ReportCalculator.computeCspDayAchievements(
                    dayList.map { it.report to it.values },
                    cyclesById,
                    mode
                )
                dayAch.forEach { (code, value) -> agg[code] = (agg[code] ?: 0) + value }
            }
            result[cspId] = agg
        }
        return result
    }

    private fun fillPresetToStream(
        context: Context,
        preset: ExcelReportPresetEntity,
        startDate: String,
        endDate: String,
        out: java.io.OutputStream
    ): XlsxFillResult {
        val templateBytes = readPresetBytes(context, preset)
            ?: error("Saved template file not found; please re-upload the Excel file")
        val paramMap = parsePresetParamMappings(preset.paramMappingsJson)
        val achievements = computeAchievementsByCsp(startDate, endDate)
        val fromDisp = ReportCalculator.formatDatedDdMmYyyy(startDate)
        val dateDisplay = if (startDate == endDate) fromDisp else "$fromDisp to ${ReportCalculator.formatDatedDdMmYyyy(endDate)}"
        return XlsxPresetEngine.fillWorkbookFromTemplate(
            templateBytes = templateBytes,
            sheetPath = preset.sheetPath,
            headerRowNumber = preset.headerRowNumber,
            cspIdColumn = preset.cspIdColumn,
            paramColumnMap = paramMap,
            dateCellRef = preset.dateCellRef,
            dateDisplay = dateDisplay,
            achievementsByCspId = achievements,
            unmatchedPolicy = UnmatchedCspPolicy.fromName(preset.unmatchedPolicy),
            out = out
        ).getOrThrow()
    }

    fun exportExcelPresetToDownloads(
        context: Context,
        preset: ExcelReportPresetEntity,
        startDate: String,
        endDate: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val baseName = preset.name.ifBlank { preset.fileName.removeSuffix(".xlsx") }
            val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
                .format(java.util.Date())
            val fileName = "${baseName}_$stamp.xlsx"
            var fillResult: XlsxFillResult? = null
            val res = com.cspmonitor.app.utils.ReportDownloads.saveFile(
                context = context,
                fileName = fileName,
                extension = "xlsx",
                mimeType = ExportFormat.XLSX.mime
            ) { out ->
                fillResult = fillPresetToStream(context, preset, startDate, endDate, out)
            }
            res.onSuccess { path ->
                val info = fillResult
                val detail = if (info != null) {
                    " (${info.matchedAppCsps} filled, ${info.otherCspRowsInSheet} other)"
                } else ""
                emitMessage("Saved to $path$detail")
            }.onFailure { err ->
                emitMessage("Excel export failed: ${err.message}")
            }
        }
    }

    fun shareExcelPreset(
        context: Context,
        preset: ExcelReportPresetEntity,
        startDate: String,
        endDate: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                val base = com.cspmonitor.app.utils.ReportDownloads.sanitizeFileName(
                    "${preset.name.ifBlank { "Preset" }}_$startDate",
                    "xlsx"
                )
                val file = File(dir, base)
                val fill = java.io.FileOutputStream(file).use { out ->
                    fillPresetToStream(context, preset, startDate, endDate, out)
                }
                file to fill
            }
            withContext(Dispatchers.Main) {
                res.onSuccess { (file, fill) ->
                    emitMessage("Prepared ${fill.matchedAppCsps} CSP(s) (${fill.otherCspRowsInSheet} other)")
                    ReportExportEngine.shareFile(context, file, ExportFormat.XLSX.mime)
                }.onFailure { err ->
                    emitMessage("Share failed: ${err.message}")
                }
            }
        }
    }

    fun exportExcelPresetToUri(
        context: Context,
        uri: Uri,
        preset: ExcelReportPresetEntity,
        startDate: String,
        endDate: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                var fillResult: XlsxFillResult? = null
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    fillResult = fillPresetToStream(context, preset, startDate, endDate, out)
                } ?: error("Could not write to selected document URI")
                fillResult
            }
            res.onSuccess { fill ->
                val detail = if (fill != null) " (${fill.matchedAppCsps} filled)" else ""
                emitMessage("Excel saved successfully$detail")
            }.onFailure { err ->
                emitMessage("Save failed: ${err.message}")
            }
        }
    }
}
