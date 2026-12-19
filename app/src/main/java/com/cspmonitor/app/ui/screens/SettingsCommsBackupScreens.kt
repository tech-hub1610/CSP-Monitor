package com.cspmonitor.app.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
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
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.cspmonitor.app.CspMonitorApp
import com.cspmonitor.app.BuildConfig
import com.cspmonitor.app.R
import com.cspmonitor.app.data.backup.BackupPreview
import com.cspmonitor.app.data.db.FollowUpQuickRemarkEntity
import com.cspmonitor.app.data.db.ReportParameterEntity
import com.cspmonitor.app.data.db.WhatsAppTemplateEntity
import com.cspmonitor.app.data.repository.ReportCalculator
import com.cspmonitor.app.notifications.NotificationHelper
import com.cspmonitor.app.security.AuthRole
import com.cspmonitor.app.security.ServiceKey
import com.cspmonitor.app.ui.components.*
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.CspMonitorViewModel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun WhatsAppTemplatesScreen(
    viewModel: CspMonitorViewModel,
    onBack: () -> Unit
) {
    val templates by viewModel.whatsAppTemplates.collectAsState()
    var editing by remember { mutableStateOf<WhatsAppTemplateEntity?>(null) }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "Templates",
            subtitle = "WhatsApp message templates",
            onBack = onBack
        ) {
            FilledTonalButton(
                onClick = {
                    editing = WhatsAppTemplateEntity(name = "", category = "Custom", body = "Hi {CSP Name} ({CSP ID}), ")
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("New")
            }
        }

        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                BankingCard(containerColor = MintSurface, borderColor = MintBorder) {
                    Text("Supported Dynamic Variables", style = MaterialTheme.typography.labelLarge, color = EmeraldDeep)
                    Text(
                        "{CSP Name}, {CSP ID}, {Date}, {Reporting Deadline}, {Pending Target}, {Parameter}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateBody
                    )
                }
            }
            items(templates, key = { it.id }) { t ->
                BankingCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(t.name, style = MaterialTheme.typography.titleSmall)
                            Text(t.category, style = MaterialTheme.typography.labelSmall, color = EmeraldPrimary)
                        }
                        CspSwitch(checked = t.isEnabled, onCheckedChange = { viewModel.upsertWhatsAppTemplate(t.copy(isEnabled = it)) })
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(t.body, style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { editing = t }) { Text("Edit") }
                        if (!t.isDefault) {
                            OutlinedButton(
                                onClick = { viewModel.deleteWhatsAppTemplate(t.id) },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusDanger)
                            ) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }

    editing?.let { tpl ->
        var name by remember(tpl) { mutableStateOf(tpl.name) }
        var category by remember(tpl) { mutableStateOf(tpl.category) }
        var body by remember(tpl) { mutableStateOf(tpl.body) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (tpl.id == 0L) "New Template" else "Edit Template") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Template Name") }, singleLine = true)
                    OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category") }, singleLine = true)
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Message Body") }, minLines = 3)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("{CSP Name}", "{CSP ID}", "{Date}", "{Reporting Deadline}", "{Pending Target}", "{Parameter}").forEach { v ->
                            AssistChip(onClick = { body += v }, label = { Text(v, style = MaterialTheme.typography.labelSmall) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.upsertWhatsAppTemplate(tpl.copy(name = name.trim(), category = category.trim(), body = body.trim()))
                        editing = null
                    },
                    enabled = name.isNotBlank() && body.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun NotificationSoundChip(
    label: String,
    selected: Boolean,
    accent: Color,
    soft: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = modifier
            .clip(shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        shape = shape,
        color = soft,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) accent else MinimalBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (selected) accent else accent.copy(alpha = 0.5f))
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) accent else SlateBody,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Icon(AppIcons.Check, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
            } else {
                Spacer(Modifier.size(14.dp))
            }
        }
    }
}

private data class NotificationSoundOption(
    val key: String,
    val label: String,
    val accent: Color,
    val soft: Color
)

