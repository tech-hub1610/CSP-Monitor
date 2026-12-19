package com.cspmonitor.app.ui.screens

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.cspmonitor.app.CspMonitorApp
import com.cspmonitor.app.R
import com.cspmonitor.app.data.db.FollowUpEntity
import com.cspmonitor.app.data.repository.*
import com.cspmonitor.app.security.ServiceKey
import com.cspmonitor.app.ui.components.*
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.AuditViewModel
import com.cspmonitor.app.ui.viewmodel.CspMonitorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private enum class DirectoryFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    INACTIVE("Inactive"),
    SUBMITTED("Submitted"),
    PENDING("Pending"),
    PARTIAL("Partial"),
    LATE("Late"),
    FOLLOW_UP_REQUIRED("Follow-up Req"),
    TARGET_ACHIEVED("Target Hit"),
    TARGET_NOT_ACHIEVED("Target Missed")
}

private enum class DirectorySort(val label: String) {
    CSP_ID("CSP ID"),
    NAME("Name"),
    BRANCH("Branch"),
    REPORT_STATUS("Report Status"),
    TARGET_STATUS("Target Status")
}

@Composable
fun CspDirectoryScreen(
    viewModel: CspMonitorViewModel,
    onAddCsp: () -> Unit,
    onEditCsp: (String) -> Unit,
    onViewProfile: (String) -> Unit,
    onQuickReport: (String) -> Unit,
    onDetailedReport: (String) -> Unit,
    onAssignTarget: (String) -> Unit,
    onFollowUp: (cspId: String, person: String, role: String, phone: String, method: String) -> Unit,
    onOpenImport: () -> Unit
) {
    val snapshot by viewModel.dashboardSnapshot.collectAsState()
    val settings by viewModel.appSettings.collectAsState()
    val calledToday by viewModel.calledCspsToday.collectAsState()
    val app = LocalContext.current.applicationContext as CspMonitorApp
    val access = rememberServiceAccess(app)
    val searchQuery by viewModel.directorySearchQuery.collectAsState()
    val filterKey by viewModel.directoryFilter.collectAsState()
    val sortKey by viewModel.directorySort.collectAsState()
    val latestAuditDates by viewModel.latestAuditDates.collectAsState()

    val activeFilter = remember(filterKey) {
        runCatching { DirectoryFilter.valueOf(filterKey) }.getOrDefault(DirectoryFilter.ALL)
    }
    val sortBy = remember(sortKey) {
        runCatching { DirectorySort.valueOf(sortKey) }.getOrDefault(DirectorySort.CSP_ID)
    }
    val visibleFilters = remember(snapshot.hasAnyTargetSet) {
        if (snapshot.hasAnyTargetSet) {
            listOf(
                DirectoryFilter.ALL,
                DirectoryFilter.PENDING,
                DirectoryFilter.SUBMITTED,
                DirectoryFilter.ACTIVE,
                DirectoryFilter.INACTIVE,
                DirectoryFilter.TARGET_ACHIEVED,
                DirectoryFilter.TARGET_NOT_ACHIEVED
            )
        } else {
            listOf(
                DirectoryFilter.ALL,
                DirectoryFilter.PENDING,
                DirectoryFilter.SUBMITTED,
                DirectoryFilter.ACTIVE,
                DirectoryFilter.INACTIVE
            )
        }
    }

    var showSortMenu by remember { mutableStateOf(false) }

    val quickRemarks by viewModel.enabledQuickRemarks.collectAsState()
    val templates by viewModel.whatsAppTemplates.collectAsState()
    var sheetSummary by remember { mutableStateOf<CspDaySummary?>(null) }
    var contactDialog by remember { mutableStateOf<Pair<CspDaySummary, String>?>(null) }
    var followUpParams by remember { mutableStateOf<List<String>?>(null) }
    val reportDate = snapshot.selectedDate.ifBlank { ReportCalculator.todayIso() }
    val lastAudits by viewModel.repository.db.auditDao()
        .observeLastAuditPerCsp()
        .collectAsState(initial = emptyList())
    val lastAuditByCsp = remember(lastAudits) { lastAudits.associateBy { it.cspId } }

    val filteredList = remember(snapshot.cspSummaries, searchQuery, activeFilter, sortBy) {
        val q = searchQuery.trim().lowercase()
        snapshot.cspSummaries.filter { s ->
            val matchesQuery = q.isBlank() ||
                s.csp.cspId.lowercase().contains(q) ||
                s.csp.cspName.lowercase().contains(q) ||
                s.csp.branchName.lowercase().contains(q) ||
                s.csp.branchCode.lowercase().contains(q) ||
                s.csp.bcName.lowercase().contains(q) ||
                s.csp.mainKoContact.contains(q) ||
                s.operators.any { it.operatorName.lowercase().contains(q) || it.contactNumber.contains(q) }

            val matchesFilter = when (activeFilter) {
                DirectoryFilter.ALL -> true
                DirectoryFilter.ACTIVE -> s.csp.isActive
                DirectoryFilter.INACTIVE -> !s.csp.isActive
                DirectoryFilter.SUBMITTED -> s.reportStatus in setOf(
                    CspDailyReportStatus.SUBMITTED,
                    CspDailyReportStatus.PARTIAL,
                    CspDailyReportStatus.LATE,
                    CspDailyReportStatus.ZERO_REPORT
                )
                DirectoryFilter.PENDING -> s.reportStatus in setOf(
                    CspDailyReportStatus.PENDING,
                    CspDailyReportStatus.DRAFT,
                    CspDailyReportStatus.NOT_REPORTED
                )
                DirectoryFilter.PARTIAL -> s.reportStatus == CspDailyReportStatus.PARTIAL
                DirectoryFilter.LATE -> s.reportStatus == CspDailyReportStatus.LATE
                DirectoryFilter.FOLLOW_UP_REQUIRED -> s.hasPendingFollowUp
                DirectoryFilter.TARGET_ACHIEVED -> s.targetStatus == TargetStatus.ACHIEVED
                DirectoryFilter.TARGET_NOT_ACHIEVED -> s.targetStatus == TargetStatus.IN_PROGRESS || s.targetStatus == TargetStatus.NOT_ACHIEVED
            }
            matchesQuery && matchesFilter
        }.let { list ->
            when (sortBy) {
                DirectorySort.CSP_ID -> list.sortedBy { it.csp.cspId }
                DirectorySort.NAME -> list.sortedBy { it.csp.cspName.lowercase() }
                DirectorySort.BRANCH -> list.sortedBy { it.csp.branchName.lowercase() }
                DirectorySort.REPORT_STATUS -> list.sortedBy { it.reportStatus.ordinal }
                DirectorySort.TARGET_STATUS -> list.sortedBy { it.targetStatus.ordinal }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PageHeader(
            title = "CSPs",
            subtitle = "${filteredList.size} shown · ${snapshot.reportsPending} pending"
        ) {
            Box {
                IconButton(
                    onClick = { showSortMenu = true },
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = AccentIndigoSoft,
                        contentColor = AccentIndigo
                    )
                ) {
                    Icon(AppIcons.Sort, contentDescription = "Sort", modifier = Modifier.size(20.dp))
                }
                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                    DirectorySort.entries.forEach { s ->
                        DropdownMenuItem(
                            text = { Text("Sort by ${s.label}") },
                            onClick = { viewModel.setDirectorySort(s.name); showSortMenu = false },
                            trailingIcon = {
                                if (sortBy == s) Icon(AppIcons.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        )
                    }
                }
            }
            if (access.can(ServiceKey.CSP_IMPORT)) {
                IconButton(
                    onClick = onOpenImport,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = AccentCyanSoft,
                        contentColor = AccentCyan
                    )
                ) {
                    Icon(AppIcons.Upload, contentDescription = "Import CSV", modifier = Modifier.size(20.dp))
                }
            }
            if (access.can(ServiceKey.CSP_MANAGE)) {
                FilledTonalIconButton(
                    onClick = onAddCsp,
                    modifier = Modifier.size(38.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = AccentEmerald,
                        contentColor = Color.White
                    )
                ) {
                    Icon(AppIcons.Add, contentDescription = "Add CSP", modifier = Modifier.size(20.dp))
                }
            }
        }

        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            SmoothSearchBar(
                query = searchQuery,
                onQueryChange = { viewModel.setDirectorySearchQuery(it) },
                placeholder = "Search ID, name, phone or branch"
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                visibleFilters.forEach { filter ->
                    val (accent, soft) = when (filter) {
                        DirectoryFilter.ALL -> AccentBlue to AccentBlueSoft
                        DirectoryFilter.ACTIVE -> AccentEmerald to AccentEmeraldSoft
                        DirectoryFilter.INACTIVE -> StatusNeutral to StatusNeutralBg
                        DirectoryFilter.SUBMITTED -> AccentEmerald to AccentEmeraldSoft
                        DirectoryFilter.PENDING -> AccentAmber to AccentAmberSoft
                        DirectoryFilter.PARTIAL -> AccentAmber to AccentAmberSoft
                        DirectoryFilter.LATE -> AccentRose to AccentRoseSoft
                        DirectoryFilter.FOLLOW_UP_REQUIRED -> AccentAmber to AccentAmberSoft
                        DirectoryFilter.TARGET_ACHIEVED -> AccentViolet to AccentVioletSoft
                        DirectoryFilter.TARGET_NOT_ACHIEVED -> AccentRose to AccentRoseSoft
                    }
                    FilterChip(
                        selected = activeFilter == filter,
                        onClick = { viewModel.setDirectoryFilter(filter.name) },
                        label = { Text(filter.label, style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(8.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = soft,
                            selectedLabelColor = accent,
                            selectedLeadingIconColor = accent
                        )
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (filteredList.isEmpty()) {
                item {
                    BankingCard {
                        IllustratedEmptyState(
                            imageRes = R.drawable.empty_no_search_results,
                            title = "No CSPs found",
                            subtitle = if (access.can(ServiceKey.CSP_MANAGE)) "Add a CSP point or adjust your search and filters." else "Adjust your search and filters."
                        )
                    }
                }
            }
            items(filteredList, key = { it.csp.cspId }) { item ->
                val isReceived = item.reportStatus in setOf(
                    CspDailyReportStatus.SUBMITTED,
                    CspDailyReportStatus.PARTIAL,
                    CspDailyReportStatus.LATE,
                    CspDailyReportStatus.ZERO_REPORT
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onViewProfile(item.csp.cspId) }
                            .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                item.csp.cspName,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${item.csp.cspId} · ${item.csp.branchName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val lastAudit = lastAuditByCsp[item.csp.cspId]
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    "BC: ${item.csp.bcName.ifBlank { "—" }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AccentIndigo,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    if (lastAudit == null) "No audit yet"
                                    else "Last audit ${lastAudit.auditDate}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (lastAudit == null) SlateLight else AccentTeal,
                                    maxLines = 1
                                )
                            }
                            Spacer(Modifier.height(5.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                val dotColor = when {
                                    !item.csp.isActive -> SlateLight
                                    isReceived -> AccentEmerald
                                    item.reportStatus == CspDailyReportStatus.NOT_REPORTED -> StatusNeutral
                                    else -> AccentAmber
                                }
                                Box(
                                    modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor)
                                )
                                Text(
                                    text = when {
                                        !item.csp.isActive -> "Inactive"
                                        isReceived -> "Filed"
                                        item.reportStatus == CspDailyReportStatus.NOT_REPORTED -> "Not reported"
                                        else -> "Pending"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = when {
                                        !item.csp.isActive -> SlateMuted
                                        isReceived -> AccentEmerald
                                        item.reportStatus == CspDailyReportStatus.NOT_REPORTED -> StatusNeutral
                                        else -> AccentAmber
                                    }
                                )
                                if (snapshot.hasAnyTargetSet && item.targetStatus != TargetStatus.NO_TARGET) {
                                    Text("·", style = MaterialTheme.typography.labelMedium, color = SlateLight)
                                    Text(
                                        if (item.targetStatus == TargetStatus.ACHIEVED) "Target hit" else "Target open",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (item.targetStatus == TargetStatus.ACHIEVED) AccentViolet else SlateMuted
                                    )
                                }
                                calledToday[item.csp.cspId]?.let { callInfo ->
                                    Text("·", style = MaterialTheme.typography.labelMedium, color = SlateLight)
                                    Text(
                                        "Called (${ReportCalculator.formatTimestamp12Hr(callInfo.calledAt, "hh:mm a")})",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AccentBlue
                                    )
                                }
                            }
                            latestAuditDates[item.csp.cspId]?.let { lastDate ->
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "Last audit: $lastDate",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AccentViolet
                                )
                            }
                        }
                        CardContactAction(
                            icon = AppIcons.Phone,
                            label = "Call",
                            tint = AccentBlue,
                            soft = AccentBlueSoft,
                            onClick = { contactDialog = item to "CALL" }
                        )
                        Spacer(Modifier.width(4.dp))
                        CardContactAction(
                            icon = AppIcons.WhatsApp,
                            label = "WhatsApp",
                            tint = AccentEmerald,
                            soft = AccentEmeraldSoft,
                            onClick = { contactDialog = item to "WHATSAPP" }
                        )
                        if (item.csp.isActive && !isReceived) {
                            Spacer(Modifier.width(4.dp))
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = AccentEmeraldSoft
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clickable { sheetSummary = item }
                                        .padding(horizontal = 9.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "File",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AccentEmerald
                                    )
                                }
                            }
                        }
                        Icon(
                            AppIcons.ChevronRight,
                            contentDescription = null,
                            tint = SlateLight,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }

    sheetSummary?.let { item ->
        CspQuickReportSheet(
            summary = item,
            reportDate = reportDate,
            viewModel = viewModel,
            onDismiss = { sheetSummary = null },
            onOpenContact = { mode -> contactDialog = item to mode },
            onOpenFollowUp = {
                followUpParams = listOf(
                    item.csp.cspId,
                    item.csp.cspName,
                    item.csp.cspName,
                    "MAIN_KO",
                    item.csp.mainKoContact,
                    "PHONE"
                )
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
                followUpParams = listOf(summary.csp.cspId, summary.csp.cspName, person, role, phone, method)
            }
        )
    }

    followUpParams?.let { p ->
        FollowUpQuickOrManualModal(
            cspId = p[0],
            cspName = p[1],
            contactPersonName = p[2],
            contactRole = p[3],
            contactNumber = p[4],
            contactMethod = p[5],
            quickRemarks = quickRemarks,
            onDismiss = { followUpParams = null },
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
                ) { followUpParams = null }
            }
        )
    }
}

@Composable
private fun CardContactAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    soft: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(soft)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(16.dp))
    }
}

