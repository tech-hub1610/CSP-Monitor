package com.cspmonitor.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cspmonitor.app.R
import com.cspmonitor.app.data.db.FollowUpEntity
import com.cspmonitor.app.data.repository.ReportCalculator
import com.cspmonitor.app.data.repository.TargetStatus
import com.cspmonitor.app.ui.components.*
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.CspMonitorViewModel
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

@Composable
fun TargetsScreen(
    viewModel: CspMonitorViewModel,
    initialCspId: String? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val csps by viewModel.csps.collectAsState()
    val params by viewModel.enabledParameters.collectAsState()
    val snapshot by viewModel.dashboardSnapshot.collectAsState()
    val targetHistory by viewModel.targetHistory.collectAsState()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val activeCsps = remember(csps) { csps.filter { it.csp.isActive } }
    var tabIdx by remember { mutableIntStateOf(if (initialCspId != null) 1 else 0) }
    var progressFilter by remember { mutableStateOf("ALL") }

    // Assignment state
    var assignMode by remember { mutableStateOf(if (initialCspId != null) "INDIVIDUAL" else "ALL") }
    var periodType by remember { mutableStateOf("DAILY") }
    var targetDate by remember { mutableStateOf(snapshot.selectedDate) }
    var singleCspId by remember { mutableStateOf(initialCspId ?: activeCsps.firstOrNull()?.csp?.cspId.orEmpty()) }
    val selectedMultiIds = remember { mutableStateListOf<String>() }
    val targetInputs = remember { mutableStateMapOf<String, String>() }
    var remarks by remember { mutableStateOf("") }
    var showSelectedCspsModal by remember { mutableStateOf(false) }

    LaunchedEffect(params) {
        params.forEach { p ->
            if (!targetInputs.containsKey(p.code)) {
                targetInputs[p.code] = "0"
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "Targets",
            subtitle = "Assign and track CSP targets",
            onBack = onBack
        )
        TabRow(selectedTabIndex = tabIdx, contentColor = AccentViolet) {
            Tab(selected = tabIdx == 0, onClick = { tabIdx = 0 }, text = { Text("Progress") })
            Tab(selected = tabIdx == 1, onClick = { tabIdx = 1 }, text = { Text("Assign") })
            Tab(selected = tabIdx == 2, onClick = { tabIdx = 2 }, text = { Text("History") })
        }

        when (tabIdx) {
            0 -> {
                val filteredSummaries = remember(snapshot.cspSummaries, progressFilter) {
                    snapshot.cspSummaries.filter { it.csp.isActive }.filter { s ->
                        when (progressFilter) {
                            "ACHIEVED" -> s.targetStatus == TargetStatus.ACHIEVED
                            "IN_PROGRESS" -> s.targetStatus == TargetStatus.IN_PROGRESS
                            "NOT_ACHIEVED" -> s.targetStatus == TargetStatus.NOT_ACHIEVED
                            "NO_TARGET" -> s.targetStatus == TargetStatus.NO_TARGET
                            else -> true
                        }
                    }
                }
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("ALL", "ACHIEVED", "IN_PROGRESS", "NOT_ACHIEVED", "NO_TARGET").forEach { f ->
                            FilterChip(
                                selected = progressFilter == f,
                                onClick = { progressFilter = f },
                                label = { Text(f.replace("_", " ")) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AccentVioletSoft,
                                    selectedLabelColor = AccentViolet,
                                    selectedLeadingIconColor = AccentViolet
                                )
                            )
                        }
                    }
                }
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filteredSummaries, key = { it.csp.cspId }) { s ->
                        val rem = (s.totalTarget - s.totalAchieved).coerceAtLeast(0)
                        BankingCard {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column {
                                    Text("${s.csp.cspId} • ${s.csp.cspName}", style = MaterialTheme.typography.titleSmall)
                                    Text("Achieved: ${s.totalAchieved} / Target: ${s.totalTarget} • Rem: $rem", style = MaterialTheme.typography.bodySmall.merge(TabularNumberStyle), color = SlateMuted)
                                }
                                TargetStatusBadge(s.targetStatus)
                            }
                            if (s.totalTarget > 0) {
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { (s.totalAchieved.toFloat() / s.totalTarget.toFloat()).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(7.dp),
                                    color = if (s.targetStatus == TargetStatus.ACHIEVED) StatusSuccess else AccentViolet
                                )
                            }
                        }
                    }
                }
            }

            1 -> {
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BankingCard {
                        Text("Assignment Scope", style = MaterialTheme.typography.titleSmall, color = AccentViolet)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("ALL" to "All Active", "INDIVIDUAL" to "Single CSP", "SELECTED" to "Selected").forEach { (k, lbl) ->
                                FilterChip(
                                    selected = assignMode == k,
                                    onClick = {
                                        assignMode = k
                                        if (k == "SELECTED") {
                                            showSelectedCspsModal = true
                                        }
                                    },
                                    label = { Text(lbl) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = AccentVioletSoft,
                                        selectedLabelColor = AccentViolet,
                                        selectedLeadingIconColor = AccentViolet
                                    )
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("DAILY", "WEEKLY", "MONTHLY").forEach { p ->
                                FilterChip(
                                    selected = periodType == p,
                                    onClick = { periodType = p },
                                    label = { Text(p) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = AccentVioletSoft,
                                        selectedLabelColor = AccentViolet,
                                        selectedLeadingIconColor = AccentViolet
                                    )
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { showDatePicker(context, targetDate) { targetDate = it } },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentViolet),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(AppIcons.Calendar, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(targetDate)
                            }
                            OutlinedButton(
                                onClick = { viewModel.copyPreviousDayTargets(targetDate) },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentViolet),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(AppIcons.Copy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Copy Prev Day")
                            }
                        }

                        if (assignMode == "INDIVIDUAL") {
                            Spacer(Modifier.height(8.dp))
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                activeCsps.forEach { cw ->
                                    FilterChip(
                                        selected = singleCspId == cw.csp.cspId,
                                        onClick = { singleCspId = cw.csp.cspId },
                                        label = { Text("${cw.csp.cspId} • ${cw.csp.cspName}") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = AccentVioletSoft,
                                            selectedLabelColor = AccentViolet,
                                            selectedLeadingIconColor = AccentViolet
                                        )
                                    )
                                }
                            }
                        } else if (assignMode == "SELECTED") {
                            Spacer(Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = AccentVioletSoft.copy(alpha = 0.6f),
                                border = BorderStroke(1.dp, AccentViolet.copy(alpha = 0.25f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showSelectedCspsModal = true }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            if (selectedMultiIds.isEmpty()) "No CSPs selected yet"
                                            else "${selectedMultiIds.size} of ${activeCsps.size} CSP(s) selected",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = AccentViolet
                                        )
                                        Text(
                                            if (selectedMultiIds.isEmpty()) "Tap to pick CSPs from the compact list"
                                            else selectedMultiIds.take(4).joinToString(", ") +
                                                if (selectedMultiIds.size > 4) " +${selectedMultiIds.size - 4} more" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SlateMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    TextButton(onClick = { showSelectedCspsModal = true }) {
                                        Text("Select CSPs", color = AccentViolet)
                                    }
                                }
                            }
                        }
                    }

                    BankingCard {
                        Text("Parameter Targets", style = MaterialTheme.typography.titleSmall, color = AccentViolet)
                        Spacer(Modifier.height(8.dp))
                        val targetFocusRequesters = remember(params.size) { List(params.size + 1) { FocusRequester() } }
                        params.chunked(2).forEachIndexed { rowIdx, pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                                pair.forEachIndexed { colIdx, p ->
                                    val idx = rowIdx * 2 + colIdx
                                    val nextRequester = targetFocusRequesters[idx + 1]
                                    SelectAllOutlinedTextField(
                                        value = targetInputs[p.code] ?: "0",
                                        onValueChange = { if (it.all(Char::isDigit) && it.length <= 5) targetInputs[p.code] = it },
                                        label = { Text(p.shortName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        placeholder = { Text("0") },
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Number,
                                            imeAction = ImeAction.Next
                                        ),
                                        keyboardActions = KeyboardActions(onNext = { nextRequester.requestFocus() }),
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .focusRequester(targetFocusRequesters[idx])
                                            .focusProperties { next = nextRequester }
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                        OutlinedTextField(
                            value = remarks,
                            onValueChange = { remarks = it },
                            label = { Text("Target Remarks") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(targetFocusRequesters[params.size])
                        )
                    }

                    Button(
                        onClick = {
                            val ids = when (assignMode) {
                                "ALL" -> activeCsps.map { it.csp.cspId }
                                "INDIVIDUAL" -> listOfNotNull(singleCspId.takeIf { it.isNotBlank() })
                                else -> selectedMultiIds.toList()
                            }
                            if (ids.isEmpty()) {
                                viewModel.emitMessage("Select at least one CSP")
                                return@Button
                            }
                            val map = params.associate { it.code to (targetInputs[it.code]?.toIntOrNull() ?: 0) }
                            viewModel.assignTargets(ids, targetDate, periodType, assignMode, map, remarks) {
                                tabIdx = 0
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentViolet,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(AppIcons.Target, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Assign Targets")
                    }
                }
            }

            2 -> {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (targetHistory.isEmpty()) {
                        item {
                            BankingCard {
                                IllustratedEmptyState(
                                    imageRes = R.drawable.empty_no_history,
                                    title = "No target changes yet",
                                    subtitle = "Target assignments and modifications will be listed here."
                                )
                            }
                        }
                    }
                    items(targetHistory, key = { it.id }) { h ->
                        val fmt = SimpleDateFormat("dd MMM yyyy HH:mm", Locale.getDefault())
                        BankingCard {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${h.cspId} • ${h.parameterCode}", style = MaterialTheme.typography.titleSmall)
                                Text("${h.previousValue} -> ${h.newValue}", style = MaterialTheme.typography.labelLarge, color = AccentViolet)
                            }
                            Text("Date: ${h.targetDate} • By ${h.assignedBy} • ${fmt.format(Date(h.modifiedAt))}", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                        }
                    }
                }
            }
        }
    }

    if (showSelectedCspsModal) {
        var cspQuery by remember { mutableStateOf("") }
        val visibleCsps = remember(activeCsps, cspQuery) {
            val q = cspQuery.trim().lowercase()
            if (q.isBlank()) activeCsps
            else activeCsps.filter {
                it.csp.cspId.lowercase().contains(q) ||
                    it.csp.cspName.lowercase().contains(q) ||
                    it.csp.branchName.lowercase().contains(q) ||
                    it.csp.branchCode.lowercase().contains(q)
            }
        }
        Dialog(
            onDismissRequest = { showSelectedCspsModal = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp,
                shadowElevation = 18.dp,
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 480.dp)
                    .heightIn(max = 620.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Select CSPs",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = AccentViolet
                            )
                            Text(
                                "${selectedMultiIds.size} of ${activeCsps.size} selected",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted
                            )
                        }
                        IconButton(onClick = { showSelectedCspsModal = false }, modifier = Modifier.size(34.dp)) {
                            Icon(AppIcons.Close, contentDescription = "Close", tint = SlateMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    SmoothSearchBar(
                        query = cspQuery,
                        onQueryChange = { cspQuery = it },
                        placeholder = "Search CSP ID, name or branch"
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = {
                            selectedMultiIds.clear()
                            selectedMultiIds.addAll(activeCsps.map { it.csp.cspId })
                        }) { Text("Select All", color = AccentViolet) }
                        TextButton(onClick = { selectedMultiIds.clear() }) { Text("Clear", color = SlateMuted) }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(visibleCsps, key = { it.csp.cspId }) { cw ->
                            val checked = cw.csp.cspId in selectedMultiIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (checked) selectedMultiIds.remove(cw.csp.cspId)
                                        else selectedMultiIds.add(cw.csp.cspId)
                                    }
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { isChecked ->
                                        if (isChecked) {
                                            if (!checked) selectedMultiIds.add(cw.csp.cspId)
                                        } else {
                                            selectedMultiIds.remove(cw.csp.cspId)
                                        }
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = AccentViolet,
                                        checkmarkColor = Color.White
                                    ),
                                    modifier = Modifier.size(34.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${cw.csp.cspId} · ${cw.csp.cspName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${cw.csp.branchName} [${cw.csp.branchCode}]",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SlateMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { showSelectedCspsModal = false },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentViolet,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Done (${selectedMultiIds.size})")
                    }
                }
            }
        }
    }
}

@Composable
fun FollowUpsScreen(
    viewModel: CspMonitorViewModel,
    prefillCspId: String? = null,
    prefillPerson: String? = null,
    prefillRole: String? = null,
    prefillPhone: String? = null,
    prefillMethod: String? = null,
    onBack: (() -> Unit)? = null
) {
    val followUps by viewModel.allFollowUps.collectAsState()
    val csps by viewModel.csps.collectAsState()
    val quickRemarks by viewModel.enabledQuickRemarks.collectAsState()

    val cspNames = remember(csps) { csps.associate { it.csp.cspId to it.csp.cspName } }
    val today = ReportCalculator.todayIso()
    val nowTime = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))

    var showEntrySheet by remember(prefillCspId) { mutableStateOf(!prefillCspId.isNullOrBlank()) }
    var editingFollowUp by remember { mutableStateOf<FollowUpEntity?>(null) }
    var deleteFollowUpConfirm by remember { mutableStateOf<FollowUpEntity?>(null) }
    var activeSection by remember { mutableStateOf("TODAY") }

    val sections = listOf(
        "TODAY" to "Today's",
        "PENDING" to "Pending",
        "COMPLETED" to "Completed",
        "OVERDUE" to "Overdue",
        "NOT_REACHABLE" to "Not Reachable",
        "ESCALATED" to "Escalated"
    )

    val filtered = remember(followUps, activeSection, today) {
        val nowStamp = "$today $nowTime"
        when (activeSection) {
            "TODAY" -> followUps.filter { it.followUpDate == today }
            "PENDING" -> followUps.filter { it.status == "PENDING" || it.status == "FOLLOW_UP_LATER" }
            "COMPLETED" -> followUps.filter { it.status == "COMPLETED" }
            "OVERDUE" -> followUps.filter {
                it.status !in setOf("COMPLETED") && !it.nextFollowUpDateTime.isNullOrBlank() && it.nextFollowUpDateTime < nowStamp
            }
            "NOT_REACHABLE" -> followUps.filter { it.status == "NOT_REACHABLE" }
            "ESCALATED" -> followUps.filter { it.status == "ESCALATED" }
            else -> followUps
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "Follow-ups",
            subtitle = "${filtered.size} shown · ${followUps.size} total",
            onBack = onBack
        ) {
            FilledTonalButton(
                onClick = { showEntrySheet = true },
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = AccentAmberSoft,
                    contentColor = AccentAmber
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Log")
            }
        }
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            sections.forEach { (key, label) ->
                FilterChip(
                    selected = activeSection == key,
                    onClick = { activeSection = key },
                    label = { Text(label) },
                    shape = RoundedCornerShape(8.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AccentAmberSoft,
                        selectedLabelColor = AccentAmber,
                        selectedLeadingIconColor = AccentAmber
                    )
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (filtered.isEmpty()) {
                item {
                    BankingCard {
                        IllustratedEmptyState(
                            imageRes = R.drawable.empty_no_followups,
                            title = "No Follow-ups Here",
                            subtitle = "Tap 'Log Follow-up' to record a call, WhatsApp, or in-person follow-up."
                        )
                    }
                }
            }
            items(filtered, key = { it.id }) { f ->
                BankingCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${f.cspId} • ${cspNames[f.cspId] ?: ""}", style = MaterialTheme.typography.titleSmall)
                            Text("${f.contactPersonName} (${f.contactRole}) • ${f.contactMethod}", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                            Text("${f.followUpDate} ${ReportCalculator.formatTime12Hr(f.followUpTime)} • ${f.quickRemark}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            if (f.detailedRemark.isNotBlank()) {
                                Text(f.detailedRemark, style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                            }
                            if (!f.nextFollowUpDateTime.isNullOrBlank()) {
                                Text("Next: ${ReportCalculator.formatDateTime12Hr(f.nextFollowUpDateTime)}", style = MaterialTheme.typography.labelMedium, color = AccentAmber)
                            }
                        }
                        StatusBadge(
                            f.status,
                            when (f.status) {
                                "COMPLETED" -> StatusSuccess
                                "ESCALATED", "NOT_REACHABLE" -> StatusDanger
                                else -> StatusWarning
                            },
                            when (f.status) {
                                "COMPLETED" -> StatusSuccessBg
                                "ESCALATED", "NOT_REACHABLE" -> StatusDangerBg
                                else -> StatusWarningBg
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        if (f.status != "COMPLETED") {
                            OutlinedButton(
                                onClick = { viewModel.updateFollowUpStatus(f.id, "COMPLETED") },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentEmerald),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) { Text("Complete", style = MaterialTheme.typography.labelMedium) }
                        }
                        OutlinedButton(
                            onClick = { editingFollowUp = f },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentBlue),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(AppIcons.Edit, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Edit", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = { deleteFollowUpConfirm = f },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentRose),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(AppIcons.Trash, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Delete", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }

    if (showEntrySheet) {
        FollowUpEntryDialog(
            viewModel = viewModel,
            existingFollowUp = null,
            initialCspId = prefillCspId,
            initialPerson = prefillPerson,
            initialRole = prefillRole,
            initialPhone = prefillPhone,
            initialMethod = prefillMethod,
            onDismiss = { showEntrySheet = false }
        )
    }

    editingFollowUp?.let { existing ->
        FollowUpEntryDialog(
            viewModel = viewModel,
            existingFollowUp = existing,
            initialCspId = existing.cspId,
            initialPerson = existing.contactPersonName,
            initialRole = existing.contactRole,
            initialPhone = existing.contactNumber,
            initialMethod = existing.contactMethod,
            onDismiss = { editingFollowUp = null }
        )
    }

    deleteFollowUpConfirm?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteFollowUpConfirm = null },
            title = { Text("Delete Follow-up?") },
            text = { Text("Delete follow-up '${target.quickRemark}' for ${target.cspId}?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteFollowUp(target.id)
                        deleteFollowUpConfirm = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentRose,
                        contentColor = Color.White
                    )
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteFollowUpConfirm = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun FollowUpEntryDialog(
    viewModel: CspMonitorViewModel,
    existingFollowUp: FollowUpEntity? = null,
    initialCspId: String?,
    initialPerson: String?,
    initialRole: String?,
    initialPhone: String?,
    initialMethod: String?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val csps by viewModel.csps.collectAsState()
    val quickRemarks by viewModel.enabledQuickRemarks.collectAsState()
    val settings by viewModel.appSettings.collectAsState()

    val activeCsps = remember(csps) { csps.filter { it.csp.isActive } }
    var cspId by remember { mutableStateOf(existingFollowUp?.cspId ?: initialCspId ?: activeCsps.firstOrNull()?.csp?.cspId.orEmpty()) }
    val selectedCsp = activeCsps.firstOrNull { it.csp.cspId == cspId }

    var personName by remember { mutableStateOf(existingFollowUp?.contactPersonName ?: initialPerson ?: selectedCsp?.csp?.cspName.orEmpty()) }
    var personRole by remember { mutableStateOf(existingFollowUp?.contactRole ?: initialRole ?: "MAIN_KO") }
    var personPhone by remember { mutableStateOf(existingFollowUp?.contactNumber ?: initialPhone ?: selectedCsp?.csp?.mainKoContact.orEmpty()) }
    var method by remember { mutableStateOf(existingFollowUp?.contactMethod ?: initialMethod ?: "PHONE") }
    val matchingQuick = remember(existingFollowUp, quickRemarks) {
        existingFollowUp?.quickRemark?.takeIf { qr -> quickRemarks.any { it.label == qr } }
    }
    var selectedQuickRemark by remember {
        mutableStateOf<String?>(if (existingFollowUp == null) quickRemarks.firstOrNull()?.label ?: "Report Awaited" else matchingQuick)
    }
    var manualRemark by remember {
        mutableStateOf(
            when {
                existingFollowUp == null -> ""
                matchingQuick == null -> existingFollowUp.detailedRemark.ifBlank { existingFollowUp.quickRemark }
                else -> existingFollowUp.detailedRemark
            }
        )
    }
    var status by remember { mutableStateOf(existingFollowUp?.status ?: "PENDING") }
    val parsedNext = existingFollowUp?.nextFollowUpDateTime?.split(" ")
    var nextDate by remember { mutableStateOf(parsedNext?.getOrNull(0) ?: ReportCalculator.todayIso()) }
    var nextTime by remember { mutableStateOf(parsedNext?.getOrNull(1) ?: "18:30") }
    var scheduleNext by remember { mutableStateOf(existingFollowUp == null || !existingFollowUp.nextFollowUpDateTime.isNullOrBlank()) }

    LaunchedEffect(selectedCsp) {
        if (initialPerson.isNullOrBlank() && selectedCsp != null) {
            personName = selectedCsp.csp.cspName
            personRole = "MAIN_KO"
            personPhone = selectedCsp.csp.mainKoContact
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record Follow-up") },
        text = {
            Column(modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("CSP Point:", style = MaterialTheme.typography.labelLarge)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    activeCsps.forEach { cw ->
                        FilterChip(
                            selected = cspId == cw.csp.cspId,
                            onClick = {
                                cspId = cw.csp.cspId
                                personName = cw.csp.cspName
                                personRole = "MAIN_KO"
                                personPhone = cw.csp.mainKoContact
                            },
                            label = { Text("${cw.csp.cspId} • ${cw.csp.cspName}") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentAmberSoft,
                                selectedLabelColor = AccentAmber,
                                selectedLeadingIconColor = AccentAmber
                            )
                        )
                    }
                }

                if (selectedCsp != null) {
                    Text("Contact Person:", style = MaterialTheme.typography.labelLarge)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        selectedCsp.operators.filter { it.isActive }.forEach { op ->
                            FilterChip(
                                selected = personName == op.operatorName,
                                onClick = {
                                    personName = op.operatorName
                                    personRole = op.role
                                    personPhone = op.contactNumber
                                },
                                label = { Text("${op.operatorName} (${op.role})") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AccentAmberSoft,
                                    selectedLabelColor = AccentAmber,
                                    selectedLeadingIconColor = AccentAmber
                                )
                            )
                        }
                    }
                }

                Text("Method:", style = MaterialTheme.typography.labelLarge)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("PHONE", "WHATSAPP", "IN_PERSON", "OTHER").forEach { m ->
                        val (mAccent, mSoft) = when (m) {
                            "PHONE" -> AccentBlue to AccentBlueSoft
                            "WHATSAPP" -> AccentEmerald to AccentEmeraldSoft
                            else -> AccentAmber to AccentAmberSoft
                        }
                        FilterChip(
                            selected = method == m,
                            onClick = { method = m },
                            label = { Text(m) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = mSoft,
                                selectedLabelColor = mAccent,
                                selectedLeadingIconColor = mAccent
                            )
                        )
                    }
                }

                Text("Quick Remark:", style = MaterialTheme.typography.labelLarge)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    quickRemarks.forEach { qr ->
                        val isSel = selectedQuickRemark == qr.label
                        FilterChip(
                            selected = isSel,
                            onClick = {
                                selectedQuickRemark = if (isSel) null else qr.label
                                if (!isSel) manualRemark = ""
                            },
                            label = { Text(qr.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentAmberSoft,
                                selectedLabelColor = AccentAmber,
                                selectedLeadingIconColor = AccentAmber
                            )
                        )
                    }
                }

                OutlinedTextField(
                    value = manualRemark,
                    onValueChange = { text ->
                        manualRemark = text
                        selectedQuickRemark = null
                    },
                    label = { Text("Manual Remarks (deselects quick remark)") },
                    minLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (it.isFocused) selectedQuickRemark = null }
                )

                Text("Status:", style = MaterialTheme.typography.labelLarge)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("PENDING", "COMPLETED", "FOLLOW_UP_LATER", "NOT_REACHABLE", "ESCALATED").forEach { st ->
                        val (sAccent, sSoft) = when (st) {
                            "COMPLETED" -> AccentEmerald to AccentEmeraldSoft
                            "NOT_REACHABLE", "ESCALATED" -> AccentRose to AccentRoseSoft
                            else -> AccentAmber to AccentAmberSoft
                        }
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(st.replace("_", " ")) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = sSoft,
                                selectedLabelColor = sAccent,
                                selectedLeadingIconColor = sAccent
                            )
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = scheduleNext,
                        onCheckedChange = { scheduleNext = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = AccentAmber,
                            checkmarkColor = Color.White
                        )
                    )
                    Text("Schedule Next Follow-up", style = MaterialTheme.typography.bodySmall)
                }
                if (scheduleNext) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { showDatePicker(context, nextDate) { nextDate = it } },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentAmber),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(nextDate)
                        }
                        OutlinedButton(
                            onClick = { showTimePicker12Hr(context, nextTime) { nextTime = it } },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentAmber),
                            modifier = Modifier.weight(0.9f)
                        ) {
                            Text(ReportCalculator.formatTime12Hr(nextTime))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val nowDate = LocalDate.now().format(ReportCalculator.ISO_DATE)
                    val nowTime = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
                    val finalQuick = selectedQuickRemark ?: manualRemark.trim().ifBlank { "Manual Remark" }
                    val finalDetail = if (selectedQuickRemark != null) "" else manualRemark.trim()
                    viewModel.saveFollowUp(
                        FollowUpEntity(
                            id = existingFollowUp?.id ?: 0L,
                            cspId = cspId,
                            contactPersonName = personName,
                            contactRole = personRole,
                            contactNumber = personPhone,
                            contactMethod = method,
                            followUpDate = existingFollowUp?.followUpDate ?: nowDate,
                            followUpTime = existingFollowUp?.followUpTime ?: nowTime,
                            quickRemark = finalQuick,
                            detailedRemark = finalDetail,
                            status = status,
                            nextFollowUpDateTime = if (scheduleNext) "$nextDate $nextTime" else null,
                            recordedBy = existingFollowUp?.recordedBy ?: settings.operatorDisplayName,
                            createdAt = existingFollowUp?.createdAt ?: System.currentTimeMillis()
                        )
                    ) { onDismiss() }
                },
                enabled = cspId.isNotBlank() && (selectedQuickRemark != null || manualRemark.isNotBlank()),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentAmber,
                    contentColor = Color.White
                )
            ) { Text(if (existingFollowUp != null) "Update" else "Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
