package com.cspmonitor.app.audit

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Persisted JSON payload for one audit section. */
@Serializable
data class AuditSectionState(
    val answers: Map<String, String> = emptyMap(),
    val remarks: String = "",
    val records: List<AuditRecord> = emptyList()
)

/**
 * Repeatable data inside a section. Used by customer feedback records (S7)
 * and fraud/irregularity flags (S8).
 */
@Serializable
data class AuditRecord(
    val id: String = "",
    val type: String = "",
    val values: Map<String, String> = emptyMap()
)

/** Lightweight reference to an operator captured for this audit. */
data class AuditOperatorRef(
    val id: Long,
    val sourceOperatorId: Long?,
    val role: String,
    val slotIndex: Int,
    val name: String,
    val contact: String
)

data class AuditOperatorSnapshot(
    val sourceOperatorId: Long?,
    val role: String,
    val slotIndex: Int,
    val operatorName: String,
    val contactNumber: String,
    val isActive: Boolean
)

data class AuditCspSnapshot(
    val cspId: String,
    val cspName: String,
    val branchName: String,
    val branchCode: String,
    val mainKoContact: String,
    val operatorCount: Int
)

object AuditJson {
    val codec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    fun decodeSection(raw: String?): AuditSectionState {
        if (raw.isNullOrBlank()) return AuditSectionState()
        return runCatching { codec.decodeFromString<AuditSectionState>(raw) }
            .getOrElse { AuditSectionState() }
    }

    fun encodeSection(state: AuditSectionState): String =
        codec.encodeToString(AuditSectionState.serializer(), state)
}

/** Progress of a single section, computed without touching the database. */
data class AuditSectionCompletion(
    val code: String,
    val title: String,
    val status: String,
    val answered: Int,
    val required: Int,
    val percent: Int
)

data class AuditRiskResult(
    val status: String,
    val section8FlagCount: Int,
    val section7FlagCount: Int,
    val reasons: List<String>
)

/** Configurable thresholds keep risk rules out of the UI and easy to revise. */
data class AuditRiskRules(
    val highSection8Flags: Int = 3,
    val highSection7Feedback: Int = 2
)

/** Submission policy knobs, also kept free of Android dependencies. */
data class AuditPolicy(
    val minVisitEvidence: Int = 1,
    val minEquipmentEvidence: Int = 3
) {
    companion object {
        val DEFAULT = AuditPolicy()
    }
}

data class AuditValidationIssue(
    val sectionCode: String,
    val sectionTitle: String,
    val fieldKey: String?,
    val message: String
)

data class AuditValidationResult(
    val issues: List<AuditValidationIssue>,
    val completions: List<AuditSectionCompletion>,
    val overallPercent: Int,
    val risk: AuditRiskResult
) {
    val isValid: Boolean get() = issues.isEmpty()
}

@Serializable
data class AuditRevisionSnapshot(
    val auditCode: String,
    val status: String,
    val submittedAt: Long? = null,
    val sections: Map<String, AuditSectionState> = emptyMap()
)
