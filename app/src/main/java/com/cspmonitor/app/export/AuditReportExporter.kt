package com.cspmonitor.app.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import com.cspmonitor.app.audit.AuditCash
import com.cspmonitor.app.audit.AuditFraudFlags
import com.cspmonitor.app.audit.AuditJson
import com.cspmonitor.app.audit.AuditRiskStatus
import com.cspmonitor.app.audit.AuditRoles
import com.cspmonitor.app.audit.AuditSchema
import com.cspmonitor.app.audit.AuditSectionCodes
import com.cspmonitor.app.audit.AuditStatus
import com.cspmonitor.app.audit.AuditSubKoFields
import com.cspmonitor.app.data.db.AuditSectionEntity
import com.cspmonitor.app.data.db.AuditWithDetails
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Builds a self-contained PDF audit report using only the Android framework.
 * Evidence images are embedded when they can be decoded; missing or invalid
 * references are listed instead of failing the export.
 */
object AuditReportExporter {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f
    private const val CONTENT_WIDTH = PAGE_WIDTH - 2 * MARGIN

    private val sectionAccents = listOf(
        Color.rgb(16, 122, 87),
        Color.rgb(21, 101, 192),
        Color.rgb(57, 73, 171),
        Color.rgb(123, 31, 162),
        Color.rgb(0, 121, 107),
        Color.rgb(198, 40, 40),
        Color.rgb(0, 131, 143),
        Color.rgb(239, 108, 0),
        Color.rgb(69, 90, 100)
    )

