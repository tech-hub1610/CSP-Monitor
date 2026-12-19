package com.cspmonitor.app.ui.screens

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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.cspmonitor.app.CspMonitorApp
import com.cspmonitor.app.data.db.CspWithOperators
import com.cspmonitor.app.security.AuthRole
import com.cspmonitor.app.security.ManagedUser
import com.cspmonitor.app.security.ServiceKey
import com.cspmonitor.app.ui.components.*
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.CspMonitorViewModel
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun AdminManagementScreen(
    viewModel: CspMonitorViewModel,
    onBack: () -> Unit,
    onOpenParameters: () -> Unit,
    onOpenTargets: () -> Unit,
    onOpenHourly: () -> Unit,
    onOpenNotifications: () -> Unit
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as CspMonitorApp }
    val session by app.authManager.session.collectAsState()
    val assignments by app.authManager.assignments.collectAsState()
    val grants by app.authManager.grants.collectAsState()
    val csps by viewModel.csps.collectAsState()
    val settings by viewModel.appSettings.collectAsState()
    val palette = remember(settings.themePalette) { AppThemePalette.fromId(settings.themePalette) }

    if (session?.role != AuthRole.ADMIN) {
        Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            PageHeader(
                title = "Admin console",
                subtitle = "Administrator access required",
                onBack = onBack
            )
            BankingCard(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(AppIcons.Lock, contentDescription = null, tint = StatusDanger, modifier = Modifier.size(20.dp))
                    Text(
                        "Only administrators can manage users, roles and assignments.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
        return
    }

    var usersVersion by remember { mutableIntStateOf(0) }
    var users by remember { mutableStateOf<List<ManagedUser>>(emptyList()) }
    var usersLoading by remember { mutableStateOf(true) }
    LaunchedEffect(usersVersion) {
        usersLoading = true
        users = runCatching { app.authManager.listUsers() }.getOrElse { emptyList() }
        usersLoading = false
    }
    val selfUsername = session?.username

    var showUserEditor by remember { mutableStateOf(false) }
    var editingUser by remember { mutableStateOf<ManagedUser?>(null) }
    var resetUser by remember { mutableStateOf<ManagedUser?>(null) }
    var deleteUser by remember { mutableStateOf<ManagedUser?>(null) }
    var assignUser by remember { mutableStateOf<ManagedUser?>(null) }
    var servicesUser by remember { mutableStateOf<ManagedUser?>(null) }

    fun reloadUsers() {
        usersVersion++
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PageHeader(
            title = "Admin console",
            subtitle = "Users, roles, services and CSP assignments",
            onBack = onBack
        ) {
            IconButton(
                onClick = { reloadUsers() },
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = palette.softContainer,
                    contentColor = palette.primary
                )
            ) {
                Icon(AppIcons.Refresh, contentDescription = "Refresh users", modifier = Modifier.size(20.dp))
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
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
                                "Users",
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.primary
                            )
                            Text(
                                "${users.size} account(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                editingUser = null
                                showUserEditor = true
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(AppIcons.UserPlus, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add user")
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (usersLoading) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                "Loading workspace accounts…",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                        }
                    } else if (users.isEmpty()) {
                        Text(
                            "No accounts found.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted
                        )
                    } else {
                        users.forEachIndexed { index, user ->
                            if (index > 0) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.padding(vertical = 10.dp)
                                )
                            }
                            ManagedUserRow(
                                user = user,
                                assignmentCount = assignments[user.username]?.size ?: 0,
                                serviceCount = app.authManager.effectiveServices(user.username, user.role).size,
                                hasCustomServices = grants.containsKey(user.username),
                                isSelf = user.username == selfUsername,
                                onAssign = { assignUser = user },
                                onServices = { servicesUser = user },
                                onEdit = {
                                    editingUser = user
                                    showUserEditor = true
                                },
                                onResetPassword = { resetUser = user },
                                onDelete = { deleteUser = user }
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Supervisors see only the CSPs assigned to them. Accounts without assignments keep full visibility.",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateLight
                    )
                }
            }

            item {
                SectionHeader(
                    title = "Management tools",
                    subtitle = "Configure reporting, deadlines and alerts"
                )
            }
            item {
                BankingCard(contentPadding = PaddingValues(0.dp)) {
                    ToolRow(
                        icon = AppIcons.Settings,
                        title = "Report parameters & quick remarks",
                        subtitle = "Add, reorder and enable report fields",
                        iconTint = AccentBlue,
                        iconBackground = AccentBlueSoft,
                        onClick = onOpenParameters
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(start = 62.dp)
                    )
                    ToolRow(
                        icon = AppIcons.Target,
                        title = "Targets",
                        subtitle = "Assign and track CSP targets",
                        iconTint = AccentViolet,
                        iconBackground = AccentVioletSoft,
                        onClick = onOpenTargets
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(start = 62.dp)
                    )
                    ToolRow(
                        icon = AppIcons.HourlyMonitor,
                        title = "Hourly reporting & deadlines",
                        subtitle = "Cycles, slots and deadline times",
                        iconTint = AccentTeal,
                        iconBackground = AccentTealSoft,
                        onClick = onOpenHourly
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(start = 62.dp)
                    )
                    ToolRow(
                        icon = AppIcons.Notifications,
                        title = "Notifications",
                        subtitle = "Reminders and alert sounds",
                        iconTint = AccentAmber,
                        iconBackground = AccentAmberSoft,
                        onClick = onOpenNotifications
                    )
                }
            }
        }
    }

    if (showUserEditor) {
        val target = editingUser
        UserEditorDialog(
            user = target,
            onDismiss = {
                showUserEditor = false
                editingUser = null
            },
            onSubmit = { username, displayName, role, password ->
                val ok = if (target == null) {
                    app.authManager.createUser(username, password, displayName, role)
                } else {
                    app.authManager.updateUser(target.username, displayName, role)
                }
                if (ok) {
                    reloadUsers()
                    viewModel.emitMessage(
                        if (target == null) "User @$username created" else "User @${target.username} updated"
                    )
                }
                ok
            }
        )
    }

    val resetTarget = resetUser
    if (resetTarget != null) {
        ResetPasswordDialog(
            user = resetTarget,
            onDismiss = { resetUser = null },
            onSubmit = { newPassword ->
                val ok = app.authManager.adminResetPassword(resetTarget.username, newPassword)
                if (ok) {
                    viewModel.emitMessage("Password reset for @${resetTarget.username}")
                }
                ok
            }
        )
    }

    val deleteTarget = deleteUser
    if (deleteTarget != null) {
        DeleteUserDialog(
            user = deleteTarget,
            isSelf = deleteTarget.username == selfUsername,
            onDismiss = { deleteUser = null },
            onConfirm = {
                val ok = app.authManager.deleteUser(deleteTarget.username)
                if (ok) {
                    reloadUsers()
                    viewModel.emitMessage("User @${deleteTarget.username} deleted")
                }
                ok
            }
        )
    }

    val adminScope = rememberCoroutineScope()
    val assignmentTarget = assignUser
    if (assignmentTarget != null) {
        AssignCspDialog(
            user = assignmentTarget,
            availableCsps = csps,
            initialSelection = app.authManager.assignmentsFor(assignmentTarget.username),
            onDismiss = { assignUser = null },
            onSave = { selection ->
                adminScope.launch {
                    runCatching { app.authManager.setAssignments(assignmentTarget.username, selection) }
                    assignUser = null
                    viewModel.emitMessage(
                        if (selection.isEmpty()) "Cleared CSP assignments for @${assignmentTarget.username}"
                        else "Assigned ${selection.size} CSP(s) to @${assignmentTarget.username}"
                    )
                }
            }
        )
    }

    val servicesTarget = servicesUser
    if (servicesTarget != null) {
        AssignServicesDialog(
            user = servicesTarget,
            initialSelection = app.authManager.grantsFor(servicesTarget.username),
            usesDefaults = !app.authManager.hasCustomGrants(servicesTarget.username),
            onDismiss = { servicesUser = null },
            onSave = { selection ->
                adminScope.launch {
                    runCatching { app.authManager.setServiceGrants(servicesTarget.username, selection) }
                    servicesUser = null
                    viewModel.emitMessage(
                        "Enabled ${selection.size} service(s) for @${servicesTarget.username}"
                    )
                }
            }
        )
    }
}