private val notificationSoundOptions = listOf(
    NotificationSoundOption("notif_chime", "Emerald Chime", AccentEmerald, AccentEmeraldSoft),
    NotificationSoundOption("notif_success", "Success Chime", AccentTeal, AccentTealSoft),
    NotificationSoundOption("notif_soft", "Soft Bell", AccentBlue, AccentBlueSoft),
    NotificationSoundOption("notif_urgent", "Urgent Pulse", AccentRose, AccentRoseSoft),
    NotificationSoundOption("notif_pop", "Soft Pop", AccentViolet, AccentVioletSoft),
    NotificationSoundOption("notif_bell", "Alert Bell", AccentAmber, AccentAmberSoft)
)

private val notificationSoundRows = notificationSoundOptions.chunked(2)

@Composable
fun NotificationsScreen(
    viewModel: CspMonitorViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val ns by viewModel.notificationSettings.collectAsState()
    LaunchedEffect(ns.soundKey) {
        NotificationHelper.ensureChannels(context)
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            viewModel.sendTestNotification(context)
        } else {
            viewModel.emitMessage("Notification permission denied")
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "Notifications",
            subtitle = "Reminders and alerts",
            onBack = onBack
        )

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BankingCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Enable Notifications", style = MaterialTheme.typography.titleMedium)
                        Text("Schedule offline local reminders via Android WorkManager", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                    }
                    CspSwitch(
                        checked = ns.notificationsEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            viewModel.updateNotifications(context) { it.copy(notificationsEnabled = enabled) }
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) {
                                permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.sendTestNotification(context)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(AppIcons.Notifications, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Test Notification & Sound")
                    }
                }
            }

            BankingCard {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Notification Sound Pack", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Text("Tap a chip to preview. The selected tone plays for scheduled reminders and test alerts.", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        notificationSoundOptions.firstOrNull { it.key == ns.soundKey }?.label ?: "Emerald Chime",
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentEmerald,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(AccentEmeraldSoft)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))
                notificationSoundRows.forEachIndexed { rowIndex, rowOptions ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowOptions.forEach { option ->
                            NotificationSoundChip(
                                label = option.label,
                                selected = ns.soundKey == option.key,
                                accent = option.accent,
                                soft = option.soft,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (ns.soundKey != option.key) {
                                        viewModel.updateNotifications(context) { it.copy(soundKey = option.key) }
                                    }
                                    NotificationHelper.playNotificationSound(context, option.key)
                                }
                            )
                        }
                    }
                    if (rowIndex < notificationSoundRows.lastIndex) Spacer(Modifier.height(8.dp))
                }
            }

            BankingCard {
                Text("Alert Categories & Sound", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
                val items = listOf(
                    Triple("Notification Sound", ns.soundEnabled) { v: Boolean -> viewModel.updateNotifications(context) { it.copy(soundEnabled = v) } },
                    Triple("Pending Report Reminders", ns.pendingReportReminder) { v: Boolean -> viewModel.updateNotifications(context) { it.copy(pendingReportReminder = v) } },
                    Triple("Reporting Deadline Alert", ns.deadlineReminder) { v: Boolean -> viewModel.updateNotifications(context) { it.copy(deadlineReminder = v) } },
                    Triple("Final Cycle Reminder", ns.finalReminder) { v: Boolean -> viewModel.updateNotifications(context) { it.copy(finalReminder = v) } },
                    Triple("Hourly Reporting Slot Reminders", ns.hourlyReminder) { v: Boolean -> viewModel.updateNotifications(context) { it.copy(hourlyReminder = v) } },
                    Triple("Follow-up Reminder", ns.followUpReminder) { v: Boolean -> viewModel.updateNotifications(context) { it.copy(followUpReminder = v) } },
                    Triple("Overdue Follow-up Alert", ns.overdueFollowUpReminder) { v: Boolean -> viewModel.updateNotifications(context) { it.copy(overdueFollowUpReminder = v) } },
                    Triple("Target Reminder", ns.targetReminder) { v: Boolean -> viewModel.updateNotifications(context) { it.copy(targetReminder = v) } },
                    Triple("Backup Reminder", ns.backupReminder) { v: Boolean -> viewModel.updateNotifications(context) { it.copy(backupReminder = v) } }
                )
                items.forEach { (title, checked, onChange) ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(title, style = MaterialTheme.typography.bodyMedium)
                        CspSwitch(checked = checked, onCheckedChange = onChange)
                    }
                }
            }

            BankingCard {
                Text("Daily Reporting Reminder Time (12-Hr Clock)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Default daily reporting reminder is 06:30 PM. Hourly slot reminders fire at your configured cycle times when Hourly Reporting is enabled.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        showTimePicker12Hr(context, ns.reminderTime) { picked ->
                            viewModel.updateNotifications(context) { it.copy(reminderTime = picked) }
                            viewModel.emitMessage("Daily reminder set to ${ReportCalculator.formatTime12Hr(picked)}")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(AppIcons.Clock, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Daily Reminder: ${ReportCalculator.formatTime12Hr(ns.reminderTime)}")
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    viewModel: CspMonitorViewModel,
    onOpenHourlyConfig: () -> Unit,
    onOpenWhatsAppTemplates: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenRestore: () -> Unit,
    onOpenImport: () -> Unit,
    onSignOut: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as CspMonitorApp }
    val session by app.authManager.session.collectAsState()
    val access = rememberServiceAccess(app)
    val settings by viewModel.appSettings.collectAsState()
    val allParams by viewModel.allParameters.collectAsState()
    val quickRemarks by viewModel.quickRemarks.collectAsState()
    val logs by viewModel.activityLogs.collectAsState()

    var showAddParam by remember { mutableStateOf(false) }
    var showAddRemark by remember { mutableStateOf(false) }
    var editingRemark by remember { mutableStateOf<FollowUpQuickRemarkEntity?>(null) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var bcNameDraft by remember(settings.auditBcName) { mutableStateOf(settings.auditBcName) }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "Settings",
            subtitle = "Parameters, cycles and account",
            onBack = onBack
        )

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Account
            BankingCard {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(AccentIndigoSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            AppIcons.UserCheck,
                            contentDescription = null,
                            tint = AccentIndigo,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            session?.displayName ?: "No active account",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            if (session != null) "Signed in as ${session?.username}" else "Sign in to continue",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted
                        )
                    }
                    if (session != null) {
                        val role = session?.role
                        StatusBadge(
                            role?.label.orEmpty(),
                            if (role == AuthRole.ADMIN) AccentIndigo else AccentBlue,
                            if (role == AuthRole.ADMIN) AccentIndigoSoft else AccentBlueSoft
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { showPasswordDialog = true },
                        enabled = session != null,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(AppIcons.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Change password")
                    }
                    OutlinedButton(
                        onClick = onSignOut,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusDanger),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(AppIcons.LogOut, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sign out")
                    }
                }
            }

            // Security & auto-lock
            BankingCard {
                fun verifyFingerprint(subtitle: String, onSuccess: () -> Unit) {
                    val activity = context as? FragmentActivity
                    val bm = BiometricManager.from(context)
                    val status = bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                    if (activity == null) {
                        viewModel.emitMessage("Unable to open fingerprint prompt")
                        return
                    }
                    if (status == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
                        viewModel.emitMessage("Enroll a fingerprint in Android Settings first")
                        runCatching { context.startActivity(Intent(Settings.ACTION_BIOMETRIC_ENROLL)) }
                        return
                    }
                    if (status != BiometricManager.BIOMETRIC_SUCCESS) {
                        viewModel.emitMessage("Fingerprint hardware is unavailable on this device")
                        return
                    }
                    val prompt = BiometricPrompt(
                        activity,
                        ContextCompat.getMainExecutor(context),
                        object : BiometricPrompt.AuthenticationCallback() {
                            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                onSuccess()
                            }

                            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                viewModel.emitMessage(errString.toString())
                            }

                            override fun onAuthenticationFailed() {
                                viewModel.emitMessage("Fingerprint not recognized")
                            }
                        }
                    )
                    prompt.authenticate(
                        BiometricPrompt.PromptInfo.Builder()
                            .setTitle("Verify fingerprint")
                            .setSubtitle(subtitle)
                            .setNegativeButtonText("Cancel")
                            .build()
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(AccentBlueSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            AppIcons.Fingerprint,
                            contentDescription = null,
                            tint = AccentBlue,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Security & auto-lock",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Lock this device after inactivity; unlock with PIN, password or fingerprint.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted
                        )
                    }
                    CspSwitch(
                        checked = settings.autoLockEnabled,
                        onCheckedChange = { enabled ->
                            if (!enabled) {
                                viewModel.updateSettings { it.copy(autoLockEnabled = false) }
                            } else if (!settings.biometricEnabled &&
                                BiometricManager.from(context)
                                    .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
                                BiometricManager.BIOMETRIC_SUCCESS
                            ) {
                                verifyFingerprint("Verify your fingerprint to enable auto-lock") {
                                    viewModel.updateSettings {
                                        it.copy(autoLockEnabled = true, biometricEnabled = true)
                                    }
                                    viewModel.emitMessage("Fingerprint & auto-lock enabled")
                                }
                            } else {
                                viewModel.updateSettings { it.copy(autoLockEnabled = true) }
                            }
                        }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Fingerprint unlock", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            "Verify fingerprint before enabling biometric unlock.",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                    CspSwitch(
                        checked = settings.biometricEnabled,
                        onCheckedChange = { enabled ->
                            if (!enabled) {
                                viewModel.updateSettings { it.copy(biometricEnabled = false) }
                            } else {
                                verifyFingerprint("Confirm your fingerprint to enable fingerprint unlock") {
                                    viewModel.updateSettings {
                                        it.copy(biometricEnabled = true, autoLockEnabled = true)
                                    }
                                    viewModel.emitMessage("Fingerprint unlock enabled")
                                }
                            }
                        }
                    )
                }
                if (settings.autoLockEnabled) {
                    Spacer(Modifier.height(10.dp))
                    Text("Lock after", style = MaterialTheme.typography.labelMedium, color = SlateMuted)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(5, 10, 15, 30, 60).forEach { minutes ->
                            FilterChip(
                                selected = settings.autoLockMinutes == minutes,
                                onClick = {
                                    viewModel.updateSettings { it.copy(autoLockMinutes = minutes) }
                                },
                                label = { Text("${minutes}m", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Update alerts", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            "Notify when a newer CSP Monitor version is published.",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                    CspSwitch(
                        checked = settings.updateNotificationsEnabled,
                        onCheckedChange = { enabled ->
                            viewModel.updateSettings { it.copy(updateNotificationsEnabled = enabled) }
                        }
                    )
                }
            }

            // Audit defaults (admin)
            if (session?.role == AuthRole.ADMIN) {
                val isBcSaved = settings.auditBcName.isNotBlank()
                BankingCard {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(AccentVioletSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                AppIcons.ShieldCheck,
                                contentDescription = null,
                                tint = AccentViolet,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Audit defaults",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "BC name printed on CSP audit forms for auditors and supervisors",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                        }
                        if (isBcSaved) {
                            StatusBadge("Saved", AccentViolet, AccentVioletSoft)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = bcNameDraft,
                        onValueChange = { if (!isBcSaved) bcNameDraft = it },
                        readOnly = isBcSaved,
                        enabled = !isBcSaved,
                        label = { Text("BC name") },
                        placeholder = { Text("e.g. Bank Correspondent name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (isBcSaved) "Saved once for this admin account and locked."
                            else "Can only be saved once for this admin account.",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted,
                            modifier = Modifier.weight(1f)
                        )
                        if (!isBcSaved) {
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    viewModel.saveAdminBcNameOnce(bcNameDraft.trim())
                                },
                                enabled = bcNameDraft.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentViolet,
                                    contentColor = Color.White
                                )
                            ) { Text("Save") }
                        }
                    }
                }
            }

            // Software updates
            BankingCard {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(AccentCyanSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            AppIcons.Refresh,
                            contentDescription = null,
                            tint = AccentCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Software updates",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Current version v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onCheckForUpdates, modifier = Modifier.fillMaxWidth()) {
                    Icon(AppIcons.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Check for updates")
                }
            }

            // Reporting Mode & Preferences
            BankingCard {
                Text("Reporting Mode & Schedule", style = MaterialTheme.typography.titleSmall, color = EmeraldPrimary)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("CUMULATIVE", "INCREMENTAL").forEach { mode ->
                        FilterChip(
                            selected = settings.reportingMode == mode,
                            onClick = { viewModel.updateSettings { it.copy(reportingMode = mode) } },
                            label = { Text(mode) }
                        )
                    }
                }
                Text(
                    if (settings.reportingMode == "CUMULATIVE")
                        "Cumulative (default): Later cycles represent accumulated totals (e.g., 12PM=2, 4PM=5, 6:30PM=8 -> Final=8)."
                    else
                        "Incremental: Cycles represent new business and are summed across the day.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
                if (access.can(ServiceKey.HOURLY_MONITORING)) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Hourly Reporting Active", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Show reporting cycles in Report Entry & enable hourly reminders",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                        }
                        CspSwitch(
                            checked = settings.hourlyReportingActive,
                            onCheckedChange = { active ->
                                viewModel.setHourlyReportingActive(context, active)
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onOpenHourlyConfig, modifier = Modifier.fillMaxWidth()) {
                        Text("Configure Cycles & Deadline (${ReportCalculator.formatTime12Hr(settings.finalDeadlineTime)})")
                    }
                }
            }

            // App Theme & Display
            BankingCard {
                Text("App Theme & Display", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(8.dp))
                Text("Color Theme", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppThemePalette.entries.forEach { pal ->
                        FilterChip(
                            selected = settings.themePalette == pal.id,
                            onClick = { viewModel.updateSettings { it.copy(themePalette = pal.id) } },
                            leadingIcon = {
                                Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(pal.primary))
                            },
                            label = { Text(pal.label) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Display Size & Text Scale", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "COMPACT" to "Compact",
                        "STANDARD" to "Standard",
                        "COMFORTABLE" to "Comfortable"
                    ).forEach { (key, lbl) ->
                        FilterChip(
                            selected = settings.displayScale == key,
                            onClick = { viewModel.updateSettings { it.copy(displayScale = key) } },
                            label = { Text(lbl, maxLines = 1) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Dark Theme", style = MaterialTheme.typography.bodyMedium)
                    CspSwitch(checked = settings.darkThemeEnabled, onCheckedChange = { d ->
                        viewModel.updateSettings { it.copy(darkThemeEnabled = d) }
                    })
                }
            }

            // Report Parameters Manager
            BankingCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Report Parameters (${allParams.size})", style = MaterialTheme.typography.titleSmall, color = EmeraldPrimary)
                    TextButton(onClick = { showAddParam = true }) { Text("+ Add Param") }
                }
                allParams.sortedBy { it.sortOrder }.forEach { p ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(p.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text("Default Target: ${p.defaultTarget}", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { viewModel.moveParameterOrder(p, -1) }, modifier = Modifier.size(28.dp)) {
                                Text("↑", fontWeight = FontWeight.Bold)
                            }
                            IconButton(onClick = { viewModel.moveParameterOrder(p, 1) }, modifier = Modifier.size(28.dp)) {
                                Text("↓", fontWeight = FontWeight.Bold)
                            }
                            CspSwitch(checked = p.isEnabled, onCheckedChange = { viewModel.upsertParameter(p.copy(isEnabled = it)) })
                        }
                    }
                }
            }

            // Quick Remarks Manager (Tap to edit & update everywhere)
            BankingCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Follow-up Quick Remarks (Tap to Edit)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    TextButton(onClick = { showAddRemark = true }) { Text("+ Add") }
                }
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    quickRemarks.forEach { qr ->
                        InputChip(
                            selected = qr.isEnabled,
                            onClick = { editingRemark = qr },
                            label = { Text(qr.label) },
                            trailingIcon = {
                                IconButton(onClick = { viewModel.deleteQuickRemark(qr.id) }, modifier = Modifier.size(16.dp)) {
                                    Icon(AppIcons.Close, contentDescription = "Delete", modifier = Modifier.size(12.dp))
                                }
                            }
                        )
                    }
                }
            }

            // Data & Tools
            BankingCard {
                Text("Data Management", style = MaterialTheme.typography.titleSmall, color = EmeraldPrimary)
                Spacer(Modifier.height(8.dp))
                if (access.can(ServiceKey.CSP_IMPORT) || access.can(ServiceKey.WHATSAPP_TEMPLATES)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (access.can(ServiceKey.CSP_IMPORT)) {
                            OutlinedButton(onClick = onOpenImport, modifier = Modifier.weight(1f)) { Text("CSV Import") }
                        }
                        if (access.can(ServiceKey.WHATSAPP_TEMPLATES)) {
                            OutlinedButton(onClick = onOpenWhatsAppTemplates, modifier = Modifier.weight(1f)) { Text("WA Templates") }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                if (access.can(ServiceKey.BACKUP) || access.can(ServiceKey.RESTORE)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (access.can(ServiceKey.BACKUP)) {
                            OutlinedButton(onClick = onOpenBackup, modifier = Modifier.weight(1f)) { Text("Backup") }
                        }
                        if (access.can(ServiceKey.RESTORE)) {
                            OutlinedButton(onClick = onOpenRestore, modifier = Modifier.weight(1f)) { Text("Restore") }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = { showLogsDialog = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("View Activity Logs (${logs.size})")
                }
            }
        }
    }

    if (showAddParam) {
        var display by remember { mutableStateOf("") }
        var shortName by remember { mutableStateOf("") }
        var defTarget by remember { mutableStateOf("5") }
        AlertDialog(
            onDismissRequest = { showAddParam = false },
            title = { Text("Add Report Parameter") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = display, onValueChange = { display = it }, label = { Text("Parameter Name") }, singleLine = true)
                    OutlinedTextField(value = shortName, onValueChange = { shortName = it }, label = { Text("Short Code") }, singleLine = true)
                    OutlinedTextField(
                        value = defTarget,
                        onValueChange = { if (it.all(Char::isDigit)) defTarget = it },
                        label = { Text("Default Target") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val code = display.trim().uppercase().replace(Regex("[^A-Z0-9]+"), "_")
                        if (code.isNotBlank()) {
                            viewModel.upsertParameter(
                                ReportParameterEntity(
                                    code = code,
                                    displayName = display.trim().uppercase(),
                                    shortName = shortName.ifBlank { display.take(8) }.uppercase(),
                                    sortOrder = (allParams.maxOfOrNull { it.sortOrder } ?: 9) + 1,
                                    isEnabled = true,
                                    isSystemDefault = false,
                                    defaultTarget = defTarget.toIntOrNull() ?: 0
                                )
                            )
                            showAddParam = false
                        }
                    },
                    enabled = display.isNotBlank()
                ) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddParam = false }) { Text("Cancel") } }
        )
    }

    if (showAddRemark) {
        var label by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddRemark = false },
            title = { Text("Add Quick Remark") },
            text = { OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Remark Label") }, singleLine = true) },
            confirmButton = {
                Button(onClick = {
                    if (label.isNotBlank()) {
                        viewModel.upsertQuickRemark(
                            FollowUpQuickRemarkEntity(label = label.trim(), sortOrder = (quickRemarks.maxOfOrNull { it.sortOrder } ?: 14) + 1)
                        )
                        showAddRemark = false
                    }
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddRemark = false }) { Text("Cancel") } }
        )
    }

    editingRemark?.let { qr ->
        var label by remember(qr) { mutableStateOf(qr.label) }
        AlertDialog(
            onDismissRequest = { editingRemark = null },
            properties = DialogProperties(decorFitsSystemWindows = true),
            title = { Text("Modify Follow-up Remark") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Updating this remark updates all matching follow-ups everywhere.", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Remark Label") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (label.isNotBlank()) {
                        viewModel.renameQuickRemark(qr, label)
                        editingRemark = null
                    }
                }) { Text("Update Everywhere") }
            },
            dismissButton = { TextButton(onClick = { editingRemark = null }) { Text("Cancel") } }
        )
    }

    if (showPasswordDialog) {
        var currentPassword by remember { mutableStateOf("") }
        var newPassword by remember { mutableStateOf("") }
        var confirmPassword by remember { mutableStateOf("") }
        var passwordError by remember { mutableStateOf<String?>(null) }
        var savingPassword by remember { mutableStateOf(false) }
        val passwordScope = rememberCoroutineScope()
        val account = session
        AlertDialog(
            onDismissRequest = { showPasswordDialog = false },
            shape = RoundedCornerShape(18.dp),
            title = { Text("Change Password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        account?.displayName ?: "Local account",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted
                    )
                    OutlinedTextField(
                        value = currentPassword,
                        onValueChange = {
                            currentPassword = it
                            passwordError = null
                        },
                        label = { Text("Current password") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = {
                            newPassword = it
                            passwordError = null
                        },
                        label = { Text("New password (min 6)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = {
                            confirmPassword = it
                            passwordError = null
                        },
                        label = { Text("Confirm new password") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true
                    )
                    if (passwordError != null) {
                        Text(passwordError!!, color = StatusDanger, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        "Your password is managed by the workspace administrator.",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateLight
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (account == null) {
                            passwordError = "No active account."
                        } else if (currentPassword.isEmpty()) {
                            passwordError = "Enter your current password."
                        } else if (newPassword.length < 6) {
                            passwordError = "New password must be at least 6 characters."
                        } else if (newPassword != confirmPassword) {
                            passwordError = "New passwords do not match."
                        } else if (!savingPassword) {
                            savingPassword = true
                            passwordScope.launch {
                                val ok = runCatching {
                                    app.authManager.changePassword(
                                        account.username,
                                        currentPassword,
                                        newPassword
                                    )
                                }.getOrElse { false }
                                savingPassword = false
                                if (ok) {
                                    showPasswordDialog = false
                                    viewModel.emitMessage("Password updated")
                                } else {
                                    passwordError = "Current password is incorrect."
                                }
                            }
                        }
                    },
                    enabled = account != null && !savingPassword
                ) { Text("Update") }
            },
            dismissButton = { TextButton(onClick = { showPasswordDialog = false }) { Text("Cancel") } }
        )
    }

    if (showLogsDialog) {
        AlertDialog(
            onDismissRequest = { showLogsDialog = false },
            title = { Text("Activity Logs") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(logs.take(50)) { log ->
                        Column {
                            Text("[${log.category}] ${log.title}", style = MaterialTheme.typography.labelLarge)
                            if (log.details.isNotBlank()) Text(log.details, style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                            Text("${log.actor} • ${ReportCalculator.formatTimestamp12Hr(log.createdAt)}", style = MaterialTheme.typography.labelSmall, color = SlateLight)
                            HorizontalDivider(Modifier.padding(top = 4.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLogsDialog = false }) { Text("Close") } }
        )
    }
}

@Composable
fun BackupScreen(
    viewModel: CspMonitorViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val csps by viewModel.csps.collectAsState()
    val reports by viewModel.allReports.collectAsState()
    val followUps by viewModel.allFollowUps.collectAsState()
    val history by viewModel.backupHistory.collectAsState()

    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
    val defaultName = "CSPMonitor_Backup_$stamp.json"

    val createDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.saveBackupToUri(uri, defaultName)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "Backup",
            subtitle = "Save an offline database snapshot",
            onBack = onBack
        )
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                BankingCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(AppIcons.Backup, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Full Offline Database Snapshot", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Includes all CSPs (${csps.size}), Operators, Reports (${reports.size}), Targets, Follow-ups (${followUps.size}), Templates & Settings.",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { viewModel.saveBackupToDownloads(defaultName) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(AppIcons.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Backup to Downloads")
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                try {
                                    createDocLauncher.launch(defaultName)
                                } catch (_: ActivityNotFoundException) {
                                    viewModel.saveBackupToDownloads(defaultName)
                                } catch (t: Throwable) {
                                    viewModel.emitMessage("Picker failed: ${t.message}")
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Pick Folder (SAF)")
                        }
                        OutlinedButton(onClick = { viewModel.shareBackup(context) }, modifier = Modifier.weight(1f)) {
                            Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share Backup")
                        }
                    }
                }
            }
            item {
                SectionHeader("Backup History", "Recorded backup exports")
            }
            if (history.isEmpty()) {
                item {
                    BankingCard {
                        IllustratedEmptyState(
                            imageRes = R.drawable.empty_no_backup,
                            title = "No backups yet",
                            subtitle = "Saved database snapshots will be listed here."
                        )
                    }
                }
            }
            items(history, key = { it.id }) { b ->
                BankingCard {
                    Text(b.fileName, style = MaterialTheme.typography.titleSmall)
                    Text("${b.recordSummary} • ${ReportCalculator.formatTimestamp12Hr(b.createdAt)}", style = MaterialTheme.typography.bodySmall, color = SlateMuted)
                }
            }
        }
    }
}

@Composable
fun RestoreScreen(
    viewModel: CspMonitorViewModel,
    onBack: () -> Unit
) {
    var preview by remember { mutableStateOf<BackupPreview?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var confirmRestore by remember { mutableStateOf(false) }

    val openDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            errorMsg = null
            preview = null
            viewModel.validateBackupUri(uri) { res ->
                res.onSuccess { preview = it }
                    .onFailure { errorMsg = it.message ?: "Invalid backup file" }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "Restore",
            subtitle = "Validate and restore a backup",
            onBack = onBack
        )
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BankingCard {
                Text("Safe Validated Restore", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Select a CSPMonitor_Backup_*.json file. The file schema, unique CSP IDs, and foreign-key integrity are validated before any restore occurs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        try {
                            openDocLauncher.launch(arrayOf("*/*"))
                        } catch (_: ActivityNotFoundException) {
                            errorMsg = "No file picker app available on this device."
                        } catch (t: Throwable) {
                            errorMsg = "Could not open file picker: ${t.message}"
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(AppIcons.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Select Backup File")
                }
            }

            if (errorMsg != null) {
                BankingCard(containerColor = StatusDangerBg, borderColor = StatusDanger) {
                    Text("Backup Validation Failed", style = MaterialTheme.typography.titleSmall, color = StatusDanger)
                    Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = StatusDanger)
                }
            }

            preview?.let { p ->
                BankingCard(containerColor = MintSurface, borderColor = MintBorder) {
                    Text("Backup Validated Successfully", style = MaterialTheme.typography.titleMedium, color = EmeraldDeep)
                    Spacer(Modifier.height(6.dp))
                    Text("Exported On: ${p.exportedAtFormatted}", style = MaterialTheme.typography.bodySmall)
                    Text("CSPs: ${p.cspCount} • Reports: ${p.reportCount}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text("Targets: ${p.targetCount} • Follow-ups: ${p.followUpCount} • Audits: ${p.auditCount}", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { confirmRestore = true },
                        colors = ButtonDefaults.buttonColors(containerColor = StatusDanger),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Restore Database from Backup")
                    }
                }
            }
        }
    }

    if (confirmRestore && preview != null) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("Confirm Database Restore") },
            text = { Text("Restoring will replace current local data with ${preview!!.cspCount} CSPs, ${preview!!.reportCount} reports and ${preview!!.auditCount} audits from ${preview!!.exportedAtFormatted}. Proceed?") },
            confirmButton = {
                Button(
                    onClick = {
                        val payload = preview!!.payload
                        confirmRestore = false
                        viewModel.restoreBackup(payload) { res ->
                            res.onSuccess {
                                viewModel.emitMessage("Database restored successfully")
                                onBack()
                            }.onFailure { err ->
                                errorMsg = "Restore error: ${err.message}"
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusDanger)
                ) { Text("Restore Now") }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("Cancel") } }
        )
    }
}
