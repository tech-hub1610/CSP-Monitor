package com.cspmonitor.app.data.backup

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.room.withTransaction
import com.cspmonitor.app.data.db.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
data class CspMonitorBackupPayload(
    val formatVersion: Int = 1,
    val appName: String = "CSP Monitor",
    val exportedAt: Long = System.currentTimeMillis(),
    val branches: List<BranchEntity> = emptyList(),
    val cspPoints: List<CspPointEntity> = emptyList(),
    val operators: List<CspOperatorEntity> = emptyList(),
    val operatorAssignments: List<OperatorAssignmentEntity> = emptyList(),
    val parameters: List<ReportParameterEntity> = emptyList(),
    val cycles: List<ReportCycleEntity> = emptyList(),
    val dailyReports: List<DailyReportEntity> = emptyList(),
    val dailyReportValues: List<DailyReportValueEntity> = emptyList(),
    val reportEditHistory: List<ReportEditHistoryEntity> = emptyList(),
    val targets: List<CspTargetEntity> = emptyList(),
    val targetValues: List<TargetValueEntity> = emptyList(),
    val targetHistory: List<TargetHistoryEntity> = emptyList(),
    val targetTemplates: List<TargetTemplateEntity> = emptyList(),
    val followUps: List<FollowUpEntity> = emptyList(),
    val quickRemarks: List<FollowUpQuickRemarkEntity> = emptyList(),
    val whatsAppTemplates: List<WhatsAppTemplateEntity> = emptyList(),
    val notificationSettings: NotificationSettingsEntity? = null,
    val appSettings: AppSettingsEntity? = null,
    val activityLogs: List<ActivityLogEntity> = emptyList(),
    val audits: List<AuditEntity> = emptyList(),
    val auditSections: List<AuditSectionEntity> = emptyList(),
    val auditEvidence: List<AuditEvidenceEntity> = emptyList(),
    val auditOperators: List<AuditOperatorEntity> = emptyList(),
    val auditRevisions: List<AuditRevisionEntity> = emptyList(),
    val auditFindings: List<AuditFindingEntity> = emptyList(),
    val auditFindingActions: List<AuditFindingActionEntity> = emptyList()
)

data class BackupPreview(
    val payload: CspMonitorBackupPayload,
    val cspCount: Int,
    val reportCount: Int,
    val targetCount: Int,
    val followUpCount: Int,
    val exportedAtFormatted: String,
    val auditCount: Int = 0,
    val findingCount: Int = 0
)

