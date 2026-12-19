package com.cspmonitor.app.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cspmonitor.app.CspMonitorApp
import com.cspmonitor.app.R
import com.cspmonitor.app.data.db.DailyReportWithValues
import com.cspmonitor.app.data.db.ExcelReportPresetEntity
import com.cspmonitor.app.data.db.ReportCycleEntity
import com.cspmonitor.app.data.repository.ReportCalculator
import com.cspmonitor.app.data.repository.SaveReportResult
import com.cspmonitor.app.export.ExportFormat
import com.cspmonitor.app.export.UnmatchedCspPolicy
import com.cspmonitor.app.export.XlsxPresetEngine
import com.cspmonitor.app.export.XlsxTemplateInspection
import com.cspmonitor.app.security.ServiceKey
import com.cspmonitor.app.ui.components.*
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.CspMonitorViewModel
import com.cspmonitor.app.utils.ContactIntents
import kotlinx.serialization.json.Json

@Composable
fun ReportsHubScreen(
    viewModel: CspMonitorViewModel,
    onOpenQuickEntry: (String?) -> Unit,
    onOpenQuickQueue: () -> Unit,
    onOpenDetailedReport: (String?, Long?) -> Unit,
    onOpenReportHistory: () -> Unit,
    onOpenHourlyMonitoring: () -> Unit,
    onOpenExport: () -> Unit,
    onOpenShareDaily: () -> Unit
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as CspMonitorApp }
    val access = rememberServiceAccess(app)
    val snapshot by viewModel.dashboardSnapshot.collectAsState()
    val allReports by viewModel.allReports.collectAsState()
    val csps by viewModel.csps.collectAsState()
    val settings by viewModel.appSettings.collectAsState()
    val params by viewModel.enabledParameters.collectAsState()
    val followUps by viewModel.allFollowUps.collectAsState()
    val cspNames = remember(csps) { csps.associate { it.csp.cspId to it.csp.cspName } }
    var deleteConfirmId by remember { mutableStateOf<Long?>(null) }
    var quickEditReport by remember { mutableStateOf<DailyReportWithValues?>(null) }

    val todayReports = remember(allReports) {
        val today = ReportCalculator.todayIso()
        allReports
            .filter { it.report.reportDate == today && it.report.status != "DRAFT" }
            .sortedByDescending { it.report.submittedAt ?: it.report.updatedAt }
    }
    val dayFollowUps = remember(followUps, snapshot.selectedDate) {
        followUps.filter { it.followUpDate == snapshot.selectedDate }
    }
    val dailyTemplate = settings.dailyTextReportTemplate
    val previewText = remember(dailyTemplate, snapshot, params, dayFollowUps) {
        ReportCalculator.buildDailyTextReport(
            template = dailyTemplate,
            dateDisplay = ReportCalculator.formatDatedDdMmYyyy(snapshot.selectedDate),
            timeDisplay = ReportCalculator.nowTime12Hr(),
            receivedCount = snapshot.reportsReceived,
            pendingCount = snapshot.reportsPending,
            paramAggregates = snapshot.parameterAggregates,
            cspSummaries = snapshot.cspSummaries,
            enabledParams = params,
            followUps = dayFollowUps
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PageHeader(
            title = "Reports",
            subtitle = "${snapshot.reportsReceived} received · ${snapshot.reportsPending} pending"
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
        item {
            BankingCard(borderColor = AccentEmerald.copy(alpha = 0.30f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AccentEmeraldSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(AppIcons.WhatsApp, contentDescription = null, tint = AccentEmerald, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("WhatsApp daily text", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Live preview · ${formatDisplayDate(snapshot.selectedDate)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted,
                            maxLines = 1
                        )
                    }
                    StatusBadge("LIVE", AccentEmerald, AccentEmeraldSoft)
                }
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        Text(
                            previewText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        viewModel.updateSettings { it.copy(dailyTextReportTemplate = dailyTemplate) }
                        ContactIntents.shareTextToWhatsAppOrChooser(context, previewText)
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Icon(AppIcons.WhatsApp, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Share to WhatsApp group", maxLines = 1)
                }
            }
        }

        item {
            SectionLabel("Tools")
            Spacer(Modifier.height(4.dp))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column {
                    ToolRow(
                        icon = AppIcons.WhatsApp,
                        title = "CSP & parameter report",
                        subtitle = "Daily text, CSP and parameter breakdown",
                        iconTint = AccentEmerald,
                        iconBackground = AccentEmeraldSoft
                    ) { onOpenShareDaily() }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(start = 62.dp))
                    if (access.can(ServiceKey.HOURLY_MONITORING)) {
                        ToolRow(
                            icon = AppIcons.HourlyMonitor,
                            title = "Hourly cycles",
                            subtitle = "Slots, deadlines and compliance",
                            iconTint = AccentCyan,
                            iconBackground = AccentCyanSoft
                        ) { onOpenHourlyMonitoring() }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(start = 62.dp))
                    }
                    ToolRow(
                        icon = AppIcons.History,
                        title = "Report history",
                        subtitle = "Audit trail and corrections",
                        iconTint = AccentViolet,
                        iconBackground = AccentVioletSoft
                    ) { onOpenReportHistory() }
                    if (access.can(ServiceKey.EXPORT)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(start = 62.dp))
                        ToolRow(
                            icon = AppIcons.Export,
                            title = "Export",
                            subtitle = "PDF, CSV and image files",
                            iconTint = AccentTeal,
                            iconBackground = AccentTealSoft
                        ) { onOpenExport() }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            SectionHeader(
                title = "Recent reports",
                subtitle = "Received today · ${todayReports.size} · tap to edit",
                actionLabel = if (todayReports.isNotEmpty()) "View all" else null,
                onAction = onOpenReportHistory
            )
            Spacer(Modifier.height(4.dp))
        }

        if (todayReports.isEmpty()) {
            item {
                BankingCard {
                    IllustratedEmptyState(
                        imageRes = R.drawable.empty_no_reports,
                        title = "No reports received today",
                        subtitle = "Reports filed for today will appear here."
                    )
                }
            }
        }

        items(todayReports, key = { it.report.id }) { rw ->
            val total = rw.values.sumOf { it.value }
            val timeStr = ReportCalculator.formatTimestamp12Hr(rw.report.submittedAt ?: rw.report.updatedAt, "hh:mm a")
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = { quickEditReport = rw })
                            .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                cspNames[rw.report.cspId] ?: rw.report.cspId,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                            Text(
                                "${rw.report.cspId} · ${formatDisplayDate(rw.report.reportDate)} · $timeStr",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted,
                                maxLines = 1
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            StatusBadge(
                                rw.report.status,
                                when (rw.report.status) {
                                    "SUBMITTED" -> StatusSuccess
                                    "LATE" -> StatusDanger
                                    "PARTIAL", "DRAFT" -> StatusWarning
                                    else -> StatusInfo
                                },
                                when (rw.report.status) {
                                    "SUBMITTED" -> StatusSuccessBg
                                    "LATE" -> StatusDangerBg
                                    "PARTIAL", "DRAFT" -> StatusWarningBg
                                    else -> StatusInfoBg
                                }
                            )
                            Spacer(Modifier.height(3.dp))
                            Text("Total $total", style = MaterialTheme.typography.labelMedium.merge(TabularNumberStyle), color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    if (access.can(ServiceKey.EDIT_REPORTS)) {
                        IconButton(onClick = { deleteConfirmId = rw.report.id }, modifier = Modifier.size(36.dp)) {
                            Icon(AppIcons.Trash, contentDescription = "Delete report", tint = AccentRose, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
        }
    }

    deleteConfirmId?.let { rId ->
        AlertDialog(
            onDismissRequest = { deleteConfirmId = null },
            shape = RoundedCornerShape(18.dp),
            title = { Text("Delete report?") },
            text = { Text("This permanently removes the report entry.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteReport(rId)
                        deleteConfirmId = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRose)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmId = null }) { Text("Cancel") }
            }
        )
    }

    quickEditReport?.let { rw ->
        ReportQuickEditSheet(
            rw = rw,
            cspName = cspNames[rw.report.cspId] ?: rw.report.cspId,
            viewModel = viewModel,
            onDismiss = { quickEditReport = null }
        )
    }
}

@Composable
private fun ReportQuickEditSheet(
    rw: DailyReportWithValues,
    cspName: String,
    viewModel: CspMonitorViewModel,
    onDismiss: () -> Unit
) {
    val params by viewModel.enabledParameters.collectAsState()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val inputs = remember(rw.report.id) {
        mutableStateMapOf<String, String>().apply {
            rw.values.forEach { put(it.parameterCode, it.value.toString()) }
        }
    }
    var remarks by remember(rw.report.id) { mutableStateOf(rw.report.remarks) }
    var isPartial by remember(rw.report.id) { mutableStateOf(rw.report.isPartial) }
    var isZeroReport by remember(rw.report.id) { mutableStateOf(rw.report.isZeroReport) }
    var statusError by remember(rw.report.id) { mutableStateOf<String?>(null) }
    var isSaving by remember(rw.report.id) { mutableStateOf(false) }

    LaunchedEffect(rw.report.id) {
        inputs.clear()
        rw.values.forEach { v -> inputs[v.parameterCode] = v.value.toString() }
        remarks = rw.report.remarks
        isPartial = rw.report.isPartial
        isZeroReport = rw.report.isZeroReport
        statusError = null
        isSaving = false
    }

    val cycleLabel = rw.report.cycleLabel.ifBlank { rw.report.cycleId }
    val savedTotal = rw.values.sumOf { it.value }
    val runningTotal = params.sumOf { inputs[it.code]?.trim()?.toIntOrNull() ?: 0 }
    val statusLabel = when (rw.report.status) {
        "SUBMITTED" -> "Submitted"
        "LATE" -> "Late"
        "PARTIAL" -> "Partial"
        "DRAFT" -> "Draft"
        "ZERO_REPORT" -> "Zero"
        else -> rw.report.status
    }
    val statusTextColor = when (rw.report.status) {
        "SUBMITTED" -> StatusSuccess
        "LATE" -> StatusDanger
        "PARTIAL", "DRAFT" -> StatusWarning
        else -> StatusInfo
    }
    val statusBgColor = when (rw.report.status) {
        "SUBMITTED" -> StatusSuccessBg
        "LATE" -> StatusDangerBg
        "PARTIAL", "DRAFT" -> StatusWarningBg
        else -> StatusInfoBg
    }

    fun close() {
        focusManager.clearFocus()
        keyboardController?.hide()
        onDismiss()
    }

    fun submit() {
        if (isSaving) return
        focusManager.clearFocus()
        keyboardController?.hide()
        statusError = null
        val enabledCodes = params.map { it.code }.toSet()
        val map = params.associate { p ->
            p.code to (inputs[p.code]?.trim()?.toIntOrNull() ?: 0)
        } + rw.values
            .filter { it.parameterCode !in enabledCodes }
            .associate { it.parameterCode to it.value }
        isSaving = true
        viewModel.saveOrSubmitReport(
            existingReportId = rw.report.id,
            cspId = rw.report.cspId,
            reportDate = rw.report.reportDate,
            cycleId = rw.report.cycleId,
            parameterValues = map,
            isDraft = false,
            isPartial = isPartial,
            isZeroReport = isZeroReport,
            attributedOperatorName = rw.report.attributedOperatorName,
            attributedRole = rw.report.attributedRole,
            remarks = remarks,
            allowOverwriteDuplicate = true,
            correctionReason = "Quick edit"
        ) { res ->
            when (res) {
                is SaveReportResult.Success -> {
                    viewModel.emitMessage("Report updated for ${rw.report.cspId}")
                    onDismiss()
                }
                is SaveReportResult.DuplicateExists -> {
                    isSaving = false
                    statusError = "A report already exists for this cycle."
                }
                is SaveReportResult.Error -> {
                    isSaving = false
                    statusError = res.message
                }
            }
        }
    }

    Dialog(
        onDismissRequest = { close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.50f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { close() }
                    )
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.80f)
                    .imePadding(),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = MaterialTheme.colorScheme.background,
                shadowElevation = 20.dp
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Brush.horizontalGradient(listOf(AccentEmerald, AccentTeal)))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 18.dp, end = 10.dp, top = 8.dp, bottom = 14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 38.dp, height = 4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(Color.White.copy(alpha = 0.35f))
                                )
                            }
                            Row(verticalAlignment = Alignment.Top) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Quick edit report",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        cspName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${rw.report.cspId} · ${formatDisplayDate(rw.report.reportDate)} · $cycleLabel",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.82f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color.White.copy(alpha = 0.16f)
                                ) {
                                    IconButton(onClick = { close() }, modifier = Modifier.size(34.dp)) {
                                        Icon(
                                            AppIcons.Close,
                                            contentDescription = "Close",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StatusBadge(statusLabel, statusTextColor, statusBgColor)
                                Surface(
                                    shape = RoundedCornerShape(7.dp),
                                    color = Color.White.copy(alpha = 0.18f)
                                ) {
                                    Text(
                                        "Total $savedTotal",
                                        style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = AccentEmeraldSoft,
                            border = BorderStroke(1.dp, AccentEmerald.copy(alpha = 0.30f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    AppIcons.CheckCircle,
                                    contentDescription = null,
                                    tint = AccentEmerald,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Loaded from saved report",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = EmeraldDeep
                                    )
                                    Text(
                                        "${rw.values.size} saved figure${if (rw.values.size == 1) "" else "s"} prefilled · edit any value to correct",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SlateBody,
                                        maxLines = 2
                                    )
                                }
                            }
                        }

                        BankingCard(contentPadding = PaddingValues(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Report figures", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Entry total $runningTotal",
                                    style = MaterialTheme.typography.labelLarge.merge(TabularNumberStyle),
                                    color = AccentTeal
                                )
                            }
                            Spacer(Modifier.height(10.dp))

                            if (params.isEmpty()) {
                                Text(
                                    "No parameters enabled",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateMuted
                                )
                            }
                            val quickEditFocusRequesters = remember(params.size) { List(params.size + 1) { FocusRequester() } }
                            params.chunked(2).forEachIndexed { rowIdx, pair ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pair.forEachIndexed { colIdx, p ->
                                        val idx = rowIdx * 2 + colIdx
                                        val nextRequester = quickEditFocusRequesters[idx + 1]
                                        SelectAllOutlinedTextField(
                                            value = inputs[p.code] ?: "",
                                            onValueChange = { raw ->
                                                if (raw.all(Char::isDigit) && raw.length <= 6) {
                                                    inputs[p.code] = raw
                                                }
                                            },
                                            label = { Text(p.shortName, maxLines = 1) },
                                            placeholder = { Text("0") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = KeyboardType.Number,
                                                imeAction = ImeAction.Next
                                            ),
                                            keyboardActions = KeyboardActions(
                                                onNext = { nextRequester.requestFocus() }
                                            ),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = AccentEmerald,
                                                focusedLabelColor = AccentEmerald,
                                                cursorColor = AccentEmerald
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .focusRequester(quickEditFocusRequesters[idx])
                                                .focusProperties { next = nextRequester }
                                        )
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }

                            OutlinedTextField(
                                value = remarks,
                                onValueChange = { remarks = it },
                                label = { Text("Remarks (optional)") },
                                minLines = 1,
                                maxLines = 3,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AccentEmerald,
                                    focusedLabelColor = AccentEmerald,
                                    cursorColor = AccentEmerald
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(quickEditFocusRequesters[params.size])
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Checkbox(checked = isPartial, onCheckedChange = { isPartial = it })
                                    Text("Partial", style = MaterialTheme.typography.bodySmall)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Checkbox(
                                        checked = isZeroReport,
                                        onCheckedChange = {
                                            isZeroReport = it
                                            if (it) params.forEach { p -> inputs[p.code] = "0" }
                                        }
                                    )
                                    Text("Zero / Nil", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp)
                        ) {
                            statusError?.let { msg ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = StatusDangerBg,
                                    border = BorderStroke(1.dp, StatusDanger)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            AppIcons.AlertCircle,
                                            contentDescription = null,
                                            tint = StatusDanger,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            msg,
                                            color = StatusDanger,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                            }
                            Button(
                                onClick = { submit() },
                                enabled = !isSaving,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentEmerald,
                                    contentColor = Color.White,
                                    disabledContainerColor = AccentEmerald.copy(alpha = 0.55f),
                                    disabledContentColor = Color.White
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                if (isSaving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = Color.White,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(8.dp))
                                } else {
                                    Icon(AppIcons.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text("Save report", fontWeight = FontWeight.SemiBold)
                            }
                            TextButton(
                                onClick = { close() },
                                enabled = !isSaving,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                            ) {
                                Text("Cancel", color = SlateMuted)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ShareDailyReportScreen(
    viewModel: CspMonitorViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val snapshot by viewModel.dashboardSnapshot.collectAsState()
    val settings by viewModel.appSettings.collectAsState()
    val csps by viewModel.csps.collectAsState()
    val params by viewModel.enabledParameters.collectAsState()
    val allParams by viewModel.allParameters.collectAsState()
    val allCycles by viewModel.allCycles.collectAsState()
    val allReports by viewModel.allReports.collectAsState()
    val followUps by viewModel.allFollowUps.collectAsState()

    val activeCsps = remember(csps) { csps.filter { it.csp.isActive } }

    var tabIdx by remember { mutableIntStateOf(0) }
    var useDailyTemplate by remember { mutableStateOf(false) }
    var template by remember(settings.dailyTextReportTemplate) { mutableStateOf(settings.dailyTextReportTemplate) }

    var startDate by remember { mutableStateOf(snapshot.selectedDate.ifBlank { ReportCalculator.todayIso() }) }
    var useDateRange by remember { mutableStateOf(false) }
    var endDate by remember { mutableStateOf(startDate) }
    val effectiveEndDate = if (useDateRange && endDate >= startDate) endDate else startDate

    var allCspsMode by remember { mutableStateOf(true) }
    var cspSearch by remember { mutableStateOf("") }
    val selectedCspIds = remember { mutableStateListOf<String>() }
    val selectedParamCodes = remember {
        mutableStateListOf<String>().apply { addAll(params.map { it.code }) }
    }
    var pendingDownloadFormat by remember { mutableStateOf<ExportFormat?>(null) }
    var pendingSafFormat by remember { mutableStateOf<ExportFormat?>(null) }

    LaunchedEffect(activeCsps) {
        val validIds = activeCsps.map { it.csp.cspId }.toSet()
        selectedCspIds.retainAll(validIds)
    }

    LaunchedEffect(params) {
        if (selectedParamCodes.isEmpty() && params.isNotEmpty()) {
            selectedParamCodes.addAll(params.map { it.code })
        } else {
            val validCodes = params.map { it.code }.toSet()
            selectedParamCodes.retainAll(validCodes)
        }
    }

    val effectiveCspIds = remember(allCspsMode, activeCsps, selectedCspIds.toList()) {
        if (allCspsMode) activeCsps.map { it.csp.cspId }.toSet()
        else selectedCspIds.toSet()
    }
    val effectiveParamCodes = remember(selectedParamCodes.toList()) {
        selectedParamCodes.toSet()
    }

    val table = remember(
        effectiveCspIds,
        effectiveParamCodes,
        startDate,
        effectiveEndDate,
        allReports,
        csps,
        params,
        allParams,
        allCycles,
        settings.reportingMode
    ) {
        viewModel.buildCustomFilteredTable(
            selectedCspIds = effectiveCspIds,
            selectedParamCodes = effectiveParamCodes,
            startDate = startDate,
            endDate = effectiveEndDate
        )
    }
    val tableText = remember(table) {
        viewModel.formatCustomFilteredText(table)
    }
    val hasSelection = effectiveCspIds.isNotEmpty() && effectiveParamCodes.isNotEmpty()

    val storagePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val fmt = pendingDownloadFormat
        pendingDownloadFormat = null
        if (fmt != null && granted) {
            viewModel.saveExportToDownloads(context, table, fmt, "CSP_Param_Report")
        } else if (fmt != null) {
            viewModel.saveExportToDownloads(context, table, fmt, "CSP_Param_Report")
        }
    }

    val safLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val fmt = pendingSafFormat
        pendingSafFormat = null
        if (uri != null && fmt != null) {
            viewModel.exportToUri(context, uri, table, fmt)
        }
    }

    fun triggerDownload(format: ExportFormat) {
        if (!com.cspmonitor.app.utils.ReportDownloads.hasLegacyStoragePermission(context)) {
            pendingDownloadFormat = format
            storagePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            viewModel.saveExportToDownloads(context, table, format, "CSP_Param_Report")
        }
    }

    fun triggerPickFolder(format: ExportFormat) {
        pendingSafFormat = format
        try {
            safLauncher.launch("CSP_Param_Report_${startDate}.${format.ext}")
        } catch (_: ActivityNotFoundException) {
            pendingSafFormat = null
            triggerDownload(format)
        } catch (t: Throwable) {
            pendingSafFormat = null
            viewModel.emitMessage("Picker error: ${t.message}")
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "CSP & parameter report",
            subtitle = "${table.subtitle} · ${effectiveCspIds.size} CSP(s) · ${effectiveParamCodes.size} param(s)",
            onBack = onBack
        )
        TabRow(selectedTabIndex = tabIdx) {
            Tab(selected = tabIdx == 0, onClick = { tabIdx = 0 }, text = { Text("PDF / Excel / Image") })
            Tab(selected = tabIdx == 1, onClick = { tabIdx = 1 }, text = { Text("Text") })
            Tab(selected = tabIdx == 2, onClick = { tabIdx = 2 }, text = { Text("Excel Preset") })
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (tabIdx == 2) {
                ExcelPresetTabSection(
                    viewModel = viewModel,
                    startDate = startDate,
                    endDate = effectiveEndDate,
                    useDateRange = useDateRange,
                    onStartDateChange = { picked ->
                        startDate = picked
                        if (endDate < picked) endDate = picked
                    },
                    onEndDateChange = { picked ->
                        endDate = if (picked < startDate) startDate else picked
                    },
                    onToggleRange = { enabled ->
                        useDateRange = enabled
                        if (!enabled) endDate = startDate
                    }
                )
            } else if (tabIdx == 1 && useDailyTemplate) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !useDailyTemplate,
                        onClick = { useDailyTemplate = false },
                        label = { Text("CSP & Parameter Table") }
                    )
                    FilterChip(
                        selected = useDailyTemplate,
                        onClick = { useDailyTemplate = true },
                        label = { Text("Daily WhatsApp Format") }
                    )
                }
                DailyTemplateTextSection(
                    snapshot = snapshot,
                    followUps = followUps,
                    params = params,
                    template = template,
                    onTemplateChange = { template = it },
                    onSaveTemplate = {
                        viewModel.updateSettings { it.copy(dailyTextReportTemplate = template) }
                        viewModel.emitMessage("Daily text format saved")
                    },
                    onResetTemplate = {
                        template = com.cspmonitor.app.data.db.AppSettingsEntity.DEFAULT_DAILY_TEXT_TEMPLATE
                        viewModel.updateSettings { it.copy(dailyTextReportTemplate = template) }
                        viewModel.emitMessage("Reset to Business Figure Format")
                    },
                    onShareText = { text ->
                        viewModel.updateSettings { it.copy(dailyTextReportTemplate = template) }
                        ContactIntents.shareTextToWhatsAppOrChooser(context, text)
                    }
                )
            } else {
                CspParameterFilterCard(
                    context = context,
                    startDate = startDate,
                    endDate = effectiveEndDate,
                    useDateRange = useDateRange,
                    onStartDateChange = { picked ->
                        startDate = picked
                        if (endDate < picked) endDate = picked
                    },
                    onEndDateChange = { picked ->
                        endDate = if (picked < startDate) startDate else picked
                    },
                    onToggleRange = { enabled ->
                        useDateRange = enabled
                        if (!enabled) endDate = startDate
                    },
                    activeCsps = activeCsps,
                    allCspsMode = allCspsMode,
                    onAllCspsModeChange = { allCspsMode = it },
                    cspSearch = cspSearch,
                    onCspSearchChange = { cspSearch = it },
                    selectedCspIds = selectedCspIds,
                    params = params,
                    selectedParamCodes = selectedParamCodes
                )

                if (tabIdx == 1) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !useDailyTemplate,
                            onClick = { useDailyTemplate = false },
                            label = { Text("CSP & Parameter Table") }
                        )
                        FilterChip(
                            selected = useDailyTemplate,
                            onClick = { useDailyTemplate = true },
                            label = { Text("Daily WhatsApp Format") }
                        )
                    }

                    CspParameterTextSection(
                        tableText = tableText,
                        hasSelection = hasSelection,
                        onCopy = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("CSP & Parameter Report", tableText))
                            Toast.makeText(context, "Report text copied", Toast.LENGTH_SHORT).show()
                        },
                        onShare = {
                            ContactIntents.shareTextToWhatsAppOrChooser(context, tableText)
                        }
                    )
                } else {
                    CspParameterExportSection(
                        table = table,
                        hasSelection = hasSelection,
                        onDownloadPdf = { triggerDownload(ExportFormat.PDF) },
                        onSharePdf = { viewModel.exportAndShare(context, table, ExportFormat.PDF, "CSP_Param_Report") },
                        onSavePdfFolder = { triggerPickFolder(ExportFormat.PDF) },
                        onDownloadExcel = { triggerDownload(ExportFormat.XLSX) },
                        onShareExcel = { viewModel.exportAndShare(context, table, ExportFormat.XLSX, "CSP_Param_Report") },
                        onSaveExcelFolder = { triggerPickFolder(ExportFormat.XLSX) },
                        onDownloadImage = { triggerDownload(ExportFormat.IMAGE) },
                        onShareImage = { viewModel.exportAndShare(context, table, ExportFormat.IMAGE, "CSP_Param_Report") },
                        onSaveImageFolder = { triggerPickFolder(ExportFormat.IMAGE) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CspParameterFilterCard(
    context: Context,
    startDate: String,
    endDate: String,
    useDateRange: Boolean,
    onStartDateChange: (String) -> Unit,
    onEndDateChange: (String) -> Unit,
    onToggleRange: (Boolean) -> Unit,
    activeCsps: List<com.cspmonitor.app.data.db.CspWithOperators>,
    allCspsMode: Boolean,
    onAllCspsModeChange: (Boolean) -> Unit,
    cspSearch: String,
    onCspSearchChange: (String) -> Unit,
    selectedCspIds: MutableList<String>,
    params: List<com.cspmonitor.app.data.db.ReportParameterEntity>,
    selectedParamCodes: MutableList<String>
) {
    BankingCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Date", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            FilterChip(
                selected = useDateRange,
                onClick = { onToggleRange(!useDateRange) },
                label = { Text("Date Range") }
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { showDatePicker(context, startDate, onStartDateChange) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(AppIcons.Calendar, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (useDateRange) "From: ${ReportCalculator.formatDatedDdMmYyyy(startDate)}" else ReportCalculator.formatDatedDdMmYyyy(startDate))
            }
            if (useDateRange) {
                OutlinedButton(
                    onClick = { showDatePicker(context, endDate, onEndDateChange) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(AppIcons.Calendar, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("To: ${ReportCalculator.formatDatedDdMmYyyy(endDate)}")
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val cspCountLabel = if (allCspsMode) "${activeCsps.size} (All)" else "${selectedCspIds.size}/${activeCsps.size}"
            Text("CSPs ($cspCountLabel)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = allCspsMode,
                    onClick = { onAllCspsModeChange(true) },
                    label = { Text("All") }
                )
                FilterChip(
                    selected = !allCspsMode,
                    onClick = { onAllCspsModeChange(false) },
                    label = { Text("Select") }
                )
            }
        }

        if (!allCspsMode) {
            Spacer(Modifier.height(6.dp))
            SmoothSearchBar(
                query = cspSearch,
                onQueryChange = onCspSearchChange,
                placeholder = "Search CSP ID or name"
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (selectedCspIds.isEmpty()) "Tap 1 CSP or multiple CSPs" else "${selectedCspIds.size} CSP(s) selected",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
                Row {
                    TextButton(onClick = {
                        selectedCspIds.clear()
                        selectedCspIds.addAll(activeCsps.map { it.csp.cspId })
                    }) { Text("Select All") }
                    TextButton(onClick = { selectedCspIds.clear() }) { Text("Clear") }
                }
            }
            val q = cspSearch.trim().lowercase()
            val visibleCsps = remember(activeCsps, q) {
                if (q.isBlank()) activeCsps
                else activeCsps.filter {
                    it.csp.cspId.lowercase().contains(q) || it.csp.cspName.lowercase().contains(q)
                }
            }
            if (visibleCsps.isEmpty()) {
                Text("No matching active CSPs", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
            } else {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 170.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    visibleCsps.forEach { cw ->
                        val sel = cw.csp.cspId in selectedCspIds
                        FilterChip(
                            selected = sel,
                            onClick = {
                                if (sel) selectedCspIds.remove(cw.csp.cspId)
                                else selectedCspIds.add(cw.csp.cspId)
                            },
                            label = { Text("${cw.csp.cspId} · ${cw.csp.cspName}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Parameters (${selectedParamCodes.size}/${params.size})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Row {
                TextButton(onClick = {
                    selectedParamCodes.clear()
                    selectedParamCodes.addAll(params.map { it.code })
                }) { Text("All") }
                TextButton(onClick = { selectedParamCodes.clear() }) { Text("Clear") }
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            params.forEach { p ->
                val sel = p.code in selectedParamCodes
                FilterChip(
                    selected = sel,
                    onClick = {
                        if (sel) selectedParamCodes.remove(p.code)
                        else selectedParamCodes.add(p.code)
                    },
                    label = { Text(p.shortName) }
                )
            }
        }
    }
}

@Composable
private fun CspParameterTextSection(
    tableText: String,
    hasSelection: Boolean,
    onCopy: () -> Unit,
    onShare: () -> Unit
) {
    BankingCard {
        Text("Text Report Preview", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(6.dp))
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .horizontalScroll(rememberScrollState())
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                Text(
                    text = if (hasSelection) tableText else "Select at least one CSP and one parameter.",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                )
            }
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = onCopy,
            enabled = hasSelection,
            modifier = Modifier.weight(1f)
        ) {
            Icon(AppIcons.Copy, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Copy Text")
        }
        Button(
            onClick = onShare,
            enabled = hasSelection,
            colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald, contentColor = Color.White),
            modifier = Modifier.weight(1f)
        ) {
            Icon(AppIcons.WhatsApp, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Share Text")
        }
    }
}

@Composable
private fun CspParameterExportSection(
    table: com.cspmonitor.app.export.ExportTableData,
    hasSelection: Boolean,
    onDownloadPdf: () -> Unit,
    onSharePdf: () -> Unit,
    onSavePdfFolder: () -> Unit,
    onDownloadExcel: () -> Unit,
    onShareExcel: () -> Unit,
    onSaveExcelFolder: () -> Unit,
    onDownloadImage: () -> Unit,
    onShareImage: () -> Unit,
    onSaveImageFolder: () -> Unit
) {
    BankingCard {
        Text("Table Preview", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Text(table.subtitle, style = MaterialTheme.typography.bodySmall, color = SlateMuted)
        Spacer(Modifier.height(8.dp))
        if (!hasSelection || table.rows.isEmpty()) {
            Text(
                "Select at least one CSP and one parameter to preview and download.",
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted
            )
        } else {
            ExportPreviewTable(table)
        }
    }

    ExportActionRow(
        downloadLabel = "Download PDF",
        icon = AppIcons.FilePdf,
        containerColor = AccentBlue,
        enabled = hasSelection,
        onDownload = onDownloadPdf,
        onShare = onSharePdf,
        onPickFolder = onSavePdfFolder
    )

    ExportActionRow(
        downloadLabel = "Download Excel",
        icon = AppIcons.FileCsv,
        containerColor = AccentEmerald,
        enabled = hasSelection,
        onDownload = onDownloadExcel,
        onShare = onShareExcel,
        onPickFolder = onSaveExcelFolder
    )

    ExportActionRow(
        downloadLabel = "Download Image",
        icon = AppIcons.Download,
        containerColor = AccentTeal,
        enabled = hasSelection,
        onDownload = onDownloadImage,
        onShare = onShareImage,
        onPickFolder = onSaveImageFolder
    )
}

@Composable
private fun ExportActionRow(
    downloadLabel: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    containerColor: Color,
    enabled: Boolean,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    onPickFolder: () -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Button(
            onClick = onDownload,
            enabled = enabled,
            colors = ButtonDefaults.buttonColors(containerColor = containerColor, contentColor = Color.White),
            modifier = Modifier.weight(1.3f)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(downloadLabel, maxLines = 1)
        }
        OutlinedButton(
            onClick = onShare,
            enabled = enabled,
            modifier = Modifier.weight(0.9f)
        ) {
            Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Share", maxLines = 1)
        }
        OutlinedIconButton(
            onClick = onPickFolder,
            enabled = enabled
        ) {
            Icon(AppIcons.Export, contentDescription = "Pick folder", modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ExportPreviewTable(table: com.cspmonitor.app.export.ExportTableData) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .heightIn(max = 280.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(modifier = Modifier.background(EmeraldPrimary).padding(vertical = 8.dp, horizontal = 6.dp)) {
                table.headers.forEachIndexed { idx, header ->
                    Text(
                        text = header,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = if (idx == 0) TextAlign.Start else TextAlign.End,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(if (idx == 0) 98.dp else 78.dp).padding(horizontal = 4.dp)
                    )
                }
            }
            table.rows.forEachIndexed { rIdx, row ->
                val isTotal = row.firstOrNull() == "TOTAL"
                val rowBg = when {
                    isTotal -> MintSurface
                    rIdx % 2 == 1 -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    else -> MaterialTheme.colorScheme.surface
                }
                Row(modifier = Modifier.background(rowBg).padding(vertical = 6.dp, horizontal = 6.dp)) {
                    table.headers.indices.forEach { cIdx ->
                        Text(
                            text = row.getOrNull(cIdx).orEmpty(),
                            style = MaterialTheme.typography.bodySmall.merge(TabularNumberStyle),
                            fontWeight = if (isTotal) FontWeight.Bold else FontWeight.Normal,
                            color = if (isTotal) EmeraldDeep else MaterialTheme.colorScheme.onSurface,
                            textAlign = if (cIdx == 0) TextAlign.Start else TextAlign.End,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(if (cIdx == 0) 98.dp else 78.dp).padding(horizontal = 4.dp)
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        }
    }
}

@Composable
private fun DailyTemplateTextSection(
    snapshot: com.cspmonitor.app.ui.viewmodel.DashboardSnapshot,
    followUps: List<com.cspmonitor.app.data.db.FollowUpEntity>,
    params: List<com.cspmonitor.app.data.db.ReportParameterEntity>,
    template: String,
    onTemplateChange: (String) -> Unit,
    onSaveTemplate: () -> Unit,
    onResetTemplate: () -> Unit,
    onShareText: (String) -> Unit
) {
    val dayFollowUps = remember(followUps, snapshot.selectedDate) {
        followUps.filter { it.followUpDate == snapshot.selectedDate }
    }
    val previewText = remember(template, snapshot, params, dayFollowUps) {
        ReportCalculator.buildDailyTextReport(
            template = template,
            dateDisplay = ReportCalculator.formatDatedDdMmYyyy(snapshot.selectedDate),
            timeDisplay = ReportCalculator.nowTime12Hr(),
            receivedCount = snapshot.reportsReceived,
            pendingCount = snapshot.reportsPending,
            paramAggregates = snapshot.parameterAggregates,
            cspSummaries = snapshot.cspSummaries,
            enabledParams = params,
            followUps = dayFollowUps
        )
    }

    BankingCard {
        Text("Live WhatsApp Message Preview", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(6.dp))
        Text(previewText, style = MaterialTheme.typography.bodySmall)
    }

    Button(
        onClick = { onShareText(previewText) },
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(AppIcons.WhatsApp, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Share Text to WhatsApp Group")
    }

    BankingCard {
        Text("Customize Daily Text Format", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Text(
            "Variables: {Date}, {PARAM_TOTALS}, {NOT_REPORTED}",
            style = MaterialTheme.typography.bodySmall,
            color = SlateMuted
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = template,
            onValueChange = onTemplateChange,
            minLines = 5,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onSaveTemplate) { Text("Save Format") }
            TextButton(onClick = onResetTemplate) { Text("Reset Default") }
        }
    }
}

private data class PresetEditorDraft(
    val existingPreset: ExcelReportPresetEntity? = null,
    val fileName: String,
    val templateBytes: ByteArray?,
    val inspection: XlsxTemplateInspection
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExcelPresetTabSection(
    viewModel: CspMonitorViewModel,
    startDate: String,
    endDate: String,
    useDateRange: Boolean,
    onStartDateChange: (String) -> Unit,
    onEndDateChange: (String) -> Unit,
    onToggleRange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val presets by viewModel.excelPresets.collectAsState()
    val csps by viewModel.csps.collectAsState()
    val params by viewModel.enabledParameters.collectAsState()
    val allParams by viewModel.allParameters.collectAsState()
    val availableParams = remember(params, allParams) {
        (params + allParams).distinctBy { it.code }.sortedBy { it.sortOrder }
    }

    var selectedPresetId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(presets) {
        if (presets.isNotEmpty() && presets.none { it.id == selectedPresetId }) {
            selectedPresetId = presets.first().id
        } else if (presets.isEmpty()) {
            selectedPresetId = null
        }
    }
    val selectedPreset = remember(presets, selectedPresetId) {
        presets.firstOrNull { it.id == selectedPresetId }
    }

    var editorDraft by remember { mutableStateOf<PresetEditorDraft?>(null) }
    var deleteConfirmPreset by remember { mutableStateOf<ExcelReportPresetEntity?>(null) }
    var pendingDownloadPreset by remember { mutableStateOf<ExcelReportPresetEntity?>(null) }

    val openXlsxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.readUploadedXlsxUri(context, uri) { res ->
                res.onSuccess { (fileName, bytes) ->
                    viewModel.inspectXlsxBytes(bytes).onSuccess { inspection ->
                        editorDraft = PresetEditorDraft(
                            existingPreset = null,
                            fileName = fileName,
                            templateBytes = bytes,
                            inspection = inspection
                        )
                    }.onFailure { err ->
                        viewModel.emitMessage("Cannot read Excel: ${err.message}")
                    }
                }.onFailure { err ->
                    viewModel.emitMessage(err.message ?: "Unable to read Excel file")
                }
            }
        }
    }

    val storagePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        val target = pendingDownloadPreset
        pendingDownloadPreset = null
        if (target != null) {
            viewModel.exportExcelPresetToDownloads(context, target, startDate, endDate)
        }
    }

    val safExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    ) { uri ->
        val target = selectedPreset
        if (uri != null && target != null) {
            viewModel.exportExcelPresetToUri(context, uri, target, startDate, endDate)
        }
    }

    fun triggerPresetDownload(preset: ExcelReportPresetEntity) {
        if (!com.cspmonitor.app.utils.ReportDownloads.hasLegacyStoragePermission(context)) {
            pendingDownloadPreset = preset
            storagePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            viewModel.exportExcelPresetToDownloads(context, preset, startDate, endDate)
        }
    }

    // Date card
    BankingCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Report Date", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            FilterChip(
                selected = useDateRange,
                onClick = { onToggleRange(!useDateRange) },
                label = { Text("Date Range") }
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { showDatePicker(context, startDate, onStartDateChange) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(AppIcons.Calendar, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (useDateRange) "From: ${ReportCalculator.formatDatedDdMmYyyy(startDate)}" else ReportCalculator.formatDatedDdMmYyyy(startDate))
            }
            if (useDateRange) {
                OutlinedButton(
                    onClick = { showDatePicker(context, endDate, onEndDateChange) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(AppIcons.Calendar, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("To: ${ReportCalculator.formatDatedDdMmYyyy(endDate)}")
                }
            }
        }
    }

    // Upload Excel template card
    BankingCard(borderColor = AccentEmerald.copy(alpha = 0.35f)) {
        Text("Upload Excel Template (.xlsx)", style = MaterialTheme.typography.titleSmall, color = AccentEmerald)
        Spacer(Modifier.height(4.dp))
        Text(
            "Upload your Excel sheet once to save it as a preset. Later, export the exact same file with collected data filled for matching CSP IDs while keeping other CSP IDs, styles, and formulas intact.",
            style = MaterialTheme.typography.bodySmall,
            color = SlateMuted
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                try {
                    openXlsxLauncher.launch(
                        arrayOf(
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            "application/octet-stream",
                            "*/*"
                        )
                    )
                } catch (t: Throwable) {
                    viewModel.emitMessage("File picker error: ${t.message}")
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(AppIcons.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text("Upload .xlsx & Create Preset")
        }
    }

    // Saved presets list
    BankingCard {
        Text("Saved Excel Presets (${presets.size})", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(6.dp))
        if (presets.isEmpty()) {
            Text(
                "No Excel presets saved yet. Upload an .xlsx file above to create one.",
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { preset ->
                    val isSel = preset.id == selectedPreset?.id
                    val mapCount = remember(preset.paramMappingsJson) {
                        viewModel.parsePresetParamMappings(preset.paramMappingsJson).size
                    }
                    val policyLabel = UnmatchedCspPolicy.fromName(preset.unmatchedPolicy).label
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSel) AccentTealSoft.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(
                            width = if (isSel) 1.5.dp else 1.dp,
                            color = if (isSel) AccentTeal else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedPresetId = preset.id }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        preset.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isSel) AccentTeal else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        "${preset.fileName} · Sheet: ${preset.sheetName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SlateMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "CSP ID: Col ${preset.cspIdColumn} · $mapCount param(s) · Other CSPs: $policyLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SlateMuted
                                    )
                                }
                                Row {
                                    IconButton(
                                        onClick = {
                                            val bytes = viewModel.readPresetBytes(context, preset)
                                            if (bytes == null) {
                                                viewModel.emitMessage("Saved template file missing; please re-upload")
                                            } else {
                                                viewModel.inspectXlsxBytes(
                                                    bytes = bytes,
                                                    preferredSheetPath = preset.sheetPath,
                                                    preferredHeaderRow = preset.headerRowNumber
                                                ).onSuccess { inspection ->
                                                    editorDraft = PresetEditorDraft(
                                                        existingPreset = preset,
                                                        fileName = preset.fileName,
                                                        templateBytes = null,
                                                        inspection = inspection
                                                    )
                                                }.onFailure { err ->
                                                    viewModel.emitMessage("Cannot inspect preset: ${err.message}")
                                                }
                                            }
                                        },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(AppIcons.Edit, contentDescription = "Edit preset mapping", tint = AccentBlue, modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(
                                        onClick = { deleteConfirmPreset = preset },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(AppIcons.Trash, contentDescription = "Delete preset", tint = AccentRose, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Export actions for selected preset
    if (selectedPreset != null) {
        val allReports by viewModel.allReports.collectAsState()
        val allCycles by viewModel.allCycles.collectAsState()
        val settings by viewModel.appSettings.collectAsState()
        val paramMap = remember(selectedPreset.paramMappingsJson) {
            viewModel.parsePresetParamMappings(selectedPreset.paramMappingsJson)
        }
        val achPreview = remember(startDate, endDate, csps, allReports, allCycles, settings.reportingMode) {
            viewModel.computeAchievementsByCsp(startDate, endDate)
        }
        val sheetInspection = remember(selectedPreset) {
            val bytes = viewModel.readPresetBytes(context, selectedPreset)
            if (bytes == null) null
            else viewModel.inspectXlsxBytes(
                bytes,
                preferredSheetPath = selectedPreset.sheetPath,
                preferredHeaderRow = selectedPreset.headerRowNumber
            ).getOrNull()?.selectedSheetPreview
        }
        val knownIds = remember(csps) { csps.map { it.csp.cspId }.toSet() }
        val sheetPreviewMatch = remember(sheetInspection, selectedPreset, knownIds) {
            sheetInspection?.let {
                XlsxPresetEngine.countCspMatches(it, selectedPreset.cspIdColumn, knownIds)
            }
        }
        val matchedCspOrder = remember(sheetInspection, selectedPreset, knownIds) {
            sheetInspection?.let {
                XlsxPresetEngine.matchedCspIdsInSheetOrder(it, selectedPreset.cspIdColumn, knownIds)
            }.orEmpty()
        }
        val previewTable = remember(matchedCspOrder, paramMap, availableParams, achPreview, startDate, endDate) {
            val orderedCols = paramMap.entries
                .sortedBy { XlsxPresetEngine.colIndex(it.key) }
            val headers = listOf("CSP ID") + orderedCols.map { (_, code) ->
                availableParams.firstOrNull { it.code == code }?.shortName ?: code
            }
            val bodyRows = matchedCspOrder.map { cspId ->
                val map = achPreview[cspId].orEmpty()
                listOf(cspId) + orderedCols.map { (_, code) -> (map[code] ?: 0).toString() }
            }
            val rows = if (bodyRows.size > 1) {
                val totals = orderedCols.indices.map { idx ->
                    bodyRows.sumOf { r -> r.getOrNull(idx + 1)?.toIntOrNull() ?: 0 }.toString()
                }
                bodyRows + listOf(listOf("TOTAL") + totals)
            } else {
                bodyRows
            }
            val fromDisp = ReportCalculator.formatDatedDdMmYyyy(startDate)
            val dateSub = if (startDate == endDate) fromDisp else "$fromDisp to ${ReportCalculator.formatDatedDdMmYyyy(endDate)}"
            com.cspmonitor.app.export.ExportTableData(
                title = selectedPreset.name,
                subtitle = dateSub,
                summaryStats = emptyList(),
                headers = headers,
                rows = rows
            )
        }

        BankingCard {
            Text("Matched CSPs & Fill Preview", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            if (sheetPreviewMatch != null) {
                Text(
                    "Found ${sheetPreviewMatch.first} matching CSP ID(s) to fill · ${sheetPreviewMatch.second} other CSP row(s)",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateBody
                )
            }
            Text(
                "${previewTable.subtitle} · Mapped params: ${paramMap.size}",
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted
            )
            Spacer(Modifier.height(8.dp))
            if (previewTable.rows.isEmpty()) {
                Text(
                    "No matching CSP IDs found in column ${selectedPreset.cspIdColumn}. Tap Edit on the preset to check the CSP ID column.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AccentAmber
                )
            } else {
                ExportPreviewTable(previewTable)
            }
        }

        ExportActionRow(
            downloadLabel = "Download Filled Excel",
            icon = AppIcons.FileCsv,
            containerColor = AccentEmerald,
            enabled = true,
            onDownload = { triggerPresetDownload(selectedPreset) },
            onShare = { viewModel.shareExcelPreset(context, selectedPreset, startDate, endDate) },
            onPickFolder = {
                try {
                    val base = selectedPreset.name.ifBlank { "CSP_Preset" }
                    safExportLauncher.launch("${base}_${startDate}.xlsx")
                } catch (_: ActivityNotFoundException) {
                    triggerPresetDownload(selectedPreset)
                } catch (t: Throwable) {
                    viewModel.emitMessage("Picker error: ${t.message}")
                }
            }
        )
    }

    editorDraft?.let { draft ->
        ExcelPresetEditorDialog(
            draft = draft,
            availableParams = availableParams,
            knownAppCspIds = remember(csps) { csps.map { it.csp.cspId }.toSet() },
            onInspectChange = { sheetPath, headerRow ->
                val bytes = draft.templateBytes ?: draft.existingPreset?.let { viewModel.readPresetBytes(context, it) }
                if (bytes != null) {
                    viewModel.inspectXlsxBytes(bytes, sheetPath, headerRow).getOrNull()
                } else null
            },
            onSave = { name, sheetName, sheetPath, headerRow, cspIdCol, paramMap, dateCellRef, policy ->
                viewModel.saveExcelPreset(
                    context = context,
                    existingPreset = draft.existingPreset,
                    name = name,
                    fileName = draft.fileName,
                    templateBytes = draft.templateBytes,
                    sheetName = sheetName,
                    sheetPath = sheetPath,
                    headerRowNumber = headerRow,
                    cspIdColumn = cspIdCol,
                    paramMappings = paramMap,
                    dateCellRef = dateCellRef,
                    unmatchedPolicy = policy
                ) { res ->
                    res.onSuccess { savedId ->
                        selectedPresetId = savedId
                        editorDraft = null
                    }
                }
            },
            onDismiss = { editorDraft = null }
        )
    }

    deleteConfirmPreset?.let { preset ->
        AlertDialog(
            onDismissRequest = { deleteConfirmPreset = null },
            title = { Text("Delete Excel preset?") },
            text = { Text("Remove '${preset.name}' and its saved template file?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteExcelPreset(context, preset)
                        deleteConfirmPreset = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRose)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmPreset = null }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExcelPresetEditorDialog(
    draft: PresetEditorDraft,
    availableParams: List<com.cspmonitor.app.data.db.ReportParameterEntity>,
    knownAppCspIds: Set<String>,
    onInspectChange: (sheetPath: String, headerRow: Int?) -> XlsxTemplateInspection?,
    onSave: (
        name: String,
        sheetName: String,
        sheetPath: String,
        headerRowNumber: Int,
        cspIdColumn: String,
        paramMappings: Map<String, String>,
        dateCellRef: String,
        policy: UnmatchedCspPolicy
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val existing = draft.existingPreset
    var inspection by remember { mutableStateOf(draft.inspection) }
    var presetName by remember {
        mutableStateOf(existing?.name ?: draft.fileName.removeSuffix(".xlsx"))
    }
    var cspIdCol by remember {
        mutableStateOf(existing?.cspIdColumn ?: draft.inspection.selectedSheetPreview.suggestedCspIdCol)
    }
    var dateCellRef by remember { mutableStateOf(existing?.dateCellRef.orEmpty()) }
    var unmatchedPolicy by remember {
        mutableStateOf(UnmatchedCspPolicy.fromName(existing?.unmatchedPolicy))
    }
    val paramMappings = remember {
        mutableStateMapOf<String, String>().apply {
            if (existing != null) {
                val decoded = runCatching {
                    Json.decodeFromString<Map<String, String>>(existing.paramMappingsJson)
                }.getOrElse { emptyMap() }
                putAll(decoded)
            } else {
                putAll(draft.inspection.selectedSheetPreview.suggestedParamMap)
            }
        }
    }

    val preview = inspection.selectedSheetPreview
    val matchCounts = remember(preview, cspIdCol, knownAppCspIds) {
        XlsxPresetEngine.countCspMatches(preview, cspIdCol, knownAppCspIds)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.9f),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 10.dp, top = 12.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (existing == null) "Create Excel Preset" else "Edit Excel Preset",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(draft.fileName, style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(AppIcons.Close, contentDescription = "Close", tint = AccentRose)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = presetName,
                        onValueChange = { presetName = it },
                        label = { Text("Preset Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (inspection.sheets.size > 1) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Worksheet", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                inspection.sheets.forEach { sh ->
                                    FilterChip(
                                        selected = sh.path == preview.sheet.path,
                                        onClick = {
                                            onInspectChange(sh.path, null)?.let { updated ->
                                                inspection = updated
                                                cspIdCol = updated.selectedSheetPreview.suggestedCspIdCol
                                                paramMappings.clear()
                                                paramMappings.putAll(updated.selectedSheetPreview.suggestedParamMap)
                                            }
                                        },
                                        label = { Text(sh.name) }
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Header Row: Row ${preview.headerRowNumber}", style = MaterialTheme.typography.labelLarge)
                            Text("Column names are read from this row", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    if (preview.headerRowNumber > 1) {
                                        onInspectChange(preview.sheet.path, preview.headerRowNumber - 1)?.let { updated ->
                                            inspection = updated
                                            cspIdCol = updated.selectedSheetPreview.suggestedCspIdCol
                                            paramMappings.clear()
                                            paramMappings.putAll(updated.selectedSheetPreview.suggestedParamMap)
                                        }
                                    }
                                },
                                enabled = preview.headerRowNumber > 1
                            ) { Text("-") }
                            OutlinedButton(
                                onClick = {
                                    onInspectChange(preview.sheet.path, preview.headerRowNumber + 1)?.let { updated ->
                                        inspection = updated
                                        cspIdCol = updated.selectedSheetPreview.suggestedCspIdCol
                                        paramMappings.clear()
                                        paramMappings.putAll(updated.selectedSheetPreview.suggestedParamMap)
                                    }
                                }
                            ) { Text("+") }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("CSP ID Column", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            preview.columns.forEach { col ->
                                FilterChip(
                                    selected = cspIdCol == col.colLetter,
                                    onClick = {
                                        cspIdCol = col.colLetter
                                        paramMappings.remove(col.colLetter)
                                    },
                                    label = { Text("${col.colLetter}: ${col.headerText}") }
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MintSurface,
                            border = BorderStroke(1.dp, MintBorder)
                        ) {
                            Text(
                                "Detected ${matchCounts.first + matchCounts.second} CSP ID row(s): " +
                                    "${matchCounts.first} matched in app · ${matchCounts.second} other CSP ID(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldDeep,
                                modifier = Modifier.fillMaxWidth().padding(10.dp)
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Other / Unmatched CSP IDs in Excel", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            UnmatchedCspPolicy.entries.forEach { policy ->
                                FilterChip(
                                    selected = unmatchedPolicy == policy,
                                    onClick = { unmatchedPolicy = policy },
                                    label = { Text(policy.label) }
                                )
                            }
                        }
                        Text(unmatchedPolicy.description, style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                    }

                    OutlinedTextField(
                        value = dateCellRef,
                        onValueChange = { dateCellRef = it.uppercase() },
                        label = { Text("Optional Date Cell (e.g. B1, leave blank to skip)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Map Excel Columns to Parameters (${paramMappings.size} mapped)",
                            style = MaterialTheme.typography.labelLarge
                        )
                        preview.columns.filter { it.colLetter != cspIdCol }.forEach { col ->
                            var menuExpanded by remember { mutableStateOf(false) }
                            val mappedCode = paramMappings[col.colLetter]
                            val mappedParam = availableParams.firstOrNull { it.code == mappedCode }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (mappedParam != null) AccentTeal else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "${col.colLetter} · ${col.headerText}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        if (col.sampleValue.isNotBlank()) {
                                            Text(
                                                "Sample: ${col.sampleValue}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SlateMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Box {
                                        OutlinedButton(onClick = { menuExpanded = true }) {
                                            Text(mappedParam?.shortName ?: "Ignore")
                                        }
                                        DropdownMenu(
                                            expanded = menuExpanded,
                                            onDismissRequest = { menuExpanded = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Ignore (keep untouched)") },
                                                onClick = {
                                                    paramMappings.remove(col.colLetter)
                                                    menuExpanded = false
                                                }
                                            )
                                            availableParams.forEach { p ->
                                                DropdownMenuItem(
                                                    text = { Text("${p.shortName} (${p.displayName})") },
                                                    onClick = {
                                                        paramMappings[col.colLetter] = p.code
                                                        menuExpanded = false
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            onSave(
                                presetName,
                                preview.sheet.name,
                                preview.sheet.path,
                                preview.headerRowNumber,
                                cspIdCol,
                                paramMappings.toMap(),
                                dateCellRef,
                                unmatchedPolicy
                            )
                        },
                        enabled = cspIdCol.isNotBlank() && paramMappings.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald, contentColor = Color.White),
                        modifier = Modifier.weight(1.4f)
                    ) {
                        Text("Save Preset")
                    }
                }
            }
        }
    }
}

@Composable
fun DetailedReportScreen(
    viewModel: CspMonitorViewModel,
    initialCspId: String? = null,
    editingReportId: Long? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as CspMonitorApp }
    val access = rememberServiceAccess(app)
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val csps by viewModel.csps.collectAsState()
    val params by viewModel.enabledParameters.collectAsState()
    val cycles by viewModel.enabledCycles.collectAsState()
    val settings by viewModel.appSettings.collectAsState()

    val activeCsps = remember(csps) { csps.filter { it.csp.isActive } }
    var selectedCspId by remember { mutableStateOf(initialCspId ?: activeCsps.firstOrNull()?.csp?.cspId.orEmpty()) }
    var reportDate by remember { mutableStateOf(ReportCalculator.todayIso()) }
    var selectedCycleId by remember(settings.hourlyReportingActive) {
        mutableStateOf(
            if (settings.hourlyReportingActive) cycles.lastOrNull()?.id ?: "cycle_final" else "cycle_final"
        )
    }
    var attributedName by remember { mutableStateOf("") }
    var attributedRole by remember { mutableStateOf("MAIN_KO") }
    var enteredBy by remember { mutableStateOf(settings.operatorDisplayName) }
    var remarks by remember { mutableStateOf("") }
    var isPartial by remember { mutableStateOf(false) }
    var isZero by remember { mutableStateOf(false) }
    var statusError by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val effectiveCycleId = if (settings.hourlyReportingActive) selectedCycleId else "cycle_final"

    val inputs = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(editingReportId) {
        if (editingReportId != null) {
            val rw = viewModel.repository.db.dailyReportDao().getByIdWithValues(editingReportId)
            if (rw != null) {
                selectedCspId = rw.report.cspId
                reportDate = rw.report.reportDate
                selectedCycleId = rw.report.cycleId
                attributedName = rw.report.attributedOperatorName
                attributedRole = rw.report.attributedRole
                enteredBy = rw.report.enteredBy
                remarks = rw.report.remarks
                isPartial = rw.report.isPartial
                isZero = rw.report.isZeroReport
                inputs.clear()
                rw.values.forEach { inputs[it.parameterCode] = it.value.toString() }
            }
        }
    }

    val selectedCsp = remember(activeCsps, selectedCspId) {
        activeCsps.firstOrNull { it.csp.cspId == selectedCspId }
    }

    LaunchedEffect(selectedCsp) {
        if (selectedCsp != null && attributedName.isBlank()) {
            attributedName = selectedCsp.csp.cspName
            attributedRole = "MAIN_KO"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PageHeader(
            title = if (editingReportId != null) "Update report" else "Detailed entry",
            subtitle = "Full form with operator attribution",
            onBack = {
                focusManager.clearFocus()
                keyboardController?.hide()
                onBack()
            }
        ) {
            if (editingReportId != null && access.can(ServiceKey.EDIT_REPORTS)) {
                IconButton(onClick = { confirmDelete = true }) {
                    Icon(AppIcons.Trash, contentDescription = "Delete report", tint = StatusDanger, modifier = Modifier.size(20.dp))
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // CSP & Attribution
            BankingCard {
                Text("CSP & Operator Attribution", style = MaterialTheme.typography.titleSmall, color = EmeraldPrimary)
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    activeCsps.forEach { cw ->
                        FilterChip(
                            selected = cw.csp.cspId == selectedCspId,
                            onClick = {
                                if (editingReportId == null) {
                                    selectedCspId = cw.csp.cspId
                                    attributedName = cw.csp.cspName
                                    attributedRole = "MAIN_KO"
                                }
                            },
                            label = { Text("${cw.csp.cspId} • ${cw.csp.cspName}") }
                        )
                    }
                }
                if (selectedCsp != null) {
                    Spacer(Modifier.height(8.dp))
                    Text("Branch: ${selectedCsp.csp.branchName} (${selectedCsp.csp.branchCode})", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                    Spacer(Modifier.height(6.dp))
                    Text("Attributed Operator:", style = MaterialTheme.typography.labelMedium)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        selectedCsp.operators.filter { it.isActive }.forEach { op ->
                            FilterChip(
                                selected = attributedName == op.operatorName,
                                onClick = {
                                    attributedName = op.operatorName
                                    attributedRole = op.role
                                },
                                label = { Text("${op.operatorName} (${op.role})") }
                            )
                        }
                    }
                }
            }

            // Date & Cycle (shown only if Hourly Reporting is Active)
            BankingCard {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showDatePicker(context, reportDate) { reportDate = it } }, modifier = Modifier.weight(1f)) {
                        Icon(AppIcons.Calendar, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(formatDisplayDate(reportDate, settings.dateFormat))
                    }
                }
                if (settings.hourlyReportingActive) {
                    Spacer(Modifier.height(8.dp))
                    Text("Reporting Cycle:", style = MaterialTheme.typography.labelLarge)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        cycles.forEach { c ->
                            FilterChip(
                                selected = selectedCycleId == c.id,
                                onClick = { selectedCycleId = c.id },
                                label = { Text(c.label) }
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.height(4.dp))
                    Text("Final Daily Report (${ReportCalculator.formatTime12Hr(settings.finalDeadlineTime)})", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                }
            }

            // Parameter Values
            BankingCard {
                Text("Parameter Values", style = MaterialTheme.typography.titleSmall, color = EmeraldPrimary)
                Spacer(Modifier.height(8.dp))
                val detailFocusRequesters = remember(params.size) { List(params.size + 1) { FocusRequester() } }
                params.forEachIndexed { idx, p ->
                    val nextRequester = detailFocusRequesters[idx + 1]
                    SelectAllOutlinedTextField(
                        value = inputs[p.code] ?: "",
                        onValueChange = { if (it.all(Char::isDigit) && it.length <= 6) inputs[p.code] = it },
                        label = { Text(p.displayName) },
                        placeholder = { Text("0") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next
                        ),
                        keyboardActions = KeyboardActions(onNext = { nextRequester.requestFocus() }),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .focusRequester(detailFocusRequesters[idx])
                            .focusProperties { next = nextRequester }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Checkbox(checked = isPartial, onCheckedChange = { isPartial = it })
                        Text("Partial Report", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Checkbox(checked = isZero, onCheckedChange = {
                            isZero = it
                            if (it) params.forEach { p -> inputs[p.code] = "0" }
                        })
                        Text("Zero Report", style = MaterialTheme.typography.bodySmall)
                    }
                }

                OutlinedTextField(
                    value = enteredBy,
                    onValueChange = { enteredBy = it },
                    label = { Text("Entered By") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focusManager.clearFocus() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(detailFocusRequesters[params.size])
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("Remarks") },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (statusError != null) {
                Text(statusError!!, color = StatusDanger, style = MaterialTheme.typography.bodySmall)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        val map = params.associate { it.code to (inputs[it.code]?.toIntOrNull() ?: 0) }
                        viewModel.saveOrSubmitReport(
                            existingReportId = editingReportId,
                            cspId = selectedCspId,
                            reportDate = reportDate,
                            cycleId = effectiveCycleId,
                            parameterValues = map,
                            isDraft = true,
                            isPartial = isPartial,
                            isZeroReport = isZero,
                            attributedOperatorName = attributedName,
                            attributedRole = attributedRole,
                            remarks = remarks,
                            allowOverwriteDuplicate = true
                        ) { res ->
                            if (res is SaveReportResult.Success) {
                                viewModel.emitMessage("Draft saved")
                                onBack()
                            } else if (res is SaveReportResult.Error) {
                                statusError = res.message
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Save Draft") }

                Button(
                    onClick = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        val map = params.associate { it.code to (inputs[it.code]?.toIntOrNull() ?: 0) }
                        viewModel.saveOrSubmitReport(
                            existingReportId = editingReportId,
                            cspId = selectedCspId,
                            reportDate = reportDate,
                            cycleId = effectiveCycleId,
                            parameterValues = map,
                            isDraft = false,
                            isPartial = isPartial,
                            isZeroReport = isZero,
                            attributedOperatorName = attributedName,
                            attributedRole = attributedRole,
                            remarks = remarks,
                            allowOverwriteDuplicate = true,
                            correctionReason = "Auto-updated"
                        ) { res ->
                            when (res) {
                                is SaveReportResult.Success -> {
                                    viewModel.emitMessage("Report saved and updated")
                                    onBack()
                                }
                                is SaveReportResult.DuplicateExists -> Unit
                                is SaveReportResult.Error -> statusError = res.message
                            }
                        }
                    },
                    modifier = Modifier.weight(1.4f)
                ) {
                    Text(if (editingReportId != null) "Update Report" else "Submit Report")
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmDelete && editingReportId != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            properties = DialogProperties(decorFitsSystemWindows = true),
            title = { Text("Delete Report?") },
            text = { Text("Permanently delete this report for $selectedCspId?") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        viewModel.deleteReport(editingReportId) { onBack() }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusDanger)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun ReportHistoryScreen(
    viewModel: CspMonitorViewModel,
    onEditReport: (cspId: String, reportId: Long) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as CspMonitorApp }
    val access = rememberServiceAccess(app)
    val allReports by viewModel.allReports.collectAsState()
    val editHistory by viewModel.editHistory.collectAsState()
    val cycles by viewModel.allCycles.collectAsState()
    val csps by viewModel.csps.collectAsState()
    val cspNames = remember(csps) { csps.associate { it.csp.cspId to it.csp.cspName } }

    var tabIndex by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("ALL") }
    var cycleFilter by remember { mutableStateOf("ALL") }

    val filtered = remember(allReports, search, statusFilter, cycleFilter) {
        val q = search.trim().lowercase()
        allReports.filter { rw ->
            val matchQ = q.isBlank() ||
                rw.report.cspId.lowercase().contains(q) ||
                (cspNames[rw.report.cspId]?.lowercase()?.contains(q) == true) ||
                rw.report.reportDate.contains(q)
            val matchStatus = statusFilter == "ALL" || rw.report.status == statusFilter
            val matchCycle = cycleFilter == "ALL" || rw.report.cycleId == cycleFilter
            matchQ && matchStatus && matchCycle
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "Report history",
            subtitle = "${filtered.size} reports · ${editHistory.size} revisions",
            onBack = onBack
        )
        TabRow(selectedTabIndex = tabIndex) {
            Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Reports") })
            Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Revisions") })
        }

        if (tabIndex == 0) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SmoothSearchBar(
                    query = search,
                    onQueryChange = { search = it },
                    placeholder = "Filter by CSP ID, Name, or YYYY-MM-DD"
                )
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ALL", "SUBMITTED", "PARTIAL", "LATE", "DRAFT", "ZERO_REPORT").forEach { st ->
                        FilterChip(selected = statusFilter == st, onClick = { statusFilter = st }, label = { Text(st) })
                    }
                }
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = cycleFilter == "ALL", onClick = { cycleFilter = "ALL" }, label = { Text("All Cycles") })
                    cycles.forEach { c ->
                        FilterChip(selected = cycleFilter == c.id, onClick = { cycleFilter = c.id }, label = { Text(c.label) })
                    }
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (filtered.isEmpty()) {
                    item {
                        BankingCard {
                            IllustratedEmptyState(
                                imageRes = R.drawable.empty_no_history,
                                title = "No reports found",
                                subtitle = "Adjust the search or filters, or file a report to see it here."
                            )
                        }
                    }
                }
                items(filtered, key = { it.report.id }) { rw ->
                    val subTime = rw.report.submittedAt?.let { ReportCalculator.formatTimestamp12Hr(it, "dd MMM, hh:mm a") } ?: "Draft"
                    BankingCard {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${rw.report.cspId} • ${cspNames[rw.report.cspId] ?: ""}", style = MaterialTheme.typography.titleSmall)
                                Text("${rw.report.reportDate} • ${rw.report.cycleLabel} • $subTime", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                                Text("Operator: ${rw.report.attributedOperatorName} (${rw.report.attributedRole})", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                            }
                            StatusBadge(rw.report.status, EmeraldPrimary, MintSurface)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            rw.values.joinToString(" • ") { "${it.parameterCode}: ${it.value}" },
                            style = MaterialTheme.typography.bodySmall.merge(TabularNumberStyle)
                        )
                        if (rw.report.remarks.isNotBlank()) {
                            Text("Remarks: ${rw.report.remarks}", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onEditReport(rw.report.cspId, rw.report.id) }) {
                                Icon(AppIcons.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Edit / Update")
                            }
                            if (access.can(ServiceKey.EDIT_REPORTS)) {
                                OutlinedButton(
                                    onClick = { viewModel.deleteReport(rw.report.id) },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusDanger)
                                ) {
                                    Icon(AppIcons.Trash, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Delete")
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (editHistory.isEmpty()) {
                    item {
                        BankingCard {
                            IllustratedEmptyState(
                                imageRes = R.drawable.empty_no_audit,
                                title = "No revisions recorded",
                                subtitle = "Report corrections and edits will appear here as an audit trail."
                            )
                        }
                    }
                }
                items(editHistory, key = { it.id }) { h ->
                    BankingCard {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${h.cspId} • ${h.parameterCode}", style = MaterialTheme.typography.titleSmall)
                            Text("${h.originalValue} -> ${h.updatedValue}", style = MaterialTheme.typography.labelLarge, color = StatusInfo)
                        }
                        Text("${h.reportDate} (${h.cycleLabel}) • By ${h.editedBy} • ${ReportCalculator.formatTimestamp12Hr(h.editedAt)}", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                        Text("Note: ${h.correctionReason}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
fun HourlyMonitoringScreen(
    viewModel: CspMonitorViewModel,
    onQuickEntry: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val csps by viewModel.csps.collectAsState()
    val cycles by viewModel.allCycles.collectAsState()
    val allReports by viewModel.allReports.collectAsState()
    val settings by viewModel.appSettings.collectAsState()

    var selectedDate by remember { mutableStateOf(ReportCalculator.todayIso()) }
    var selectedCycleId by remember { mutableStateOf(cycles.firstOrNull { it.isEnabled }?.id ?: "cycle_12pm") }
    var showConfigDialog by remember { mutableStateOf(false) }

    val enabledCycles = remember(cycles) { cycles.filter { it.isEnabled }.sortedBy { it.sortOrder } }
    LaunchedEffect(enabledCycles) {
        if (enabledCycles.none { it.id == selectedCycleId } && enabledCycles.isNotEmpty()) {
            selectedCycleId = enabledCycles.first().id
        }
    }

    val selectedCycle = enabledCycles.firstOrNull { it.id == selectedCycleId }
    val cycleReportsByCsp = remember(allReports, selectedDate, selectedCycleId) {
        allReports.filter { it.report.reportDate == selectedDate && it.report.cycleId == selectedCycleId }
            .associateBy { it.report.cspId }
    }

    val activeCsps = remember(csps) { csps.filter { it.csp.isActive } }
    val inactiveCsps = remember(csps) { csps.filter { !it.csp.isActive } }
    val submittedCount = activeCsps.count {
        val r = cycleReportsByCsp[it.csp.cspId]?.report
        r != null && r.status != "DRAFT"
    }
    val lateCount = activeCsps.count { cycleReportsByCsp[it.csp.cspId]?.report?.isLate == true }
    val partialCount = activeCsps.count { cycleReportsByCsp[it.csp.cspId]?.report?.isPartial == true }
    val pendingCount = (activeCsps.size - submittedCount).coerceAtLeast(0)
    val onTimePct = if (activeCsps.isNotEmpty()) {
        (((submittedCount - lateCount).coerceAtLeast(0) * 100) / activeCsps.size)
    } else 0

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "Hourly monitoring",
            subtitle = "Final deadline ${ReportCalculator.formatTime12Hr(settings.finalDeadlineTime)}",
            onBack = onBack
        ) {
            IconButton(onClick = { showDatePicker(context, selectedDate) { selectedDate = it } }) {
                Icon(AppIcons.Calendar, contentDescription = "Date", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = { showConfigDialog = true }) {
                Icon(AppIcons.Settings, contentDescription = "Configure cycles", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Hourly reporting active", style = MaterialTheme.typography.bodyMedium)
            CspSwitch(
                checked = settings.hourlyReportingActive,
                onCheckedChange = { active ->
                    viewModel.setHourlyReportingActive(context, active)
                }
            )
        }
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            enabledCycles.forEach { c ->
                FilterChip(
                    selected = selectedCycleId == c.id,
                    onClick = { selectedCycleId = c.id },
                    label = { Text("${cycleDisplayLabel(c.label, c.scheduledTime)}${if (c.isFinal) " ★" else ""}") }
                )
            }
        }

        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                BankingCard(containerColor = MintSurface, borderColor = MintBorder) {
                    Text("${selectedCycle?.let { cycleDisplayLabel(it.label, it.scheduledTime) } ?: ""} • $selectedDate", style = MaterialTheme.typography.titleMedium, color = EmeraldDeep)
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Submitted: $submittedCount", style = MaterialTheme.typography.labelLarge, color = StatusSuccess)
                        Text("Pending: $pendingCount", style = MaterialTheme.typography.labelLarge, color = StatusWarning)
                        Text("Partial: $partialCount", style = MaterialTheme.typography.labelLarge, color = StatusInfo)
                        Text("Late: $lateCount", style = MaterialTheme.typography.labelLarge, color = StatusDanger)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("On-Time Compliance: $onTimePct% • N/A (Inactive): ${inactiveCsps.size}", style = MaterialTheme.typography.bodySmall, color = SlateBody)
                }
            }

            items(csps, key = { it.csp.cspId }) { cw ->
                val rw = cycleReportsByCsp[cw.csp.cspId]
                val statusLabel = when {
                    !cw.csp.isActive -> "N/A (Inactive)"
                    rw == null -> "Pending"
                    rw.report.isLate -> "Late"
                    rw.report.isPartial -> "Partial"
                    rw.report.status == "DRAFT" -> "Draft"
                    else -> "On-Time"
                }
                BankingCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${cw.csp.cspId} • ${cw.csp.cspName}", style = MaterialTheme.typography.titleSmall)
                            Text("${cw.csp.branchName} • Total: ${rw?.values?.sumOf { it.value } ?: 0}", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusBadge(
                                statusLabel,
                                when (statusLabel) {
                                    "On-Time" -> StatusSuccess
                                    "Late" -> StatusDanger
                                    "Pending", "Partial", "Draft" -> StatusWarning
                                    else -> StatusNeutral
                                },
                                when (statusLabel) {
                                    "On-Time" -> StatusSuccessBg
                                    "Late" -> StatusDangerBg
                                    "Pending", "Partial", "Draft" -> StatusWarningBg
                                    else -> StatusNeutralBg
                                }
                            )
                            if (cw.csp.isActive && (rw == null || rw.report.status == "DRAFT")) {
                                IconButton(onClick = { onQuickEntry(cw.csp.cspId) }, modifier = Modifier.size(30.dp)) {
                                    Icon(AppIcons.QuickEntry, contentDescription = "Enter", tint = EmeraldPrimary, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showConfigDialog) {
        var newLabel by remember { mutableStateOf("") }
        var newTime by remember { mutableStateOf("15:00") }
        AlertDialog(
            onDismissRequest = { showConfigDialog = false },
            title = { Text("Configure Reporting Cycles") },
            text = {
                Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    cycles.sortedBy { it.sortOrder }.forEach { c ->
                        Surface(shape = RoundedCornerShape(8.dp), color = SurfaceNeutral, border = BorderStroke(1.dp, SlateBorder)) {
                            Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(cycleDisplayLabel(c.label, c.scheduledTime), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        CspSwitch(checked = c.isEnabled, onCheckedChange = {
                                            viewModel.upsertCycle(c.copy(isEnabled = it), context)
                                        })
                                        if (cycles.size > 1) {
                                            IconButton(
                                                onClick = { viewModel.deleteCycle(context, c.id) },
                                                modifier = Modifier.size(30.dp)
                                            ) {
                                                Icon(AppIcons.Trash, contentDescription = "Delete Cycle", tint = StatusDanger, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = c.isMandatory, onCheckedChange = { viewModel.upsertCycle(c.copy(isMandatory = it)) })
                                        Text("Mandatory", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(selected = c.isFinal, onClick = {
                                            viewModel.upsertCycle(c.copy(isFinal = true))
                                            viewModel.updateSettings { it.copy(finalDeadlineTime = c.scheduledTime) }
                                        })
                                        Text("Final", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        showTimePicker12Hr(context, c.scheduledTime) { picked ->
                                            val label = if (c.isCustom) {
                                                ReportCalculator.formatTime12Hr(picked)
                                            } else {
                                                c.label
                                            }
                                            viewModel.upsertCycle(c.copy(scheduledTime = picked, label = label), context)
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 2.dp)
                                ) {
                                    Icon(AppIcons.Clock, contentDescription = null, modifier = Modifier.size(14.dp), tint = AccentBlue)
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        "Edit time · ${ReportCalculator.formatTime12Hr(c.scheduledTime)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AccentBlue
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    Text("Add Custom Slot (12-Hr Clock)", style = MaterialTheme.typography.labelLarge)
                    OutlinedTextField(value = newLabel, onValueChange = { newLabel = it }, label = { Text("Label (e.g. 03:00 PM)") }, singleLine = true)
                    OutlinedButton(onClick = { showTimePicker12Hr(context, newTime) { newTime = it } }) {
                        Text("Pick Time: ${ReportCalculator.formatTime12Hr(newTime)}")
                    }
                    Button(
                        onClick = {
                            if (newLabel.isNotBlank()) {
                                viewModel.upsertCycle(
                                    ReportCycleEntity(
                                        id = "cycle_custom_${System.currentTimeMillis()}",
                                        label = newLabel.trim(),
                                        scheduledTime = newTime.trim(),
                                        sortOrder = (cycles.maxOfOrNull { it.sortOrder } ?: 5) + 1,
                                        isCustom = true
                                    ),
                                    context
                                )
                                newLabel = ""
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Add Cycle Slot") }
                }
            },
            confirmButton = { TextButton(onClick = { showConfigDialog = false }) { Text("Done") } }
        )
    }
}

/**
 * Cycle names used to repeat the scheduled time ("12:00 PM • 12:00 PM"). Strip a
 * leading/trailing clock token and fall back to the formatted time only, so a
 * slot is labelled once everywhere.
 */
private fun cycleDisplayLabel(label: String, scheduledTime: String): String {
    val formatted = ReportCalculator.formatTime12Hr(scheduledTime)
    val clockPattern = Regex(
        """^\s*\d{1,2}(:\d{2})?\s*(am|pm)?\s*[-•:]?\s*|[\s\-•:]*\d{1,2}(:\d{2})?\s*(am|pm)\s*$""",
        RegexOption.IGNORE_CASE
    )
    val cleaned = label.replace(clockPattern, "").trim()
    return if (cleaned.length >= 3) cleaned else formatted
}
