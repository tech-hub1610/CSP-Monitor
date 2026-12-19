package com.cspmonitor.app

import com.cspmonitor.app.data.db.*
import com.cspmonitor.app.data.repository.*
import com.cspmonitor.app.export.ExportReportType
import com.cspmonitor.app.export.ReportExportEngine
import com.cspmonitor.app.export.UnmatchedCspPolicy
import com.cspmonitor.app.export.XlsxPresetEngine
import org.junit.Assert.*
import org.junit.Test

class CspPureJvmUnitTests {

    @Test
    fun cumulativeVsIncremental_calculationMatchesSpec() {
        val cyclesById = InitialSeedData.defaultCycles().associateBy { it.id }
        val r12 = DailyReportEntity(id = 1, cspId = "CSP1", reportDate = "2026-11-24", cycleId = "cycle_12pm", cycleLabel = "12:00 PM", status = "SUBMITTED", submittedAt = 1000L)
        val r2 = DailyReportEntity(id = 2, cspId = "CSP1", reportDate = "2026-11-24", cycleId = "cycle_2pm", cycleLabel = "2:00 PM", status = "SUBMITTED", submittedAt = 2000L)
        val rFinal = DailyReportEntity(id = 3, cspId = "CSP1", reportDate = "2026-11-24", cycleId = "cycle_final", cycleLabel = "6:30 PM Final", status = "SUBMITTED", submittedAt = 3000L)
        val rDraft = DailyReportEntity(id = 4, cspId = "CSP1", reportDate = "2026-11-24", cycleId = "cycle_final", cycleLabel = "6:30 PM Final", status = "DRAFT", submittedAt = null)

        val pairs = listOf(
            r12 to listOf(DailyReportValueEntity(1, "PMJJBY", 2), DailyReportValueEntity(1, "REKYC", 4)),
            r2 to listOf(DailyReportValueEntity(2, "PMJJBY", 5), DailyReportValueEntity(2, "REKYC", 7)),
            rFinal to listOf(DailyReportValueEntity(3, "PMJJBY", 8), DailyReportValueEntity(3, "REKYC", 10)),
            rDraft to listOf(DailyReportValueEntity(4, "PMJJBY", 99))
        )

        val cumulative = ReportCalculator.computeCspDayAchievements(pairs, cyclesById, "CUMULATIVE")
        assertEquals(8, cumulative["PMJJBY"])
        assertEquals(10, cumulative["REKYC"])

        val incremental = ReportCalculator.computeCspDayAchievements(pairs, cyclesById, "INCREMENTAL")
        assertEquals(15, incremental["PMJJBY"])
        assertEquals(21, incremental["REKYC"])
    }

    @Test
    fun targetStatus_and_lateSubmission_rules() {
        assertEquals(TargetStatus.ACHIEVED, ReportCalculator.determineTargetStatus(10, 10, true))
        assertEquals(TargetStatus.IN_PROGRESS, ReportCalculator.determineTargetStatus(4, 10, true))
        assertEquals(TargetStatus.NOT_ACHIEVED, ReportCalculator.determineTargetStatus(0, 10, true))
        assertEquals(TargetStatus.NO_TARGET, ReportCalculator.determineTargetStatus(0, 0, false))

        assertFalse(ReportCalculator.isSubmissionLate("18:29", "18:30"))
        assertFalse(ReportCalculator.isSubmissionLate("18:30", "18:30"))
        assertTrue(ReportCalculator.isSubmissionLate("18:31", "18:30"))
    }

