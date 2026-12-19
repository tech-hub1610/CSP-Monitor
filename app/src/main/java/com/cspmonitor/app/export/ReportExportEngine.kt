package com.cspmonitor.app.export

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import com.cspmonitor.app.data.db.*
import com.cspmonitor.app.data.repository.ReportCalculator
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class ExportReportType(val label: String) {
    DAILY("Daily Report"),
    WEEKLY("Weekly Summary"),
    MONTHLY("Monthly Summary"),
    CSP_PERFORMANCE("CSP Performance"),
    TARGET_ACHIEVEMENT("Target Achievement"),
    REPORTING_COMPLIANCE("Reporting Compliance"),
    PARAMETER_ANALYSIS("Parameter Analysis"),
    FOLLOW_UP_REPORT("Follow-up Report"),
    CSP_DIRECTORY("CSP Directory"),
    REPORT_HISTORY("Report History")
}

enum class ExportFormat(val label: String, val ext: String, val mime: String) {
    PDF("PDF Document", "pdf", "application/pdf"),
    CSV("CSV Spreadsheet", "csv", "text/csv"),
    EXCEL("Excel Compatible (.xls)", "xls", "application/vnd.ms-excel"),
    XLSX("Excel Workbook (.xlsx)", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    IMAGE("PNG Table Image", "png", "image/png")
}

data class ExportTableData(
    val title: String,
    val subtitle: String,
    val summaryStats: List<Pair<String, String>>,
    val headers: List<String>,
    val rows: List<List<String>>
)

object ReportExportEngine {

