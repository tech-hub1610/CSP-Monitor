package com.cspmonitor.app.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.screens.AuditColorDialog
import com.cspmonitor.app.ui.theme.AccentIndigo
import com.cspmonitor.app.ui.theme.AccentIndigoSoft
import com.cspmonitor.app.ui.theme.SlateMuted
import com.cspmonitor.app.ui.theme.StatusSuccess

private const val PREFS = "app_permissions"
private const val KEY_ONBOARDED = "onboarded_v1"

private fun requiredPermissions(context: Context): List<Pair<String, String>> {
    val list = mutableListOf<Pair<String, String>>()
    if (!granted(context, Manifest.permission.CAMERA)) {
        list += Manifest.permission.CAMERA to "Camera — audit selfies and evidence photos"
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        !granted(context, Manifest.permission.POST_NOTIFICATIONS)
    ) {
        list += Manifest.permission.POST_NOTIFICATIONS to "Notifications — report reminders and download progress"
    }
    if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
        !granted(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
    ) {
        list += Manifest.permission.WRITE_EXTERNAL_STORAGE to "Storage — saving reports to Downloads"
    }
    return list
}

private fun granted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

/**
 * One-time, friendly permission request after the first successful sign-in.
 * The dialog explains each capability before the system prompts appear.
 */
@Composable
fun PermissionOnboarding(visible: Boolean) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    val missing = remember { requiredPermissions(context) }
    var show by remember {
        mutableStateOf(visible && missing.isNotEmpty() && !prefs.getBoolean(KEY_ONBOARDED, false))
    }
    var explain by remember { mutableStateOf(true) }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        prefs.edit().putBoolean(KEY_ONBOARDED, true).apply()
        show = false
    }

    if (!show || missing.isEmpty()) return

    if (explain) {
        AuditColorDialog(
            title = "Set up CSP Monitor",
            accent = AccentIndigo,
            soft = AccentIndigoSoft,
            icon = AppIcons.ShieldCheck,
            onDismissRequest = {
                prefs.edit().putBoolean(KEY_ONBOARDED, true).apply()
                show = false
            },
            confirmLabel = "Continue",
            onConfirm = { explain = false },
            dismissLabel = "Not now",
            onDismiss = {
                prefs.edit().putBoolean(KEY_ONBOARDED, true).apply()
                show = false
            }
        ) {
            Text(
                "CSP Monitor works best with a few device permissions. You can change these later in Android settings.",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                missing.forEach { (_, reason) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            AppIcons.CheckCircle,
                            contentDescription = null,
                            tint = StatusSuccess,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(reason, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Tap Continue and allow each request. Nothing is shared to grant them.",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
        }
    } else {
        LaunchedEffect(Unit) {
            launcher.launch(missing.map { it.first }.toTypedArray())
        }
    }
}
