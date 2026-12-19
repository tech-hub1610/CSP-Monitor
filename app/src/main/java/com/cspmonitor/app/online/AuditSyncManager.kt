package com.cspmonitor.app.online

import android.content.Context
import android.net.Uri
import androidx.room.InvalidationTracker
import androidx.room.withTransaction
import com.cspmonitor.app.audit.AuditJson
import com.cspmonitor.app.data.db.AuditEntity
import com.cspmonitor.app.data.db.AuditEvidenceEntity
import com.cspmonitor.app.data.db.AuditFindingActionEntity
import com.cspmonitor.app.data.db.AuditFindingEntity
import com.cspmonitor.app.data.db.AuditOperatorEntity
import com.cspmonitor.app.data.db.AuditRevisionEntity
import com.cspmonitor.app.data.db.AuditSectionEntity
import com.cspmonitor.app.data.db.CspMonitorDatabase
import com.cspmonitor.app.security.AuthManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.UUID

data class AuditSyncStatus(
    val syncing: Boolean = false,
    val lastSyncedAt: Long = 0L,
    val lastError: String? = null
)

/**
 * Pushes and pulls CSP audits, sections, operators, evidence metadata, findings
 * and revisions against Supabase. The audit tables are optional: when the
 * backend has not been upgraded yet, every operation is skipped silently so the
 * existing sync contract keeps working.
 *
 * Evidence photos live in the private `audit-evidence` Storage bucket. Upload
 * happens after the metadata row exists and only when a network token is
 * available; failures leave the local file authoritative and are retried on the
 * next sync.
 */
