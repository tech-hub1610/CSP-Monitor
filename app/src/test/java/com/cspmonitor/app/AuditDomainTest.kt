package com.cspmonitor.app

import com.cspmonitor.app.audit.*
import com.cspmonitor.app.utils.ReportDownloads
import org.junit.Assert.*
import org.junit.Test

class AuditDomainTest {

    private fun answerFor(type: AuditFieldType, options: List<Pair<String, String>> = emptyList()): String =
        when (type) {
            AuditFieldType.YES_NO, AuditFieldType.YES_NO_NA -> "YES"
            AuditFieldType.PASS_FAIL_NA -> "PASS"
            AuditFieldType.NUMBER -> "0"
            AuditFieldType.DECIMAL -> "0"
            AuditFieldType.OPTIONS -> options.firstOrNull()?.first.orEmpty()
            AuditFieldType.TEXT -> "ok"
            AuditFieldType.DATE -> "2027-01-01"
        }

    private fun operatorsFor(count: Int): List<AuditOperatorRef> = (1..count).map { index ->
        AuditOperatorRef(
            id = index.toLong(),
            sourceOperatorId = index.toLong(),
            role = AuditRoles.SUB_KO,
            slotIndex = index,
            name = "Sub $index",
            contact = "980000000$index"
        )
    }

    private fun completeStates(
        subKoCount: Int = 0,
        selectedFlags: Set<String> = emptySet(),
        feedback: List<AuditRecord> = emptyList()
    ): Map<String, AuditSectionState> {
        val operators = operatorsFor(subKoCount)
        return AuditSchema.sections.associate { spec ->
            val answers = mutableMapOf<String, String>()
            when (spec.code) {
                AuditSectionCodes.VISIT -> answers.putAll(
                    mapOf(
                        "shop_ownership" to "OWNED",
                        "daily_footfall" to "0",
                        "internet_type" to "BROADBAND",
                        "connectivity" to "GOOD",
                        "power_backup" to "UPS",
                        "csp_opened" to "YES"
                    )
                )
                AuditSectionCodes.EQUIPMENT -> answers.putAll(
                    mapOf(
                        "atm_remarks" to "MATM checked",
                        "passbook_remarks" to "Passbook printer checked"
                    )
                )
                AuditSectionCodes.FRAUD_FLAGS -> AuditFraudFlags.all.forEach {
                    answers[it.key] = if (it.key in selectedFlags) "YES" else "NO"
                }
                else -> Unit
            }
            spec.fields.filter { it.required }.forEach { field ->
                answers[field.key] = answerFor(field.type, field.options)
            }
            if (spec.code == AuditSectionCodes.SUB_KO) {
                operators.forEach { op ->
                    AuditSubKoFields.required.forEach { field ->
                        answers[AuditSubKoFields.answerKey(op.slotIndex, field.key)] = answerFor(field.type)
                    }
                }
            }
            spec.code to AuditSectionState(
                answers = answers,
                records = if (spec.code == AuditSectionCodes.CUSTOMER) feedback else emptyList()
            )
        }
    }

    @Test
    fun riskEngine_matchesWebappThresholds() {
        val low = AuditRiskEngine.evaluate(completeStates())
        assertEquals(AuditRiskStatus.LOW, low.status)
        assertEquals(0, low.section8FlagCount)

        val medium = AuditRiskEngine.evaluate(
            completeStates(selectedFlags = setOf(AuditFraudFlags.all.first().key))
        )
        assertEquals(AuditRiskStatus.MEDIUM, medium.status)
        assertEquals(1, medium.section8FlagCount)

        val high = AuditRiskEngine.evaluate(
            completeStates(selectedFlags = AuditFraudFlags.all.take(3).map { it.key }.toSet())
        )
        assertEquals(AuditRiskStatus.HIGH, high.status)
        assertEquals(3, high.section8FlagCount)

        val highFeedback = AuditRiskEngine.evaluate(
            completeStates(
                feedback = (1..2).map { index ->
                    AuditRecord(
                        id = "f$index",
                        type = AuditRecordType.FEEDBACK,
                        values = mapOf(AuditFeedbackFields.EXTRA to "YES")
                    )
                }
            )
        )
        assertEquals(AuditRiskStatus.HIGH, highFeedback.status)
        assertEquals(2, highFeedback.section7FlagCount)

        val receiptFlagged = AuditRiskEngine.evaluate(
            completeStates(
                feedback = listOf(
                    AuditRecord(
                        id = "f1",
                        type = AuditRecordType.FEEDBACK,
                        values = mapOf(
                            AuditFeedbackFields.RECEIPT to "NO",
                            AuditFeedbackFields.EXTRA to "NO"
                        )
                    )
                )
            )
        )
        assertEquals(AuditRiskStatus.MEDIUM, receiptFlagged.status)
        assertEquals(1, receiptFlagged.section7FlagCount)
    }

