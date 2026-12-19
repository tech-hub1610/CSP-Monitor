package com.cspmonitor.app.ui.components

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cspmonitor.app.data.db.CspOperatorEntity
import com.cspmonitor.app.data.db.CspPointEntity
import com.cspmonitor.app.data.db.FollowUpQuickRemarkEntity
import com.cspmonitor.app.data.db.WhatsAppTemplateEntity
import com.cspmonitor.app.data.repository.CspDailyReportStatus
import com.cspmonitor.app.data.repository.CspDaySummary
import com.cspmonitor.app.data.repository.ReportCalculator
import com.cspmonitor.app.data.repository.SaveReportResult
import com.cspmonitor.app.data.repository.TargetStatus
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.CspMonitorViewModel
import com.cspmonitor.app.utils.ContactIntents
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

fun showDatePicker(context: Context, currentIsoDate: String, onDateSelected: (String) -> Unit) {
    val parsed = ReportCalculator.safeParseDate(currentIsoDate)
    DatePickerDialog(
        context,
        { _, year, month, dayOfMonth ->
            val picked = LocalDate.of(year, month + 1, dayOfMonth)
            onDateSelected(picked.format(ReportCalculator.ISO_DATE))
        },
        parsed.year,
        parsed.monthValue - 1,
        parsed.dayOfMonth
    ).show()
}

fun showTimePicker12Hr(context: Context, currentHHmm: String, onTimeSelected: (String) -> Unit) {
    val mins = ReportCalculator.parseHHmmToMinutes(currentHHmm) ?: (18 * 60 + 30)
    TimePickerDialog(
        context,
        { _, hourOfDay, minute ->
            onTimeSelected(String.format(Locale.US, "%02d:%02d", hourOfDay, minute))
        },
        mins / 60,
        mins % 60,
        false // 12-hour AM/PM clock
    ).show()
}

fun formatDisplayDate(isoDate: String, pattern: String = "dd MMM yyyy"): String {
    return runCatching {
        LocalDate.parse(isoDate).format(DateTimeFormatter.ofPattern(pattern))
    }.getOrElse { isoDate }
}

@Composable
fun BankingCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val cardModifier = if (onClick != null) {
        modifier.clickable { onClick() }
    } else modifier

    Surface(
        modifier = cardModifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun PageHeader(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (onBack != null) 4.dp else 16.dp,
                end = 8.dp,
                top = 10.dp,
                bottom = 8.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(AppIcons.ArrowLeft, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface)
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            content = actions
        )
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = SlateMuted,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 2.dp)
    )
}

