package com.cspmonitor.app.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.cspmonitor.app.audit.AuditReviewStatus
import com.cspmonitor.app.audit.AuditRiskStatus
import com.cspmonitor.app.audit.AuditSectionStatus
import com.cspmonitor.app.audit.AuditStatus
import kotlinx.serialization.Serializable

/**
 * Audit rows reference [CspPointEntity.cspId] as an indexed value, not a
 * foreign key. Deleting or editing a CSP must never cascade away audit history;
 * the JSON snapshots preserve the inspected state instead.
 */
@Serializable
@Entity(
    tableName = "audits",
    indices = [
        Index(value = ["cspId"]),
        Index(value = ["status"]),
        Index(value = ["auditDate"]),
        Index(value = ["auditCode"], unique = true)
    ]
)
data class AuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val auditCode: String,
    val cspId: String,
    val auditDate: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val inspectorName: String = "",
    val inspectorUserId: String? = null,
    val status: String = AuditStatus.DRAFT,
    val completionPercent: Int = 0,
    val riskStatus: String = AuditRiskStatus.UNASSESSED,
    val submittedAt: Long? = null,
    val reviewStatus: String = AuditReviewStatus.NOT_REVIEWED,
    val remarks: String = "",
    val adminRemarks: String = "",
    val reviewedBy: String = "",
    val reviewedAt: Long? = null,
    val revisionNumber: Int = 1,
    val cspSnapshotJson: String = "",
    val mainKoSnapshotJson: String = "",
    val subKosSnapshotJson: String = "[]",
    val operatorsSnapshotJson: String = "[]",
    val visitTimestamp: Long? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationText: String = ""
)

@Serializable
@Entity(
    tableName = "audit_sections",
    foreignKeys = [
        ForeignKey(
            entity = AuditEntity::class,
            parentColumns = ["id"],
            childColumns = ["auditId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["auditId"]),
        Index(value = ["auditId", "sectionCode"], unique = true),
        Index(value = ["sectionCode"])
    ]
)
data class AuditSectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val auditId: Long,
    val sectionCode: String,
    val sectionTitle: String,
    val sortOrder: Int,
    val status: String = AuditSectionStatus.NOT_STARTED,
    val completionPercent: Int = 0,
    val dataJson: String = "{}",
    val remarks: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "audit_evidence",
    foreignKeys = [
        ForeignKey(
            entity = AuditEntity::class,
            parentColumns = ["id"],
            childColumns = ["auditId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["auditId"]),
        Index(value = ["auditId", "sectionCode"]),
        Index(value = ["remoteId"])
    ]
)
data class AuditEvidenceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val remoteId: String = "",
    val auditId: Long,
    val sectionCode: String,
    val fieldKey: String = "",
    val evidenceType: String = "DOCUMENT",
    val uri: String,
    val displayName: String = "",
    val description: String = "",
    val capturedAt: Long = System.currentTimeMillis(),
    val metadataJson: String = "{}"
)

/**
 * Snapshot of the operators attached to the CSP when the audit was created.
 * Section 4 verification is stored against [id] so it stays stable even if
 * the operator assignment later changes.
 */
@Serializable
@Entity(
    tableName = "audit_operators",
    foreignKeys = [
        ForeignKey(
            entity = AuditEntity::class,
            parentColumns = ["id"],
            childColumns = ["auditId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["auditId"]),
        Index(value = ["auditId", "role", "slotIndex"], unique = true)
    ]
)
data class AuditOperatorEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val auditId: Long,
    val sourceOperatorId: Long? = null,
    val role: String,
    val slotIndex: Int,
    val operatorName: String = "",
    val contactNumber: String = "",
    val isActiveAtAudit: Boolean = true,
    val verificationJson: String = "{}",
    val remarks: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "audit_revisions",
    foreignKeys = [
        ForeignKey(
            entity = AuditEntity::class,
            parentColumns = ["id"],
            childColumns = ["auditId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["auditId"]),
        Index(value = ["auditId", "revisionNumber"], unique = true)
    ]
)
data class AuditRevisionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val auditId: Long,
    val revisionNumber: Int,
    val changeType: String,
    val snapshotJson: String = "",
    val actor: String = "",
    val reason: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

data class AuditWithSections(
    @Embedded val audit: AuditEntity,
    @Relation(parentColumn = "id", entityColumn = "auditId")
    val sections: List<AuditSectionEntity>
)

data class AuditWithDetails(
    @Embedded val audit: AuditEntity,
    @Relation(parentColumn = "id", entityColumn = "auditId")
    val sections: List<AuditSectionEntity>,
    @Relation(parentColumn = "id", entityColumn = "auditId")
    val evidence: List<AuditEvidenceEntity>,
    @Relation(parentColumn = "id", entityColumn = "auditId")
    val operators: List<AuditOperatorEntity>
)

/**
 * A finding is a reviewed audit observation that requires corrective action.
 * Indicators in S8 are observations only; a finding is raised deliberately,
 * either by an administrator or by the auditor after review.
 */
@Serializable
@Entity(
    tableName = "audit_findings",
    foreignKeys = [
        ForeignKey(
            entity = AuditEntity::class,
            parentColumns = ["id"],
            childColumns = ["auditId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["auditId"]),
        Index(value = ["cspId"]),
        Index(value = ["status"]),
        Index(value = ["auditId", "findingCode"], unique = true)
    ]
)
data class AuditFindingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val auditId: Long,
    val cspId: String,
    val findingCode: String,
    val sectionCode: String = "",
    val sourceKey: String = "",
    val title: String,
    val description: String = "",
    val severity: String = com.cspmonitor.app.audit.AuditFindingSeverity.MEDIUM,
    val status: String = com.cspmonitor.app.audit.AuditFindingStatus.OPEN,
    val assignedTo: String = "",
    val dueDate: String = "",
    val openedBy: String = "",
    val openedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val closedAt: Long? = null,
    val closureRemarks: String = ""
)

/** Append-only trail of corrective actions and status changes for a finding. */
@Serializable
@Entity(
    tableName = "audit_finding_actions",
    foreignKeys = [
        ForeignKey(
            entity = AuditFindingEntity::class,
            parentColumns = ["id"],
            childColumns = ["findingId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["findingId"]),
        Index(value = ["createdAt"]),
        Index(value = ["remoteId"])
    ]
)
data class AuditFindingActionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val remoteId: String = "",
    val findingId: Long,
    val action: String,
    val status: String = "",
    val remarks: String = "",
    val actor: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
