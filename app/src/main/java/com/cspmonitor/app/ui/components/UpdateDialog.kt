package com.cspmonitor.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cspmonitor.app.BuildConfig
import com.cspmonitor.app.R
import com.cspmonitor.app.online.UpdateManifest
import com.cspmonitor.app.online.UpdateState
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.AccentBlue
import com.cspmonitor.app.ui.theme.AccentBlueSoft
import com.cspmonitor.app.ui.theme.EmeraldAccent
import com.cspmonitor.app.ui.theme.EmeraldPrimary
import com.cspmonitor.app.ui.theme.SlateMuted
import com.cspmonitor.app.ui.theme.StatusDanger
import com.cspmonitor.app.ui.theme.StatusDangerBg
import com.cspmonitor.app.ui.theme.StatusSuccess
import com.cspmonitor.app.ui.theme.StatusSuccessBg
import com.cspmonitor.app.ui.theme.StatusWarning
import com.cspmonitor.app.ui.theme.StatusWarningBg
import java.util.Locale

/**
 * Global prompt for the in-app updater. The dialog stays open through check,
 * download, permission and install states so the user always knows what is
 * happening.
 */
@Composable
fun UpdateDialog(
    state: UpdateState,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
    onInstall: () -> Unit,
    onCancelDownload: () -> Unit,
    onRetry: () -> Unit,
    onOpenPermission: () -> Unit
) {
    if (state is UpdateState.Idle) return
    val manifest = state.manifestOrNull
    val mandatory = manifest?.mandatory == true

    Dialog(
        onDismissRequest = { if (!mandatory) onLater() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !mandatory,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.93f),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 24.dp
        ) {
            Column(modifier = Modifier.padding(22.dp)) {
                UpdateDialogHeader(state = state, mandatory = mandatory)
                Spacer(Modifier.height(16.dp))

                when (state) {
                    is UpdateState.Checking -> CheckingBody(state.manual)
                    is UpdateState.UpToDate -> UpToDateBody()
                    is UpdateState.Available -> AvailableBody(state.manifest)
                    is UpdateState.Downloading -> DownloadingBody(state)
                    is UpdateState.ReadyToInstall -> ReadyBody(state.manifest)
                    is UpdateState.NeedsInstallPermission -> PermissionBody()
                    is UpdateState.Failed -> FailedBody(state.message, state.manifest != null)
                    UpdateState.Idle -> Unit
                }

                Spacer(Modifier.height(20.dp))

                when (state) {
                    is UpdateState.Checking -> {
                        if (state.manual) {
                            TextButton(
                                onClick = onLater,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Cancel") }
                        }
                    }

                    is UpdateState.UpToDate -> {
                        Button(
                            onClick = onLater,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) { Text("Close") }
                    }

                    is UpdateState.Available -> {
                        if (mandatory) {
                            Button(
                                onClick = onUpdate,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp)
                            ) { Text("Update now") }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = onLater,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp)
                                ) { Text("Later") }
                                Button(
                                    onClick = onUpdate,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(
                                        AppIcons.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Update now")
                                }
                            }
                        }
                    }

                    is UpdateState.Downloading -> {
                        OutlinedButton(
                            onClick = onCancelDownload,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) { Text("Cancel download") }
                    }

                    is UpdateState.ReadyToInstall -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = onLater,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp)
                            ) { Text("Later") }
                            Button(
                                onClick = onInstall,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp)
                            ) { Text("Install now") }
                        }
                    }

                    is UpdateState.NeedsInstallPermission -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = onOpenPermission,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp)
                            ) { Text("Open settings") }
                            Button(
                                onClick = onInstall,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp)
                            ) { Text("Install now") }
                        }
                    }

                    is UpdateState.Failed -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = onLater,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp)
                            ) { Text("Close") }
                            Button(
                                onClick = onRetry,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp)
                            ) { Text("Retry") }
                        }
                    }

                    UpdateState.Idle -> Unit
                }
            }
        }
    }
}

