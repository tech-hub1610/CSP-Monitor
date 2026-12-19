package com.cspmonitor.app.ui.screens

import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.cspmonitor.app.BuildConfig
import com.cspmonitor.app.CspMonitorApp
import com.cspmonitor.app.R
import com.cspmonitor.app.data.repository.ReportCalculator
import com.cspmonitor.app.security.AuthManager
import com.cspmonitor.app.security.AuthRole
import com.cspmonitor.app.security.DefaultCredential
import com.cspmonitor.app.security.ServiceKey
import com.cspmonitor.app.ui.components.BankingCard
import com.cspmonitor.app.ui.components.CspSwitch
import com.cspmonitor.app.ui.components.PageHeader
import com.cspmonitor.app.ui.components.SectionLabel
import com.cspmonitor.app.ui.components.formatDisplayDate
import com.cspmonitor.app.ui.components.rememberServiceAccess
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.theme.*
import com.cspmonitor.app.ui.viewmodel.CspMonitorViewModel
import com.cspmonitor.app.utils.rememberOnlineState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun SplashScreen(
    viewModel: CspMonitorViewModel,
    onNavigateNext: (destination: String) -> Unit
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as CspMonitorApp }
    val session by app.authManager.session.collectAsState()
    val settings by viewModel.appSettings.collectAsState()
    val palette = remember(settings.themePalette) { AppThemePalette.fromId(settings.themePalette) }

    val hour = remember { LocalTime.now().hour }
    val greeting = when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..20 -> "Good evening"
        else -> "Good night"
    }
    val operatorName = settings.operatorDisplayName.ifBlank { "Supervisor" }
    val today = remember { ReportCalculator.todayIso() }
    val dateLine = remember(today) { formatDisplayDate(today, "EEEE, dd MMM") }

    LaunchedEffect(Unit) {
        viewModel.repository.ensureSeeded()
        delay(1150)
        val destination = if (session == null) "login" else "dashboard"
        onNavigateNext(destination)
    }

    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val entrance by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "splashEntrance"
    )

    val pulseTransition = rememberInfiniteTransition(label = "splashPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.42f,
        animationSpec = infiniteRepeatable(tween(1900, easing = LinearEasing), RepeatMode.Restart),
        label = "pulseScale"
    )
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.30f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1900, easing = LinearEasing), RepeatMode.Restart),
        label = "pulseAlpha"
    )

    val stages = remember { listOf("Restoring workspace", "Loading CSP network", "Syncing today's reports", "Ready") }
    var stageIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(300)
            stageIndex = (stageIndex + 1).coerceAtMost(stages.lastIndex)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Image(
            painter = painterResource(splashImageForHour(hour)),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
            alpha = 0.55f
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.42f),
                        0.30f to MaterialTheme.colorScheme.background.copy(alpha = 0.58f),
                        0.62f to MaterialTheme.colorScheme.background.copy(alpha = 0.96f),
                        0.82f to MaterialTheme.colorScheme.background,
                        1f to MaterialTheme.colorScheme.background
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Surface(
                    shape = RoundedCornerShape(40.dp),
                    color = Color.Black.copy(alpha = 0.28f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            AppIcons.Sparkles,
                            contentDescription = null,
                            tint = Color(0xFFF5C451),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            "$greeting, $operatorName",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    dateLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.82f)
                )
            }

            Spacer(Modifier.weight(1f))

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(118.dp)
                            .graphicsLayer {
                                scaleX = pulseScale
                                scaleY = pulseScale
                                alpha = pulseAlpha
                            }
                            .background(palette.accent, RoundedCornerShape(34.dp))
                    )
                    Image(
                        painter = painterResource(R.drawable.logo_mark),
                        contentDescription = null,
                        modifier = Modifier
                            .size(96.dp)
                            .graphicsLayer {
                                scaleX = entrance
                                scaleY = entrance
                                alpha = entrance
                            }
                    )
                }

                Spacer(Modifier.height(22.dp))
                Text(
                    "CSP Monitor",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Daily monitoring & performance",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted,
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(26.dp))
                Text(
                    stages[stageIndex],
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.primary
                )
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .width(152.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = palette.accent,
                    trackColor = palette.softContainer
                )
            }

            Spacer(Modifier.weight(1f))

            Text(
                "${palette.label} · v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
        }
    }
}

