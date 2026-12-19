package com.cspmonitor.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.cspmonitor.app.R
import com.cspmonitor.app.ui.theme.AppThemePalette
import com.cspmonitor.app.ui.theme.SlateMuted

/**
 * LottieFiles-powered animated states (Loading, Success, Empty)
 */
@Composable
fun LottieStateAnimation(
    rawResId: Int,
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
    iterations: Int = LottieConstants.IterateForever
) {
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(rawResId))
    val progress by animateLottieCompositionAsState(
        composition = composition,
        iterations = iterations
    )
    LottieAnimation(
        composition = composition,
        progress = { progress },
        modifier = modifier.size(size)
    )
}

/**
 * Empty state built around an illustration (bundled WebP banner).
 */
@Composable
fun IllustratedEmptyState(
    imageRes: Int,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(imageRes),
            contentDescription = null,
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp),
            contentScale = ContentScale.Fit
        )
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(3.dp))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SlateMuted, textAlign = TextAlign.Center)
    }
}

@Composable
fun StorysetShieldIllustration(
    palette: AppThemePalette,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(110.dp)) {
        val w = size.width
        val h = size.height
        drawCircle(
            color = palette.surfaceTint,
            radius = w * 0.46f,
            center = Offset(w * 0.5f, h * 0.5f)
        )
        val shield = Path().apply {
            moveTo(w * 0.5f, h * 0.16f)
            lineTo(w * 0.78f, h * 0.28f)
            lineTo(w * 0.78f, h * 0.54f)
            cubicTo(w * 0.78f, h * 0.72f, w * 0.65f, h * 0.82f, w * 0.5f, h * 0.88f)
            cubicTo(w * 0.35f, h * 0.82f, w * 0.22f, h * 0.72f, w * 0.22f, h * 0.54f)
            lineTo(w * 0.22f, h * 0.28f)
            close()
        }
        drawPath(shield, color = palette.primary)
        drawPath(
            shield,
            color = palette.softContainer,
            style = Stroke(width = 4f)
        )
        // Checkmark inside shield
        val check = Path().apply {
            moveTo(w * 0.37f, h * 0.52f)
            lineTo(w * 0.47f, h * 0.62f)
            lineTo(w * 0.65f, h * 0.40f)
        }
        drawPath(check, color = Color.White, style = Stroke(width = 7f, cap = StrokeCap.Round))
    }
}
