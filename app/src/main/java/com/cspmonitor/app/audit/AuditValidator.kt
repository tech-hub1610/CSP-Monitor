package com.cspmonitor.app.audit

import java.time.LocalDate

/**
 * Validates a draft against the CSP audit form rules. Drafts save freely;
 * this validator only gates final submission.
 */
object AuditValidator {

    private val mainKoRemarksPairs = listOf(
        "kyc" to "kyc_remarks",
        "aadhaar_card" to "aadhaar_card_remarks",
        "voter_card" to "voter_card_remarks",
        "pan_card" to "pan_card_remarks",
        "qualification_cert" to "qualification_cert_remarks",
        "agreement" to "agreement_remarks",
        "pcc" to "pcc_remarks",
        "room_rent" to "room_rent_remarks",
        "trade_license" to "trade_remarks",
        "insurance" to "insurance_remarks",
        "iibf" to "iibf_remarks",
        "iibf_score_sheet" to "iibf_score_sheet_remarks"
    )

    private val equipmentKeys = listOf(
        "terminal",
        "printer",
        "biometric_device",
        "internet_connection",
        "speaker",
        "cctv",
        "fake_note_detector",
        "atm",
        "inverter",
        "passbook",
        "antivirus"
    )

    private val signageRemarksPairs = listOf(
        "csp_signage" to "csp_signage_remarks",
        "service_charges" to "service_charges_remarks",
        "do_dont" to "do_dont_remarks",
        "rupay" to "rupay_remarks",
        "working_hours" to "working_hours_remarks",
        "bcp_banner" to "bcp_banner_remarks",
        "link_branch_banner" to "link_branch_banner_remarks",
        "sss" to "sss_remarks",
        "apy_banner" to "apy_banner_remarks",
        "products" to "products_remarks",
        "aadhaar_link" to "aadhaar_link_remarks",
        "tollfree_contact_banner" to "tollfree_contact_banner_remarks",
        "bc_appointment_letter" to "bc_appointment_letter_remarks",
        "bc_certificate" to "bc_certificate_remarks"
    )

