package com.cspmonitor.app.ui.screens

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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cspmonitor.app.audit.AuditDocumentExpiry
import com.cspmonitor.app.audit.AuditDocumentState
import com.cspmonitor.app.audit.AuditRoles
import com.cspmonitor.app.data.db.AuditEntity
import com.cspmonitor.app.ui.components.BankingCard
import com.cspmonitor.app.ui.components.PageHeader
import com.cspmonitor.app.ui.components.StatusBadge
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.AuditViewModel

@Composable
fun AuditReportsScreen(
    auditViewModel: AuditViewModel,
    onBack: () -> Unit,
    onOpenAudit: (Long) -> Unit
) {
    val finished by auditViewModel.finished.collectAsState()
    val expiring by auditViewModel.expiringDocuments.collectAsState()
    AuditMessages(auditViewModel)
    var tab by rememberSaveable { mutableStateOf("REPORTS") }
    var expiryFilter by rememberSaveable { mutableStateOf("ALL") }
    var expiryDetail by remember { mutableStateOf<Pair<String, List<AuditDocumentExpiry>>?>(null) }
    var downloadAuditTarget by remember { mutableStateOf<AuditEntity?>(null) }

    val visibleExpiry = when (expiryFilter) {
        "EXPIRED" -> expiring.filter { it.state == AuditDocumentState.EXPIRED }
        "DUE_SOON" -> expiring.filter { it.state == AuditDocumentState.DUE_SOON }
        "UPCOMING" -> expiring.filter { it.state == AuditDocumentState.UPCOMING }
        "VALID" -> expiring.filter { it.state == AuditDocumentState.VALID }
        else -> expiring
    }
    // Documents are tracked CSP by CSP, with the Main KO and every Sub KO of
    // that CSP grouped under the same heading.
    val expiryByCsp = remember(visibleExpiry) {
        visibleExpiry
            .groupBy { it.cspId }
            .toList()
            .sortedWith(
                compareByDescending<Pair<String, List<AuditDocumentExpiry>>> { (_, docs) ->
                    docs.count { it.state == AuditDocumentState.EXPIRED }
                }.thenBy { (_, docs) -> docs.firstOrNull()?.cspName.orEmpty() }
            )
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "CSP audit reports",
            subtitle = "Reports and document expiry, CSP by CSP",
            onBack = onBack
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = tab == "REPORTS",
                onClick = { tab = "REPORTS" },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = AccentBlueSoft,
                    selectedLabelColor = AccentBlue
                ),
                label = { Text("Reports") }
            )
            FilterChip(
                selected = tab == "EXPIRY",
                onClick = { tab = "EXPIRY" },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = AccentRoseSoft,
                    selectedLabelColor = AccentRose
                ),
                label = { Text("Expiring documents") }
            )
        }

        if (tab == "REPORTS") {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (finished.isEmpty()) {
                    item {
                        AuditEmptyState(
                            "No audit reports",
                            "Submit an audit to generate a CSP-wise PDF report with its evidence photos."
                        )
                    }
                }
                items(finished.sortedByDescending { it.auditDate }, key = { it.id }) { audit ->
                    BankingCard(onClick = { onOpenAudit(audit.id) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    audit.auditCode,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "${audit.cspId} · ${audit.auditDate}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateMuted
                                )
                                Text(
                                    "Inspector ${audit.inspectorName.ifBlank { "Supervisor" }} · rev ${audit.revisionNumber}",
                                    style = MaterialTheme.typography.labelSmall,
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
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { downloadAuditTarget = audit },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentBlue,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Download Report", style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = { onOpenAudit(audit.id) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(AppIcons.Eye, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("View", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "ALL" to "All",
                            "EXPIRED" to "Expired",
                            "DUE_SOON" to "Due soon",
                            "UPCOMING" to "Upcoming",
                            "VALID" to "Valid"
                        ).forEach { (key, label) ->
                            FilterChip(
                                selected = expiryFilter == key,
                                onClick = { expiryFilter = key },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
                item {
                    BankingCard(
                        containerColor = AccentCyanSoft,
                        borderColor = AccentCyan
                    ) {
                        Text("Document expiry tracker", style = MaterialTheme.typography.titleSmall, color = AccentCyan)
                        Text(
                            "Grouped by CSP from the latest submitted audit. Main KO and every active Sub KO document dates appear under their CSP.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted
                        )
                    }
                }
                if (expiryByCsp.isEmpty()) {
                    item {
                        AuditEmptyState(
                            "No document dates",
                            "Complete agreement, room rent, trade licence, insurance, PCC and Sub KO expiry dates during an audit."
                        )
                    }
                }
                items(expiryByCsp, key = { it.first }) { (cspId, docs) ->
                    CspExpiryGroup(
                        cspId = cspId,
                        cspName = docs.firstOrNull()?.cspName.orEmpty(),
                        documents = docs.sortedWith(
                            compareBy<AuditDocumentExpiry> { it.state.ordinal }.thenBy { it.expiryDate }
                        ),
                        onClick = { expiryDetail = cspId to docs }
                    )
                }
            }
        }
    }

    downloadAuditTarget?.let { target ->
        AuditDownloadFormatDialog(
            auditCode = target.auditCode,
            onDismiss = { downloadAuditTarget = null },
            onSelectFormat = { fmt ->
                downloadAuditTarget = null
                auditViewModel.downloadAuditReport(target.id, fmt)
            }
        )
    }

    expiryDetail?.let { (cspId, docs) ->
        ExpiryDetailDialog(
            cspId = cspId,
            cspName = docs.firstOrNull()?.cspName.orEmpty(),
            documents = docs.sortedWith(
                compareBy<AuditDocumentExpiry> { it.state.ordinal }.thenBy { it.expiryDate }
            ),
            onOpenAudit = { auditId ->
                expiryDetail = null
                onOpenAudit(auditId)
            },
            onDismiss = { expiryDetail = null }
        )
    }
}

@Composable
private fun ExpiryDetailDialog(
    cspId: String,
    cspName: String,
    documents: List<AuditDocumentExpiry>,
    onOpenAudit: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val expired = documents.count { it.state == AuditDocumentState.EXPIRED }
    val dueSoon = documents.count { it.state == AuditDocumentState.DUE_SOON }
    val upcoming = documents.count { it.state == AuditDocumentState.UPCOMING }
    val valid = documents.count { it.state == AuditDocumentState.VALID }
    val latestAuditId = documents.firstOrNull { it.auditId > 0L }?.auditId ?: 0L
    val latestAuditCode = documents.firstOrNull()?.auditCode.orEmpty()
    val latestAuditDate = documents.firstOrNull()?.auditDate.orEmpty()

    var modalFilter by remember(cspId) { mutableStateOf<AuditDocumentState?>(null) }
    val shownDocs = remember(documents, modalFilter) {
        if (modalFilter == null) documents else documents.filter { it.state == modalFilter }
    }
    val groupedByHolder = remember(shownDocs) {
        shownDocs.groupBy { it.holderRole to it.holderName }
    }

    val (bannerStart, bannerEnd, accent) = when {
        expired > 0 -> Triple(StatusDanger, Color(0xFFB91C1C), StatusDanger)
        dueSoon > 0 -> Triple(StatusWarning, Color(0xFFD97706), StatusWarning)
        else -> Triple(AccentTeal, EmeraldPrimary, AccentTeal)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            shadowElevation = 20.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 520.dp)
                .heightIn(max = 680.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Renewed gradient hero header
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.horizontalGradient(listOf(bannerStart, bannerEnd)))
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                AppIcons.Calendar,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                cspName.ifBlank { cspId },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                buildString {
                                    append(cspId)
                                    if (latestAuditCode.isNotBlank()) append(" · ").append(latestAuditCode)
                                    if (latestAuditDate.isNotBlank()) append(" (").append(latestAuditDate).append(")")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(6.dp))
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color.White.copy(alpha = 0.18f)
                            ) {
                                Text(
                                    "${documents.size} tracked document(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.18f)
                        ) {
                            IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                                Icon(
                                    AppIcons.Close,
                                    contentDescription = "Close",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Filter summary tiles
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ExpiryStatFilterPill(
                        label = "All",
                        count = documents.size,
                        selected = modalFilter == null,
                        fg = AccentBlue,
                        bg = AccentBlueSoft,
                        onClick = { modalFilter = null }
                    )
                    ExpiryStatFilterPill(
                        label = "Expired",
                        count = expired,
                        selected = modalFilter == AuditDocumentState.EXPIRED,
                        fg = StatusDanger,
                        bg = StatusDangerBg,
                        onClick = {
                            modalFilter = if (modalFilter == AuditDocumentState.EXPIRED) null else AuditDocumentState.EXPIRED
                        }
                    )
                    ExpiryStatFilterPill(
                        label = "Due soon",
                        count = dueSoon,
                        selected = modalFilter == AuditDocumentState.DUE_SOON,
                        fg = StatusWarning,
                        bg = StatusWarningBg,
                        onClick = {
                            modalFilter = if (modalFilter == AuditDocumentState.DUE_SOON) null else AuditDocumentState.DUE_SOON
                        }
                    )
                    ExpiryStatFilterPill(
                        label = "Upcoming",
                        count = upcoming,
                        selected = modalFilter == AuditDocumentState.UPCOMING,
                        fg = AccentIndigo,
                        bg = AccentIndigoSoft,
                        onClick = {
                            modalFilter = if (modalFilter == AuditDocumentState.UPCOMING) null else AuditDocumentState.UPCOMING
                        }
                    )
                    ExpiryStatFilterPill(
                        label = "Valid",
                        count = valid,
                        selected = modalFilter == AuditDocumentState.VALID,
                        fg = StatusSuccess,
                        bg = StatusSuccessBg,
                        onClick = {
                            modalFilter = if (modalFilter == AuditDocumentState.VALID) null else AuditDocumentState.VALID
                        }
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                LazyColumn(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (shownDocs.isEmpty()) {
                        item {
                            Text(
                                "No documents match this filter.",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted,
                                modifier = Modifier.padding(vertical = 16.dp)
                            )
                        }
                    }
                    groupedByHolder.forEach { (holderKey, holderDocs) ->
                        val (role, holderName) = holderKey
                        val isMain = role == AuditRoles.MAIN_KO
                        val roleAccent = if (isMain) AccentIndigo else AccentViolet
                        val roleSoft = if (isMain) AccentIndigoSoft else AccentVioletSoft
                        item(key = "holder-$role-$holderName") {
                            Row(
                                modifier = Modifier.padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StatusBadge(
                                    if (isMain) "Main KO" else "Sub KO",
                                    roleAccent,
                                    roleSoft
                                )
                                Text(
                                    holderName.ifBlank { if (isMain) "Main KO" else "Sub KO" },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        items(
                            holderDocs,
                            key = { "${role}-${holderName}-${it.documentName}-${it.expiryDate}" }
                        ) { doc ->
                            RenewedExpiryDocCard(doc)
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Close")
                    }
                    if (latestAuditId > 0L) {
                        Button(
                            onClick = { onOpenAudit(latestAuditId) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accent,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(AppIcons.Eye, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open Audit")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpiryStatFilterPill(
    label: String,
    count: Int,
    selected: Boolean,
    fg: Color,
    bg: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) fg else bg,
        border = BorderStroke(1.dp, if (selected) fg else fg.copy(alpha = 0.25f)),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) Color.White else fg
            )
            Text(
                count.toString(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (selected) Color.White else fg
            )
        }
    }
}

@Composable
private fun RenewedExpiryDocCard(doc: AuditDocumentExpiry) {
    val (fg, bg) = when (doc.state) {
        AuditDocumentState.EXPIRED -> StatusDanger to StatusDangerBg
        AuditDocumentState.DUE_SOON -> StatusWarning to StatusWarningBg
        AuditDocumentState.UPCOMING -> AccentBlue to AccentBlueSoft
        AuditDocumentState.VALID -> StatusSuccess to StatusSuccessBg
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bg.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    doc.documentName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "Expires ${doc.expiryDate}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Surface(shape = RoundedCornerShape(8.dp), color = bg) {
                    Text(
                        doc.state.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = fg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    when {
                        doc.daysRemaining < 0 -> "${-doc.daysRemaining}d overdue"
                        doc.daysRemaining == 0 -> "Expires today"
                        else -> "${doc.daysRemaining}d left"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = fg
                )
            }
        }
    }
}

@Composable
private fun CspExpiryGroup(
    cspId: String,
    cspName: String,
    documents: List<AuditDocumentExpiry>,
    onClick: () -> Unit = {}
) {
    val expired = documents.count { it.state == AuditDocumentState.EXPIRED }
    val dueSoon = documents.count { it.state == AuditDocumentState.DUE_SOON }
    val accent = when {
        expired > 0 -> StatusDanger
        dueSoon > 0 -> StatusWarning
        else -> AccentTeal
    }
    BankingCard(onClick = onClick, borderColor = accent) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    cspName.ifBlank { cspId },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(cspId, style = MaterialTheme.typography.labelSmall, color = SlateMuted)
            }
            StatusBadge(
                "${documents.size} doc(s)",
                accent,
                when (accent) {
                    StatusDanger -> StatusDangerBg
                    StatusWarning -> StatusWarningBg
                    else -> AccentTealSoft
                }
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val mainCount = documents.count { it.holderRole == AuditRoles.MAIN_KO }
            val subCount = documents.count { it.holderRole != AuditRoles.MAIN_KO }
            if (mainCount > 0) StatusBadge("Main KO $mainCount", AccentIndigo, AccentIndigoSoft)
            if (subCount > 0) StatusBadge("Sub KO $subCount", AccentViolet, AccentVioletSoft)
        }
        Spacer(Modifier.height(6.dp))
        documents
            .sortedWith(compareBy<AuditDocumentExpiry> { it.state.ordinal }.thenBy { it.expiryDate })
            .take(2)
            .forEach { doc -> DocumentExpiryLine(doc) }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End
        ) {
            Text(
                "Tap to open all ${documents.size} tracked document(s)",
                style = MaterialTheme.typography.labelSmall,
                color = accent
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                AppIcons.ChevronRight,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun DocumentExpiryLine(doc: AuditDocumentExpiry) {
    val (fg, bg) = when (doc.state) {
        AuditDocumentState.EXPIRED -> StatusDanger to StatusDangerBg
        AuditDocumentState.DUE_SOON -> StatusWarning to StatusWarningBg
        AuditDocumentState.UPCOMING -> AccentBlue to AccentBlueSoft
        AuditDocumentState.VALID -> StatusSuccess to StatusSuccessBg
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                doc.documentName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${doc.holderName} · ${doc.expiryDate} · ${doc.auditCode}",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Surface(shape = RoundedCornerShape(8.dp), color = bg) {
                Text(
                    doc.state.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = fg,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
            Text(
                when {
                    doc.daysRemaining < 0 -> "${-doc.daysRemaining} day(s) ago"
                    doc.daysRemaining == 0 -> "Today"
                    else -> "${doc.daysRemaining} day(s) left"
                },
                style = MaterialTheme.typography.labelSmall,
                color = fg
            )
        }
    }
}