@Composable
private fun UpdateDialogHeader(state: UpdateState, mandatory: Boolean) {
    val (title, subtitle) = when (state) {
        is UpdateState.Checking -> "Checking for updates" to "Looking for the latest CSP Monitor release."
        is UpdateState.UpToDate -> "You're up to date" to "This device already has the latest release."
        is UpdateState.Available -> "Update available" to "A newer CSP Monitor version is ready to download."
        is UpdateState.Downloading -> "Downloading update" to "Keep the app open while the download finishes."
        is UpdateState.ReadyToInstall -> "Ready to install" to "The package has been verified and is ready."
        is UpdateState.NeedsInstallPermission -> "Allow the install" to "Android needs permission to install this update."
        is UpdateState.Failed -> "Update failed" to "The update could not be completed."
        UpdateState.Idle -> "" to ""
    }

    val accent = when (state) {
        is UpdateState.UpToDate -> StatusSuccess
        is UpdateState.Failed -> StatusDanger
        is UpdateState.NeedsInstallPermission -> StatusWarning
        else -> EmeraldPrimary
    }
    val soft = when (state) {
        is UpdateState.UpToDate -> StatusSuccessBg
        is UpdateState.Failed -> StatusDangerBg
        is UpdateState.NeedsInstallPermission -> StatusWarningBg
        else -> AccentBlueSoft
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(
                    Brush.linearGradient(
                        if (state is UpdateState.Available || state is UpdateState.Downloading) {
                            listOf(EmeraldPrimary, EmeraldAccent)
                        } else {
                            listOf(soft, soft)
                        }
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            when (state) {
                is UpdateState.Checking, is UpdateState.Downloading -> CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 3.dp,
                    color = if (state is UpdateState.Downloading) EmeraldPrimary else AccentBlue
                )

                is UpdateState.UpToDate -> Icon(
                    AppIcons.CheckCircle,
                    contentDescription = null,
                    tint = StatusSuccess,
                    modifier = Modifier.size(27.dp)
                )

                is UpdateState.Failed -> Icon(
                    AppIcons.XCircle,
                    contentDescription = null,
                    tint = StatusDanger,
                    modifier = Modifier.size(27.dp)
                )

                is UpdateState.NeedsInstallPermission -> Icon(
                    AppIcons.ShieldCheck,
                    contentDescription = null,
                    tint = StatusWarning,
                    modifier = Modifier.size(27.dp)
                )

                else -> Image(
                    painter = painterResource(R.mipmap.ic_launcher),
                    contentDescription = null,
                    modifier = Modifier.size(54.dp)
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(3.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (mandatory && state is UpdateState.Available) {
            Text(
                "Required",
                style = MaterialTheme.typography.labelSmall,
                color = StatusWarning,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(StatusWarningBg)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
    if (state is UpdateState.Available || state is UpdateState.Downloading ||
        state is UpdateState.ReadyToInstall || state is UpdateState.NeedsInstallPermission
    ) {
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(14.dp))
        VersionRow(state.manifestOrNull)
    }
}

@Composable
private fun VersionRow(manifest: UpdateManifest?) {
    manifest ?: return
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        VersionChip("Installed", "v${BuildConfig.VERSION_NAME}", SlateMuted, AccentBlueSoft)
        Spacer(Modifier.width(12.dp))
        Icon(
            AppIcons.ArrowRight,
            contentDescription = null,
            tint = EmeraldPrimary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        VersionChip("New", "v${manifest.versionName}", EmeraldPrimary, StatusSuccessBg)
    }
}

@Composable
private fun VersionChip(label: String, version: String, tint: androidx.compose.ui.graphics.Color, background: androidx.compose.ui.graphics.Color) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = SlateMuted)
        Text(version, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = tint)
    }
}

@Composable
private fun CheckingBody(manual: Boolean) {
    Text(
        if (manual) "Contacting the release server…" else "Checking in the background…",
        style = MaterialTheme.typography.bodyMedium,
        color = SlateMuted
    )
}

@Composable
private fun UpToDateBody() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(StatusSuccessBg)
            .padding(14.dp)
    ) {
        Column {
            Text(
                "CSP Monitor v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(3.dp))
            Text(
                "No newer release is available right now. You will be prompted automatically when one is published.",
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted
            )
        }
    }
}

@Composable
private fun AvailableBody(manifest: UpdateManifest) {
    if (manifest.notes.isNotEmpty()) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "What's new",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = EmeraldPrimary
                )
                manifest.notes.take(6).forEach { note ->
                    Row(verticalAlignment = Alignment.Top) {
                        Text("•", color = EmeraldPrimary, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(7.dp))
                        Text(
                            note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    Text(
        buildString {
            append("Download size ${formatBytes(manifest.sizeBytes)}")
            if (manifest.publishedAt.isNotBlank()) append(" · ${manifest.publishedAt}")
            if (manifest.mandatory) append(" · This update is required.")
        },
        style = MaterialTheme.typography.bodySmall,
        color = SlateMuted
    )
}

@Composable
private fun DownloadingBody(state: UpdateState.Downloading) {
    val total = state.totalBytes
    val fraction = if (total > 0L) {
        (state.downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    } else 0f
    Column {
        if (total > 0L) {
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = EmeraldPrimary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = EmeraldPrimary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "CSP Monitor v${state.manifest.versionName}",
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted
            )
            Text(
                if (total > 0L) {
                    String.format(
                        Locale.US,
                        "%d%% · %s of %s",
                        (fraction * 100).toInt(),
                        formatBytes(state.downloadedBytes),
                        formatBytes(total)
                    )
                } else {
                    formatBytes(state.downloadedBytes)
                },
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = EmeraldPrimary
            )
        }
    }
}

@Composable
private fun ReadyBody(manifest: UpdateManifest) {
    Text(
        "CSP Monitor v${manifest.versionName} has been downloaded and its checksum matched the published release record.",
        style = MaterialTheme.typography.bodyMedium,
        color = SlateMuted
    )
    Spacer(Modifier.height(8.dp))
    Text(
        "Android will open its package installer. Choose Install to finish.",
        style = MaterialTheme.typography.bodySmall,
        color = SlateMuted
    )
}

@Composable
private fun PermissionBody() {
    Text(
        "Allow CSP Monitor to install unknown apps in Android Settings, then return here and tap Install now.",
        style = MaterialTheme.typography.bodyMedium,
        color = SlateMuted,
        textAlign = TextAlign.Start
    )
}

@Composable
private fun FailedBody(message: String, canRetry: Boolean) {
    Text(
        message,
        style = MaterialTheme.typography.bodyMedium,
        color = SlateMuted
    )
    if (!canRetry) {
        Spacer(Modifier.height(8.dp))
        Text(
            "Updates are published on the CSP Monitor release page. Try again when you are online.",
            style = MaterialTheme.typography.bodySmall,
            color = SlateMuted
        )
    }
}

private val UpdateState.manifestOrNull: UpdateManifest?
    get() = when (this) {
        is UpdateState.Available -> manifest
        is UpdateState.Downloading -> manifest
        is UpdateState.ReadyToInstall -> manifest
        is UpdateState.NeedsInstallPermission -> manifest
        is UpdateState.Failed -> manifest
        else -> null
    }

private fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "Unknown"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}