@Composable
fun ToolRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    badge: String? = null,
    showChevron: Boolean = true,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    iconBackground: Color = MaterialTheme.colorScheme.surfaceVariant,
    badgeTint: Color = MaterialTheme.colorScheme.primary,
    badgeBackground: Color = MaterialTheme.colorScheme.primaryContainer,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconBackground),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SlateMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (badge != null) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelMedium,
                color = badgeTint,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(badgeBackground)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
        if (showChevron) {
            Icon(
                AppIcons.ChevronRight,
                contentDescription = null,
                tint = SlateLight,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
            }
        }
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                Text(actionLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
fun StatusBadge(
    text: String,
    textColor: Color,
    bgColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(bgColor)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ReportStatusBadge(status: CspDailyReportStatus) {
    val (label, fg, bg) = when (status) {
        CspDailyReportStatus.SUBMITTED -> Triple("Submitted", StatusSuccess, StatusSuccessBg)
        CspDailyReportStatus.PARTIAL -> Triple("Partial", StatusWarning, StatusWarningBg)
        CspDailyReportStatus.LATE -> Triple("Late", StatusDanger, StatusDangerBg)
        CspDailyReportStatus.ZERO_REPORT -> Triple("Zero Report", StatusInfo, StatusInfoBg)
        CspDailyReportStatus.NOT_REPORTED -> Triple("Not Reported", StatusNeutral, StatusNeutralBg)
        CspDailyReportStatus.DRAFT -> Triple("Draft", StatusInfo, StatusInfoBg)
        CspDailyReportStatus.PENDING -> Triple("Pending", StatusWarning, StatusWarningBg)
        CspDailyReportStatus.INACTIVE -> Triple("Inactive", StatusNeutral, StatusNeutralBg)
    }
    StatusBadge(label, fg, bg)
}

@Composable
fun TargetStatusBadge(status: TargetStatus) {
    val (label, fg, bg) = when (status) {
        TargetStatus.ACHIEVED -> Triple("Target Achieved", StatusSuccess, StatusSuccessBg)
        TargetStatus.IN_PROGRESS -> Triple("In Progress", StatusInfo, StatusInfoBg)
        TargetStatus.NOT_ACHIEVED -> Triple("Target Pending", StatusDanger, StatusDangerBg)
        TargetStatus.NO_TARGET -> Triple("No Target", StatusNeutral, StatusNeutralBg)
    }
    StatusBadge(label, fg, bg)
}

@Composable
fun CompactKpiCard(
    label: String,
    value: String,
    icon: ImageVector,
    accentColor: Color = EmeraldPrimary,
    bgTint: Color = MintSurface,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    BankingCard(
        modifier = modifier,
        onClick = onClick,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(15.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium.merge(TabularNumberStyle),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun QuickIconActionChip(
    label: String,
    icon: ImageVector,
    tint: Color = EmeraldPrimary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ParameterBarChart(
    items: List<Triple<String, Int, Int>>, // label, achieved, target
    modifier: Modifier = Modifier
) {
    val maxVal = (items.maxOfOrNull { maxOf(it.second, it.third) } ?: 1).coerceAtLeast(1)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (label, achieved, target) ->
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = if (target > 0) "$achieved / $target (${(achieved * 100) / target}%)" else "$achieved achieved",
                        style = MaterialTheme.typography.bodySmall.merge(TabularNumberStyle),
                        color = SlateMuted
                    )
                }
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(SurfaceSubtle)
                ) {
                    if (target > 0) {
                        val tgtFrac = (target.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(tgtFrac)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(5.dp))
                                .background(MintSoft)
                        )
                    }
                    val achFrac = if (target > 0) {
                        (achieved.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                    } else {
                        (achieved.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(achFrac)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (target > 0 && achieved >= target) StatusSuccess else EmeraldPrimary)
                    )
                }
            }
        }
    }
}

