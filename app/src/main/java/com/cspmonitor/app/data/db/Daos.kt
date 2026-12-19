package com.cspmonitor.app.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BranchDao {
    @Query("SELECT * FROM branches ORDER BY branchName ASC")
    fun observeAll(): Flow<List<BranchEntity>>

    @Query("SELECT * FROM branches ORDER BY branchName ASC")
    suspend fun getAll(): List<BranchEntity>

    @Query("SELECT * FROM branches WHERE branchCode = :code LIMIT 1")
    suspend fun findByCode(code: String): BranchEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(branch: BranchEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(branches: List<BranchEntity>)

    @Query("DELETE FROM branches")
    suspend fun clearAll()
}

@Dao
interface CspDao {
    @Transaction
    @Query("SELECT * FROM csp_points ORDER BY cspId ASC")
    fun observeAllWithOperators(): Flow<List<CspWithOperators>>

    @Transaction
    @Query("SELECT * FROM csp_points WHERE cspId = :cspId LIMIT 1")
    fun observeByIdWithOperators(cspId: String): Flow<CspWithOperators?>

    @Transaction
    @Query("SELECT * FROM csp_points WHERE cspId = :cspId LIMIT 1")
    suspend fun getByIdWithOperators(cspId: String): CspWithOperators?

    @Query("SELECT * FROM csp_points ORDER BY cspId ASC")
    suspend fun getAll(): List<CspPointEntity>

    @Query("SELECT * FROM csp_points WHERE cspId = :cspId LIMIT 1")
    suspend fun getById(cspId: String): CspPointEntity?

    @Query("SELECT COUNT(*) FROM csp_points WHERE cspId = :cspId")
    suspend fun exists(cspId: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(csp: CspPointEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(csps: List<CspPointEntity>)

    @Update
    suspend fun update(csp: CspPointEntity)

    @Query("UPDATE csp_points SET isActive = :active, updatedAt = :updatedAt WHERE cspId = :cspId")
    suspend fun setActiveStatus(cspId: String, active: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM csp_points WHERE isDemo = 1")
    suspend fun deleteDemoCsps()

    @Query("DELETE FROM csp_points WHERE cspId = :cspId")
    suspend fun deleteById(cspId: String)

    @Query("DELETE FROM csp_points")
    suspend fun clearAll()

    // Operators
    @Query("SELECT * FROM csp_operators WHERE cspId = :cspId AND isActive = 1 ORDER BY slotIndex ASC")
    suspend fun getActiveOperatorsForCsp(cspId: String): List<CspOperatorEntity>

    @Query("SELECT * FROM csp_operators ORDER BY cspId ASC, slotIndex ASC")
    suspend fun getAllOperators(): List<CspOperatorEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOperators(operators: List<CspOperatorEntity>)

    @Query("DELETE FROM csp_operators WHERE cspId = :cspId")
    suspend fun deleteOperatorsForCsp(cspId: String)

    @Query("UPDATE csp_operators SET isActive = 0 WHERE cspId = :cspId")
    suspend fun deactivateAllOperatorsForCsp(cspId: String)

    // Operator Assignment History
    @Query("SELECT * FROM operator_assignments WHERE cspId = :cspId ORDER BY recordedAt DESC")
    fun observeAssignmentHistory(cspId: String): Flow<List<OperatorAssignmentEntity>>

    @Query("SELECT * FROM operator_assignments ORDER BY recordedAt DESC")
    suspend fun getAllAssignmentHistory(): List<OperatorAssignmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAssignmentHistory(entry: OperatorAssignmentEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllAssignmentHistory(entries: List<OperatorAssignmentEntity>)

    @Query("DELETE FROM operator_assignments")
    suspend fun clearAllAssignmentHistory()
}

@Dao
interface ReportParameterDao {
    @Query("SELECT * FROM report_parameters ORDER BY sortOrder ASC")
    fun observeAll(): Flow<List<ReportParameterEntity>>

    @Query("SELECT * FROM report_parameters WHERE isEnabled = 1 ORDER BY sortOrder ASC")
    fun observeEnabled(): Flow<List<ReportParameterEntity>>

    @Query("SELECT * FROM report_parameters ORDER BY sortOrder ASC")
    suspend fun getAll(): List<ReportParameterEntity>

    @Query("SELECT * FROM report_parameters WHERE isEnabled = 1 ORDER BY sortOrder ASC")
    suspend fun getEnabled(): List<ReportParameterEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(param: ReportParameterEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(params: List<ReportParameterEntity>)

    @Query("DELETE FROM report_parameters WHERE code = :code AND isSystemDefault = 0")
    suspend fun deleteCustom(code: String)

    @Query("DELETE FROM report_parameters")
    suspend fun clearAll()
}

@Dao
interface ReportCycleDao {
    @Query("SELECT * FROM report_cycles ORDER BY sortOrder ASC")
    fun observeAll(): Flow<List<ReportCycleEntity>>

    @Query("SELECT * FROM report_cycles WHERE isEnabled = 1 ORDER BY sortOrder ASC")
    fun observeEnabled(): Flow<List<ReportCycleEntity>>

    @Query("SELECT * FROM report_cycles ORDER BY sortOrder ASC")
    suspend fun getAll(): List<ReportCycleEntity>

    @Query("SELECT * FROM report_cycles WHERE isEnabled = 1 ORDER BY sortOrder ASC")
    suspend fun getEnabled(): List<ReportCycleEntity>

    @Query("SELECT * FROM report_cycles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ReportCycleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(cycle: ReportCycleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(cycles: List<ReportCycleEntity>)

    @Query("UPDATE report_cycles SET isFinal = (id = :finalCycleId)")
    suspend fun setFinalCycle(finalCycleId: String)

    @Query("DELETE FROM report_cycles WHERE id = :id AND isCustom = 1")
    suspend fun deleteCustom(id: String)

    @Query("DELETE FROM report_cycles WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM report_cycles")
    suspend fun clearAll()
}

@Dao
interface DailyReportDao {
    @Transaction
    @Query("SELECT * FROM daily_reports ORDER BY reportDate DESC, updatedAt DESC")
    fun observeAllWithValues(): Flow<List<DailyReportWithValues>>

    @Transaction
    @Query("SELECT * FROM daily_reports WHERE reportDate = :date ORDER BY updatedAt DESC")
    fun observeByDateWithValues(date: String): Flow<List<DailyReportWithValues>>

    @Transaction
    @Query("SELECT * FROM daily_reports WHERE cspId = :cspId ORDER BY reportDate DESC, updatedAt DESC")
    fun observeByCspWithValues(cspId: String): Flow<List<DailyReportWithValues>>

    @Transaction
    @Query("SELECT * FROM daily_reports WHERE reportDate BETWEEN :startDate AND :endDate ORDER BY reportDate DESC, updatedAt DESC")
    fun observeByDateRangeWithValues(startDate: String, endDate: String): Flow<List<DailyReportWithValues>>

    @Transaction
    @Query("SELECT * FROM daily_reports WHERE id = :id LIMIT 1")
    suspend fun getByIdWithValues(id: Long): DailyReportWithValues?

    @Transaction
    @Query("SELECT * FROM daily_reports WHERE cspId = :cspId AND reportDate = :date AND cycleId = :cycleId LIMIT 1")
    suspend fun findByCspDateCycle(cspId: String, date: String, cycleId: String): DailyReportWithValues?

    @Transaction
    @Query("SELECT * FROM daily_reports WHERE reportDate = :date ORDER BY updatedAt DESC")
    suspend fun getByDateWithValues(date: String): List<DailyReportWithValues>

    @Transaction
    @Query("SELECT * FROM daily_reports WHERE reportDate BETWEEN :startDate AND :endDate ORDER BY reportDate ASC")
    suspend fun getByDateRangeWithValues(startDate: String, endDate: String): List<DailyReportWithValues>

    @Query("SELECT * FROM daily_reports ORDER BY id ASC")
    suspend fun getAllRaw(): List<DailyReportEntity>

    @Query("SELECT * FROM daily_report_values")
    suspend fun getAllValuesRaw(): List<DailyReportValueEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReport(report: DailyReportEntity): Long

    @Update
    suspend fun updateReport(report: DailyReportEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertValues(values: List<DailyReportValueEntity>)

    @Query("DELETE FROM daily_report_values WHERE reportId = :reportId")
    suspend fun deleteValuesForReport(reportId: Long)

    @Query("DELETE FROM daily_reports WHERE id = :reportId")
    suspend fun deleteReportById(reportId: Long)

    @Query("DELETE FROM daily_reports")
    suspend fun clearAllReports()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllReports(reports: List<DailyReportEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllValues(values: List<DailyReportValueEntity>)

    // Edit History
    @Query("SELECT * FROM report_edit_history ORDER BY editedAt DESC")
    fun observeAllEditHistory(): Flow<List<ReportEditHistoryEntity>>

    @Query("SELECT * FROM report_edit_history WHERE reportId = :reportId ORDER BY editedAt DESC")
    fun observeEditHistoryForReport(reportId: Long): Flow<List<ReportEditHistoryEntity>>

    @Query("SELECT * FROM report_edit_history ORDER BY editedAt DESC")
    suspend fun getAllEditHistory(): List<ReportEditHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEditHistory(entries: List<ReportEditHistoryEntity>)

    @Query("DELETE FROM report_edit_history")
    suspend fun clearEditHistory()

    @Transaction
    suspend fun saveReportWithValues(report: DailyReportEntity, values: List<DailyReportValueEntity>): Long {
        val reportId = if (report.id == 0L) {
            insertReport(report)
        } else {
            updateReport(report)
            report.id
        }
        deleteValuesForReport(reportId)
        insertValues(values.map { it.copy(reportId = reportId) })
        return reportId
    }
}

@Dao
interface TargetDao {
    @Transaction
    @Query("SELECT * FROM csp_targets WHERE targetDate = :date ORDER BY cspId ASC")
    fun observeByDateWithValues(date: String): Flow<List<CspTargetWithValues>>

    @Transaction
    @Query("SELECT * FROM csp_targets WHERE cspId = :cspId ORDER BY targetDate DESC")
    fun observeByCspWithValues(cspId: String): Flow<List<CspTargetWithValues>>

    @Transaction
    @Query("SELECT * FROM csp_targets ORDER BY targetDate DESC")
    fun observeAllWithValues(): Flow<List<CspTargetWithValues>>

    @Transaction
    @Query("SELECT * FROM csp_targets WHERE cspId = :cspId AND targetDate = :date AND periodType = :periodType LIMIT 1")
    suspend fun findTarget(cspId: String, date: String, periodType: String = "DAILY"): CspTargetWithValues?

    @Transaction
    @Query("SELECT * FROM csp_targets WHERE targetDate = :date AND periodType = :periodType")
    suspend fun getByDateAndPeriod(date: String, periodType: String = "DAILY"): List<CspTargetWithValues>

    @Query("SELECT * FROM csp_targets ORDER BY id ASC")
    suspend fun getAllRaw(): List<CspTargetEntity>

    @Query("SELECT * FROM target_values")
    suspend fun getAllValuesRaw(): List<TargetValueEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTarget(target: CspTargetEntity): Long

    @Update
    suspend fun updateTarget(target: CspTargetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertValues(values: List<TargetValueEntity>)

    @Query("DELETE FROM target_values WHERE targetId = :targetId")
    suspend fun deleteValuesForTarget(targetId: Long)

    @Query("DELETE FROM csp_targets")
    suspend fun clearAllTargets()

    @Query("DELETE FROM csp_targets WHERE id = :id")
    suspend fun deleteTargetById(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllTargets(targets: List<CspTargetEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllTargetValues(values: List<TargetValueEntity>)

    // History
    @Query("SELECT * FROM target_history ORDER BY modifiedAt DESC")
    fun observeHistory(): Flow<List<TargetHistoryEntity>>

    @Query("SELECT * FROM target_history ORDER BY modifiedAt DESC")
    suspend fun getAllHistory(): List<TargetHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(entries: List<TargetHistoryEntity>)

    @Query("DELETE FROM target_history")
    suspend fun clearHistory()

    // Templates
    @Query("SELECT * FROM target_templates ORDER BY name ASC")
    fun observeTemplates(): Flow<List<TargetTemplateEntity>>

    @Query("SELECT * FROM target_templates ORDER BY name ASC")
    suspend fun getAllTemplates(): List<TargetTemplateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplate(template: TargetTemplateEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllTemplates(templates: List<TargetTemplateEntity>)

    @Query("DELETE FROM target_templates WHERE id = :id")
    suspend fun deleteTemplate(id: Long)

    @Query("DELETE FROM target_templates")
    suspend fun clearTemplates()

    @Transaction
    suspend fun saveTargetWithValues(target: CspTargetEntity, values: List<TargetValueEntity>): Long {
        val targetId = if (target.id == 0L) {
            insertTarget(target)
        } else {
            updateTarget(target)
            target.id
        }
        deleteValuesForTarget(targetId)
        insertValues(values.map { it.copy(targetId = targetId) })
        return targetId
    }
}

@Dao
interface FollowUpDao {
    @Query("SELECT * FROM follow_ups ORDER BY followUpDate DESC, followUpTime DESC, createdAt DESC")
    fun observeAll(): Flow<List<FollowUpEntity>>

    @Query("SELECT * FROM follow_ups WHERE cspId = :cspId ORDER BY followUpDate DESC, followUpTime DESC")
    fun observeByCsp(cspId: String): Flow<List<FollowUpEntity>>

    @Query("SELECT * FROM follow_ups ORDER BY followUpDate DESC, followUpTime DESC")
    suspend fun getAll(): List<FollowUpEntity>

    @Query("SELECT * FROM follow_ups WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): FollowUpEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(followUp: FollowUpEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<FollowUpEntity>)

    @Query("UPDATE follow_ups SET status = :status, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM follow_ups WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE follow_ups SET quickRemark = :newLabel, updatedAt = :updatedAt WHERE quickRemark = :oldLabel")
    suspend fun renameQuickRemarkReferences(oldLabel: String, newLabel: String, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM follow_ups")
    suspend fun clearAll()

    // Quick Remarks
    @Query("SELECT * FROM follow_up_quick_remarks ORDER BY sortOrder ASC")
    fun observeQuickRemarks(): Flow<List<FollowUpQuickRemarkEntity>>

    @Query("SELECT * FROM follow_up_quick_remarks WHERE isEnabled = 1 ORDER BY sortOrder ASC")
    fun observeEnabledQuickRemarks(): Flow<List<FollowUpQuickRemarkEntity>>

    @Query("SELECT * FROM follow_up_quick_remarks ORDER BY sortOrder ASC")
    suspend fun getAllQuickRemarks(): List<FollowUpQuickRemarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuickRemark(remark: FollowUpQuickRemarkEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllQuickRemarks(remarks: List<FollowUpQuickRemarkEntity>)

    @Query("DELETE FROM follow_up_quick_remarks WHERE id = :id")
    suspend fun deleteQuickRemark(id: Long)

    @Query("DELETE FROM follow_up_quick_remarks")
    suspend fun clearQuickRemarks()
}

@Dao
interface SettingsAndCommsDao {
    // WhatsApp Templates
    @Query("SELECT * FROM whatsapp_templates ORDER BY id ASC")
    fun observeWhatsAppTemplates(): Flow<List<WhatsAppTemplateEntity>>

    @Query("SELECT * FROM whatsapp_templates WHERE isEnabled = 1 ORDER BY id ASC")
    fun observeEnabledWhatsAppTemplates(): Flow<List<WhatsAppTemplateEntity>>

    @Query("SELECT * FROM whatsapp_templates ORDER BY id ASC")
    suspend fun getAllWhatsAppTemplates(): List<WhatsAppTemplateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWhatsAppTemplate(template: WhatsAppTemplateEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllWhatsAppTemplates(templates: List<WhatsAppTemplateEntity>)

    @Query("DELETE FROM whatsapp_templates WHERE id = :id")
    suspend fun deleteWhatsAppTemplate(id: Long)

    @Query("DELETE FROM whatsapp_templates")
    suspend fun clearWhatsAppTemplates()

    // App Settings
    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    fun observeAppSettings(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    suspend fun getAppSettings(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppSettings(settings: AppSettingsEntity)

    // Notification Settings
    @Query("SELECT * FROM notification_settings WHERE id = 1 LIMIT 1")
    fun observeNotificationSettings(): Flow<NotificationSettingsEntity?>

    @Query("SELECT * FROM notification_settings WHERE id = 1 LIMIT 1")
    suspend fun getNotificationSettings(): NotificationSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNotificationSettings(settings: NotificationSettingsEntity)

    // Activity Logs
    @Query("SELECT * FROM activity_logs ORDER BY createdAt DESC LIMIT 200")
    fun observeRecentLogs(): Flow<List<ActivityLogEntity>>

    @Query("SELECT * FROM activity_logs ORDER BY createdAt DESC")
    suspend fun getAllLogs(): List<ActivityLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: ActivityLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllLogs(logs: List<ActivityLogEntity>)

    @Query("DELETE FROM activity_logs")
    suspend fun clearLogs()

    // Backup Metadata
    @Query("SELECT * FROM backup_metadata ORDER BY createdAt DESC")
    fun observeBackupHistory(): Flow<List<BackupMetadataEntity>>

    @Query("SELECT * FROM backup_metadata ORDER BY createdAt DESC")
    suspend fun getAllBackupMetadata(): List<BackupMetadataEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBackupMetadata(meta: BackupMetadataEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllBackupMetadata(metas: List<BackupMetadataEntity>)

    @Query("DELETE FROM backup_metadata")
    suspend fun clearBackupMetadata()
}

@Dao
interface ExcelReportPresetDao {
    @Query("SELECT * FROM excel_report_presets ORDER BY updatedAt DESC, id DESC")
    fun observeAll(): Flow<List<ExcelReportPresetEntity>>

    @Query("SELECT * FROM excel_report_presets ORDER BY updatedAt DESC, id DESC")
    suspend fun getAll(): List<ExcelReportPresetEntity>

    @Query("SELECT * FROM excel_report_presets WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ExcelReportPresetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(preset: ExcelReportPresetEntity): Long

    @Query("DELETE FROM excel_report_presets WHERE id = :id")
    suspend fun deleteById(id: Long)
}
