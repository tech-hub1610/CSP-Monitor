package com.cspmonitor.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cspmonitor.app.audit.*
import com.cspmonitor.app.data.db.AuditFindingActionEntity
import com.cspmonitor.app.data.db.AuditFindingEntity
import com.cspmonitor.app.ui.components.BankingCard
import com.cspmonitor.app.ui.components.PageHeader
import com.cspmonitor.app.ui.components.StatusBadge
import com.cspmonitor.app.ui.components.showDatePicker
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.AuditViewModel
import java.time.LocalDate

@Composable
fun AuditFindingsScreen(
    auditViewModel: AuditViewModel,
    onBack: () -> Unit,
    onOpenAudit: (Long) -> Unit
) {
    val findings by auditViewModel.findings.collectAsState()
    val allActions by auditViewModel.findingActions.collectAsState()
    AuditMessages(auditViewModel)
    var filter by rememberSaveable { mutableStateOf("ALL") }
    var selected by remember { mutableStateOf<AuditFindingEntity?>(null) }

    val visible = when (filter) {
        "OPEN" -> findings.filter { it.status == AuditFindingStatus.OPEN }
        "IN_PROGRESS" -> findings.filter { it.status == AuditFindingStatus.IN_PROGRESS }
        "RESOLVED" -> findings.filter { it.status == AuditFindingStatus.RESOLVED }
        "CLOSED" -> findings.filter { it.status == AuditFindingStatus.CLOSED }
        "ACTIVE" -> findings.filter {
            it.status == AuditFindingStatus.OPEN || it.status == AuditFindingStatus.IN_PROGRESS
        }
        else -> findings
    }
    val openCount = findings.count { it.status == AuditFindingStatus.OPEN }
    val activeCount = findings.count {
        it.status == AuditFindingStatus.OPEN || it.status == AuditFindingStatus.IN_PROGRESS
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "Findings",
            subtitle = "Corrective actions across CSP audits",
            onBack = onBack
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                BankingCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Finding summary", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${findings.size} total · $openCount open · $activeCount active",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                        }
                        StatusBadge(
                            if (activeCount > 0) "$activeCount due" else "Clear",
                            if (activeCount > 0) StatusWarning else StatusSuccess,
                            if (activeCount > 0) StatusWarningBg else StatusSuccessBg
                        )
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "ALL" to "All",
                        "OPEN" to "Open",
                        "IN_PROGRESS" to "In progress",
                        "RESOLVED" to "Resolved",
                        "CLOSED" to "Closed",
                        "ACTIVE" to "Active"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = filter == key,
                            onClick = { filter = key },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
            if (visible.isEmpty()) {
                item {
                    AuditEmptyState(
                        "No findings",
                        "Raise a finding from a submitted audit to start a corrective follow-up."
                    )
                }
            }
            items(visible, key = { it.id }) { finding ->
                BankingCard(onClick = { selected = finding }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                finding.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${finding.cspId} · ${finding.findingCode}",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            AuditFindingStatusChip(finding.status)
                            Spacer(Modifier.height(3.dp))
                            AuditFindingSeverityChip(finding.severity)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Assigned: ${finding.assignedTo.ifBlank { "Unassigned" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                        Text(
                            "Due: ${finding.dueDate.ifBlank { "—" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (finding.status in AuditFindingStatus.closing) SlateMuted else AccentAmber
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { selected = finding },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(AppIcons.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Update", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = { onOpenAudit(finding.auditId) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(AppIcons.ShieldCheck, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Audit", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }

    selected?.let { finding ->
        AuditFindingUpdateDialog(
            finding = finding,
            actions = allActions.filter { it.findingId == finding.id },
            isAdmin = auditViewModel.isAdmin,
            onDismiss = { selected = null },
            onUpdateStatus = { status, remarks ->
                auditViewModel.updateFindingStatus(finding.id, status, remarks)
                selected = null
            },
            onFollowUp = { remarks ->
                auditViewModel.addFindingFollowUp(finding.id, remarks)
                selected = null
            },
            onDelete = {
                auditViewModel.deleteFinding(finding.id) { selected = null }
            }
        )
    }
}

@Composable
fun AuditCreateFindingDialog(
    auditLabel: String,
    onDismiss: () -> Unit,
    onCreate: (
        title: String,
        description: String,
        severity: String,
        assignedTo: String,
        dueDate: String
    ) -> Unit
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var severity by remember { mutableStateOf(AuditFindingSeverity.MEDIUM) }
    var assignedTo by remember { mutableStateOf("") }
    var dueDate by remember { mutableStateOf(LocalDate.now().plusDays(7).toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(24.dp),
        titleContentColor = AccentRose,
        icon = {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .background(AccentRoseSoft, RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(AppIcons.AlertTriangle, contentDescription = null, tint = AccentRose, modifier = Modifier.size(22.dp))
            }
        },
        title = { Text("Raise finding", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(auditLabel, style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Finding title *") },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Observation / description") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Severity", style = MaterialTheme.typography.labelMedium, color = SlateMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AuditFindingSeverity.all.forEach { level ->
                        FilterChip(
                            selected = severity == level,
                            onClick = { severity = level },
                            label = { Text(AuditFindingSeverity.label(level)) }
                        )
                    }
                }
                OutlinedTextField(
                    value = assignedTo,
                    onValueChange = { assignedTo = it },
                    label = { Text("Corrective action assigned to") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                AuditDateAnswer(
                    label = "Due date",
                    value = dueDate,
                    onPick = { showDatePicker(context, dueDate) { dueDate = it } }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isBlank()) return@Button
                    onCreate(title.trim(), description.trim(), severity, assignedTo.trim(), dueDate)
                    onDismiss()
                },
                enabled = title.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
            ) { Text("Raise finding") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun AuditFindingUpdateDialog(
    finding: AuditFindingEntity,
    actions: List<AuditFindingActionEntity>,
    isAdmin: Boolean,
    onDismiss: () -> Unit,
    onUpdateStatus: (status: String, remarks: String) -> Unit,
    onFollowUp: (remarks: String) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    var status by remember(finding.id) { mutableStateOf(finding.status) }
    var remarks by remember(finding.id) { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(24.dp),
        titleContentColor = AccentBlue,
        icon = {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .background(AccentBlueSoft, RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(AppIcons.ShieldCheck, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(22.dp))
            }
        },
        title = {
            Column {
                Text(finding.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    "${finding.findingCode} · ${finding.cspId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AuditFindingStatusChip(finding.status)
                    AuditFindingSeverityChip(finding.severity)
                }
                if (finding.description.isNotBlank()) {
                    Text(finding.description, style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                }
                Text(
                    "Assigned: ${finding.assignedTo.ifBlank { "Unassigned" }} · Due: ${finding.dueDate.ifBlank { "—" }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
                Text("Status", style = MaterialTheme.typography.labelMedium, color = SlateMuted)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AuditFindingStatus.all.forEach { value ->
                        FilterChip(
                            selected = status == value,
                            onClick = { status = value },
                            label = { Text(AuditFindingStatus.label(value), style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("Remarks / corrective action") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                if (status in AuditFindingStatus.closing) {
                    Text(
                        "Remarks are mandatory when resolving or closing.",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusWarning
                    )
                }
                if (actions.isNotEmpty()) {
                    Text("Action trail", style = MaterialTheme.typography.labelMedium, color = SlateMuted)
                    actions.forEach { action ->
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                "${action.action.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }} · ${action.actor.ifBlank { "—" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = AccentViolet
                            )
                            if (action.remarks.isNotBlank()) {
                                Text(action.remarks, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                if (confirmDelete) {
                    Text(
                        "Delete this finding and its action trail?",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusDanger
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { confirmDelete = false; onDelete?.invoke() },
                            colors = ButtonDefaults.buttonColors(containerColor = StatusDanger)
                        ) { Text("Confirm delete") }
                        TextButton(onClick = { confirmDelete = false }) { Text("Keep") }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onUpdateStatus(status, remarks.trim()) },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
            ) { Text("Update status") }
        },
        dismissButton = {
            Row {
                if (isAdmin && onDelete != null && !confirmDelete) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Delete", color = StatusDanger)
                    }
                }
                TextButton(onClick = { onFollowUp(remarks.trim()) }, enabled = remarks.isNotBlank()) {
                    Text("Add follow-up")
                }
            }
        }
    )
}