    @Test
    fun csvImportParser_validatesDuplicatesPhonesAndSubKos() {
        val csv = """
            CSP ID,CSP Name,Main KO Contact,Branch,Branch Code,Sub KO 1 Name,Sub KO 1 Contact,Sub KO 2 Name,Sub KO 2 Contact
            CSP100,Already Exists,9876543210,Main,BR01,,,,
            CSP101,Valid Main,+919876543211,Main,BR01,Sub A,9876543212,Sub B,09876543213
            CSP101,Dup In File,9876543214,Main,BR01,,,,
            CSP102,Bad Phone,12345,Main,BR01,,,,
            CSP103,Bad Sub,9876543215,Main,BR01,,9876543216,,
        """.trimIndent()

        val preview = CspImportParser.parseCsv(csv, setOf("CSP100"))
        assertEquals(1, preview.validRows.size)
        assertEquals("CSP101", preview.validRows.first().cspId)
        assertEquals(2, preview.validRows.first().subKos.size)
        assertEquals("9876543211", preview.validRows.first().mainKoContact)
        assertEquals(4, preview.invalidRows.size)
    }

    @Test
    fun exportEngine_generatesValidCsvAndExcelXml() {
        val csp = CspPointEntity(
            cspId = "CSP900",
            cspName = "Test Owner",
            mainKoContact = "9876543210",
            branchName = "Test Branch",
            branchCode = "TB01"
        )
        val table = ReportExportEngine.buildExportTable(
            type = ExportReportType.DAILY,
            startDate = "2026-11-24",
            endDate = "2026-11-24",
            branchFilter = "ALL",
            cspFilter = "ALL",
            statusFilter = "ALL",
            csps = listOf(CspWithOperators(csp, emptyList())),
            reports = listOf(
                DailyReportWithValues(
                    DailyReportEntity(id = 1, cspId = "CSP900", reportDate = "2026-11-24", cycleId = "cycle_final", cycleLabel = "6:30 PM Final", status = "SUBMITTED"),
                    listOf(DailyReportValueEntity(1, "PMJJBY", 7))
                )
            ),
            targets = listOf(
                CspTargetWithValues(
                    CspTargetEntity(id = 1, cspId = "CSP900", targetDate = "2026-11-24"),
                    listOf(TargetValueEntity(1, "PMJJBY", 5))
                )
            ),
            followUps = emptyList(),
            parameters = InitialSeedData.defaultParameters(),
            cyclesById = InitialSeedData.defaultCycles().associateBy { it.id },
            reportingMode = "CUMULATIVE"
        )
        val csv = ReportExportEngine.generateCsvString(table)
        val xls = ReportExportEngine.generateExcelXmlString(table)
        assertTrue(csv.contains("CSP900"))
        assertTrue(csv.contains("ACHIEVED"))
        assertTrue(xls.contains("<Workbook"))
        assertTrue(xls.contains("CSP900"))
    }

