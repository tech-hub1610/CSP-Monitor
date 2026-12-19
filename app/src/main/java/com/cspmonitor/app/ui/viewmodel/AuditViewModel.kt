package com.cspmonitor.app.ui.viewmodel

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cspmonitor.app.CspMonitorApp
import com.cspmonitor.app.audit.AuditDocumentExpiry
import com.cspmonitor.app.audit.AuditEvidenceType
import com.cspmonitor.app.audit.AuditExpiryTracker
import com.cspmonitor.app.audit.AuditSectionState
import com.cspmonitor.app.audit.AuditStatus
import com.cspmonitor.app.data.db.AuditEntity
import com.cspmonitor.app.data.db.AuditFindingActionEntity
import com.cspmonitor.app.data.db.AuditFindingEntity
import com.cspmonitor.app.data.db.AuditWithDetails
import com.cspmonitor.app.data.db.CspWithOperators
import com.cspmonitor.app.export.AuditReportExporter
import com.cspmonitor.app.security.AuthRole
import com.cspmonitor.app.utils.ReportDownloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AuditViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as CspMonitorApp
    val repository = app.auditRepository
    private val authManager = app.authManager

    private val assignedCspIds: Flow<Set<String>?> = combine(
        authManager.session,
        authManager.assignments
    ) { session, assignments ->
        if (session == null || session.role == AuthRole.ADMIN) null
        else assignments[session.username]?.takeIf { it.isNotEmpty() }
    }

    private fun scopedAudits(source: Flow<List<AuditEntity>>): Flow<List<AuditEntity>> =
        combine(source, assignedCspIds) { list, ids ->
            if (ids == null) list else list.filter { it.cspId in ids }
        }

    private fun scopedFindings(
        source: Flow<List<AuditFindingEntity>>
    ): Flow<List<AuditFindingEntity>> =
        combine(source, assignedCspIds) { list, ids ->
            if (ids == null) list else list.filter { it.cspId in ids }
        }

    val audits: StateFlow<List<AuditEntity>> = scopedAudits(repository.audits)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val drafts: StateFlow<List<AuditEntity>> = scopedAudits(repository.drafts)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Everything that left draft state, including reviewed audits. */
    val submitted: StateFlow<List<AuditEntity>> = scopedAudits(
        repository.audits.map { list -> list.filter { it.status != AuditStatus.DRAFT } }
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val finished: StateFlow<List<AuditEntity>> = submitted

    val summary = combine(repository.audits, assignedCspIds) { list, ids ->
        val scoped = if (ids == null) list else list.filter { it.cspId in ids }
        com.cspmonitor.app.data.repository.AuditSummary(
            total = scoped.size,
            drafts = scoped.count { it.status == AuditStatus.DRAFT },
            submitted = scoped.count { it.status != AuditStatus.DRAFT },
            highRisk = scoped.count { it.riskStatus == com.cspmonitor.app.audit.AuditRiskStatus.HIGH },
            mediumRisk = scoped.count { it.riskStatus == com.cspmonitor.app.audit.AuditRiskStatus.MEDIUM },
            lowRisk = scoped.count { it.riskStatus == com.cspmonitor.app.audit.AuditRiskStatus.LOW },
            unassessed = scoped.count { it.riskStatus == com.cspmonitor.app.audit.AuditRiskStatus.UNASSESSED },
            lastSubmittedAt = scoped.filter { it.status != AuditStatus.DRAFT }
                .maxOfOrNull { it.submittedAt ?: it.updatedAt }
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        com.cspmonitor.app.data.repository.AuditSummary()
    )

    val csps: StateFlow<List<CspWithOperators>> = combine(
        app.repository.cspsWithOperators,
        assignedCspIds
    ) { list, ids ->
        val scoped = if (ids == null) list else list.filter { it.csp.cspId in ids }
        scoped.filter { it.csp.isActive }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val selectedAuditId = MutableStateFlow<Long?>(null)

    val details: StateFlow<AuditWithDetails?> = selectedAuditId
        .flatMapLatest { id -> if (id == null) flowOf(null) else repository.observeDetails(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _message = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val message = _message.asSharedFlow()

    val syncStatus = app.auditSync.status

    fun syncWithDatabase() {
        app.applicationScope.launch {
            app.auditSync.syncNow()
        }
    }

    private fun triggerBackgroundAuditSync() {
        app.applicationScope.launch {
            app.auditSync.syncNow()
        }
    }

    val inspectorName: String
        get() = authManager.session.value?.displayName?.takeIf { it.isNotBlank() } ?: "Supervisor"

    private val inspectorUserId: String?
        get() = authManager.session.value?.userId

    val isAdmin: Boolean
        get() = authManager.session.value?.role == AuthRole.ADMIN

    val expiringDocuments: StateFlow<List<AuditDocumentExpiry>> =
        repository.observeFinishedDetails()
            .map { AuditExpiryTracker.latestPerCsp(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun selectAudit(auditId: Long?) {
        selectedAuditId.value = auditId
    }

    fun observeAuditsForCsp(cspId: String): Flow<List<AuditEntity>> = repository.observeForCsp(cspId)

    fun createDraft(
        cspId: String,
        auditDate: String,
        onResult: (com.cspmonitor.app.data.repository.AuditCreateResult) -> Unit
    ) {
        viewModelScope.launch {
            val bcName = runCatching {
                val cspBc = app.repository.db.cspDao().getById(cspId)?.bcName.orEmpty()
                cspBc.ifBlank {
                    app.repository.db.settingsAndCommsDao().getAppSettings()?.auditBcName.orEmpty()
                }
            }.getOrDefault("")
            val result = repository.createDraft(
                cspId = cspId,
                auditDate = auditDate,
                inspectorName = inspectorName,
                inspectorUserId = inspectorUserId,
                bcName = bcName
            )
            when (result) {
                is com.cspmonitor.app.data.repository.AuditCreateResult.Created -> {
                    selectAudit(result.auditId)
                    _message.emit("Draft ${result.auditCode} created")
                }
                is com.cspmonitor.app.data.repository.AuditCreateResult.Existing -> {
                    selectAudit(result.auditId)
                    _message.emit("Resumed existing draft ${result.auditCode}")
                }
                is com.cspmonitor.app.data.repository.AuditCreateResult.Error -> {
                    _message.emit(result.message)
                }
            }
            onResult(result)
        }
    }

    fun saveSection(
        auditId: Long,
        sectionCode: String,
        state: AuditSectionState,
        onResult: ((com.cspmonitor.app.data.repository.AuditSaveResult) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val result = repository.saveSection(
                auditId,
                sectionCode,
                state,
                inspectorName,
                allowLockedEdit = isAdmin
            )
            if (result is com.cspmonitor.app.data.repository.AuditSaveResult.Success) {
                triggerBackgroundAuditSync()
            } else if (result is com.cspmonitor.app.data.repository.AuditSaveResult.Error) {
                _message.emit(result.message)
            }
            onResult?.invoke(result)
        }
    }

    fun saveDraft(
        auditId: Long,
        sectionCode: String,
        state: AuditSectionState,
        onResult: ((com.cspmonitor.app.data.repository.AuditSaveResult) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val result = repository.saveSection(
                auditId,
                sectionCode,
                state,
                inspectorName,
                allowLockedEdit = isAdmin
            )
            if (result is com.cspmonitor.app.data.repository.AuditSaveResult.Success) {
                repository.logDraftSaved(auditId, inspectorName)
                triggerBackgroundAuditSync()
                _message.emit("Draft saved")
            } else if (result is com.cspmonitor.app.data.repository.AuditSaveResult.Error) {
                _message.emit(result.message)
            }
            onResult?.invoke(result)
        }
    }

    fun updateRemarks(
        auditId: Long,
        remarks: String,
        onResult: ((com.cspmonitor.app.data.repository.AuditSaveResult) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val result = repository.updateRemarks(auditId, remarks)
            if (result is com.cspmonitor.app.data.repository.AuditSaveResult.Success) {
                triggerBackgroundAuditSync()
            } else if (result is com.cspmonitor.app.data.repository.AuditSaveResult.Error) {
                _message.emit(result.message)
            }
            onResult?.invoke(result)
        }
    }

    fun submit(
        auditId: Long,
        onResult: (com.cspmonitor.app.data.repository.AuditSubmitResult) -> Unit
    ) {
        viewModelScope.launch {
            val result = repository.submit(auditId, inspectorName)
            when (result) {
                is com.cspmonitor.app.data.repository.AuditSubmitResult.Success -> {
                    val synced = withTimeoutOrNull(12_000L) {
                        app.auditSync.syncNow()
                    }
                    if (synced == true) {
                        _message.emit("Audit ${result.auditCode} submitted & saved to database")
                    } else {
                        val reason = app.auditSync.status.value.lastError ?: "will retry automatically"
                        _message.emit("Audit ${result.auditCode} saved locally ($reason)")
                    }
                }
                is com.cspmonitor.app.data.repository.AuditSubmitResult.ValidationFailed ->
                    _message.emit("Complete the required fields before submitting")
                is com.cspmonitor.app.data.repository.AuditSubmitResult.Error ->
                    _message.emit(result.message)
            }
            onResult(result)
        }
    }

    fun deleteDraft(auditId: Long, onDone: () -> Unit) {
        viewModelScope.launch {
            val result = repository.deleteDraft(auditId, inspectorName)
            if (result is com.cspmonitor.app.data.repository.AuditSaveResult.Error) {
                _message.emit(result.message)
            } else {
                triggerBackgroundAuditSync()
                _message.emit("Draft deleted")
                onDone()
            }
        }
    }

    fun attachEvidence(
        auditId: Long,
        sectionCode: String,
        uri: Uri,
        evidenceType: String? = null,
        description: String = "",
        fieldKey: String = "",
        onDone: ((Boolean) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    runCatching {
                        app.contentResolver.takePersistableUriPermission(
                            uri,
                            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                    var name = uri.lastPathSegment ?: "Evidence"
                    var size = 0L
                    app.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIndex >= 0) name = cursor.getString(nameIndex) ?: name
                            if (sizeIndex >= 0) size = cursor.getLong(sizeIndex)
                        }
                    }
                    val type = evidenceType ?: if (
                        app.contentResolver.getType(uri)?.startsWith("image/") == true
                    ) AuditEvidenceType.PHOTO else AuditEvidenceType.DOCUMENT
                    val metadata = """{"size":$size,"mime":"${app.contentResolver.getType(uri).orEmpty()}"}"""
                    repository.addEvidence(
                        auditId = auditId,
                        sectionCode = sectionCode,
                        fieldKey = fieldKey,
                        evidenceType = type,
                        uri = uri.toString(),
                        displayName = name,
                        description = description,
                        metadataJson = metadata,
                        allowLockedEdit = isAdmin
                    )
                } catch (error: Exception) {
                    com.cspmonitor.app.data.repository.AuditSaveResult.Error(
                        error.message ?: "Could not attach evidence"
                    )
                }
            }
            when (result) {
                is com.cspmonitor.app.data.repository.AuditSaveResult.Success -> {
                    triggerBackgroundAuditSync()
                    _message.emit("Evidence attached")
                    onDone?.invoke(true)
                }
                is com.cspmonitor.app.data.repository.AuditSaveResult.Error -> {
                    _message.emit(result.message)
                    onDone?.invoke(false)
                }
            }
        }
    }

    fun removeEvidence(evidenceId: Long) {
        viewModelScope.launch {
            when (val result = repository.deleteEvidence(evidenceId, allowLockedEdit = isAdmin)) {
                is com.cspmonitor.app.data.repository.AuditSaveResult.Success -> {
                    triggerBackgroundAuditSync()
                    _message.emit("Evidence removed")
                }
                is com.cspmonitor.app.data.repository.AuditSaveResult.Error ->
                    _message.emit(result.message)
            }
        }
    }

    fun updateLocation(
        auditId: Long,
        latitude: Double?,
        longitude: Double?,
        locationText: String
    ) {
        viewModelScope.launch {
            repository.updateLocation(auditId, latitude, longitude, locationText)
        }
    }

    fun isDraft(audit: AuditEntity?): Boolean = audit?.status == AuditStatus.DRAFT

    fun validationFor(auditId: Long, onResult: (com.cspmonitor.app.audit.AuditValidationResult?) -> Unit) {
        viewModelScope.launch {
            onResult(repository.validationFor(auditId))
        }
    }

    val findings: StateFlow<List<AuditFindingEntity>> = scopedFindings(repository.findings)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val findingActions: StateFlow<List<AuditFindingActionEntity>> =
        repository.findingActions
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun findingsForAudit(auditId: Long): Flow<List<AuditFindingEntity>> =
        repository.observeFindingsForAudit(auditId)

    fun actionsForFinding(findingId: Long): Flow<List<AuditFindingActionEntity>> =
        repository.observeActionsForFinding(findingId)

    fun createFinding(
        auditId: Long,
        title: String,
        description: String,
        severity: String,
        assignedTo: String,
        dueDate: String,
        sectionCode: String = "",
        sourceKey: String = "",
        onResult: (com.cspmonitor.app.data.repository.AuditSaveResult) -> Unit
    ) {
        viewModelScope.launch {
            val result = repository.createFinding(
                auditId = auditId,
                title = title,
                description = description,
                severity = severity,
                assignedTo = assignedTo,
                dueDate = dueDate,
                sectionCode = sectionCode,
                sourceKey = sourceKey,
                actor = inspectorName
            )
            when (result) {
                is com.cspmonitor.app.data.repository.AuditSaveResult.Success ->
                    _message.emit("Finding raised")
                is com.cspmonitor.app.data.repository.AuditSaveResult.Error ->
                    _message.emit(result.message)
            }
            onResult(result)
        }
    }

    fun updateFindingStatus(
        findingId: Long,
        status: String,
        remarks: String,
        onResult: ((com.cspmonitor.app.data.repository.AuditSaveResult) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val result = repository.updateFindingStatus(findingId, status, remarks, inspectorName)
            when (result) {
                is com.cspmonitor.app.data.repository.AuditSaveResult.Success ->
                    _message.emit("Finding updated")
                is com.cspmonitor.app.data.repository.AuditSaveResult.Error ->
                    _message.emit(result.message)
            }
            onResult?.invoke(result)
        }
    }

    fun addFindingFollowUp(
        findingId: Long,
        remarks: String,
        onResult: ((com.cspmonitor.app.data.repository.AuditSaveResult) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val result = repository.addFindingFollowUp(findingId, remarks, inspectorName)
            when (result) {
                is com.cspmonitor.app.data.repository.AuditSaveResult.Success ->
                    _message.emit("Follow-up recorded")
                is com.cspmonitor.app.data.repository.AuditSaveResult.Error ->
                    _message.emit(result.message)
            }
            onResult?.invoke(result)
        }
    }

    fun deleteFinding(findingId: Long, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            if (!isAdmin) {
                _message.emit("Administrator access required")
                onDone(false)
                return@launch
            }
            when (val result = repository.deleteFinding(findingId, inspectorName)) {
                is com.cspmonitor.app.data.repository.AuditSaveResult.Success -> {
                    _message.emit("Finding deleted")
                    onDone(true)
                }
                is com.cspmonitor.app.data.repository.AuditSaveResult.Error -> {
                    _message.emit(result.message)
                    onDone(false)
                }
            }
        }
    }

    fun latestDetailsForCsp(cspId: String): Flow<AuditWithDetails?> = flow {
        emit(repository.getLatestFinishedDetailsForCsp(cspId))
    }

    fun adminReview(
        auditId: Long,
        status: String,
        remarks: String,
        onResult: (com.cspmonitor.app.data.repository.AuditSaveResult) -> Unit
    ) {
        viewModelScope.launch {
            if (!isAdmin) {
                onResult(com.cspmonitor.app.data.repository.AuditSaveResult.Error("Administrator access required"))
                return@launch
            }
            val result = repository.adminReview(auditId, status, remarks, inspectorName)
            when (result) {
                is com.cspmonitor.app.data.repository.AuditSaveResult.Success -> {
                    triggerBackgroundAuditSync()
                    _message.emit("Audit ${status.lowercase()}")
                }
                is com.cspmonitor.app.data.repository.AuditSaveResult.Error ->
                    _message.emit(result.message)
            }
            onResult(result)
        }
    }

    fun adminUpdateRemarks(
        auditId: Long,
        remarks: String,
        onResult: (com.cspmonitor.app.data.repository.AuditSaveResult) -> Unit
    ) {
        viewModelScope.launch {
            if (!isAdmin) {
                onResult(com.cspmonitor.app.data.repository.AuditSaveResult.Error("Administrator access required"))
                return@launch
            }
            val result = repository.adminSetRemarks(auditId, remarks, inspectorName)
            when (result) {
                is com.cspmonitor.app.data.repository.AuditSaveResult.Success -> {
                    triggerBackgroundAuditSync()
                    _message.emit("Administrator remarks saved")
                }
                is com.cspmonitor.app.data.repository.AuditSaveResult.Error ->
                    _message.emit(result.message)
            }
            onResult(result)
        }
    }

    fun adminDeleteAudit(auditId: Long, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            if (!isAdmin) {
                onDone(false)
                return@launch
            }
            when (val result = repository.adminDeleteAudit(auditId, inspectorName)) {
                is com.cspmonitor.app.data.repository.AuditSaveResult.Success -> {
                    triggerBackgroundAuditSync()
                    _message.emit("Audit deleted")
                    onDone(true)
                }
                is com.cspmonitor.app.data.repository.AuditSaveResult.Error -> {
                    _message.emit(result.message)
                    onDone(false)
                }
            }
        }
    }

    /**
     * Generates the CSP-wise audit PDF or Excel workbook and writes it straight to
     * Downloads with a progress notification. Generation failures are reported, never
     * thrown, so a report can never crash the app.
     */
    fun downloadAuditReport(
        auditId: Long,
        format: com.cspmonitor.app.export.ExportFormat = com.cspmonitor.app.export.ExportFormat.PDF,
        onDone: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            val details = repository.getDetails(auditId)
            if (details == null) {
                _message.emit("Audit not found")
                onDone(false)
                return@launch
            }
            val result = if (format == com.cspmonitor.app.export.ExportFormat.XLSX) {
                val fileName = ReportDownloads.reportFileName(
                    details.audit.cspId,
                    details.audit.auditCode,
                    "xlsx"
                )
                ReportDownloads.saveFile(
                    context = app,
                    fileName = fileName,
                    extension = "xlsx",
                    mimeType = format.mime
                ) { stream ->
                    AuditReportExporter.writeXlsx(details, stream)
                }
            } else {
                val fileName = ReportDownloads.reportFileName(
                    details.audit.cspId,
                    details.audit.auditCode,
                    "pdf"
                )
                ReportDownloads.savePdf(app, fileName) { stream ->
                    AuditReportExporter.write(app, details, stream)
                }
            }
            result.fold(
                onSuccess = { path ->
                    _message.emit("Report saved to $path")
                    onDone(true)
                },
                onFailure = { error ->
                    _message.emit(error.message ?: "The report could not be saved")
                    onDone(false)
                }
            )
        }
    }
}