class BackupManager(
    private val context: Context,
    private val db: CspMonitorDatabase
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun buildBackupPayload(): CspMonitorBackupPayload {
        return CspMonitorBackupPayload(
            formatVersion = 3,
            exportedAt = System.currentTimeMillis(),
            branches = db.branchDao().getAll(),
            cspPoints = db.cspDao().getAll(),
            operators = db.cspDao().getAllOperators(),
            operatorAssignments = db.cspDao().getAllAssignmentHistory(),
            parameters = db.reportParameterDao().getAll(),
            cycles = db.reportCycleDao().getAll(),
            dailyReports = db.dailyReportDao().getAllRaw(),
            dailyReportValues = db.dailyReportDao().getAllValuesRaw(),
            reportEditHistory = db.dailyReportDao().getAllEditHistory(),
            targets = db.targetDao().getAllRaw(),
            targetValues = db.targetDao().getAllValuesRaw(),
            targetHistory = db.targetDao().getAllHistory(),
            targetTemplates = db.targetDao().getAllTemplates(),
            followUps = db.followUpDao().getAll(),
            quickRemarks = db.followUpDao().getAllQuickRemarks(),
            whatsAppTemplates = db.settingsAndCommsDao().getAllWhatsAppTemplates(),
            notificationSettings = db.settingsAndCommsDao().getNotificationSettings(),
            appSettings = db.settingsAndCommsDao().getAppSettings(),
            activityLogs = db.settingsAndCommsDao().getAllLogs(),
            audits = db.auditDao().getAllAudits(),
            auditSections = db.auditDao().getAllSections(),
            auditEvidence = db.auditDao().getAllEvidence(),
            auditOperators = db.auditDao().getAllOperators(),
            auditRevisions = db.auditDao().getAllRevisions(),
            auditFindings = db.auditDao().getAllFindings(),
            auditFindingActions = db.auditDao().getAllFindingActions()
        )
    }

    suspend fun serializeBackup(): String = json.encodeToString(buildBackupPayload())

    suspend fun writeBackupToUri(uri: Uri, fileName: String): Result<String> = runCatching {
        val payload = buildBackupPayload()
        val serialized = json.encodeToString(payload)
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(serialized.toByteArray(Charsets.UTF_8))
        } ?: error("Unable to open destination file stream")

        val summary = "${payload.cspPoints.size} CSPs, ${payload.dailyReports.size} Reports, ${payload.followUps.size} Follow-ups, ${payload.audits.size} Audits"
        db.settingsAndCommsDao().insertBackupMetadata(
            BackupMetadataEntity(
                fileName = fileName,
                destinationUri = uri.toString(),
                recordSummary = summary,
                status = "SAVED"
            )
        )
        db.settingsAndCommsDao().insertLog(
            ActivityLogEntity(category = "BACKUP", title = "Created Backup", details = "$fileName ($summary)")
        )
        summary
    }

    suspend fun writeBackupToDownloads(fileName: String): Result<String> = runCatching {
        val payload = buildBackupPayload()
        val serialized = json.encodeToString(payload)
        val bytes = serialized.toByteArray(Charsets.UTF_8)
        val destPath: String
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/json")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CSPMonitor")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create backup in Downloads")
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: error("Could not write backup stream")
            destPath = "Downloads/CSPMonitor/$fileName"
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "CSPMonitor").apply { mkdirs() }
            val f = File(dir, fileName)
            FileOutputStream(f).use { it.write(bytes) }
            destPath = f.absolutePath
        }
        val summary = "${payload.cspPoints.size} CSPs, ${payload.dailyReports.size} Reports, ${payload.followUps.size} Follow-ups, ${payload.audits.size} Audits"
        db.settingsAndCommsDao().insertBackupMetadata(
            BackupMetadataEntity(
                fileName = fileName,
                destinationUri = destPath,
                recordSummary = summary,
                status = "SAVED_DOWNLOADS"
            )
        )
        summary
    }

    suspend fun createShareableBackupFile(): Result<File> = runCatching {
        val payload = buildBackupPayload()
        val serialized = json.encodeToString(payload)
        val dir = File(context.filesDir, "backups").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(dir, "CSPMonitor_Backup_$stamp.json")
        file.writeText(serialized, Charsets.UTF_8)

        val summary = "${payload.cspPoints.size} CSPs, ${payload.dailyReports.size} Reports, ${payload.followUps.size} Follow-ups, ${payload.audits.size} Audits"
        db.settingsAndCommsDao().insertBackupMetadata(
            BackupMetadataEntity(
                fileName = file.name,
                destinationUri = file.absolutePath,
                recordSummary = summary,
                status = "SHARED"
            )
        )
        file
    }

    fun readAndValidateBackupUri(uri: Uri): Result<BackupPreview> = runCatching {
        val text = context.contentResolver.openInputStream(uri)?.use { input ->
            input.bufferedReader(Charsets.UTF_8).readText()
        } ?: error("Could not read selected backup file")
        parseAndValidateBackupJson(text).getOrThrow()
    }

    fun parseAndValidateBackupJson(rawJson: String): Result<BackupPreview> = runCatching {
        require(rawJson.isNotBlank()) { "Backup file is empty." }
        val payload = json.decodeFromString<CspMonitorBackupPayload>(rawJson)
        require(payload.appName == "CSP Monitor") { "Invalid backup header: not a CSP Monitor backup file." }
        require(payload.formatVersion in 1..3) { "Unsupported backup schema version: ${payload.formatVersion}." }

        // Integrity checks: unique CSP IDs, valid foreign keys
        val cspIds = payload.cspPoints.map { it.cspId }
        require(cspIds.size == cspIds.distinct().size) { "Corrupted backup: duplicate CSP IDs found." }
        val cspIdSet = cspIds.toSet()
        require(payload.dailyReports.all { it.cspId in cspIdSet }) {
            "Corrupted backup: daily reports reference missing CSP IDs."
        }
        require(payload.targets.all { it.cspId in cspIdSet }) {
            "Corrupted backup: targets reference missing CSP IDs."
        }
        require(payload.followUps.all { it.cspId in cspIdSet }) {
            "Corrupted backup: follow-ups reference missing CSP IDs."
        }
        val auditIds = payload.audits.map { it.id }
        require(auditIds.size == auditIds.distinct().size) { "Corrupted backup: duplicate audit IDs found." }
        val auditCodes = payload.audits.map { it.auditCode }
        require(auditCodes.size == auditCodes.distinct().size) { "Corrupted backup: duplicate audit codes found." }
        val auditIdSet = auditIds.toSet()
        require(payload.auditSections.all { it.auditId in auditIdSet }) {
            "Corrupted backup: audit sections reference missing audits."
        }
        require(payload.auditEvidence.all { it.auditId in auditIdSet }) {
            "Corrupted backup: audit evidence references missing audits."
        }
        require(payload.auditOperators.all { it.auditId in auditIdSet }) {
            "Corrupted backup: audit operators reference missing audits."
        }
        require(payload.auditRevisions.all { it.auditId in auditIdSet }) {
            "Corrupted backup: audit revisions reference missing audits."
        }
        val findingIds = payload.auditFindings.map { it.id }
        require(findingIds.size == findingIds.distinct().size) {
            "Corrupted backup: duplicate finding IDs found."
        }
        val findingIdSet = findingIds.toSet()
        require(payload.auditFindings.all { it.auditId in auditIdSet }) {
            "Corrupted backup: findings reference missing audits."
        }
        require(payload.auditFindingActions.all { it.findingId in findingIdSet }) {
            "Corrupted backup: finding actions reference missing findings."
        }

        val fmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US)
        BackupPreview(
            payload = payload,
            cspCount = payload.cspPoints.size,
            reportCount = payload.dailyReports.size,
            targetCount = payload.targets.size,
            followUpCount = payload.followUps.size,
            exportedAtFormatted = fmt.format(Date(payload.exportedAt)),
            auditCount = payload.audits.size,
            findingCount = payload.auditFindings.size
        )
    }

    suspend fun restoreFromBackup(payload: CspMonitorBackupPayload): Result<Unit> = runCatching {
        db.withTransaction {
            db.followUpDao().clearAll()
            db.followUpDao().clearQuickRemarks()
            db.targetDao().clearAllTargets()
            db.targetDao().clearHistory()
            db.targetDao().clearTemplates()
            db.dailyReportDao().clearAllReports()
            db.dailyReportDao().clearEditHistory()
            db.cspDao().clearAll()
            db.branchDao().clearAll()
            db.reportParameterDao().clearAll()
            db.reportCycleDao().clearAll()
            db.settingsAndCommsDao().clearWhatsAppTemplates()
            db.settingsAndCommsDao().clearLogs()
            if (payload.formatVersion >= 2) {
                db.auditDao().clearFindingActions()
                db.auditDao().clearFindings()
                db.auditDao().clearRevisions()
                db.auditDao().clearEvidence()
                db.auditDao().clearOperators()
                db.auditDao().clearSections()
                db.auditDao().clearAudits()
            }

            if (payload.branches.isNotEmpty()) db.branchDao().insertAll(payload.branches)
            if (payload.cspPoints.isNotEmpty()) db.cspDao().upsertAll(payload.cspPoints)
            if (payload.operators.isNotEmpty()) db.cspDao().insertOperators(payload.operators)
            if (payload.operatorAssignments.isNotEmpty()) db.cspDao().insertAllAssignmentHistory(payload.operatorAssignments)
            db.reportParameterDao().upsertAll(
                payload.parameters.ifEmpty { InitialSeedData.defaultParameters() }
            )
            db.reportCycleDao().upsertAll(
                payload.cycles.ifEmpty { InitialSeedData.defaultCycles() }
            )
            if (payload.dailyReports.isNotEmpty()) db.dailyReportDao().insertAllReports(payload.dailyReports)
            if (payload.dailyReportValues.isNotEmpty()) db.dailyReportDao().insertAllValues(payload.dailyReportValues)
            if (payload.reportEditHistory.isNotEmpty()) db.dailyReportDao().insertEditHistory(payload.reportEditHistory)
            if (payload.targets.isNotEmpty()) db.targetDao().insertAllTargets(payload.targets)
            if (payload.targetValues.isNotEmpty()) db.targetDao().insertAllTargetValues(payload.targetValues)
            if (payload.targetHistory.isNotEmpty()) db.targetDao().insertHistory(payload.targetHistory)
            if (payload.targetTemplates.isNotEmpty()) db.targetDao().insertAllTemplates(payload.targetTemplates)
            if (payload.followUps.isNotEmpty()) db.followUpDao().insertAll(payload.followUps)
            db.followUpDao().insertAllQuickRemarks(
                payload.quickRemarks.ifEmpty { InitialSeedData.defaultQuickRemarks() }
            )
            db.settingsAndCommsDao().insertAllWhatsAppTemplates(
                payload.whatsAppTemplates.ifEmpty { InitialSeedData.defaultWhatsAppTemplates() }
            )
            payload.notificationSettings?.let { db.settingsAndCommsDao().upsertNotificationSettings(it) }
                ?: db.settingsAndCommsDao().upsertNotificationSettings(NotificationSettingsEntity())
            payload.appSettings?.let { db.settingsAndCommsDao().upsertAppSettings(it) }
                ?: db.settingsAndCommsDao().upsertAppSettings(AppSettingsEntity())
            if (payload.activityLogs.isNotEmpty()) db.settingsAndCommsDao().insertAllLogs(payload.activityLogs)
            if (payload.formatVersion >= 2) {
                if (payload.audits.isNotEmpty()) db.auditDao().insertAllAudits(payload.audits)
                if (payload.auditSections.isNotEmpty()) db.auditDao().insertAllSections(payload.auditSections)
                if (payload.auditEvidence.isNotEmpty()) db.auditDao().insertAllEvidence(payload.auditEvidence)
                if (payload.auditOperators.isNotEmpty()) db.auditDao().insertAllOperators(payload.auditOperators)
                if (payload.auditRevisions.isNotEmpty()) db.auditDao().insertAllRevisions(payload.auditRevisions)
                if (payload.formatVersion >= 3) {
                    if (payload.auditFindings.isNotEmpty()) db.auditDao().insertAllFindings(payload.auditFindings)
                    if (payload.auditFindingActions.isNotEmpty()) db.auditDao().insertAllFindingActions(payload.auditFindingActions)
                }
            }

            db.settingsAndCommsDao().insertLog(
                ActivityLogEntity(
                    category = "RESTORE",
                    title = "Backup Restored",
                    details = "Restored ${payload.cspPoints.size} CSPs, ${payload.dailyReports.size} reports, ${payload.audits.size} audits"
                )
            )
        }
    }
}