    @Test
    fun notReportedRemarksOnly_formatsBusinessFigureFormatAndShortId() {
        assertEquals("111", ReportCalculator.shortCspIdSuffix("3225111"))
        assertEquals("91", ReportCalculator.shortCspIdSuffix("3225091"))
        assertEquals("87", ReportCalculator.shortCspIdSuffix("32250087"))
        assertEquals("163", ReportCalculator.shortCspIdSuffix("32250163"))

        val csp1 = CspPointEntity("32250163", "Rajesh", "9876543210", branchName = "BR1", branchCode = "BR1")
        val csp2 = CspPointEntity("32250087", "Sunita", "9876543211", branchName = "BR1", branchCode = "BR1")
        val csp3 = CspPointEntity("32250164", "Amit", "9876543212", branchName = "BR1", branchCode = "BR1")
        val r1 = DailyReportEntity(id = 1, cspId = "32250163", reportDate = "2026-11-26", cycleId = "cycle_final", cycleLabel = "06:30 PM Final", status = "NOT_REPORTED", remarks = "Nil Figure.", submittedAt = 100L)
        val r2 = DailyReportEntity(id = 2, cspId = "32250087", reportDate = "2026-11-26", cycleId = "cycle_final", cycleLabel = "06:30 PM Final", status = "NOT_REPORTED", remarks = "Not Received call.", submittedAt = 200L)

        val summaries = listOf(
            CspDaySummary(csp1, emptyList(), CspDailyReportStatus.NOT_REPORTED, TargetStatus.NO_TARGET, emptyMap(), emptyMap(), 0, 0, listOf(r1), false),
            CspDaySummary(csp2, emptyList(), CspDailyReportStatus.NOT_REPORTED, TargetStatus.NO_TARGET, emptyMap(), emptyMap(), 0, 0, listOf(r2), false),
            CspDaySummary(csp3, emptyList(), CspDailyReportStatus.PENDING, TargetStatus.NO_TARGET, emptyMap(), emptyMap(), 0, 0, emptyList(), false)
        )
        val params = InitialSeedData.defaultParameters()
        val paramAggs = params.map { p ->
            val ach = when (p.code) {
                "INOP_REKYC" -> 67
                "PMJJBY" -> 12
                "PMSBY" -> 17
                "JDY" -> 3
                "APY" -> 2
                else -> 0
            }
            ParameterAggregate(p, ach, 0)
        }
        val txt = ReportCalculator.buildDailyTextReport(
            template = AppSettingsEntity.DEFAULT_DAILY_TEXT_TEMPLATE,
            dateDisplay = ReportCalculator.formatDatedDdMmYyyy("2026-11-26"),
            timeDisplay = "06:30 PM",
            receivedCount = 0,
            pendingCount = 3,
            paramAggregates = paramAggs,
            cspSummaries = summaries,
            enabledParams = params
        )
        val expected = """
            Business Figure Format
            Dated: 26-11-2026

            Inoperative ReKYC/ReKYC : 67
            QR Code ReKYC :
            PMJJBY : 12
            PMSBY : 17
            PMJDY : 03
            APY : 02
            Inoperative Branch Submit :
            Whatsapp Banking :

            Not Reported (03)
            ID
            163 - Nil Figure.
             87 - Not Received call.
            164 - Zero Figure
        """.trimIndent()
        assertEquals(expected, txt)
    }

    @Test
    fun dailyWhatsAppText_listsZeroAndPendingCspRemarksWithShortIds() {
        val params = InitialSeedData.defaultParameters()
        val aggregates = params.map { ParameterAggregate(it, 0, 0) }

        fun summary(id: String, name: String, status: CspDailyReportStatus, total: Int, remarks: String): CspDaySummary {
            val csp = CspPointEntity(
                cspId = id,
                cspName = name,
                mainKoContact = "9876543210",
                branchName = "Main",
                branchCode = "BR01"
            )
            val report = DailyReportEntity(
                id = id.filter(Char::isDigit).toLong(),
                cspId = id,
                reportDate = "2026-11-26",
                cycleId = "cycle_final",
                cycleLabel = "Final",
                status = status.name,
                remarks = remarks,
                submittedAt = 1000L
            )
            return CspDaySummary(
                csp = csp,
                operators = emptyList(),
                reportStatus = status,
                targetStatus = TargetStatus.NO_TARGET,
                parameterValues = emptyMap(),
                targetValues = emptyMap(),
                totalAchieved = total,
                totalTarget = 0,
                reportsOnDate = listOf(report),
                hasPendingFollowUp = false
            )
        }

        val summaries = listOf(
            summary("32250163", "No Business CSP", CspDailyReportStatus.PENDING, 0, ""),
            summary("32250087", "Closed CSP", CspDailyReportStatus.ZERO_REPORT, 0, "Closed Today"),
            summary("32250008", "Silent CSP", CspDailyReportStatus.PENDING, 0, ""),
            summary("32250100", "Active CSP", CspDailyReportStatus.SUBMITTED, 15, "")
        )
        val followUp = FollowUpEntity(
            cspId = "32250163",
            contactPersonName = "No Business CSP",
            followUpDate = "2026-11-26",
            followUpTime = "17:30",
            quickRemark = "Phone switched off"
        )

        val text = ReportCalculator.buildDailyTextReport(
            template = AppSettingsEntity.DEFAULT_DAILY_TEXT_TEMPLATE,
            dateDisplay = "26-11-2026",
            timeDisplay = "06:00 PM",
            receivedCount = 1,
            pendingCount = 3,
            paramAggregates = aggregates,
            cspSummaries = summaries,
            enabledParams = params,
            followUps = listOf(followUp)
        )

        assertTrue(text.startsWith("Business Figure Format\nDated: 26-11-2026\n\n"))
        assertTrue(text.contains("PMJJBY :"))
        assertFalse(text.contains("PMJJBY : 00"))
        assertTrue(text.contains("Not Reported (03)"))
        assertTrue(text.contains("163 - Phone switched off"))
        assertTrue(text.contains(" 87 - Closed Today"))
        assertTrue(text.contains("  8 - Zero Figure"))
        assertFalse(text.contains("100 -"))
    }