private fun splashImageForHour(hour: Int): Int = when (hour) {
    in 5..11 -> R.drawable.welcome_morning
    in 12..16 -> R.drawable.welcome_afternoon
    else -> R.drawable.welcome_evening
}

@Composable
fun LoginScreen(
    viewModel: CspMonitorViewModel,
    onLoggedIn: () -> Unit
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as CspMonitorApp }
    val settings by viewModel.appSettings.collectAsState()
    val palette = remember(settings.themePalette) { AppThemePalette.fromId(settings.themePalette) }
    val isOnline by rememberOnlineState()
    var defaultCredentials by remember { mutableStateOf(emptyList<DefaultCredential>()) }

    LaunchedEffect(Unit) {
        defaultCredentials = withContext(Dispatchers.Default) {
            app.authManager.activeDefaultCredentials()
        }
    }

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var signingIn by remember { mutableStateOf(false) }
    var signInSucceeded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val passwordFocusRequester = remember { FocusRequester() }
    val cardShakeOffset = remember { Animatable(0f) }

    LaunchedEffect(errorMsg) {
        if (errorMsg != null) {
            listOf(-18f, 16f, -12f, 10f, -6f, 0f).forEach { target ->
                cardShakeOffset.animateTo(target, tween(48))
            }
        }
    }

    fun submit() {
        if (signingIn) return
        if (username.isBlank() || password.isEmpty()) {
            errorMsg = "Enter your username and password."
            return
        }
        signingIn = true
        errorMsg = null
        scope.launch {
            val ok = runCatching { app.authManager.login(username.trim(), password) }
                .getOrElse { false }
            if (ok) {
                signInSucceeded = true
                kotlinx.coroutines.delay(950L)
                signingIn = false
                errorMsg = null
                onLoggedIn()
            } else {
                signingIn = false
                signInSucceeded = false
                errorMsg = "Invalid username or password."
            }
        }
    }

    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val heroScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.78f,
        animationSpec = tween(750, easing = FastOutSlowInEasing),
        label = "loginHeroScale"
    )
    val heroAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(650),
        label = "loginHeroAlpha"
    )
    val cardSlide by animateFloatAsState(
        targetValue = if (entered) 0f else 64f,
        animationSpec = tween(700, delayMillis = 120, easing = FastOutSlowInEasing),
        label = "loginCardSlide"
    )

    val ambient = rememberInfiniteTransition(label = "loginAmbient")
    val orbitAngle by ambient.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(11_000, easing = LinearEasing), RepeatMode.Restart),
        label = "orbitAngle"
    )
    val wavePhase by ambient.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(7_000, easing = LinearEasing), RepeatMode.Restart),
        label = "wavePhase"
    )
    val pulseScale by ambient.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.28f,
        animationSpec = infiniteRepeatable(tween(2_400, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "pulseScale"
    )
    val pulseAlpha by ambient.animateFloat(
        initialValue = 0.36f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(2_400, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "pulseAlpha"
    )
    val badgeBreath by ambient.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "badgeBreath"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to EmeraldDeep,
                    0.34f to palette.primary,
                    0.68f to palette.softContainer,
                    1f to MaterialTheme.colorScheme.background
                )
            )
    ) {
        val canvasBg = MaterialTheme.colorScheme.background
        // Live animated vector waves, floating ambient orbs, and fintech dot grid.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            val orb1X = w * 0.18f + cos(wavePhase.toDouble()).toFloat() * w * 0.08f
            val orb1Y = h * 0.14f + sin(wavePhase.toDouble()).toFloat() * h * 0.03f
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(orb1X, orb1Y),
                    radius = w * 0.48f
                ),
                radius = w * 0.48f,
                center = Offset(orb1X, orb1Y)
            )

            val orb2X = w * 0.86f - sin(wavePhase.toDouble()).toFloat() * w * 0.07f
            val orb2Y = h * 0.28f + cos(wavePhase.toDouble()).toFloat() * h * 0.04f
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(AccentCyan.copy(alpha = 0.25f), Color.Transparent),
                    center = Offset(orb2X, orb2Y),
                    radius = w * 0.42f
                ),
                radius = w * 0.42f,
                center = Offset(orb2X, orb2Y)
            )

            val step = 36.dp.toPx()
            var yPos = step
            while (yPos < h * 0.45f) {
                var xPos = step * 0.5f
                while (xPos < w) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.06f),
                        radius = 1.6.dp.toPx(),
                        center = Offset(xPos, yPos)
                    )
                    xPos += step
                }
                yPos += step
            }

            val ribbonPath = Path().apply {
                val baseY = h * 0.37f
                moveTo(0f, baseY)
                var x = 0f
                while (x <= w) {
                    val y = baseY + sin((x / w) * 2.4 * PI + wavePhase).toFloat() * 18.dp.toPx()
                    lineTo(x, y)
                    x += 24f
                }
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(
                path = ribbonPath,
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.16f),
                        canvasBg.copy(alpha = 0.94f)
                    ),
                    startY = h * 0.34f,
                    endY = h * 0.58f
                )
            )

            val strokePath = Path().apply {
                val baseY = h * 0.37f
                moveTo(0f, baseY)
                var x = 0f
                while (x <= w) {
                    val y = baseY + sin((x / w) * 2.4 * PI + wavePhase).toFloat() * 18.dp.toPx()
                    lineTo(x, y)
                    x += 20f
                }
            }
            drawPath(
                path = strokePath,
                color = Color.White.copy(alpha = 0.34f),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(10.dp))

            Surface(
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.24f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                modifier = Modifier.graphicsLayer { alpha = heroAlpha }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                (if (isOnline) Color(0xFF4ADE80) else AccentAmber).copy(alpha = badgeBreath)
                            )
                    )
                    Text(
                        if (isOnline) "LIVE CLOUD SYNC · ENCRYPTED" else "OFFLINE WORKSPACE READY",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(128.dp)
                    .graphicsLayer {
                        scaleX = heroScale
                        scaleY = heroScale
                        alpha = heroAlpha
                    }
            ) {
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .graphicsLayer {
                            scaleX = pulseScale
                            scaleY = pulseScale
                            alpha = pulseAlpha
                        }
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.32f))
                )
                Canvas(
                    modifier = Modifier
                        .size(116.dp)
                        .graphicsLayer { rotationZ = orbitAngle }
                ) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            listOf(
                                Color.White.copy(alpha = 0.95f),
                                AccentCyan.copy(alpha = 0.85f),
                                Color.Transparent,
                                Color.White.copy(alpha = 0.3f)
                            )
                        ),
                        startAngle = 0f,
                        sweepAngle = 290f,
                        useCenter = false,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = Color.White,
                    shadowElevation = 12.dp,
                    border = BorderStroke(2.dp, Color.White.copy(alpha = 0.7f)),
                    modifier = Modifier.size(86.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Image(
                            painter = painterResource(R.drawable.logo_mark),
                            contentDescription = "CSP Monitor",
                            modifier = Modifier.size(58.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "CSP Monitor",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.graphicsLayer { alpha = heroAlpha }
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Banking Kiosk Operations, Audits & Live Monitoring",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.88f),
                textAlign = TextAlign.Center,
                modifier = Modifier.graphicsLayer { alpha = heroAlpha }
            )

            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = heroAlpha },
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                listOf("Hourly Tracking", "GPWS Audits", "Auto Sync").forEach { tag ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.White.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
                    ) {
                        Text(
                            tag,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(22.dp))

            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 10.dp,
                shadowElevation = 14.dp,
                border = BorderStroke(
                    1.dp,
                    if (errorMsg != null) StatusDanger.copy(alpha = 0.6f) else palette.borderTint
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = heroAlpha
                        translationY = cardSlide
                        translationX = cardShakeOffset.value
                    }
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "Welcome back",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Sign in with your assigned credentials",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.softContainer,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    AppIcons.ShieldCheck,
                                    contentDescription = null,
                                    tint = palette.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    OutlinedTextField(
                        value = username,
                        onValueChange = {
                            username = it
                            errorMsg = null
                        },
                        label = { Text("Username") },
                        leadingIcon = {
                            Icon(AppIcons.User, contentDescription = null, tint = palette.primary, modifier = Modifier.size(18.dp))
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Next
                        ),
                        keyboardActions = KeyboardActions(onNext = { passwordFocusRequester.requestFocus() }),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            errorMsg = null
                        },
                        label = { Text("Password") },
                        leadingIcon = {
                            Icon(AppIcons.Lock, contentDescription = null, tint = palette.primary, modifier = Modifier.size(18.dp))
                        },
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    if (passwordVisible) AppIcons.EyeOff else AppIcons.Eye,
                                    contentDescription = if (passwordVisible) "Hide password" else "Show password",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        },
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(passwordFocusRequester)
                    )

                    if (errorMsg != null) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = StatusDangerBg,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    AppIcons.AlertCircle,
                                    contentDescription = null,
                                    tint = StatusDanger,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    errorMsg!!,
                                    color = StatusDanger,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(18.dp))

                    val buttonEnabled = username.isNotBlank() && password.isNotEmpty() && !signingIn
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                brush = Brush.horizontalGradient(
                                    when {
                                        signInSucceeded -> listOf(StatusSuccess, AccentTeal)
                                        buttonEnabled -> listOf(EmeraldPrimary, AccentTeal)
                                        else -> listOf(SlateLight.copy(alpha = 0.55f), SlateLight.copy(alpha = 0.45f))
                                    }
                                )
                            )
                            .clickable(enabled = buttonEnabled) { submit() },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            when {
                                signInSucceeded -> {
                                    Icon(
                                        AppIcons.CheckCircle,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "Verified · Opening Workspace",
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                signingIn -> {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        "Signing in…",
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                else -> {
                                    Text(
                                        "Sign in to Workspace",
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Icon(
                                        AppIcons.ArrowRight,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (defaultCredentials.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                BankingCard(
                    containerColor = palette.surfaceTint,
                    borderColor = palette.borderTint
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            AppIcons.ShieldCheck,
                            contentDescription = null,
                            tint = palette.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            "First-time access",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.primary
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Your workspace account is created by the administrator.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted
                    )
                    Spacer(Modifier.height(8.dp))
                    defaultCredentials.forEach { credential ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                credential.role.label,
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateBody
                            )
                            Text(
                                "${credential.username} / ${credential.password}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    AppIcons.Clock,
                    contentDescription = null,
                    tint = SlateMuted,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    "Stay signed in when the app is closed. Sessions lock after ${AuthManager.SESSION_TIMEOUT_MINUTES} minutes of inactivity.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "CSP Monitor v${BuildConfig.VERSION_NAME} · Secured Workspace",
                style = MaterialTheme.typography.labelSmall,
                color = SlateLight
            )
            Spacer(Modifier.height(12.dp))
        }
    }

    if (signingIn) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = {},
            properties = androidx.compose.ui.window.DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false
            )
        ) {
            com.cspmonitor.app.ui.components.SignInOverlay(
                userName = username.trim(),
                succeeded = signInSucceeded
            )
        }
    }
}

@Composable
fun AuthScreen(
    viewModel: CspMonitorViewModel,
    onAuthenticated: () -> Unit
) {
    val context = LocalContext.current
    val settings by viewModel.appSettings.collectAsState()
    val hasPin = remember(settings) { viewModel.pinManager.hasPinConfigured() && settings.pinEnabled }

    var pinInput by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var enableBiometric by remember { mutableStateOf(settings.biometricEnabled) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun triggerBiometric() {
        val activity = context as? FragmentActivity ?: return
        val bm = BiometricManager.from(context)
        val canAuth = bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            Toast.makeText(context, "Biometrics unavailable on this device", Toast.LENGTH_SHORT).show()
            return
        }
        val executor = ContextCompat.getMainExecutor(context)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    viewModel.markUnlocked()
                    onAuthenticated()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    errorMsg = errString.toString()
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock CSP Monitor")
            .setSubtitle("Verify identity to access CSP network data")
            .setNegativeButtonText("Use PIN")
            .build()
        prompt.authenticate(info)
    }

    LaunchedEffect(hasPin, settings.biometricEnabled) {
        if (hasPin && settings.biometricEnabled) {
            triggerBiometric()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(AccentBlueSoft),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                AppIcons.Lock,
                contentDescription = null,
                tint = AccentBlue,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            if (hasPin) "Welcome back" else "Protect your data",
            style = MaterialTheme.typography.headlineMedium
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (hasPin) "Enter your PIN to unlock" else "Set an optional PIN, or continue offline",
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))

        if (hasPin) {
            OutlinedTextField(
                value = pinInput,
                onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) pinInput = it },
                label = { Text("PIN") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            if (errorMsg != null) {
                Spacer(Modifier.height(6.dp))
                Text(errorMsg!!, color = StatusDanger, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    if (viewModel.pinManager.verifyPin(pinInput)) {
                        viewModel.markUnlocked()
                        onAuthenticated()
                    } else {
                        errorMsg = "Incorrect PIN. Please try again."
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentEmerald,
                    contentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth().height(48.dp),
                enabled = pinInput.length >= 4
            ) {
                Text("Unlock")
            }
            if (settings.biometricEnabled) {
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = { triggerBiometric() },
                    colors = ButtonDefaults.textButtonColors(contentColor = AccentBlue),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(AppIcons.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Use biometrics")
                }
            }
        } else {
            OutlinedTextField(
                value = pinInput,
                onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) pinInput = it },
                label = { Text("Create 4–8 digit PIN") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = confirmPin,
                onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) confirmPin = it },
                label = { Text("Confirm PIN") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Biometric unlock", style = MaterialTheme.typography.bodyMedium)
                CspSwitch(
                    checked = enableBiometric,
                    onCheckedChange = { checked ->
                        if (!checked) {
                            enableBiometric = false
                        } else {
                            val activity = context as? FragmentActivity
                            val bm = BiometricManager.from(context)
                            if (activity == null ||
                                bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) != BiometricManager.BIOMETRIC_SUCCESS
                            ) {
                                Toast.makeText(context, "Enroll a fingerprint on this device first", Toast.LENGTH_SHORT).show()
                            } else {
                                val prompt = BiometricPrompt(
                                    activity,
                                    ContextCompat.getMainExecutor(context),
                                    object : BiometricPrompt.AuthenticationCallback() {
                                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                            enableBiometric = true
                                        }

                                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                            Toast.makeText(context, errString, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                                prompt.authenticate(
                                    BiometricPrompt.PromptInfo.Builder()
                                        .setTitle("Verify fingerprint")
                                        .setSubtitle("Confirm your fingerprint to enable biometric unlock")
                                        .setNegativeButtonText("Cancel")
                                        .build()
                                )
                            }
                        }
                    }
                )
            }
            if (errorMsg != null) {
                Text(errorMsg!!, color = StatusDanger, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    when {
                        pinInput.length !in 4..8 -> errorMsg = "PIN must be 4 to 8 digits."
                        pinInput != confirmPin -> errorMsg = "PINs do not match."
                        else -> {
                            viewModel.setupPin(pinInput, enableBiometric)
                            onAuthenticated()
                        }
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentEmerald,
                    contentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Save PIN & continue")
            }
            Spacer(Modifier.height(6.dp))
            TextButton(
                onClick = {
                    viewModel.markUnlocked()
                    onAuthenticated()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Skip for now")
            }
        }
    }
}

data class MoreMenuItem(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val route: String,
    val badge: String? = null
)

@Composable
fun MoreMenuScreen(
    viewModel: CspMonitorViewModel,
    onNavigate: (String) -> Unit,
    onSignOut: () -> Unit,
    updatesAvailable: Boolean = false
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as CspMonitorApp }
    val session by app.authManager.session.collectAsState()
    val snapshot by viewModel.dashboardSnapshot.collectAsState()
    val settings by viewModel.appSettings.collectAsState()
    val palette = remember(settings.themePalette) { AppThemePalette.fromId(settings.themePalette) }
    val isAdmin = session?.role == AuthRole.ADMIN
    val access = rememberServiceAccess(app)
    var showAboutDialog by remember { mutableStateOf(false) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    val online by rememberOnlineState()

    val operations = remember(access, snapshot.reportsPending, snapshot.targetAchievers) {
        buildList {
            if (access.can(ServiceKey.REPORTS)) {
                add(MoreMenuItem("Quick entry queue", "File reports for pending CSPs", AppIcons.QuickQueue, "quick_queue", "${snapshot.reportsPending} pending"))
            }
            if (access.can(ServiceKey.CSP_AUDIT)) {
                add(MoreMenuItem("CSP audits", "CSP visit audits, drafts and history", AppIcons.ShieldCheck, "audit_workspace"))
            }
            if (access.can(ServiceKey.CSP_AUDIT)) {
                add(MoreMenuItem("Audit findings", "Corrective actions across CSP audits", AppIcons.AlertTriangle, "audit_findings"))
            }
            if (access.can(ServiceKey.CSP_AUDIT_REPORTS)) {
                add(MoreMenuItem("CSP audit reports", "Audit PDFs and document expiry", AppIcons.BarChart, "audit_reports"))
            }
            if (access.can(ServiceKey.HOURLY_MONITORING)) {
                add(MoreMenuItem("Hourly monitoring", "Cycles, slots and deadlines", AppIcons.HourlyMonitor, "hourly_monitoring"))
            }
            if (access.can(ServiceKey.TARGETS)) {
                add(MoreMenuItem("Targets", "Assign and track targets", AppIcons.Target, "targets", "${snapshot.targetAchievers} hit"))
            }
            if (access.can(ServiceKey.ANALYTICS)) {
                add(MoreMenuItem("Analytics", "Trends, compliance and rankings", AppIcons.Analytics, "analytics"))
            }
        }
    }
    val dataItems = remember(access) {
        buildList {
            if (access.can(ServiceKey.EXPORT)) {
                add(MoreMenuItem("Reports & export", "PDF, CSV and Excel exports", AppIcons.Export, "export"))
            }
            if (access.can(ServiceKey.REPORT_HISTORY)) {
                add(MoreMenuItem("Report history", "Audit trail and corrections", AppIcons.History, "report_history"))
            }
            if (access.can(ServiceKey.SHARE_DAILY)) {
                add(MoreMenuItem("CSP & parameter report", "Text, image, PDF and Excel breakdown", AppIcons.Share, "share_daily"))
            }
            if (access.can(ServiceKey.CSP_IMPORT)) {
                add(MoreMenuItem("Import CSPs", "Bulk import from CSV", AppIcons.Upload, "csp_import"))
            }
            if (access.can(ServiceKey.BACKUP)) {
                add(MoreMenuItem("Backup", "Create and share a backup", AppIcons.Backup, "backup"))
            }
            if (access.can(ServiceKey.RESTORE)) {
                add(MoreMenuItem("Restore", "Validate and restore a backup", AppIcons.Restore, "restore"))
            }
        }
    }
    val preferences = remember(access) {
        buildList {
            if (access.can(ServiceKey.NOTIFICATIONS)) {
                add(MoreMenuItem("Notifications", "Reminders and alerts", AppIcons.Notifications, "notifications"))
            }
            if (access.can(ServiceKey.WHATSAPP_TEMPLATES)) {
                add(MoreMenuItem("WhatsApp templates", "Message templates and variables", AppIcons.WhatsApp, "whatsapp_templates"))
            }
            if (access.can(ServiceKey.SETTINGS)) {
                add(MoreMenuItem("Settings", "Parameters, cycles and account", AppIcons.Settings, "settings"))
            }
        }
    }
    val administration = remember(isAdmin) {
        if (isAdmin) {
            listOf(
                MoreMenuItem("Admin console", "Users, roles and CSP assignments", AppIcons.UserCheck, "admin_management")
            )
        } else {
            emptyList()
        }
    }
    val appItems = remember(updatesAvailable) {
        listOf(
            MoreMenuItem(
                "App updates",
                "Check for and install the latest release",
                AppIcons.Refresh,
                "app_updates",
                if (updatesAvailable) "New" else "v${BuildConfig.VERSION_NAME}"
            )
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PageHeader(
            title = "More",
            subtitle = "${settings.reportingMode} mode · ${session?.role?.label ?: "Signed out"}"
        ) {
            IconButton(
                onClick = { showAboutDialog = true },
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = AccentIndigoSoft,
                    contentColor = AccentIndigo
                )
            ) {
                Icon(AppIcons.About, contentDescription = "About", modifier = Modifier.size(20.dp))
            }
        }

        LazyColumnShell {
            item {
                BankingCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.softContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                AppIcons.UserCheck,
                                contentDescription = null,
                                tint = palette.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                session?.displayName ?: "Signed out",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                if (session != null) "Signed in as ${session?.username}" else "Open login to continue",
                                style = MaterialTheme.typography.bodySmall,
                                color = SlateMuted
                            )
                        }
                        if (session != null) {
                            Text(
                                session?.role?.label.orEmpty(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(palette.softContainer)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
            item { SectionLabel("Operations") }
            item { MenuGroup(operations, onNavigate) }
            item { SectionLabel("Data") }
            item { MenuGroup(dataItems, onNavigate) }
            if (administration.isNotEmpty()) {
                item { SectionLabel("Administration") }
                item { MenuGroup(administration, onNavigate) }
            }
            if (preferences.isNotEmpty()) {
                item { SectionLabel("Preferences") }
                item { MenuGroup(preferences, onNavigate) }
            }
            item { SectionLabel("App") }
            item { MenuGroup(appItems, onNavigate) }
            item { SectionLabel("Session") }
            item {
                BankingCard(contentPadding = PaddingValues(0.dp)) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showPasswordDialog = true }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(AccentBlueSoft),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    AppIcons.Lock,
                                    contentDescription = null,
                                    tint = AccentBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Change password",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    "Update the password for this account",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateMuted
                                )
                            }
                            Icon(
                                AppIcons.ChevronRight,
                                contentDescription = null,
                                tint = SlateLight,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(start = 62.dp)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSignOut() }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(StatusDangerBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    AppIcons.LogOut,
                                    contentDescription = null,
                                    tint = StatusDanger,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Sign out",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = StatusDanger
                                )
                                Text(
                                    "End this local session",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateMuted
                                )
                            }
                            Icon(
                                AppIcons.ChevronRight,
                                contentDescription = null,
                                tint = SlateLight,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
            item {
                Text(
                    text = "CSP Monitor ${BuildConfig.VERSION_NAME} · ${if (online) "Online" else "Offline"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = SlateLight,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            shape = RoundedCornerShape(18.dp),
            title = { Text("About CSP Monitor") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Version ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.SemiBold)
                    Text("CSP Daily Monitoring & Performance Management")
                    Text(
                        "Plan CSP visits, file daily reports, track targets, follow up with operators and run CSP audits from one place.",
                        color = SlateMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (online) StatusSuccess else SlateLight)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (online) "Online — updates and sync available" else "Offline — using saved data",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (online) StatusSuccess else SlateMuted
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showAboutDialog = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = AccentIndigo)
                ) { Text("Close") }
            }
        )
    }

    if (showPasswordDialog) {
        var currentPassword by remember { mutableStateOf("") }
        var newPassword by remember { mutableStateOf("") }
        var confirmPassword by remember { mutableStateOf("") }
        var passwordError by remember { mutableStateOf<String?>(null) }
        var savingPassword by remember { mutableStateOf(false) }
        val passwordScope = rememberCoroutineScope()
        val account = session
        AlertDialog(
            onDismissRequest = { showPasswordDialog = false },
            shape = RoundedCornerShape(18.dp),
            title = { Text("Change password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        account?.displayName ?: "Local account",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateMuted
                    )
                    OutlinedTextField(
                        value = currentPassword,
                        onValueChange = {
                            currentPassword = it
                            passwordError = null
                        },
                        label = { Text("Current password") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = {
                            newPassword = it
                            passwordError = null
                        },
                        label = { Text("New password (min 6)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = {
                            confirmPassword = it
                            passwordError = null
                        },
                        label = { Text("Confirm new password") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true
                    )
                    passwordError?.let {
                        Text(it, color = StatusDanger, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when {
                            account == null -> passwordError = "No active account."
                            currentPassword.isEmpty() -> passwordError = "Enter your current password."
                            newPassword.length < 6 -> passwordError = "New password must be at least 6 characters."
                            newPassword != confirmPassword -> passwordError = "New passwords do not match."
                            savingPassword -> Unit
                            else -> {
                                savingPassword = true
                                passwordScope.launch {
                                    val ok = runCatching {
                                        app.authManager.changePassword(
                                            account.username,
                                            currentPassword,
                                            newPassword
                                        )
                                    }.getOrElse { false }
                                    savingPassword = false
                                    if (ok) {
                                        showPasswordDialog = false
                                        viewModel.emitMessage("Password updated")
                                    } else {
                                        passwordError = "Current password is incorrect."
                                    }
                                }
                            }
                        }
                    },
                    enabled = account != null && !savingPassword
                ) { Text("Update") }
            },
            dismissButton = {
                TextButton(onClick = { showPasswordDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun LazyColumnShell(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    androidx.compose.foundation.lazy.LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content
    )
}

private fun accentForRoute(route: String): Pair<Color, Color> = when (route) {
    "quick_queue" -> AccentIndigo to AccentIndigoSoft
    "hourly_monitoring", "report_history", "settings" -> AccentBlue to AccentBlueSoft
    "targets" -> AccentViolet to AccentVioletSoft
    "analytics", "export" -> AccentTeal to AccentTealSoft
    "csp_import" -> AccentCyan to AccentCyanSoft
    "backup", "whatsapp_templates" -> AccentEmerald to AccentEmeraldSoft
    "restore" -> AccentIndigo to AccentIndigoSoft
    "notifications" -> AccentAmber to AccentAmberSoft
    "admin_management" -> AccentViolet to AccentVioletSoft
    "app_updates" -> AccentCyan to AccentCyanSoft
    else -> AccentEmerald to AccentEmeraldSoft
}

@Composable
private fun MenuGroup(items: List<MoreMenuItem>, onNavigate: (String) -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column {
            items.forEachIndexed { idx, item ->
                val (accent, soft) = accentForRoute(item.route)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigate(item.route) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(soft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(item.icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(
                            item.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (item.badge != null) {
                        Text(
                            text = item.badge,
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(soft)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Icon(
                        AppIcons.ChevronRight,
                        contentDescription = null,
                        tint = SlateLight,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (idx < items.lastIndex) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(start = 62.dp)
                    )
                }
            }
        }
    }
}
