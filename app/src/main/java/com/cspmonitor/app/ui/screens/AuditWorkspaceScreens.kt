package com.cspmonitor.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cspmonitor.app.audit.*
import com.cspmonitor.app.data.db.AuditEntity
import com.cspmonitor.app.data.repository.AuditCreateResult
import com.cspmonitor.app.data.repository.AuditSaveResult
import com.cspmonitor.app.ui.components.BankingCard
import com.cspmonitor.app.ui.components.PageHeader
import com.cspmonitor.app.ui.components.StatusBadge
import com.cspmonitor.app.ui.components.showDatePicker
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.AuditViewModel
import java.time.LocalDate

@Composable
fun AuditWorkspaceScreen(
    auditViewModel: AuditViewModel,
    onBack: () -> Unit,
    onNewAudit: () -> Unit,
    onOpenAudit: (Long) -> Unit,
    onOpenReports: () -> Unit = {},
    onOpenFindings: () -> Unit = {},
    showReports: Boolean = true
) {
    val audits by auditViewModel.audits.collectAsState()
    val drafts by auditViewModel.drafts.collectAsState()
    val submitted by auditViewModel.submitted.collectAsState()
    val summary by auditViewModel.summary.collectAsState()
    val findings by auditViewModel.findings.collectAsState()
    val syncStatus by auditViewModel.syncStatus.collectAsState()
    val activeFindings = findings.count {
        it.status == AuditFindingStatus.OPEN || it.status == AuditFindingStatus.IN_PROGRESS
    }
    var filter by rememberSaveable { mutableStateOf("DRAFTS") }
    var pendingDelete by remember { mutableStateOf<AuditEntity?>(null) }
    LaunchedEffect(Unit) { auditViewModel.syncWithDatabase() }
    AuditMessages(auditViewModel)

    val visible = when (filter) {
        "DRAFTS" -> drafts
        "SUBMITTED" -> submitted
        else -> audits
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PageHeader(
            title = "CSP audits",
            subtitle = "CSP visit audits, drafts and history",
            onBack = onBack
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                AuditWorkspaceHero(
                    total = summary.total,
                    drafts = summary.drafts,
                    submitted = summary.submitted,
                    highRisk = summary.highRisk,
                    activeFindings = activeFindings,
                    onNewAudit = onNewAudit
                )
            }
            item {
                val hasError = !syncStatus.syncing && !syncStatus.lastError.isNullOrBlank()
                BankingCard(
                    containerColor = when {
                        hasError -> StatusDangerBg
                        syncStatus.syncing -> AccentBlueSoft
                        else -> MintSurface
                    },
                    borderColor = when {
                        hasError -> StatusDanger
                        syncStatus.syncing -> AccentBlue
                        else -> AccentEmerald.copy(alpha = 0.45f)
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (syncStatus.syncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = AccentBlue
                            )
                        } else {
                            Icon(
                                if (hasError) AppIcons.AlertCircle else AppIcons.CheckCircle,
                                contentDescription = null,
                                tint = if (hasError) StatusDanger else EmeraldPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                when {
                                    syncStatus.syncing -> "Syncing audits with database…"
                                    hasError -> "Database sync paused"
                                    syncStatus.lastSyncedAt > 0L -> "Audits synced with database"
                                    else -> "Ready to sync with database"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    hasError -> StatusDanger
                                    syncStatus.syncing -> AccentBlue
                                    else -> EmeraldPrimary
                                }
                            )
                            if (hasError) {
                                Text(
                                    syncStatus.lastError.orEmpty(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StatusDanger
                                )
                            }
                        }
                        if (!syncStatus.syncing) {
                            TextButton(onClick = { auditViewModel.syncWithDatabase() }) {
                                Text(if (hasError) "Retry" else "Sync now")
                            }
                        }
                    }
                }
            }
            item {
                BankingCard(
                    onClick = onOpenFindings,
                    containerColor = AccentRoseSoft,
                    borderColor = AccentRose
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(AppIcons.AlertTriangle, contentDescription = null, tint = AccentRose, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Findings & corrective actions", style = MaterialTheme.typography.titleSmall, color = AccentRose)
                            Text(
                                if (activeFindings == 0) "No active findings across CSP audits"
                                else "$activeFindings active finding(s) needing follow-up",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                        }
                        Icon(AppIcons.ChevronRight, contentDescription = null, tint = AccentRose, modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (showReports) {
                item {
                    BankingCard(
                        onClick = onOpenReports,
                        containerColor = AccentBlueSoft,
                        borderColor = AccentBlue
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(AppIcons.BarChart, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Audit reports & document expiry", style = MaterialTheme.typography.titleSmall, color = AccentBlue)
                                Text(
                                    "Download CSP-wise audit PDFs and track Main KO / Sub KO document dates",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateMuted
                                )
                            }
                            Icon(AppIcons.ChevronRight, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            item {
                BankingCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Audit summary", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${summary.total} total · ${summary.drafts} draft · ${summary.submitted} submitted",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                        }
                        AuditRiskChip(
                            if (summary.highRisk > 0) AuditRiskStatus.HIGH
                            else if (summary.mediumRisk > 0) AuditRiskStatus.MEDIUM
                            else AuditRiskStatus.LOW
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusBadge("High ${summary.highRisk}", StatusDanger, StatusDangerBg)
                        StatusBadge("Medium ${summary.mediumRisk}", StatusWarning, StatusWarningBg)
                        StatusBadge("Low ${summary.lowRisk}", StatusSuccess, StatusSuccessBg)
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        Triple("DRAFTS", "Drafts", drafts.size),
                        Triple("SUBMITTED", "Submitted", submitted.size),
                        Triple("HISTORY", "History", audits.size)
                    ).forEach { (key, label, count) ->
                        FilterChip(
                            selected = filter == key,
                            onClick = { filter = key },
                            label = { Text("$label · $count") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = when (key) {
                                    "DRAFTS" -> AccentAmberSoft
                                    "SUBMITTED" -> AccentBlueSoft
                                    else -> AccentVioletSoft
                                },
                                selectedLabelColor = when (key) {
                                    "DRAFTS" -> AccentAmber
                                    "SUBMITTED" -> AccentBlue
                                    else -> AccentViolet
                                }
                            )
                        )
                    }
                }
            }
            if (visible.isEmpty()) {
                item {
                    AuditEmptyState(
                        title = when (filter) {
                            "DRAFTS" -> "No draft audits"
                            "SUBMITTED" -> "No submitted audits"
                            else -> "No audit history yet"
                        },
                        subtitle = "Start a new audit from the CSP directory or the button above."
                    )
                }
            }
            items(visible, key = { it.id }) { audit ->
                AuditListCard(
                    audit = audit,
                    onOpen = { onOpenAudit(audit.id) },
                    onDelete = if (audit.status == AuditStatus.DRAFT || auditViewModel.isAdmin) {
                        ({ pendingDelete = audit })
                    } else null
                )
            }
        }
    }

    pendingDelete?.let { audit ->
        val isDraft = audit.status == AuditStatus.DRAFT
        AuditColorDialog(
            title = if (isDraft) "Delete draft ${audit.auditCode}?" else "Delete ${audit.auditCode}?",
            accent = StatusDanger,
            soft = StatusDangerBg,
            icon = AppIcons.Trash,
            onDismissRequest = { pendingDelete = null },
            confirmLabel = if (isDraft) "Delete draft" else "Delete audit",
            confirmColor = StatusDanger,
            onConfirm = {
                pendingDelete = null
                if (isDraft) {
                    auditViewModel.deleteDraft(audit.id) { }
                } else {
                    auditViewModel.adminDeleteAudit(audit.id) { }
                }
            }
        ) {
            Text(
                if (isDraft) {
                    "The draft and its unsent section data will be removed. Submitted audits are never deleted."
                } else {
                    "This removes the submitted audit with its sections and evidence metadata. The deletion is recorded in the activity log."
                },
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun AuditWorkspaceHero(
    total: Int,
    drafts: Int,
    submitted: Int,
    highRisk: Int,
    activeFindings: Int,
    onNewAudit: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(26.dp))
            .background(
                Brush.linearGradient(
                    listOf(EmeraldDeep, EmeraldPrimary, AccentTeal)
                )
            )
            .padding(20.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    AppIcons.ShieldCheck,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "CSP AUDIT WORKSPACE",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.78f),
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Visit, verify and report — CSP by CSP",
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HeroStat("Drafts", drafts.toString(), AccentAmber)
                HeroStat("Submitted", submitted.toString(), AccentBlue)
                HeroStat("High risk", highRisk.toString(), AccentRose)
            }
            if (activeFindings > 0) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        AppIcons.AlertTriangle,
                        contentDescription = null,
                        tint = Color(0xFFFFD166),
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "$activeFindings active finding(s) need follow-up",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onNewAudit,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = EmeraldDeep
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Start new CSP audit", fontWeight = FontWeight.SemiBold)
            }
            if (total > 0) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "$total audit(s) recorded · ${submitted} submitted",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f)
                )
            }
        }
    }
}

@Composable
private fun HeroStat(label: String, value: String, accent: Color) {
    Row(
        modifier = Modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.13f))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(accent)
        )
        Spacer(Modifier.width(6.dp))
        Column {
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.72f)
            )
        }
    }
}

