package com.cspmonitor.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cspmonitor.app.CspMonitorApp
import com.cspmonitor.app.R
import com.cspmonitor.app.data.db.ReportParameterEntity
import com.cspmonitor.app.data.repository.CspDailyReportStatus
import com.cspmonitor.app.data.repository.CspDaySummary
import com.cspmonitor.app.data.repository.ParameterAggregate
import com.cspmonitor.app.data.repository.ReportCalculator
import com.cspmonitor.app.security.ServiceKey
import com.cspmonitor.app.ui.components.*
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.CspMonitorViewModel
import com.cspmonitor.app.utils.ContactIntents
import com.cspmonitor.app.welcome.SmartWelcomeBanner

private val OFFICIAL_RECEIVED_STATUSES = setOf(
    CspDailyReportStatus.SUBMITTED,
    CspDailyReportStatus.PARTIAL,
    CspDailyReportStatus.LATE,
    CspDailyReportStatus.ZERO_REPORT
)

private val PARAMETER_ROW_PALETTE: List<Pair<Color, Color>> = listOf(
    AccentEmerald to AccentEmeraldSoft,
    AccentBlue to AccentBlueSoft,
    AccentViolet to AccentVioletSoft,
    AccentAmber to AccentAmberSoft,
    AccentTeal to AccentTealSoft
)

