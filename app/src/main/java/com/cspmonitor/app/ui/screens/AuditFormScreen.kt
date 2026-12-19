package com.cspmonitor.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.cspmonitor.app.audit.*
import com.cspmonitor.app.data.db.AuditEvidenceEntity
import com.cspmonitor.app.data.db.CspOperatorEntity
import com.cspmonitor.app.data.db.CspPointEntity
import com.cspmonitor.app.data.repository.ReportCalculator
import com.cspmonitor.app.data.repository.toRef
import com.cspmonitor.app.ui.components.BankingCard
import com.cspmonitor.app.ui.components.FrontSelfieCameraDialog
import com.cspmonitor.app.ui.components.PageHeader
import com.cspmonitor.app.ui.components.showDatePicker
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.AuditViewModel
import java.util.UUID

private fun shortSectionTitle(code: String): String = when (code) {
    AuditSectionCodes.VISIT -> "CSP Info"
    AuditSectionCodes.SIGNAGE -> "Banners"
    AuditSectionCodes.MAIN_KO -> "Main KO"
    AuditSectionCodes.SUB_KO -> "Sub KO"
    AuditSectionCodes.EQUIPMENT -> "Equipment"
    AuditSectionCodes.CASH -> "Cash"
    AuditSectionCodes.CUSTOMER -> "Feedback"
    AuditSectionCodes.FRAUD_FLAGS -> "Fraud"
    else -> "Photos"
}

private fun evidenceNote(sectionCode: String): String? = when (sectionCode) {
    AuditSectionCodes.CASH -> "Optional: attach the cash drawer photo."
    AuditSectionCodes.FRAUD_FLAGS -> "Optional: attach a photo of anything that supports a flag."
    else -> null
}

/**
 * Sections that keep one shared bottom evidence block.
 * Step 5 uses per-item device photo capture, and Step 9 has progressive Room Photo boxes.
 */
private fun sectionKeepsEvidenceBlock(sectionCode: String): Boolean = when (sectionCode) {
    AuditSectionCodes.CASH,
    AuditSectionCodes.FRAUD_FLAGS -> true
    else -> false
}

