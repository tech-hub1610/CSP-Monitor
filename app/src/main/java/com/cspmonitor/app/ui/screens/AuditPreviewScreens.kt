package com.cspmonitor.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cspmonitor.app.audit.*
import com.cspmonitor.app.data.db.AuditFindingEntity
import com.cspmonitor.app.data.db.CspOperatorEntity
import com.cspmonitor.app.data.db.CspPointEntity
import com.cspmonitor.app.data.repository.AuditSaveResult
import com.cspmonitor.app.data.repository.AuditSubmitResult
import com.cspmonitor.app.data.repository.ReportCalculator
import com.cspmonitor.app.data.repository.toRef
import com.cspmonitor.app.ui.components.BankingCard
import com.cspmonitor.app.ui.components.PageHeader
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.AuditViewModel
import kotlinx.coroutines.delay

@Composable
fun AuditPreviewScreen(
    auditViewModel: AuditViewModel,
    auditId: Long,
    onBack: () -> Unit,
    onEditSection: (String) -> Unit,
    onSubmitted: (Long) -> Unit
) {
    LaunchedEffect(auditId) { auditViewModel.selectAudit(auditId) }
    val details by auditViewModel.details.collectAsState()
    AuditMessages(auditViewModel)
    val detail = details
    if (detail == null || detail.audit.id != auditId) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val audit = detail.audit
    val states = remember(detail.sections) {
        detail.sections.associate { it.sectionCode to AuditJson.decodeSection(it.dataJson) }
    }
    val operators = remember(detail.operators) { detail.operators.map { it.toRef() } }
    val validation = remember(states, operators, detail.evidence) {
        AuditValidator.validate(
            sections = states,
            operators = operators,
            evidenceCounts = detail.evidence.groupingBy { it.sectionCode }.eachCount(),
            evidenceFieldCounts = detail.evidence
                .groupingBy { "${it.sectionCode}:${it.fieldKey}" }
                .eachCount()
        )
    }
    val cspSnapshot = remember(audit.cspSnapshotJson) {
        runCatching {
            AuditJson.codec.decodeFromString(CspPointEntity.serializer(), audit.cspSnapshotJson)
        }.getOrNull()
    }
    val mainKo = remember(audit.mainKoSnapshotJson) {
        runCatching {
            AuditJson.codec.decodeFromString(CspOperatorEntity.serializer(), audit.mainKoSnapshotJson)
        }.getOrNull()
    }

    var showConfirm by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var submitStage by remember { mutableIntStateOf(0) }
    var submitResult by remember { mutableStateOf<AuditSubmitResult?>(null) }
    var overlayStartedAt by remember { mutableLongStateOf(0L) }
    var serverIssues by remember { mutableStateOf<AuditValidationResult?>(null) }
    var submittedCode by remember { mutableStateOf<String?>(null) }
    val currentIssues = serverIssues ?: validation
    val isDraft = audit.status == AuditStatus.DRAFT

    val submitStages = listOf(
        "Validating sections…",
        "Uploading evidence…",
        "Saving audit snapshot…",
        "Finalising submission…"
    )

    LaunchedEffect(submitting, submitResult) {
        if (submitting && submitResult == null) {
            submitStages.indices.forEach { index ->
                submitStage = index
                delay(420)
            }
        }
    }
    LaunchedEffect(submitResult) {
        val result = submitResult ?: return@LaunchedEffect
        val elapsed = System.currentTimeMillis() - overlayStartedAt
        if (elapsed < 1700) delay(1700 - elapsed)
        submitting = false
        submitStage = 0
        submitResult = null
        when (result) {
            is AuditSubmitResult.Success -> submittedCode = result.auditCode
            is AuditSubmitResult.ValidationFailed -> serverIssues = result.result
            is AuditSubmitResult.Error -> Unit
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PageHeader(
            title = "Audit preview",
            subtitle = "${audit.auditCode} · ${audit.cspId}",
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                cspSnapshot?.cspName ?: audit.cspId,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "${audit.cspId} · ${cspSnapshot?.branchName.orEmpty()} [${cspSnapshot?.branchCode.orEmpty()}]",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                            Text(
                                "${audit.auditDate} · ${audit.inspectorName.ifBlank { "Supervisor" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            AuditStatusChip(audit.status)
                            Spacer(Modifier.height(3.dp))
                            AuditRiskChip(validation.risk.status)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    AuditCompletionBar(validation.overallPercent)
                    Spacer(Modifier.height(6.dp))
                    AuditReadOnlySummaryRow("Main KO", "${mainKo?.operatorName.orEmpty()} · ${mainKo?.contactNumber.orEmpty()}")
                    AuditReadOnlySummaryRow(
                        "Sub KOs at audit",
                        detail.operators.count { it.role == AuditRoles.SUB_KO }.toString()
                    )
                    AuditReadOnlySummaryRow("Evidence items", detail.evidence.size.toString())
                }
            }

            item { AuditRiskNotice(validation.risk) }

            if (currentIssues.issues.isNotEmpty()) {
                item {
                    BankingCard(
                        containerColor = StatusDangerBg,
                        borderColor = StatusDanger
                    ) {
                        Text(
                            "Before submission",
                            style = MaterialTheme.typography.titleSmall,
                            color = StatusDanger
                        )
                        Text(
                            "${currentIssues.issues.size} issue(s) must be resolved.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusDanger
                        )
                        Spacer(Modifier.height(4.dp))
                        currentIssues.issues.take(12).forEach { issue ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "• ${issue.sectionTitle}: ${issue.message}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusDanger,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isDraft) {
                                    TextButton(onClick = { onEditSection(issue.sectionCode) }) {
                                        Text("Fix", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            items(AuditSchema.sections.sortedBy { it.sortOrder }) { spec ->
                AuditReadOnlySection(
                    spec = spec,
                    state = states[spec.code] ?: AuditSectionState(),
                    operators = operators,
                    evidence = detail.evidence,
                    completion = validation.completions.firstOrNull { it.code == spec.code },
                    onEdit = if (isDraft) ({ onEditSection(spec.code) }) else null
                )
            }

            if (isDraft) {
                item {
                    Button(
                        onClick = { showConfirm = true },
                        enabled = validation.isValid && !submitting,
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(AppIcons.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Submit audit")
                    }
                }
                if (!validation.isValid) {
                    item {
                        Text(
                            "Submission is locked until required fields, the auditor selfie and three equipment photos are complete. The draft is saved automatically when you navigate.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted
                        )
                    }
                }
            } else {
                item {
                    OutlinedButton(
                        onClick = onBack,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Back") }
                }
            }
        }
    }

    if (showConfirm) {
        AuditColorDialog(
            title = "Submit ${audit.auditCode}?",
            accent = EmeraldPrimary,
            soft = MintSurface,
            icon = AppIcons.Send,
            onDismissRequest = { if (!submitting) showConfirm = false },
            confirmLabel = "Submit audit",
            onConfirm = {
                showConfirm = false
                overlayStartedAt = System.currentTimeMillis()
                submitStage = 0
                submitResult = null
                submitting = true
                auditViewModel.submit(auditId) { result ->
                    submitResult = result
                }
            }
        ) {
            Text(
                "The audit is locked after submission. Required sections and evidence are checked first, and any later change is stored as an administrator revision.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    if (submitting) {
        val transition = rememberInfiniteTransition(label = "submit")
        val rotation by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(1600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "rotation"
        )
        val pulse by transition.animateFloat(
            initialValue = 0.85f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(
                animation = tween(700, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulse"
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f)),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                modifier = Modifier.padding(28.dp)
            ) {
                Column(
                    modifier = Modifier.padding(26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier.size(86.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.fillMaxSize(),
                            color = EmeraldVibrant,
                            trackColor = MintSurface,
                            strokeWidth = 5.dp
                        )
                        Icon(
                            AppIcons.Upload,
                            contentDescription = null,
                            tint = EmeraldPrimary,
                            modifier = Modifier
                                .size(30.dp)
                                .rotate(rotation * 0.08f)
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        "Submitting audit",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        submitStages[submitStage.coerceIn(submitStages.indices)],
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(14.dp))
                    LinearProgressIndicator(
                        progress = { pulse.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .width(180.dp)
                            .height(5.dp),
                        color = EmeraldVibrant,
                        trackColor = MintSurface
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Do not close the app",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateLight
                    )
                }
            }
        }
    }

    submittedCode?.let { code ->
        AuditColorDialog(
            title = "Audit submitted",
            accent = StatusSuccess,
            soft = StatusSuccessBg,
            icon = AppIcons.CheckCircle,
            onDismissRequest = { onSubmitted(auditId) },
            confirmLabel = "View submitted audit",
            onConfirm = { onSubmitted(auditId) },
            dismissLabel = "Close",
            onDismiss = { onSubmitted(auditId) }
        ) {
            Text(
                "$code is locked and now appears in CSP audit history, the CSP profile and the reports tab.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
fun AuditDetailScreen(
    auditViewModel: AuditViewModel,
    auditId: Long,
    onBack: () -> Unit,
    onContinueDraft: (Long) -> Unit,
    onEditSubmitted: (Long) -> Unit = {},
    onDeleted: () -> Unit = {}
) {
    LaunchedEffect(auditId) { auditViewModel.selectAudit(auditId) }
    val details by auditViewModel.details.collectAsState()
    AuditMessages(auditViewModel)
    val detail = details
    if (detail == null || detail.audit.id != auditId) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val audit = detail.audit
    val states = remember(detail.sections) {
        detail.sections.associate { it.sectionCode to AuditJson.decodeSection(it.dataJson) }
    }
    val operators = remember(detail.operators) { detail.operators.map { it.toRef() } }
    val completions = remember(states, operators) { AuditProgress.evaluateAll(states, operators) }
    val risk = remember(states) { AuditRiskEngine.evaluate(states) }
    val cspSnapshot = remember(audit.cspSnapshotJson) {
        runCatching {
            AuditJson.codec.decodeFromString(CspPointEntity.serializer(), audit.cspSnapshotJson)
        }.getOrNull()
    }
    val mainKo = remember(audit.mainKoSnapshotJson) {
        runCatching {
            AuditJson.codec.decodeFromString(CspOperatorEntity.serializer(), audit.mainKoSnapshotJson)
        }.getOrNull()
    }
    val isAdmin = auditViewModel.isAdmin
    val context = LocalContext.current

    var showReject by remember { mutableStateOf(false) }
    var reviewRemarks by remember { mutableStateOf("") }
    var showDelete by remember { mutableStateOf(false) }
    var showDownloadFormat by remember { mutableStateOf(false) }
    var adminRemarksDraft by remember(audit.id, audit.adminRemarks) {
        mutableStateOf(audit.adminRemarks)
    }
    val auditFindings by remember(auditId) {
        auditViewModel.findingsForAudit(auditId)
    }.collectAsState(initial = emptyList())
    val findingActions by auditViewModel.findingActions.collectAsState()
    var showRaiseFinding by remember { mutableStateOf(false) }
    var selectedFinding by remember { mutableStateOf<AuditFindingEntity?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PageHeader(
            title = audit.auditCode,
            subtitle = "${cspSnapshot?.cspName ?: audit.cspId} · ${audit.auditDate}",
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
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Audit record", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${audit.cspId} · ${cspSnapshot?.branchName.orEmpty()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            AuditStatusChip(audit.status)
                            Spacer(Modifier.height(3.dp))
                            AuditRiskChip(audit.riskStatus)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    AuditReadOnlySummaryRow("Audit date", audit.auditDate)
                    AuditReadOnlySummaryRow("Inspector", audit.inspectorName.ifBlank { "Supervisor" })
                    AuditReadOnlySummaryRow(
                        "Submitted",
                        audit.submittedAt?.let { ReportCalculator.formatTimestamp12Hr(it) } ?: "Not submitted"
                    )
                    AuditReadOnlySummaryRow("Revision", audit.revisionNumber.toString())
                    AuditReadOnlySummaryRow("Main KO", "${mainKo?.operatorName.orEmpty()} · ${mainKo?.contactNumber.orEmpty()}")
                    AuditReadOnlySummaryRow(
                        "Sub KOs at audit",
                        detail.operators.filter { it.role == AuditRoles.SUB_KO }
                            .joinToString { it.operatorName }
                            .ifBlank { "None (N/A)" }
                    )
                    AuditReadOnlySummaryRow("Completion", "${completions.sumOf { it.percent } / completions.size.coerceAtLeast(1)}%")
                    if (audit.reviewedBy.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        AuditReadOnlySummaryRow("Reviewed by", audit.reviewedBy)
                        AuditReadOnlySummaryRow("Review status", AuditStatus.label(audit.reviewStatus))
                    }
                    if (audit.adminRemarks.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        BankingCard(
                            containerColor = AccentVioletSoft,
                            borderColor = AccentViolet
                        ) {
                            Text("Administrator remarks", style = MaterialTheme.typography.labelMedium, color = AccentViolet)
                            Text(audit.adminRemarks, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            item { AuditRiskNotice(risk) }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { showDownloadFormat = true },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue, contentColor = Color.White),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Download Report", style = MaterialTheme.typography.labelMedium)
                    }
                    if (isAdmin && audit.status != AuditStatus.DRAFT) {
                        Button(
                            onClick = { onEditSubmitted(auditId) },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentViolet, contentColor = Color.White),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(AppIcons.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Admin edit", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            if (audit.status == AuditStatus.DRAFT) {
                item {
                    Button(
                        onClick = { onContinueDraft(auditId) },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(AppIcons.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Continue draft")
                    }
                }
            } else if (isAdmin && audit.status in setOf(
                    AuditStatus.SUBMITTED,
                    AuditStatus.PENDING_REVIEW,
                    AuditStatus.CORRECTION_REQUESTED
                )
            ) {
                item {
                    BankingCard(
                        containerColor = SurfaceNeutral,
                        borderColor = SlateBorder
                    ) {
                        Text("Administrator review", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Approve, reject with remarks, or delete this audit. Every action is recorded in the activity log and revision history.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = adminRemarksDraft,
                            onValueChange = { adminRemarksDraft = it },
                            label = { Text("Administrator remarks") },
                            placeholder = { Text("Reason for the correction or review decision") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = {
                                auditViewModel.adminUpdateRemarks(auditId, adminRemarksDraft.trim()) { }
                            }) {
                                Text(
                                    "Save admin remarks",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AccentViolet
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    auditViewModel.adminReview(auditId, AuditStatus.APPROVED, "") { }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = StatusSuccess, contentColor = Color.White),
                                modifier = Modifier.weight(1f)
                            ) { Text("Approve") }
                            OutlinedButton(
                                onClick = {
                                    reviewRemarks = audit.adminRemarks
                                    showReject = true
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusDanger),
                                modifier = Modifier.weight(1f)
                            ) { Text("Reject") }
                        }
                        Spacer(Modifier.height(6.dp))
                        TextButton(
                            onClick = { showDelete = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(AppIcons.Trash, contentDescription = null, tint = StatusDanger, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Delete submitted audit", color = StatusDanger, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            if (isAdmin && audit.status in setOf(AuditStatus.APPROVED, AuditStatus.REJECTED)) {
                item {
                    val approved = audit.status == AuditStatus.APPROVED
                    AuditActionCard(
                        title = if (approved) "Approved by administrator" else "Rejected by administrator",
                        message = audit.adminRemarks.ifBlank {
                            if (approved) "The audit passed review." else "No rejection remarks were recorded."
                        },
                        accent = if (approved) StatusSuccess else StatusDanger,
                        soft = if (approved) StatusSuccessBg else StatusDangerBg,
                        icon = if (approved) AppIcons.CheckCircle else AppIcons.AlertCircle
                    ) {
                        Text(
                            "Review decisions are final in this screen. ${if (audit.reviewedBy.isNotBlank()) "Reviewed by ${audit.reviewedBy}." else ""}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                        Spacer(Modifier.height(4.dp))
                        TextButton(
                            onClick = { showDelete = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(AppIcons.Trash, contentDescription = null, tint = StatusDanger, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Delete audit", color = StatusDanger, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            if (audit.status != AuditStatus.DRAFT) {
                item {
                    BankingCard(
                        containerColor = SurfaceNeutral,
                        borderColor = SlateBorder
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Findings & corrective actions", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    if (auditFindings.isEmpty()) "No findings raised"
                                    else "${auditFindings.size} finding(s) · ${auditFindings.count { it.status == AuditFindingStatus.OPEN }} open",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateMuted
                                )
                            }
                            Button(
                                onClick = { showRaiseFinding = true },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentRose,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Raise", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        auditFindings.forEach { finding ->
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(SurfaceCard, RoundedCornerShape(10.dp))
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(finding.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        "${finding.findingCode} · due ${finding.dueDate.ifBlank { "—" }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SlateMuted
                                    )
                                }
                                AuditFindingSeverityChip(finding.severity)
                                Spacer(Modifier.width(4.dp))
                                AuditFindingStatusChip(finding.status)
                                TextButton(onClick = { selectedFinding = finding }) {
                                    Text("Update", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        if (auditFindings.isEmpty()) {
                            Text(
                                "Raise a finding only after review. S8 indicators are observations, not findings.",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted
                            )
                        }
                    }
                }
            }

            items(AuditSchema.sections.sortedBy { it.sortOrder }) { spec ->
                AuditReadOnlySection(
                    spec = spec,
                    state = states[spec.code] ?: AuditSectionState(),
                    operators = operators,
                    evidence = detail.evidence,
                    completion = completions.firstOrNull { it.code == spec.code }
                )
            }

            item {
                Text(
                    "Submitted audits are immutable from the supervisor view. Administrator changes are recorded as new revisions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
            }
        }
    }

    if (showDownloadFormat) {
        AuditDownloadFormatDialog(
            auditCode = audit.auditCode,
            onDismiss = { showDownloadFormat = false },
            onSelectFormat = { fmt ->
                showDownloadFormat = false
                auditViewModel.downloadAuditReport(auditId, fmt)
            }
        )
    }

    if (showReject) {
        AuditColorDialog(
            title = "Reject audit",
            accent = StatusDanger,
            soft = StatusDangerBg,
            icon = AppIcons.AlertCircle,
            onDismissRequest = { showReject = false },
            confirmLabel = "Reject",
            confirmColor = StatusDanger,
            onConfirm = {
                if (reviewRemarks.isBlank()) {
                    android.widget.Toast.makeText(
                        context,
                        "Remarks are required to reject an audit",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                } else {
                    showReject = false
                    auditViewModel.adminReview(auditId, AuditStatus.REJECTED, reviewRemarks.trim()) { }
                }
            }
        ) {
            Text(
                "Add the reason the supervisor will see. Remarks are mandatory.",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = reviewRemarks,
                onValueChange = { reviewRemarks = it },
                label = { Text("Administrator remarks") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
        }
    }

    if (showDelete) {
        AuditColorDialog(
            title = "Delete ${audit.auditCode}?",
            accent = StatusDanger,
            soft = StatusDangerBg,
            icon = AppIcons.Trash,
            onDismissRequest = { showDelete = false },
            confirmLabel = "Delete",
            confirmColor = StatusDanger,
            onConfirm = {
                showDelete = false
                auditViewModel.adminDeleteAudit(auditId) { deleted ->
                    if (deleted) onDeleted()
                }
            }
        ) {
            Text(
                "This removes the submitted audit, its sections and evidence metadata. The deletion stays recorded in the activity log.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    if (showRaiseFinding) {
        AuditCreateFindingDialog(
            auditLabel = "${audit.auditCode} · ${audit.cspId}",
            onDismiss = { showRaiseFinding = false },
            onCreate = { title, description, severity, assignedTo, dueDate ->
                auditViewModel.createFinding(
                    auditId = auditId,
                    title = title,
                    description = description,
                    severity = severity,
                    assignedTo = assignedTo,
                    dueDate = dueDate
                ) { }
            }
        )
    }

    selectedFinding?.let { finding ->
        AuditFindingUpdateDialog(
            finding = finding,
            actions = findingActions.filter { it.findingId == finding.id },
            isAdmin = isAdmin,
            onDismiss = { selectedFinding = null },
            onUpdateStatus = { status, remarks ->
                auditViewModel.updateFindingStatus(finding.id, status, remarks)
                selectedFinding = null
            },
            onFollowUp = { remarks ->
                auditViewModel.addFindingFollowUp(finding.id, remarks)
                selectedFinding = null
            },
            onDelete = {
                auditViewModel.deleteFinding(finding.id) { selectedFinding = null }
            }
        )
    }
}

@Composable
private fun AuditReadOnlySummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = SlateMuted, modifier = Modifier.weight(1f))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(2f)
        )
    }
}
