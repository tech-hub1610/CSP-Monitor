package com.cspmonitor.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cspmonitor.app.audit.*
import com.cspmonitor.app.data.db.AuditEvidenceEntity
import com.cspmonitor.app.ui.components.BankingCard
import com.cspmonitor.app.ui.components.SelectAllOutlinedTextField
import com.cspmonitor.app.ui.components.StatusBadge
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Distinct accent per audit step so long forms stay easy to scan. */
fun auditSectionAccent(sortOrder: Int): Pair<Color, Color> = when (sortOrder) {
    1 -> AccentEmerald to AccentEmeraldSoft
    2 -> AccentBlue to AccentBlueSoft
    3 -> AccentIndigo to AccentIndigoSoft
    4 -> AccentViolet to AccentVioletSoft
    5 -> AccentTeal to AccentTealSoft
    6 -> AccentRose to AccentRoseSoft
    7 -> AccentCyan to AccentCyanSoft
    8 -> StatusDanger to StatusDangerBg
    else -> AccentAmber to AccentAmberSoft
}

@Composable
fun AuditStatusChip(status: String, modifier: Modifier = Modifier) {
    val (fg, bg) = when (status) {
        AuditStatus.DRAFT -> AccentAmber to AccentAmberSoft
        AuditStatus.SUBMITTED -> AccentBlue to AccentBlueSoft
        AuditStatus.APPROVED -> StatusSuccess to StatusSuccessBg
        AuditStatus.REJECTED -> StatusDanger to StatusDangerBg
        AuditStatus.CORRECTION_REQUESTED -> StatusWarning to StatusWarningBg
        else -> StatusNeutral to StatusNeutralBg
    }
    StatusBadge(AuditStatus.label(status), fg, bg, modifier)
}

@Composable
fun AuditRiskChip(risk: String, modifier: Modifier = Modifier) {
    val (fg, bg) = when (risk) {
        AuditRiskStatus.HIGH -> StatusDanger to StatusDangerBg
        AuditRiskStatus.MEDIUM -> StatusWarning to StatusWarningBg
        AuditRiskStatus.LOW -> StatusSuccess to StatusSuccessBg
        else -> StatusNeutral to StatusNeutralBg
    }
    StatusBadge(AuditRiskStatus.label(risk), fg, bg, modifier)
}

@Composable
fun AuditCashChip(status: String, modifier: Modifier = Modifier) {
    val (fg, bg) = when (status) {
        AuditCash.FRAUD_ACTIVITY -> StatusDanger to StatusDangerBg
        AuditCash.RED_FLAG -> StatusDanger to StatusDangerBg
        else -> StatusSuccess to StatusSuccessBg
    }
    StatusBadge(status, fg, bg, modifier)
}

@Composable
fun AuditCompletionBar(percent: Int, modifier: Modifier = Modifier) {
    Column(modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Overall completion", style = MaterialTheme.typography.labelMedium, color = SlateMuted)
            Text("$percent%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = EmeraldPrimary)
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { (percent.coerceIn(0, 100)) / 100f },
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp),
            color = EmeraldVibrant,
            trackColor = MintSurface
        )
    }
}

