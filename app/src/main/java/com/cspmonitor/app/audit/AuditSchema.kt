package com.cspmonitor.app.audit

enum class AuditFieldType {
    YES_NO,
    YES_NO_NA,
    PASS_FAIL_NA,
    OPTIONS,
    TEXT,
    NUMBER,
    DECIMAL,
    DATE
}

data class AuditFieldSpec(
    val key: String,
    val label: String,
    val type: AuditFieldType,
    val required: Boolean = false,
    val hint: String = "",
    val options: List<Pair<String, String>> = emptyList()
)

data class AuditSectionSpec(
    val code: String,
    val title: String,
    val subtitle: String,
    val sortOrder: Int,
    val fields: List<AuditFieldSpec>,
    val note: String = "",
    val recordKind: String? = null
)

/**
 * Nine-step audit schema mirrored from the CSP audit form:
 * pages/new-audit.php, assets/js/audit-wizard.js and ajax/audit.php.
 */
object AuditSchema {
    val sections: List<AuditSectionSpec> = listOf(
        AuditSectionSpec(
            code = AuditSectionCodes.VISIT,
            title = "CSP information",
            subtitle = "CSP visit, address, internet, power and auditor selfie",
            sortOrder = 1,
            fields = listOf(
                AuditFieldSpec("bc_name", "BC name", AuditFieldType.TEXT),
                AuditFieldSpec("csp_address", "CSP address", AuditFieldType.TEXT),
                AuditFieldSpec(
                    "shop_ownership",
                    "Shop ownership",
                    AuditFieldType.OPTIONS,
                    required = true,
                    options = listOf(
                        "OWNED" to "Owned",
                        "RENTED" to "Rented",
                        "SHARED" to "Shared"
                    )
                ),
                AuditFieldSpec("daily_footfall", "Daily customer footfall", AuditFieldType.NUMBER),
                AuditFieldSpec(
                    "internet_type",
                    "Internet type",
                    AuditFieldType.OPTIONS,
                    required = true,
                    options = listOf(
                        "MOBILE_HOTSPOT" to "Mobile Hotspot",
                        "BROADBAND" to "Broadband Connection",
                        "AIRFIBER" to "Airfiber Connection"
                    )
                ),
                AuditFieldSpec(
                    "connectivity",
                    "Connectivity strength",
                    AuditFieldType.OPTIONS,
                    required = true,
                    options = listOf(
                        "EXCELLENT" to "Excellent",
                        "GOOD" to "Good",
                        "AVERAGE" to "Average",
                        "POOR" to "Poor"
                    )
                ),
                AuditFieldSpec(
                    "power_backup",
                    "Power backup",
                    AuditFieldType.OPTIONS,
                    required = true,
                    options = listOf(
                        "UPS" to "UPS",
                        "INVERTER" to "Inverter",
                        "NA" to "N/A"
                    )
                )
            ),
            note = "Auditor selfie and GPS are captured here. The selfie is required; GPS is best effort."
        ),
        AuditSectionSpec(
            code = AuditSectionCodes.SIGNAGE,
            title = "Banner & certificate display",
            subtitle = "Required banners, displays and certificates, photo optional",
            sortOrder = 2,
            fields = listOf(
                AuditFieldSpec("csp_signage", "CSP signage board banner", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("csp_signage_remarks", "CSP signage remarks (mandatory if No)", AuditFieldType.TEXT),
                AuditFieldSpec("service_charges", "Service charges banner", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("service_charges_remarks", "Service charges remarks (mandatory if No)", AuditFieldType.TEXT),
                AuditFieldSpec("do_dont", "Do & Don't banner", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("do_dont_remarks", "Do & Don't remarks (mandatory if No)", AuditFieldType.TEXT),
                AuditFieldSpec("rupay", "RuPay card issuance instructions banner", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("rupay_remarks", "RuPay remarks (mandatory if No)", AuditFieldType.TEXT),
                AuditFieldSpec("working_hours", "Working hour banner", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("working_hours_remarks", "Working hour remarks (mandatory if No)", AuditFieldType.TEXT),
                AuditFieldSpec("bcp_banner", "BCP display", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("bcp_banner_remarks", "BCP display remarks (mandatory if No)", AuditFieldType.TEXT),
                AuditFieldSpec("link_branch_banner", "Link branch name & number displayed", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("link_branch_banner_remarks", "Link branch display remarks (mandatory if No)", AuditFieldType.TEXT),
                AuditFieldSpec("sss", "PMJJBY & PMSBY (SSS) banner", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("sss_remarks", "PMJJBY & PMSBY remarks (mandatory if No)", AuditFieldType.TEXT),
                AuditFieldSpec("apy_banner", "APY banner", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("apy_banner_remarks", "APY banner remarks (mandatory if No)", AuditFieldType.TEXT),
                AuditFieldSpec("products", "Products & services banner", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("products_remarks", "Products remarks (mandatory if No)", AuditFieldType.TEXT),
                AuditFieldSpec("aadhaar_link", "Aadhaar & mobile linking facility banner", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("aadhaar_link_remarks", "Aadhaar link remarks (mandatory if No)", AuditFieldType.TEXT),
                AuditFieldSpec("tollfree_contact_banner", "Toll-free & contact number displayed", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("tollfree_contact_banner_remarks", "Toll-free & contact remarks (mandatory if No)", AuditFieldType.TEXT),
                AuditFieldSpec("bc_appointment_letter", "BC appointment letter (KO & Sub KO) displayed", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("bc_appointment_letter_remarks", "BC appointment letter remarks (mandatory if No)", AuditFieldType.TEXT),
                AuditFieldSpec("bc_certificate", "BC certificate displayed", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("bc_certificate_remarks", "BC certificate remarks (mandatory if No)", AuditFieldType.TEXT)
            )
        ),
        AuditSectionSpec(
            code = AuditSectionCodes.MAIN_KO,
            title = "Main KO & mandatory documents",
            subtitle = "Identity, KYC documents, qualification, agreements and expiry dates",
            sortOrder = 3,
            fields = listOf(
                AuditFieldSpec("ko_id_card", "KO wearing ID card", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("ko_dressed_well", "KO proper dress / dressed well", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("kyc", "KYC verified", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("kyc_remarks", "KYC remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("aadhaar_card", "Aadhaar card available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("aadhaar_card_remarks", "Aadhaar card remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("voter_card", "Voter card available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("voter_card_remarks", "Voter card remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("pan_card", "PAN card available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("pan_card_remarks", "PAN card remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("qualification_cert", "Qualification certificate (Min. 12th pass)", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("qualification_cert_remarks", "Qualification remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("agreement", "BC–CSP agreement available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("agreement_expiry", "Agreement expiry", AuditFieldType.DATE, required = true),
                AuditFieldSpec("agreement_remarks", "Agreement remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("pcc", "PCC / PVR available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("pcc_remarks", "PCC / PVR remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("room_rent", "Room rent agreement available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("room_rent_expiry", "Room rent expiry", AuditFieldType.DATE, required = true),
                AuditFieldSpec("room_rent_remarks", "Room rent remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("trade_license", "Trade licence available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("trade_expiry", "Trade licence expiry", AuditFieldType.DATE, required = true),
                AuditFieldSpec("trade_remarks", "Trade licence remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("insurance", "Transit insurance available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("insurance_expiry", "Insurance expiry", AuditFieldType.DATE, required = true),
                AuditFieldSpec("insurance_remarks", "Insurance remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("iibf", "IIBF certificate available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("iibf_remarks", "IIBF certificate remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("iibf_score_sheet", "IIBF score sheet available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("iibf_score_sheet_remarks", "IIBF score sheet remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("remarks", "Other Main KO remarks", AuditFieldType.TEXT)
            )
        ),
        AuditSectionSpec(
            code = AuditSectionCodes.SUB_KO,
            title = "Sub KO verification",
            subtitle = "Every active Sub KO with KYC, agreement, ID card and PCC",
            sortOrder = 4,
            fields = emptyList(),
            note = "Generated from the active Sub KOs in the CSP profile. Zero, one or many Sub KOs are supported."
        ),
        AuditSectionSpec(
            code = AuditSectionCodes.EQUIPMENT,
            title = "Equipment & infrastructure",
            subtitle = "Terminal, printer, biometric, CCTV, MATM, inverter and security devices",
            sortOrder = 5,
            fields = listOf(
                AuditFieldSpec("terminal", "Terminal available & working", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("terminal_remarks", "Terminal remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("terminal_commitment", "Terminal commitment date", AuditFieldType.DATE),
                AuditFieldSpec("printer", "Printer available & working", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("printer_remarks", "Printer remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("printer_commitment", "Printer commitment date", AuditFieldType.DATE),
                AuditFieldSpec("biometric_device", "Biometric device available & working", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("biometric_device_remarks", "Biometric device remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("biometric_device_commitment", "Biometric device commitment date", AuditFieldType.DATE),
                AuditFieldSpec("internet_connection", "Internet connection working", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("internet_connection_remarks", "Internet connection remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("internet_connection_commitment", "Internet connection commitment date", AuditFieldType.DATE),
                AuditFieldSpec("speaker", "Voice prompt speaker available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("speaker_remarks", "Speaker remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("speaker_commitment", "Speaker commitment date", AuditFieldType.DATE),
                AuditFieldSpec("cctv", "CCTV camera available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("cctv_remarks", "CCTV remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("cctv_commitment", "CCTV commitment date", AuditFieldType.DATE),
                AuditFieldSpec("fake_note_detector", "Fake note detecting device available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("fake_note_detector_remarks", "Fake note detector remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("fake_note_detector_commitment", "Fake note detector commitment date", AuditFieldType.DATE),
                AuditFieldSpec("atm", "MATM available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("atm_remarks", "MATM remarks (mandatory)", AuditFieldType.TEXT),
                AuditFieldSpec("atm_commitment", "MATM commitment date", AuditFieldType.DATE),
                AuditFieldSpec("inverter", "Inverter available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("inverter_remarks", "Inverter remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("inverter_commitment", "Inverter commitment date", AuditFieldType.DATE),
                AuditFieldSpec("passbook", "Passbook printer available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("passbook_remarks", "Passbook printer remarks (mandatory)", AuditFieldType.TEXT),
                AuditFieldSpec("passbook_commitment", "Passbook printer commitment date", AuditFieldType.DATE),
                AuditFieldSpec("antivirus", "Antivirus installed & active", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("antivirus_remarks", "Antivirus remarks (required if No)", AuditFieldType.TEXT),
                AuditFieldSpec("antivirus_commitment", "Antivirus commitment date", AuditFieldType.DATE)
            ),
            note = "Capture dedicated photos directly under Voice prompt speaker, CCTV camera, Fake note detector, MATM and Passbook printer."
        ),
        AuditSectionSpec(
            code = AuditSectionCodes.CASH,
            title = "Cash & transaction verification",
            subtitle = "Cash verification (1–6), Slip transactions (7–12) & security",
            sortOrder = 6,
            fields = listOf(
                AuditFieldSpec("opening_cash", "Opening cash amount", AuditFieldType.DECIMAL),
                AuditFieldSpec("cash_received", "Cash received", AuditFieldType.DECIMAL),
                AuditFieldSpec("cash_paid", "Cash paid", AuditFieldType.DECIMAL),
                AuditFieldSpec("closing_balance", "Closing cash (System)", AuditFieldType.DECIMAL),
                AuditFieldSpec("physical_cash", "Physical cash found", AuditFieldType.DECIMAL),
                AuditFieldSpec("current_account_balance", "Cash in current account", AuditFieldType.DECIMAL),
                AuditFieldSpec("txn_account_opening_count", "Account opening — No. of transactions", AuditFieldType.NUMBER),
                AuditFieldSpec("txn_account_opening_amount", "Account opening — Total amount (₹)", AuditFieldType.DECIMAL),
                AuditFieldSpec("txn_cash_deposit_count", "Cash deposit — No. of transactions", AuditFieldType.NUMBER),
                AuditFieldSpec("txn_cash_deposit_amount", "Cash deposit — Total amount (₹)", AuditFieldType.DECIMAL),
                AuditFieldSpec("txn_cash_withdrawal_count", "Cash withdrawal — No. of transactions", AuditFieldType.NUMBER),
                AuditFieldSpec("txn_cash_withdrawal_amount", "Cash withdrawal — Total amount (₹)", AuditFieldType.DECIMAL),
                AuditFieldSpec("locker", "Locker available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("cash_exposed", "Cash exposed publicly", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("safe_storage", "Safe storage available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("dual_lock", "Dual lock available", AuditFieldType.YES_NO, required = true),
                AuditFieldSpec("remarks", "Cash remarks", AuditFieldType.TEXT),
                AuditFieldSpec("discrepancy_remarks", "Discrepancy remarks", AuditFieldType.TEXT)
            ),
            note = "Total cash rolling and cash alerts are calculated automatically. No risk level is inferred from cash alone."
        ),
        AuditSectionSpec(
            code = AuditSectionCodes.CUSTOMER,
            title = "Customer feedback",
            subtitle = "Up to five customer entries",
            sortOrder = 7,
            fields = emptyList(),
            note = "Receipt missing or extra charges automatically flags the entry for review.",
            recordKind = AuditRecordType.FEEDBACK
        ),
        AuditSectionSpec(
            code = AuditSectionCodes.FRAUD_FLAGS,
            title = "Fraud monitoring & AML",
            subtitle = "Select all applicable fraud indicators",
            sortOrder = 8,
            fields = listOf(
                AuditFieldSpec("proxy_biometric", "Proxy biometric suspected", AuditFieldType.YES_NO),
                AuditFieldSpec("multiple_aadhaar", "Multiple Aadhaar usage", AuditFieldType.YES_NO),
                AuditFieldSpec("illegal_charges", "Illegal / extra service charges", AuditFieldType.YES_NO),
                AuditFieldSpec("forced_txn", "Forced transactions", AuditFieldType.YES_NO),
                AuditFieldSpec("complaints", "Customer complaints", AuditFieldType.YES_NO),
                AuditFieldSpec("suspicious_withdrawal", "Suspicious high withdrawals", AuditFieldType.YES_NO),
                AuditFieldSpec("fake_customer", "Fake customer activity", AuditFieldType.YES_NO),
                AuditFieldSpec("unauthorized_person", "Unauthorized person operating kiosk", AuditFieldType.YES_NO),
                AuditFieldSpec("extra_computer", "Extra computer detected", AuditFieldType.YES_NO),
                AuditFieldSpec("less_payment", "Less payment to customer", AuditFieldType.YES_NO),
                AuditFieldSpec("same_day_cash_not_paid", "Same day cash not paid", AuditFieldType.YES_NO),
                AuditFieldSpec("other_payment_app_matm", "Other payment app / unauthorized MATM", AuditFieldType.YES_NO),
                AuditFieldSpec("fake_fdr", "Fake FDR issued / suspected", AuditFieldType.YES_NO),
                AuditFieldSpec("handwritten_slip", "Handwritten slip issued", AuditFieldType.YES_NO),
                AuditFieldSpec("voice_prompt_not_working", "Voice prompt not working", AuditFieldType.YES_NO),
                AuditFieldSpec("remarks", "Additional remarks", AuditFieldType.TEXT)
            ),
            note = "Indicators are observations, not proof of fraud. Review determines any finding."
        ),
        AuditSectionSpec(
            code = AuditSectionCodes.EVIDENCE,
            title = "Room photos",
            subtitle = "Room and counter photographs",
            sortOrder = 9,
            fields = emptyList(),
            note = "Attach room photos. Multiple photos are supported."
        )
    )

    fun section(code: String): AuditSectionSpec? = sections.firstOrNull { it.code == code }
}

/** Conditional visibility for remarks / commitment fields shown only on a "No" answer. */
object AuditFieldVisibility {
    private val answerAlias = mapOf("trade" to "trade_license")

    fun baseKey(key: String): String? = when {
        key == "remarks" -> null
        key.endsWith("_remarks") ->
            answerAlias[key.removeSuffix("_remarks")] ?: key.removeSuffix("_remarks")
        key.endsWith("_commitment") -> key.removeSuffix("_commitment")
        else -> null
    }

    fun isVisible(key: String, answers: Map<String, String>): Boolean {
        if (key == "discrepancy_remarks" || key == "atm_remarks" || key == "passbook_remarks") return true
        val base = baseKey(key) ?: return true
        return answers[base] == "NO"
    }
}

object AuditSubKoFields {
    const val NAME = "name"
    const val CONTACT = "contact"
    const val KYC = "kyc"
    const val KYC_REMARKS = "kyc_remarks"
    const val AADHAAR_CARD = "aadhaar_card"
    const val AADHAAR_CARD_REMARKS = "aadhaar_card_remarks"
    const val VOTER_CARD = "voter_card"
    const val VOTER_CARD_REMARKS = "voter_card_remarks"
    const val PAN_CARD = "pan_card"
    const val PAN_CARD_REMARKS = "pan_card_remarks"
    const val QUALIFICATION = "qualification_cert"
    const val QUALIFICATION_REMARKS = "qualification_cert_remarks"
    const val APPOINTMENT_LETTER = "appointment_letter"
    const val APPOINTMENT_LETTER_REMARKS = "appointment_letter_remarks"
    const val IIBF = "iibf"
    const val IIBF_REMARKS = "iibf_remarks"
    const val AGREEMENT = "agreement"
    const val AGREEMENT_EXPIRY = "agreement_expiry"
    const val AGREEMENT_REMARKS = "agreement_remarks"
    const val ID_CARD = "id_card"
    const val ID_CARD_REMARKS = "id_card_remarks"
    const val DRESSED_WELL = "dressed_well"
    const val DRESSED_WELL_REMARKS = "dressed_well_remarks"
    const val PCC = "pcc"
    const val PCC_VALID = "pcc_valid"
    const val PCC_REMARKS = "pcc_remarks"
    const val REMARKS = "remarks"

    data class Field(
        val key: String,
        val label: String,
        val type: AuditFieldType,
        val required: Boolean = false
    )

    val all = listOf(
        Field(NAME, "Name", AuditFieldType.TEXT, required = true),
        Field(CONTACT, "Contact", AuditFieldType.TEXT, required = true),
        Field(KYC, "KYC verified", AuditFieldType.YES_NO, required = true),
        Field(KYC_REMARKS, "KYC remarks (required if No)", AuditFieldType.TEXT),
        Field(AADHAAR_CARD, "Aadhaar card available", AuditFieldType.YES_NO, required = true),
        Field(AADHAAR_CARD_REMARKS, "Aadhaar card remarks (required if No)", AuditFieldType.TEXT),
        Field(VOTER_CARD, "Voter card available", AuditFieldType.YES_NO, required = true),
        Field(VOTER_CARD_REMARKS, "Voter card remarks (required if No)", AuditFieldType.TEXT),
        Field(PAN_CARD, "PAN card available", AuditFieldType.YES_NO, required = true),
        Field(PAN_CARD_REMARKS, "PAN card remarks (required if No)", AuditFieldType.TEXT),
        Field(QUALIFICATION, "Qualification certificate (Min. 12th pass)", AuditFieldType.YES_NO, required = true),
        Field(QUALIFICATION_REMARKS, "Qualification remarks (required if No)", AuditFieldType.TEXT),
        Field(APPOINTMENT_LETTER, "BC appointment letter available", AuditFieldType.YES_NO, required = true),
        Field(APPOINTMENT_LETTER_REMARKS, "BC appointment letter remarks (required if No)", AuditFieldType.TEXT),
        Field(IIBF, "IIBF certificate & score sheet available", AuditFieldType.YES_NO, required = true),
        Field(IIBF_REMARKS, "IIBF remarks (required if No)", AuditFieldType.TEXT),
        Field(AGREEMENT, "KO–Sub KO agreement available", AuditFieldType.YES_NO, required = true),
        Field(AGREEMENT_EXPIRY, "Agreement expiry", AuditFieldType.DATE, required = true),
        Field(AGREEMENT_REMARKS, "Agreement remarks (required if No)", AuditFieldType.TEXT),
        Field(ID_CARD, "Wearing ID card", AuditFieldType.YES_NO, required = true),
        Field(ID_CARD_REMARKS, "ID card remarks (required if No)", AuditFieldType.TEXT),
        Field(DRESSED_WELL, "Proper dress / dressed well", AuditFieldType.YES_NO, required = true),
        Field(DRESSED_WELL_REMARKS, "Dress remarks (required if No)", AuditFieldType.TEXT),
        Field(PCC, "PCC / PVR available", AuditFieldType.YES_NO, required = true),
        Field(PCC_VALID, "PCC / PVR valid up to", AuditFieldType.DATE, required = true),
        Field(PCC_REMARKS, "PCC / PVR remarks (required if No)", AuditFieldType.TEXT),
        Field(REMARKS, "Remarks", AuditFieldType.TEXT)
    )

    val required: List<Field> = all.filter { it.required }

    val remarksPairs = listOf(
        KYC to KYC_REMARKS,
        AADHAAR_CARD to AADHAAR_CARD_REMARKS,
        VOTER_CARD to VOTER_CARD_REMARKS,
        PAN_CARD to PAN_CARD_REMARKS,
        QUALIFICATION to QUALIFICATION_REMARKS,
        APPOINTMENT_LETTER to APPOINTMENT_LETTER_REMARKS,
        IIBF to IIBF_REMARKS,
        AGREEMENT to AGREEMENT_REMARKS,
        ID_CARD to ID_CARD_REMARKS,
        DRESSED_WELL to DRESSED_WELL_REMARKS,
        PCC to PCC_REMARKS
    )

    fun answerKey(slotIndex: Int, field: String): String = "op_${slotIndex}_$field"
}

object AuditFeedbackFields {
    const val CUSTOMER_NAME = "customer_name"
    const val CONTACT = "contact_number"
    const val FEEDBACK = "feedback"
    const val RECEIPT = "receipt_provided"
    const val EXTRA = "extra_charges"
    const val AUTO_FLAGGED = "auto_flagged"

    const val MAX_ENTRIES = 5
}

object AuditFraudFlags {
    data class Flag(val key: String, val label: String)

    val all = listOf(
        Flag("proxy_biometric", "Proxy biometric suspected"),
        Flag("multiple_aadhaar", "Multiple Aadhaar usage"),
        Flag("illegal_charges", "Illegal / extra service charges"),
        Flag("forced_txn", "Forced transactions"),
        Flag("complaints", "Customer complaints"),
        Flag("suspicious_withdrawal", "Suspicious high withdrawals"),
        Flag("fake_customer", "Fake customer activity"),
        Flag("unauthorized_person", "Unauthorized person operating kiosk"),
        Flag("extra_computer", "Extra computer detected"),
        Flag("less_payment", "Less payment to customer"),
        Flag("same_day_cash_not_paid", "Same day cash not paid"),
        Flag("other_payment_app_matm", "Other payment app / unauthorized MATM"),
        Flag("fake_fdr", "Fake FDR issued / suspected"),
        Flag("handwritten_slip", "Handwritten slip issued"),
        Flag("voice_prompt_not_working", "Voice prompt not working")
    )
}

object AuditCash {
    const val NORMAL = "NORMAL"
    const val RED_FLAG = "RED FLAG"
    const val FRAUD_ACTIVITY = "FRAUD ACTIVITY"

    data class Summary(
        val totalRolling: Double,
        val status: String,
        val reason: String?,
        val receivedExcess: Double = 0.0,
        val paidExcess: Double = 0.0,
        val discrepancy: Double = 0.0,
        val netDifference: Double = 0.0
    )

    fun summary(answers: Map<String, String>): Summary {
        val closing = answers["closing_balance"]?.toDoubleOrNull() ?: 0.0
        val physical = answers["physical_cash"]?.toDoubleOrNull() ?: 0.0
        val received = answers["cash_received"]?.toDoubleOrNull() ?: 0.0
        val paid = answers["cash_paid"]?.toDoubleOrNull() ?: 0.0
        val rolling = closing + physical
        val receivedExcess = (received - rolling).coerceAtLeast(0.0)
        val paidExcess = (paid - rolling).coerceAtLeast(0.0)
        val discrepancy = receivedExcess + paidExcess
        val netDifference = received - paid
        val base = Summary(
            totalRolling = rolling,
            status = NORMAL,
            reason = null,
            receivedExcess = receivedExcess,
            paidExcess = paidExcess,
            discrepancy = discrepancy,
            netDifference = netDifference
        )
        return when {
            received > rolling && paid > rolling -> base.copy(
                status = FRAUD_ACTIVITY,
                reason = "Cash received and cash paid both exceed total cash rolling."
            )
            received > rolling -> base.copy(
                status = RED_FLAG,
                reason = "Cash received exceeds total cash rolling (less deposit / cash kept)."
            )
            paid > rolling -> base.copy(
                status = RED_FLAG,
                reason = "Cash paid exceeds total cash rolling (less payment / extra cash)."
            )
            else -> base
        }
    }
}