@Composable
private fun ManagedUserRow(
    user: ManagedUser,
    assignmentCount: Int,
    serviceCount: Int,
    hasCustomServices: Boolean,
    isSelf: Boolean,
    onAssign: () -> Unit,
    onServices: () -> Unit,
    onEdit: () -> Unit,
    onResetPassword: () -> Unit,
    onDelete: () -> Unit
) {
    val isAdmin = user.role == AuthRole.ADMIN
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (isAdmin) AccentIndigoSoft else AccentBlueSoft),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = user.displayName.trim().take(1).uppercase().ifBlank { "?" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (isAdmin) AccentIndigo else AccentBlue
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = user.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                StatusBadge(
                    text = user.role.label,
                    textColor = if (isAdmin) AccentIndigo else AccentBlue,
                    bgColor = if (isAdmin) AccentIndigoSoft else AccentBlueSoft
                )
                if (isSelf) {
                    StatusBadge("You", StatusSuccess, StatusSuccessBg)
                }
            }
            Text(
                text = "@${user.username}",
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted
            )
            if (user.role == AuthRole.SUPERVISOR) {
                Text(
                    text = if (assignmentCount > 0) "$assignmentCount CSP(s) assigned" else "No CSPs assigned",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (assignmentCount > 0) MaterialTheme.colorScheme.primary else SlateLight
                )
                Text(
                    text = if (hasCustomServices) "$serviceCount service(s) enabled" else "$serviceCount default service(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasCustomServices) AccentTeal else SlateLight
                )
            } else {
                Text(
                    text = "Full access to all services",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateLight
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (user.role == AuthRole.SUPERVISOR) {
                    UserAction("Services", AppIcons.ShieldCheck, AccentTeal, onServices)
                    UserAction("Assign CSPs", AppIcons.Layers, MaterialTheme.colorScheme.primary, onAssign)
                }
                UserAction("Edit", AppIcons.Edit, AccentBlue, onEdit)
                UserAction("Reset password", AppIcons.Lock, AccentAmber, onResetPassword)
                if (!isSelf) {
                    UserAction("Delete", AppIcons.Trash, StatusDanger, onDelete)
                }
            }
        }
    }
}