@Composable
private fun AuditListCard(
    audit: AuditEntity,
    onOpen: () -> Unit,
    onDelete: (() -> Unit)?
) {
    BankingCard(onClick = onOpen) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(audit.auditCode, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "${audit.cspId} · ${audit.auditDate} · ${audit.inspectorName.ifBlank { "Supervisor" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    AuditStatusChip(audit.status)
                    AuditRiskChip(audit.riskStatus)
                }
                Text("${audit.completionPercent}% complete", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
            }
        }
        if (onDelete != null) {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDelete) {
                    Icon(AppIcons.Trash, contentDescription = null, tint = StatusDanger, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Delete draft", color = StatusDanger, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
fun AuditCspSelectionScreen(
    auditViewModel: AuditViewModel,
    onBack: () -> Unit,
    onDraftReady: (Long) -> Unit
) {
    val csps by auditViewModel.csps.collectAsState()
    val drafts by auditViewModel.drafts.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var auditDate by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var startingCspId by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    AuditMessages(auditViewModel)

    val filtered = csps.filter { item ->
        query.isBlank() ||
            item.csp.cspId.contains(query, ignoreCase = true) ||
            item.csp.cspName.contains(query, ignoreCase = true) ||
            item.csp.branchName.contains(query, ignoreCase = true)
    }
    val draftCspIds = drafts.map { it.cspId }.toSet()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PageHeader(
            title = "Select CSP",
            subtitle = "Start or resume a CSP audit",
            onBack = onBack
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search CSP, owner or branch") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                )
            }
            item {
                BankingCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Audit date", style = MaterialTheme.typography.labelMedium, color = SlateMuted)
                            Text(auditDate, style = MaterialTheme.typography.titleSmall)
                        }
                        TextButton(onClick = {
                            showDatePicker(context, auditDate) { auditDate = it }
                        }) {
                            Icon(AppIcons.Calendar, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Change")
                        }
                    }
                }
            }
            if (filtered.isEmpty()) {
                item { AuditEmptyState("No CSP found", "Only active CSPs visible to your account can be audited.") }
            }
            items(filtered, key = { it.csp.cspId }) { item ->
                val hasDraft = item.csp.cspId in draftCspIds
                BankingCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.csp.cspName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${item.csp.cspId} · ${item.csp.branchName} [${item.csp.branchCode}]",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                            Text(
                                "${item.operators.count { it.role == AuditRoles.SUB_KO && it.isActive }} active Sub KO(s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted
                            )
                        }
                        Button(
                            enabled = startingCspId == null,
                            onClick = {
                                if (startingCspId != null) return@Button
                                startingCspId = item.csp.cspId
                                auditViewModel.createDraft(item.csp.cspId, auditDate) { result ->
                                    when (result) {
                                        is AuditCreateResult.Created -> onDraftReady(result.auditId)
                                        is AuditCreateResult.Existing -> onDraftReady(result.auditId)
                                        is AuditCreateResult.Error -> startingCspId = null
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (hasDraft) AccentAmber else EmeraldPrimary,
                                contentColor = Color.White
                            )
                        ) {
                            Text(if (hasDraft) "Resume" else "Start")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CspAuditSection(
    auditViewModel: AuditViewModel,
    cspId: String,
    onOpenAudit: (Long) -> Unit,
    onStartAudit: (Long) -> Unit = onOpenAudit,
    onOpenReports: () -> Unit = {}
) {
    val auditFlow = remember(cspId) { auditViewModel.observeAuditsForCsp(cspId) }
    val audits by auditFlow.collectAsState(initial = emptyList())
    val expiringDocuments by auditViewModel.expiringDocuments.collectAsState()
    val cspExpiring = expiringDocuments.filter { it.cspId == cspId }
    val expiredCount = cspExpiring.count { it.state == AuditDocumentState.EXPIRED }
    val dueSoonCount = cspExpiring.count { it.state == AuditDocumentState.DUE_SOON }
    val draft = audits.firstOrNull { it.status == AuditStatus.DRAFT }
    val submitted = audits.filter { it.status == AuditStatus.SUBMITTED }
    val latest = audits.firstOrNull()
    var starting by remember { mutableStateOf(false) }
    AuditMessages(auditViewModel)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BankingCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("CSP audit", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (latest == null) "No audit recorded for this CSP"
                        else "${audits.size} audit(s) · latest ${AuditStatus.label(latest.status).lowercase()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted
                    )
                    if (submitted.isNotEmpty()) {
                        Text(
                            "Last submitted: ${submitted.first().auditDate} · ${AuditRiskStatus.label(submitted.first().riskStatus)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                }
                if (draft != null) {
                    AuditStatusChip(AuditStatus.DRAFT)
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                enabled = !starting,
                onClick = {
                    if (draft != null) {
                        onStartAudit(draft.id)
                        return@Button
                    }
                    starting = true
                    auditViewModel.createDraft(cspId, LocalDate.now().toString()) { result ->
                        starting = false
                        when (result) {
                            is AuditCreateResult.Created -> onStartAudit(result.auditId)
                            is AuditCreateResult.Existing -> onStartAudit(result.auditId)
                            is AuditCreateResult.Error -> Unit
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (draft != null) AccentAmber else EmeraldPrimary,
                    contentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(AppIcons.ShieldCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (draft != null) "Resume draft ${draft.auditCode}" else "Start CSP audit")
            }
            if (latest != null) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onOpenReports,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reports & document expiry")
                    if (expiredCount > 0 || dueSoonCount > 0) {
                        Spacer(Modifier.width(6.dp))
                        StatusBadge(
                            "${expiredCount + dueSoonCount} due",
                            if (expiredCount > 0) StatusDanger else StatusWarning,
                            if (expiredCount > 0) StatusDangerBg else StatusWarningBg
                        )
                    }
                }
                if (cspExpiring.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        cspExpiring.take(3).joinToString(" · ") {
                            "${it.documentName}: ${it.expiryDate}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (expiredCount > 0) StatusDanger else SlateMuted
                    )
                }
            }
        }

        if (audits.isEmpty()) {
            AuditEmptyState(
                "No audit history",
                "Create the first audit for this CSP point. Drafts and submissions will appear here."
            )
        } else {
            audits.take(5).forEach { audit ->
                BankingCard(onClick = { onOpenAudit(audit.id) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(audit.auditCode, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${audit.auditDate} · ${audit.inspectorName.ifBlank { "Supervisor" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                            Text("${audit.completionPercent}% complete", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            AuditStatusChip(audit.status)
                            Spacer(Modifier.height(3.dp))
                            AuditRiskChip(audit.riskStatus)
                        }
                    }
                }
            }
        }
    }
}
