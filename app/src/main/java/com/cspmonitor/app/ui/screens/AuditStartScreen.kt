package com.cspmonitor.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.cspmonitor.app.audit.AuditEvidenceType
import com.cspmonitor.app.audit.AuditJson
import com.cspmonitor.app.audit.AuditSectionCodes
import com.cspmonitor.app.audit.AuditSectionState
import com.cspmonitor.app.data.db.CspPointEntity
import com.cspmonitor.app.ui.components.BankingCard
import com.cspmonitor.app.ui.components.FrontSelfieCameraDialog
import com.cspmonitor.app.ui.components.PageHeader
import com.cspmonitor.app.ui.components.StatusBadge
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.AuditViewModel
import com.cspmonitor.app.utils.AuditEvidenceFiles
import java.io.File

/**
 * Pre-audit gate: confirms whether the CSP was open and captures the auditor
 * selfie before the long form opens. Business rule:
 *  - Open  -> selfie is mandatory, remarks optional
 *  - Closed -> remarks mandatory, selfie optional
 */
@Composable
fun AuditStartScreen(
    auditViewModel: AuditViewModel,
    auditId: Long,
    onBack: () -> Unit,
    onContinue: () -> Unit
) {
    LaunchedEffect(auditId) { auditViewModel.selectAudit(auditId) }
    val details by auditViewModel.details.collectAsState()
    AuditMessages(auditViewModel)
    val context = LocalContext.current

    val detail = details
    if (detail == null || detail.audit.id != auditId) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val section = detail.sections.firstOrNull { it.sectionCode == AuditSectionCodes.VISIT }
    val sectionState = remember(section?.dataJson) {
        AuditJson.decodeSection(section?.dataJson)
    }
    val selfieItems = detail.evidence.filter {
        it.sectionCode == AuditSectionCodes.VISIT && it.fieldKey == "selfie"
    }

    var opened by remember(auditId) { mutableStateOf<String?>(null) }
    var remarks by remember(auditId) { mutableStateOf("") }
    var pendingFile by remember { mutableStateOf<File?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var showFrontSelfieCamera by remember { mutableStateOf(false) }
    var previewSelfieUri by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(auditId, sectionState) {
        if (opened == null) {
            opened = sectionState.answers["csp_opened"].orEmpty()
            remarks = sectionState.answers["csp_opening_remarks"].orEmpty()
        }
    }

    fun openFrontCamera() {
        val (file, uri) = AuditEvidenceFiles.newPhotoUri(context, auditId, "selfie")
        pendingFile = file
        pendingCameraUri = uri
        showFrontSelfieCamera = true
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            openFrontCamera()
        } else {
            Toast.makeText(
                context,
                "Camera permission is required for the front-camera auditor selfie.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    var showDiscard by remember { mutableStateOf(false) }
    var discarding by remember { mutableStateOf(false) }

    fun captureSelfie() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            openFrontCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (showFrontSelfieCamera && pendingFile != null && pendingCameraUri != null) {
        FrontSelfieCameraDialog(
            targetFile = pendingFile!!,
            targetUri = pendingCameraUri!!,
            onCaptured = { _, uri ->
                showFrontSelfieCamera = false
                pendingFile = null
                pendingCameraUri = null
                auditViewModel.attachEvidence(
                    auditId = auditId,
                    sectionCode = AuditSectionCodes.VISIT,
                    uri = uri,
                    evidenceType = AuditEvidenceType.PHOTO,
                    description = "Auditor selfie",
                    fieldKey = "selfie"
                )
            },
            onDismiss = {
                showFrontSelfieCamera = false
                AuditEvidenceFiles.deleteQuietly(pendingFile)
                pendingFile = null
                pendingCameraUri = null
            }
        )
    }

    previewSelfieUri?.let { uri ->
        AuditPhotoViewerDialog(
            uri = uri,
            title = "Auditor selfie",
            onDismiss = { previewSelfieUri = null }
        )
    }

    val openedValue = opened.orEmpty()
    val canContinue = when (openedValue) {
        "YES" -> selfieItems.isNotEmpty()
        "NO" -> remarks.isNotBlank()
        else -> false
    }

    val cspSnapshot = remember(detail.audit.cspSnapshotJson) {
        runCatching {
            AuditJson.codec.decodeFromString(CspPointEntity.serializer(), detail.audit.cspSnapshotJson)
        }.getOrNull()
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "Start audit",
            subtitle = "${detail.audit.auditCode} · ${detail.audit.cspId}",
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val resolvedAddress = sectionState.answers["csp_address"].orEmpty()
                .ifBlank { cspSnapshot?.remarks.orEmpty() }
                .ifBlank { detail.audit.locationText }
            BankingCard {
                Text(
                    cspSnapshot?.cspName ?: detail.audit.cspId,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "CSP Code: ${detail.audit.cspId} · Branch: ${cspSnapshot?.branchName.orEmpty()} [${cspSnapshot?.branchCode.orEmpty()}]",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
                if (cspSnapshot?.mainKoContact?.isNotBlank() == true) {
                    Text(
                        "Contact No: ${cspSnapshot.mainKoContact}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted
                    )
                }
                if (resolvedAddress.isNotBlank()) {
                    Text(
                        "Address: $resolvedAddress",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted
                    )
                }
                Text(
                    "Audit Date: ${detail.audit.auditDate} · Auditor: ${detail.audit.inspectorName.ifBlank { "Supervisor" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = { showDiscard = true },
                    enabled = !discarding,
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Icon(
                        AppIcons.Trash,
                        contentDescription = null,
                        tint = StatusDanger,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Discard this audit", color = StatusDanger, style = MaterialTheme.typography.labelMedium)
                }
            }

            BankingCard(borderColor = if (openedValue == "YES") AccentEmerald else AccentBlue) {
                Text("Is the CSP open or closed?", style = MaterialTheme.typography.titleSmall)
                Text(
                    "This is recorded before the audit form starts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
                Spacer(Modifier.height(8.dp))
                Box {
                    OutlinedButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            when (openedValue) {
                                "YES" -> "Yes — CSP is open"
                                "NO" -> "No — CSP is closed"
                                else -> "Select Yes or No"
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Icon(AppIcons.ChevronDown, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Yes — CSP is open") },
                            onClick = { opened = "YES"; menuOpen = false }
                        )
                        DropdownMenuItem(
                            text = { Text("No — CSP is closed") },
                            onClick = { opened = "NO"; menuOpen = false }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = {
                        Text(
                            if (openedValue == "NO") "Remarks (mandatory)"
                            else "Remarks (optional)"
                        )
                    },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                if (openedValue == "NO" && remarks.isBlank()) {
                    Text(
                        "Add a remark explaining why the CSP was closed.",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusDanger
                    )
                }
            }

            BankingCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Auditor selfie",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            if (openedValue == "NO") "Optional while the CSP is closed"
                            else "Mandatory while the CSP is open",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (openedValue == "YES" && selfieItems.isEmpty()) StatusDanger else SlateMuted
                        )
                    }
                    if (selfieItems.isNotEmpty()) {
                        StatusBadge("Captured", StatusSuccess, StatusSuccessBg)
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (selfieItems.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        selfieItems.take(3).forEach { item ->
                            AuditImageThumb(
                                uri = item.uri,
                                modifier = Modifier.size(72.dp),
                                onClick = { previewSelfieUri = item.uri }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    selfieItems.forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                item.displayName.ifBlank { "Selfie" },
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { auditViewModel.removeEvidence(item.id) }) {
                                Text("Remove", color = StatusDanger, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = { captureSelfie() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentIndigo,
                        contentColor = Color.White
                    )
                ) {
                    Icon(AppIcons.Camera, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Take selfie")
                }
                if (openedValue == "YES" && selfieItems.isEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Capture the selfie to continue.",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusDanger
                    )
                }
            }

            Text(
                "GPS is best effort. You can continue even if location permission is denied.",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
        }

        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Button(
                onClick = {
                    if (!canContinue || saving) return@Button
                    saving = true
                    val updated = sectionState.copy(
                        answers = sectionState.answers + mapOf(
                            "csp_opened" to openedValue,
                            "csp_opening_remarks" to remarks.trim()
                        )
                    )
                    auditViewModel.saveSection(auditId, AuditSectionCodes.VISIT, updated) { result ->
                        saving = false
                        if (result is com.cspmonitor.app.data.repository.AuditSaveResult.Success) {
                            onContinue()
                        }
                    }
                },
                enabled = canContinue && !saving,
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = Color.White),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                } else {
                    Icon(AppIcons.ArrowRight, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(if (saving) "Saving…" else "Continue to audit form")
            }
        }
    }

    if (showDiscard) {
        AuditColorDialog(
            title = "Discard this audit?",
            accent = StatusDanger,
            soft = StatusDangerBg,
            icon = AppIcons.Trash,
            onDismissRequest = { if (!discarding) showDiscard = false },
            confirmLabel = if (discarding) "Discarding…" else "Discard",
            confirmColor = StatusDanger,
            confirmEnabled = !discarding,
            onConfirm = {
                if (discarding) return@AuditColorDialog
                discarding = true
                auditViewModel.deleteDraft(auditId) { discarding = false; onBack() }
            }
        ) {
            Text(
                "The draft, its answers and any captured photos are removed. This cannot be undone.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