@Composable
fun AuditFormScreen(
    auditViewModel: AuditViewModel,
    auditId: Long,
    initialSection: String? = null,
    adminEdit: Boolean = false,
    onBack: () -> Unit,
    onPreview: () -> Unit
) {
    LaunchedEffect(auditId) { auditViewModel.selectAudit(auditId) }
    val details by auditViewModel.details.collectAsState()
    val context = LocalContext.current
    AuditMessages(auditViewModel)

    val detail = details
    if (detail == null || detail.audit.id != auditId) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val audit = detail.audit
    val readOnly = audit.status != AuditStatus.DRAFT && !adminEdit
    val lockedEdit = audit.status != AuditStatus.DRAFT && adminEdit
    val operators = remember(detail.operators) { detail.operators.map { it.toRef() } }
    val evidence = detail.evidence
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

    var states by remember(auditId) { mutableStateOf<Map<String, AuditSectionState>?>(null) }
    LaunchedEffect(auditId, detail.sections) {
        if (states == null) {
            states = detail.sections.associate { it.sectionCode to AuditJson.decodeSection(it.dataJson) }
        }
    }
    val stateMap = states
    if (stateMap == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val sectionList = remember { AuditSchema.sections.sortedBy { it.sortOrder } }
    var sectionIndex by rememberSaveable(auditId) {
        mutableIntStateOf(
            sectionList.indexOfFirst { it.code == initialSection }.takeIf { it >= 0 } ?: 0
        )
    }
    val section = sectionList[sectionIndex.coerceIn(sectionList.indices)]
    val sectionState = stateMap[section.code] ?: AuditSectionState()
    val (sectionAccent, sectionSoft) = auditSectionAccent(section.sortOrder)

    var pendingTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingCameraUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var pendingCameraFile by remember { mutableStateOf<java.io.File?>(null) }
    var showFrontSelfieCamera by remember { mutableStateOf(false) }
    var selfieFile by remember { mutableStateOf<java.io.File?>(null) }
    var selfieUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var previewPhoto by remember { mutableStateOf<AuditEvidenceEntity?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val target = pendingTarget
        val uri = pendingCameraUri
        pendingTarget = null
        pendingCameraUri = null
        if (success && uri != null && target != null) {
            val desc = if (target.first == AuditSectionCodes.EVIDENCE) {
                "Room photo"
            } else {
                ""
            }
            auditViewModel.attachEvidence(
                auditId = auditId,
                sectionCode = target.first,
                uri = uri,
                evidenceType = com.cspmonitor.app.audit.AuditEvidenceType.PHOTO,
                description = desc,
                fieldKey = target.second
            )
        } else {
            com.cspmonitor.app.utils.AuditEvidenceFiles.deleteQuietly(pendingCameraFile)
        }
        pendingCameraFile = null
    }

    fun launchCamera(target: Pair<String, String>) {
        pendingTarget = target
        val (file, uri) = com.cspmonitor.app.utils.AuditEvidenceFiles.newPhotoUri(
            context,
            auditId,
            target.second
        )
        pendingCameraFile = file
        pendingCameraUri = uri
        cameraLauncher.launch(uri)
    }

    fun openFrontSelfieCamera() {
        val (file, uri) = com.cspmonitor.app.utils.AuditEvidenceFiles.newPhotoUri(
            context,
            auditId,
            "selfie"
        )
        selfieFile = file
        selfieUri = uri
        showFrontSelfieCamera = true
    }

    val selfiePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) openFrontSelfieCamera()
        else Toast.makeText(
            context,
            "Camera permission is required for the front-camera auditor selfie.",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun launchFrontSelfie() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) openFrontSelfieCamera()
        else selfiePermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    if (showFrontSelfieCamera && selfieFile != null && selfieUri != null) {
        FrontSelfieCameraDialog(
            targetFile = selfieFile!!,
            targetUri = selfieUri!!,
            onCaptured = { _, uri ->
                showFrontSelfieCamera = false
                selfieFile = null
                selfieUri = null
                auditViewModel.attachEvidence(
                    auditId = auditId,
                    sectionCode = AuditSectionCodes.VISIT,
                    uri = uri,
                    evidenceType = com.cspmonitor.app.audit.AuditEvidenceType.PHOTO,
                    description = "Auditor selfie",
                    fieldKey = "selfie"
                )
            },
            onDismiss = {
                showFrontSelfieCamera = false
                com.cspmonitor.app.utils.AuditEvidenceFiles.deleteQuietly(selfieFile)
                selfieFile = null
                selfieUri = null
            }
        )
    }

    previewPhoto?.let { item ->
        AuditPhotoViewerDialog(
            uri = item.uri,
            title = item.description.ifBlank { item.displayName }.ifBlank { "Photo preview" },
            onDismiss = { previewPhoto = null }
        )
    }


    fun updateState(code: String, transform: (AuditSectionState) -> AuditSectionState) {
        val current = states ?: return
        states = current + (code to transform(current[code] ?: AuditSectionState()))
    }

    fun setAnswer(key: String, value: String) {
        updateState(section.code) { it.copy(answers = it.answers + (key to value)) }
    }

    fun setRecords(records: List<AuditRecord>) {
        updateState(section.code) { it.copy(records = records) }
    }

    fun saveCurrent(action: (() -> Unit)? = null) {
        val latest = states?.get(section.code) ?: return
        auditViewModel.saveSection(auditId, section.code, latest) { result ->
            if (result is com.cspmonitor.app.data.repository.AuditSaveResult.Success) {
                action?.invoke()
            }
        }
    }

    fun selectSection(index: Int) {
        if (index == sectionIndex || readOnly) {
            sectionIndex = index
            return
        }
        saveCurrent { sectionIndex = index }
    }

    fun leaveForm() {
        if (!readOnly && states != null) {
            saveCurrent { onBack() }
        } else {
            onBack()
        }
    }
    BackHandler { leaveForm() }

    fun captureLocation() {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        val location = providers.firstNotNullOfOrNull { provider ->
            runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
        }
        if (location != null) {
            auditViewModel.updateLocation(
                auditId,
                location.latitude,
                location.longitude,
                "GPS ±${location.accuracy.toInt()} m"
            )
            Toast.makeText(context, "Visit location captured", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(
                context,
                "Location unavailable. The audit can continue without GPS.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) captureLocation()
        else Toast.makeText(
            context,
            "Location permission denied. The audit can continue without GPS.",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    val completions = AuditProgress.evaluateAll(stateMap, operators)
    val overall = AuditProgress.overall(completions)
    val risk = AuditRiskEngine.evaluate(stateMap)
    val currentCompletion = completions.firstOrNull { it.code == section.code }
    val sectionIssues = remember(stateMap, operators, evidence, section.code) {
        AuditValidator.validate(
            sections = stateMap,
            operators = operators,
            evidenceCounts = evidence.groupingBy { it.sectionCode }.eachCount(),
            evidenceFieldCounts = evidence.groupingBy { "${it.sectionCode}:${it.fieldKey}" }
                .eachCount()
        ).issues.filter { it.sectionCode == section.code }
    }
    var showMissing by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PageHeader(
            title = audit.auditCode,
            subtitle = "${audit.cspId} · ${audit.auditDate} · ${audit.inspectorName.ifBlank { "Supervisor" }}",
            onBack = { leaveForm() }
        ) {
            if (!readOnly) {
                TextButton(onClick = { saveCurrent { onPreview() } }) {
                    Text("Preview", color = EmeraldPrimary, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Coloured hero: step identity, live progress and the step rail.
        Surface(
            color = sectionSoft,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(
                bottomStart = 24.dp,
                bottomEnd = 24.dp
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .background(sectionAccent, androidx.compose.foundation.shape.RoundedCornerShape(13.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "${section.sortOrder}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                "STEP ${section.sortOrder} OF ${sectionList.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = sectionAccent,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                section.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        AuditStatusChip(audit.status)
                        Spacer(Modifier.height(3.dp))
                        AuditRiskChip(risk.status)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Step progress ${currentCompletion?.percent ?: 0}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = SlateMuted
                    )
                    Text(
                        "Overall ${overall}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldPrimary
                    )
                }
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { (overall.coerceIn(0, 100)) / 100f },
                    modifier = Modifier.fillMaxWidth().height(7.dp),
                    color = EmeraldVibrant,
                    trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sectionList.forEachIndexed { index, spec ->
                        val completion = completions.firstOrNull { it.code == spec.code }
                        val (specAccent, specSoftChip) = auditSectionAccent(spec.sortOrder)
                        val current = index == sectionIndex
                        val complete = completion?.status == AuditSectionStatus.COMPLETE
                        Surface(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                            color = when {
                                current -> specAccent
                                complete -> specSoftChip
                                else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                            },
                            border = if (!current && !complete) {
                                androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            } else null,
                            modifier = Modifier.height(32.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .clickable { selectSection(index) }
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    if (complete && !current) "✓" else "${spec.sortOrder}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (current) Color.White else specAccent
                                )
                                Text(
                                    shortSectionTitle(spec.code),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (current) Color.White else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        if (readOnly) {
            BankingCard(
                containerColor = StatusWarningBg,
                borderColor = StatusWarning,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    "This audit is ${AuditStatus.label(audit.status).lowercase()} and read-only. Submitted records cannot be silently edited.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusWarning
                )
            }
        } else if (lockedEdit) {
            BankingCard(
                containerColor = AccentVioletSoft,
                borderColor = AccentViolet,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    "Administrator edit mode. Saving creates revision ${audit.revisionNumber + 1} and is recorded in the audit trail.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AccentViolet
                )
            }
        }

        val formListState = rememberLazyListState()
        LaunchedEffect(sectionIndex, section.code) {
            formListState.scrollToItem(0)
        }
        LazyColumn(
            state = formListState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (section.code == AuditSectionCodes.VISIT) {
                val resolvedAddress = sectionState.answers["csp_address"].orEmpty()
                    .ifBlank { cspSnapshot?.remarks.orEmpty() }
                    .ifBlank { audit.locationText }
                val contactNo = mainKo?.contactNumber?.takeIf { it.isNotBlank() }
                    ?: cspSnapshot?.mainKoContact.orEmpty()
                item {
                    BankingCard(borderColor = sectionAccent.copy(alpha = 0.35f)) {
                        Text(
                            "CSP Basic Info (Auto-filled)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = sectionAccent
                        )
                        Spacer(Modifier.height(6.dp))
                        AuditReadOnlyRow("CSP Name", cspSnapshot?.cspName?.ifBlank { audit.cspId } ?: audit.cspId)
                        AuditReadOnlyRow("CSP Code", audit.cspId)
                        AuditReadOnlyRow("Branch Name", cspSnapshot?.branchName.orEmpty().ifBlank { "—" })
                        AuditReadOnlyRow("Branch Code", cspSnapshot?.branchCode.orEmpty().ifBlank { "—" })
                        AuditReadOnlyRow("Address", resolvedAddress.ifBlank { "—" })
                        AuditReadOnlyRow("Contact No", contactNo.ifBlank { "—" })
                        AuditReadOnlyRow("Audit Date", audit.auditDate)
                        AuditReadOnlyRow("Auditor Name", audit.inspectorName.ifBlank { "Supervisor" })
                        AuditReadOnlyRow(
                            "Visit time",
                            audit.visitTimestamp?.let { ReportCalculator.formatTimestamp12Hr(it) } ?: "Not recorded"
                        )
                        if (cspSnapshot?.bcName?.isNotBlank() == true) {
                            AuditReadOnlyRow("BC Name", cspSnapshot.bcName)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                AppIcons.ShieldCheck,
                                contentDescription = null,
                                tint = AccentBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (audit.latitude != null && audit.longitude != null) {
                                        "GPS: %.5f, %.5f".format(audit.latitude, audit.longitude)
                                    } else "GPS: not captured",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (audit.locationText.isNotBlank()) {
                                    Text(audit.locationText, style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                                }
                            }
                            if (!readOnly) {
                                OutlinedButton(onClick = {
                                    if (hasLocationPermission()) captureLocation()
                                    else permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                                }) { Text("Capture") }
                            }
                        }
                        Text(
                            "Location is optional. Denied permission does not block the audit.",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                        Spacer(Modifier.height(8.dp))
                        val openedAnswer = sectionState.answers["csp_opened"].orEmpty()
                        AuditReadOnlyRow(
                            "CSP open / closed",
                            when (openedAnswer) {
                                "YES" -> "Yes — open"
                                "NO" -> "No — closed"
                                else -> "Not recorded"
                            }
                        )
                        if (sectionState.answers["csp_opening_remarks"].orEmpty().isNotBlank()) {
                            AuditReadOnlyRow(
                                "Opening remarks",
                                sectionState.answers["csp_opening_remarks"].orEmpty()
                            )
                        }
                        val selfieEvidence = evidence.filter {
                            it.sectionCode == AuditSectionCodes.VISIT && it.fieldKey == "selfie"
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Auditor selfie (Front camera)",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                if (selfieEvidence.isEmpty()) "Not captured" else "Captured (${selfieEvidence.size})",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = if (selfieEvidence.isEmpty()) StatusDanger else StatusSuccess
                            )
                        }
                        if (selfieEvidence.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                selfieEvidence.take(3).forEach { item ->
                                    AuditImageThumb(
                                        uri = item.uri,
                                        modifier = Modifier.size(64.dp),
                                        onClick = { previewPhoto = item }
                                    )
                                }
                            }
                        }
                        if (!readOnly) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { launchFrontSelfie() },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(AppIcons.Camera, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (selfieEvidence.isEmpty()) "Take selfie (Front camera)" else "Retake selfie")
                            }
                        }
                    }
                }
            }

            if (section.code != AuditSectionCodes.SUB_KO &&
                section.code != AuditSectionCodes.CUSTOMER &&
                section.code != AuditSectionCodes.FRAUD_FLAGS &&
                section.code != AuditSectionCodes.EVIDENCE
            ) {
                val questionNumbers = buildMap {
                    var qNum = 0
                    section.fields.forEach { field ->
                        val isSubFollowUp = (field.key.endsWith("_remarks") || field.key.endsWith("_commitment")) &&
                            field.key != "discrepancy_remarks"
                        if (!isSubFollowUp) {
                            qNum++
                            put(field.key, qNum)
                        }
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        section.fields
                            .filter { AuditFieldVisibility.isVisible(it.key, sectionState.answers) }
                            .forEach { field ->
                                if (section.code == AuditSectionCodes.CASH) {
                                    when (field.key) {
                                        "opening_cash" -> {
                                            AuditSubSectionBanner(
                                                title = "1. Cash Verification",
                                                subtitle = "Items 1 to 6 · Opening, receipts, payments & physical cash",
                                                accent = sectionAccent,
                                                soft = sectionSoft
                                            )
                                        }
                                        "txn_account_opening_count" -> {
                                            AuditCashSummaryCard(sectionState.answers)
                                            Spacer(Modifier.height(2.dp))
                                            AuditSubSectionBanner(
                                                title = "2. Transaction Verification With Slip",
                                                subtitle = "Items 7 to 12 · Account opening, cash deposit & withdrawal slips",
                                                accent = AccentBlue,
                                                soft = AccentBlueSoft
                                            )
                                        }
                                        "locker" -> {
                                            AuditSubSectionBanner(
                                                title = "3. Cash Security & Remarks",
                                                subtitle = "Locker, safe custody & audit notes",
                                                accent = SlateMuted,
                                                soft = SurfaceSubtle
                                            )
                                        }
                                    }
                                }
                                BankingCard {
                                    AuditFormField(
                                        field = field,
                                        questionNumber = questionNumbers[field.key],
                                        value = sectionState.answers[field.key].orEmpty(),
                                        readOnly = readOnly,
                                        onChange = { setAnswer(field.key, it) },
                                        onPickDate = {
                                            showDatePicker(context, sectionState.answers[field.key].orEmpty()) {
                                                setAnswer(field.key, it)
                                            }
                                        }
                                    )
                                    if (supportsFieldEvidence(section.code, field.key) &&
                                        field.type != AuditFieldType.DATE
                                    ) {
                                        AuditFieldEvidenceRow(
                                            evidence = evidence.filter {
                                                it.sectionCode == section.code && it.fieldKey == field.key
                                            },
                                            readOnly = readOnly,
                                            onAdd = if (!readOnly) ({ launchCamera(section.code to field.key) }) else null,
                                            onRemove = if (!readOnly) ({ id -> auditViewModel.removeEvidence(id) }) else null,
                                            addLabel = if (section.code == AuditSectionCodes.EQUIPMENT) "Capture photo" else "Add photo"
                                        )
                                    }
                                }
                            }
                        if (section.code == AuditSectionCodes.CASH &&
                            section.fields.none { it.key == "txn_account_opening_count" }
                        ) {
                            AuditCashSummaryCard(sectionState.answers)
                        }
                        if (section.note.isNotBlank()) {
                            Text(section.note, style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                        }
                    }
                }
            }

            if (section.code == AuditSectionCodes.EVIDENCE) {
                val roomPhotos = evidence
                    .filter { it.sectionCode == AuditSectionCodes.EVIDENCE }
                    .sortedBy { it.capturedAt }
                    .take(5)
                item {
                    AuditSubSectionBanner(
                        title = "Room & Counter Photographs (${roomPhotos.size} / 5)",
                        subtitle = "Capture up to 5 photos one by one. Tap a photo to view or delete it.",
                        accent = sectionAccent,
                        soft = sectionSoft
                    )
                }
                items(roomPhotos.size) { index ->
                    val photo = roomPhotos[index]
                    BankingCard(borderColor = sectionAccent.copy(alpha = 0.45f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Room Photo ${index + 1}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = sectionAccent
                            )
                            Text(
                                photo.displayName.ifBlank { "Captured" },
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        AuditImageThumb(
                            uri = photo.uri,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(12.dp)),
                            maxDim = 960,
                            onClick = { previewPhoto = photo }
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { previewPhoto = photo },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("View image")
                            }
                            if (!readOnly) {
                                OutlinedButton(
                                    onClick = { auditViewModel.removeEvidence(photo.id) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusDanger)
                                ) {
                                    Icon(AppIcons.Trash, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Delete")
                                }
                            }
                        }
                    }
                }
                if (roomPhotos.size < 5 && !readOnly) {
                    val nextSlot = roomPhotos.size + 1
                    item {
                        BankingCard(
                            containerColor = sectionSoft.copy(alpha = 0.45f),
                            borderColor = sectionAccent
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        launchCamera(AuditSectionCodes.EVIDENCE to "room_photo_$nextSlot")
                                    }
                                    .padding(vertical = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = sectionAccent.copy(alpha = 0.14f),
                                    modifier = Modifier.size(56.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            AppIcons.Camera,
                                            contentDescription = "Capture room photo",
                                            tint = sectionAccent,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    "Click to capture Room Photo $nextSlot of 5",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = sectionAccent
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "After capturing, View and Delete options plus the next photo box appear automatically.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateMuted
                                )
                            }
                        }
                    }
                } else if (roomPhotos.isEmpty()) {
                    item {
                        AuditEmptyState("No room photos", "No room photos were captured for this audit.")
                    }
                }
            }

            if (section.code == AuditSectionCodes.SUB_KO) {
                val subs = operators.filter { it.role == AuditRoles.SUB_KO }
                val subKoQuestionNumbers = buildMap {
                    var qNum = 0
                    AuditSubKoFields.all.forEach { field ->
                        if (!field.key.endsWith("_remarks")) {
                            qNum++
                            put(field.key, qNum)
                        }
                    }
                }
                if (subs.isEmpty()) {
                    item {
                        AuditEmptyState(
                            "No active Sub KO",
                            "Step 4 is marked N/A for this CSP. This does not block submission."
                        )
                    }
                }
                items(subs.size) { index ->
                    val op = subs[index]
                    BankingCard {
                        Text(
                            "Sub KO ${op.slotIndex}: ${op.name}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            "Loaded from the CSP profile. Name and contact can be corrected.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted
                        )
                        Spacer(Modifier.height(6.dp))
                        AuditSubKoFields.all
                            .filter { AuditFieldVisibility.isVisible(AuditSubKoFields.answerKey(op.slotIndex, it.key), sectionState.answers) }
                            .forEach { field ->
                                val key = AuditSubKoFields.answerKey(op.slotIndex, field.key)
                                val numPrefix = subKoQuestionNumbers[field.key]?.let { "$it. " } ?: ""
                                val label = numPrefix + if (field.required) "${field.label} *" else field.label
                                when (field.type) {
                                    AuditFieldType.TEXT -> AuditTextAnswer(
                                        label = label,
                                        value = sectionState.answers[key].orEmpty(),
                                        enabled = !readOnly,
                                        singleLine = field.key == AuditSubKoFields.NAME ||
                                            field.key == AuditSubKoFields.CONTACT,
                                        onValueChange = { setAnswer(key, it) }
                                    )
                                    AuditFieldType.DATE -> AuditDateAnswer(
                                        label = label,
                                        value = sectionState.answers[key].orEmpty(),
                                        enabled = !readOnly,
                                        onPick = {
                                            showDatePicker(context, sectionState.answers[key].orEmpty()) {
                                                setAnswer(key, it)
                                            }
                                        }
                                    )
                                    else -> AuditChoiceField(
                                        label = label,
                                        value = sectionState.answers[key].orEmpty(),
                                        options = field.type.options(),
                                        enabled = !readOnly,
                                        onSelect = { setAnswer(key, it) }
                                    )
                                }
                                if (field.type == AuditFieldType.YES_NO) {
                                    AuditFieldEvidenceRow(
                                        evidence = evidence.filter {
                                            it.sectionCode == AuditSectionCodes.SUB_KO && it.fieldKey == key
                                        },
                                        readOnly = readOnly,
                                        onAdd = if (!readOnly) ({ launchCamera(AuditSectionCodes.SUB_KO to key) }) else null,
                                        onRemove = if (!readOnly) ({ id -> auditViewModel.removeEvidence(id) }) else null
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                            }
                    }
                }
            }

            if (section.code == AuditSectionCodes.CUSTOMER) {
                val feedback = sectionState.records.filter { it.type == AuditRecordType.FEEDBACK }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Customer feedback entries", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${feedback.size} of ${AuditFeedbackFields.MAX_ENTRIES} entries",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted
                            )
                        }
                        if (!readOnly && feedback.size < AuditFeedbackFields.MAX_ENTRIES) {
                            TextButton(onClick = {
                                setRecords(
                                    sectionState.records + AuditRecord(
                                        id = UUID.randomUUID().toString(),
                                        type = AuditRecordType.FEEDBACK
                                    )
                                )
                            }) { Text("Add entry") }
                        }
                    }
                }
                if (feedback.isEmpty()) {
                    item {
                        Text(
                            "No feedback entries. You may submit an audit with zero entries.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted
                        )
                    }
                }
                items(feedback.size) { index ->
                    val record = feedback[index]
                    fun updateRecord(transform: (Map<String, String>) -> Map<String, String>) {
                        setRecords(
                            sectionState.records.map {
                                if (it.id == record.id) it.copy(values = transform(it.values)) else it
                            }
                        )
                    }
                    val autoFlagged = record.values[AuditFeedbackFields.EXTRA] == "YES" ||
                        record.values[AuditFeedbackFields.RECEIPT] == "NO"
                    BankingCard(
                        borderColor = if (autoFlagged) StatusDanger else SlateBorder
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Customer ${index + 1}", style = MaterialTheme.typography.titleSmall)
                            if (!readOnly) {
                                TextButton(onClick = {
                                    setRecords(sectionState.records.filter { it.id != record.id })
                                }) { Text("Remove", color = StatusDanger) }
                            }
                        }
                        if (autoFlagged) {
                            Text(
                                "Auto-flagged: extra charges taken or receipt not provided.",
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusDanger
                            )
                        }
                        AuditTextAnswer(
                            label = "1. Customer name *",
                            value = record.values[AuditFeedbackFields.CUSTOMER_NAME].orEmpty(),
                            enabled = !readOnly,
                            onValueChange = { updateRecord { values -> values + (AuditFeedbackFields.CUSTOMER_NAME to it) } }
                        )
                        Spacer(Modifier.height(4.dp))
                        AuditTextAnswer(
                            label = "2. Contact number",
                            value = record.values[AuditFeedbackFields.CONTACT].orEmpty(),
                            enabled = !readOnly,
                            singleLine = true,
                            onValueChange = { updateRecord { values -> values + (AuditFeedbackFields.CONTACT to it) } }
                        )
                        Spacer(Modifier.height(4.dp))
                        AuditTextAnswer(
                            label = "3. Feedback",
                            value = record.values[AuditFeedbackFields.FEEDBACK].orEmpty(),
                            enabled = !readOnly,
                            onValueChange = { updateRecord { values -> values + (AuditFeedbackFields.FEEDBACK to it) } }
                        )
                        Spacer(Modifier.height(4.dp))
                        AuditChoiceField(
                            label = "4. Receipt provided *",
                            value = record.values[AuditFeedbackFields.RECEIPT].orEmpty(),
                            options = AuditFieldType.YES_NO.options(),
                            enabled = !readOnly,
                            onSelect = { updateRecord { values -> values + (AuditFeedbackFields.RECEIPT to it) } }
                        )
                        Spacer(Modifier.height(4.dp))
                        AuditChoiceField(
                            label = "5. Extra charges taken *",
                            value = record.values[AuditFeedbackFields.EXTRA].orEmpty(),
                            options = AuditFieldType.YES_NO.options(),
                            enabled = !readOnly,
                            onSelect = { updateRecord { values -> values + (AuditFeedbackFields.EXTRA to it) } }
                        )
                    }
                }
            }

            if (section.code == AuditSectionCodes.FRAUD_FLAGS) {
                item {
                    Text(
                        "Select all applicable fraud indicators observed during the audit. Indicators are observations, not proof of fraud.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted
                    )
                }
                items(AuditFraudFlags.all.size) { index ->
                    val flag = AuditFraudFlags.all[index]
                    val checked = sectionState.answers[flag.key] == "YES"
                    BankingCard(
                        borderColor = if (checked) StatusDanger else SlateBorder
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { selected ->
                                    if (!readOnly) setAnswer(flag.key, if (selected) "YES" else "NO")
                                },
                                enabled = !readOnly,
                                colors = CheckboxDefaults.colors(checkedColor = StatusDanger)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "${index + 1}. ${flag.label}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (checked) StatusDanger else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                item {
                    BankingCard {
                        AuditTextAnswer(
                            label = "${AuditFraudFlags.all.size + 1}. Additional remarks",
                            value = sectionState.answers["remarks"].orEmpty(),
                            enabled = !readOnly,
                            onValueChange = { setAnswer("remarks", it) }
                        )
                    }
                }
            }

            if (sectionKeepsEvidenceBlock(section.code)) {
                item {
                    BankingCard(borderColor = sectionAccent) {
                        AuditEvidenceBlock(
                            sectionCode = section.code,
                            evidence = evidence,
                            readOnly = readOnly,
                            note = evidenceNote(section.code),
                            fieldKeyFilter = "section",
                            onAttach = if (!readOnly) ({ launchCamera(section.code to "section") }) else null,
                            onRemove = if (!readOnly) ({ id -> auditViewModel.removeEvidence(id) }) else null
                        )
                    }
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        val latest = states?.get(section.code) ?: return@OutlinedButton
                        if (readOnly) return@OutlinedButton
                        auditViewModel.saveDraft(auditId, section.code, latest)
                    },
                    enabled = !readOnly,
                    modifier = Modifier.weight(1f)
                ) { Text("Save draft") }
                OutlinedButton(
                    onClick = { if (sectionIndex > 0) selectSection(sectionIndex - 1) },
                    enabled = sectionIndex > 0,
                    modifier = Modifier.weight(1f)
                ) { Text("Previous") }
                Button(
                    onClick = {
                        if (readOnly) {
                            onBack()
                        } else if (lockedEdit && sectionIndex == sectionList.lastIndex) {
                            saveCurrent { onBack() }
                        } else if (sectionIndex < sectionList.lastIndex) {
                            if (sectionIssues.isNotEmpty()) {
                                showMissing = true
                            } else {
                                saveCurrent { sectionIndex++ }
                            }
                        } else {
                            saveCurrent { onPreview() }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary, contentColor = Color.White),
                    modifier = Modifier.weight(1.2f)
                ) {
                    Text(
                        when {
                            readOnly -> "Back"
                            lockedEdit && sectionIndex == sectionList.lastIndex -> "Save & finish"
                            sectionIndex < sectionList.lastIndex -> "Next"
                            else -> "Preview"
                        }
                    )
                    if (!readOnly && (sectionIndex < sectionList.lastIndex || lockedEdit)) {
                        Icon(
                            com.cspmonitor.app.ui.icons.AppIcons.ArrowRight,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }

    if (showMissing) {
        AuditColorDialog(
            title = "Complete step ${section.sortOrder}",
            accent = StatusDanger,
            soft = StatusDangerBg,
            icon = com.cspmonitor.app.ui.icons.AppIcons.AlertCircle,
            onDismissRequest = { showMissing = false },
            confirmLabel = "Review fields",
            confirmColor = StatusDanger,
            onConfirm = { showMissing = false },
            dismissLabel = "Close",
            onDismiss = { showMissing = false }
        ) {
            Text(
                "${sectionIssues.size} mandatory item(s) on this step still need an answer.",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                sectionIssues.take(8).forEach { issue ->
                    Text(
                        "• ${issue.message}",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusDanger
                    )
                }
                if (sectionIssues.size > 8) {
                    Text(
                        "…and ${sectionIssues.size - 8} more",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Save draft stays available, so nothing is lost.",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
        }
    }
}

private fun supportsFieldEvidence(sectionCode: String, fieldKey: String): Boolean {
    if (fieldKey.isBlank() || fieldKey == "remarks" || fieldKey.endsWith("_remarks")) return false
    if (fieldKey.endsWith("_commitment")) return false
    return when (sectionCode) {
        AuditSectionCodes.SIGNAGE, AuditSectionCodes.MAIN_KO -> true
        AuditSectionCodes.EQUIPMENT -> fieldKey in setOf("speaker", "cctv", "atm", "passbook", "fake_note_detector")
        else -> false
    }
}

@Composable
private fun AuditSubSectionBanner(
    title: String,
    subtitle: String,
    accent: Color,
    soft: Color
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = soft,
        border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = accent
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }
        }
    }
}

@Composable
private fun AuditFormField(
    field: AuditFieldSpec,
    questionNumber: Int? = null,
    value: String,
    readOnly: Boolean,
    onChange: (String) -> Unit,
    onPickDate: () -> Unit
) {
    val numPrefix = questionNumber?.let { "$it. " } ?: ""
    val label = numPrefix + if (field.required) "${field.label} *" else field.label
    when (field.type) {
        AuditFieldType.NUMBER -> AuditNumberAnswer(
            label = label,
            value = value,
            enabled = !readOnly,
            onValueChange = onChange
        )
        AuditFieldType.DECIMAL -> AuditDecimalAnswer(
            label = label,
            value = value,
            enabled = !readOnly,
            onValueChange = onChange
        )
        AuditFieldType.DATE -> AuditDateAnswer(
            label = label,
            value = value,
            enabled = !readOnly,
            onPick = onPickDate
        )
        AuditFieldType.TEXT -> AuditTextAnswer(
            label = label,
            value = value,
            enabled = !readOnly,
            placeholder = field.hint,
            onValueChange = onChange
        )
        AuditFieldType.OPTIONS -> AuditChoiceField(
            label = label,
            value = value,
            options = field.options,
            enabled = !readOnly,
            onSelect = onChange
        )
        else -> AuditChoiceField(
            label = label,
            value = value,
            options = field.type.options(),
            enabled = !readOnly,
            onSelect = onChange
        )
    }
}

@Composable
private fun AuditCashSummaryCard(answers: Map<String, String>) {
    val cash = AuditCash.summary(answers)
    val normal = cash.status == AuditCash.NORMAL
    BankingCard(
        borderColor = if (normal) AccentTeal else StatusDanger,
        containerColor = if (normal) SurfaceCard else StatusDangerBg
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Total cash rolling (closing + physical)", style = MaterialTheme.typography.labelMedium, color = SlateMuted)
                Text("₹ %.2f".format(cash.totalRolling), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            AuditCashChip(cash.status)
        }
        Spacer(Modifier.height(6.dp))
        AuditCashFigure("Cash received excess", cash.receivedExcess)
        AuditCashFigure("Cash paid excess", cash.paidExcess)
        AuditCashFigure("Discrepancy (received + paid excess)", cash.discrepancy, emphasise = cash.discrepancy > 0)
        AuditCashFigure("Net difference (received − paid)", cash.netDifference, signed = true)
        if (!cash.reason.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(cash.reason, style = MaterialTheme.typography.bodySmall, color = StatusDanger)
        }
        Text(
            "Discrepancy is computed from the cash rolling formula. It flags a variance for review; it does not by itself prove misconduct.",
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted
        )
    }
}

@Composable
private fun AuditCashFigure(
    label: String,
    value: Double,
    emphasise: Boolean = false,
    signed: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = SlateMuted, modifier = Modifier.weight(1f))
        Text(
            if (signed) "₹ %+.2f".format(value) else "₹ %.2f".format(value),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (emphasise) FontWeight.SemiBold else FontWeight.Normal,
            color = if (emphasise) StatusDanger else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun AuditReadOnlyRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = SlateMuted, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}