    fun validate(
        sections: Map<String, AuditSectionState>,
        operators: List<AuditOperatorRef>,
        evidenceCounts: Map<String, Int> = emptyMap(),
        evidenceFieldCounts: Map<String, Int> = emptyMap(),
        policy: AuditPolicy = AuditPolicy.DEFAULT,
        rules: AuditRiskRules = AuditRiskRules()
    ): AuditValidationResult {
        val issues = mutableListOf<AuditValidationIssue>()

        AuditSchema.sections.sortedBy { it.sortOrder }.forEach { spec ->
            val state = sections[spec.code] ?: AuditSectionState()

            spec.fields.forEach { field ->
                validateValue(issues, spec, field.key, field.type, field.options, state.answers[field.key])
            }
            AuditProgress.requiredKeys(spec, operators).forEach { key ->
                // The pre-audit gate has its own clearer message below.
                if (spec.code == AuditSectionCodes.VISIT && key == "csp_opened") return@forEach
                if (state.answers[key].isNullOrBlank()) {
                    issues += AuditValidationIssue(
                        spec.code,
                        spec.title,
                        key,
                        "${fieldLabel(spec, key)} is required"
                    )
                }
            }

            when (spec.code) {
                AuditSectionCodes.VISIT -> {
                    val opened = state.answers["csp_opened"].orEmpty()
                    val remarks = state.answers["csp_opening_remarks"].orEmpty()
                    when (opened) {
                        "NO" -> {
                            if (remarks.isBlank()) {
                                issues += AuditValidationIssue(
                                    spec.code,
                                    spec.title,
                                    "csp_opening_remarks",
                                    "Remarks are mandatory when the CSP is closed"
                                )
                            }
                        }
                        "YES" -> {
                            val selfieCount = evidenceFieldCounts["${spec.code}:selfie"] ?: 0
                            if (selfieCount < 1) {
                                issues += AuditValidationIssue(
                                    spec.code,
                                    spec.title,
                                    "selfie",
                                    "Capture the auditor selfie because the CSP is open"
                                )
                            }
                        }
                        else -> {
                            issues += AuditValidationIssue(
                                spec.code,
                                spec.title,
                                "csp_opened",
                                "Select whether the CSP was open or closed"
                            )
                        }
                    }
                }
                AuditSectionCodes.MAIN_KO -> mainKoRemarksPairs.forEach { (answerKey, remarksKey) ->
                    if (state.answers[answerKey] == "NO" && state.answers[remarksKey].isNullOrBlank()) {
                        issues += AuditValidationIssue(
                            spec.code,
                            spec.title,
                            remarksKey,
                            "${fieldLabel(spec, answerKey)}: remarks are mandatory when the answer is No"
                        )
                    }
                }
                AuditSectionCodes.SIGNAGE -> signageRemarksPairs.forEach { (answerKey, remarksKey) ->
                    if (state.answers[answerKey] == "NO" && state.answers[remarksKey].isNullOrBlank()) {
                        issues += AuditValidationIssue(
                            spec.code,
                            spec.title,
                            remarksKey,
                            "${fieldLabel(spec, answerKey)}: remarks are mandatory when the answer is No"
                        )
                    }
                }
                AuditSectionCodes.SUB_KO -> validateOperators(issues, spec, state, operators)
                AuditSectionCodes.EQUIPMENT -> {
                    val count = evidenceCounts[spec.code] ?: 0
                    if (count < policy.minEquipmentEvidence) {
                        issues += AuditValidationIssue(
                            spec.code,
                            spec.title,
                            "evidence",
                            "Capture at least ${policy.minEquipmentEvidence} item photos (Voice prompt, CCTV, Fake note detector, MATM or Passbook printer)"
                        )
                    }
                    equipmentKeys.forEach { key ->
                        val remarksBlank = state.answers["${key}_remarks"].isNullOrBlank()
                        val alwaysRequired = key == "atm" || key == "passbook"
                        if (alwaysRequired) {
                            if (!state.answers[key].isNullOrBlank() && remarksBlank) {
                                issues += AuditValidationIssue(
                                    spec.code,
                                    spec.title,
                                    "${key}_remarks",
                                    "${fieldLabel(spec, key)}: remarks are mandatory"
                                )
                            }
                        } else if (state.answers[key] == "NO" && remarksBlank) {
                            issues += AuditValidationIssue(
                                spec.code,
                                spec.title,
                                "${key}_remarks",
                                "${fieldLabel(spec, key)}: remarks are mandatory when the answer is No"
                            )
                        }
                    }
                }
                AuditSectionCodes.CUSTOMER -> validateFeedback(issues, spec, state)
                AuditSectionCodes.FRAUD_FLAGS -> Unit
            }
        }

        val completions = AuditProgress.evaluateAll(sections, operators)
        return AuditValidationResult(
            issues = issues,
            completions = completions,
            overallPercent = AuditProgress.overall(completions),
            risk = AuditRiskEngine.evaluate(sections, rules)
        )
    }

    private fun validateOperators(
        issues: MutableList<AuditValidationIssue>,
        spec: AuditSectionSpec,
        state: AuditSectionState,
        operators: List<AuditOperatorRef>
    ) {
        operators.filter { it.role == AuditRoles.SUB_KO }.forEach { op ->
            AuditSubKoFields.all.forEach { field ->
                val key = AuditSubKoFields.answerKey(op.slotIndex, field.key)
                validateValue(
                    issues,
                    spec,
                    key,
                    field.type,
                    emptyList(),
                    state.answers[key]
                )
            }
            AuditSubKoFields.remarksPairs.forEach { (answerField, remarksField) ->
                val answerKey = AuditSubKoFields.answerKey(op.slotIndex, answerField)
                val remarksKey = AuditSubKoFields.answerKey(op.slotIndex, remarksField)
                if (state.answers[answerKey] == "NO" && state.answers[remarksKey].isNullOrBlank()) {
                    issues += AuditValidationIssue(
                        spec.code,
                        spec.title,
                        remarksKey,
                        "Sub KO ${op.name}: ${remarksLabel(answerField)} remarks are mandatory when the answer is No"
                    )
                }
            }
        }
    }

