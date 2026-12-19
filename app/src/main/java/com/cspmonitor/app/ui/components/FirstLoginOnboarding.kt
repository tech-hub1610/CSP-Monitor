package com.cspmonitor.app.ui.components

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cspmonitor.app.security.AuthRole
import com.cspmonitor.app.security.AuthSession
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.screens.AuditColorDialog
import com.cspmonitor.app.ui.theme.AccentBlue
import com.cspmonitor.app.ui.theme.AccentBlueSoft
import com.cspmonitor.app.ui.theme.AccentViolet
import com.cspmonitor.app.ui.theme.AccentVioletSoft
import com.cspmonitor.app.ui.theme.SlateMuted
import com.cspmonitor.app.ui.theme.StatusDanger

private const val PREFS = "first_login_onboarding"
private const val KEY_PREFIX = "done_"

/**
 * Two short first-login steps: an administrator records the BC name once for their
 * admin account, and the user verifies their fingerprint to enable fingerprint &
 * auto-lock protection.
 */
@Composable
fun FirstLoginOnboarding(
    session: AuthSession,
    currentBcName: String,
    biometricEnabled: Boolean,
    remoteBootstrapDone: Boolean = true,
    onSaveBcName: (String) -> Unit,
    onEnableBiometric: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    val key = KEY_PREFIX + session.userId
    var stage by remember(session.userId) {
        mutableStateOf(if (prefs.getBoolean(key, false)) Stage.DONE else Stage.BC_OR_BIOMETRIC)
    }
    var bcDraft by remember(currentBcName) { mutableStateOf(currentBcName) }
    var biometricError by remember { mutableStateOf<String?>(null) }
    var resumeTick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val needsBc = session.role == AuthRole.ADMIN && currentBcName.isBlank()
    val biometricStatus = remember(resumeTick) {
        BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
    }
    val biometricsEnrolled = biometricStatus == BiometricManager.BIOMETRIC_SUCCESS
    val biometricsSupported = biometricsEnrolled ||
        biometricStatus == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED

    fun finish() {
        prefs.edit().putBoolean(key, true).apply()
        stage = Stage.DONE
    }

    fun advanceFromBc() {
        if (biometricEnabled || !biometricsSupported) {
            finish()
        } else {
            biometricError = null
            stage = Stage.BIOMETRIC
        }
    }

    fun verifyAndEnableBiometric() {
        val activity = context as? FragmentActivity
        if (activity == null) {
            biometricError = "Unable to open fingerprint prompt right now."
            return
        }
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(context),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    biometricError = null
                    onEnableBiometric()
                    Toast.makeText(context, "Fingerprint & auto-lock enabled", Toast.LENGTH_SHORT).show()
                    finish()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    biometricError = errString.toString()
                }

                override fun onAuthenticationFailed() {
                    biometricError = "Fingerprint not recognized. Try again."
                }
            }
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Verify fingerprint")
                .setSubtitle("Confirm your fingerprint to enable fingerprint & auto-lock")
                .setNegativeButtonText("Cancel")
                .build()
        )
    }

    LaunchedEffect(session.userId, currentBcName, biometricEnabled, biometricsSupported, remoteBootstrapDone) {
        if (stage == Stage.BC_OR_BIOMETRIC && (currentBcName.isNotBlank() || (remoteBootstrapDone && !needsBc))) {
            if (biometricEnabled || !biometricsSupported) finish() else stage = Stage.BIOMETRIC
        }
    }

    if (stage == Stage.DONE) return
    if (stage == Stage.BC_OR_BIOMETRIC && !remoteBootstrapDone && currentBcName.isBlank()) return

    if (stage == Stage.BC_OR_BIOMETRIC) {
        AuditColorDialog(
            title = "Set your BC name",
            accent = AccentViolet,
            soft = AccentVioletSoft,
            icon = AppIcons.Building,
            onDismissRequest = { advanceFromBc() },
            confirmLabel = "Save BC name",
            confirmEnabled = bcDraft.isNotBlank(),
            confirmColor = AccentViolet,
            onConfirm = {
                onSaveBcName(bcDraft.trim())
                advanceFromBc()
            },
            dismissLabel = "Later",
            onDismiss = { advanceFromBc() }
        ) {
            Text(
                "Every CSP you manage is grouped under one BC. The name is shown across profiles, audits and reports and can only be saved once for your admin account.",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = bcDraft,
                onValueChange = { bcDraft = it },
                label = { Text("BC name") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }
    } else {
        AuditColorDialog(
            title = if (biometricsEnrolled) "Verify & enable fingerprint" else "Set up fingerprint",
            accent = AccentBlue,
            soft = AccentBlueSoft,
            icon = AppIcons.Fingerprint,
            onDismissRequest = { finish() },
            confirmLabel = if (biometricsEnrolled) "Verify fingerprint" else "Enroll in settings",
            confirmColor = AccentBlue,
            onConfirm = {
                if (biometricsEnrolled) {
                    verifyAndEnableBiometric()
                } else {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_BIOMETRIC_ENROLL))
                    }
                }
            },
            dismissLabel = "Not now",
            onDismiss = { finish() }
        ) {
            Text(
                if (biometricsEnrolled) {
                    "Verify your fingerprint to activate fingerprint unlock and auto-lock protection."
                } else {
                    "No fingerprint is enrolled on this device yet. Enroll one in Android Settings, then verify it here to enable fingerprint & auto-lock."
                },
                style = MaterialTheme.typography.bodySmall
            )
            if (biometricError != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    biometricError!!,
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusDanger
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "You can manage fingerprint & auto-lock later from Settings.",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = SlateMuted,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

private enum class Stage { BC_OR_BIOMETRIC, BIOMETRIC, DONE }
