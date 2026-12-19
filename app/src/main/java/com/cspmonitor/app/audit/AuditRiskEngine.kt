package com.cspmonitor.app.audit

/**
 * Pure risk classification mirroring the CSP audit form:
 * S8 checked indicators count toward the threshold, and S7 entries are
 * auto-flagged when extra charges were taken or no receipt was provided.
 *
 * Flags are observations and never proof of fraud; the result only guides
 * review priority.
 */
object AuditRiskEngine {

    fun evaluate(
        sections: Map<String, AuditSectionState>,
        rules: AuditRiskRules = AuditRiskRules()
    ): AuditRiskResult {
        val fraudSection = sections[AuditSectionCodes.FRAUD_FLAGS] ?: AuditSectionState()
        val customerSection = sections[AuditSectionCodes.CUSTOMER] ?: AuditSectionState()

        val flagCount = AuditFraudFlags.all.count { flag ->
            fraudSection.answers[flag.key] == "YES"
        }

        val feedbackCount = customerSection.records.count { record ->
            record.type == AuditRecordType.FEEDBACK && (
                record.values[AuditFeedbackFields.EXTRA] == "YES" ||
                    record.values[AuditFeedbackFields.RECEIPT] == "NO"
                )
        }

        val reasons = buildList {
            if (flagCount > 0) add("$flagCount fraud/irregularity indicator(s) selected")
            if (feedbackCount > 0) add("$feedbackCount customer-feedback entr(ies) auto-flagged")
        }

        val status = when {
            flagCount >= rules.highSection8Flags -> AuditRiskStatus.HIGH
            feedbackCount >= rules.highSection7Feedback -> AuditRiskStatus.HIGH
            flagCount > 0 || feedbackCount > 0 -> AuditRiskStatus.MEDIUM
            else -> AuditRiskStatus.LOW
        }

        return AuditRiskResult(
            status = status,
            section8FlagCount = flagCount,
            section7FlagCount = feedbackCount,
            reasons = reasons
        )
    }
}
