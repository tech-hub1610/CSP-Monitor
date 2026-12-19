package com.cspmonitor.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.cspmonitor.app.CspMonitorApp
import com.cspmonitor.app.data.db.FollowUpEntity
import com.cspmonitor.app.data.repository.CspDaySummary
import com.cspmonitor.app.data.repository.ReportCalculator
import com.cspmonitor.app.data.repository.SaveReportResult
import com.cspmonitor.app.security.ServiceKey
import com.cspmonitor.app.ui.components.*
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.CspMonitorViewModel
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun QuickEntryScreen(
    viewModel: CspMonitorViewModel,
    initialCspId: String? = null,
    onOpenQueue: () -> Unit,
    onRedirectToDirectory: () -> Unit,
    onBack: (() -> Unit)? = null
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
    val snapshot by viewModel.dashboardSnapshot.collectAsState()
    val allReports by viewModel.allReports.collectAsState()
    val allFollowUps by viewModel.allFollowUps.collectAsState()
    val quickRemarks by viewModel.enabledQuickRemarks.collectAsState()
    val templates by viewModel.whatsAppTemplates.collectAsState()
    val calledToday by viewModel.calledCspsToday.collectAsState()

    val activeCsps = remember(csps) { csps.filter { it.csp.isActive } }

    var reportDate by remember {
        mutableStateOf(settings.lastQuickDate.ifBlank { snapshot.selectedDate.ifBlank { ReportCalculator.todayIso() } })
    }
    var selectedCycleId by remember(settings.hourlyReportingActive) {
        mutableStateOf(
            if (settings.hourlyReportingActive) {
                settings.lastQuickCycleId.ifBlank { cycles.lastOrNull()?.id ?: "cycle_final" }
            } else {
                "cycle_final"
            }
        )
    }
    val effectiveCycleId = if (settings.hourlyReportingActive) selectedCycleId else "cycle_final"

    val statusByCspId = remember(allReports, reportDate, effectiveCycleId, settings.hourlyReportingActive) {
        allReports.filter {
            it.report.reportDate == reportDate &&
                it.report.status != "DRAFT" &&
                (!settings.hourlyReportingActive || it.report.cycleId == effectiveCycleId)
        }.associate { it.report.cspId to it.report.status }
    }

    val followedUpCspIds = remember(allFollowUps, reportDate) {
        allFollowUps.asSequence().filter { it.followUpDate == reportDate }.map { it.cspId }.toSet()
    }

    val queueCsps = remember(activeCsps, statusByCspId, followedUpCspIds) {
        activeCsps.filter { it.csp.cspId !in statusByCspId && it.csp.cspId !in followedUpCspIds }
    }

    var selectedCspId by remember { mutableStateOf("") }
    var selectionInitialized by remember { mutableStateOf(false) }
    var processedIds by remember { mutableStateOf(emptySet<String>()) }

    val numericInputs = remember { mutableStateMapOf<String, String>() }
    var remarks by remember { mutableStateOf("") }
    var isPartial by remember { mutableStateOf(false) }
    var isZeroReport by remember { mutableStateOf(false) }
    var loadedReportId by remember { mutableStateOf<Long?>(null) }
    var previousStatusLabel by remember { mutableStateOf<String?>(null) }

    // Inline Follow-up together with report taking
    var addFollowUpWithReport by remember { mutableStateOf(false) }
    var followUpSelectedQuickRemark by remember { mutableStateOf<String?>(quickRemarks.firstOrNull()?.label ?: "Report Awaited") }
    var followUpManualRemark by remember { mutableStateOf("") }
    var followUpMethod by remember { mutableStateOf("PHONE") }
    var followUpStatus by remember { mutableStateOf("COMPLETED") }
    var followUpNextTime by remember { mutableStateOf("18:30") }

    var showClearConfirm by remember { mutableStateOf(false) }
    var confirmDeleteReportId by remember { mutableStateOf<Long?>(null) }
    var contactDialog by remember { mutableStateOf<Pair<CspDaySummary, String>?>(null) }
    var followUpModalParams by remember { mutableStateOf<List<String>?>(null) } // [cspId, cspName, contactPerson, role, phone, method]
    var completionSummaryModal by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var statusBanner by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    val receivedCount = remember(activeCsps, statusByCspId) {
        activeCsps.count { statusByCspId.containsKey(it.csp.cspId) }
    }
    val pendingCount = (activeCsps.size - receivedCount).coerceAtLeast(0)

    LaunchedEffect(initialCspId, activeCsps, queueCsps) {
        if (selectionInitialized) return@LaunchedEffect
        if (!initialCspId.isNullOrBlank()) {
            selectedCspId = initialCspId
            selectionInitialized = true
        } else {
            queueCsps.firstOrNull()?.let {
                selectedCspId = it.csp.cspId
                selectionInitialized = true
            }
        }
    }

    LaunchedEffect(reportDate, effectiveCycleId) {
        processedIds = emptySet()
    }

    LaunchedEffect(selectedCspId, reportDate, effectiveCycleId, allReports) {
        numericInputs.clear()
        if (selectedCspId.isBlank()) {
            loadedReportId = null
            remarks = ""
            isPartial = false
            isZeroReport = false
            previousStatusLabel = null
            return@LaunchedEffect
        }
        val existing = viewModel.repository.findExistingReport(selectedCspId, reportDate, effectiveCycleId)
        if (existing != null) {
            loadedReportId = existing.report.id
            existing.values.forEach { v -> numericInputs[v.parameterCode] = v.value.toString() }
            remarks = existing.report.remarks
            isPartial = existing.report.isPartial
            isZeroReport = existing.report.isZeroReport
            previousStatusLabel = when (existing.report.status) {
                "DRAFT" -> "Draft"
                "NOT_REPORTED" -> "Not Reported"
                else -> "Filed"
            }
        } else {
            loadedReportId = null
            remarks = ""
            isPartial = false
            isZeroReport = false
            previousStatusLabel = null
        }
    }

    val selectedCsp = remember(activeCsps, selectedCspId) {
        activeCsps.firstOrNull { it.csp.cspId == selectedCspId }
    }
    val selectedSummary = remember(snapshot.cspSummaries, selectedCspId) {
        snapshot.cspSummaries.firstOrNull { it.csp.cspId == selectedCspId }
    }

    fun dismissKeyboard() {
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    fun moveSelection(offset: Int) {
        val queueIds = queueCsps.asSequence()
            .map { it.csp.cspId }
            .filter { it !in processedIds }
            .toList()
        if (queueIds.isEmpty()) return
        val currentIndex = queueIds.indexOf(selectedCspId)
        selectedCspId = when {
            currentIndex < 0 -> if (offset >= 0) queueIds.first() else queueIds.last()
            else -> queueIds[(currentIndex + offset + queueIds.size) % queueIds.size]
        }
        dismissKeyboard()
    }

    fun advanceAfterSave(
        savedCspId: String,
        queueIdsBeforeSave: List<String>,
        bannerLabel: String = "Saved"
    ) {
        processedIds = processedIds + savedCspId
        val excluded = processedIds
        val savedIndex = queueIdsBeforeSave.indexOf(savedCspId)
        val orderedIds = if (savedIndex >= 0) {
            queueIdsBeforeSave.drop(savedIndex + 1) + queueIdsBeforeSave.take(savedIndex)
        } else {
            queueIdsBeforeSave
        }
        val nextId = orderedIds.firstOrNull { it !in excluded }
        if (nextId != null) {
            val nextName = activeCsps.firstOrNull { it.csp.cspId == nextId }?.csp?.cspName ?: nextId
            selectedCspId = nextId
            statusBanner = "$bannerLabel $savedCspId · Next: $nextName" to false
        } else {
            val receivedIds = viewModel.allReports.value.asSequence()
                .filter {
                    it.report.reportDate == reportDate &&
                        it.report.status != "DRAFT" &&
                        (!settings.hourlyReportingActive || it.report.cycleId == effectiveCycleId)
                }
                .map { it.report.cspId }
                .toSet() + savedCspId
            val received = activeCsps.count { it.csp.cspId in receivedIds }
            completionSummaryModal = received to (activeCsps.size - received).coerceAtLeast(0)
            statusBanner = "$bannerLabel $savedCspId" to false
        }
    }

    fun submit(isDraft: Boolean) {
        val csp = selectedCsp ?: run {
            statusBanner = "No CSP selected" to true
            return
        }
        dismissKeyboard()

        val map = params.associate { p ->
            p.code to (numericInputs[p.code]?.trim()?.toIntOrNull() ?: 0)
        }
        val queueIdsBeforeSave = queueCsps.map { it.csp.cspId }
        val addFollowUp = addFollowUpWithReport &&
            (followUpSelectedQuickRemark != null || followUpManualRemark.isNotBlank())

        viewModel.saveOrSubmitReport(
            existingReportId = loadedReportId,
            cspId = csp.csp.cspId,
            reportDate = reportDate,
            cycleId = effectiveCycleId,
            parameterValues = map,
            isDraft = isDraft,
            isPartial = isPartial,
            isZeroReport = isZeroReport,
            attributedOperatorName = csp.csp.cspName,
            attributedRole = "MAIN_KO",
            remarks = remarks,
            allowOverwriteDuplicate = true,
            correctionReason = "Auto-updated"
        ) { res ->
            when (res) {
                is SaveReportResult.Success -> {
                    if (addFollowUp) {
                        val nowTime = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
                        val finalQuick = followUpSelectedQuickRemark ?: followUpManualRemark.trim()
                        val finalDetail = if (followUpSelectedQuickRemark != null) "" else followUpManualRemark.trim()
                        viewModel.saveFollowUp(
                            FollowUpEntity(
                                cspId = csp.csp.cspId,
                                contactPersonName = csp.csp.cspName,
                                contactRole = "MAIN_KO",
                                contactNumber = csp.csp.mainKoContact,
                                contactMethod = followUpMethod,
                                followUpDate = reportDate,
                                followUpTime = nowTime,
                                quickRemark = finalQuick,
                                detailedRemark = finalDetail,
                                status = followUpStatus,
                                nextFollowUpDateTime = if (followUpStatus != "COMPLETED") "$reportDate $followUpNextTime" else null,
                                recordedBy = settings.operatorDisplayName
                            )
                        )
                        addFollowUpWithReport = false
                        followUpManualRemark = ""
                    }

                    if (isDraft) {
                        statusBanner = "Draft saved for ${csp.csp.cspId}" to false
                    } else {
                        advanceAfterSave(csp.csp.cspId, queueIdsBeforeSave)
                    }
                }
                is SaveReportResult.DuplicateExists -> {
                    statusBanner = "Report already exists" to true
                }
                is SaveReportResult.Error -> {
                    statusBanner = res.message to true
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.4f))
    ) {
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.95f),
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
                        .padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Fast entry",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            "${queueCsps.size} in queue · due ${ReportCalculator.formatTime12Hr(settings.finalDeadlineTime)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(shape = RoundedCornerShape(11.dp), color = AccentCyanSoft) {
                        IconButton(
                            onClick = {
                                dismissKeyboard()
                                onOpenQueue()
                            },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                AppIcons.QuickQueue,
                                contentDescription = "Open queue",
                                tint = AccentCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (onBack != null) {
                        IconButton(
                            onClick = {
                                dismissKeyboard()
                                onBack()
                            },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                AppIcons.Close,
                                contentDescription = "Close",
                                tint = SlateMuted,
                                modifier = Modifier.size(20.dp)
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
                        .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }

                    if (selectedCsp != null) {
                        BankingCard(contentPadding = PaddingValues(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { moveSelection(-1) },
                                    enabled = queueCsps.isNotEmpty(),
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        AppIcons.ArrowLeft,
                                        contentDescription = "Previous CSP",
                                        tint = if (queueCsps.isNotEmpty()) AccentCyan else SlateLight,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f).padding(horizontal = 2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            selectedCsp.csp.cspName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        val status = statusByCspId[selectedCsp.csp.cspId]
                                        val statusLabel = when {
                                            status != null -> status
                                            previousStatusLabel != null -> previousStatusLabel
                                            else -> null
                                        }
                                        if (statusLabel != null) {
                                            val (badgeText, badgeFg, badgeBg) = quickEntryStatusTone(statusLabel)
                                            StatusBadge(badgeText, badgeFg, badgeBg)
                                        }
                                        calledToday[selectedCsp.csp.cspId]?.let {
                                            StatusBadge("Called", AccentBlue, AccentBlueSoft)
                                        }
                                    }
                                    Text(
                                        "${selectedCsp.csp.cspId} · ${selectedCsp.csp.branchName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SlateMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { moveSelection(1) },
                                    enabled = queueCsps.isNotEmpty(),
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        AppIcons.ArrowRight,
                                        contentDescription = "Next CSP",
                                        tint = if (queueCsps.isNotEmpty()) AccentCyan else SlateLight,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.padding(top = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { showDatePicker(context, reportDate) { reportDate = it } },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(AppIcons.Calendar, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        formatDisplayDate(reportDate, settings.dateFormat),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        dismissKeyboard()
                                        selectedSummary?.let { contactDialog = it to "CALL" }
                                    },
                                    enabled = selectedSummary != null,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        AppIcons.Phone,
                                        contentDescription = "Call",
                                        tint = if (selectedSummary != null) AccentBlue else SlateLight,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        dismissKeyboard()
                                        selectedSummary?.let { contactDialog = it to "WHATSAPP" }
                                    },
                                    enabled = selectedSummary != null,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        AppIcons.WhatsApp,
                                        contentDescription = "WhatsApp",
                                        tint = if (selectedSummary != null) AccentEmerald else SlateLight,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        dismissKeyboard()
                                        followUpModalParams = listOf(
                                            selectedCsp.csp.cspId,
                                            selectedCsp.csp.cspName,
                                            selectedCsp.csp.cspName,
                                            "MAIN_KO",
                                            selectedCsp.csp.mainKoContact,
                                            "PHONE"
                                        )
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        AppIcons.FollowUps,
                                        contentDescription = "Record follow-up",
                                        tint = AccentAmber,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                if (loadedReportId != null && access.can(ServiceKey.EDIT_REPORTS)) {
                                    IconButton(
                                        onClick = { confirmDeleteReportId = loadedReportId },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            AppIcons.Trash,
                                            contentDescription = "Delete report",
                                            tint = AccentRose,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        BankingCard(containerColor = StatusSuccessBg, borderColor = MintBorder) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(AppIcons.CheckCircle, contentDescription = null, tint = StatusSuccess, modifier = Modifier.size(22.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        if (pendingCount == 0) "All reports filed" else "Fast entry queue complete",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = EmeraldDeep
                                    )
                                    Text(
                                        "Received $receivedCount · Pending $pendingCount for ${formatDisplayDate(reportDate, settings.dateFormat)}.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SlateBody
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = onRedirectToDirectory, modifier = Modifier.fillMaxWidth()) {
                                Text("Go to CSP Directory")
                            }
                        }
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
                                    selected = selectedCycleId == c.id,
                                    onClick = { selectedCycleId = c.id },
                                    label = { Text(c.label, style = MaterialTheme.typography.labelSmall) },
                                    shape = RoundedCornerShape(8.dp),
                                    colors = quickEntryChipColors(AccentCyan, AccentCyanSoft)
                                )
                            }
                        }
                    }

                    if (selectedCsp != null) {
                        // Compact numeric grid for active parameters
                        BankingCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Business figures", style = MaterialTheme.typography.titleSmall)
                                val runningTotal = params.sumOf { numericInputs[it.code]?.toIntOrNull() ?: 0 }
                                Text("Total $runningTotal", style = MaterialTheme.typography.labelLarge.merge(TabularNumberStyle), color = AccentTeal)
                            }
                            Spacer(Modifier.height(8.dp))

                            val focusRequesters = remember(params.size) { List(params.size + 1) { FocusRequester() } }
                            params.chunked(2).forEachIndexed { rowIdx, pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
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
                                    Text("Partial Report", style = MaterialTheme.typography.bodySmall)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Checkbox(checked = isZeroReport, onCheckedChange = {
                                        isZeroReport = it
                                        if (it) params.forEach { p -> numericInputs[p.code] = "0" }
                                    })
                                    Text("Zero Report", style = MaterialTheme.typography.bodySmall)
                                }
                            }

                            OutlinedTextField(
                                value = remarks,
                                onValueChange = { remarks = it },
                                label = { Text("Remarks (If no numbers entered, saved as Not Reported)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { dismissKeyboard() }),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequesters[params.size])
                            )
                        }

                        BankingCard(contentPadding = PaddingValues(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { addFollowUpWithReport = !addFollowUpWithReport },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(AppIcons.FollowUps, contentDescription = null, tint = AccentAmber, modifier = Modifier.size(16.dp))
                                    Text(
                                        "Add follow-up with report",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                CspSwitch(checked = addFollowUpWithReport, onCheckedChange = { addFollowUpWithReport = it })
                            }

                            if (addFollowUpWithReport) {
                                Spacer(Modifier.height(6.dp))
                                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("PHONE", "WHATSAPP", "IN_PERSON").forEach { m ->
                                        FilterChip(
                                            selected = followUpMethod == m,
                                            onClick = { followUpMethod = m },
                                            label = { Text(m, style = MaterialTheme.typography.labelSmall) },
                                            shape = RoundedCornerShape(8.dp),
                                            colors = quickEntryChipColors(AccentAmber, AccentAmberSoft)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    quickRemarks.forEach { qr ->
                                        val isSel = followUpSelectedQuickRemark == qr.label
                                        FilterChip(
                                            selected = isSel,
                                            onClick = {
                                                followUpSelectedQuickRemark = if (isSel) null else qr.label
                                                if (!isSel) followUpManualRemark = ""
                                            },
                                            label = { Text(qr.label, style = MaterialTheme.typography.labelSmall) },
                                            shape = RoundedCornerShape(8.dp),
                                            colors = quickEntryChipColors(AccentAmber, AccentAmberSoft)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                OutlinedTextField(
                                    value = followUpManualRemark,
                                    onValueChange = { txt ->
                                        followUpManualRemark = txt
                                        followUpSelectedQuickRemark = null
                                    },
                                    label = { Text("Manual remark (overrides quick remark)") },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onFocusChanged { if (it.isFocused) followUpSelectedQuickRemark = null }
                                )
                                Spacer(Modifier.height(2.dp))
                                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("COMPLETED", "PENDING", "FOLLOW_UP_LATER", "NOT_REACHABLE").forEach { st ->
                                        FilterChip(
                                            selected = followUpStatus == st,
                                            onClick = { followUpStatus = st },
                                            label = { Text(st.replace("_", " "), style = MaterialTheme.typography.labelSmall) },
                                            shape = RoundedCornerShape(8.dp),
                                            colors = quickEntryChipColors(AccentAmber, AccentAmberSoft)
                                        )
                                    }
                                }
                                if (followUpStatus != "COMPLETED") {
                                    Spacer(Modifier.height(4.dp))
                                    OutlinedButton(
                                        onClick = { showTimePicker12Hr(context, followUpNextTime) { followUpNextTime = it } },
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentAmber),
                                        border = BorderStroke(1.dp, AccentAmber.copy(alpha = 0.3f)),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            "Next follow-up: ${ReportCalculator.formatTime12Hr(followUpNextTime)}",
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }
                        }

                        // Primary actions
                        Spacer(Modifier.height(2.dp))
                        Button(
                            onClick = { submit(isDraft = false) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentEmerald,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(AppIcons.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Submit report", fontWeight = FontWeight.SemiBold)
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = { submit(isDraft = true) },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = AccentIndigo,
                                    containerColor = AccentIndigoSoft
                                ),
                                border = BorderStroke(1.dp, AccentIndigo.copy(alpha = 0.3f)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(AppIcons.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Save draft")
                            }
                            TextButton(
                                onClick = {
                                    dismissKeyboard()
                                    showClearConfirm = true
                                },
                                colors = ButtonDefaults.textButtonColors(contentColor = AccentRose),
                                modifier = Modifier.weight(0.6f)
                            ) {
                                Text("Clear")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            properties = DialogProperties(decorFitsSystemWindows = true),
            title = { Text("Clear Form?") },
            text = { Text("Reset all entered numeric values and remarks for the current CSP?") },
            confirmButton = {
                Button(
                    onClick = {
                        numericInputs.clear()
                        remarks = ""
                        isPartial = false
                        isZeroReport = false
                        showClearConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentRose,
                        contentColor = Color.White
                    )
                ) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") }
            }
        )
    }

    confirmDeleteReportId?.let { rId ->
        AlertDialog(
            onDismissRequest = { confirmDeleteReportId = null },
            properties = DialogProperties(decorFitsSystemWindows = true),
            title = { Text("Delete Report?") },
            text = { Text("Delete the saved/draft report for ${selectedCsp?.csp?.cspId} on ${formatDisplayDate(reportDate, settings.dateFormat)}?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteReport(rId)
                        confirmDeleteReportId = null
                        numericInputs.clear()
                        remarks = ""
                        loadedReportId = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentRose,
                        contentColor = Color.White
                    )
                ) { Text("Delete Report") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteReportId = null }) { Text("Cancel") }
            }
        )
    }

    completionSummaryModal?.let { (received, pending) ->
        AlertDialog(
            onDismissRequest = { completionSummaryModal = null },
            properties = DialogProperties(decorFitsSystemWindows = true),
            title = { Text("Report Entry Summary") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(AppIcons.CheckCircle, contentDescription = null, tint = StatusSuccess, modifier = Modifier.size(44.dp))
                    Text(
                        if (pending == 0) "All reports filed" else "Queue complete",
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(shape = RoundedCornerShape(10.dp), color = StatusSuccessBg) {
                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Received CSPs Reports", style = MaterialTheme.typography.bodyMedium, color = EmeraldDeep)
                            Text("$received", style = MaterialTheme.typography.titleMedium, color = StatusSuccess)
                        }
                    }
                    Surface(shape = RoundedCornerShape(10.dp), color = if (pending > 0) StatusWarningBg else StatusSuccessBg) {
                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Pending CSPs Reports", style = MaterialTheme.typography.bodyMedium, color = SlateDark)
                            Text("$pending", style = MaterialTheme.typography.titleMedium, color = if (pending > 0) StatusWarning else StatusSuccess)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    completionSummaryModal = null
                    onRedirectToDirectory()
                }) {
                    Text("Go to CSP Directory")
                }
            },
            dismissButton = {
                TextButton(onClick = { completionSummaryModal = null }) {
                    Text("Stay Here")
                }
            }
        )
    }

    contactDialog?.let { (summary, mode) ->
        ContactAndWhatsAppDialog(
            csp = summary.csp,
            operators = summary.operators,
            templates = templates,
            initialMode = mode,
            selectedDate = reportDate,
            deadlineTime = settings.finalDeadlineTime,
            pendingTargetSummary = (summary.totalTarget - summary.totalAchieved).coerceAtLeast(0).toString(),
            onDismiss = { contactDialog = null },
            onCallInitiated = { opName, phone ->
                viewModel.markCspCalled(summary.csp.cspId, opName, phone)
            },
            onPromptFollowUp = { person, role, phone, method ->
                followUpModalParams = listOf(
                    summary.csp.cspId,
                    summary.csp.cspName,
                    person,
                    role,
                    phone,
                    method
                )
            }
        )
    }

    followUpModalParams?.let { p ->
        FollowUpQuickOrManualModal(
            cspId = p[0],
            cspName = p[1],
            contactPersonName = p[2],
            contactRole = p[3],
            contactNumber = p[4],
            contactMethod = p[5],
            quickRemarks = quickRemarks,
            onDismiss = { followUpModalParams = null },
            onSave = { remarkText, detailText, st, nextHHmm ->
                val nowTime = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
                val queueIdsBeforeSave = queueCsps.map { it.csp.cspId }
                viewModel.saveFollowUp(
                    FollowUpEntity(
                        cspId = p[0],
                        contactPersonName = p[2],
                        contactRole = p[3],
                        contactNumber = p[4],
                        contactMethod = "PHONE",
                        followUpDate = reportDate,
                        followUpTime = nowTime,
                        quickRemark = remarkText,
                        detailedRemark = detailText,
                        status = st,
                        nextFollowUpDateTime = if (nextHHmm != null) "$reportDate $nextHHmm" else null,
                        recordedBy = settings.operatorDisplayName
                    )
                ) {
                    followUpModalParams = null
                    advanceAfterSave(p[0], queueIdsBeforeSave, bannerLabel = "Follow-up saved")
                }
            }
        )
    }
}

@Composable
private fun quickEntryChipColors(accent: Color, soft: Color) = FilterChipDefaults.filterChipColors(
    selectedContainerColor = soft,
    selectedLabelColor = accent,
    selectedLeadingIconColor = accent
)

private fun quickEntryStatusTone(status: String): Triple<String, Color, Color> = when (status) {
    "DRAFT" -> Triple("Draft", AccentIndigo, AccentIndigoSoft)
    "NOT_REPORTED" -> Triple("Not Reported", StatusNeutral, StatusNeutralBg)
    "PARTIAL" -> Triple("Partial", StatusWarning, StatusWarningBg)
    "LATE" -> Triple("Late", StatusDanger, StatusDangerBg)
    "ZERO_REPORT" -> Triple("Zero", StatusInfo, StatusInfoBg)
    "SUBMITTED", "Filed" -> Triple("Filed", StatusSuccess, StatusSuccessBg)
    else -> Triple(status, StatusNeutral, StatusNeutralBg)
}

private enum class QueueMode(val label: String) {
    NEXT_PENDING("Pending Queue"),
    SELECTED_QUEUE("Selected Pending")
}

@Composable
fun QuickEntryQueueScreen(
    viewModel: CspMonitorViewModel,
    onRedirectToDirectory: () -> Unit,
    onExitQueue: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val snapshot by viewModel.dashboardSnapshot.collectAsState()
    val params by viewModel.enabledParameters.collectAsState()
    val cycles by viewModel.enabledCycles.collectAsState()
    val settings by viewModel.appSettings.collectAsState()
    val templates by viewModel.whatsAppTemplates.collectAsState()
    val quickRemarks by viewModel.enabledQuickRemarks.collectAsState()
    val calledToday by viewModel.calledCspsToday.collectAsState()

    var queueMode by remember { mutableStateOf(QueueMode.NEXT_PENDING) }
    var reportDate by remember { mutableStateOf(snapshot.selectedDate) }
    var selectedCycleId by remember(settings.hourlyReportingActive) {
        mutableStateOf(
            if (settings.hourlyReportingActive) {
                settings.lastQuickCycleId.ifBlank { cycles.lastOrNull()?.id ?: "cycle_final" }
            } else {
                "cycle_final"
            }
        )
    }
    val effectiveCycleId = if (settings.hourlyReportingActive) selectedCycleId else "cycle_final"

    val selectedQueueIds = remember { mutableStateListOf<String>() }
    val recentSubmittedIds = remember { mutableStateListOf<String>() }

    // Queue list strictly shows ONLY pending CSPs so queue shrinks as each CSP is submitted
    val pendingQueueCsps = remember(snapshot.pendingCsps, queueMode, selectedQueueIds.size) {
        when (queueMode) {
            QueueMode.NEXT_PENDING -> snapshot.pendingCsps
            QueueMode.SELECTED_QUEUE -> snapshot.pendingCsps.filter { it.csp.cspId in selectedQueueIds }
        }
    }

    var currentCspId by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    val inputs = remember { mutableStateMapOf<String, String>() }
    var remarks by remember { mutableStateOf("") }
    var isPartial by remember { mutableStateOf(false) }
    var isZero by remember { mutableStateOf(false) }
    var showMultiPicker by remember { mutableStateOf(false) }
    var confirmationToast by remember { mutableStateOf<String?>(null) }
    var contactDialog by remember { mutableStateOf<Pair<CspDaySummary, String>?>(null) }
    var queueFollowUpModal by remember { mutableStateOf<List<String>?>(null) }
    var completionModal by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    LaunchedEffect(pendingQueueCsps) {
        if (currentCspId == null || pendingQueueCsps.none { it.csp.cspId == currentCspId }) {
            currentCspId = pendingQueueCsps.firstOrNull()?.csp?.cspId
        }
    }

    LaunchedEffect(currentCspId, reportDate, effectiveCycleId) {
        inputs.clear()
        remarks = ""
        isPartial = false
        isZero = false
        val id = currentCspId ?: return@LaunchedEffect
        val existing = viewModel.repository.findExistingReport(id, reportDate, effectiveCycleId)
        if (existing != null) {
            existing.values.forEach { inputs[it.parameterCode] = it.value.toString() }
            remarks = existing.report.remarks
            isPartial = existing.report.isPartial
            isZero = existing.report.isZeroReport
        }
    }

    val currentSummary = remember(pendingQueueCsps, currentCspId) {
        pendingQueueCsps.firstOrNull { it.csp.cspId == currentCspId }
    }

    fun submitCurrent() {
        val summary = currentSummary ?: return
        focusManager.clearFocus()
        keyboardController?.hide()
        val values = params.associate { p -> p.code to (inputs[p.code]?.toIntOrNull() ?: 0) }
        val remainingAfterThis = pendingQueueCsps.count { it.csp.cspId != summary.csp.cspId }

        viewModel.saveOrSubmitReport(
            cspId = summary.csp.cspId,
            reportDate = reportDate,
            cycleId = effectiveCycleId,
            parameterValues = values,
            isDraft = false,
            isPartial = isPartial,
            isZeroReport = isZero,
            attributedOperatorName = summary.csp.cspName,
            attributedRole = "MAIN_KO",
            remarks = remarks,
            allowOverwriteDuplicate = true,
            correctionReason = "Auto-updated"
        ) { res ->
            when (res) {
                is SaveReportResult.Success -> {
                    if (!recentSubmittedIds.contains(summary.csp.cspId)) {
                        recentSubmittedIds.add(0, summary.csp.cspId)
                    }
                    confirmationToast = "Submitted ${summary.csp.cspId}! Queue remaining: $remainingAfterThis"
                    if (remainingAfterThis == 0) {
                        val newReceived = snapshot.reportsReceived + 1
                        val newPending = (snapshot.totalActiveCsps - newReceived).coerceAtLeast(0)
                        completionModal = newReceived to newPending
                    }
                }
                is SaveReportResult.DuplicateExists -> Unit
                is SaveReportResult.Error -> confirmationToast = res.message
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PageHeader(
            title = "Queue",
            subtitle = "${pendingQueueCsps.size} pending · ${snapshot.reportsReceived} received",
            onBack = {
                focusManager.clearFocus()
                keyboardController?.hide()
                onExitQueue()
            }
        )
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            QueueMode.entries.forEach { m ->
                FilterChip(
                    selected = queueMode == m,
                    onClick = {
                        queueMode = m
                        if (m == QueueMode.SELECTED_QUEUE && selectedQueueIds.isEmpty()) {
                            showMultiPicker = true
                        }
                    },
                    label = { Text(m.label, style = MaterialTheme.typography.labelMedium) },
                    shape = RoundedCornerShape(8.dp),
                    colors = quickEntryChipColors(AccentCyan, AccentCyanSoft)
                )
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
            if (confirmationToast != null) {
                Surface(shape = RoundedCornerShape(10.dp), color = StatusSuccessBg, border = BorderStroke(1.dp, StatusSuccess)) {
                    Text(confirmationToast!!, style = MaterialTheme.typography.bodySmall, color = EmeraldDeep, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth().padding(10.dp))
                }
            }

            BankingCard {
                if (settings.hourlyReportingActive) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        cycles.forEach { c ->
                            FilterChip(
                                selected = selectedCycleId == c.id,
                                onClick = { selectedCycleId = c.id },
                                label = { Text(c.label) },
                                colors = quickEntryChipColors(AccentCyan, AccentCyanSoft)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                SmoothSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = "Search pending CSP..."
                )
                Spacer(Modifier.height(8.dp))
                val visibleStrip = remember(pendingQueueCsps, searchQuery) {
                    val q = searchQuery.trim().lowercase()
                    pendingQueueCsps.filter {
                        q.isBlank() || it.csp.cspId.lowercase().contains(q) || it.csp.cspName.lowercase().contains(q)
                    }
                }
                Text("Pending Queue (${visibleStrip.size}):", style = MaterialTheme.typography.labelMedium, color = AccentCyan)
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    visibleStrip.forEach { s ->
                        FilterChip(
                            selected = s.csp.cspId == currentCspId,
                            onClick = { currentCspId = s.csp.cspId },
                            label = { Text("${s.csp.cspId} • ${s.csp.cspName}") },
                            colors = quickEntryChipColors(AccentEmerald, AccentEmeraldSoft)
                        )
                    }
                }
            }

            if (currentSummary == null) {
                BankingCard(containerColor = StatusSuccessBg, borderColor = MintBorder) {
                    Text("All Pending Reports Completed!", style = MaterialTheme.typography.titleMedium, color = EmeraldDeep)
                    Spacer(Modifier.height(4.dp))
                    Text("Received: ${snapshot.reportsReceived} • Pending: ${snapshot.reportsPending}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = onRedirectToDirectory, modifier = Modifier.fillMaxWidth()) {
                        Text("Go to CSP Directory")
                    }
                }
            } else {
                BankingCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${currentSummary.csp.cspName} (${currentSummary.csp.cspId})", style = MaterialTheme.typography.titleMedium)
                            Text("${currentSummary.csp.branchName} • ${currentSummary.csp.mainKoContact}", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                            calledToday[currentSummary.csp.cspId]?.let { callInfo ->
                                Spacer(Modifier.height(4.dp))
                                StatusBadge(
                                    "Called · ${ReportCalculator.formatTimestamp12Hr(callInfo.calledAt, "hh:mm a")}",
                                    AccentBlue,
                                    AccentBlueSoft
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(onClick = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                contactDialog = currentSummary to "CALL"
                            }) {
                                Icon(AppIcons.Phone, contentDescription = "Call", tint = AccentBlue)
                            }
                            IconButton(onClick = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                contactDialog = currentSummary to "WHATSAPP"
                            }) {
                                Icon(AppIcons.WhatsApp, contentDescription = "WhatsApp", tint = AccentEmerald)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    val queueFocusRequesters = remember(params.size) { List(params.size + 1) { FocusRequester() } }
                    params.chunked(2).forEachIndexed { rowIdx, pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                            pair.forEachIndexed { colIdx, p ->
                                val idx = rowIdx * 2 + colIdx
                                val nextRequester = queueFocusRequesters[idx + 1]
                                SelectAllOutlinedTextField(
                                    value = inputs[p.code] ?: "",
                                    onValueChange = { raw ->
                                        if (raw.all(Char::isDigit) && raw.length <= 6) inputs[p.code] = raw
                                    },
                                    label = { Text(p.shortName, maxLines = 1) },
                                    placeholder = { Text("0") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                                    keyboardActions = KeyboardActions(onNext = { nextRequester.requestFocus() }),
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(queueFocusRequesters[idx])
                                        .focusProperties { next = nextRequester }
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Checkbox(checked = isPartial, onCheckedChange = { isPartial = it })
                            Text("Partial", style = MaterialTheme.typography.bodySmall)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Checkbox(checked = isZero, onCheckedChange = {
                                isZero = it
                                if (it) params.forEach { p -> inputs[p.code] = "0" }
                            })
                            Text("Zero", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    OutlinedTextField(
                        value = remarks,
                        onValueChange = { remarks = it },
                        label = { Text("Remarks") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(queueFocusRequesters[params.size])
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                val idx = pendingQueueCsps.indexOfFirst { it.csp.cspId == currentSummary.csp.cspId }
                                if (pendingQueueCsps.size > 1) {
                                    currentCspId = pendingQueueCsps[(idx + 1) % pendingQueueCsps.size].csp.cspId
                                }
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = SlateMuted),
                            modifier = Modifier.weight(0.9f)
                        ) {
                            Text("Skip")
                        }
                        Button(
                            onClick = { submitCurrent() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentEmerald,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.weight(1.4f)
                        ) {
                            Icon(AppIcons.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Submit & Next", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            if (recentSubmittedIds.isNotEmpty()) {
                BankingCard {
                    Text("Submitted in Session (${recentSubmittedIds.size})", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        recentSubmittedIds.forEach { id ->
                            AssistChip(
                                onClick = { },
                                label = { Text(id) },
                                leadingIcon = { Icon(AppIcons.CheckCircle, contentDescription = null, tint = AccentEmerald, modifier = Modifier.size(14.dp)) },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = AccentEmeraldSoft,
                                    labelColor = AccentEmerald
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    if (showMultiPicker) {
        AlertDialog(
            onDismissRequest = { showMultiPicker = false },
            properties = DialogProperties(decorFitsSystemWindows = true),
            title = { Text("Select Pending CSPs for Queue") },
            text = {
                Column(modifier = Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    snapshot.pendingCsps.forEach { s ->
                        val checked = s.csp.cspId in selectedQueueIds
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (checked) selectedQueueIds.remove(s.csp.cspId) else selectedQueueIds.add(s.csp.cspId)
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = {
                                if (it) selectedQueueIds.add(s.csp.cspId) else selectedQueueIds.remove(s.csp.cspId)
                            })
                            Text("${s.csp.cspId} • ${s.csp.cspName}")
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showMultiPicker = false }) { Text("Done (${selectedQueueIds.size})") }
            }
        )
    }

    completionModal?.let { (received, pending) ->
        AlertDialog(
            onDismissRequest = { completionModal = null },
            properties = DialogProperties(decorFitsSystemWindows = true),
            title = { Text("Queue Complete") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Received CSPs Reports: $received", style = MaterialTheme.typography.titleSmall, color = StatusSuccess)
                    Text("Pending CSPs Reports: $pending", style = MaterialTheme.typography.titleSmall, color = if (pending > 0) StatusWarning else StatusSuccess)
                }
            },
            confirmButton = {
                Button(onClick = {
                    completionModal = null
                    onRedirectToDirectory()
                }) { Text("Go to CSP Directory") }
            },
            dismissButton = {
                TextButton(onClick = { completionModal = null; onExitQueue() }) { Text("Close") }
            }
        )
    }

    contactDialog?.let { (summary, mode) ->
        ContactAndWhatsAppDialog(
            csp = summary.csp,
            operators = summary.operators,
            templates = templates,
            initialMode = mode,
            selectedDate = reportDate,
            deadlineTime = settings.finalDeadlineTime,
            pendingTargetSummary = (summary.totalTarget - summary.totalAchieved).coerceAtLeast(0).toString(),
            onDismiss = { contactDialog = null },
            onCallInitiated = { opName, phone ->
                viewModel.markCspCalled(summary.csp.cspId, opName, phone)
            },
            onPromptFollowUp = { person, role, phone, method ->
                queueFollowUpModal = listOf(summary.csp.cspId, summary.csp.cspName, person, role, phone, method)
            }
        )
    }

    queueFollowUpModal?.let { p ->
        FollowUpQuickOrManualModal(
            cspId = p[0],
            cspName = p[1],
            contactPersonName = p[2],
            contactRole = p[3],
            contactNumber = p[4],
            contactMethod = p[5],
            quickRemarks = quickRemarks,
            onDismiss = { queueFollowUpModal = null },
            onSave = { remarkText, detailText, st, nextHHmm ->
                val nowTime = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
                viewModel.saveFollowUp(
                    FollowUpEntity(
                        cspId = p[0],
                        contactPersonName = p[2],
                        contactRole = p[3],
                        contactNumber = p[4],
                        contactMethod = p[5],
                        followUpDate = reportDate,
                        followUpTime = nowTime,
                        quickRemark = remarkText,
                        detailedRemark = detailText,
                        status = st,
                        nextFollowUpDateTime = if (nextHHmm != null) "$reportDate $nextHHmm" else null,
                        recordedBy = settings.operatorDisplayName
                    )
                ) { queueFollowUpModal = null }
            }
        )
    }
}