class AuditSyncManager(
    context: Context,
    private val db: CspMonitorDatabase,
    private val auth: AuthManager
) {
    private val appContext = context.applicationContext
    private val http = BackendHttp()
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val dirtyLock = Any()
    private val dirty = mutableSetOf<String>()
    private var pushJob: Job? = null

    private val _status = MutableStateFlow(AuditSyncStatus())
    val status: StateFlow<AuditSyncStatus> = _status.asStateFlow()

    @Volatile
    private var applyingRemote = false

    @Volatile
    private var backendTableVerified = false

    private val observer = object : InvalidationTracker.Observer(AUDIT_TABLES.toTypedArray()) {
        override fun onInvalidated(tables: Set<String>) {
            if (applyingRemote) return
            synchronized(dirtyLock) { dirty.addAll(tables) }
            pushJob?.cancel()
            pushJob = scope.launch {
                delay(PUSH_DEBOUNCE_MS)
                syncNow()
            }
        }
    }

    fun startObserving() {
        runCatching { db.invalidationTracker.addObserver(observer) }
    }

    suspend fun syncNow(): Boolean = withContext(Dispatchers.IO) {
        if (auth.session.value == null) return@withContext false
        mutex.withLock {
            _status.value = _status.value.copy(syncing = true)
            val token = auth.validAccessToken()
            if (token == null) {
                _status.value = _status.value.copy(
                    syncing = false,
                    lastError = "Sign in or refresh session to sync with database"
                )
                return@withContext false
            }
            val readyErr = checkBackendReady(token)
            if (readyErr == "Database unreachable (check internet connection)") {
                _status.value = _status.value.copy(syncing = false, lastError = readyErr)
                return@withContext false
            }
            synchronized(dirtyLock) { dirty.clear() }
            if (readyErr != null) {
                // Dedicated audit tables are missing or inaccessible -> store/restore audit bundles in existing synced tables.
                val fallbackOk = runCatching { syncViaFallbackStore(token) }.getOrDefault(false)
                _status.value = AuditSyncStatus(
                    syncing = false,
                    lastSyncedAt = if (fallbackOk) System.currentTimeMillis() else _status.value.lastSyncedAt,
                    lastError = if (fallbackOk) null else (_status.value.lastError ?: readyErr)
                )
                return@withContext fallbackOk
            }

            runCatching { replayDeletes(token) }

            val pushOutcome = runCatching { pushAll(token) }
            val pushed = pushOutcome.getOrElse {
                PushOutcome(false, it.message ?: "Audit push failed")
            }
            if (!pushed.ok) {
                val fallbackOk = runCatching { syncViaFallbackStore(token) }.getOrDefault(false)
                _status.value = _status.value.copy(
                    syncing = false,
                    lastSyncedAt = if (fallbackOk) System.currentTimeMillis() else _status.value.lastSyncedAt,
                    lastError = if (fallbackOk) null else (pushed.error ?: "Failed to save audits to database")
                )
                return@withContext fallbackOk
            }

            applyingRemote = true
            try {
                val pullOk = runCatching { pullAll(token) }.getOrDefault(false)
                _status.value = AuditSyncStatus(
                    syncing = false,
                    lastSyncedAt = if (pullOk) System.currentTimeMillis() else _status.value.lastSyncedAt,
                    lastError = if (pullOk) null else (_status.value.lastError ?: "Could not refresh audits from database")
                )
                return@withContext pullOk
            } finally {
                applyingRemote = false
            }
        }
    }

    // --------------------------------------------------------------- push

    private data class PushOutcome(val ok: Boolean, val error: String? = null)

    private fun validUuidOrNull(raw: String?): Any {
        val clean = raw?.trim()?.takeIf { it.isNotBlank() } ?: return JSONObject.NULL
        return runCatching { UUID.fromString(clean).toString() }.getOrNull() ?: JSONObject.NULL
    }

    private fun validDateOrToday(raw: String): String {
        val trimmed = raw.trim()
        return runCatching { LocalDate.parse(trimmed).toString() }
            .getOrElse { LocalDate.now().toString() }
    }

    private fun finiteOrNull(value: Double?): Any =
        if (value != null && value.isFinite()) value else JSONObject.NULL

    private fun auditToJson(audit: AuditEntity): JSONObject = JSONObject()
        .put("audit_code", audit.auditCode)
        .put("csp_id", audit.cspId)
        .put("audit_date", validDateOrToday(audit.auditDate))
        .put("created_at", audit.createdAt)
        .put("updated_at", audit.updatedAt)
        .put("inspector_name", audit.inspectorName)
        .put("inspector_user_id", validUuidOrNull(audit.inspectorUserId))
        .put("status", audit.status)
        .put("completion_percent", audit.completionPercent)
        .put("risk_status", audit.riskStatus)
        .put("submitted_at", nullable(audit.submittedAt))
        .put("review_status", audit.reviewStatus)
        .put("remarks", audit.remarks)
        .put("admin_remarks", audit.adminRemarks)
        .put("reviewed_by", audit.reviewedBy)
        .put("reviewed_at", nullable(audit.reviewedAt))
        .put("revision_number", audit.revisionNumber)
        .put("csp_snapshot", jsonValue(audit.cspSnapshotJson))
        .put("main_ko_snapshot", jsonValue(audit.mainKoSnapshotJson))
        .put("sub_kos_snapshot", jsonValue(audit.subKosSnapshotJson))
        .put("operators_snapshot", jsonValue(audit.operatorsSnapshotJson))
        .put("visit_timestamp", nullable(audit.visitTimestamp))
        .put("latitude", finiteOrNull(audit.latitude))
        .put("longitude", finiteOrNull(audit.longitude))
        .put("location_text", audit.locationText)
        .put("deleted_at", JSONObject.NULL)

    private suspend fun pushAll(token: String): PushOutcome {
        val localAudits = db.auditDao().getAllAudits()
        if (localAudits.isEmpty()) return PushOutcome(true)

        // Check existing remote rows first so deleted or newer remote audits are never overwritten by stale local cache.
        val remoteMetaResponse = http.request(
            "GET",
            "/rest/v1/audits?select=id,audit_code,updated_at,deleted_at",
            token
        )
        val remoteMetaArray = if (remoteMetaResponse.isSuccess) remoteMetaResponse.jsonArray() else null
        val remoteByCode = mutableMapOf<String, Triple<String, Long, Boolean>>()
        val knownCodes = knownRemoteAuditCodes().toMutableSet()

        if (remoteMetaArray != null) {
            for (i in 0 until remoteMetaArray.length()) {
                val obj = remoteMetaArray.optJSONObject(i) ?: continue
                val code = obj.optString("audit_code")
                val id = obj.optString("id")
                val upd = obj.optLong("updated_at", 0L)
                val deleted = obj.has("deleted_at") && !obj.isNull("deleted_at")
                if (code.isNotBlank() && id.isNotBlank()) {
                    remoteByCode[code] = Triple(id, upd, deleted)
                }
            }
        }

        val toPush = mutableListOf<AuditEntity>()
        localAudits.forEach { audit ->
            val remote = remoteByCode[audit.auditCode]
            when {
                remote != null && remote.third -> {
                    // Deleted remotely -> remove locally instead of resurrecting.
                    applyingRemote = true
                    try {
                        db.auditDao().deleteAuditById(audit.id)
                    } finally {
                        applyingRemote = false
                    }
                    knownCodes.remove(audit.auditCode)
                }
                remoteMetaArray != null && remote == null && audit.auditCode in knownCodes -> {
                    // Hard-deleted directly from the DB since last sync -> remove locally.
                    applyingRemote = true
                    try {
                        db.auditDao().deleteAuditById(audit.id)
                    } finally {
                        applyingRemote = false
                    }
                    knownCodes.remove(audit.auditCode)
                }
                remote != null && audit.updatedAt < remote.second -> {
                    // Server copy is newer -> skip push and let pullAll refresh local.
                    knownCodes.add(audit.auditCode)
                }
                else -> toPush += audit
            }
        }
        saveKnownRemoteAuditCodes(knownCodes)

        var lastFailure: String? = null
        val pushedAudits = mutableListOf<AuditEntity>()
        if (toPush.isNotEmpty()) {
            val auditRows = JSONArray().apply {
                toPush.forEach { put(auditToJson(it)) }
            }
            val batchErr = upsertReturningError(token, "audits", "audit_code", auditRows)
            if (batchErr == null) {
                pushedAudits.addAll(toPush)
            } else {
                // Retry individually so one problematic row cannot block other submitted audits.
                toPush.forEach { audit ->
                    val err = upsertReturningError(
                        token,
                        "audits",
                        "audit_code",
                        JSONArray().put(auditToJson(audit))
                    )
                    if (err == null) {
                        pushedAudits.add(audit)
                    } else {
                        lastFailure = err
                    }
                }
            }
        }

        if (pushedAudits.isNotEmpty()) {
            saveKnownRemoteAuditCodes(knownCodes + pushedAudits.map { it.auditCode })
            val remoteAudits = fetchMap(
                token,
                "/rest/v1/audits?select=id,audit_code&deleted_at=is.null",
                "audit_code"
            )
            if (remoteAudits == null) {
                return PushOutcome(false, lastFailure ?: "Saved audit header check failed")
            }
            pushSections(token, pushedAudits, remoteAudits)?.let { lastFailure = it }
            pushOperators(token, pushedAudits, remoteAudits)?.let { lastFailure = it }
            pushRevisions(token, pushedAudits, remoteAudits)?.let { lastFailure = it }
            pushFindings(token, pushedAudits, remoteAudits)?.let { lastFailure = it }
            pushEvidence(token, pushedAudits, remoteAudits)
        } else if (lastFailure != null) {
            return PushOutcome(false, lastFailure)
        }

        return PushOutcome(lastFailure == null, lastFailure)
    }

    private suspend fun pushSections(
        token: String,
        audits: List<AuditEntity>,
        remoteAudits: Map<String, String>
    ): String? {
        val rows = JSONArray()
        audits.forEach { audit ->
            val remoteId = remoteAudits[audit.auditCode] ?: return@forEach
            db.auditDao().getSections(audit.id).forEach { section ->
                rows.put(
                    JSONObject()
                        .put("audit_id", remoteId)
                        .put("section_code", section.sectionCode)
                        .put("section_title", section.sectionTitle)
                        .put("sort_order", section.sortOrder)
                        .put("status", section.status)
                        .put("completion_percent", section.completionPercent)
                        .put("data", jsonValue(section.dataJson))
                        .put("remarks", section.remarks)
                        .put("updated_at", section.updatedAt)
                )
            }
        }
        val batchErr = upsertReturningError(token, "audit_sections", "audit_id,section_code", rows)
        if (batchErr == null || rows.length() <= 1) return batchErr
        var firstErr: String? = null
        for (i in 0 until rows.length()) {
            val err = upsertReturningError(
                token,
                "audit_sections",
                "audit_id,section_code",
                JSONArray().put(rows.getJSONObject(i))
            )
            if (err != null && firstErr == null) firstErr = err
        }
        return firstErr
    }

    private suspend fun pushOperators(
        token: String,
        audits: List<AuditEntity>,
        remoteAudits: Map<String, String>
    ): String? {
        val rows = JSONArray()
        audits.forEach { audit ->
            val remoteId = remoteAudits[audit.auditCode] ?: return@forEach
            db.auditDao().getOperators(audit.id).forEach { operator ->
                rows.put(
                    JSONObject()
                        .put("audit_id", remoteId)
                        .put("source_operator_id", nullable(operator.sourceOperatorId))
                        .put("role", operator.role)
                        .put("slot_index", operator.slotIndex)
                        .put("operator_name", operator.operatorName)
                        .put("contact_number", operator.contactNumber)
                        .put("is_active", operator.isActiveAtAudit)
                        .put("verification", jsonValue(operator.verificationJson))
                        .put("remarks", operator.remarks)
                        .put("created_at", operator.createdAt)
                )
            }
        }
        return upsertReturningError(token, "audit_operators", "audit_id,role,slot_index", rows)
    }

    private suspend fun pushRevisions(
        token: String,
        audits: List<AuditEntity>,
        remoteAudits: Map<String, String>
    ): String? {
        val rows = JSONArray()
        audits.forEach { audit ->
            val remoteId = remoteAudits[audit.auditCode] ?: return@forEach
            db.auditDao().getRevisions(audit.id).forEach { revision ->
                rows.put(
                    JSONObject()
                        .put("audit_id", remoteId)
                        .put("revision_number", revision.revisionNumber)
                        .put("change_type", revision.changeType)
                        .put("snapshot", jsonValue(revision.snapshotJson))
                        .put("actor", revision.actor)
                        .put("reason", revision.reason)
                        .put("created_at", revision.createdAt)
                )
            }
        }
        return upsertReturningError(token, "audit_revisions", "audit_id,revision_number", rows)
    }

    private suspend fun pushFindings(
        token: String,
        audits: List<AuditEntity>,
        remoteAudits: Map<String, String>
    ): String? {
        val rows = JSONArray()
        audits.forEach { audit ->
            val remoteId = remoteAudits[audit.auditCode] ?: return@forEach
            db.auditDao().getAllFindings()
                .filter { it.auditId == audit.id }
                .forEach { finding ->
                    rows.put(
                        JSONObject()
                            .put("audit_id", remoteId)
                            .put("csp_id", finding.cspId)
                            .put("finding_code", finding.findingCode)
                            .put("section_code", finding.sectionCode)
                            .put("source_key", finding.sourceKey)
                            .put("title", finding.title)
                            .put("description", finding.description)
                            .put("severity", finding.severity)
                            .put("status", finding.status)
                            .put("assigned_to", finding.assignedTo)
                            .put("due_date", finding.dueDate)
                            .put("opened_by", finding.openedBy)
                            .put("opened_at", finding.openedAt)
                            .put("updated_at", finding.updatedAt)
                            .put("closed_at", nullable(finding.closedAt))
                            .put("closure_remarks", finding.closureRemarks)
                            .put("deleted_at", JSONObject.NULL)
                    )
                }
        }
        val err = upsertReturningError(token, "audit_findings", "audit_id,finding_code", rows)

        val remoteFindings = fetchMap(
            token,
            "/rest/v1/audit_findings?select=id,finding_code",
            "finding_code"
        ) ?: return err ?: "Could not verify saved findings"
        pushActions(token, remoteFindings)
        return err
    }

    private suspend fun pushActions(token: String, remoteFindings: Map<String, String>) {
        val rows = JSONArray()
        db.auditDao().getAllFindings().forEach { finding ->
            val remoteFinding = remoteFindings[finding.findingCode] ?: return@forEach
            db.auditDao().getAllFindingActions()
                .filter { it.findingId == finding.id }
                .forEach { action ->
                    val remoteId = action.remoteId.ifBlank {
                        UUID.randomUUID().toString().also { generated ->
                            db.auditDao().setActionRemoteId(action.id, generated)
                        }
                    }
                    rows.put(
                        JSONObject()
                            .put("remote_id", remoteId)
                            .put("finding_id", remoteFinding)
                            .put("action", action.action)
                            .put("status", action.status)
                            .put("remarks", action.remarks)
                            .put("actor", action.actor)
                            .put("created_at", action.createdAt)
                    )
                }
        }
        upsert(token, "audit_finding_actions", "remote_id", rows)
    }

    private suspend fun pushEvidence(
        token: String,
        audits: List<AuditEntity>,
        remoteAudits: Map<String, String>
    ) {
        val existingRemote = runCatching {
            requestJson(token, "/rest/v1/audit_evidence?select=remote_id")
                ?.let { rows ->
                    buildSet {
                        for (index in 0 until rows.length()) {
                            rows.optJSONObject(index)?.optString("remote_id")
                                ?.takeIf { it.isNotBlank() }
                                ?.let { add(it) }
                        }
                    }
                }
        }.getOrNull().orEmpty()

        val rows = JSONArray()
        db.auditDao().getAllEvidence().forEach { evidence ->
            val audit = audits.firstOrNull { it.id == evidence.auditId } ?: return@forEach
            val remoteAudit = remoteAudits[audit.auditCode] ?: return@forEach
            val remoteId = evidence.remoteId.ifBlank {
                UUID.randomUUID().toString().also { generated ->
                    db.auditDao().setEvidenceRemoteId(evidence.id, generated)
                }
            }
            val storagePath = storagePath(audit, remoteId)
            if (remoteId !in existingRemote) {
                val uploaded = uploadEvidence(token, audit, evidence, storagePath)
                // Leave the metadata row out until the photo exists, so the next
                // sync retries the upload instead of silently losing evidence.
                if (!uploaded) return@forEach
            }
            rows.put(
                JSONObject()
                    .put("remote_id", remoteId)
                    .put("audit_id", remoteAudit)
                    .put("section_code", evidence.sectionCode)
                    .put("field_key", evidence.fieldKey)
                    .put("evidence_type", evidence.evidenceType)
                    .put("storage_path", storagePath)
                    .put("display_name", evidence.displayName)
                    .put("description", evidence.description)
                    .put("captured_at", evidence.capturedAt)
                    .put("metadata", jsonValue(evidence.metadataJson))
            )
        }
        upsert(token, "audit_evidence", "remote_id", rows)
    }

    private suspend fun uploadEvidence(
        token: String,
        audit: AuditEntity,
        evidence: AuditEvidenceEntity,
        storagePath: String
    ): Boolean {
        val bytes = readBytes(evidence.uri) ?: return false
        if (bytes.isEmpty()) return false
        return http.uploadObject(
            bucket = BUCKET,
            objectPath = storagePath,
            bytes = bytes,
            contentType = "image/jpeg",
            accessToken = token
        )
    }

    // --------------------------------------------------------------- pull

    private suspend fun pullAll(token: String): Boolean {
        val audits = requestJson(token, "/rest/v1/audits?select=*&order=updated_at.asc") ?: return false
        val remoteIds = mutableMapOf<String, Long>()
        val syncedCodes = knownRemoteAuditCodes().toMutableSet()
        for (index in 0 until audits.length()) {
            val row = audits.optJSONObject(index) ?: continue
            val code = row.optString("audit_code")
            val remoteId = row.optString("id")
            if (code.isBlank()) continue
            if (row.has("deleted_at") && !row.isNull("deleted_at")) {
                db.auditDao().getByCode(code)?.let { db.auditDao().deleteAuditById(it.id) }
                syncedCodes.remove(code)
                continue
            }
            val localId = pullAuditRow(row)
            if (localId > 0 && remoteId.isNotBlank()) {
                remoteIds[remoteId] = localId
                syncedCodes.add(code)
            }
        }
        saveKnownRemoteAuditCodes(syncedCodes)

        pullSections(token, remoteIds)
        pullOperators(token, remoteIds)
        pullEvidence(token, remoteIds)
        pullFindings(token, remoteIds)
        pullRevisions(token, remoteIds)
        return true
    }

    private suspend fun pullAuditRow(row: JSONObject): Long {
        val code = row.optString("audit_code")
        val existing = db.auditDao().getByCode(code)
        val remoteUpdated = row.optLong("updated_at")
        if (existing != null && existing.updatedAt > remoteUpdated) {
            return existing.id
        }
        val audit = AuditEntity(
            id = existing?.id ?: 0,
            auditCode = code,
            cspId = row.optString("csp_id"),
            auditDate = row.optString("audit_date"),
            createdAt = row.optLong("created_at"),
            updatedAt = remoteUpdated,
            inspectorName = row.optString("inspector_name"),
            inspectorUserId = row.optStringOrNull("inspector_user_id"),
            status = row.optString("status", existing?.status ?: "DRAFT"),
            completionPercent = row.optInt("completion_percent"),
            riskStatus = row.optString("risk_status", "UNASSESSED"),
            submittedAt = row.optLongOrNull("submitted_at"),
            reviewStatus = row.optString("review_status", "NOT_REVIEWED"),
            remarks = row.optString("remarks"),
            adminRemarks = row.optString("admin_remarks"),
            reviewedBy = row.optString("reviewed_by"),
            reviewedAt = row.optLongOrNull("reviewed_at"),
            revisionNumber = row.optInt("revision_number", 1),
            cspSnapshotJson = row.jsonString("csp_snapshot", "{}"),
            mainKoSnapshotJson = row.jsonString("main_ko_snapshot", "{}"),
            subKosSnapshotJson = row.jsonString("sub_kos_snapshot", "[]"),
            operatorsSnapshotJson = row.jsonString("operators_snapshot", "[]"),
            visitTimestamp = row.optLongOrNull("visit_timestamp"),
            latitude = row.optDoubleOrNull("latitude"),
            longitude = row.optDoubleOrNull("longitude"),
            locationText = row.optString("location_text")
        )
        return if (existing == null) db.auditDao().insertAudit(audit) else {
            db.auditDao().updateAudit(audit)
            existing.id
        }
    }

    private suspend fun pullSections(token: String, remoteAudits: Map<String, Long>) {
        if (remoteAudits.isEmpty()) return
        val rows = requestJson(token, "/rest/v1/audit_sections?select=*") ?: return
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val localAudit = remoteAudits[row.optString("audit_id")] ?: continue
            val code = row.optString("section_code")
            if (code.isBlank()) continue
            val existing = db.auditDao().findSection(localAudit, code)
            val section = AuditSectionEntity(
                id = existing?.id ?: 0,
                auditId = localAudit,
                sectionCode = code,
                sectionTitle = row.optString("section_title"),
                sortOrder = row.optInt("sort_order"),
                status = row.optString("status"),
                completionPercent = row.optInt("completion_percent"),
                dataJson = row.jsonString("data", "{}"),
                remarks = row.optString("remarks"),
                updatedAt = row.optLong("updated_at")
            )
            if (existing == null) db.auditDao().insertSections(listOf(section))
            else db.auditDao().updateSection(section)
        }
    }

    private suspend fun pullOperators(token: String, remoteAudits: Map<String, Long>) {
        if (remoteAudits.isEmpty()) return
        val rows = requestJson(token, "/rest/v1/audit_operators?select=*") ?: return
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val localAudit = remoteAudits[row.optString("audit_id")] ?: continue
            val role = row.optString("role")
            val slot = row.optInt("slot_index")
            val existing = db.auditDao().findOperator(localAudit, role, slot)
            val operator = AuditOperatorEntity(
                id = existing?.id ?: 0,
                auditId = localAudit,
                sourceOperatorId = row.optLongOrNull("source_operator_id"),
                role = role,
                slotIndex = slot,
                operatorName = row.optString("operator_name"),
                contactNumber = row.optString("contact_number"),
                isActiveAtAudit = row.optBoolean("is_active", true),
                verificationJson = row.jsonString("verification", "{}"),
                remarks = row.optString("remarks"),
                createdAt = row.optLong("created_at")
            )
            if (existing == null) db.auditDao().insertOperators(listOf(operator))
            else db.auditDao().updateOperator(operator)
        }
    }

    private suspend fun pullEvidence(token: String, remoteAudits: Map<String, Long>) {
        if (remoteAudits.isEmpty()) return
        val rows = requestJson(token, "/rest/v1/audit_evidence?select=*") ?: return
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val localAudit = remoteAudits[row.optString("audit_id")] ?: continue
            val remoteId = row.optString("remote_id")
            if (remoteId.isBlank()) continue
            if (db.auditDao().findEvidenceByRemoteId(remoteId) != null) continue
            val storagePath = row.optString("storage_path")
            if (storagePath.isBlank()) continue
            val file = downloadEvidence(token, storagePath, remoteId) ?: continue
            db.auditDao().insertEvidence(
                AuditEvidenceEntity(
                    remoteId = remoteId,
                    auditId = localAudit,
                    sectionCode = row.optString("section_code"),
                    fieldKey = row.optString("field_key"),
                    evidenceType = row.optString("evidence_type", "PHOTO"),
                    uri = Uri.fromFile(file).toString(),
                    displayName = row.optString("display_name"),
                    description = row.optString("description"),
                    capturedAt = row.optLong("captured_at"),
                    metadataJson = row.jsonString("metadata", "{}")
                )
            )
        }
    }

    private suspend fun pullFindings(token: String, remoteAudits: Map<String, Long>) {
        if (remoteAudits.isEmpty()) return
        val rows = requestJson(token, "/rest/v1/audit_findings?select=*") ?: return
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            if (row.has("deleted_at") && !row.isNull("deleted_at")) continue
            val localAudit = remoteAudits[row.optString("audit_id")] ?: continue
            val code = row.optString("finding_code")
            val existing = db.auditDao().findFinding(localAudit, code)
            val finding = AuditFindingEntity(
                id = existing?.id ?: 0,
                auditId = localAudit,
                cspId = row.optString("csp_id"),
                findingCode = code,
                sectionCode = row.optString("section_code"),
                sourceKey = row.optString("source_key"),
                title = row.optString("title"),
                description = row.optString("description"),
                severity = row.optString("severity", "MEDIUM"),
                status = row.optString("status", "OPEN"),
                assignedTo = row.optString("assigned_to"),
                dueDate = row.optString("due_date"),
                openedBy = row.optString("opened_by"),
                openedAt = row.optLong("opened_at"),
                updatedAt = row.optLong("updated_at"),
                closedAt = row.optLongOrNull("closed_at"),
                closureRemarks = row.optString("closure_remarks")
            )
            if (existing == null) db.auditDao().insertFinding(finding)
            else db.auditDao().updateFinding(finding)
        }
        pullActions(token)
    }

    private suspend fun pullActions(token: String) {
        val findingRows = requestJson(token, "/rest/v1/audit_findings?select=id,finding_code") ?: return
        val codeById = mutableMapOf<String, String>()
        for (index in 0 until findingRows.length()) {
            val row = findingRows.optJSONObject(index) ?: continue
            val id = row.optString("id")
            val code = row.optString("finding_code")
            if (id.isNotBlank() && code.isNotBlank()) codeById[id] = code
        }
        if (codeById.isEmpty()) return
        val rows = requestJson(token, "/rest/v1/audit_finding_actions?select=*") ?: return
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val remoteId = row.optString("remote_id")
            if (remoteId.isBlank()) continue
            if (db.auditDao().findActionByRemoteId(remoteId) != null) continue
            val findingCode = codeById[row.optString("finding_id")] ?: continue
            val finding = db.auditDao().getAllFindings()
                .firstOrNull { it.findingCode == findingCode } ?: continue
            db.auditDao().insertFindingAction(
                AuditFindingActionEntity(
                    remoteId = remoteId,
                    findingId = finding.id,
                    action = row.optString("action"),
                    status = row.optString("status"),
                    remarks = row.optString("remarks"),
                    actor = row.optString("actor"),
                    createdAt = row.optLong("created_at")
                )
            )
        }
    }

    private suspend fun pullRevisions(token: String, remoteAudits: Map<String, Long>) {
        if (remoteAudits.isEmpty()) return
        val rows = requestJson(token, "/rest/v1/audit_revisions?select=*") ?: return
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val localAudit = remoteAudits[row.optString("audit_id")] ?: continue
            val number = row.optInt("revision_number")
            if (number <= 0 || db.auditDao().findRevision(localAudit, number) != null) continue
            db.auditDao().insertRevision(
                AuditRevisionEntity(
                    auditId = localAudit,
                    revisionNumber = number,
                    changeType = row.optString("change_type"),
                    snapshotJson = row.jsonString("snapshot", "{}"),
                    actor = row.optString("actor"),
                    reason = row.optString("reason"),
                    createdAt = row.optLong("created_at")
                )
            )
        }
    }

    // ------------------------------------------------------------ deletes

    private suspend fun replayDeletes(token: String) {
        val pending = RemoteDeleteQueue.pending().filter { it.table in AUDIT_TABLES }
        if (pending.isEmpty()) return
        val completed = mutableListOf<PendingDelete>()
        pending.forEach { entry ->
            val ok = when (entry.table) {
                "audits" -> http.request(
                    "PATCH",
                    "/rest/v1/audits?audit_code=eq.${http.encode(entry.key)}",
                    token,
                    JSONObject().put("deleted_at", System.currentTimeMillis()).toString(),
                    prefer = "return=minimal"
                ).isSuccess
                "audit_findings" -> http.request(
                    "DELETE",
                    "/rest/v1/audit_findings?finding_code=eq.${http.encode(entry.key)}",
                    token,
                    prefer = "return=minimal"
                ).isSuccess
                "audit_evidence" -> deleteEvidenceRemote(token, entry.key)
                "audit_finding_actions" -> http.request(
                    "DELETE",
                    "/rest/v1/audit_finding_actions?remote_id=eq.${http.encode(entry.key)}",
                    token,
                    prefer = "return=minimal"
                ).isSuccess
                else -> true
            }
            if (ok) completed += entry
        }
        RemoteDeleteQueue.remove(completed)
    }

    private suspend fun deleteEvidenceRemote(token: String, remoteId: String): Boolean {
        val row = requestJson(
            token,
            "/rest/v1/audit_evidence?select=storage_path&remote_id=eq.${http.encode(remoteId)}&limit=1"
        )?.optJSONObject(0)
        val storagePath = row?.optString("storage_path").orEmpty()
        if (storagePath.isNotBlank()) {
            http.deleteObject(BUCKET, storagePath, token)
        }
        return http.request(
            "DELETE",
            "/rest/v1/audit_evidence?remote_id=eq.${http.encode(remoteId)}",
            token,
            prefer = "return=minimal"
        ).isSuccess
    }

    // ------------------------------------------------------------ helpers

    private suspend fun checkBackendReady(token: String): String? {
        if (backendTableVerified) return null
        val response = http.request("GET", "/rest/v1/audits?select=id&limit=1", token)
        if (response.isSuccess) {
            backendTableVerified = true
            return null
        }
        return when {
            response.code == 404 || response.body.contains("PGRST205") ||
                response.body.contains("does not exist", ignoreCase = true) ->
                "Audit tables missing in Supabase (run supabase/2026_11_29_audit_sync.sql)"
            response.code == 401 || response.code == 403 ->
                "Database access denied (${response.code})"
            response.code == 503 ->
                "Database unreachable (check internet connection)"
            else ->
                "Database sync error (${response.code})"
        }
    }

    private fun knownRemoteAuditCodes(): Set<String> =
        prefs.getStringSet(KEY_KNOWN_CODES, emptySet()).orEmpty()

    private fun saveKnownRemoteAuditCodes(codes: Set<String>) {
        prefs.edit().putStringSet(KEY_KNOWN_CODES, codes).apply()
    }

    private suspend fun fetchMap(token: String, path: String, keyField: String): Map<String, String>? {
        val rows = requestJson(token, path) ?: return null
        val map = mutableMapOf<String, String>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val id = row.optString("id")
            val key = row.optString(keyField)
            if (id.isNotBlank() && key.isNotBlank()) map[key] = id
        }
        return map
    }

    private suspend fun requestJson(token: String, path: String): JSONArray? =
        http.request("GET", path, token).takeIf { it.isSuccess }?.jsonArray()

    private suspend fun upsert(
        token: String,
        table: String,
        conflict: String,
        rows: JSONArray
    ): Boolean = upsertReturningError(token, table, conflict, rows) == null

    private suspend fun upsertReturningError(
        token: String,
        table: String,
        conflict: String,
        rows: JSONArray
    ): String? {
        if (rows.length() == 0) return null
        val response = http.request(
            method = "POST",
            path = "/rest/v1/$table?on_conflict=$conflict",
            accessToken = token,
            body = rows.toString(),
            prefer = "resolution=merge-duplicates,return=minimal"
        )
        if (response.isSuccess) return null
        val msg = response.jsonObject()?.optString("message").orEmpty()
            .ifBlank { response.body.take(160) }
        return if (msg.isNotBlank()) "DB error on $table (${response.code}): $msg"
        else "DB error on $table (${response.code})"
    }

    private fun storagePath(audit: AuditEntity, remoteId: String): String =
        "${audit.cspId}/${audit.auditCode}/$remoteId.jpg"

    private suspend fun downloadEvidence(token: String, storagePath: String, remoteId: String): File? {
        val bytes = http.downloadObject(BUCKET, storagePath, token) ?: return null
        val folder = File(appContext.filesDir, "audit_evidence/remote").apply { mkdirs() }
        val file = File(folder, "$remoteId.jpg")
        return runCatching {
            file.writeBytes(bytes)
            file
        }.getOrNull()
    }

    private fun readBytes(rawUri: String): ByteArray? = runCatching {
        val uri = Uri.parse(rawUri)
        val stream = when (uri.scheme) {
            "file" -> uri.path?.let { File(it).takeIf(File::exists)?.inputStream() }
            null -> File(rawUri).takeIf(File::exists)?.inputStream()
            else -> appContext.contentResolver.openInputStream(uri)
        }
        stream?.use { it.readBytes() }
    }.getOrNull()

    private fun jsonValue(raw: String): Any = runCatching {
        val trimmed = raw.trim()
        when {
            trimmed.startsWith("{") -> JSONObject(trimmed)
            trimmed.startsWith("[") -> JSONArray(trimmed)
            else -> JSONObject()
        }
    }.getOrDefault(JSONObject())

    private fun nullable(value: Any?): Any = value ?: JSONObject.NULL

    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() }
    }

    private fun JSONObject.optLongOrNull(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return optLong(key).takeIf { it > 0L }
    }

    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        return optDouble(key)
    }

    private fun JSONObject.jsonString(key: String, fallback: String): String {
        val value = opt(key)
        return when (value) {
            null, JSONObject.NULL -> fallback
            is JSONObject, is JSONArray -> value.toString()
            is String -> value.ifBlank { fallback }
            else -> value.toString()
        }
    }

    @Serializable
    private data class AuditBundlePayload(
        val audit: AuditEntity,
        val sections: List<AuditSectionEntity> = emptyList(),
        val operators: List<AuditOperatorEntity> = emptyList(),
        val revisions: List<AuditRevisionEntity> = emptyList(),
        val findings: List<AuditFindingEntity> = emptyList(),
        val actions: List<AuditFindingActionEntity> = emptyList()
    )

    /**
     * Resilient fallback sync using existing synced backend tables (`target_templates`
     * and `activity_logs`) so submitted audits persist across APK uninstall / Clear Data
     * even before `supabase/2026_11_29_audit_sync.sql` is applied or when native `audits`
     * rejects a role.
     */
    private suspend fun syncViaFallbackStore(token: String): Boolean {
        val pendingAuditDeletes = RemoteDeleteQueue.pending().filter { it.table == "audits" }
        val completedDeletes = mutableListOf<PendingDelete>()
        pendingAuditDeletes.forEach { entry ->
            val ok1 = http.request(
                "DELETE",
                "/rest/v1/target_templates?sync_key=eq.${http.encode("$FALLBACK_TT_PREFIX${entry.key}")}",
                token,
                prefer = "return=minimal"
            ).isSuccess
            val ok2 = http.request(
                "DELETE",
                "/rest/v1/activity_logs?sync_key=eq.${http.encode("$FALLBACK_LOG_PREFIX${entry.key}")}",
                token,
                prefer = "return=minimal"
            ).isSuccess
            if (ok1 || ok2) completedDeletes += entry
        }
        if (completedDeletes.isNotEmpty()) RemoteDeleteQueue.remove(completedDeletes)

        val ttResp = http.request(
            "GET",
            "/rest/v1/target_templates?select=sync_key,values_json,updated_at&period_type=eq.${http.encode(SYSTEM_AUDIT_TAG)}",
            token
        )
        val logResp = http.request(
            "GET",
            "/rest/v1/activity_logs?select=sync_key,details,created_at&category=eq.${http.encode(SYSTEM_AUDIT_TAG)}",
            token
        )
        if (!ttResp.isSuccess && !logResp.isSuccess) {
            _status.value = _status.value.copy(
                lastError = "Database fallback sync unavailable (${ttResp.code}/${logResp.code})"
            )
            return false
        }

        val remoteBundles = mutableMapOf<String, AuditBundlePayload>()
        fun absorbJson(raw: String?) {
            if (raw.isNullOrBlank()) return
            val bundle = runCatching {
                AuditJson.codec.decodeFromString(AuditBundlePayload.serializer(), raw)
            }.getOrNull() ?: return
            val existing = remoteBundles[bundle.audit.auditCode]
            if (existing == null || bundle.audit.updatedAt > existing.audit.updatedAt) {
                remoteBundles[bundle.audit.auditCode] = bundle
            }
        }
        if (ttResp.isSuccess) {
            val arr = ttResp.jsonArray()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    absorbJson(arr.optJSONObject(i)?.optString("values_json"))
                }
            }
        }
        if (logResp.isSuccess) {
            val arr = logResp.jsonArray()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    absorbJson(arr.optJSONObject(i)?.optString("details"))
                }
            }
        }

        val knownCodes = knownRemoteAuditCodes().toMutableSet()
        val localAudits = db.auditDao().getAllAudits()
        var pushAnyError: String? = null
        var anyPushed = false

        for (audit in localAudits) {
            val remote = remoteBundles[audit.auditCode]
            if (remote == null && audit.auditCode in knownCodes) {
                // Removed directly from the database -> remove locally.
                applyingRemote = true
                try {
                    db.auditDao().deleteAuditById(audit.id)
                } finally {
                    applyingRemote = false
                }
                knownCodes.remove(audit.auditCode)
                continue
            }
            if (remote != null && remote.audit.updatedAt > audit.updatedAt) {
                continue
            }
            if (remote != null && remote.audit.updatedAt == audit.updatedAt) {
                knownCodes.add(audit.auditCode)
                continue
            }
            val findings = db.auditDao().getAllFindings().filter { it.auditId == audit.id }
            val findingIds = findings.map { it.id }.toSet()
            val payload = AuditBundlePayload(
                audit = audit,
                sections = db.auditDao().getSections(audit.id),
                operators = db.auditDao().getOperators(audit.id),
                revisions = db.auditDao().getRevisions(audit.id),
                findings = findings,
                actions = db.auditDao().getAllFindingActions().filter { it.findingId in findingIds }
            )
            val json = AuditJson.codec.encodeToString(payload)
            val ttErr = upsertReturningError(
                token,
                "target_templates",
                "sync_key",
                JSONArray().put(
                    JSONObject()
                        .put("sync_key", "$FALLBACK_TT_PREFIX${audit.auditCode}")
                        .put("name", audit.auditCode)
                        .put("period_type", SYSTEM_AUDIT_TAG)
                        .put("values_json", json)
                        .put("remarks", audit.status)
                        .put("created_at", audit.createdAt)
                        .put("updated_at", audit.updatedAt)
                )
            )
            val logErr = if (ttErr != null) {
                upsertReturningError(
                    token,
                    "activity_logs",
                    "sync_key",
                    JSONArray().put(
                        JSONObject()
                            .put("sync_key", "$FALLBACK_LOG_PREFIX${audit.auditCode}")
                            .put("category", SYSTEM_AUDIT_TAG)
                            .put("title", audit.auditCode)
                            .put("details", json)
                            .put("actor", audit.inspectorName.ifBlank { "Supervisor" })
                            .put("created_at", audit.updatedAt)
                    )
                )
            } else {
                // Best-effort mirror to activity_logs too so supervisors and admins stay aligned.
                upsertReturningError(
                    token,
                    "activity_logs",
                    "sync_key",
                    JSONArray().put(
                        JSONObject()
                            .put("sync_key", "$FALLBACK_LOG_PREFIX${audit.auditCode}")
                            .put("category", SYSTEM_AUDIT_TAG)
                            .put("title", audit.auditCode)
                            .put("details", json)
                            .put("actor", audit.inspectorName.ifBlank { "Supervisor" })
                            .put("created_at", audit.updatedAt)
                    )
                )
                null
            }
            if (ttErr == null || logErr == null) {
                anyPushed = true
                knownCodes.add(audit.auditCode)
            } else if (pushAnyError == null) {
                pushAnyError = logErr ?: ttErr
            }
        }

        applyingRemote = true
        try {
            remoteBundles.values.forEach { bundle ->
                val localExisting = db.auditDao().getByCode(bundle.audit.auditCode)
                if (localExisting != null && localExisting.updatedAt >= bundle.audit.updatedAt) {
                    knownCodes.add(bundle.audit.auditCode)
                    return@forEach
                }
                db.withTransaction {
                    val auditRow = bundle.audit.copy(id = localExisting?.id ?: 0L)
                    val targetAuditId = if (localExisting == null) {
                        db.auditDao().insertAudit(auditRow)
                    } else {
                        db.auditDao().updateAudit(auditRow)
                        localExisting.id
                    }
                    bundle.sections.forEach { sec ->
                        val exSec = db.auditDao().findSection(targetAuditId, sec.sectionCode)
                        if (exSec == null) {
                            db.auditDao().insertSections(listOf(sec.copy(id = 0L, auditId = targetAuditId)))
                        } else if (sec.updatedAt >= exSec.updatedAt) {
                            db.auditDao().updateSection(sec.copy(id = exSec.id, auditId = targetAuditId))
                        }
                    }
                    bundle.operators.forEach { op ->
                        val exOp = db.auditDao().findOperator(targetAuditId, op.role, op.slotIndex)
                        if (exOp == null) {
                            db.auditDao().insertOperators(listOf(op.copy(id = 0L, auditId = targetAuditId)))
                        } else {
                            db.auditDao().updateOperator(op.copy(id = exOp.id, auditId = targetAuditId))
                        }
                    }
                    bundle.revisions.forEach { rev ->
                        if (rev.revisionNumber > 0 && db.auditDao().findRevision(targetAuditId, rev.revisionNumber) == null) {
                            db.auditDao().insertRevision(rev.copy(id = 0L, auditId = targetAuditId))
                        }
                    }
                    bundle.findings.forEach { fnd ->
                        val exFnd = db.auditDao().findFinding(targetAuditId, fnd.findingCode)
                        val fndId = if (exFnd == null) {
                            db.auditDao().insertFinding(fnd.copy(id = 0L, auditId = targetAuditId))
                        } else {
                            db.auditDao().updateFinding(fnd.copy(id = exFnd.id, auditId = targetAuditId))
                            exFnd.id
                        }
                        bundle.actions
                            .filter { it.findingId == fnd.id }
                            .forEach { act ->
                                if (act.remoteId.isNotBlank() && db.auditDao().findActionByRemoteId(act.remoteId) == null) {
                                    db.auditDao().insertFindingAction(act.copy(id = 0L, findingId = fndId))
                                }
                            }
                    }
                }
                knownCodes.add(bundle.audit.auditCode)
            }
        } finally {
            applyingRemote = false
        }

        saveKnownRemoteAuditCodes(knownCodes)
        if (pushAnyError != null && !anyPushed && localAudits.isNotEmpty()) {
            _status.value = _status.value.copy(lastError = pushAnyError)
            return false
        }
        return true
    }

    private companion object {
        const val BUCKET = "audit-evidence"
        const val PREFS_NAME = "audit_sync_state"
        const val KEY_KNOWN_CODES = "known_remote_codes"
        const val SYSTEM_AUDIT_TAG = "__SYSTEM_AUDIT__"
        const val FALLBACK_TT_PREFIX = "__AUDIT__|"
        const val FALLBACK_LOG_PREFIX = "__SYS_AUDIT__|"
        const val PUSH_DEBOUNCE_MS = 2_500L
        val AUDIT_TABLES = setOf(
            "audits",
            "audit_sections",
            "audit_operators",
            "audit_evidence",
            "audit_revisions",
            "audit_findings",
            "audit_finding_actions"
        )
    }
}
