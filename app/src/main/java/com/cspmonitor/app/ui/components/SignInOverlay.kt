package com.cspmonitor.app.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.SlateMuted
import com.cspmonitor.app.ui.theme.StatusSuccess
import kotlinx.coroutines.delay

/**
 * Counterpart to [SignOutOverlay]. It gives sign-in the same visible feedback:
 * a spinning emerald ring, staged copy and, once credentials are accepted, a
 * settled check mark before the shell takes over.
 */
@Composable
fun SignInOverlay(
    userName: String = "",
    succeeded: Boolean = false
) {
    val primary = MaterialTheme.colorScheme.primary
    val accent = MaterialTheme.colorScheme.secondary
    val surface = MaterialTheme.colorScheme.surface

    val stages = remember {
        listOf(
            "Verifying your credentials…",
            "Unlocking your workspace…",
            "Loading your CSPs and reports…"
        )
    }
    var stage by remember { mutableStateOf(0) }

    LaunchedEffect(succeeded) {
        if (succeeded) {
            stage = stages.lastIndex
            return@LaunchedEffect
        }
        while (stage < stages.lastIndex) {
            delay(560L)
            stage += 1
        }
    }

    val transition = rememberInfiniteTransition(label = "sign-in")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1_350, easing = LinearEasing)
        ),
        label = "signInRotation"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(820, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "signInPulse"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(primary.copy(alpha = 0.24f), Color(0xF20A0F19)),
                    radius = 980f
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .padding(horizontal = 8.dp),
            shape = RoundedCornerShape(28.dp),
            color = surface,
            shadowElevation = 30.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 26.dp, vertical = 30.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier.size(132.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 6.dp.toPx()
                        val inset = stroke / 2f
                        val diameter = size.minDimension
                        val ringSize = Size(diameter - stroke, diameter - stroke)
                        val topLeft = Offset(inset, inset)
                        drawCircle(
                            color = primary.copy(alpha = 0.08f),
                            radius = (diameter / 2f) * pulse
                        )
                        drawArc(
                            color = primary.copy(alpha = 0.12f),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = ringSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                        if (!succeeded) {
                            drawArc(
                                brush = Brush.sweepGradient(
                                    listOf(Color.Transparent, accent, primary)
                                ),
                                startAngle = rotation,
                                sweepAngle = 260f,
                                useCenter = false,
                                topLeft = topLeft,
                                size = ringSize,
                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                            )
                        } else {
                            drawArc(
                                brush = Brush.sweepGradient(
                                    listOf(StatusSuccess, primary, StatusSuccess)
                                ),
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = topLeft,
                                size = ringSize,
                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .graphicsLayer {
                                scaleX = pulse
                                scaleY = pulse
                            }
                            .clip(CircleShape)
                            .background(
                                if (succeeded) StatusSuccess.copy(alpha = 0.14f)
                                else primary.copy(alpha = 0.10f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (succeeded) AppIcons.CheckCircle else AppIcons.Fingerprint,
                            contentDescription = null,
                            tint = if (succeeded) StatusSuccess else primary,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))
                Text(
                    if (succeeded) "Welcome back" else "Signing you in",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Crossfade(
                    targetState = if (succeeded) -1 else stage,
                    animationSpec = tween(260),
                    label = "sign-in-stage"
                ) { current ->
                    Text(
                        when {
                            current < 0 && userName.isNotBlank() -> "Ready, $userName"
                            current < 0 -> "Your workspace is ready"
                            else -> stages[current]
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(Modifier.height(20.dp))
                if (!succeeded) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .width(164.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = accent,
                        trackColor = primary.copy(alpha = 0.12f)
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    "Permissions, theme and offline data are restored automatically.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
