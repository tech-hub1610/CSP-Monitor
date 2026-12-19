package com.cspmonitor.app.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "branches",
    indices = [Index(value = ["branchCode"], unique = true)]
)
data class BranchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val branchCode: String,
    val branchName: String,
    val region: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "csp_points",
    indices = [
        Index(value = ["branchCode"]),
        Index(value = ["isActive"])
    ]
)
data class CspPointEntity(
    @PrimaryKey val cspId: String,
    val cspName: String, // Main KO / Owner name
    val mainKoContact: String,
    val branchId: Long = 0,
    val branchName: String,
    val branchCode: String,
    val subKoAssigned: Boolean = false,
    val isActive: Boolean = true,
    val remarks: String = "",
    val bcName: String = "",
    val isDemo: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "csp_operators",
    foreignKeys = [
        ForeignKey(
            entity = CspPointEntity::class,
            parentColumns = ["cspId"],
            childColumns = ["cspId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["cspId"])]
)
data class CspOperatorEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cspId: String,
    val role: String, // MAIN_KO or SUB_KO
    val slotIndex: Int, // 0 = Main KO, 1..5 = Sub KO
    val operatorName: String,
    val contactNumber: String,
    val isActive: Boolean = true,
    val assignedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "operator_assignments",
    foreignKeys = [
        ForeignKey(
            entity = CspPointEntity::class,
            parentColumns = ["cspId"],
            childColumns = ["cspId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["cspId"]), Index(value = ["recordedAt"])]
)
data class OperatorAssignmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cspId: String,
    val operatorName: String,
    val contactNumber: String,
    val role: String,
    val slotIndex: Int,
    val action: String, // ASSIGNED, UPDATED, REPLACED, REMOVED, DEACTIVATED, REACTIVATED
    val effectiveFrom: Long,
    val effectiveTo: Long? = null,
    val remarks: String = "",
    val recordedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "report_parameters")
data class ReportParameterEntity(
    @PrimaryKey val code: String,
    val displayName: String,
    val shortName: String,
    val sortOrder: Int,
    val isEnabled: Boolean = true,
    val isSystemDefault: Boolean = false,
    val defaultTarget: Int = 0
)

@Serializable
@Entity(tableName = "report_cycles")
data class ReportCycleEntity(
    @PrimaryKey val id: String,
    val label: String,
    val scheduledTime: String, // HH:mm
    val isFinal: Boolean = false,
    val isMandatory: Boolean = true,
    val isEnabled: Boolean = true,
    val sortOrder: Int = 0,
    val isCustom: Boolean = false
)

@Serializable
@Entity(
    tableName = "daily_reports",
    foreignKeys = [
        ForeignKey(
            entity = CspPointEntity::class,
            parentColumns = ["cspId"],
            childColumns = ["cspId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["cspId", "reportDate", "cycleId"]),
        Index(value = ["reportDate"]),
        Index(value = ["status"])
    ]
)
data class DailyReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cspId: String,
    val reportDate: String, // yyyy-MM-dd
    val cycleId: String,
    val cycleLabel: String,
    val reportingMode: String = "CUMULATIVE", // CUMULATIVE or INCREMENTAL
    val status: String = "SUBMITTED", // DRAFT, SUBMITTED, PARTIAL, LATE, ZERO_REPORT
    val isZeroReport: Boolean = false,
    val isPartial: Boolean = false,
    val isLate: Boolean = false,
    val attributedOperatorName: String = "",
    val attributedRole: String = "MAIN_KO",
    val enteredBy: String = "Supervisor",
    val remarks: String = "",
    val submittedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "daily_report_values",
    primaryKeys = ["reportId", "parameterCode"],
    foreignKeys = [
        ForeignKey(
            entity = DailyReportEntity::class,
            parentColumns = ["id"],
            childColumns = ["reportId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["parameterCode"])]
)
data class DailyReportValueEntity(
    val reportId: Long,
    val parameterCode: String,
    val value: Int
)

@Serializable
@Entity(
    tableName = "report_edit_history",
    indices = [Index(value = ["reportId"]), Index(value = ["cspId"])]
)
data class ReportEditHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val reportId: Long,
    val cspId: String,
    val reportDate: String,
    val cycleLabel: String,
    val parameterCode: String,
    val originalValue: String,
    val updatedValue: String,
    val correctionReason: String,
    val editedBy: String = "Supervisor",
    val editedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "csp_targets",
    foreignKeys = [
        ForeignKey(
            entity = CspPointEntity::class,
            parentColumns = ["cspId"],
            childColumns = ["cspId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["cspId", "targetDate", "periodType"])]
)
data class CspTargetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cspId: String,
    val targetDate: String, // yyyy-MM-dd
    val periodType: String = "DAILY", // DAILY, WEEKLY, MONTHLY
    val assignmentType: String = "INDIVIDUAL", // INDIVIDUAL, SELECTED, ALL
    val remarks: String = "",
    val assignedBy: String = "Supervisor",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "target_values",
    primaryKeys = ["targetId", "parameterCode"],
    foreignKeys = [
        ForeignKey(
            entity = CspTargetEntity::class,
            parentColumns = ["id"],
            childColumns = ["targetId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class TargetValueEntity(
    val targetId: Long,
    val parameterCode: String,
    val targetValue: Int
)

@Serializable
@Entity(
    tableName = "target_history",
    indices = [Index(value = ["cspId", "targetDate"])]
)
data class TargetHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cspId: String,
    val targetDate: String,
    val parameterCode: String,
    val previousValue: Int,
    val newValue: Int,
    val assignedBy: String = "Supervisor",
    val remarks: String = "",
    val modifiedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "target_templates")
data class TargetTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val periodType: String = "DAILY",
    val valuesJson: String,
    val remarks: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "follow_ups",
    foreignKeys = [
        ForeignKey(
            entity = CspPointEntity::class,
            parentColumns = ["cspId"],
            childColumns = ["cspId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["cspId"]), Index(value = ["followUpDate"]), Index(value = ["status"])]
)
data class FollowUpEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cspId: String,
    val contactPersonName: String,
    val contactRole: String = "MAIN_KO",
    val contactNumber: String = "",
    val contactMethod: String = "PHONE", // PHONE, WHATSAPP, IN_PERSON, OTHER
    val followUpDate: String, // yyyy-MM-dd
    val followUpTime: String, // HH:mm
    val quickRemark: String,
    val detailedRemark: String = "",
    val status: String = "PENDING", // PENDING, COMPLETED, FOLLOW_UP_LATER, NOT_REACHABLE, ESCALATED
    val nextFollowUpDateTime: String? = null, // yyyy-MM-dd HH:mm
    val recordedBy: String = "Supervisor",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "follow_up_quick_remarks")
data class FollowUpQuickRemarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val isEnabled: Boolean = true,
    val sortOrder: Int = 0
)

@Serializable
@Entity(tableName = "whatsapp_templates")
data class WhatsAppTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val category: String,
    val body: String,
    val isEnabled: Boolean = true,
    val isDefault: Boolean = false
)

@Serializable
@Entity(tableName = "notification_settings")
data class NotificationSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val notificationsEnabled: Boolean = true,
    val pendingReportReminder: Boolean = true,
    val deadlineReminder: Boolean = true,
    val finalReminder: Boolean = true,
    val hourlyReminder: Boolean = true,
    val followUpReminder: Boolean = true,
    val overdueFollowUpReminder: Boolean = true,
    val targetReminder: Boolean = true,
    val backupReminder: Boolean = true,
    val reminderTime: String = "18:30",
    val finalDeadlineTime: String = "18:30",
    val soundEnabled: Boolean = true,
    val soundKey: String = "notif_chime"
)

@Serializable
@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val reportingMode: String = "CUMULATIVE", // CUMULATIVE or INCREMENTAL
    val hourlyReportingActive: Boolean = false,
    val finalDeadlineTime: String = "18:30",
    val dateFormat: String = "dd MMM yyyy",
    val pinEnabled: Boolean = false,
    val biometricEnabled: Boolean = false,
    val darkThemeEnabled: Boolean = false,
    val themePalette: String = "EMERALD_LUXE", // EMERALD_LUXE, ROYAL_SAPPHIRE, SOVEREIGN_GOLD, TEAL_HORIZON
    val displayScale: String = "STANDARD", // COMPACT, STANDARD, COMFORTABLE
    val demoDataLoaded: Boolean = false,
    val operatorDisplayName: String = "Supervisor",
    val lastQuickCycleId: String = "cycle_final",
    val lastQuickDate: String = "",
    val dailyTextReportTemplate: String = DEFAULT_DAILY_TEXT_TEMPLATE,
    val auditBcName: String = "",
    val autoLockEnabled: Boolean = true,
    val autoLockMinutes: Int = 10,
    val updateNotificationsEnabled: Boolean = true,
    val dndBypassChoice: String = "ASK"
) {
    companion object {
        const val LEGACY_DAILY_TEXT_TEMPLATE =
            "*CSP Daily Report - {Date}*\nTime: {Time}\nReceived: {Received} | Pending: {Pending}\n\n*Parameter Totals:*\n{PARAM_TOTALS}\n\n*CSP Breakdown:*\n{CSP_LIST}\n\n{NOT_REPORTED}"

        const val PREVIOUS_DAILY_TEXT_TEMPLATE =
            "Business Figure Format\n\nDated: {Date}\n\n{PARAM_TOTALS}\n\n{NOT_REPORTED}"

        const val DEFAULT_DAILY_TEXT_TEMPLATE =
            "Business Figure Format\nDated: {Date}\n\n{PARAM_TOTALS}\n\n{NOT_REPORTED}"
    }
}

@Serializable
@Entity(
    tableName = "activity_logs",
    indices = [Index(value = ["createdAt"])]
)
data class ActivityLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String,
    val title: String,
    val details: String = "",
    val actor: String = "Supervisor",
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "backup_metadata")
data class BackupMetadataEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val destinationUri: String,
    val recordSummary: String,
    val status: String = "SUCCESS",
    val createdAt: Long = System.currentTimeMillis()
)

// Composite Relation Models
data class CspWithOperators(
    @Embedded val csp: CspPointEntity,
    @Relation(
        parentColumn = "cspId",
        entityColumn = "cspId"
    )
    val operators: List<CspOperatorEntity>
)

data class DailyReportWithValues(
    @Embedded val report: DailyReportEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "reportId"
    )
    val values: List<DailyReportValueEntity>
)

data class CspTargetWithValues(
    @Embedded val target: CspTargetEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "targetId"
    )
    val values: List<TargetValueEntity>
)

@Serializable
@Entity(tableName = "excel_report_presets")
data class ExcelReportPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val fileName: String,
    val templateFilePath: String,
    val sheetName: String,
    val sheetPath: String,
    val headerRowNumber: Int,
    val cspIdColumn: String,
    val paramMappingsJson: String,
    val dateCellRef: String = "",
    val unmatchedPolicy: String = "KEEP_EXISTING",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
