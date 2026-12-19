package com.cspmonitor.app.ui.screens

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cspmonitor.app.R
import com.cspmonitor.app.data.repository.ReportCalculator
import com.cspmonitor.app.data.repository.TargetStatus
import com.cspmonitor.app.export.ExportFormat
import com.cspmonitor.app.export.ExportReportType
import com.cspmonitor.app.ui.components.*
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.CspMonitorViewModel
import java.time.LocalDate

private enum class AnalyticsPeriod(val label: String, val days: Long) {
    DAILY("Daily", 0),
    WEEKLY("Weekly (7d)", 6),
    MONTHLY("Monthly (30d)", 29)
}

private enum class RankMetric(val label: String) {
    TOTAL("Total Business"),
    PARAMETER("Selected Param"),
    TARGET_PCT("Target %"),
    PUNCTUALITY("Punctuality %"),
    CONSISTENCY("Consistency Days")
}

@Composable
fun AnalyticsScreen(
    viewModel: CspMonitorViewModel,
    onOpenCspProfile: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val csps by viewModel.csps.collectAsState()
    val branches by viewModel.branches.collectAsState()
    val params by viewModel.enabledParameters.collectAsState()
    val cycles by viewModel.allCycles.collectAsState()
    val reports by viewModel.allReports.collectAsState()
    val targets by viewModel.allTargets.collectAsState()
    val followUps by viewModel.allFollowUps.collectAsState()
    val settings by viewModel.appSettings.collectAsState()

    var period by remember { mutableStateOf(AnalyticsPeriod.DAILY) }
    var endDate by remember { mutableStateOf(ReportCalculator.todayIso()) }
    var branchFilter by remember { mutableStateOf("ALL") }
    var paramFilter by remember { mutableStateOf("ALL") }
    var targetFilter by remember { mutableStateOf("ALL") }
    var rankMetric by remember { mutableStateOf(RankMetric.TOTAL) }

    val startDate = remember(endDate, period) {
        ReportCalculator.safeParseDate(endDate).minusDays(period.days).format(ReportCalculator.ISO_DATE)
    }
    val cyclesById = remember(cycles) { cycles.associateBy { it.id } }

    data class CspAnalyticsRow(
        val cspId: String,
        val cspName: String,
        val branchCode: String,
        val totalAchieved: Int,
        val paramAchieved: Int,
        val totalTarget: Int,
        val targetPct: Float,
        val targetStatus: TargetStatus,
        val punctualityPct: Float,
        val activeDays: Int,
        val lateCount: Int,
        val followUpCount: Int
    )

    val computed = remember(csps, reports, targets, followUps, params, startDate, endDate, branchFilter, paramFilter, targetFilter, settings.reportingMode) {
        val enabledCodes = params.map { it.code }.toSet()
        val filteredCsps = csps.filter { it.csp.isActive && (branchFilter == "ALL" || it.csp.branchCode == branchFilter) }
        val rangeReports = reports.filter { it.report.reportDate in startDate..endDate && it.report.status != "DRAFT" }
        val rangeTargets = targets.filter { it.target.targetDate in startDate..endDate }

        val rows = filteredCsps.map { cw ->
            val myReports = rangeReports.filter { it.report.cspId == cw.csp.cspId }
            val byDate = myReports.groupBy { it.report.reportDate }
            val achMap = mutableMapOf<String, Int>()
            byDate.values.forEach { dayList ->
                val dayAch = ReportCalculator.computeCspDayAchievements(
                    dayList.map { it.report to it.values },
                    cyclesById,
                    settings.reportingMode
                )
                dayAch.forEach { (k, v) -> achMap[k] = (achMap[k] ?: 0) + v }
            }
            val tgtMap = mutableMapOf<String, Int>()
            rangeTargets.filter { it.target.cspId == cw.csp.cspId }.forEach { t ->
                t.values.forEach { v -> tgtMap[v.parameterCode] = (tgtMap[v.parameterCode] ?: 0) + v.targetValue }
            }

            val totalAch = enabledCodes.sumOf { achMap[it] ?: 0 }
            val pAch = if (paramFilter == "ALL") totalAch else (achMap[paramFilter] ?: 0)
            val totalTgt = if (paramFilter == "ALL") enabledCodes.sumOf { tgtMap[it] ?: 0 } else (tgtMap[paramFilter] ?: 0)
            val tgtPct = if (totalTgt > 0) (pAch * 100f / totalTgt) else 0f
            val tStatus = ReportCalculator.determineTargetStatus(pAch, totalTgt, totalTgt > 0)
            val onTime = myReports.count { !it.report.isLate }
            val puncPct = if (myReports.isNotEmpty()) (onTime * 100f / myReports.size) else 0f

            CspAnalyticsRow(
                cspId = cw.csp.cspId,
                cspName = cw.csp.cspName,
                branchCode = cw.csp.branchCode,
                totalAchieved = totalAch,
                paramAchieved = pAch,
                totalTarget = totalTgt,
                targetPct = tgtPct,
                targetStatus = tStatus,
                punctualityPct = puncPct,
                activeDays = byDate.size,
                lateCount = myReports.count { it.report.isLate },
                followUpCount = followUps.count { it.cspId == cw.csp.cspId && it.followUpDate in startDate..endDate }
            )
        }.filter { row ->
            when (targetFilter) {
                "ACHIEVED" -> row.targetStatus == TargetStatus.ACHIEVED
                "PENDING" -> row.targetStatus == TargetStatus.IN_PROGRESS || row.targetStatus == TargetStatus.NOT_ACHIEVED
                else -> true
            }
        }

        // Parameter breakdown
        val paramTotals = params.map { p ->
            var ach = 0
            var tgt = 0
            filteredCsps.forEach { cw ->
                val byDate = rangeReports.filter { it.report.cspId == cw.csp.cspId }.groupBy { it.report.reportDate }
                byDate.values.forEach { dl ->
                    val d = ReportCalculator.computeCspDayAchievements(dl.map { it.report to it.values }, cyclesById, settings.reportingMode)
                    ach += d[p.code] ?: 0
                }
                rangeTargets.filter { it.target.cspId == cw.csp.cspId }.forEach { tw ->
                    tgt += tw.values.firstOrNull { it.parameterCode == p.code }?.targetValue ?: 0
                }
            }
            Triple(p.shortName, ach, tgt)
        }

        rows to paramTotals
    }

    val rankedRows = remember(computed.first, rankMetric) {
        when (rankMetric) {
            RankMetric.TOTAL -> computed.first.sortedByDescending { it.totalAchieved }
            RankMetric.PARAMETER -> computed.first.sortedByDescending { it.paramAchieved }
            RankMetric.TARGET_PCT -> computed.first.sortedByDescending { it.targetPct }
            RankMetric.PUNCTUALITY -> computed.first.sortedByDescending { it.punctualityPct }
            RankMetric.CONSISTENCY -> computed.first.sortedByDescending { it.activeDays }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "Analytics",
            subtitle = "$startDate to $endDate",
            onBack = onBack
        ) {
            IconButton(
                onClick = { showDatePicker(context, endDate) { endDate = it } },
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = AccentTealSoft,
                    contentColor = AccentTeal
                )
            ) {
                Icon(AppIcons.Calendar, contentDescription = "End date", modifier = Modifier.size(20.dp))
            }
        }
        Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AnalyticsPeriod.entries.forEach { p ->
                    FilterChip(
                        selected = period == p,
                        onClick = { period = p },
                        label = { Text(p.label) },
                        shape = RoundedCornerShape(8.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentTealSoft,
                            selectedLabelColor = AccentTeal,
                            selectedLeadingIconColor = AccentTeal
                        )
                    )
                }
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = branchFilter == "ALL",
                    onClick = { branchFilter = "ALL" },
                    label = { Text("All branches") },
                    shape = RoundedCornerShape(8.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AccentTealSoft,
                        selectedLabelColor = AccentTeal,
                        selectedLeadingIconColor = AccentTeal
                    )
                )
                branches.forEach { b ->
                    FilterChip(
                        selected = branchFilter == b.branchCode,
                        onClick = { branchFilter = b.branchCode },
                        label = { Text(b.branchCode) },
                        shape = RoundedCornerShape(8.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentTealSoft,
                            selectedLabelColor = AccentTeal,
                            selectedLeadingIconColor = AccentTeal
                        )
                    )
                }
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = paramFilter == "ALL",
                    onClick = { paramFilter = "ALL" },
                    label = { Text("All parameters") },
                    shape = RoundedCornerShape(8.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AccentTealSoft,
                        selectedLabelColor = AccentTeal,
                        selectedLeadingIconColor = AccentTeal
                    )
                )
                params.forEach { p ->
                    FilterChip(
                        selected = paramFilter == p.code,
                        onClick = { paramFilter = p.code },
                        label = { Text(p.shortName) },
                        shape = RoundedCornerShape(8.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentTealSoft,
                            selectedLabelColor = AccentTeal,
                            selectedLeadingIconColor = AccentTeal
                        )
                    )
                }
            }
        }

        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                val totalBiz = computed.first.sumOf { it.totalAchieved }
                val totalTgt = computed.first.sumOf { it.totalTarget }
                val avgPunc = if (computed.first.isNotEmpty()) computed.first.map { it.punctualityPct }.average().toInt() else 0
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    CompactKpiCard("Total Business", totalBiz.toString(), AppIcons.TrendingUp, AccentTeal, AccentTealSoft, Modifier.weight(1f))
                    CompactKpiCard("Target Hit", "${if (totalTgt > 0) (totalBiz * 100 / totalTgt) else 0}%", AppIcons.Target, AccentViolet, AccentVioletSoft, Modifier.weight(1f))
                    CompactKpiCard("Punctuality", "$avgPunc%", AppIcons.Clock, AccentBlue, AccentBlueSoft, Modifier.weight(1f))
                }
            }

            item {
                BankingCard {
                    SectionHeader("Parameter-wise Breakdown", "Achieved vs Target ($startDate .. $endDate)")
                    Spacer(Modifier.height(10.dp))
                    ParameterBarChart(items = computed.second)
                }
            }

            item {
                Column {
                    SectionHeader("CSP Rankings", "Sort by business, target, punctuality, or consistency")
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RankMetric.entries.forEach { rm ->
                            FilterChip(
                                selected = rankMetric == rm,
                                onClick = { rankMetric = rm },
                                label = { Text(rm.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AccentTealSoft,
                                    selectedLabelColor = AccentTeal,
                                    selectedLeadingIconColor = AccentTeal
                                )
                            )
                        }
                    }
                }
            }

            if (rankedRows.isEmpty()) {
                item {
                    BankingCard {
                        IllustratedEmptyState(
                            imageRes = R.drawable.empty_no_data,
                            title = "No data for this range",
                            subtitle = "Adjust the period, branch, or parameter filters to see rankings."
                        )
                    }
                }
            }

            itemsIndexed(rankedRows, key = { _, r -> r.cspId }) { idx, row ->
                BankingCard(onClick = { onOpenCspProfile(row.cspId) }) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("#${idx + 1} ${row.cspName} (${row.cspId})", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Branch: ${row.branchCode} • Days: ${row.activeDays} • Late: ${row.lateCount} • Follow-ups: ${row.followUpCount}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                when (rankMetric) {
                                    RankMetric.PARAMETER -> "${row.paramAchieved}"
                                    RankMetric.TARGET_PCT -> "${row.targetPct.toInt()}%"
                                    RankMetric.PUNCTUALITY -> "${row.punctualityPct.toInt()}%"
                                    RankMetric.CONSISTENCY -> "${row.activeDays} d"
                                    RankMetric.TOTAL -> "${row.totalAchieved}"
                                },
                                style = MaterialTheme.typography.titleMedium.merge(TabularNumberStyle),
                                color = AccentTeal
                            )
                            TargetStatusBadge(row.targetStatus)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReportsExportScreen(
    viewModel: CspMonitorViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val branches by viewModel.branches.collectAsState()
    val csps by viewModel.csps.collectAsState()
    val allReports by viewModel.allReports.collectAsState()
    val allTargets by viewModel.allTargets.collectAsState()
    val allFollowUps by viewModel.allFollowUps.collectAsState()
    val allParameters by viewModel.allParameters.collectAsState()
    val allCycles by viewModel.allCycles.collectAsState()
    val appSettings by viewModel.appSettings.collectAsState()

    var reportType by remember { mutableStateOf(ExportReportType.DAILY) }
    var format by remember { mutableStateOf(ExportFormat.PDF) }
    var startDate by remember { mutableStateOf(ReportCalculator.todayIso()) }
    var endDate by remember { mutableStateOf(ReportCalculator.todayIso()) }
    var branchFilter by remember { mutableStateOf("ALL") }
    var cspFilter by remember { mutableStateOf("ALL") }

    val table = remember(
        reportType,
        startDate,
        endDate,
        branchFilter,
        cspFilter,
        csps,
        allReports,
        allTargets,
        allFollowUps,
        allParameters,
        allCycles,
        appSettings.reportingMode
    ) {
        viewModel.buildExportTable(reportType, startDate, endDate, branchFilter, cspFilter, "ALL")
    }

    val safLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        if (uri != null) {
            viewModel.exportToUri(context, uri, table, format)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "Export",
            subtitle = "Offline PDF, CSV and Excel-compatible files",
            onBack = onBack
        )

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BankingCard {
                Text("1. Report Type", style = MaterialTheme.typography.titleSmall, color = AccentTeal)
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExportReportType.entries.forEach { t ->
                        FilterChip(
                            selected = reportType == t,
                            onClick = { reportType = t },
                            label = { Text(t.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentTealSoft,
                                selectedLabelColor = AccentTeal,
                                selectedLeadingIconColor = AccentTeal
                            )
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("2. Export Format", style = MaterialTheme.typography.titleSmall, color = AccentTeal)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ExportFormat.entries.forEach { f ->
                        FilterChip(
                            selected = format == f,
                            onClick = { format = f },
                            label = { Text(f.label) },
                            leadingIcon = {
                                Icon(
                                    if (f == ExportFormat.PDF) AppIcons.FilePdf else AppIcons.FileCsv,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentTealSoft,
                                selectedLabelColor = AccentTeal,
                                selectedLeadingIconColor = AccentTeal
                            )
                        )
                    }
                }
            }

            BankingCard {
                Text("3. Filters", style = MaterialTheme.typography.titleSmall, color = AccentTeal)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showDatePicker(context, startDate) { startDate = it } },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentTeal),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("From: $startDate")
                    }
                    OutlinedButton(
                        onClick = { showDatePicker(context, endDate) { endDate = it } },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentTeal),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("To: $endDate")
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = branchFilter == "ALL",
                        onClick = { branchFilter = "ALL" },
                        label = { Text("All Branches") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentTealSoft,
                            selectedLabelColor = AccentTeal,
                            selectedLeadingIconColor = AccentTeal
                        )
                    )
                    branches.forEach { b ->
                        FilterChip(
                            selected = branchFilter == b.branchCode,
                            onClick = { branchFilter = b.branchCode },
                            label = { Text(b.branchCode) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentTealSoft,
                                selectedLabelColor = AccentTeal,
                                selectedLeadingIconColor = AccentTeal
                            )
                        )
                    }
                }
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = cspFilter == "ALL",
                        onClick = { cspFilter = "ALL" },
                        label = { Text("All CSPs") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentTealSoft,
                            selectedLabelColor = AccentTeal,
                            selectedLeadingIconColor = AccentTeal
                        )
                    )
                    csps.forEach { cw ->
                        FilterChip(
                            selected = cspFilter == cw.csp.cspId,
                            onClick = { cspFilter = cw.csp.cspId },
                            label = { Text(cw.csp.cspId) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentTealSoft,
                                selectedLabelColor = AccentTeal,
                                selectedLeadingIconColor = AccentTeal
                            )
                        )
                    }
                }
            }

            BankingCard {
                Text("Preview: ${table.title}", style = MaterialTheme.typography.titleSmall)
                Text(table.subtitle, style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                Spacer(Modifier.height(6.dp))
                Text(
                    table.summaryStats.joinToString(" • ") { "${it.first}: ${it.second}" },
                    style = MaterialTheme.typography.labelLarge,
                    color = AccentTeal
                )
                Spacer(Modifier.height(6.dp))
                Text("Columns: ${table.headers.joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                Text("Rows to export: ${table.rows.size}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        viewModel.saveExportToDownloads(context, table, format, "CSP_${reportType.name}")
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentTeal,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(AppIcons.Export, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save Downloads")
                }
                OutlinedButton(
                    onClick = {
                        try {
                            val fname = "CSP_${reportType.name}_${startDate}.${format.ext}"
                            safLauncher.launch(fname)
                        } catch (_: ActivityNotFoundException) {
                            viewModel.saveExportToDownloads(context, table, format, "CSP_${reportType.name}")
                        } catch (t: Throwable) {
                            viewModel.emitMessage("Picker error: ${t.message}")
                        }
                    },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentTeal),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Pick Folder")
                }
            }
            Button(
                onClick = {
                    viewModel.exportAndShare(context, table, format, "CSP_${reportType.name}")
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentTealSoft,
                    contentColor = AccentTeal
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Export & Share")
            }
        }
    }
}