@Composable
fun CspFormScreen(
    viewModel: CspMonitorViewModel,
    editingCspId: String?,
    onBack: () -> Unit
) {
    val isEdit = !editingCspId.isNullOrBlank()
    val settings by viewModel.appSettings.collectAsState()
    val existing by produceState<com.cspmonitor.app.data.db.CspWithOperators?>(initialValue = null, editingCspId) {
        if (!editingCspId.isNullOrBlank()) {
            value = viewModel.repository.db.cspDao().getByIdWithOperators(editingCspId)
        }
    }

    var cspId by remember { mutableStateOf(editingCspId.orEmpty()) }
    var cspName by remember { mutableStateOf("") }
    var mainPhone by remember { mutableStateOf("") }
    var branchName by remember { mutableStateOf("") }
    var branchCode by remember { mutableStateOf("") }
    var subKoAssigned by remember { mutableStateOf(false) }
    val subKos = remember { mutableStateListOf<SubKoInput>() }
    var isActive by remember { mutableStateOf(true) }
    var remarks by remember { mutableStateOf("") }
    var bcName by remember { mutableStateOf("") }
    var initialized by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(isEdit, settings.auditBcName) {
        if (!isEdit && bcName.isBlank() && settings.auditBcName.isNotBlank()) {
            bcName = settings.auditBcName
        }
    }

    LaunchedEffect(existing) {
        if (isEdit && existing != null && !initialized) {
            val cw = existing!!
            cspId = cw.csp.cspId
            cspName = cw.csp.cspName
            mainPhone = cw.csp.mainKoContact
            branchName = cw.csp.branchName
            branchCode = cw.csp.branchCode
            subKoAssigned = cw.csp.subKoAssigned
            isActive = cw.csp.isActive
            remarks = cw.csp.remarks
            bcName = cw.csp.bcName
            subKos.clear()
            cw.operators.filter { it.role == "SUB_KO" && it.isActive }
                .sortedBy { it.slotIndex }
                .forEach { subKos.add(SubKoInput(it.operatorName, it.contactNumber)) }
            initialized = true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PageHeader(
            title = if (isEdit) "Edit CSP" else "Add CSP",
            subtitle = if (isEdit) cspId else "One CSP ID is one CSP point",
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BankingCard {
                Text("Core Identity (1 CSP ID = 1 CSP Point)", style = MaterialTheme.typography.titleSmall, color = EmeraldPrimary)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = cspId,
                    onValueChange = { if (!isEdit) cspId = it.uppercase() },
                    enabled = !isEdit,
                    label = { Text("Unique CSP ID *") },
                    placeholder = { Text("e.g. CSP1009") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = cspName,
                    onValueChange = { cspName = it },
                    label = { Text("CSP Name (Main KO / Owner) *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = mainPhone,
                    onValueChange = { if (it.length <= 13) mainPhone = it },
                    label = { Text("Main KO Contact Number *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = branchName,
                        onValueChange = { branchName = it },
                        label = { Text("Branch Name *") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f)
                    )
                    OutlinedTextField(
                        value = branchCode,
                        onValueChange = { branchCode = it.uppercase() },
                        label = { Text("Branch Code *") },
                        singleLine = true,
                        modifier = Modifier.weight(0.9f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("CSP Status", style = MaterialTheme.typography.titleSmall)
                        Text(if (isActive) "Active in daily monitoring" else "Inactive (preserved in history)", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                    }
                    CspSwitch(checked = isActive, onCheckedChange = { isActive = it })
                }
            }

            BankingCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Sub KO Assigned?", style = MaterialTheme.typography.titleSmall)
                        Text("Optional 1 to 5 Sub KOs associated with this CSP ID", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                    }
                    CspSwitch(
                        checked = subKoAssigned,
                        onCheckedChange = { checked ->
                            subKoAssigned = checked
                            if (checked && subKos.isEmpty()) {
                                subKos.add(SubKoInput("", ""))
                            }
                        }
                    )
                }

                if (subKoAssigned) {
                    Spacer(Modifier.height(10.dp))
                    subKos.forEachIndexed { idx, sub ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SurfaceNeutral,
                            border = BorderStroke(1.dp, SlateBorder),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Sub KO #${idx + 1}", style = MaterialTheme.typography.labelLarge, color = EmeraldPrimary)
                                    if (subKos.size > 1) {
                                        IconButton(onClick = { subKos.removeAt(idx) }, modifier = Modifier.size(28.dp)) {
                                            Icon(AppIcons.Trash, contentDescription = "Remove Sub KO", tint = AccentRose, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = sub.name,
                                    onValueChange = { subKos[idx] = sub.copy(name = it) },
                                    label = { Text("Sub KO Name *") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = sub.contact,
                                    onValueChange = { if (it.length <= 13) subKos[idx] = sub.copy(contact = it) },
                                    label = { Text("Sub KO Phone *") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                    if (subKos.size < 5) {
                        OutlinedButton(
                            onClick = { subKos.add(SubKoInput("", "")) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentIndigo),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(AppIcons.UserPlus, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Sub KO (${subKos.size}/5)")
                        }
                    }
                }
            }

            BankingCard {
                Text("Business correspondent", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Every CSP belongs to one BC. The name is shown on the CSP profile, directory, audit form and audit report.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = bcName,
                    onValueChange = { bcName = it },
                    label = { Text("BC name") },
                    placeholder = { Text("Business correspondent name") },
                    leadingIcon = {
                        Icon(AppIcons.Building, contentDescription = null, tint = AccentIndigo, modifier = Modifier.size(18.dp))
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            BankingCard {
                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("Remarks / Notes") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (errorMsg != null) {
                Text(errorMsg!!, color = StatusDanger, style = MaterialTheme.typography.bodySmall)
            }

            Button(
                onClick = {
                    viewModel.saveCsp(
                        isEdit = isEdit,
                        cspId = cspId,
                        cspName = cspName,
                        mainKoContact = mainPhone,
                        branchName = branchName,
                        branchCode = branchCode,
                        subKoAssigned = subKoAssigned,
                        subKos = subKos.toList(),
                        isActive = isActive,
                        remarks = remarks,
                        bcName = bcName
                    ) { res ->
                        res.onSuccess {
                            viewModel.emitMessage(if (isEdit) "CSP $cspId updated" else "CSP $cspId created")
                            onBack()
                        }.onFailure { err ->
                            errorMsg = err.message ?: "Validation failed"
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentEmerald,
                    contentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(AppIcons.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (isEdit) "Update CSP Point" else "Create CSP Point")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun CspProfileScreen(
    viewModel: CspMonitorViewModel,
    auditViewModel: AuditViewModel,
    cspId: String,
    onBack: () -> Unit,
    onEditCsp: (String) -> Unit,
    onQuickReport: (String) -> Unit,
    onDetailedReport: (String) -> Unit,
    onAssignTarget: (String) -> Unit,
    onFollowUp: (cspId: String, person: String, role: String, phone: String, method: String) -> Unit,
    onOpenAudit: (Long) -> Unit,
    onStartAudit: (Long) -> Unit = onOpenAudit,
    onOpenAuditReports: () -> Unit = {}
) {
    val cspWithOps by viewModel.repository.observeCsp(cspId).collectAsState(initial = null)
    val assignments by viewModel.repository.observeAssignmentHistory(cspId).collectAsState(initial = emptyList())
    val reports by viewModel.repository.observeReportsForCsp(cspId).collectAsState(initial = emptyList())
    val targets by viewModel.repository.observeTargetsForCsp(cspId).collectAsState(initial = emptyList())
    val followUps by viewModel.repository.observeFollowUpsForCsp(cspId).collectAsState(initial = emptyList())
    val params by viewModel.enabledParameters.collectAsState()
    val allCycles by viewModel.allCycles.collectAsState()
    val settings by viewModel.appSettings.collectAsState()
    val templates by viewModel.whatsAppTemplates.collectAsState()
    val app = LocalContext.current.applicationContext as CspMonitorApp
    val access = rememberServiceAccess(app)

    val snapshot by viewModel.dashboardSnapshot.collectAsState()
    val calledToday by viewModel.calledCspsToday.collectAsState()
    val callInfo = calledToday[cspId]
    val tabs = listOf("Overview", "Operators", "Reports", "Targets", "Follow-ups", "Audits")
    var selectedTab by remember { mutableIntStateOf(0) }
    var contactMode by remember { mutableStateOf<String?>(null) }
    var confirmDeactivate by remember { mutableStateOf(false) }
    var confirmDeleteCsp by remember { mutableStateOf(false) }
    var showReportModal by remember { mutableStateOf(false) }

    val cw = cspWithOps
    if (cw == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val csp = cw.csp
    val cyclesById = remember(allCycles) { allCycles.associateBy { it.id } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PageHeader(
            title = csp.cspName,
            subtitle = listOfNotNull(
                csp.cspId,
                csp.branchName,
                csp.mainKoContact,
                csp.bcName.takeIf { it.isNotBlank() }?.let { "BC: $it" }
            ).joinToString(" · "),
            onBack = onBack
        ) {
            IconButton(
                onClick = { contactMode = "CALL" },
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = AccentBlueSoft,
                    contentColor = AccentBlue
                )
            ) {
                Icon(AppIcons.Phone, contentDescription = "Call", modifier = Modifier.size(20.dp))
            }
            IconButton(
                onClick = { contactMode = "WHATSAPP" },
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = AccentEmeraldSoft,
                    contentColor = AccentEmerald
                )
            ) {
                Icon(AppIcons.WhatsApp, contentDescription = "WhatsApp", modifier = Modifier.size(20.dp))
            }
            if (access.can(ServiceKey.CSP_MANAGE)) {
                IconButton(
                    onClick = { onEditCsp(cspId) },
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = AccentIndigoSoft,
                        contentColor = AccentIndigo
                    )
                ) {
                    Icon(AppIcons.Edit, contentDescription = "Edit", modifier = Modifier.size(20.dp))
                }
            }
        }

        ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(title) },
                    selectedContentColor = AccentEmerald,
                    unselectedContentColor = SlateMuted
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (selectedTab) {
                0 -> { // Overview
                    item {
                        BankingCard {
                            Text("CSP Point Details", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            Text("CSP ID: ${csp.cspId}", style = MaterialTheme.typography.bodyMedium)
                            Text("Main KO: ${csp.cspName} (${csp.mainKoContact})", style = MaterialTheme.typography.bodyMedium)
                            Text("Branch: ${csp.branchName} [${csp.branchCode}]", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "BC name: ${csp.bcName.ifBlank { "Not set" }}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (csp.bcName.isBlank()) SlateMuted else MaterialTheme.colorScheme.onSurface
                            )
                            Text("Sub KOs Active: ${cw.operators.count { it.role == "SUB_KO" && it.isActive }} / 5", style = MaterialTheme.typography.bodyMedium)
                            if (callInfo != null) {
                                Spacer(Modifier.height(6.dp))
                                StatusBadge(
                                    "Called today · ${ReportCalculator.formatTimestamp12Hr(callInfo.calledAt, "hh:mm a")}",
                                    AccentBlue,
                                    AccentBlueSoft
                                )
                            }
                            if (csp.remarks.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text("Remarks: ${csp.remarks}", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { showReportModal = true },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AccentEmerald,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Report Entry")
                                }
                                if (access.can(ServiceKey.TARGETS)) {
                                    OutlinedButton(
                                        onClick = { onAssignTarget(cspId) },
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentViolet),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Assign Target")
                                    }
                                }
                            }
                            if (access.can(ServiceKey.CSP_MANAGE)) {
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = { onEditCsp(cspId) },
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentBlue),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(AppIcons.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Edit CSP")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            if (csp.isActive) confirmDeactivate = true
                                            else viewModel.toggleCspActive(cspId, true)
                                        },
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = if (csp.isActive) AccentAmber else AccentEmerald
                                        ),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(if (csp.isActive) "Deactivate" else "Reactivate")
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = { confirmDeleteCsp = true },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentRose),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(AppIcons.Trash, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Delete CSP Permanently")
                                }
                            }
                        }
                    }
                }

                1 -> { // Operators & Management
                    item {
                        SectionHeader(
                            title = "Current Operators",
                            subtitle = "Main KO + 0–5 Sub KOs",
                            actionLabel = if (access.can(ServiceKey.CSP_MANAGE)) "Manage" else null,
                            onAction = if (access.can(ServiceKey.CSP_MANAGE)) ({ onEditCsp(cspId) }) else null
                        )
                    }
                    items(cw.operators.sortedBy { it.slotIndex }) { op ->
                        BankingCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(op.operatorName, style = MaterialTheme.typography.titleMedium)
                                    Text("${op.role} (Slot ${op.slotIndex}) • ${op.contactNumber}", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                                }
                                StatusBadge(
                                    if (op.isActive) "Active" else "Inactive",
                                    if (op.isActive) StatusSuccess else StatusNeutral,
                                    if (op.isActive) StatusSuccessBg else StatusNeutralBg
                                )
                            }
                        }
                    }
                    item {
                        SectionHeader("Operator Assignment History", "Preserved audit trail across operator changes")
                    }
                    if (assignments.isEmpty()) {
                        item {
                            BankingCard {
                                IllustratedEmptyState(
                                    imageRes = R.drawable.empty_no_audit,
                                    title = "No assignment history",
                                    subtitle = "Operator changes will be preserved here as an audit trail."
                                )
                            }
                        }
                    }
                    items(assignments) { a ->
                        BankingCard {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${a.operatorName} (${a.role})", style = MaterialTheme.typography.titleSmall)
                                StatusBadge(a.action, EmeraldPrimary, MintSurface)
                            }
                            Text("Phone: ${a.contactNumber} • ${ReportCalculator.formatTimestamp12Hr(a.recordedAt)}", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                            if (a.remarks.isNotBlank()) Text(a.remarks, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                2 -> { // Reports
                    if (reports.isEmpty()) {
                        item {
                            BankingCard {
                                IllustratedEmptyState(
                                    imageRes = R.drawable.empty_no_reports,
                                    title = "No reports yet",
                                    subtitle = "Reports submitted for $cspId will appear here."
                                )
                            }
                        }
                    }
                    items(reports) { rw ->
                        val total = rw.values.sumOf { it.value }
                        BankingCard {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${rw.report.reportDate} • ${rw.report.cycleLabel}", style = MaterialTheme.typography.titleSmall)
                                StatusBadge(rw.report.status, EmeraldPrimary, MintSurface)
                            }
                            Text("Total: $total • Attributed: ${rw.report.attributedOperatorName} (${rw.report.attributedRole})", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                            if (rw.report.remarks.isNotBlank()) Text(rw.report.remarks, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                3 -> { // Targets
                    if (targets.isEmpty()) {
                        item {
                            BankingCard {
                                IllustratedEmptyState(
                                    imageRes = R.drawable.empty_no_targets,
                                    title = "No targets yet",
                                    subtitle = "Targets assigned to $cspId will appear here."
                                )
                            }
                        }
                    }
                    items(targets) { tw ->
                        BankingCard {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${tw.target.targetDate} (${tw.target.periodType})", style = MaterialTheme.typography.titleSmall)
                                Text("Sum: ${tw.values.sumOf { it.targetValue }}", style = MaterialTheme.typography.labelLarge, color = AccentViolet)
                            }
                            Text("By: ${tw.target.assignedBy} • ${tw.target.assignmentType}", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                        }
                    }
                }

                4 -> { // Follow-ups
                    item {
                        Button(
                            onClick = { onFollowUp(cspId, csp.cspName, "MAIN_KO", csp.mainKoContact, "PHONE") },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentAmber,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Log New Follow-up")
                        }
                    }
                    if (followUps.isEmpty()) {
                        item {
                            BankingCard {
                                IllustratedEmptyState(
                                    imageRes = R.drawable.empty_call_history,
                                    title = "No follow-up history",
                                    subtitle = "Calls, WhatsApp and in-person follow-ups for $cspId will appear here."
                                )
                            }
                        }
                    }
                    items(followUps) { f ->
                        BankingCard {                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${f.followUpDate} ${f.followUpTime} • ${f.contactMethod}", style = MaterialTheme.typography.titleSmall)
                                val (statusFg, statusBg) = when (f.status) {
                                    "COMPLETED" -> AccentEmerald to AccentEmeraldSoft
                                    "ESCALATED", "NOT_REACHABLE" -> AccentRose to AccentRoseSoft
                                    else -> AccentAmber to AccentAmberSoft
                                }
                                StatusBadge(f.status, statusFg, statusBg)
                            }
                            Text("${f.quickRemark} (${f.contactPersonName})", style = MaterialTheme.typography.bodyMedium)
                            if (f.detailedRemark.isNotBlank()) Text(f.detailedRemark, style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                        }
                    }
                }

                5 -> { // CSP audits
                    item {
                        CspAuditSection(
                            auditViewModel = auditViewModel,
                            cspId = cspId,
                            onOpenAudit = onOpenAudit,
                            onStartAudit = onStartAudit,
                            onOpenReports = onOpenAuditReports
                        )
                    }
                }
            }
        }
    }

    if (showReportModal) {
        val summary = snapshot.cspSummaries.firstOrNull { it.csp.cspId == cspId }
            ?: CspDaySummary(
                csp = csp,
                operators = cw.operators,
                reportStatus = CspDailyReportStatus.PENDING,
                targetStatus = TargetStatus.NO_TARGET,
                parameterValues = emptyMap(),
                targetValues = emptyMap(),
                totalAchieved = 0,
                totalTarget = 0,
                reportsOnDate = emptyList(),
                hasPendingFollowUp = false
            )
        IndividualReportEntryDialog(
            viewModel = viewModel,
            cspSummary = summary,
            onDismiss = { showReportModal = false }
        )
    }

    if (confirmDeactivate) {
        AlertDialog(
            onDismissRequest = { confirmDeactivate = false },
            title = { Text("Deactivate ${csp.cspId}?") },
            text = { Text("Deactivating preserves all historical reports, targets, follow-ups, and operator assignments. You can reactivate anytime.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.toggleCspActive(cspId, false)
                        confirmDeactivate = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentAmber,
                        contentColor = Color.White
                    )
                ) { Text("Deactivate") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeactivate = false }) { Text("Cancel") }
            }
        )
    }

    if (confirmDeleteCsp) {
        AlertDialog(
            onDismissRequest = { confirmDeleteCsp = false },
            properties = DialogProperties(decorFitsSystemWindows = true),
            title = { Text("Delete ${csp.cspId}?") },
            text = { Text("Permanently delete ${csp.cspName} (${csp.cspId}) and all linked reports, targets, and follow-ups?") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDeleteCsp = false
                        viewModel.deleteCsp(cspId) { onBack() }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentRose,
                        contentColor = Color.White
                    )
                ) { Text("Delete Permanently") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteCsp = false }) { Text("Cancel") }
            }
        )
    }

    contactMode?.let { mode ->
        ContactAndWhatsAppDialog(
            csp = csp,
            operators = cw.operators,
            templates = templates,
            initialMode = mode,
            selectedDate = ReportCalculator.todayIso(),
            deadlineTime = settings.finalDeadlineTime,
            pendingTargetSummary = "-",
            onDismiss = { contactMode = null },
            onCallInitiated = { opName, phone ->
                viewModel.markCspCalled(csp.cspId, opName, phone)
            },
            onPromptFollowUp = { name, role, phone, method ->
                onFollowUp(csp.cspId, name, role, phone, method)
            }
        )
    }
}

@Composable
fun CspCsvImportScreen(
    viewModel: CspMonitorViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val csps by viewModel.csps.collectAsState()
    var preview by remember { mutableStateOf<ImportPreviewResult?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                importError = null
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            stream.bufferedReader(Charsets.UTF_8).readText()
                        } ?: error("Could not open selected file.")
                    }
                }
                res.onSuccess { text ->
                    val existingIds = csps.map { it.csp.cspId }.toSet()
                    preview = CspImportParser.parseCsv(text, existingIds)
                }.onFailure { err ->
                    importError = "Failed to read CSV file: ${err.message}"
                    viewModel.emitMessage(importError!!)
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PageHeader(
            title = "Import CSPs",
            subtitle = "Add many CSP points from a CSV file",
            onBack = onBack
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BankingCard {
                Text("Expected CSV Columns", style = MaterialTheme.typography.titleSmall, color = AccentCyan)
                Spacer(Modifier.height(4.dp))
                Text(
                    "CSP ID, CSP Name, Main KO Contact, Branch, Branch Code, Sub KO 1 Name, Sub KO 1 Contact ... up to Sub KO 5",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            try {
                                launcher.launch(arrayOf("*/*"))
                            } catch (_: ActivityNotFoundException) {
                                importError = "No file picker app found on this device."
                            } catch (t: Throwable) {
                                importError = "Cannot open file picker: ${t.message}"
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentCyan,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(AppIcons.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Select CSV File")
                    }
                    OutlinedButton(
                        onClick = {
                            val sample = """
                                CSP ID,CSP Name,Main KO Contact,Branch,Branch Code,Sub KO 1 Name,Sub KO 1 Contact
                                CSP2001,Ramesh Verma,9811223344,Lucknow Main,BR001,Arjun Verma,9811223345
                                CSP2002,Sita Devi,9811223346,Barabanki,BR002,,
                            """.trimIndent()
                            preview = CspImportParser.parseCsv(sample, csps.map { it.csp.cspId }.toSet())
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentCyan),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Test Sample CSV")
                    }
                }
            }

            if (importError != null) {
                BankingCard(containerColor = StatusDangerBg, borderColor = StatusDanger) {
                    Text(importError!!, style = MaterialTheme.typography.bodySmall, color = StatusDanger)
                }
            }

            preview?.let { p ->
                BankingCard {
                    Text("Import Preview", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusBadge("Valid: ${p.validRows.size}", StatusSuccess, StatusSuccessBg)
                        StatusBadge("Invalid: ${p.invalidRows.size}", StatusDanger, StatusDangerBg)
                        StatusBadge("Warnings: ${p.warnings.size}", StatusWarning, StatusWarningBg)
                    }
                    if (p.warnings.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        p.warnings.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = StatusWarning) }
                    }
                    if (p.invalidRows.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("Invalid Records:", style = MaterialTheme.typography.labelLarge, color = StatusDanger)
                        p.invalidRows.take(10).forEach { inv ->
                            Text("Row ${inv.rowNumber}: ${inv.reason}", style = MaterialTheme.typography.bodySmall, color = StatusDanger)
                        }
                    }
                    if (p.validRows.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("Valid Records Ready:", style = MaterialTheme.typography.labelLarge, color = StatusSuccess)
                        p.validRows.take(10).forEach { r ->
                            Text("${r.cspId} • ${r.cspName} (${r.branchCode}) • ${r.subKos.size} Sub KOs", style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = {
                                viewModel.importCsps(p.validRows) { onBack() }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentCyan,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Confirm Import (${p.validRows.size} CSPs)")
                        }
                    }
                }
            }
        }
    }
}
