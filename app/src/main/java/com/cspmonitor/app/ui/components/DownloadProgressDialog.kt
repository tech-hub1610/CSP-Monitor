package com.cspmonitor.app.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.AccentBlue
import com.cspmonitor.app.ui.theme.AccentEmerald
import com.cspmonitor.app.ui.theme.AccentViolet
import com.cspmonitor.app.ui.theme.EmeraldAccent
import com.cspmonitor.app.ui.theme.EmeraldDeep
import com.cspmonitor.app.ui.theme.EmeraldPrimary
import com.cspmonitor.app.ui.theme.StatusDanger
import com.cspmonitor.app.ui.theme.StatusSuccess
import com.cspmonitor.app.utils.DownloadPhase
import com.cspmonitor.app.utils.DownloadProgress
import com.cspmonitor.app.utils.DownloadTracker

/**
 * Single animated modal that reflects the real byte progress of any report
 * being written to Downloads. It is mounted once at the app shell, so every
 * download entry point gets the same feedback without repeating UI code.
 */
@Composable
fun DownloadProgressHost() {
    val progress by DownloadTracker.state.collectAsState()
    AnimatedVisibility(visible = progress != null, enter = fadeIn(), exit = fadeOut()) {
        progress?.let { state ->
            DownloadProgressDialog(state)
        }
    }
}

@Composable
private fun DownloadProgressDialog(state: DownloadProgress) {
    val context = LocalContext.current
    val accent = when (state.phase) {
        DownloadPhase.DONE -> StatusSuccess
        DownloadPhase.FAILED -> StatusDanger
        DownloadPhase.PREPARING -> AccentViolet
        DownloadPhase.SAVING -> AccentBlue
    }
    Dialog(
        onDismissRequest = {
            if (!state.isActive) DownloadTracker.clear()
        },
        properties = DialogProperties(
            dismissOnBackPress = !state.isActive,
            dismissOnClickOutside = !state.isActive
        )
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            shadowElevation = 18.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DownloadBadge(state)
                    Spacer(Modifier.size(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = when (state.phase) {
                                DownloadPhase.PREPARING -> "Preparing report"
                                DownloadPhase.SAVING -> "Downloading"
                                DownloadPhase.DONE -> "Download complete"
                                DownloadPhase.FAILED -> "Download failed"
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = state.fileName,
                            fontSize = 12.sp,
                            maxLines = 2,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))

                if (state.phase == DownloadPhase.PREPARING) {
                    IndeterminateBar(accent)
                } else {
                    val animated by animateFloatAsState(
                        targetValue = state.percent / 100f,
                        animationSpec = tween(450),
                        label = "downloadProgress"
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(12.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.14f))
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(animated.coerceIn(0f, 1f))
                                .height(12.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(accent, accent.copy(alpha = 0.72f))
                                    )
                                )
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = when (state.phase) {
                            DownloadPhase.PREPARING -> "Reading audit data…"
                            DownloadPhase.FAILED -> state.message
                            else -> state.sizeLabel()
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    when (state.phase) {
                        DownloadPhase.PREPARING -> PercentBadge("…")
                        DownloadPhase.FAILED -> Unit
                        DownloadPhase.DONE -> PercentBadge("100%")
                        DownloadPhase.SAVING -> PercentBadge("${state.percent}%")
                    }
                }
                if (state.phase == DownloadPhase.SAVING) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = state.etaLabel(),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (state.phase == DownloadPhase.DONE) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = state.message.ifBlank { "Saved to Downloads/CSP Monitor" },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = StatusSuccess
                    )
                    Spacer(Modifier.height(16.dp))
                    val isPdf = state.mimeType == "application/pdf" ||
                        state.fileName.endsWith(".pdf", ignoreCase = true)
                    val isExcel = state.fileName.endsWith(".xlsx", ignoreCase = true) ||
                        state.fileName.endsWith(".xls", ignoreCase = true)
                    val openLabel = when {
                        isPdf -> "Open PDF"
                        isExcel -> "Open Excel"
                        else -> "Open File"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { DownloadTracker.clear() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Close")
                        }
                        if (!state.fileUri.isNullOrBlank()) {
                            Button(
                                onClick = {
                                    val uri = Uri.parse(state.fileUri)
                                    val resolvedMime = state.mimeType.ifBlank {
                                        when {
                                            isPdf -> "application/pdf"
                                            isExcel -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                                            else -> "*/*"
                                        }
                                    }
                                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, resolvedMime)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    val opened = runCatching {
                                        context.startActivity(viewIntent)
                                        true
                                    }.getOrElse {
                                        runCatching {
                                            context.startActivity(
                                                Intent.createChooser(viewIntent, openLabel).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                            )
                                            true
                                        }.getOrDefault(false)
                                    }
                                    if (!opened) {
                                        Toast.makeText(
                                            context,
                                            "No app found to open this file. Saved in ${state.message.ifBlank { "Downloads" }}",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                    DownloadTracker.clear()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = StatusSuccess,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(openLabel)
                            }
                        }
                    }
                } else if (state.phase == DownloadPhase.FAILED) {
                    Spacer(Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = { DownloadTracker.clear() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Close")
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadBadge(state: DownloadProgress) {
    val transition = rememberInfiniteTransition(label = "downloadPulse")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "downloadSpin"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "downloadPulseScale"
    )
    val colors = remember {
        listOf(EmeraldDeep, EmeraldPrimary, EmeraldAccent, AccentViolet, AccentBlue)
    }
    val ring = Brush.sweepGradient(colors)
    Box(
        Modifier
            .size(58.dp)
            .then(if (state.isActive) Modifier.rotate(rotation) else Modifier)
            .clip(CircleShape)
            .background(ring)
    ) {
        Box(
            Modifier
                .padding(4.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface)
                .fillMaxWidth()
                .height(50.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = when (state.phase) {
                    DownloadPhase.DONE -> AppIcons.CheckCircle
                    DownloadPhase.FAILED -> AppIcons.AlertCircle
                    else -> AppIcons.Download
                },
                contentDescription = null,
                tint = when (state.phase) {
                    DownloadPhase.DONE -> StatusSuccess
                    DownloadPhase.FAILED -> StatusDanger
                    else -> EmeraldAccent
                },
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
private fun IndeterminateBar(accent: Color) {
    val transition = rememberInfiniteTransition(label = "indeterminate")
    val shift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "indeterminateShift"
    )
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(12.dp)
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.14f))
    ) {
        val barWidth = maxWidth * 0.35f
        val travel = maxWidth - barWidth
        Box(
            Modifier
                .offset(x = travel * shift)
                .width(barWidth)
                .height(12.dp)
                .clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(accent, accent.copy(alpha = 0.5f))))
        )
    }
}

@Composable
private fun PercentBadge(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(EmeraldPrimary.copy(alpha = 0.10f))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = EmeraldPrimary
        )
    }
}