    private fun validateFeedback(
        issues: MutableList<AuditValidationIssue>,
        spec: AuditSectionSpec,
        state: AuditSectionState
    ) {
        val records = state.records.filter { it.type == AuditRecordType.FEEDBACK }
        if (records.size > AuditFeedbackFields.MAX_ENTRIES) {
            issues += AuditValidationIssue(
                spec.code,
                spec.title,
                "feedback_count",
                "Maximum ${AuditFeedbackFields.MAX_ENTRIES} customer feedback entries are allowed"
            )
        }
        records.forEachIndexed { index, record ->
            val position = index + 1
            if (record.values[AuditFeedbackFields.CUSTOMER_NAME].isNullOrBlank()) {
                issues += AuditValidationIssue(
                    spec.code,
                    spec.title,
                    "feedback_${position}_${AuditFeedbackFields.CUSTOMER_NAME}",
                    "Customer $position: customer name is required"
                )
            }
            listOf(AuditFeedbackFields.RECEIPT, AuditFeedbackFields.EXTRA).forEach { key ->
                val value = record.values[key]
                if (value !in listOf("YES", "NO")) {
                    issues += AuditValidationIssue(
                        spec.code,
                        spec.title,
                        "feedback_${position}_$key",
                        "Customer $position: ${feedbackLabel(key)} must be Yes or No"
                    )
                }
            }
        }
    }

    private fun validateValue(
        issues: MutableList<AuditValidationIssue>,
        spec: AuditSectionSpec,
        key: String,
        type: AuditFieldType,
        options: List<Pair<String, String>>,
        value: String?
    ) {
        if (value.isNullOrBlank()) return
        val label = fieldLabel(spec, key)
        val allowed = when (type) {
            AuditFieldType.YES_NO -> listOf("YES", "NO")
            AuditFieldType.YES_NO_NA -> listOf("YES", "NO", "NA")
            AuditFieldType.PASS_FAIL_NA -> listOf("PASS", "FAIL", "NA")
            AuditFieldType.OPTIONS -> options.map { it.first }
            else -> null
        }
        if (allowed != null && value !in allowed) {
            issues += AuditValidationIssue(spec.code, spec.title, key, "Invalid value for $label")
            return
        }
        when (type) {
            AuditFieldType.NUMBER -> {
                val number = value.toLongOrNull()
                if (number == null || number < 0) {
                    issues += AuditValidationIssue(
                        spec.code,
                        spec.title,
                        key,
                        "$label must be a whole number of zero or more"
                    )
                }
            }
            AuditFieldType.DECIMAL -> {
                val amount = value.toDoubleOrNull()
                if (amount == null || amount < 0) {
                    issues += AuditValidationIssue(
                        spec.code,
                        spec.title,
                        key,
                        "$label must be an amount of zero or more"
                    )
                }
            }
            AuditFieldType.DATE -> {
                val parsed = runCatching { LocalDate.parse(value) }.isSuccess
                if (!parsed) {
                    issues += AuditValidationIssue(
                        spec.code,
                        spec.title,
                        key,
                        "$label must be a valid date (YYYY-MM-DD)"
                    )
                }
            }
            else -> Unit
        }
    }

    private fun fieldLabel(spec: AuditSectionSpec, key: String): String =
        spec.fields.firstOrNull { it.key == key }?.label
            ?: operatorFieldLabel(key)
            ?: key

    private fun operatorFieldLabel(key: String): String? {
        val field = AuditSubKoFields.all
            .sortedByDescending { it.key.length }
            .firstOrNull { key.endsWith("_${it.key}") }
            ?: return null
        return "Sub KO ${field.label}"
    }

    private fun remarksLabel(answerField: String): String = when (answerField) {
        "id_card" -> "ID card"
        "dressed_well" -> "proper dress"
        "kyc" -> "KYC"
        "aadhaar_card" -> "Aadhaar card"
        "voter_card" -> "Voter card"
        "pan_card" -> "PAN card"
        "qualification_cert" -> "qualification certificate"
        "appointment_letter" -> "BC appointment letter"
        "iibf" -> "IIBF certificate"
        "agreement" -> "agreement"
        "pcc" -> "PCC / PVR"
        else -> answerField
    }

    private fun feedbackLabel(key: String): String = when (key) {
        AuditFeedbackFields.RECEIPT -> "receipt provided"
        AuditFeedbackFields.EXTRA -> "extra charges taken"
        else -> key
    }
}