@Composable
fun ReportingDonutChart(
    submitted: Int,
    partial: Int,
    late: Int,
    pending: Int,
    modifier: Modifier = Modifier
) {
    val total = (submitted + partial + late + pending).coerceAtLeast(1)
    val segments = listOf(
        Triple(submitted, StatusSuccess, "On-Time"),
        Triple(partial, StatusWarning, "Partial"),
        Triple(late, StatusDanger, "Late"),
        Triple(pending, SlateLight, "Pending")
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(modifier = Modifier.size(96.dp), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                var startAngle = -90f
                val stroke = Stroke(width = 22f, cap = StrokeCap.Butt)
                segments.forEach { (count, color, _) ->
                    if (count > 0) {
                        val sweep = (count.toFloat() / total.toFloat()) * 360f
                        drawArc(
                            color = color,
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = false,
                            style = stroke
                        )
                        startAngle += sweep
                    }
                }
                if (submitted + partial + late + pending == 0) {
                    drawArc(
                        color = SlateBorder,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = stroke
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val pct = ((submitted + partial + late) * 100) / total
                Text("$pct%", style = MaterialTheme.typography.titleMedium.merge(TabularNumberStyle), color = EmeraldPrimary)
                Text("Recv", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f)) {
            segments.forEach { (count, color, label) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(color))
                        Text(label, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(count.toString(), style = MaterialTheme.typography.labelLarge.merge(TabularNumberStyle))
                }
            }
        }
    }
}

@Composable
fun ContactAndWhatsAppDialog(
    csp: CspPointEntity,
    operators: List<CspOperatorEntity>,
    templates: List<WhatsAppTemplateEntity>,
    initialMode: String, // "CALL" or "WHATSAPP"
    selectedDate: String,
    deadlineTime: String,
    pendingTargetSummary: String,
    onDismiss: () -> Unit,
    onCallInitiated: (operatorName: String, phone: String) -> Unit = { _, _ -> },
    onPromptFollowUp: (operatorName: String, role: String, phone: String, method: String) -> Unit
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) {
        focusManager.clearFocus()
        keyboardController?.hide()
    }
    var selectedContactIdx by remember { mutableIntStateOf(0) }
    val contactOptions = remember(csp, operators) {
        val list = mutableListOf(
            Triple(csp.cspName, "MAIN_KO", csp.mainKoContact)
        )
        operators.filter { it.role == "SUB_KO" && it.isActive }.forEach {
            list.add(Triple(it.operatorName, "SUB_KO", it.contactNumber))
        }
        list
    }
    val chosenContact = contactOptions.getOrElse(selectedContactIdx) {
        Triple(csp.cspName, "MAIN_KO", csp.mainKoContact)
    }
    var contactLaunched by remember { mutableStateOf(false) }
    var pendingCallNumber by remember { mutableStateOf<String?>(null) }
    val callPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        val num = pendingCallNumber
        if (num != null) {
            if (ContactIntents.initiateDirectCall(context, num)) {
                contactLaunched = true
                onCallInitiated(chosenContact.first, num)
            }
            pendingCallNumber = null
        }
    }
    val enabledTemplates = remember(templates) { templates.filter { it.isEnabled } }
    var selectedTemplateIdx by remember { mutableIntStateOf(0) }
    var customParam by remember { mutableStateOf("Daily Business") }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(decorFitsSystemWindows = true),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    if (initialMode == "CALL") AppIcons.PhoneCall else AppIcons.WhatsApp,
                    contentDescription = null,
                    tint = EmeraldPrimary,
                    modifier = Modifier.size(22.dp)
                )
                Text(if (initialMode == "CALL") "Call CSP Operator" else "WhatsApp Message")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "${csp.cspId} • ${csp.branchName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
                if (!contactLaunched) {
                    Text("Select Contact Person:", style = MaterialTheme.typography.labelLarge)
                    contactOptions.forEachIndexed { idx, (name, role, phone) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .border(
                                    1.dp,
                                    if (idx == selectedContactIdx) EmeraldPrimary else SlateBorder,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { selectedContactIdx = idx }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text("$role • $phone", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                            }
                            RadioButton(selected = idx == selectedContactIdx, onClick = { selectedContactIdx = idx })
                        }
                    }

                    if (initialMode == "WHATSAPP" && enabledTemplates.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Message Template:", style = MaterialTheme.typography.labelLarge)
                        LazyColumn(modifier = Modifier.heightIn(max = 150.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(enabledTemplates.indices.toList()) { idx ->
                                val t = enabledTemplates[idx]
                                Surface(
                                    modifier = Modifier.fillMaxWidth().clickable { selectedTemplateIdx = idx },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (idx == selectedTemplateIdx) MintSurface else SurfaceNeutral,
                                    border = BorderStroke(1.dp, if (idx == selectedTemplateIdx) EmeraldPrimary else SlateBorder)
                                ) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Text(t.name, style = MaterialTheme.typography.labelLarge)
                                        Text(t.body, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = SlateMuted)
                                    }
                                }
                            }
                        }
                        val preview = ReportCalculator.substituteWhatsAppVariables(
                            templateBody = enabledTemplates.getOrNull(selectedTemplateIdx)?.body ?: "",
                            cspName = chosenContact.first,
                            cspId = csp.cspId,
                            dateDisplay = formatDisplayDate(selectedDate),
                            deadline = deadlineTime,
                            pendingTarget = pendingTargetSummary,
                            parameterName = customParam
                        )
                        Text("Preview:", style = MaterialTheme.typography.labelMedium, color = EmeraldPrimary)
                        Surface(shape = RoundedCornerShape(8.dp), color = MintSurface) {
                            Text(preview, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
                        }
                    }
                } else {
                    if (initialMode == "CALL") {
                        StatusBadge("Status: Called", AccentBlue, AccentBlueSoft)
                    }
                    Text(
                        if (initialMode == "WHATSAPP") {
                            "WhatsApp was opened for ${chosenContact.first}. Note: opening WhatsApp does not confirm message delivery. Would you like to log a follow-up?"
                        } else {
                            "Call initiated for ${chosenContact.first} (${chosenContact.third}). Record a follow-up entry?"
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            if (!contactLaunched) {
                Button(onClick = {
                    if (initialMode == "CALL") {
                        if (ContactIntents.hasCallPermission(context)) {
                            if (ContactIntents.initiateDirectCall(context, chosenContact.third)) {
                                contactLaunched = true
                                onCallInitiated(chosenContact.first, chosenContact.third)
                            }
                        } else {
                            pendingCallNumber = chosenContact.third
                            callPermLauncher.launch(Manifest.permission.CALL_PHONE)
                        }
                    } else {
                        val body = ReportCalculator.substituteWhatsAppVariables(
                            templateBody = enabledTemplates.getOrNull(selectedTemplateIdx)?.body ?: "Hello {CSP Name} ({CSP ID}), please update daily report for {Date}.",
                            cspName = chosenContact.first,
                            cspId = csp.cspId,
                            dateDisplay = formatDisplayDate(selectedDate),
                            deadline = deadlineTime,
                            pendingTarget = pendingTargetSummary,
                            parameterName = customParam
                        )
                        if (ContactIntents.openWhatsAppChat(context, chosenContact.third, body)) {
                            contactLaunched = true
                        }
                    }
                }) {
                    Text(if (initialMode == "CALL") "Call Directly" else "Open WhatsApp")
                }
            } else {
                Button(onClick = {
                    onDismiss()
                    onPromptFollowUp(
                        chosenContact.first,
                        chosenContact.second,
                        chosenContact.third,
                        if (initialMode == "CALL") "PHONE" else "WHATSAPP"
                    )
                }) {
                    Text("Record Follow-up")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (contactLaunched) "Done" else "Cancel")
            }
        }
    )
}