@Composable
fun DashboardScreen(
    viewModel: CspMonitorViewModel,
    onOpenQuickEntry: (cspId: String?) -> Unit,
    onOpenQuickQueue: () -> Unit,
    onOpenDetailedReport: (cspId: String?) -> Unit,
    onOpenCspProfile: (cspId: String) -> Unit,
    onOpenAddCsp: () -> Unit,
    onOpenFollowUpEntry: (cspId: String, person: String, role: String, phone: String, method: String) -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenTargets: () -> Unit,
    signedInName: String? = null
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as CspMonitorApp }
    val access = rememberServiceAccess(app)
    val snapshot by viewModel.dashboardSnapshot.collectAsState()
    val settings by viewModel.appSettings.collectAsState()
    val csps by viewModel.csps.collectAsState()
    val params by viewModel.enabledParameters.collectAsState()
    val followUps by viewModel.allFollowUps.collectAsState()

    val dailyShareText = remember(settings.dailyTextReportTemplate, snapshot, params, followUps) {
        ReportCalculator.buildDailyTextReport(
            template = settings.dailyTextReportTemplate,
            dateDisplay = ReportCalculator.formatDatedDdMmYyyy(snapshot.selectedDate),
            timeDisplay = ReportCalculator.nowTime12Hr(),
            receivedCount = snapshot.reportsReceived,
            pendingCount = snapshot.reportsPending,
            paramAggregates = snapshot.parameterAggregates,
            cspSummaries = snapshot.cspSummaries,
            enabledParams = params,
            followUps = followUps.filter { it.followUpDate == snapshot.selectedDate }
        )
    }

    val receivedSummaries = remember(snapshot.cspSummaries) {
        snapshot.cspSummaries.filter { it.csp.isActive && it.reportStatus in OFFICIAL_RECEIVED_STATUSES }
    }

    val parameterReceivedStats = remember(receivedSummaries, params, snapshot.reportsReceived) {
        params.map { param ->
            val count = receivedSummaries.count { (it.parameterValues[param.code] ?: 0) > 0 }
            ParameterReceivedStat(
                parameter = param,
                count = count,
                fraction = if (snapshot.reportsReceived > 0) {
                    count.toFloat() / snapshot.reportsReceived.toFloat()
                } else 0f
            )
        }
    }

    val parameterPerformance = remember(snapshot.parameterAggregates, parameterReceivedStats) {
        val statsByCode = parameterReceivedStats.associateBy { it.parameter.code }
        snapshot.parameterAggregates.map { agg ->
            val stat = statsByCode[agg.parameter.code]
            ParameterPerformanceRow(
                aggregate = agg,
                receivedCount = stat?.count ?: 0,
                coverageFraction = stat?.fraction ?: 0f
            )
        }
    }

    val topCoverageParameter = remember(parameterPerformance) {
        parameterPerformance.maxByOrNull { it.coverageFraction }
    }

    val topParameterPerformers = remember(snapshot.cspSummaries, params, snapshot.hasAnyTargetSet) {
        if (params.isEmpty()) {
            emptyList()
        } else {
            snapshot.cspSummaries
                .filter { it.csp.isActive && it.reportStatus in OFFICIAL_RECEIVED_STATUSES }
                .map { summary ->
                    val hits = params.count { param ->
                        val value = summary.parameterValues[param.code] ?: 0
                        val target = summary.targetValues[param.code] ?: 0
                        if (target > 0) value >= target else value > 0
                    }
                    val reportedCount = params.count { (summary.parameterValues[it.code] ?: 0) > 0 }
                    CspParameterScore(summary = summary, hits = hits, reportedCount = reportedCount)
                }
                .filter { it.hits > 0 }
                .sortedWith(
                    compareByDescending<CspParameterScore> { it.hits }
                        .thenByDescending { it.reportedCount }
                )
                .take(5)
        }
    }

    var showInsights by remember { mutableStateOf(false) }

    val total = snapshot.totalActiveCsps
    val received = snapshot.reportsReceived
    val progress = if (total > 0) received.toFloat() / total.toFloat() else 0f

    val operatorName = signedInName?.takeIf { it.isNotBlank() }
        ?: settings.operatorDisplayName.ifBlank { "Supervisor" }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SmartWelcomeBanner(
                operatorName = operatorName,
                dateText = formatDisplayDate(snapshot.selectedDate, settings.dateFormat),
                showNotifications = access.can(ServiceKey.NOTIFICATIONS),
                onOpenNotifications = onOpenNotifications,
                onPickDate = {
                    showDatePicker(context, snapshot.selectedDate) { viewModel.setSelectedDate(it) }
                },
                onRefresh = { viewModel.refreshData() }
            )
        }

        if (csps.isEmpty()) {
            item {
                BankingCard {
                    IllustratedEmptyState(
                        imageRes = R.drawable.empty_no_data,
                        title = "No CSPs yet",
                        subtitle = "Add your first CSP point to start reporting."
                    )
                    if (access.can(ServiceKey.CSP_MANAGE)) {
                        Spacer(Modifier.height(6.dp))
                        Button(onClick = onOpenAddCsp, modifier = Modifier.fillMaxWidth()) {
                            Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add CSP")
                        }
                    }
                }
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Image(
                        painter = painterResource(R.drawable.card_reports_received),
                        contentDescription = null,
                        modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.70f),
                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.52f)
                                    )
                                )
                            )
                    )
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Reports received",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateBody,
                                modifier = Modifier.weight(1f),
                                maxLines = 1
                            )
                            if (access.can(ServiceKey.SHARE_DAILY)) {
                                IconButton(
                                    onClick = { ContactIntents.shareTextToWhatsAppOrChooser(context, dailyShareText) },
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(AccentEmeraldSoft)
                                ) {
                                    Icon(
                                        AppIcons.WhatsApp,
                                        contentDescription = "Share reports to WhatsApp",
                                        tint = AccentEmerald,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Text(
                                    "$received",
                                    style = MaterialTheme.typography.displaySmall.merge(TabularNumberStyle),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                                Text(
                                    " / $total",
                                    style = MaterialTheme.typography.titleMedium.merge(TabularNumberStyle),
                                    color = SlateMuted,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                    maxLines = 1
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(percent = 50),
                                color = AccentEmeraldSoft,
                                modifier = Modifier.padding(bottom = 4.dp)
                            ) {
                                Text(
                                    "${(progress * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelLarge.merge(TabularNumberStyle),
                                    color = AccentEmerald,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = AccentEmerald,
                            trackColor = AccentEmeraldSoft,
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            StatColumn("Pending", snapshot.reportsPending.toString(), AccentAmber, Modifier.weight(1f))
                            StatColumn("Partial", snapshot.partialReports.toString(), AccentViolet, Modifier.weight(1f))
                            StatColumn("Late", snapshot.lateReports.toString(), AccentRose, Modifier.weight(1f))
                            StatColumn(
                                if (snapshot.hasAnyTargetSet) "Targets hit" else "Follow-ups",
                                if (snapshot.hasAnyTargetSet) snapshot.targetAchievers.toString() else snapshot.followUpsRequired.toString(),
                                if (snapshot.hasAnyTargetSet) AccentEmerald else AccentAmber,
                                Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { onOpenQuickEntry(null) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).height(44.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentEmerald,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(AppIcons.QuickEntry, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Enter report", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onOpenQuickQueue,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).height(44.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = AccentIndigoSoft,
                                    contentColor = AccentIndigo
                                ),
                                border = BorderStroke(1.dp, AccentIndigo.copy(alpha = 0.30f))
                            ) {
                                Icon(AppIcons.QuickQueue, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Queue ${snapshot.reportsPending}", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Needs a report",
                subtitle = if (snapshot.pendingCsps.isEmpty()) "Everything is filed for this date" else "${snapshot.pendingCsps.size} CSPs pending",
                actionLabel = if (snapshot.pendingCsps.isNotEmpty()) "Open queue" else null,
                onAction = onOpenQuickQueue
            )
        }

        if (snapshot.pendingCsps.isEmpty()) {
            item {
                BankingCard(contentPadding = PaddingValues(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(AppIcons.CheckCircle, contentDescription = null, tint = StatusSuccess, modifier = Modifier.size(20.dp))
                        Text(
                            if (snapshot.totalActiveCsps == 0) "No active CSPs configured."
                            else "All active CSPs have submitted for ${formatDisplayDate(snapshot.selectedDate, settings.dateFormat)}.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateBody
                        )
                    }
                }
            }
        } else {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column {
                        snapshot.pendingCsps.take(6).forEachIndexed { idx, item ->
                            PendingCspRow(
                                name = item.csp.cspName,
                                cspId = item.csp.cspId,
                                branch = item.csp.branchName,
                                status = item.reportStatus,
                                onOpenProfile = { onOpenCspProfile(item.csp.cspId) },
                                onFile = { onOpenQuickEntry(item.csp.cspId) }
                            )
                            if (idx < minOf(snapshot.pendingCsps.size, 6) - 1) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.padding(start = 62.dp)
                                )
                            }
                        }
                        if (snapshot.pendingCsps.size > 6) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            TextButton(
                                onClick = onOpenQuickQueue,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                            ) {
                                Text("View all ${snapshot.pendingCsps.size} pending")
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { showInsights = !showInsights }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Insights", style = MaterialTheme.typography.titleSmall, color = SlateMuted)
                Icon(
                    if (showInsights) AppIcons.ChevronDown else AppIcons.ChevronRight,
                    contentDescription = null,
                    tint = SlateMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (showInsights) {
            item {
                BankingCard {
                    SectionHeader(
                        title = "Parameter performance",
                        subtitle = "Coverage = CSPs with a value above zero",
                        actionLabel = if (access.can(ServiceKey.TARGETS)) "Targets" else null,
                        onAction = if (access.can(ServiceKey.TARGETS)) onOpenTargets else null
                    )
                    if (parameterPerformance.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        ParameterSummaryStrip(
                            parameterCount = parameterPerformance.size,
                            receivedCount = received,
                            topCoverage = topCoverageParameter
                        )
                        Spacer(Modifier.height(14.dp))
                        parameterPerformance.forEachIndexed { idx, row ->
                            val (accent, accentSoft) = PARAMETER_ROW_PALETTE[idx % PARAMETER_ROW_PALETTE.size]
                            ParameterPerformanceRowContent(
                                row = row,
                                totalReceived = received,
                                accent = accent,
                                accentSoft = accentSoft
                            )
                            if (idx < parameterPerformance.lastIndex) Spacer(Modifier.height(14.dp))
                        }
                    }
                }
            }

            if (topParameterPerformers.isNotEmpty()) {
                item {
                    BankingCard {
                        SectionHeader(
                            title = "Top performing CSPs",
                            subtitle = if (snapshot.hasAnyTargetSet) "Parameters at or above target" else "Parameters with a value filed"
                        )
                        Spacer(Modifier.height(8.dp))
                        topParameterPerformers.forEachIndexed { idx, performer ->
                            val breakdown = params.mapNotNull { param ->
                                val value = performer.summary.parameterValues[param.code] ?: 0
                                if (value > 0) "${param.shortName}:$value" else null
                            }.joinToString(", ")
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenCspProfile(performer.summary.csp.cspId) }
                                    .padding(vertical = 7.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    "${idx + 1}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = SlateMuted,
                                    modifier = Modifier.width(24.dp).padding(top = 1.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        performer.summary.csp.cspName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${performer.summary.csp.cspId} · ${performer.summary.csp.branchName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SlateMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${performer.hits} / ${params.size} parameters",
                                        style = MaterialTheme.typography.labelMedium.merge(TabularNumberStyle),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                    if (breakdown.isNotBlank()) {
                                        Text(
                                            breakdown,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SlateMuted,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (idx < topParameterPerformers.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
            }

            if (snapshot.recentFollowUps.isNotEmpty()) {
                item {
                    BankingCard {
                        SectionHeader("Recent follow-ups")
                        Spacer(Modifier.height(8.dp))
                        snapshot.recentFollowUps.take(4).forEach { followUp ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${followUp.cspId} · ${followUp.contactPersonName}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        followUp.quickRemark,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SlateMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                StatusBadge(
                                    text = if (followUp.status == "COMPLETED") "Done" else "Open",
                                    textColor = if (followUp.status == "COMPLETED") StatusSuccess else StatusWarning,
                                    bgColor = if (followUp.status == "COMPLETED") StatusSuccessBg else StatusWarningBg
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatColumn(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium.merge(TabularNumberStyle),
            color = color
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = SlateBody, maxLines = 1)
    }
}

private data class ParameterReceivedStat(
    val parameter: ReportParameterEntity,
    val count: Int,
    val fraction: Float
)

private data class ParameterPerformanceRow(
    val aggregate: ParameterAggregate,
    val receivedCount: Int,
    val coverageFraction: Float
)

@Composable
private fun ParameterSummaryStrip(
    parameterCount: Int,
    receivedCount: Int,
    topCoverage: ParameterPerformanceRow?
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MintSurface,
        border = BorderStroke(1.dp, MintBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                ParameterSummaryStat("$parameterCount", "Parameters", EmeraldPrimary)
                ParameterSummaryStat("$receivedCount", "Received", AccentBlue)
            }
            if (topCoverage != null && receivedCount > 0) {
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = AccentEmeraldSoft
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            "TOP COVERAGE",
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentEmerald.copy(alpha = 0.75f),
                            letterSpacing = 0.5.sp,
                            maxLines = 1
                        )
                        Text(
                            "${topCoverage.aggregate.parameter.shortName} ${(topCoverage.coverageFraction * 100).toInt()}%",
                            style = MaterialTheme.typography.labelLarge.merge(TabularNumberStyle),
                            color = AccentEmerald,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ParameterSummaryStat(value: String, label: String, color: Color) {
    Column {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium.merge(TabularNumberStyle),
            color = color
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted,
            maxLines = 1
        )
    }
}

@Composable
private fun ParameterPerformanceRowContent(
    row: ParameterPerformanceRow,
    totalReceived: Int,
    accent: Color,
    accentSoft: Color
) {
    val agg = row.aggregate
    val hasTarget = agg.target > 0
    val coveragePercent = (row.coverageFraction * 100).toInt()
    val barFraction = if (hasTarget) {
        (agg.achieved.toFloat() / agg.target.toFloat()).coerceIn(0f, 1f)
    } else {
        row.coverageFraction.coerceIn(0f, 1f)
    }
    val barColor = when {
        (hasTarget && agg.achieved >= agg.target) || row.coverageFraction >= 0.75f -> AccentEmerald
        agg.achieved > 0 || row.coverageFraction > 0f -> AccentAmber
        else -> AccentRose
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(accent)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            agg.parameter.shortName,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            if (hasTarget) "${agg.achieved} / ${agg.target}" else "${agg.achieved}",
            style = MaterialTheme.typography.labelLarge.merge(TabularNumberStyle),
            color = SlateBody,
            maxLines = 1
        )
    }
    Spacer(Modifier.height(7.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LinearProgressIndicator(
            progress = { barFraction },
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )
        Spacer(Modifier.width(10.dp))
        Surface(
            shape = RoundedCornerShape(percent = 50),
            color = accentSoft
        ) {
            Text(
                "${row.receivedCount} / $totalReceived · $coveragePercent%",
                style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                color = accent,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}

private data class CspParameterScore(
    val summary: CspDaySummary,
    val hits: Int,
    val reportedCount: Int
)

@Composable
private fun PendingCspRow(
    name: String,
    cspId: String,
    branch: String,
    status: CspDailyReportStatus,
    onOpenProfile: () -> Unit,
    onFile: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenProfile() }
            .padding(start = 16.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initialsOf(name),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "$cspId · $branch",
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        ReportStatusBadge(status)
        TextButton(onClick = onFile, contentPadding = PaddingValues(horizontal = 10.dp)) {
            Text("File", style = MaterialTheme.typography.labelLarge)
        }
    }
}

private fun initialsOf(name: String): String =
    name.trim().split(" ").filter { it.isNotBlank() }.take(2)
        .joinToString("") { it.first().uppercase() }
        .ifBlank { "C" }