    fun buildExportTable(
        type: ExportReportType,
        startDate: String,
        endDate: String,
        branchFilter: String,
        cspFilter: String,
        statusFilter: String,
        csps: List<CspWithOperators>,
        reports: List<DailyReportWithValues>,
        targets: List<CspTargetWithValues>,
        followUps: List<FollowUpEntity>,
        parameters: List<ReportParameterEntity>,
        cyclesById: Map<String, ReportCycleEntity>,
        reportingMode: String
    ): ExportTableData {
        val enabledParams = parameters.filter { it.isEnabled }.sortedBy { it.sortOrder }
        val filteredCsps = csps.filter {
            (branchFilter == "ALL" || it.csp.branchCode == branchFilter) &&
                (cspFilter == "ALL" || it.csp.cspId == cspFilter)
        }
        val cspIds = filteredCsps.map { it.csp.cspId }.toSet()
        val rangeReports = reports.filter {
            it.report.cspId in cspIds &&
                it.report.reportDate in startDate..endDate
        }
        val rangeTargets = targets.filter {
            it.target.cspId in cspIds &&
                it.target.targetDate in startDate..endDate
        }

        val subtitle = "Period: $startDate to $endDate • Mode: $reportingMode • Branch: $branchFilter"

        return when (type) {
            ExportReportType.CSP_DIRECTORY -> {
                val headers = listOf("CSP ID", "CSP Name (Main KO)", "Contact", "Branch", "Code", "Sub KOs", "Status")
                val rows = filteredCsps.map { item ->
                    val subs = item.operators.filter { it.role == "SUB_KO" && it.isActive }
                    listOf(
                        item.csp.cspId,
                        item.csp.cspName,
                        item.csp.mainKoContact,
                        item.csp.branchName,
                        item.csp.branchCode,
                        if (subs.isEmpty()) "None" else subs.joinToString("; ") { "${it.operatorName} (${it.contactNumber})" },
                        if (item.csp.isActive) "Active" else "Inactive"
                    )
                }
                ExportTableData(
                    title = "CSP Monitor — CSP Directory",
                    subtitle = subtitle,
                    summaryStats = listOf(
                        "Total CSPs" to filteredCsps.size.toString(),
                        "Active" to filteredCsps.count { it.csp.isActive }.toString(),
                        "Inactive" to filteredCsps.count { !it.csp.isActive }.toString()
                    ),
                    headers = headers,
                    rows = rows
                )
            }

            ExportReportType.FOLLOW_UP_REPORT -> {
                val list = followUps.filter { it.cspId in cspIds && it.followUpDate in startDate..endDate }
                val cspNames = csps.associate { it.csp.cspId to it.csp.cspName }
                ExportTableData(
                    title = "CSP Monitor — Follow-up Report",
                    subtitle = subtitle,
                    summaryStats = listOf(
                        "Total Follow-ups" to list.size.toString(),
                        "Pending" to list.count { it.status == "PENDING" || it.status == "FOLLOW_UP_LATER" }.toString(),
                        "Completed" to list.count { it.status == "COMPLETED" }.toString(),
                        "Escalated" to list.count { it.status == "ESCALATED" }.toString()
                    ),
                    headers = listOf("Date", "Time", "CSP ID", "CSP Name", "Contact Person", "Method", "Quick Remark", "Status", "Next Follow-up"),
                    rows = list.map { f ->
                        listOf(
                            f.followUpDate, f.followUpTime, f.cspId, cspNames[f.cspId].orEmpty(),
                            "${f.contactPersonName} (${f.contactRole})", f.contactMethod, f.quickRemark,
                            f.status, f.nextFollowUpDateTime ?: "-"
                        )
                    }
                )
            }

            ExportReportType.REPORT_HISTORY -> {
                val cspNames = csps.associate { it.csp.cspId to it.csp.cspName }
                val headers = listOf("Date", "CSP ID", "CSP Name", "Cycle", "Status", "Attribution") +
                    enabledParams.map { it.shortName } + listOf("Total", "Remarks")
                val rows = rangeReports.filter {
                    statusFilter == "ALL" || it.report.status == statusFilter
                }.map { rw ->
                    val valMap = rw.values.associate { it.parameterCode to it.value }
                    val paramVals = enabledParams.map { (valMap[it.code] ?: 0).toString() }
                    val total = enabledParams.sumOf { valMap[it.code] ?: 0 }
                    listOf(
                        rw.report.reportDate,
                        rw.report.cspId,
                        cspNames[rw.report.cspId].orEmpty(),
                        rw.report.cycleLabel,
                        rw.report.status,
                        rw.report.attributedOperatorName
                    ) + paramVals + listOf(total.toString(), rw.report.remarks)
                }
                ExportTableData(
                    title = "CSP Monitor — Report History",
                    subtitle = subtitle,
                    summaryStats = listOf(
                        "Records" to rows.size.toString(),
                        "Submitted" to rangeReports.count { it.report.status == "SUBMITTED" }.toString(),
                        "Late" to rangeReports.count { it.report.isLate }.toString(),
                        "Partial" to rangeReports.count { it.report.isPartial }.toString()
                    ),
                    headers = headers,
                    rows = rows
                )
            }

            ExportReportType.PARAMETER_ANALYSIS -> {
                val byCspDate = rangeReports.groupBy { it.report.cspId to it.report.reportDate }
                val paramAch = mutableMapOf<String, Int>()
                byCspDate.values.forEach { dayReports ->
                    val pairs = dayReports.map { it.report to it.values }
                    val ach = ReportCalculator.computeCspDayAchievements(pairs, cyclesById, reportingMode)
                    ach.forEach { (k, v) -> paramAch[k] = (paramAch[k] ?: 0) + v }
                }
                val paramTargets = mutableMapOf<String, Int>()
                rangeTargets.forEach { tw ->
                    tw.values.forEach { tv -> paramTargets[tv.parameterCode] = (paramTargets[tv.parameterCode] ?: 0) + tv.targetValue }
                }
                val rows = enabledParams.map { p ->
                    val ach = paramAch[p.code] ?: 0
                    val tgt = paramTargets[p.code] ?: 0
                    val rem = (tgt - ach).coerceAtLeast(0)
                    val pct = if (tgt > 0) "${(ach * 100) / tgt}%" else "N/A"
                    listOf(p.displayName, ach.toString(), tgt.toString(), rem.toString(), pct)
                }
                ExportTableData(
                    title = "CSP Monitor — Parameter Analysis",
                    subtitle = subtitle,
                    summaryStats = listOf(
                        "Total Achievement" to paramAch.values.sum().toString(),
                        "Total Target" to paramTargets.values.sum().toString()
                    ),
                    headers = listOf("Parameter", "Achieved", "Target", "Remaining", "Achievement %"),
                    rows = rows
                )
            }

            ExportReportType.REPORTING_COMPLIANCE -> {
                val headers = listOf("CSP ID", "CSP Name", "Branch", "Submitted Days", "On-Time", "Partial", "Late", "Compliance %")
                val rows = filteredCsps.map { item ->
                    val mine = rangeReports.filter { it.report.cspId == item.csp.cspId && it.report.status != "DRAFT" }
                    val days = mine.map { it.report.reportDate }.distinct().size
                    val onTime = mine.count { !it.report.isLate && !it.report.isPartial }
                    val partial = mine.count { it.report.isPartial }
                    val late = mine.count { it.report.isLate }
                    val comp = if (mine.isNotEmpty()) "${(onTime * 100) / mine.size}%" else "0%"
                    listOf(item.csp.cspId, item.csp.cspName, item.csp.branchCode, days.toString(), onTime.toString(), partial.toString(), late.toString(), comp)
                }
                ExportTableData(
                    title = "CSP Monitor — Reporting Compliance",
                    subtitle = subtitle,
                    summaryStats = listOf(
                        "Total CSPs" to filteredCsps.size.toString(),
                        "Reports Analyzed" to rangeReports.size.toString()
                    ),
                    headers = headers,
                    rows = rows
                )
            }

            else -> {
                // DAILY, WEEKLY, MONTHLY, CSP_PERFORMANCE, TARGET_ACHIEVEMENT
                val headers = listOf("CSP ID", "CSP Name", "Branch", "Status") +
                    enabledParams.map { it.shortName } +
                    listOf("Total Ach", "Total Target", "Ach %", "Target Status")

                var grandAch = 0
                var grandTgt = 0
                val rows = filteredCsps.map { item ->
                    val myReportsByDate = rangeReports
                        .filter { it.report.cspId == item.csp.cspId }
                        .groupBy { it.report.reportDate }

                    val aggAch = mutableMapOf<String, Int>()
                    myReportsByDate.values.forEach { dayList ->
                        val dayAch = ReportCalculator.computeCspDayAchievements(
                            dayList.map { it.report to it.values },
                            cyclesById,
                            reportingMode
                        )
                        dayAch.forEach { (k, v) -> aggAch[k] = (aggAch[k] ?: 0) + v }
                    }

                    val myTargets = rangeTargets.filter { it.target.cspId == item.csp.cspId }
                    val aggTgt = mutableMapOf<String, Int>()
                    myTargets.forEach { t ->
                        t.values.forEach { v -> aggTgt[v.parameterCode] = (aggTgt[v.parameterCode] ?: 0) + v.targetValue }
                    }

                    val totalAch = enabledParams.sumOf { aggAch[it.code] ?: 0 }
                    val totalTgt = enabledParams.sumOf { aggTgt[it.code] ?: 0 }
                    grandAch += totalAch
                    grandTgt += totalTgt

                    val dayStatus = ReportCalculator.determineCspDayStatus(
                        item.csp,
                        rangeReports.filter { it.report.cspId == item.csp.cspId }.map { it.report }
                    )
                    val tStatus = ReportCalculator.determineTargetStatus(totalAch, totalTgt, totalTgt > 0)
                    val pct = if (totalTgt > 0) "${(totalAch * 100) / totalTgt}%" else "N/A"

                    listOf(item.csp.cspId, item.csp.cspName, item.csp.branchCode, dayStatus.name) +
                        enabledParams.map { (aggAch[it.code] ?: 0).toString() } +
                        listOf(totalAch.toString(), totalTgt.toString(), pct, tStatus.name)
                }

                ExportTableData(
                    title = "CSP Monitor — ${type.label}",
                    subtitle = subtitle,
                    summaryStats = listOf(
                        "CSPs" to filteredCsps.size.toString(),
                        "Total Achieved" to grandAch.toString(),
                        "Total Target" to grandTgt.toString(),
                        "Overall %" to if (grandTgt > 0) "${(grandAch * 100) / grandTgt}%" else "N/A"
                    ),
                    headers = headers,
                    rows = rows
                )
            }
        }
    }