@Composable
private fun UserAction(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = tint)
    }
}

@Composable
private fun UserEditorDialog(
    user: ManagedUser?,
    onDismiss: () -> Unit,
    onSubmit: suspend (username: String, displayName: String, role: AuthRole, password: String) -> Boolean
) {
    val isEdit = user != null
    val scope = rememberCoroutineScope()
    var busy by remember(user) { mutableStateOf(false) }
    var username by remember(user) { mutableStateOf(user?.username.orEmpty()) }
    var displayName by remember(user) { mutableStateOf(user?.displayName.orEmpty()) }
    var role by remember(user) { mutableStateOf(user?.role ?: AuthRole.SUPERVISOR) }
    var password by remember(user) { mutableStateOf("") }
    var confirmPassword by remember(user) { mutableStateOf("") }
    var errorMsg by remember(user) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(18.dp),
        title = { Text(if (isEdit) "Edit user" else "Add user") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = username,
                    onValueChange = {
                        username = it
                        errorMsg = null
                    },
                    label = { Text("Username") },
                    enabled = !isEdit,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = displayName,
                    onValueChange = {
                        displayName = it
                        errorMsg = null
                    },
                    label = { Text("Display name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Role", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(AuthRole.ADMIN, AuthRole.SUPERVISOR).forEach { option ->
                        FilterChip(
                            selected = role == option,
                            onClick = {
                                role = option
                                errorMsg = null
                            },
                            label = { Text(option.label) }
                        )
                    }
                }
                if (!isEdit) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            errorMsg = null
                        },
                        label = { Text("Password (min 6)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = {
                            confirmPassword = it
                            errorMsg = null
                        },
                        label = { Text("Confirm password") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                errorMsg?.let {
                    Text(it, color = StatusDanger, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val normalized = username.trim().lowercase(Locale.US)
                    when {
                        normalized.isEmpty() -> errorMsg = "Username is required."
                        displayName.isBlank() -> errorMsg = "Display name is required."
                        !isEdit && password.length < 6 -> errorMsg = "Password must be at least 6 characters."
                        !isEdit && password != confirmPassword -> errorMsg = "Passwords do not match."
                        busy -> Unit
                        else -> {
                            busy = true
                            scope.launch {
                                val ok = runCatching {
                                    onSubmit(normalized, displayName.trim(), role, password)
                                }.getOrElse { false }
                                busy = false
                                if (ok) {
                                    onDismiss()
                                } else {
                                    errorMsg = if (isEdit) {
                                        "Could not update this user. At least one administrator must remain."
                                    } else {
                                        "That username is already in use."
                                    }
                                }
                            }
                        }
                    }
                },
                enabled = !busy
            ) {
                Text(if (isEdit) "Save changes" else "Create user")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ResetPasswordDialog(
    user: ManagedUser,
    onDismiss: () -> Unit,
    onSubmit: suspend (newPassword: String) -> Boolean
) {
    val scope = rememberCoroutineScope()
    var busy by remember(user) { mutableStateOf(false) }
    var password by remember(user) { mutableStateOf("") }
    var confirmPassword by remember(user) { mutableStateOf("") }
    var errorMsg by remember(user) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(18.dp),
        title = { Text("Reset password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "@${user.username} • ${user.displayName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        errorMsg = null
                    },
                    label = { Text("New password (min 6)") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = {
                        confirmPassword = it
                        errorMsg = null
                    },
                    label = { Text("Confirm new password") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                errorMsg?.let {
                    Text(it, color = StatusDanger, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        password.length < 6 -> errorMsg = "Password must be at least 6 characters."
                        password != confirmPassword -> errorMsg = "Passwords do not match."
                        busy -> Unit
                        else -> {
                            busy = true
                            scope.launch {
                                val ok = runCatching { onSubmit(password) }.getOrElse { false }
                                busy = false
                                if (ok) onDismiss() else errorMsg = "Could not reset this password."
                            }
                        }
                    }
                },
                enabled = !busy
            ) {
                Text("Reset password")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun DeleteUserDialog(
    user: ManagedUser,
    isSelf: Boolean,
    onDismiss: () -> Unit,
    onConfirm: suspend () -> Boolean
) {
    val scope = rememberCoroutineScope()
    var busy by remember(user) { mutableStateOf(false) }
    var errorMsg by remember(user) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(18.dp),
        title = { Text("Delete user") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Delete @${user.username} (${user.displayName})? Any CSP assignments for this account are removed.",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (isSelf) {
                    Text(
                        "You cannot delete the account you are signed in with.",
                        color = StatusDanger,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                errorMsg?.let {
                    Text(it, color = StatusDanger, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!busy) {
                        busy = true
                        scope.launch {
                            val ok = runCatching { onConfirm() }.getOrElse { false }
                            busy = false
                            if (ok) {
                                onDismiss()
                            } else {
                                errorMsg = "This account cannot be deleted. At least one administrator must remain."
                            }
                        }
                    }
                },
                enabled = !isSelf && !busy,
                colors = ButtonDefaults.buttonColors(containerColor = StatusDanger)
            ) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AssignServicesDialog(
    user: ManagedUser,
    initialSelection: Set<ServiceKey>,
    usesDefaults: Boolean,
    onDismiss: () -> Unit,
    onSave: (Set<ServiceKey>) -> Unit
) {
    var selected by remember(user) { mutableStateOf(initialSelection) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        ) {
            Column {
                Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Service access",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "@${user.username} · ${user.displayName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                        }
                        StatusBadge(
                            text = "${selected.size}/${ServiceKey.all.size}",
                            textColor = AccentTeal,
                            bgColor = AccentTealSoft
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (usesDefaults) {
                            "This user currently has the default service set. Adjust below to customise."
                        } else {
                            "Choose which services this user can open. Admins always have full access."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { selected = ServiceKey.all.toSet() },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                        ) { Text("Select all", style = MaterialTheme.typography.labelMedium) }
                        TextButton(
                            onClick = { selected = ServiceKey.supervisorDefaults },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                        ) { Text("Defaults", style = MaterialTheme.typography.labelMedium) }
                        TextButton(
                            onClick = { selected = emptySet() },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                        ) { Text("Clear", style = MaterialTheme.typography.labelMedium, color = StatusDanger) }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    ServiceKey.grouped().forEach { (group, services) ->
                        Text(
                            group.label.uppercase(Locale.US),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                        )
                        services.forEach { service ->
                            ServiceToggleRow(
                                service = service,
                                checked = service in selected,
                                onToggle = {
                                    selected = if (service in selected) selected - service else selected + service
                                }
                            )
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
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text("Cancel")
                    }
                    Button(onClick = { onSave(selected) }, modifier = Modifier.weight(1f)) {
                        Text("Save access")
                    }
                }
            }
        }
    }
}

@Composable
private fun ServiceToggleRow(
    service: ServiceKey,
    checked: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                service.label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                service.description,
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted
            )
        }
    }
}

@Composable
private fun AssignCspDialog(
    user: ManagedUser,
    availableCsps: List<CspWithOperators>,
    initialSelection: Set<String>,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit
) {
    var query by remember(user) { mutableStateOf("") }
    var selected by remember(user) { mutableStateOf(initialSelection) }

    val activeCsps = remember(availableCsps) {
        availableCsps.filter { it.csp.isActive }.sortedBy { it.csp.cspId }
    }
    val visibleCsps = remember(activeCsps, query) {
        val term = query.trim()
        if (term.isEmpty()) activeCsps
        else activeCsps.filter {
            it.csp.cspId.contains(term, ignoreCase = true) ||
                it.csp.cspName.contains(term, ignoreCase = true) ||
                it.csp.branchName.contains(term, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(18.dp),
        title = { Text("Assign CSPs") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "@${user.username} • ${selected.size} selected",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted
                )
                SmoothSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "Search CSPs..."
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { selected = selected + visibleCsps.map { it.csp.cspId } },
                        enabled = visibleCsps.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Select all")
                    }
                    OutlinedButton(
                        onClick = { selected = emptySet() },
                        enabled = selected.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Clear")
                    }
                }
                if (visibleCsps.isEmpty()) {
                    Text(
                        "No active CSPs match this search.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(visibleCsps, key = { it.csp.cspId }) { cw ->
                            val cspId = cw.csp.cspId
                            val checked = cspId in selected
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selected = if (checked) selected - cspId else selected + cspId
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = {
                                        selected = if (checked) selected - cspId else selected + cspId
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = cw.csp.cspName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$cspId • ${cw.csp.branchName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SlateMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(selected) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
