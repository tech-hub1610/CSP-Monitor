package com.cspmonitor.app.ui.components

import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.cspmonitor.app.CspMonitorApp
import com.cspmonitor.app.security.AuthSession
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.SlateMuted
import com.cspmonitor.app.ui.theme.StatusDanger
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

/**
 * Auto-lock gate. The session stays alive but the UI is blocked until the user
 * unlocks with PIN, password or fingerprint, so a supervisor stepping away from
 * the phone does not lose a half-filled audit.
 */
@Composable
fun AppLockOverlay(
    session: AuthSession,
    pinConfigured: Boolean,
    biometricEnabled: Boolean,
    onUnlocked: () -> Unit
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as CspMonitorApp }
    val scope = rememberCoroutineScope()
    val primary = MaterialTheme.colorScheme.primary
    val accent = MaterialTheme.colorScheme.secondary

    var pin by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var usePassword by remember { mutableStateOf(!pinConfigured) }
    var error by remember { mutableStateOf<String?>(null) }
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }

    val scale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.86f,
        animationSpec = tween(520, easing = FastOutSlowInEasing),
        label = "lockScale"
    )
    val alpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(420),
        label = "lockAlpha"
    )
    val transition = rememberInfiniteTransition(label = "lockRing")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2_400, easing = LinearEasing)),
        label = "lockRotation"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(1_100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "lockPulse"
    )

    fun unlock() {
        error = null
        app.authManager.unlock()
        onUnlocked()
    }

    fun tryPin() {
        if (app.pinManager.verifyPin(pin)) {
            unlock()
        } else {
            error = "Incorrect PIN. Try again."
            pin = ""
        }
    }

    fun tryBiometric() {
        val activity = context as? FragmentActivity ?: return
        if (BiometricManager.from(context)
                .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            != BiometricManager.BIOMETRIC_SUCCESS
        ) {
            Toast.makeText(context, "Fingerprint is not available on this device", Toast.LENGTH_SHORT).show()
            return
        }
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(context),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    unlock()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    error = errString.toString()
                }
            }
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock CSP Monitor")
                .setSubtitle("Confirm it's you to resume your work")
                .setNegativeButtonText("Use PIN")
                .build()
        )
    }

    LaunchedEffect(Unit) {
        if (biometricEnabled && !pinConfigured) {
            delay(450)
            tryBiometric()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF062E23), Color(0xFF0A3B2C), Color(0xFF07130F))
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 6.dp.toPx()
                    val inset = stroke / 2f
                    val diameter = size.minDimension
                    val ring = Size(diameter - stroke, diameter - stroke)
                    val topLeft = Offset(inset, inset)
                    drawCircle(color = Color.White.copy(alpha = 0.07f), radius = (diameter / 2f) * pulse)
                    drawArc(
                        color = Color.White.copy(alpha = 0.12f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = ring,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                    drawArc(
                        brush = Brush.sweepGradient(listOf(Color.Transparent, accent, primary)),
                        startAngle = rotation,
                        sweepAngle = 250f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = ring,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                }
                Box(
                    Modifier
                        .size(82.dp)
                        .graphicsLayer { scaleX = pulse; scaleY = pulse }
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(AppIcons.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                "Welcome back, ${session.displayName}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Text(
                "Your session was locked after inactivity.",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFA7C4B9),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!usePassword) {
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) pin = it },
                            label = { Text("PIN") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.NumberPassword,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { tryPin() }),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { tryPin() },
                            enabled = pin.length >= 4,
                            colors = ButtonDefaults.buttonColors(containerColor = primary, contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Unlock") }
                    } else {
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it; error = null },
                            label = { Text("Login password") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (password.isNotBlank()) {
                                        scope.launch {
                                            val ok = runCatching {
                                                app.authManager.login(session.username, password)
                                            }.getOrElse { false }
                                            if (ok) unlock() else error = "Incorrect password."
                                        }
                                    }
                                }
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = {
                                if (password.isNotBlank()) {
                                    scope.launch {
                                        val ok = runCatching {
                                            app.authManager.login(session.username, password)
                                        }.getOrElse { false }
                                        if (ok) unlock() else error = "Incorrect password."
                                    }
                                }
                            },
                            enabled = password.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = primary, contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Unlock with password") }
                    }
                    error?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = StatusDanger, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (pinConfigured) {
                            TextButton(onClick = { usePassword = !usePassword; error = null }) {
                                Text(if (usePassword) "Use PIN" else "Use password")
                            }
                        }
                        if (biometricEnabled) {
                            OutlinedButton(onClick = { tryBiometric() }) {
                                Icon(AppIcons.Fingerprint, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("Fingerprint")
                            }
                        }
                    }
                }
            }
        }
    }
}