    fun generateCsvString(table: ExportTableData): String {
        val sb = StringBuilder()
        sb.appendLine(csvCell(table.title))
        sb.appendLine(csvCell(table.subtitle))
        if (table.summaryStats.isNotEmpty()) {
            sb.appendLine(table.summaryStats.joinToString(",") { "${csvCell(it.first)}: ${csvCell(it.second)}" })
        }
        sb.appendLine()
        sb.appendLine(table.headers.joinToString(",") { csvCell(it) })
        for (row in table.rows) {
            sb.appendLine(row.joinToString(",") { csvCell(it) })
        }
        return sb.toString()
    }

    private fun csvCell(v: String): String {
        val escaped = v.replace("\"", "\"\"")
        return if (escaped.contains(",") || escaped.contains("\"") || escaped.contains("\n")) {
            "\"$escaped\""
        } else {
            escaped
        }
    }

    fun generateExcelXmlString(table: ExportTableData): String {
        fun esc(s: String) = s
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")

        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<?mso-application progid="Excel.Sheet"?>""")
        sb.appendLine("""<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet" xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">""")
        sb.appendLine("""  <Styles>""")
        sb.appendLine("""    <Style ss:ID="Title"><Font ss:Bold="1" ss:Size="13" ss:Color="#065F46"/></Style>""")
        sb.appendLine("""    <Style ss:ID="Header"><Font ss:Bold="1" ss:Color="#FFFFFF"/><Interior ss:Color="#065F46" ss:Pattern="Solid"/></Style>""")
        sb.appendLine("""  </Styles>""")
        sb.appendLine("""  <Worksheet ss:Name="CSP_Report">""")
        sb.appendLine("""    <Table>""")
        sb.appendLine("""      <Row><Cell ss:StyleID="Title"><Data ss:Type="String">${esc(table.title)}</Data></Cell></Row>""")
        sb.appendLine("""      <Row><Cell><Data ss:Type="String">${esc(table.subtitle)}</Data></Cell></Row>""")
        sb.appendLine("""      <Row></Row>""")
        sb.append("""      <Row>""")
        for (h in table.headers) {
            sb.append("""<Cell ss:StyleID="Header"><Data ss:Type="String">${esc(h)}</Data></Cell>""")
        }
        sb.appendLine("""</Row>""")
        for (row in table.rows) {
            sb.append("""      <Row>""")
            for (cell in row) {
                val isNum = cell.toIntOrNull() != null
                val type = if (isNum) "Number" else "String"
                sb.append("""<Cell><Data ss:Type="$type">${esc(cell)}</Data></Cell>""")
            }
            sb.appendLine("""</Row>""")
        }
        sb.appendLine("""    </Table>""")
        sb.appendLine("""  </Worksheet>""")
        sb.appendLine("""</Workbook>""")
        return sb.toString()
    }

    fun writePdfToStream(table: ExportTableData, out: java.io.OutputStream) {
        val doc = PdfDocument()
        // Landscape A4: 842 x 595 pt for spacious banking tables
        val pageWidth = 842
        val pageHeight = 595
        val margin = 28f
        val contentWidth = pageWidth - margin * 2

        val headerBgPaint = Paint().apply { color = Color.parseColor("#065F46") }
        val mintBgPaint = Paint().apply { color = Color.parseColor("#ECFDF5") }
        val zebraPaint = Paint().apply { color = Color.parseColor("#F8FAFC") }
        val borderPaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.7f
            style = Paint.Style.STROKE
        }
        val titlePaint = Paint().apply {
            color = Color.WHITE
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val subtitlePaint = Paint().apply {
            color = Color.parseColor("#D1FAE5")
            textSize = 9.5f
            isAntiAlias = true
        }
        val summaryLabelPaint = Paint().apply {
            color = Color.parseColor("#065F46")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val thPaint = Paint().apply {
            color = Color.WHITE
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val tdPaint = Paint().apply {
            color = Color.parseColor("#0F172A")
            textSize = 8f
            isAntiAlias = true
        }
        val tdBoldPaint = Paint().apply {
            color = Color.parseColor("#065F46")
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val footerPaint = Paint().apply {
            color = Color.parseColor("#64748B")
            textSize = 8f
            isAntiAlias = true
        }

        val colCount = table.headers.size.coerceAtLeast(1)
        val colWidths = computePdfColumnWidths(table, colCount, contentWidth, thPaint, tdPaint)
        val rowHeight = 20f
        var pageNum = 1
        var rowIndex = 0

        fun startPage(): Pair<PdfDocument.Page, Float> {
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas

            // Banking Header Banner
            val bannerH = if (table.subtitle.isBlank()) 36f else 48f
            canvas.drawRect(margin, margin, pageWidth - margin, margin + bannerH, headerBgPaint)
            canvas.drawText(table.title, margin + 12f, margin + 21f, titlePaint)
            if (table.subtitle.isNotBlank()) {
                canvas.drawText(table.subtitle, margin + 12f, margin + 37f, subtitlePaint)
            }

            var y = margin + bannerH + 8f
            if (pageNum == 1 && table.summaryStats.isNotEmpty()) {
                canvas.drawRect(margin, y, pageWidth - margin, y + 24f, mintBgPaint)
                canvas.drawRect(margin, y, pageWidth - margin, y + 24f, borderPaint)
                val summaryStr = table.summaryStats.joinToString("   |   ") { "${it.first}: ${it.second}" }
                canvas.drawText(summaryStr, margin + 10f, y + 15f, summaryLabelPaint)
                y += 32f
            }

            // Table Header
            canvas.drawRect(margin, y, pageWidth - margin, y + 22f, headerBgPaint)
            var x = margin
            table.headers.forEachIndexed { idx, h ->
                val cw = colWidths[idx]
                val clipped = clipText(h, thPaint, cw - 8f)
                canvas.drawText(clipped, x + 4f, y + 14f, thPaint)
                x += cw
            }
            return page to (y + 22f)
        }

        var (currentPage, y) = startPage()
        val generatedStamp = SimpleDateFormat("dd MMM yyyy HH:mm", Locale.getDefault()).format(Date())

        if (table.rows.isEmpty()) {
            currentPage.canvas.drawText("No records match the selected filters.", margin + 8f, y + 18f, tdPaint)
            currentPage.canvas.drawText("Generated by CSP Monitor • $generatedStamp • Page $pageNum", margin, pageHeight - 14f, footerPaint)
            doc.finishPage(currentPage)
        } else {
            while (rowIndex < table.rows.size) {
                if (y + rowHeight > pageHeight - 30f) {
                    currentPage.canvas.drawText("Generated by CSP Monitor • $generatedStamp • Page $pageNum", margin, pageHeight - 14f, footerPaint)
                    doc.finishPage(currentPage)
                    pageNum++
                    val next = startPage()
                    currentPage = next.first
                    y = next.second
                }
                val canvas = currentPage.canvas
                val row = table.rows[rowIndex]
                val isTotalRow = row.firstOrNull() == "TOTAL"
                if (isTotalRow) {
                    canvas.drawRect(margin, y, pageWidth - margin, y + rowHeight, mintBgPaint)
                } else if (rowIndex % 2 == 1) {
                    canvas.drawRect(margin, y, pageWidth - margin, y + rowHeight, zebraPaint)
                }
                canvas.drawRect(margin, y, pageWidth - margin, y + rowHeight, borderPaint)
                val cellPaint = if (isTotalRow) tdBoldPaint else tdPaint
                var cx = margin
                for (c in 0 until colCount) {
                    val cw = colWidths[c]
                    val cellText = row.getOrNull(c).orEmpty()
                    val clipped = clipText(cellText, cellPaint, cw - 8f)
                    canvas.drawText(clipped, cx + 4f, y + 13f, cellPaint)
                    cx += cw
                }
                y += rowHeight
                rowIndex++
            }
            currentPage.canvas.drawText("Generated by CSP Monitor • $generatedStamp • Page $pageNum", margin, pageHeight - 14f, footerPaint)
            doc.finishPage(currentPage)
        }

        doc.writeTo(out)
        doc.close()
    }

    private fun computePdfColumnWidths(
        table: ExportTableData,
        colCount: Int,
        contentWidth: Float,
        thPaint: Paint,
        tdPaint: Paint
    ): FloatArray {
        val raw = FloatArray(colCount) { idx ->
            val headerW = thPaint.measureText(table.headers.getOrNull(idx).orEmpty())
            val maxCellW = table.rows.maxOfOrNull { row ->
                tdPaint.measureText(row.getOrNull(idx).orEmpty())
            } ?: 0f
            (maxOf(headerW, maxCellW) + 14f).coerceIn(38f, 220f)
        }
        val totalRaw = raw.sum().coerceAtLeast(1f)
        val scale = contentWidth / totalRaw
        return FloatArray(colCount) { idx -> raw[idx] * scale }
    }

    private fun clipText(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return if (end <= 1) text.take(1) else text.substring(0, end) + "…"
    }

    fun buildCustomFilteredTable(
        title: String,
        subtitle: String,
        selectedCsps: List<CspWithOperators>,
        selectedParams: List<ReportParameterEntity>,
        reports: List<DailyReportWithValues>,
        startDate: String,
        endDate: String = startDate,
        cyclesById: Map<String, ReportCycleEntity>,
        reportingMode: String
    ): ExportTableData {
        if (selectedCsps.isEmpty() || selectedParams.isEmpty()) {
            return ExportTableData(
                title = title,
                subtitle = subtitle,
                summaryStats = emptyList(),
                headers = listOf("CSP ID") + selectedParams.map { it.shortName },
                rows = emptyList()
            )
        }

        val includeTotalCol = selectedParams.size > 1
        val headers = listOf("CSP ID") + selectedParams.map { it.shortName } +
            if (includeTotalCol) listOf("Total") else emptyList()

        val rangeReports = reports.filter {
            it.report.reportDate in startDate..endDate && it.report.status != "DRAFT"
        }

        val bodyRows = selectedCsps.map { cw ->
            val byDate = rangeReports
                .filter { it.report.cspId == cw.csp.cspId }
                .groupBy { it.report.reportDate }
            val aggAch = mutableMapOf<String, Int>()
            byDate.values.forEach { dayList ->
                val dayAch = ReportCalculator.computeCspDayAchievements(
                    dayList.map { it.report to it.values },
                    cyclesById,
                    reportingMode
                )
                dayAch.forEach { (k, v) -> aggAch[k] = (aggAch[k] ?: 0) + v }
            }
            val vals = selectedParams.map { aggAch[it.code] ?: 0 }
            val rowNums = if (includeTotalCol) vals + vals.sum() else vals
            listOf(cw.csp.cspId) + rowNums.map { it.toString() }
        }

        val rows = if (selectedCsps.size > 1) {
            val numCols = headers.size - 1
            val totals = (0 until numCols).map { idx ->
                bodyRows.sumOf { row -> row.getOrNull(idx + 1)?.toIntOrNull() ?: 0 }.toString()
            }
            bodyRows + listOf(listOf("TOTAL") + totals)
        } else {
            bodyRows
        }

        return ExportTableData(
            title = title,
            subtitle = subtitle,
            summaryStats = emptyList(),
            headers = headers,
            rows = rows
        )
    }

    fun formatTableAsText(table: ExportTableData): String {
        val sb = StringBuilder()
        if (table.subtitle.isNotBlank()) {
            sb.appendLine(table.subtitle)
        }
        if (table.headers.isEmpty() || table.rows.isEmpty()) {
            sb.append("No records selected")
            return sb.toString()
        }
        val colCount = table.headers.size
        val widths = IntArray(colCount) { idx ->
            val headerLen = table.headers[idx].length
            val maxRowLen = table.rows.maxOfOrNull { it.getOrNull(idx)?.length ?: 0 } ?: 0
            maxOf(headerLen, maxRowLen)
        }

        fun formatRow(cells: List<String>): String =
            (0 until colCount).joinToString(" | ") { idx ->
                val raw = cells.getOrNull(idx).orEmpty()
                if (idx == 0) raw.padEnd(widths[idx]) else raw.padStart(widths[idx])
            }

        sb.appendLine(formatRow(table.headers))
        table.rows.forEachIndexed { idx, row ->
            if (idx < table.rows.lastIndex) sb.appendLine(formatRow(row))
            else sb.append(formatRow(row))
        }
        return sb.toString()
    }

    /**
     * Writes a real Office Open XML workbook (`.xlsx`) without extra
     * dependencies. Cells use inline strings; numeric cells stay numeric so
     * Excel can total them. This is the format requested for parameter reports.
     */
    fun writeXlsxToStream(table: ExportTableData, out: java.io.OutputStream) {
        val rowsXml = StringBuilder()
        var rowNumber = 1
        val firstColIsId = table.headers.firstOrNull()?.contains("ID", ignoreCase = true) == true

        fun appendRow(cells: List<String>, bold: Boolean = false, dataRow: Boolean = false) {
            rowsXml.append("<row r=\"$rowNumber\">")
            cells.forEachIndexed { index, value ->
                val ref = "${columnLetter(index)}$rowNumber"
                val trimmed = value.trim()
                val keepAsText = !dataRow || (index == 0 && firstColIsId) ||
                    (trimmed.length > 1 && trimmed.startsWith("0") && !trimmed.startsWith("0."))
                val longVal = if (!keepAsText) trimmed.toLongOrNull() else null
                val doubleVal = if (!keepAsText && longVal == null) trimmed.toDoubleOrNull() else null
                val style = if (bold) " s=\"1\"" else ""
                if (longVal != null) {
                    rowsXml.append("<c r=\"$ref\"$style><v>$longVal</v></c>")
                } else if (doubleVal != null) {
                    rowsXml.append("<c r=\"$ref\"$style><v>$doubleVal</v></c>")
                } else {
                    rowsXml.append(
                        "<c r=\"$ref\" t=\"inlineStr\"$style><is><t xml:space=\"preserve\">" +
                            escapeXml(value) + "</t></is></c>"
                    )
                }
            }
            rowsXml.append("</row>")
            rowNumber++
        }

        appendRow(listOf(table.title), bold = true)
        if (table.subtitle.isNotBlank()) appendRow(listOf(table.subtitle))
        if (table.summaryStats.isNotEmpty()) {
            appendRow(table.summaryStats.map { "${it.first}: ${it.second}" })
        }
        appendRow(listOf(""))
        appendRow(table.headers, bold = true)
        table.rows.forEach { row ->
            appendRow(row, bold = row.firstOrNull() == "TOTAL", dataRow = true)
        }

        val sheet = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<sheetData>$rowsXml</sheetData>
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
<sheets><sheet name="Report" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""

        val workbookRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

        val styles = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts>
<fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>
<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/></cellXfs>
</styleSheet>"""

        ZipOutputStream(out).use { zip ->
            listOf(
                "[Content_Types].xml" to contentTypes,
                "_rels/.rels" to rootRels,
                "xl/workbook.xml" to workbook,
                "xl/_rels/workbook.xml.rels" to workbookRels,
                "xl/styles.xml" to styles,
                "xl/worksheets/sheet1.xml" to sheet
            ).forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }

    private fun columnLetter(index: Int): String {
        var current = index + 1
        val builder = StringBuilder()
        while (current > 0) {
            val remainder = (current - 1) % 26
            builder.insert(0, ('A' + remainder))
            current = (current - 1) / 26
        }
        return builder.toString()
    }

    private fun escapeXml(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    fun writePngImageToStream(table: ExportTableData, out: java.io.OutputStream) {
        val emeraldPaint = Paint().apply { color = Color.parseColor("#065F46") }
        val mintPaint = Paint().apply { color = Color.parseColor("#ECFDF5") }
        val zebraPaint = Paint().apply { color = Color.parseColor("#F8FAFC") }
        val borderPaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 1.5f
            style = Paint.Style.STROKE
        }
        val titlePaint = Paint().apply {
            color = Color.WHITE
            textSize = 24f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val subPaint = Paint().apply {
            color = Color.parseColor("#D1FAE5")
            textSize = 15f
            isAntiAlias = true
        }
        val thPaint = Paint().apply {
            color = Color.WHITE
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val tdPaint = Paint().apply {
            color = Color.parseColor("#0F172A")
            textSize = 15f
            isAntiAlias = true
        }
        val tdBoldPaint = Paint().apply {
            color = Color.parseColor("#065F46")
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val summaryPaint = Paint().apply {
            color = Color.parseColor("#065F46")
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }

        val colCount = table.headers.size.coerceAtLeast(1)
        val rawColWidths = IntArray(colCount) { idx ->
            val hw = thPaint.measureText(table.headers.getOrNull(idx).orEmpty())
            val cw = table.rows.maxOfOrNull { r -> tdPaint.measureText(r.getOrNull(idx).orEmpty()) } ?: 0f
            (maxOf(hw, cw) + 32f).toInt().coerceAtLeast(108)
        }
        val margin = 28
        val bannerTextMin = maxOf(
            titlePaint.measureText(table.title).toInt() + 40,
            subPaint.measureText(table.subtitle).toInt() + 40,
            520
        )
        val rawTableWidth = rawColWidths.sum()
        val targetTableWidth = maxOf(rawTableWidth, bannerTextMin)
        val colWidths = if (targetTableWidth > rawTableWidth && rawTableWidth > 0) {
            val scale = targetTableWidth.toFloat() / rawTableWidth.toFloat()
            IntArray(colCount) { idx -> (rawColWidths[idx] * scale).toInt() }.also { arr ->
                val diff = targetTableWidth - arr.sum()
                arr[arr.lastIndex] = arr.last() + diff
            }
        } else {
            rawColWidths
        }

        val width = margin * 2 + colWidths.sum()
        val rowHeight = 36
        val headerBannerH = if (table.subtitle.isBlank()) 58 else 86
        val summaryH = if (table.summaryStats.isNotEmpty()) 36 else 0
        val thH = 40
        val rowCount = table.rows.size.coerceAtLeast(1)
        val height = margin * 2 + headerBannerH + (if (summaryH > 0) summaryH + 8 else 0) + thH + rowCount * rowHeight + 24

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        // Top Banner
        canvas.drawRect(margin.toFloat(), margin.toFloat(), (width - margin).toFloat(), (margin + headerBannerH).toFloat(), emeraldPaint)
        canvas.drawText(table.title, (margin + 18).toFloat(), (margin + 36).toFloat(), titlePaint)
        if (table.subtitle.isNotBlank()) {
            canvas.drawText(table.subtitle, (margin + 18).toFloat(), (margin + 64).toFloat(), subPaint)
        }

        var y = margin + headerBannerH + 10
        if (table.summaryStats.isNotEmpty()) {
            canvas.drawRect(margin.toFloat(), y.toFloat(), (width - margin).toFloat(), (y + summaryH).toFloat(), mintPaint)
            canvas.drawRect(margin.toFloat(), y.toFloat(), (width - margin).toFloat(), (y + summaryH).toFloat(), borderPaint)
            val sText = table.summaryStats.joinToString("   |   ") { "${it.first}: ${it.second}" }
            canvas.drawText(sText, (margin + 14).toFloat(), (y + 23).toFloat(), summaryPaint)
            y += summaryH + 8
        }

        // Table Header
        canvas.drawRect(margin.toFloat(), y.toFloat(), (width - margin).toFloat(), (y + thH).toFloat(), emeraldPaint)
        var x = margin.toFloat()
        table.headers.forEachIndexed { idx, h ->
            val cw = colWidths[idx].toFloat()
            canvas.drawText(clipText(h, thPaint, cw - 12f), x + 8f, (y + 25).toFloat(), thPaint)
            x += cw
        }
        y += thH

        if (table.rows.isEmpty()) {
            canvas.drawText("No records selected", (margin + 12).toFloat(), (y + 24).toFloat(), tdPaint)
        } else {
            table.rows.forEachIndexed { rIdx, row ->
                val isTotalRow = row.firstOrNull() == "TOTAL"
                if (isTotalRow) {
                    canvas.drawRect(margin.toFloat(), y.toFloat(), (width - margin).toFloat(), (y + rowHeight).toFloat(), mintPaint)
                } else if (rIdx % 2 == 1) {
                    canvas.drawRect(margin.toFloat(), y.toFloat(), (width - margin).toFloat(), (y + rowHeight).toFloat(), zebraPaint)
                }
                canvas.drawRect(margin.toFloat(), y.toFloat(), (width - margin).toFloat(), (y + rowHeight).toFloat(), borderPaint)
                val cellPaint = if (isTotalRow) tdBoldPaint else tdPaint
                var cx = margin.toFloat()
                for (c in 0 until colCount) {
                    val cw = colWidths[c].toFloat()
                    canvas.drawText(clipText(row.getOrNull(c).orEmpty(), cellPaint, cw - 12f), cx + 8f, (y + 24).toFloat(), cellPaint)
                    cx += cw
                }
                y += rowHeight
            }
        }

        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
    }

    fun exportToShareFile(
        context: Context,
        table: ExportTableData,
        format: ExportFormat,
        fileNamePrefix: String
    ): Result<File> = runCatching {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(dir, "${fileNamePrefix}_$stamp.${format.ext}")
        when (format) {
            ExportFormat.CSV -> file.writeText(generateCsvString(table), Charsets.UTF_8)
            ExportFormat.EXCEL -> file.writeText(generateExcelXmlString(table), Charsets.UTF_8)
            ExportFormat.XLSX -> FileOutputStream(file).use { writeXlsxToStream(table, it) }
            ExportFormat.PDF -> FileOutputStream(file).use { writePdfToStream(table, it) }
            ExportFormat.IMAGE -> FileOutputStream(file).use { writePngImageToStream(table, it) }
        }
        file
    }

    fun saveDirectlyToDownloads(
        context: Context,
        table: ExportTableData,
        format: ExportFormat,
        fileNamePrefix: String
    ): Result<String> = runCatching {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "${fileNamePrefix}_$stamp.${format.ext}"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, format.mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CSPMonitor")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Failed to create file in Downloads")
            resolver.openOutputStream(uri)?.use { out ->
                writeFormattedToStream(out, table, format)
            } ?: error("Failed to open Downloads stream")
            "Downloads/CSPMonitor/$fileName"
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "CSPMonitor").apply { mkdirs() }
            val f = File(dir, fileName)
            FileOutputStream(f).use { out -> writeFormattedToStream(out, table, format) }
            f.absolutePath
        }
    }

    fun writeFormattedToStream(out: java.io.OutputStream, table: ExportTableData, format: ExportFormat) {
        when (format) {
            ExportFormat.CSV -> out.write(generateCsvString(table).toByteArray(Charsets.UTF_8))
            ExportFormat.EXCEL -> out.write(generateExcelXmlString(table).toByteArray(Charsets.UTF_8))
            ExportFormat.XLSX -> writeXlsxToStream(table, out)
            ExportFormat.PDF -> writePdfToStream(table, out)
            ExportFormat.IMAGE -> writePngImageToStream(table, out)
        }
    }

    fun exportToSafUri(
        context: Context,
        uri: Uri,
        table: ExportTableData,
        format: ExportFormat
    ): Result<Unit> = runCatching {
        context.contentResolver.openOutputStream(uri)?.use { out ->
            writeFormattedToStream(out, table, format)
        } ?: error("Could not write to selected document URI")
    }

    fun shareFile(context: Context, file: File, mimeType: String) {
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share ${file.name}").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (t: Throwable) {
            Toast.makeText(context, "Unable to share file: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }
}