data class DribbbleNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector
)

@Composable
fun DribbbleFloatingNavBar(
    items: List<DribbbleNavItem>,
    currentRoute: String?,
    onSelect: (String) -> Unit,
    palette: AppThemePalette,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val selected = currentRoute == item.route
                val tint by animateColorAsState(
                    targetValue = if (selected) palette.primary else SlateMuted,
                    label = "navTint"
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelect(item.route) },
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                        tint = tint,
                        modifier = Modifier.size(21.dp)
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = tint,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun CspSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = MaterialTheme.colorScheme.primary,
            checkedBorderColor = MaterialTheme.colorScheme.primary,
            uncheckedThumbColor = Color(0xFF334155),
            uncheckedTrackColor = Color(0xFFCBD5E1),
            uncheckedBorderColor = Color(0xFF64748B)
        )
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FollowUpQuickOrManualModal(
    cspId: String,
    cspName: String,
    contactPersonName: String,
    contactRole: String,
    contactNumber: String,
    contactMethod: String,
    quickRemarks: List<FollowUpQuickRemarkEntity>,
    onDismiss: () -> Unit,
    onSave: (remarkText: String, detailedText: String, status: String, nextTimeHHmm: String?) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var selectedQuickRemark by remember { mutableStateOf<String?>(quickRemarks.firstOrNull()?.label ?: "Report Awaited") }
    var manualRemark by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("PENDING") }
    var nextTime by remember { mutableStateOf("18:30") }
    var scheduleNext by remember { mutableStateOf(true) }

    val effectiveRemark = selectedQuickRemark ?: manualRemark.trim()
    val canSave = effectiveRemark.isNotBlank()
    val activeStatus = followUpStatusOptions.firstOrNull { it.key == status } ?: followUpStatusOptions.first()
    val isCallMethod = contactMethod.contains("call", ignoreCase = true) ||
        contactMethod.contains("phone", ignoreCase = true)
    val methodAccent = if (isCallMethod) AccentBlue else EmeraldPrimary
    val methodSoft = if (isCallMethod) AccentBlueSoft else MintSoft

    fun closeSheet() {
        focusManager.clearFocus()
        keyboardController?.hide()
        onDismiss()
    }

    Dialog(
        onDismissRequest = { closeSheet() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val sheetMaxHeight = maxHeight * 0.86f

            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { closeSheet() }
            )

            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .heightIn(max = sheetMaxHeight)
                    .imePadding(),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 18.dp
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 36.dp, height = 4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.outlineVariant)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .shadow(6.dp, RoundedCornerShape(14.dp))
                                .clip(RoundedCornerShape(14.dp))
                                .background(Brush.linearGradient(listOf(EmeraldVibrant, AccentTeal))),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = AppIcons.FollowUps,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Record follow-up",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = cspId,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = " • ",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SlateLight
                                )
                                Text(
                                    text = cspName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(11.dp),
                            color = AccentRoseSoft
                        ) {
                            IconButton(onClick = { closeSheet() }, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    imageVector = AppIcons.Close,
                                    contentDescription = "Close",
                                    tint = AccentRose,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(13.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(methodSoft),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = AppIcons.User,
                                    contentDescription = null,
                                    tint = methodAccent,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = contactPersonName.ifBlank { "Contact" },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = contactRole.replace('_', ' ').ifBlank { "Contact" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (contactMethod.isNotBlank()) {
                                Spacer(Modifier.width(8.dp))
                                StatusBadge(
                                    text = contactMethod.uppercase(Locale.US),
                                    textColor = methodAccent,
                                    bgColor = methodSoft
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FollowUpGroupLabel("QUICK REMARKS", AccentEmerald)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                quickRemarks.forEachIndexed { index, qr ->
                                    val palette = followUpRemarkPalette[index % followUpRemarkPalette.size]
                                    val isSelected = selectedQuickRemark == qr.label
                                    FollowUpRemarkChip(
                                        label = qr.label,
                                        accent = palette.first,
                                        accentSoft = palette.second,
                                        selected = isSelected,
                                        onClick = {
                                            selectedQuickRemark = if (isSelected) null else qr.label
                                            if (!isSelected) manualRemark = ""
                                        }
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = manualRemark,
                            onValueChange = { text ->
                                manualRemark = text
                                selectedQuickRemark = null
                            },
                            label = { Text("Manual remark") },
                            placeholder = {
                                Text(
                                    "Type a custom remark...",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = EmeraldVibrant,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                focusedLabelColor = MaterialTheme.colorScheme.primary,
                                unfocusedLabelColor = SlateMuted,
                                focusedPlaceholderColor = SlateLight,
                                unfocusedPlaceholderColor = SlateMuted,
                                cursorColor = EmeraldVibrant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused) {
                                        selectedQuickRemark = null
                                    }
                                }
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FollowUpGroupLabel("STATUS", activeStatus.accent)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                followUpStatusOptions.forEach { option ->
                                    FollowUpStatusChip(
                                        option = option,
                                        selected = status == option.key,
                                        onClick = { status = option.key }
                                    )
                                }
                            }
                        }

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (scheduleNext) AccentBlueSoft else MaterialTheme.colorScheme.surface),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.Clock,
                                            contentDescription = null,
                                            tint = if (scheduleNext) AccentBlue else SlateLight,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Next follow-up",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = if (scheduleNext) "A reminder will be created" else "No reminder will be created",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SlateMuted
                                        )
                                    }
                                    CspSwitch(
                                        checked = scheduleNext,
                                        onCheckedChange = { scheduleNext = it }
                                    )
                                }
                                AnimatedVisibility(visible = scheduleNext) {
                                    Column {
                                        Spacer(Modifier.height(6.dp))
                                        OutlinedButton(
                                            onClick = { showTimePicker12Hr(context, nextTime) { nextTime = it } },
                                            shape = RoundedCornerShape(11.dp),
                                            border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.4f)),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentBlue),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Icon(
                                                imageVector = AppIcons.Clock,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "At ${ReportCalculator.formatTime12Hr(nextTime)}",
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                            Spacer(Modifier.width(2.dp))
                                            Icon(
                                                imageVector = AppIcons.ChevronDown,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Button(
                            onClick = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                val primary = selectedQuickRemark ?: manualRemark.trim()
                                val detail = if (selectedQuickRemark != null) "" else manualRemark.trim()
                                onSave(primary, detail, status, if (scheduleNext) nextTime else null)
                            },
                            enabled = canSave,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = EmeraldPrimary,
                                contentColor = Color.White,
                                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                disabledContentColor = SlateLight
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Save Follow-up", fontWeight = FontWeight.SemiBold)
                        }
                        if (!canSave) {
                            Text(
                                text = "Add a quick remark or type one to continue.",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                            )
                        }
                        TextButton(
                            onClick = { closeSheet() },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text(
                                text = "Cancel",
                                style = MaterialTheme.typography.labelLarge,
                                color = SlateMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class FollowUpStatusOption(
    val key: String,
    val label: String,
    val accent: Color,
    val soft: Color
)

private val followUpStatusOptions = listOf(
    FollowUpStatusOption("PENDING", "Pending", AccentAmber, AccentAmberSoft),
    FollowUpStatusOption("COMPLETED", "Completed", EmeraldVibrant, MintSoft),
    FollowUpStatusOption("FOLLOW_UP_LATER", "Follow up later", AccentBlue, AccentBlueSoft),
    FollowUpStatusOption("NOT_REACHABLE", "Not reachable", AccentRose, AccentRoseSoft),
    FollowUpStatusOption("ESCALATED", "Escalated", AccentViolet, AccentVioletSoft)
)

private val followUpRemarkPalette: List<Pair<Color, Color>> = listOf(
    EmeraldVibrant to MintSoft,
    AccentBlue to AccentBlueSoft,
    AccentAmber to AccentAmberSoft,
    AccentViolet to AccentVioletSoft,
    AccentTeal to AccentTealSoft,
    AccentRose to AccentRoseSoft
)

@Composable
private fun FollowUpGroupLabel(text: String, accent: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(accent)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = SlateMuted,
            letterSpacing = 0.7.sp
        )
    }
}

@Composable
private fun FollowUpRemarkChip(
    label: String,
    accent: Color,
    accentSoft: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(11.dp)
    Surface(
        modifier = Modifier
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (selected) accentSoft else Color.Transparent,
        border = BorderStroke(1.dp, if (selected) accent else MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selected) {
                Icon(
                    imageVector = AppIcons.Check,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(13.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FollowUpStatusChip(
    option: FollowUpStatusOption,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    Surface(
        modifier = Modifier
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (selected) option.soft else Color.Transparent,
        border = BorderStroke(1.dp, if (selected) option.accent else MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(option.accent)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = option.label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) option.accent else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun SmoothSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String = "Search...",
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var isFocused by remember { mutableStateOf(false) }

    val borderColor by animateColorAsState(
        targetValue = if (isFocused) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant,
        label = "searchBorder"
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (isFocused) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = AppIcons.Search,
                contentDescription = "Search",
                tint = SlateMuted,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { isFocused = it.isFocused }
                )
            }
            AnimatedVisibility(
                visible = query.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = AppIcons.Close,
                        contentDescription = "Clear search",
                        tint = SlateMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun IndividualReportEntryDialog(
    viewModel: CspMonitorViewModel,
    cspSummary: CspDaySummary,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val params by viewModel.enabledParameters.collectAsState()
    val cycles by viewModel.enabledCycles.collectAsState()
    val settings by viewModel.appSettings.collectAsState()
    val snapshot by viewModel.dashboardSnapshot.collectAsState()
    val palette = AppThemePalette.fromId(settings.themePalette)

    val csp = cspSummary.csp
    val activeOperators = remember(cspSummary.operators) {
        cspSummary.operators.filter { it.isActive }.sortedBy { it.slotIndex }
    }

    var reportDate by remember { mutableStateOf(snapshot.selectedDate.ifBlank { ReportCalculator.todayIso() }) }
    var selectedCycleId by remember(settings.hourlyReportingActive) {
        mutableStateOf(
            if (settings.hourlyReportingActive) settings.lastQuickCycleId.ifBlank { cycles.lastOrNull()?.id ?: "cycle_final" }
            else "cycle_final"
        )
    }
    val effectiveCycleId = if (settings.hourlyReportingActive) selectedCycleId else "cycle_final"

    val inputs = remember { mutableStateMapOf<String, String>() }
    var remarks by remember { mutableStateOf("") }
    var isPartial by remember { mutableStateOf(false) }
    var isZeroReport by remember { mutableStateOf(false) }
    var attributedName by remember { mutableStateOf(csp.cspName) }
    var attributedRole by remember { mutableStateOf("MAIN_KO") }
    var loadedReportId by remember { mutableStateOf<Long?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(csp.cspId, reportDate, effectiveCycleId) {
        val existing = viewModel.repository.findExistingReport(csp.cspId, reportDate, effectiveCycleId)
        inputs.clear()
        errorMsg = null
        if (existing != null) {
            loadedReportId = existing.report.id
            existing.values.forEach { v -> inputs[v.parameterCode] = v.value.toString() }
            remarks = existing.report.remarks
            isPartial = existing.report.isPartial
            isZeroReport = existing.report.isZeroReport
            attributedName = existing.report.attributedOperatorName.ifBlank { csp.cspName }
            attributedRole = existing.report.attributedRole.ifBlank { "MAIN_KO" }
        } else {
            loadedReportId = null
            remarks = ""
            isPartial = false
            isZeroReport = false
            attributedName = csp.cspName
            attributedRole = "MAIN_KO"
        }
    }

    fun closeCleanly() {
        focusManager.clearFocus()
        keyboardController?.hide()
        onDismiss()
    }

    val runningTotal = params.sumOf { inputs[it.code]?.trim()?.toIntOrNull() ?: 0 }

    Dialog(
        onDismissRequest = { closeCleanly() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 520.dp)
                .heightIn(max = 680.dp)
                .imePadding(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            shadowElevation = 14.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 8.dp, top = 14.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${csp.cspName} • ${csp.cspId}",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${csp.branchName} • ${formatDisplayDate(reportDate, settings.dateFormat)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "Total $runningTotal",
                        style = MaterialTheme.typography.labelLarge.merge(TabularNumberStyle),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                    IconButton(onClick = { closeCleanly() }, modifier = Modifier.size(36.dp)) {
                        Icon(AppIcons.Close, contentDescription = "Close", tint = SlateMuted, modifier = Modifier.size(20.dp))
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Body
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { showDatePicker(context, reportDate) { reportDate = it } },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(AppIcons.Calendar, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(formatDisplayDate(reportDate, settings.dateFormat), style = MaterialTheme.typography.labelLarge)
                        }
                        if (loadedReportId != null) {
                            StatusBadge("Editing Saved", StatusInfo, StatusInfoBg)
                        } else {
                            StatusBadge("New Entry", StatusWarning, StatusWarningBg)
                        }
                    }

                    if (settings.hourlyReportingActive) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            cycles.forEach { c ->
                                FilterChip(
                                    selected = selectedCycleId == c.id,
                                    onClick = { selectedCycleId = c.id },
                                    label = { Text(c.label) }
                                )
                            }
                        }
                    }

                    if (activeOperators.size > 1) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            activeOperators.forEach { op ->
                                FilterChip(
                                    selected = attributedName == op.operatorName,
                                    onClick = {
                                        attributedName = op.operatorName
                                        attributedRole = op.role
                                    },
                                    label = { Text(op.operatorName) }
                                )
                            }
                        }
                    }

                    val focusRequesters = remember(params.size) { List(params.size + 1) { FocusRequester() } }
                    params.chunked(2).forEachIndexed { rowIdx, pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            pair.forEachIndexed { colIdx, p ->
                                val idx = rowIdx * 2 + colIdx
                                val nextRequester = focusRequesters[idx + 1]
                                SelectAllOutlinedTextField(
                                    value = inputs[p.code] ?: "",
                                    onValueChange = { raw ->
                                        if (raw.all(Char::isDigit) && raw.length <= 6) {
                                            inputs[p.code] = raw
                                            errorMsg = null
                                        }
                                    },
                                    label = { Text(p.shortName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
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

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).clickable { isPartial = !isPartial }
                        ) {
                            Checkbox(checked = isPartial, onCheckedChange = { isPartial = it })
                            Text("Partial", style = MaterialTheme.typography.bodySmall)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).clickable {
                                val next = !isZeroReport
                                isZeroReport = next
                                if (next) params.forEach { p -> inputs[p.code] = "0" }
                            }
                        ) {
                            Checkbox(checked = isZeroReport, onCheckedChange = {
                                isZeroReport = it
                                if (it) params.forEach { p -> inputs[p.code] = "0" }
                            })
                            Text("Zero Report", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    OutlinedTextField(
                        value = remarks,
                        onValueChange = {
                            remarks = it
                            errorMsg = null
                        },
                        label = { Text("Remarks (Not Reported if no numbers)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequesters[params.size])
                    )

                    if (errorMsg != null) {
                        Surface(shape = RoundedCornerShape(10.dp), color = StatusDangerBg) {
                            Text(
                                text = errorMsg!!,
                                color = StatusDanger,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.fillMaxWidth().padding(10.dp)
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Footer Actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (loadedReportId != null) {
                            IconButton(onClick = { confirmDelete = true }) {
                                Icon(AppIcons.Trash, contentDescription = "Delete Report", tint = StatusDanger)
                            }
                        }
                        TextButton(onClick = { closeCleanly() }) {
                            Text("Cancel")
                        }
                    }
                    Button(
                        onClick = {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            val map = params.associate { p ->
                                p.code to (inputs[p.code]?.trim()?.toIntOrNull() ?: 0)
                            }
                            viewModel.saveOrSubmitReport(
                                existingReportId = loadedReportId,
                                cspId = csp.cspId,
                                reportDate = reportDate,
                                cycleId = effectiveCycleId,
                                parameterValues = map,
                                isDraft = false,
                                isPartial = isPartial,
                                isZeroReport = isZeroReport,
                                attributedOperatorName = attributedName,
                                attributedRole = attributedRole,
                                remarks = remarks,
                                allowOverwriteDuplicate = true,
                                correctionReason = "Auto-updated"
                            ) { res ->
                                when (res) {
                                    is SaveReportResult.Success -> {
                                        viewModel.emitMessage("Report saved for ${csp.cspId}")
                                        onDismiss()
                                    }
                                    is SaveReportResult.DuplicateExists -> {
                                        errorMsg = "Report already exists"
                                    }
                                    is SaveReportResult.Error -> {
                                        errorMsg = res.message
                                    }
                                }
                            }
                        },
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(AppIcons.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (loadedReportId != null) "Update Report" else "Save Report")
                    }
                }
            }
        }
    }

    if (confirmDelete && loadedReportId != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            properties = DialogProperties(decorFitsSystemWindows = true),
            title = { Text("Delete Report?") },
            text = { Text("Delete saved report for ${csp.cspName} (${csp.cspId}) on ${formatDisplayDate(reportDate, settings.dateFormat)}?") },
            confirmButton = {
                Button(
                    onClick = {
                        val rId = loadedReportId!!
                        confirmDelete = false
                        viewModel.deleteReport(rId) { onDismiss() }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusDanger)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }
}

/**
 * OutlinedTextField that selects all text on focus or tap so existing report/target
 * numbers can be replaced or cleared immediately.
 */
@Composable
fun SelectAllOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    prefix: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = true,
    shape: androidx.compose.ui.graphics.Shape = OutlinedTextFieldDefaults.shape,
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors()
) {
    val interactionSource = remember { MutableInteractionSource() }
    var textFieldValue by remember {
        mutableStateOf(TextFieldValue(text = value, selection = TextRange(value.length)))
    }
    var selectTrigger by remember { mutableIntStateOf(0) }
    val latestValue by rememberUpdatedState(value)

    LaunchedEffect(value, textFieldValue.text) {
        if (textFieldValue.text != latestValue) {
            textFieldValue = TextFieldValue(text = latestValue, selection = TextRange(latestValue.length))
        }
    }

    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) {
                selectTrigger++
            }
        }
    }

    LaunchedEffect(selectTrigger) {
        if (selectTrigger > 0) {
            kotlinx.coroutines.delay(25L)
            val currentText = textFieldValue.text
            if (currentText.isNotEmpty()) {
                textFieldValue = textFieldValue.copy(selection = TextRange(0, currentText.length))
            }
        }
    }

    OutlinedTextField(
        value = textFieldValue,
        onValueChange = { next ->
            val textChanged = next.text != textFieldValue.text
            textFieldValue = next
            if (textChanged) {
                onValueChange(next.text)
            }
        },
        enabled = enabled,
        readOnly = readOnly,
        label = label,
        placeholder = placeholder,
        prefix = prefix,
        singleLine = singleLine,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        interactionSource = interactionSource,
        shape = shape,
        colors = colors,
        modifier = modifier.onFocusChanged { focusState ->
            if (focusState.isFocused) {
                selectTrigger++
            }
        }
    )
}
