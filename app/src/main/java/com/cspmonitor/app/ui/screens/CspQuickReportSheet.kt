package com.cspmonitor.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cspmonitor.app.data.repository.CspDaySummary
import com.cspmonitor.app.data.repository.ReportCalculator
import com.cspmonitor.app.data.repository.SaveReportResult
import com.cspmonitor.app.ui.components.*
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.CspMonitorViewModel

/**
 * Minimal "File report" sheet opened from a CSP directory card.
 * Shows only the report parameters plus Call / WhatsApp / Follow-up actions.
 */
@Composable
fun CspQuickReportSheet(
    summary: CspDaySummary,
    reportDate: String,
    viewModel: CspMonitorViewModel,
    onDismiss: () -> Unit,
    onOpenContact: (String) -> Unit,
    onOpenFollowUp: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val params by viewModel.enabledParameters.collectAsState()
    val cycles by viewModel.enabledCycles.collectAsState()
    val settings by viewModel.appSettings.collectAsState()
    val calledMap by viewModel.calledCspsToday.collectAsState()
    val callRecord = calledMap[summary.csp.cspId]

    var cycleId by remember {
        mutableStateOf(
            if (settings.hourlyReportingActive) {
                settings.lastQuickCycleId.ifBlank { cycles.lastOrNull()?.id ?: "cycle_final" }
            } else {
                "cycle_final"
            }
        )
    }
    val effectiveCycleId = if (settings.hourlyReportingActive) cycleId else "cycle_final"

    val numericInputs = remember { mutableStateMapOf<String, String>() }
    var remarks by remember { mutableStateOf("") }
    var isPartial by remember { mutableStateOf(false) }
    var isZeroReport by remember { mutableStateOf(false) }
    var loadedReportId by remember { mutableStateOf<Long?>(null) }
    var statusBanner by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    LaunchedEffect(summary.csp.cspId, reportDate, effectiveCycleId) {
        numericInputs.clear()
        remarks = ""
        isPartial = false
        isZeroReport = false
        loadedReportId = null
        statusBanner = null
        val existing = viewModel.repository.findExistingReport(summary.csp.cspId, reportDate, effectiveCycleId)
        if (existing != null && existing.report.status in setOf("DRAFT", "NOT_REPORTED")) {
            loadedReportId = existing.report.id
            existing.values.forEach { v -> numericInputs[v.parameterCode] = v.value.toString() }
            remarks = existing.report.remarks
            isPartial = existing.report.isPartial
            isZeroReport = existing.report.isZeroReport
        }
    }

    fun submit() {
        focusManager.clearFocus()
        val map = params.associate { p ->
            p.code to (numericInputs[p.code]?.trim()?.toIntOrNull() ?: 0)
        }
        viewModel.saveOrSubmitReport(
            existingReportId = loadedReportId,
            cspId = summary.csp.cspId,
            reportDate = reportDate,
            cycleId = effectiveCycleId,
            parameterValues = map,
            isDraft = false,
            isPartial = isPartial,
            isZeroReport = isZeroReport,
            attributedOperatorName = summary.csp.cspName,
            attributedRole = "MAIN_KO",
            remarks = remarks,
            allowOverwriteDuplicate = true,
            correctionReason = "Directory quick file"
        ) { res ->
            when (res) {
                is SaveReportResult.Success -> {
                    Toast.makeText(context, "Report saved for ${summary.csp.cspId}", Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
                is SaveReportResult.DuplicateExists -> statusBanner = "Report already exists" to true
                is SaveReportResult.Error -> statusBanner = res.message to true
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.92f),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 16.dp
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 38.dp, height = 4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(SlateBorder)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "File report",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "${summary.csp.cspName} · ${summary.csp.cspId}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${summary.csp.branchName} · ${summary.csp.mainKoContact}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (callRecord != null) {
                                Spacer(Modifier.height(4.dp))
                                StatusBadge(
                                    "Called · ${ReportCalculator.formatTimestamp12Hr(callRecord.calledAt, "hh:mm a")}",
                                    AccentBlue,
                                    AccentBlueSoft
                                )
                            }
                        }
                        Surface(shape = RoundedCornerShape(11.dp), color = AccentRoseSoft) {
                            IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    AppIcons.Close,
                                    contentDescription = "Close",
                                    tint = AccentRose,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .imePadding()
                            .verticalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SheetActionTile(
                                label = "Call",
                                icon = AppIcons.Phone,
                                tint = AccentBlue,
                                soft = AccentBlueSoft,
                                onClick = { onOpenContact("CALL") },
                                modifier = Modifier.weight(1f)
                            )
                            SheetActionTile(
                                label = "WhatsApp",
                                icon = AppIcons.WhatsApp,
                                tint = AccentEmerald,
                                soft = AccentEmeraldSoft,
                                onClick = { onOpenContact("WHATSAPP") },
                                modifier = Modifier.weight(1f)
                            )
                            SheetActionTile(
                                label = "Follow-up",
                                icon = AppIcons.FollowUps,
                                tint = AccentAmber,
                                soft = AccentAmberSoft,
                                onClick = { onOpenFollowUp() },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (settings.hourlyReportingActive) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                cycles.forEach { c ->
                                    FilterChip(
                                        selected = cycleId == c.id,
                                        onClick = { cycleId = c.id },
                                        label = { Text(c.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = AccentCyanSoft,
                                            selectedLabelColor = AccentCyan
                                        )
                                    )
                                }
                            }
                        }

                        if (statusBanner != null) {
                            val (msg, isErr) = statusBanner!!
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isErr) StatusDangerBg else StatusSuccessBg,
                                border = BorderStroke(1.dp, if (isErr) StatusDanger else StatusSuccess)
                            ) {
                                Text(
                                    msg,
                                    color = if (isErr) StatusDanger else EmeraldDeep,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp)
                                )
                            }
                        }

                        BankingCard(contentPadding = PaddingValues(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Report figures", style = MaterialTheme.typography.titleSmall)
                                val runningTotal = params.sumOf { numericInputs[it.code]?.toIntOrNull() ?: 0 }
                                Text(
                                    "Total $runningTotal",
                                    style = MaterialTheme.typography.labelLarge.merge(TabularNumberStyle),
                                    color = AccentTeal
                                )
                            }
                            Spacer(Modifier.height(10.dp))

                            val focusRequesters = remember(params.size) { List(params.size + 1) { FocusRequester() } }
                            params.chunked(2).forEachIndexed { rowIdx, pair ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pair.forEachIndexed { colIdx, p ->
                                        val idx = rowIdx * 2 + colIdx
                                        val nextRequester = focusRequesters[idx + 1]
                                        SelectAllOutlinedTextField(
                                            value = numericInputs[p.code] ?: "",
                                            onValueChange = { raw ->
                                                if (raw.all(Char::isDigit) && raw.length <= 6) {
                                                    numericInputs[p.code] = raw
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
                                            modifier = Modifier
                                                .weight(1f)
                                                .focusRequester(focusRequesters[idx])
                                                .focusProperties { next = nextRequester }
                                        )
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }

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
                                            if (it) params.forEach { p -> numericInputs[p.code] = "0" }
                                        }
                                    )
                                    Text("Zero / Nil", style = MaterialTheme.typography.bodySmall)
                                }
                            }

                            OutlinedTextField(
                                value = remarks,
                                onValueChange = { remarks = it },
                                label = { Text("Remarks (optional)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        focusManager.clearFocus()
                                        keyboardController?.hide()
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequesters[params.size])
                            )
                        }

                        Button(
                            onClick = { submit() },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentEmerald,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Icon(AppIcons.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Submit report", fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            "Files for ${formatDisplayDate(reportDate, settings.dateFormat)}" +
                                if (settings.hourlyReportingActive) " · hour cycle" else " · daily final",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetActionTile(
    label: String,
    icon: ImageVector,
    tint: Color,
    soft: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = soft,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.25f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = tint, fontWeight = FontWeight.SemiBold)
        }
    }
}