    @Test
    fun progress_supportsZeroOneAndManySubKos() {
        val spec = AuditSchema.section(AuditSectionCodes.SUB_KO)!!
        val none = AuditProgress.evaluate(spec, AuditSectionState(), emptyList())
        assertEquals(AuditSectionStatus.NOT_APPLICABLE, none.status)
        assertEquals(100, none.percent)

        val one = operatorsFor(1).first()
        val oneEmpty = AuditProgress.evaluate(spec, AuditSectionState(), listOf(one))
        assertEquals(AuditSectionStatus.NOT_STARTED, oneEmpty.status)
        assertEquals(AuditSubKoFields.required.size, oneEmpty.required)

        val oneFilled = AuditSectionState(
            answers = AuditSubKoFields.required.associate {
                AuditSubKoFields.answerKey(one.slotIndex, it.key) to answerFor(it.type)
            }
        )
        assertEquals(100, AuditProgress.evaluate(spec, oneFilled, listOf(one)).percent)

        val many = operatorsFor(5)
        val expected = AuditSubKoFields.required.size * 5
        assertEquals(expected, AuditProgress.requiredKeys(spec, many).size)
        assertEquals(expected, AuditProgress.evaluate(spec, AuditSectionState(), many).required)
    }

    @Test
    fun validator_acceptsCompleteAudit_andRequiresWebEvidence() {
        val states = completeStates(subKoCount = 2)
        val operators = operatorsFor(2)
        val withoutEvidence = AuditValidator.validate(states, operators)
        assertFalse(withoutEvidence.isValid)
        assertTrue(withoutEvidence.issues.any { it.sectionCode == AuditSectionCodes.VISIT })
        assertTrue(withoutEvidence.issues.any { it.sectionCode == AuditSectionCodes.EQUIPMENT })

        val partialEvidence = AuditValidator.validate(
            states,
            operators,
            evidenceCounts = mapOf(AuditSectionCodes.VISIT to 1),
            evidenceFieldCounts = mapOf("${AuditSectionCodes.VISIT}:selfie" to 1)
        )
        assertFalse(partialEvidence.isValid)
        assertTrue(partialEvidence.issues.any { it.sectionCode == AuditSectionCodes.EQUIPMENT })

        val withEvidence = AuditValidator.validate(
            states,
            operators,
            evidenceCounts = mapOf(AuditSectionCodes.VISIT to 1, AuditSectionCodes.EQUIPMENT to 3),
            evidenceFieldCounts = mapOf("${AuditSectionCodes.VISIT}:selfie" to 1)
        )
        assertTrue(withEvidence.issues.toString(), withEvidence.isValid)
        assertEquals(100, withEvidence.overallPercent)
        assertEquals(AuditRiskStatus.LOW, withEvidence.risk.status)
    }

    @Test
    fun validator_requiresRemarksWhenAnswerIsNo() {
        val states = completeStates().toMutableMap()

        val mainKo = states.getValue(AuditSectionCodes.MAIN_KO)
        states[AuditSectionCodes.MAIN_KO] = mainKo.copy(
            answers = mainKo.answers + mapOf("kyc" to "NO", "kyc_remarks" to "")
        )
        val mainIssue = AuditValidator.validate(
            states,
            emptyList(),
            evidenceCounts = mapOf(AuditSectionCodes.VISIT to 1, AuditSectionCodes.EQUIPMENT to 3),
            evidenceFieldCounts = mapOf("${AuditSectionCodes.VISIT}:selfie" to 1)
        )
        assertTrue(mainIssue.issues.any { it.fieldKey == "kyc_remarks" })

        val equipment = states.getValue(AuditSectionCodes.EQUIPMENT)
        states[AuditSectionCodes.EQUIPMENT] = equipment.copy(
            answers = equipment.answers + mapOf("cctv" to "NO", "cctv_remarks" to "")
        )
        val equipmentIssue = AuditValidator.validate(
            states,
            emptyList(),
            evidenceCounts = mapOf(AuditSectionCodes.VISIT to 1, AuditSectionCodes.EQUIPMENT to 3),
            evidenceFieldCounts = mapOf("${AuditSectionCodes.VISIT}:selfie" to 1)
        )
        assertTrue(equipmentIssue.issues.any { it.fieldKey == "cctv_remarks" })

        val subStates = completeStates(subKoCount = 1)
        val sub = subStates.getValue(AuditSectionCodes.SUB_KO)
        val key = AuditSubKoFields.answerKey(1, AuditSubKoFields.KYC)
        val remarksKey = AuditSubKoFields.answerKey(1, AuditSubKoFields.KYC_REMARKS)
        val subResult = AuditValidator.validate(
            subStates + (AuditSectionCodes.SUB_KO to sub.copy(answers = sub.answers + (key to "NO"))),
            operatorsFor(1),
            evidenceCounts = mapOf(AuditSectionCodes.VISIT to 1, AuditSectionCodes.EQUIPMENT to 3),
            evidenceFieldCounts = mapOf("${AuditSectionCodes.VISIT}:selfie" to 1)
        )
        assertTrue(subResult.issues.any { it.fieldKey == remarksKey })
    }

