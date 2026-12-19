package com.cspmonitor.app

import com.cspmonitor.app.audit.*
import com.cspmonitor.app.data.db.AuditEntity
import com.cspmonitor.app.data.db.AuditOperatorEntity
import com.cspmonitor.app.data.db.AuditSectionEntity
import com.cspmonitor.app.data.db.AuditWithDetails
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AuditExpiryTrackerTest {

    private fun details(
        auditDate: String,
        mainAgreement: String,
        subAgreement: String,
        subPcc: String
    ): AuditWithDetails {
        val mainState = AuditSectionState(
            answers = mapOf("agreement_expiry" to mainAgreement)
        )
        val subState = AuditSectionState(
            answers = mapOf(
                AuditSubKoFields.answerKey(1, AuditSubKoFields.AGREEMENT_EXPIRY) to subAgreement,
                AuditSubKoFields.answerKey(1, AuditSubKoFields.PCC_VALID) to subPcc
            )
        )
        return AuditWithDetails(
            audit = AuditEntity(
                id = auditDate.hashCode().toLong(),
                auditCode = "AUD-$auditDate",
                cspId = "CSP-EXP",
                auditDate = auditDate,
                status = AuditStatus.SUBMITTED
            ),
            sections = listOf(
                AuditSectionEntity(
                    auditId = 1,
                    sectionCode = AuditSectionCodes.MAIN_KO,
                    sectionTitle = "Main KO",
                    sortOrder = 3,
                    dataJson = AuditJson.encodeSection(mainState)
                ),
                AuditSectionEntity(
                    auditId = 1,
                    sectionCode = AuditSectionCodes.SUB_KO,
                    sectionTitle = "Sub KO",
                    sortOrder = 4,
                    dataJson = AuditJson.encodeSection(subState)
                )
            ),
            evidence = emptyList(),
            operators = listOf(
                AuditOperatorEntity(
                    auditId = 1,
                    role = AuditRoles.MAIN_KO,
                    slotIndex = 0,
                    operatorName = "Main Owner"
                ),
                AuditOperatorEntity(
                    auditId = 1,
                    role = AuditRoles.SUB_KO,
                    slotIndex = 1,
                    operatorName = "Sub Owner"
                )
            )
        )
    }

    @Test
    fun latestPerCsp_usesNewestAudit_andClassifiesDocumentStates() {
        val old = details("2025-01-01", "2025-02-01", "2025-02-01", "2025-02-01")
        val latest = details("2026-11-01", "2027-06-01", "2026-12-01", "2024-12-01")

        val docs = AuditExpiryTracker.latestPerCsp(listOf(old, latest))
        assertEquals(3, docs.size)
        assertTrue(docs.all { it.auditDate == "2026-11-01" })

        val main = docs.first { it.documentName == "Main KO agreement" }
        assertEquals(AuditDocumentState.VALID, main.state)

        val subAgreement = docs.first { it.documentName == "Sub KO agreement" }
        assertEquals(AuditDocumentState.DUE_SOON, subAgreement.state)

        val subPcc = docs.first { it.documentName == "Sub KO PCC" }
        assertEquals(AuditDocumentState.EXPIRED, subPcc.state)
        assertTrue(subPcc.daysRemaining < 0)
    }

    @Test
    fun invalidDates_areSkippedWithoutCrashing() {
        val docs = AuditExpiryTracker.latestPerCsp(
            listOf(details("2026-11-01", "not-a-date", "", "2026-12-31"))
        )
        assertEquals(1, docs.size)
        assertEquals("Sub KO PCC", docs.single().documentName)
    }

    @Test
    fun expiryWindows_matchConfiguredThresholds() {
        val today = LocalDate.now()
        fun detailsAt(date: LocalDate?) = details(
            "2026-11-01",
            date?.toString().orEmpty(),
            "",
            ""
        )
        val dueSoon = AuditExpiryTracker.fromDetails(detailsAt(today.plusDays(10))).single()
        assertEquals(AuditDocumentState.DUE_SOON, dueSoon.state)
        val upcoming = AuditExpiryTracker.fromDetails(detailsAt(today.plusDays(60))).single()
        assertEquals(AuditDocumentState.UPCOMING, upcoming.state)
        val expired = AuditExpiryTracker.fromDetails(detailsAt(today.minusDays(1))).single()
        assertEquals(AuditDocumentState.EXPIRED, expired.state)
    }
}
