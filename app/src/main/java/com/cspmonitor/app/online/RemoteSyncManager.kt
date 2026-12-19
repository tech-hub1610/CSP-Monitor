package com.cspmonitor.app.online

import android.content.Context
import android.content.SharedPreferences
import androidx.room.InvalidationTracker
import com.cspmonitor.app.data.db.*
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
import org.json.JSONArray
import org.json.JSONObject

/**
 * Mirrors the local working copy with the hosted workspace. Local writes remain
 * the fast path; changes are pushed shortly after a Room invalidation and the
 * remote copy is pulled on sign-in / foreground refresh.
 */
class RemoteSyncManager(
    context: Context,
    private val db: CspMonitorDatabase,
    private val auth: AuthManager
) {
    private val http = BackendHttp()
    @Volatile
    private var bcColumnReady: Boolean? = null

    @Volatile
    private var profileBcColumnReady: Boolean? = null

    @Volatile
    private var appSettingsBcColumnReady: Boolean? = null

    private val appContext = context.applicationContext

    private val _initialBootstrapUser = MutableStateFlow<String?>(null)
    val initialBootstrapUser: StateFlow<String?> = _initialBootstrapUser.asStateFlow()

    fun resetBootstrapState() {
        _initialBootstrapUser.value = null
    }

    /**
     * The BC name column is additive. Probe until confirmed present so CSP sync
     * keeps working while self-healing as soon as the migration is applied.
     */
    private suspend fun supportsBcName(token: String): Boolean {
        if (bcColumnReady == true) return true
        val resp = http.request(
            "GET",
            "/rest/v1/csp_points?select=bc_name&limit=1",
            token
        )
        if (resp.isSuccess) bcColumnReady = true
        return resp.isSuccess
    }

    private suspend fun supportsProfileBcName(token: String): Boolean {
        if (profileBcColumnReady == true) return true
        val resp = http.request(
            "GET",
            "/rest/v1/profiles?select=bc_name&limit=1",
            token
        )
        if (resp.isSuccess) profileBcColumnReady = true
        return resp.isSuccess
    }

    private suspend fun supportsAppSettingsBcName(token: String): Boolean {
        if (appSettingsBcColumnReady == true) return true
        val resp = http.request(
            "GET",
            "/rest/v1/app_settings?select=audit_bc_name&limit=1",
            token
        )
        if (resp.isSuccess) appSettingsBcColumnReady = true
        return resp.isSuccess
    }

    /**
     * Persists the signed-in admin's BC name to Supabase once (per admin profile)
     * and mirrors it to app_settings and existing CSP rows.
     */
    suspend fun saveAdminBcName(bcName: String): Boolean = withContext(Dispatchers.IO) {
        val clean = bcName.trim()
        if (clean.isBlank()) return@withContext false
        val userId = auth.session.value?.userId ?: return@withContext false
        var savedRemotely = false
        mutex.withLock {
            val token = auth.validAccessToken() ?: return@withLock
            var patchOrRecordOk = false
            if (supportsProfileBcName(token)) {
                val existing = http.request(
                    method = "GET",
                    path = "/rest/v1/profiles?select=bc_name&user_id=eq.${http.encode(userId)}",
                    accessToken = token
                ).jsonArray()?.optJSONObject(0)?.optString("bc_name").orEmpty().trim()
                if (existing.isBlank()) {
                    val patchOk = http.request(
                        method = "PATCH",
                        path = "/rest/v1/profiles?user_id=eq.${http.encode(userId)}",
                        accessToken = token,
                        body = JSONObject().put("bc_name", clean).toString(),
                        prefer = "return=minimal"
                    ).isSuccess
                    if (patchOk) {
                        savedRemotely = true
                        patchOrRecordOk = true
                        prefs.edit().putString(KEY_REMOTE_BC_USER, userId).apply()
                    }
                } else {
                    savedRemotely = true
                    patchOrRecordOk = true
                    prefs.edit().putString(KEY_REMOTE_BC_USER, userId).apply()
                    if (existing != clean) {
                        applyingRemote = true
                        try {
                            val local = db.settingsAndCommsDao().getAppSettings() ?: AppSettingsEntity()
                            db.settingsAndCommsDao().upsertAppSettings(local.copy(auditBcName = existing))
                        } finally {
                            applyingRemote = false
                        }
                    }
                }
            }
            val ttOk = upsert(
                token,
                "target_templates",
                "sync_key",
                JSONArray().put(
                    JSONObject()
                        .put("sync_key", "$BC_PREFIX$userId")
                        .put("name", "$BC_PREFIX$userId")
                        .put("period_type", SYSTEM_BC_TAG)
                        .put("values_json", JSONObject().put("user_id", userId).put("bc_name", clean).toString())
                        .put("remarks", clean)
                        .put("created_at", System.currentTimeMillis())
                        .put("updated_at", System.currentTimeMillis())
                )
            )
            val logOk = upsert(
                token,
                "activity_logs",
                "sync_key",
                JSONArray().put(
                    JSONObject()
                        .put("sync_key", "$BC_LOG_PREFIX$userId")
                        .put("category", SYSTEM_BC_TAG)
                        .put("title", userId)
                        .put("details", clean)
                        .put("actor", auth.session.value?.username ?: "admin")
                        .put("created_at", System.currentTimeMillis())
                )
            )
            if (ttOk || logOk) {
                savedRemotely = true
                prefs.edit().putString(KEY_REMOTE_BC_USER, userId).apply()
            }
            if (pushSettings(token) && patchOrRecordOk) {
                savedRemotely = true
            }
            pushCsps(token)
        }
        savedRemotely
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val dirtyLock = Any()
    private val dirty = mutableSetOf<String>()
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile
    private var applyingRemote = false

    @Volatile
    private var pushJob: Job? = null

    private val observer = object : InvalidationTracker.Observer(TRACKED_TABLES.toTypedArray()) {
        override fun onInvalidated(tables: Set<String>) {
            requestPush(tables)
        }
    }

    fun startObserving() {
        runCatching { db.invalidationTracker.addObserver(observer) }
    }

    fun requestPush(tables: Collection<String>) {
        if (applyingRemote || auth.session.value == null) return
        synchronized(dirtyLock) { dirty.addAll(tables) }
        pushJob?.cancel()
        pushJob = scope.launch {
            delay(PUSH_DEBOUNCE_MS)
            flushPush()
        }
    }

    suspend fun bootstrap() = withContext(Dispatchers.IO) {
        val userId = auth.session.value?.userId ?: return@withContext
        try {
            mutex.withLock {
                val token = auth.validAccessToken() ?: return@withLock
                val previousUser = prefs.getString(KEY_LAST_USER, null)
                if (previousUser != userId) {
                    if (!remoteHasData(token) && localHasData()) {
                        applyingRemote = true
                        try {
                            pullAdminBcName(token)
                        } finally {
                            applyingRemote = false
                        }
                        pushAllInternal(token)
                    } else {
                        applyingRemote = true
                        try {
                            clearLocalUserData()
                            pullAllInternal(token)
                        } finally {
                            applyingRemote = false
                        }
                    }
                    prefs.edit().putString(KEY_LAST_USER, userId).apply()
                } else {
                    applyingRemote = true
                    try {
                        pullAdminBcName(token)
                    } finally {
                        applyingRemote = false
                    }
                    pushAllInternal(token)
                    applyingRemote = true
                    try {
                        pullAllInternal(token)
                    } finally {
                        applyingRemote = false
                    }
                }
            }
        } finally {
            _initialBootstrapUser.value = userId
        }
    }

    suspend fun syncNow() = withContext(Dispatchers.IO) {
        if (auth.session.value == null) return@withContext
        mutex.withLock {
            val token = auth.validAccessToken() ?: return@withLock
            val pushed = pushAllInternal(token)
            if (!pushed) return@withLock
            applyingRemote = true
            try {
                pullAllInternal(token)
            } finally {
                applyingRemote = false
            }
        }
    }

    private suspend fun flushPush() {
        if (auth.session.value == null) return
        val token = auth.validAccessToken() ?: return
        val tables = synchronized(dirtyLock) {
            if (dirty.isEmpty()) return
            dirty.toSet().also { dirty.clear() }
        }
        mutex.withLock {
            pushTables(tables, token)
            pushDeletes(token)
        }
    }

    private suspend fun refreshToken(): String? = auth.validAccessToken()

    // ------------------------------------------------------------------ push

    private suspend fun pushAllInternal(token: String): Boolean {
        var ok = true
        ok = pushParameters(token) && ok
        ok = pushCycles(token) && ok
        ok = pushBranches(token) && ok
        ok = pushCsps(token) && ok
        ok = pushReports(token) && ok
        ok = pushTargets(token) && ok
        ok = pushFollowUps(token) && ok
        ok = pushQuickRemarks(token) && ok
        ok = pushTemplates(token) && ok
        ok = pushSettings(token) && ok
        ok = pushHistories(token) && ok
        pushDeletes(token)
        return ok
    }

    private suspend fun pushTables(tables: Set<String>, token: String) {
        tables.forEach { table ->
            when (table) {
                "report_parameters" -> pushParameters(token)
                "report_cycles" -> pushCycles(token)
                "branches" -> pushBranches(token)
                "csp_points", "csp_operators" -> pushCsps(token)
                "daily_reports", "daily_report_values" -> pushReports(token)
                "csp_targets", "target_values", "target_history", "target_templates" -> pushTargets(token)
                "follow_ups" -> pushFollowUps(token)
                "follow_up_quick_remarks" -> pushQuickRemarks(token)
                "whatsapp_templates" -> pushTemplates(token)
                "notification_settings", "app_settings" -> pushSettings(token)
                "report_edit_history", "operator_assignments", "activity_logs" -> pushHistories(token)
            }
        }
        pushDeletes(token)
    }

    private suspend fun pushParameters(token: String): Boolean {
        val rows = JSONArray()
        db.reportParameterDao().getAll().forEach { row ->
            rows.put(
                JSONObject()
                    .put("code", row.code)
                    .put("display_name", row.displayName)
                    .put("short_name", row.shortName)
                    .put("sort_order", row.sortOrder)
                    .put("is_enabled", row.isEnabled)
                    .put("is_system_default", row.isSystemDefault)
                    .put("default_target", row.defaultTarget)
            )
        }
        return upsert(token, "report_parameters", "code", rows)
    }

    private suspend fun pushCycles(token: String): Boolean {
        val rows = JSONArray()
        db.reportCycleDao().getAll().forEach { row ->
            rows.put(
                JSONObject()
                    .put("id", row.id)
                    .put("label", row.label)
                    .put("scheduled_time", row.scheduledTime)
                    .put("is_final", row.isFinal)
                    .put("is_mandatory", row.isMandatory)
                    .put("is_enabled", row.isEnabled)
                    .put("sort_order", row.sortOrder)
                    .put("is_custom", row.isCustom)
            )
        }
        return upsert(token, "report_cycles", "id", rows)
    }

    private suspend fun pushBranches(token: String): Boolean {
        val rows = JSONArray()
        db.branchDao().getAll().forEach { row ->
            rows.put(
                JSONObject()
                    .put("branch_code", row.branchCode)
                    .put("branch_name", row.branchName)
                    .put("region", row.region)
                    .put("created_at", row.createdAt)
            )
        }
        return upsert(token, "branches", "branch_code", rows)
    }

    private suspend fun pushCsps(token: String): Boolean {
        val csps = db.cspDao().getAll()
        val includeBc = supportsBcName(token)
        val cspRows = JSONArray()
        val operatorRows = JSONArray()
        csps.forEach { row ->
            val payload = JSONObject()
                .put("csp_id", row.cspId)
                .put("csp_name", row.cspName)
                .put("main_ko_contact", row.mainKoContact)
                .put("branch_id", row.branchId)
                .put("branch_name", row.branchName)
                .put("branch_code", row.branchCode)
                .put("sub_ko_assigned", row.subKoAssigned)
                .put("is_active", row.isActive)
                .put("remarks", row.remarks)
                .put("is_demo", row.isDemo)
                .put("created_at", row.createdAt)
                .put("updated_at", row.updatedAt)
                .put("deleted_at", JSONObject.NULL)
                .put("created_by", auth.session.value?.userId ?: JSONObject.NULL)
            if (includeBc) payload.put("bc_name", row.bcName)
            cspRows.put(payload)
        }
        db.cspDao().getAllOperators().forEach { row ->
            operatorRows.put(
                JSONObject()
                    .put("csp_id", row.cspId)
                    .put("slot_index", row.slotIndex)
                    .put("role", row.role)
                    .put("operator_name", row.operatorName)
                    .put("contact_number", row.contactNumber)
                    .put("is_active", row.isActive)
                    .put("assigned_at", row.assignedAt)
                    .put("updated_at", System.currentTimeMillis())
            )
        }
        val a = upsert(token, "csp_points", "csp_id", cspRows)
        val b = upsert(token, "csp_operators", "csp_id,slot_index", operatorRows)
        return a && b
    }

    private suspend fun pushReports(token: String): Boolean {
        val valuesByReport = db.dailyReportDao().getAllValuesRaw().groupBy { it.reportId }
        val rows = JSONArray()
        db.dailyReportDao().getAllRaw().forEach { row ->
            val values = JSONArray()
            valuesByReport[row.id].orEmpty().forEach { value ->
                values.put(
                    JSONObject()
                        .put("parameterCode", value.parameterCode)
                        .put("value", value.value)
                )
            }
            rows.put(
                JSONObject()
                    .put("sync_key", reportKey(row.cspId, row.reportDate, row.cycleId))
                    .put("csp_id", row.cspId)
                    .put("report_date", row.reportDate)
                    .put("cycle_id", row.cycleId)
                    .put("cycle_label", row.cycleLabel)
                    .put("reporting_mode", row.reportingMode)
                    .put("status", row.status)
                    .put("is_zero_report", row.isZeroReport)
                    .put("is_partial", row.isPartial)
                    .put("is_late", row.isLate)
                    .put("attributed_operator_name", row.attributedOperatorName)
                    .put("attributed_role", row.attributedRole)
                    .put("entered_by", row.enteredBy)
                    .put("remarks", row.remarks)
                    .put("submitted_at", row.submittedAt ?: JSONObject.NULL)
                    .put("created_at", row.createdAt)
                    .put("updated_at", row.updatedAt)
                    .put("deleted_at", JSONObject.NULL)
                    .put("created_by", auth.session.value?.userId ?: JSONObject.NULL)
                    .put("param_values", values)
            )
        }
        return upsert(token, "daily_reports", "sync_key", rows)
    }

    private suspend fun pushTargets(token: String): Boolean {
        val valuesByTarget = db.targetDao().getAllValuesRaw().groupBy { it.targetId }
        val rows = JSONArray()
        db.targetDao().getAllRaw().forEach { row ->
            val values = JSONArray()
            valuesByTarget[row.id].orEmpty().forEach { value ->
                values.put(
                    JSONObject()
                        .put("parameterCode", value.parameterCode)
                        .put("value", value.targetValue)
                )
            }
            rows.put(
                JSONObject()
                    .put("sync_key", targetKey(row.cspId, row.targetDate, row.periodType))
                    .put("csp_id", row.cspId)
                    .put("target_date", row.targetDate)
                    .put("period_type", row.periodType)
                    .put("assignment_type", row.assignmentType)
                    .put("remarks", row.remarks)
                    .put("assigned_by", row.assignedBy)
                    .put("created_at", row.createdAt)
                    .put("updated_at", row.updatedAt)
                    .put("deleted_at", JSONObject.NULL)
                    .put("created_by", auth.session.value?.userId ?: JSONObject.NULL)
                    .put("param_values", values)
            )
        }
        val templates = JSONArray()
        db.targetDao().getAllTemplates().forEach { row ->
            templates.put(
                JSONObject()
                    .put("sync_key", "${row.name}|${row.createdAt}")
                    .put("name", row.name)
                    .put("period_type", row.periodType)
                    .put("values_json", row.valuesJson)
                    .put("remarks", row.remarks)
                    .put("created_at", row.createdAt)
                    .put("updated_at", System.currentTimeMillis())
            )
        }
        val a = upsert(token, "csp_targets", "sync_key", rows)
        val b = upsert(token, "target_templates", "sync_key", templates)
        return a && b
    }

    private suspend fun pushFollowUps(token: String): Boolean {
        val rows = JSONArray()
        db.followUpDao().getAll().forEach { row ->
            rows.put(
                JSONObject()
                    .put("sync_key", followUpKey(row.cspId, row.createdAt))
                    .put("csp_id", row.cspId)
                    .put("contact_person_name", row.contactPersonName)
                    .put("contact_role", row.contactRole)
                    .put("contact_number", row.contactNumber)
                    .put("contact_method", row.contactMethod)
                    .put("follow_up_date", row.followUpDate)
                    .put("follow_up_time", row.followUpTime)
                    .put("quick_remark", row.quickRemark)
                    .put("detailed_remark", row.detailedRemark)
                    .put("status", row.status)
                    .put("next_follow_up_date_time", row.nextFollowUpDateTime ?: JSONObject.NULL)
                    .put("recorded_by", row.recordedBy)
                    .put("created_at", row.createdAt)
                    .put("updated_at", row.updatedAt)
                    .put("deleted_at", JSONObject.NULL)
                    .put("created_by", auth.session.value?.userId ?: JSONObject.NULL)
            )
        }
        return upsert(token, "follow_ups", "sync_key", rows)
    }

    private suspend fun pushQuickRemarks(token: String): Boolean {
        val rows = JSONArray()
        db.followUpDao().getAllQuickRemarks().forEach { row ->
            rows.put(
                JSONObject()
                    .put("label", row.label)
                    .put("is_enabled", row.isEnabled)
                    .put("sort_order", row.sortOrder)
                    .put("updated_at", System.currentTimeMillis())
            )
        }
        return upsert(token, "follow_up_quick_remarks", "label", rows)
    }

    private suspend fun pushTemplates(token: String): Boolean {
        val rows = JSONArray()
        db.settingsAndCommsDao().getAllWhatsAppTemplates().forEach { row ->
            rows.put(
                JSONObject()
                    .put("name", row.name)
                    .put("category", row.category)
                    .put("body", row.body)
                    .put("is_enabled", row.isEnabled)
                    .put("is_default", row.isDefault)
                    .put("updated_at", System.currentTimeMillis())
            )
        }
        return upsert(token, "whatsapp_templates", "name", rows)
    }

    private suspend fun pushSettings(token: String): Boolean {
        val settings = db.settingsAndCommsDao().getAppSettings() ?: AppSettingsEntity()
        val includeAppBcName = supportsAppSettingsBcName(token)
        val appRow = JSONObject()
            .put("id", 1)
            .put("reporting_mode", settings.reportingMode)
            .put("hourly_reporting_active", settings.hourlyReportingActive)
            .put("final_deadline_time", settings.finalDeadlineTime)
            .put("date_format", settings.dateFormat)
            .put("daily_text_report_template", settings.dailyTextReportTemplate)
            .put("demo_data_loaded", settings.demoDataLoaded)
            .put("updated_at", System.currentTimeMillis())
        if (includeAppBcName) {
            appRow.put("audit_bc_name", settings.auditBcName)
        }
        val appRows = JSONArray().put(appRow)
        if (settings.auditBcName.isNotBlank() &&
            auth.session.value?.role == com.cspmonitor.app.security.AuthRole.ADMIN &&
            supportsProfileBcName(token)
        ) {
            val userId = auth.session.value?.userId
            if (!userId.isNullOrBlank()) {
                val existingProfileBc = http.request(
                    method = "GET",
                    path = "/rest/v1/profiles?select=bc_name&user_id=eq.${http.encode(userId)}",
                    accessToken = token
                ).jsonArray()?.optJSONObject(0)?.optString("bc_name").orEmpty().trim()
                if (existingProfileBc.isBlank()) {
                    http.request(
                        method = "PATCH",
                        path = "/rest/v1/profiles?user_id=eq.${http.encode(userId)}",
                        accessToken = token,
                        body = JSONObject().put("bc_name", settings.auditBcName.trim()).toString(),
                        prefer = "return=minimal"
                    )
                }
            }
        }
        val notification = db.settingsAndCommsDao().getNotificationSettings() ?: NotificationSettingsEntity()
        val notifRows = JSONArray().put(
            JSONObject()
                .put("id", 1)
                .put("notifications_enabled", notification.notificationsEnabled)
                .put("pending_report_reminder", notification.pendingReportReminder)
                .put("deadline_reminder", notification.deadlineReminder)
                .put("final_reminder", notification.finalReminder)
                .put("hourly_reminder", notification.hourlyReminder)
                .put("follow_up_reminder", notification.followUpReminder)
                .put("overdue_follow_up_reminder", notification.overdueFollowUpReminder)
                .put("target_reminder", notification.targetReminder)
                .put("backup_reminder", notification.backupReminder)
                .put("reminder_time", notification.reminderTime)
                .put("final_deadline_time", notification.finalDeadlineTime)
                .put("sound_enabled", notification.soundEnabled)
                .put("sound_key", notification.soundKey)
                .put("updated_at", System.currentTimeMillis())
        )
        val a = upsert(token, "app_settings", "id", appRows)
        val b = upsert(token, "notification_settings", "id", notifRows)
        return a && b
    }

    private suspend fun pushHistories(token: String): Boolean {
        val edits = JSONArray()
        db.dailyReportDao().getAllEditHistory().forEach { row ->
            edits.put(
                JSONObject()
                    .put("sync_key", "${row.cspId}|${row.reportDate}|${row.cycleLabel}|${row.parameterCode}|${row.editedAt}")
                    .put("report_id", row.reportId)
                    .put("csp_id", row.cspId)
                    .put("report_date", row.reportDate)
                    .put("cycle_label", row.cycleLabel)
                    .put("parameter_code", row.parameterCode)
                    .put("original_value", row.originalValue)
                    .put("updated_value", row.updatedValue)
                    .put("correction_reason", row.correctionReason)
                    .put("edited_by", row.editedBy)
                    .put("edited_at", row.editedAt)
            )
        }
        val assignments = JSONArray()
        db.cspDao().getAllAssignmentHistory().forEach { row ->
            assignments.put(
                JSONObject()
                    .put("sync_key", "${row.cspId}|${row.slotIndex}|${row.recordedAt}|${row.action}")
                    .put("csp_id", row.cspId)
                    .put("operator_name", row.operatorName)
                    .put("contact_number", row.contactNumber)
                    .put("role", row.role)
                    .put("slot_index", row.slotIndex)
                    .put("action", row.action)
                    .put("effective_from", row.effectiveFrom)
                    .put("effective_to", row.effectiveTo ?: JSONObject.NULL)
                    .put("remarks", row.remarks)
                    .put("recorded_at", row.recordedAt)
            )
        }
        val logs = JSONArray()
        db.settingsAndCommsDao().getAllLogs().forEach { row ->
            logs.put(
                JSONObject()
                    .put("sync_key", "${row.createdAt}|${row.category}|${row.title}")
                    .put("category", row.category)
                    .put("title", row.title)
                    .put("details", row.details)
                    .put("actor", row.actor)
                    .put("created_at", row.createdAt)
            )
        }
        val a = upsert(token, "report_edit_history", "sync_key", edits)
        val b = upsert(token, "operator_assignments", "sync_key", assignments)
        val c = upsert(token, "activity_logs", "sync_key", logs)
        return a && b && c
    }

    private suspend fun pushDeletes(token: String) {
        val pending = RemoteDeleteQueue.pending()
        if (pending.isEmpty()) return
        val completed = mutableListOf<PendingDelete>()
        pending.forEach { entry ->
            val now = System.currentTimeMillis()
            val success = when (entry.table) {
                "csp_points" -> {
                    patchDeleted(token, "csp_points", "csp_id", entry.key, now) &&
                        patchDeleted(token, "daily_reports", "csp_id", entry.key, now) &&
                        patchDeleted(token, "csp_targets", "csp_id", entry.key, now) &&
                        patchDeleted(token, "follow_ups", "csp_id", entry.key, now) &&
                        delete(token, "csp_operators", "csp_id", entry.key)
                }
                "daily_reports" -> patchDeleted(token, "daily_reports", "sync_key", entry.key, now)
                "csp_targets" -> patchDeleted(token, "csp_targets", "sync_key", entry.key, now)
                "follow_ups" -> patchDeleted(token, "follow_ups", "sync_key", entry.key, now)
                "report_parameters" -> delete(token, "report_parameters", "code", entry.key)
                "report_cycles" -> delete(token, "report_cycles", "id", entry.key)
                "follow_up_quick_remarks" -> delete(token, "follow_up_quick_remarks", "label", entry.key)
                "whatsapp_templates" -> delete(token, "whatsapp_templates", "name", entry.key)
                "target_templates" -> delete(token, "target_templates", "sync_key", entry.key)
                else -> true
            }
            if (success) completed += entry
        }
        RemoteDeleteQueue.remove(completed)
    }

    private suspend fun upsert(
        token: String,
        table: String,
        conflict: String,
        rows: JSONArray
    ): Boolean {
        if (rows.length() == 0) return true
        val response = http.request(
            method = "POST",
            path = "/rest/v1/$table?on_conflict=$conflict",
            accessToken = token,
            body = rows.toString(),
            prefer = "resolution=merge-duplicates,return=minimal"
        )
        return response.isSuccess
    }

    private suspend fun patchDeleted(
        token: String,
        table: String,
        keyColumn: String,
        key: String,
        now: Long
    ): Boolean {
        val response = http.request(
            method = "PATCH",
            path = "/rest/v1/$table?$keyColumn=eq.${http.encode(key)}",
            accessToken = token,
            body = JSONObject().put("deleted_at", now).toString(),
            prefer = "return=minimal"
        )
        return response.isSuccess
    }

    private suspend fun delete(
        token: String,
        table: String,
        keyColumn: String,
        key: String
    ): Boolean {
        val response = http.request(
            method = "DELETE",
            path = "/rest/v1/$table?$keyColumn=eq.${http.encode(key)}",
            accessToken = token,
            prefer = "return=minimal"
        )
        return response.isSuccess
    }

    // ------------------------------------------------------------------ pull

    private suspend fun pullAllInternal(token: String) {
        pullConfig(token)
        pullCsps(token)
        pullReports(token)
        pullTargets(token)
        pullFollowUps(token)
        pullHistories(token)
    }

    private suspend fun pullConfig(token: String) {
        val params = http.request(
            "GET",
            "/rest/v1/report_parameters?select=*&order=sort_order.asc",
            token
        ).jsonArray()
        if (params != null) {
            val items = buildList {
                for (i in 0 until params.length()) {
                    val row = params.optJSONObject(i) ?: continue
                    add(
                        ReportParameterEntity(
                            code = row.optString("code"),
                            displayName = row.optString("display_name"),
                            shortName = row.optString("short_name"),
                            sortOrder = row.optInt("sort_order"),
                            isEnabled = row.optBoolean("is_enabled", true),
                            isSystemDefault = row.optBoolean("is_system_default"),
                            defaultTarget = row.optInt("default_target")
                        )
                    )
                }
            }
            if (items.isNotEmpty()) {
                db.reportParameterDao().clearAll()
                db.reportParameterDao().upsertAll(items)
            }
        }

        val cycles = http.request(
            "GET",
            "/rest/v1/report_cycles?select=*&order=sort_order.asc",
            token
        ).jsonArray()
        if (cycles != null) {
            val items = buildList {
                for (i in 0 until cycles.length()) {
                    val row = cycles.optJSONObject(i) ?: continue
                    add(
                        ReportCycleEntity(
                            id = row.optString("id"),
                            label = row.optString("label"),
                            scheduledTime = row.optString("scheduled_time"),
                            isFinal = row.optBoolean("is_final"),
                            isMandatory = row.optBoolean("is_mandatory", true),
                            isEnabled = row.optBoolean("is_enabled", true),
                            sortOrder = row.optInt("sort_order"),
                            isCustom = row.optBoolean("is_custom")
                        )
                    )
                }
            }
            if (items.isNotEmpty()) {
                db.reportCycleDao().clearAll()
                db.reportCycleDao().upsertAll(items)
            }
        }

        val remarks = http.request(
            "GET",
            "/rest/v1/follow_up_quick_remarks?select=*&order=sort_order.asc",
            token
        ).jsonArray()
        if (remarks != null) {
            val items = buildList {
                for (i in 0 until remarks.length()) {
                    val row = remarks.optJSONObject(i) ?: continue
                    add(
                        FollowUpQuickRemarkEntity(
                            label = row.optString("label"),
                            isEnabled = row.optBoolean("is_enabled", true),
                            sortOrder = row.optInt("sort_order")
                        )
                    )
                }
            }
            if (items.isNotEmpty()) {
                db.followUpDao().clearQuickRemarks()
                db.followUpDao().insertAllQuickRemarks(items)
            }
        }

        val templates = http.request(
            "GET",
            "/rest/v1/whatsapp_templates?select=*&order=name.asc",
            token
        ).jsonArray()
        if (templates != null) {
            val items = buildList {
                for (i in 0 until templates.length()) {
                    val row = templates.optJSONObject(i) ?: continue
                    add(
                        WhatsAppTemplateEntity(
                            name = row.optString("name"),
                            category = row.optString("category"),
                            body = row.optString("body"),
                            isEnabled = row.optBoolean("is_enabled", true),
                            isDefault = row.optBoolean("is_default")
                        )
                    )
                }
            }
            if (items.isNotEmpty()) {
                db.settingsAndCommsDao().clearWhatsAppTemplates()
                db.settingsAndCommsDao().insertAllWhatsAppTemplates(items)
            }
        }

        val targetTemplates = http.request(
            "GET",
            "/rest/v1/target_templates?select=*&order=created_at.asc",
            token
        ).jsonArray()
        if (targetTemplates != null) {
            val items = buildList {
                for (i in 0 until targetTemplates.length()) {
                    val row = targetTemplates.optJSONObject(i) ?: continue
                    val period = row.optString("period_type")
                    if (period.startsWith("__SYSTEM_")) continue
                    add(
                        TargetTemplateEntity(
                            name = row.optString("name"),
                            periodType = period,
                            valuesJson = row.optString("values_json"),
                            remarks = row.optString("remarks"),
                            createdAt = row.optLong("created_at")
                        )
                    )
                }
            }
            db.targetDao().clearTemplates()
            if (items.isNotEmpty()) db.targetDao().insertAllTemplates(items)
        }

        val app = http.request(
            "GET",
            "/rest/v1/app_settings?select=*&id=eq.1",
            token
        ).jsonArray()?.optJSONObject(0)
        if (app != null) {
            val local = db.settingsAndCommsDao().getAppSettings() ?: AppSettingsEntity()
            val remoteAppBcName = app.optString("audit_bc_name", "").trim()
            val resolvedBcName = local.auditBcName.ifBlank { remoteAppBcName }
            db.settingsAndCommsDao().upsertAppSettings(
                local.copy(
                    reportingMode = app.optString("reporting_mode", local.reportingMode),
                    hourlyReportingActive = app.optBoolean("hourly_reporting_active", local.hourlyReportingActive),
                    finalDeadlineTime = app.optString("final_deadline_time", local.finalDeadlineTime),
                    dateFormat = app.optString("date_format", local.dateFormat),
                    dailyTextReportTemplate = app.optString(
                        "daily_text_report_template",
                        local.dailyTextReportTemplate
                    ),
                    demoDataLoaded = app.optBoolean("demo_data_loaded", local.demoDataLoaded),
                    auditBcName = resolvedBcName
                )
            )
        }
        pullAdminBcName(token)

        val notif = http.request(
            "GET",
            "/rest/v1/notification_settings?select=*&id=eq.1",
            token
        ).jsonArray()?.optJSONObject(0)
        if (notif != null) {
            val local = db.settingsAndCommsDao().getNotificationSettings() ?: NotificationSettingsEntity()
            db.settingsAndCommsDao().upsertNotificationSettings(
                local.copy(
                    notificationsEnabled = notif.optBoolean("notifications_enabled", local.notificationsEnabled),
                    pendingReportReminder = notif.optBoolean("pending_report_reminder", local.pendingReportReminder),
                    deadlineReminder = notif.optBoolean("deadline_reminder", local.deadlineReminder),
                    finalReminder = notif.optBoolean("final_reminder", local.finalReminder),
                    hourlyReminder = notif.optBoolean("hourly_reminder", local.hourlyReminder),
                    followUpReminder = notif.optBoolean("follow_up_reminder", local.followUpReminder),
                    overdueFollowUpReminder = notif.optBoolean("overdue_follow_up_reminder", local.overdueFollowUpReminder),
                    targetReminder = notif.optBoolean("target_reminder", local.targetReminder),
                    backupReminder = notif.optBoolean("backup_reminder", local.backupReminder),
                    reminderTime = notif.optString("reminder_time", local.reminderTime),
                    finalDeadlineTime = notif.optString("final_deadline_time", local.finalDeadlineTime),
                    soundEnabled = notif.optBoolean("sound_enabled", local.soundEnabled),
                    soundKey = notif.optString("sound_key", local.soundKey)
                )
            )
        }
    }

    private suspend fun pullCsps(token: String) {
        val rows = http.request("GET", "/rest/v1/csp_points?select=*", token).jsonArray() ?: return
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val cspId = row.optString("csp_id")
            if (cspId.isBlank()) continue
            val deletedAt = row.optLongOrNull("deleted_at")
            if (deletedAt != null) {
                db.cspDao().deleteById(cspId)
                continue
            }
            db.cspDao().upsertAll(
                listOf(
                    CspPointEntity(
                        cspId = cspId,
                        cspName = row.optString("csp_name"),
                        mainKoContact = row.optString("main_ko_contact"),
                        branchId = row.optLong("branch_id"),
                        branchName = row.optString("branch_name"),
                        branchCode = row.optString("branch_code"),
                        subKoAssigned = row.optBoolean("sub_ko_assigned"),
                        isActive = row.optBoolean("is_active", true),
                        remarks = row.optString("remarks"),
                        bcName = if (row.has("bc_name")) {
                            row.optString("bc_name")
                        } else {
                            db.cspDao().getById(cspId)?.bcName.orEmpty()
                        },
                        isDemo = row.optBoolean("is_demo"),
                        createdAt = row.optLong("created_at"),
                        updatedAt = row.optLong("updated_at")
                    )
                )
            )
        }

        val operatorRows = http.request(
            "GET",
            "/rest/v1/csp_operators?select=*",
            token
        ).jsonArray() ?: return
        val operators = buildList {
            for (i in 0 until operatorRows.length()) {
                val row = operatorRows.optJSONObject(i) ?: continue
                add(
                    CspOperatorEntity(
                        cspId = row.optString("csp_id"),
                        role = row.optString("role"),
                        slotIndex = row.optInt("slot_index"),
                        operatorName = row.optString("operator_name"),
                        contactNumber = row.optString("contact_number"),
                        isActive = row.optBoolean("is_active", true),
                        assignedAt = row.optLong("assigned_at")
                    )
                )
            }
        }
        db.cspDao().getAll().forEach { csp -> db.cspDao().deleteOperatorsForCsp(csp.cspId) }
        if (operators.isNotEmpty()) db.cspDao().insertOperators(operators)
    }

    private suspend fun pullReports(token: String) {
        val rows = http.request("GET", "/rest/v1/daily_reports?select=*", token).jsonArray() ?: return
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val cspId = row.optString("csp_id")
            val reportDate = row.optString("report_date")
            val cycleId = row.optString("cycle_id")
            val existing = db.dailyReportDao().findByCspDateCycle(cspId, reportDate, cycleId)
            if (row.optLongOrNull("deleted_at") != null) {
                existing?.report?.id?.let { db.dailyReportDao().deleteReportById(it) }
                continue
            }
            val values = row.optJSONArray("param_values") ?: JSONArray()
            val valueItems = buildList {
                for (v in 0 until values.length()) {
                    val item = values.optJSONObject(v) ?: continue
                    val code = item.optString("parameterCode")
                    if (code.isNotBlank()) {
                        add(DailyReportValueEntity(0L, code, item.optInt("value")))
                    }
                }
            }
            val entity = DailyReportEntity(
                id = existing?.report?.id ?: 0L,
                cspId = cspId,
                reportDate = reportDate,
                cycleId = cycleId,
                cycleLabel = row.optString("cycle_label"),
                reportingMode = row.optString("reporting_mode", "CUMULATIVE"),
                status = row.optString("status", "SUBMITTED"),
                isZeroReport = row.optBoolean("is_zero_report"),
                isPartial = row.optBoolean("is_partial"),
                isLate = row.optBoolean("is_late"),
                attributedOperatorName = row.optString("attributed_operator_name"),
                attributedRole = row.optString("attributed_role", "MAIN_KO"),
                enteredBy = row.optString("entered_by", "Supervisor"),
                remarks = row.optString("remarks"),
                submittedAt = row.optLongOrNull("submitted_at"),
                createdAt = row.optLong("created_at"),
                updatedAt = row.optLong("updated_at")
            )
            db.dailyReportDao().saveReportWithValues(entity, valueItems)
        }
    }

    private suspend fun pullTargets(token: String) {
        val rows = http.request("GET", "/rest/v1/csp_targets?select=*", token).jsonArray() ?: return
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val cspId = row.optString("csp_id")
            val date = row.optString("target_date")
            val period = row.optString("period_type", "DAILY")
            val existing = db.targetDao().findTarget(cspId, date, period)
            if (row.optLongOrNull("deleted_at") != null) {
                existing?.target?.id?.let { db.targetDao().deleteTargetById(it) }
                continue
            }
            val values = row.optJSONArray("param_values") ?: JSONArray()
            val valueItems = buildList {
                for (v in 0 until values.length()) {
                    val item = values.optJSONObject(v) ?: continue
                    val code = item.optString("parameterCode")
                    if (code.isNotBlank()) {
                        add(TargetValueEntity(0L, code, item.optInt("value")))
                    }
                }
            }
            val entity = CspTargetEntity(
                id = existing?.target?.id ?: 0L,
                cspId = cspId,
                targetDate = date,
                periodType = period,
                assignmentType = row.optString("assignment_type", "INDIVIDUAL"),
                remarks = row.optString("remarks"),
                assignedBy = row.optString("assigned_by", "Supervisor"),
                createdAt = row.optLong("created_at"),
                updatedAt = row.optLong("updated_at")
            )
            db.targetDao().saveTargetWithValues(entity, valueItems)
        }

        val history = http.request(
            "GET",
            "/rest/v1/target_history?select=*",
            token
        ).jsonArray()
        if (history != null) {
            val items = buildList {
                for (i in 0 until history.length()) {
                    val row = history.optJSONObject(i) ?: continue
                    add(
                        TargetHistoryEntity(
                            cspId = row.optString("csp_id"),
                            targetDate = row.optString("target_date"),
                            parameterCode = row.optString("parameter_code"),
                            previousValue = row.optInt("previous_value"),
                            newValue = row.optInt("new_value"),
                            assignedBy = row.optString("assigned_by"),
                            remarks = row.optString("remarks"),
                            modifiedAt = row.optLong("modified_at")
                        )
                    )
                }
            }
            db.targetDao().clearHistory()
            if (items.isNotEmpty()) db.targetDao().insertHistory(items)
        }
    }

    private suspend fun pullFollowUps(token: String) {
        val rows = http.request("GET", "/rest/v1/follow_ups?select=*", token).jsonArray() ?: return
        val existing = db.followUpDao().getAll().associateBy { it.cspId to it.createdAt }
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val cspId = row.optString("csp_id")
            val createdAt = row.optLong("created_at")
            val local = existing[cspId to createdAt]
            if (row.optLongOrNull("deleted_at") != null) {
                local?.id?.let { db.followUpDao().deleteById(it) }
                continue
            }
            db.followUpDao().upsert(
                FollowUpEntity(
                    id = local?.id ?: 0L,
                    cspId = cspId,
                    contactPersonName = row.optString("contact_person_name"),
                    contactRole = row.optString("contact_role", "MAIN_KO"),
                    contactNumber = row.optString("contact_number"),
                    contactMethod = row.optString("contact_method", "PHONE"),
                    followUpDate = row.optString("follow_up_date"),
                    followUpTime = row.optString("follow_up_time"),
                    quickRemark = row.optString("quick_remark"),
                    detailedRemark = row.optString("detailed_remark"),
                    status = row.optString("status", "PENDING"),
                    nextFollowUpDateTime = row.optString("next_follow_up_date_time").takeIf {
                        it.isNotBlank() && it != "null"
                    },
                    recordedBy = row.optString("recorded_by", "Supervisor"),
                    createdAt = createdAt,
                    updatedAt = row.optLong("updated_at")
                )
            )
        }
    }

    private suspend fun pullHistories(token: String) {
        val edits = http.request("GET", "/rest/v1/report_edit_history?select=*", token).jsonArray()
        if (edits != null) {
            val items = buildList {
                for (i in 0 until edits.length()) {
                    val row = edits.optJSONObject(i) ?: continue
                    add(
                        ReportEditHistoryEntity(
                            reportId = 0L,
                            cspId = row.optString("csp_id"),
                            reportDate = row.optString("report_date"),
                            cycleLabel = row.optString("cycle_label"),
                            parameterCode = row.optString("parameter_code"),
                            originalValue = row.optString("original_value"),
                            updatedValue = row.optString("updated_value"),
                            correctionReason = row.optString("correction_reason"),
                            editedBy = row.optString("edited_by"),
                            editedAt = row.optLong("edited_at")
                        )
                    )
                }
            }
            db.dailyReportDao().clearEditHistory()
            if (items.isNotEmpty()) db.dailyReportDao().insertEditHistory(items)
        }

        val assignments = http.request("GET", "/rest/v1/operator_assignments?select=*", token).jsonArray()
        if (assignments != null) {
            val items = buildList {
                for (i in 0 until assignments.length()) {
                    val row = assignments.optJSONObject(i) ?: continue
                    add(
                        OperatorAssignmentEntity(
                            cspId = row.optString("csp_id"),
                            operatorName = row.optString("operator_name"),
                            contactNumber = row.optString("contact_number"),
                            role = row.optString("role"),
                            slotIndex = row.optInt("slot_index"),
                            action = row.optString("action"),
                            effectiveFrom = row.optLong("effective_from"),
                            effectiveTo = row.optLongOrNull("effective_to"),
                            remarks = row.optString("remarks"),
                            recordedAt = row.optLong("recorded_at")
                        )
                    )
                }
            }
            db.cspDao().clearAllAssignmentHistory()
            if (items.isNotEmpty()) db.cspDao().insertAllAssignmentHistory(items)
        }

        val logs = http.request(
            "GET",
            "/rest/v1/activity_logs?select=*&order=created_at.desc&limit=500",
            token
        ).jsonArray()
        if (logs != null) {
            val items = buildList {
                for (i in 0 until logs.length()) {
                    val row = logs.optJSONObject(i) ?: continue
                    val category = row.optString("category")
                    if (category.startsWith("__SYSTEM_")) continue
                    add(
                        ActivityLogEntity(
                            category = category,
                            title = row.optString("title"),
                            details = row.optString("details"),
                            actor = row.optString("actor"),
                            createdAt = row.optLong("created_at")
                        )
                    )
                }
            }
            db.settingsAndCommsDao().clearLogs()
            if (items.isNotEmpty()) db.settingsAndCommsDao().insertAllLogs(items)
        }
    }

    private suspend fun remoteHasData(token: String): Boolean {
        val csps = http.request(
            "GET",
            "/rest/v1/csp_points?select=csp_id&limit=1",
            token
        ).jsonArray()
        if (csps != null && csps.length() > 0) return true
        val reports = http.request(
            "GET",
            "/rest/v1/daily_reports?select=sync_key&limit=1",
            token
        ).jsonArray()
        return reports != null && reports.length() > 0
    }

    private suspend fun localHasData(): Boolean =
        db.cspDao().getAll().isNotEmpty() || db.dailyReportDao().getAllRaw().isNotEmpty()

    private suspend fun pullAdminBcName(token: String) {
        val userId = auth.session.value?.userId ?: return
        val hasProfileCol = supportsProfileBcName(token)
        val hasAppCol = supportsAppSettingsBcName(token)

        val profileBc = if (hasProfileCol) {
            http.request(
                "GET",
                "/rest/v1/profiles?select=bc_name&user_id=eq.${http.encode(userId)}",
                token
            ).jsonArray()?.optJSONObject(0)?.optString("bc_name").orEmpty().trim()
        } else ""

        val appBc = if (hasAppCol) {
            http.request(
                "GET",
                "/rest/v1/app_settings?select=audit_bc_name&id=eq.1",
                token
            ).jsonArray()?.optJSONObject(0)?.optString("audit_bc_name").orEmpty().trim()
        } else ""

        val ttResp = http.request(
            "GET",
            "/rest/v1/target_templates?select=remarks,values_json&sync_key=eq.${http.encode("$BC_PREFIX$userId")}&limit=1",
            token
        )
        val ttRow = if (ttResp.isSuccess) ttResp.jsonArray()?.optJSONObject(0) else null
        val ttBc = ttRow?.optString("remarks")?.trim().orEmpty().ifBlank {
            runCatching {
                JSONObject(ttRow?.optString("values_json").orEmpty()).optString("bc_name").trim()
            }.getOrDefault("")
        }

        val logResp = http.request(
            "GET",
            "/rest/v1/activity_logs?select=details&sync_key=eq.${http.encode("$BC_LOG_PREFIX$userId")}&limit=1",
            token
        )
        val logBc = if (logResp.isSuccess) {
            logResp.jsonArray()?.optJSONObject(0)?.optString("details").orEmpty().trim()
        } else ""

        val remoteBcName = profileBc.ifBlank { appBc }.ifBlank { ttBc }.ifBlank { logBc }
        val local = db.settingsAndCommsDao().getAppSettings() ?: AppSettingsEntity()
        if (remoteBcName.isNotBlank()) {
            prefs.edit().putString(KEY_REMOTE_BC_USER, userId).apply()
            if (local.auditBcName != remoteBcName) {
                db.settingsAndCommsDao().upsertAppSettings(local.copy(auditBcName = remoteBcName))
            }
        } else if ((hasProfileCol || hasAppCol || ttResp.isSuccess || logResp.isSuccess) &&
            prefs.getString(KEY_REMOTE_BC_USER, null) == userId
        ) {
            // Previously synced to database and later cleared/deleted in DB -> reflect deletion locally.
            prefs.edit().remove(KEY_REMOTE_BC_USER).apply()
            if (local.auditBcName.isNotBlank()) {
                db.settingsAndCommsDao().upsertAppSettings(local.copy(auditBcName = ""))
            }
            appContext.getSharedPreferences("first_login_onboarding", Context.MODE_PRIVATE)
                .edit()
                .remove("done_$userId")
                .apply()
        }
    }

    private suspend fun clearLocalUserData() {
        db.dailyReportDao().clearAllReports()
        db.targetDao().clearAllTargets()
        db.targetDao().clearHistory()
        db.targetDao().clearTemplates()
        db.followUpDao().clearAll()
        db.cspDao().clearAllAssignmentHistory()
        db.cspDao().clearAll()
        db.dailyReportDao().clearEditHistory()
        db.settingsAndCommsDao().clearLogs()
        val currentSettings = db.settingsAndCommsDao().getAppSettings()
        if (currentSettings != null && currentSettings.auditBcName.isNotBlank()) {
            db.settingsAndCommsDao().upsertAppSettings(currentSettings.copy(auditBcName = ""))
        }
    }

    private fun reportKey(cspId: String, date: String, cycleId: String) = "$cspId|$date|$cycleId"

    private fun targetKey(cspId: String, date: String, period: String) = "$cspId|$date|$period"

    private fun followUpKey(cspId: String, createdAt: Long) = "$cspId|$createdAt"

    private fun JSONObject.optLongOrNull(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        val value = optLong(key, 0L)
        return if (value == 0L && optString(key) != "0") null else value
    }

    private companion object {
        const val PREFS = "remote_sync_state"
        const val KEY_LAST_USER = "last_user"
        const val KEY_REMOTE_BC_USER = "remote_bc_user"
        const val SYSTEM_BC_TAG = "__SYSTEM_BC__"
        const val BC_PREFIX = "__ADMIN_BC__|"
        const val BC_LOG_PREFIX = "__SYS_BC__|"
        const val PUSH_DEBOUNCE_MS = 2_500L

        val TRACKED_TABLES = setOf(
            "branches",
            "csp_points",
            "csp_operators",
            "operator_assignments",
            "report_parameters",
            "report_cycles",
            "daily_reports",
            "daily_report_values",
            "report_edit_history",
            "csp_targets",
            "target_values",
            "target_history",
            "target_templates",
            "follow_ups",
            "follow_up_quick_remarks",
            "whatsapp_templates",
            "notification_settings",
            "app_settings",
            "activity_logs"
        )
    }
}