@Composable
fun AuditChoiceField(
    label: String,
    value: String,
    options: List<Pair<String, String>>,
    enabled: Boolean = true,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedOption = options.firstOrNull { it.first == value }
    val indicatorColor = when (value) {
        "YES", "PASS" -> StatusSuccess
        "NO", "FAIL" -> StatusDanger
        "NA" -> SlateMuted
        else -> AccentBlue
    }
    val borderColor = when {
        value == "NO" || value == "FAIL" -> StatusDanger.copy(alpha = 0.55f)
        value.isNotBlank() -> EmeraldPrimary.copy(alpha = 0.65f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(6.dp))
        Box(modifier = Modifier.fillMaxWidth()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (enabled) MaterialTheme.colorScheme.surface else SurfaceSubtle,
                border = androidx.compose.foundation.BorderStroke(1.dp, borderColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .let { base ->
                        if (enabled) base.clickable { expanded = true } else base
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (selectedOption != null) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .background(indicatorColor)
                        )
                    }
                    Text(
                        text = selectedOption?.second ?: "Select option",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selectedOption != null) FontWeight.Medium else FontWeight.Normal,
                        color = if (selectedOption != null) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            SlateMuted
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        AppIcons.ChevronDown,
                        contentDescription = "Choose option",
                        tint = if (enabled) EmeraldPrimary else SlateLight,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            DropdownMenu(
                expanded = expanded && enabled,
                onDismissRequest = { expanded = false },
                modifier = Modifier.widthIn(min = 180.dp)
            ) {
                options.forEach { (optionValue, optionLabel) ->
                    val isSelected = value == optionValue
                    DropdownMenuItem(
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    optionLabel,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = when (optionValue) {
                                        "NO", "FAIL" -> if (isSelected) StatusDanger else MaterialTheme.colorScheme.onSurface
                                        "YES", "PASS" -> if (isSelected) StatusSuccess else MaterialTheme.colorScheme.onSurface
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(
                                        AppIcons.Check,
                                        contentDescription = null,
                                        tint = EmeraldPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        },
                        onClick = {
                            expanded = false
                            onSelect(optionValue)
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun AuditTextAnswer(
    label: String,
    value: String,
    enabled: Boolean = true,
    placeholder: String = "",
    singleLine: Boolean = false,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (enabled) onValueChange(it) },
        enabled = enabled,
        label = { Text(label) },
        placeholder = { if (placeholder.isNotBlank()) Text(placeholder) },
        singleLine = singleLine,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    )
}

@Composable
fun AuditNumberAnswer(
    label: String,
    value: String,
    enabled: Boolean = true,
    onValueChange: (String) -> Unit
) {
    SelectAllOutlinedTextField(
        value = value,
        onValueChange = { raw ->
            val filtered = raw.filter { it.isDigit() }
            if (enabled) onValueChange(filtered)
        },
        enabled = enabled,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    )
}

@Composable
fun AuditDecimalAnswer(
    label: String,
    value: String,
    enabled: Boolean = true,
    onValueChange: (String) -> Unit
) {
    SelectAllOutlinedTextField(
        value = value,
        onValueChange = { raw ->
            val filtered = buildString {
                var dot = false
                raw.forEach { char ->
                    when {
                        char.isDigit() -> append(char)
                        char == '.' && !dot -> {
                            dot = true
                            append(char)
                        }
                    }
                }
            }
            if (enabled) onValueChange(filtered)
        },
        enabled = enabled,
        label = { Text(label) },
        prefix = { Text("₹ ") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    )
}

@Composable
fun AuditDateAnswer(
    label: String,
    value: String,
    enabled: Boolean = true,
    onPick: () -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = {},
        readOnly = true,
        enabled = enabled,
        label = { Text(label) },
        placeholder = { Text("YYYY-MM-DD") },
        trailingIcon = {
            if (enabled) {
                IconButton(onClick = onPick) {
                    Icon(AppIcons.Calendar, contentDescription = "Pick date", tint = EmeraldPrimary)
                }
            }
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    )
}

fun AuditFieldType.options(): List<Pair<String, String>> = when (this) {
    AuditFieldType.YES_NO -> listOf("YES" to "Yes", "NO" to "No")
    AuditFieldType.YES_NO_NA -> listOf("YES" to "Yes", "NO" to "No", "NA" to "N/A")
    AuditFieldType.PASS_FAIL_NA -> listOf("PASS" to "Pass", "FAIL" to "Fail", "NA" to "N/A")
    else -> emptyList()
}

fun auditAnswerLabel(value: String): String = when (value) {
    "YES" -> "Yes"
    "NO" -> "No"
    "PASS" -> "Pass"
    "FAIL" -> "Fail"
    "NA" -> "N/A"
    "OWNED" -> "Owned"
    "RENTED" -> "Rented"
    "SHARED" -> "Shared"
    "MOBILE_HOTSPOT" -> "Mobile Hotspot"
    "BROADBAND" -> "Broadband Connection"
    "AIRFIBER" -> "Airfiber Connection"
    "EXCELLENT" -> "Excellent"
    "GOOD" -> "Good"
    "AVERAGE" -> "Average"
    "POOR" -> "Poor"
    else -> value
}

@Composable
fun AuditEvidenceBlock(
    sectionCode: String,
    evidence: List<AuditEvidenceEntity>,
    readOnly: Boolean,
    note: String? = null,
    fieldKeyFilter: String? = null,
    onAttach: (() -> Unit)?,
    onRemove: ((Long) -> Unit)?
) {
    val sectionEvidence = evidence.filter {
        it.sectionCode == sectionCode && (fieldKeyFilter == null || it.fieldKey == fieldKeyFilter)
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Evidence", style = MaterialTheme.typography.titleSmall)
            if (!readOnly && onAttach != null) {
                TextButton(onClick = onAttach) {
                    Icon(AppIcons.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Attach")
                }
            }
        }
        if (!note.isNullOrBlank()) {
            Text(note, style = MaterialTheme.typography.bodySmall, color = SlateMuted)
        }
        if (sectionEvidence.isEmpty()) {
            Text(
                "No evidence attached.",
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        } else {
            sectionEvidence.forEach { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(AppIcons.FilePdf, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            item.displayName.ifBlank { item.uri },
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${item.evidenceType} · ${item.sectionCode}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                    if (!readOnly && onRemove != null) {
                        IconButton(onClick = { onRemove(item.id) }, modifier = Modifier.size(32.dp)) {
                            Icon(AppIcons.Close, contentDescription = "Remove", tint = StatusDanger, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AuditReadOnlySection(
    spec: AuditSectionSpec,
    state: AuditSectionState,
    operators: List<AuditOperatorRef>,
    evidence: List<AuditEvidenceEntity>,
    completion: AuditSectionCompletion?,
    onEdit: (() -> Unit)? = null
) {
    BankingCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("${spec.sortOrder}. ${spec.title}", style = MaterialTheme.typography.titleSmall)
                if (completion != null) {
                    Text(
                        "${AuditSectionStatus.label(completion.status)} · ${completion.percent}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                }
            }
            if (onEdit != null) {
                TextButton(onClick = onEdit) { Text("Edit") }
            }
        }

        if (spec.code == AuditSectionCodes.CASH) {
            val cash = AuditCash.summary(state.answers)
            Spacer(Modifier.height(6.dp))
            AuditSummaryRow("Total cash rolling", "₹ %.2f".format(cash.totalRolling))
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Cash status", style = MaterialTheme.typography.bodySmall, color = SlateMuted, modifier = Modifier.weight(1f))
                AuditCashChip(cash.status)
            }
            if (!cash.reason.isNullOrBlank()) {
                Text(cash.reason, style = MaterialTheme.typography.bodySmall, color = SlateMuted)
            }
        }

        if (spec.code == AuditSectionCodes.SUB_KO) {
            val subs = operators.filter { it.role == AuditRoles.SUB_KO }
            if (subs.isEmpty()) {
                Text("No active Sub KO at audit time (N/A).", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
            } else {
                subs.forEach { op ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Sub KO ${op.slotIndex}: ${op.name} · ${op.contact}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    AuditSubKoFields.all
                        .filter { it.key != AuditSubKoFields.NAME && it.key != AuditSubKoFields.CONTACT }
                        .forEach { field ->
                            val key = AuditSubKoFields.answerKey(op.slotIndex, field.key)
                            val answer = state.answers[key]
                            if (!answer.isNullOrBlank() && AuditFieldVisibility.isVisible(key, state.answers)) {
                                Text(
                                    "${field.label}: ${auditAnswerLabel(answer)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (field.key.endsWith("_remarks")) SlateMuted else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                }
            }
        } else if (spec.code == AuditSectionCodes.CUSTOMER) {
            val feedback = state.records.filter { it.type == AuditRecordType.FEEDBACK }
            if (feedback.isEmpty()) {
                Text("No customer feedback entries recorded.", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
            } else {
                Spacer(Modifier.height(6.dp))
                Text("Customer feedback", style = MaterialTheme.typography.labelMedium, color = SlateMuted)
                feedback.forEachIndexed { index, record ->
                    val name = record.values[AuditFeedbackFields.CUSTOMER_NAME].orEmpty().ifBlank { "Customer" }
                    val contact = record.values[AuditFeedbackFields.CONTACT].orEmpty()
                    Spacer(Modifier.height(4.dp))
                    Text("${index + 1}. $name" + if (contact.isNotBlank()) " · $contact" else "", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    val feedbackText = record.values[AuditFeedbackFields.FEEDBACK].orEmpty()
                    if (feedbackText.isNotBlank()) {
                        Text(feedbackText, style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                    }
                    Text(
                        "Receipt provided: ${auditAnswerLabel(record.values[AuditFeedbackFields.RECEIPT].orEmpty())} · " +
                            "Extra charges: ${auditAnswerLabel(record.values[AuditFeedbackFields.EXTRA].orEmpty())}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                    if (record.values[AuditFeedbackFields.EXTRA] == "YES" ||
                        record.values[AuditFeedbackFields.RECEIPT] == "NO"
                    ) {
                        Text("Auto-flagged for review", style = MaterialTheme.typography.labelSmall, color = StatusDanger)
                    }
                }
            }
        } else if (spec.code == AuditSectionCodes.FRAUD_FLAGS) {
            val flagged = AuditFraudFlags.all.filter { state.answers[it.key] == "YES" }
            Spacer(Modifier.height(4.dp))
            if (flagged.isEmpty()) {
                Text("No fraud indicators selected.", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
            } else {
                flagged.forEach { flag ->
                    Text("• ${flag.label}", style = MaterialTheme.typography.bodySmall, color = StatusDanger)
                }
            }
            val remarks = state.answers["remarks"]
            if (!remarks.isNullOrBlank()) {
                Text("Remarks: $remarks", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            val visibleFields = spec.fields.filter {
                !state.answers[it.key].isNullOrBlank() && AuditFieldVisibility.isVisible(it.key, state.answers)
            }
            if (visibleFields.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                visibleFields.forEach { field ->
                    AuditSummaryRow(
                        field.label,
                        auditAnswerLabel(state.answers[field.key].orEmpty())
                    )
                }
            }
        }

        if (state.remarks.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text("Remarks: ${state.remarks}", style = MaterialTheme.typography.bodySmall)
        }

        val sectionEvidence = evidence.filter { it.sectionCode == spec.code }
        if (sectionEvidence.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Evidence (${sectionEvidence.size})",
                style = MaterialTheme.typography.labelMedium,
                color = SlateMuted
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                sectionEvidence.forEach { item ->
                    AuditImageThumb(uri = item.uri, modifier = Modifier.size(58.dp))
                }
            }
            Text(
                sectionEvidence.joinToString { it.displayName.ifBlank { "Photo" } },
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
        }
    }
}

@Composable
private fun AuditSummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = SlateMuted, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun AuditEmptyState(title: String, subtitle: String) {
    BankingCard {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(AppIcons.ShieldCheck, contentDescription = null, tint = EmeraldVibrant, modifier = Modifier.size(32.dp))
            Spacer(Modifier.height(6.dp))
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SlateMuted)
        }
    }
}

@Composable
fun AuditRiskNotice(risk: AuditRiskResult) {
    BankingCard(containerColor = SurfaceNeutral, borderColor = SlateBorder) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.AlertTriangle, contentDescription = null, tint = StatusWarning, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Column {
                Text("Risk snapshot: ${AuditRiskStatus.label(risk.status)}", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Flags are observations, not proof of fraud. Review determines any finding.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
                if (risk.reasons.isNotEmpty()) {
                    Text(risk.reasons.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = StatusWarning)
                }
            }
        }
    }
}

@Composable
fun AuditMessages(viewModel: com.cspmonitor.app.ui.viewmodel.AuditViewModel) {
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.message.collect { message ->
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

/** Decodes evidence thumbnails off the main thread; missing files show a placeholder. */
@Composable
fun AuditImageThumb(
    uri: String,
    modifier: Modifier = Modifier,
    maxDim: Int = 480,
    contentScale: ContentScale = ContentScale.Crop,
    onClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, uri, maxDim) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val parsed = Uri.parse(uri)
                val opener: () -> java.io.InputStream? = {
                    when (parsed.scheme) {
                        "file" -> parsed.path?.let { File(it).takeIf(File::exists)?.inputStream() }
                        null -> File(uri).takeIf(File::exists)?.inputStream()
                        else -> context.contentResolver.openInputStream(parsed)
                    }
                }
                opener()?.use { input ->
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeStream(input, null, bounds)
                    var sample = 1
                    while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
                    opener()?.use { stream ->
                        BitmapFactory.decodeStream(
                            stream,
                            null,
                            BitmapFactory.Options().apply { inSampleSize = sample }
                        )
                    }
                }
            }.getOrNull()
        }
    }
    val image = bitmap
    val clickableModifier = if (onClick != null) modifier.clickable { onClick() } else modifier
    if (image != null) {
        Image(
            bitmap = image.asImageBitmap(),
            contentDescription = "Evidence photo",
            contentScale = contentScale,
            modifier = clickableModifier.clip(RoundedCornerShape(8.dp))
        )
    } else {
        Box(
            modifier = clickableModifier.clip(RoundedCornerShape(8.dp)).background(SurfaceSubtle),
            contentAlignment = Alignment.Center
        ) {
            Icon(AppIcons.FilePdf, contentDescription = null, tint = SlateLight, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
fun AuditPhotoViewerDialog(
    uri: String,
    title: String = "Photo preview",
    onDismiss: () -> Unit
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            color = Color.Black,
            tonalElevation = 8.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        title.ifBlank { "Photo preview" },
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(AppIcons.Close, contentDescription = "Close", tint = Color.White)
                    }
                }
                AuditImageThumb(
                    uri = uri,
                    maxDim = 1600,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 240.dp, max = 520.dp)
                        .padding(horizontal = 12.dp)
                )
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}

/**
 * Per-field evidence strip used by banners, Main KO, Sub KO and equipment checks.
 * Each checklist answer owns its own photos instead of one shared pile.
 */
@Composable
fun AuditFieldEvidenceRow(
    evidence: List<AuditEvidenceEntity>,
    readOnly: Boolean,
    onAdd: (() -> Unit)?,
    onRemove: ((Long) -> Unit)?,
    addLabel: String = "Add photo"
) {
    var previewUri by remember { mutableStateOf<AuditEvidenceEntity?>(null) }
    previewUri?.let { item ->
        AuditPhotoViewerDialog(
            uri = item.uri,
            title = item.displayName.ifBlank { "Photo" },
            onDismiss = { previewUri = null }
        )
    }

    Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            evidence.take(4).forEach { item ->
                Box {
                    AuditImageThumb(
                        uri = item.uri,
                        modifier = Modifier.size(52.dp),
                        onClick = { previewUri = item }
                    )
                    if (!readOnly && onRemove != null) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = StatusDanger,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(1.dp)
                                .clickable { onRemove.invoke(item.id) }
                        ) {
                            Icon(
                                AppIcons.Close,
                                contentDescription = "Remove photo",
                                tint = Color.White,
                                modifier = Modifier
                                    .size(14.dp)
                                    .padding(2.dp)
                            )
                        }
                    }
                }
            }
            if (evidence.size > 4) {
                Text("+${evidence.size - 4}", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
            }
            if (!readOnly && onAdd != null) {
                OutlinedButton(
                    onClick = onAdd,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(AppIcons.Camera, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (evidence.isEmpty()) addLabel else "Add more", style = MaterialTheme.typography.labelSmall)
                }
            } else if (evidence.isEmpty()) {
                Text("No photo", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
            }
        }
    }
}

@Composable
fun AuditFindingStatusChip(status: String, modifier: Modifier = Modifier) {
    val (fg, bg) = when (status) {
        AuditFindingStatus.OPEN -> StatusDanger to StatusDangerBg
        AuditFindingStatus.IN_PROGRESS -> StatusWarning to StatusWarningBg
        AuditFindingStatus.RESOLVED -> AccentBlue to AccentBlueSoft
        AuditFindingStatus.CLOSED -> StatusSuccess to StatusSuccessBg
        else -> StatusNeutral to StatusNeutralBg
    }
    StatusBadge(AuditFindingStatus.label(status), fg, bg, modifier)
}

@Composable
fun AuditFindingSeverityChip(severity: String, modifier: Modifier = Modifier) {
    val (fg, bg) = when (severity) {
        AuditFindingSeverity.HIGH -> StatusDanger to StatusDangerBg
        AuditFindingSeverity.MEDIUM -> StatusWarning to StatusWarningBg
        AuditFindingSeverity.LOW -> AccentTeal to AccentTealSoft
        else -> StatusNeutral to StatusNeutralBg
    }
    StatusBadge(AuditFindingSeverity.label(severity), fg, bg, modifier)
}

/**
 * Colourful, rounded dialog used across the CSP Audit module so confirmation
 * prompts are visually distinct from the plain system dialogs.
 */
@Composable
fun AuditColorDialog(
    title: String,
    accent: Color,
    soft: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onDismissRequest: () -> Unit,
    confirmLabel: String,
    onConfirm: () -> Unit,
    confirmColor: Color = accent,
    confirmEnabled: Boolean = true,
    dismissLabel: String = "Cancel",
    onDismiss: (() -> Unit)? = onDismissRequest,
    content: @Composable ColumnScope.() -> Unit
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismissRequest) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(soft, RoundedCornerShape(13.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = accent,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(14.dp))
                content()
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss ?: onDismissRequest,
                        modifier = Modifier.weight(1f)
                    ) { Text(dismissLabel) }
                    Button(
                        onClick = onConfirm,
                        enabled = confirmEnabled,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = confirmColor,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.weight(1f)
                    ) { Text(confirmLabel) }
                }
            }
        }
    }
}

/** Soft tinted card used for review outcomes and other audit callouts. */
@Composable
fun AuditActionCard(
    title: String,
    message: String,
    accent: Color,
    soft: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable ColumnScope.() -> Unit = {}
) {
    BankingCard(containerColor = soft, borderColor = accent) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = accent
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(6.dp))
        content()
    }
}

/**
 * Prompts the user to pick PDF or Excel before downloading an audit report.
 */
@Composable
fun AuditDownloadFormatDialog(
    auditCode: String,
    onDismiss: () -> Unit,
    onSelectFormat: (com.cspmonitor.app.export.ExportFormat) -> Unit
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(AccentBlueSoft, RoundedCornerShape(13.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(AppIcons.Download, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Download Report",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentBlue
                        )
                        Text(
                            auditCode,
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "Choose the file type you want to download:",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AccentRoseSoft,
                    border = androidx.compose.foundation.BorderStroke(1.dp, AccentRose.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectFormat(com.cspmonitor.app.export.ExportFormat.PDF) }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(AppIcons.FilePdf, contentDescription = null, tint = AccentRose, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("PDF Document (.pdf)", style = MaterialTheme.typography.titleSmall, color = AccentRose)
                            Text("Formatted audit report with photos & sign-off", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                        }
                        Icon(AppIcons.ChevronRight, contentDescription = null, tint = AccentRose, modifier = Modifier.size(18.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AccentEmeraldSoft,
                    border = androidx.compose.foundation.BorderStroke(1.dp, AccentEmerald.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectFormat(com.cspmonitor.app.export.ExportFormat.XLSX) }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(AppIcons.Export, contentDescription = null, tint = AccentEmerald, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Excel Workbook (.xlsx)", style = MaterialTheme.typography.titleSmall, color = AccentEmerald)
                            Text("Structured spreadsheet of all audit answers & cash data", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                        }
                        Icon(AppIcons.ChevronRight, contentDescription = null, tint = AccentEmerald, modifier = Modifier.size(18.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("Cancel")
                }
            }
        }
    }
}