    fun writeXlsx(details: AuditWithDetails, out: OutputStream) {
        val audit = details.audit
        val cspSnap = runCatching {
            AuditJson.codec.decodeFromString(
                com.cspmonitor.app.data.db.CspPointEntity.serializer(),
                audit.cspSnapshotJson
            )
        }.getOrNull()
        val mainKoSnap = runCatching {
            AuditJson.codec.decodeFromString(
                com.cspmonitor.app.data.db.CspOperatorEntity.serializer(),
                audit.mainKoSnapshotJson
            )
        }.getOrNull()

        val sectionMap = details.sections.associate {
            it.sectionCode to AuditJson.decodeSection(it.dataJson)
        }
        val visitAnswers = sectionMap[AuditSectionCodes.VISIT]?.answers.orEmpty()
        val signageAnswers = sectionMap[AuditSectionCodes.SIGNAGE]?.answers.orEmpty()
        val mainKoAnswers = sectionMap[AuditSectionCodes.MAIN_KO]?.answers.orEmpty()
        val subKoAnswers = sectionMap[AuditSectionCodes.SUB_KO]?.answers.orEmpty()
        val equipAnswers = sectionMap[AuditSectionCodes.EQUIPMENT]?.answers.orEmpty()
        val cashAnswers = sectionMap[AuditSectionCodes.CASH]?.answers.orEmpty()
        val fraudAnswers = sectionMap[AuditSectionCodes.FRAUD_FLAGS]?.answers.orEmpty()
        val activeSubs = details.operators
            .filter { it.role == AuditRoles.SUB_KO }
            .sortedBy { it.slotIndex }

        fun subAns(fieldKey: String): List<Pair<String, String>> = activeSubs.mapNotNull { op ->
            val v = subKoAnswers[AuditSubKoFields.answerKey(op.slotIndex, fieldKey)].orEmpty()
            if (v.isBlank()) null else (op.operatorName.ifBlank { "Sub KO ${op.slotIndex}" } to v)
        }

        fun subRemarks(fieldKey: String): String = activeSubs.mapNotNull { op ->
            val v = subKoAnswers[AuditSubKoFields.answerKey(op.slotIndex, fieldKey)].orEmpty().trim()
            if (v.isBlank()) null else "${op.operatorName.ifBlank { "Sub KO ${op.slotIndex}" }}: $v"
        }.joinToString("; ")

        fun combineAvailability(mainVal: String?, subKey: String? = null): String {
            val vals = buildList {
                if (!mainVal.isNullOrBlank()) add(mainVal)
                if (subKey != null) subAns(subKey).forEach { add(it.second) }
            }
            if (vals.isEmpty()) return ""
            return when {
                vals.all { it == "YES" } -> "Yes"
                vals.all { it == "NO" } -> "No"
                vals.all { it == "NA" } -> "N/A"
                vals.any { it == "NO" } -> "No"
                else -> humanise(vals.first())
            }
        }

        fun combineRemarks(mainRemark: String?, subRemarkKey: String? = null, extra: String? = null): String =
            listOfNotNull(
                mainRemark?.trim()?.takeIf { it.isNotBlank() },
                subRemarkKey?.let { subRemarks(it) }?.takeIf { it.isNotBlank() },
                extra?.trim()?.takeIf { it.isNotBlank() }
            ).joinToString(" | ")

        // OOXML stylesheet style indices:
        // 0 = default, 1 = title (16pt bold centered shaded border), 2 = section banner (13pt bold shaded border),
        // 3 = table header (11pt bold light-fill border), 4 = body text (border wrapped),
        // 5 = body centered (border), 6 = currency ₹#,##0.00 (border), 7 = integer/number centered (border)
        val rowsXml = StringBuilder()
        val merges = mutableListOf<String>()
        var r = 1

        fun esc(s: String): String = s
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")

        fun cellStr(col: Int, row: Int, text: String, style: Int): String {
            val ref = "${('A' + col)}$row"
            return "<c r=\"$ref\" s=\"$style\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(text)}</t></is></c>"
        }

        fun cellNum(col: Int, row: Int, num: Double, style: Int): String {
            val ref = "${('A' + col)}$row"
            return "<c r=\"$ref\" s=\"$style\"><v>$num</v></c>"
        }

        fun addBannerRow(title: String, mergeEndCol: Char, style: Int, colCount: Int) {
            merges += "A$r:$mergeEndCol$r"
            rowsXml.append("<row r=\"$r\" ht=\"20\" customHeight=\"1\">")
            rowsXml.append(cellStr(0, r, title, style))
            for (c in 1 until colCount) {
                rowsXml.append(cellStr(c, r, "", style))
            }
            rowsXml.append("</row>")
            r++
        }

        fun addHeaderRow(vararg cols: String) {
            rowsXml.append("<row r=\"$r\" ht=\"18\" customHeight=\"1\">")
            cols.forEachIndexed { idx, txt -> rowsXml.append(cellStr(idx, r, txt, 3)) }
            rowsXml.append("</row>")
            r++
        }

        fun addMergedHeaderRow(title: String, col3: String, col4: String) {
            merges += "A$r:B$r"
            rowsXml.append("<row r=\"$r\" ht=\"20\" customHeight=\"1\">")
            rowsXml.append(cellStr(0, r, title, 2))
            rowsXml.append(cellStr(1, r, "", 2))
            rowsXml.append(cellStr(2, r, col3, 3))
            rowsXml.append(cellStr(3, r, col4, 3))
            rowsXml.append("</row>")
            r++
        }

        fun addBlankRow() {
            rowsXml.append("<row r=\"$r\"/>")
            r++
        }

        // Row 1: Title
        addBannerRow("SBI CSP AUDIT REPORT ( GPWS )", 'C', style = 1, colCount = 3)

        // Row 2: CSP Basic Info
        addBannerRow("CSP Basic Info", 'C', style = 2, colCount = 3)
        addHeaderRow("Sl No", "Particulars", "Details")

        val resolvedAddress = visitAnswers["csp_address"].orEmpty()
            .ifBlank { cspSnap?.remarks.orEmpty() }
            .ifBlank { audit.locationText }
        val resolvedContact = mainKoSnap?.contactNumber?.takeIf { it.isNotBlank() }
            ?: cspSnap?.mainKoContact.orEmpty()
        val basicRows = listOf(
            "1" to ("CSP Name" to (cspSnap?.cspName?.ifBlank { audit.cspId } ?: audit.cspId)),
            "2" to ("CSP Code" to audit.cspId),
            "4" to ("Branch Name" to cspSnap?.branchName.orEmpty()),
            "5" to ("Branch Code" to cspSnap?.branchCode.orEmpty()),
            "6" to ("Address" to resolvedAddress),
            "7" to ("Contact No" to resolvedContact),
            "8" to ("Audit Date" to audit.auditDate),
            "9" to ("Auditor Name" to audit.inspectorName.ifBlank { "Supervisor" })
        )
        basicRows.forEach { (sl, pair) ->
            rowsXml.append("<row r=\"$r\">")
            rowsXml.append(cellStr(0, r, sl, 5))
            rowsXml.append(cellStr(1, r, pair.first, 4))
            rowsXml.append(cellStr(2, r, pair.second, 4))
            rowsXml.append("</row>")
            r++
        }
        addBlankRow()

        // Block 2: cash verification
        addBannerRow("cash verification", 'C', style = 2, colCount = 4)
        addHeaderRow("Sl No", "Particulars", "Amount (₹)", "Remarks")
        val cashSummary = AuditCash.summary(cashAnswers)
        val cashNote = combineRemarks(cashAnswers["remarks"], null, cashAnswers["discrepancy_remarks"])
            .let { existing ->
                if (cashSummary.reason.isNullOrBlank()) existing
                else listOfNotNull(existing.takeIf { it.isNotBlank() }, cashSummary.reason).joinToString(" | ")
            }
        val cashRows = listOf(
            Triple("1", "Opening Cash", cashAnswers["opening_cash"]?.toDoubleOrNull()),
            Triple("2", "Cash Received", cashAnswers["cash_received"]?.toDoubleOrNull()),
            Triple("3", "Cash Paid", cashAnswers["cash_paid"]?.toDoubleOrNull()),
            Triple("4", "Closing Cash (System)", cashAnswers["closing_balance"]?.toDoubleOrNull()),
            Triple("5", "Physical Cash Found", cashAnswers["physical_cash"]?.toDoubleOrNull()),
            Triple("6", "Cash in Current account", cashAnswers["current_account_balance"]?.toDoubleOrNull()),
            Triple("7", "Total cash rolling in CSP", cashSummary.totalRolling)
        )
        cashRows.forEachIndexed { idx, (sl, label, amount) ->
            rowsXml.append("<row r=\"$r\">")
            rowsXml.append(cellStr(0, r, sl, 5))
            rowsXml.append(cellStr(1, r, label, 4))
            if (amount != null) rowsXml.append(cellNum(2, r, amount, 6)) else rowsXml.append(cellStr(2, r, "", 6))
            val remark = if (idx == 6) cashNote else ""
            rowsXml.append(cellStr(3, r, remark, 4))
            rowsXml.append("</row>")
            r++
        }
        addBlankRow()

        // Block 3: Transaction verification With Slip
        addBannerRow("Transaction verification With Slip", 'C', style = 2, colCount = 4)
        addHeaderRow("Sl No", "Transaction Type", "No. of Transactions", "Total Amount")
        val txnRows = listOf(
            Triple("1", "Account Opening", "txn_account_opening_count" to "txn_account_opening_amount"),
            Triple("2", "Cash Deposit", "txn_cash_deposit_count" to "txn_cash_deposit_amount"),
            Triple("3", "Cash Withdrawal", "txn_cash_withdrawal_count" to "txn_cash_withdrawal_amount")
        )
        txnRows.forEach { (sl, title, keys) ->
            val count = cashAnswers[keys.first]?.toDoubleOrNull()
            val amount = cashAnswers[keys.second]?.toDoubleOrNull()
            rowsXml.append("<row r=\"$r\">")
            rowsXml.append(cellStr(0, r, sl, 5))
            rowsXml.append(cellStr(1, r, title, 4))
            if (count != null) rowsXml.append(cellNum(2, r, count, 7)) else rowsXml.append(cellStr(2, r, "", 7))
            if (amount != null) rowsXml.append(cellNum(3, r, amount, 6)) else rowsXml.append(cellStr(3, r, "", 6))
            rowsXml.append("</row>")
            r++
        }
        addBlankRow()

        // Block 4: Infrastructure Checklist (exact 11 Excel items)
        addBannerRow("Infrastructure Checklist", 'C', style = 2, colCount = 5)
        addHeaderRow("Sl No", "Item", "Available", "Working Condition", "Remarks")
        val infraItems = listOf(
            "Terminal" to "terminal",
            "Printer" to "printer",
            "Biometric Device" to "biometric_device",
            "Internet Connection" to "internet_connection",
            "CCTV Camera" to "cctv",
            "Voice Prompt Speaker" to "speaker",
            "Fake Note detecting device" to "fake_note_detector",
            "Passbook Printer" to "passbook",
            "MATM" to "atm",
            "Anti virus" to "antivirus",
            "Inverter" to "inverter"
        )
        infraItems.forEachIndexed { idx, (label, key) ->
            val raw = equipAnswers[key].orEmpty()
            val avail = when (raw) {
                "YES" -> "Yes"
                "NO" -> "No"
                else -> ""
            }
            val condition = when (raw) {
                "YES" -> "Working"
                "NO" -> "Not Working"
                else -> ""
            }
            val remark = listOfNotNull(
                equipAnswers["${key}_remarks"]?.trim()?.takeIf { it.isNotBlank() },
                equipAnswers["${key}_commitment"]?.trim()?.takeIf { it.isNotBlank() }?.let { "Target: $it" }
            ).joinToString(" | ")
            rowsXml.append("<row r=\"$r\">")
            rowsXml.append(cellStr(0, r, "${idx + 1}", 5))
            rowsXml.append(cellStr(1, r, label, 4))
            rowsXml.append(cellStr(2, r, avail, 5))
            rowsXml.append(cellStr(3, r, condition, 5))
            rowsXml.append(cellStr(4, r, remark, 4))
            rowsXml.append("</row>")
            r++
        }
        addBlankRow()

        // Block 5: Banner & Certificate Display in CSP outlet (exact 17 Excel items)
        addMergedHeaderRow("Banner & Certificate Display in CSP outlet", "Available", "Remarks")
        val bannerRows = listOf(
            Triple("1", "Signage Board", combineAvailability(signageAnswers["csp_signage"]) to signageAnswers["csp_signage_remarks"].orEmpty()),
            Triple("2", "Service Charge banner", combineAvailability(signageAnswers["service_charges"]) to signageAnswers["service_charges_remarks"].orEmpty()),
            Triple("3", "Do don’t", combineAvailability(signageAnswers["do_dont"]) to signageAnswers["do_dont_remarks"].orEmpty()),
            Triple("4", "Rupay card issuance instructions are displayed", combineAvailability(signageAnswers["rupay"]) to signageAnswers["rupay_remarks"].orEmpty()),
            Triple("5", "Working Hour", combineAvailability(signageAnswers["working_hours"]) to signageAnswers["working_hours_remarks"].orEmpty()),
            Triple("6", "BCP", combineAvailability(signageAnswers["bcp_banner"]) to signageAnswers["bcp_banner_remarks"].orEmpty()),
            Triple("7", "Link branch Name & number", combineAvailability(signageAnswers["link_branch_banner"]) to signageAnswers["link_branch_banner_remarks"].orEmpty()),
            Triple("8", "PMJJBY & PMSBY banner", combineAvailability(signageAnswers["sss"]) to signageAnswers["sss_remarks"].orEmpty()),
            Triple("9", "APY Banner", combineAvailability(signageAnswers["apy_banner"]) to signageAnswers["apy_banner_remarks"].orEmpty()),
            Triple("10", "Product Service", combineAvailability(signageAnswers["products"]) to signageAnswers["products_remarks"].orEmpty()),
            Triple("11", "Facility of Linking of Aadhar and Mobile number", combineAvailability(signageAnswers["aadhaar_link"]) to signageAnswers["aadhaar_link_remarks"].orEmpty()),
            Triple("12", "Tollfree Number and contact number", combineAvailability(signageAnswers["tollfree_contact_banner"]) to signageAnswers["tollfree_contact_banner_remarks"].orEmpty()),
            Triple("13", "BC appointment Letter KO & SUB KO", combineAvailability(signageAnswers["bc_appointment_letter"], AuditSubKoFields.APPOINTMENT_LETTER) to combineRemarks(signageAnswers["bc_appointment_letter_remarks"], AuditSubKoFields.APPOINTMENT_LETTER_REMARKS)),
            Triple("14", "BC Certificate", combineAvailability(signageAnswers["bc_certificate"]) to signageAnswers["bc_certificate_remarks"].orEmpty()),
            Triple("15", "IIBF Certificate KO & SUB KO", combineAvailability(mainKoAnswers["iibf"], AuditSubKoFields.IIBF) to combineRemarks(mainKoAnswers["iibf_remarks"], AuditSubKoFields.IIBF_REMARKS)),
            Triple("16", "Wearing Identity card Ko & Sub ko", combineAvailability(mainKoAnswers["ko_id_card"], AuditSubKoFields.ID_CARD) to subRemarks(AuditSubKoFields.ID_CARD_REMARKS)),
            Triple("17", "Proper dress", combineAvailability(mainKoAnswers["ko_dressed_well"], AuditSubKoFields.DRESSED_WELL) to subRemarks(AuditSubKoFields.DRESSED_WELL_REMARKS))
        )
        bannerRows.forEach { (sl, label, pair) ->
            rowsXml.append("<row r=\"$r\">")
            rowsXml.append(cellStr(0, r, sl, 5))
            rowsXml.append(cellStr(1, r, label, 4))
            rowsXml.append(cellStr(2, r, pair.first, 5))
            rowsXml.append(cellStr(3, r, pair.second, 4))
            rowsXml.append("</row>")
            r++
        }
        addBlankRow()

        // Block 6: CSP Mandatory Document (exact 11 Excel items)
        addMergedHeaderRow("CSP Mandatory Document", "Available", "Remarks")
        fun expiryExtra(key: String): String? = mainKoAnswers[key]?.takeIf { it.isNotBlank() }?.let { "Expiry: $it" }
        val docRows = listOf(
            Triple(
                "1",
                "Aadhaar Card KO & Sub KO",
                combineAvailability(mainKoAnswers["aadhaar_card"], AuditSubKoFields.AADHAAR_CARD) to
                    combineRemarks(mainKoAnswers["aadhaar_card_remarks"], AuditSubKoFields.AADHAAR_CARD_REMARKS)
            ),
            Triple(
                "2",
                "Voter Card KO & Sub KO",
                combineAvailability(mainKoAnswers["voter_card"], AuditSubKoFields.VOTER_CARD) to
                    combineRemarks(mainKoAnswers["voter_card_remarks"], AuditSubKoFields.VOTER_CARD_REMARKS)
            ),
            Triple(
                "3",
                "PAN Card KO & Sub KO",
                combineAvailability(mainKoAnswers["pan_card"], AuditSubKoFields.PAN_CARD) to
                    combineRemarks(mainKoAnswers["pan_card_remarks"], AuditSubKoFields.PAN_CARD_REMARKS)
            ),
            Triple(
                "4",
                "Qualification Certificate (Minimum 12th pass)",
                combineAvailability(mainKoAnswers["qualification_cert"], AuditSubKoFields.QUALIFICATION) to
                    combineRemarks(mainKoAnswers["qualification_cert_remarks"], AuditSubKoFields.QUALIFICATION_REMARKS)
            ),
            Triple(
                "5",
                "PVR KO & Sub KO",
                combineAvailability(mainKoAnswers["pcc"], AuditSubKoFields.PCC) to
                    combineRemarks(mainKoAnswers["pcc_remarks"], AuditSubKoFields.PCC_REMARKS, subRemarks(AuditSubKoFields.PCC_VALID).takeIf { it.isNotBlank() }?.let { "Valid: $it" })
            ),
            Triple(
                "6",
                "IIBF Certificate & Score Sheet KO & Sub KO",
                combineAvailability(mainKoAnswers["iibf_score_sheet"] ?: mainKoAnswers["iibf"], AuditSubKoFields.IIBF) to
                    combineRemarks(mainKoAnswers["iibf_score_sheet_remarks"] ?: mainKoAnswers["iibf_remarks"], AuditSubKoFields.IIBF_REMARKS)
            ),
            Triple(
                "7",
                "BC - CSP Agreement",
                combineAvailability(mainKoAnswers["agreement"]) to
                    combineRemarks(mainKoAnswers["agreement_remarks"], null, expiryExtra("agreement_expiry"))
            ),
            Triple(
                "8",
                "Trade License",
                combineAvailability(mainKoAnswers["trade_license"]) to
                    combineRemarks(mainKoAnswers["trade_remarks"], null, expiryExtra("trade_expiry"))
            ),
            Triple(
                "9",
                "Room rent agreement",
                combineAvailability(mainKoAnswers["room_rent"]) to
                    combineRemarks(mainKoAnswers["room_rent_remarks"], null, expiryExtra("room_rent_expiry"))
            ),
            Triple(
                "10",
                "Transit Insurance",
                combineAvailability(mainKoAnswers["insurance"]) to
                    combineRemarks(mainKoAnswers["insurance_remarks"], null, expiryExtra("insurance_expiry"))
            ),
            Triple(
                "11",
                "KO - Sub KO Agreement",
                (if (activeSubs.isEmpty()) "N/A" else combineAvailability(null, AuditSubKoFields.AGREEMENT)) to
                    (if (activeSubs.isEmpty()) "No active Sub KO" else combineRemarks(null, AuditSubKoFields.AGREEMENT_REMARKS, subRemarks(AuditSubKoFields.AGREEMENT_EXPIRY).takeIf { it.isNotBlank() }?.let { "Expiry: $it" }))
            )
        )
        docRows.forEach { (sl, label, pair) ->
            rowsXml.append("<row r=\"$r\">")
            rowsXml.append(cellStr(0, r, sl, 5))
            rowsXml.append(cellStr(1, r, label, 4))
            rowsXml.append(cellStr(2, r, pair.first, 5))
            rowsXml.append(cellStr(3, r, pair.second, 4))
            rowsXml.append("</row>")
            r++
        }
        addBlankRow()

        // Block 7: Fraudulent activity (exact 8 Excel items)
        addMergedHeaderRow("Fraudulent activity", "Available", "Remarks")
        val fraudRows = listOf(
            Triple("1", "Extra Computer", "extra_computer"),
            Triple("2", "Less payment", "less_payment"),
            Triple("3", "Same day not paid Cash", "same_day_cash_not_paid"),
            Triple("4", "Extra Charge", "illegal_charges"),
            Triple("5", "Others payment app & MATM", "other_payment_app_matm"),
            Triple("6", "Fake FDR", "fake_fdr"),
            Triple("7", "Handwriting Slip", "handwritten_slip"),
            Triple("8", "Voice prompt not working", "voice_prompt_not_working")
        )
        val generalFraudRemark = fraudAnswers["remarks"].orEmpty().trim()
        fraudRows.forEachIndexed { idx, (sl, label, key) ->
            val v = when (fraudAnswers[key]) {
                "YES" -> "Yes"
                "NO" -> "No"
                else -> "No"
            }
            val rem = if (idx == fraudRows.lastIndex) generalFraudRemark else ""
            rowsXml.append("<row r=\"$r\">")
            rowsXml.append(cellStr(0, r, sl, 5))
            rowsXml.append(cellStr(1, r, label, 4))
            rowsXml.append(cellStr(2, r, v, 5))
            rowsXml.append(cellStr(3, r, rem, 4))
            rowsXml.append("</row>")
            r++
        }

        val mergesXml = if (merges.isEmpty()) "" else {
            "<mergeCells count=\"${merges.size}\">" +
                merges.joinToString("") { "<mergeCell ref=\"$it\"/>" } +
                "</mergeCells>"
        }

        val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<cols>
<col min="1" max="1" width="7" customWidth="1"/>
<col min="2" max="2" width="48" customWidth="1"/>
<col min="3" max="3" width="24" customWidth="1"/>
<col min="4" max="4" width="22" customWidth="1"/>
<col min="5" max="5" width="24" customWidth="1"/>
</cols>
<sheetData>$rowsXml</sheetData>
$mergesXml
</worksheet>"""

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>"""

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        val workbook = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="CSP AUDIT" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""

        val workbookRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

        val styles = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<numFmts count="1"><numFmt numFmtId="164" formatCode="₹#,##0.00"/></numFmts>
<fonts count="4">
<font><sz val="11"/><name val="Calibri"/></font>
<font><b/><sz val="14"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
<font><b/><sz val="12"/><color rgb="FF064E3B"/><name val="Calibri"/></font>
<font><b/><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
</fonts>
<fills count="5">
<fill><patternFill patternType="none"/></fill>
<fill><patternFill patternType="gray125"/></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FF047857"/></patternFill></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FFD1FAE5"/></patternFill></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FFF1F5F9"/></patternFill></fill>
</fills>
<borders count="2">
<border><left/><right/><top/><bottom/><diagonal/></border>
<border>
<left style="thin"><color rgb="FFCBD5E1"/></left>
<right style="thin"><color rgb="FFCBD5E1"/></right>
<top style="thin"><color rgb="FFCBD5E1"/></top>
<bottom style="thin"><color rgb="FFCBD5E1"/></bottom>
<diagonal/>
</border>
</borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="8">
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
<xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="2" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="3" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center" wrapText="1"/></xf>
<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
<xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyNumberFormat="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
<xf numFmtId="1" fontId="0" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyNumberFormat="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
</cellXfs>
</styleSheet>"""

        ZipOutputStream(out).use { zip ->
            listOf(
                "[Content_Types].xml" to contentTypes,
                "_rels/.rels" to rootRels,
                "xl/workbook.xml" to workbook,
                "xl/_rels/workbook.xml.rels" to workbookRels,
                "xl/styles.xml" to styles,
                "xl/worksheets/sheet1.xml" to sheetXml
            ).forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }

    fun write(context: Context, details: AuditWithDetails, out: OutputStream) {
        val doc = PdfDocument()
        val scale = pageScale()
        // Very small heaps skip photo embedding entirely: a text report is far
        // better than a process kill on a device that cannot hold the bitmaps.
        val includeImages = scale > 0.62f
        try {
            val renderer = Renderer(doc, scale)
            renderer.cover(context, details)
            details.sections.sortedBy { it.sortOrder }.forEach { section ->
                renderer.section(context, details, section, includeImages)
            }
            renderer.signOff(details)
            renderer.finish()
            doc.writeTo(out)
        } finally {
            runCatching { doc.close() }
        }
    }

    private fun pageScale(): Float {
        val maxHeapMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L)
        return when {
            maxHeapMb >= 384L -> 1f
            maxHeapMb >= 192L -> 0.8f
            else -> 0.62f
        }
    }

    private class Renderer(
        private val doc: PdfDocument,
        private val scale: Float
    ) {
        private var page: PdfDocument.Page? = null
        private var canvas: Canvas? = null
        private var y = 0f
        private var pageNumber = 0
        private lateinit var footerPaint: Paint

        private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 18f
            color = Color.rgb(17, 24, 39)
        }
        private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10f
            color = Color.rgb(75, 85, 99)
        }
        private val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 13f
            color = Color.rgb(17, 24, 39)
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 9f
            color = Color.rgb(55, 65, 81)
        }
        private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 9f
            color = Color.rgb(31, 41, 55)
        }
        private val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 8.5f
            color = Color.rgb(107, 114, 128)
        }
        private val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(229, 231, 235)
            strokeWidth = 0.8f
        }
        private val swatchPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 7.5f
                color = Color.rgb(156, 163, 175)
            }
        }

        /**
         * Always resolves the canvas of the page that is current right now.
         * Caching a Canvas across an [ensure] call keeps drawing on an already
         * finished page, which crashes the PDF renderer.
         */
        private val c: Canvas
            get() = canvas ?: throw IllegalStateException("PDF page has not been started")

        private fun startPage() {
            page?.let {
                stampFooter()
                doc.finishPage(it)
            }
            pageNumber++
            val width = (PAGE_WIDTH * scale).toInt().coerceAtLeast(1)
            val height = (PAGE_HEIGHT * scale).toInt().coerceAtLeast(1)
            val info = PdfDocument.PageInfo.Builder(width, height, pageNumber).create()
            page = doc.startPage(info)
            val pageCanvas = page!!.canvas
            pageCanvas.scale(scale, scale)
            canvas = pageCanvas
            y = MARGIN
        }

        private fun ensure(space: Float) {
            if (canvas == null || y + space > PAGE_HEIGHT - MARGIN - 14f) startPage()
        }

        private fun stampFooter() {
            val active = canvas ?: return
            active.drawText(
                "CSP Monitor — CSP Audit report · page $pageNumber",
                MARGIN,
                PAGE_HEIGHT - 18f,
                footerPaint
            )
        }

        fun cover(context: Context, details: AuditWithDetails) {
            startPage()
            val audit = details.audit
            y = MARGIN + 8f

            swatchPaint.color = Color.rgb(16, 122, 87)
            c.drawRect(MARGIN, y, MARGIN + 6f, y + 46f, swatchPaint)
            c.drawText("CSP AUDIT REPORT", MARGIN + 16f, y + 18f, titlePaint)
            c.drawText("CSP Monitor · CSP audit", MARGIN + 16f, y + 33f, subtitlePaint)
            y += 62f

            val cspName = details.audit.cspId.ifBlank { "CSP" }
            val snapshotName = runCatching {
                AuditJson.codec.decodeFromString(
                    com.cspmonitor.app.data.db.CspPointEntity.serializer(),
                    audit.cspSnapshotJson
                ).cspName
            }.getOrNull().orEmpty()

            kv("CSP", if (snapshotName.isBlank()) cspName else "$snapshotName ($cspName)")
            kv("Branch", branchText(audit))
            kv("Audit code", audit.auditCode)
            kv("Audit date", audit.auditDate)
            kv("Inspector", audit.inspectorName.ifBlank { "—" })
            kv("Status", AuditStatus.label(audit.status))
            kv("Risk", AuditRiskStatus.label(audit.riskStatus))
            kv("Completion", "${audit.completionPercent}%")
            kv("Revision", audit.revisionNumber.toString())
            kv("Submitted", formatMillis(audit.submittedAt))
            if (audit.reviewStatus.isNotBlank() && audit.reviewStatus != "NOT_REVIEWED") {
                kv("Review", AuditStatus.label(audit.reviewStatus))
            }
            if (audit.reviewedBy.isNotBlank()) kv("Reviewed by", audit.reviewedBy)
            if (audit.adminRemarks.isNotBlank()) {
                y += 4f
                wrapped("Administrator remarks", audit.adminRemarks, labelPaint, bodyPaint)
            }
            val bcName = sectionAnswer(details, AuditSectionCodes.VISIT, "bc_name")
            if (bcName.isNotBlank()) kv("BC name", bcName)

            y += 8f
            ensure(26f)
            c.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, rulePaint)
            y += 14f
            val counts = details.evidence.size
            c.drawText(
                "Evidence files: $counts · Operators: ${details.operators.size} · Sections: ${details.sections.size}",
                MARGIN,
                y,
                mutedPaint
            )
            y += 12f
        }

        fun section(
            context: Context,
            details: AuditWithDetails,
            row: AuditSectionEntity,
            includeImages: Boolean = true
        ) {
            val state = AuditJson.decodeSection(row.dataJson)
            val accent = sectionAccents.getOrElse(row.sortOrder - 1) { sectionAccents.first() }
            ensure(46f)
            swatchPaint.color = accent
            c.drawRect(MARGIN, y, MARGIN + 4f, y + 16f, swatchPaint)
            c.drawText("${row.sortOrder}. ${row.sectionTitle}", MARGIN + 12f, y + 12f, sectionPaint)
            c.drawText(
                "${row.status.replace('_', ' ').lowercase(Locale.US)} · ${row.completionPercent}%",
                PAGE_WIDTH - MARGIN - 120f,
                y + 12f,
                mutedPaint
            )
            y += 24f

            if (state.answers.isNotEmpty()) {
                val specs = AuditSchema.section(row.sectionCode)?.fields.orEmpty()
                val handled = mutableSetOf<String>()
                specs.forEach { spec ->
                    val value = state.answers[spec.key]
                    if (value.isNullOrBlank()) return@forEach
                    if (row.sectionCode == AuditSectionCodes.SUB_KO) return@forEach
                    if (spec.type == com.cspmonitor.app.audit.AuditFieldType.OPTIONS) {
                        val display = spec.options.firstOrNull { it.first == value }?.second ?: value
                        kv(spec.label, display)
                    } else if (spec.type == com.cspmonitor.app.audit.AuditFieldType.DATE) {
                        kv(spec.label, value)
                    } else {
                        kv(spec.label, humanise(value))
                    }
                    handled += spec.key
                }
                state.answers.forEach { (key, value) ->
                    if (key in handled || value.isBlank()) return@forEach
                    if (key.startsWith("total_cash_rolling") || key.startsWith("cash_")) return@forEach
                    if (row.sectionCode == AuditSectionCodes.SUB_KO &&
                        (key.startsWith("op_") || key == "remarks")
                    ) return@forEach
                    kv(prettifyKey(key), humanise(value))
                }
            }

            if (row.sectionCode == AuditSectionCodes.SUB_KO) {
                renderSubKos(details, state.answers)
            }

            if (row.sectionCode == AuditSectionCodes.CASH) {
                renderCash(state.answers)
            }

            if (state.records.isNotEmpty()) {
                state.records.forEachIndexed { index, record ->
                    val prefix = if (record.type == "FEEDBACK") "Customer ${index + 1}" else "Entry ${index + 1}"
                    ensure(24f)
                    c.drawText(prefix, MARGIN + 2f, y + 2f, labelPaint)
                    y += 12f
                    record.values.forEach { (key, value) ->
                        if (value.isBlank()) return@forEach
                        kv(prettifyKey(key), humanise(value), indent = 10f)
                    }
                }
            }

            if (row.sectionCode == AuditSectionCodes.FRAUD_FLAGS) {
                renderFlags(state.answers)
            }

            if (state.remarks.isNotBlank()) {
                wrapped("Section remarks", state.remarks, labelPaint, bodyPaint)
            }

            val evidence = details.evidence
                .filter { it.sectionCode == row.sectionCode }
                .sortedBy { it.capturedAt }
            if (evidence.isNotEmpty()) {
                ensure(20f)
                c.drawText("Evidence (${evidence.size})", MARGIN + 2f, y + 2f, labelPaint)
                y += 14f
                evidence.forEach { item ->
                    val caption = buildString {
                        append(item.displayName.ifBlank { "Evidence" })
                        if (item.description.isNotBlank()) append(" — ").append(item.description)
                    }
                    if (includeImages) {
                        drawEvidence(context, item.uri, caption)
                    } else {
                        kv("Photo", caption, indent = 10f)
                    }
                }
            }

            y += 8f
            ensure(6f)
            c.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, rulePaint)
            y += 12f
        }

        private fun renderSubKos(details: AuditWithDetails, answers: Map<String, String>) {
            val subs = details.operators
                .filter { it.role == AuditRoles.SUB_KO }
                .sortedBy { it.slotIndex }
            if (subs.isEmpty()) {
                ensure(16f)
                c.drawText("No active Sub KO at the time of audit.", MARGIN + 2f, y + 2f, mutedPaint)
                y += 16f
                return
            }
            subs.forEach { op ->
                ensure(30f)
                c.drawText(
                    "Sub KO ${op.slotIndex}: ${op.operatorName.ifBlank { "—" }}",
                    MARGIN + 2f, y + 2f, labelPaint
                )
                y += 12f
                if (op.contactNumber.isNotBlank()) kv("Contact", op.contactNumber, indent = 10f)
                AuditSubKoFields.all.filter { it.key != AuditSubKoFields.NAME && it.key != AuditSubKoFields.CONTACT }
                    .forEach { spec ->
                        val value = answers[AuditSubKoFields.answerKey(op.slotIndex, spec.key)]
                        if (value.isNullOrBlank()) return@forEach
                        kv(spec.label, humanise(value), indent = 10f)
                    }
            }
        }

        private fun renderCash(answers: Map<String, String>) {
            val summary = AuditCash.summary(answers)
            ensure(50f)
            c.drawText("Cash rolling summary", MARGIN + 2f, y + 2f, labelPaint)
            y += 12f
            kv("Total cash rolling", money(summary.totalRolling), indent = 10f)
            kv("Received excess", money(summary.receivedExcess), indent = 10f)
            kv("Paid excess", money(summary.paidExcess), indent = 10f)
            kv("Discrepancy", money(summary.discrepancy), indent = 10f)
            kv("Net difference (received − paid)", money(summary.netDifference), indent = 10f)
            kv("Cash status", summary.status, indent = 10f)
            if (!summary.reason.isNullOrBlank()) {
                wrapped("Cash alert", summary.reason, labelPaint, bodyPaint, indent = 10f)
            }
        }

        private fun renderFlags(answers: Map<String, String>) {
            val raised = AuditFraudFlags.all.filter {
                answers[it.key] == "YES" || answers[it.key] == "OBSERVED" || answers[it.key] == "VERIFIED"
            }
            ensure(16f)
            c.drawText(
                if (raised.isEmpty()) "No fraud indicators observed."
                else "Indicators observed: ${raised.joinToString(", ") { it.label }}",
                MARGIN + 2f, y + 2f,
                if (raised.isEmpty()) mutedPaint else labelPaint
            )
            y += 14f
        }

        private fun drawEvidence(context: Context, rawUri: String, caption: String) {
            val bitmap = loadBitmap(context, rawUri)
            if (bitmap == null) {
                ensure(14f)
                c.drawText("• $caption (file unavailable)", MARGIN + 6f, y + 2f, mutedPaint)
                y += 13f
                return
            }
            try {
                val maxW = CONTENT_WIDTH - 12f
                val maxH = 170f
                val scale = minOf(maxW / bitmap.width, maxH / bitmap.height, 1f)
                val w = bitmap.width * scale
                val h = bitmap.height * scale
                ensure(h + 20f)
                val left = (MARGIN + 6f).toInt()
                val top = y.toInt()
                c.drawBitmap(bitmap, null, Rect(left, top, (MARGIN + 6f + w).toInt(), (y + h).toInt()), null)
                y += h + 4f
                c.drawText(clip(caption, bodyPaint, maxW), MARGIN + 6f, y + 8f, mutedPaint)
                y += 14f
            } catch (_: Throwable) {
                ensure(14f)
                c.drawText("• $caption (photo could not be embedded)", MARGIN + 6f, y + 2f, mutedPaint)
                y += 13f
            } finally {
                bitmap.recycle()
            }
        }

        fun signOff(details: AuditWithDetails) {
            ensure(70f)
            y += 6f
            c.drawText("Declaration", MARGIN, y, sectionPaint)
            y += 14f
            val text = "This report reflects the audit snapshot recorded on ${details.audit.auditDate}. " +
                "Observed flags are indicators only and do not by themselves establish misconduct. " +
                "The submitted audit is preserved with revision history."
            wrapped("", text, labelPaint, mutedPaint)
            ensure(44f)
            y += 22f
            c.drawLine(MARGIN, y, MARGIN + 180f, y, rulePaint)
            c.drawLine(PAGE_WIDTH - MARGIN - 180f, y, PAGE_WIDTH - MARGIN, y, rulePaint)
            y += 12f
            c.drawText("Auditor: ${details.audit.inspectorName.ifBlank { "—" }}", MARGIN, y, mutedPaint)
            c.drawText("Reviewed by: ${details.audit.reviewedBy.ifBlank { "—" }}", PAGE_WIDTH - MARGIN - 180f, y, mutedPaint)
        }

        fun finish() {
            page?.let {
                stampFooter()
                doc.finishPage(it)
            }
            page = null
            canvas = null
        }

        private fun kv(label: String, value: String, indent: Float = 0f) {
            val x = MARGIN + indent
            val valueX = x + 128f
            val lines = wrap(value, bodyPaint, CONTENT_WIDTH - 128f - indent)
            ensure(15f)
            c.drawText(clip(label, labelPaint, 124f), x, y + 9f, labelPaint)
            c.drawText(lines.firstOrNull().orEmpty(), valueX, y + 9f, bodyPaint)
            y += 13f
            lines.drop(1).forEach { line ->
                ensure(13f)
                c.drawText(line, valueX, y + 9f, bodyPaint)
                y += 13f
            }
        }

        private fun wrapped(
            label: String,
            text: String,
            labelStyle: Paint,
            bodyStyle: Paint,
            indent: Float = 0f
        ) {
            if (label.isNotBlank()) {
                ensure(14f)
                c.drawText(label, MARGIN + indent, y + 9f, labelStyle)
                y += 12f
            }
            wrap(text, bodyStyle, CONTENT_WIDTH - indent).forEach { line ->
                ensure(12f)
                c.drawText(line, MARGIN + indent, y + 9f, bodyStyle)
                y += 12f
            }
            y += 2f
        }

        private fun wrap(text: String, paint: Paint, width: Float): List<String> {
            if (text.isBlank()) return listOf("")
            val result = mutableListOf<String>()
            text.split('\n').forEach { paragraph ->
                if (paragraph.isBlank()) {
                    result += ""
                    return@forEach
                }
                var current = StringBuilder()
                paragraph.split(' ').forEach { word ->
                    val candidate = if (current.isEmpty()) word else "$current $word"
                    if (paint.measureText(candidate) <= width) {
                        current = StringBuilder(candidate)
                    } else {
                        if (current.isNotEmpty()) result += current.toString()
                        current = StringBuilder(word)
                    }
                }
                if (current.isNotEmpty()) result += current.toString()
            }
            return result
        }

        private fun clip(text: String, paint: Paint, width: Float): String {
            if (paint.measureText(text) <= width) return text
            var end = text.length
            while (end > 1 && paint.measureText(text.substring(0, end) + "…") > width) end--
            return text.substring(0, end) + "…"
        }

        private fun sectionAnswer(details: AuditWithDetails, code: String, key: String): String =
            details.sections.firstOrNull { it.sectionCode == code }
                ?.let { AuditJson.decodeSection(it.dataJson).answers[key] }
                .orEmpty()

        private fun branchText(audit: com.cspmonitor.app.data.db.AuditEntity): String = runCatching {
            val csp = AuditJson.codec.decodeFromString(
                com.cspmonitor.app.data.db.CspPointEntity.serializer(),
                audit.cspSnapshotJson
            )
            listOf(csp.branchName, csp.branchCode).filter { it.isNotBlank() }.joinToString(" · ")
        }.getOrNull().orEmpty().ifBlank { "—" }
    }

    private fun loadBitmap(context: Context, rawUri: String): Bitmap? = runCatching {
        val uri = Uri.parse(rawUri)
        val stream: InputStream? = when (uri.scheme) {
            "file" -> uri.path?.let { java.io.File(it).takeIf(java.io.File::exists)?.inputStream() }
            null -> java.io.File(rawUri).takeIf(java.io.File::exists)?.inputStream()
            else -> context.contentResolver.openInputStream(uri)
        }
        stream?.use { input ->
            val options = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeStream(input, null, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) return@use null
            var sample = 1
            while (options.outWidth / sample > 720 || options.outHeight / sample > 720) sample *= 2
            val reopen: InputStream? = when (uri.scheme) {
                "file" -> uri.path?.let { java.io.File(it).takeIf(java.io.File::exists)?.inputStream() }
                null -> java.io.File(rawUri).takeIf(java.io.File::exists)?.inputStream()
                else -> context.contentResolver.openInputStream(uri)
            }
            reopen?.use { bitmapStream ->
                BitmapFactory.decodeStream(
                    bitmapStream,
                    null,
                    BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
                        inDither = false
                    }
                )
            }
        }
    }.getOrNull()

    private fun humanise(value: String): String = when (value) {
        "YES" -> "Yes"
        "NO" -> "No"
        "NA" -> "N/A"
        "PASS" -> "Pass"
        "FAIL" -> "Fail"
        else -> value
    }

    private fun prettifyKey(key: String): String =
        key.removePrefix("op_")
            .replace(Regex("_\\d+_"), " ")
            .split('_')
            .joinToString(" ") { piece -> piece.replaceFirstChar { it.uppercaseChar() } }

    private fun formatMillis(value: Long?): String {
        if (value == null || value <= 0L) return "—"
        val format = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US)
        return format.format(Date(value))
    }

    private fun money(value: Double): String = String.format(Locale.US, "INR %.2f", value)
}
