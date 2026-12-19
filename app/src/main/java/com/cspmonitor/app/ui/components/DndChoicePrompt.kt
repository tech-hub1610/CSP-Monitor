package com.cspmonitor.app.ui.components

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cspmonitor.app.data.db.AppSettingsEntity
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.AccentAmber
import com.cspmonitor.app.ui.theme.AccentAmberSoft
import com.cspmonitor.app.ui.theme.EmeraldPrimary
import com.cspmonitor.app.ui.theme.SlateMuted

/**
 * Asks how alerts should behave when the phone is on silent or Do Not Disturb.
 * "Always allow" opens the system policy-access screen, which is the only way
 * Android permits an app to bypass DND.
 */
@Composable
fun DndChoicePrompt(
    settings: AppSettingsEntity,
    onChoice: (String) -> Unit
) {
    if (settings.dndBypassChoice != "ASK") return
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
    val context = LocalContext.current
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    if (manager?.isNotificationPolicyAccessGranted == true) return

    Dialog(
        onDismissRequest = { },
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            shadowElevation = 24.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(46.dp)
                            .background(
                                Brush.linearGradient(listOf(AccentAmber, EmeraldPrimary)),
                                RoundedCornerShape(15.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            AppIcons.Notifications,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Alerts in silent mode",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Reminders, downloads and updates",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    "Your phone is on silent or Do Not Disturb. Allow CSP Monitor to play its alert sound for reminders and urgent updates?",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Android requires you to grant Do Not Disturb access once. Choosing Later will ask again next launch.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        onChoice("ALWAYS")
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldPrimary,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Always allow") }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onChoice("ONCE") },
                        modifier = Modifier.weight(1f)
                    ) { Text("Only this time") }
                    OutlinedButton(
                        onClick = { onChoice("NEVER") },
                        modifier = Modifier.weight(1f)
                    ) { Text("Never") }
                }
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = { onChoice("ASK") },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Later", color = SlateMuted, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