    @Test
    fun validator_checksFeedbackEntries() {
        val states = completeStates(
            feedback = listOf(
                AuditRecord(
                    id = "f1",
                    type = AuditRecordType.FEEDBACK,
                    values = mapOf(
                        AuditFeedbackFields.CUSTOMER_NAME to "",
                        AuditFeedbackFields.RECEIPT to "MAYBE",
                        AuditFeedbackFields.EXTRA to "NO"
                    )
                )
            )
        )
        val result = AuditValidator.validate(
            states,
            emptyList(),
            evidenceCounts = mapOf(AuditSectionCodes.VISIT to 1, AuditSectionCodes.EQUIPMENT to 3),
            evidenceFieldCounts = mapOf("${AuditSectionCodes.VISIT}:selfie" to 1)
        )
        assertTrue(result.issues.any { it.sectionCode == AuditSectionCodes.CUSTOMER })
        assertEquals(2, result.issues.count { it.sectionCode == AuditSectionCodes.CUSTOMER })
    }

    @Test
    fun validator_rejectsNegativeAndInvalidNumbers() {
        val states = completeStates().toMutableMap()
        val visit = states.getValue(AuditSectionCodes.VISIT)
        states[AuditSectionCodes.VISIT] = visit.copy(
            answers = visit.answers + ("daily_footfall" to "-2")
        )
        val result = AuditValidator.validate(
            states,
            emptyList(),
            evidenceCounts = mapOf(AuditSectionCodes.VISIT to 1, AuditSectionCodes.EQUIPMENT to 3),
            evidenceFieldCounts = mapOf("${AuditSectionCodes.VISIT}:selfie" to 1)
        )
        assertTrue(result.issues.any { it.fieldKey == "daily_footfall" })
    }

    @Test
    fun cashSummary_matchesWebappRules() {
        val normal = AuditCash.summary(
            mapOf(
                "closing_balance" to "1000",
                "physical_cash" to "500",
                "cash_received" to "1000",
                "cash_paid" to "1000"
            )
        )
        assertEquals(1500.0, normal.totalRolling, 0.001)
        assertEquals(AuditCash.NORMAL, normal.status)

        val redFlag = AuditCash.summary(
            mapOf(
                "closing_balance" to "1000",
                "physical_cash" to "500",
                "cash_received" to "2000",
                "cash_paid" to "1000"
            )
        )
        assertEquals(AuditCash.RED_FLAG, redFlag.status)
        assertEquals(500.0, redFlag.receivedExcess, 0.001)
        assertEquals(0.0, redFlag.paidExcess, 0.001)
        assertEquals(500.0, redFlag.discrepancy, 0.001)
        assertEquals(1000.0, redFlag.netDifference, 0.001)

        val fraud = AuditCash.summary(
            mapOf(
                "closing_balance" to "1000",
                "physical_cash" to "500",
                "cash_received" to "2000",
                "cash_paid" to "2000"
            )
        )
        assertEquals(AuditCash.FRAUD_ACTIVITY, fraud.status)
        assertEquals(1000.0, fraud.discrepancy, 0.001)
    }

    @Test
    fun sectionState_jsonRoundTripIsStable() {
        val state = AuditSectionState(
            answers = mapOf("shop_ownership" to "OWNED"),
            remarks = "Visited with branch manager",
            records = listOf(
                AuditRecord(
                    id = "f1",
                    type = AuditRecordType.FEEDBACK,
                    values = mapOf(AuditFeedbackFields.EXTRA to "NO")
                )
            )
        )
        val decoded = AuditJson.decodeSection(AuditJson.encodeSection(state))
        assertEquals(state, decoded)
        assertEquals(AuditSectionState(), AuditJson.decodeSection("not-json"))
    }

