package com.cspmonitor.app.audit

import com.cspmonitor.app.data.db.AuditWithDetails
import com.cspmonitor.app.data.db.CspPointEntity
import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class AuditDocumentState(val label: String) {
    EXPIRED("Expired"),
    DUE_SOON("Due soon"),
    UPCOMING("Upcoming"),
    VALID("Valid")
}

data class AuditDocumentExpiry(
    val cspId: String,
    val cspName: String,
    val holderName: String,
    val holderRole: String,
    val documentName: String,
    val expiryDate: String,
    val daysRemaining: Int,
    val state: AuditDocumentState,
    val auditDate: String,
    val auditCode: String,
    val auditId: Long = 0L
)

/**
 * Derives Main KO / Sub KO document expiries from the latest submitted audit.
 * The audit snapshot is the durable source because CSP profiles do not store
 * document expiry dates.
 */
object AuditExpiryTracker {

    private val mainKoDocuments = listOf(
        "agreement_expiry" to "Main KO agreement",
        "room_rent_expiry" to "Room rent agreement",
        "trade_expiry" to "Trade licence",
        "insurance_expiry" to "Insurance"
    )

    fun latestPerCsp(audits: List<AuditWithDetails>): List<AuditDocumentExpiry> {
        return audits
            .groupBy { it.audit.cspId }
            .mapNotNull { (_, list) ->
                list.maxWithOrNull(
                    compareBy<AuditWithDetails> { it.audit.auditDate }
                        .thenBy { it.audit.submittedAt ?: it.audit.updatedAt }
                )
            }
            .flatMap { fromDetails(it) }
            .sortedWith(compareBy<AuditDocumentExpiry> { it.daysRemaining }.thenBy { it.cspId })
    }

    fun fromDetails(details: AuditWithDetails): List<AuditDocumentExpiry> {
        val audit = details.audit
        val sections = details.sections.associate { it.sectionCode to AuditJson.decodeSection(it.dataJson) }
        val cspName = runCatching {
            AuditJson.codec.decodeFromString(CspPointEntity.serializer(), audit.cspSnapshotJson).cspName
        }.getOrDefault(audit.cspId)
        val mainKo = details.operators.firstOrNull { it.role == AuditRoles.MAIN_KO }
        val subKos = details.operators.filter { it.role == AuditRoles.SUB_KO }

        val result = mutableListOf<AuditDocumentExpiry>()
        val mainState = sections[AuditSectionCodes.MAIN_KO] ?: AuditSectionState()
        mainKoDocuments.forEach { (key, label) ->
            addIfValid(
                result,
                audit.cspId,
                cspName,
                mainKo?.operatorName?.ifBlank { cspName } ?: cspName,
                AuditRoles.MAIN_KO,
                label,
                mainState.answers[key],
                audit
            )
        }

        val subState = sections[AuditSectionCodes.SUB_KO] ?: AuditSectionState()
        subKos.forEach { op ->
            val holder = op.operatorName.ifBlank { "Sub KO ${op.slotIndex}" }
            addIfValid(
                result,
                audit.cspId,
                cspName,
                holder,
                AuditRoles.SUB_KO,
                "Sub KO agreement",
                subState.answers[AuditSubKoFields.answerKey(op.slotIndex, AuditSubKoFields.AGREEMENT_EXPIRY)],
                audit
            )
            addIfValid(
                result,
                audit.cspId,
                cspName,
                holder,
                AuditRoles.SUB_KO,
                "Sub KO PCC",
                subState.answers[AuditSubKoFields.answerKey(op.slotIndex, AuditSubKoFields.PCC_VALID)],
                audit
            )
        }
        return result
    }

    private fun addIfValid(
        result: MutableList<AuditDocumentExpiry>,
        cspId: String,
        cspName: String,
        holderName: String,
        holderRole: String,
        documentName: String,
        rawExpiry: String?,
        audit: com.cspmonitor.app.data.db.AuditEntity
    ) {
        if (rawExpiry.isNullOrBlank()) return
        val expiry = runCatching { LocalDate.parse(rawExpiry) }.getOrNull() ?: return
        val days = ChronoUnit.DAYS.between(LocalDate.now(), expiry).toInt()
        val state = when {
            days < 0 -> AuditDocumentState.EXPIRED
            days <= 30 -> AuditDocumentState.DUE_SOON
            days <= 90 -> AuditDocumentState.UPCOMING
            else -> AuditDocumentState.VALID
        }
        result += AuditDocumentExpiry(
            cspId = cspId,
            cspName = cspName,
            holderName = holderName,
            holderRole = holderRole,
            documentName = documentName,
            expiryDate = rawExpiry,
            daysRemaining = days,
            state = state,
            auditDate = audit.auditDate,
            auditCode = audit.auditCode,
            auditId = audit.id
        )
    }
}