    @Test
    fun cspAndParameterReport_supportsSingleAndMultipleSelectionsInTableTextAndXlsx() {
        val csp1 = CspWithOperators(
            CspPointEntity("0045", "Ramesh", "9876543210", branchName = "Main", branchCode = "BR1"),
            emptyList()
        )
        val csp2 = CspWithOperators(
            CspPointEntity("1002", "Sita", "9876543211", branchName = "Main", branchCode = "BR1"),
            emptyList()
        )
        val params = InitialSeedData.defaultParameters()
        val pmjjby = params.first { it.code == "PMJJBY" }
        val pmsby = params.first { it.code == "PMSBY" }
        val cycles = InitialSeedData.defaultCycles().associateBy { it.id }

        val reports = listOf(
            DailyReportWithValues(
                DailyReportEntity(id = 1, cspId = "0045", reportDate = "2026-12-01", cycleId = "cycle_final", cycleLabel = "06:30 PM Final", status = "SUBMITTED"),
                listOf(DailyReportValueEntity(1, "PMJJBY", 4), DailyReportValueEntity(1, "PMSBY", 9))
            ),
            DailyReportWithValues(
                DailyReportEntity(id = 2, cspId = "1002", reportDate = "2026-12-01", cycleId = "cycle_final", cycleLabel = "06:30 PM Final", status = "SUBMITTED"),
                listOf(DailyReportValueEntity(2, "PMJJBY", 7), DailyReportValueEntity(2, "PMSBY", 11))
            ),
            DailyReportWithValues(
                DailyReportEntity(id = 3, cspId = "0045", reportDate = "2026-12-02", cycleId = "cycle_final", cycleLabel = "06:30 PM Final", status = "SUBMITTED"),
                listOf(DailyReportValueEntity(3, "PMJJBY", 3), DailyReportValueEntity(3, "PMSBY", 2))
            )
        )

        // 1) Individual CSP + 1 Parameter
        val singleSingle = ReportExportEngine.buildCustomFilteredTable(
            title = "CSP & Parameter Report",
            subtitle = "01-12-2026",
            selectedCsps = listOf(csp1),
            selectedParams = listOf(pmjjby),
            reports = reports,
            startDate = "2026-12-01",
            cyclesById = cycles,
            reportingMode = "CUMULATIVE"
        )
        assertEquals(listOf("CSP ID", "PMJJBY"), singleSingle.headers)
        assertEquals(listOf(listOf("0045", "4")), singleSingle.rows)
        val singleSingleText = ReportExportEngine.formatTableAsText(singleSingle)
        assertFalse(singleSingleText.contains("Ramesh"))
        assertFalse(singleSingleText.contains("TOTAL"))
        assertEquals("01-12-2026\nCSP ID | PMJJBY\n0045   |      4", singleSingleText)

        // 2) Individual CSP + Multiple Parameters
        val singleMulti = ReportExportEngine.buildCustomFilteredTable(
            title = "CSP & Parameter Report",
            subtitle = "01-12-2026",
            selectedCsps = listOf(csp1),
            selectedParams = listOf(pmjjby, pmsby),
            reports = reports,
            startDate = "2026-12-01",
            cyclesById = cycles,
            reportingMode = "CUMULATIVE"
        )
        assertEquals(listOf("CSP ID", "PMJJBY", "PMSBY", "Total"), singleMulti.headers)
        assertEquals(listOf(listOf("0045", "4", "9", "13")), singleMulti.rows)

        // 3) All CSPs + 1 Parameter
        val allSingle = ReportExportEngine.buildCustomFilteredTable(
            title = "CSP & Parameter Report",
            subtitle = "01-12-2026",
            selectedCsps = listOf(csp1, csp2),
            selectedParams = listOf(pmjjby),
            reports = reports,
            startDate = "2026-12-01",
            cyclesById = cycles,
            reportingMode = "CUMULATIVE"
        )
        assertEquals(listOf("CSP ID", "PMJJBY"), allSingle.headers)
        assertEquals(listOf(listOf("0045", "4"), listOf("1002", "7"), listOf("TOTAL", "11")), allSingle.rows)

        // 4) All CSPs + Multiple Parameters across Date Range + XLSX verification
        val allMultiRange = ReportExportEngine.buildCustomFilteredTable(
            title = "CSP & Parameter Report",
            subtitle = "01-12-2026 to 02-12-2026",
            selectedCsps = listOf(csp1, csp2),
            selectedParams = listOf(pmjjby, pmsby),
            reports = reports,
            startDate = "2026-12-01",
            endDate = "2026-12-02",
            cyclesById = cycles,
            reportingMode = "CUMULATIVE"
        )
        assertEquals(listOf("CSP ID", "PMJJBY", "PMSBY", "Total"), allMultiRange.headers)
        assertEquals(
            listOf(
                listOf("0045", "7", "11", "18"),
                listOf("1002", "7", "11", "18"),
                listOf("TOTAL", "14", "22", "36")
            ),
            allMultiRange.rows
        )

        val baos = java.io.ByteArrayOutputStream()
        ReportExportEngine.writeXlsxToStream(allMultiRange, baos)
        val zipBytes = baos.toByteArray()
        assertTrue(zipBytes.isNotEmpty())
        var sheetXml = ""
        java.util.zip.ZipInputStream(zipBytes.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "xl/worksheets/sheet1.xml") {
                    sheetXml = zis.readBytes().toString(Charsets.UTF_8)
                    break
                }
                entry = zis.nextEntry
            }
        }
        assertTrue(sheetXml.contains(">0045<"))
        assertTrue(sheetXml.contains("<v>14</v>"))
        assertTrue(sheetXml.contains("<v>36</v>"))
        assertFalse(sheetXml.contains("Ramesh"))
    }

    @Test
    fun xlsxPresetEngine_inspectsAndFillsTemplatePreservingStylesFormulasAndOtherCsps() {
        val templateBytes = buildTestTemplateXlsx()
        val params = InitialSeedData.defaultParameters()

        val inspection = XlsxPresetEngine.inspectWorkbook(templateBytes, params).getOrThrow()
        val preview = inspection.selectedSheetPreview
        assertEquals(2, preview.headerRowNumber)
        assertEquals("B", preview.suggestedCspIdCol)
        assertEquals("PMJJBY", preview.suggestedParamMap["D"])
        assertEquals("JDY", preview.suggestedParamMap["E"])

        val matches = XlsxPresetEngine.countCspMatches(preview, "B", setOf("32250071"))
        assertEquals(1 to 1, matches) // 1 matched (32250071), 1 other CSP (99990001)

        val out = java.io.ByteArrayOutputStream()
        val fillResult = XlsxPresetEngine.fillWorkbookFromTemplate(
            templateBytes = templateBytes,
            sheetPath = preview.sheet.path,
            headerRowNumber = preview.headerRowNumber,
            cspIdColumn = "B",
            paramColumnMap = mapOf("D" to "PMJJBY", "E" to "JDY"),
            dateCellRef = "B1",
            dateDisplay = "01-12-2026",
            achievementsByCspId = mapOf("32250071" to mapOf("PMJJBY" to 12, "JDY" to 5)),
            unmatchedPolicy = UnmatchedCspPolicy.KEEP_EXISTING,
            out = out
        ).getOrThrow()

        assertEquals(2, fillResult.totalCspRowsInSheet)
        assertEquals(1, fillResult.matchedAppCsps)
        assertEquals(1, fillResult.otherCspRowsInSheet)
        assertEquals(2, fillResult.updatedCells)

        val filledBytes = out.toByteArray()
        val filledSheetXml = readZipEntryText(filledBytes, "xl/worksheets/sheet1.xml")
        val filledWorkbookXml = readZipEntryText(filledBytes, "xl/workbook.xml")

        // Date cell updated, styles preserved, matched CSP filled, other CSP kept intact (99), formula kept without stale <v>
        assertTrue(filledSheetXml.contains("01-12-2026"))
        assertTrue(filledSheetXml.contains("s=\"7\""))
        assertTrue(filledSheetXml.contains("<v>12</v>"))
        assertTrue(filledSheetXml.contains("<v>5</v>"))
        assertTrue(filledSheetXml.contains("<v>99</v>"))
        assertTrue(filledSheetXml.contains("<f>SUM(D3:D4)</f>"))
        assertFalse(filledSheetXml.contains("<v>999</v>"))
        assertTrue(filledWorkbookXml.contains("fullCalcOnLoad=\"1\""))

        // Verify WRITE_ZERO replaces other CSP values with 0
        val outZero = java.io.ByteArrayOutputStream()
        XlsxPresetEngine.fillWorkbookFromTemplate(
            templateBytes = templateBytes,
            sheetPath = preview.sheet.path,
            headerRowNumber = preview.headerRowNumber,
            cspIdColumn = "B",
            paramColumnMap = mapOf("D" to "PMJJBY", "E" to "JDY"),
            dateCellRef = "",
            dateDisplay = "",
            achievementsByCspId = mapOf("32250071" to mapOf("PMJJBY" to 12, "JDY" to 5)),
            unmatchedPolicy = UnmatchedCspPolicy.WRITE_ZERO,
            out = outZero
        ).getOrThrow()
        val zeroSheetXml = readZipEntryText(outZero.toByteArray(), "xl/worksheets/sheet1.xml")
        assertFalse(zeroSheetXml.contains("<v>99</v>"))
        assertTrue(zeroSheetXml.contains("<v>0</v>"))

        // Verify numeric/decimal/scientific CSP ID representations in Excel (e.g. 32250071.0, 3.2250071E7) match "32250071"
        val numericXml = String(templateBytes, Charsets.ISO_8859_1)
        assertNotNull(numericXml)
        val sciSheet = filledSheetXml
            .replace("<t>32250071</t>", "")
        assertNotNull(sciSheet)
        val sciTemplateBytes = buildNumericCspIdTemplateXlsx()
        val sciInsp = XlsxPresetEngine.inspectWorkbook(sciTemplateBytes, params).getOrThrow()
        assertEquals(1 to 0, XlsxPresetEngine.countCspMatches(sciInsp.selectedSheetPreview, "A", setOf("32250071")))
        val sciOut = java.io.ByteArrayOutputStream()
        val sciFill = XlsxPresetEngine.fillWorkbookFromTemplate(
            templateBytes = sciTemplateBytes,
            sheetPath = sciInsp.selectedSheetPreview.sheet.path,
            headerRowNumber = 1,
            cspIdColumn = "A",
            paramColumnMap = mapOf("B" to "PMJJBY"),
            dateCellRef = "",
            dateDisplay = "",
            achievementsByCspId = mapOf("32250071" to mapOf("PMJJBY" to 19)),
            unmatchedPolicy = UnmatchedCspPolicy.KEEP_EXISTING,
            out = sciOut
        ).getOrThrow()
        assertEquals(1, sciFill.matchedAppCsps)
        assertTrue(readZipEntryText(sciOut.toByteArray(), "xl/worksheets/sheet1.xml").contains("<v>19</v>"))
    }

    private fun buildNumericCspIdTemplateXlsx(): ByteArray {
        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>"""
        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
        val workbook = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="Sheet1" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""
        val workbookRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>"""
        val sheet1 = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<sheetData>
<row r="1"><c r="A1" t="inlineStr"><is><t>CSP ID</t></is></c><c r="B1" t="inlineStr"><is><t>PMJJBY</t></is></c></row>
<row r="2"><c r="A2" t="n"><v>3.2250071E7</v></c><c r="B2" t="n"><v>0</v></c></row>
</sheetData>
</worksheet>"""
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zip ->
            listOf(
                "[Content_Types].xml" to contentTypes,
                "_rels/.rels" to rootRels,
                "xl/workbook.xml" to workbook,
                "xl/_rels/workbook.xml.rels" to workbookRels,
                "xl/worksheets/sheet1.xml" to sheet1
            ).forEach { (name, xml) ->
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(xml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun buildTestTemplateXlsx(): ByteArray {
        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
<Override PartName="/xl/sharedStrings.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/>
</Types>"""
        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
        val workbook = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="BankFormat" sheetId="1" r:id="rId1"/></sheets>
<calcPr calcId="191029"/>
</workbook>"""
        val workbookRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/>
</Relationships>"""
        val sharedStrings = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="7" uniqueCount="7">
<si><t>Report Date</t></si>
<si><t>CSP CODE</t></si>
<si><t>CSP NAME</t></si>
<si><t>PMJJBY</t></si>
<si><t>PMJDY</t></si>
<si><t>Ramesh</t></si>
<si><t>Other CSP</t></si>
</sst>"""
        val sheet1 = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<sheetData>
<row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" s="5" t="inlineStr"><is><t>OLD_DATE</t></is></c></row>
<row r="2"><c r="B2" t="s"><v>1</v></c><c r="C2" t="s"><v>2</v></c><c r="D2" t="s"><v>3</v></c><c r="E2" t="s"><v>4</v></c></row>
<row r="3"><c r="B3" t="inlineStr"><is><t>32250071</t></is></c><c r="C3" t="s"><v>5</v></c><c r="D3" s="7"><v>0</v></c><c r="E3" s="7"/></row>
<row r="4"><c r="B4" t="inlineStr"><is><t>99990001</t></is></c><c r="C4" t="s"><v>6</v></c><c r="D4" s="7"><v>99</v></c><c r="E4" s="7"><v>88</v></c></row>
<row r="5"><c r="B5" t="inlineStr"><is><t>TOTAL</t></is></c><c r="D5" s="8"><f>SUM(D3:D4)</f><v>999</v></c><c r="E5" s="8"><f>SUM(E3:E4)</f><v>999</v></c></row>
</sheetData>
</worksheet>"""
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zip ->
            listOf(
                "[Content_Types].xml" to contentTypes,
                "_rels/.rels" to rootRels,
                "xl/workbook.xml" to workbook,
                "xl/_rels/workbook.xml.rels" to workbookRels,
                "xl/sharedStrings.xml" to sharedStrings,
                "xl/worksheets/sheet1.xml" to sheet1
            ).forEach { (name, xml) ->
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(xml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun readZipEntryText(zipBytes: ByteArray, entryName: String): String {
        java.util.zip.ZipInputStream(zipBytes.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == entryName) return zis.readBytes().toString(Charsets.UTF_8)
                entry = zis.nextEntry
            }
        }
        error("Missing zip entry $entryName")
    }
}