    @Test
    fun reportFileName_includesCspIdAndStaysFileSafe() {
        val name = ReportDownloads.reportFileName("CSP-001", "AUD-0007")
        assertTrue(name.startsWith("CSP-Audit_CSP-001_AUD-0007"))
        assertTrue(name.endsWith(".pdf"))
        assertFalse(name.contains("/"))
        assertFalse(name.contains(":"))

        val xlsxName = ReportDownloads.reportFileName("CSP-001", "AUD-0007", "xlsx")
        assertTrue(xlsxName.startsWith("CSP-Audit_CSP-001_AUD-0007"))
        assertTrue(xlsxName.endsWith(".xlsx"))

        assertEquals("plan.pdf", ReportDownloads.sanitizeFileName("plan"))
        assertEquals("a-b-c.pdf", ReportDownloads.sanitizeFileName("a/b:c"))
        assertTrue(ReportDownloads.reportFileName("", "").endsWith(".pdf"))
    }

    @Test
    fun cashSection_excludesLessDepositsField() {
        val cashSpec = AuditSchema.section(AuditSectionCodes.CASH)!!
        assertTrue(cashSpec.fields.none { it.key == "less_deposits" })
    }

    @Test
    fun auditSchema_includesSheetOptionsAcrossSections() {
        val visitKeys = AuditSchema.section(AuditSectionCodes.VISIT)!!.fields.map { it.key }.toSet()
        assertTrue("csp_address" in visitKeys)

        val signageKeys = AuditSchema.section(AuditSectionCodes.SIGNAGE)!!.fields.map { it.key }.toSet()
        assertTrue(
            listOf(
                "working_hours", "bcp_banner", "link_branch_banner", "apy_banner",
                "tollfree_contact_banner", "bc_appointment_letter", "bc_certificate"
            ).all { it in signageKeys }
        )

        val mainKoKeys = AuditSchema.section(AuditSectionCodes.MAIN_KO)!!.fields.map { it.key }.toSet()
        assertTrue(
            listOf(
                "aadhaar_card", "voter_card", "pan_card",
                "qualification_cert", "iibf_score_sheet"
            ).all { it in mainKoKeys }
        )
        assertFalse("ko_sub_ko_agreement" in mainKoKeys)

        val cashOrdered = AuditSchema.section(AuditSectionCodes.CASH)!!.fields.map { it.key }
        assertEquals(
            listOf(
                "opening_cash", "cash_received", "cash_paid",
                "closing_balance", "physical_cash", "current_account_balance"
            ),
            cashOrdered.take(6)
        )
        assertEquals(
            listOf(
                "txn_account_opening_count", "txn_account_opening_amount",
                "txn_cash_deposit_count", "txn_cash_deposit_amount",
                "txn_cash_withdrawal_count", "txn_cash_withdrawal_amount"
            ),
            cashOrdered.drop(6).take(6)
        )

        val subKoKeys = AuditSubKoFields.all.map { it.key }.toSet()
        assertTrue(
            listOf(
                AuditSubKoFields.AADHAAR_CARD,
                AuditSubKoFields.VOTER_CARD,
                AuditSubKoFields.PAN_CARD,
                AuditSubKoFields.QUALIFICATION,
                AuditSubKoFields.APPOINTMENT_LETTER,
                AuditSubKoFields.IIBF,
                AuditSubKoFields.DRESSED_WELL
            ).all { it in subKoKeys }
        )

        val equipKeys = AuditSchema.section(AuditSectionCodes.EQUIPMENT)!!.fields.map { it.key }.toSet()
        assertTrue(
            listOf(
                "terminal", "printer", "biometric_device",
                "internet_connection", "fake_note_detector", "antivirus"
            ).all { it in equipKeys }
        )

        val cashKeys = AuditSchema.section(AuditSectionCodes.CASH)!!.fields.map { it.key }.toSet()
        assertTrue(
            listOf(
                "txn_account_opening_count", "txn_account_opening_amount",
                "txn_cash_deposit_count", "txn_cash_deposit_amount",
                "txn_cash_withdrawal_count", "txn_cash_withdrawal_amount"
            ).all { it in cashKeys }
        )

        val fraudKeys = AuditFraudFlags.all.map { it.key }.toSet()
        assertTrue(
            listOf(
                "extra_computer", "less_payment", "same_day_cash_not_paid",
                "other_payment_app_matm", "fake_fdr", "handwritten_slip", "voice_prompt_not_working"
            ).all { it in fraudKeys }
        )
        assertTrue(fraudKeys.all { key -> AuditSchema.section(AuditSectionCodes.FRAUD_FLAGS)!!.fields.any { it.key == key } })
    }
}
