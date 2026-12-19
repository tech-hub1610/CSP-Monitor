package com.cspmonitor.app.welcome

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.SurfaceSubtle
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay

/**
 * Dynamic welcome banner. Keeps the original 140dp card look, but rotates
 * Pixabay photos that match the current time of day, fading between them every
 * 30 minutes while the dashboard is active.
 */
@Composable
fun SmartWelcomeBanner(
    operatorName: String,
    dateText: String,
    showNotifications: Boolean,
    onOpenNotifications: () -> Unit,
    onPickDate: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appContext = LocalContext.current.applicationContext
    val repository = remember(appContext) { WelcomeBannerRepository(appContext) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    var slot by remember { mutableStateOf(WelcomeTimeSlot.now()) }
    var images by remember { mutableStateOf<List<BannerBitmap>>(emptyList()) }
    var imageIndex by remember { mutableIntStateOf(0) }

    // Keep the greeting in sync when the clock moves into another period.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val current = WelcomeTimeSlot.now()
                if (current != slot) slot = current
                delay(TIME_CHECK_INTERVAL_MS)
            }
        }
    }

    // Load cached photos immediately, then refresh only when the cache is stale.
    LaunchedEffect(slot) {
        images = emptyList()
        imageIndex = 0
        val cached = repository.cached(slot)
        if (cached.isNotEmpty()) images = cached

        val refreshed = repository.refreshIfStale(slot, force = cached.isEmpty())
        if (!refreshed.isNullOrEmpty()) {
            val shownId = images.getOrNull(imageIndex)?.id
            images = refreshed
            imageIndex = refreshed.indexOfFirst { it.id != shownId }.takeIf { it >= 0 } ?: 0
        }
    }

    // A new wallpaper is chosen every time the app comes back to the
    // foreground (unlock, minimise, switch apps) rather than on a clock.
    var firstResume by remember { mutableStateOf(true) }
    LaunchedEffect(lifecycle, slot) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!firstResume) {
                if (images.size > 1) imageIndex = (imageIndex + 1) % images.size
                val refreshed = repository.refreshIfStale(slot)
                if (!refreshed.isNullOrEmpty()) {
                    images = refreshed
                    if (imageIndex >= refreshed.size) imageIndex = 0
                }
            }
            firstResume = false
            awaitCancellation()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(140.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(SurfaceSubtle)
    ) {
        Crossfade(
            targetState = images.getOrNull(imageIndex),
            modifier = Modifier.fillMaxSize(),
            animationSpec = tween(durationMillis = 900),
            label = "welcomeBannerImage"
        ) { image ->
            if (image != null) {
                Image(
                    bitmap = image.bitmap.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Image(
                    painter = painterResource(slot.fallbackResId),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.20f),
                            Color.Black.copy(alpha = 0.30f),
                            Color.Black.copy(alpha = 0.62f)
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "CSP Monitor",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.9f),
                    letterSpacing = 0.6.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (showNotifications) {
                        IconButton(
                            onClick = onOpenNotifications,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.18f))
                        ) {
                            Icon(
                                AppIcons.Notifications,
                                contentDescription = "Notifications",
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.18f))
                    ) {
                        Icon(
                            AppIcons.Refresh,
                            contentDescription = "Refresh",
                            tint = Color.White,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
            Column {
                Text(
                    "${slot.greeting}, $operatorName",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.28f))
                        .clickable(onClick = onPickDate)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        AppIcons.Calendar,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.9f),
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        dateText,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.95f)
                    )
                }
            }
        }
    }
}

private const val TIME_CHECK_INTERVAL_MS = 30_000L
