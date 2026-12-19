package com.cspmonitor.app.audit

/**
 * Canonical status values for the CSP audit lifecycle. Stored as strings so
 * future review states can be introduced without a destructive migration.
 */
object AuditStatus {
    const val DRAFT = "DRAFT"
    const val SUBMITTED = "SUBMITTED"
    const val PENDING_REVIEW = "PENDING_REVIEW"
    const val APPROVED = "APPROVED"
    const val REJECTED = "REJECTED"
    const val CORRECTION_REQUESTED = "CORRECTION_REQUESTED"

    val all = listOf(DRAFT, SUBMITTED, PENDING_REVIEW, APPROVED, REJECTED, CORRECTION_REQUESTED)
    val editable = setOf(DRAFT)

    fun label(value: String): String = when (value) {
        DRAFT -> "Draft"
        SUBMITTED -> "Submitted"
        PENDING_REVIEW -> "Pending review"
        APPROVED -> "Approved"
        REJECTED -> "Rejected"
        CORRECTION_REQUESTED -> "Correction requested"
        else -> value
    }
}

object AuditReviewStatus {
    const val NOT_REVIEWED = "NOT_REVIEWED"
    const val IN_REVIEW = "IN_REVIEW"
    const val APPROVED = "APPROVED"
    const val REJECTED = "REJECTED"
    const val CORRECTION_REQUESTED = "CORRECTION_REQUESTED"
}

object AuditRiskStatus {
    const val UNASSESSED = "UNASSESSED"
    const val LOW = "LOW"
    const val MEDIUM = "MEDIUM"
    const val HIGH = "HIGH"

    fun label(value: String): String = when (value) {
        LOW -> "Low risk"
        MEDIUM -> "Medium risk"
        HIGH -> "High risk"
        else -> "Not assessed"
    }
}

object AuditSectionStatus {
    const val NOT_STARTED = "NOT_STARTED"
    const val IN_PROGRESS = "IN_PROGRESS"
    const val COMPLETE = "COMPLETE"
    const val NOT_APPLICABLE = "NOT_APPLICABLE"

    fun label(value: String): String = when (value) {
        NOT_STARTED -> "Not started"
        IN_PROGRESS -> "In progress"
        COMPLETE -> "Complete"
        NOT_APPLICABLE -> "N/A"
        else -> value
    }
}

object AuditFlagStatus {
    const val NOT_OBSERVED = "NOT_OBSERVED"
    const val OBSERVED = "OBSERVED"
    const val VERIFIED = "VERIFIED"
    const val NOT_APPLICABLE = "NA"

    val all = listOf(NOT_OBSERVED, OBSERVED, VERIFIED, NOT_APPLICABLE)
    val qualifying = setOf(OBSERVED, VERIFIED)

    fun label(value: String): String = when (value) {
        NOT_OBSERVED -> "Not observed"
        OBSERVED -> "Observed"
        VERIFIED -> "Verified finding"
        NOT_APPLICABLE -> "N/A"
        else -> "Not set"
    }
}

object AuditSeverity {
    const val LOW = "LOW"
    const val MEDIUM = "MEDIUM"
    const val HIGH = "HIGH"

    val all = listOf(LOW, MEDIUM, HIGH)
}

object AuditRecordType {
    const val FLAG = "FLAG"
    const val FEEDBACK = "FEEDBACK"
}

object AuditSectionCodes {
    const val VISIT = "S1"
    const val SIGNAGE = "S2"
    const val MAIN_KO = "S3"
    const val SUB_KO = "S4"
    const val EQUIPMENT = "S5"
    const val CASH = "S6"
    const val CUSTOMER = "S7"
    const val FRAUD_FLAGS = "S8"

    /** Legacy business-performance step. Retired from the active schema but
     *  kept so audits captured by v1.2.1 remain readable without data loss. */
    const val PERFORMANCE = "S9"
    const val EVIDENCE = "S10"

    val all = listOf(VISIT, SIGNAGE, MAIN_KO, SUB_KO, EQUIPMENT, CASH, CUSTOMER, FRAUD_FLAGS, EVIDENCE)
}

object AuditEvidenceType {
    const val PHOTO = "PHOTO"
    const val DOCUMENT = "DOCUMENT"
    const val OTHER = "OTHER"

    val all = listOf(PHOTO, DOCUMENT, OTHER)
}

object AuditActivityCategory {
    const val AUDIT = "AUDIT"
}

object AuditRoles {
    const val MAIN_KO = "MAIN_KO"
    const val SUB_KO = "SUB_KO"
}

/** Lifecycle of a finding raised from an observed audit indicator. */
object AuditFindingStatus {
    const val OPEN = "OPEN"
    const val IN_PROGRESS = "IN_PROGRESS"
    const val RESOLVED = "RESOLVED"
    const val CLOSED = "CLOSED"

    val all = listOf(OPEN, IN_PROGRESS, RESOLVED, CLOSED)
    val closing = setOf(RESOLVED, CLOSED)

    fun label(value: String): String = when (value) {
        OPEN -> "Open"
        IN_PROGRESS -> "In progress"
        RESOLVED -> "Resolved"
        CLOSED -> "Closed"
        else -> value
    }
}

object AuditFindingSeverity {
    const val LOW = "LOW"
    const val MEDIUM = "MEDIUM"
    const val HIGH = "HIGH"

    val all = listOf(LOW, MEDIUM, HIGH)

    fun label(value: String): String = when (value) {
        LOW -> "Low"
        MEDIUM -> "Medium"
        HIGH -> "High"
        else -> value
    }
}
